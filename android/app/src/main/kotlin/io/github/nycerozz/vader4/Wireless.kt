package io.github.nycerozz.vader4

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.os.DeadObjectException
import android.os.IBinder
import android.os.RemoteException
import android.view.InputDevice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import vader4.core.PadConfig
import vader4.core.PadException
import vader4.core.WirelessEngine

/** O que falta para usar o controle por Bluetooth. */
data class Setup(val pad: Pad = Pad.MISSING, val helper: Helper = Helper.MISSING) {
    enum class Pad { MISSING, WRONG_MODE, READY }

    /** O Shizuku: não instalado, instalado mas parado, sem permissão para este app, ou pronto. */
    enum class Helper { MISSING, STOPPED, DENIED, READY }
}

/** Uma interface para os testes trocarem o celular por um simulado. */
interface Wireless {
    val setup: StateFlow<Setup>
    fun refresh()
    suspend fun askPermission(): Boolean
    suspend fun start(): WirelessLink
    fun release()
}

/** O serviço ligado. Qualquer chamada lança [PadException] se ele parou. */
interface WirelessLink {
    fun setConfig(c: PadConfig)
    fun state(): Pair<WirelessEngine.State, String?>
    fun record(): LongArray

    /** Com [stop], as macros param e o controle volta ao normal. Sem, o serviço segue sozinho. */
    fun close(stop: Boolean)
}

class ShizukuWireless(private val app: Application) : Wireless {
    override val setup = MutableStateFlow(Setup())
    private val inputs = app.getSystemService(Context.INPUT_SERVICE) as InputManager
    private var answer: CompletableDeferred<Boolean>? = null

    private val started = Shizuku.OnBinderReceivedListener { refresh() }
    private val died = Shizuku.OnBinderDeadListener { refresh() }
    private val answered = Shizuku.OnRequestPermissionResultListener { _, result ->
        refresh()
        answer?.complete(result == PackageManager.PERMISSION_GRANTED)
    }
    private val devices = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = refresh()
        override fun onInputDeviceRemoved(id: Int) = refresh()
        override fun onInputDeviceChanged(id: Int) = refresh()
    }

    init {
        refresh()
        Shizuku.addBinderReceivedListenerSticky(started)
        Shizuku.addBinderDeadListener(died)
        Shizuku.addRequestPermissionResultListener(answered)
        inputs.registerInputDeviceListener(devices, null)
    }

    override fun release() {
        Shizuku.removeBinderReceivedListener(started)
        Shizuku.removeBinderDeadListener(died)
        Shizuku.removeRequestPermissionResultListener(answered)
        inputs.unregisterInputDeviceListener(devices)
    }

    override fun refresh() {
        setup.value = Setup(pad(), helper())
    }

    private fun pad(): Setup.Pad {
        val all = inputs.inputDeviceIds.toList().mapNotNull(inputs::getInputDevice)
        return when {
            all.any { it.vendorId == 0xD7D7 && it.productId == 0x0041 } -> Setup.Pad.READY
            all.any { it.name.contains("flydigi", ignoreCase = true) || it.name.contains("vader", ignoreCase = true) } -> Setup.Pad.WRONG_MODE
            // Com a luz branca ele se apresenta como um controle de Xbox One por Bluetooth.
            all.any { it.vendorId == 0x045E && it.productId == 0x02E0 && it.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD } -> Setup.Pad.WRONG_MODE
            else -> Setup.Pad.MISSING
        }
    }

    private fun helper(): Setup.Helper = when {
        Shizuku.pingBinder() -> when {
            Shizuku.isPreV11() -> Setup.Helper.MISSING // versão antiga demais: precisa atualizar
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> Setup.Helper.READY
            else -> Setup.Helper.DENIED
        }
        installed() -> Setup.Helper.STOPPED
        else -> Setup.Helper.MISSING
    }

    private fun installed() = try {
        app.packageManager.getPackageInfo(SHIZUKU, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    override suspend fun askPermission(): Boolean {
        if (helper() == Setup.Helper.READY) return true
        if (Shizuku.shouldShowRequestPermissionRationale()) {
            throw PadException("O pedido foi recusado antes. Abra o Shizuku, toque em \"Apps autorizados\" e ligue o Vader 4 Pro.")
        }
        val wait = CompletableDeferred<Boolean>().also { answer = it }
        Shizuku.requestPermission(1)
        return wait.await()
    }

    override suspend fun start(): WirelessLink {
        val args = Shizuku.UserServiceArgs(ComponentName(app.packageName, PadService::class.java.name))
            .daemon(true).processNameSuffix("pad").debuggable(false).version(app.packageManager.getPackageInfo(app.packageName, 0).versionCode)
        val got = CompletableDeferred<IPadService>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder?) {
                if (binder != null && binder.pingBinder()) got.complete(IPadService.Stub.asInterface(binder))
            }
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        val service = try {
            Shizuku.bindUserService(args, connection)
            withTimeoutOrNull(START_MS) { got.await() }
        } catch (e: RuntimeException) {
            null // o Shizuku parou entre a verificação e agora
        }
        if (service == null) {
            runCatching { Shizuku.unbindUserService(args, connection, true) } // para não ligar sozinho mais tarde
            throw PadException("O Shizuku não abriu o serviço das macros. Abra o Shizuku, veja se ele está ativo e tente de novo.")
        }
        return ServiceLink(service, args, connection)
    }

    private class ServiceLink(
        private val service: IPadService,
        private val args: Shizuku.UserServiceArgs,
        private val connection: ServiceConnection,
    ) : WirelessLink {
        override fun setConfig(c: PadConfig) = call { service.setConfig(c.toByteArray()) }
        override fun state() = call { WirelessEngine.State.entries[service.state()] to service.problem() }
        override fun record(): LongArray = call { service.record() }

        override fun close(stop: Boolean) {
            runCatching { Shizuku.unbindUserService(args, connection, stop) }
        }

        private fun <T> call(block: () -> T): T = try {
            block()
        } catch (e: DeadObjectException) {
            throw PadException(STOPPED)
        } catch (e: RemoteException) {
            throw PadException(STOPPED)
        }
    }

    companion object {
        const val SHIZUKU = "moe.shizuku.privileged.api"
        private const val START_MS = 40_000L
        private const val STOPPED = "As macros pararam porque o Shizuku foi desligado. Abra o Shizuku, inicie de novo e volte aqui."
    }
}
