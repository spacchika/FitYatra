package com.fityatra.app

import com.fityatra.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ProgressionTest {
    @Test
    fun addsWeightWhenAllSetsHitTarget() {
        val next = Progression.suggestNext(3, 8, List(3) { SetResult(8, 60.0, 8) }, "kg")!!
        assertEquals(62.5, next.weight, 0.001)
    }

    @Test
    fun lowerBodyJumpsMore() {
        val next = Progression.suggestNext(3, 5, List(3) { SetResult(5, 100.0) }, "kg", lowerBody = true)!!
        assertEquals(105.0, next.weight, 0.001)
    }

    @Test
    fun holdsWeightWhenRepsMissed() {
        val next = Progression.suggestNext(3, 8, listOf(SetResult(8, 60.0), SetResult(7, 60.0), SetResult(7, 60.0)), "kg")!!
        assertEquals(60.0, next.weight, 0.001)
    }

    @Test
    fun backsOffWhenRepsCollapse() {
        val next = Progression.suggestNext(3, 8, listOf(SetResult(8, 60.0), SetResult(5, 60.0), SetResult(4, 60.0)), "kg")!!
        assertTrue(next.weight < 60.0)
    }

    @Test
    fun highEffortRepeatsWeight() {
        val next = Progression.suggestNext(3, 8, List(3) { SetResult(8, 60.0, 10) }, "kg")!!
        assertEquals(60.0, next.weight, 0.001)
    }

    @Test
    fun bodyweightProgressesReps() {
        val next = Progression.suggestNext(3, 10, List(3) { SetResult(10, 0.0) })!!
        assertEquals(12, next.reps)
    }

    @Test
    fun epley() {
        assertEquals(100.0 * (1 + 5 / 30.0), Progression.estimatedOneRepMax(100.0, 5), 0.001)
        assertEquals(0.0, Progression.estimatedOneRepMax(0.0, 10), 0.001)
    }

    @Test
    fun deloadEveryNthWeek() {
        assertFalse(Progression.isDeloadWeek(0, 4))
        assertTrue(Progression.isDeloadWeek(3, 4))   // 4th week
        assertFalse(Progression.isDeloadWeek(4, 4))
        assertTrue(Progression.isDeloadWeek(7, 4))
    }

    @Test
    fun scheduleRotatesDays() {
        assertEquals(1, Schedule.nextPlanDay(null, 3))
        assertEquals(3, Schedule.nextPlanDay(2, 3))
        assertEquals(1, Schedule.nextPlanDay(3, 3))
        assertEquals(1, Schedule.plannedDay(LocalDate.of(2026, 12, 14), 3)) // Monday
        assertNull(Schedule.plannedDay(LocalDate.of(2026, 12, 15), 3))     // Tuesday
    }
}
