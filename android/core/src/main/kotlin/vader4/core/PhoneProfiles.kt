package vader4.core

import java.io.File
import java.io.IOException

/** Os perfis do modo Bluetooth. Ficam no celular, no mesmo formato que o controle usa. */
class PhoneProfiles(private val dir: File) {
    var slot: Int
        get() = runCatching { File(dir, "perfil").readText().toInt() }.getOrNull()?.takeIf { it in 0 until Protocol.SLOTS } ?: 0
        set(value) = put("perfil", value.toString().toByteArray())

    fun load(): List<PadConfig> = List(Protocol.SLOTS) { slot ->
        try {
            PadConfig.of(File(dir, name(slot)).readBytes())
        } catch (e: IOException) {
            PadConfig.blank()
        } catch (e: PadException) {
            PadConfig.blank()
        }
    }

    fun save(slot: Int, c: PadConfig) = put(name(slot), c.toByteArray())

    private fun name(slot: Int) = "perfil-${Protocol.slotName(slot)}.bin"

    private fun put(name: String, data: ByteArray) {
        try {
            dir.mkdirs()
            val tmp = File(dir, "$name.tmp")
            tmp.writeBytes(data)
            if (!tmp.renameTo(File(dir, name))) throw IOException("rename")
        } catch (e: IOException) {
            throw PadException("Não consegui salvar o perfil. Há espaço livre no celular?")
        }
    }
}
