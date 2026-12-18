package com.bodyfitness.app.feature.coach

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.theme.Accent
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.theme.ButtonLabel
import com.bodyfitness.app.ui.AccentCard
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyIconButton
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.enter
import com.bodyfitness.app.ui.popIn
import com.bodyfitness.app.ui.pulse
import kotlin.math.PI
import kotlin.math.sin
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import com.bodyfitness.app.coach.CoachOrchestrator
import com.bodyfitness.app.coach.ToolActivity
import com.bodyfitness.app.data.WebLink
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import com.bodyfitness.app.llm.ChatRole
import java.util.Locale
import android.content.ActivityNotFoundException
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
      val ready = state.status as? CoachStatus.Ready
      if (ready != null) {
        val voiceAccepted by viewModel.voiceServiceAccepted.collectAsStateWithLifecycle()
        val webAccepted by viewModel.webSearchAccepted.collectAsStateWithLifecycle()
        MessageInput(
          generating = state.generating,
          onSend = viewModel::send,
          onStop = viewModel::stop,
          voiceServiceAccepted = voiceAccepted,
          onAcceptVoiceService = viewModel::acceptVoiceService,
          webSearchAccepted = webAccepted,
          onAcceptWebSearch = viewModel::acceptWebSearch,
          photos =
            if (ready.seesPhotos) PhotoInput(state.attached, viewModel::photoFile, viewModel::cameraTarget, viewModel::attach, viewModel::detach)
            else null,
        )
      }
    },
  ) { padding ->
    Box(Modifier.fillMaxSize().padding(padding)) {
      when (val status = state.status) {
        CoachStatus.Checking -> Unit
        CoachStatus.NoModel ->
          StatePanel(
            mood = MascotMood.SLEEPY,
            title = "Your coach lives on this phone",
            body = "What you say stays on the device unless you ask the coach to search the web. To get started, download a coach model. It is a one-time download.",
            action = "Choose a model",
            onAction = onOpenModels,
          )
        CoachStatus.Loading ->
          StatePanel(
            mood = MascotMood.THINKING,
            title = "Waking up your coach",
            body = "Loading the model into memory. This can take a little while the first time.",
            busy = true,
          )
        is CoachStatus.Failed ->
          StatePanel(
            mood = MascotMood.WORRIED,
            title = "The coach could not start",
            body = status.message,
            action = "Try again",
            onAction = viewModel::retry,
            secondaryAction = "Choose another model",
            onSecondaryAction = onOpenModels,
          )
        is CoachStatus.Ready ->
          if (state.messages.isEmpty()) {
            Welcome(onPick = viewModel::send)
          } else {
            Transcript(
              state.messages,
              busy = state.generating,
              onUndo = viewModel::undo,
              onDecide = viewModel::decide,
              photoFile = viewModel::photoFile,
              plate = state.plate,
              plateActions =
                remember(viewModel) {
                  PlateActions(viewModel::pickFood, viewModel::changeAmount, viewModel::findFoods, viewModel::addFood, viewModel::plateMeal, viewModel::logPlate)
                },
            )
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
private fun Transcript(
  messages: List<CoachMessage>,
  busy: Boolean,
  onUndo: (Long) -> Unit,
  onDecide: (Long, String, Boolean) -> Unit,
  photoFile: (String) -> File,
  plate: PlateDraft?,
  plateActions: PlateActions,
) {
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
    val newestCoach = messages.lastOrNull { it.role != ChatRole.USER }?.id
    items(messages.asReversed(), key = { it.id }) { message ->
      MessageRow(
        message,
        busy,
        onUndo,
        onDecide,
        photoFile,
        plate = plate?.takeIf { it.replyId == message.id },
        plateActions = plateActions,
        showAvatar = message.id == newestCoach,
        modifier = Modifier.animateItem(fadeInSpec = tween(220), placementSpec = spring(dampingRatio = 0.8f, stiffness = 500f), fadeOutSpec = tween(150)),
      )
    }
  }
}

@Composable
private fun MessageRow(
  message: CoachMessage,
  busy: Boolean,
  onUndo: (Long) -> Unit,
  onDecide: (Long, String, Boolean) -> Unit,
  photoFile: (String) -> File,
  plate: PlateDraft?,
  plateActions: PlateActions,
  showAvatar: Boolean,
  modifier: Modifier = Modifier,
) {
  val fromUser = message.role == ChatRole.USER
  val colors = Brand.colors
  Column(
    modifier = modifier.fillMaxWidth(),
    horizontalAlignment = if (fromUser) Alignment.End else Alignment.Start,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    // What the user picked for a photo came after the coach's words, and goes under them.
    val (picked, working) = message.tools.partition { it.name == CoachOrchestrator.PHOTO_PICK }
    working.forEach { activity ->
      if (activity.status == ToolActivity.Status.NEEDS_CONFIRM) {
        ConfirmCard(activity, enabled = !busy, onDecide = { accept -> onDecide(message.id, activity.name, accept) })
      } else {
        ToolLine(activity, enabled = !busy, onUndo = onUndo)
      }
    }

    val waiting = message.streaming && message.text.isEmpty()
    val shape =
      RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (fromUser) 20.dp else 6.dp, bottomEnd = if (fromUser) 6.dp else 20.dp)
    if (fromUser) {
      message.photo?.let { name -> SentPhoto(photoFile(name), width = 220.dp, modifier = Modifier.clip(RoundedCornerShape(18.dp))) }
      if (message.text.isNotEmpty()) {
        Text(
          message.text,
          style = MaterialTheme.typography.bodyLarge,
          color = colors.ember.onFill,
          modifier = Modifier.widthIn(max = 420.dp).background(colors.ember.fill, shape).padding(horizontal = 14.dp, vertical = 10.dp),
        )
      }
    } else if (waiting || message.text.isNotEmpty()) {
      // The coach's words, with the mascot beside the newest reply.
      Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showAvatar) Mascot(if (message.streaming) MascotMood.THINKING else MascotMood.HAPPY, Modifier.size(AVATAR)) else Spacer(Modifier.size(AVATAR))
        Box(
          Modifier.widthIn(max = 520.dp)
            .background(colors.card, shape)
            .border(2.dp, colors.cardBorder, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
          if (waiting) TypingDots() else Text(message.text, style = MaterialTheme.typography.bodyLarge)
        }
      }
    }

    picked.forEach { ToolLine(it, enabled = !busy, onUndo = onUndo) }
    if (plate != null) {
      PlatePicker(plate, enabled = !busy, actions = plateActions, modifier = Modifier.padding(start = AVATAR + 8.dp).widthIn(max = 520.dp).fillMaxWidth())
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
          modifier = Modifier.padding(start = if (fromUser) 0.dp else AVATAR + 8.dp),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.outline,
        )
      }
    }
  }
}

@Composable
private fun ToolLine(activity: ToolActivity, enabled: Boolean, onUndo: (Long) -> Unit) {
  Column(Modifier.padding(start = AVATAR + 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      when (activity.status) {
        ToolActivity.Status.RUNNING -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.5.dp, color = Brand.colors.ember.fill)
        ToolActivity.Status.DONE ->
          Box(Modifier.size(20.dp).popIn().background(Brand.colors.mint.fill, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(13.dp), tint = Brand.colors.mint.onFill)
          }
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
        TextButton(onClick = { onUndo(actionId) }, enabled = enabled, contentPadding = PaddingValues(horizontal = 12.dp)) {
          Text("UNDO", style = ButtonLabel, color = Brand.colors.ember.text)
        }
      }
    }
    // What a confirmed change did, or how an undo went. A cancelled proposal needs no epitaph.
    activity.note?.takeIf { activity.status != ToolActivity.Status.CANCELLED }?.let {
      Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 28.dp))
    }
    if (activity.links.isNotEmpty()) SourceLinks(activity.links, Modifier.padding(start = 28.dp))
  }
}

/** The pages a web search found, to open in the browser and check the coach against. */
@Composable
private fun SourceLinks(links: List<WebLink>, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val uris = LocalUriHandler.current
  FlowRow(modifier.widthIn(max = 520.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    links.forEach { link ->
      AssistChip(
        onClick = {
          try {
            uris.openUri(link.url)
          } catch (missing: ActivityNotFoundException) {
            Toast.makeText(context, "No browser was found to open it.", Toast.LENGTH_LONG).show()
          }
        },
        label = { Text(link.title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(AppIcons.Globe, contentDescription = null, modifier = Modifier.size(14.dp), tint = Brand.colors.sky.text) },
        // Read as its label, a button; saying "Open" as well made it read the title twice.
        modifier = Modifier.widthIn(max = 260.dp),
      )
    }
  }
}

/** A substantial change the coach wants to make, waiting for the user's word. */
@Composable
private fun ConfirmCard(activity: ToolActivity, enabled: Boolean, onDecide: (Boolean) -> Unit) {
  AccentCard(Brand.colors.sun, Modifier.padding(start = AVATAR + 8.dp).widthIn(max = 520.dp).fillMaxWidth().popIn(), soft = true, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    SectionLabel("Please confirm this change", color = Brand.colors.sun.onSoft)
    Text(activity.note ?: activity.label, style = MaterialTheme.typography.bodyLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      ChunkyButton("Cancel", { onDecide(false) }, Modifier.weight(1f), accent = Brand.colors.ember, style = ChunkyStyle.OUTLINE, enabled = enabled, compact = true)
      ChunkyButton("Confirm", { onDecide(true) }, Modifier.weight(1f), accent = Brand.colors.mint, enabled = enabled, compact = true)
    }
  }
}

@Composable
private fun Welcome(onPick: (String) -> Unit) {
  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
  ) {
    Mascot(MascotMood.WAVE, Modifier.size(120.dp).align(Alignment.CenterHorizontally))
    Text("What are we working on today?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().enter(1))
    Text(
      "Ask about training, food or recovery. Everything stays on this phone, unless you tap the globe to search the web.",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth().enter(2),
    )
    Spacer(Modifier.height(4.dp))
    STARTERS.forEachIndexed { index, (icon, starter) ->
      val accent = STARTER_ACCENTS[index % STARTER_ACCENTS.size]()
      ChunkyCard(Modifier.fillMaxWidth().enter(index + 3), onClick = { onPick(starter) }, onClickLabel = "Ask", contentPadding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          IconBadge(icon, accent, size = 40.dp)
          Text(starter, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
          Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = accent.text, modifier = Modifier.size(18.dp))
        }
      }
    }
  }
}

@Composable
private fun StatePanel(
  mood: MascotMood,
  title: String,
  body: String,
  busy: Boolean = false,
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
    Mascot(mood, Modifier.size(150.dp))
    Spacer(Modifier.height(16.dp))
    Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Text(
      body,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
    if (busy) {
      Spacer(Modifier.height(24.dp))
      TypingDots()
    }
    if (action != null) {
      Spacer(Modifier.height(24.dp))
      ChunkyButton(action, onAction, Modifier.fillMaxWidth().pulse())
    }
    if (secondaryAction != null) {
      Spacer(Modifier.height(12.dp))
      ChunkyButton(secondaryAction, onSecondaryAction, Modifier.fillMaxWidth(), style = ChunkyStyle.OUTLINE)
    }
  }
}

/** What the message box needs for photos. Given only when the model can look at them. */
private class PhotoInput(
  val draft: PhotoDraft,
  val file: (String) -> File,
  val cameraTarget: () -> Uri,
  val onPicked: (Uri) -> Unit,
  val onRemove: () -> Unit,
)

/** A photo from the chat, [width] wide and as tall as its shape needs. */
@Composable
private fun SentPhoto(file: File, width: Dp, modifier: Modifier = Modifier) {
  val bitmap by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { loadPhoto(file) } }
  val shown = bitmap
  if (shown == null) {
    // Loading, or gone (the app's data was moved without its photos).
    Box(modifier.width(width).aspectRatio(4f / 3f).background(Brand.colors.cardBorder))
  } else {
    Image(
      shown,
      contentDescription = "Photo you sent",
      contentScale = ContentScale.Crop,
      modifier = modifier.width(width).aspectRatio((shown.width.toFloat() / shown.height).coerceIn(0.6f, 1.8f)),
    )
  }
}

private fun loadPhoto(file: File): ImageBitmap? =
  if (!file.isFile) null else BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap()

@Composable
private fun PhotoDraftRow(photos: PhotoInput) {
  when (val draft = photos.draft) {
    PhotoDraft.None -> Unit
    PhotoDraft.Preparing ->
      Row(Modifier.padding(start = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.5.dp, color = Brand.colors.ember.fill)
        Text("Getting the photo ready…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    is PhotoDraft.Ready ->
      Row(Modifier.padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SentPhoto(photos.file(draft.name), width = 72.dp, modifier = Modifier.clip(RoundedCornerShape(12.dp)))
        Text(
          "The coach will say what it sees. Nothing is logged until you say so.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f),
        )
        IconButton(onClick = photos.onRemove) { Icon(Icons.Filled.Close, contentDescription = "Remove photo") }
      }
    is PhotoDraft.Failed ->
      Text(
        draft.message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(start = 12.dp, bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
      )
  }
}

@Composable
private fun PhotoButton(photos: PhotoInput) {
  val context = LocalContext.current
  var menu by remember { mutableStateOf(false) }
  // Kept across the trip to the camera app, which can outlive this screen.
  var shot by rememberSaveable { mutableStateOf<Uri?>(null) }
  val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> shot?.let { if (taken) photos.onPicked(it) } }
  val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(photos.onPicked) }
  Box {
    IconButton(onClick = { menu = true }, enabled = photos.draft != PhotoDraft.Preparing) {
      Icon(AppIcons.Camera, contentDescription = "Send a photo of your food")
    }
    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
      DropdownMenuItem(
        text = { Text("Take a photo") },
        onClick = {
          menu = false
          val target = photos.cameraTarget()
          shot = target
          try {
            camera.launch(target)
          } catch (missing: ActivityNotFoundException) {
            Toast.makeText(context, "No camera app was found. Choose a photo instead.", Toast.LENGTH_LONG).show()
          }
        },
      )
      DropdownMenuItem(
        text = { Text("Choose a photo") },
        onClick = {
          menu = false
          gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
      )
    }
  }
}

@Composable
private fun MessageInput(
  generating: Boolean,
  onSend: (String, Boolean) -> Unit,
  onStop: () -> Unit,
  voiceServiceAccepted: Boolean,
  onAcceptVoiceService: () -> Unit,
  webSearchAccepted: Boolean,
  onAcceptWebSearch: () -> Unit,
  photos: PhotoInput?,
) {
  var draft by rememberSaveable { mutableStateOf("") }
  val hasPhoto = photos?.draft is PhotoDraft.Ready
  // For the next message only. A photo goes without it: the coach describes what it sees.
  var web by rememberSaveable { mutableStateOf(false) }
  val searching = web && !hasPhoto
  var explainingWeb by rememberSaveable { mutableStateOf(false) }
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
    ChunkyDialog(
      title = "Voice typing uses your phone's speech service",
      confirmLabel = "Use voice typing",
      onConfirm = {
        explaining = false
        onAcceptVoiceService()
        startVoice()
      },
      onDismiss = { explaining = false },
      dismissLabel = "Not now",
      mascot = MascotMood.THINKING,
    ) {
      Text(
        "This phone cannot turn speech into text by itself, so voice typing goes through its speech service " +
          "(on most phones, Google's). That service may send what you say to its provider.\n\n" +
          "BodyFitness itself sends nothing of this. What you type stays on the phone, unless you tap the globe to search the web with it.",
        style = MaterialTheme.typography.bodyMedium,
      )
    }
  }

  if (explainingWeb) {
    ChunkyDialog(
      title = "Search the web for this message?",
      confirmLabel = "Turn on web search",
      onConfirm = {
        explainingWeb = false
        onAcceptWebSearch()
        web = true
      },
      onDismiss = { explainingWeb = false },
      dismissLabel = "Not now",
      accent = Brand.colors.sky,
      mascot = MascotMood.THINKING,
    ) {
      Text(
        "Your coach runs on this phone and cannot look things up by itself. With the globe on, the app sends the key words " +
          "of that one message to Wikipedia, and to Open Food Facts when you ask what is in a food. The coach then answers " +
          "from what they find, with links to check.\n\n" +
          "Nothing else is sent: not your profile, logs, notes, photos or earlier messages. The globe turns off after each message.",
        style = MaterialTheme.typography.bodyMedium,
      )
    }
  }

  Surface(color = MaterialTheme.colorScheme.background) {
    HorizontalDivider(color = Brand.colors.cardBorder, thickness = 2.dp)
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
      if (searching && !generating) {
        Text(
          "Web search is on for this message. Only its key words go to Wikipedia and Open Food Facts.",
          style = MaterialTheme.typography.bodySmall,
          color = Brand.colors.sky.text,
          modifier = Modifier.padding(start = 12.dp, bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
      }
      photos?.let { PhotoDraftRow(it) }
      Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (photos != null && !generating) PhotoButton(photos)
        OutlinedTextField(
          value = draft,
          onValueChange = {
            draft = it
            voice.dismissProblem()
          },
          modifier = Modifier.weight(1f),
          // One line: with the globe in the box there is less room, and a two-line hint makes it look full.
          placeholder = {
            Text(if (hasPhoto) "Add a question (optional)" else if (searching) "What to look up" else "Ask your coach", maxLines = 1, overflow = TextOverflow.Ellipsis)
          },
          trailingIcon =
            if (hasPhoto || generating) null
            else {
              {
                IconToggleButton(
                  checked = searching,
                  onCheckedChange = { on ->
                    // What a search sends is explained once, before the first one.
                    if (on && !webSearchAccepted) explainingWeb = true else web = on
                  },
                  colors = IconButtonDefaults.iconToggleButtonColors(checkedContainerColor = Brand.colors.sky.fill, checkedContentColor = Brand.colors.sky.onFill),
                  modifier = Modifier.semantics { contentDescription = "Search the web for this message" },
                ) {
                  Icon(AppIcons.Globe, contentDescription = null)
                }
              }
            },
          maxLines = 5,
          shape = RoundedCornerShape(24.dp),
          keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        if (voiceMode != VoiceMode.NONE && !generating) {
          if (voice.listening) {
            ChunkyIconButton(onClick = voice::finish, contentDescription = "Done speaking", accent = Brand.colors.mint, style = ChunkyStyle.FILLED, size = 52.dp, modifier = Modifier.pulse()) {
              Icon(Icons.Filled.Check, contentDescription = null)
            }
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
          ChunkyIconButton(onClick = onStop, contentDescription = "Stop", accent = Brand.colors.berry, style = ChunkyStyle.FILLED, size = 52.dp) { Icon(Icons.Filled.Close, contentDescription = null) }
        } else {
          ChunkyIconButton(
            onClick = {
              voice.cancel()
              onSend(draft, searching)
              draft = ""
              web = false
            },
            contentDescription = "Send",
            style = ChunkyStyle.FILLED,
            enabled = draft.isNotBlank() || hasPhoto,
            size = 52.dp,
          ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
          }
        }
      }
    }
  }
}

/** Dots that bounce one after another while the coach works out what to say. */
@Composable
private fun TypingDots() {
  val reduce = Brand.reduceMotion
  val transition = rememberInfiniteTransition(label = "typing")
  val phase by
    if (reduce) remember { mutableFloatStateOf(0f) }
    else transition.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "phase")
  val tint = MaterialTheme.colorScheme.onSurfaceVariant
  Row(
    Modifier.height(22.dp).semantics { contentDescription = "Your coach is thinking" },
    horizontalArrangement = Arrangement.spacedBy(5.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    repeat(3) { index ->
      Box(
        Modifier.size(8.dp)
          .graphicsLayer {
            // Each dot hops in its own third of the cycle.
            val local = ((phase - index / 3f + 1f) % 1f) * 3f
            translationY = if (local < 1f) -sin(local * PI.toFloat()) * 6.dp.toPx() else 0f
          }
          .background(tint, CircleShape)
      )
    }
  }
}

private val AVATAR = 36.dp

private val STARTERS =
  listOf(
    AppIcons.Kettlebell to "Give me a 20-minute bodyweight workout",
    AppIcons.Food to "What should I eat before a morning workout?",
    AppIcons.Flame to "How much protein do I need each day?",
  )

private val STARTER_ACCENTS: List<@Composable () -> Accent> = listOf({ Brand.colors.ember }, { Brand.colors.mint }, { Brand.colors.grape })
