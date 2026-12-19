package no.synth.homeywidget.homey

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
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
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Homey Pro Web API, authenticated with an API key from the Homey settings. When [baseUrl] cannot be
 * reached, requests go to [fallbackUrl] (the cloud relay when away from home) for [FALLBACK_MS].
 */
class HomeyClient(
    baseUrl: String,
    private val apiKey: String,
    engine: HttpClientEngine = OkHttp.create(),
    fallbackUrl: String? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    /** True when [baseUrl] cannot work now, for example on mobile data, so [fallbackUrl] goes first. */
    private val preferFallback: () -> Boolean = { false },
) : AutoCloseable {

    private val roots = listOfNotNull(normalizeBaseUrl(baseUrl), fallbackUrl?.let(::normalizeBaseUrl))

    @Volatile private var fallbackUntil = 0L

    /** True when the last request was answered at the fallback address. */
    @Volatile var onFallback = false
        private set

    private val http = HttpClient(engine) {
        expectSuccess = false
        install(ContentNegotiation) { json(apiJson) }
        install(HttpTimeout) {
            connectTimeoutMillis = 4_000
            requestTimeoutMillis = 8_000
        }
        defaultRequest { bearerAuth(apiKey) }
    }

    /**
     * Runs [request] against the API root of each address in turn. Moves on only if the request never
     * reached Homey, so that nothing is sent twice. After the main address failed, the fallback goes
     * first for [FALLBACK_MS].
     */
    private suspend fun <T> call(request: suspend (api: String) -> T): T {
        val order = if (clock() < fallbackUntil || preferFallback()) roots.reversed() else roots
        var last: Exception? = null
        for (root in order) {
            try {
                return request("$root/api/").also {
                    onFallback = root != roots.first()
                    if (!onFallback) fallbackUntil = 0
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!e.neverConnected) throw e
                if (root == roots.first()) fallbackUntil = clock() + FALLBACK_MS
                last = e
            }
        }
        throw checkNotNull(last)
    }

    suspend fun devices(): Map<String, HomeyDevice> = call { http.get("${it}manager/devices/device/").checked().body() }

    suspend fun device(id: String): HomeyDevice = call { http.get("${it}manager/devices/device/$id").checked().body() }

    suspend fun zones(): Map<String, HomeyZone> = call { http.get("${it}manager/zones/zone/").checked().body() }

    /** The Homey's id, which is also its cloud id. The ping needs no permission. */
    suspend fun homeyId(): String? = call { http.get("${it}manager/system/ping").checked() }.headers["X-Homey-ID"]

    suspend fun flows(): List<FlowRef> {
        val basic: Map<String, HomeyFlow> = call { http.get("${it}manager/flow/flow/").checked().body() }
        val advanced: Map<String, HomeyFlow> = call { http.get("${it}manager/flow/advancedflow/").checked().body() }
        // Only flows the API can start: enabled, not broken, and started by "This flow is started".
        return (basic.values.filter { it.canStart }.map { FlowRef(it.id, it.name, advanced = false) } +
            advanced.values.filter { it.canStart }.map { FlowRef(it.id, it.name, advanced = true) })
            .sortedBy { it.name.lowercase() }
    }

    suspend fun setCapability(deviceId: String, capabilityId: String, value: JsonPrimitive) = call { api ->
        http.put("${api}manager/devices/device/$deviceId/capability/$capabilityId") {
            // Homey answers after the device confirms, which takes a while for a sleepy or
            // mesh-routed Z-Wave device.
            timeout { requestTimeoutMillis = CAPABILITY_TIMEOUT_MS }
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("value", value) })
        }.checked()
        Unit
    }

    suspend fun triggerFlow(flowId: String, advanced: Boolean) {
        val kind = if (advanced) "advancedflow" else "flow"
        call { api ->
            http.post("${api}manager/flow/$kind/$flowId/trigger") {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {})
            }.checked()
        }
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
        val apiJson = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            coerceInputValues = true
        }

        private const val CAPABILITY_TIMEOUT_MS = 20_000L

        /** How long requests go to the fallback first, before the main address is tried again. */
        const val FALLBACK_MS = 5 * 60_000L

        /** The Homey's address through the Athom cloud relay, which works away from home. */
        fun cloudUrl(homeyId: String) = "https://$homeyId.connect.athom.com"

        /**
         * Scheme and host of [input]. Accepts `192.168.1.10`, `http://192.168.1.10/`, a URL copied
         * from the web interface (`.../web/`) or a full https URL.
         */
        fun normalizeBaseUrl(input: String): String {
            val trimmed = input.trim()
            val scheme = if ("://" in trimmed) trimmed.substringBefore("://").lowercase() else "http"
            val host = trimmed.substringAfter("://").substringBefore('/').substringBefore('?')
            return "$scheme://$host"
        }

        private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

        /**
         * Addresses to try for [input], best first. For a bare IP that is the Homey's https name,
         * which has a trusted certificate, then plain http for routers that block its DNS.
         */
        fun candidateUrls(input: String): List<String> {
            val trimmed = input.trim().trimEnd('/')
            return if (IPV4.matches(trimmed)) listOf(localHttpsUrl(trimmed), "http://$trimmed")
            else listOf(normalizeBaseUrl(trimmed))
        }

        fun localHttpsUrl(ip: String) = "https://${ip.replace('.', '-')}.homey.homeylocal.com"

        /** [baseUrl] with its IP replaced by [ip], in the same form. */
        fun withAddress(baseUrl: String, ip: String): String =
            if (baseUrl.endsWith(".homey.homeylocal.com")) localHttpsUrl(ip) else "http://$ip"
    }
}
