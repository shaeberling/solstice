package com.saschah.solstice

import com.saschah.solstice.model.*
import kotlin.test.*

class ModelTest {
    private val me = Profile(Sex.Male, 1986, 180.0)

    @Test fun mifflinStJeor() = assertEquals(1730.0, bmr(me, 80.0, 2026), 0.01) // 800+1125-200+5

    @Test fun budgetAddsMeasuredActivityAndTakesOffTheGoal() {
        val goal = WeightGoal(0, 80.0, 100, 75.0)
        val b = dayBudget(me.copy(goal = goal), 80.0, 2026, 0, 500.0, 600.0)
        assertEquals(-385, b.goalGap)
        assertEquals(1730 + 500 - 385, b.target)
        assertEquals(b.target - 600, b.left)
        assertTrue(b.measured); assertFalse(b.capped)
    }

    @Test fun steepGoalsAreCapped() {
        val b = dayBudget(me.copy(goal = WeightGoal(0, 80.0, 10, 70.0)), 80.0, 2026, 0, 0.0, 0.0)
        assertTrue(b.capped); assertEquals(1500, b.target); assertEquals(-1000, b.goalGap)
    }

    @Test fun noGapOnceReachedOrOverdue() {
        val g = WeightGoal(0, 80.0, 100, 75.0)
        assertEquals(0.0, dailyGap(g, 74.8, 50)); assertEquals(0.0, dailyGap(g, 78.0, 100))
    }

    @Test fun totalsCountOneAppAndOnlyCoveredTime() {
        val h = HOUR_MS
        val r = listOf(BurnRecord("a", 0, 12 * h, 1200.0), BurnRecord("b", 0, 12 * h, 1100.0))
        assertEquals(300.0, activeFromTotals(r, 1800.0)!!, 0.01)
        assertNull(activeFromTotals(emptyList(), 1800.0))
    }

    @Test fun planLineAndDiff() {
        val lose = WeightGoal(0, 80.0, 100, 70.0)
        assertEquals(75.0, lose.planned(50.0)); assertEquals(70.0, lose.planned(200.0)); assertEquals(80.0, lose.planned(-5.0))
        assertEquals(1.0, planDiff(lose, 74.0, 50).aheadKg)
        assertEquals(-1.0, planDiff(WeightGoal(0, 60.0, 100, 70.0), 64.0, 50).aheadKg)
    }

    @Test fun trendDampsSpikes() {
        val d = 86_400_000L
        val t = trend(listOf(WeighIn(0, 80.0), WeighIn(d, 80.0), WeighIn(2 * d, 83.0)))
        assertTrue(t.last().kg in 80.5..81.8)
    }

    @Test fun trendKeepsUpWithASteadyLoss() {
        val d = 86_400_000L
        val t = trend((0L..30).map { WeighIn(it * d, 90 - 0.1 * it) })
        assertEquals(87.0, t.last().kg, 0.05)
    }

    @Test fun fasting() {
        val p = fastProgress(0, 16, 17 * HOUR_MS)
        assertTrue(p.reached); assertEquals(HOUR_MS, p.overMs); assertEquals(0, p.remainingMs)
        assertEquals("17:00:00", p.elapsedMs.hms())
        assertEquals(2, streak(setOf(9, 10, 7), 11)); assertEquals(3, streak(setOf(9, 10, 11), 11)); assertEquals(0, streak(setOf(8), 11))
    }

    @Test fun fastTimesAreChecked() {
        val others = listOf(10L to 20L, 40L to 50L)
        assertNull(fastProblem(20, 40, others, 100)); assertNull(fastProblem(50, 100, others, 100))
        assertNotNull(fastProblem(19, 30, others, 100)); assertNotNull(fastProblem(5, 60, others, 100)); assertNotNull(fastProblem(42, 45, others, 100))
        assertNotNull(fastProblem(30, 25, others, 100)); assertNotNull(fastProblem(60, 101, others, 100))
    }

    @Test fun paceForgivesTodayButCountsExtra() {
        // Mon 100, Tue 50, Wed (today) nothing yet, goal 100.
        assertEquals(-50, pace(mapOf(0L to 100, 1L to 50), 100, 0, 7, 0, 2).diff)
        assertEquals(-20, pace(mapOf(0L to 100, 1L to 50, 2L to 130), 100, 0, 7, 0, 2).diff)
        // Created on Wednesday: Monday and Tuesday aren't owed, and the week's goal shrinks.
        val p = pace(emptyMap(), 100, 0, 7, 2, 2)
        assertEquals(0, p.diff); assertEquals(500, p.goal)
    }

    @Test fun calendar() {
        val d = kotlinx.datetime.LocalDate(2026, 12, 23).toEpochDays()
        assertEquals("Mon", d.weekStart().weekday()); assertEquals("Dec 1", d.monthStart().short()); assertEquals(31, d.monthLength())
        assertEquals(28, kotlinx.datetime.LocalDate(2027, 2, 9).toEpochDays().monthLength())
    }

    @Test fun formats() {
        assertEquals("−0.4", (-0.42).fixed()); assertEquals("0.0", (-0.01).fixed()); assertEquals("1,234", 1234.grouped())
        assertEquals("5′ 11″", Units(true).height(180.0)); assertEquals("176.4 lb", Units(true).weight(80.0))
        val item = FoodItem("x", 200.0, Per100(100.0, 1.0, 2.0, 3.0))
        assertEquals(300.0, item.withKcal(300.0).kcal, 0.001)
    }
}
