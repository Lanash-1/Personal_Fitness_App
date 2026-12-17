package com.bodyfitness.app.feature.coach

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTest {

  @Test
  fun `every recogniser error is put in words the user can act on`() {
    assertEquals("I did not catch that. Tap the microphone to try again.", Voice.problem(SpeechRecognizer.ERROR_NO_MATCH))
    assertEquals(Voice.problem(SpeechRecognizer.ERROR_NO_MATCH), Voice.problem(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
    assertEquals(Voice.NEEDS_MICROPHONE, Voice.problem(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS))
    for (offline in listOf(SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER, 11)) {
      assertEquals("Your phone's voice service cannot be reached right now. You can type instead.", Voice.problem(offline))
    }
    for (language in listOf(12, 13)) assertTrue(Voice.problem(language)!!.contains("language"))
    // Codes added by later Android versions still get an answer.
    assertEquals("Voice typing did not work this time. You can type instead.", Voice.problem(99))
  }

  @Test
  fun `stopping it yourself is not reported as a problem`() {
    assertNull(Voice.problem(SpeechRecognizer.ERROR_CLIENT))
  }
}
