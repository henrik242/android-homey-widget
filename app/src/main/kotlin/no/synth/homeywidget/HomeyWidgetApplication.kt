package no.synth.homeywidget

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.glance.appwidget.GlanceAppWidgetManager
import kotlinx.coroutines.launch
import no.synth.homeywidget.widget.HomeyWidgetReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import no.synth.homeywidget.data.ConfigStore
import no.synth.homeywidget.data.HomeyDiscovery
import no.synth.homeywidget.data.HomeyRepository
import no.synth.homeywidget.data.KeystoreSecretCipher
import no.synth.homeywidget.data.hasLocalNetworkAccess
import timber.log.Timber

class HomeyWidgetApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val configStore by lazy { ConfigStore.create(this) }
    val homey by lazy {
        HomeyRepository(configStore, KeystoreSecretCipher(), appScope, locate = { id ->
            if (hasLocalNetworkAccess()) discovery.locate(id) else null
        })
    }
    val discovery by lazy { HomeyDiscovery(this) }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())
        publishWidgetPreview()
    }

    /** Sends the generated picker preview once per version; the launcher limits how often it is taken. */
    private fun publishWidgetPreview() {
        if (Build.VERSION.SDK_INT < 35) return
        val prefs = getSharedPreferences("widget", MODE_PRIVATE)
        if (prefs.getLong(PREVIEW_VERSION, 0) == BuildConfig.VERSION_CODE.toLong()) return
        appScope.launch {
            val result = runCatching { GlanceAppWidgetManager(this@HomeyWidgetApplication).setWidgetPreviews(HomeyWidgetReceiver::class) }
            if (result.getOrNull() == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) {
                prefs.edit { putLong(PREVIEW_VERSION, BuildConfig.VERSION_CODE.toLong()) }
            }
        }
    }

    private companion object {
        const val PREVIEW_VERSION = "previewVersion"
    }
}

val Context.app: HomeyWidgetApplication
    get() = applicationContext as HomeyWidgetApplication
