package com.example.gymtrackermobile.ui.navigation


object Routes {
    const val LOGIN = "login"
    const val HOME = "home"

    const val CATALOG = "catalog"

    const val VOICE = "voice"

    const val WORKOUTS = "workouts"
    const val WORKOUT_EDITOR = "workout_editor/{workoutId}?exerciseIds={exerciseIds}"

    const val WORKOUT_REPORT = "workout_report/{workoutId}"

    fun workoutReport(workoutId: String): String = "workout_report/$workoutId"

    fun workoutEditor(workoutId: String, exerciseIds: List<String> = emptyList()): String {
        return if (exerciseIds.isEmpty()) {
            "workout_editor/$workoutId"
        } else {
            "workout_editor/$workoutId?exerciseIds=${exerciseIds.joinToString(",")}"
        }
    }
}