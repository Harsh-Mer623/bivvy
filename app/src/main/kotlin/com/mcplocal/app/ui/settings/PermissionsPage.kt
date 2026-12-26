package com.mcplocal.app.ui.settings

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.mcplocal.app.ui.components.GroupDivider
import com.mcplocal.app.ui.components.IconTile
import com.mcplocal.app.ui.components.ListRow
import com.mcplocal.app.ui.components.PageTopBar
import com.mcplocal.app.ui.components.RowGroup
import com.mcplocal.app.ui.components.SecondaryButton
import com.mcplocal.app.ui.components.SectionHeader
import com.mcplocal.app.ui.components.StatusPill
import com.mcplocal.app.ui.components.Tone
import com.mcplocal.app.ui.theme.AppSpacing

/**
 * What the app can do on this phone right now. Only the Android permissions the device tools
 * really use appear here (see AndroidManifest.xml): notifications, exact alarms and calendar.
 * Nothing here is requested until the person taps a button.
 */
internal data class AccessState(
    val notifications: Boolean,
    /** Null on Android 11 and older, where exact alarms need no permission. */
    val exactAlarms: Boolean?,
    val calendar: Boolean,
) {
    /** How many of the permissions that apply to this phone are on. */
    val grantedCount: Int get() = listOf(notifications, exactAlarms ?: true, calendar).count { it }
    val totalCount: Int get() = if (exactAlarms == null) 2 else 3
}

internal fun readAccessState(context: Context): AccessState {
    val notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    val exact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
    } else {
        null
    }
    val calendar = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    return AccessState(notificationsOn, exact, calendar)
}

private fun Context.startSettings(primary: Intent) {
    val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
    try {
        startActivity(primary.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        runCatching { startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

internal fun Context.openNotificationSettings() = startSettings(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
)

private fun Context.openAppSettings() =
    startSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

private fun Context.openExactAlarmSettings() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        startSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
    }
}

/** Re-reads permission state every time the screen comes back (the user may have changed it in system Settings). */
@Composable
internal fun rememberAccessState(): AccessState {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    return remember(tick) { readAccessState(context) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhoneAccessPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val access = remember(tick) { readAccessState(context) }

    // After a "no" the system may refuse to show the dialog again, so the button turns into "Open settings".
    var notificationsAsked by rememberSaveable { mutableStateOf(false) }
    var calendarAsked by rememberSaveable { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsAsked = !granted
        tick++
    }
    val calendarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        calendarAsked = !result.values.all { it }
        tick++
    }

    Column(modifier.fillMaxSize()) {
        PageTopBar(title = "Phone access", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                "What your assistant is allowed to do on this phone. Nothing is switched on without you: " +
                    "each button below asks Android for that one permission. You can change your mind here or in system settings at any time.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppSpacing.md + AppSpacing.xs, vertical = AppSpacing.sm),
            )

            SectionHeader("Needs your permission")
            RowGroup {
                AccessRow(
                    icon = Icons.Outlined.Notifications,
                    title = "Notifications",
                    detail = "Lets it show alarm confirmations, reminders and background check-ins.",
                    granted = access.notifications,
                    onLabel = "On",
                    offLabel = "Off",
                    actionLabel = when {
                        access.notifications -> "Manage"
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsAsked -> "Allow"
                        else -> "Open settings"
                    },
                    onAction = {
                        if (!access.notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsAsked) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            context.openNotificationSettings()
                        }
                    },
                )
                if (access.exactAlarms != null) {
                    GroupDivider()
                    AccessRow(
                        icon = Icons.Outlined.Alarm,
                        title = "Exact alarms",
                        detail = if (access.exactAlarms) {
                            "Alarms you ask for ring right on time."
                        } else {
                            "Without this, alarms still work but can ring a few minutes late. Android turns this off by default on new installs."
                        },
                        granted = access.exactAlarms,
                        onLabel = "On",
                        offLabel = "Off",
                        actionLabel = if (access.exactAlarms) "Manage" else "Open settings",
                        onAction = { context.openExactAlarmSettings() },
                    )
                }
                GroupDivider()
                AccessRow(
                    icon = Icons.Outlined.CalendarMonth,
                    title = "Calendar",
                    detail = "Lets it add events to your calendar when you ask. It does not read your events back to you.",
                    granted = access.calendar,
                    onLabel = "On",
                    offLabel = "Off",
                    actionLabel = when {
                        access.calendar -> "Manage"
                        !calendarAsked -> "Allow"
                        else -> "Open settings"
                    },
                    onAction = {
                        if (!access.calendar && !calendarAsked) {
                            calendarLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                        } else {
                            context.openAppSettings()
                        }
                    },
                )
            }

            SectionHeader("Needs no permission")
            RowGroup {
                ListRow(
                    title = "Flashlight, vibration, Wi-Fi panel, device info",
                    subtitle = "These work without asking Android. Your assistant still asks you first unless you've allowed them under Allowed tools.",
                    icon = Icons.Outlined.TouchApp,
                )
                GroupDivider()
                ListRow(
                    title = "Internet",
                    subtitle = "Used to download models and, if you turn on Web access, to search. Chats and memories are never uploaded.",
                    icon = Icons.Outlined.Public,
                )
            }

            SectionHeader("Everything else")
            RowGroup {
                ListRow(
                    title = "All app permissions",
                    subtitle = "Opens this app's page in Android settings.",
                    icon = Icons.Outlined.Settings,
                    onClick = { context.openAppSettings() },
                )
            }
            Spacer(Modifier.height(AppSpacing.xl))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccessRow(
    icon: ImageVector,
    title: String,
    detail: String,
    granted: Boolean,
    onLabel: String,
    offLabel: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(AppSpacing.md)) {
        Row(verticalAlignment = Alignment.Top) {
            IconTile(icon)
            Spacer(Modifier.width(AppSpacing.md))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            StatusPill(
                text = if (granted) onLabel else offLabel,
                tone = if (granted) Tone.Positive else Tone.Warning,
                modifier = Modifier.semantics { contentDescription = "$title: ${if (granted) onLabel else offLabel}" },
            )
            SecondaryButton(
                text = actionLabel,
                onClick = onAction,
                modifier = Modifier.semantics { contentDescription = "$actionLabel for $title" },
            )
        }
    }
}
