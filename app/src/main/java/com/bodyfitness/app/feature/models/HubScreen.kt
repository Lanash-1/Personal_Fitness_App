package com.bodyfitness.app.feature.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.core.formatBytes
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.llm.DownloadState
import com.bodyfitness.app.llm.HubRules
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.Pill
import com.bodyfitness.app.ui.SectionLabel
import java.util.Locale

/** Models from Hugging Face: the LiteRT community's chat models, and any repository opened from a link. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubScreen(onBack: () -> Unit, viewModel: HubViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val focus = LocalFocusManager.current
  // The field keeps its own text: fed back from the view model's state, which arrives a moment
  // later, fast typing would lose letters and move the cursor.
  var query by rememberSaveable { mutableStateOf("") }
  val link = remember(query) { HubRules.parseLink(query) }
  // After Android ends the app in the background, the field comes back with its text; the view model does not.
  LaunchedEffect(Unit) { viewModel.setQuery(query) }
  val startDownload = rememberDownloadStarter<DownloadRequest> { viewModel.download(it.repoId, it.path, it.fromLink) }

  LaunchedEffect(state.notice) {
    state.notice?.let {
      snackbar.showSnackbar(it)
      viewModel.dismissNotice()
    }
  }

  fun open() {
    focus.clearFocus()
    viewModel.openLink(query)
  }

  val fileActions =
    FileActions(
      download = startDownload,
      cancel = viewModel::cancel,
      use = viewModel::use,
    )

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Hugging Face models") },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
      )
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        Text(
          "These models are not tested with the coach. They get the basic logging tools at most, and may be slow or " +
            "not load at all. Each download is checked against the checksum Hugging Face publishes for it." +
            if (state.deviceRamGb > 0) " This phone has ${state.deviceRamGb} GB of memory." else "",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = query,
            onValueChange = {
              query = it.take(MAX_QUERY)
              viewModel.setQuery(query)
            },
            placeholder = { Text("Search, or paste a Hugging Face link", maxLines = 1) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Brand.colors.sky.text) },
            trailingIcon = {
              if (query.isNotEmpty()) {
                IconButton(
                  onClick = {
                    query = ""
                    viewModel.setQuery("")
                  }
                ) {
                  Icon(Icons.Filled.Close, contentDescription = "Clear")
                }
              }
            },
            shape = RoundedCornerShape(50),
            singleLine = true,
            // One action key whatever the text: changing it makes the keyboard restart mid-typing and drop letters.
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (link != null) open() else focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth(),
          )
          link?.let { ChunkyButton("Open ${it.repo}", ::open, Modifier.fillMaxWidth(), accent = Brand.colors.sky, compact = true) }
        }
      }

      state.opened?.let { opened ->
        item(key = "opened") {
          when (opened) {
            is Load.Loading -> LoadingLine("Looking it up on Hugging Face…")
            is Load.Failed ->
              ChunkyCard(Modifier.fillMaxWidth()) {
                Text(opened.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = viewModel::closeLink) { Text("Close") }
              }
            is Load.Done -> RepoCard(opened.value, state.wifiOnly, fileActions, onClose = viewModel::closeLink)
          }
        }
      }

      item(key = "list-heading") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          SectionLabel("From ${HubRules.COMMUNITY}")
          Text(
            "Chat models published by the makers of the runtime this app uses, most downloaded first." +
              if (state.hiddenCount > 0)
                " ${state.hiddenCount} more are hidden: speech, image and other non-chat models, ones that need an account, " +
                  "and ones far too big for this phone. A link opens any of them."
              else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      when (val list = state.list) {
        is Load.Loading -> item(key = "list-loading") { LoadingLine("Loading the list from Hugging Face…") }
        is Load.Failed ->
          item(key = "list-failed") {
            Column {
              Text(list.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
              TextButton(onClick = viewModel::loadList) { Text("Try again") }
            }
          }
        is Load.Done -> {
          if (list.value.isEmpty()) {
            item(key = "list-empty") {
              Text(
                if (state.query.isBlank()) "No models to show." else "No models match \"${state.query.trim()}\".",
                style = MaterialTheme.typography.bodyMedium,
              )
            }
          }
          items(list.value, key = { it.repoId }) { card ->
            if (card.files is Load.Loading) LaunchedEffect(card.repoId) { viewModel.loadDetails(card.repoId) }
            RepoCard(card, state.wifiOnly, fileActions, onRetry = { viewModel.retryDetails(card.repoId) })
          }
        }
      }
    }
  }
}

/** A file to download, and which card it was tapped on. */
private data class DownloadRequest(val repoId: String, val path: String, val fromLink: Boolean)

private class FileActions(
  val download: (DownloadRequest) -> Unit,
  /** Stops a download, or forgets one that failed, deleting what it fetched. */
  val cancel: (modelId: String) -> Unit,
  val use: (modelId: String) -> Unit,
)

@Composable
private fun RepoCard(card: HubCard, wifiOnly: Boolean, actions: FileActions, onRetry: () -> Unit = {}, onClose: (() -> Unit)? = null) {
  val colors = Brand.colors
  ChunkyCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      IconBadge(AppIcons.Kettlebell, colors.sky)
      Column(Modifier.weight(1f)) {
        Text(card.name, style = MaterialTheme.typography.titleMedium)
        Text(
          listOfNotNull(card.owner, card.downloads?.let { "${formatCount(it)} downloads" }, card.license).joinToString(" · "),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      onClose?.let { IconButton(onClick = it) { Icon(Icons.Filled.Close, contentDescription = "Close ${card.name}") } }
    }
    when (val files = card.files) {
      is Load.Loading -> LoadingLine("Checking its files…")
      is Load.Failed -> {
        Text(files.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry) { Text("Try again") }
      }
      is Load.Done -> {
        // Many repositories hold several versions of one model. Show the first (the smallest), and
        // any the user has started on, until asked for the rest.
        var showAll by rememberSaveable(card.repoId) { mutableStateOf(false) }
        val shown = if (showAll) files.value else files.value.filterIndexed { index, file -> index == 0 || file.modelId != null }
        shown.forEachIndexed { index, file ->
          if (index > 0) HorizontalDivider(color = colors.cardBorder)
          FileLine(DownloadRequest(card.repoId, file.path, card.fromLink), file, wifiOnly, actions)
        }
        val more = files.value.size - shown.size
        if (more > 0 || showAll && files.value.size > 1) {
          TextButton(onClick = { showAll = !showAll }) {
            Text(if (showAll) "Show fewer versions" else if (more == 1) "Show 1 more version" else "Show $more more versions")
          }
        }
      }
    }
  }
}

@Composable
private fun FileLine(request: DownloadRequest, file: HubFileRow, wifiOnly: Boolean, actions: FileActions) {
  val colors = Brand.colors
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(file.fileName, style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      when {
        file.active -> Pill("In use", colors.mint, filled = true)
        file.installed -> Pill("On this phone", colors.mint)
      }
      if (file.tooHeavy) Pill("Too large for this phone", colors.berry)
      if (!file.generic) Pill("Made for one chip", colors.sun)
    }
    Text(
      "${formatBytes(file.sizeBytes)} download · needs ${formatBytes(file.sizeBytes * 2)} of storage",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!file.generic && !file.installed) {
      Text(
        "Built for one family of phone chips. It may not load on this phone.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    val modelId = file.modelId
    when {
      file.sameAs != null ->
        Text("This is ${file.sameAs}. Download it from the main list of models.", style = MaterialTheme.typography.bodySmall)
      file.installed && modelId != null ->
        if (!file.active) ChunkyButton("Use this model", { actions.use(modelId) }, accent = colors.mint, compact = true)
      else ->
        when (val download = file.download) {
          DownloadState.Idle -> ChunkyButton("Download", { actions.download(request) }, Modifier.fillMaxWidth(), accent = colors.grape, compact = true)
          DownloadState.Waiting ->
            DownloadProgress(label = if (wifiOnly) "Waiting for Wi-Fi…" else "Waiting for a connection…", fraction = null, onCancel = { modelId?.let(actions.cancel) })
          is DownloadState.Running ->
            DownloadProgress(
              label = if (download.verifying) "Checking the file…" else "${formatBytes(download.bytes)} of ${formatBytes(download.total)}",
              fraction = if (download.verifying) null else download.bytes.toFloat() / download.total,
              onCancel = { modelId?.let(actions.cancel) },
            )
          is DownloadState.Failed -> {
            Text(download.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            ChunkyButton("Try again", { actions.download(request) }, Modifier.fillMaxWidth(), accent = colors.grape, compact = true)
            modelId?.let { TextButton(onClick = { actions.cancel(it) }) { Text("Remove") } }
          }
        }
    }
  }
}

@Composable
private fun LoadingLine(text: String) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    CircularProgressIndicator(Modifier.size(20.dp), color = Brand.colors.sky.fill, strokeWidth = 2.dp)
    Text(text, style = MaterialTheme.typography.bodyMedium)
  }
}

private const val MAX_QUERY = 300

/** 2049399 → "2.0M", 21757 → "21.8K", 512 → "512". */
internal fun formatCount(count: Long): String =
  when {
    count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
    count >= 1_000 -> String.format(Locale.US, "%.1fK", count / 1_000.0)
    else -> count.toString()
  }
