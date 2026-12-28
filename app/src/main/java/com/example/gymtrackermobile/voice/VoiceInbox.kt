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
    suspend fun progress(): WorkoutProgress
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
    private val byId = mutableMapOf<String, VoiceDraft>()
    private var progress = WorkoutProgress()
    private val discarded = mutableSetOf<String>()

    /** Por ordem de criação, que é a ordem em que as séries foram feitas. */
    val drafts: List<VoiceDraft> get() = byId.values.sortedBy { it.createdAt }

    suspend fun refresh() {
        val records = api.pending().filterNot { it.id in discarded }
        byId.keys.retainAll(records.map { it.id }.toSet())
        progress = store.progress()
        for (record in records) {
            when {
                // Já gravado, mas a ponte não chegou a saber: só se repete o aviso.
                store.isSaved(record.id) -> {
                    byId.remove(record.id)
                    sendState(record.id, BridgeState.CONFIRMED)
                }
                // O que o utilizador já editou não é substituído.
                record.id !in byId && record.id !in discarded -> {
                    byId[record.id] =
                        VoiceDraft.from(record.id, record.texto.orEmpty(), record.criadoEm, catalog)
                    updateSuggestions()
                    val draft = byId.getValue(record.id)
                    api.sendReading(record.id, BridgeReading(draft.summary(), draft.missing.isEmpty()))
                }
            }
        }
        updateSuggestions()
    }

    fun edit(recordId: String, change: (VoiceDraft) -> VoiceDraft) {
        byId[recordId]?.let { byId[recordId] = it.edit(change) }
        updateSuggestions()
    }

    /** Mudar, confirmar ou descartar um cartão pode mudar o que se propõe nos seguintes. */
    private fun updateSuggestions() {
        SetGrouping.suggestAll(drafts, progress, catalog).forEach { byId[it.recordId] = it }
    }

    /** Devolve null se ainda faltarem campos. */
    suspend fun confirm(recordId: String): VoiceSaveStatus? {
        val set = byId[recordId]?.toConfirmed() ?: return null
        val status = store.save(recordId, set)
        if (status == VoiceSaveStatus.WORKOUT_FULL) return status
        byId.remove(recordId)
        progress = store.progress()
        updateSuggestions()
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
        updateSuggestions()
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
