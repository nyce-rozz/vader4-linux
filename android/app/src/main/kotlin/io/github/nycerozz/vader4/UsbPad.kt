package io.github.nycerozz.vader4

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import vader4.core.Link
import vader4.core.PadException
import kotlin.coroutines.resume

/** Procura o controle na porta USB, pede permissão e abre a conversa com ele. */
class UsbPads(private val context: Context) {
    private val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    fun find(): UsbDevice? = manager.deviceList.values.firstOrNull { d ->
        // O número USB é o mesmo de um controle de Xbox 360; o nome é que diz que é Flydigi.
        d.vendorId == VENDOR && d.productId == PRODUCT &&
            listOfNotNull(d.manufacturerName, d.productName).any { it.contains("flydigi", ignoreCase = true) }
    }

    suspend fun askPermission(device: UsbDevice): Boolean {
        if (manager.hasPermission(device)) return true
        return suspendCancellableCoroutine { cont ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    context.unregisterReceiver(this)
                    if (cont.isActive) cont.resume(manager.hasPermission(device))
                }
            }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
            cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
            val intent = Intent(PERMISSION).setPackage(context.packageName)
            manager.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_MUTABLE))
        }
    }

    fun open(device: UsbDevice): Link {
        val port = (0 until device.interfaceCount).map(device::getInterface).firstOrNull { it.id == 0 }
        val points = port?.let { p -> (0 until p.endpointCount).map(p::getEndpoint) }.orEmpty()
        val input = points.firstOrNull { it.address == 0x81 }
        val output = points.firstOrNull { it.address == 0x05 }
        if (port == null || input == null || output == null) {
            throw PadException("Este controle não está no modo certo. Coloque-o no modo XInput e reconecte o cabo.")
        }
        val connection = manager.openDevice(device) ?: throw PadException("O Android não deixou abrir o controle. Reconecte o cabo e tente de novo.")
        if (!connection.claimInterface(port, true)) {
            connection.close()
            throw PadException("Outro app está usando o controle. Feche-o e tente de novo.")
        }
        return UsbLink(connection, port, input, output)
    }

    private companion object {
        const val VENDOR = 0x045E
        const val PRODUCT = 0x028E
        const val PERMISSION = "io.github.nycerozz.vader4.USB_PERMISSION"
    }
}

private class UsbLink(
    private val connection: UsbDeviceConnection,
    private val port: UsbInterface,
    private val input: UsbEndpoint,
    private val output: UsbEndpoint,
) : Link {
    private val buffer = ByteArray(maxOf(64, input.maxPacketSize))
    private var quickFailures = 0

    override fun write(packet: ByteArray) {
        if (connection.bulkTransfer(output, packet, packet.size, 1000) != packet.size) {
            throw PadException("O controle parou de responder. Reconecte o cabo.")
        }
    }

    override fun read(timeoutMs: Int): ByteArray? {
        val started = SystemClock.elapsedRealtime()
        val n = connection.bulkTransfer(input, buffer, buffer.size, timeoutMs.coerceAtLeast(1))
        if (n >= 0) {
            quickFailures = 0
            return buffer.copyOf(n)
        }
        // O Android devolve o mesmo erro para "nada chegou" e "cabo solto". Falhar bem antes do prazo é cabo solto.
        if (timeoutMs >= 20 && SystemClock.elapsedRealtime() - started < timeoutMs / 2) {
            if (++quickFailures >= 5) throw PadException("O controle foi desconectado. Reconecte o cabo.")
            Thread.sleep(5)
        } else {
            quickFailures = 0
        }
        return null
    }

    override fun close() {
        connection.releaseInterface(port)
        connection.close()
    }
}
