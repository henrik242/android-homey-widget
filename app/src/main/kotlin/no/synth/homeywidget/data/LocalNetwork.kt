package no.synth.homeywidget.data

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast

@ChecksSdkIntAtLeast(api = 37)
fun needsLocalNetworkPermission() = Build.VERSION.SDK_INT >= 37

// Manifest.permission.ACCESS_LOCAL_NETWORK, as a literal so it is not tied to API 37 at compile time.
const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

/** Android 17 and later need a runtime grant before an app can reach the Homey on the LAN. */
fun Context.hasLocalNetworkAccess(): Boolean =
    !needsLocalNetworkPermission() ||
        checkSelfPermission(LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED

/**
 * False when the phone is on neither wifi nor ethernet, for example on mobile data, so the Homey
 * cannot be on the same network. True when unknown.
 */
fun Context.mayReachLocalNetwork(): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return true
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return true
    return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
}
