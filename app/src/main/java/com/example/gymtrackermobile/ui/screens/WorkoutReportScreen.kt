package com.example.gymtrackermobile.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.gymtrackermobile.R
import com.example.gymtrackermobile.model.WorkoutSetEntity
import com.example.gymtrackermobile.progress.ExerciseReport
import com.example.gymtrackermobile.progress.WeightAdvice
import com.example.gymtrackermobile.progress.WeightDecision
import com.example.gymtrackermobile.ui.components.BackButton
import com.example.gymtrackermobile.viewmodel.WorkoutReportViewModel
import com.example.gymtrackermobile.voice.Feeling
import com.example.gymtrackermobile.voice.VoiceDraft.Companion.formatKg
import java.text.DateFormat
import java.util.Date

@Composable
fun WorkoutReportScreen(
    workoutId: String,
    modifier: Modifier = Modifier,
    viewModel: WorkoutReportViewModel = viewModel()
) {
    val report by remember(workoutId) { viewModel.report(workoutId) }.collectAsStateWithLifecycle(null)

    Column(
        modifier = modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton()
            Text(
                text = stringResource(R.string.report_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.height(12.dp))

        report?.let { current ->
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
                item {
                    Text(current.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        stringResource(R.string.report_date_volume, formatDate(current.date), formatVolume(current.volume)),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                items(current.exercises, key = { it.exerciseId }) { ExerciseCard(it) }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun ExerciseCard(exercise: ExerciseReport) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(exercise.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            exercise.sets.forEach { set ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.report_set, set.setNumber, repsAndWeight(set)))
                    set.feeling?.let { Text(stringResource(feelingLabel(it))) }
                }
            }
            HorizontalDivider()
            Text(
                stringResource(R.string.report_best_volume, repsAndWeight(exercise.best), formatVolume(exercise.volume)),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                exercise.previous?.let {
                    stringResource(
                        R.string.report_previous, formatDate(it.date), repsAndWeight(it.best), formatVolume(it.volume)
                    )
                } ?: stringResource(R.string.report_no_previous),
                style = MaterialTheme.typography.bodySmall
            )
            exercise.advice?.let { Advice(it) }
        }
    }
}

@Composable
private fun Advice(advice: WeightAdvice) {
    val weight = advice.weightKg?.let(::formatKg).orEmpty()
    val title = when (advice.decision) {
        WeightDecision.UP -> stringResource(R.string.report_advice_up, weight)
        WeightDecision.HOLD -> stringResource(R.string.report_advice_hold, weight)
        WeightDecision.DOWN -> stringResource(R.string.report_advice_down, weight)
        WeightDecision.STOP -> stringResource(R.string.report_advice_stop)
        WeightDecision.NO_DATA -> stringResource(R.string.report_advice_none)
    }
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = if (advice.decision == WeightDecision.STOP) MaterialTheme.colorScheme.error
        else MaterialTheme.colorScheme.primary
    )
    Text(text = advice.reason, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun repsAndWeight(set: WorkoutSetEntity): String =
    stringResource(R.string.report_reps_weight, set.reps, formatKg(set.weightKg))

@StringRes
private fun feelingLabel(feeling: Feeling): Int = when (feeling) {
    Feeling.EASY -> R.string.voice_easy
    Feeling.GOOD -> R.string.voice_good
    Feeling.HARD -> R.string.voice_hard
    Feeling.PAIN -> R.string.voice_pain
}

private fun formatDate(time: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time))
