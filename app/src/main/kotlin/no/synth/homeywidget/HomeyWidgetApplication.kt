package no.synth.homeywidget

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import no.synth.homeywidget.data.ConfigStore
import no.synth.homeywidget.data.DemoHomey
import no.synth.homeywidget.data.DemoNames
import no.synth.homeywidget.data.HomeyDiscovery
import no.synth.homeywidget.data.HomeyRepository
import no.synth.homeywidget.data.KeystoreSecretCipher
import no.synth.homeywidget.data.hasLocalNetworkAccess
import no.synth.homeywidget.data.mayReachLocalNetwork
import no.synth.homeywidget.widget.HomeyPanelWidget
import no.synth.homeywidget.widget.HomeyWidgetReceiver
import timber.log.Timber

class HomeyWidgetApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val configStore by lazy { ConfigStore.create(this) }
    val homey by lazy {
        HomeyRepository(
            configStore, KeystoreSecretCipher(), appScope,
            locate = { id -> if (hasLocalNetworkAccess() && mayReachLocalNetwork()) discovery.locate(id) else null },
            preferCloud = { !mayReachLocalNetwork() || !hasLocalNetworkAccess() },
            demo = lazy { DemoHomey(DemoNames.from(this)) },
        )
    }
    val discovery by lazy { HomeyDiscovery(this) }

    private var locales: LocaleList? = null

    /** A new app language reaches the widgets here; they draw their text in the app's language. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.locales != locales) {
            locales = newConfig.locales
            appScope.launch { HomeyPanelWidget().updateAll(this@HomeyWidgetApplication) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        locales = resources.configuration.locales
        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())
        publishWidgetPreview()
    }

    /** Sends the generated picker preview once per version; the launcher limits how often it is taken. */
    private fun publishWidgetPreview() {
        if (Build.VERSION.SDK_INT < 35) return
        val prefs = getSharedPreferences("widget", MODE_PRIVATE)
        // The version name has the commit, so a new build sends a new preview even with the same code.
        if (prefs.getString(PREVIEW_VERSION, null) == BuildConfig.VERSION_NAME) return
        appScope.launch {
            val manager = GlanceAppWidgetManager(this@HomeyWidgetApplication)
            val results = HomeyWidgetReceiver.all.map { (receiver, _) ->
                runCatching { manager.setWidgetPreviews(receiver.kotlin) }.getOrNull()
            }
            if (results.all { it == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS }) {
                prefs.edit { putString(PREVIEW_VERSION, BuildConfig.VERSION_NAME) }
            }
        }
    }

    private companion object {
        const val PREVIEW_VERSION = "previewVersionName"
    }
}

val Context.app: HomeyWidgetApplication
    get() = applicationContext as HomeyWidgetApplication
