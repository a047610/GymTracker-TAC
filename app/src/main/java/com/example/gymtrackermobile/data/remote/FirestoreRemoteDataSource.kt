package com.example.gymtrackermobile.data.remote

import com.example.gymtrackermobile.model.WorkoutEntity
import com.example.gymtrackermobile.model.WorkoutSetEntity
import com.example.gymtrackermobile.model.WorkoutWithSets
import com.example.gymtrackermobile.voice.Feeling
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestoreSettings
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

internal fun WorkoutSetEntity.toRemoteMap(): Map<String, Any?> = mapOf(
    "id" to id,
    "workoutId" to workoutId,
    "exerciseId" to exerciseId,
    "exerciseName" to exerciseName,
    "setNumber" to setNumber,
    "weightKg" to weightKg,
    "reps" to reps,
    "createdAt" to createdAt,
    "feeling" to feeling?.name
)

/** Os documentos antigos não têm "feeling": fica a null, tal como um valor desconhecido. */
internal fun remoteMapToSet(
    map: Map<String, Any?>,
    workoutId: String,
    defaultCreatedAt: Long
): WorkoutSetEntity? {
    val setId = map["id"] as? String ?: return null
    val exerciseId = map["exerciseId"] as? String ?: return null
    return WorkoutSetEntity(
        id = setId,
        workoutId = workoutId,
        exerciseId = exerciseId,
        exerciseName = map["exerciseName"] as? String ?: "",
        setNumber = (map["setNumber"] as? Long)?.toInt() ?: 1,
        weightKg = (map["weightKg"] as? Number)?.toDouble() ?: 0.0,
        reps = (map["reps"] as? Long)?.toInt() ?: 0,
        createdAt = map["createdAt"] as? Long ?: defaultCreatedAt,
        feeling = Feeling.entries.find { it.name == map["feeling"] }
    )
}

class FirestoreRemoteDataSource(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) : RemoteDataSource {

    init {
        runCatching {
            val settings = firestoreSettings {
                isPersistenceEnabled = true
            }
            firestore.firestoreSettings = settings
        }
    }

    override suspend fun syncWorkout(userId: String, workoutWithSets: WorkoutWithSets): Result<Unit> = runCatching {
        if (userId.isBlank()) return Result.success(Unit)
        val workout = workoutWithSets.workout
        val docRef = firestore.collection("users")
            .document(userId)
            .collection("workouts")
            .document(workout.id)

        val setsData = workoutWithSets.sets.map { it.toRemoteMap() }

        val data = mapOf(
            "id" to workout.id,
            "userId" to workout.userId,
            "name" to workout.name,
            "createdAt" to workout.createdAt,
            "updatedAt" to workout.updatedAt,
            "startedAt" to workout.startedAt,
            "finishedAt" to workout.finishedAt,
            "deletedAt" to workout.deletedAt,
            "sets" to setsData
        )

        docRef.set(data, SetOptions.merge()).await()
    }

    override suspend fun markWorkoutDeleted(userId: String, workoutId: String, deletedAt: Long): Result<Unit> = runCatching {
        if (userId.isBlank()) return Result.success(Unit)
        firestore.collection("users")
            .document(userId)
            .collection("workouts")
            .document(workoutId)
            .update(
                mapOf(
                    "deletedAt" to deletedAt,
                    "updatedAt" to deletedAt
                )
            ).await()
    }

    override suspend fun syncFavorite(userId: String, exerciseId: String, isFavorite: Boolean): Result<Unit> = runCatching {
        if (userId.isBlank()) return Result.success(Unit)
        val docRef = firestore.collection("users")
            .document(userId)
            .collection("favorites")
            .document(exerciseId)

        if (isFavorite) {
            docRef.set(mapOf("exerciseId" to exerciseId, "updatedAt" to System.currentTimeMillis())).await()
        } else {
            docRef.delete().await()
        }
    }

    override fun observeRemoteWorkouts(userId: String): Flow<List<WorkoutWithSets>> = callbackFlow {
        if (userId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val listener = firestore.collection("users")
            .document(userId)
            .collection("workouts")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }

                val list = snapshot.documents.mapNotNull { doc ->
                    val id = doc.getString("id") ?: doc.id
                    val name = doc.getString("name") ?: return@mapNotNull null
                    val createdAt = doc.getLong("createdAt") ?: System.currentTimeMillis()
                    val updatedAt = doc.getLong("updatedAt") ?: createdAt
                    val startedAt = doc.getLong("startedAt")
                    val finishedAt = doc.getLong("finishedAt")
                    val deletedAt = doc.getLong("deletedAt")

                    val workout = WorkoutEntity(
                        id = id,
                        userId = userId,
                        name = name,
                        createdAt = createdAt,
                        updatedAt = updatedAt,
                        startedAt = startedAt,
                        finishedAt = finishedAt,
                        deletedAt = deletedAt,
                        needsSync = false
                    )

                    @Suppress("UNCHECKED_CAST")
                    val rawSets = doc.get("sets") as? List<Map<String, Any?>> ?: emptyList()
                    val sets = rawSets.mapNotNull { remoteMapToSet(it, workoutId = id, defaultCreatedAt = createdAt) }

                    WorkoutWithSets(workout = workout, sets = sets)
                }

                trySend(list)
            }

        awaitClose { listener.remove() }
    }

    override fun observeRemoteFavorites(userId: String): Flow<List<String>> = callbackFlow {
        if (userId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val listener = firestore.collection("users")
            .document(userId)
            .collection("favorites")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }

                val list = snapshot.documents.map { doc -> doc.id }
                trySend(list)
            }

        awaitClose { listener.remove() }
    }
}
