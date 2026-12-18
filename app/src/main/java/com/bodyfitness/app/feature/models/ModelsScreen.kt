package com.bodyfitness.app.feature.models

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.BuildConfig
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyBar
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.MascotSays
import com.bodyfitness.app.ui.Pill
import com.bodyfitness.app.core.formatBytes
import com.bodyfitness.app.llm.DownloadState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
  onBack: () -> Unit,
  onOpenHub: () -> Unit,
  onOpenBench: () -> Unit,
  onOpenEval: () -> Unit,
  onOpenPhotoCheck: () -> Unit,
  viewModel: ModelsViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  var confirmDelete by remember { mutableStateOf<ModelRow?>(null) }

  val startDownload = rememberDownloadStarter(viewModel::download)
  val filePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::import) }

  LaunchedEffect(state.notice) {
    state.notice?.let {
      snackbar.showSnackbar(it)
      viewModel.dismissNotice()
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Coach model") },
        navigationIcon = {
          IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        },
      )
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        MascotSays(
          "I am a language model that runs on this phone. Pick one that suits its memory." +
            if (state.loading) "" else " This phone has ${state.deviceRamGb} GB of memory and ${formatBytes(state.freeStorageBytes)} of free storage.",
          mood = MascotMood.HAPPY,
          style = MaterialTheme.typography.bodyMedium,
        )
      }

      items(state.rows, key = { it.id }) { row ->
        ModelCard(
          row = row,
          wifiOnly = state.wifiOnly,
          onDownload = { startDownload(row.id) },
          onCancel = { viewModel.cancelDownload(row.id) },
          onUse = { viewModel.use(row.id) },
          onDelete = { confirmDelete = row },
          // A Hugging Face model that never finished downloading can be taken off the list.
          onRemove = if (row.source == ModelSource.HUGGING_FACE) ({ viewModel.cancelDownload(row.id) }) else null,
        )
      }

      item { HubCard(onOpenHub) }

      item {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          ChunkyButton("Import a model file", { filePicker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), style = ChunkyStyle.OUTLINE, enabled = state.importing == null)
          state.importing?.let { progress ->
            val total = progress.totalBytes
            if (total != null && total > 0) {
              ChunkyBar((progress.copiedBytes.toFloat() / total).coerceIn(0f, 1f), color = Brand.colors.grape.fill, delayMillis = 0)
            } else {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Brand.colors.grape.fill, trackColor = Brand.colors.track)
            }
            Text("Copying ${formatBytes(progress.copiedBytes)}", style = MaterialTheme.typography.labelMedium)
          }
          Text(
            "For a .litertlm file you already have on this phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      item {
        ChunkyCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
          Column {
            SettingRow(
              title = "Download on Wi-Fi only",
              body = "Model files are large. Turn off to allow mobile data.",
              checked = state.wifiOnly,
              onChange = viewModel::setWifiOnly,
            )
            SettingRow(
              title = "Use the graphics chip",
              body = "Faster on some phones. If it does not work here, the coach falls back to the processor.",
              checked = state.useGpu,
              onChange = viewModel::setUseGpu,
            )
          }
        }
      }

      if (BuildConfig.DEBUG) {
        item { TextButton(onClick = onOpenBench) { Text("Model benchmark (debug)") } }
        item { TextButton(onClick = onOpenEval) { Text("Coach check (debug)") } }
        item { TextButton(onClick = onOpenPhotoCheck) { Text("Photo check (debug)") } }
      }
    }
  }

  confirmDelete?.let { row ->
    ChunkyDialog(
      title = "Delete ${row.name}?",
      confirmLabel = "Delete",
      onConfirm = {
        viewModel.delete(row.id)
        confirmDelete = null
      },
      onDismiss = { confirmDelete = null },
      dismissLabel = "Keep",
      accent = Brand.colors.berry,
      mascot = MascotMood.WORRIED,
    ) {
      Text(
        if (row.source != ModelSource.IMPORTED) "This frees up to ${formatBytes(row.storageBytes)}. You can download it again later."
        else "This frees up to ${formatBytes(row.storageBytes)}. You will need the original file to bring it back.",
        style = MaterialTheme.typography.bodyMedium,
      )
    }
  }
}

/** Leads to the Hugging Face screen. */
@Composable
private fun HubCard(onOpen: () -> Unit) {
  val colors = Brand.colors
  ChunkyCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      IconBadge(Icons.Filled.Search, colors.sky)
      Text("More models from Hugging Face", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    }
    Text(
      "Browse other models in the format this app runs, or paste a link to one. They are not tested with the coach.",
      style = MaterialTheme.typography.bodyMedium,
    )
    ChunkyButton("Browse Hugging Face", onOpen, Modifier.fillMaxWidth(), accent = colors.sky, style = ChunkyStyle.OUTLINE, compact = true)
  }
}

/**
 * Returns a function that starts a download, first asking for permission to show notifications
 * where Android requires it. The download runs either way; notifications only show its progress.
 */
@Composable
internal fun <T : Any> rememberDownloadStarter(start: (T) -> Unit): (T) -> Unit {
  val context = LocalContext.current
  val currentStart by rememberUpdatedState(start)
  var pending by remember { mutableStateOf<T?>(null) }
  val permission =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
      pending?.let(currentStart)
      pending = null
    }
  return { item ->
    val needsPermission =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    if (needsPermission) {
      pending = item
      permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      currentStart(item)
    }
  }
}

@Composable
private fun ModelCard(
  row: ModelRow,
  wifiOnly: Boolean,
  onDownload: () -> Unit,
  onCancel: () -> Unit,
  onUse: () -> Unit,
  onDelete: () -> Unit,
  onRemove: (() -> Unit)?,
) {
  val colors = Brand.colors
  ChunkyCard(
    Modifier.fillMaxWidth(),
    color = if (row.active) colors.mint.soft else colors.card,
    edge = if (row.active) colors.mint.fill.copy(alpha = 0.5f) else colors.cardBorder,
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val badge = when {
          row.active -> colors.mint
          row.source == ModelSource.HUGGING_FACE -> colors.sky
          else -> colors.grape
        }
        IconBadge(AppIcons.Kettlebell, badge, filled = row.active)
        Text(row.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
      }
      when {
        row.active -> Pill("In use", colors.mint, filled = true)
        row.recommended -> Pill("Recommended", colors.sun, filled = true)
        row.tooHeavy -> Pill("Too large for this phone", colors.berry)
        row.source == ModelSource.HUGGING_FACE -> Pill("Not tested", colors.sky)
      }
      row.summary?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
      Text(
        listOfNotNull(
            if (row.installed) "Uses up to ${formatBytes(row.storageBytes)} of storage"
            else "${formatBytes(row.sizeBytes)} download · needs ${formatBytes(row.storageBytes)} of storage",
            row.license,
          )
          .joinToString(" · "),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      when {
        row.installed ->
          Row(verticalAlignment = Alignment.CenterVertically) {
            if (!row.active) ChunkyButton("Use this model", onUse, accent = colors.mint, compact = true)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete ${row.name}") }
          }
        else ->
          when (val download = row.download) {
            DownloadState.Idle -> {
              ChunkyButton("Download", onDownload, Modifier.fillMaxWidth(), accent = colors.grape, compact = true)
              onRemove?.let { TextButton(onClick = it) { Text("Remove from the list") } }
            }
            DownloadState.Waiting ->
              DownloadProgress(
                label = if (wifiOnly) "Waiting for Wi-Fi…" else "Waiting for a connection…",
                fraction = null,
                onCancel = onCancel,
              )
            is DownloadState.Running ->
              DownloadProgress(
                label =
                  if (download.verifying) "Checking the file…"
                  else "${formatBytes(download.bytes)} of ${formatBytes(download.total)}",
                fraction = if (download.verifying) null else download.bytes.toFloat() / download.total,
                onCancel = onCancel,
              )
            is DownloadState.Failed -> {
              Text(download.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
              ChunkyButton("Try again", onDownload, Modifier.fillMaxWidth(), accent = colors.grape, compact = true)
              onRemove?.let { TextButton(onClick = it) { Text("Remove from the list") } }
            }
          }
      }
  }
}

@Composable
internal fun DownloadProgress(label: String, fraction: Float?, onCancel: () -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (fraction != null) {
      ChunkyBar(fraction.coerceIn(0f, 1f), color = Brand.colors.grape.fill, delayMillis = 0)
    } else {
      LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(8.dp), color = Brand.colors.grape.fill, trackColor = Brand.colors.track)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
      TextButton(onClick = onCancel) { Text("Cancel") }
    }
  }
}

@Composable
private fun SettingRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
  // The whole row is the switch: a larger target, and one item for screen readers.
  Row(
    Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Spacer(Modifier.height(2.dp))
      Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.width(12.dp))
    Switch(checked = checked, onCheckedChange = null)
  }
}
