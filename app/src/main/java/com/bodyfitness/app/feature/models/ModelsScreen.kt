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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.BuildConfig
import com.bodyfitness.app.core.formatBytes
import com.bodyfitness.app.llm.DownloadState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(onBack: () -> Unit, onOpenBench: () -> Unit, onOpenEval: () -> Unit, viewModel: ModelsViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val snackbar = remember { SnackbarHostState() }
  var pendingDownload by remember { mutableStateOf<String?>(null) }
  var confirmDelete by remember { mutableStateOf<ModelRow?>(null) }

  // The download runs whether or not notifications are allowed; they only show its progress.
  val notificationPermission =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
      pendingDownload?.let(viewModel::download)
      pendingDownload = null
    }
  val filePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::import) }

  fun startDownload(id: String) {
    val needsPermission =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    if (needsPermission) {
      pendingDownload = id
      notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      viewModel.download(id)
    }
  }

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
        Text(
          "The coach is a language model that runs on this phone. Pick one that suits its memory." +
            if (state.loading) "" else " This phone has ${state.deviceRamGb} GB of memory and ${formatBytes(state.freeStorageBytes)} of free storage.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        )
      }

      item {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          OutlinedButton(onClick = { filePicker.launch(arrayOf("*/*")) }, enabled = state.importing == null) {
            Text("Import a model file")
          }
          state.importing?.let { progress ->
            val total = progress.totalBytes
            if (total != null && total > 0) {
              LinearProgressIndicator(
                progress = { (progress.copiedBytes.toFloat() / total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
              )
            } else {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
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
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
          Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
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
      }
    }
  }

  confirmDelete?.let { row ->
    AlertDialog(
      onDismissRequest = { confirmDelete = null },
      title = { Text("Delete ${row.name}?") },
      text = {
        Text(
          if (row.inCatalog) "This frees up to ${formatBytes(row.storageBytes)}. You can download it again later."
          else "This frees up to ${formatBytes(row.storageBytes)}. You will need the original file to bring it back."
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            viewModel.delete(row.id)
            confirmDelete = null
          }
        ) {
          Text("Delete")
        }
      },
      dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Keep") } },
    )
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
) {
  Card(
    colors =
      CardDefaults.cardColors(
        containerColor =
          if (row.active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
      )
  ) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(row.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        when {
          row.active -> Badge("In use", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
          row.recommended -> Badge("Recommended", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
          row.tooHeavy -> Badge("Too large for this phone", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        }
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
            if (!row.active) Button(onClick = onUse) { Text("Use this model") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete ${row.name}") }
          }
        else ->
          when (val download = row.download) {
            DownloadState.Idle -> Button(onClick = onDownload) { Text("Download") }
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
              Button(onClick = onDownload) { Text("Try again") }
            }
          }
      }
    }
  }
}

@Composable
private fun DownloadProgress(label: String, fraction: Float?, onCancel: () -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (fraction != null) {
      LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
    } else {
      LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
      TextButton(onClick = onCancel) { Text("Cancel") }
    }
  }
}

@Composable
private fun Badge(text: String, background: Color, content: Color) {
  Surface(color = background, contentColor = content, shape = MaterialTheme.shapes.small) {
    Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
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
      Text(title, style = MaterialTheme.typography.bodyLarge)
      Spacer(Modifier.height(2.dp))
      Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.width(12.dp))
    Switch(checked = checked, onCheckedChange = null)
  }
}
