package vader4.core

/** Configuração 3.1 vazia, com lixo reconhecível fora dos campos que o app edita. */
fun blankConfigBytes(): ByteArray = ByteArray(PadConfig.SIZE) { (it * 7 + 3).toByte() }.also { b ->
    b[0] = 1
    b[1] = 3
    for (i in 13 until 109) b[i] = if ((i - 13) % 3 == 0) 0xFF.toByte() else 0
    for (i in 230 until 768) b[i] = 0xFF.toByte()
    for (i in 820 until 825) b[i] = 0
}

fun blankConfig() = PadConfig.of(blankConfigBytes())

fun press(key: Int, ms: Int) = MacroStep(ms, key, MacroStep.DOWN)
fun release(key: Int, ms: Int) = MacroStep(ms, key, MacroStep.UP)

fun bytesOf(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

/** Posições em que as duas configurações diferem. */
fun diff(a: ByteArray, b: ByteArray) = a.indices.filter { a[it] != b[it] }
