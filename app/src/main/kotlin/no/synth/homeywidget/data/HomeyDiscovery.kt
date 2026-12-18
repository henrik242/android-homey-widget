package no.synth.homeywidget.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** [id] is the Homey's own id from the mDNS TXT record; it stays the same when the IP changes. */
data class DiscoveredHomey(val name: String, val address: String, val id: String?)

/** Finds Homeys on the LAN by their `_homey._tcp` mDNS service. */
class HomeyDiscovery(private val context: Context) {
    // Never shut down: NsdManager still posts callbacks after unregistering, and a stopped
    // executor rejects them and crashes the app.
    private val executor = Executors.newSingleThreadExecutor()

    fun discover(): Flow<List<DiscoveredHomey>> = callbackFlow {
        val nsd = context.getSystemService(NsdManager::class.java)
        val found = linkedMapOf<String, DiscoveredHomey>()
        val infoCallbacks = mutableListOf<NsdManager.ServiceInfoCallback>()

        fun publish(info: NsdServiceInfo, host: InetAddress?) {
            val ip = (host as? Inet4Address)?.hostAddress ?: return
            val name = info.serviceName
            val id = info.attributes["id"]?.decodeToString()
            synchronized(found) {
                found[name] = DiscoveredHomey(name, ip, id)
                trySend(found.values.toList())
            }
        }

        fun resolve(info: NsdServiceInfo) {
            if (Build.VERSION.SDK_INT >= 34) {
                val callback = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceUpdated(serviceInfo: NsdServiceInfo) =
                        publish(serviceInfo, serviceInfo.hostAddresses.firstOrNull { it is Inet4Address })
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) =
                        Timber.w("Resolving ${info.serviceName} failed: $errorCode")
                    override fun onServiceLost() {}
                    override fun onServiceInfoCallbackUnregistered() {}
                }
                synchronized(infoCallbacks) { infoCallbacks += callback }
                nsd.registerServiceInfoCallback(info, executor, callback)
            } else {
                @Suppress("DEPRECATION")
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) =
                        publish(serviceInfo, serviceInfo.host)
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) =
                        Timber.w("Resolving ${serviceInfo.serviceName} failed: $errorCode")
                })
            }
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(serviceInfo: NsdServiceInfo) = resolve(serviceInfo)
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                synchronized(found) {
                    if (found.remove(serviceInfo.serviceName) != null) trySend(found.values.toList())
                }
            }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close(IllegalStateException("Network search failed ($errorCode)"))
            }
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }

        trySend(emptyList())
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose {
            runCatching { nsd.stopServiceDiscovery(listener) }
            if (Build.VERSION.SDK_INT >= 34) {
                synchronized(infoCallbacks) { infoCallbacks.forEach { runCatching { nsd.unregisterServiceInfoCallback(it) } } }
            }
        }
    }

    /** The IP of the Homey with mDNS id [homeyId], if it answers within [timeoutMs]. */
    suspend fun locate(homeyId: String, timeoutMs: Long = 5_000): String? = withTimeoutOrNull(timeoutMs) {
        discover().map { list -> list.firstOrNull { it.id == homeyId } }.filterNotNull().first().address
    }

    private companion object {
        const val SERVICE_TYPE = "_homey._tcp"
    }
}
