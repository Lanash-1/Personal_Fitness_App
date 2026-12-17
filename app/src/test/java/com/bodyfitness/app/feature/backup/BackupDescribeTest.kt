package com.bodyfitness.app.feature.backup

import com.bodyfitness.app.data.backup.BackupSummary
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupDescribeTest {

  private val india = ZoneId.of("Asia/Kolkata")

  @Test
  fun `a backup is described by when it was saved and what is in it`() {
    val full = BackupSummary(Instant.parse("2026-12-16T08:35:00Z"), "Asha", workouts = 12, foodEntries = 85, measurements = 21)
    assertEquals("Saved on 16 Dec 2026, 14:05. Profile: Asha. 12 workouts, 85 food entries, 21 measurements.", describe(full, india))

    val small = BackupSummary(createdAt = null, profileName = null, workouts = 1, foodEntries = 1, measurements = 0)
    assertEquals("No profile in it. 1 workout, 1 food entry, 0 measurements.", describe(small, india))
  }
}
