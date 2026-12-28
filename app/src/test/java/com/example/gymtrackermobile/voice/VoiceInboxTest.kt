package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.data.remote.BridgeApi
import com.example.gymtrackermobile.data.remote.BridgeReading
import com.example.gymtrackermobile.data.remote.BridgeRecord
import com.example.gymtrackermobile.data.remote.BridgeState
import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.model.WorkoutSetEntity
import com.example.gymtrackermobile.progress.WeightAdvisor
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
        val messages = mutableListOf<String?>()
        var offline = false

        override suspend fun pending() = open.toList()
        override suspend fun sendReading(id: String, reading: BridgeReading) {
            readings[id] = reading
        }
        override suspend fun sendState(id: String, state: BridgeState) {
            if (offline) throw IOException("sem rede")
            states += id to state.estado
            messages += state.mensagem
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
            for (n in 1..set.sets) sets += WorkoutSetEntity(
                voiceSetId(recordId, n), "w1", set.exerciseId, set.exerciseName,
                (sets.filter { it.exerciseId == set.exerciseId }.maxOfOrNull { it.setNumber } ?: 0) + 1,
                set.weightKg, set.reps, set.recordedAt + n - 1, set.feeling
            )
            return VoiceSaveStatus.SAVED
        }
        val sets = mutableListOf<WorkoutSetEntity>()
        override suspend fun progress() = WorkoutProgress.of(sets)
        override suspend fun advice(exerciseId: String) =
            WeightAdvisor.advise(listOf(sets.filter { it.exerciseId == exerciseId }))
    }

    private val bridge = FakeBridge()
    private val store = FakeStore()
    private val inbox = VoiceInbox(bridge, store, listOf(legPress))

    private fun hear(id: String, text: String, at: Long = 0L) {
        bridge.open += BridgeRecord(id, text, at)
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
        assertEquals(ConfirmedVoiceSet("Leg_Press", "Leg Press", 22.5, 3, 12, Feeling.EASY, 0L), store.saved["r1"])
        assertEquals(listOf("r1" to "confirmado"), bridge.states)
        assertTrue(inbox.drafts.isEmpty())
    }

    @Test
    fun incompleteRecordCannotBeConfirmedUntilFilled() = runBlocking {
        hear("r1", "Prensa de pernas, 3 séries de 12")
        inbox.refresh()

        assertEquals(listOf(VoiceField.WEIGHT), inbox.drafts.single().missing)
        assertEquals(BridgeReading("Leg Press, 3x12. Falta: peso.", false), bridge.readings["r1"])
        assertNull(inbox.confirm("r1"))
        assertTrue(store.saved.isEmpty())

        inbox.edit("r1") { it.copy(weightText = "80,5") }
        inbox.refresh() // a pergunta seguinte à ponte não pode apagar o que foi escrito
        assertEquals(VoiceSaveStatus.SAVED, inbox.confirm("r1"))
        assertEquals(80.5, store.saved.getValue("r1").weightKg, 0.001)
        assertNull(store.saved.getValue("r1").feeling)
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

    private val minute = 60_000L

    @Test
    fun tiredSetsStayInTheSameExercise() = runBlocking {
        hear("r1", "Leg press, 10 com 80 quilos", 0L)
        inbox.refresh()
        inbox.confirm("r1")
        hear("r2", "10 com 80", 2 * minute)
        inbox.refresh()
        assertEquals("Leg Press, série 2, 10 reps, 80 kg. Confirma na app.", bridge.readings.getValue("r2").resumo)
        inbox.confirm("r2")
        hear("r3", "mais 7 repetições", 5 * minute)
        inbox.refresh()
        assertEquals(
            setOf(VoiceField.EXERCISE, VoiceField.WEIGHT, VoiceField.SETS), inbox.drafts.single().suggested
        )
        inbox.confirm("r3")

        assertEquals(listOf(10, 10, 7), store.sets.map { it.reps })
        assertEquals(listOf(1, 2, 3), store.sets.map { it.setNumber })
        assertTrue(store.sets.all { it.exerciseId == "Leg_Press" && it.weightKg == 80.0 })
    }

    @Test
    fun pendingCardsFollowEachOther() = runBlocking {
        // Chegam fora de ordem, mas conta a hora a que foram ditos
        hear("r2", "8 com 80", 2 * minute)
        hear("r1", "Leg press, 10 com 80", 0L)
        inbox.refresh()

        assertEquals(listOf("r1", "r2"), inbox.drafts.map { it.recordId })
        assertEquals(listOf(1, 2), inbox.drafts.map { it.firstSetNumber })
        assertEquals("Leg Press", inbox.drafts[1].exercise?.name)
        assertTrue(store.saved.isEmpty())

        // Sem o primeiro, o segundo deixa de ter de onde herdar
        inbox.discard("r1")
        assertNull(inbox.drafts.single().exercise)
        assertEquals(listOf(VoiceField.EXERCISE), inbox.drafts.single().missing)
    }

    @Test
    fun repeatedRecordDoesNotCountAsAnotherSet() = runBlocking {
        hear("r1", "Leg press, 10 com 80 quilos", 0L)
        inbox.refresh()
        bridge.offline = true
        inbox.confirm("r1")
        bridge.offline = false
        hear("r2", "8 com 80", minute)
        inbox.refresh()

        assertEquals("r2", inbox.drafts.single().recordId)
        assertEquals(2, inbox.drafts.single().firstSetNumber)
        assertEquals(1, store.sets.size)
    }

    @Test
    fun questionIsAnsweredWithoutCardOrSet() = runBlocking {
        hear("r1", "Leg press, 10 com 80 quilos, foi fácil", 0L)
        inbox.refresh()
        inbox.confirm("r1")
        hear("p1", "Que peso uso no leg press?", minute)
        inbox.refresh()

        assertEquals(BridgeReading("Leg Press: experimenta 82,5 kg.", true), bridge.readings["p1"])
        assertEquals("Da última vez, 80 kg foi fácil.", bridge.messages.last())
        assertEquals("p1" to "rejeitado", bridge.states.last())
        assertTrue(inbox.drafts.isEmpty())
        assertEquals(1, store.sets.size)
    }

    @Test
    fun questionThatCannotBeAnsweredDoesNotInventAWeight() = runBlocking {
        hear("p1", "Que peso uso no leg press?")
        hear("p2", "Que peso devo usar?")
        inbox.refresh()
        assertEquals(BridgeReading("Leg Press: sem sugestão.", false), bridge.readings["p1"])
        assertEquals(BridgeReading("Não sei qual é o exercício.", false), bridge.readings["p2"])
        assertTrue(bridge.open.isEmpty())
    }

    @Test
    fun setIdsAreStableAndDistinct() {
        assertEquals(voiceSetId("r1", 1), voiceSetId("r1", 1))
        assertNotEquals(voiceSetId("r1", 1), voiceSetId("r1", 2))
        assertFalse(voiceSetId("r1", 1) == voiceSetId("r2", 1))
    }
}
