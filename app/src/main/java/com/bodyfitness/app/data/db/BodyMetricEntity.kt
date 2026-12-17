package com.bodyfitness.app.data.db

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/**
 * What can be measured on the body. Stored by name, so entries may be added but never renamed.
 *
 * @param label the measurement in a sentence: "waist must be between…".
 * @param min the smallest value an adult could have; with [max] it catches typing slips and
 *   wrong units, such as inches entered as centimetres.
 */
enum class MetricType(val label: String, val unit: String, val min: Double, val max: Double) {
  WEIGHT_KG("weight", "kg", 25.0, 350.0),
  BODY_FAT_PERCENT("body fat", "%", 3.0, 70.0),
  WAIST_CM("waist", "cm", 40.0, 200.0),
  CHEST_CM("chest", "cm", 50.0, 200.0),
  HIPS_CM("hips", "cm", 50.0, 200.0),
  ARM_CM("upper arm", "cm", 15.0, 70.0),
  THIGH_CM("thigh", "cm", 25.0, 110.0),
}

/** Where an entry came from, so the user can tell their own entries from the coach's or a sync. */
enum class EntrySource {
  MANUAL,
  COACH,
  HEALTH_CONNECT,
}

/** One body measurement on one day. A day holds at most one value per [type]. */
@Entity(tableName = "body_metric", indices = [Index(value = ["type", "date"], unique = true)])
data class BodyMetricEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val type: MetricType,
  val date: LocalDate,
  val value: Double,
  val source: EntrySource,
  val createdAt: Instant,
)

@Dao
interface BodyMetricDao {
  /** Replaces the day's existing value for the same type, if there is one. */
  @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(entry: BodyMetricEntity): Long

  @Query("SELECT * FROM body_metric WHERE type = :type ORDER BY date DESC LIMIT 1")
  fun observeLatest(type: MetricType): Flow<BodyMetricEntity?>

  @Query("SELECT * FROM body_metric WHERE type = :type ORDER BY date ASC LIMIT 1")
  fun observeFirst(type: MetricType): Flow<BodyMetricEntity?>

  @Query("SELECT * FROM body_metric WHERE type = :type ORDER BY date DESC LIMIT 1")
  suspend fun latest(type: MetricType): BodyMetricEntity?

  @Query("SELECT * FROM body_metric WHERE type = :type ORDER BY date ASC LIMIT 1")
  suspend fun first(type: MetricType): BodyMetricEntity?

  /** The most recent value strictly before [date]. */
  @Query("SELECT * FROM body_metric WHERE type = :type AND date < :date ORDER BY date DESC LIMIT 1")
  suspend fun latestBefore(type: MetricType, date: LocalDate): BodyMetricEntity?

  @Query("SELECT * FROM body_metric WHERE type = :type AND date = :date")
  suspend fun on(type: MetricType, date: LocalDate): BodyMetricEntity?

  @Query("SELECT * FROM body_metric WHERE type = :type AND date >= :from ORDER BY date ASC")
  fun observeSince(type: MetricType, from: LocalDate): Flow<List<BodyMetricEntity>>

  @Query("SELECT * FROM body_metric WHERE type = :type ORDER BY date ASC") fun observeAll(type: MetricType): Flow<List<BodyMetricEntity>>

  @Query("SELECT * FROM body_metric WHERE type = :type ORDER BY date ASC") suspend fun all(type: MetricType): List<BodyMetricEntity>

  /** The most recent entry of every type that has one. */
  @Query("SELECT * FROM body_metric AS m WHERE date = (SELECT MAX(date) FROM body_metric WHERE type = m.type)")
  fun observeLatestOfEach(): Flow<List<BodyMetricEntity>>

  /** The earliest entry of every type that has one. */
  @Query("SELECT * FROM body_metric AS m WHERE date = (SELECT MIN(date) FROM body_metric WHERE type = m.type)")
  fun observeFirstOfEach(): Flow<List<BodyMetricEntity>>

  @Query("SELECT * FROM body_metric WHERE id = :id") suspend fun byId(id: Long): BodyMetricEntity?

  @Query("DELETE FROM body_metric WHERE id = :id") suspend fun delete(id: Long): Int
}
