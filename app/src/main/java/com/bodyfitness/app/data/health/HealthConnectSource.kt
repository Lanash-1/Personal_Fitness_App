package com.bodyfitness.app.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.bodyfitness.app.domain.DayActivity
import com.bodyfitness.app.domain.Reading
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** Reads from Health Connect, the on-device store that phones, watches and other apps write to. */
@Singleton
class HealthConnectSource @Inject constructor(@ApplicationContext private val context: Context) : HealthSource {
  private val client: HealthConnectClient by lazy { HealthConnectClient.getOrCreate(context) }

  private val steps = HealthPermission.getReadPermission(StepsRecord::class)
  private val sleep = HealthPermission.getReadPermission(SleepSessionRecord::class)
  private val restingHeartRate = HealthPermission.getReadPermission(RestingHeartRateRecord::class)
  private val exercise = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
  private val activeCalories = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class)
  private val weight = HealthPermission.getReadPermission(WeightRecord::class)

  override val permissions: Set<String> = setOf(steps, sleep, restingHeartRate, exercise, activeCalories, weight)

  override fun availability(): HealthAvailability =
    when (HealthConnectClient.getSdkStatus(context)) {
      HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.AVAILABLE
      HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthAvailability.NEEDS_UPDATE
      else -> HealthAvailability.UNAVAILABLE
    }

  override suspend fun granted(): Set<String> = client.permissionController.getGrantedPermissions().intersect(permissions)

  override suspend fun revokeAll() = client.permissionController.revokeAllPermissions()

  override suspend fun days(from: LocalDate, to: LocalDate): List<DayActivity> {
    val granted = granted()
    val days = sortedMapOf<LocalDate, DayActivity>()
    fun update(date: LocalDate, change: (DayActivity) -> DayActivity) {
      if (date.isBefore(from) || date.isAfter(to)) return
      days[date] = change(days[date] ?: DayActivity(date))
    }

    // Totals for each calendar day. Health Connect removes the double counting when a phone
    // and a watch both recorded the same walk.
    val daily = buildSet {
      if (steps in granted) add(StepsRecord.COUNT_TOTAL)
      if (restingHeartRate in granted) add(RestingHeartRateRecord.BPM_AVG)
      if (exercise in granted) add(ExerciseSessionRecord.EXERCISE_DURATION_TOTAL)
      if (activeCalories in granted) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
    }
    if (daily.isNotEmpty()) {
      val range = TimeRangeFilter.between(from.atStartOfDay(), to.plusDays(1).atStartOfDay())
      for (group in client.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(daily, range, Period.ofDays(1)))) {
        val result = group.result
        update(group.startTime.toLocalDate()) { day ->
          day.copy(
            steps = result[StepsRecord.COUNT_TOTAL] ?: day.steps,
            restingHeartRate = result[RestingHeartRateRecord.BPM_AVG]?.toInt() ?: day.restingHeartRate,
            exerciseMinutes = result[ExerciseSessionRecord.EXERCISE_DURATION_TOTAL]?.toMinutes()?.toInt() ?: day.exerciseMinutes,
            activeKcal = result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories?.roundToInt() ?: day.activeKcal,
          )
        }
      }
    }

    // A night belongs to the day it ends on, so it is counted from one evening to the next
    // rather than cut in two at midnight.
    if (sleep in granted) {
      val range = TimeRangeFilter.between(from.minusDays(1).atTime(NIGHT_STARTS_AT_HOUR, 0), to.atTime(NIGHT_STARTS_AT_HOUR, 0))
      for (group in client.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(setOf(SleepSessionRecord.SLEEP_DURATION_TOTAL), range, Period.ofDays(1)))) {
        val minutes = group.result[SleepSessionRecord.SLEEP_DURATION_TOTAL]?.toMinutes()?.toInt() ?: continue
        update(group.endTime.toLocalDate()) { it.copy(sleepMinutes = minutes) }
      }
    }
    return days.values.filterNot { it.empty }
  }

  override suspend fun weights(from: LocalDate, to: LocalDate): List<Reading> {
    if (weight !in granted()) return emptyList()
    val range = TimeRangeFilter.between(from.atStartOfDay(), to.plusDays(1).atStartOfDay())
    val lastOfDay = sortedMapOf<LocalDate, Reading>()
    var page: String? = null
    do {
      val response = client.readRecords(ReadRecordsRequest(WeightRecord::class, timeRangeFilter = range, ascendingOrder = true, pageSize = PAGE_SIZE, pageToken = page))
      for (record in response.records) {
        val date = record.time.atZone(record.zoneOffset ?: ZoneId.systemDefault()).toLocalDate()
        // Ascending by time, so a later weigh-in on the same day replaces the earlier one.
        lastOfDay[date] = Reading(date, record.weight.inKilograms)
      }
      page = response.pageToken
    } while (page != null)
    return lastOfDay.values.toList()
  }

  private companion object {
    const val NIGHT_STARTS_AT_HOUR = 18
    const val PAGE_SIZE = 500
  }
}
