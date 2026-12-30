package io.github.skyarse.planlet.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import io.github.skyarse.planlet.MainActivity
import io.github.skyarse.planlet.PlanletApp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.data.UserSettings
import io.github.skyarse.planlet.notifications.ReminderScheduler
import io.github.skyarse.planlet.util.LocaleHelper
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class PlanletWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        PlanletWidgetFactory(applicationContext)
}

internal fun widgetTasks(active: List<TaskEntity>, filter: String, today: String): List<TaskEntity> =
    when (filter) {
        UserSettings.WIDGET_FILTER_TODAY -> active.filter { !it.dueDateIso.isNullOrBlank() && it.dueDateIso <= today }
        UserSettings.WIDGET_FILTER_ALL -> active
        else -> active.filter { it.projectId == filter }
    }.take(25)

private class PlanletWidgetFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {
    private var items: List<TaskEntity> = emptyList()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        val app = context.applicationContext as PlanletApp
        val allActive = try {
            app.database.dao().getActiveTopLevelTasksSync()
        } catch (_: Exception) {
            emptyList()
        }
        val filter = app.preferences.settings.value.widgetFilter
        val todayIso = LocalDate.now().toString()
        items = widgetTasks(allActive, filter, todayIso)
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_task_item)
        val task = items.getOrNull(position) ?: return views
        views.setTextViewText(R.id.widget_item_title, task.title)

        val app = context.applicationContext as PlanletApp
        val settings = app.preferences.settings.value
        val zone = ZoneId.systemDefault()
        val locale = LocaleHelper.localeFor(settings.language)
        val locCtx = LocaleHelper.localizeContext(context, settings.language)

        val metaParts = mutableListOf<String>()
        if (!task.dueDateIso.isNullOrBlank()) {
            val today = LocalDate.now(zone)
            val dateLabel = runCatching { LocalDate.parse(task.dueDateIso) }.getOrNull()?.let { d ->
                when (d) {
                    today -> locCtx.getString(R.string.date_today)
                    today.plusDays(1) -> locCtx.getString(R.string.date_tomorrow)
                    today.minusDays(1) -> locCtx.getString(R.string.date_yesterday)
                    else -> {
                        val pattern = if (d.year == today.year) "d MMM" else "d MMM yyyy"
                        d.format(DateTimeFormatter.ofPattern(pattern, locale))
                    }
                }
            } ?: task.dueDateIso
            val timeSuffix = if (task.dueHasTime && task.dueEpochMs != null) {
                val timeFmt = DateTimeFormatter.ofPattern(
                    if (settings.use24HourClock) "HH:mm" else "h:mm a",
                    locale
                ).withZone(zone)
                " " + timeFmt.format(Instant.ofEpochMilli(task.dueEpochMs))
            } else ""
            metaParts.add(dateLabel + timeSuffix)
        }
        val labels = task.labelsList()
        if (labels.isNotEmpty()) {
            metaParts.add(labels.joinToString(" ") { "#$it" })
        }
        views.setTextViewText(R.id.widget_item_meta, metaParts.joinToString(" · "))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val baseReqCode = (task.id.hashCode() and 0x3fffffff) * 2
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(ReminderScheduler.EXTRA_TASK_ID, task.id)
            }
            val openPi = PendingIntent.getActivity(
                context,
                baseReqCode,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickResponse(
                R.id.widget_item_body,
                RemoteViews.RemoteResponse.fromPendingIntent(openPi)
            )

            val completeIntent = Intent(context, WidgetActionReceiver::class.java).apply {
                action = PlanletWidgetProvider.ACTION_ITEM_CLICK
                putExtra(ReminderScheduler.EXTRA_TASK_ID, task.id)
                putExtra(PlanletWidgetProvider.EXTRA_WIDGET_ACTION, PlanletWidgetProvider.SUB_ACTION_COMPLETE)
            }
            val completePi = PendingIntent.getBroadcast(
                context,
                baseReqCode + 1,
                completeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickResponse(
                R.id.widget_item_check,
                RemoteViews.RemoteResponse.fromPendingIntent(completePi)
            )
        } else {
            val openFill = Intent().apply {
                putExtra(ReminderScheduler.EXTRA_TASK_ID, task.id)
                putExtra(PlanletWidgetProvider.EXTRA_WIDGET_ACTION, PlanletWidgetProvider.SUB_ACTION_OPEN)
            }
            views.setOnClickFillInIntent(R.id.widget_item_body, openFill)

            val completeFill = Intent().apply {
                putExtra(ReminderScheduler.EXTRA_TASK_ID, task.id)
                putExtra(PlanletWidgetProvider.EXTRA_WIDGET_ACTION, PlanletWidgetProvider.SUB_ACTION_COMPLETE)
            }
            views.setOnClickFillInIntent(R.id.widget_item_check, completeFill)
        }
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = items.getOrNull(position)?.id?.hashCode()?.toLong() ?: position.toLong()
    override fun hasStableIds(): Boolean = true
}
