package com.example.gymtrackermobile.data.remote

import com.example.gymtrackermobile.BuildConfig
import com.example.gymtrackermobile.model.WorkoutWithSets
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

interface RemoteDataSource {
    suspend fun syncWorkout(userId: String, workoutWithSets: WorkoutWithSets): Result<Unit>
    suspend fun markWorkoutDeleted(userId: String, workoutId: String, deletedAt: Long): Result<Unit>
    suspend fun syncFavorite(userId: String, exerciseId: String, isFavorite: Boolean): Result<Unit>
    fun observeRemoteWorkouts(userId: String): Flow<List<WorkoutWithSets>>
    fun observeRemoteFavorites(userId: String): Flow<List<String>>
}

fun defaultRemoteDataSource(): RemoteDataSource =
    if (BuildConfig.DEMO) NoRemoteDataSource else FirestoreRemoteDataSource()

/** Na demonstração não há servidor: os treinos ficam no aparelho, marcados como por enviar. */
object NoRemoteDataSource : RemoteDataSource {
    private val notSent = Result.failure<Unit>(UnsupportedOperationException("Demonstração sem servidor."))

    override suspend fun syncWorkout(userId: String, workoutWithSets: WorkoutWithSets) = notSent
    override suspend fun markWorkoutDeleted(userId: String, workoutId: String, deletedAt: Long) = notSent
    override suspend fun syncFavorite(userId: String, exerciseId: String, isFavorite: Boolean) = notSent
    override fun observeRemoteWorkouts(userId: String): Flow<List<WorkoutWithSets>> = emptyFlow()
    override fun observeRemoteFavorites(userId: String): Flow<List<String>> = emptyFlow()
}
