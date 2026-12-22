package com.saschah.solstice.model

const val HOUR_MS = 3_600_000L
val FAST_GOALS = listOf(16, 18, 20)

data class FastProgress(val elapsedMs: Long, val goalMs: Long) {
    val remainingMs get() = (goalMs - elapsedMs).coerceAtLeast(0)
    val overMs get() = (elapsedMs - goalMs).coerceAtLeast(0)
    val fraction get() = elapsedMs.toFloat() / goalMs
    val reached get() = elapsedMs >= goalMs
}

fun fastProgress(startMs: Long, goalHours: Int, atMs: Long) =
    FastProgress((atMs - startMs).coerceAtLeast(0), goalHours * HOUR_MS)

/** "14:05:09", or "14:05" without seconds. */
fun Long.hms(seconds: Boolean = true): String {
    val s = this / 1000
    val hm = "${s / 3600}:${(s / 60 % 60).toInt().pad()}"
    return if (seconds) "$hm:${(s % 60).toInt().pad()}" else hm
}

fun Long.hoursMinutes(): String {
    val m = this / 60_000
    return if (m < 60) "${m}m" else "${m / 60}h ${(m % 60).toInt().pad()}m"
}

/** Completed fasts in a row, by the day they ended, up to [today]. Today only counts once it is done. */
fun streak(reachedDays: Set<Day>, today: Day): Int {
    var d = if (today in reachedDays) today else today - 1
    var n = 0
    while (d in reachedDays) { n++; d-- }
    return n
}

/**
 * Why a fast can't have these times, or null if it can. [others] are the start and end of every other
 * fast; a running one ends at [nowMs].
 */
fun fastProblem(startMs: Long, endMs: Long, others: List<Pair<Long, Long>>, nowMs: Long): String? = when {
    startMs > nowMs || endMs > nowMs -> "Time is in the future"
    endMs < startMs -> "End is before start"
    others.any { (s, e) -> startMs < e && endMs > s } -> "Overlaps another fast"
    else -> null
}
