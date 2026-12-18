package no.synth.homeywidget.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.launch
import no.synth.homeywidget.app

/** Gives a widget the app just pinned its panel, so that it does not ask for one. */
class PinnedWidgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val panelId = intent.getStringExtra(EXTRA_PANEL_ID)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID || panelId == null) return
        val app = context.app
        val pending = goAsync()
        app.appScope.launch {
            try {
                app.configStore.update { it.copy(widgetPanels = it.widgetPanels + (widgetId to panelId)) }
                HomeyPanelWidget().updateAll(app)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_PANEL_ID = "panelId"
    }
}
