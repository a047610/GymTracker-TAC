package com.example.gymtrackermobile.voice

import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.gymtrackermobile.R
import com.example.gymtrackermobile.data.local.AppDatabase
import com.example.gymtrackermobile.data.local.RoomVoiceStore
import com.example.gymtrackermobile.data.remote.BridgeApi
import com.example.gymtrackermobile.data.remote.parseBridgeAddress
import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.ui.screens.VoiceContent
import com.example.gymtrackermobile.ui.theme.GymTrackerTheme
import com.example.gymtrackermobile.viewmodel.VoiceUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class VoiceEndToEndTest {

    @get:Rule
    val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val catalog = listOf("Leg Press", "Barbell Squat", "Goblet Squat").map {
        ExerciseEntity(it, it, null, null, null, emptyList(), emptyList(), emptyList(), emptyList())
    }

    private fun screenshot(name: String) {
        val file = File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png")
        file.outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** O 18 em vez de 8 do ensaio com voz: nada se grava sem confirmar, e o valor pode ser corrigido. */
    @Test
    fun cardAsksForTheMissingFieldsBeforeConfirming() {
        var state by mutableStateOf(
            VoiceUiState(
                connectionRes = R.string.voice_connected,
                catalog = catalog,
                draft = VoiceDraft.from("r1", "Agachamento, 4 séries de 18, foi difícil", 0L, catalog)
            )
        )
        compose.setContent {
            GymTrackerTheme {
                Surface {
                    VoiceContent(
                        state = state,
                        onToggleConnection = {},
                        onSaveConnection = { _, _ -> },
                        onEdit = { change -> state = state.copy(draft = change(state.draft!!)) },
                        onConfirm = {},
                        onDiscard = {}
                    )
                }
            }
        }
        compose.onNodeWithText("Confirmar").assertIsNotEnabled()
        screenshot("cartao-incompleto")

        compose.onNodeWithText("Barbell Squat").performClick()
        compose.onNodeWithText("Confirmar").assertIsNotEnabled()
        compose.onNodeWithText("Peso (kg)").performTextInput("60")
        compose.onNodeWithText("Confirmar").assertIsEnabled()
        screenshot("cartao-completo")
    }

    /** Contra uma ponte verdadeira em --demo. Sem os argumentos ponte e codigo, não corre. */
    @Test
    fun recordFromTheRealBridgeIsSavedOnce() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        val address = arguments.getString("ponte")
        val token = arguments.getString("codigo")
        assumeTrue(address != null && token != null)

        val db = Room.inMemoryDatabaseBuilder(instrumentation.targetContext, AppDatabase::class.java).build()
        try {
            val api = BridgeApi.create(parseBridgeAddress(address!!)!!, token!!)
            val inbox = VoiceInbox(api, RoomVoiceStore(db.workoutDao(), "u1", "Registo por voz"), catalog)
            inbox.refresh()
            val draft = inbox.drafts.single()
            assertTrue(draft.missing.isEmpty())

            assertEquals(VoiceSaveStatus.SAVED, inbox.confirm(draft.recordId))
            assertEquals(3, db.workoutDao().getAllWithSets("u1").single().sets.size)
            assertTrue(api.pending().isEmpty())
        } finally {
            db.close()
        }
    }
}
