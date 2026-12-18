package com.bodyfitness.app.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import com.bodyfitness.app.llm.ChatRole
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** One message of the conversation with the coach, kept so it is still there after a restart. */
@Entity(tableName = "chat_message")
data class ChatMessageEntity(
  /** Given by the app, in the order the messages were written. */
  @PrimaryKey val id: Long,
  val role: ChatRole,
  val text: String,
  /** What the coach did while writing this reply, as JSON. */
  val tools: String,
  val error: String?,
  val notice: String?,
  val createdAt: Instant,
  /** File name of the photo the user sent with this message, in the coach's photo folder. */
  @ColumnInfo(defaultValue = "NULL") val photo: String? = null,
)

@Dao
interface ChatDao {
  @Query("SELECT * FROM chat_message ORDER BY id") suspend fun all(): List<ChatMessageEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(message: ChatMessageEntity)

  @Query("DELETE FROM chat_message") suspend fun clear()

  /** Drops all but the newest [keep] messages. */
  @Query("DELETE FROM chat_message WHERE id NOT IN (SELECT id FROM chat_message ORDER BY id DESC LIMIT :keep)") suspend fun trim(keep: Int)
}

/** Something the coach saved or changed, with what is needed to take it back. */
@Entity(tableName = "action_log")
data class ActionLogEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  /** Name of the coach tool that did it. */
  val tool: String,
  /** What was done, in words. */
  val summary: String,
  /** What the tool needs in order to undo it, in the tool's own format. */
  val receipt: String,
  val at: Instant,
  val undoneAt: Instant?,
)

@Dao
interface ActionLogDao {
  @Insert suspend fun insert(action: ActionLogEntity): Long

  @Query("SELECT * FROM action_log WHERE id = :id") suspend fun get(id: Long): ActionLogEntity?

  /** @return 1 if it was marked now, 0 if it was already undone or does not exist. */
  @Query("UPDATE action_log SET undoneAt = :at WHERE id = :id AND undoneAt IS NULL") suspend fun markUndone(id: Long, at: Instant): Int

  @Query("DELETE FROM action_log WHERE at < :before") suspend fun deleteBefore(before: Instant)
}

/** Something the user asked the coach to keep in mind, such as an injury or a dislike. */
@Entity(tableName = "coach_memory")
data class CoachNoteEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val text: String,
  val createdAt: Instant,
)

@Dao
interface CoachNoteDao {
  @Query("SELECT * FROM coach_memory ORDER BY id") fun observeAll(): Flow<List<CoachNoteEntity>>

  @Query("SELECT * FROM coach_memory ORDER BY id") suspend fun all(): List<CoachNoteEntity>

  @Insert suspend fun insert(note: CoachNoteEntity): Long

  @Query("DELETE FROM coach_memory WHERE id = :id") suspend fun delete(id: Long): Int
}
