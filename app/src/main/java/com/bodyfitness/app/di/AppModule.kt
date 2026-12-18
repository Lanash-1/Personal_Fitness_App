package com.bodyfitness.app.di

import com.bodyfitness.app.coach.CoachTool
import com.bodyfitness.app.coach.tools.CreatePlanTool
import com.bodyfitness.app.coach.tools.FoodInfoTool
import com.bodyfitness.app.coach.tools.RememberTool
import com.bodyfitness.app.coach.tools.SetGoalTool
import com.bodyfitness.app.coach.tools.SetReminderTool
import com.bodyfitness.app.coach.tools.LogFoodTool
import com.bodyfitness.app.coach.tools.LogSetsTool
import com.bodyfitness.app.coach.tools.LogWeightTool
import com.bodyfitness.app.coach.tools.NowTool
import com.bodyfitness.app.coach.tools.PlanTool
import com.bodyfitness.app.coach.tools.SearchExerciseTool
import com.bodyfitness.app.coach.tools.SummaryTool
import com.bodyfitness.app.coach.tools.WorkoutHistoryTool
import com.bodyfitness.app.data.IntakeSource
import com.bodyfitness.app.data.NutritionRepository
import com.bodyfitness.app.data.PlanKeeper
import com.bodyfitness.app.data.ReminderAlarms
import com.bodyfitness.app.notifications.AlarmReminderAlarms
import com.bodyfitness.app.notifications.NotificationGate
import com.bodyfitness.app.notifications.ReminderNotifier
import com.bodyfitness.app.data.TrainingBriefSource
import com.bodyfitness.app.data.TrainingRepository
import com.bodyfitness.app.data.UserSnapshotSource
import com.bodyfitness.app.data.UserStateRepository
import com.bodyfitness.app.llm.LiteRtLmEngine
import com.bodyfitness.app.llm.LlmEngine
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.time.Clock
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.bodyfitness.app.data.ActivitySource
import com.bodyfitness.app.data.HealthRepository
import com.bodyfitness.app.data.ProgressRepository
import com.bodyfitness.app.data.ProgressSource
import com.bodyfitness.app.coach.tools.LogMeasurementTool
import com.bodyfitness.app.data.health.HealthConnectSource
import com.bodyfitness.app.data.health.HealthSource
import com.bodyfitness.app.data.FreeWebSearch
import com.bodyfitness.app.data.HttpWebPages
import com.bodyfitness.app.data.WebPages
import com.bodyfitness.app.data.WebSearch

/** A scope that lives as long as the process, for work that must outlive a screen. */
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class ApplicationScope

/** The dispatcher for CPU-bound and blocking coach work; swapped for a test dispatcher in tests. */
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class WorkDispatcher

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {

  @Binds @Singleton abstract fun bindLlmEngine(impl: LiteRtLmEngine): LlmEngine

  @Binds abstract fun bindUserSnapshotSource(impl: UserStateRepository): UserSnapshotSource

  @Binds abstract fun bindTrainingBriefSource(impl: TrainingRepository): TrainingBriefSource

  @Binds abstract fun bindPlanKeeper(impl: TrainingRepository): PlanKeeper

  @Binds abstract fun bindIntakeSource(impl: NutritionRepository): IntakeSource

  @Binds abstract fun bindHealthSource(impl: HealthConnectSource): HealthSource

  @Binds abstract fun bindActivitySource(impl: HealthRepository): ActivitySource

  @Binds abstract fun bindProgressSource(impl: ProgressRepository): ProgressSource

  @Binds abstract fun bindReminderAlarms(impl: AlarmReminderAlarms): ReminderAlarms

  @Binds abstract fun bindNotificationGate(impl: ReminderNotifier): NotificationGate

  @Binds abstract fun bindWebSearch(impl: FreeWebSearch): WebSearch

  @Binds abstract fun bindWebPages(impl: HttpWebPages): WebPages

  companion object {
    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides @WorkDispatcher fun provideWorkDispatcher(): CoroutineDispatcher = Dispatchers.Default

    @Provides fun provideClock(): Clock = Clock.systemDefaultZone()
  }
}

/** Every tool the coach can use. Add a binding here to give the coach a new ability. */
@Module
@InstallIn(SingletonComponent::class)
abstract class CoachToolsModule {
  @Binds @IntoSet abstract fun bindNowTool(tool: NowTool): CoachTool

  @Binds @IntoSet abstract fun bindSummaryTool(tool: SummaryTool): CoachTool

  @Binds @IntoSet abstract fun bindLogWeightTool(tool: LogWeightTool): CoachTool

  @Binds @IntoSet abstract fun bindLogMeasurementTool(tool: LogMeasurementTool): CoachTool

  @Binds @IntoSet abstract fun bindLogSetsTool(tool: LogSetsTool): CoachTool

  @Binds @IntoSet abstract fun bindPlanTool(tool: PlanTool): CoachTool

  @Binds @IntoSet abstract fun bindWorkoutHistoryTool(tool: WorkoutHistoryTool): CoachTool

  @Binds @IntoSet abstract fun bindSearchExerciseTool(tool: SearchExerciseTool): CoachTool

  @Binds @IntoSet abstract fun bindLogFoodTool(tool: LogFoodTool): CoachTool

  @Binds @IntoSet abstract fun bindFoodInfoTool(tool: FoodInfoTool): CoachTool

  @Binds @IntoSet abstract fun bindRememberTool(tool: RememberTool): CoachTool

  @Binds @IntoSet abstract fun bindCreatePlanTool(tool: CreatePlanTool): CoachTool

  @Binds @IntoSet abstract fun bindSetGoalTool(tool: SetGoalTool): CoachTool

  @Binds @IntoSet abstract fun bindSetReminderTool(tool: SetReminderTool): CoachTool
}
