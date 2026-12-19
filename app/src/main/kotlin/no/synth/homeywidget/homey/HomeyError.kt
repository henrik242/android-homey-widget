package no.synth.homeywidget.homey

import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** What went wrong talking to Homey, in a form the UI can explain. */
data class HomeyError(val kind: Kind, val detail: String? = null) {
    enum class Kind {
        /** The API key cannot be decrypted, for example after a device transfer. */
        KEY_UNREADABLE,
        NO_CONNECTION,
        /** 401: the key is wrong or was deleted. */
        UNAUTHORIZED,
        /** 403: the key lacks a permission. */
        FORBIDDEN,
        /** 404: the device or flow was removed. */
        NOT_FOUND,
        TIMEOUT,
        UNREACHABLE,
        OTHER,
    }
}

class HomeyException(message: String, val status: Int? = null, val kind: HomeyError.Kind = kindFor(status)) :
    Exception(message)

private fun kindFor(status: Int?) = when (status) {
    401 -> HomeyError.Kind.UNAUTHORIZED
    403 -> HomeyError.Kind.FORBIDDEN
    404 -> HomeyError.Kind.NOT_FOUND
    else -> HomeyError.Kind.OTHER
}

fun Throwable.toHomeyError(): HomeyError = when (this) {
    is HomeyException -> HomeyError(kind, message)
    is HttpRequestTimeoutException, is SocketTimeoutException, is ConnectTimeoutException ->
        HomeyError(HomeyError.Kind.TIMEOUT, message)
    is UnknownHostException, is ConnectException, is NoRouteToHostException, is SSLException ->
        HomeyError(HomeyError.Kind.UNREACHABLE, message)
    else -> HomeyError(HomeyError.Kind.OTHER, message ?: javaClass.simpleName)
}

/** True when a request never reached Homey, so it can go to another address without being sent twice. */
val Throwable.neverConnected: Boolean
    get() = this is ConnectTimeoutException || toHomeyError().kind == HomeyError.Kind.UNREACHABLE

/** True for errors where another address might work. */
val HomeyError.isNetwork: Boolean
    get() = kind == HomeyError.Kind.TIMEOUT || kind == HomeyError.Kind.UNREACHABLE
