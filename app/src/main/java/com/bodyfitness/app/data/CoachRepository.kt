package com.bodyfitness.app.data

import android.util.Log
import com.bodyfitness.app.coach.CoachMessage
import com.bodyfitness.app.coach.ToolActivity
import com.bodyfitness.app.data.db.ActionLogDao
import com.bodyfitness.app.data.db.ActionLogEntity
import com.bodyfitness.app.data.db.ChatDao
import com.bodyfitness.app.data.db.ChatMessageEntity
import com.bodyfitness.app.data.db.CoachNoteDao
import com.bodyfitness.app.data.db.CoachNoteEntity
import java.time.Clock
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Something the coach saved or changed, as recorded so that it can be taken back. */
data class RecordedAction(val id: Long, val tool: String, val summary: String, val receipt: String, val undone: Boolean)

/** Something the user asked the coach to keep in mind. */
data class CoachNote(val id: Long, val text: String)

/** Where a note could not be added. */
class NotesFullException : IllegalStateException("The coach's notes are full")

/**
 * What the coach keeps between app runs: the conversation, a record of what it saved so that
 * each save can be undone, and the notes the user asked it to keep.
 */
@Singleton
class CoachRepository
@Inject
constructor(
  private val chat: ChatDao,
  private val actions: ActionLogDao,
  private val memory: CoachNoteDao,
  private val clock: Clock,
) {

  /** The saved conversation, oldest first. Replies that were being written when the app stopped are complete as far as they got. */
  suspend fun messages(): List<CoachMessage> =
    chat.all().map { row ->
      CoachMessage(id = row.id, role = row.role, text = row.text, tools = decode(row.tools), error = row.error, notice = row.notice, photo = row.photo)
    }

  /** Saves [message], or replaces the saved copy with the same id. */
  suspend fun save(message: CoachMessage) {
    chat.put(
      ChatMessageEntity(
        id = message.id,
        role = message.role,
        text = message.text,
        tools = JSON.encodeToString(message.tools.map { it.stored() }),
        error = message.error,
        notice = message.notice,
        createdAt = clock.instant(),
        photo = message.photo,
      )
    )
    chat.trim(MAX_MESSAGES)
  }

  suspend fun clearMessages() = chat.clear()

  /** Records something the coach did. @return the id to undo it by. */
  suspend fun recordAction(tool: String, summary: String, receipt: String): Long {
    val now = clock.instant()
    actions.deleteBefore(now.minus(KEEP_ACTIONS))
    return actions.insert(ActionLogEntity(tool = tool, summary = summary, receipt = receipt, at = now, undoneAt = null))
  }

  suspend fun action(id: Long): RecordedAction? = actions.get(id)?.let { RecordedAction(it.id, it.tool, it.summary, it.receipt, it.undoneAt != null) }

  /** @return false if it had already been undone. */
  suspend fun markUndone(id: Long): Boolean = actions.markUndone(id, clock.instant()) > 0

  val notesFlow: Flow<List<CoachNote>> = memory.observeAll().map { rows -> rows.map { CoachNote(it.id, it.text) } }

  suspend fun notes(): List<CoachNote> = memory.all().map { CoachNote(it.id, it.text) }

  /**
   * Keeps [text] for the coach. A note that is already there, give or take case and
   * punctuation, is not added twice.
   *
   * @throws NotesFullException when there is no room for another note.
   */
  suspend fun addNote(text: String): CoachNote {
    val note = text.trim().take(MAX_NOTE_LENGTH)
    val existing = memory.all()
    existing.firstOrNull { plain(it.text) == plain(note) }?.let { return CoachNote(it.id, it.text) }
    if (existing.size >= MAX_NOTES) throw NotesFullException()
    return CoachNote(memory.insert(CoachNoteEntity(text = note, createdAt = clock.instant())), note)
  }

  suspend fun deleteNote(id: Long): Boolean = memory.delete(id) > 0

  private fun plain(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

  private fun decode(tools: String): List<ToolActivity> =
    try {
      JSON.decodeFromString<List<StoredTool>>(tools).map { it.activity() }
    } catch (error: SerializationException) {
      // Written by a version that stored it differently: the message matters more than its trimmings.
      Log.w(TAG, "Unreadable tool record in a saved message", error)
      emptyList()
    } catch (error: IllegalArgumentException) {
      Log.w(TAG, "Unreadable tool record in a saved message", error)
      emptyList()
    }

  @Serializable
  private data class StoredTool(
    val name: String,
    val label: String,
    val status: String,
    val action: Long? = null,
    val note: String? = null,
    val arguments: Map<String, String> = emptyMap(),
    val links: List<StoredLink> = emptyList(),
  ) {
    fun activity(): ToolActivity {
      val saved = ToolActivity.Status.entries.firstOrNull { it.name == status } ?: ToolActivity.Status.DONE
      // Whatever was running when the app stopped did not finish.
      return ToolActivity(name, label, if (saved == ToolActivity.Status.RUNNING) ToolActivity.Status.FAILED else saved, action, note, arguments, links.map { WebLink(it.title, it.url) })
    }
  }

  @Serializable private data class StoredLink(val title: String, val url: String)

  private fun ToolActivity.stored() = StoredTool(name, label, status.name, actionId, note, arguments, links.map { StoredLink(it.title, it.url) })

  companion object {
    private const val TAG = "CoachRepository"
    private val JSON = Json { ignoreUnknownKeys = true }

    /** A long conversation is cut at the old end; the model only ever sees the last few turns anyway. */
    const val MAX_MESSAGES = 200
    const val MAX_NOTES = 30
    const val MAX_NOTE_LENGTH = 200
    private val KEEP_ACTIONS: Duration = Duration.ofDays(30)
  }
}
