package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.model.WorkoutLimits
import java.text.Normalizer

enum class Feeling { EASY, GOOD, HARD, PAIN }

/** Campos que a app pode ter de perguntar, pela ordem em que os pergunta. */
enum class VoiceField { EXERCISE, WEIGHT, SETS, REPS, FEELING }

/** O que foi entendido de uma frase. Um campo a null não foi dito ou não era válido. */
data class VoiceSet(
    val exercise: String? = null,
    val weightKg: Double? = null,
    val reps: Int? = null,
    val sets: Int? = null,
    val feeling: Feeling? = null
) {
    val missing: List<VoiceField>
        get() = buildList {
            if (exercise == null) add(VoiceField.EXERCISE)
            if (weightKg == null) add(VoiceField.WEIGHT)
            if (sets == null) add(VoiceField.SETS)
            if (reps == null) add(VoiceField.REPS)
            if (feeling == null) add(VoiceField.FEELING)
        }
}

/**
 * Extrai os campos de uma série a partir do texto do reconhecimento de voz.
 * Nunca adivinha: um número sem unidade ("supino 80") deixa o campo em falta.
 */
object VoiceSetParser {

    internal const val MAX_SETS = 20
    private const val NUM = """(\d+(?:\.\d+)?)"""
    private const val KG = """(?:kg|kgs|quilos?|kilos?|quilogramas?)"""

    private val WEIGHT = Regex("""\b$NUM $KG\b( e mei[oa]\b)?""")
    private val WEIGHT_AFTER_LABEL = Regex("""\bpeso (?:de )?$NUM\b""")
    private val SETS_BY_REPS = Regex("""\b(\d+) (?:x|por|vezes|de) (\d+)\b(?! $KG\b)""")
    private val SETS = Regex("""\b(\d+) (?:series?|sets?)\b(?: de (\d+)\b)?""")
    private val REPS = Regex("""\b(\d+) (?:repeticoes|repeticao|reps?|vezes)\b""")

    // "8 com 60": só vale quando a frase não traz séries nem repetições de outra forma.
    private val REPS_WITH_WEIGHT = Regex("""\b(\d+) com $NUM\b""")

    // A ordem conta: a dor sobrepõe-se a tudo e as negações vêm antes das palavras simples.
    private const val NOT = """\bnao (?:(?:me|foi|e|estava|esteve|senti|correu|muito|nada) )*"""
    private val FEELINGS = listOf(
        Regex("""\b(?:dor|dores|doi|doeu|doia|magoei)\b""") to Feeling.PAIN,
        Regex(NOT + """(?:facil|leve|bem|bom|boa)\b""") to Feeling.HARD,
        Regex(NOT + """(?:dificil|pesad[oa]|custou|cansad[oa]|mal|mau)\b""") to Feeling.GOOD,
        Regex("""\b(?:dificil|pesad[oa]|custou|cansad[oa]|cansativo|mal|mau|dur[oa])\b""") to Feeling.HARD,
        Regex("""\b(?:facil|leve)\b""") to Feeling.EASY,
        Regex("""\b(?:bem|bom|boa|normal|optimo|otimo)\b""") to Feeling.GOOD
    )
    private val NO_PAIN = Regex("""\b(?:sem|nao tive|nao senti) (?:dor|dores)\b|\bnao (?:me )?(?:doi|doeu)\b""")

    private val FILLER = setOf(
        "a", "o", "e", "de", "do", "da", "no", "na", "com", "em", "um", "uma", "x", "por", "para",
        "acabei", "acabamos", "fiz", "fizemos", "fazer", "foi", "senti", "sinto", "me", "eu", "agora", "hoje", "muito", "mais",
        "bocado", "pouco", "estava", "esteve", "correu", "cada", "nao", "mas", "regista", "sensacao",
        "serie", "series", "ultima", "outra"
    )

    fun parse(text: String): VoiceSet {
        val spoken = normalize(text)
        var rest = spoken

        fun take(regex: Regex): MatchResult? {
            val match = regex.find(rest) ?: return null
            rest = rest.replaceRange(match.range, " ").squeeze()
            return match
        }

        val weight = take(WEIGHT)?.let {
            it.groupValues[1].toDouble() + if (it.groupValues[2].isNotEmpty()) 0.5 else 0.0
        } ?: take(WEIGHT_AFTER_LABEL)?.groupValues?.get(1)?.toDouble()

        val explicitReps = take(REPS)?.groupValues?.get(1)
        val setsMatch = take(SETS)?.groupValues
        val explicitSets = setsMatch?.get(1)
        val repsPerSet = setsMatch?.get(2)?.ifEmpty { null } // "3 séries de 12"
        val pair = if (explicitReps == null && explicitSets == null) take(SETS_BY_REPS) else null
        val short = if (explicitReps == null && explicitSets == null && pair == null) {
            REPS_WITH_WEIGHT.find(spoken)?.groupValues
        } else null

        take(NO_PAIN)
        var feeling: Feeling? = null
        for ((regex, value) in FEELINGS) {
            // Retira todas as palavras de sensação, mas fica com a mais prioritária.
            while (take(regex) != null) if (feeling == null) feeling = value
        }

        val exercise = rest.split(" ")
            .filter { it.isNotEmpty() && it !in FILLER && !it[0].isDigit() }
            .joinToString(" ")

        return VoiceSet(
            exercise = exercise.ifEmpty { null },
            weightKg = (weight ?: short?.get(2)?.toDouble())?.takeIf { it in 0.0..WorkoutLimits.MAX_WEIGHT_KG },
            reps = (explicitReps ?: repsPerSet ?: pair?.groupValues?.get(2) ?: short?.get(1))?.toIntOrNull()
                ?.takeIf { it in 1..WorkoutLimits.MAX_REPS },
            sets = (explicitSets ?: pair?.groupValues?.get(1))?.toIntOrNull()
                ?.takeIf { it in 1..MAX_SETS },
            feeling = feeling
        )
    }

    /** Junta a resposta a uma pergunta da app, sem mexer nos campos já conhecidos. */
    fun answer(current: VoiceSet, field: VoiceField, text: String): VoiceSet {
        val said = parse(text)
        // Só aqui um número sem unidade é aceite, porque a app sabe o que perguntou.
        val number = Regex(NUM).findAll(normalize(text)).map { it.value.toDouble() }.toList().singleOrNull()
        val weight = said.weightKg
            ?: number?.takeIf { field == VoiceField.WEIGHT && it <= WorkoutLimits.MAX_WEIGHT_KG }
        val reps = said.reps
            ?: number?.takeIf { field == VoiceField.REPS && it % 1.0 == 0.0 && it in 1.0..WorkoutLimits.MAX_REPS.toDouble() }?.toInt()
        val sets = said.sets
            ?: number?.takeIf { field == VoiceField.SETS && it % 1.0 == 0.0 && it in 1.0..MAX_SETS.toDouble() }?.toInt()
        return VoiceSet(
            exercise = current.exercise ?: said.exercise.takeIf { field == VoiceField.EXERCISE },
            weightKg = current.weightKg ?: weight,
            reps = current.reps ?: reps,
            sets = current.sets ?: sets,
            feeling = current.feeling ?: said.feeling
        )
    }

    /** Minúsculas, sem acentos, números por extenso em algarismos e um espaço entre palavras. */
    internal fun normalize(text: String): String {
        val plain = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""(\d),(\d)"""), "$1.$2")
        val tokens = Regex("""\d+(?:\.\d+)?|[a-z]+""").findAll(plain).map { it.value }.toList()
        return SpokenNumbers.toDigits(tokens).joinToString(" ")
    }

    private fun String.squeeze() = replace(Regex(" +"), " ").trim()
}
