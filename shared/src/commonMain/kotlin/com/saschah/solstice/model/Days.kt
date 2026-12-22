package com.saschah.solstice.model

import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** Days are stored as epoch days in the phone's time zone at the moment of logging. */
typealias Day = Long

fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

fun Long.localDateTime(): LocalDateTime =
    Instant.fromEpochMilliseconds(this).toLocalDateTime(TimeZone.currentSystemDefault())

fun dayOf(ms: Long): Day = ms.localDateTime().date.toEpochDays()
fun today(): Day = dayOf(nowMs())
fun Day.date(): LocalDate = LocalDate.fromEpochDays(this)
fun Day.startMs(): Long = date().atStartOfDayIn(TimeZone.currentSystemDefault()).toEpochMilliseconds()
fun Day.atMs(hour: Int, minute: Int = 0): Long =
    LocalDateTime(date(), LocalTime(hour, minute)).toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()

/** Monday of the week [this] falls in. */
fun Day.weekStart(): Day = this - (date().dayOfWeek.isoDayNumber - 1)
fun Day.monthStart(): Day = date().let { LocalDate(it.year, it.month.number, 1).toEpochDays() }
fun Day.monthLength(): Int {
    val d = date()
    val next = if (d.month.number == 12) LocalDate(d.year + 1, 1, 1) else LocalDate(d.year, d.month.number + 1, 1)
    return (next.toEpochDays() - monthStart()).toInt()
}

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
fun Day.short(): String = date().let { "${MONTHS[it.month.number - 1]} ${it.day}" }
fun Day.long(): String = "${short()}, ${date().year}"
fun Day.weekday(): String = when (date().dayOfWeek) {
    DayOfWeek.MONDAY -> "Mon"; DayOfWeek.TUESDAY -> "Tue"; DayOfWeek.WEDNESDAY -> "Wed"
    DayOfWeek.THURSDAY -> "Thu"; DayOfWeek.FRIDAY -> "Fri"; DayOfWeek.SATURDAY -> "Sat"; else -> "Sun"
}

fun Long.clock(): String = localDateTime().let { "${it.hour.pad()}:${it.minute.pad()}" }
fun Int.pad() = toString().padStart(2, '0')

/** "Today 20:15", "Yesterday 20:15" or "Dec 3 20:15". */
fun Long.whenLabel(today: Day = today()): String {
    val d = dayOf(this)
    val name = when (d) { today -> "Today"; today - 1 -> "Yesterday"; else -> d.short() }
    return "$name ${clock()}"
}
