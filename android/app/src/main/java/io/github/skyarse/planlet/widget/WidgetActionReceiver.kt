package io.github.skyarse.planlet.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.skyarse.planlet.MainActivity
import io.github.skyarse.planlet.PlanletApp
import io.github.skyarse.planlet.notifications.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Non-exported receiver for internal widget actions (inline completion and API < 31 open fallback).
 */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            PlanletWidgetProvider.ACTION_REFRESH -> PlanletWidgetProvider.notifyDataChanged(context)
            PlanletWidgetProvider.ACTION_ITEM_CLICK -> {
                val taskId = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID) ?: return
                val subAction = intent.getStringExtra(PlanletWidgetProvider.EXTRA_WIDGET_ACTION)
                    ?: PlanletWidgetProvider.SUB_ACTION_OPEN
                if (subAction == PlanletWidgetProvider.SUB_ACTION_COMPLETE) {
                    val app = context.applicationContext as PlanletApp
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            app.repository.toggleTaskChecked(taskId, true)
                        } finally {
                            PlanletWidgetProvider.notifyDataChanged(context)
                            pendingResult.finish()
                        }
                    }
                } else {
                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        putExtra(ReminderScheduler.EXTRA_TASK_ID, taskId)
                    }
                    context.startActivity(openIntent)
                }
            }
        }
    }
}
