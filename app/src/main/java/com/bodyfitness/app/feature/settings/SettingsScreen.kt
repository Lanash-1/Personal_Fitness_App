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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.theme.Accent
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.enter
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
    val colors = Brand.colors
    Column(
      Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      SectionLabel("You", Modifier.padding(start = 4.dp, top = 4.dp))
      ChunkyCard(Modifier.fillMaxWidth().enter(0), contentPadding = PaddingValues(vertical = 6.dp)) {
        Entry(Icons.Filled.Person, colors.ember, "Profile and goal", "Your details, goal, training and food preferences", onOpenProfile)
        Entry(Icons.Filled.Notifications, colors.sun, "Reminders", "A nudge to train and a daily check-in", onOpenReminders)
        Entry(AppIcons.Heart, colors.berry, "Health Connect", "Steps, sleep and heart rate from your phone and watch", onOpenHealth)
      }
      SectionLabel("Coach", Modifier.padding(start = 4.dp))
      ChunkyCard(Modifier.fillMaxWidth().enter(1), contentPadding = PaddingValues(vertical = 6.dp)) {
        Entry(AppIcons.Kettlebell, colors.grape, "Coach model", "Download, switch or remove the model the coach runs on", onOpenModels)
        Entry(Icons.Filled.Info, colors.sky, "Coach notes", "What the coach keeps in mind about you", onOpenNotes)
      }
      SectionLabel("App", Modifier.padding(start = 4.dp))
      ChunkyCard(Modifier.fillMaxWidth().enter(2), contentPadding = PaddingValues(vertical = 6.dp)) {
        Entry(Icons.Filled.AddCircle, colors.mint, "Home screen widget", "Today's calories, protein and next workout at a glance") {
          // The home screen asks the user itself; only where it cannot is there something to say.
          if (!viewModel.addWidget()) {
            scope.launch { snackbar.showSnackbar("Add it from your home screen: touch and hold an empty spot, choose Widgets, then BodyFitness.") }
          }
        }
        Entry(Icons.Filled.Refresh, colors.sky, "Backup and restore", "Save everything to a file, or bring it back", onOpenBackup)
      }
      Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp).enter(3)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          Mascot(MascotMood.HAPPY, Modifier.size(56.dp))
          Text("About", style = MaterialTheme.typography.titleMedium)
        }
        Text(
          "BodyFitness ${BuildConfig.VERSION_NAME}\n\n" +
            "Your profile, logs and conversations are stored on this phone, and the app sends them nowhere. It goes online " +
            "for two things, each only when you ask: downloading a coach model, and searching the web for a message you send " +
            "with the globe on. A search sends only the key words of that message, to Wikipedia and Open Food Facts. " +
            "What the app reads from Health Connect is kept on the phone too. " +
            "If backup is switched on in your phone's own settings, Android may include this app's data in the phone's backup; " +
            "the coach model is left out. " +
            "Voice typing is done by your phone: on the phone itself where it can, otherwise by its speech service, " +
            "which the app tells you before the first use.\n\n" +
            "The coach gives general fitness guidance, not medical advice. For pain, injury, illness or " +
            "medication, see a doctor.\n\n" +
            "Text is set in Nunito, copyright 2014 The Nunito Project Authors, under the SIL Open Font License 1.1.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(top = 8.dp),
        )
      }
    }
  }
}

@Composable
private fun Entry(icon: ImageVector, accent: Accent, title: String, detail: String, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    IconBadge(icon, accent, size = 42.dp)
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}
