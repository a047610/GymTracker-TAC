package com.example.gymtrackermobile.voice

import com.example.gymtrackermobile.data.remote.BridgeApi
import com.example.gymtrackermobile.data.remote.parseBridgeAddress
import com.example.gymtrackermobile.model.ExerciseEntity
import com.example.gymtrackermobile.progress.WeightAdvisor
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import retrofit2.HttpException
import java.io.File
import java.io.IOException

/**
 * Liga e desliga uma ponte verdadeira a meio do trabalho. Só corre com PONTE_PASTA (uma cópia da
 * pasta ponte/, nunca a que está em uso) e PONTE_PYTHON (o python com as dependências).
 */
class BridgeFailuresTest {

    private val folder = System.getenv("PONTE_PASTA")?.let(::File)
    private val python = System.getenv("PONTE_PYTHON")
    private val running = mutableListOf<Process>()

    private val legPress =
        ExerciseEntity("Leg_Press", "Leg Press", null, null, null, emptyList(), emptyList(), emptyList(), emptyList())

    private class CountingStore : VoiceStore {
        val saves = mutableListOf<String>()
        override suspend fun isSaved(recordId: String) = recordId in saves
        override suspend fun save(recordId: String, set: ConfirmedVoiceSet): VoiceSaveStatus {
            saves += recordId
            return VoiceSaveStatus.SAVED
        }
        override suspend fun progress() = WorkoutProgress()
        override suspend fun advice(exerciseId: String) = WeightAdvisor.advise(emptyList())
    }

    @After
    fun stopEverything() = running.forEach(::stop)

    @Test
    fun nothingIsLostOrRepeatedWhenTheBridgeStops() = runBlocking {
        assumeTrue(folder != null && python != null)
        File(folder, "dados/demo.db").delete()
        var bridge = startBridge()
        // Numa pasta nova, é a ponte que cria o .env: só se lê quando ela já responde.
        waitUntilReady(api("ainda-sem-codigo"))
        val token = File(folder, ".env").readLines().first { it.startsWith("TOKEN_APP=") }.substringAfter("=")
        val api = api(token)

        // Código errado: recusado, e o registo continua lá.
        say("Leg press, 3 séries de 10 com 80 quilos, foi fácil")
        withTimeout(30_000) { while (api.pending().isEmpty()) delay(200) }
        try {
            api("errado").pending()
            fail("a ponte aceitou um código errado")
        } catch (e: HttpException) {
            assertEquals(401, e.code())
        }

        // A ponte desliga-se com um registo pendente: a app dá erro de ligação e, ao voltar, ele está lá uma só vez.
        stop(bridge)
        val store = CountingStore()
        val inbox = VoiceInbox(api, store, listOf(legPress))
        expectNoConnection { inbox.refresh() }
        bridge = startBridge()
        waitUntilReady(api)
        inbox.refresh()
        inbox.refresh()
        val id = inbox.drafts.single().recordId

        // A ligação cai antes de confirmar: a série fica gravada na app, mas a ponte não sabe.
        stop(bridge)
        assertEquals(VoiceSaveStatus.SAVED, inbox.confirm(id))
        assertEquals(listOf(id), store.saves)
        startBridge()
        waitUntilReady(api)
        assertEquals(listOf(id), api.pending().map { it.id })

        // A app também fechou: abre de novo, só repete o aviso e não grava a dobrar.
        val reopened = VoiceInbox(api, store, listOf(legPress))
        reopened.refresh()
        assertTrue(reopened.drafts.isEmpty())
        assertEquals(listOf(id), store.saves)
        assertTrue(api.pending().isEmpty())
    }

    private fun api(token: String) = BridgeApi.create(parseBridgeAddress("127.0.0.1:$PORT")!!, token)

    private fun startBridge() = start("ponte.py", "--demo", "--porta", "$PORT")

    private fun say(text: String) = start("simular.py", "--texto", text, "--porta", "$PORT")

    private fun start(vararg command: String): Process =
        ProcessBuilder(python!!, "-c", RUN_UNTIL_CLOSED, *command).directory(folder)
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(File(folder, "teste.log")))
            .start().also { running += it }

    /** Fechar a entrada faz o programa sair de repente, como se o PC se desligasse. */
    private fun stop(process: Process) {
        process.outputStream.close()
        process.waitFor()
    }

    private suspend fun waitUntilReady(api: BridgeApi) = withTimeout(30_000) {
        while (true) {
            try {
                api.pending()
                break
            } catch (_: HttpException) {
                break
            } catch (_: IOException) {
                delay(200)
            }
        }
    }

    private suspend fun expectNoConnection(action: suspend () -> Unit) {
        try {
            action()
            fail("devia ter falhado: a ponte está desligada")
        } catch (_: IOException) {
        }
    }

    private companion object {
        const val PORT = 8123

        // No Windows, destroy() só para o lançador do ambiente virtual e deixa a ponte ligada.
        const val RUN_UNTIL_CLOSED = "import os, runpy, sys, threading; " +
            "threading.Thread(target=lambda: (sys.stdin.read(), os._exit(1)), daemon=True).start(); " +
            "sys.argv = sys.argv[1:]; runpy.run_path(sys.argv[0], run_name='__main__')"
    }
}
