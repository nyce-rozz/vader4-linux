package io.github.nycerozz.vader4

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vader4.core.Keys
import vader4.core.LedMode
import vader4.core.Macro
import vader4.core.Mapping
import vader4.core.PlayMode
import vader4.core.Press
import java.io.File
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O app de ponta a ponta com o controle simulado. As telas vão para app/build/telas. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "pt-rBR-w411dp-h891dp-xhdpi")
class AppTest {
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

    private fun openDemo() {
        ui.onNodeWithText("Explorar sem o controle").performScrollTo().performClick()
        wait { st.ready }
        ui.onNodeWithText("Demonstração").assertIsDisplayed()
    }

    private fun tab(name: String) = ui.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).performClick()

    private fun applyNow() {
        ui.onNodeWithText("Aplicar no perfil A").performClick()
        wait { st.busy == null && st.message != null }
    }

    @Test fun `sem controle explica o que fazer`() {
        shot("01-conectar")
        ui.onNodeWithText("Conectar pelo cabo").performScrollTo().performClick()
        wait { st.error != null }
        assertFalse(st.ready)
        ui.onNodeWithText("Não encontrei o Vader 4 Pro", substring = true).performScrollTo().assertIsDisplayed()
        shot("02-nao-encontrado")
    }

    @Test fun `remapeia, aplica e guarda backup`() {
        openDemo()
        shot("03-botoes")
        ui.onNodeWithText("Atrás, mão direita, por dentro").performScrollTo().performClick()
        ui.waitForIdle()
        shot("04-escolher-botao")
        ui.onNodeWithText("RB").performClick()
        ui.waitForIdle()
        assertEquals(Mapping.Button(Keys.RB), st.profile.config.mapping(Keys.M3))
        assertTrue(st.dirty())
        shot("05-mudanca-pendente")
        val before = st.backups.size
        applyNow()
        assertFalse(st.dirty())
        assertNull(st.error)
        assertEquals(before + 1, st.backups.size)
        assertEquals(Mapping.Button(Keys.RB), st.saved[0].config.mapping(Keys.M3))
    }

    @Test fun `grava macro pelo controle, guarda e aplica`() {
        openDemo()
        tab("Macros")
        shot("06-macros")
        ui.onNodeWithText("Nova macro").performScrollTo().performClick()
        shot("07-macro-vazia")
        ui.onNodeWithText("Gravar").performScrollTo().performClick()
        wait { st.editor!!.pressed ushr Keys.DOWN and 1 == 1 }
        shot("08-gravando")
        wait { st.editor!!.pressed ushr Keys.RB and 1 == 1 }
        wait { st.editor!!.pressed == 0 }
        ui.onNodeWithText("Parar").performClick()
        wait { !st.editor!!.recording }
        assertEquals(listOf(Keys.DOWN, Keys.RIGHT, Keys.X, Keys.RB, Keys.Y), st.editor!!.track.presses.map { it.key })
        shot("09-macro-gravada")
        ui.onNodeWithText("Guardar macro").performClick()
        ui.waitForIdle()
        assertNull(st.editor)
        ui.onNodeWithText("Nova macro").performScrollTo().assertIsDisplayed() // continua na aba Macros
        assertEquals(2, st.profile.config.macros.size)
        applyNow()
        assertEquals(2, st.saved[0].config.macros.size)
        assertEquals(PlayMode.ONCE, st.saved[0].config.macros[1].mode)
        shot("10-macros-aplicadas")
    }

    @Test fun `edita o tempo de um botao da macro`() {
        openDemo()
        tab("Macros")
        ui.onNodeWithText("Toca uma vez").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("por 620 ms").performScrollTo().performClick()
        ui.waitForIdle()
        shot("11-tempo-do-botao")
        ui.onNode(hasContentDescription("Aumentar Fica apertado por")).performClick()
        ui.onNodeWithText("Pronto").performClick()
        ui.waitForIdle()
        assertEquals(Press(Keys.LB, 0, 630), st.editor!!.track.presses.first())
        shot("12-editor")
    }

    @Test fun `apertos sobrepostos do mesmo botao nao sao guardados`() {
        openDemo()
        ui.runOnUiThread {
            vm.newMacro(Keys.C)
            vm.setPresses(listOf(Press(Keys.A, 0, 100), Press(Keys.A, 50, 100)))
            vm.saveMacro()
        }
        assertTrue(st.editor!!.error!!.contains("duas vezes"))
        assertEquals(1, st.profile.config.macros.size)
    }

    @Test fun `guardar sem mexer deixa a macro identica`() {
        openDemo()
        ui.runOnUiThread { vm.editMacro(st.profile.config.macros.single()); vm.saveMacro() }
        assertFalse(st.dirty())
        ui.runOnUiThread { vm.editMacro(st.profile.config.macros.single()); vm.changeMacro { m: Macro -> m.copy(trigger = Keys.Z) }; vm.saveMacro() }
        assertEquals(Mapping.Default, st.profile.config.mapping(Keys.M2))
        assertEquals(Mapping.Macro, st.profile.config.mapping(Keys.Z))
    }

    @Test fun `muda LEDs e restaura o original`() {
        openDemo()
        tab("LEDs")
        shot("13-leds")
        ui.onNode(hasContentDescription("Roxo")).performScrollTo().performClick()
        ui.waitForIdle()
        shot("14-leds-roxo")
        applyNow()
        assertEquals(LedMode.FIXED, st.saved[0].lighting.settings.mode)
        ui.onNodeWithText("B").performClick()
        ui.waitForIdle()
        shot("15-leds-arco-iris")
        ui.onNodeWithText("A").performClick()
        tab("Mais")
        shot("16-mais")
        ui.onNodeWithText("Original do perfil A").performScrollTo().performClick()
        ui.waitForIdle()
        shot("17-restaurar")
        ui.onAllNodesWithText("Restaurar").onLast().performClick()
        wait { st.busy == null && st.message != null }
        assertEquals(80, st.saved[0].lighting.settings.brightness)
        assertEquals(st.saved[0].lighting, vader4.core.SimulatedPad().profile(0).lighting)
        tab("LEDs")
        ui.onNode(hasContentDescription("Azul")).assertIsSelected()
    }

    @Test @Config(qualifiers = "pt-rBR-w891dp-h411dp-land-xhdpi")
    fun `cabe deitado`() {
        openDemo()
        shot("18-deitado")
        ui.onNodeWithText("Atrás, mão direita, por fora").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "pt-rBR-w360dp-h640dp-xhdpi", fontScale = 1.3f)
    fun `cabe em tela pequena com letra grande`() {
        openDemo()
        shot("19-pequena")
        tab("LEDs")
        shot("20-pequena-leds")
        ui.runOnUiThread { vm.editMacro(st.profile.config.macros.single()) }
        shot("21-pequena-editor")
    }
}
