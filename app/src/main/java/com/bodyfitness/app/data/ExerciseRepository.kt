package com.bodyfitness.app.data

import com.bodyfitness.app.data.db.ExerciseDao
import com.bodyfitness.app.data.db.ExerciseEntity
import com.bodyfitness.app.data.db.MetaDao
import com.bodyfitness.app.data.db.MetaEntity
import com.bodyfitness.app.data.seed.ExerciseSeed
import com.bodyfitness.app.data.seed.ExerciseSeedSource
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.ExerciseIndex
import com.bodyfitness.app.domain.ExerciseKind
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The exercise catalogue. It lives in the database (so the user's own exercises and their
 * history sit beside it) and is held in memory once read, because every screen and the coach
 * look exercises up constantly and the whole list is about a megabyte.
 */
@Singleton
class ExerciseRepository
@Inject
constructor(private val dao: ExerciseDao, private val meta: MetaDao, private val seedSource: ExerciseSeedSource) {

  private val mutex = Mutex()
  @Volatile private var cached: ExerciseIndex? = null

  /** The catalogue, loading the bundled list into the database first if it is missing or outdated. */
  suspend fun index(): ExerciseIndex =
    cached
      ?: mutex.withLock {
        cached
          ?: run {
            importSeedIfNeeded()
            ExerciseIndex(dao.all().map { it.toDomain() }.sortedBy { it.name }).also { cached = it }
          }
      }

  suspend fun byId(id: String): Exercise? = index()[id]

  /** The exercise for [id], or a stand-in carrying the id, so old history never fails to show. */
  suspend fun byIdOrPlaceholder(id: String): Exercise =
    byId(id) ?: Exercise(id = id, name = id.replace('_', ' '), kind = ExerciseKind.STRENGTH, pattern = null, gear = emptySet(), muscles = emptyList())

  private suspend fun importSeedIfNeeded() {
    val loaded = meta.get(SEED_VERSION_KEY)?.toIntOrNull()
    // Parsing is skipped on every normal start: the version check below needs the file, so the
    // common case is decided from the row count and the remembered version alone.
    if (loaded != null && loaded >= CURRENT_SEED_VERSION && dao.seededCount() > 0) return
    val seed = withContext(Dispatchers.IO) { ExerciseSeed.parse(seedSource.read()) }
    dao.putAll(seed.exercises.map(ExerciseEntity::from))
    meta.put(MetaEntity(SEED_VERSION_KEY, seed.version.toString()))
  }

  companion object {
    private const val SEED_VERSION_KEY = "exercise_seed_version"

    /** Must match SEED_VERSION in tools/build_exercise_seed.py; a unit test checks that it does. */
    const val CURRENT_SEED_VERSION = 1
  }
}
