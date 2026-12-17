package com.bodyfitness.app.data.db

import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Relation
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.ExerciseKind
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Gear
import com.bodyfitness.app.domain.MovementPattern
import com.bodyfitness.app.domain.Place
import java.time.Instant
import java.time.LocalDate

/** A small key-value table for facts about the data itself, such as which seed is loaded. */
@Entity(tableName = "meta") data class MetaEntity(@PrimaryKey val name: String, val value: String)

@Entity(tableName = "exercise")
data class ExerciseEntity(
  @PrimaryKey val id: String,
  val name: String,
  val kind: ExerciseKind,
  val pattern: MovementPattern?,
  val gear: Set<Gear>,
  /** Comma-separated. */
  val muscles: String,
  val secondaryMuscles: String,
  val level: Experience,
  val rank: Int?,
  val timed: Boolean,
  /** Comma-separated phrases. */
  val aliases: String,
  /** One step per line. */
  val instructions: String,
  /** Created by the user rather than shipped with the app; never touched by a seed update. */
  val custom: Boolean,
) {
  fun toDomain() =
    Exercise(
      id = id,
      name = name,
      kind = kind,
      pattern = pattern,
      gear = gear,
      muscles = muscles.split(',').filter { it.isNotBlank() },
      secondaryMuscles = secondaryMuscles.split(',').filter { it.isNotBlank() },
      level = level,
      rank = rank,
      timed = timed,
      aliases = aliases,
      instructions = instructions.split('\n').filter { it.isNotBlank() },
      custom = custom,
    )

  companion object {
    fun from(exercise: Exercise) =
      ExerciseEntity(
        id = exercise.id,
        name = exercise.name,
        kind = exercise.kind,
        pattern = exercise.pattern,
        gear = exercise.gear,
        muscles = exercise.muscles.joinToString(","),
        secondaryMuscles = exercise.secondaryMuscles.joinToString(","),
        level = exercise.level,
        rank = exercise.rank,
        timed = exercise.timed,
        aliases = exercise.aliases,
        instructions = exercise.instructions.joinToString("\n"),
        custom = exercise.custom,
      )
  }
}

/** A training plan. Old plans are kept, inactive, so past workouts still know what they were. */
@Entity(tableName = "plan")
data class PlanEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val name: String,
  val note: String?,
  val active: Boolean,
  val createdAt: Instant,
)

@Entity(
  tableName = "plan_day",
  foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = ForeignKey.CASCADE)],
  indices = [Index("planId")],
)
data class PlanDayEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val planId: Long, val position: Int, val name: String)

@Entity(
  tableName = "plan_slot",
  foreignKeys = [ForeignKey(entity = PlanDayEntity::class, parentColumns = ["id"], childColumns = ["dayId"], onDelete = ForeignKey.CASCADE)],
  indices = [Index("dayId")],
)
data class PlanSlotEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val dayId: Long,
  val position: Int,
  val pattern: MovementPattern,
  val sets: Int,
  val repMin: Int,
  val repMax: Int,
  val holdSeconds: Int,
  val restSeconds: Int,
  val gymExerciseId: String?,
  val homeExerciseId: String?,
)

data class PlanDayWithSlots(
  @Embedded val day: PlanDayEntity,
  @Relation(parentColumns = ["id"], entityColumns = ["dayId"]) val slots: List<PlanSlotEntity>,
)

data class PlanWithDays(
  @Embedded val plan: PlanEntity,
  @Relation(entity = PlanDayEntity::class, parentColumns = ["id"], entityColumns = ["planId"]) val days: List<PlanDayWithSlots>,
)

/** One workout. [finishedAt] is null while it is in progress. */
@Entity(tableName = "workout_session", indices = [Index("date"), Index("planDayId")])
data class WorkoutSessionEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val date: LocalDate,
  val name: String,
  val place: Place,
  /** Deliberately not a foreign key: the workout outlives the plan it came from. */
  val planDayId: Long?,
  val startedAt: Instant,
  val finishedAt: Instant?,
  val source: EntrySource,
)

/** One exercise within a workout, with what was planned for it. */
@Entity(
  tableName = "workout_item",
  foreignKeys =
    [ForeignKey(entity = WorkoutSessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
  indices = [Index("sessionId"), Index("exerciseId")],
)
data class WorkoutItemEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val sessionId: Long,
  val position: Int,
  val exerciseId: String,
  val planSlotId: Long?,
  val sets: Int,
  val repMin: Int,
  val repMax: Int,
  val holdSeconds: Int,
  val restSeconds: Int,
)

/** One completed set. */
@Entity(
  tableName = "workout_set",
  foreignKeys = [ForeignKey(entity = WorkoutItemEntity::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.CASCADE)],
  indices = [Index("itemId")],
)
data class WorkoutSetEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val itemId: Long,
  val position: Int,
  val reps: Int?,
  val weightKg: Double?,
  val seconds: Int?,
  val completedAt: Instant,
)

data class ItemWithSets(
  @Embedded val item: WorkoutItemEntity,
  @Relation(parentColumns = ["id"], entityColumns = ["itemId"]) val sets: List<WorkoutSetEntity>,
)

data class SessionWithItems(
  @Embedded val session: WorkoutSessionEntity,
  @Relation(entity = WorkoutItemEntity::class, parentColumns = ["id"], entityColumns = ["sessionId"]) val items: List<ItemWithSets>,
)

/** An exercise as it was done in one earlier workout. */
data class ItemHistory(
  @Embedded val item: WorkoutItemEntity,
  val sessionDate: LocalDate,
  @Relation(parentColumns = ["id"], entityColumns = ["itemId"]) val sets: List<WorkoutSetEntity>,
)
