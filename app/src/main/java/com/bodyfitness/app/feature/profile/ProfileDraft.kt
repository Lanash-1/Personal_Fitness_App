package com.bodyfitness.app.feature.profile

import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Equipment
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.Sex
import com.bodyfitness.app.domain.TrainingPlace
import com.bodyfitness.app.feature.common.formatDecimal
import java.time.LocalDate
import kotlinx.serialization.Serializable

/**
 * A profile while it is being filled in: numbers are still the text the user typed and choices
 * may be unmade. [toProfile] yields a real [Profile] once everything is valid.
 */
@Serializable
data class ProfileDraft(
  val name: String = "",
  val sex: Sex? = null,
  val age: String = "",
  val heightCm: String = "",
  val weightKg: String = "",
  val goal: Goal? = null,
  val pace: Pace = Pace.STEADY,
  val activity: ActivityLevel? = null,
  val experience: Experience? = null,
  val trainingDays: Int = 3,
  val sessionMinutes: Int = 45,
  val place: TrainingPlace? = null,
  val homeEquipment: Set<Equipment> = emptySet(),
  val diet: Diet? = null,
) {
  val ageValue: Int?
    get() = age.trim().toIntOrNull()?.takeIf { it in Profile.AGE_RANGE }

  val heightValue: Double?
    get() = parseNumber(heightCm)?.takeIf { it in Profile.HEIGHT_CM_RANGE }

  val weightValue: Double?
    get() = parseNumber(weightKg)?.takeIf { it in Profile.WEIGHT_KG_RANGE }

  /** Messages appear only once something has been typed, never on an untouched field. */
  val ageError: String?
    get() = "Enter an age from ${Profile.AGE_RANGE.first} to ${Profile.AGE_RANGE.last}".takeIf { age.isNotBlank() && ageValue == null }

  val heightError: String?
    get() =
      "Enter a height from ${Profile.HEIGHT_CM_RANGE.start.toInt()} to ${Profile.HEIGHT_CM_RANGE.endInclusive.toInt()} cm"
        .takeIf { heightCm.isNotBlank() && heightValue == null }

  val weightError: String?
    get() =
      "Enter a weight from ${Profile.WEIGHT_KG_RANGE.start.toInt()} to ${Profile.WEIGHT_KG_RANGE.endInclusive.toInt()} kg"
        .takeIf { weightKg.isNotBlank() && weightValue == null }

  /** @param needWeight false when editing an existing profile, where weight is logged separately. */
  fun aboutComplete(needWeight: Boolean): Boolean =
    sex != null && ageValue != null && heightValue != null && (!needWeight || weightValue != null)

  val goalComplete: Boolean
    get() = goal != null && activity != null

  val trainingComplete: Boolean
    get() = experience != null && place != null

  val foodComplete: Boolean
    get() = diet != null

  fun toProfile(today: LocalDate): Profile? {
    return Profile(
      name = name.trim(),
      sex = sex ?: return null,
      birthYear = today.year - (ageValue ?: return null),
      heightCm = heightValue ?: return null,
      goal = goal ?: return null,
      pace = pace,
      activity = activity ?: return null,
      experience = experience ?: return null,
      trainingDays = trainingDays.coerceIn(Profile.TRAINING_DAYS_RANGE),
      sessionMinutes = sessionMinutes,
      place = place ?: return null,
      // Equipment only matters for training at home.
      homeEquipment = if (place == TrainingPlace.GYM) emptySet() else homeEquipment,
      diet = diet ?: return null,
    )
  }

  companion object {
    fun from(profile: Profile, today: LocalDate) =
      ProfileDraft(
        name = profile.name,
        sex = profile.sex,
        age = profile.age(today).toString(),
        heightCm = formatDecimal(profile.heightCm),
        goal = profile.goal,
        pace = profile.pace,
        activity = profile.activity,
        experience = profile.experience,
        trainingDays = profile.trainingDays,
        sessionMinutes = profile.sessionMinutes,
        place = profile.place,
        homeEquipment = profile.homeEquipment,
        diet = profile.diet,
      )

    /** Accepts both "72.5" and "72,5", as number keyboards differ by locale. */
    fun parseNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
  }
}
