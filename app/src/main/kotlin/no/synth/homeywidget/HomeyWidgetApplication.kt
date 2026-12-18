package no.synth.homeywidget

import android.app.Application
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
    }
}

val android.content.Context.app: HomeyWidgetApplication
    get() = applicationContext as HomeyWidgetApplication
