package no.synth.homeywidget.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import kotlinx.coroutines.launch
import no.synth.homeywidget.app
import no.synth.homeywidget.model.withoutWidgets

/** The resizable widget that shows a panel. The subclasses are small fixed-size widgets with their own buttons. */
open class HomeyWidgetReceiver(slots: Int? = null) : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = HomeyPanelWidget(slots)

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val app = context.app
        app.appScope.launch {
            app.configStore.update { it.withoutWidgets(appWidgetIds.toSet()) }
        }
    }

    companion object {
        /** Every widget receiver, with the buttons a widget of that kind has room for; null for a panel. */
        val all = listOf(
            HomeyWidgetReceiver::class.java to null,
            OneButtonWidgetReceiver::class.java to 1,
            TwoButtonWidgetReceiver::class.java to 2,
            ThreeButtonWidgetReceiver::class.java to 3,
        )

        /** The buttons a placed widget has room for, or null for a panel widget. */
        fun slotsOf(context: Context, widgetId: Int): Int? {
            val name = AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId)?.provider?.className
            return all.firstOrNull { it.first.name == name }?.second
        }

        /** The ids of all placed widgets of this app. */
        fun allWidgetIds(context: Context): Set<Int> {
            val manager = AppWidgetManager.getInstance(context)
            return all.flatMap { (receiver, _) -> manager.getAppWidgetIds(ComponentName(context, receiver)).asList() }.toSet()
        }
    }
}

class OneButtonWidgetReceiver : HomeyWidgetReceiver(1)
class TwoButtonWidgetReceiver : HomeyWidgetReceiver(2)
class ThreeButtonWidgetReceiver : HomeyWidgetReceiver(3)
