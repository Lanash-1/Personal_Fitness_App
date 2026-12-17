package com.bodyfitness.app.feature.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartScaleTest {

  @Test
  fun `a weight axis has round ticks and does not start at zero`() {
    val scale = ChartScale.around(78.3, 81.7)

    assertEquals(listOf(78.0, 80.0, 82.0), scale.ticks)
    assertEquals(listOf("78", "80", "82"), scale.ticks.map { ChartScale.label(it, scale) })
    assertEquals(0f, scale.fraction(78.0), 0f)
    assertEquals(0.5f, scale.fraction(80.0), 0f)
  }

  @Test
  fun `small movements get fine ticks, large ones coarse ticks`() {
    assertEquals(listOf(79.5, 80.0, 80.5, 81.0), ChartScale.around(79.6, 80.9).ticks)
    assertEquals(listOf("79.5", "80.0", "80.5", "81.0"), ChartScale.around(79.6, 80.9).let { scale -> scale.ticks.map { ChartScale.label(it, scale) } })
    assertEquals(listOf(70.0, 80.0, 90.0, 100.0), ChartScale.around(72.0, 98.0).ticks)
    assertEquals(listOf(16.0, 18.0, 20.0, 22.0), ChartScale.around(16.0, 22.0).ticks)
    assertEquals(listOf(15.0, 17.5, 20.0, 22.5), ChartScale.around(15.5, 22.4).ticks)
    assertEquals("17.5", ChartScale.around(15.5, 22.4).let { ChartScale.label(17.5, it) })
    assertEquals(listOf("80.00", "80.25", "80.50", "80.75"), ChartScale.around(80.05, 80.75).let { scale -> scale.ticks.map { ChartScale.label(it, scale) } })
    assertEquals(listOf("80.0", "80.2", "80.4", "80.6", "80.8"), ChartScale.around(80.1, 80.7).let { scale -> scale.ticks.map { ChartScale.label(it, scale) } })
  }

  @Test
  fun `everything drawn is inside the axis`() {
    for ((low, high) in listOf(78.3 to 81.7, 79.96 to 80.04, 54.2 to 54.9, 20.0 to 140.0, 80.0 to 82.0, 0.3 to 0.4)) {
      val scale = ChartScale.around(low, high)
      assertTrue("$low..$high in ${scale.min}..${scale.max}", scale.min <= low + 1e-9 && scale.max >= high - 1e-9)
      assertTrue("$low..$high has ${scale.ticks.size} ticks", scale.ticks.size in 2..6)
      assertEquals(scale.min, scale.ticks.first(), 1e-9)
      assertEquals(scale.max, scale.ticks.last(), 1e-9)
    }
  }

  @Test
  fun `one value still gets an axis around it`() {
    val whole = ChartScale.around(80.0, 80.0)
    assertTrue(whole.min < 80.0 && whole.max > 80.0)
    assertTrue(whole.fraction(80.0) in 0.2f..0.8f)

    val odd = ChartScale.around(78.8, 78.8)
    assertTrue(odd.min <= 78.8 && odd.max >= 78.8 && odd.max > odd.min)
  }

  @Test
  fun `counts start at zero and large ones are shortened, all in one style`() {
    val steps = ChartScale.fromZero(11_800.0)
    assertEquals(listOf(0.0, 5_000.0, 10_000.0, 15_000.0), steps.ticks)
    assertEquals(listOf("0", "5K", "10K", "15K"), steps.ticks.map { ChartScale.label(it, steps) })

    val few = ChartScale.fromZero(6_400.0)
    assertEquals(listOf(0.0, 2_500.0, 5_000.0, 7_500.0), few.ticks)
    assertEquals(listOf("0", "2,500", "5,000", "7,500"), few.ticks.map { ChartScale.label(it, few) })

    val odd = ChartScale.fromZero(24_000.0)
    assertEquals(listOf("0", "10K", "20K", "30K"), odd.ticks.map { ChartScale.label(it, odd) })
    assertEquals(0.0, ChartScale.fromZero(0.0).min, 0.0)
    assertTrue(ChartScale.fromZero(0.0).max > 0.0)
  }
}
