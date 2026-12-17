package com.bodyfitness.app.feature.settings

import androidx.lifecycle.ViewModel
import com.bodyfitness.app.widget.TodayWidgetUpdater
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(private val widgets: TodayWidgetUpdater) : ViewModel() {

  /** Asks the home screen to add the Today widget. False if this home screen cannot be asked. */
  fun addWidget(): Boolean = widgets.requestAdd()
}
