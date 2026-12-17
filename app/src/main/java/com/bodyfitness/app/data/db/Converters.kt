package com.bodyfitness.app.data.db

import androidx.room3.ColumnTypeConverter
import com.bodyfitness.app.domain.Equipment
import com.bodyfitness.app.domain.Gear
import java.time.Instant
import java.time.LocalDate

/** How types SQLite does not know are stored. Dates are ISO text so they sort and read naturally. */
class Converters {
  @ColumnTypeConverter fun dateToText(value: LocalDate?): String? = value?.toString()

  @ColumnTypeConverter fun textToDate(value: String?): LocalDate? = value?.let(LocalDate::parse)

  @ColumnTypeConverter fun instantToMillis(value: Instant?): Long? = value?.toEpochMilli()

  @ColumnTypeConverter fun millisToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)

  @ColumnTypeConverter
  fun equipmentToText(value: Set<Equipment>): String = value.sortedBy { it.ordinal }.joinToString(",") { it.name }

  @ColumnTypeConverter fun gearToText(value: Set<Gear>): String = value.sortedBy { it.ordinal }.joinToString(",") { it.name }

  @ColumnTypeConverter
  fun textToGear(value: String): Set<Gear> = value.split(',').mapNotNull { name -> Gear.entries.firstOrNull { it.name == name } }.toSet()

  /** Unknown names are dropped rather than failing, so a backup from a newer version still opens. */
  @ColumnTypeConverter
  fun textToEquipment(value: String): Set<Equipment> =
    value.split(',').mapNotNull { name -> Equipment.entries.firstOrNull { it.name == name } }.toSet()
}
