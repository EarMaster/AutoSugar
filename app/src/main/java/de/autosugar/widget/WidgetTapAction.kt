package de.autosugar.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import de.autosugar.car.GlucoseMonitorService

/**
 * A tap on the widget: starts monitoring, or fetches a fresh reading if monitoring already runs.
 * It never opens a *phone* screen: the same widget is rendered inside Android Auto, where a phone
 * activity would end up in front of the driver (ADR 002).
 *
 * Bringing the car app to the front while Android Auto is connected was decided but is not built:
 * `CarPendingIntent.getCarApp` only works for actions the Android Auto host itself fires from a car
 * notification (it needs a host-supplied binder extra), never for an intent the app sends. See
 * ADR 004 and the spec's open points.
 */
class WidgetTapAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (GlucoseMonitorService.isRunning) {
            GlucoseMonitorService.refresh(context)
        } else {
            GlucoseMonitorService.start(context)
        }
        GlucoseWidget.refreshAll(context)
    }
}
