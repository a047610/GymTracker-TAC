package com.example.gymtrackermobile.data.remote

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

/** Os nomes em português são os do contrato com a ponte (ponte/ponte.py). */
data class BridgeRecord(val id: String, val texto: String?, val criadoEm: Long)

data class BridgeReading(val resumo: String, val completo: Boolean)

/** mensagem: o que a placa mostra em vez de "Registado!" ou "Descartado.". */
data class BridgeState(val estado: String, val mensagem: String? = null) {
    companion object {
        const val CONFIRMED = "confirmado"
        const val REJECTED = "rejeitado"
    }
}

interface BridgeApi {
    @GET("registos")
    suspend fun pending(): List<BridgeRecord>

    @POST("registos/{id}/leitura")
    suspend fun sendReading(@Path("id") id: String, @Body reading: BridgeReading)

    @POST("registos/{id}/estado")
    suspend fun sendState(@Path("id") id: String, @Body state: BridgeState)

    companion object {
        /** Sem registo de pedidos: o código nunca aparece nos logs. */
        fun create(address: HttpUrl, token: String): BridgeApi {
            val client = OkHttpClient.Builder()
                .callTimeout(5, TimeUnit.SECONDS)
                .followRedirects(false) // o código só pode ir para este endereço
                .addInterceptor { chain ->
                    chain.proceed(
                        chain.request().newBuilder().header("Authorization", "Bearer $token").build()
                    )
                }
                .build()
            return Retrofit.Builder()
                .baseUrl(address)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(BridgeApi::class.java)
        }
    }
}

private const val DEFAULT_PORT = 8000
private val PRIVATE_HOST =
    Regex("""localhost|(127|10)(\.\d+){3}|192\.168(\.\d+){2}|172\.(1[6-9]|2\d|3[01])(\.\d+){2}""")

/** Aceita "192.168.1.5". Fora da rede local só com https, para o código não ir às claras. */
fun parseBridgeAddress(text: String): HttpUrl? {
    val typed = text.trim().trimEnd('/')
    val full = if ("://" in typed) typed else "http://$typed"
    val hasPort = Regex("""://[^/]+:\d+""").containsMatchIn(full)
    val parsed = HttpUrl.parse(full) ?: return null
    val url = if (parsed.isHttps || hasPort) parsed else parsed.newBuilder().port(DEFAULT_PORT).build()
    if (!url.isHttps && !PRIVATE_HOST.matches(url.host())) return null
    return url.newBuilder().encodedPath("/").query(null).fragment(null).build()
}
