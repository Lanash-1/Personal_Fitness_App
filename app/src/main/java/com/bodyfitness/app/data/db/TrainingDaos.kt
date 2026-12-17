package com.bodyfitness.app.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.Upsert
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

@Dao
interface MetaDao {
  @Query("SELECT value FROM meta WHERE name = :name") suspend fun get(name: String): String?

  @Upsert suspend fun put(entry: MetaEntity)
}

@Dao
interface ExerciseDao {
  @Query("SELECT * FROM exercise") suspend fun all(): List<ExerciseEntity>

  @Query("SELECT COUNT(*) FROM exercise WHERE custom = 0") suspend fun seededCount(): Int

  @Upsert suspend fun putAll(exercises: List<ExerciseEntity>)
}

@Dao
interface PlanDao {
  @Transaction @Query("SELECT * FROM plan WHERE active = 1 ORDER BY id DESC LIMIT 1") fun observeActive(): Flow<PlanWithDays?>

  @Transaction @Query("SELECT * FROM plan WHERE active = 1 ORDER BY id DESC LIMIT 1") suspend fun active(): PlanWithDays?

  @Query("SELECT * FROM plan_slot WHERE id = :id") suspend fun slot(id: Long): PlanSlotEntity?

  @Update suspend fun updateSlot(slot: PlanSlotEntity)

  @Query("UPDATE plan SET active = 0 WHERE active = 1") suspend fun deactivateAll()

  @Query("SELECT COUNT(*) FROM plan WHERE id = :id") suspend fun count(id: Long): Int

  @Query("UPDATE plan SET active = :active WHERE id = :id") suspend fun setActive(id: Long, active: Boolean)

  /** Makes an earlier plan the one in use again. False, and nothing changed, if it no longer exists. */
  @Transaction
  suspend fun reactivate(id: Long): Boolean {
    if (count(id) == 0) return false
    deactivateAll()
    setActive(id, true)
    return true
  }

  @Insert suspend fun insertPlan(plan: PlanEntity): Long

  @Insert suspend fun insertDay(day: PlanDayEntity): Long

  @Insert suspend fun insertSlots(slots: List<PlanSlotEntity>)

  /** Saves a new plan and makes it the one in use. [days] are names with their slots, in order. */
  @Transaction
  suspend fun activate(plan: PlanEntity, days: List<Pair<String, List<PlanSlotEntity>>>): Long {
    deactivateAll()
    val planId = insertPlan(plan.copy(active = true))
    days.forEachIndexed { dayIndex, (name, slots) ->
      val dayId = insertDay(PlanDayEntity(planId = planId, position = dayIndex, name = name))
      insertSlots(slots.mapIndexed { slotIndex, slot -> slot.copy(dayId = dayId, position = slotIndex) })
    }
    return planId
  }
}

@Dao
interface WorkoutDao {
  @Transaction @Query("SELECT * FROM workout_session WHERE id = :id") fun observe(id: Long): Flow<SessionWithItems?>

  @Transaction @Query("SELECT * FROM workout_session WHERE id = :id") suspend fun get(id: Long): SessionWithItems?

  @Transaction
  @Query("SELECT * FROM workout_session WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
  fun observeInProgress(): Flow<SessionWithItems?>

  @Transaction
  @Query("SELECT * FROM workout_session WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
  suspend fun inProgress(): SessionWithItems?

  @Transaction
  @Query("SELECT * FROM workout_session WHERE finishedAt IS NOT NULL ORDER BY date DESC, startedAt DESC LIMIT :limit")
  fun observeFinished(limit: Int): Flow<List<SessionWithItems>>

  @Transaction
  @Query("SELECT * FROM workout_session WHERE finishedAt IS NOT NULL ORDER BY date DESC, startedAt DESC LIMIT :limit")
  suspend fun finished(limit: Int): List<SessionWithItems>

  /** The most recent finished workout that came from a plan, which decides what comes next. */
  @Query("SELECT * FROM workout_session WHERE finishedAt IS NOT NULL AND planDayId IS NOT NULL ORDER BY date DESC, startedAt DESC LIMIT 1")
  fun observeLastPlanned(): Flow<WorkoutSessionEntity?>

  @Query("SELECT * FROM workout_session WHERE finishedAt IS NOT NULL AND planDayId IS NOT NULL ORDER BY date DESC, startedAt DESC LIMIT 1")
  suspend fun lastPlanned(): WorkoutSessionEntity?

  @Query("SELECT * FROM workout_session WHERE date = :date AND finishedAt IS NOT NULL ORDER BY startedAt DESC LIMIT 1")
  suspend fun lastFinishedOn(date: LocalDate): WorkoutSessionEntity?

  /** Earlier finished workouts that include [exerciseId] with at least one set, most recent first. */
  @Transaction
  @Query(
    """
    SELECT i.*, s.date AS sessionDate FROM workout_item i
    JOIN workout_session s ON s.id = i.sessionId
    WHERE i.exerciseId = :exerciseId AND s.finishedAt IS NOT NULL AND s.id != :exceptSessionId
      AND EXISTS (SELECT 1 FROM workout_set w WHERE w.itemId = i.id)
    ORDER BY s.date DESC, s.startedAt DESC, i.position DESC LIMIT :limit
    """
  )
  suspend fun historyOf(exerciseId: String, exceptSessionId: Long, limit: Int): List<ItemHistory>

  @Query("SELECT * FROM workout_item WHERE id = :id") suspend fun item(id: Long): WorkoutItemEntity?

  @Transaction @Query("SELECT * FROM workout_item WHERE id = :id") suspend fun itemWithSets(id: Long): ItemWithSets?

  @Query("SELECT * FROM workout_set WHERE id = :id") suspend fun set(id: Long): WorkoutSetEntity?

  @Insert suspend fun insertSession(session: WorkoutSessionEntity): Long

  @Insert suspend fun insertItem(item: WorkoutItemEntity): Long

  @Insert suspend fun insertItems(items: List<WorkoutItemEntity>)

  @Insert suspend fun insertSet(set: WorkoutSetEntity): Long

  @Insert suspend fun insertSets(sets: List<WorkoutSetEntity>)

  @Update suspend fun updateItem(item: WorkoutItemEntity)

  @Update suspend fun updateSet(set: WorkoutSetEntity)

  @Query("UPDATE workout_session SET finishedAt = :at WHERE id = :id") suspend fun finish(id: Long, at: Instant)

  @Query("DELETE FROM workout_session WHERE id = :id") suspend fun deleteSession(id: Long)

  @Query("DELETE FROM workout_item WHERE id = :id") suspend fun deleteItem(id: Long)

  @Query("DELETE FROM workout_item WHERE sessionId = :sessionId AND NOT EXISTS (SELECT 1 FROM workout_set w WHERE w.itemId = workout_item.id)")
  suspend fun deleteEmptyItems(sessionId: Long)

  @Query("DELETE FROM workout_set WHERE id = :id") suspend fun deleteSet(id: Long)

  @Query("SELECT COALESCE(MAX(position), -1) FROM workout_item WHERE sessionId = :sessionId") suspend fun lastItemPosition(sessionId: Long): Int

  @Query("SELECT COALESCE(MAX(position), -1) FROM workout_set WHERE itemId = :itemId") suspend fun lastSetPosition(itemId: Long): Int

  /** Creates a workout with its exercises in the order given. */
  @Transaction
  suspend fun create(session: WorkoutSessionEntity, items: List<WorkoutItemEntity>): Long {
    val sessionId = insertSession(session)
    insertItems(items.mapIndexed { index, item -> item.copy(sessionId = sessionId, position = index) })
    return sessionId
  }

  /** Marks a workout finished and drops the exercises that were never started. */
  @Transaction
  suspend fun complete(sessionId: Long, at: Instant) {
    deleteEmptyItems(sessionId)
    finish(sessionId, at)
  }

  /** Adds [sets] to the end of an exercise, numbering them after the ones already there. */
  @Transaction
  suspend fun appendSets(itemId: Long, sets: List<WorkoutSetEntity>): List<Long> {
    var position = lastSetPosition(itemId)
    return sets.map { insertSet(it.copy(itemId = itemId, position = ++position)) }
  }
}
