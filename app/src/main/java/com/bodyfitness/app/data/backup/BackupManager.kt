package com.bodyfitness.app.data.backup

import android.content.Context
import android.util.Log
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.bodyfitness.app.BuildConfig
import com.bodyfitness.app.data.db.AppDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The label inside a backup file: what made it, and when. */
@Serializable
data class BackupManifest(
  val app: String,
  /** Raised when the layout of the file itself changes. */
  val format: Int,
  val databaseVersion: Int,
  val appVersion: String,
  /** ISO-8601, UTC. */
  val createdAt: String,
)

/** What a backup file holds, shown to the user before it replaces anything. */
data class BackupSummary(val createdAt: Instant?, val profileName: String?, val workouts: Int, val foodEntries: Int, val measurements: Int)

/** A backup could not be made or read. [message] is written for the user. */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Saves everything the user has entered into one file, and brings such a file back.
 *
 * A backup is a zip holding a copy of the database and a small label. Restoring never touches
 * the database the app is using: the file is checked on a copy, and the copy takes the place
 * of the real database the next time the app starts (see [BackupFiles.applyPendingRestore]).
 */
@Singleton
class BackupManager
internal constructor(
  private val context: Context,
  private val database: AppDatabase,
  private val clock: Clock,
  /** The file name of the database that a restore replaces. Only tests use another. */
  private val name: String,
) {

  @Inject constructor(@ApplicationContext context: Context, database: AppDatabase, clock: Clock) : this(context, database, clock, AppDatabase.FILE_NAME)

  private val trial: File
    get() = context.getDatabasePath(BackupFiles.trial(name))

  private val staged: File
    get() = context.getDatabasePath(BackupFiles.staged(name))

  /** Writes a backup of the app's data as it is now to [out], and closes it. */
  suspend fun export(out: OutputStream) =
    withContext(Dispatchers.IO) {
      val copy = File(context.cacheDir, "backup-export.db")
      try {
        snapshot(database, copy)
        val manifest = BackupManifest(BackupFiles.APP, BackupFiles.FORMAT, AppDatabase.VERSION, BuildConfig.VERSION_NAME, clock.instant().toString())
        ZipOutputStream(out.buffered()).use { zip ->
          zip.putNextEntry(ZipEntry(BackupFiles.MANIFEST_ENTRY))
          zip.write(JSON.encodeToString(BackupManifest.serializer(), manifest).toByteArray())
          zip.closeEntry()
          zip.putNextEntry(ZipEntry(BackupFiles.DATABASE_ENTRY))
          copy.inputStream().use { it.copyTo(zip) }
          zip.closeEntry()
        }
      } finally {
        copy.delete()
      }
    }

  /**
   * Reads a backup from [input] and checks that this version of the app can use it, without
   * changing anything the app is using. Call [commit] to have it replace the app's data at the
   * next start, or [discard] to drop it.
   *
   * @throws BackupException if the file is not a backup, is damaged, or is from a newer version
   */
  suspend fun stage(input: InputStream): BackupSummary =
    withContext(Dispatchers.IO) {
      discard()
      try {
        val manifest = unpack(input, trial)
        if (BackupFiles.userVersion(trial) > AppDatabase.VERSION || manifest.format > BackupFiles.FORMAT) throw BackupException(NEWER)

        // The real test: the app's own database code opens the copy, brings it up to this
        // version and reads from it. A file that passes cannot stop the app from starting.
        val check = Room.databaseBuilder<AppDatabase>(context, BackupFiles.trial(name)).setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        try {
          val summary =
            BackupSummary(
              createdAt = runCatching { Instant.parse(manifest.createdAt) }.getOrNull(),
              profileName = check.profileDao().get()?.name,
              workouts = count(check, "workout_session"),
              foodEntries = count(check, "meal_entry"),
              measurements = count(check, "body_metric"),
            )
          snapshot(check, staged)
          summary
        } finally {
          check.close()
        }
      } catch (cancelled: CancellationException) {
        staged.delete()
        throw cancelled
      } catch (known: BackupException) {
        staged.delete()
        throw known
      } catch (error: Exception) {
        staged.delete()
        Log.w(TAG, "Backup could not be read", error)
        throw BackupException(UNREADABLE, error)
      } finally {
        BackupFiles.delete(trial)
      }
    }

  /**
   * Marks the backup read by [stage] to replace the app's data when the app next starts.
   *
   * @return false if there was nothing staged
   */
  fun commit(): Boolean = staged.exists() && staged.renameTo(context.getDatabasePath(BackupFiles.pending(name)))

  /** Drops a backup that was read but not committed. */
  fun discard() {
    BackupFiles.delete(staged)
    BackupFiles.delete(trial)
  }

  /** Takes the two parts of a backup out of [input]: returns the label, writes the database to [target]. */
  private fun unpack(input: InputStream, target: File): BackupManifest {
    var manifest: BackupManifest? = null
    var hasDatabase = false
    try {
      ZipInputStream(input.buffered()).use { zip ->
        while (true) {
          val entry = zip.nextEntry ?: break
          // Entries are matched by exact name and written to fixed places: a name inside the
          // file never decides where anything goes.
          when (entry.name) {
            BackupFiles.MANIFEST_ENTRY -> manifest = runCatching { JSON.decodeFromString(BackupManifest.serializer(), String(read(zip, MAX_MANIFEST_BYTES))) }.getOrNull()
            BackupFiles.DATABASE_ENTRY -> {
              target.parentFile?.mkdirs()
              target.outputStream().use { copy(zip, it, MAX_DATABASE_BYTES) }
              hasDatabase = true
            }
          }
        }
      }
    } catch (error: IOException) {
      throw BackupException(UNREADABLE, error)
    }
    val label = manifest
    if (label == null || label.app != BackupFiles.APP || !hasDatabase || !BackupFiles.isSqlite(target)) throw BackupException(NOT_A_BACKUP)
    return label
  }

  private fun read(input: InputStream, limit: Long): ByteArray = java.io.ByteArrayOutputStream().also { copy(input, it, limit) }.toByteArray()

  private fun copy(input: InputStream, out: OutputStream, limit: Long) {
    val buffer = ByteArray(BUFFER_BYTES)
    var total = 0L
    while (true) {
      val read = input.read(buffer)
      if (read < 0) break
      total += read
      // A zip can unpack to far more than its size; nothing a person logs comes near this.
      if (total > limit) throw BackupException(NOT_A_BACKUP)
      out.write(buffer, 0, read)
    }
  }

  /** A complete, self-contained copy of [source] as it is at this moment, written to [target]. */
  private suspend fun snapshot(source: RoomDatabase, target: File) {
    BackupFiles.delete(target)
    source.useWriterConnection { connection ->
      connection.usePrepared("VACUUM INTO ?") { statement ->
        statement.bindText(1, target.absolutePath)
        statement.step()
      }
    }
  }

  private suspend fun count(source: RoomDatabase, table: String): Int =
    source.useReaderConnection { connection -> connection.usePrepared("SELECT count(*) FROM $table") { if (it.step()) it.getLong(0).toInt() else 0 } }

  private companion object {
    const val TAG = "Backup"
    const val MAX_MANIFEST_BYTES = 64L * 1024
    const val MAX_DATABASE_BYTES = 512L * 1024 * 1024
    const val BUFFER_BYTES = 64 * 1024
    const val NOT_A_BACKUP = "This file is not a BodyFitness backup."
    const val UNREADABLE = "This backup could not be read. The file may be damaged."
    const val NEWER = "This backup was made by a newer version of BodyFitness. Update the app, then restore it."
    val JSON = Json { ignoreUnknownKeys = true }
  }
}

/** The files a backup and a restore go through, and the step that runs before the database is opened. */
object BackupFiles {
  const val APP = "com.bodyfitness.app"
  const val FORMAT = 1
  const val MANIFEST_ENTRY = "manifest.json"
  const val DATABASE_ENTRY = "bodyfitness.db"

  /** A backup being checked, for the database called [name]. */
  fun trial(name: String) = "$name.check"

  /** A checked backup the user has not yet confirmed. */
  fun staged(name: String) = "$name.restore.tmp"

  /** A confirmed backup, waiting to take the database's place at the next start. */
  fun pending(name: String) = "$name.restore"

  private const val TAG = "Backup"
  private const val HEADER = "SQLite format 3\u0000"
  private const val USER_VERSION_OFFSET = 60
  private const val HEADER_BYTES = 100
  /** The write-ahead log and its index, the rollback journal, and the lock file the database driver keeps. */
  private val SIDE_FILES = listOf("", "-wal", "-shm", "-journal", ".lck")

  /**
   * Puts a confirmed backup in the database's place. Must run before the database is opened,
   * and nowhere else: swapping the file under an open database would corrupt it.
   */
  fun applyPendingRestore(context: Context, name: String = AppDatabase.FILE_NAME) {
    // A backup that was read but never confirmed is not kept across starts.
    delete(context.getDatabasePath(staged(name)))
    delete(context.getDatabasePath(trial(name)))
    val pending = context.getDatabasePath(pending(name))
    if (!pending.exists()) return
    val live = context.getDatabasePath(name)
    // The old write-ahead log belongs to the old database; left behind, it would be replayed into the new one.
    delete(live)
    if (!pending.renameTo(live)) Log.e(TAG, "The restored data could not be put in place")
  }

  /** Deletes a database file together with the files SQLite keeps beside it. */
  fun delete(database: File) {
    for (suffix in SIDE_FILES) File(database.path + suffix).delete()
  }

  fun isSqlite(file: File): Boolean = header(file)?.let { String(it, 0, HEADER.length, Charsets.ISO_8859_1) == HEADER } ?: false

  /** The schema version a database file says it has, read from its header without opening it. */
  fun userVersion(file: File): Int {
    val header = header(file) ?: return 0
    return java.nio.ByteBuffer.wrap(header, USER_VERSION_OFFSET, Int.SIZE_BYTES).int
  }

  private fun header(file: File): ByteArray? =
    runCatching {
        file.inputStream().use { input ->
          val bytes = ByteArray(HEADER_BYTES)
          var filled = 0
          while (filled < HEADER_BYTES) {
            val read = input.read(bytes, filled, HEADER_BYTES - filled)
            if (read < 0) break
            filled += read
          }
          bytes.takeIf { filled == HEADER_BYTES }
        }
      }
      .getOrNull()
}
