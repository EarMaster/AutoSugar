package de.autosugar.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import de.autosugar.car.GlucoseMonitorService

class GlucoseWidgetReceiver : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = GlucoseWidget()

    /** First widget placed: keep it honest with the safety-net redraw and start monitoring. */
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetRefreshWorker.enqueue(context)
        GlucoseMonitorService.start(context)
    }

    /** Last widget removed. */
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetRefreshWorker.cancel(context)
        GlucoseMonitorService.reevaluate(context)
    }
}
