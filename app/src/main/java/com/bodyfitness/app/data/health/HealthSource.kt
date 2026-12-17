package com.bodyfitness.app.data.health

import com.bodyfitness.app.domain.DayActivity
import com.bodyfitness.app.domain.Reading
import java.time.LocalDate

enum class HealthAvailability {
  AVAILABLE,
  /** Health Connect is there but too old to talk to. */
  NEEDS_UPDATE,
  /** This phone cannot run Health Connect. */
  UNAVAILABLE,
}

/**
 * Where steps, sleep and the like come from. Health Connect on a phone, a fake in tests.
 * Implementations may throw from the suspending calls when access was withdrawn or the
 * service is unreachable; callers treat that as "nothing new", not as a crash.
 */
interface HealthSource {
  fun availability(): HealthAvailability

  /** Everything this app would like to read. The user may grant any part of it. */
  val permissions: Set<String>

  /** The part of [permissions] the user has granted. */
  suspend fun granted(): Set<String>

  /** Gives back every permission, so nothing more can be read until the user connects again. */
  suspend fun revokeAll()

  /** One entry per day from [from] to [to] that has anything recorded. */
  suspend fun days(from: LocalDate, to: LocalDate): List<DayActivity>

  /** Weigh-ins other apps and devices recorded, one per day (the last of the day), oldest first. */
  suspend fun weights(from: LocalDate, to: LocalDate): List<Reading>
}
