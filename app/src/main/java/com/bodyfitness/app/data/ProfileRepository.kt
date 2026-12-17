package com.bodyfitness.app.data

import com.bodyfitness.app.data.db.ProfileDao
import com.bodyfitness.app.data.db.ProfileEntity
import com.bodyfitness.app.domain.Profile
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class ProfileRepository @Inject constructor(private val dao: ProfileDao, private val clock: Clock) {

  /** Null until onboarding has been completed. */
  val profile: Flow<Profile?> = dao.observe().map { it?.toDomain() }

  suspend fun current(): Profile? = dao.get()?.toDomain()

  suspend fun save(profile: Profile) {
    val now = clock.instant()
    dao.put(ProfileEntity.from(profile, createdAt = dao.get()?.createdAt ?: now, updatedAt = now))
  }
}
