package com.bodyfitness.app.data

import com.bodyfitness.app.domain.NutritionCalculator
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.Targets
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** The user as the app currently understands them: who they are, where they stand, what to aim for. */
data class UserSnapshot(
  val profile: Profile,
  val weight: WeightEntry?,
  val startWeight: WeightEntry?,
  /** Null only if no weight has ever been recorded. */
  val targets: Targets?,
) {
  /** Weight change since the first weigh-in; null until there are two different days to compare. */
  val changeKg: Double?
    get() = if (weight != null && startWeight != null && weight.date != startWeight.date) weight.kg - startWeight.kg else null
}

/** Read access to the current [UserSnapshot]; lets the coach be tested without a database. */
fun interface UserSnapshotSource {
  /** Null until the user has completed onboarding. */
  suspend fun current(): UserSnapshot?
}

@Singleton
class UserStateRepository
@Inject
constructor(private val profiles: ProfileRepository, private val body: BodyRepository, private val clock: Clock) :
  UserSnapshotSource {

  val snapshot: Flow<UserSnapshot?> =
    combine(profiles.profile, body.latestWeight, body.firstWeight) { profile, weight, first ->
      profile?.let { build(it, weight, first) }
    }

  override suspend fun current(): UserSnapshot? =
    profiles.current()?.let { build(it, body.latestWeight(), body.firstWeight()) }

  private fun build(profile: Profile, weight: WeightEntry?, first: WeightEntry?) =
    UserSnapshot(
      profile = profile,
      weight = weight,
      startWeight = first,
      targets = weight?.let { NutritionCalculator.targets(profile, it.kg, LocalDate.now(clock)) },
    )
}
