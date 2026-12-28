package com.example.gymtrackermobile.progress

import com.example.gymtrackermobile.model.WorkoutSetEntity
import com.example.gymtrackermobile.voice.Feeling
import com.example.gymtrackermobile.voice.VoiceDraft.Companion.formatKg

enum class WeightDecision { UP, HOLD, DOWN, STOP, NO_DATA }

/** weightKg só vem preenchido quando há base para propor um peso. reason explica sempre porquê. */
data class WeightAdvice(val decision: WeightDecision, val weightKg: Double?, val reason: String)

/**
 * Propõe o peso para a próxima vez, a partir das últimas sessões de um exercício.
 * São regras fixas, para se poder explicar cada resposta. É sempre o utilizador que decide.
 */
object WeightAdvisor {

    const val STEP_KG = 2.5
    const val SMALL_STEP_KG = 1.0
    /** Até este peso, 2,5 kg seria um salto grande demais. */
    const val SMALL_WEIGHT_KG = 10.0
    /** Perder tantas repetições entre a primeira e a última série conta como difícil. */
    const val REPS_DROP = 3

    /** sessions: as séries deste exercício em cada treino, do mais recente para o mais antigo. */
    fun advise(sessions: List<List<WorkoutSetEntity>>): WeightAdvice {
        val last = sessions.firstOrNull { it.isNotEmpty() }
        if (last != null && last.any { it.feeling == Feeling.PAIN }) return WeightAdvice(
            WeightDecision.STOP, null,
            "Tiveste dor da última vez. Para este exercício e, se a dor continuar, procura ajuda."
        )
        // Um peso a 0 está por preencher ou é o peso do corpo: não há nada para subir ou descer.
        val efforts = sessions.mapNotNull(Effort::of)
        val effort = efforts.firstOrNull()
            ?: return WeightAdvice(WeightDecision.NO_DATA, null, "Ainda não tenho séries com peso deste exercício.")

        val weight = effort.weightKg
        val step = if (weight <= SMALL_WEIGHT_KG) SMALL_STEP_KG else STEP_KG
        val lastTime = "Da última vez, ${formatKg(weight)} kg"
        return when {
            effort.wasHard && efforts.getOrNull(1)?.wasHard == true && weight > step ->
                WeightAdvice(WeightDecision.DOWN, weight - step, "Foi difícil nas duas últimas vezes.")
            effort.feeling == Feeling.HARD ->
                WeightAdvice(WeightDecision.HOLD, weight, "$lastTime foi difícil.")
            effort.wasHard ->
                WeightAdvice(WeightDecision.HOLD, weight, "$lastTime: perdeste ${effort.repsLost} repetições até ao fim.")
            effort.feeling == Feeling.EASY && effort.repsLost <= 0 ->
                WeightAdvice(WeightDecision.UP, weight + step, "$lastTime foi fácil.")
            effort.feeling == Feeling.EASY ->
                WeightAdvice(WeightDecision.HOLD, weight, "$lastTime foi fácil, mas fizeste menos repetições no fim.")
            effort.feeling == Feeling.GOOD ->
                WeightAdvice(WeightDecision.HOLD, weight, "$lastTime foi bom.")
            else -> WeightAdvice(WeightDecision.HOLD, weight, "$lastTime, sem dizeres como correu.")
        }
    }

    /** O que conta de uma sessão: as séries com o peso mais alto. As de aquecimento ficam de fora. */
    private data class Effort(val weightKg: Double, val repsLost: Int, val feeling: Feeling?) {
        val wasHard get() = feeling == Feeling.HARD || repsLost >= REPS_DROP

        companion object {
            fun of(sets: List<WorkoutSetEntity>): Effort? {
                val top = sets.maxOfOrNull { it.weightKg }?.takeIf { it > 0.0 } ?: return null
                val work = sets.filter { it.weightKg == top }.sortedWith(compareBy({ it.setNumber }, { it.createdAt }))
                return Effort(top, work.first().reps - work.last().reps, work.mapNotNull { it.feeling }.lastOrNull())
            }
        }
    }
}
