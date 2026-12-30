package io.github.skyarse.planlet.notifications

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.skyarse.planlet.MainActivity
import io.github.skyarse.planlet.PlanletApp
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.util.LocaleHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID) ?: return
        val app = context.applicationContext as PlanletApp
        val notificationId = ReminderScheduler.requestCodeFor(taskId)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        when (intent.action) {
            ReminderScheduler.ACTION_COMPLETE_TASK -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        app.repository.toggleTaskChecked(taskId, true)
                        manager.cancel(notificationId)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ReminderScheduler.ACTION_REMINDER -> {
                if (!app.preferences.settings.value.notificationsEnabled) {
                    return
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    return
                }
                val locCtx = LocaleHelper.localizeContext(context, app.preferences.settings.value.language)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val task = app.database.dao().getTask(taskId)
                        if (task == null || task.checked) return@launch
                        val trigger = ReminderScheduler.computeTriggerEpochMs(
                            task, morningReminderForDateOnly = app.preferences.settings.value.morningReminderForDateOnly
                        ) ?: return@launch
                        if (trigger != intent.getLongExtra(ReminderScheduler.EXTRA_TRIGGER, trigger) ||
                            trigger > System.currentTimeMillis()) return@launch
                        val project = app.database.dao().getProject(task.projectId)
                        app.reminderScheduler.ensureChannel()

                        val openIntent = Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(ReminderScheduler.EXTRA_TASK_ID, taskId)
                        }
                        val openPending = PendingIntent.getActivity(
                            context,
                            notificationId,
                            openIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )

                        val doneIntent = Intent(context, ReminderReceiver::class.java).apply {
                            action = ReminderScheduler.ACTION_COMPLETE_TASK
                            putExtra(ReminderScheduler.EXTRA_TASK_ID, taskId)
                        }
                        val donePending = PendingIntent.getBroadcast(
                            context,
                            notificationId xor 0x3f3f,
                            doneIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )

                        val subtitle = project?.name?.takeIf { it.isNotBlank() }
                            ?: locCtx.getString(R.string.nav_inbox)

                        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
                            .setSmallIcon(R.drawable.ic_notification)
                            .setContentTitle(task.title.ifBlank { locCtx.getString(R.string.app_name) })
                            .setContentText(subtitle)
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .setAutoCancel(true)
                            .setContentIntent(openPending)
                            .addAction(0, locCtx.getString(R.string.action_mark_done), donePending)
                            .build()

                        manager.notify(notificationId, notification)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
