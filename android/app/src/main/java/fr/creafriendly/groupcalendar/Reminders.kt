package fr.creafriendly.groupcalendar

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.creafriendly.groupcalendar.data.ApiException
import fr.creafriendly.groupcalendar.data.Occurrence
import fr.creafriendly.groupcalendar.data.OfflineException
import fr.creafriendly.groupcalendar.data.Repository
import fr.creafriendly.groupcalendar.ui.Strings
import fr.creafriendly.groupcalendar.ui.capitalized
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * When to remind [userId] of an occurrence: 30 minutes before an event with a time,
 * 20:00 the day before anything else. Null when it does not concern them (it has participants and they are not one)
 * or it is a task already done.
 */
fun reminderTime(o: Occurrence, userId: Int): LocalDateTime? {
    if (o.people.isNotEmpty() && userId !in o.people) return null
    if (o.kind == "task" && o.done) return null
    return if (o.kind == "event" && !o.allDay) o.startDt.minusMinutes(30) else o.startDay.minusDays(1).atTime(20, 0)
}

/** Notification text: when the block takes place / is due. */
fun reminderText(o: Occurrence, s: Strings): String {
    if (o.kind == "event" && !o.allDay) return s("notif_event", "time" to o.startDt.format(DateTimeFormatter.ofPattern("HH:mm")))
    val date = o.startDay.format(DateTimeFormatter.ofPattern("EEEE d MMMM", s.locale))
    return s(if (o.kind == "task") "notif_task" else "notif_tomorrow", "date" to date)
}

/**
 * Reminders are local alarms, planned for the next days from the user's groups.
 * A worker re-plans them every few hours, after each change made in the app, at start up and after a reboot.
 */
object Reminders {
    private const val CHANNEL = "reminders"
    private const val PERIODIC = "reminders_periodic"
    private const val NOW = "reminders_now"
    private const val PREFS = "reminders"
    const val EXTRA_GROUP = "group_id"

    // Each user's choices, kept on this phone (they only concern this user, not the other group members)

    fun enabled(context: Context, userId: Int): Boolean = !prefs(context).getBoolean("off_$userId", false)

    fun setEnabled(context: Context, userId: Int, on: Boolean) {
        prefs(context).edit().putBoolean("off_$userId", !on).apply()
        refresh(context)
    }

    private fun mutedGroups(context: Context, userId: Int): Set<String> = prefs(context).getStringSet("muted_$userId", emptySet())!!

    fun groupEnabled(context: Context, userId: Int, groupId: Int): Boolean = groupId.toString() !in mutedGroups(context, userId)

    fun setGroupEnabled(context: Context, userId: Int, groupId: Int, on: Boolean) {
        val muted = mutedGroups(context, userId).let { if (on) it - groupId.toString() else it + groupId.toString() }
        prefs(context).edit().putStringSet("muted_$userId", muted).apply()
        refresh(context)
    }

    /** Plans the reminders again now, and keeps doing it periodically. */
    fun refresh(context: Context) {
        val work = WorkManager.getInstance(context)
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ReminderWorker>(6, TimeUnit.HOURS).build())
        work.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ReminderWorker>().build())
    }

    /** Signed out: no more reminders. */
    fun stop(context: Context) {
        val work = WorkManager.getInstance(context)
        work.cancelUniqueWork(PERIODIC)
        work.cancelUniqueWork(NOW)
        cancelAlarms(context)
        NotificationManagerCompat.from(context).cancelAll()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun alarmIntent(context: Context, code: Int, extras: Intent.() -> Unit = {}): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_NOTIFY).apply(extras)
        return PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun cancelAlarms(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val prefs = prefs(context)
        prefs.getStringSet("codes", emptySet())!!.forEach { alarms.cancel(alarmIntent(context, it.toInt())) }
        prefs.edit().remove("codes").apply()
    }

    /** Replaces every planned alarm by [reminders]. */
    fun plan(context: Context, reminders: List<Reminder>) {
        cancelAlarms(context)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        val codes = mutableSetOf<String>()
        for (r in reminders) {
            val pending = alarmIntent(context, r.code) {
                putExtra("code", r.code)
                putExtra("title", r.title)
                putExtra("text", r.text)
                putExtra("group_name", r.groupName)
                putExtra(EXTRA_GROUP, r.groupId)
            }
            val at = r.at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            codes += r.code.toString()
        }
        prefs(context).edit().putStringSet("codes", codes).apply()
    }

    fun notify(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val s = Strings.load(context, Repository(context).language)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, s("notif_channel"), NotificationManager.IMPORTANCE_HIGH))
        val code = intent.getIntExtra("code", 0)
        val open = Intent(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_GROUP, intent.getIntExtra(EXTRA_GROUP, -1))
        val tap = PendingIntent.getActivity(context, code, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = intent.getStringExtra("text")
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(intent.getStringExtra("title"))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText(intent.getStringExtra("group_name"))
            .setColor(0xFF4A0000.toInt())
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        manager.notify(code, notification)
    }
}

class Reminder(val code: Int, val at: LocalDateTime, val title: String, val text: String, val groupId: Int, val groupName: String)

/** Downloads the coming days of every group (or uses the offline copy) and plans their reminders. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = Repository(applicationContext)
        val user = repo.savedUser() ?: return Result.success().also { Reminders.stop(applicationContext) }
        if (!Reminders.enabled(applicationContext, user.id)) {
            Reminders.plan(applicationContext, emptyList())
            return Result.success()
        }
        val s = Strings.load(applicationContext, repo.language)
        val now = LocalDateTime.now()
        val today = LocalDate.now()
        return try {
            val groups = repo.groups().filter { Reminders.groupEnabled(applicationContext, user.id, it.id) }
            val reminders = groups.flatMap { group ->
                repo.occurrences(group.id, today, today.plusDays(3)).mapNotNull { o ->
                    val at = reminderTime(o, user.id)?.takeIf { it.isAfter(now) } ?: return@mapNotNull null
                    Reminder("${o.id}_${o.start}".hashCode(), at, o.title, reminderText(o, s).capitalized(), group.id, group.name)
                }
            }
            Reminders.plan(applicationContext, reminders)
            Result.success()
        } catch (e: ApiException) {
            if (e.code == 401) Reminders.stop(applicationContext)
            Result.success()
        } catch (e: OfflineException) {
            Result.retry()
        } catch (e: IOException) {
            Result.retry()
        }
    }
}

/** Shows a planned reminder; after a reboot or an update, plans them again (alarms do not survive those). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_NOTIFY -> Reminders.notify(context, intent)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> Reminders.refresh(context)
        }
    }

    companion object {
        const val ACTION_NOTIFY = "fr.creafriendly.groupcalendar.REMINDER"
    }
}
