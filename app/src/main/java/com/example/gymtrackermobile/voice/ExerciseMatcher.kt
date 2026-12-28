package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.model.ExerciseEntity

/** chosen só vem preenchido quando não há dúvida; senão é o utilizador que escolhe. */
data class ExerciseMatch(
    val chosen: ExerciseEntity? = null,
    val candidates: List<ExerciseEntity> = emptyList()
)

/** Liga o nome dito em português (ou misturado) ao catálogo, que está em inglês. */
object ExerciseMatcher {

    private const val MAX_CANDIDATES = 6

    // Tem de vir antes de aliasWords, que já a usa ao ser criado.
    private val LINKING = setOf("a", "o", "de", "do", "da", "no", "na", "com", "e", "the", "with", "on")

    // Um só nome: equivalência certa. Vários nomes: o que foi dito é ambíguo.
    internal val ALIASES: Map<String, List<String>> = mapOf(
        "prensa de pernas" to listOf("Leg Press"),
        "prensa" to listOf("Leg Press"),
        "curl martelo" to listOf("Hammer Curls"),
        "curl hammer" to listOf("Hammer Curls"),
        "supino com barra" to listOf("Barbell Bench Press - Medium Grip"),
        "supino reto com barra" to listOf("Barbell Bench Press - Medium Grip"),
        "supino com halteres" to listOf("Dumbbell Bench Press"),
        "supino" to listOf(
            "Barbell Bench Press - Medium Grip", "Dumbbell Bench Press", "Machine Bench Press"
        ),
        "agachamento com barra" to listOf("Barbell Squat"),
        "agachamento" to listOf("Barbell Squat", "Dumbbell Squat", "Smith Machine Squat", "Goblet Squat"),
        "peso morto romeno" to listOf("Romanian Deadlift"),
        "peso morto" to listOf("Barbell Deadlift", "Romanian Deadlift", "Sumo Deadlift"),
        "puxada à frente" to listOf("Wide-Grip Lat Pulldown", "Close-Grip Front Lat Pulldown"),
        "elevações laterais" to listOf("Side Lateral Raise"),
        "remada sentada" to listOf("Seated Cable Rows"),
        "remada" to listOf("Seated Cable Rows", "Bent Over Barbell Row", "One-Arm Dumbbell Row"),
        "extensão de tríceps na polia" to listOf("Triceps Pushdown", "Triceps Pushdown - Rope Attachment"),
        "tríceps na polia" to listOf("Triceps Pushdown", "Triceps Pushdown - Rope Attachment"),
        "press militar" to listOf("Standing Military Press", "Seated Barbell Military Press"),
        "press de ombros" to listOf("Dumbbell Shoulder Press", "Barbell Shoulder Press"),
        "curl de bíceps" to listOf("Dumbbell Bicep Curl", "Barbell Curl"),
        "curl com barra" to listOf("Barbell Curl"),
        "extensão de pernas" to listOf("Leg Extensions"),
        "curl de pernas" to listOf("Lying Leg Curls", "Seated Leg Curl"),
        "gémeos" to listOf("Standing Calf Raises", "Seated Calf Raise"),
        "afundos" to listOf("Dumbbell Lunges", "Barbell Lunge"),
        "flexões" to listOf("Pushups"),
        "prancha" to listOf("Plank"),
        "abdominais" to listOf("Crunches")
    )

    private val aliasWords = ALIASES.map { (spoken, names) -> words(spoken) to names }

    fun match(spoken: String, catalog: List<ExerciseEntity>): ExerciseMatch {
        val said = words(spoken)
        if (said.isEmpty()) return ExerciseMatch()

        catalog.filter { words(it.name) == said }.let { same ->
            if (same.size == 1) return ExerciseMatch(chosen = same.single())
        }

        val byName = catalog.associateBy { it.name }
        aliasWords.find { it.first == said }?.let { (_, names) ->
            val found = names.mapNotNull(byName::get)
            // Se faltar algum dos nomes no catálogo, já não há certeza.
            if (names.size == 1 && found.size == 1) return ExerciseMatch(chosen = found.single())
            if (found.isNotEmpty()) return ExerciseMatch(candidates = found)
        }

        // Sem correspondência certa: sugere primeiro as equivalências contidas no que foi dito
        // ("curl hammer altares") e depois os nomes com mais palavras em comum.
        val fromAliases = aliasWords
            .filter { said.containsAll(it.first) }
            .sortedByDescending { it.first.size }
            .flatMap { it.second }
            .mapNotNull(byName::get)
        val fromNames = catalog
            .map { it to words(it.name) }
            .map { (exercise, name) -> Triple(exercise, name.intersect(said).size, name.size) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Triple<ExerciseEntity, Int, Int>> { it.second }.thenBy { it.third })
            .map { it.first }
        return ExerciseMatch(candidates = (fromAliases + fromNames).distinctBy { it.id }.take(MAX_CANDIDATES))
    }

    private fun words(text: String): Set<String> = VoiceSetParser.normalize(text)
        .split(" ")
        .filter { it.isNotEmpty() && it !in LINKING }
        .map(::singular)
        .toSet()

    /** "elevacoes" -> "elevacao", "laterais" -> "lateral", "curls" -> "curl". */
    private fun singular(word: String): String = when {
        word.length <= 3 || word.endsWith("ss") -> word
        word.endsWith("oes") -> word.dropLast(3) + "ao"
        word.endsWith("ais") -> word.dropLast(2) + "l"
        word.endsWith("s") -> word.dropLast(1)
        else -> word
    }
}
