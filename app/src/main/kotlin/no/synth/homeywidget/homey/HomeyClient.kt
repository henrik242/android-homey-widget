package no.synth.homeywidget.homey

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import timber.log.Timber

class HomeyException(message: String, val status: Int? = null) : Exception(message)

/** Homey Pro Web API, authenticated with an API key from the Homey settings. */
class HomeyClient(
    baseUrl: String,
    private val apiKey: String,
    engine: HttpClientEngine = OkHttp.create(),
) : AutoCloseable {

    private val root = normalizeBaseUrl(baseUrl)

    private val http = HttpClient(engine) {
        expectSuccess = false
        install(ContentNegotiation) { json(json) }
        install(createClientPlugin("Timing") {
            on(Send) { request ->
                val start = System.nanoTime()
                proceed(request).also {
                    Timber.d("HTTP %s %s -> %d in %d ms", request.method.value, it.request.url.encodedPath,
                        it.response.status.value, (System.nanoTime() - start) / 1_000_000)
                }
            }
        })
        install(HttpTimeout) {
            connectTimeoutMillis = 4_000
            requestTimeoutMillis = 8_000
        }
        defaultRequest {
            url("$root/api/")
            bearerAuth(apiKey)
        }
    }

    suspend fun devices(): Map<String, HomeyDevice> = http.get("manager/devices/device/").checked().body()

    suspend fun device(id: String): HomeyDevice = http.get("manager/devices/device/$id").checked().body()

    suspend fun zones(): Map<String, HomeyZone> = http.get("manager/zones/zone/").checked().body()

    suspend fun flows(): List<FlowRef> {
        val basic: Map<String, HomeyFlow> = http.get("manager/flow/flow/").checked().body()
        val advanced: Map<String, HomeyFlow> = http.get("manager/flow/advancedflow/").checked().body()
        return (basic.values.map { FlowRef(it.id, it.name, advanced = false) } +
            advanced.values.map { FlowRef(it.id, it.name, advanced = true) })
            .sortedBy { it.name.lowercase() }
    }

    suspend fun setCapability(deviceId: String, capabilityId: String, value: JsonPrimitive) {
        http.put("manager/devices/device/$deviceId/capability/$capabilityId") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("value", value) })
        }.checked()
    }

    suspend fun triggerFlow(flowId: String, advanced: Boolean) {
        val kind = if (advanced) "advancedflow" else "flow"
        http.post("manager/flow/$kind/$flowId/trigger") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {})
        }.checked()
    }

    private suspend fun HttpResponse.checked(): HttpResponse {
        if (!status.isSuccess()) {
            val detail = runCatching { bodyAsText() }.getOrDefault("").take(200)
            throw HomeyException("Homey answered ${status.value} ${detail}".trim(), status.value)
        }
        return this
    }

    override fun close() = http.close()

    companion object {
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            coerceInputValues = true
        }

        /** Accepts `192.168.1.10`, `http://192.168.1.10/` or a full https URL. */
        fun normalizeBaseUrl(input: String): String {
            val trimmed = input.trim().trimEnd('/')
            val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
            return withScheme.removeSuffix("/api")
        }
    }
}
