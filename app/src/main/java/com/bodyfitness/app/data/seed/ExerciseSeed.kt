package com.bodyfitness.app.data.seed

import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.ExerciseKind
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Gear
import com.bodyfitness.app.domain.MovementPattern
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Supplies the text of the bundled exercise list; a seam so tests need no Android assets. */
fun interface ExerciseSeedSource {
  fun read(): String
}

/**
 * The exercise list shipped with the app (`assets/seed/exercises.json`), produced by
 * `tools/build_exercise_seed.py`. [version] goes up whenever that file changes, which is what
 * tells an installed app to load it again.
 */
class ExerciseSeed(val version: Int, val exercises: List<Exercise>) {

  @Serializable private class File(val version: Int, val exercises: List<Row>)

  @Serializable
  private class Row(
    val id: String,
    val name: String,
    val kind: ExerciseKind,
    val pattern: MovementPattern? = null,
    val gear: List<Gear> = emptyList(),
    val muscles: List<String> = emptyList(),
    val also: List<String> = emptyList(),
    val level: Experience = Experience.BEGINNER,
    val rank: Int? = null,
    val timed: Boolean = false,
    val aka: String = "",
    val how: List<String> = emptyList(),
  )

  companion object {
    const val ASSET_PATH = "seed/exercises.json"

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): ExerciseSeed {
      val file = json.decodeFromString<File>(text)
      return ExerciseSeed(
        file.version,
        file.exercises.map {
          Exercise(
            id = it.id,
            name = it.name,
            kind = it.kind,
            pattern = it.pattern,
            gear = it.gear.toSet(),
            muscles = it.muscles,
            secondaryMuscles = it.also,
            level = it.level,
            rank = it.rank,
            timed = it.timed,
            aliases = it.aka,
            instructions = it.how,
          )
        },
      )
    }
  }
}
