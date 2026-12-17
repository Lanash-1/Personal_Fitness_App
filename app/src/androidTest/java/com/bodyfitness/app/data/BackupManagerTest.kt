package com.bodyfitness.app.data

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bodyfitness.app.data.backup.BackupException
import com.bodyfitness.app.data.backup.BackupFiles
import com.bodyfitness.app.data.backup.BackupManager
import com.bodyfitness.app.data.db.AppDatabase
import com.bodyfitness.app.data.db.BodyMetricEntity
import com.bodyfitness.app.data.db.CoachNoteEntity
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.data.db.ProfileEntity
import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Equipment
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.Sex
import com.bodyfitness.app.domain.TrainingPlace
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Backup and restore against real database files on a device. Everything here works on
 * databases with names of its own, never the one the installed app uses.
 */
@RunWith(AndroidJUnit4::class)
class BackupManagerTest {

  private val context: Context = ApplicationProvider.getApplicationContext()
  private val now: Instant = Instant.parse("2026-12-16T08:35:00Z")
  private val clock: Clock = Clock.fixed(now, ZoneOffset.UTC)
  private lateinit var source: AppDatabase
  private lateinit var manager: BackupManager

  private val profile =
    Profile(
      name = "Asha",
      sex = Sex.FEMALE,
      birthYear = 1994,
      heightCm = 162.5,
      goal = Goal.BUILD_MUSCLE,
      pace = Pace.GENTLE,
      activity = ActivityLevel.MODERATE,
      experience = Experience.INTERMEDIATE,
      trainingDays = 5,
      sessionMinutes = 60,
      place = TrainingPlace.BOTH,
      homeEquipment = setOf(Equipment.PULL_UP_BAR, Equipment.DUMBBELLS),
      diet = Diet.EGGETARIAN,
    )

  private fun open(name: String): AppDatabase = Room.databaseBuilder<AppDatabase>(context, name).setDriver(BundledSQLiteDriver()).build()

  private fun wipe() {
    for (name in listOf(SOURCE, LIVE, BackupFiles.trial(LIVE), BackupFiles.staged(LIVE), BackupFiles.pending(LIVE))) BackupFiles.delete(context.getDatabasePath(name))
  }

  @Before
  fun setUp() {
    wipe()
    source = open(SOURCE)
    manager = BackupManager(context, source, clock, LIVE)
  }

  @After
  fun tearDown() {
    source.close()
    wipe()
  }

  /** A backup of a database holding a profile, one weigh-in and one coach note. */
  private suspend fun backup(): ByteArray {
    source.profileDao().put(ProfileEntity.from(profile, createdAt = now, updatedAt = now))
    source.bodyMetricDao().put(BodyMetricEntity(type = MetricType.WEIGHT_KG, date = LocalDate.of(2026, 12, 15), value = 61.4, source = EntrySource.MANUAL, createdAt = now))
    source.coachNoteDao().insert(CoachNoteEntity(text = "Left knee hurts on lunges", createdAt = now))
    return ByteArrayOutputStream().also { manager.export(it) }.toByteArray()
  }

  /** The database a restore is going to replace, holding something the backup does not. */
  private suspend fun liveWithOtherData() {
    val live = open(LIVE)
    live.coachNoteDao().insert(CoachNoteEntity(text = "Something entered after the backup", createdAt = now))
    live.close()
  }

  private suspend fun notesIn(name: String): List<String> {
    val database = open(name)
    return try {
      database.coachNoteDao().all().map { it.text }
    } finally {
      database.close()
    }
  }

  @Test
  fun aConfirmedBackupReplacesTheDataAtTheNextStart() = runTest {
    val file = backup()
    liveWithOtherData()

    val summary = manager.stage(ByteArrayInputStream(file))

    assertEquals(now, summary.createdAt)
    assertEquals("Asha", summary.profileName)
    assertEquals(1, summary.measurements)
    assertEquals(0, summary.workouts)
    // Reading a backup changes nothing by itself.
    assertEquals(listOf("Something entered after the backup"), notesIn(LIVE))

    assertTrue(manager.commit())
    BackupFiles.applyPendingRestore(context, LIVE) // what the app does when it next starts

    val restored = open(LIVE)
    assertEquals(profile, restored.profileDao().get()!!.toDomain())
    assertEquals(61.4, restored.bodyMetricDao().latest(MetricType.WEIGHT_KG)!!.value, 0.0)
    assertEquals(listOf("Left knee hurts on lunges"), restored.coachNoteDao().all().map { it.text })
    restored.close()
    assertFalse("the restore is applied once", context.getDatabasePath(BackupFiles.pending(LIVE)).exists())
    assertFalse("nothing was left to confirm", manager.commit())
  }

  @Test
  fun aBackupThatWasReadButNotConfirmedIsDropped() = runTest {
    val file = backup()
    liveWithOtherData()
    manager.stage(ByteArrayInputStream(file))

    BackupFiles.applyPendingRestore(context, LIVE) // the app starts again without a confirmation

    assertEquals(listOf("Something entered after the backup"), notesIn(LIVE))
    assertFalse(context.getDatabasePath(BackupFiles.staged(LIVE)).exists())

    // Cancelling drops it too.
    manager.stage(ByteArrayInputStream(file))
    manager.discard()
    assertFalse(manager.commit())
  }

  @Test
  fun filesThatAreNotBackupsAreRefusedAndChangeNothing() = runTest {
    val real = backup()
    liveWithOtherData()
    val candidates =
      mapOf(
        "not a zip at all" to "hello, this is a text file".toByteArray(),
        "a zip of something else" to zip("notes.txt" to "hello".toByteArray()),
        "the label without the data" to zip(BackupFiles.MANIFEST_ENTRY to entry(real, BackupFiles.MANIFEST_ENTRY)),
        "data that is not a database" to zip(BackupFiles.MANIFEST_ENTRY to entry(real, BackupFiles.MANIFEST_ENTRY), BackupFiles.DATABASE_ENTRY to ByteArray(4096) { 7 }),
        "a label from another app" to zip(BackupFiles.MANIFEST_ENTRY to """{"app":"com.example","format":1,"databaseVersion":7,"appVersion":"1","createdAt":"x"}""".toByteArray(), BackupFiles.DATABASE_ENTRY to entry(real, BackupFiles.DATABASE_ENTRY)),
        // A real database file, but not one of this app's: it has none of its tables.
        "a database that is not ours" to zip(BackupFiles.MANIFEST_ENTRY to entry(real, BackupFiles.MANIFEST_ENTRY), BackupFiles.DATABASE_ENTRY to entry(real, BackupFiles.DATABASE_ENTRY).copyOf(4096)),
      )
    for ((what, bytes) in candidates) {
      try {
        manager.stage(ByteArrayInputStream(bytes))
        fail("Accepted $what")
      } catch (refused: BackupException) {
        assertTrue(what, refused.message!!.isNotBlank())
      }
      assertFalse(what, manager.commit())
      assertFalse(what, context.getDatabasePath(BackupFiles.trial(LIVE)).exists())
    }
    assertEquals(listOf("Something entered after the backup"), notesIn(LIVE))
  }

  @Test
  fun aBackupFromANewerVersionOfTheAppIsRefused() = runTest {
    val real = backup()
    val database = entry(real, BackupFiles.DATABASE_ENTRY)
    // The schema version sits in the file header, bytes 60 to 63.
    database[63] = 99

    try {
      manager.stage(ByteArrayInputStream(zip(BackupFiles.MANIFEST_ENTRY to entry(real, BackupFiles.MANIFEST_ENTRY), BackupFiles.DATABASE_ENTRY to database)))
      fail("Accepted a backup from a newer version")
    } catch (refused: BackupException) {
      assertEquals("This backup was made by a newer version of BodyFitness. Update the app, then restore it.", refused.message)
    }
    assertFalse(manager.commit())
  }

  private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { out ->
      for ((name, content) in entries) {
        out.putNextEntry(ZipEntry(name))
        out.write(content)
        out.closeEntry()
      }
    }
    return bytes.toByteArray()
  }

  private fun entry(zip: ByteArray, name: String): ByteArray {
    ZipInputStream(ByteArrayInputStream(zip)).use { input ->
      while (true) {
        val next = input.nextEntry ?: break
        if (next.name == name) return input.readBytes()
      }
    }
    error("No $name in the backup")
  }

  private companion object {
    const val SOURCE = "backup-test-source.db"
    const val LIVE = "backup-test-live.db"
  }
}
