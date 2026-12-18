package no.synth.homeywidget.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import kotlinx.coroutines.launch
import no.synth.homeywidget.app

class HomeyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = HomeyPanelWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val app = context.app
        app.appScope.launch {
            app.configStore.update { it.copy(widgetPanels = it.widgetPanels - appWidgetIds.toSet()) }
        }
    }
}
