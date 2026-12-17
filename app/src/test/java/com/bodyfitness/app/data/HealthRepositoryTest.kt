package com.bodyfitness.app.data

import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.data.health.HealthAvailability
import com.bodyfitness.app.domain.DayActivity
import com.bodyfitness.app.domain.Reading
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthRepositoryTest {
  private var now: Instant = Instant.parse("2026-12-15T10:00:00Z")

  /** A clock the test moves forward by hand. */
  private val clock =
    object : Clock() {
      override fun getZone(): ZoneId = ZoneOffset.UTC

      override fun withZone(zone: ZoneId?): Clock = this

      override fun instant(): Instant = now
    }

  private val today: LocalDate
    get() = LocalDate.now(clock)

  private val source = FakeHealthSource()
  private val dao = FakeDailyHealthDao()
  private val meta = FakeMetaDao()
  private val bodyDao = FakeBodyMetricDao()
  private val body = BodyRepository(bodyDao, meta, clock)
  private val health = HealthRepository(source, dao, body, meta, clock)

  private fun day(ago: Long, steps: Long? = null, sleep: Int? = null) = DayActivity(today.minusDays(ago), steps = steps, sleepMinutes = sleep)

  @Test
  fun `the status says what stands between the user and their data`() = runTest {
    assertEquals(HealthStatus.UNKNOWN, health.status.value)

    source.available = HealthAvailability.UNAVAILABLE
    assertEquals(HealthStatus.UNAVAILABLE, health.refreshStatus())
    source.available = HealthAvailability.NEEDS_UPDATE
    assertEquals(HealthStatus.NEEDS_UPDATE, health.refreshStatus())

    source.available = HealthAvailability.AVAILABLE
    source.grantedNow = emptySet()
    assertEquals(HealthStatus.NOT_CONNECTED, health.refreshStatus())
    // Any one permission is enough to show something.
    source.grantedNow = setOf("steps")
    assertEquals(HealthStatus.CONNECTED, health.refreshStatus())
    assertEquals(HealthStatus.CONNECTED, health.status.value)

    source.failure = IllegalStateException("service died")
    assertEquals("a silent service is treated as not connected, not as a crash", HealthStatus.NOT_CONNECTED, health.refreshStatus())
  }

  @Test
  fun `nothing is read without permission`() = runTest {
    source.grantedNow = emptySet()
    source.days = listOf(day(1, steps = 9000))

    assertFalse(health.sync(force = true))

    assertTrue(source.asked.isEmpty())
    assertTrue(dao.all.isEmpty())
    assertNull(health.summary())
    assertNull(health.syncedAt.value)
  }

  @Test
  fun `every sync reads the last month`() = runTest {
    source.days = listOf(day(45, steps = 1), day(30, steps = 5000), day(2, steps = 7000, sleep = 400), day(0, steps = 900, sleep = 430))

    assertTrue(health.sync())

    assertEquals(listOf(today.minusDays(30) to today), source.asked)
    assertEquals(listOf(today.minusDays(30), today.minusDays(2), today), dao.all.map { it.date })
    assertEquals(now, health.syncedAt.value)
    val summary = health.summary()!!
    assertEquals(900L, summary.stepsToday)
    assertEquals(7000, summary.stepsDaily)
    assertEquals(430, summary.sleepLastNightMinutes)
    assertEquals(3, health.recent(40).first().size)
    assertEquals(2, health.recent(7).first().size)

    // Sleep is allowed a week later: its past has to arrive too, not just the days since.
    now += Duration.ofDays(7)
    source.days = source.days + day(12, sleep = 455)
    assertTrue(health.sync())
    assertEquals(today.minusDays(30) to today, source.asked.last())
    assertEquals(455, dao.all.first { it.date == today.minusDays(12) }.sleepMinutes)
  }

  @Test
  fun `opening the app again and again does not read again and again`() = runTest {
    assertTrue(health.sync())
    now += Duration.ofMinutes(5)
    assertFalse(health.sync())
    assertEquals(1, source.asked.size)

    assertTrue("the user asked for it", health.sync(force = true))
    now += Duration.ofMinutes(16)
    assertTrue(health.sync())
    assertEquals(3, source.asked.size)

    // The phone's clock was set back: the last sync looks like the future. Sync anyway.
    now -= Duration.ofDays(2)
    assertTrue(health.sync())
  }

  @Test
  fun `the month is replaced by what Health Connect says now, older days are kept`() = runTest {
    source.days = listOf(day(29, steps = 5000), day(2, steps = 7000), day(1, steps = 3000))
    health.sync()

    now += Duration.ofDays(3)
    // The watch delivered late for one day, and another turned out to be a duplicate and is gone.
    // The oldest day has meanwhile slipped out of the month that is read.
    source.days = listOf(day(4, steps = 8200), day(0, steps = 400))
    health.sync()

    assertEquals(listOf(today.minusDays(32) to 5000L, today.minusDays(4) to 8200L, today to 400L), dao.all.map { it.date to it.steps })
  }

  @Test
  fun `a failed read keeps what was there`() = runTest {
    source.days = listOf(day(1, steps = 7000))
    health.sync()
    val synced = health.syncedAt.value

    now += Duration.ofHours(1)
    source.failure = SecurityException("permission withdrawn")
    assertFalse(health.sync(force = true))
    assertEquals(HealthStatus.NOT_CONNECTED, health.status.value)

    assertEquals(listOf(7000L), dao.all.map { it.steps })
    assertEquals(synced, health.syncedAt.value)
    assertNotNull(health.summary())
  }

  @Test
  fun `weigh-ins from a scale arrive with the sync`() = runTest {
    body.logWeight(80.0, today.minusDays(1))
    source.weights = listOf(Reading(today.minusDays(5), 81.2), Reading(today.minusDays(1), 79.0))

    health.sync()

    assertEquals(listOf(81.2 to EntrySource.HEALTH_CONNECT, 80.0 to EntrySource.MANUAL), body.seriesNow(MetricType.WEIGHT_KG).map { it.value to it.source })
  }

  @Test
  fun `disconnecting gives the permissions back and forgets the copy, but not the weigh-ins`() = runTest {
    source.days = listOf(day(1, steps = 7000))
    source.weights = listOf(Reading(today.minusDays(5), 81.2))
    health.sync()

    health.disconnect()

    assertTrue(source.revoked)
    assertTrue(dao.all.isEmpty())
    assertNull(health.summary())
    assertNull(health.syncedAt.value)
    assertEquals(HealthStatus.NOT_CONNECTED, health.status.value)
    assertEquals(81.2, body.latestWeight()!!.kg, 0.0)

    // Connecting again reads straight away, however recently it was read before.
    source.grantedNow = source.permissions
    assertTrue(health.sync())
    assertEquals(listOf(7000L), dao.all.map { it.steps })
  }

  @Test
  fun `disconnecting takes effect at once, although Android takes the access back later`() = runTest {
    source.revokesLater = true
    source.days = listOf(day(1, steps = 7000))
    health.sync()
    val readsBefore = source.asked.size

    health.disconnect()

    // Still allowed as far as Android is concerned, but the user said stop.
    assertEquals(source.permissions, source.grantedNow)
    assertEquals(HealthStatus.HANDING_BACK, health.status.value)
    assertTrue(dao.all.isEmpty())
    assertFalse(health.sync(force = true))
    assertEquals(readsBefore, source.asked.size)
    assertTrue(dao.all.isEmpty())

    // Android catches up: plainly not connected, and connecting again works as ever.
    source.grantedNow = emptySet()
    assertEquals(HealthStatus.NOT_CONNECTED, health.refreshStatus())
    source.grantedNow = source.permissions
    assertTrue(health.sync())
    assertEquals(HealthStatus.CONNECTED, health.status.value)
  }

  @Test
  fun `access allowed again after the app was restarted counts as connected`() = runTest {
    source.revokesLater = true
    health.sync()
    health.disconnect()

    // Android ends the app when it takes the access back. If the user then allows it again in
    // Health Connect itself, the app that starts next must not go on thinking it is on its way out.
    val restarted = HealthRepository(source, dao, body, meta, clock)

    assertEquals(HealthStatus.CONNECTED, restarted.refreshStatus())
    assertTrue(restarted.sync())
  }
}
