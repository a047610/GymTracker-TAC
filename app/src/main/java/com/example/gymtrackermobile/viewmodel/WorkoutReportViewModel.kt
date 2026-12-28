package com.example.gymtrackermobile.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.gymtrackermobile.data.local.AppDatabase
import com.example.gymtrackermobile.data.repository.AuthRepository
import com.example.gymtrackermobile.data.repository.WorkoutRepository
import com.example.gymtrackermobile.progress.WorkoutReport
import kotlinx.coroutines.flow.Flow

class WorkoutReportViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = WorkoutRepository(AppDatabase.getInstance(application).workoutDao())
    private val userId = AuthRepository().currentUser()?.uid.orEmpty()

    /** Volta a calcular sempre que o treino muda. null se o treino já não existir. */
    fun report(workoutId: String): Flow<WorkoutReport?> = repository.observeReport(workoutId, userId)
}
