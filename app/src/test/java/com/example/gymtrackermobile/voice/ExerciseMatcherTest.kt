package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.model.ExerciseEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseMatcherTest {

    private fun exercise(name: String) = ExerciseEntity(
        name.replace(' ', '_'), name, null, null, null, emptyList(), emptyList(), emptyList(), emptyList()
    )

    private val catalog = (ExerciseMatcher.ALIASES.values.flatten() + listOf("Narrow Stance Leg Press", "Face Pull"))
        .distinct().map(::exercise)

    private fun match(spoken: String) = ExerciseMatcher.match(spoken, catalog)

    @Test
    fun clearNamesAreChosen() {
        assertEquals("Leg Press", match("leg press").chosen?.name)
        assertEquals("Leg Press", match("prensa pernas").chosen?.name)
        assertEquals("Hammer Curls", match("curl hammer").chosen?.name)
        assertEquals("Side Lateral Raise", match("elevacoes laterais").chosen?.name)
        assertEquals("Barbell Bench Press - Medium Grip", match("supino barra").chosen?.name)
    }

    @Test
    fun ambiguousNameReturnsCandidatesAndChoosesNone() {
        val result = match("agachamento")
        assertNull(result.chosen)
        assertEquals("Barbell Squat", result.candidates.first().name)
        assertTrue(result.candidates.size > 1)
    }

    @Test
    fun misheardWordIsNeverChosenBlindly() {
        // Frase 8 do ensaio: "halter" foi ouvido como "altares"
        val result = match("curl hammer altares")
        assertNull(result.chosen)
        assertEquals("Hammer Curls", result.candidates.first().name)
    }

    @Test
    fun unknownNameHasNoCandidates() {
        assertEquals(ExerciseMatch(), match("apenas treino"))
        assertEquals(ExerciseMatch(), match(""))
    }

    @Test
    fun missingCatalogEntryIsNotReplacedByAnother() {
        val result = ExerciseMatcher.match("curl martelo", listOf(exercise("Barbell Curl")))
        assertNull(result.chosen)
        assertEquals(listOf("Barbell Curl"), result.candidates.map { it.name })
    }

    @Test
    fun offlineCatalogInPortugueseStillWorks() {
        val offline = listOf(exercise("Supino Reto com Barra"), exercise("Peso Morto"))
        assertEquals("Peso Morto", ExerciseMatcher.match("peso morto", offline).chosen?.name)
        assertEquals("Supino Reto com Barra", ExerciseMatcher.match("supino", offline).candidates.first().name)
    }
}
