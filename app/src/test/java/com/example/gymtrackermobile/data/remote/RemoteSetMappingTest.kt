package com.example.gymtrackermobile.data.remote

import com.example.gymtrackermobile.model.WorkoutSetEntity
import com.example.gymtrackermobile.voice.Feeling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteSetMappingTest {

    private val set = WorkoutSetEntity("s1", "w1", "e1", "Leg Press", 2, 80.0, 10, 100L, Feeling.HARD)

    // O Firestore devolve os inteiros como Long
    private fun fromServer(set: WorkoutSetEntity) =
        set.toRemoteMap().mapValues { (_, value) -> if (value is Int) value.toLong() else value }

    @Test
    fun feelingSurvivesTheRoundTrip() {
        assertEquals(set, remoteMapToSet(fromServer(set), "w1", 0L))
    }

    @Test
    fun oldDocumentsWithoutFeelingAreStillRead() {
        val old = fromServer(set) - "feeling"
        assertEquals(set.copy(feeling = null), remoteMapToSet(old, "w1", 0L))
    }

    @Test
    fun unknownFeelingIsIgnored() {
        assertNull(remoteMapToSet(fromServer(set) + ("feeling" to "OUTRA"), "w1", 0L)?.feeling)
    }
}
