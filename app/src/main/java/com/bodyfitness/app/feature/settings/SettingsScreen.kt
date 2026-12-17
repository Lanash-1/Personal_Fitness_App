package com.bodyfitness.app.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.bodyfitness.app.BuildConfig
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
  onBack: () -> Unit,
  onOpenProfile: () -> Unit,
  onOpenModels: () -> Unit,
  onOpenHealth: () -> Unit,
  onOpenNotes: () -> Unit,
  onOpenReminders: () -> Unit,
  onOpenBackup: () -> Unit,
  viewModel: SettingsViewModel = hiltViewModel(),
) {
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  Scaffold(
    snackbarHost = { SnackbarHost(snackbar) },
    topBar = {
      TopAppBar(
        title = { Text("Settings") },
        navigationIcon = {
          IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        },
      )
    }
  ) { padding ->
    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
      Entry(Icons.Filled.Person, "Profile and goal", "Your details, goal, training and food preferences", onOpenProfile)
      Entry(Icons.Filled.Face, "Coach model", "Download, switch or remove the model the coach runs on", onOpenModels)
      Entry(Icons.Filled.Info, "Coach notes", "What the coach keeps in mind about you", onOpenNotes)
      Entry(Icons.Filled.Favorite, "Health Connect", "Steps, sleep and heart rate from your phone and watch", onOpenHealth)
      Entry(Icons.Filled.Notifications, "Reminders", "A nudge to train and a daily check-in", onOpenReminders)
      Entry(Icons.Filled.AddCircle, "Home screen widget", "Today's calories, protein and next workout at a glance") {
        // The home screen asks the user itself; only where it cannot is there something to say.
        if (!viewModel.addWidget()) {
          scope.launch { snackbar.showSnackbar("Add it from your home screen: touch and hold an empty spot, choose Widgets, then BodyFitness.") }
        }
      }
      Entry(Icons.Filled.Refresh, "Backup and restore", "Save everything to a file, or bring it back", onOpenBackup)
      HorizontalDivider(Modifier.padding(vertical = 8.dp))
      Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("About", style = MaterialTheme.typography.titleSmall)
        Text(
          "BodyFitness ${BuildConfig.VERSION_NAME}\n\n" +
            "Your profile, logs and conversations are stored on this phone, and the app sends them nowhere. It goes online " +
            "for one thing: downloading a coach model when you ask it to. What it reads from Health Connect is kept the same way. " +
            "If backup is switched on in your phone's own settings, Android may include this app's data in the phone's backup; " +
            "the coach model is left out. " +
            "Voice typing is done by your phone: on the phone itself where it can, otherwise by its speech service, " +
            "which the app tells you before the first use.\n\n" +
            "The coach gives general fitness guidance, not medical advice. For pain, injury, illness or " +
            "medication, see a doctor.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(top = 8.dp),
        )
      }
    }
  }
}

@Composable
private fun Entry(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.bodyLarge)
      Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}
