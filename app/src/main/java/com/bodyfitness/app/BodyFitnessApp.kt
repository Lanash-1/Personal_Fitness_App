package com.bodyfitness.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.bodyfitness.app.data.ExerciseRepository
import com.bodyfitness.app.data.FoodRepository
import com.bodyfitness.app.data.ReminderRepository
import com.bodyfitness.app.di.ApplicationScope
import com.bodyfitness.app.llm.LlmController
import com.bodyfitness.app.widget.TodayWidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@HiltAndroidApp
class BodyFitnessApp : Application(), Configuration.Provider {

  @Inject lateinit var workerFactory: HiltWorkerFactory
  @Inject lateinit var llmController: LlmController
  @Inject lateinit var exercises: ExerciseRepository
  @Inject lateinit var foods: FoodRepository
  @Inject lateinit var reminders: ReminderRepository
  @Inject lateinit var widgets: TodayWidgetUpdater
  @Inject @ApplicationScope lateinit var appScope: CoroutineScope

  override val workManagerConfiguration: Configuration
    get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

  override fun onCreate() {
    super.onCreate()
    llmController.attach()
    // Reads the exercise and food lists ahead of time (and loads them into the database on
    // first run), so the first plan or search does not wait for them.
    appScope.launch {
      exercises.index()
      foods.index()
    }
    // Alarms are lost when the app is force-stopped or restored from a backup; this is cheap.
    appScope.launch { reminders.rearm() }
    widgets.start()
  }
}
