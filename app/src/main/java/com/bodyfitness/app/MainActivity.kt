package com.bodyfitness.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.bodyfitness.app.core.LaunchRequests
import com.bodyfitness.app.theme.BodyFitnessTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

  @Inject lateinit var launches: LaunchRequests

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    // Only on a fresh start: after a rotation the same intent is handed in again.
    if (savedInstanceState == null) launches.post(intent)
    enableEdgeToEdge()
    setContent {
      BodyFitnessTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { AppRoot() }
      }
    }
  }

  /** A reminder or the widget was tapped while the app was already open. */
  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    launches.post(intent)
  }
}
