package com.example.gymtrackermobile.data.local

import com.example.gymtrackermobile.voice.ConfirmedVoiceSet
import com.example.gymtrackermobile.voice.VoiceSaveStatus
import com.example.gymtrackermobile.voice.VoiceStore

class RoomVoiceStore(
    private val dao: WorkoutDao,
    private val userId: String,
    private val newWorkoutName: String,
    private val onSaved: suspend (workoutId: String) -> Unit = {}
) : VoiceStore {

    override suspend fun isSaved(recordId: String): Boolean = dao.isVoiceRecordSaved(recordId)

    override suspend fun save(recordId: String, set: ConfirmedVoiceSet): VoiceSaveStatus {
        check(userId.isNotBlank()) { "Sessão inválida." }
        val result = dao.saveVoiceRecord(recordId, set, userId, newWorkoutName, System.currentTimeMillis())
        if (result.status == VoiceSaveStatus.SAVED) result.workoutId?.let { onSaved(it) }
        return result.status
    }
}
