package io.github.skyarse.planlet.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import io.github.skyarse.planlet.PlanletApp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.notifications.ReminderScheduler
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class PlanletWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        PlanletWidgetFactory(applicationContext)
}

private class PlanletWidgetFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {
    private var items: List<TaskEntity> = emptyList()
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

    override fun onCreate() {}

    override fun onDataSetChanged() {
        val app = context.applicationContext as PlanletApp
        val allActive = try {
            app.database.dao().getActiveTopLevelTasksSync()
        } catch (_: Exception) {
            emptyList()
        }
        val todayIso = LocalDate.now().toString()
        val dueTodayOrOverdue = allActive.filter { !it.dueDateIso.isNullOrBlank() && it.dueDateIso <= todayIso }
        items = if (dueTodayOrOverdue.isNotEmpty()) {
            dueTodayOrOverdue.take(25)
        } else {
            allActive.take(25)
        }
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_task_item)
        val task = items.getOrNull(position) ?: return views
        views.setTextViewText(R.id.widget_item_title, task.title)

        val metaParts = mutableListOf<String>()
        if (!task.dueDateIso.isNullOrBlank()) {
            val timeSuffix = if (task.dueHasTime && task.dueEpochMs != null) {
                " " + timeFmt.format(Instant.ofEpochMilli(task.dueEpochMs))
            } else ""
            metaParts.add(task.dueDateIso + timeSuffix)
        }
        val labels = task.labelsList()
        if (labels.isNotEmpty()) {
            metaParts.add(labels.joinToString(" ") { "#$it" })
        }
        views.setTextViewText(R.id.widget_item_meta, metaParts.joinToString(" · "))

        val fillIn = Intent().apply {
            putExtra(ReminderScheduler.EXTRA_TASK_ID, task.id)
        }
        views.setOnClickFillInIntent(R.id.widget_item_root, fillIn)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = items.getOrNull(position)?.id?.hashCode()?.toLong() ?: position.toLong()
    override fun hasStableIds(): Boolean = true
}
