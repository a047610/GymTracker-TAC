package com.example.gymtrackermobile.voice

/** Converte números por extenso em português (0 a 999), para algarismos. */
internal object SpokenNumbers {

    private val UNITS = mapOf(
        "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5,
        "seis" to 6, "sete" to 7, "oito" to 8, "nove" to 9
    )
    private val TEENS = mapOf(
        "zero" to 0, "dez" to 10, "onze" to 11, "doze" to 12, "treze" to 13, "catorze" to 14,
        "quatorze" to 14, "quinze" to 15, "dezasseis" to 16, "dezesseis" to 16, "dezassete" to 17,
        "dezessete" to 17, "dezoito" to 18, "dezanove" to 19, "dezenove" to 19
    )
    private val TENS = mapOf(
        "vinte" to 20, "trinta" to 30, "quarenta" to 40, "cinquenta" to 50, "sessenta" to 60,
        "setenta" to 70, "oitenta" to 80, "noventa" to 90
    )
    private val HUNDREDS = mapOf(
        "cem" to 100, "cento" to 100, "duzentos" to 200, "trezentos" to 300, "quatrocentos" to 400,
        "quinhentos" to 500, "seiscentos" to 600, "setecentos" to 700, "oitocentos" to 800,
        "novecentos" to 900
    )

    fun toDigits(tokens: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            var value = valueOf(tokens[i])
            if (value == null) {
                out += tokens[i++]
                continue
            }
            var room = roomAfter(tokens[i])
            i++
            // "cento e vinte e dois": cada parcela tem de caber na anterior.
            while (i + 1 < tokens.size && tokens[i] == "e") {
                val next = valueOf(tokens[i + 1]) ?: break
                if (next == 0 || next >= room) break
                value = value!! + next
                room = roomAfter(tokens[i + 1])
                i += 2
            }
            val half = i + 1 < tokens.size && tokens[i] == "e" && tokens[i + 1] in setOf("meio", "meia")
            if (half) i += 2
            out += if (half) "$value.5" else "$value"
        }
        return out
    }

    private fun valueOf(word: String): Int? =
        UNITS[word] ?: TEENS[word] ?: TENS[word] ?: HUNDREDS[word]

    /** Valor máximo (exclusivo) da parcela seguinte. */
    private fun roomAfter(word: String): Int = when (word) {
        in HUNDREDS -> 100
        in TENS -> 10
        else -> 0
    }
}
