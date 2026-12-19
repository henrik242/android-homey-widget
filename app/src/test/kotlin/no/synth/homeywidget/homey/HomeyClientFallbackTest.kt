package no.synth.homeywidget.homey

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.net.ConnectException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeyClientFallbackTest {
    private var now = 0L
    private var home = true
    private var timeOutAtHome = false
    private var mobileData = false
    private val hosts = mutableListOf<String>()

    private val engine = MockEngine { req ->
        hosts += req.url.host
        if (req.url.host == "192.168.1.10") {
            if (timeOutAtHome) throw HttpRequestTimeoutException(req.url.toString(), 8_000)
            if (!home) throw ConnectException("No route")
        }
        when (req.url.encodedPath) {
            "/api/manager/system/ping" -> respond("", HttpStatusCode.OK, headersOf("X-Homey-ID", "abc123"))
            else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
    }

    private val client =
        HomeyClient("192.168.1.10", "key", engine, HomeyClient.cloudUrl("abc123"), { now }, { mobileData })

    @Test
    fun usesTheHomeAddressWhenItAnswers() = runTest {
        client.devices()
        assertEquals(listOf("192.168.1.10"), hosts)
        assertFalse(client.onFallback)
    }

    @Test
    fun goesThroughTheCloudWhenHomeCannotBeReached() = runTest {
        home = false
        client.devices()
        assertEquals(listOf("192.168.1.10", "abc123.connect.athom.com"), hosts)
        assertTrue(client.onFallback)
    }

    @Test
    fun keepsUsingTheCloudForAWhile() = runTest {
        home = false
        client.devices()
        hosts.clear()
        now += HomeyClient.FALLBACK_MS - 1
        client.devices()
        assertEquals(listOf("abc123.connect.athom.com"), hosts)
        hosts.clear()
        home = true
        now += HomeyClient.FALLBACK_MS
        client.devices()
        assertEquals(listOf("192.168.1.10"), hosts)
        assertFalse(client.onFallback)
    }

    @Test
    fun onMobileDataTheCloudGoesFirstUntilWifiIsBack() = runTest {
        mobileData = true
        client.devices()
        assertEquals(listOf("abc123.connect.athom.com"), hosts)
        hosts.clear()
        mobileData = false
        client.devices()
        assertEquals(listOf("192.168.1.10"), hosts)
    }

    @Test
    fun doesNotResendARequestThatTimedOut() = runTest {
        timeOutAtHome = true
        val failed = runCatching { client.setCapability("lamp", "onoff", JsonPrimitive(true)) }
        assertTrue(failed.isFailure)
        assertEquals(listOf("192.168.1.10"), hosts)
    }

    @Test
    fun readsTheHomeyIdFromThePing() = runTest {
        assertEquals("abc123", client.homeyId())
        assertEquals(HttpMethod.Get, engine.requestHistory.last().method)
    }
}
