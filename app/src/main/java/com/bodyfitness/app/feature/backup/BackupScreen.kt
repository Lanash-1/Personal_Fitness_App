package com.bodyfitness.app.feature.backup

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.data.backup.BackupSummary
import androidx.compose.material.icons.filled.Refresh
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.popIn
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBack: () -> Unit, viewModel: BackupViewModel = hiltViewModel()) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val working = state is BackupState.Working

  val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(viewModel::save) }
  val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::open) }

  // The restored data is picked up when the app starts, so it starts again.
  LaunchedEffect(state) { if (state == BackupState.Restart) restart(context) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Backup and restore") },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
      )
    }
  ) { padding ->
    Column(
      Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      IconBadge(Icons.Filled.Refresh, Brand.colors.sky, Modifier.align(Alignment.CenterHorizontally).popIn(), size = 72.dp)
      Text(
        "A backup is one file with everything you have entered: your profile, plans, workouts, food diary, measurements, " +
          "reminders, and your conversations and notes with the coach.",
        style = MaterialTheme.typography.bodyLarge,
      )
      Text(
        "The file is not encrypted, so keep it somewhere only you can get at. The coach model is not part of it: " +
          "on a new phone, download the model again under Settings → Coach model.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      ChunkyButton("Save a backup", { create.launch(viewModel.suggestedName()) }, Modifier.fillMaxWidth(), accent = Brand.colors.sky, enabled = !working)
      ChunkyButton("Restore from a backup", { pick.launch(BACKUP_TYPES) }, Modifier.fillMaxWidth(), accent = Brand.colors.sky, style = ChunkyStyle.OUTLINE, enabled = !working)

      // Read out when it changes: the result of a tap appears here, away from the button.
      Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        when (val now = state) {
          is BackupState.Working ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
              CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp, color = Brand.colors.sky.fill)
              Text(now.what, style = MaterialTheme.typography.bodyMedium)
            }
          BackupState.Saved ->
            Row(Modifier.popIn(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
              Mascot(MascotMood.HAPPY, Modifier.size(48.dp))
              Text("Backup saved.", style = MaterialTheme.typography.titleMedium, color = Brand.colors.mint.text)
            }
          is BackupState.Failed -> Text(now.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
          else -> Unit
        }
      }
    }
  }

  (state as? BackupState.ReadyToRestore)?.let { ready ->
    ChunkyDialog(
      title = "Replace your data with this backup?",
      confirmLabel = "Replace and restart",
      onConfirm = viewModel::confirmRestore,
      onDismiss = viewModel::cancelRestore,
      accent = Brand.colors.berry,
      mascot = MascotMood.WORRIED,
    ) {
      Text(
        describe(ready.summary) +
          "\n\nEverything in the app now is replaced by what is in the file, and the app restarts. This cannot be undone, " +
          "so save a backup of what you have now first if you might want it back.",
        style = MaterialTheme.typography.bodyMedium,
      )
    }
  }
}

private val BACKUP_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
private val SAVED_AT = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

/** "Saved on 16 Dec 2026, 14:05. Profile: Asha. 12 workouts, 85 food entries, 21 measurements." */
internal fun describe(summary: BackupSummary, zone: ZoneId = ZoneId.systemDefault()): String {
  val saved = summary.createdAt?.let { "Saved on ${SAVED_AT.format(it.atZone(zone))}. " }.orEmpty()
  val profile = summary.profileName?.takeIf { it.isNotBlank() }?.let { "Profile: $it. " } ?: if (summary.profileName == null) "No profile in it. " else ""
  return saved + profile + "${count(summary.workouts, "workout")}, ${count(summary.foodEntries, "food entry", "food entries")}, ${count(summary.measurements, "measurement")}."
}

private fun count(number: Int, one: String, many: String = one + "s"): String = "$number ${if (number == 1) one else many}"

/** Starts the app afresh in a new process, so that nothing still holds the old database. */
private fun restart(context: Context) {
  val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component ?: return
  context.startActivity(Intent.makeRestartActivityTask(launch))
  Runtime.getRuntime().exit(0)
}
