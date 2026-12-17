package com.bodyfitness.app.feature.reminders

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.domain.Reminder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Notifications
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.theme.ButtonLabel
import com.bodyfitness.app.ui.AccentCard
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.SelectChip
import com.bodyfitness.app.ui.enter
import com.bodyfitness.app.ui.popIn
import com.bodyfitness.app.domain.ReminderKind
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersScreen(onBack: () -> Unit, viewModel: RemindersViewModel = hiltViewModel()) {
  val reminders by viewModel.reminders.collectAsStateWithLifecycle()
  val note by viewModel.note.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val snackbar = remember { SnackbarHostState() }

  // Read again whenever the screen comes back: the user may have been to Android's settings.
  var allowed by remember { mutableStateOf(viewModel.notificationsAllowed()) }
  LifecycleResumeEffect(Unit) {
    allowed = viewModel.notificationsAllowed()
    onPauseOrDispose {}
  }
  // Android asks only once or twice; after that the way in is its own settings screen.
  var asked by rememberSaveable { mutableStateOf(false) }
  val permission =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
      asked = true
      allowed = viewModel.notificationsAllowed()
    }
  val allow: () -> Unit = {
    val canAsk =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
        !asked
    if (canAsk) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else openNotificationSettings(context)
  }

  LaunchedEffect(note) {
    note?.let {
      snackbar.showSnackbar(it)
      viewModel.noteShown()
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Reminders") },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
      )
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    Column(
      Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      val list = reminders ?: return@Column
      if (!allowed && list.any { it.enabled }) {
        AccentCard(Brand.colors.berry, Modifier.fillMaxWidth().popIn(), soft = true, verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Mascot(MascotMood.WORRIED, Modifier.size(56.dp))
            Text("Notifications are off for BodyFitness, so your reminders cannot show.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
          }
          ChunkyButton("Allow notifications", allow, Modifier.fillMaxWidth(), accent = Brand.colors.berry, compact = true)
        }
      }
      list.forEachIndexed { index, reminder ->
        ReminderCard(
          modifier = Modifier.enter(index),
          reminder = reminder,
          onEnabled = { on ->
            viewModel.setEnabled(reminder.kind, on)
            if (on && !allowed) allow()
          },
          onTime = { viewModel.setTime(reminder.kind, it) },
          onDay = { viewModel.toggleDay(reminder.kind, it) },
          onSample = { viewModel.sample(reminder.kind) },
        )
      }
      Text(
        "A reminder comes within about ten minutes of the time you set. If the phone has been lying unused for a long while, " +
          "Android may hold it back longer to save battery. " +
          "They are worded on this phone from your own numbers; nothing is sent anywhere.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderCard(
  reminder: Reminder,
  onEnabled: (Boolean) -> Unit,
  onTime: (LocalTime) -> Unit,
  onDay: (DayOfWeek) -> Unit,
  onSample: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val twentyFourHour = remember { DateFormat.is24HourFormat(context) }
  var picking by rememberSaveable { mutableStateOf(false) }
  val (title, detail) =
    when (reminder.kind) {
      ReminderKind.WORKOUT -> "Workout reminder" to "A nudge to train, with what is next in your plan. It stays quiet on a day you have already trained."
      ReminderKind.CHECK_IN -> "Daily check-in" to "The day's food and training in one line. Tap it to go over the day with your coach."
    }

  val accent = if (reminder.kind == ReminderKind.WORKOUT) Brand.colors.ember else Brand.colors.sun
  ChunkyCard(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        Modifier.fillMaxWidth().toggleable(value = reminder.enabled, role = Role.Switch, onValueChange = onEnabled),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconBadge(if (reminder.kind == ReminderKind.WORKOUT) AppIcons.Dumbbell else Icons.Filled.Notifications, accent)
        Column(Modifier.weight(1f)) {
          Text(title, style = MaterialTheme.typography.titleMedium)
          Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // The whole row is the switch, so the label is read out with it.
        Switch(checked = reminder.enabled, onCheckedChange = null)
      }
      AnimatedVisibility(reminder.enabled, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Time", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            ChunkyButton(formatTime(reminder.time, twentyFourHour), { picking = true }, accent = accent, style = ChunkyStyle.OUTLINE, compact = true, icon = AppIcons.Timer)
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (day in DayOfWeek.entries) {
              SelectChip(day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), selected = day in reminder.days, onClick = { onDay(day) }, multiple = true, accent = accent)
            }
          }
          TextButton(onClick = onSample) { Text("SEND A TEST NOW", style = ButtonLabel, color = accent.text) }
        }
      }
  }

  if (picking) {
    TimeDialog(
      initial = reminder.time,
      twentyFourHour = twentyFourHour,
      onPick = {
        picking = false
        onTime(it)
      },
      onDismiss = { picking = false },
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: LocalTime, twentyFourHour: Boolean, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
  val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = twentyFourHour)
  AlertDialog(
    onDismissRequest = onDismiss,
    confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text("Set") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    text = { Column(Modifier.verticalScroll(rememberScrollState())) { TimePicker(state = state) } },
  )
}

private fun formatTime(time: LocalTime, twentyFourHour: Boolean): String =
  // English like the rest of the app's text; only 12 or 24 hours follows the phone.
  time.format(DateTimeFormatter.ofPattern(if (twentyFourHour) "HH:mm" else "h:mm a", Locale.ENGLISH))

private fun openNotificationSettings(context: Context) {
  val intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  runCatching { context.startActivity(intent) }
}
