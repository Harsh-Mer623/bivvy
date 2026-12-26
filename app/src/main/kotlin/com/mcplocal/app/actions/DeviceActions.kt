package com.mcplocal.app.actions

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.CalendarContract.Calendars
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mcplocal.app.MainActivity
import com.mcplocal.app.R
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Executes the device actions the model can call as native tools (see
 * `tools.BuiltinDeviceToolSet`, which wraps every method here). Every
 * method takes untrusted tool-call arguments and returns a status string;
 * failures are logged, never thrown — an exception escaping a tool would
 * abort the whole agent turn.
 */
class DeviceActions(
    private val context: Context,
) {

    // ---- Notifications ----------------------------------------------------

    fun notify(message: String): String {
        val trimmed = message.trim().take(MAX_NOTIFICATION_CHARS)
        if (trimmed.isEmpty()) return "notify_skipped_empty"
        return guarded("notify_failed") {
            val posted = Notifications.post(context, title = "Assistant", text = trimmed)
            if (posted) "notify_shown" else "notify_no_permission"
        }
    }

    // ---- Alarms -----------------------------------------------------------

    /**
     * Schedules a one-shot alarm. Uses `setAlarmClock`: it fires exactly, even in Doze, and —
     * unlike `setExactAndAllowWhileIdle` — needs no special permission (SCHEDULE_EXACT_ALARM is
     * denied by default on Android 14+, which silently made alarms inexact). The alarm also shows
     * in the system's next-alarm indicator. Persisted so it survives a reboot (see [AlarmBootReceiver]).
     */
    fun setAlarm(payload: String): String {
        val (hour, minute) = parseAlarmTime(payload) ?: return "alarm_skipped_no_time"
        if (hour !in 0..23 || minute !in 0..59) return "alarm_skipped_invalid_time"
        val label = payload.substringAfter(DELIMITER, "").trim().take(MAX_LABEL_CHARS)
            .ifEmpty { context.getString(R.string.alarm_default_label) }
        return guarded("alarm_failed") {
            val triggerAt = nextOccurrence(hour, minute)
            AlarmScheduler.schedule(context, triggerAt, label)
            Log.i(TAG, "Alarm set for %02d:%02d".format(hour, minute))
            // The alarm only becomes visible as a notification; tell the model if that is blocked.
            if (NotificationManagerCompat.from(context).areNotificationsEnabled()) "alarm_set" else "alarm_set_but_notifications_blocked"
        }
    }

    /** Next wall-clock occurrence of [hour]:[minute] (today if still ahead, else tomorrow). */
    private fun nextOccurrence(hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis

    // ---- Flashlight -------------------------------------------------------

    /** Toggles the camera flash torch. Needs no runtime permission. */
    fun setTorch(onOff: String): String {
        val on = onOff.trim().equals("on", ignoreCase = true)
        return guarded("torch_failed") {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            // Prefer the main rear camera: aux cameras may report flash support but
            // reject setTorchMode (observed on multi-camera Nothing devices).
            val flashCamera = cameraManager.cameraIdList
                .sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }
                .firstOrNull { id ->
                    val characteristics = cameraManager.getCameraCharacteristics(id)
                    characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                        characteristics.get(CameraCharacteristics.LENS_FACING) ==
                        CameraCharacteristics.LENS_FACING_BACK
                } ?: return@guarded "torch_unavailable"
            cameraManager.setTorchMode(flashCamera, on)
            Log.i(TAG, "Torch $on via camera $flashCamera")
            if (on) "torch_on" else "torch_off"
        }
    }

    // ---- Vibration --------------------------------------------------------

    fun vibrate(millisText: String): String {
        val millis = millisText.trim().filter { it.isDigit() }.take(6).toLongOrNull()
            ?.coerceIn(50, 5_000)
            ?: return "vibrate_skipped_invalid"
        return guarded("vibrate_failed") {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(millis, VibrationEffect.DEFAULT_AMPLITUDE))
            "vibrated_${millis}ms"
        }
    }

    // ---- WiFi -------------------------------------------------------------

    /**
     * Android forbids third-party apps toggling WiFi directly (since API 29),
     * so this opens the system WiFi panel for a one-tap toggle.
     */
    fun openWifiPanel(): String = try {
        context.startActivity(
            Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        "wifi_panel_opened"
    } catch (t: Throwable) {
        Log.w(TAG, "WiFi panel failed", t)
        "wifi_panel_failed"
    }

    // ---- Calendar -----------------------------------------------------------

    /** Inserts a calendar event. Payload format: "yyyy-MM-dd HH:mm | title". */
    fun addToCalendar(payload: String): String {
        val parts = payload.split(DELIMITER, limit = 2).map { it.trim() }
        if (parts.size != 2 || parts[0].isEmpty() || parts[1].isEmpty()) return "calendar_skipped_bad_payload"
        val startMillis = parseCalendarDateTime(parts[0]) ?: return "calendar_skipped_bad_date"
        val title = parts[1].take(MAX_LABEL_CHARS * 2)

        if (context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED
        ) {
            return "calendar_permission_missing"
        }
        return guarded("calendar_insert_failed") {
            val calendarId = writableCalendarId() ?: return@guarded "calendar_unavailable"
            val values = android.content.ContentValues().apply {
                put(android.provider.CalendarContract.Events.DTSTART, startMillis)
                put(android.provider.CalendarContract.Events.DTEND, startMillis + DEFAULT_EVENT_DURATION_MS)
                put(android.provider.CalendarContract.Events.TITLE, title)
                put(android.provider.CalendarContract.Events.CALENDAR_ID, calendarId)
                put(android.provider.CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
            }
            val uri = context.contentResolver.insert(android.provider.CalendarContract.Events.CONTENT_URI, values)
            if (uri != null) "calendar_event_added" else "calendar_insert_failed"
        }
    }

    /**
     * A calendar the user can actually add events to: the primary one if it is writable,
     * else any visible writable one. The earlier "first row" pick often returned a read-only
     * subscribed calendar (holidays, birthdays), so the insert failed or the event vanished.
     */
    private fun writableCalendarId(): Long? {
        return context.contentResolver.query(
            Calendars.CONTENT_URI,
            arrayOf(Calendars._ID, Calendars.IS_PRIMARY),
            "${Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${Calendars.VISIBLE} = 1",
            arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            "${Calendars.IS_PRIMARY} DESC, ${Calendars._ID} ASC",
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
    }

    // ---- Device info ----------------------------------------------------------

    /** Battery, storage, and network snapshot — read-only, no side effects. */
    fun getDeviceInfo(): Map<String, Any> = try {
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
        val batteryPercent = batteryManager.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)

        val stat = android.os.StatFs(context.filesDir.path)
        val freeBytes = stat.availableBytes
        val totalBytes = stat.totalBytes

        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val network = connectivityManager.activeNetwork
        val capabilities = network?.let { connectivityManager.getNetworkCapabilities(it) }
        val connectionType = when {
            capabilities == null -> "none"
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            else -> "other"
        }

        mapOf(
            "battery_percent" to batteryPercent,
            "storage_free_bytes" to freeBytes,
            "storage_total_bytes" to totalBytes,
            "network" to connectionType,
        )
    } catch (t: Exception) {
        Log.w(TAG, "Device info failed", t)
        mapOf("status" to "device_info_failed")
    }

    /** Runs [block], turning any exception into [failure] so a tool never throws into the agent loop. */
    private inline fun guarded(failure: String, block: () -> String): String = try {
        block()
    } catch (e: SecurityException) {
        Log.w(TAG, "$failure: missing permission", e)
        "${failure}_permission"
    } catch (t: Exception) {
        Log.w(TAG, failure, t)
        failure
    }

    companion object {
        private val TAG = DeviceActions::class.java.simpleName
        private val TIME_REGEX = Regex("""(\d{1,2}):(\d{2})""")
        private const val DELIMITER = "|"
        private const val DEFAULT_EVENT_DURATION_MS = 60 * 60 * 1000L
        private const val MAX_NOTIFICATION_CHARS = 400
        private const val MAX_LABEL_CHARS = 100

        /** The first `H:MM` / `HH:MM` in the part of [payload] before the label delimiter, or null. */
        internal fun parseAlarmTime(payload: String): Pair<Int, Int>? {
            val match = TIME_REGEX.find(payload.substringBefore(DELIMITER)) ?: return null
            return match.groupValues[1].toInt() to match.groupValues[2].toInt()
        }

        /** Strict `yyyy-MM-dd HH:mm` in the device time zone; null for anything else (e.g. month 13). */
        internal fun parseCalendarDateTime(text: String): Long? = try {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }.parse(text.trim())?.time
        } catch (_: ParseException) {
            null
        }
    }
}

/**
 * One-shot alarms, scheduled with `setAlarmClock` and remembered in SharedPreferences
 * so [AlarmBootReceiver] can re-arm them after a reboot or app update (AlarmManager
 * forgets everything on reboot).
 */
internal object AlarmScheduler {

    private const val PREFS = "assistant_alarms"
    private const val MISSED_GRACE_MS = 6 * 60 * 60 * 1000L

    fun schedule(context: Context, triggerAt: Long, label: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(key(triggerAt), label).apply()
        arm(context, triggerAt, label)
    }

    private fun arm(context: Context, triggerAt: Long, label: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val fire = PendingIntent.getBroadcast(
            context,
            requestCode(triggerAt),
            Intent(context, AlarmReceiver::class.java)
                .putExtra(AlarmReceiver.EXTRA_LABEL, label)
                .putExtra(AlarmReceiver.EXTRA_TRIGGER_AT, triggerAt),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, show), fire)
    }

    fun markFired(context: Context, triggerAt: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(key(triggerAt)).apply()
    }

    /** Re-arms every stored alarm still in the future; reports ones missed while the phone was off. */
    fun rescheduleAll(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val editor = prefs.edit()
        for ((k, v) in prefs.all) {
            val triggerAt = k.removePrefix("t").toLongOrNull()
            val label = v as? String
            if (triggerAt == null || label == null) {
                editor.remove(k)
                continue
            }
            if (triggerAt > now) {
                runCatching { arm(context, triggerAt, label) }
            } else {
                if (now - triggerAt < MISSED_GRACE_MS) {
                    Notifications.post(context, title = "Missed alarm", text = label)
                }
                editor.remove(k)
            }
        }
        editor.apply()
    }

    private fun key(triggerAt: Long) = "t$triggerAt"

    /** Distinct per alarm instant (minute resolution), so alarms at different times coexist. */
    private fun requestCode(triggerAt: Long): Int = (triggerAt / 60_000L).toInt()
}

/** Receives alarm fires and turns them into notifications. */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val label = intent.getStringExtra(EXTRA_LABEL)
            ?: context.getString(R.string.alarm_default_label)
        val triggerAt = intent.getLongExtra(EXTRA_TRIGGER_AT, -1L)
        if (triggerAt > 0) AlarmScheduler.markFired(context, triggerAt)
        Notifications.post(
            context,
            title = context.getString(R.string.alarm_notification_title),
            text = label,
        )
    }

    companion object {
        const val EXTRA_LABEL = "label"
        const val EXTRA_TRIGGER_AT = "trigger_at"
    }
}

/** Re-arms stored alarms after reboot / app update. */
class AlarmBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            AlarmScheduler.rescheduleAll(context)
        }
    }
}

/** Central notification plumbing: channels + posting with permission handling. */
object Notifications {

    private const val CHANNEL_ID = "assistant_actions"
    private const val CHANNEL_HEARTBEAT = "assistant_heartbeat"

    enum class Channel(internal val id: String) {
        /** User-requested things (notify tool, alarms): heads-up. */
        ACTIONS(CHANNEL_ID),

        /** Unprompted background check-ins: must not pop up like an alarm. */
        HEARTBEAT(CHANNEL_HEARTBEAT),
    }

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_HEARTBEAT, "Background check-ins", NotificationManager.IMPORTANCE_LOW),
        )
    }

    /** Returns false when the user has not granted POST_NOTIFICATIONS. */
    fun post(context: Context, title: String, text: String, channel: Channel = Channel.ACTIONS): Boolean {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        ensureChannel(context)
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(com.mcplocal.app.R.drawable.ic_stat_bivvy)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()
        // Notification id derived from text so repeated actions don't overwrite each other.
        NotificationManagerCompat.from(context).notify(text.hashCode(), notification)
        return true
    }
}
