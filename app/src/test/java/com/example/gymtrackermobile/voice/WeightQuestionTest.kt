package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.progress.WeightAdvice
import com.example.gymtrackermobile.progress.WeightDecision
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class WeightQuestionTest {

    @Test
    fun findsTheExerciseAsked() {
        assertEquals("leg press", asked("Que peso uso no leg press?"))
        assertEquals("leg press", asked("Qual é o peso para o leg press hoje?"))
        assertEquals("curl martelo", asked("Quantos quilos devo pôr no curl martelo?"))
        assertEquals("agachamento", asked("Quanto ponho no agachamento?"))
        assertEquals("", asked("Que peso uso agora?"))
    }

    // Os nomes chegam sem acentos; as palavras de ligação são ignoradas ao procurar o exercício.
    private fun asked(text: String) =
        WeightQuestion.exerciseIn(text)?.split(" ")?.filter { it !in setOf("o", "no", "na", "a") }?.joinToString(" ")

    @Test
    fun aRecordIsNeverTakenForAQuestion() {
        listOf(
            "Leg press, 10 repetições com 80 quilos, foi difícil.", "8 com 80, foi difícil",
            "Que peso pesado, leg press 8 com 80 quilos", "Peso morto, foi bom", "Leg press.", ""
        ).forEach { assertNull(it, WeightQuestion.exerciseIn(it)) }
    }

    private fun exercise(name: String) =
        ExerciseEntity(name, name, null, null, null, emptyList(), emptyList(), emptyList(), emptyList())

    private val bar = exercise("Barbell Bench Press - Medium Grip")
    private val dumbbell = exercise("Dumbbell Bench Press")
    private val none = WeightAdvice(WeightDecision.NO_DATA, null, "sem dados")
    private val hold = WeightAdvice(WeightDecision.HOLD, 50.0, "foi bom")

    @Test
    fun ambiguousNameOnlyWorksIfASingleOneHasRecords() = runBlocking {
        val catalog = listOf(bar, dumbbell)
        val one = WeightQuestion.answer("supino", catalog) { if (it == bar.id) hold else none }
        assertEquals("Barbell Bench Press - Medium Grip: mantém 50 kg.", one.headline)
        assertFalse(WeightQuestion.answer("supino", catalog) { hold }.known)
        assertFalse(WeightQuestion.answer("supino", catalog) { none }.known)
    }
}
