package io.github.skyarse.planlet.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import io.github.skyarse.planlet.MainActivity
import io.github.skyarse.planlet.PlanletApp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.data.UserSettings
import io.github.skyarse.planlet.notifications.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class PlanletWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_REFRESH -> notifyDataChanged(context)
            ACTION_ITEM_CLICK -> {
                val taskId = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID) ?: return
                val subAction = intent.getStringExtra(EXTRA_WIDGET_ACTION) ?: SUB_ACTION_OPEN
                if (subAction == SUB_ACTION_COMPLETE) {
                    val app = context.applicationContext as PlanletApp
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            app.repository.toggleTaskChecked(taskId, true)
                        } finally {
                            notifyDataChanged(context)
                            pendingResult.finish()
                        }
                    }
                } else {
                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(ReminderScheduler.EXTRA_TASK_ID, taskId)
                    }
                    context.startActivity(openIntent)
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "io.github.skyarse.planlet.widget.ACTION_REFRESH"
        const val ACTION_ITEM_CLICK = "io.github.skyarse.planlet.widget.ACTION_ITEM_CLICK"
        const val EXTRA_QUICK_ADD = "planlet_quick_add"
        const val EXTRA_WIDGET_ACTION = "widget_action"
        const val SUB_ACTION_OPEN = "open"
        const val SUB_ACTION_COMPLETE = "complete"

        fun notifyDataChanged(context: Context) {
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, PlanletWidgetProvider::class.java))
            if (ids.isEmpty()) return
            @Suppress("DEPRECATION")
            mgr.notifyAppWidgetViewDataChanged(ids, R.id.widget_task_list)
            for (id in ids) {
                updateWidget(appCtx, mgr, id)
            }
        }

        private fun resolveHeaderTitle(context: Context): String {
            val app = context.applicationContext as? PlanletApp ?: return context.getString(R.string.widget_title_today)
            return when (val filter = app.preferences.settings.value.widgetFilter) {
                UserSettings.WIDGET_FILTER_TODAY -> context.getString(R.string.widget_title_today)
                UserSettings.WIDGET_FILTER_ALL -> "${context.getString(R.string.app_name)} · ${context.getString(R.string.nav_all_tasks)}"
                else -> {
                    val project = runBlocking(Dispatchers.IO) { app.database.dao().getProject(filter) }
                    if (project != null) {
                        val prefix = if (project.emoji.isNotBlank()) "${project.emoji} " else ""
                        "$prefix${project.name}"
                    } else {
                        context.getString(R.string.widget_title_today)
                    }
                }
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_planlet)
            views.setTextViewText(R.id.widget_title, resolveHeaderTitle(context))

            val serviceIntent = Intent(context, PlanletWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.widget_task_list, serviceIntent)
            views.setEmptyView(R.id.widget_task_list, R.id.widget_empty)

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPi = PendingIntent.getActivity(
                context,
                1001,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_title, openAppPi)

            val addIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_QUICK_ADD, true)
            }
            val addPi = PendingIntent.getActivity(
                context,
                1002,
                addIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_add_btn, addPi)

            // Broadcast template lets checkbox complete inline and row body open task in app
            val itemBroadcast = Intent(context, PlanletWidgetProvider::class.java).apply {
                action = ACTION_ITEM_CLICK
            }
            val itemBroadcastPi = PendingIntent.getBroadcast(
                context,
                1003,
                itemBroadcast,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_task_list, itemBroadcastPi)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
