package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.data.remote.BridgeApi
import com.example.gymtrackermobile.data.remote.BridgeReading
import com.example.gymtrackermobile.data.remote.BridgeRecord
import com.example.gymtrackermobile.data.remote.BridgeState
import com.example.gymtrackermobile.model.ExerciseEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class VoiceInboxTest {

    private val legPress =
        ExerciseEntity("Leg_Press", "Leg Press", null, null, null, emptyList(), emptyList(), emptyList(), emptyList())

    private class FakeBridge : BridgeApi {
        val open = mutableListOf<BridgeRecord>()
        val readings = mutableMapOf<String, BridgeReading>()
        val states = mutableListOf<Pair<String, String>>()
        var offline = false

        override suspend fun pending() = open.toList()
        override suspend fun sendReading(id: String, reading: BridgeReading) {
            readings[id] = reading
        }
        override suspend fun sendState(id: String, state: BridgeState) {
            if (offline) throw IOException("sem rede")
            states += id to state.estado
            open.removeAll { it.id == id }
        }
    }

    private class FakeStore : VoiceStore {
        val saved = mutableMapOf<String, ConfirmedVoiceSet>()
        var full = false
        override suspend fun isSaved(recordId: String) = recordId in saved
        override suspend fun save(recordId: String, set: ConfirmedVoiceSet): VoiceSaveStatus {
            if (full) return VoiceSaveStatus.WORKOUT_FULL
            check(saved.put(recordId, set) == null) { "gravado duas vezes" }
            return VoiceSaveStatus.SAVED
        }
    }

    private val bridge = FakeBridge()
    private val store = FakeStore()
    private val inbox = VoiceInbox(bridge, store, listOf(legPress))

    private fun hear(id: String, text: String) {
        bridge.open += BridgeRecord(id, text, 0L)
    }

    private val complete = "Prensa de pernas, 3 séries de 12 com 22,5 quilos, foi fácil"

    @Test
    fun completeRecordIsOnlySavedAfterConfirming() = runBlocking {
        hear("r1", complete)
        inbox.refresh()

        assertTrue(store.saved.isEmpty())
        assertEquals(
            BridgeReading("Leg Press, 3x12, 22,5 kg, fácil. Confirma na app.", true),
            bridge.readings["r1"]
        )

        assertEquals(VoiceSaveStatus.SAVED, inbox.confirm("r1"))
        assertEquals(ConfirmedVoiceSet("Leg_Press", "Leg Press", 22.5, 3, 12, Feeling.EASY), store.saved["r1"])
        assertEquals(listOf("r1" to "confirmado"), bridge.states)
        assertTrue(inbox.drafts.isEmpty())
    }

    @Test
    fun incompleteRecordCannotBeConfirmedUntilFilled() = runBlocking {
        hear("r1", "Prensa de pernas, 3 séries de 12")
        inbox.refresh()

        assertEquals(listOf(VoiceField.WEIGHT, VoiceField.FEELING), inbox.drafts.single().missing)
        assertEquals(BridgeReading("Leg Press, 3x12. Falta: peso, sensação.", false), bridge.readings["r1"])
        assertNull(inbox.confirm("r1"))
        assertTrue(store.saved.isEmpty())

        inbox.edit("r1") { it.copy(weightText = "80,5", feeling = Feeling.HARD) }
        inbox.refresh() // a pergunta seguinte à ponte não pode apagar o que foi escrito
        assertEquals(VoiceSaveStatus.SAVED, inbox.confirm("r1"))
        assertEquals(80.5, store.saved.getValue("r1").weightKg, 0.001)
    }

    @Test
    fun valuesOutsideTheLimitsCountAsMissing() = runBlocking {
        hear("r1", complete)
        inbox.refresh()
        inbox.edit("r1") { it.copy(weightText = "1001", setsText = "0", repsText = "abc") }
        assertEquals(listOf(VoiceField.WEIGHT, VoiceField.SETS, VoiceField.REPS), inbox.drafts.single().missing)
        assertNull(inbox.confirm("r1"))
    }

    @Test
    fun recordThatComesBackAfterAFailedNoticeIsNotAskedOrSavedAgain() = runBlocking {
        hear("r1", complete)
        inbox.refresh()
        bridge.offline = true
        assertEquals(VoiceSaveStatus.SAVED, inbox.confirm("r1"))
        assertTrue(bridge.states.isEmpty())

        // A app reiniciou e a ponte ainda tem o registo como pendente
        bridge.offline = false
        val restarted = VoiceInbox(bridge, store, listOf(legPress))
        restarted.refresh()

        assertTrue(restarted.drafts.isEmpty())
        assertEquals(listOf("r1" to "confirmado"), bridge.states)
        assertEquals(1, store.saved.size)
    }

    @Test
    fun discardedRecordIsNeverSaved() = runBlocking {
        hear("r1", complete)
        inbox.refresh()
        inbox.discard("r1")
        inbox.refresh()

        assertEquals(listOf("r1" to "rejeitado"), bridge.states)
        assertTrue(store.saved.isEmpty())
        assertTrue(inbox.drafts.isEmpty())
    }

    @Test
    fun fullWorkoutKeepsTheCard() = runBlocking {
        hear("r1", complete)
        inbox.refresh()
        store.full = true
        assertEquals(VoiceSaveStatus.WORKOUT_FULL, inbox.confirm("r1"))
        assertEquals(1, inbox.drafts.size)
        assertTrue(bridge.states.isEmpty())
    }

    @Test
    fun setIdsAreStableAndDistinct() {
        assertEquals(voiceSetId("r1", 1), voiceSetId("r1", 1))
        assertNotEquals(voiceSetId("r1", 1), voiceSetId("r1", 2))
        assertFalse(voiceSetId("r1", 1) == voiceSetId("r2", 1))
    }
}
