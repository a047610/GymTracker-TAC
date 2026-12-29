package com.example.gymtrackermobile.demo

import com.example.gymtrackermobile.progress.WeightDecision
import com.example.gymtrackermobile.progress.WorkoutReporter
import com.example.gymtrackermobile.voice.ExerciseMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoDataTest {

    private val workouts = DemoData.workouts(now = 1_000_000_000_000L)

    @Test
    fun lastWorkoutShowsEveryDecision() {
        val report = WorkoutReporter.report(workouts.last(), workouts)
        assertEquals(
            listOf(
                WeightDecision.UP to 82.5, WeightDecision.DOWN to 50.0,
                WeightDecision.HOLD to 10.0, WeightDecision.STOP to null
            ),
            report.exercises.map { it.advice?.decision to it.advice?.weightKg }
        )
    }

    @Test
    fun demoPhrasesFindTheirExercise() {
        val names = DemoData.exercises.associateBy { it.id }
        assertTrue(workouts.flatMap { it.sets }.all { names[it.exerciseId]?.name == it.exerciseName })
        listOf("leg press" to "Leg Press", "curl martelo" to "Hammer Curls", "remada sentada" to "Seated Cable Rows")
            .forEach { (said, name) -> assertEquals(name, ExerciseMatcher.match(said, DemoData.exercises).chosen?.name) }
    }
}
