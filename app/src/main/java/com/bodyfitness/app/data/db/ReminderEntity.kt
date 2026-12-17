package com.bodyfitness.app.data.db

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

/** A reminder as the user set it. One row per kind; a kind with no row has never been touched. */
@Entity(tableName = "reminder")
data class ReminderEntity(
  /** A `ReminderKind` name. Text, so a row from a newer version of the app is skipped, not a crash. */
  @PrimaryKey val kind: String,
  val enabled: Boolean,
  val minuteOfDay: Int,
  /** One bit per weekday: bit 0 is Monday, bit 6 Sunday. */
  val days: Int,
)

@Dao
interface ReminderDao {
  @Query("SELECT * FROM reminder") fun observeAll(): Flow<List<ReminderEntity>>

  @Query("SELECT * FROM reminder") suspend fun all(): List<ReminderEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(reminder: ReminderEntity)
}
