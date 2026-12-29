package vader4.core

import java.nio.file.Files
import kotlin.test.*

class PhoneProfilesTest {
    private val dir = Files.createTempDirectory("fone").toFile()

    @Test fun `comeca com quatro perfis vazios no A`() {
        val p = PhoneProfiles(dir)
        assertEquals(0, p.slot)
        assertEquals(List(4) { PadConfig.blank() }, p.load())
        assertTrue(p.load()[0].supportsMacros)
        assertEquals(Mapping.Default, p.load()[0].mapping(Keys.M1))
    }

    @Test fun `guarda perfis e o escolhido`() {
        val c = PadConfig.blank().remap(Keys.M4, Keys.L3).withMacro(Macro(Keys.M1, PlayMode.TOGGLE, 50, listOf(press(Keys.A, 0), release(Keys.A, 50))))
        PhoneProfiles(dir).apply { save(2, c); slot = 2 }
        val again = PhoneProfiles(dir)
        assertEquals(2, again.slot)
        assertEquals(c, again.load()[2])
        assertEquals(PadConfig.blank(), again.load()[1])
    }

    @Test fun `arquivo estragado vira perfil vazio sem derrubar os outros`() {
        val c = PadConfig.blank().remap(Keys.M4, Keys.L3)
        PhoneProfiles(dir).apply { save(0, c); save(1, c); slot = 1 }
        dir.resolve("perfil-A.bin").writeBytes(ByteArray(10))
        dir.resolve("perfil").writeText("??")
        val p = PhoneProfiles(dir)
        assertEquals(listOf(PadConfig.blank(), c), p.load().take(2))
        assertEquals(0, p.slot)
    }
}
