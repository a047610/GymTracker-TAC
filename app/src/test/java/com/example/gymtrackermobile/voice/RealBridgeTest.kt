package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.data.remote.BridgeApi
import com.example.gymtrackermobile.data.remote.parseBridgeAddress
import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.progress.WeightAdvisor
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import retrofit2.HttpException

/**
 * Contra uma ponte verdadeira em --demo. Só corre com PONTE_DEMO (endereço) e PONTE_CODIGO
 * (TOKEN_APP), e fica à espera de uma frase nova do simular.py. Não mexe nos registos antigos.
 */
class RealBridgeTest {

    private val address = System.getenv("PONTE_DEMO")
    private val token = System.getenv("PONTE_CODIGO")

    private val legPress =
        ExerciseEntity("Leg_Press", "Leg Press", null, null, null, emptyList(), emptyList(), emptyList(), emptyList())

    private class MemoryStore : VoiceStore {
        val saved = mutableMapOf<String, ConfirmedVoiceSet>()
        override suspend fun isSaved(recordId: String) = recordId in saved
        override suspend fun save(recordId: String, set: ConfirmedVoiceSet): VoiceSaveStatus {
            saved[recordId] = set
            return VoiceSaveStatus.SAVED
        }
        override suspend fun progress() = WorkoutProgress()
        override suspend fun advice(exerciseId: String) = WeightAdvisor.advise(emptyList())
    }

    @Test
    fun newPhraseIsReadConfirmedAndClosed() = runBlocking {
        assumeTrue(address != null && token != null)
        val api = BridgeApi.create(parseBridgeAddress(address!!)!!, token!!)
        val store = MemoryStore()
        val inbox = VoiceInbox(api, store, listOf(legPress))

        inbox.refresh()
        val old = inbox.drafts.map { it.recordId }.toSet()
        val draft = withTimeout(60_000) {
            while (inbox.drafts.all { it.recordId in old }) {
                delay(2_000)
                inbox.refresh()
            }
            inbox.drafts.first { it.recordId !in old }
        }
        assertTrue(draft.missing.isEmpty())

        assertEquals(VoiceSaveStatus.SAVED, inbox.confirm(draft.recordId))
        assertEquals(
            ConfirmedVoiceSet("Leg_Press", "Leg Press", 80.0, 3, 10, Feeling.EASY, draft.createdAt),
            store.saved[draft.recordId]
        )
        assertTrue(api.pending().none { it.id == draft.recordId })
    }

    @Test
    fun wrongTokenIsRefused() = runBlocking {
        assumeTrue(address != null && token != null)
        try {
            BridgeApi.create(parseBridgeAddress(address!!)!!, "errado").pending()
            fail("a ponte aceitou um código errado")
        } catch (e: HttpException) {
            assertEquals(401, e.code())
        }
    }
}
