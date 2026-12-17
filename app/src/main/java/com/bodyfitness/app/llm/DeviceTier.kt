package com.bodyfitness.app.llm

import android.app.ActivityManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil

/** Picks the model that suits this device's memory. */
object DeviceTier {
  private const val GIB = 1024.0 * 1024.0 * 1024.0
  private const val SMALL_DEVICE_RAM_GB = 4
  const val SMALL_CONTEXT_TOKENS = 2048
  const val FULL_CONTEXT_TOKENS = 4096

  /**
   * The memory size the phone is sold as. The kernel reports less than the marketed figure (a
   * "6 GB" phone shows about 5.5 GB), so round up to the next whole gigabyte.
   */
  fun nominalRamGb(totalRamBytes: Long): Int = ceil(totalRamBytes / GIB).toInt().coerceAtLeast(1)

  /**
   * The most capable catalog model this device can run comfortably, or null when even the smallest
   * is too big, in which case the app is used without a coach model.
   */
  fun recommend(models: List<CatalogModel>, totalRamBytes: Long): CatalogModel? {
    val ramGb = nominalRamGb(totalRamBytes)
    return models.filter { it.minRamGb <= ramGb }.maxByOrNull { it.minRamGb }
  }

  /**
   * How many tokens (system prompt + conversation + reply) the model may hold at once on this
   * device. The runtime reserves working memory in proportion to this, and writes each word more
   * slowly as it grows, so phones with little memory get a smaller window.
   *
   * @param modelMax the largest window the model supports, when known.
   */
  fun contextTokens(totalRamBytes: Long, modelMax: Int?): Int {
    val budget = if (nominalRamGb(totalRamBytes) <= SMALL_DEVICE_RAM_GB) SMALL_CONTEXT_TOKENS else FULL_CONTEXT_TOKENS
    return if (modelMax != null) minOf(budget, modelMax) else budget
  }

  /** True when [model] is expected to be slow or unstable on this device. */
  fun isTooHeavy(model: CatalogModel, totalRamBytes: Long): Boolean =
    model.minRamGb > nominalRamGb(totalRamBytes)
}

@Singleton
class DeviceInfo @Inject constructor(@ApplicationContext private val context: Context) {

  val totalRamBytes: Long by lazy { memoryInfo().totalMem }

  val nominalRamGb: Int
    get() = DeviceTier.nominalRamGb(totalRamBytes)

  fun availableRamBytes(): Long = memoryInfo().availMem

  private fun memoryInfo(): ActivityManager.MemoryInfo {
    val info = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
    return info
  }
}
