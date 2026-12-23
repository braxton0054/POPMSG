package com.example.sms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.data.AppDatabase
import com.example.data.ScheduledSmsEntity
import com.example.data.ScheduledSmsStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Local scheduled SMS manager using AlarmManager.setAndAllowWhileIdle().
 * Requires NO restricted SCHEDULE_EXACT_ALARM permission and persists schedules in Room.
 */
object ScheduledSmsScheduler {
    const val ACTION_SEND_SCHEDULED_SMS = "com.example.sms.ACTION_SEND_SCHEDULED_SMS"
    const val EXTRA_SCHEDULED_ID = "extra_scheduled_id"

    private fun pendingIntentFor(context: Context, scheduledId: String): PendingIntent {
        val intent = Intent(context, ScheduledSmsReceiver::class.java).apply {
            action = ACTION_SEND_SCHEDULED_SMS
            putExtra(EXTRA_SCHEDULED_ID, scheduledId)
        }
        val requestCode = scheduledId.hashCode() and 0x7FFFFFFF
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(context: Context, item: ScheduledSmsEntity) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerAt = item.scheduledAtMs.coerceAtLeast(System.currentTimeMillis() + 5_000L)
        val pi = pendingIntentFor(context, item.id)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    fun cancel(context: Context, scheduledId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(pendingIntentFor(context, scheduledId))
    }

    suspend fun rescheduleAllPending(context: Context) {
        val dao = AppDatabase.getInstance(context).chatDao()
        val pending = dao.getPendingScheduledSmsOnce()
        val now = System.currentTimeMillis()
        pending.forEach { item ->
            if (item.scheduledAtMs <= now + 5_000L) {
                // Past due after reboot — schedule immediately in 5 seconds
                schedule(context, item.copy(scheduledAtMs = now + 5_000L))
            } else {
                schedule(context, item)
            }
        }
    }
}

private val ScheduledScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class ScheduledSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext
        val pending = goAsync()
        ScheduledScope.launch {
            try {
                when (action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        ScheduledSmsScheduler.rescheduleAllPending(appContext)
                    }
                    ScheduledSmsScheduler.ACTION_SEND_SCHEDULED_SMS -> {
                        val id = intent.getStringExtra(ScheduledSmsScheduler.EXTRA_SCHEDULED_ID)
                            ?: return@launch
                        val dao = AppDatabase.getInstance(appContext).chatDao()
                        val item = dao.getScheduledSmsById(id) ?: return@launch
                        if (item.status != ScheduledSmsStatus.PENDING.name) return@launch

                        val dataSource = SmsDataSource(appContext)
                        val result = dataSource.sendRealSms(
                            phoneNumber = item.rawAddress,
                            messageBody = item.body,
                            tempId = "sched_${item.id}",
                            subscriptionId = item.subscriptionId
                        )
                        if (result.isSuccess) {
                            dao.upsertScheduledSms(
                                item.copy(status = ScheduledSmsStatus.SENT.name, errorDetail = null)
                            )
                            SmsEventBus.emitIncoming(
                                IncomingSmsEvent(item.rawAddress, item.body, System.currentTimeMillis())
                            )
                            SmsNotificationHelper.showSystemInfoNotification(
                                context = appContext,
                                notifId = 901_000 + (item.id.hashCode() and 0x0FFF),
                                title = "Scheduled SMS sent",
                                body = "To ${item.displayName}: ${item.body.take(80)}"
                            )
                        } else {
                            val err = result.exceptionOrNull()?.message ?: "Could not send scheduled SMS"
                            dao.upsertScheduledSms(
                                item.copy(status = ScheduledSmsStatus.FAILED.name, errorDetail = err)
                            )
                            SmsNotificationHelper.showSystemInfoNotification(
                                context = appContext,
                                notifId = 901_000 + (item.id.hashCode() and 0x0FFF),
                                title = "Scheduled SMS failed",
                                body = "To ${item.displayName}: $err"
                            )
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
