package vader4.core

import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Backup(val name: String, val slot: Int, val original: Boolean, val timeMs: Long)

/**
 * Backups em pares de arquivos `<nome>-config.bin` e `<nome>-led.bin`, crus como no
 * app de Linux. `original-…` é o que estava no controle no primeiro uso.
 */
class BackupStore(private val dir: File) {
    /** Falso se já existia um original deste perfil, que então fica como está. */
    fun saveOriginal(slot: Int, p: Profile): Boolean {
        val name = "original-${Protocol.slotName(slot)}"
        if (complete(name)) return false
        write(name, p)
        return true
    }

    fun save(slot: Int, p: Profile, timeMs: Long): Backup {
        val base = "${format().format(Date(timeMs))}-${Protocol.slotName(slot)}"
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }.first { !file(it, CONFIG).exists() && !file(it, LED).exists() }
        write(name, p)
        return parse(name)!!
    }

    /** Os mais novos primeiro e os originais no fim. */
    fun list(): List<Backup> = dir.list().orEmpty()
        .filter { it.endsWith(CONFIG) }
        .map { it.removeSuffix(CONFIG) }
        .filter(::complete)
        .mapNotNull(::parse)
        .sortedWith(compareBy<Backup> { it.original }.thenByDescending { if (it.original) 0 else it.timeMs }.thenBy { it.slot }.thenByDescending { it.name })

    fun load(b: Backup): Profile = try {
        Profile(PadConfig.of(file(b.name, CONFIG).readBytes()), PadLighting.of(file(b.name, LED).readBytes()))
    } catch (e: IOException) {
        throw PadException("Não consegui abrir este backup.")
    }

    private fun file(name: String, suffix: String) = File(dir, name + suffix)
    private fun complete(name: String) = file(name, CONFIG).exists() && file(name, LED).exists()

    private fun write(name: String, p: Profile) = try {
        dir.mkdirs()
        put(file(name, CONFIG), p.config.toByteArray())
        put(file(name, LED), p.lighting.toByteArray())
    } catch (e: IOException) {
        throw PadException("Não consegui salvar o backup, então nada foi gravado no controle. Há espaço livre no celular?")
    }

    private fun put(to: File, data: ByteArray) {
        val tmp = File(dir, to.name + ".tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(to)) throw IOException("rename")
    }

    private fun parse(name: String): Backup? {
        val m = NAME.matchEntire(name) ?: return null
        val original = m.groupValues[1] == "original"
        val time = if (original) file(name, CONFIG).lastModified() else format().parse(m.groupValues[1])?.time ?: return null
        return Backup(name, "ABXY".indexOf(m.groupValues[2]), original, time)
    }

    private fun format() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)

    private companion object {
        const val CONFIG = "-config.bin"
        const val LED = "-led.bin"
        val NAME = Regex("(original|\\d{8}-\\d{6})-([ABXY])(?:-\\d+)?")
    }
}
