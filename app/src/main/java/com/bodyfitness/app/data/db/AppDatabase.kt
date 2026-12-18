package com.bodyfitness.app.data.db

import androidx.room3.AutoMigration
import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.RoomDatabase

/**
 * Everything the user logs. When a table or column changes, raise [version] and add an
 * `AutoMigration`: the user's history must survive every update.
 */
@Database(
  entities =
    [
      ProfileEntity::class,
      BodyMetricEntity::class,
      MetaEntity::class,
      ExerciseEntity::class,
      PlanEntity::class,
      PlanDayEntity::class,
      PlanSlotEntity::class,
      WorkoutSessionEntity::class,
      WorkoutItemEntity::class,
      WorkoutSetEntity::class,
      FoodEntity::class,
      MealEntryEntity::class,
      DailyHealthEntity::class,
      ChatMessageEntity::class,
      ActionLogEntity::class,
      CoachNoteEntity::class,
      ReminderEntity::class,
    ],
  version = AppDatabase.VERSION,
  exportSchema = true,
  autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8)],
)
@ColumnTypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
  abstract fun profileDao(): ProfileDao

  abstract fun bodyMetricDao(): BodyMetricDao

  abstract fun metaDao(): MetaDao

  abstract fun exerciseDao(): ExerciseDao

  abstract fun planDao(): PlanDao

  abstract fun workoutDao(): WorkoutDao

  abstract fun foodDao(): FoodDao

  abstract fun mealDao(): MealDao

  abstract fun dailyHealthDao(): DailyHealthDao

  abstract fun chatDao(): ChatDao

  abstract fun actionLogDao(): ActionLogDao

  abstract fun coachNoteDao(): CoachNoteDao

  abstract fun reminderDao(): ReminderDao

  companion object {
    const val FILE_NAME = "bodyfitness.db"
    const val VERSION = 8
  }
}
