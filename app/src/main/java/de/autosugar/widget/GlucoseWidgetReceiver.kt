package de.autosugar.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import de.autosugar.car.GlucoseMonitorService
import de.autosugar.car.MonitorStarter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class GlucoseWidgetReceiver : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = GlucoseWidget()

    /** First widget placed: keep it honest with the safety-net redraw and start monitoring. */
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetRefreshWorker.enqueue(context)
        // onEnabled is synchronous and Glance already manages this receiver's goAsync(); the start
        // is short, so a detached scope is enough here.
        CoroutineScope(Dispatchers.Default).launch { MonitorStarter.startIfWanted(context) }
    }

    /** Last widget removed. */
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetRefreshWorker.cancel(context)
        GlucoseMonitorService.reevaluate(context)
    }
}
