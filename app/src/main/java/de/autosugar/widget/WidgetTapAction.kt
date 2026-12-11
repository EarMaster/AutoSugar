package de.autosugar.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import de.autosugar.car.GlucoseMonitorService

/**
 * A tap on the widget. Never opens a phone screen: the same widget is rendered inside Android
 * Auto, where a phone activity would end up in front of the driver (ADR 002).
 */
class WidgetTapAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        GlucoseMonitorService.start(context)
        GlucoseWidget.refreshAll(context)
    }
}
