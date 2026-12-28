package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.model.ExerciseEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetGroupingTest {

    private val legPress = exercise("Leg Press")
    private val barbellBench = exercise("Barbell Bench Press - Medium Grip")
    private val catalog = listOf(legPress, barbellBench, exercise("Dumbbell Bench Press"), exercise("Plank"))

    private fun exercise(name: String) =
        ExerciseEntity(name, name, null, null, null, emptyList(), emptyList(), emptyList(), emptyList())

    private val minute = 60_000L

    /** Duas séries de leg press feitas; a última aos 100 minutos, com 80 kg. */
    private val progress = WorkoutProgress(LastSet("Leg Press", 80.0, 100 * minute), mapOf("Leg Press" to 2))

    private fun suggest(text: String, minutesLater: Int, from: WorkoutProgress = progress) =
        SetGrouping.suggest(
            VoiceDraft.from("r", text, (100 + minutesLater) * minute, catalog), from, catalog
        )

    @Test
    fun sameExerciseContinuesTheCount() {
        val draft = suggest("Leg press, 7 com 70 quilos", 3)
        assertEquals(3, draft.firstSetNumber)
        assertEquals("70", draft.weightText)
        assertEquals(setOf(VoiceField.SETS), draft.suggested)
    }

    @Test
    fun differentExerciseStartsAnotherOneEvenRightAfter() {
        val draft = suggest("Prancha, 10 repetições", 1)
        assertEquals("Plank", draft.exercise?.name)
        assertEquals(1, draft.firstSetNumber)
        // O peso do outro exercício não serve para este
        assertEquals(listOf(VoiceField.WEIGHT), draft.missing)
    }

    @Test
    fun phraseWithoutExerciseUsesTheLastOneOnlyWithinTenMinutes() {
        val soon = suggest("8 com 60", 9)
        assertEquals(legPress, soon.exercise)
        assertTrue(VoiceField.EXERCISE in soon.suggested)
        assertTrue(soon.missing.isEmpty())

        val late = suggest("8 com 60", 10)
        assertNull(late.exercise)
        assertEquals(listOf(VoiceField.EXERCISE), late.missing)
    }

    @Test
    fun weightIsSuggestedOnlyForTheSameExerciseWithinTenMinutes() {
        assertEquals("80", suggest("Leg press, 8 repetições", 5).weightText)
        assertEquals(listOf(VoiceField.WEIGHT), suggest("Leg press, 8 repetições", 15).missing)
        // O nome manda sobre o tempo: continua a ser a série 3
        assertEquals(3, suggest("Leg press, 8 repetições", 15).firstSetNumber)
    }

    @Test
    fun spokenNumberOfSetsIsKept() {
        val draft = suggest("Leg press, 3 séries de 10 com 80 quilos", 3)
        assertEquals("3", draft.setsText)
        assertTrue(draft.suggested.isEmpty())
    }

    @Test
    fun ambiguousNameUsesTheOneAlreadyChosen() {
        val bench = WorkoutProgress(LastSet(barbellBench.id, 60.0, 100 * minute), mapOf(barbellBench.id to 1))
        assertEquals(barbellBench, suggest("Supino, 8 com 60", 3, bench).exercise)
        assertNull(suggest("Supino, 8 com 60", 3).exercise)
    }

    @Test
    fun unknownNameIsNeverReplacedByTheLastExercise() {
        assertNull(suggest("Zumba, 8 com 60", 1).exercise)
    }

    @Test
    fun recordOlderThanTheLastSetInheritsNothing() {
        assertNull(suggest("8 com 60", -5).exercise)
    }

    @Test
    fun fieldEditedByTheUserIsNotSuggestedAgain() {
        val cleared = suggest("Leg press, 8 repetições", 5).edit { it.copy(weightText = "") }
        assertEquals("", SetGrouping.suggest(cleared, progress, catalog).weightText)
    }
}
