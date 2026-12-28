package com.example.gymtrackermobile.progress

import com.example.gymtrackermobile.model.WorkoutEntity
import com.example.gymtrackermobile.model.WorkoutSetEntity
import com.example.gymtrackermobile.model.WorkoutWithSets
import com.example.gymtrackermobile.voice.Feeling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutReportTest {

    private fun workout(
        id: String, startedAt: Long?, vararg sets: Triple<String, Double, Int>,
        deletedAt: Long? = null, feeling: Feeling? = null
    ) = WorkoutWithSets(
        WorkoutEntity(id, "u", id, createdAt = startedAt ?: 0L, startedAt = startedAt, deletedAt = deletedAt),
        sets.mapIndexed { i, (exercise, kg, reps) ->
            val number = sets.take(i + 1).count { it.first == exercise }
            WorkoutSetEntity("$id$i", id, exercise, exercise, number, kg, reps, (startedAt ?: 0L) + i, feeling)
        }
    )

    private val old = workout("antigo", 100, Triple("leg", 75.0, 12))
    private val draft = workout("rascunho", null, Triple("leg", 200.0, 1))
    private val deleted = workout("apagado", 150, Triple("leg", 300.0, 1), deletedAt = 160)
    private val today = workout(
        "hoje", 200, Triple("leg", 80.0, 10), Triple("curl", 15.0, 12), Triple("leg", 80.0, 10), feeling = Feeling.EASY
    )
    private val all = listOf(draft, deleted, today, old)

    @Test
    fun summarisesEachExerciseAndComparesWithThePreviousSession() {
        val report = WorkoutReporter.report(today, all)
        assertEquals(listOf("leg", "curl"), report.exercises.map { it.name })
        assertEquals(1780.0, report.volume, 0.001)

        val leg = report.exercises[0]
        assertEquals(listOf(1, 2), leg.sets.map { it.setNumber })
        assertEquals(1600.0, leg.volume, 0.001)
        assertEquals(80.0, leg.best.weightKg, 0.001)
        // Nem o rascunho nem o treino apagado contam como sessão anterior
        assertEquals(100L, leg.previous?.date)
        assertEquals(900.0, leg.previous!!.volume, 0.001)
        assertEquals(82.5, leg.advice!!.weightKg!!, 0.001)
        assertNull(report.exercises[1].previous)
    }

    @Test
    fun oldWorkoutDoesNotShowAnOutdatedWeight() {
        val leg = WorkoutReporter.report(old, all).exercises.single()
        assertNull(leg.advice)
        assertNull(leg.previous)
    }

    @Test
    fun historyComesNewestFirstWithoutDraftsOrDeleted() {
        assertEquals(listOf("hoje", "antigo"), all.sessions().map { it.workout.id })
        assertEquals(listOf(2, 1), all.sessions().setsOf("leg").map { it.size })
    }
}
