package com.bodyfitness.app.feature.progress

import com.bodyfitness.app.data.BodyRepository
import com.bodyfitness.app.data.InvalidEntryException
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.feature.common.example
import com.bodyfitness.app.feature.profile.ProfileDraft
import java.time.LocalDate
import javax.inject.Inject

/** Turns what was typed into a saved measurement, or into the reason it could not be saved. */
class MeasurementEntry @Inject constructor(private val body: BodyRepository) {

  /** @return null if it was saved, otherwise a message to show under the field. */
  suspend fun save(type: MetricType, text: String, date: LocalDate): String? {
    val value = ProfileDraft.parseNumber(text) ?: return "Enter a number in ${type.unit}, for example ${type.example}."
    return try {
      body.log(type, value, date)
      null
    } catch (invalid: InvalidEntryException) {
      invalid.message ?: "That could not be saved."
    }
  }
}
