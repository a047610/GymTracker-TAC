package com.example.gymtrackermobile.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSetParserTest {

    private fun parse(text: String) = VoiceSetParser.parse(text)

    // Caso normal
    @Test
    fun fullSentenceFillsEveryField() {
        assertEquals(
            VoiceSet("leg press", 80.0, 10, 3, Feeling.GOOD),
            parse("Leg press, 3 séries, 10 repetições, 80 quilos, senti-me bem.")
        )
    }

    @Test
    fun orderOfFieldsDoesNotMatter() {
        assertEquals(
            VoiceSet("supino", 60.0, 8, null, Feeling.HARD),
            parse("Fiz 8 repetições de supino com 60 kg, foi difícil")
        )
    }

    @Test
    fun numbersCanBeSpokenInWords() {
        val set = parse("agachamento cento e vinte e dois quilos e meio, doze repetições")
        assertEquals(122.5, set.weightKg!!, 0.001)
        assertEquals(12, set.reps)
        assertEquals("agachamento", set.exercise)
    }

    @Test
    fun decimalCommaAndAttachedUnitAreUnderstood() {
        assertEquals(82.5, parse("supino 82,5kg 5 reps").weightKg!!, 0.001)
    }

    @Test
    fun setsByRepsShortcut() {
        val set = parse("leg press 3x10 com 80 quilos")
        assertEquals(3, set.sets)
        assertEquals(10, set.reps)
        assertEquals(80.0, set.weightKg!!, 0.001)
    }

    @Test
    fun setsOfRepsInBothSpokenForms() {
        val expected = VoiceSet("curl martelo", 22.5, 12, 3, null)
        assertEquals(expected, parse("curl martelo 3 séries de 12 com 22,5 quilos"))
        assertEquals(expected, parse("curl martelo três de doze, vinte e dois quilos e meio"))
    }

    @Test
    fun setsOfAWeightAreNotReadAsReps() {
        val set = parse("supino 3 séries de 60 quilos")
        assertEquals(3, set.sets)
        assertEquals(60.0, set.weightKg!!, 0.001)
        assertNull(set.reps)
    }

    @Test
    fun englishNamesMixedWithPortugueseAreKept() {
        val set = parse("Curl hammer, sete quilos e meio, 10 repetições, foi fácil")
        assertEquals(VoiceSet("curl hammer", 7.5, 10, null, Feeling.EASY), set)
    }

    @Test
    fun openingWordsAreNotPartOfTheExercise() {
        for (opening in listOf("Acabei", "Acabei de fazer", "Acabámos de fazer", "Fiz", "Fizemos")) {
            assertEquals("curl martelo", parse("$opening curl martelo, 3 séries de 12 com 15 quilos").exercise)
        }
    }

    @Test
    fun deadliftKeepsTheWordPesoInItsName() {
        val set = parse("peso morto, peso 100, 5 repetições")
        assertEquals("peso morto", set.exercise)
        assertEquals(100.0, set.weightKg!!, 0.001)
    }

    // Falha
    @Test
    fun unrelatedOrEmptySpeechHasNoNumbers() {
        assertEquals(VoiceField.entries.toList(), parse("").missing)
        val noise = parse("olha passa aí a toalha")
        assertNull(noise.weightKg)
        assertNull(noise.reps)
    }

    @Test
    fun numberWithoutUnitIsNotGuessed() {
        val set = parse("supino 80 10")
        assertEquals(listOf(VoiceField.WEIGHT, VoiceField.SETS, VoiceField.REPS, VoiceField.FEELING), set.missing)
    }

    @Test
    fun valuesOutsideTheLimitsAreRejected() {
        val set = parse("supino 5000 quilos 0 repetições")
        assertNull(set.weightKg)
        assertNull(set.reps)
    }

    // Caso-limite e recuperação
    @Test
    fun missingWeightIsAskedAndFilledByABareNumber() {
        val first = parse("leg press 3 séries de 10 repetições senti-me bem")
        assertEquals(listOf(VoiceField.WEIGHT), first.missing)
        val done = VoiceSetParser.answer(first, VoiceField.WEIGHT, "oitenta")
        assertEquals(VoiceSet("leg press", 80.0, 10, 3, Feeling.GOOD), done)
        assertTrue(done.missing.isEmpty())
    }

    @Test
    fun missingSetsAreAskedAndOnlyValidCountsAreAccepted() {
        val first = parse("leg press 10 repetições 80 quilos senti-me bem")
        assertEquals(listOf(VoiceField.SETS), first.missing)
        assertEquals(3, VoiceSetParser.answer(first, VoiceField.SETS, "três").sets)
        assertEquals(1, VoiceSetParser.answer(first, VoiceField.SETS, "só uma").sets)
        assertNull(VoiceSetParser.answer(first, VoiceField.SETS, "zero").sets)
        assertNull(VoiceSetParser.answer(first, VoiceField.SETS, "não sei").sets)
    }

    @Test
    fun answerNeverChangesKnownFields() {
        val first = parse("leg press 10 repetições 80 quilos")
        val done = VoiceSetParser.answer(first, VoiceField.FEELING, "foi fácil, 12 repetições")
        assertEquals(10, done.reps)
        assertEquals(Feeling.EASY, done.feeling)
    }

    @Test
    fun fractionalRepsAreNotAccepted() {
        val first = parse("supino 60 quilos foi fácil")
        assertNull(VoiceSetParser.answer(first, VoiceField.REPS, "8,5").reps)
    }

    @Test
    fun feelingHandlesNegationAndPain() {
        assertEquals(Feeling.HARD, parse("não foi fácil").feeling)
        assertEquals(Feeling.GOOD, parse("não foi difícil").feeling)
        assertEquals(Feeling.PAIN, parse("foi fácil mas tive dor no ombro").feeling)
        assertEquals(Feeling.GOOD, parse("senti-me bem, sem dores").feeling)
    }

    @Test
    fun shortPhraseWithoutUnitsGivesRepsAndWeight() {
        assertEquals(VoiceSet(weightKg = 60.0, reps = 8), VoiceSetParser.parse("8 com 60"))
        assertEquals(VoiceSet(weightKg = 22.5, reps = 10), VoiceSetParser.parse("dez com 22,5 quilos"))
        assertEquals(
            VoiceSet(weightKg = 80.0, reps = 7, feeling = Feeling.HARD),
            VoiceSetParser.parse("Última série, 7 com 80, foi difícil")
        )
        assertEquals(
            VoiceSet(exercise = "leg press", weightKg = 80.0, reps = 10),
            VoiceSetParser.parse("Leg press, 10 com 80 quilos")
        )
        assertEquals(VoiceSet(reps = 6), VoiceSetParser.parse("mais 6 repetições"))
    }

    @Test
    fun shortFormDoesNotOverrideWhatWasSaidWithUnits() {
        assertEquals(
            VoiceSet(weightKg = 15.0, reps = 12, sets = 3),
            VoiceSetParser.parse("3 séries de 12 com 15 quilos")
        )
        // Continua sem adivinhar um número sozinho
        assertEquals(VoiceSet(exercise = "supino"), VoiceSetParser.parse("supino 80"))
    }
}
