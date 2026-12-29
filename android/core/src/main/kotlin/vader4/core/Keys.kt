package vader4.core

/** Erro com uma mensagem pronta para mostrar na tela. */
class PadException(message: String) : Exception(message)

/** Números dos botões no protocolo. São os mesmos no mapeamento, nas macros e na leitura ao vivo. */
object Keys {
    const val UP = 0
    const val RIGHT = 1
    const val DOWN = 2
    const val LEFT = 3
    const val A = 4
    const val B = 5
    const val SELECT = 6
    const val X = 7
    const val Y = 8
    const val START = 9
    const val LB = 10
    const val RB = 11
    const val LT = 12
    const val RT = 13
    const val L3 = 14
    const val R3 = 15
    const val C = 16
    const val Z = 17
    const val M1 = 18
    const val M2 = 19
    const val M3 = 20
    const val M4 = 21

    /** Botões extras, os que o app deixa configurar. */
    val extras = listOf(C, Z, M1, M2, M3, M4)

    /** Botões que um extra ou uma macro pode apertar. */
    val outputs = listOf(A, B, X, Y, LB, RB, LT, RT, UP, DOWN, LEFT, RIGHT, L3, R3, SELECT, START)

    fun name(key: Int): String = when (key) {
        UP -> "Cima"; RIGHT -> "Direita"; DOWN -> "Baixo"; LEFT -> "Esquerda"
        A -> "A"; B -> "B"; X -> "X"; Y -> "Y"
        LB -> "LB"; RB -> "RB"; LT -> "LT"; RT -> "RT"; L3 -> "L3"; R3 -> "R3"
        SELECT -> "Select"; START -> "Start"
        C -> "C"; Z -> "Z"; M1 -> "M1"; M2 -> "M2"; M3 -> "M3"; M4 -> "M4"
        else -> "Botão $key"
    }
}
