package com.example.gymtrackermobile.progress

import com.example.gymtrackermobile.model.WorkoutSetEntity
import com.example.gymtrackermobile.progress.WeightDecision.DOWN
import com.example.gymtrackermobile.progress.WeightDecision.HOLD
import com.example.gymtrackermobile.progress.WeightDecision.NO_DATA
import com.example.gymtrackermobile.progress.WeightDecision.STOP
import com.example.gymtrackermobile.progress.WeightDecision.UP
import com.example.gymtrackermobile.voice.Feeling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeightAdvisorTest {

    private fun session(vararg sets: Triple<Double, Int, Feeling?>) = sets.mapIndexed { i, (kg, reps, feeling) ->
        WorkoutSetEntity("s$i", "w", "e", "E", i + 1, kg, reps, i.toLong(), feeling)
    }

    private fun check(decision: WeightDecision, kg: Double?, vararg sessions: List<WorkoutSetEntity>) {
        val advice = WeightAdvisor.advise(sessions.toList())
        assertEquals(decision, advice.decision)
        assertEquals(kg, advice.weightKg)
        assertTrue(advice.reason.isNotBlank())
    }

    private val easy = Feeling.EASY
    private val hard = Feeling.HARD

    @Test
    fun easyWithoutLosingRepsGoesUpOneStep() {
        check(UP, 82.5, session(Triple(80.0, 10, null), Triple(80.0, 10, easy)))
        check(UP, 82.5, session(Triple(80.0, 10, null), Triple(80.0, 12, easy)))
        assertEquals(
            "Da última vez, 80 kg foi fácil.", WeightAdvisor.advise(listOf(session(Triple(80.0, 10, easy)))).reason
        )
    }

    @Test
    fun lightWeightsUseASmallerStep() {
        check(UP, 8.5, session(Triple(7.5, 12, easy)))
        check(UP, 11.0, session(Triple(10.0, 12, easy)))
        check(UP, 13.5, session(Triple(11.0, 12, easy)))
    }

    @Test
    fun easyButWithFewerRepsHolds() {
        check(HOLD, 80.0, session(Triple(80.0, 10, null), Triple(80.0, 9, easy)))
        check(HOLD, 80.0, session(Triple(80.0, 10, null), Triple(80.0, 7, easy)))
    }

    @Test
    fun goodOrNoFeelingHolds() {
        check(HOLD, 80.0, session(Triple(80.0, 10, Feeling.GOOD)))
        check(HOLD, 80.0, session(Triple(80.0, 10, null)))
    }

    @Test
    fun hardOnceHoldsAndTwiceInARowGoesDown() {
        val hardDay = session(Triple(80.0, 8, hard))
        val lostReps = session(Triple(80.0, 10, null), Triple(80.0, 7, null))
        val goodDay = session(Triple(80.0, 10, Feeling.GOOD))
        check(HOLD, 80.0, hardDay)
        check(HOLD, 80.0, lostReps)
        check(HOLD, 80.0, hardDay, goodDay, hardDay)
        check(DOWN, 77.5, hardDay, hardDay)
        check(DOWN, 77.5, lostReps, hardDay)
        check(HOLD, 1.0, session(Triple(1.0, 8, hard)), session(Triple(1.0, 8, hard))) // nunca chega a 0
    }

    @Test
    fun painBeatsEverything() {
        check(STOP, null, session(Triple(80.0, 10, Feeling.PAIN), Triple(80.0, 10, easy)))
        check(STOP, null, session(Triple(0.0, 10, Feeling.PAIN)))
        check(UP, 82.5, session(Triple(80.0, 10, easy)), session(Triple(80.0, 10, Feeling.PAIN)))
    }

    @Test
    fun warmUpSetsDoNotCount() {
        check(UP, 82.5, session(Triple(40.0, 15, easy), Triple(80.0, 10, null), Triple(80.0, 10, easy)))
    }

    @Test
    fun withoutWeightsThereIsNoNumber() {
        check(NO_DATA, null)
        check(NO_DATA, null, session(Triple(0.0, 10, easy)))
        check(UP, 82.5, session(Triple(0.0, 10, null)), session(Triple(80.0, 10, easy)))
        assertNull(WeightAdvisor.advise(emptyList()).weightKg)
    }
}
