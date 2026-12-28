package com.example.gymtrackermobile.data.local

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.gymtrackermobile.model.WorkoutEntity
import com.example.gymtrackermobile.model.WorkoutLimits
import com.example.gymtrackermobile.model.WorkoutSetEntity
import com.example.gymtrackermobile.voice.ConfirmedVoiceSet
import com.example.gymtrackermobile.voice.Feeling
import com.example.gymtrackermobile.voice.VoiceSaveStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: WorkoutDao

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        dao = db.workoutDao()
    }

    @After
    fun tearDown() = db.close()

    private fun workout(id: String, userId: String = "u1") =
        WorkoutEntity(id = id, userId = userId, name = "Treino $id", createdAt = 100L)

    private fun set(id: String, workoutId: String, weight: Double, reps: Int) = WorkoutSetEntity(
        id = id,
        workoutId = workoutId,
        exerciseId = "e1",
        exerciseName = "Supino",
        setNumber = 1,
        weightKg = weight,
        reps = reps,
        createdAt = 100L
    )

    @Test
    fun usersOnlySeeTheirOwnWorkouts() = runBlocking {
        dao.saveWorkoutWithSets(workout("a", "u1"), emptyList())
        dao.saveWorkoutWithSets(workout("b", "u2"), emptyList())

        assertEquals(listOf("a"), dao.observeSummaries("u1").first().map { it.id })
        assertEquals(listOf("b"), dao.observeSummaries("u2").first().map { it.id })
    }

    @Test
    fun summaryAddsUpVolume() = runBlocking {
        dao.saveWorkoutWithSets(
            workout("a"),
            listOf(set("s1", "a", 80.0, 10), set("s2", "a", 60.0, 12))
        )

        val summary = dao.observeSummaries("u1").first().single()
        assertEquals(1520.0, summary.totalVolume, 0.001)
        assertEquals(2, summary.setCount)
    }

    @Test
    fun deletedWorkoutIsHiddenButStillPending() = runBlocking {
        dao.saveWorkoutWithSets(workout("a"), emptyList())
        dao.markDeleted("a", "u1", 200L)

        assertTrue(dao.observeSummaries("u1").first().isEmpty())
        assertNotNull(dao.findIncludingDeleted("a", "u1")?.deletedAt)
        assertEquals(1, dao.getPendingWithSets("u1").size)
    }

    @Test
    fun markSyncedIgnoresWorkoutChangedMeanwhile() = runBlocking {
        dao.saveWorkoutWithSets(workout("a"), emptyList())
        dao.startWorkout("a", "u1", 200L)

        // Resposta do envio antigo (updatedAt = 100): ainda falta enviar a mudança de 200
        dao.markSynced("a", "u1", 100L)
        assertEquals(1, dao.getPendingWithSets("u1").size)

        dao.markSynced("a", "u1", 200L)
        assertTrue(dao.getPendingWithSets("u1").isEmpty())
    }

    private val spoken = ConfirmedVoiceSet("e1", "Supino", 80.0, 3, 10, Feeling.GOOD, 400L)

    private suspend fun saveVoice(recordId: String, now: Long = 500L) =
        dao.saveVoiceRecord(recordId, spoken, "u1", "Treino por voz", now)

    @Test
    fun voiceRecordStartsAWorkoutWhenThereIsNone() = runBlocking {
        dao.saveWorkoutWithSets(workout("rascunho"), emptyList())

        assertEquals(VoiceSaveStatus.SAVED, saveVoice("r1").status)

        val saved = dao.getAllWithSets("u1").single { it.workout.name == "Treino por voz" }
        assertEquals(400L, saved.workout.startedAt)
        assertEquals(listOf(400L, 401L, 402L), saved.sets.map { it.createdAt }.sorted())
        assertTrue(saved.workout.needsSync)
        assertEquals(listOf(1, 2, 3), saved.sets.map { it.setNumber }.sorted())
        assertTrue(saved.sets.all { it.feeling == Feeling.GOOD && it.weightKg == 80.0 && it.reps == 10 })
    }

    @Test
    fun voiceRecordJoinsTheWorkoutInProgress() = runBlocking {
        dao.saveFromRemote(workout("a").copy(startedAt = 100L), listOf(set("s1", "a", 60.0, 12)))

        saveVoice("r1")

        val saved = dao.getAllWithSets("u1").single()
        assertEquals("a", saved.workout.id)
        assertEquals(listOf(1, 2, 3, 4), saved.sets.map { it.setNumber }.sorted())
        assertTrue(saved.workout.needsSync)
    }

    @Test
    fun repeatedVoiceRecordIsNotDuplicated() = runBlocking {
        saveVoice("r1")
        assertEquals(VoiceSaveStatus.ALREADY_SAVED, saveVoice("r1", now = 900L).status)
        assertEquals(3, dao.getAllWithSets("u1").single().sets.size)

        // Nem mesmo depois de o treino ser concluído
        dao.finishWorkout(dao.getAllWithSets("u1").single().workout.id, "u1", 950L)
        assertEquals(VoiceSaveStatus.ALREADY_SAVED, saveVoice("r1", now = 1000L).status)
        assertEquals(1, dao.getAllWithSets("u1").size)
    }

    @Test
    fun voiceRecordDoesNotExceedTheWorkoutLimit() = runBlocking {
        val almostFull = (1..WorkoutLimits.MAX_SETS_PER_WORKOUT - 2).map { set("s$it", "a", 60.0, 12) }
        dao.saveWorkoutWithSets(workout("a").copy(startedAt = 100L), almostFull)

        assertEquals(VoiceSaveStatus.WORKOUT_FULL, saveVoice("r1").status)
        assertEquals(almostFull.size, dao.countSets("a"))
    }

    @Test
    fun workoutFromRemoteIsNotPending() = runBlocking {
        dao.saveFromRemote(workout("a"), listOf(set("s1", "a", 80.0, 10)))

        assertEquals(1, dao.observeSummaries("u1").first().size)
        assertTrue(dao.getPendingWithSets("u1").isEmpty())
    }
}
