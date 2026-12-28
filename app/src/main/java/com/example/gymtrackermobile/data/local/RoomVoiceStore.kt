package com.example.gymtrackermobile.data.local

import com.example.gymtrackermobile.progress.WeightAdvice
import com.example.gymtrackermobile.progress.WeightAdvisor
import com.example.gymtrackermobile.progress.sessions
import com.example.gymtrackermobile.progress.setsOf
import com.example.gymtrackermobile.voice.ConfirmedVoiceSet
import com.example.gymtrackermobile.voice.VoiceSaveStatus
import com.example.gymtrackermobile.voice.VoiceStore
import com.example.gymtrackermobile.voice.WorkoutProgress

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

    override suspend fun progress(): WorkoutProgress =
        WorkoutProgress.of(dao.findInProgress(userId)?.let { dao.getSets(it.id) }.orEmpty())

    override suspend fun advice(exerciseId: String): WeightAdvice =
        WeightAdvisor.advise(dao.getAllWithSets(userId).sessions().setsOf(exerciseId))
}
