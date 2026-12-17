package com.bodyfitness.app.di

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.bodyfitness.app.data.backup.BackupFiles
import com.bodyfitness.app.data.db.ActionLogDao
import com.bodyfitness.app.data.db.AppDatabase
import com.bodyfitness.app.data.db.ChatDao
import com.bodyfitness.app.data.db.CoachNoteDao
import com.bodyfitness.app.data.db.BodyMetricDao
import com.bodyfitness.app.data.db.DailyHealthDao
import com.bodyfitness.app.data.db.ExerciseDao
import com.bodyfitness.app.data.db.FoodDao
import com.bodyfitness.app.data.db.MealDao
import com.bodyfitness.app.data.db.MetaDao
import com.bodyfitness.app.data.db.PlanDao
import com.bodyfitness.app.data.db.ReminderDao
import com.bodyfitness.app.data.db.WorkoutDao
import com.bodyfitness.app.data.seed.ExerciseSeed
import com.bodyfitness.app.data.seed.ExerciseSeedSource
import com.bodyfitness.app.data.seed.FoodSeed
import com.bodyfitness.app.data.seed.FoodSeedSource
import com.bodyfitness.app.data.db.ProfileDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

  @Provides
  @Singleton
  fun provideDatabase(@ApplicationContext context: Context): AppDatabase {
    // A backup the user chose to restore takes the database's place here, before it is opened.
    BackupFiles.applyPendingRestore(context)
    return Room.databaseBuilder<AppDatabase>(context, AppDatabase.FILE_NAME)
      .setDriver(BundledSQLiteDriver())
      .setQueryCoroutineContext(Dispatchers.IO)
      .build()
  }

  @Provides fun provideProfileDao(database: AppDatabase): ProfileDao = database.profileDao()

  @Provides fun provideBodyMetricDao(database: AppDatabase): BodyMetricDao = database.bodyMetricDao()

  @Provides fun provideMetaDao(database: AppDatabase): MetaDao = database.metaDao()

  @Provides fun provideExerciseDao(database: AppDatabase): ExerciseDao = database.exerciseDao()

  @Provides fun providePlanDao(database: AppDatabase): PlanDao = database.planDao()

  @Provides fun provideWorkoutDao(database: AppDatabase): WorkoutDao = database.workoutDao()

  @Provides fun provideFoodDao(database: AppDatabase): FoodDao = database.foodDao()

  @Provides fun provideMealDao(database: AppDatabase): MealDao = database.mealDao()

  @Provides fun provideDailyHealthDao(database: AppDatabase): DailyHealthDao = database.dailyHealthDao()

  @Provides fun provideChatDao(database: AppDatabase): ChatDao = database.chatDao()

  @Provides fun provideActionLogDao(database: AppDatabase): ActionLogDao = database.actionLogDao()

  @Provides fun provideCoachNoteDao(database: AppDatabase): CoachNoteDao = database.coachNoteDao()

  @Provides fun provideReminderDao(database: AppDatabase): ReminderDao = database.reminderDao()

  /** The food list shipped with the app, read from its assets. */
  @Provides
  fun provideFoodSeedSource(@ApplicationContext context: Context): FoodSeedSource = FoodSeedSource {
    context.assets.open(FoodSeed.ASSET_PATH).bufferedReader().use { it.readText() }
  }

  /** The exercise list shipped with the app, read from its assets. */
  @Provides
  fun provideExerciseSeedSource(@ApplicationContext context: Context): ExerciseSeedSource = ExerciseSeedSource {
    context.assets.open(ExerciseSeed.ASSET_PATH).bufferedReader().use { it.readText() }
  }
}
