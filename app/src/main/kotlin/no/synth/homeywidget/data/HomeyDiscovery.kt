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
import timber.log.Timber

data class DiscoveredHomey(val name: String, val address: String)

/** Finds Homeys on the LAN by their `_homey._tcp` mDNS service. */
class HomeyDiscovery(private val context: Context) {
    // Never shut down: NsdManager still posts callbacks after unregistering, and a stopped
    // executor rejects them and crashes the app.
    private val executor = Executors.newSingleThreadExecutor()

    fun discover(): Flow<List<DiscoveredHomey>> = callbackFlow {
        val nsd = context.getSystemService(NsdManager::class.java)
        val found = linkedMapOf<String, DiscoveredHomey>()
        val infoCallbacks = mutableListOf<NsdManager.ServiceInfoCallback>()

        fun publish(name: String, host: InetAddress?) {
            val ip = (host as? Inet4Address)?.hostAddress ?: return
            synchronized(found) {
                found[name] = DiscoveredHomey(name, ip)
                trySend(found.values.toList())
            }
        }

        fun resolve(info: NsdServiceInfo) {
            if (Build.VERSION.SDK_INT >= 34) {
                val callback = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceUpdated(serviceInfo: NsdServiceInfo) =
                        publish(serviceInfo.serviceName, serviceInfo.hostAddresses.firstOrNull { it is Inet4Address })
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
                        publish(serviceInfo.serviceName, serviceInfo.host)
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

    private companion object {
        const val SERVICE_TYPE = "_homey._tcp"
    }
}
