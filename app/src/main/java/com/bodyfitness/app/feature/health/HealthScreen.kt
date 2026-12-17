package com.bodyfitness.app.feature.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.data.HealthStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Connecting to Health Connect, and undoing it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthScreen(onBack: () -> Unit, viewModel: HealthViewModel = hiltViewModel()) {
  val status by viewModel.status.collectAsStateWithLifecycle()
  val syncedAt by viewModel.syncedAt.collectAsStateWithLifecycle()
  val busy by viewModel.busy.collectAsStateWithLifecycle()
  val declined by viewModel.declined.collectAsStateWithLifecycle()
  var confirmingDisconnect by rememberSaveable { mutableStateOf(false) }
  val context = LocalContext.current
  val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { viewModel.onPermissionResult(it) }

  // Coming back from Health Connect's own screens, where access may have been changed.
  LifecycleResumeEffect(Unit) {
    viewModel.refresh()
    onPauseOrDispose {}
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Health Connect") },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
      )
    }
  ) { padding ->
    Column(
      Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        "Health Connect is where your phone, watch and other apps keep steps, sleep, heart rate and workouts. " +
          "BodyFitness can read them to show your activity next to your training and food, and so your coach can take them into account.",
        style = MaterialTheme.typography.bodyMedium,
      )
      Text(
        "It only reads, and only what you allow. What it reads is copied to this phone's storage and goes nowhere else.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      when (status) {
        HealthStatus.UNKNOWN -> Unit
        HealthStatus.UNAVAILABLE -> Text("This phone does not have Health Connect, so there is nothing to connect to.", style = MaterialTheme.typography.titleMedium)
        HealthStatus.NEEDS_UPDATE -> {
          Text("Health Connect needs to be installed or updated first.", style = MaterialTheme.typography.titleMedium)
          Button(onClick = { openStore(context) }) { Text("Open in Play Store") }
        }
        HealthStatus.NOT_CONNECTED -> {
          Text("Not connected", style = MaterialTheme.typography.titleMedium)
          Button(onClick = { request.launch(viewModel.permissions) }, enabled = !busy) { Text("Connect") }
          if (declined) {
            Text(
              "Nothing was allowed. If the request no longer appears, open Health Connect and allow BodyFitness under app permissions.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { openHealthConnect(context) }) { Text("Open Health Connect") }
          }
        }
        HealthStatus.HANDING_BACK -> {
          Text("Disconnected", style = MaterialTheme.typography.titleMedium)
          Text(
            "BodyFitness has stopped reading and deleted its copy. Android takes the access itself back shortly after you leave the app; " +
              "you can connect again after that.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        HealthStatus.CONNECTED -> {
          Text("Connected", style = MaterialTheme.typography.titleMedium)
          Text(
            when {
              busy -> "Reading…"
              syncedAt == null -> "Not read yet."
              else -> "Last read ${readText(syncedAt)}. It is read again whenever you open the app."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = viewModel::syncNow, enabled = !busy) { Text("Read now") }
            OutlinedButton(onClick = { openHealthConnect(context) }) { Text("Choose what is shared") }
          }
          TextButton(onClick = { confirmingDisconnect = true }, enabled = !busy) { Text("Disconnect", color = MaterialTheme.colorScheme.error) }
        }
      }
    }
  }

  if (confirmingDisconnect) {
    AlertDialog(
      onDismissRequest = { confirmingDisconnect = false },
      title = { Text("Disconnect Health Connect?") },
      text = {
        Text(
          "BodyFitness gives its access back and deletes its copy of your steps, sleep and heart rate. " +
            "Weigh-ins that came from Health Connect stay in your weight history. Nothing in Health Connect itself is changed."
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            confirmingDisconnect = false
            viewModel.disconnect()
          }
        ) {
          Text("Disconnect")
        }
      },
      dismissButton = { TextButton(onClick = { confirmingDisconnect = false }) { Text("Cancel") } },
    )
  }
}

private fun readText(at: Instant?): String {
  val local = (at ?: return "").atZone(ZoneId.systemDefault())
  return if (local.toLocalDate() == LocalDate.now(local.zone)) "today at ${local.format(TIME)}" else "on ${local.format(DAY_AND_TIME)}"
}

/** Health Connect's own screen, where each kind of data can be allowed or withdrawn. */
private fun openHealthConnect(context: Context) {
  runCatching { context.startActivity(HealthConnectClient.getHealthConnectManageDataIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun openStore(context: Context) {
  val page = Uri.parse("market://details?id=com.google.android.apps.healthdata&url=healthconnect%3A%2F%2Fonboarding")
  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, page).setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val DAY_AND_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM 'at' HH:mm", Locale.ENGLISH)
