package com.bodyfitness.app.data

import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.ItemWithSets
import com.bodyfitness.app.data.db.PlanDao
import com.bodyfitness.app.data.db.PlanEntity
import com.bodyfitness.app.data.db.PlanSlotEntity
import com.bodyfitness.app.data.db.PlanWithDays
import com.bodyfitness.app.data.db.SessionWithItems
import com.bodyfitness.app.data.db.WorkoutDao
import com.bodyfitness.app.data.db.WorkoutItemEntity
import com.bodyfitness.app.data.db.WorkoutSessionEntity
import com.bodyfitness.app.data.db.WorkoutSetEntity
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.LoggedSet
import com.bodyfitness.app.domain.PastWorkout
import com.bodyfitness.app.domain.Place
import com.bodyfitness.app.domain.Plan
import com.bodyfitness.app.domain.PlanDay
import com.bodyfitness.app.domain.PlanGenerator
import com.bodyfitness.app.domain.PlanSpec
import com.bodyfitness.app.domain.PlanSlot
import com.bodyfitness.app.domain.Prescription
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.ProgressionEngine
import com.bodyfitness.app.domain.SetLimits
import com.bodyfitness.app.domain.SetResult
import com.bodyfitness.app.domain.Suggestion
import com.bodyfitness.app.domain.WorkoutItem
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.domain.defaultRestSeconds
import com.bodyfitness.app.domain.defaultTarget
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** The user's training in a few facts, for the coach to start every conversation with. */
data class TrainingBrief(
  val planName: String,
  val nextWorkout: String?,
  val nextExercises: List<String>,
  val lastWorkout: String?,
  val lastWorkoutDate: LocalDate?,
  val inProgress: String?,
)

/** Read access to the current [TrainingBrief]; lets the coach be tested without a database. */
fun interface TrainingBriefSource {
  /** Null until the user has a training plan. */
  suspend fun brief(): TrainingBrief?
}

/** The result of logging sets outside the workout screen. */
data class LoggedSets(
  val session: WorkoutSession,
  val exercise: Exercise,
  val added: Int,
  /** Sets of this exercise in the workout after logging. */
  val totalSets: Int,
  /** True if a workout had to be created to hold them. */
  val newWorkout: Boolean,
  /** The sets that were added, for taking them back. */
  val setIds: List<Long> = emptyList(),
  /** The exercise entry they were added to, and whether it was created for them. */
  val itemId: Long = 0,
  val newItem: Boolean = false,
)

/** Making and replacing the training plan; lets the coach's plan tool be tested without a database. */
interface PlanKeeper {
  suspend fun plan(): Plan?

  /** What [createPlan] would make for [profile], without saving anything. */
  suspend fun draftPlan(profile: Profile): PlanSpec

  /** Builds a plan from [profile] and makes it the plan in use. Earlier plans are kept for history. */
  suspend fun createPlan(profile: Profile): Plan

  /** Puts an earlier plan back in use in place of the current one. False if it no longer exists. */
  suspend fun reactivate(planId: Long): Boolean

  /** Takes [planId] out of use without putting another in its place. */
  suspend fun retire(planId: Long)
}

/** Training plans and workouts: what is planned, what was done, and what to aim for next. */
@Singleton
class TrainingRepository
@Inject
constructor(
  private val plans: PlanDao,
  private val workouts: WorkoutDao,
  private val exercises: ExerciseRepository,
  private val clock: Clock,
) : TrainingBriefSource, PlanKeeper {

  val plan: Flow<Plan?> = plans.observeActive().map { it?.toPlan() }

  /** The workout to do next: the one after the last planned workout that was finished. */
  val nextDay: Flow<PlanDay?> = combine(plan, workouts.observeLastPlanned()) { plan, last -> plan?.dayAfter(last?.planDayId) }

  val inProgress: Flow<WorkoutSession?> = workouts.observeInProgress().map { it?.toSession() }

  override suspend fun plan(): Plan? = plans.active()?.toPlan()

  override suspend fun draftPlan(profile: Profile): PlanSpec = PlanGenerator.generate(profile, exercises.index().staples)

  override suspend fun reactivate(planId: Long): Boolean = plans.reactivate(planId)

  override suspend fun retire(planId: Long) = plans.setActive(planId, false)

  suspend fun nextDay(): PlanDay? = plan()?.dayAfter(workouts.lastPlanned()?.planDayId)

  suspend fun inProgress(): WorkoutSession? = workouts.inProgress()?.toSession()

  /** Finished workouts, most recent first. */
  fun finished(limit: Int): Flow<List<WorkoutSession>> = workouts.observeFinished(limit).map { list -> list.map { it.toSession() } }

  suspend fun finishedNow(limit: Int): List<WorkoutSession> = workouts.finished(limit).map { it.toSession() }

  fun session(id: Long): Flow<WorkoutSession?> = workouts.observe(id).map { it?.toSession() }

  override suspend fun createPlan(profile: Profile): Plan {
    val spec = draftPlan(profile)
    plans.activate(
      PlanEntity(name = spec.name, note = spec.note, active = true, createdAt = clock.instant()),
      spec.days.map { day ->
        day.name to
          day.slots.map { slot ->
            PlanSlotEntity(
              dayId = 0,
              position = 0,
              pattern = slot.pattern,
              sets = slot.sets,
              repMin = slot.repMin,
              repMax = slot.repMax,
              holdSeconds = slot.holdSeconds,
              restSeconds = slot.restSeconds,
              gymExerciseId = slot.gymExerciseId,
              homeExerciseId = slot.homeExerciseId,
            )
          }
      },
    )
    return checkNotNull(plan()) { "The plan that was just saved could not be read back" }
  }

  /**
   * Starts [day] in [place] and returns the workout's id. If a workout is already in progress
   * that one is returned instead: there is only ever one.
   */
  suspend fun start(day: PlanDay, place: Place): Long {
    tidyStale()
    workouts.inProgress()?.let { return it.session.id }
    val items =
      day.slotsFor(place).map { slot ->
        WorkoutItemEntity(
          sessionId = 0,
          position = 0,
          exerciseId = slot.exercise(place)!!.id,
          planSlotId = slot.id,
          sets = slot.target.sets,
          repMin = slot.target.repMin,
          repMax = slot.target.repMax,
          holdSeconds = slot.target.holdSeconds,
          restSeconds = slot.restSeconds,
        )
      }
    return workouts.create(newSession(day.name, place, day.id, LocalDate.now(clock), finished = false, EntrySource.MANUAL), items)
  }

  /** Starts a workout with no exercises, for training off-plan. */
  suspend fun startEmpty(place: Place): Long {
    tidyStale()
    workouts.inProgress()?.let { return it.session.id }
    return workouts.create(newSession(FREE_WORKOUT_NAME, place, null, LocalDate.now(clock), finished = false, EntrySource.MANUAL), emptyList())
  }

  suspend fun addExercise(sessionId: Long, exercise: Exercise): Long =
    workouts.insertItem(newItem(sessionId, workouts.lastItemPosition(sessionId) + 1, exercise))

  /**
   * Replaces the exercise of [itemId] with [exercise]. If the item came from the plan, the plan
   * uses the new exercise from now on too: a swap is nearly always a lasting preference. Sets
   * already logged stay with the old exercise, and the new one is added after it.
   */
  suspend fun swapExercise(itemId: Long, exercise: Exercise) {
    val current = workouts.itemWithSets(itemId) ?: return
    val session = workouts.get(current.item.sessionId)?.session ?: return
    if (current.sets.isEmpty()) {
      workouts.updateItem(current.item.copy(exerciseId = exercise.id))
    } else {
      workouts.insertItem(current.item.copy(id = 0, position = workouts.lastItemPosition(session.id) + 1, exerciseId = exercise.id, planSlotId = null))
    }
    val slot = current.item.planSlotId?.let { plans.slot(it) } ?: return
    plans.updateSlot(if (session.place == Place.GYM) slot.copy(gymExerciseId = exercise.id) else slot.copy(homeExerciseId = exercise.id))
  }

  suspend fun removeItem(itemId: Long) = workouts.deleteItem(itemId)

  /**
   * Records one set of [itemId].
   *
   * @throws InvalidEntryException if the numbers are missing or implausible.
   */
  suspend fun logSet(itemId: Long, reps: Int?, weightKg: Double?, seconds: Int?): Long {
    val item = workouts.item(itemId) ?: throw InvalidEntryException("That exercise is no longer part of the workout.")
    val set = checked(exercises.byIdOrPlaceholder(item.exerciseId), reps, weightKg, seconds)
    return workouts
      .appendSets(itemId, listOf(WorkoutSetEntity(itemId = itemId, position = 0, reps = set.reps, weightKg = set.weightKg, seconds = set.seconds, completedAt = clock.instant())))
      .single()
  }

  /** @throws InvalidEntryException if the numbers are missing or implausible. */
  suspend fun updateSet(setId: Long, reps: Int?, weightKg: Double?, seconds: Int?) {
    val existing = workouts.set(setId) ?: return
    val item = workouts.item(existing.itemId) ?: return
    val set = checked(exercises.byIdOrPlaceholder(item.exerciseId), reps, weightKg, seconds)
    workouts.updateSet(existing.copy(reps = set.reps, weightKg = set.weightKg, seconds = set.seconds))
  }

  suspend fun deleteSet(setId: Long) = workouts.deleteSet(setId)

  /**
   * Ends a workout. Exercises that were never started are dropped, and a workout with nothing
   * logged at all is removed.
   *
   * @return false if the workout was removed because it was empty.
   */
  suspend fun finish(sessionId: Long): Boolean {
    val session = workouts.get(sessionId) ?: return false
    if (session.session.finishedAt != null) return true
    if (session.items.all { it.sets.isEmpty() }) {
      workouts.deleteSession(sessionId)
      return false
    }
    workouts.complete(sessionId, clock.instant())
    return true
  }

  suspend fun delete(sessionId: Long) = workouts.deleteSession(sessionId)

  /**
   * Closes a workout left open long ago (the app was closed mid-session), ending it at its last
   * set, so it neither blocks the next workout nor shows a twelve-hour duration.
   */
  suspend fun tidyStale() {
    val open = workouts.inProgress() ?: return
    if (Duration.between(open.session.startedAt, clock.instant()) < STALE_AFTER) return
    val lastSet = open.items.flatMap { it.sets }.maxOfOrNull { it.completedAt }
    if (lastSet == null) workouts.deleteSession(open.session.id) else workouts.complete(open.session.id, lastSet)
  }

  /** What to aim for on [exercise] now, judged from the workouts before [exceptSessionId]. */
  suspend fun suggestion(exercise: Exercise, target: Prescription, exceptSessionId: Long): Suggestion {
    val history =
      workouts.historyOf(exercise.id, exceptSessionId, HISTORY_DEPTH).map { past ->
        PastWorkout(past.sessionDate, past.sets.sortedBy { it.position }.map { SetResult(it.reps, it.weightKg, it.seconds) })
      }
    return ProgressionEngine.suggest(exercise, target, history)
  }

  /**
   * Records [count] identical sets of [exercise] without the workout screen, as the coach does
   * when told "I did 3 sets of 10 squats at 60". They join the workout in progress, or the last
   * workout on [date]; if there is none, a workout is created to hold them.
   *
   * @throws InvalidEntryException if the numbers are missing or implausible.
   */
  suspend fun logSets(
    exercise: Exercise,
    count: Int,
    reps: Int?,
    weightKg: Double?,
    seconds: Int?,
    date: LocalDate,
    place: Place,
    source: EntrySource,
  ): LoggedSets {
    if (count !in 1..SetLimits.MAX_SETS_AT_ONCE) throw InvalidEntryException("Sets must be between 1 and ${SetLimits.MAX_SETS_AT_ONCE}.")
    val today = LocalDate.now(clock)
    if (date.isAfter(today)) throw InvalidEntryException("A workout cannot be dated in the future.")
    val set = checked(exercise, reps, weightKg, seconds)
    val now = clock.instant()

    val existing = (if (date == today) workouts.inProgress() else null) ?: workouts.lastFinishedOn(date)?.let { workouts.get(it.id) }
    val sessionId =
      existing?.session?.id
        ?: workouts.create(newSession(FREE_WORKOUT_NAME, place, null, date, finished = true, source), emptyList())
    val existingItem = existing?.items?.sortedBy { it.item.position }?.lastOrNull { it.item.exerciseId == exercise.id }?.item?.id
    val itemId = existingItem ?: workouts.insertItem(newItem(sessionId, workouts.lastItemPosition(sessionId) + 1, exercise))
    val setIds =
      workouts.appendSets(
        itemId,
        List(count) { WorkoutSetEntity(itemId = itemId, position = 0, reps = set.reps, weightKg = set.weightKg, seconds = set.seconds, completedAt = now) },
      )

    val saved = checkNotNull(workouts.get(sessionId)).toSession()
    return LoggedSets(
      session = saved,
      exercise = exercise,
      added = count,
      totalSets = saved.items.firstOrNull { it.id == itemId }?.done?.size ?: count,
      newWorkout = existing == null,
      setIds = setIds,
      itemId = itemId,
      newItem = existingItem == null,
    )
  }

  /**
   * Takes back sets saved with [logSets]. What was created to hold them goes too, once
   * nothing else is in it: the exercise entry if [createdItem], the workout if
   * [createdWorkout]. Anything that was there before stays, sets or no sets: a workout in
   * progress is full of exercises still to be done.
   *
   * @return how many sets were removed; fewer than asked if some were deleted meanwhile.
   */
  suspend fun removeLoggedSets(sessionId: Long, itemId: Long, setIds: List<Long>, createdItem: Boolean, createdWorkout: Boolean): Int {
    val session = workouts.get(sessionId) ?: return 0
    val present = session.items.flatMap { it.sets }.map { it.id }.toSet()
    val gone = setIds.filter { it in present }
    gone.forEach { workouts.deleteSet(it) }
    val after = workouts.get(sessionId) ?: return gone.size
    if (createdItem && after.items.firstOrNull { it.item.id == itemId }?.sets?.isEmpty() == true) workouts.deleteItem(itemId)
    if (createdWorkout && workouts.get(sessionId)?.items.isNullOrEmpty()) workouts.deleteSession(sessionId)
    return gone.size
  }

  override suspend fun brief(): TrainingBrief? {
    val plan = plan() ?: return null
    val last = workouts.finished(1).firstOrNull()?.session
    val next = plan.dayAfter(workouts.lastPlanned()?.planDayId)
    // Named for the place trained in last, since that is most likely where the next one happens.
    val place = last?.place ?: Place.GYM
    return TrainingBrief(
      planName = plan.name,
      nextWorkout = next?.name,
      nextExercises = next?.slots.orEmpty().mapNotNull { (it.exercise(place) ?: it.gym ?: it.home)?.name },
      lastWorkout = last?.name,
      lastWorkoutDate = last?.date,
      inProgress = workouts.inProgress()?.session?.name,
    )
  }

  private fun newSession(name: String, place: Place, planDayId: Long?, date: LocalDate, finished: Boolean, source: EntrySource): WorkoutSessionEntity {
    // A workout entered for an earlier day is filed at midday, so it sorts within that day.
    val at = if (date == LocalDate.now(clock)) clock.instant() else date.atTime(12, 0).atZone(clock.zone).toInstant()
    return WorkoutSessionEntity(date = date, name = name, place = place, planDayId = planDayId, startedAt = at, finishedAt = at.takeIf { finished }, source = source)
  }

  private fun newItem(sessionId: Long, position: Int, exercise: Exercise): WorkoutItemEntity {
    val target = exercise.defaultTarget()
    return WorkoutItemEntity(
      sessionId = sessionId,
      position = position,
      exerciseId = exercise.id,
      planSlotId = null,
      sets = target.sets,
      repMin = target.repMin,
      repMax = target.repMax,
      holdSeconds = target.holdSeconds,
      restSeconds = exercise.defaultRestSeconds(),
    )
  }

  /** The numbers for one set of [exercise], cleaned up, or an explanation of what is wrong. */
  private fun checked(exercise: Exercise, reps: Int?, weightKg: Double?, seconds: Int?): SetResult {
    if (weightKg != null && (weightKg.isNaN() || weightKg < 0 || weightKg > SetLimits.MAX_WEIGHT_KG)) {
      throw InvalidEntryException("Weight must be between 0 and ${SetLimits.MAX_WEIGHT_KG.toInt()} kg.")
    }
    // Zero means no added weight, the same as leaving it empty.
    val weight = weightKg?.takeIf { it > 0 }?.let { (it * 100).roundToInt() / 100.0 }
    return if (exercise.timed) {
      if (seconds == null || seconds !in SetLimits.SECONDS) {
        throw InvalidEntryException("Enter how long you held it, between ${SetLimits.SECONDS.first} and ${SetLimits.SECONDS.last} seconds.")
      }
      SetResult(reps = null, weightKg = weight, seconds = seconds)
    } else {
      if (reps == null || reps !in SetLimits.REPS) {
        throw InvalidEntryException("Enter the repetitions you did, between ${SetLimits.REPS.first} and ${SetLimits.REPS.last}.")
      }
      SetResult(reps = reps, weightKg = weight, seconds = null)
    }
  }

  private suspend fun PlanWithDays.toPlan(): Plan {
    val index = exercises.index()
    return Plan(
      id = plan.id,
      name = plan.name,
      note = plan.note,
      days =
        days
          .sortedBy { it.day.position }
          .map { day ->
            PlanDay(
              id = day.day.id,
              name = day.day.name,
              slots =
                day.slots
                  .sortedBy { it.position }
                  .map { slot ->
                    PlanSlot(
                      id = slot.id,
                      pattern = slot.pattern,
                      target = Prescription(slot.sets, slot.repMin, slot.repMax, slot.holdSeconds),
                      restSeconds = slot.restSeconds,
                      gym = slot.gymExerciseId?.let { index[it] },
                      home = slot.homeExerciseId?.let { index[it] },
                    )
                  },
            )
          },
    )
  }

  private suspend fun SessionWithItems.toSession(): WorkoutSession =
    WorkoutSession(
      id = session.id,
      date = session.date,
      name = session.name,
      place = session.place,
      planDayId = session.planDayId,
      startedAt = session.startedAt,
      finishedAt = session.finishedAt,
      items = items.sortedBy { it.item.position }.map { it.toItem() },
    )

  private suspend fun ItemWithSets.toItem(): WorkoutItem =
    WorkoutItem(
      id = item.id,
      exercise = exercises.byIdOrPlaceholder(item.exerciseId),
      planSlotId = item.planSlotId,
      target = Prescription(item.sets, item.repMin, item.repMax, item.holdSeconds),
      restSeconds = item.restSeconds,
      done = sets.sortedBy { it.position }.map { LoggedSet(it.id, it.reps, it.weightKg, it.seconds, it.completedAt) },
    )

  companion object {
    const val FREE_WORKOUT_NAME = "Workout"

    /** Earlier workouts looked at when deciding the next target. */
    private const val HISTORY_DEPTH = 3

    private val STALE_AFTER: Duration = Duration.ofHours(12)
  }
}
