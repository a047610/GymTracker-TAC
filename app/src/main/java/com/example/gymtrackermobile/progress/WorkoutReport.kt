package com.example.gymtrackermobile.progress

import com.example.gymtrackermobile.model.WorkoutSetEntity
import com.example.gymtrackermobile.model.WorkoutWithSets
import com.example.gymtrackermobile.model.totalVolume

data class PreviousSession(val date: Long, val best: WorkoutSetEntity, val volume: Double)

data class ExerciseReport(
    val exerciseId: String,
    val name: String,
    val sets: List<WorkoutSetEntity>,
    val best: WorkoutSetEntity,
    val volume: Double,
    val previous: PreviousSession?,
    /** null se o exercício já foi feito num treino mais recente: a sugestão seria antiga. */
    val advice: WeightAdvice?
)

data class WorkoutReport(val name: String, val date: Long, val volume: Double, val exercises: List<ExerciseReport>)

/** Treinos começados, do mais recente para o mais antigo. Um rascunho é um plano, não uma sessão. */
fun List<WorkoutWithSets>.sessions(): List<WorkoutWithSets> =
    filter { it.workout.startedAt != null && it.workout.deletedAt == null }
        .sortedByDescending { it.workout.startedAt }

/** As séries de um exercício em cada sessão, sem as sessões em que ele não aparece. */
fun List<WorkoutWithSets>.setsOf(exerciseId: String): List<List<WorkoutSetEntity>> =
    map { session -> session.sets.filter { it.exerciseId == exerciseId } }.filter { it.isNotEmpty() }

object WorkoutReporter {

    /** Resumo de um treino, calculado só com o que está gravado. all: todos os treinos do utilizador. */
    fun report(workout: WorkoutWithSets, all: List<WorkoutWithSets>): WorkoutReport {
        val sessions = all.sessions()
        val date = workout.workout.startedAt ?: workout.workout.createdAt
        val (newer, older) = sessions.filter { it.workout.id != workout.workout.id }
            .partition { (it.workout.startedAt ?: 0L) > date }

        val exercises = workout.sets.groupBy { it.exerciseId }.map { (id, unordered) ->
            val sets = unordered.sortedWith(compareBy({ it.setNumber }, { it.createdAt }))
            val previous = older.firstOrNull { session -> session.sets.any { it.exerciseId == id } }?.let { session ->
                val before = session.sets.filter { it.exerciseId == id }
                PreviousSession(session.workout.startedAt ?: 0L, before.best(), before.totalVolume())
            }
            ExerciseReport(
                exerciseId = id,
                name = sets.first().exerciseName,
                sets = sets,
                best = sets.best(),
                volume = sets.totalVolume(),
                previous = previous,
                advice = if (newer.setsOf(id).isEmpty()) WeightAdvisor.advise(listOf(sets) + older.setsOf(id)) else null
            )
        }.sortedBy { exercise -> exercise.sets.minOf { it.createdAt } }
        return WorkoutReport(workout.workout.name, date, workout.sets.totalVolume(), exercises)
    }

    /** A de maior peso; em caso de empate, a de mais repetições. */
    private fun List<WorkoutSetEntity>.best(): WorkoutSetEntity =
        maxWith(compareBy({ it.weightKg }, { it.reps }))
}
