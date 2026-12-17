package com.bodyfitness.app.data.db

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import com.bodyfitness.app.domain.DayActivity
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** One day as Health Connect reported it. Kept here so the app works offline from it and the coach can read it. */
@Entity(tableName = "daily_health")
data class DailyHealthEntity(
  @PrimaryKey val date: LocalDate,
  val steps: Long?,
  val sleepMinutes: Int?,
  val restingHeartRate: Int?,
  val exerciseMinutes: Int?,
  val activeKcal: Int?,
  val syncedAt: Instant,
) {
  fun toDomain() = DayActivity(date, steps, sleepMinutes, restingHeartRate, exerciseMinutes, activeKcal)
}

@Dao
interface DailyHealthDao {
  @Upsert suspend fun putAll(days: List<DailyHealthEntity>)

  @Query("SELECT * FROM daily_health WHERE date >= :from ORDER BY date ASC") fun observeSince(from: LocalDate): Flow<List<DailyHealthEntity>>

  @Query("SELECT * FROM daily_health WHERE date >= :from ORDER BY date ASC") suspend fun since(from: LocalDate): List<DailyHealthEntity>

  /** Days in a range that no longer have anything recorded are removed with the rest of a sync. */
  @Query("DELETE FROM daily_health WHERE date >= :from AND date <= :to") suspend fun clear(from: LocalDate, to: LocalDate)

  @Query("DELETE FROM daily_health") suspend fun clearAll()
}
