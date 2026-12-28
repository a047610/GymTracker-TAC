package com.example.gymtrackermobile.viewmodel

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.gymtrackermobile.R
import com.example.gymtrackermobile.data.local.AppDatabase
import com.example.gymtrackermobile.data.local.BridgeSettings
import com.example.gymtrackermobile.data.remote.BridgeApi
import com.example.gymtrackermobile.data.remote.parseBridgeAddress
import com.example.gymtrackermobile.data.repository.AuthRepository
import com.example.gymtrackermobile.data.repository.WorkoutRepository
import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.repository.ExerciseRepository
import com.example.gymtrackermobile.voice.VoiceDraft
import com.example.gymtrackermobile.voice.VoiceInbox
import com.example.gymtrackermobile.voice.VoiceSaveStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException
import kotlin.coroutines.cancellation.CancellationException

private const val POLL_INTERVAL_MS = 2_000L

data class VoiceUiState(
    val address: String = "",
    val hasToken: Boolean = false,
    val showConnection: Boolean = false,
    @StringRes val connectionRes: Int = R.string.voice_connecting,
    @StringRes val connectionErrorRes: Int? = null,
    val draft: VoiceDraft? = null,
    val moreWaiting: Int = 0,
    val catalog: List<ExerciseEntity> = emptyList(),
    val isBusy: Boolean = false,
    @StringRes val messageRes: Int? = null
)

class VoiceViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val workoutRepository = WorkoutRepository(database.workoutDao())
    private val exerciseRepository = ExerciseRepository(exerciseDao = database.exerciseDao())
    private val authRepository = AuthRepository()
    private val settings = BridgeSettings(application)

    private var inbox: VoiceInbox? = null

    private val _state = MutableStateFlow(
        VoiceUiState(
            address = settings.address,
            hasToken = settings.token.isNotEmpty(),
            showConnection = settings.address.isEmpty() || settings.token.isEmpty()
        )
    )
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    /** Corre enquanto o ecrã estiver visível; quem chama cancela ao sair do primeiro plano. */
    suspend fun poll() {
        while (true) {
            refresh()
            delay(POLL_INTERVAL_MS)
        }
    }

    private suspend fun refresh() {
        try {
            val inbox = inbox ?: openInbox() ?: return
            inbox.refresh()
            _state.update { it.copy(connectionRes = R.string.voice_connected) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            val res = if (e.code() == 401) R.string.voice_wrong_token else R.string.voice_offline
            _state.update { it.copy(connectionRes = res) }
        } catch (_: Exception) {
            _state.update { it.copy(connectionRes = R.string.voice_offline) }
        }
        showDrafts()
    }

    private suspend fun openInbox(): VoiceInbox? {
        val uid = authRepository.currentUser()?.uid.orEmpty()
        val address = parseBridgeAddress(settings.address)
        if (uid.isEmpty() || address == null || settings.token.isEmpty()) return null
        val catalog = exerciseRepository.ensureExercisesLoaded()
        _state.update { it.copy(catalog = catalog) }
        val workoutName = getApplication<Application>().getString(R.string.voice_title)
        return VoiceInbox(
            BridgeApi.create(address, settings.token),
            workoutRepository.voiceStore(uid, workoutName),
            catalog
        ).also { inbox = it }
    }

    fun saveConnection(address: String, token: String) {
        val newToken = token.trim().ifEmpty { settings.token }
        val url = parseBridgeAddress(address)
        val error = when {
            url == null -> R.string.voice_address_invalid
            newToken.isEmpty() -> R.string.voice_token_required
            else -> null
        }
        if (error != null) {
            _state.update { it.copy(connectionErrorRes = error) }
            return
        }
        settings.save(url.toString(), newToken)
        inbox = null
        _state.update {
            it.copy(
                address = url.toString(),
                hasToken = true,
                showConnection = false,
                connectionRes = R.string.voice_connecting,
                connectionErrorRes = null,
                draft = null,
                moreWaiting = 0
            )
        }
    }

    fun toggleConnection() {
        _state.update { it.copy(showConnection = !it.showConnection, connectionErrorRes = null) }
    }

    fun edit(change: (VoiceDraft) -> VoiceDraft) {
        val id = _state.value.draft?.recordId ?: return
        inbox?.edit(id, change)
        _state.update { it.copy(messageRes = null) }
        showDrafts()
    }

    fun confirm() = decide { inbox, id ->
        when (inbox.confirm(id)) {
            VoiceSaveStatus.SAVED, VoiceSaveStatus.ALREADY_SAVED -> R.string.voice_saved
            VoiceSaveStatus.WORKOUT_FULL -> R.string.voice_workout_full
            null -> null
        }
    }

    fun discard() = decide { inbox, id ->
        inbox.discard(id)
        null
    }

    private fun decide(action: suspend (VoiceInbox, String) -> Int?) {
        val inbox = inbox ?: return
        val id = _state.value.draft?.recordId ?: return
        if (_state.value.isBusy) return
        _state.update { it.copy(isBusy = true, messageRes = null) }
        viewModelScope.launch {
            val message = try {
                action(inbox, id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                R.string.voice_error
            }
            _state.update { it.copy(isBusy = false, messageRes = message) }
            showDrafts()
        }
    }

    private fun showDrafts() {
        val drafts = inbox?.drafts.orEmpty()
        _state.update { state ->
            // Mantém o cartão que está a ser visto, mesmo que cheguem outros.
            val shown = drafts.find { it.recordId == state.draft?.recordId } ?: drafts.firstOrNull()
            state.copy(draft = shown, moreWaiting = (drafts.size - 1).coerceAtLeast(0))
        }
    }
}
