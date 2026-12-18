package com.bodyfitness.app.coach

import com.bodyfitness.app.data.CoachRepository
import com.bodyfitness.app.data.TrainingBrief
import com.bodyfitness.app.data.TrainingBriefSource
import com.bodyfitness.app.data.UserSnapshotSource
import com.bodyfitness.app.data.WebFindings
import com.bodyfitness.app.data.WebLink
import com.bodyfitness.app.data.WebSearch
import com.bodyfitness.app.data.WebSearchException
import com.bodyfitness.app.di.WorkDispatcher
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.WebQuery
import com.bodyfitness.app.llm.ChatRole
import com.bodyfitness.app.llm.ChatTurn
import com.bodyfitness.app.llm.EngineState
import com.bodyfitness.app.llm.GenerationStats
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.llm.LlmEngine
import com.bodyfitness.app.llm.LlmEvent
import com.bodyfitness.app.llm.LlmException
import com.bodyfitness.app.llm.LlmSession
import com.bodyfitness.app.llm.SessionConfig
import com.bodyfitness.app.llm.ToolCallRequest
import com.bodyfitness.app.llm.ToolMode
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolResult
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class CoachMessage(
  val id: Long,
  val role: ChatRole,
  val text: String,
  /** What the coach did while writing this reply, in order. */
  val tools: List<ToolActivity> = emptyList(),
  /** True while the reply is still being written. */
  val streaming: Boolean = false,
  /** Set when the reply could not be completed. */
  val error: String? = null,
  /** A caution about a finished reply, such as a claim to have saved something that was not saved. */
  val notice: String? = null,
  val stats: GenerationStats? = null,
  /** File name of the photo the user sent with this message (see CoachPhotos). */
  val photo: String? = null,
)

data class ToolActivity(
  val name: String,
  val label: String,
  val status: Status,
  /** The record of what this saved, by which it can be undone. */
  val actionId: Long? = null,
  /** A line to show with it: what a change waiting for the user would do, or how an undo went. */
  val note: String? = null,
  /** For a change waiting for the user: the call to run if they agree. */
  val arguments: Map<String, String> = emptyMap(),
  /** For a web search: the pages the reply drew on. */
  val links: List<WebLink> = emptyList(),
) {
  enum class Status {
    RUNNING,
    DONE,
    FAILED,
    /** Saved, then taken back by the user. */
    UNDONE,
    /** A substantial change the user has to agree to before it happens. */
    NEEDS_CONFIRM,
    /** The user declined it. */
    CANCELLED,
  }
}

/**
 * Runs one coach conversation: sends the user's message to the model, runs the tools it asks for,
 * feeds the results back, and keeps the visible transcript up to date.
 *
 * The model's own context is disposable. The transcript here is the source of truth, and the
 * conversation is rebuilt from it whenever the model is reloaded, a reply is interrupted, or the
 * context window fills up. The transcript is saved as it grows, so it outlives the app too.
 */
@Singleton
class CoachOrchestrator
@Inject
constructor(
  private val engine: LlmEngine,
  private val registry: CoachToolRegistry,
  private val contextBuilder: ContextBuilder,
  private val user: UserSnapshotSource,
  private val training: TrainingBriefSource,
  private val journal: CoachRepository,
  private val web: WebSearch,
  @WorkDispatcher private val dispatcher: CoroutineDispatcher,
) {
  private val _transcript = MutableStateFlow<List<CoachMessage>>(emptyList())
  val transcript: StateFlow<List<CoachMessage>> = _transcript.asStateFlow()

  private val mutex = Mutex()

  // Guarded by [mutex].
  private var session: LlmSession? = null
  private var sessionStamp: ContextStamp? = null
  private var nextId = 1L
  private var restored = false
  /**
   * Whether [session] has had a photo. It is not used again: the photo's instructions would stay
   * in it, and the model was seen to keep listing what it saw instead of saving what the user
   * then confirmed. The next conversation is rebuilt from the transcript, where the photo is
   * just a mention and the coach's list of what it saw.
   */
  private var photoInSession = false

  /** What the user said and the app answered without the model, not yet shown to the model. */
  private val unseen = mutableListOf<Pair<String, String>>()

  /**
   * What the model was told when its conversation was opened. When any of it changes, the
   * conversation is rebuilt so the coach never works from an outdated profile, plan, note or
   * date. Weight and targets are left out on purpose: they shift a little with every weigh-in,
   * the coach can read them with a tool, and rebuilding costs the user a slow first reply.
   */
  private data class ContextStamp(val modelId: String, val profile: Profile?, val training: TrainingBrief?, val notes: List<String>, val date: LocalDate)

  /** Brings back the conversation saved by an earlier run of the app. Safe to call often. */
  suspend fun open() {
    withContext(dispatcher) { mutex.withLock { restore() } }
  }

  private suspend fun restore() {
    if (restored) return
    val saved = journal.messages()
    _transcript.value = saved
    nextId = (saved.maxOfOrNull { it.id } ?: 0L) + 1
    restored = true
  }

  /** A photo sent with a message: [name] as CoachPhotos keeps it, [jpeg] what the model looks at. */
  class Photo(val name: String, val jpeg: ByteArray)

  /**
   * Sends [userText], with [photo] if given, and suspends until the reply is complete.
   * Cancelling the caller stops the model; whatever was written so far stays in the transcript.
   *
   * A photo only ever gets a description back. The model names what it sees and asks; the user
   * says what to log, and the app looks the foods up as it does for typed ones. A model that
   * guessed grams from a picture and saved them would fill the diary with made-up numbers.
   *
   * With [searchWeb] the words of the message are looked up on the web first (see
   * [webLookUp]), and the model answers from what was found. Only the user turns that on, one
   * message at a time: nothing else the app does sends anything typed to the internet.
   */
  suspend fun send(userText: String, photo: Photo? = null, searchWeb: Boolean = false) {
    val text = userText.trim()
    if (text.isEmpty() && photo == null) return
    withContext(dispatcher) {
      mutex.withLock {
        restore()
        val userId = nextId++
        val replyId = nextId++
        val question = CoachMessage(userId, ChatRole.USER, text, photo = photo?.name)
        _transcript.update { it + question + CoachMessage(replyId, ChatRole.ASSISTANT, "", streaming = true) }
        journal.save(question)

        var failure: String? = null
        var notice: String? = null
        var stats: GenerationStats? = null
        var completed = false
        try {
          val ready = engine.state.value as? EngineState.Ready ?: throw LlmException("The coach's model is not loaded.")
          if (photo != null && !ready.supportsImages) throw LlmException(NO_PHOTOS)
          // Tools that save are given the user's own words to check the model's arguments against.
          val heard = Heard(text, recentTalk(userId) + text, recentTalk(userId, ChatRole.USER) + text)
          // A plain statement of something to save is saved by the app itself, and the app's
          // own account of it is the reply: exact, and there at once. A small model asked to
          // word it would retype the numbers and get some of them wrong.
          // With a photo the words are about the picture, and with a search they are a question
          // for the web: none of the app's own shortcuts apply.
          val searched = if (searchWeb && photo == null) webLookUp(text, replyId) else null
          val ownWays = photo == null && searched == null
          val attempt = if (ownWays) actDirectly(ready.toolProfile, text, heard, replyId) else null
          val done = attempt?.outcome?.takeIf { it.ok }
          val refused = attempt?.outcome?.takeIf { !it.ok }
          val small = ready.toolProfile == ToolProfile.LITE
          // A question about the user's own data is answered from the data: the app fetches
          // it rather than hoping the model decides to.
          // Something the app has no way of doing: it knows that for certain, and says so.
          val cannot = if (attempt == null && ownWays) registry.declines(ready.toolProfile, text) else null
          val known = if (attempt == null && cannot == null && ownWays) lookUp(ready.toolProfile, text, heard, replyId) else null
          // A small model garbles even numbers put in front of it ("6 h 45 min" came back as
          // "6 hours"), so with one the app's own wording of what it found is the answer.
          val own = known?.account?.takeIf { small }
          val refusal = refused?.account?.takeIf { small }
          if (searched?.failure != null) {
            // The user asked for the web, so an answer without it would pass off the model's
            // memory as a search.
            answerWithoutModel(text, searched.failure, replyId)
          } else if (done != null) {
            answerWithoutModel(text, done.account ?: "Saved.", replyId)
          } else if (refusal != null && attempt != null) {
            // Likewise when the app would not save something: told only that, a small model
            // has been seen to answer "Saved" all the same.
            // A save that was turned down is marked as such. A change that was only going to
            // be proposed has failed at nothing: the explanation is enough.
            // Neither has a save that only lacks a detail the refusal asks for.
            if (attempt.tool.risk == ToolRisk.WRITE_LOW && !attempt.outcome.turnedDown) {
              updateReply(replyId) { it.copy(tools = it.tools + ToolActivity(attempt.tool.spec.name, attempt.tool.label, ToolActivity.Status.FAILED)) }
            }
            answerWithoutModel(text, refusal, replyId)
          } else if (cannot != null) {
            answerWithoutModel(text, cannot, replyId)
          } else if (own != null) {
            answerWithoutModel(text, own, replyId)
          } else {
            if (photoInSession) discardSession()
            // History excludes the two messages just added: the user text is sent as the new turn.
            val active = sessionFor(ready, historyBefore(userId))
            val tried = refused?.let { "$TRIED ${it.payload["error"]}]\n\n" }.orEmpty()
            val said = if (photo != null) PHOTO_NOTE + text.ifEmpty { PHOTO_QUESTION } else text
            // No tools for a photo: there is nothing the user has confirmed yet.
            val found = searched?.note.orEmpty()
            // After a search the model was seen to look the same food up in the app's own list as
            // well, which failed and showed as such under an answer that was fine. Such a lookup
            // is extra, so it is dropped quietly if it fails.
            var turn =
              runTurn(active, catchUp() + tried + known?.note.orEmpty() + found + said, replyId, heard, if (photo != null) ToolMode.NONE else ToolMode.AUTO, photo?.jpeg, quietReads = searched != null)
            if (photo != null) photoInSession = true
            // Small models sometimes answer "I've logged that" without calling the tool. Left
            // alone, the user would believe it was saved. Make the model call a tool once; if
            // it still claims a save that did not happen, say so plainly.
            if (photo == null && turn.unfoundedSaveClaim(replyId) && registry.forProfile(ready.toolProfile).any { it.risk != ToolRisk.READ }) {
              updateReply(replyId) { it.copy(text = "") }
              turn = runTurn(active, SAVE_NUDGE, replyId, heard, ToolMode.REQUIRED)
            }
            // After a photo the coach is asked to offer to log it ("reply yes and I'll log it"),
            // so only a claim that it already did counts there.
            if (photo != null) {
              if (!turn.cancelled && PAST_SAVE_CLAIM.containsMatchIn(replyText(replyId))) notice = UNSAVED_NOTICE
            } else if (turn.unfoundedSaveClaim(replyId)) notice = UNSAVED_NOTICE
            else if (turn.unfoundedReminderClaim(replyId)) notice = NO_REMINDER_NOTICE
            stats = active.lastStats()
            trimContext(ready, active)
          }
          completed = true
        } catch (error: LlmException) {
          failure = error.message ?: "The coach could not answer."
        } finally {
          if (!completed) discardSession()
          _transcript.update { messages ->
            messages.map { if (it.id == replyId) it.copy(streaming = false, error = failure, notice = notice, stats = stats) else it }
          }
          // Also reached when the reply was stopped, and what was written by then is kept too.
          withContext(NonCancellable) { persist(replyId) }
        }
      }
    }
  }

  /** Forgets the conversation. Must not be called while a reply is being written. */
  suspend fun clear() {
    withContext(dispatcher) {
      mutex.withLock {
        restore()
        discardSession()
        _transcript.value = emptyList()
        journal.clearMessages()
      }
    }
  }

  /**
   * Takes back something the coach saved. What happened is shown with the action in the
   * transcript, whether or not it could be undone.
   */
  suspend fun undo(actionId: Long) {
    withContext(dispatcher) {
      mutex.withLock {
        restore()
        val action = journal.action(actionId) ?: return@withLock
        if (action.undone) return@withLock
        val result = registry.undo(action.tool, action.receipt)
        if (result.undone) journal.markUndone(actionId)
        val owner = _transcript.value.firstOrNull { message -> message.tools.any { it.actionId == actionId } }
        _transcript.update { messages ->
          messages.map { message ->
            if (message.id != owner?.id) message
            else
              message.copy(
                tools =
                  message.tools.map {
                    if (it.actionId != actionId) it
                    else it.copy(status = if (result.undone) ToolActivity.Status.UNDONE else it.status, note = result.message)
                  }
              )
          }
        }
        owner?.let { persist(it.id) }
        // Or the model would go on believing it is saved.
        if (result.undone) tellModelLater("(tapped Undo on: ${action.summary})", result.message)
      }
    }
  }

  /**
   * Carries out, or drops, a change that was waiting for the user's agreement: the one made
   * by [toolName] in message [messageId].
   */
  suspend fun decide(messageId: Long, toolName: String, accept: Boolean) {
    withContext(dispatcher) {
      mutex.withLock {
        restore()
        val tools = _transcript.value.firstOrNull { it.id == messageId }?.tools.orEmpty()
        val index = tools.indexOfFirst { it.name == toolName && it.status == ToolActivity.Status.NEEDS_CONFIRM }
        if (index < 0) return@withLock
        val pending = tools[index]
        fun settle(change: (ToolActivity) -> ToolActivity) {
          updateReply(messageId) { message -> message.copy(tools = message.tools.mapIndexed { at, activity -> if (at == index) change(activity) else activity }) }
        }
        // Where the app itself asked the question, its words are replaced by how it ended;
        // a model's own reply is left standing and the outcome goes under the card's line.
        val ownWords = _transcript.value.firstOrNull { it.id == messageId }?.text == PROPOSED
        if (!accept) {
          settle { it.copy(status = ToolActivity.Status.CANCELLED) }
          if (ownWords) updateReply(messageId) { it.copy(text = NOTHING_CHANGED) }
          tellModelLater("(tapped Cancel on: ${pending.note ?: pending.label})", NOTHING_CHANGED)
        } else {
          settle { it.copy(status = ToolActivity.Status.RUNNING) }
          val outcome = registry.execute(ToolCallRequest(toolName, pending.arguments))
          val actionId = recorded(toolName, pending.label, outcome)
          val said = outcome.account ?: outcome.payload["error"]?.toString() ?: "Done."
          settle { it.copy(status = if (outcome.ok) ToolActivity.Status.DONE else ToolActivity.Status.FAILED, actionId = actionId, note = said.takeUnless { ownWords }) }
          if (ownWords) updateReply(messageId) { it.copy(text = said) }
          tellModelLater("(tapped Confirm on: ${pending.note ?: pending.label})", if (outcome.ok) said else "It did not work: $said")
        }
        persist(messageId)
      }
    }
  }

  /**
   * Shows under the photo reply [replyId] the foods the user picked for it and the app saved,
   * as [outcome] tells them, with Undo; and tells the model, which only saw its own list.
   */
  suspend fun recordPicked(replyId: Long, outcome: ToolOutcome) {
    if (!outcome.ok) return
    withContext(dispatcher) {
      mutex.withLock {
        restore()
        val said = outcome.account ?: "Saved."
        val actionId = recorded(LOG_FOOD, PICKED_LABEL, outcome)
        updateReply(replyId) { it.copy(tools = it.tools + ToolActivity(PHOTO_PICK, PICKED_LABEL, ToolActivity.Status.DONE, actionId, note = said)) }
        persist(replyId)
        tellModelLater(PICKED_SAID, said)
      }
    }
  }

  private suspend fun persist(messageId: Long) {
    _transcript.value.firstOrNull { it.id == messageId }?.let { journal.save(it) }
  }

  /** Keeps something that happened without the model, for it to catch up on with the next message. */
  private fun tellModelLater(said: String, answered: String) {
    unseen += said to answered
    while (unseen.size > MAX_UNSEEN) unseen.removeAt(0)
  }

  /** Puts what a tool saved on record, so that it can be undone. Null if there is nothing to undo. */
  private suspend fun recorded(tool: String, label: String, outcome: ToolOutcome): Long? {
    val receipt = outcome.receipt?.takeIf { outcome.ok } ?: return null
    return journal.recordAction(tool, outcome.account ?: label, receipt)
  }

  /**
   * Runs [call] for the reply [replyId]: shown there while it runs and afterwards, and put on
   * record if it saved something.
   *
   * A call the tool turned down (see [ToolOutcome.turnedDown]) is dropped from the reply again.
   *
   * @param quietFailure drop it from the reply if it fails too, for calls the app made unasked
   */
  private suspend fun perform(call: ToolCallRequest, heard: Heard, replyId: Long, quietFailure: Boolean = false): ToolOutcome {
    val label = registry.find(call.name)?.label ?: call.name
    updateReply(replyId) { it.copy(tools = it.tools + ToolActivity(call.name, label, ToolActivity.Status.RUNNING)) }
    val outcome = registry.execute(call, heard)
    val actionId = recorded(call.name, label, outcome)
    updateReply(replyId) { message ->
      val index = message.tools.indexOfLast { it.name == call.name && it.status == ToolActivity.Status.RUNNING }
      when {
        index < 0 -> message
        !outcome.ok && (quietFailure || outcome.turnedDown) -> message.copy(tools = message.tools.filterIndexed { at, _ -> at != index })
        else -> {
          val status = if (outcome.ok) ToolActivity.Status.DONE else ToolActivity.Status.FAILED
          message.copy(tools = message.tools.toMutableList().also { it[index] = it[index].copy(status = status, actionId = actionId) })
        }
      }
    }
    return outcome
  }

  /**
   * Shows the user what a substantial change would do and leaves the decision to them (see
   * [decide]); nothing is changed here.
   *
   * @return what to tell the model: that it is waiting, or why it cannot be done.
   */
  private suspend fun propose(call: ToolCallRequest, heard: Heard, replyId: Long, quietFailure: Boolean = false): ToolOutcome {
    val label = registry.find(call.name)?.label ?: call.name
    val preview = registry.preview(call, heard)
    updateReply(replyId) { message ->
      // One open question per kind of change: a second call replaces the first.
      val others = message.tools.filterNot { it.name == call.name && it.status == ToolActivity.Status.NEEDS_CONFIRM }
      val shown =
        when {
          preview.ok -> ToolActivity(call.name, label, ToolActivity.Status.NEEDS_CONFIRM, note = preview.account, arguments = call.arguments.mapValues { plain(it.value) })
          quietFailure -> null
          else -> ToolActivity(call.name, label, ToolActivity.Status.FAILED)
        }
      message.copy(tools = others + listOfNotNull(shown))
    }
    return if (preview.ok) ToolOutcome(mapOf("waiting_for_user" to true, "note" to WAITING_NOTE)) else preview
  }

  /** How one exchange with the model ended. [turnedDown]: a save was, which the chat does not show. */
  private class Turn(val cancelled: Boolean, val saved: Boolean, val turnedDown: Boolean)

  /** True if the reply says something was saved although no tool saved anything. */
  private fun Turn.unfoundedSaveClaim(replyId: Long): Boolean {
    if (cancelled || saved) return false
    return SAVE_CLAIM.containsMatchIn(replyText(replyId))
  }

  /** True if the reply promises a reminder after the app turned it down. The chat shows no sign of that otherwise. */
  private fun Turn.unfoundedReminderClaim(replyId: Long): Boolean =
    !cancelled && !saved && turnedDown && REMINDER_CLAIM.containsMatchIn(replyText(replyId))

  private fun replyText(replyId: Long): String = _transcript.value.firstOrNull { it.id == replyId }?.text.orEmpty().replace('\u2019', '\'')

  /** What came of the app acting on a message by itself. */
  private class Attempt(val tool: CoachTool, val outcome: ToolOutcome)

  /**
   * Runs the one tool that claims [text] outright, if there is exactly one. A tool that
   * would replace something substantial is not run but shown for the user to confirm.
   *
   * @return how that went, or null if no tool claimed the message. If the tool refused,
   *   nothing was changed.
   */
  private suspend fun actDirectly(profile: ToolProfile, text: String, heard: Heard, replyId: Long): Attempt? {
    val claims = registry.selfActing(profile).filter { it.risk != ToolRisk.READ }.mapNotNull { tool -> tool.direct(text)?.let { tool to it } }
    val (tool, arguments) = claims.singleOrNull() ?: return null
    val call = ToolCallRequest(tool.spec.name, arguments)
    // A refusal is not shown here: whoever answers next decides how to put it.
    if (tool.risk == ToolRisk.WRITE_HIGH) {
      // Something substantial is only ever put to the user, however plainly it was asked for.
      val shown = propose(call, heard, replyId, quietFailure = true)
      return Attempt(tool, if (shown.ok) ToolOutcome(shown.payload, account = PROPOSED) else shown)
    }
    return Attempt(tool, perform(call, heard, replyId, quietFailure = true))
  }

  /** Gives [reply] as the answer to [said], and keeps the exchange for the model to catch up on. */
  private fun answerWithoutModel(said: String, reply: String, replyId: Long) {
    updateReply(replyId) { it.copy(text = reply) }
    tellModelLater(said, reply)
  }

  /**
   * What the app looked up for a question.
   *
   * @property note the findings, to put in front of the user's message for the model; empty
   *   if nothing was looked up or the lookup failed, and the model is on its own as before
   * @property account the findings in the app's own words, if every tool asked gave them
   */
  private class Lookup(val note: String, val account: String?)

  /** Looks up what [text] asks about, with every reading tool that says it has the answer. */
  private suspend fun lookUp(profile: ToolProfile, text: String, heard: Heard, replyId: Long): Lookup {
    val found = StringBuilder()
    val accounts = mutableListOf<String?>()
    for (tool in registry.forProfile(profile).filter { it.risk == ToolRisk.READ }) {
      val arguments = tool.answers(text) ?: continue
      val outcome = perform(ToolCallRequest(tool.spec.name, arguments), heard, replyId, quietFailure = true)
      if (outcome.ok) {
        found.appendLine(facts(outcome.payload))
        accounts += outcome.account?.takeIf { it.isNotBlank() }
      }
    }
    if (found.isEmpty()) return Lookup("", null)
    return Lookup("$LOOKED_UP\n$found]\n\n", accounts.takeIf { null !in it }?.joinToString("\n"))
  }

  /**
   * What a web search brought for a message.
   *
   * @property note the findings, to put in front of the user's message for the model
   * @property failure set instead when there was nothing to search or no way to: the reply
   */
  private class WebLookup(val note: String, val failure: String? = null)

  /**
   * Searches the web for the words of [text], shown in reply [replyId] with the words that were
   * sent and, once found, links to the pages. Only those words leave the phone: never the
   * profile, the logs, the notes or the earlier conversation.
   */
  private suspend fun webLookUp(text: String, replyId: Long): WebLookup {
    val words = WebQuery.words(text)
    if (words.isEmpty()) return WebLookup("", NOTHING_TO_SEARCH)
    val quoted = "\"${words.joinToString(" ")}\""
    updateReply(replyId) { it.copy(tools = it.tools + ToolActivity(WEB_SEARCH, "Searching the web for $quoted", ToolActivity.Status.RUNNING)) }
    fun settle(activity: ToolActivity) = updateReply(replyId) { message -> message.copy(tools = message.tools.map { if (it.name == WEB_SEARCH) activity else it }) }
    val findings =
      try {
        web.search(words)
      } catch (failed: WebSearchException) {
        // Why goes in the reply only: under the line as well, it was said twice.
        settle(ToolActivity(WEB_SEARCH, WEB_SEARCH_LABEL, ToolActivity.Status.FAILED))
        return WebLookup("", "I could not search the web just now, so I have not answered from it. ${failed.message}")
      }
    val missed = findings.unreachable.takeIf { it.isNotEmpty() }?.let { "${it.joinToString(" and ")} could not be reached." }
    val note = if (findings.results.isEmpty()) listOfNotNull("Nothing found on ${web.sources}.", missed).joinToString(" ") else missed
    settle(ToolActivity(WEB_SEARCH, "Searched the web for $quoted", ToolActivity.Status.DONE, note = note, links = findings.results.map { it.link }))
    return WebLookup(webNote(quoted, findings))
  }

  /** The findings as the model is to read them: numbered lines, each saying where it is from. */
  private fun webNote(quoted: String, findings: WebFindings): String {
    if (findings.results.isEmpty()) return "[The app searched ${web.sources} for $quoted and found nothing. $WEB_NOTHING]\n\n"
    val lines = findings.results.mapIndexed { index, result -> "${index + 1}. ${result.source}, ${result.title}: ${result.text}" }
    return "[The app searched ${web.sources} for $quoted. $WEB_RULES\n${lines.joinToString("\n")}\n]\n\n"
  }

  /** A tool result as lines of plain words, which a small model reads more surely than JSON. */
  private fun facts(payload: Map<String, Any?>): String = payload.entries.joinToString("\n") { (key, value) -> "${key.replace('_', ' ')}: ${plain(value)}" }

  private fun plain(value: Any?): String =
    when (value) {
      is Map<*, *> -> value.entries.joinToString(", ") { (key, inner) -> "${key.toString().replace('_', ' ')} ${plain(inner)}" }
      is List<*> -> value.joinToString("; ") { plain(it) }
      else -> value.toString()
    }

  /**
   * What the model missed: exchanges the app handled by itself since the model was last asked.
   * They go in front of the next message, which is far cheaper than rebuilding the conversation.
   */
  private fun catchUp(): String {
    if (unseen.isEmpty()) return ""
    val missed = unseen.joinToString("\n") { (said, answered) -> "User: $said\nApp: $answered" }
    unseen.clear()
    return "[Since your last reply the app handled this by itself:\n$missed]\n\n"
  }

  private suspend fun runTurn(
    session: LlmSession,
    userText: String,
    replyId: Long,
    heard: Heard,
    mode: ToolMode = ToolMode.AUTO,
    image: ByteArray? = null,
    quietReads: Boolean = false,
  ): Turn {
    var events = session.send(userText, mode, image)
    var toolSteps = 0
    var saved = false
    var turnedDown = false
    while (true) {
      val calls = mutableListOf<ToolCallRequest>()
      var cancelled = false
      events.collect { event ->
        when (event) {
          // Models often open with blank lines (the remains of an empty reasoning block).
          is LlmEvent.Text -> updateReply(replyId) { it.copy(text = (it.text + event.delta).trimStart()) }
          is LlmEvent.ToolCalls -> calls += event.calls
          is LlmEvent.Done -> cancelled = event.cancelled
        }
      }
      if (cancelled || calls.isEmpty()) return Turn(cancelled, saved, turnedDown)
      if (toolSteps == MAX_TOOL_STEPS) {
        // A model stuck calling tools in a loop: stop feeding it rather than spin forever.
        throw LlmException("The coach got stuck working on that. Try asking in a simpler way.")
      }
      toolSteps++

      val results =
        calls.map { call ->
          val risk = registry.find(call.name)?.risk
          // A substantial change is put to the user instead of being made. That counts as
          // having acted: the reply may speak of the change, and the card says where it stands.
          val outcome = if (risk == ToolRisk.WRITE_HIGH) propose(call, heard, replyId) else perform(call, heard, replyId, quietFailure = quietReads && risk == ToolRisk.READ)
          if (outcome.ok && risk != ToolRisk.READ) saved = true
          if (outcome.turnedDown) turnedDown = true
          ToolResult(call.name, outcome.payload)
        }
      events = session.sendToolResults(results)
    }
  }

  private suspend fun sessionFor(ready: EngineState.Ready, history: List<ChatTurn>): LlmSession {
    val snapshot = user.current()
    val brief = training.brief()
    val notes = journal.notes().map { it.text }
    val stamp = ContextStamp(ready.modelId, snapshot?.profile, brief, notes, contextBuilder.today())
    session?.let { existing -> if (existing.isOpen && sessionStamp == stamp) return existing }
    discardSession()
    val tools = registry.forProfile(ready.toolProfile)
    val opened =
      engine.openSession(
        SessionConfig(
          systemPrompt = contextBuilder.systemPrompt(toolsEnabled = tools.isNotEmpty(), user = snapshot, training = brief, notes = notes),
          tools = tools.map { it.spec },
          history = history.takeLast(REPLAYED_TURNS),
          sampler = ready.model.catalog?.sampler?.toSettings(),
          maxOutputTokens = MAX_REPLY_TOKENS,
        )
      )
    session = opened
    sessionStamp = stamp
    return opened
  }

  /** The last few messages before [beforeId], from both sides or from [role] alone, as plain text. */
  private fun recentTalk(beforeId: Long, role: ChatRole? = null): String =
    _transcript.value
      .filter { it.id < beforeId && it.error == null && (role == null || it.role == role) }
      .takeLast(RECENT_MESSAGES)
      .joinToString("") { it.text.takeLast(RECENT_CHARS) + "\n" }

  /**
   * Exchanges before message [beforeId], as the model should remember them. Only whole
   * question-and-answer pairs are kept: chat templates reject two turns in a row from one side,
   * which is what a failed or empty reply would otherwise leave behind.
   */
  private fun historyBefore(beforeId: Long): List<ChatTurn> {
    val earlier = _transcript.value.filter { it.id < beforeId }
    val turns = mutableListOf<ChatTurn>()
    var index = 0
    while (index + 1 < earlier.size) {
      val question = earlier[index]
      val answer = earlier[index + 1]
      if (question.role == ChatRole.USER && answer.role == ChatRole.ASSISTANT) {
        if (answer.error == null && answer.text.isNotBlank()) {
          // The picture is not replayed, only that there was one: the reply says what was in it.
          turns += ChatTurn(ChatRole.USER, if (question.photo != null) "$PHOTO_SENT ${question.text}".trim() else question.text)
          // What the user then picked from the list is part of what happened.
          val picked = answer.tools.filter { it.name == PHOTO_PICK && it.status == ToolActivity.Status.DONE }.mapNotNull { it.note }
          turns += ChatTurn(ChatRole.ASSISTANT, (listOf(answer.text) + picked.map { "[Then the user picked what they ate from the list. $it]" }).joinToString("\n\n"))
        }
        index += 2
      } else {
        index++
      }
    }
    return turns
  }

  /**
   * Once the context window is mostly used, drop the model's conversation. The next message
   * rebuilds it from the most recent turns, which keeps replies fast and avoids a hard overflow.
   */
  private fun trimContext(ready: EngineState.Ready, session: LlmSession) {
    val limit = ready.maxTokens ?: return
    val used = session.tokenCount() ?: return
    if (used > limit * CONTEXT_FILL_LIMIT) discardSession()
  }

  private fun discardSession() {
    session?.close()
    session = null
    sessionStamp = null
    photoInSession = false
    // The next conversation is rebuilt from the transcript, which has these exchanges in it.
    unseen.clear()
  }

  private fun updateReply(replyId: Long, change: (CoachMessage) -> CoachMessage) {
    _transcript.update { messages -> messages.map { if (it.id == replyId) change(it) else it } }
  }

  companion object {
    /** Tool rounds allowed within one reply. */
    const val MAX_TOOL_STEPS = 4
    /** Turns replayed into a rebuilt conversation (three exchanges). */
    const val REPLAYED_TURNS = 6
    const val MAX_REPLY_TOKENS = 768

    /** Marks a web search among a reply's tool activity. */
    const val WEB_SEARCH = "web_search"
    private const val WEB_SEARCH_LABEL = "Web search"
    /** What the model is told to do with search results. Small models repeat numbers they are given, and invent them when they are not. */
    private const val WEB_RULES =
      "Answer the user from these results and use no other numbers. Say which source you used, such as \"Wikipedia says\". " +
        "Use only the results that are about the question. If none answers it, say the search did not find it."
    private const val WEB_NOTHING =
      "Say that first, in one sentence. Then answer briefly from what you know, and say that this part is not from the search."
    /** The reply when the globe was on but the message names nothing to look up. */
    const val NOTHING_TO_SEARCH = "Tell me what to look up, such as \"calories in Haldiram's aloo bhujia\", and send it with the globe on."
    /** Opens the note that carries what the app looked up; the facts follow, then a closing bracket. */
    private const val LOOKED_UP = "[The app looked this up to answer the user. Answer from these facts and use no other numbers:"
    /** Opens the note that tells the model the app already tried to save the message, and why it did not. */
    private const val TRIED = "[The app tried to save this by itself and did not, so nothing is saved yet:"
    /**
     * Goes in front of a message sent with a photo. The model describes; it does not count
     * calories or save, because amounts read off a picture are guesses (see [send]).
     */
    const val PHOTO_NOTE =
      "[The user sent a photo of their food. List each food and drink you can see, one per line, starting with a dash and a rough amount. " +
        "Use the dish's Indian name only when you can tell what it is; otherwise describe it in a few words and add (not sure). " +
        "If their message asks something, answer it in a sentence or two after the list. Ask nothing else: the app shows them your list to tick what they ate. " +
        "No calories or advice. Nothing is saved yet: if they correct the list in words instead, save it with the food tool.]\n\n"
    /** Marks what the user saved by picking foods for a photo, among a reply's tool activity. */
    const val PHOTO_PICK = "photo_pick"
    private const val PICKED_LABEL = "Saved from your photo"
    private const val PICKED_SAID = "(Picked from the list what was in the photo.)"
    /** The tool that undoes a food save. */
    private const val LOG_FOOD = "log_food"
    /** Sent for a photo that came without words. */
    const val PHOTO_QUESTION = "What is on my plate?"
    /** Stands in for a photo when an earlier exchange is replayed. */
    const val PHOTO_SENT = "(I sent you a photo.)"
    /** The error when a photo reaches a model that cannot look at one. */
    const val NO_PHOTOS = "This model cannot look at photos. Choose Gemma 4 in the coach's model settings to send one."
    /** The reply when the app itself put a change in front of the user. */
    const val PROPOSED = "Here is what that would change. Confirm to go ahead, or cancel to leave everything as it is."
    private const val NOTHING_CHANGED = "Nothing was changed."
    private const val WAITING_NOTE =
      "Nothing has changed yet. The user now sees what this would do, with Confirm and Cancel buttons. " +
        "Tell them briefly what you propose and that they can tap Confirm. Do not say it is done."
    private const val MAX_UNSEEN = 5
    private const val RECENT_MESSAGES = 6
    private const val RECENT_CHARS = 600

    /** Shown under a reply that says something was saved when nothing was. */
    const val UNSAVED_NOTICE = "Nothing was saved. Say it again with the numbers, or enter it on its own screen."

    /** Shown under a reply that promises a reminder the app did not set. */
    const val NO_REMINDER_NOTICE = "No reminder was set. You can set one under Settings → Reminders."

    /** Wording that promises a reminder: "I've set a reminder", "your reminder is set", "I'll remind you". An offer ("I can set") is not one. */
    private val REMINDER_CLAIM =
      Regex(
        "\\b(?:i've|i have|i)\\s+(?:just\\s+|now\\s+)?set\\b[^.!?]*\\breminder\\b" +
          "|\\breminder\\b[^.!?]*\\b(?:is|has been|was)\\s+(?:now\\s+)?set\\b" +
          "|\\b(?:i'll|i will)\\s+(?:be sure to\\s+)?remind you\\b",
        RegexOption.IGNORE_CASE,
      )

    /** Sent on the user's behalf, unseen, when the model claimed a save without calling a tool. */
    const val SAVE_NUDGE = "Nothing has been saved yet, because you did not call a tool. Call the tool that saves what I just told you, using the details from my message."

    /**
     * Wording that claims a save, in the first person or as an accomplished fact: "I've logged
     * it", "let's log this", "your weight has been saved", "Saved 3 sets". Talk about the user's
     * own past logs ("you logged three workouts") deliberately does not match.
     */
    private val SAVE_CLAIM =
      Regex(
        "\\b(i|i've|i have|i'll|i will|let me|let's|let us)\\s+(\\w+\\s+){0,2}(log|logged|save|saved|record|recorded)\\b" +
          "|\\b(has|have|is|are|was|were)\\s+(now\\s+)?(been\\s+)?(logged|saved|recorded)\\b" +
          "|\\b(logged|saved|recorded)\\s+(it|this|that|your|the)\\b" +
          // As a sentence of its own, the way the app itself reports a save: "Saved 3 sets of squats."
          "|(?:^|[.!?:\\n]\\s*)(?:logged|saved|recorded)\\b",
        RegexOption.IGNORE_CASE,
      )
    /** A save claimed as done: "I've logged it", "your lunch has been saved". */
    private val PAST_SAVE_CLAIM =
      Regex(
        "\\b(?:i've|i have)\\s+(?:\\w+\\s+){0,2}(?:logged|saved|recorded)\\b" +
          "|\\b(?:has|have|is|are|was|were)\\s+(?:now\\s+)?(?:been\\s+)?(?:logged|saved|recorded)\\b",
        RegexOption.IGNORE_CASE,
      )
    private const val CONTEXT_FILL_LIMIT = 0.7
  }
}
