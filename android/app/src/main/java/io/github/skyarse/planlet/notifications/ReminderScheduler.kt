package io.github.skyarse.planlet.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.skyarse.planlet.R
import io.github.skyarse.planlet.data.AppPreferences
import io.github.skyarse.planlet.data.PlanletDao
import io.github.skyarse.planlet.data.TaskEntity
import io.github.skyarse.planlet.util.LocaleHelper
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class ReminderScheduler(
    private val context: Context,
    private val preferences: AppPreferences
) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun ensureChannel() {
        val locCtx = LocaleHelper.localizeContext(context, preferences.settings.value.language)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            locCtx.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = locCtx.getString(R.string.notification_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    suspend fun cancelAll(dao: PlanletDao) {
        for (taskId in dao.getAllTaskIds()) {
            cancelForTask(taskId)
        }
    }

    suspend fun rescheduleAll(dao: PlanletDao) {
        if (!preferences.settings.value.notificationsEnabled) {
            cancelAll(dao)
            return
        }
        ensureChannel()
        val now = System.currentTimeMillis()
        val tasks = dao.getActiveTasksWithDue()
        for (task in tasks) {
            scheduleForTask(task, now)
        }
    }

    fun scheduleForTask(task: TaskEntity, nowMs: Long = System.currentTimeMillis()) {
        cancelForTask(task.id)
        val settings = preferences.settings.value
        if (!settings.notificationsEnabled) return
        if (task.checked) return
        val triggerMs = computeTriggerEpochMs(
            task = task,
            morningReminderForDateOnly = settings.morningReminderForDateOnly
        ) ?: return
        if (triggerMs < nowMs - 60_000L) return

        val pendingIntent = buildPendingIntent(task.id, task.title, triggerMs)
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
        try {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
        }
    }

    fun cancelForTask(taskId: String) {
        val pendingIntent = buildPendingIntent(taskId, "")
        alarmManager.cancel(pendingIntent)
    }

    private fun buildPendingIntent(taskId: String, title: String, triggerMs: Long = 0L): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMINDER
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_TASK_TITLE, title)
            putExtra(EXTRA_TRIGGER, triggerMs)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(taskId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val CHANNEL_ID = "planlet_task_reminders"
        const val ACTION_REMINDER = "io.github.skyarse.planlet.ACTION_REMINDER"
        const val ACTION_COMPLETE_TASK = "io.github.skyarse.planlet.ACTION_COMPLETE_TASK"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_TRIGGER = "scheduled_trigger_ms"
        const val EXTRA_TASK_TITLE = "task_title"

        fun requestCodeFor(taskId: String): Int = taskId.hashCode() and 0x7fffffff

        fun computeTriggerEpochMs(
            task: TaskEntity,
            zone: ZoneId = ZoneId.systemDefault(),
            morningReminderForDateOnly: Boolean = false
        ): Long? {
            if (task.dueDateIso.isNullOrBlank()) return null
            if (task.dueHasTime && task.reminderMinutesBefore == null) return null
            val baseEpochMs = if (task.dueHasTime && task.dueEpochMs != null) {
                task.dueEpochMs
            } else {
                // Date-only tasks notify at 09:00 local time if an explicit reminder or morning date-only reminder is enabled
                if (task.reminderMinutesBefore == null && !morningReminderForDateOnly) return null
                val date = try {
                    LocalDate.parse(task.dueDateIso)
                } catch (_: Exception) {
                    return null
                }
                date.atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
            }
            val offsetMinutes = task.reminderMinutesBefore ?: 0
            return baseEpochMs - offsetMinutes * 60_000L
        }
    }
}
