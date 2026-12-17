package com.bodyfitness.app.coach

import android.util.Log
import com.bodyfitness.app.BuildConfig
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolCallRequest
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/** How much a tool can change, which decides whether the user must confirm it first. */
enum class ToolRisk {
  /** Only reads data. */
  READ,
  /** Adds a small, undoable entry (a logged set, a meal, a weigh-in). */
  WRITE_LOW,
  /** Replaces or removes something substantial (the training plan, a goal). */
  WRITE_HIGH,
}

/** One ability of the coach: something the model can ask the app to do. */
interface CoachTool {
  val spec: ToolSpec
  val risk: ToolRisk

  /** The smallest profile this tool is offered in. LITE tools are also part of FULL. */
  val profile: ToolProfile

  /** Shown in the chat while the tool runs, e.g. "Checking the time". */
  val label: String

  suspend fun execute(args: ToolArgs): ToolOutcome

  /**
   * The arguments to run this tool with if [said] is, beyond doubt, the user asking for
   * exactly this in plain words ("I had 2 idli and a coffee"). The app then does it itself
   * and the model only words the reply. Null, the default, leaves the decision to the model.
   *
   * Small models miss or garble even the plainest request often enough that saving what the
   * user said must not depend on them. Claim only what cannot be read any other way: when in
   * doubt return null, and the model still gets its chance.
   */
  suspend fun direct(said: String): Map<String, Any?>? = null

  /**
   * True if the app may act on [direct] even for a model too small to be offered this tool.
   * For requests that are plain enough to need no model at all.
   */
  val directForAnyModel: Boolean
    get() = false

  /**
   * What to tell the user if [said] plainly asks for something that sounds like this tool's
   * work but that the app cannot do, such as a reminder to drink water. The app then says so
   * itself: left to a model, the likeliest outcomes are the nearest thing the tool can do, or
   * a promise nothing will keep. Null, the default, if it is not such a request.
   */
  fun declines(said: String): String? = null

  /**
   * The arguments to run this tool with if [said] is a question that its result answers, such
   * as "how am I doing?" for the summary; null if it is not. The app then runs the tool before
   * the model sees the message and puts the result in front of it.
   *
   * Asked about the user's own data, a small model will often answer from thin air instead of
   * looking it up, and sound just as sure. This takes the looking out of its hands. The
   * arguments should narrow the result to what was asked: handed everything, a small model
   * recites whatever comes first. Only for tools that read.
   */
  fun answers(said: String): Map<String, Any?>? = null

  /**
   * Takes back what a call saved, given the [ToolOutcome.receipt] it returned. Tools that
   * save should hand out receipts and implement this: the coach acts on a model's reading of
   * what the user said, and one tap must be enough to put a misreading right.
   */
  suspend fun undo(receipt: String): UndoResult = UndoResult(false, "That cannot be undone from here.")

  /**
   * For [ToolRisk.WRITE_HIGH] tools: checks [args] and says in [ToolOutcome.account] what
   * [execute] would do with them, without doing it. The user is shown that and decides.
   */
  suspend fun preview(args: ToolArgs): ToolOutcome = ToolOutcome.error("${spec.name} cannot be previewed.")
}

/** How an undo went. [message] is for the user either way. */
data class UndoResult(val undone: Boolean, val message: String)

/**
 * What a tool hands back to the model. [payload] may contain only maps, lists, strings, numbers,
 * booleans and nulls. Keep it small: every character costs context on a phone-sized model.
 */
data class ToolOutcome(
  val payload: Map<String, Any?>,
  val ok: Boolean = true,
  /**
   * The same result in plain sentences, for when the app ran the tool itself and the model
   * only has to tell the user (see [CoachTool.direct]). Small models repeat what they are
   * given, so this should already read like something to say.
   */
  val account: String? = null,
  /** What [CoachTool.undo] needs to take this back. Null if nothing was saved, or it cannot be undone. */
  val receipt: String? = null,
  /**
   * For a result that is not [ok]: true if nothing went wrong, and the tool turned the call
   * down because the user had not asked for it or a detail is still to be asked for. The chat
   * does not show that as a failure; the reply is explanation enough.
   */
  val turnedDown: Boolean = false,
) {
  companion object {
    /**
     * A failure the model can read and react to (rephrase, ask the user, try another tool).
     *
     * @param account the same refusal as it would be said to the user, for when the app tried
     *   this by itself and no model is to be trusted with rewording it.
     */
    fun error(message: String, account: String? = null, turnedDown: Boolean = false) =
      ToolOutcome(mapOf("error" to message), ok = false, account = account, turnedDown = turnedDown)
  }
}

@Singleton
class CoachToolRegistry @Inject constructor(tools: Set<@JvmSuppressWildcards CoachTool>) {

  private val byName: Map<String, CoachTool> = tools.associateBy { it.spec.name }

  init {
    require(byName.size == tools.size) { "Two coach tools share a name" }
  }

  /** The tools a model with [profile] is trusted with, in a stable order. */
  fun forProfile(profile: ToolProfile): List<CoachTool> =
    byName.values.filter { profile != ToolProfile.NONE && it.profile <= profile }.sortedBy { it.spec.name }

  /**
   * The tools the app may run by itself on a plain request (see [CoachTool.direct]) for a
   * model with [profile]: the ones that model is offered, and those marked as needing none.
   */
  fun selfActing(profile: ToolProfile): List<CoachTool> =
    byName.values.filter { profile != ToolProfile.NONE && (it.profile <= profile || it.directForAnyModel) }.sortedBy { it.spec.name }

  /** What to say to a request the app cannot carry out (see [CoachTool.declines]), or null if [said] is not one. */
  fun declines(profile: ToolProfile, said: String): String? = selfActing(profile).firstNotNullOfOrNull { it.declines(said) }

  fun find(name: String): CoachTool? = byName[name]

  /** Runs a tool call from the model. Never throws: failures come back as an error payload. */
  suspend fun execute(call: ToolCallRequest, heard: Heard? = null): ToolOutcome {
    val tool =
      byName[call.name]
        ?: return ToolOutcome.error("There is no tool named ${call.name}. Available: ${byName.keys.sorted().joinToString()}")
    return try {
      tool.execute(ToolArgs(call.arguments, heard)).also { outcome ->
        // Arguments can hold personal details, so they are only ever logged in debug builds.
        if (BuildConfig.DEBUG) Log.d(TAG, "${call.name}(${call.arguments}) -> ${if (outcome.ok) "ok" else outcome.payload["error"]}")
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: Exception) {
      Log.e(TAG, "Tool ${call.name} failed", error)
      ToolOutcome.error("${call.name} failed: ${error.message ?: "unexpected error"}")
    }
  }

  /** What a [ToolRisk.WRITE_HIGH] call would do. Never throws. */
  suspend fun preview(call: ToolCallRequest, heard: Heard? = null): ToolOutcome {
    val tool = byName[call.name] ?: return ToolOutcome.error("There is no tool named ${call.name}.")
    return try {
      tool.preview(ToolArgs(call.arguments, heard))
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: Exception) {
      Log.e(TAG, "Preview of ${call.name} failed", error)
      ToolOutcome.error("${call.name} failed: ${error.message ?: "unexpected error"}")
    }
  }

  /** Takes back what [tool] saved under [receipt]. Never throws. */
  suspend fun undo(tool: String, receipt: String): UndoResult {
    val owner = byName[tool] ?: return UndoResult(false, "That can no longer be undone.")
    return try {
      owner.undo(receipt)
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: Exception) {
      Log.e(TAG, "Undo of $tool failed", error)
      UndoResult(false, "That could not be undone. You can change it on its own screen.")
    }
  }

  private companion object {
    const val TAG = "CoachTools"
  }
}
