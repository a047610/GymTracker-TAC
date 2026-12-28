package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.data.remote.BridgeApi
import com.example.gymtrackermobile.data.remote.BridgeReading
import com.example.gymtrackermobile.data.remote.BridgeState
import com.example.gymtrackermobile.model.ExerciseEntity
import retrofit2.HttpException
import java.io.IOException
import java.util.UUID

enum class VoiceSaveStatus { SAVED, ALREADY_SAVED, WORKOUT_FULL }

interface VoiceStore {
    suspend fun isSaved(recordId: String): Boolean
    suspend fun save(recordId: String, set: ConfirmedVoiceSet): VoiceSaveStatus
}

/** O mesmo registo dá sempre os mesmos ids: gravar duas vezes não cria séries a dobrar. */
fun voiceSetId(recordId: String, number: Int): String =
    UUID.nameUUIDFromBytes("$recordId:$number".toByteArray()).toString()

/** Registos vindos da ponte que esperam pela decisão do utilizador. Só confirm() grava. */
class VoiceInbox(
    private val api: BridgeApi,
    private val store: VoiceStore,
    private val catalog: List<ExerciseEntity>
) {
    private val byId = linkedMapOf<String, VoiceDraft>()
    private val discarded = mutableSetOf<String>()

    val drafts: List<VoiceDraft> get() = byId.values.toList()

    suspend fun refresh() {
        val records = api.pending().filterNot { it.id in discarded }
        byId.keys.retainAll(records.map { it.id }.toSet())
        for (record in records) {
            when {
                // Já gravado, mas a ponte não chegou a saber: só se repete o aviso.
                store.isSaved(record.id) -> {
                    byId.remove(record.id)
                    sendState(record.id, BridgeState.CONFIRMED)
                }
                // O que o utilizador já editou não é substituído.
                record.id !in byId && record.id !in discarded -> {
                    val draft = VoiceDraft.from(record.id, record.texto.orEmpty(), catalog)
                    byId[record.id] = draft
                    api.sendReading(record.id, BridgeReading(draft.summary(), draft.missing.isEmpty()))
                }
            }
        }
    }

    fun edit(recordId: String, change: (VoiceDraft) -> VoiceDraft) {
        byId[recordId]?.let { byId[recordId] = change(it) }
    }

    /** Devolve null se ainda faltarem campos. */
    suspend fun confirm(recordId: String): VoiceSaveStatus? {
        val set = byId[recordId]?.toConfirmed() ?: return null
        val status = store.save(recordId, set)
        if (status == VoiceSaveStatus.WORKOUT_FULL) return status
        byId.remove(recordId)
        try {
            sendState(recordId, BridgeState.CONFIRMED)
        } catch (_: IOException) {
            // As séries estão gravadas. O próximo refresh() volta a avisar a ponte.
        } catch (_: HttpException) {
        }
        return status
    }

    suspend fun discard(recordId: String) {
        sendState(recordId, BridgeState.REJECTED)
        discarded += recordId
        byId.remove(recordId)
    }

    private suspend fun sendState(recordId: String, state: String) {
        try {
            api.sendState(recordId, BridgeState(state))
        } catch (e: HttpException) {
            // 409: a ponte já tinha fechado este registo, não há mais nada a dizer-lhe.
            if (e.code() != 409) throw e
        }
    }
}
