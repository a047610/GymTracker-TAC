package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.model.WorkoutLimits

/** Registo já confirmado pelo utilizador. Só a sensação pode não ter sido dita. */
data class ConfirmedVoiceSet(
    val exerciseId: String,
    val exerciseName: String,
    val weightKg: Double,
    val sets: Int,
    val reps: Int,
    val feeling: Feeling?,
    /** Hora a que a frase chegou à ponte, não a hora a que foi confirmada. */
    val recordedAt: Long
)

/** Cartão de confirmação: começa com o que foi entendido e o utilizador corrige o resto. */
data class VoiceDraft(
    val recordId: String,
    val spokenText: String,
    val createdAt: Long,
    val spokenExercise: String? = null,
    val exercise: ExerciseEntity? = null,
    val candidates: List<ExerciseEntity> = emptyList(),
    val weightText: String = "",
    val setsText: String = "",
    val repsText: String = "",
    val feeling: Feeling? = null,
    /** Campos propostos pela app, que não foram ditos nem escritos. */
    val suggested: Set<VoiceField> = emptySet(),
    /** Campos em que o utilizador mexeu no cartão. */
    val edited: Set<VoiceField> = emptySet(),
    val firstSetNumber: Int? = null
) {
    val weightKg: Double?
        get() = weightText.trim().replace(',', '.').toDoubleOrNull()
            ?.takeIf { it in 0.0..WorkoutLimits.MAX_WEIGHT_KG }
    val sets: Int?
        get() = setsText.trim().toIntOrNull()?.takeIf { it in 1..VoiceSetParser.MAX_SETS }
    val reps: Int?
        get() = repsText.trim().toIntOrNull()?.takeIf { it in 1..WorkoutLimits.MAX_REPS }

    /** Campos por preencher ou com um valor fora dos limites. A sensação é opcional. */
    val missing: List<VoiceField>
        get() = VoiceSet(exercise?.name, weightKg, reps, sets, feeling).missing - VoiceField.FEELING

    fun withoutSuggestions(): VoiceDraft = copy(
        exercise = exercise.takeIf { VoiceField.EXERCISE !in suggested },
        weightText = if (VoiceField.WEIGHT in suggested) "" else weightText,
        setsText = if (VoiceField.SETS in suggested) "" else setsText,
        suggested = emptySet()
    )

    /** Aplica o que o utilizador mudou no cartão: esses campos deixam de ser sugestões. */
    fun edit(change: (VoiceDraft) -> VoiceDraft): VoiceDraft {
        val new = change(this)
        val touched = buildSet {
            if (new.exercise != exercise) add(VoiceField.EXERCISE)
            if (new.weightText != weightText) add(VoiceField.WEIGHT)
            if (new.setsText != setsText) add(VoiceField.SETS)
        }
        return new.copy(suggested = suggested - touched, edited = edited + touched)
    }

    /** null enquanto faltar algum campo obrigatório: só um registo completo pode ser gravado. */
    fun toConfirmed(): ConfirmedVoiceSet? {
        return ConfirmedVoiceSet(
            exerciseId = exercise?.id ?: return null,
            exerciseName = exercise.name,
            weightKg = weightKg ?: return null,
            sets = sets ?: return null,
            reps = reps ?: return null,
            feeling = feeling,
            recordedAt = createdAt
        )
    }

    /** Texto curto para o ecrã da placa. */
    fun summary(): String {
        val understood = listOfNotNull(
            exercise?.name ?: spokenExercise,
            firstSetNumber?.takeIf { sets == 1 }?.let { "série $it" },
            sets?.takeIf { it > 1 }?.let { s -> reps?.let { "${s}x$it" } ?: "$s séries" }
                ?: reps?.let { "$it reps" },
            weightKg?.let { "${formatKg(it)} kg" },
            feeling?.let { FEELING_NAMES.getValue(it) }
        ).joinToString(", ")
        val request = if (missing.isEmpty()) "Confirma na app."
        else "Falta: " + missing.joinToString(", ") { FIELD_NAMES.getValue(it) } + "."
        return if (understood.isEmpty()) request else "$understood. $request"
    }

    companion object {
        private val FIELD_NAMES = mapOf(
            VoiceField.EXERCISE to "exercício",
            VoiceField.WEIGHT to "peso",
            VoiceField.SETS to "séries",
            VoiceField.REPS to "repetições",
            VoiceField.FEELING to "sensação"
        )
        private val FEELING_NAMES = mapOf(
            Feeling.EASY to "fácil",
            Feeling.GOOD to "bom",
            Feeling.HARD to "difícil",
            Feeling.PAIN to "dor"
        )

        fun from(recordId: String, text: String, createdAt: Long, catalog: List<ExerciseEntity>): VoiceDraft {
            val said = VoiceSetParser.parse(text)
            val match = said.exercise?.let { ExerciseMatcher.match(it, catalog) } ?: ExerciseMatch()
            return VoiceDraft(
                recordId = recordId,
                spokenText = text,
                createdAt = createdAt,
                spokenExercise = said.exercise,
                exercise = match.chosen,
                candidates = match.candidates,
                weightText = said.weightKg?.let(::formatKg).orEmpty(),
                setsText = said.sets?.toString().orEmpty(),
                repsText = said.reps?.toString().orEmpty(),
                feeling = said.feeling
            )
        }

        internal fun formatKg(weight: Double): String =
            if (weight % 1.0 == 0.0) weight.toInt().toString() else weight.toString().replace('.', ',')
    }
}
