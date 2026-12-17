package com.bodyfitness.app.core

import java.io.File
import java.util.Locale

/**
 * "343 MB", "2.5 GB": sizes as a person would say them. Decimal units (1 GB = 1000 MB), the same
 * convention Android's storage settings and phone makers use.
 */
fun formatBytes(bytes: Long): String {
  val mb = bytes / 1_000_000.0
  return if (mb >= 1000) String.format(Locale.US, "%.1f GB", mb / 1000) else String.format(Locale.US, "%.0f MB", mb)
}

/** Memory used by this process, read from the kernel. Includes the natively allocated model. */
data class ProcessMemory(val residentBytes: Long, val peakResidentBytes: Long) {
  companion object {
    fun read(): ProcessMemory? =
      runCatching {
          var resident = 0L
          var peak = 0L
          File("/proc/self/status").forEachLine { line ->
            when {
              line.startsWith("VmRSS:") -> resident = kilobytes(line)
              line.startsWith("VmHWM:") -> peak = kilobytes(line)
            }
          }
          ProcessMemory(resident, peak).takeIf { resident > 0 }
        }
        .getOrNull()

    private fun kilobytes(line: String): Long =
      (line.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: 0L) * 1024
  }
}
