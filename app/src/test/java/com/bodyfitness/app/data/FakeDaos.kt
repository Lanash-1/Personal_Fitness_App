package com.bodyfitness.app.data

import com.bodyfitness.app.data.db.ReminderDao
import com.bodyfitness.app.data.db.ReminderEntity
import com.bodyfitness.app.domain.ReminderKind
import java.time.ZonedDateTime
import com.bodyfitness.app.data.db.CoachNoteEntity
import com.bodyfitness.app.data.db.CoachNoteDao
import com.bodyfitness.app.data.db.ChatMessageEntity
import com.bodyfitness.app.data.db.ChatDao
import com.bodyfitness.app.data.db.ActionLogEntity
import com.bodyfitness.app.data.db.ActionLogDao
import com.bodyfitness.app.data.db.BodyMetricDao
import com.bodyfitness.app.data.db.BodyMetricEntity
import com.bodyfitness.app.data.db.DailyHealthDao
import com.bodyfitness.app.data.db.DailyHealthEntity
import com.bodyfitness.app.data.db.MetaDao
import com.bodyfitness.app.data.db.MetaEntity
import com.bodyfitness.app.data.health.HealthAvailability
import com.bodyfitness.app.data.health.HealthSource
import com.bodyfitness.app.domain.DayActivity
import com.bodyfitness.app.domain.Reading
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.data.db.ProfileDao
import com.bodyfitness.app.data.db.ProfileEntity
import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.ActivitySummary
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Equipment
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.Sex
import com.bodyfitness.app.domain.TrainingPlace
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory stand-ins for the database, with the same rules the real tables enforce. */
class FakeBodyMetricDao : BodyMetricDao {
  private val rows = MutableStateFlow<List<BodyMetricEntity>>(emptyList())
  private var nextId = 1L

  val all: List<BodyMetricEntity>
    get() = rows.value

  override suspend fun put(entry: BodyMetricEntity): Long {
    val id = nextId++
    // One value per type and day, like the table's unique index.
    rows.value = rows.value.filterNot { it.type == entry.type && it.date == entry.date } + entry.copy(id = id)
    return id
  }

  private fun List<BodyMetricEntity>.of(type: MetricType) = filter { it.type == type }.sortedBy { it.date }

  override fun observeLatest(type: MetricType): Flow<BodyMetricEntity?> = rows.map { it.of(type).lastOrNull() }

  override fun observeFirst(type: MetricType): Flow<BodyMetricEntity?> = rows.map { it.of(type).firstOrNull() }

  override suspend fun latest(type: MetricType): BodyMetricEntity? = rows.value.of(type).lastOrNull()

  override suspend fun first(type: MetricType): BodyMetricEntity? = rows.value.of(type).firstOrNull()

  override suspend fun latestBefore(type: MetricType, date: LocalDate): BodyMetricEntity? =
    rows.value.of(type).lastOrNull { it.date < date }

  override suspend fun on(type: MetricType, date: LocalDate): BodyMetricEntity? = rows.value.of(type).firstOrNull { it.date == date }

  override fun observeSince(type: MetricType, from: LocalDate): Flow<List<BodyMetricEntity>> =
    rows.map { list -> list.of(type).filter { it.date >= from } }

  override fun observeAll(type: MetricType): Flow<List<BodyMetricEntity>> = rows.map { it.of(type) }

  override suspend fun all(type: MetricType): List<BodyMetricEntity> = rows.value.of(type)

  override fun observeLatestOfEach(): Flow<List<BodyMetricEntity>> = rows.map { list -> list.groupBy { it.type }.values.map { of -> of.maxBy { it.date } } }

  override fun observeFirstOfEach(): Flow<List<BodyMetricEntity>> = rows.map { list -> list.groupBy { it.type }.values.map { of -> of.minBy { it.date } } }

  override suspend fun byId(id: Long): BodyMetricEntity? = rows.value.firstOrNull { it.id == id }

  override suspend fun delete(id: Long): Int {
    val before = rows.value.size
    rows.value = rows.value.filterNot { it.id == id }
    return before - rows.value.size
  }
}

class FakeDailyHealthDao : DailyHealthDao {
  private val rows = MutableStateFlow<List<DailyHealthEntity>>(emptyList())

  val all: List<DailyHealthEntity>
    get() = rows.value.sortedBy { it.date }

  override suspend fun putAll(days: List<DailyHealthEntity>) {
    val dates = days.map { it.date }.toSet()
    rows.value = rows.value.filterNot { it.date in dates } + days
  }

  override fun observeSince(from: LocalDate): Flow<List<DailyHealthEntity>> = rows.map { list -> list.filter { it.date >= from }.sortedBy { it.date } }

  override suspend fun since(from: LocalDate): List<DailyHealthEntity> = all.filter { it.date >= from }

  override suspend fun clear(from: LocalDate, to: LocalDate) {
    rows.value = rows.value.filterNot { it.date >= from && it.date <= to }
  }

  override suspend fun clearAll() {
    rows.value = emptyList()
  }
}

class FakeMetaDao : MetaDao {
  val values = mutableMapOf<String, String>()

  override suspend fun get(name: String): String? = values[name]

  override suspend fun put(entry: MetaEntity) {
    values[entry.name] = entry.value
  }
}

class FakeChatDao : ChatDao {
  val rows = mutableListOf<ChatMessageEntity>()

  override suspend fun all(): List<ChatMessageEntity> = rows.sortedBy { it.id }

  override suspend fun put(message: ChatMessageEntity) {
    rows.removeAll { it.id == message.id }
    rows += message
  }

  override suspend fun clear() = rows.clear()

  override suspend fun trim(keep: Int) {
    val kept = rows.sortedByDescending { it.id }.take(keep)
    rows.retainAll(kept.toSet())
  }
}

class FakeActionLogDao : ActionLogDao {
  val rows = mutableListOf<ActionLogEntity>()

  override suspend fun insert(action: ActionLogEntity): Long {
    val id = rows.size + 1L
    rows += action.copy(id = id)
    return id
  }

  override suspend fun get(id: Long): ActionLogEntity? = rows.firstOrNull { it.id == id }

  override suspend fun markUndone(id: Long, at: Instant): Int {
    val index = rows.indexOfFirst { it.id == id && it.undoneAt == null }
    if (index < 0) return 0
    rows[index] = rows[index].copy(undoneAt = at)
    return 1
  }

  override suspend fun deleteBefore(before: Instant) {
    rows.removeAll { it.at < before }
  }
}

class FakeCoachNoteDao : CoachNoteDao {
  private val rows = MutableStateFlow<List<CoachNoteEntity>>(emptyList())
  private var nextId = 1L

  override fun observeAll(): Flow<List<CoachNoteEntity>> = rows

  override suspend fun all(): List<CoachNoteEntity> = rows.value

  override suspend fun insert(note: CoachNoteEntity): Long {
    val id = nextId++
    rows.value = rows.value + note.copy(id = id)
    return id
  }

  override suspend fun delete(id: Long): Int {
    val before = rows.value.size
    rows.value = rows.value.filterNot { it.id == id }
    return before - rows.value.size
  }
}

class FakeReminderDao : ReminderDao {
  private val rows = MutableStateFlow<List<ReminderEntity>>(emptyList())

  override fun observeAll(): Flow<List<ReminderEntity>> = rows

  override suspend fun all(): List<ReminderEntity> = rows.value

  override suspend fun put(reminder: ReminderEntity) {
    rows.value = rows.value.filterNot { it.kind == reminder.kind } + reminder
  }
}

/** The alarms the app would have set on the phone, by kind; a kind that was cleared is absent. */
class FakeReminderAlarms : ReminderAlarms {
  val set = mutableMapOf<ReminderKind, ZonedDateTime>()

  override fun set(kind: ReminderKind, at: ZonedDateTime?) {
    if (at == null) set.remove(kind) else set[kind] = at
  }
}

/** Health Connect as a test sets it up. */
class FakeHealthSource : HealthSource {
  var available = HealthAvailability.AVAILABLE
  override val permissions = setOf("steps", "sleep", "weight")
  var grantedNow: Set<String> = permissions
  var days: List<DayActivity> = emptyList()
  var weights: List<Reading> = emptyList()
  /** Thrown by every read while set, like Health Connect when access is withdrawn mid-way. */
  var failure: Exception? = null
  /** The ranges that were asked for, in order. */
  val asked = mutableListOf<Pair<LocalDate, LocalDate>>()
  var revoked = false
  /** As on current Android: asked to give access back, it does so only after the app has left the screen. */
  var revokesLater = false

  override fun availability() = available

  override suspend fun granted(): Set<String> {
    failure?.let { throw it }
    return grantedNow
  }

  override suspend fun revokeAll() {
    revoked = true
    if (!revokesLater) grantedNow = emptySet()
  }

  override suspend fun days(from: LocalDate, to: LocalDate): List<DayActivity> {
    failure?.let { throw it }
    asked += from to to
    return days.filter { it.date >= from && it.date <= to }
  }

  override suspend fun weights(from: LocalDate, to: LocalDate): List<Reading> {
    failure?.let { throw it }
    return weights.filter { it.date >= from && it.date <= to }
  }
}

class FakeProfileDao : ProfileDao {
  private val row = MutableStateFlow<ProfileEntity?>(null)

  override fun observe(): Flow<ProfileEntity?> = row

  override suspend fun get(): ProfileEntity? = row.value

  override suspend fun put(profile: ProfileEntity) {
    row.value = profile
  }
}

object Fixtures {
  val TODAY: LocalDate = LocalDate.of(2026, 12, 15)
  val CLOCK: Clock = Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneOffset.UTC)

  val PROFILE =
    Profile(
      name = "Asha",
      sex = Sex.MALE,
      birthYear = 1996,
      heightCm = 175.0,
      goal = Goal.LOSE_FAT,
      activity = ActivityLevel.SEDENTARY,
      experience = Experience.BEGINNER,
      trainingDays = 4,
      sessionMinutes = 45,
      place = TrainingPlace.BOTH,
      homeEquipment = setOf(Equipment.DUMBBELLS, Equipment.BANDS),
      diet = Diet.VEGETARIAN,
    )

  /** Real repositories over in-memory tables. */
  class World {
    val profileDao = FakeProfileDao()
    val bodyDao = FakeBodyMetricDao()
    val profiles = ProfileRepository(profileDao, CLOCK)
    val metaDao = FakeMetaDao()
    val body = BodyRepository(bodyDao, metaDao, CLOCK)
    val user = UserStateRepository(profiles, body, CLOCK)
    /** What Health Connect would have recorded; null until a test sets it. */
    var activity: ActivitySummary? = null
    val progress = ProgressRepository(body, user, { activity }, CLOCK)
    val chatDao = FakeChatDao()
    val actionDao = FakeActionLogDao()
    val coach = CoachRepository(chatDao, actionDao, FakeCoachNoteDao(), CLOCK)
    val alarms = FakeReminderAlarms()
    val reminders = ReminderRepository(FakeReminderDao(), profiles, alarms, CLOCK)
  }
}
