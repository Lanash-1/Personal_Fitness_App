package com.bodyfitness.app.feature.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.theme.BodyFitnessTheme

/**
 * What this app does with Health Connect data. Health Connect opens this from the link on its
 * permission screen, so it must stand on its own and say the same as the privacy policy.
 */
class HealthRationaleActivity : ComponentActivity() {
  @OptIn(ExperimentalMaterial3Api::class)
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      BodyFitnessTheme {
        Scaffold(topBar = { TopAppBar(title = { Text("Your health data") }, actions = { TextButton(onClick = { finish() }) { Text("Close") } }) }) { padding ->
          Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((title, text) in SECTIONS) {
              Text(title, style = MaterialTheme.typography.titleMedium)
              Text(text, style = MaterialTheme.typography.bodyMedium)
            }
          }
        }
      }
    }
  }

  private companion object {
    val SECTIONS =
      listOf(
        "What is read" to
          "Steps, sleep, resting heart rate, exercise sessions, active calories and body weight, for the last 30 days and from then on. Only the kinds you allow are read.",
        "What it is used for" to
          "To show your activity next to your training and food, to keep your weight chart complete when a scale or another app records a weigh-in, and so your coach can take your activity and sleep into account.",
        "Where it goes" to
          "Nowhere. The data is copied into this app's storage on this phone. The coach is a model that runs on this phone. Nothing is sent to a server, shared or sold.",
        "What is written" to "Nothing. This app does not add to or change your Health Connect data.",
        "Changing your mind" to
          "You can withdraw any permission in Health Connect at any time. The copy in this app is removed when you disconnect in Settings, or when you uninstall the app.",
      )
  }
}
