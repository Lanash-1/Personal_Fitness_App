package com.bodyfitness.app.data

import android.util.Log
import com.bodyfitness.app.data.db.DailyHealthDao
import com.bodyfitness.app.data.db.DailyHealthEntity
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MetaDao
import com.bodyfitness.app.data.db.MetaEntity
import com.bodyfitness.app.data.health.HealthAvailability
import com.bodyfitness.app.data.health.HealthSource
import com.bodyfitness.app.domain.ActivityEngine
import com.bodyfitness.app.domain.ActivitySummary
import com.bodyfitness.app.domain.DayActivity
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class HealthStatus {
  /** Not looked at yet. */
  UNKNOWN,
  UNAVAILABLE,
  NEEDS_UPDATE,
  /** Health Connect is there, and the user has not let this app read anything. */
  NOT_CONNECTED,
  CONNECTED,
  /**
   * The user disconnected, and Android has not taken the access back yet: it does that a
   * little after the app leaves the screen, not when asked. Nothing is read meanwhile.
   */
  HANDING_BACK,
}

/** Read access to recent activity; lets the coach be tested without Health Connect. */
fun interface ActivitySource {
  /** Null when nothing has ever been synced. */
  suspend fun summary(): ActivitySummary?
}

/**
 * Keeps a local copy of what Health Connect knows about recent days: steps, sleep, resting
 * heart rate, exercise, and weigh-ins from other devices. Reading only; this app writes
 * nothing to Health Connect.
 */
@Singleton
class HealthRepository
@Inject
constructor(
  private val source: HealthSource,
  private val dao: DailyHealthDao,
  private val body: BodyRepository,
  private val meta: MetaDao,
  private val clock: Clock,
) : ActivitySource {
  private val mutex = Mutex()

  /**
   * Set by [disconnect] until Android has really withdrawn the permissions. Kept in memory
   * only, on purpose: Android withdraws them at the latest when this process ends, so in a
   * new process whatever is granted was granted afresh.
   */
  @Volatile private var handingBack = false
  private val _status = MutableStateFlow(HealthStatus.UNKNOWN)
  val status: StateFlow<HealthStatus> = _status.asStateFlow()

  private val _syncedAt = MutableStateFlow<Instant?>(null)
  /** When Health Connect was last read successfully. */
  val syncedAt: StateFlow<Instant?> = _syncedAt.asStateFlow()

  /** What to ask the user for when connecting. */
  val permissions: Set<String>
    get() = source.permissions

  /** The days from [days] ago until today that have anything recorded, oldest first. */
  fun recent(days: Long): Flow<List<DayActivity>> = dao.observeSince(LocalDate.now(clock).minusDays(days)).map { rows -> rows.map { it.toDomain() } }

  override suspend fun summary(): ActivitySummary? {
    val today = LocalDate.now(clock)
    val days = dao.since(today.minusDays(ActivityEngine.WEEK)).map { it.toDomain() }
    return if (days.isEmpty()) null else ActivityEngine.summarise(days, today)
  }

  /** Looks at whether Health Connect is there and what the user has allowed. Never throws. */
  suspend fun refreshStatus(): HealthStatus {
    val status =
      when (source.availability()) {
        HealthAvailability.UNAVAILABLE -> HealthStatus.UNAVAILABLE
        HealthAvailability.NEEDS_UPDATE -> HealthStatus.NEEDS_UPDATE
        HealthAvailability.AVAILABLE ->
          try {
            val allowed = source.granted().isNotEmpty()
            if (!allowed) handingBack = false
            when {
              !allowed -> HealthStatus.NOT_CONNECTED
              handingBack -> HealthStatus.HANDING_BACK
              else -> HealthStatus.CONNECTED
            }
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (error: Exception) {
            Log.w(TAG, "Health Connect did not answer", error)
            HealthStatus.NOT_CONNECTED
          }
      }
    _status.value = status
    if (_syncedAt.value == null) _syncedAt.value = lastSync()
    return status
  }

  /**
   * Brings the local copy up to date. Cheap to call often: it does nothing if the last sync
   * was moments ago, unless [force] is set. Never throws; a failure leaves what was there.
   *
   * @return true if Health Connect was read.
   */
  suspend fun sync(force: Boolean = false): Boolean =
    mutex.withLock {
      if (refreshStatus() != HealthStatus.CONNECTED) return false
      val now = clock.instant()
      val last = lastSync()
      if (!force && last != null && Duration.between(last, now) < MIN_INTERVAL && !last.isAfter(now)) return false

      val today = LocalDate.now(clock)
      // The whole month every time, not only since the last sync: watches deliver late, a
      // newly allowed kind of data has a past, and a month of daily totals is a small read.
      // It is also as far back as Health Connect lets a newly connected app see.
      val from = today.minusDays(SYNC_DAYS)
      try {
        val days = source.days(from, today)
        dao.clear(from, today)
        dao.putAll(days.map { DailyHealthEntity(it.date, it.steps, it.sleepMinutes, it.restingHeartRate, it.exerciseMinutes, it.activeKcal, now) })
        body.importWeights(source.weights(from, today), EntrySource.HEALTH_CONNECT)
        meta.put(MetaEntity(SYNCED_AT, now.toEpochMilli().toString()))
        _syncedAt.value = now
        true
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Exception) {
        // Access withdrawn mid-read, or the service is busy. What was synced before stays.
        Log.w(TAG, "Health Connect sync failed", error)
        false
      }
    }

  /**
   * Stops reading from Health Connect and removes the copy kept here. Weigh-ins that came from
   * it stay: they are part of the user's weight history now. Never throws.
   *
   * It takes effect here at once, whatever Android does: on current versions the permissions
   * themselves are only withdrawn about a minute after the app has left the screen.
   */
  suspend fun disconnect() {
    mutex.withLock {
      handingBack = true
      try {
        source.revokeAll()
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Exception) {
        Log.w(TAG, "Could not give Health Connect permissions back", error)
      }
      dao.clearAll()
      meta.put(MetaEntity(SYNCED_AT, ""))
      _syncedAt.value = null
    }
    refreshStatus()
  }

  private suspend fun lastSync(): Instant? = meta.get(SYNCED_AT)?.toLongOrNull()?.let(Instant::ofEpochMilli)

  companion object {
    private const val TAG = "HealthRepository"
    private const val SYNCED_AT = "health_synced_at"
    const val SYNC_DAYS = 30L
    val MIN_INTERVAL: Duration = Duration.ofMinutes(15)
  }
}
