package com.bodyfitness.app.feature.coach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import com.bodyfitness.app.BuildConfig
import com.bodyfitness.app.coach.CoachMessage
import com.bodyfitness.app.coach.ToolActivity
import com.bodyfitness.app.llm.ChatRole
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoachScreen(onOpenModels: () -> Unit, viewModel: CoachViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()

  // Also covers coming back from the background, when the model may have been released.
  LifecycleResumeEffect(Unit) {
    viewModel.onShown()
    onPauseOrDispose {}
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("Coach")
            statusLine(state.status)?.let {
              Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
        },
        actions = {
          if (state.messages.isNotEmpty()) {
            IconButton(onClick = viewModel::newChat, enabled = !state.generating) {
              Icon(Icons.Filled.Add, contentDescription = "New chat")
            }
          }
          IconButton(onClick = onOpenModels) { Icon(Icons.Filled.Settings, contentDescription = "Coach model") }
        },
      )
    },
    bottomBar = {
      if (state.status is CoachStatus.Ready) {
        val voiceAccepted by viewModel.voiceServiceAccepted.collectAsStateWithLifecycle()
        MessageInput(
          generating = state.generating,
          onSend = viewModel::send,
          onStop = viewModel::stop,
          voiceServiceAccepted = voiceAccepted,
          onAcceptVoiceService = viewModel::acceptVoiceService,
        )
      }
    },
  ) { padding ->
    Box(Modifier.fillMaxSize().padding(padding)) {
      when (val status = state.status) {
        CoachStatus.Checking -> Unit
        CoachStatus.NoModel ->
          StatePanel(
            title = "Your coach lives on this phone",
            body = "Nothing you say leaves the device. To get started, download a coach model. It is a one-time download.",
            action = "Choose a model",
            onAction = onOpenModels,
          )
        CoachStatus.Loading ->
          StatePanel(
            title = "Waking up your coach",
            body = "Loading the model into memory. This can take a little while the first time.",
            busy = true,
          )
        is CoachStatus.Failed ->
          StatePanel(
            title = "The coach could not start",
            body = status.message,
            warning = true,
            action = "Try again",
            onAction = viewModel::retry,
            secondaryAction = "Choose another model",
            onSecondaryAction = onOpenModels,
          )
        is CoachStatus.Ready ->
          if (state.messages.isEmpty()) {
            Welcome(onPick = viewModel::send)
          } else {
            Transcript(state.messages, busy = state.generating, onUndo = viewModel::undo, onDecide = viewModel::decide)
          }
      }
    }
  }
}

private fun statusLine(status: CoachStatus): String? =
  when (status) {
    is CoachStatus.Ready -> status.modelName + " · on this phone"
    CoachStatus.Loading -> "Loading model…"
    else -> null
  }

@Composable
private fun Transcript(messages: List<CoachMessage>, busy: Boolean, onUndo: (Long) -> Unit, onDecide: (Long, String, Boolean) -> Unit) {
  val list = rememberLazyListState()
  // Reversed so the newest message stays pinned to the bottom while a reply streams in. A list
  // with keys holds on to the message it was showing when new ones arrive, which would leave
  // them below the edge, so each new message is brought into view.
  val newest = messages.lastOrNull()?.id
  LaunchedEffect(newest) { list.scrollToItem(0) }
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    state = list,
    reverseLayout = true,
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
  ) {
    items(messages.asReversed(), key = { it.id }) { message -> MessageRow(message, busy, onUndo, onDecide) }
  }
}

@Composable
private fun MessageRow(message: CoachMessage, busy: Boolean, onUndo: (Long) -> Unit, onDecide: (Long, String, Boolean) -> Unit) {
  val fromUser = message.role == ChatRole.USER
  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = if (fromUser) Alignment.End else Alignment.Start,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    message.tools.forEach { activity ->
      if (activity.status == ToolActivity.Status.NEEDS_CONFIRM) {
        ConfirmCard(activity, enabled = !busy, onDecide = { accept -> onDecide(message.id, activity.name, accept) })
      } else {
        ToolLine(activity, enabled = !busy, onUndo = onUndo)
      }
    }

    val waiting = message.streaming && message.text.isEmpty()
    if (waiting) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Text("Thinking…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    } else if (message.text.isNotEmpty()) {
      Surface(
        color = if (fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (fromUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        shape =
          RoundedCornerShape(
            topStart = 20.dp,
            topEnd = 20.dp,
            bottomStart = if (fromUser) 20.dp else 6.dp,
            bottomEnd = if (fromUser) 6.dp else 20.dp,
          ),
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(if (fromUser) 0.85f else 0.92f),
      ) {
        Text(message.text, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyLarge)
      }
    }

    message.error?.let {
      Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    message.notice?.let { notice ->
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
        Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
      }
    }
    if (BuildConfig.DEBUG) {
      message.stats?.let { stats ->
        Text(
          String.format(Locale.US, "%.1f tokens/s · %d tokens", stats.outputTokensPerSecond, stats.outputTokens),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.outline,
        )
      }
    }
  }
}

@Composable
private fun ToolLine(activity: ToolActivity, enabled: Boolean, onUndo: (Long) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      when (activity.status) {
        ToolActivity.Status.RUNNING -> CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        ToolActivity.Status.DONE ->
          Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        ToolActivity.Status.FAILED ->
          Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
        ToolActivity.Status.UNDONE,
        ToolActivity.Status.CANCELLED,
        ToolActivity.Status.NEEDS_CONFIRM ->
          Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      Text(
        text =
          when (activity.status) {
            ToolActivity.Status.FAILED -> "${activity.label} did not work"
            ToolActivity.Status.UNDONE -> "${activity.label} · undone"
            ToolActivity.Status.CANCELLED -> "${activity.label} · cancelled"
            else -> activity.label
          },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      val actionId = activity.actionId
      if (activity.status == ToolActivity.Status.DONE && actionId != null) {
        // Compact, but still a full-size touch target.
        TextButton(onClick = { onUndo(actionId) }, enabled = enabled, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Undo") }
      }
    }
    // What a confirmed change did, or how an undo went. A cancelled proposal needs no epitaph.
    activity.note?.takeIf { activity.status != ToolActivity.Status.CANCELLED }?.let {
      Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 22.dp))
    }
  }
}

/** A substantial change the coach wants to make, waiting for the user's word. */
@Composable
private fun ConfirmCard(activity: ToolActivity, enabled: Boolean, onDecide: (Boolean) -> Unit) {
  OutlinedCard(modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(0.92f)) {
    Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text("Please confirm this change", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(activity.note ?: activity.label, style = MaterialTheme.typography.bodyLarge)
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = { onDecide(false) }, enabled = enabled) { Text("Cancel") }
        TextButton(onClick = { onDecide(true) }, enabled = enabled) { Text("Confirm") }
      }
    }
  }
}

@Composable
private fun Welcome(onPick: (String) -> Unit) {
  Column(
    modifier = Modifier.fillMaxSize().padding(24.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.Start,
  ) {
    Text("What are we working on today?", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(8.dp))
    Text(
      "Ask about training, food or recovery. Everything stays on this phone.",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(20.dp))
    STARTERS.forEach { starter -> SuggestionChip(onClick = { onPick(starter) }, label = { Text(starter) }) }
  }
}

@Composable
private fun StatePanel(
  title: String,
  body: String,
  busy: Boolean = false,
  warning: Boolean = false,
  action: String? = null,
  onAction: () -> Unit = {},
  secondaryAction: String? = null,
  onSecondaryAction: () -> Unit = {},
) {
  Column(
    modifier = Modifier.fillMaxSize().padding(32.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    if (busy) {
      CircularProgressIndicator()
      Spacer(Modifier.height(24.dp))
    }
    if (warning) {
      Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(40.dp))
      Spacer(Modifier.height(16.dp))
    }
    Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Text(
      body,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
    if (action != null) {
      Spacer(Modifier.height(24.dp))
      Button(onClick = onAction) { Text(action) }
    }
    if (secondaryAction != null) {
      Spacer(Modifier.height(4.dp))
      OutlinedButton(onClick = onSecondaryAction) { Text(secondaryAction) }
    }
  }
}

@Composable
private fun MessageInput(
  generating: Boolean,
  onSend: (String) -> Unit,
  onStop: () -> Unit,
  voiceServiceAccepted: Boolean,
  onAcceptVoiceService: () -> Unit,
) {
  var draft by rememberSaveable { mutableStateOf("") }
  val context = LocalContext.current
  // Looked up once per visit: installing or removing a speech service mid-chat is not worth tracking.
  val voiceMode = remember { Voice.mode(context) }
  val voice = remember { VoiceListener(context, voiceMode) }
  var explaining by rememberSaveable { mutableStateOf(false) }

  val listen = { voice.start { heard -> draft = if (draft.isBlank()) heard else draft.trimEnd() + " " + heard } }
  val askMicrophone =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) listen() else voice.fail(Voice.NEEDS_MICROPHONE)
    }
  val startVoice = {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
      listen()
    } else {
      askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
    }
  }

  // The microphone is never left open behind the user's back.
  DisposableEffect(voice) { onDispose { voice.cancel() } }
  LifecycleEventEffect(Lifecycle.Event.ON_STOP) { voice.cancel() }

  if (explaining) {
    AlertDialog(
      onDismissRequest = { explaining = false },
      title = { Text("Voice typing uses your phone's speech service") },
      text = {
        Text(
          "This phone cannot turn speech into text by itself, so voice typing goes through its speech service " +
            "(on most phones, Google's). That service may send what you say to its provider.\n\n" +
            "BodyFitness itself still sends nothing, and what you type never leaves the phone."
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            explaining = false
            onAcceptVoiceService()
            startVoice()
          }
        ) {
          Text("Use voice typing")
        }
      },
      dismissButton = { TextButton(onClick = { explaining = false }) { Text("Not now") } },
    )
  }

  Surface(tonalElevation = 2.dp) {
    Column(
      // Whichever is taller: the keyboard or the navigation bar. Never both.
      Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
      when (val state = voice.state) {
        is VoiceState.Listening ->
          Text(
            if (state.heard.isEmpty()) "Listening…" else "Listening… ${state.heard}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
          )
        is VoiceState.Failed ->
          Text(
            state.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
          )
        VoiceState.Idle -> Unit
      }
      Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = draft,
          onValueChange = {
            draft = it
            voice.dismissProblem()
          },
          modifier = Modifier.weight(1f),
          placeholder = { Text("Message your coach") },
          maxLines = 5,
          shape = RoundedCornerShape(24.dp),
          keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        if (voiceMode != VoiceMode.NONE && !generating) {
          if (voice.listening) {
            FilledTonalIconButton(onClick = voice::finish) { Icon(Icons.Filled.Check, contentDescription = "Done speaking") }
          } else {
            IconButton(
              onClick = {
                // On-device recognition needs no warning; the phone's speech service does, once.
                if (voiceMode == VoiceMode.SERVICE && !voiceServiceAccepted) explaining = true else startVoice()
              }
            ) {
              Icon(Voice.MicIcon, contentDescription = "Speak your message")
            }
          }
        }
        if (generating) {
          FilledIconButton(onClick = onStop) { Icon(Icons.Filled.Close, contentDescription = "Stop") }
        } else {
          FilledIconButton(
            onClick = {
              voice.cancel()
              onSend(draft)
              draft = ""
            },
            enabled = draft.isNotBlank(),
          ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
          }
        }
      }
    }
  }
}

private val STARTERS =
  listOf(
    "Give me a 20-minute bodyweight workout",
    "What should I eat before a morning workout?",
    "How much protein do I need each day?",
  )
