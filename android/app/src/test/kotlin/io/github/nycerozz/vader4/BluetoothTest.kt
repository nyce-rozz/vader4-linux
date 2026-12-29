package io.github.nycerozz.vader4

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vader4.core.Keys
import vader4.core.Mapping
import vader4.core.PhoneProfiles
import vader4.core.WirelessEngine
import java.io.File
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O modo Bluetooth pela tela, com [FakeWireless] no lugar do celular. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "pt-rBR-w411dp-h891dp-xhdpi")
class BluetoothTest {
    private val phone = FakeWireless()
    init { openWireless = { phone } }
    /** O da tela, que nem sempre é o do teste: o AndroidX reaproveita o primeiro que viu. */
    private lateinit var app: Application
    @Before fun keepApp() { app = vm.getApplication() }

    @After fun back() {
        phone.running = false
        openWireless = ::ShizukuWireless
        app.run {
            getSharedPreferences("bluetooth", 0).edit().clear().commit()
            File(filesDir, "bluetooth").deleteRecursively()
        }
    }

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val vm get() = androidx.lifecycle.ViewModelProvider(ui.activity)[PadViewModel::class.java]
    private val st get() = vm.ui.value

    private fun shot(name: String) {
        ui.waitForIdle()
        val views = ui.onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as ViewRootForTest).view.rootView }
        val image = Bitmap.createBitmap(views[0].width, views[0].height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        views.forEachIndexed { i, v ->
            if (i > 0) canvas.drawColor(0x99000000.toInt())
            val at = IntArray(2).also(v::getLocationOnScreen)
            canvas.save(); canvas.translate(at[0].toFloat(), at[1].toFloat()); v.draw(canvas); canvas.restore()
        }
        File("build/telas").apply { mkdirs() }.resolve("$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun wait(ms: Long = 20_000, until: () -> Boolean) = ui.waitUntil(ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10)) // o relógio do Android é virtual nos testes
        until()
    }

    private fun tab(name: String) = ui.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).performClick()


    private fun ready() { phone.setup.value = Setup(Setup.Pad.READY, Setup.Helper.READY) }

    private fun turnOn() {
        ui.onNodeWithText("Conectar por Bluetooth").performScrollTo().performClick()
        ready()
        ui.waitForIdle()
        ui.onNodeWithText("Ligar macros").performClick()
        wait { st.wireless && st.engine == WirelessEngine.State.ON }
    }

    private fun saved() = PhoneProfiles(File(app.filesDir, "bluetooth"))

    @Test fun `os passos mostram o que falta`() {
        ui.onNodeWithText("Conectar por Bluetooth").performScrollTo().performClick()
        ui.waitForIdle()
        shot("30-bluetooth-inicio")
        ui.onNodeWithText("Instalar o Shizuku").assertExists()
        ui.onNodeWithText("Ligar macros").assertIsNotEnabled()
        phone.setup.value = Setup(Setup.Pad.WRONG_MODE, Setup.Helper.STOPPED)
        ui.waitForIdle()
        ui.onNodeWithText("luz branca", substring = true).assertExists()
        ui.onNodeWithText("Abrir o Shizuku").assertExists()
        shot("31-bluetooth-luz-branca")
        phone.setup.value = Setup(Setup.Pad.READY, Setup.Helper.DENIED)
        ui.waitForIdle()
        ui.onNodeWithText("Autorizar").performScrollTo().performClick()
        wait { st.setup.helper == Setup.Helper.READY }
        ui.waitForIdle()
        shot("32-bluetooth-pronto")
        ui.onNodeWithText("Ligar macros").assertIsEnabled()
    }

    @Test fun `botao trocado vale na hora e fica guardado`() {
        turnOn()
        ui.onNodeWithText("Macros ligadas").assertIsDisplayed()
        shot("33-bluetooth-botoes")
        ui.onNodeWithText("Atrás, mão direita, por fora").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("RB").performClick()
        wait { saved().load()[0].mapping(Keys.M1) == Mapping.Button(Keys.RB) }
        ui.onNodeWithText("Aplicar", substring = true).assertDoesNotExist()
        wait { phone.key(161, true); phone.key(161, false); Thread.sleep(30); (311 to 1) in phone.seen }
        ui.onNodeWithText("LEDs").assertDoesNotExist()
        tab("Mais")
        shot("34-bluetooth-mais")
    }

    @Test fun `trocar de perfil troca o que o controle faz`() {
        turnOn()
        ui.runOnUiThread { vm.selectSlot(2); vm.remap(Keys.M4, Keys.Y) }
        wait { saved().slot == 2 && saved().load()[2].mapping(Keys.M4) == Mapping.Button(Keys.Y) }
        assertEquals(Mapping.Default, saved().load()[0].mapping(Keys.M4))
        wait { phone.key(377, true); phone.key(377, false); Thread.sleep(30); (308 to 1) in phone.seen }
    }

    @Test fun `grava a macro pelo Bluetooth e toca`() {
        turnOn()
        ui.runOnUiThread { vm.newMacro(Keys.M2); vm.startRecording() }
        Thread.sleep(200)
        phone.key(304, true); Thread.sleep(60); phone.key(304, false); Thread.sleep(80)
        phone.key(307, true); Thread.sleep(60); phone.key(307, false)
        wait { st.editor!!.pressed == 0 }
        Thread.sleep(150)
        assertTrue(phone.seen.isEmpty(), "durante a gravação o app e o jogo não recebem os botões")
        ui.runOnUiThread { vm.stopRecording() }
        wait { !st.editor!!.recording }
        assertEquals(listOf(Keys.A, Keys.X), st.editor!!.track.presses.map { it.key })
        assertTrue(st.editor!!.track.presses[0].durationMs in 40..120, "${st.editor!!.track}")
        ui.runOnUiThread { vm.saveMacro() }
        wait { saved().load()[0].macros.size == 1 }
        Thread.sleep(800) // o jogo volta a receber depois da gravação
        phone.key(402, true); phone.key(402, false)
        wait { phone.seen.toList() == listOf(304 to 1, 304 to 0, 307 to 1, 307 to 0) }
        tab("Macros")
        shot("35-bluetooth-macros")
    }

    @Test fun `gravar sem o controle explica`() {
        turnOn()
        phone.present = false
        wait { st.engine == WirelessEngine.State.WAITING }
        ui.onNodeWithText("Esperando o controle").assertIsDisplayed()
        ui.runOnUiThread { vm.newMacro(Keys.M2); vm.startRecording() }
        assertTrue(st.editor!!.error!!.contains("não está conectado"))
        assertFalse(st.editor!!.recording)
    }

    @Test fun `desligar solta o controle`() {
        turnOn()
        tab("Mais")
        ui.onNodeWithText("Desligar macros").performScrollTo().performClick()
        ui.waitForIdle()
        assertFalse(st.ready)
        assertEquals(listOf(true), phone.closed)
        assertNull(st.error)
        ui.onNodeWithText("voltou ao normal", substring = true).assertExists()
    }

    @Test fun `Shizuku desligado avisa`() {
        turnOn()
        phone.broken = true
        wait { !st.ready }
        assertTrue(st.error!!.contains("Shizuku foi desligado"))
    }

    @Test fun `volta ligado e fechar o app nao para as macros`() {
        turnOn()
        ui.activityRule.scenario.close()
        assertEquals(listOf(false), phone.closed)
        val again = PadViewModel(app)
        wait { again.ui.value.wireless }
    }

    @Test @Config(qualifiers = "pt-rBR-w360dp-h640dp-xhdpi", fontScale = 1.3f)
    fun `cabe em tela pequena com letra grande`() {
        shot("36-pequena-conectar")
        ui.onNodeWithText("Conectar por Bluetooth").performScrollTo().performClick()
        shot("37-pequena-bluetooth")
        ui.onNodeWithText("Ligar macros").assertIsDisplayed()
    }
}
