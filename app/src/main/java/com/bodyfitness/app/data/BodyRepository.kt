package com.bodyfitness.app.data

import com.bodyfitness.app.data.db.BodyMetricDao
import com.bodyfitness.app.data.db.BodyMetricEntity
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MetaDao
import com.bodyfitness.app.data.db.MetaEntity
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.Reading
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class WeightEntry(val date: LocalDate, val kg: Double, val source: EntrySource)

/** @property previous the most recent weigh-in before [entry]'s date, for showing the change. */
data class WeightLogResult(val entry: WeightEntry, val previous: WeightEntry?, val replaced: WeightEntry? = null)

/** One saved body measurement. */
data class Measurement(val id: Long, val type: MetricType, val date: LocalDate, val value: Double, val source: EntrySource) {
  val reading: Reading
    get() = Reading(date, value)
}

/** @property previous the most recent value of the same kind before [entry]'s date. */
/**
 * @property previous the latest measurement of the kind from before that day
 * @property replaced what was recorded for that same day until now, if anything
 */
data class MeasurementResult(val entry: Measurement, val previous: Measurement?, val replaced: Measurement? = null)

/** A value the user would not want saved, with a message that can be shown to them as is. */
class InvalidEntryException(message: String) : IllegalArgumentException(message)

/** Body weight and tape measurements over time. A day holds one value of each kind. */
@Singleton
class BodyRepository @Inject constructor(private val dao: BodyMetricDao, private val meta: MetaDao, private val clock: Clock) {

  val latestWeight: Flow<WeightEntry?> = dao.observeLatest(MetricType.WEIGHT_KG).map { it?.toWeight() }

  /** The first weigh-in ever, which progress is measured from. */
  val firstWeight: Flow<WeightEntry?> = dao.observeFirst(MetricType.WEIGHT_KG).map { it?.toWeight() }

  /** The latest value of every kind that has been measured. */
  val latestOfEach: Flow<Map<MetricType, Measurement>> = dao.observeLatestOfEach().map { rows -> rows.associate { it.type to it.toMeasurement() } }

  /** The first value of every kind, to show how far each has moved. */
  val firstOfEach: Flow<Map<MetricType, Measurement>> = dao.observeFirstOfEach().map { rows -> rows.associate { it.type to it.toMeasurement() } }

  suspend fun latestWeight(): WeightEntry? = dao.latest(MetricType.WEIGHT_KG)?.toWeight()

  suspend fun firstWeight(): WeightEntry? = dao.first(MetricType.WEIGHT_KG)?.toWeight()

  suspend fun latest(type: MetricType): Measurement? = dao.latest(type)?.toMeasurement()

  fun weightsSince(from: LocalDate): Flow<List<WeightEntry>> =
    dao.observeSince(MetricType.WEIGHT_KG, from).map { list -> list.map { it.toWeight() } }

  /** Every value of one kind, oldest first. */
  fun series(type: MetricType): Flow<List<Measurement>> = dao.observeAll(type).map { rows -> rows.map { it.toMeasurement() } }

  suspend fun seriesNow(type: MetricType): List<Measurement> = dao.all(type).map { it.toMeasurement() }

  /**
   * Saves a measurement, replacing any earlier one of the same kind on the same day.
   *
   * @throws InvalidEntryException if the value is implausible or the date is in the future.
   */
  suspend fun log(type: MetricType, value: Double, date: LocalDate = LocalDate.now(clock), source: EntrySource = EntrySource.MANUAL): MeasurementResult {
    if (value.isNaN() || value < type.min || value > type.max) {
      throw InvalidEntryException("${type.label.replaceFirstChar { it.uppercase() }} must be between ${type.min.toInt()} and ${type.max.toInt()} ${type.unit}.")
    }
    if (date.isAfter(LocalDate.now(clock))) throw InvalidEntryException("A measurement cannot be dated in the future.")

    // Scales read to 0.05 kg at best and a tape to a few millimetres; more digits are noise.
    val rounded = if (type == MetricType.WEIGHT_KG) (value * 100).roundToInt() / 100.0 else (value * 10).roundToInt() / 10.0
    val previous = dao.latestBefore(type, date)?.toMeasurement()
    val replaced = dao.on(type, date)?.toMeasurement()
    val id = dao.put(BodyMetricEntity(type = type, date = date, value = rounded, source = source, createdAt = clock.instant()))
    return MeasurementResult(Measurement(id, type, date, rounded, source), previous, replaced)
  }

  /**
   * Takes back a value saved with [log]: puts back what it replaced, or removes the entry if
   * it replaced nothing. Only if the day still holds [value]; something entered since is the
   * user's later word and is left alone.
   *
   * @return false if the day no longer holds [value].
   */
  suspend fun revert(type: MetricType, date: LocalDate, value: Double, replacedValue: Double?, replacedSource: EntrySource?): Boolean {
    val current = dao.on(type, date) ?: return false
    if (abs(current.value - value) > SAME_VALUE) return false
    if (replacedValue == null) dao.delete(current.id)
    else dao.put(BodyMetricEntity(type = type, date = date, value = replacedValue, source = replacedSource ?: EntrySource.MANUAL, createdAt = clock.instant()))
    return true
  }

  /** Saves a weigh-in. See [log]. */
  suspend fun logWeight(kg: Double, date: LocalDate = LocalDate.now(clock), source: EntrySource = EntrySource.MANUAL): WeightLogResult {
    val result = log(MetricType.WEIGHT_KG, kg, date, source)
    return WeightLogResult(result.entry.toWeight(), result.previous?.toWeight(), result.replaced?.toWeight())
  }

  /**
   * Takes weigh-ins from another source, such as a smart scale through Health Connect. What the
   * user entered by hand or told the coach is theirs and is never replaced.
   *
   * @return how many days were added or updated.
   */
  suspend fun importWeights(readings: List<Reading>, source: EntrySource): Int {
    var saved = 0
    val today = LocalDate.now(clock)
    val unwanted = unwantedDays()
    for (reading in readings) {
      if (reading.date in unwanted) continue
      if (reading.value.isNaN() || reading.value < MetricType.WEIGHT_KG.min || reading.value > MetricType.WEIGHT_KG.max || reading.date.isAfter(today)) continue
      val existing = dao.on(MetricType.WEIGHT_KG, reading.date)
      val rounded = (reading.value * 100).roundToInt() / 100.0
      if (existing != null && (existing.source != source || existing.value == rounded)) continue
      dao.put(BodyMetricEntity(type = MetricType.WEIGHT_KG, date = reading.date, value = rounded, source = source, createdAt = clock.instant()))
      saved++
    }
    return saved
  }

  /**
   * Removes an entry. One that came from another source would come straight back with the
   * next sync, so its day is remembered as one the user does not want from there.
   */
  suspend fun delete(id: Long): Boolean {
    val entry = dao.byId(id) ?: return false
    if (entry.type == MetricType.WEIGHT_KG && entry.source == EntrySource.HEALTH_CONNECT) {
      // Days the sync no longer reaches back to cannot return, and are dropped from the list.
      val oldest = LocalDate.now(clock).minusDays(UNWANTED_KEPT_DAYS)
      val days = (unwantedDays() + entry.date).filter { !it.isBefore(oldest) }.sorted()
      meta.put(MetaEntity(UNWANTED_IMPORTS, days.joinToString(",")))
    }
    return dao.delete(id) > 0
  }

  /** Days whose imported weigh-in the user deleted. */
  private suspend fun unwantedDays(): Set<LocalDate> =
    meta.get(UNWANTED_IMPORTS).orEmpty().split(',').mapNotNull { text -> runCatching { LocalDate.parse(text) }.getOrNull() }.toSet()

  private fun BodyMetricEntity.toWeight() = WeightEntry(date, value, source)

  private companion object {
    const val SAME_VALUE = 0.005
    const val UNWANTED_IMPORTS = "unwanted_weight_imports"
    const val UNWANTED_KEPT_DAYS = 60L
  }

  private fun Measurement.toWeight() = WeightEntry(date, value, source)

  private fun BodyMetricEntity.toMeasurement() = Measurement(id, type, date, value, source)
}
