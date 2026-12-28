package com.example.gymtrackermobile.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.gymtrackermobile.R
import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.ui.components.BackButton
import com.example.gymtrackermobile.viewmodel.VoiceUiState
import com.example.gymtrackermobile.viewmodel.VoiceViewModel
import com.example.gymtrackermobile.voice.Feeling
import com.example.gymtrackermobile.voice.VoiceDraft
import com.example.gymtrackermobile.voice.VoiceField

private val feelingLabels = listOf(
    Feeling.EASY to R.string.voice_easy,
    Feeling.GOOD to R.string.voice_good,
    Feeling.HARD to R.string.voice_hard,
    Feeling.PAIN to R.string.voice_pain
)

@Composable
fun VoiceScreen(modifier: Modifier = Modifier, viewModel: VoiceViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Só pergunta à ponte com a app em primeiro plano
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.poll() }
    }

    val askPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Sem autorização, o ecrã mostra que não há ligação */ }
    LaunchedEffect(state.showConnection) {
        if (!state.showConnection && Build.VERSION.SDK_INT >= 37) {
            askPermission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }

    VoiceContent(
        state = state,
        onToggleConnection = viewModel::toggleConnection,
        onSaveConnection = viewModel::saveConnection,
        onEdit = viewModel::edit,
        onConfirm = viewModel::confirm,
        onDiscard = viewModel::discard,
        modifier = modifier
    )
}

@Composable
internal fun VoiceContent(
    state: VoiceUiState,
    onToggleConnection: () -> Unit,
    onSaveConnection: (String, String) -> Unit,
    onEdit: ((VoiceDraft) -> VoiceDraft) -> Unit,
    onConfirm: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton()
            Text(
                text = stringResource(R.string.voice_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onToggleConnection) {
                Text(stringResource(R.string.voice_connection))
            }
        }

        if (state.showConnection) {
            ConnectionForm(state, onSaveConnection)
            return@Column
        }

        Text(
            text = stringResource(state.connectionRes),
            style = MaterialTheme.typography.bodyMedium
        )
        state.messageRes?.let {
            Text(
                text = stringResource(it),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (state.draft == null) {
            Text(
                text = stringResource(R.string.voice_waiting),
                style = MaterialTheme.typography.bodyLarge
            )
        } else {
            DraftCard(state.draft, state.catalog, state.isBusy, onEdit, onConfirm, onDiscard)
            if (state.moreWaiting > 0) {
                Text(stringResource(R.string.voice_more_waiting, state.moreWaiting))
            }
        }
    }
}

@Composable
private fun ConnectionForm(state: VoiceUiState, onSave: (String, String) -> Unit) {
    var address by rememberSaveable { mutableStateOf(state.address) }
    // Sem rememberSaveable: o código não deve ir para o estado guardado pelo sistema
    var token by remember { mutableStateOf("") }

    OutlinedTextField(
        value = address,
        onValueChange = { address = it },
        label = { Text(stringResource(R.string.voice_address)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = token,
        onValueChange = { token = it },
        label = { Text(stringResource(R.string.voice_token)) },
        supportingText = {
            if (state.hasToken) Text(stringResource(R.string.voice_token_kept))
        },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth()
    )
    state.connectionErrorRes?.let {
        Text(text = stringResource(it), color = MaterialTheme.colorScheme.error)
    }
    Button(onClick = { onSave(address, token) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.editor_save))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DraftCard(
    draft: VoiceDraft,
    catalog: List<ExerciseEntity>,
    isBusy: Boolean,
    onEdit: ((VoiceDraft) -> VoiceDraft) -> Unit,
    onConfirm: () -> Unit,
    onDiscard: () -> Unit
) {
    var showPicker by rememberSaveable(draft.recordId) { mutableStateOf(false) }
    val missing = draft.missing

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.voice_heard, draft.spokenText),
                style = MaterialTheme.typography.bodyMedium
            )

            FieldTitle(R.string.voice_exercise, VoiceField.EXERCISE in missing)
            draft.exercise?.let {
                Text(setTitle(draft, it.name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            if (VoiceField.EXERCISE in draft.suggested) SuggestionNote(R.string.voice_suggested_exercise)
            if (VoiceField.WEIGHT in draft.suggested) SuggestionNote(R.string.voice_suggested_weight)
            if ((draft.exercise == null || VoiceField.EXERCISE in draft.suggested) && draft.candidates.isNotEmpty()) {
                Text(stringResource(R.string.voice_candidates))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    draft.candidates.forEach { candidate ->
                        FilterChip(
                            selected = false,
                            onClick = { onEdit { it.copy(exercise = candidate) } },
                            label = { Text(candidate.name) }
                        )
                    }
                }
            }
            TextButton(onClick = { showPicker = true }) {
                Text(
                    stringResource(
                        if (draft.exercise == null) R.string.voice_choose_exercise
                        else R.string.voice_change_exercise
                    )
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    value = draft.weightText,
                    labelRes = R.string.editor_weight,
                    isMissing = VoiceField.WEIGHT in missing,
                    isSuggested = VoiceField.WEIGHT in draft.suggested,
                    keyboardType = KeyboardType.Decimal,
                    onChange = { text -> onEdit { it.copy(weightText = text) } },
                    modifier = Modifier.weight(1f)
                )
                NumberField(
                    value = draft.setsText,
                    labelRes = R.string.voice_sets,
                    isMissing = VoiceField.SETS in missing,
                    isSuggested = VoiceField.SETS in draft.suggested,
                    onChange = { text -> onEdit { it.copy(setsText = text) } },
                    modifier = Modifier.weight(1f)
                )
                NumberField(
                    value = draft.repsText,
                    labelRes = R.string.editor_reps,
                    isMissing = VoiceField.REPS in missing,
                    onChange = { text -> onEdit { it.copy(repsText = text) } },
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = stringResource(R.string.voice_feeling) + " · " + stringResource(R.string.voice_optional),
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                feelingLabels.forEach { (feeling, labelRes) ->
                    FilterChip(
                        selected = draft.feeling == feeling,
                        // Tocar outra vez retira a sensação
                        onClick = { onEdit { it.copy(feeling = feeling.takeIf { f -> f != it.feeling }) } },
                        label = { Text(stringResource(labelRes)) }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDiscard, enabled = !isBusy, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.voice_discard))
                }
                Button(
                    onClick = onConfirm,
                    enabled = !isBusy && missing.isEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.voice_confirm))
                }
            }
        }
    }

    if (showPicker) {
        CatalogDialog(
            catalog = catalog,
            onDismiss = { showPicker = false },
            onPick = { picked ->
                onEdit { it.copy(exercise = picked) }
                showPicker = false
            }
        )
    }
}

/** "Série 3 de Leg Press" ou "Séries 1 a 3 de Leg Press". */
@Composable
private fun setTitle(draft: VoiceDraft, exerciseName: String): String {
    val first = draft.firstSetNumber
    val count = draft.sets
    return when {
        first == null || count == null -> exerciseName
        count == 1 -> stringResource(R.string.voice_set_number, first, exerciseName)
        else -> stringResource(R.string.voice_set_range, first, first + count - 1, exerciseName)
    }
}

@Composable
private fun SuggestionNote(textRes: Int) {
    Text(
        text = stringResource(textRes),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.tertiary
    )
}

@Composable
private fun FieldTitle(labelRes: Int, isMissing: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(labelRes), style = MaterialTheme.typography.labelLarge)
        if (isMissing) {
            Text(
                text = stringResource(R.string.voice_missing),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun NumberField(
    value: String,
    labelRes: Int,
    isMissing: Boolean,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isSuggested: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Number
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(labelRes), maxLines = 1) },
        isError = isMissing,
        supportingText = {
            when {
                isMissing -> Text(stringResource(R.string.voice_missing))
                isSuggested -> Text(stringResource(R.string.voice_suggestion))
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier
    )
}

@Composable
private fun CatalogDialog(
    catalog: List<ExerciseEntity>,
    onDismiss: () -> Unit,
    onPick: (ExerciseEntity) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember(query, catalog) {
        catalog.filter { it.name.contains(query.trim(), ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.picker_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.picker_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(modifier = Modifier.height(280.dp)) {
                    items(results, key = { it.id }) { exercise ->
                        Text(
                            text = exercise.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(exercise) }
                                .padding(vertical = 12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.picker_close)) }
        }
    )
}
