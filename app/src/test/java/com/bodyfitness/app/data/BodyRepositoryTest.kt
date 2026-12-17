package com.bodyfitness.app.data

import com.bodyfitness.app.data.Fixtures.TODAY
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.Reading
import com.bodyfitness.app.domain.TrendVerdict
import com.bodyfitness.app.domain.Goal
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyRepositoryTest {

  private val world = Fixtures.World()

  @Test
  fun `a weigh-in is saved for today and reports the previous one`() = runTest {
    world.body.logWeight(80.4, TODAY.minusDays(3))

    val result = world.body.logWeight(79.96)

    assertEquals(WeightEntry(TODAY, 79.96, EntrySource.MANUAL), result.entry)
    assertEquals(80.4, result.previous!!.kg, 0.0)
    assertEquals(79.96, world.body.latestWeight()!!.kg, 0.0)
    assertEquals(80.4, world.body.firstWeight()!!.kg, 0.0)
  }

  @Test
  fun `a second weigh-in on the same day replaces the first`() = runTest {
    world.body.logWeight(80.0)
    val result = world.body.logWeight(79.5)

    assertEquals(1, world.bodyDao.all.size)
    assertEquals(79.5, world.body.latestWeight()!!.kg, 0.0)
    assertNull("the replaced value is not its own predecessor", result.previous)
  }

  @Test
  fun `values are rounded to what a scale can show`() = runTest {
    assertEquals(72.46, world.body.logWeight(72.456789).entry.kg, 0.0)
  }

  @Test
  fun `implausible weights and future dates are refused`() = runTest {
    for (bad in listOf(0.0, 12.0, 500.0, -70.0, Double.NaN)) {
      val error = assertThrows(InvalidEntryException::class.java) { kotlinx.coroutines.runBlocking { world.body.logWeight(bad) } }
      assertTrue(error.message!!.contains("between 25 and 350"))
    }
    assertThrows(InvalidEntryException::class.java) { kotlinx.coroutines.runBlocking { world.body.logWeight(70.0, TODAY.plusDays(1)) } }
    assertTrue(world.bodyDao.all.isEmpty())
  }

  @Test
  fun `the snapshot appears with the profile and gains targets with a weight`() = runTest {
    assertNull(world.user.current())
    assertNull(world.user.snapshot.first())

    world.profiles.save(Fixtures.PROFILE)
    val withoutWeight = world.user.current()!!
    assertNull(withoutWeight.targets)
    assertNull(withoutWeight.changeKg)

    world.body.logWeight(82.0, TODAY.minusDays(14))
    world.body.logWeight(80.0)
    val snapshot = world.user.snapshot.first()!!

    assertEquals(1970, snapshot.targets!!.calories)
    assertEquals(-2.0, snapshot.changeKg!!, 1e-9)
    assertEquals(snapshot, world.user.current())
  }

  @Test
  fun `tape measurements are kept by kind, one a day`() = runTest {
    world.body.log(MetricType.WAIST_CM, 86.0, TODAY.minusDays(30))
    world.body.log(MetricType.WAIST_CM, 84.26)
    val again = world.body.log(MetricType.WAIST_CM, 84.04)
    world.body.log(MetricType.ARM_CM, 33.5, source = EntrySource.COACH)

    assertEquals("a tape reads to the millimetre at best", 84.0, again.entry.value, 0.0)
    assertEquals(86.0, again.previous!!.value, 0.0)
    assertEquals(listOf(86.0, 84.0), world.body.seriesNow(MetricType.WAIST_CM).map { it.value })
    assertEquals(listOf(Reading(TODAY.minusDays(30), 86.0), Reading(TODAY, 84.0)), world.body.series(MetricType.WAIST_CM).first().map { it.reading })
    assertEquals(EntrySource.COACH, world.body.latest(MetricType.ARM_CM)!!.source)
    assertNull(world.body.latest(MetricType.CHEST_CM))
    assertNull("measurements are not weigh-ins", world.body.latestWeight())

    val latest = world.body.latestOfEach.first()
    assertEquals(setOf(MetricType.WAIST_CM, MetricType.ARM_CM), latest.keys)
    assertEquals(84.0, latest.getValue(MetricType.WAIST_CM).value, 0.0)
    assertEquals(86.0, world.body.firstOfEach.first().getValue(MetricType.WAIST_CM).value, 0.0)
  }

  @Test
  fun `each measurement has its own plausible range`() = runTest {
    fun refused(type: MetricType, value: Double): String =
      assertThrows(InvalidEntryException::class.java) { kotlinx.coroutines.runBlocking { world.body.log(type, value) } }.message!!

    // 33 is a waist in inches, not centimetres.
    assertEquals("Waist must be between 40 and 200 cm.", refused(MetricType.WAIST_CM, 33.0))
    assertEquals("Body fat must be between 3 and 70 %.", refused(MetricType.BODY_FAT_PERCENT, 84.0))
    assertEquals("Upper arm must be between 15 and 70 cm.", refused(MetricType.ARM_CM, 120.0))
    assertEquals("A measurement cannot be dated in the future.", assertThrows(InvalidEntryException::class.java) { kotlinx.coroutines.runBlocking { world.body.log(MetricType.HIPS_CM, 95.0, TODAY.plusDays(1)) } }.message)
    assertTrue(world.bodyDao.all.isEmpty())

    world.body.log(MetricType.BODY_FAT_PERCENT, 18.44)
    assertEquals(18.4, world.body.latest(MetricType.BODY_FAT_PERCENT)!!.value, 0.0)
  }

  @Test
  fun `an entry can be removed, and the one before it is the latest again`() = runTest {
    world.body.logWeight(80.0, TODAY.minusDays(1))
    val wrong = world.body.log(MetricType.WEIGHT_KG, 180.0).entry

    assertTrue(world.body.delete(wrong.id))
    assertFalse("already gone", world.body.delete(wrong.id))
    assertEquals(80.0, world.body.latestWeight()!!.kg, 0.0)
  }

  @Test
  fun `weigh-ins from a scale fill the gaps and never replace the user's own`() = runTest {
    world.body.logWeight(80.0, TODAY.minusDays(2))
    world.body.logWeight(79.6, TODAY, EntrySource.COACH)
    val scale =
      listOf(
        Reading(TODAY.minusDays(3), 80.44),
        Reading(TODAY.minusDays(2), 81.5), // the user typed this day in themselves
        Reading(TODAY.minusDays(1), 79.8),
        Reading(TODAY, 79.1), // and told the coach this one
        Reading(TODAY.plusDays(1), 79.0), // a scale with the wrong date
        Reading(TODAY.minusDays(4), 7.9), // nonsense
      )

    assertEquals(2, world.body.importWeights(scale, EntrySource.HEALTH_CONNECT))

    val byDate = world.body.seriesNow(MetricType.WEIGHT_KG).associate { it.date to (it.value to it.source) }
    assertEquals(
      mapOf(
        TODAY.minusDays(3) to (80.44 to EntrySource.HEALTH_CONNECT),
        TODAY.minusDays(2) to (80.0 to EntrySource.MANUAL),
        TODAY.minusDays(1) to (79.8 to EntrySource.HEALTH_CONNECT),
        TODAY to (79.6 to EntrySource.COACH),
      ),
      byDate,
    )

    // Reading the same days again changes nothing; a corrected reading on the scale does.
    assertEquals(0, world.body.importWeights(scale, EntrySource.HEALTH_CONNECT))
    assertEquals(1, world.body.importWeights(listOf(Reading(TODAY.minusDays(1), 79.7)), EntrySource.HEALTH_CONNECT))
    assertEquals(79.7, world.body.seriesNow(MetricType.WEIGHT_KG).first { it.date == TODAY.minusDays(1) }.value, 0.0)
  }

  @Test
  fun `a scale weigh-in the user deleted does not come back with the next sync`() = runTest {
    val scale = listOf(Reading(TODAY.minusDays(3), 80.4), Reading(TODAY.minusDays(2), 95.0), Reading(TODAY.minusDays(1), 80.0))
    world.body.importWeights(scale, EntrySource.HEALTH_CONNECT)
    // Someone else stood on the scale.
    val wrong = world.body.seriesNow(MetricType.WEIGHT_KG).first { it.value == 95.0 }

    assertTrue(world.body.delete(wrong.id))
    assertEquals(0, world.body.importWeights(scale, EntrySource.HEALTH_CONNECT))

    assertEquals(listOf(80.4, 80.0), world.body.seriesNow(MetricType.WEIGHT_KG).map { it.value })
    // The day is not closed for good: the user can still enter their own weight for it.
    world.body.logWeight(80.2, TODAY.minusDays(2))
    assertEquals(listOf(80.4, 80.2, 80.0), world.body.seriesNow(MetricType.WEIGHT_KG).map { it.value })

    // Deleting something typed in by hand does not shut out the scale for that day.
    val typed = world.body.logWeight(81.0, TODAY.minusDays(5)).entry
    world.body.delete(world.body.seriesNow(MetricType.WEIGHT_KG).first { it.date == typed.date }.id)
    assertEquals(1, world.body.importWeights(listOf(Reading(TODAY.minusDays(5), 80.6)), EntrySource.HEALTH_CONNECT))
  }

  @Test
  fun `the brief says how the weight is moving against the plan`() = runTest {
    world.profiles.save(Fixtures.PROFILE)
    assertEquals(TrendVerdict.NOT_ENOUGH_DATA, world.progress.brief().verdict)
    assertNull(world.progress.brief().advice)

    // Four weeks of losing 0.4 kg a week, weighed every other day. The plan is 0.5% of body weight.
    for (day in 28 downTo 0 step 2) world.body.logWeight(82.0 - 0.4 * (28 - day) / 7.0, TODAY.minusDays(day.toLong()))
    val brief = world.progress.brief()

    assertEquals(-0.4, brief.weeklyChangeKg!!, 0.01)
    assertEquals(-0.4, brief.plannedWeeklyKg!!, 0.02)
    assertEquals(TrendVerdict.ON_TRACK, brief.verdict)
    assertEquals("On track: down 0.4 kg a week.", brief.advice)
    assertEquals(80.4, brief.trendKg!!, 0.6)
    assertNull(brief.activity)

    val trend = world.progress.weightTrend.first()
    assertEquals(15, trend.points.size)
    assertEquals(TrendVerdict.ON_TRACK, trend.verdict)
  }

  @Test
  fun `saving a profile again keeps it single and updates it`() = runTest {
    world.profiles.save(Fixtures.PROFILE)
    world.profiles.save(Fixtures.PROFILE.copy(goal = Goal.BUILD_MUSCLE))

    assertEquals(Goal.BUILD_MUSCLE, world.profiles.current()!!.goal)
    assertNotNull(world.profileDao.get()!!.createdAt)
  }
}
