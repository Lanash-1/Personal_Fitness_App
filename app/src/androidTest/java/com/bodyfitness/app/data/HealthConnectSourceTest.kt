package com.bodyfitness.app.data

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bodyfitness.app.data.health.HealthAvailability
import com.bodyfitness.app.data.health.HealthConnectSource
import com.bodyfitness.app.domain.DayActivity
import com.bodyfitness.app.domain.Reading
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads back from the real Health Connect on the device what this test wrote into it. The
 * write permissions exist in debug builds only, for this. Everything written is removed again.
 *
 * Health Connect adds up steps, sleep and exercise only from apps on its "data sources" list,
 * and an app gets onto that list when the user allows it to write in Health Connect's own
 * screen. Permissions granted by a test do not do that, so on a device where it was never
 * done by hand the tests that need totals are skipped rather than failed.
 */
@RunWith(AndroidJUnit4::class)
class HealthConnectSourceTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val source = HealthConnectSource(context)
  private val zone: ZoneId = ZoneId.systemDefault()
  private val today: LocalDate = LocalDate.now(zone)
  private val monday: LocalDate = today.minusDays(4)
  private val tuesday: LocalDate = today.minusDays(3)
  private lateinit var client: HealthConnectClient

  private val kinds = listOf(StepsRecord::class, SleepSessionRecord::class, RestingHeartRateRecord::class, ExerciseSessionRecord::class, ActiveCaloriesBurnedRecord::class, WeightRecord::class)

  @Before
  fun connect() {
    assumeTrue("Health Connect is not on this device", source.availability() == HealthAvailability.AVAILABLE)
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    for (permission in source.permissions) {
      automation.grantRuntimePermission(context.packageName, permission)
      automation.grantRuntimePermission(context.packageName, permission.replace(".READ_", ".WRITE_"))
    }
    client = HealthConnectClient.getOrCreate(context)
    runBlocking { wipe() }
  }

  @After
  fun cleanUp() {
    if (::client.isInitialized) runBlocking { wipe() }
  }

  /** Removes what this app wrote; Health Connect lets an app delete only its own records. */
  private suspend fun wipe() {
    val everything = TimeRangeFilter.between(Instant.now().minusSeconds(40L * 24 * 3600), Instant.now().plusSeconds(24 * 3600))
    for (kind in kinds) client.deleteRecords(kind, everything)
  }

  private fun at(date: LocalDate, hour: Int, minute: Int = 0): Instant = LocalDateTime.of(date.year, date.month, date.dayOfMonth, hour, minute).atZone(zone).toInstant()

  private fun offset(instant: Instant): ZoneOffset = zone.rules.getOffset(instant)

  private fun steps(date: LocalDate, fromHour: Int, count: Long): Record {
    val start = at(date, fromHour)
    val end = at(date, fromHour + 1)
    return StepsRecord(startTime = start, startZoneOffset = offset(start), endTime = end, endZoneOffset = offset(end), count = count, metadata = Metadata.manualEntry())
  }

  private fun sleep(start: Instant, end: Instant): Record =
    SleepSessionRecord(startTime = start, startZoneOffset = offset(start), endTime = end, endZoneOffset = offset(end), metadata = Metadata.manualEntry())

  private fun weight(time: Instant, kg: Double): Record = WeightRecord(time = time, zoneOffset = offset(time), weight = Mass.kilograms(kg), metadata = Metadata.manualEntry())

  /** Whether what this app writes is included when Health Connect adds things up. */
  private suspend fun countedInTotals(): Boolean {
    val probe = today.minusDays(20)
    client.insertRecords(listOf(steps(probe, 9, 7)))
    val counted = source.days(probe, probe).firstOrNull()?.steps == 7L
    wipe()
    return counted
  }

  @Test
  fun everythingAskedForIsARead() = runTest {
    assertEquals(6, source.permissions.size)
    assertEquals(emptyList<String>(), source.permissions.filterNot { it.startsWith("android.permission.health.READ_") })
    assertEquals(source.permissions, source.granted())
  }

  @Test
  fun nothingRecordedGivesNoDays() = runTest {
    assertEquals(emptyList<DayActivity>(), source.days(today.minusDays(30), today))
    assertEquals(emptyList<Reading>(), source.weights(today.minusDays(30), today))
  }

  @Test
  fun daysComeBackWithWhatWasRecordedOnThem() = runTest {
    assumeTrue("BodyFitness is not among Health Connect's data sources here: allow it to write in Health Connect once", countedInTotals())
    val run = at(monday, 18, 30) to at(monday, 19, 15)
    client.insertRecords(
      listOf(
        steps(monday, 8, 4000),
        steps(monday, 17, 2500),
        steps(tuesday, 9, 9000),
        // Monday night's sleep ends on Tuesday morning and belongs to Tuesday, with Tuesday's nap.
        sleep(at(monday, 23), at(tuesday, 6, 30)),
        sleep(at(tuesday, 14), at(tuesday, 14, 30)),
        RestingHeartRateRecord(time = at(tuesday, 7), zoneOffset = offset(at(tuesday, 7)), beatsPerMinute = 58, metadata = Metadata.manualEntry()),
        ExerciseSessionRecord(
          startTime = run.first,
          startZoneOffset = offset(run.first),
          endTime = run.second,
          endZoneOffset = offset(run.second),
          exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
          metadata = Metadata.manualEntry(),
        ),
        ActiveCaloriesBurnedRecord(
          startTime = run.first,
          startZoneOffset = offset(run.first),
          endTime = run.second,
          endZoneOffset = offset(run.second),
          energy = Energy.kilocalories(320.0),
          metadata = Metadata.manualEntry(),
        ),
      )
    )

    assertEquals(
      listOf(
        DayActivity(monday, steps = 6500, exerciseMinutes = 45, activeKcal = 320),
        DayActivity(tuesday, steps = 9000, sleepMinutes = 480, restingHeartRate = 58),
      ),
      source.days(today.minusDays(30), today),
    )
    // Only the days asked for.
    assertEquals(listOf(tuesday), source.days(tuesday, today).map { it.date })
    assertEquals(emptyList<DayActivity>(), source.days(today.minusDays(2), today))
  }

  @Test
  fun aDayWithSeveralWeighInsGivesItsLast() = runTest {
    client.insertRecords(listOf(weight(at(monday, 7), 80.4), weight(at(monday, 21), 81.0), weight(at(tuesday, 7, 10), 80.1)))

    assertEquals(listOf(Reading(monday, 81.0), Reading(tuesday, 80.1)), source.weights(today.minusDays(30), today))
    assertEquals(listOf(Reading(tuesday, 80.1)), source.weights(tuesday, today))
  }
}
