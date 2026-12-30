package app.aaps.car

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.widget.RemoteViews
import app.aaps.R
import app.aaps.core.interfaces.di.injectMetroMembers
import app.aaps.core.interfaces.notifications.NotificationHolder
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/** The glucose on the home screen of the phone, in two sizes. A touch opens the app. */
class GlucoseWidget : AppWidgetProvider() {

    @Inject lateinit var widgets: GlucoseWidgets

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        context.injectMetroMembers(this)
        widgets.draw()
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        context.injectMetroMembers(this)
        widgets.draw()
    }
}

@SingleIn(AppScope::class)
@Inject
class GlucoseWidgets(private val context: Context, private val notificationHolder: NotificationHolder) {

    @Volatile private var last: Glance? = null

    fun show(glance: Glance) {
        last = glance
        draw()
    }

    fun draw() {
        val glance = last ?: return
        val manager = AppWidgetManager.getInstance(context) ?: return
        manager.getAppWidgetIds(ComponentName(context, GlucoseWidget::class.java)).forEach { manager.updateAppWidget(it, views(glance, manager.getAppWidgetOptions(it))) }
    }

    private fun views(glance: Glance, options: Bundle): RemoteViews {
        val upright = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val wide = options.getInt(if (upright) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).takeIf { it > 0 } ?: 160
        val high = options.getInt(if (upright) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).takeIf { it > 0 } ?: 90
        // Sharp on the phone, and never so large that the phone refuses it
        val scale = min(context.resources.displayMetrics.density, LONGEST / maxOf(wide, high))
        val at = glance.measuredAt?.let { "kl. " + SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(it)) }
        return RemoteViews(context.packageName, R.layout.widget_glucose).apply {
            setImageViewBitmap(R.id.picture, GlucosePicture.forWidget(glance, (wide * scale).toInt(), (high * scale).toInt(), at, graph = high >= WITH_GRAPH))
            setContentDescription(R.id.picture, listOfNotNull("Blodsukker", glance.number, glance.state.word, at).joinToString(" "))
            setOnClickPendingIntent(R.id.picture, notificationHolder.openAppIntent())
        }
    }

    private companion object {

        const val LONGEST = 1000f

        /** From this height, in dp, there is room for the graph. */
        const val WITH_GRAPH = 130
    }
}
