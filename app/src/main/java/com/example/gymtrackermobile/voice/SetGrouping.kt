package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.model.WorkoutSetEntity

/** A última série feita. O peso fica a null se ainda estiver por preencher num cartão pendente. */
data class LastSet(val exerciseId: String, val weightKg: Double?, val at: Long)

/** O que já existe no treino em curso: a última série e quantas há de cada exercício. */
data class WorkoutProgress(val last: LastSet? = null, val setCounts: Map<String, Int> = emptyMap()) {

    /** O progresso como ficará depois de este cartão ser confirmado. */
    fun after(draft: VoiceDraft): WorkoutProgress {
        // Sem exercício, não se sabe a que pertence: o cartão seguinte não pode herdar nada.
        val id = draft.exercise?.id ?: return copy(last = null)
        val count = setCounts.getOrDefault(id, 0) + (draft.sets ?: 1)
        return WorkoutProgress(LastSet(id, draft.weightKg, draft.createdAt), setCounts + (id to count))
    }

    companion object {
        fun of(sets: List<WorkoutSetEntity>): WorkoutProgress = WorkoutProgress(
            last = sets.maxWithOrNull(compareBy({ it.createdAt }, { it.setNumber }))
                ?.let { LastSet(it.exerciseId, it.weightKg, it.createdAt) },
            setCounts = sets.groupBy { it.exerciseId }.mapValues { (_, same) -> same.maxOf { it.setNumber } }
        )
    }
}

/** Junta séries seguidas do mesmo exercício. Só propõe: é o utilizador que confirma. */
object SetGrouping {

    const val MAX_GAP_MS = 10 * 60 * 1000L

    /** Os cartões têm de vir por ordem de criação: cada um conta com os anteriores. */
    fun suggestAll(
        drafts: List<VoiceDraft>,
        progress: WorkoutProgress,
        catalog: List<ExerciseEntity>
    ): List<VoiceDraft> {
        var current = progress
        return drafts.map { draft ->
            suggest(draft, current, catalog).also { current = current.after(it) }
        }
    }

    fun suggest(draft: VoiceDraft, progress: WorkoutProgress, catalog: List<ExerciseEntity>): VoiceDraft {
        // Recomeça do que foi dito ou escrito, porque o cartão anterior pode ter mudado.
        var result = draft.withoutSuggestions()
        val last = progress.last
        val isRecent = last != null && draft.createdAt - last.at in 0 until MAX_GAP_MS

        if (result.canSuggest(VoiceField.EXERCISE) && result.exercise == null && last != null && isRecent) {
            // O nome manda sobre o tempo: um nome dito só aceita o último exercício se ele
            // estiver entre as opções ("supino" outra vez, depois de já ter escolhido qual).
            val fits = draft.spokenExercise == null || draft.candidates.any { it.id == last.exerciseId }
            catalog.find { it.id == last.exerciseId }?.takeIf { fits }?.let {
                result = result.copy(exercise = it, suggested = result.suggested + VoiceField.EXERCISE)
            }
        }
        if (result.canSuggest(VoiceField.WEIGHT) && result.weightText.isBlank() &&
            isRecent && last?.weightKg != null && result.exercise?.id == last.exerciseId
        ) {
            result = result.copy(
                weightText = VoiceDraft.formatKg(last.weightKg),
                suggested = result.suggested + VoiceField.WEIGHT
            )
        }
        if (result.canSuggest(VoiceField.SETS) && result.setsText.isBlank()) {
            result = result.copy(setsText = "1", suggested = result.suggested + VoiceField.SETS)
        }
        return result.copy(
            firstSetNumber = result.exercise?.let { progress.setCounts.getOrDefault(it.id, 0) + 1 }
        )
    }

    /** Um campo em que o utilizador já mexeu nunca volta a ser preenchido sozinho. */
    private fun VoiceDraft.canSuggest(field: VoiceField) = field !in edited
}
