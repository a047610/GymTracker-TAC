package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.progress.WeightAdvice
import com.example.gymtrackermobile.progress.WeightDecision
import com.example.gymtrackermobile.voice.VoiceDraft.Companion.formatKg

/** Resposta em dois textos curtos: a placa mostra um de cada vez. */
data class WeightAnswer(val headline: String, val reason: String, val known: Boolean)

/** "Que peso uso no leg press?" é uma pergunta: responde-se na placa e não cria nenhuma série. */
object WeightQuestion {

    private val QUESTION = Regex(
        """\b(?:(?:que|quanto|qual)(?: e)?(?: o)? peso|quantos (?:kg|quilos?|kilos?)|quanto (?=(?:uso|ponho|meto|levanto|pego)\b))"""
    )
    private val EXTRA = setOf(
        "uso", "usar", "devo", "ponho", "por", "meto", "meter", "levanto", "levantar", "pego", "pegar", "e", "que",
        "experimento", "experimentar", "fazer", "faco", "para", "proximo", "proxima", "vez", "agora", "hoje", "eu"
    )

    /** O exercício perguntado, "" se não foi dito, ou null se a frase não é uma pergunta. */
    fun exerciseIn(text: String): String? {
        val said = VoiceSetParser.normalize(text)
        // Uma frase com números é um registo: nunca pode ser fechada como pergunta e perder-se.
        if (said.any(Char::isDigit)) return null
        val match = QUESTION.find(said) ?: return null
        return said.removeRange(match.range).split(" ")
            .filter { it.isNotEmpty() && it !in EXTRA }
            .joinToString(" ")
    }

    suspend fun answer(
        spoken: String,
        catalog: List<ExerciseEntity>,
        adviceFor: suspend (exerciseId: String) -> WeightAdvice
    ): WeightAnswer {
        val match = ExerciseMatcher.match(spoken, catalog)
        // Nome ambíguo ("supino"): só serve se houver registos de um único dos exercícios possíveis.
        val exercise = match.chosen
            ?: match.candidates.filter { adviceFor(it.id).decision != WeightDecision.NO_DATA }.singleOrNull()
            ?: return WeightAnswer("Não sei qual é o exercício.", "Pergunta outra vez com o nome completo.", false)
        val advice = adviceFor(exercise.id)
        val weight = advice.weightKg?.let(::formatKg)
        val headline = when (advice.decision) {
            WeightDecision.UP -> "${exercise.name}: experimenta $weight kg."
            WeightDecision.HOLD -> "${exercise.name}: mantém $weight kg."
            WeightDecision.DOWN -> "${exercise.name}: desce para $weight kg."
            WeightDecision.STOP -> "${exercise.name}: não faças."
            WeightDecision.NO_DATA -> "${exercise.name}: sem sugestão."
        }
        return WeightAnswer(headline, advice.reason, weight != null)
    }
}
