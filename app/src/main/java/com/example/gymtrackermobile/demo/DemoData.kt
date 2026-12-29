package com.example.gymtrackermobile.demo

import com.example.gymtrackermobile.data.local.AppDatabase
import com.example.gymtrackermobile.data.repository.AppUser
import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.model.WorkoutEntity
import com.example.gymtrackermobile.model.WorkoutSetEntity
import com.example.gymtrackermobile.model.WorkoutWithSets
import com.example.gymtrackermobile.voice.Feeling

/** Dados inventados da versão de demonstração, que corre sem Firebase, sem conta e sem internet. */
object DemoData {

    val user = AppUser("demo", "Demonstração", "demo@exemplo.pt")

    /** Nomes e ids iguais aos do catálogo verdadeiro. */
    val exercises: List<ExerciseEntity> = listOf(
        exercise("Leg Press", "machine", "quadriceps"),
        exercise("Hammer Curls", "dumbbell", "biceps"),
        exercise("Barbell Bench Press - Medium Grip", "barbell", "chest"),
        exercise("Dumbbell Bench Press", "dumbbell", "chest"),
        exercise("Side Lateral Raise", "dumbbell", "shoulders"),
        exercise("Seated Cable Rows", "cable", "middle back"),
        exercise("Barbell Squat", "barbell", "quadriceps"),
        exercise("Goblet Squat", "kettlebells", "quadriceps"),
        exercise("Romanian Deadlift", "barbell", "hamstrings"),
        exercise("Leg Extensions", "machine", "quadriceps"),
        exercise("Triceps Pushdown", "cable", "triceps"),
        exercise("Pushups", "body only", "chest")
    )

    /** Dois treinos que levam a regra do peso a cada uma das respostas possíveis. */
    fun workouts(now: Long): List<WorkoutWithSets> = listOf(
        workout(
            "demo-1", "Treino de terça", now - 7 * DAY,
            sets("Leg Press", 75.0, Feeling.GOOD, 10, 10),
            sets("Barbell Bench Press - Medium Grip", 52.5, Feeling.HARD, 8, 7, 6),
            sets("Hammer Curls", 9.0, Feeling.EASY, 12, 12)
        ),
        workout(
            "demo-2", "Treino de sábado", now - 3 * DAY,
            sets("Leg Press", 80.0, Feeling.EASY, 10, 10),                              // sobe
            sets("Barbell Bench Press - Medium Grip", 52.5, Feeling.HARD, 8, 6, 5),     // desce
            sets("Hammer Curls", 10.0, Feeling.GOOD, 12, 11),                           // mantém
            sets("Side Lateral Raise", 6.0, Feeling.PAIN, 15)                           // pára
        )
    )

    /** Só carrega uma vez: o que for mudado ou apagado na demonstração fica como está. */
    suspend fun load(database: AppDatabase, now: Long = System.currentTimeMillis()) {
        val workouts = workouts(now)
        if (database.workoutDao().findIncludingDeleted(workouts.first().workout.id, user.uid) != null) return
        database.exerciseDao().insertAll(exercises)
        workouts.forEach { database.workoutDao().saveWorkoutWithSets(it.workout, it.sets) }
    }

    private const val DAY = 24 * 60 * 60 * 1000L

    private fun idOf(name: String) = name.replace(' ', '_')

    private fun exercise(name: String, equipment: String, muscle: String) = ExerciseEntity(
        idOf(name), name, "beginner", equipment, "strength", listOf(muscle), emptyList(), emptyList(), emptyList()
    )

    /** A sensação fica na última série, como quando se diz no fim do exercício. */
    private fun sets(name: String, kg: Double, feeling: Feeling, vararg reps: Int) = reps.mapIndexed { i, count ->
        WorkoutSetEntity(
            "", "", idOf(name), name, i + 1, kg, count, 0L, feeling.takeIf { i == reps.lastIndex }
        )
    }

    private fun workout(id: String, name: String, start: Long, vararg sets: List<WorkoutSetEntity>) = WorkoutWithSets(
        WorkoutEntity(
            id, user.uid, name, createdAt = start, startedAt = start, finishedAt = start + 60 * 60 * 1000L
        ),
        sets.flatMap { it }.mapIndexed { i, set ->
            set.copy(id = "$id-$i", workoutId = id, createdAt = start + i * 3 * 60 * 1000L)
        }
    )
}
