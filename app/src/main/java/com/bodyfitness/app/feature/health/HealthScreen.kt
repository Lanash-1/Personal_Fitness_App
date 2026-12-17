package com.bodyfitness.app.feature.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.theme.ButtonLabel
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.Pill
import com.bodyfitness.app.ui.popIn
import com.bodyfitness.app.ui.pulse
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
      IconBadge(AppIcons.Heart, Brand.colors.berry, Modifier.align(Alignment.CenterHorizontally).popIn(), size = 72.dp)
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
          ChunkyButton("Open in Play Store", { openStore(context) }, Modifier.fillMaxWidth(), accent = Brand.colors.berry)
        }
        HealthStatus.NOT_CONNECTED -> {
          Pill("Not connected", Brand.colors.sun)
          ChunkyButton("Connect", { request.launch(viewModel.permissions) }, Modifier.fillMaxWidth().pulse(!busy), accent = Brand.colors.berry, enabled = !busy)
          if (declined) {
            Text(
              "Nothing was allowed. If the request no longer appears, open Health Connect and allow BodyFitness under app permissions.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ChunkyButton("Open Health Connect", { openHealthConnect(context) }, Modifier.fillMaxWidth(), accent = Brand.colors.berry, style = ChunkyStyle.OUTLINE)
          }
        }
        HealthStatus.HANDING_BACK -> {
          Pill("Disconnected", Brand.colors.sun)
          Text(
            "BodyFitness has stopped reading and deleted its copy. Android takes the access itself back shortly after you leave the app; " +
              "you can connect again after that.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        HealthStatus.CONNECTED -> {
          Pill("Connected", Brand.colors.mint, Modifier.popIn(), filled = true)
          Text(
            when {
              busy -> "Reading…"
              syncedAt == null -> "Not read yet."
              else -> "Last read ${readText(syncedAt)}. It is read again whenever you open the app."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          ChunkyButton("Read now", viewModel::syncNow, Modifier.fillMaxWidth(), accent = Brand.colors.mint, enabled = !busy)
          ChunkyButton("Choose what is shared", { openHealthConnect(context) }, Modifier.fillMaxWidth(), accent = Brand.colors.mint, style = ChunkyStyle.OUTLINE)
          TextButton(onClick = { confirmingDisconnect = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("DISCONNECT", style = ButtonLabel, color = MaterialTheme.colorScheme.error)
          }
        }
      }
    }
  }

  if (confirmingDisconnect) {
    ChunkyDialog(
      title = "Disconnect Health Connect?",
      confirmLabel = "Disconnect",
      onConfirm = {
        confirmingDisconnect = false
        viewModel.disconnect()
      },
      onDismiss = { confirmingDisconnect = false },
      accent = Brand.colors.berry,
      mascot = MascotMood.WORRIED,
    ) {
      Text(
        "BodyFitness gives its access back and deletes its copy of your steps, sleep and heart rate. " +
          "Weigh-ins that came from Health Connect stay in your weight history. Nothing in Health Connect itself is changed.",
        style = MaterialTheme.typography.bodyMedium,
      )
    }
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
