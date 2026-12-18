package com.mysuperapp.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.mysuperapp.MainActivity
import com.mysuperapp.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

object BillReminders {
    private const val CHANNEL = "bill_reminders"
    const val ACTION = "com.mysuperapp.BILL_REMINDER"
    const val OPEN_BILLS = "com.mysuperapp.OPEN_BILLS"

    fun enabled(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance !=
            NotificationManager.IMPORTANCE_NONE

    private fun reminderAt(bill: Bill, today: LocalDate): Long? {
        val days = bill.reminderDays ?: return null
        if (bill.paid || bill.notified || bill.due < today) return null
        return bill.due.minusDays(days.toLong()).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    @Synchronized
    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, BillReminderReceiver::class.java).setAction(ACTION)
        val next = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val today = LocalDate.now()
        val time = if (enabled(context)) SmsStore.get(context).bills().mapNotNull { reminderAt(it, today) }.minOrNull() else null
        if (time == null) alarms.cancel(next)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(time, System.currentTimeMillis() + 1_000), next)
    }

    @Synchronized
    fun deliver(context: Context) {
        if (!enabled(context)) return
        val store = SmsStore.get(context)
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Bill reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).setAction(OPEN_BILLS)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        val today = LocalDate.now()
        val now = System.currentTimeMillis()
        for (bill in store.bills()) {
            if ((reminderAt(bill, today) ?: continue) > now || !store.setBillNotified(bill, true)) continue
            val text = if (bill.due == today) "${bill.name} is due today." else "${bill.name} is due ${bill.due}."
            try {
                notifications.notify("bill:${bill.id}", 0, Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_reminder)
                    .setContentTitle("Bill reminder").setContentText(text).setContentIntent(open)
                    .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build())
            } catch (_: SecurityException) {
                store.setBillNotified(bill, false)
            }
        }
    }

    fun dismiss(context: Context, id: Long) {
        context.getSystemService(NotificationManager::class.java).cancel("bill:$id", 0)
    }
}

class BillReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.action == BillReminders.ACTION) BillReminders.deliver(context)
                BillReminders.schedule(context)
            } finally {
                pending.finish()
            }
        }
    }
}
