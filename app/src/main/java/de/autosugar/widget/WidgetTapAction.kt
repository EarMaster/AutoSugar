package de.autosugar.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.car.app.notification.CarPendingIntent
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import de.autosugar.car.AutoSugarCarAppService
import de.autosugar.car.CarConnectionProbe
import de.autosugar.car.GlucoseMonitorService

/**
 * A tap on the widget.
 *
 * With Android Auto connected it brings the AutoSugar car app to the front on the car screen
 * (and makes sure monitoring runs). Otherwise it starts monitoring, or fetches a fresh reading if
 * monitoring already runs. It never opens a *phone* screen: the same widget is rendered inside
 * Android Auto, where a phone activity would end up in front of the driver (ADR 002).
 */
class WidgetTapAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (CarConnectionProbe.isConnected(context)) {
            GlucoseMonitorService.start(context)
            runCatching {
                CarPendingIntent.getCarApp(
                    context,
                    0,
                    Intent().setComponent(ComponentName(context, AutoSugarCarAppService::class.java)),
                    0,
                ).send()
            }
        } else if (GlucoseMonitorService.isRunning) {
            GlucoseMonitorService.refresh(context)
        } else {
            GlucoseMonitorService.start(context)
        }
        GlucoseWidget.refreshAll(context)
    }
}
