package com.bodyfitness.app.data.db

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Equipment
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.Sex
import com.bodyfitness.app.domain.TrainingPlace
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** The user's profile. The app has one user, so the table has at most one row. */
@Entity(tableName = "profile")
data class ProfileEntity(
  @PrimaryKey val id: Int = SINGLE_ID,
  val name: String,
  val sex: Sex,
  val birthYear: Int,
  val heightCm: Double,
  val goal: Goal,
  val pace: Pace,
  val activity: ActivityLevel,
  val experience: Experience,
  val trainingDays: Int,
  val sessionMinutes: Int,
  val place: TrainingPlace,
  val homeEquipment: Set<Equipment>,
  val diet: Diet,
  val createdAt: Instant,
  val updatedAt: Instant,
) {
  fun toDomain() =
    Profile(
      name = name,
      sex = sex,
      birthYear = birthYear,
      heightCm = heightCm,
      goal = goal,
      pace = pace,
      activity = activity,
      experience = experience,
      trainingDays = trainingDays,
      sessionMinutes = sessionMinutes,
      place = place,
      homeEquipment = homeEquipment,
      diet = diet,
    )

  companion object {
    const val SINGLE_ID = 1

    fun from(profile: Profile, createdAt: Instant, updatedAt: Instant) =
      ProfileEntity(
        name = profile.name,
        sex = profile.sex,
        birthYear = profile.birthYear,
        heightCm = profile.heightCm,
        goal = profile.goal,
        pace = profile.pace,
        activity = profile.activity,
        experience = profile.experience,
        trainingDays = profile.trainingDays,
        sessionMinutes = profile.sessionMinutes,
        place = profile.place,
        homeEquipment = profile.homeEquipment,
        diet = profile.diet,
        createdAt = createdAt,
        updatedAt = updatedAt,
      )
  }
}

@Dao
interface ProfileDao {
  @Query("SELECT * FROM profile WHERE id = ${ProfileEntity.SINGLE_ID}") fun observe(): Flow<ProfileEntity?>

  @Query("SELECT * FROM profile WHERE id = ${ProfileEntity.SINGLE_ID}") suspend fun get(): ProfileEntity?

  @Upsert suspend fun put(profile: ProfileEntity)
}
