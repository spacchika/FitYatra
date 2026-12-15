package com.fityatra.app.domain

import java.time.DayOfWeek
import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit

object Schedule {
    fun trainingWeekdays(daysPerWeek: Int): List<DayOfWeek> = when (daysPerWeek.coerceIn(1, 7)) {
        1 -> listOf(WEDNESDAY)
        2 -> listOf(MONDAY, THURSDAY)
        3 -> listOf(MONDAY, WEDNESDAY, FRIDAY)
        4 -> listOf(MONDAY, TUESDAY, THURSDAY, FRIDAY)
        5 -> listOf(MONDAY, TUESDAY, WEDNESDAY, FRIDAY, SATURDAY)
        6 -> listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY)
        else -> DayOfWeek.entries.toList()
    }

    /** Plan day planned for [date] (1-based), or null on rest days. */
    fun plannedDay(date: LocalDate, daysPerWeek: Int): Int? {
        val idx = trainingWeekdays(daysPerWeek).indexOf(date.dayOfWeek)
        return if (idx >= 0) idx + 1 else null
    }

    /** The next plan day to train after [lastCompletedDay]; rotates so missed days are not skipped. */
    fun nextPlanDay(lastCompletedDay: Int?, daysPerWeek: Int): Int =
        if (lastCompletedDay == null || daysPerWeek <= 0) 1 else (lastCompletedDay % daysPerWeek) + 1

    fun weeksSince(start: LocalDate, today: LocalDate): Int =
        (ChronoUnit.DAYS.between(start, today) / 7).toInt().coerceAtLeast(0)
}
