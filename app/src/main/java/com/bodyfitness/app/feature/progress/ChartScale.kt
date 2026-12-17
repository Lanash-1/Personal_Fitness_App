package com.bodyfitness.app.feature.progress

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** A value axis: where it starts and ends, and the round numbers marked along it. */
data class Scale(val min: Double, val max: Double, val step: Double) {
  val ticks: List<Double>
    get() = (0..Math.round((max - min) / step).toInt()).map { clean(min + it * step) }

  /** Where [value] sits between [min] (0) and [max] (1). */
  fun fraction(value: Double): Float = ((value - min) / (max - min)).toFloat()

  private fun clean(value: Double) = Math.round(value * 1e6) / 1e6
}

/** Picks axes people can read: ticks at 78, 79, 80 rather than 77.83, 78.91, 79.99. */
object ChartScale {
  private val STEPS = listOf(1.0, 2.0, 2.5, 5.0, 10.0)

  /**
   * An axis that holds everything from [low] to [high], with about [wanted] ticks. It does not
   * start at zero: body weight moves by a percent or two, which a zero-based axis would flatten
   * into a straight line.
   */
  fun around(low: Double, high: Double, wanted: Int = 4): Scale {
    val span = if (high > low) high - low else maxOf(abs(high) * 0.02, 1.0)
    val rough = span / (wanted - 1)
    val magnitude = 10.0.pow(floor(log10(rough)))
    val step = STEPS.first { it * magnitude >= rough * 0.999 } * magnitude
    var min = floor(low / step + 1e-9) * step
    var max = ceil(high / step - 1e-9) * step
    if (max - min < step / 2) {
      // A single value sitting exactly on a tick: give it room on both sides.
      min -= step
      max += step
    }
    return Scale(min, max, step)
  }

  /** An axis for amounts that are counted up from nothing, such as steps. */
  fun fromZero(high: Double, wanted: Int = 4): Scale {
    val scale = around(0.0, maxOf(high, 1.0), wanted)
    return scale.copy(min = 0.0)
  }

  /** A tick's label, in one style for the whole axis: 5K and 10K, never 5,000 beside 10K. */
  fun label(value: Double, scale: Scale): String =
    when {
      scale.max >= 10_000 -> if (value == 0.0) "0" else trim(value / 1000) + "K"
      scale.step % 1.0 == 0.0 -> String.format(Locale.US, "%,d", Math.round(value))
      Math.round(scale.step * 100) % 10 == 0L -> String.format(Locale.US, "%.1f", value)
      else -> String.format(Locale.US, "%.2f", value)
    }

  private fun trim(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else String.format(Locale.US, "%.1f", value)
}
