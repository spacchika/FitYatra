package com.fityatra.app

import com.fityatra.app.data.entities.RecoveryLog
import com.fityatra.app.domain.AdjustmentLevel
import com.fityatra.app.domain.HealthMetrics
import com.fityatra.app.domain.ReadinessScore
import org.junit.Assert.*
import org.junit.Test
import java.util.Date

class ReadinessScoreTest {
    private val goodNight = HealthMetrics(
        sleepMinutes = 8 * 60 + 10, deepMinutes = 95, remMinutes = 110, awakeMinutes = 15, hasSleepStages = true,
        restingHeartRate = 52.0, restingHeartRateBaseline = 55.0, hrvRmssd = 68.0, hrvBaseline = 60.0,
        stepsYesterday = 9000, stepsBaseline = 8500.0
    )
    private val badNight = HealthMetrics(
        sleepMinutes = 4 * 60 + 40, deepMinutes = 30, remMinutes = 35, awakeMinutes = 70, hasSleepStages = true,
        restingHeartRate = 62.0, restingHeartRateBaseline = 55.0, hrvRmssd = 42.0, hrvBaseline = 60.0,
        stepsYesterday = 21000, stepsBaseline = 8500.0, exerciseMinutesYesterday = 100
    )

    @Test fun noCoreDataGivesNoScore() {
        assertNull(ReadinessScore.calculate(HealthMetrics()))
        // Steps alone aren't enough to judge recovery.
        assertNull(ReadinessScore.calculate(HealthMetrics(stepsYesterday = 12000, exerciseMinutesYesterday = 30)))
    }

    @Test fun goodNightMeansTrainAsPlanned() {
        val r = ReadinessScore.calculate(goodNight, workoutsLast3Days = 1)!!
        assertTrue("score ${r.score}", r.score >= 8)
        assertEquals(AdjustmentLevel.NONE, r.level)
        assertTrue(r.missing.isEmpty())
    }

    @Test fun badNightAndHeavyLoadMeansRecovery() {
        val r = ReadinessScore.calculate(badNight, workoutsLast3Days = 3)!!
        assertTrue("score ${r.score}", r.score <= 3)
        assertEquals(AdjustmentLevel.RECOVERY, r.level)
        assertTrue(r.flags.any { it.contains("stress") })
        assertEquals("High", ReadinessScore.stressLevel(badNight))
    }

    @Test fun scoreStaysBetweenOneAndTen() {
        val worst = HealthMetrics(sleepMinutes = 60, restingHeartRate = 90.0, restingHeartRateBaseline = 50.0, hrvRmssd = 10.0, hrvBaseline = 80.0,
            respiratoryRate = 20.0, respiratoryRateBaseline = 14.0, oxygenSaturation = 90.0)
        assertEquals(1, ReadinessScore.calculate(worst, workoutsLast3Days = 5)!!.score)
        val best = goodNight.copy(sleepMinutes = 10 * 60, hrvRmssd = 90.0, restingHeartRate = 45.0)
        assertTrue(ReadinessScore.calculate(best, 0)!!.score <= 10)
    }

    @Test fun missingMetricsAreSkippedNotCountedAsZero() {
        val sleepOnly = HealthMetrics(sleepMinutes = 8 * 60)
        val r = ReadinessScore.calculate(sleepOnly, workoutsLast3Days = 1)!!
        assertTrue("score ${r.score}", r.score >= 9)
        assertTrue(r.missing.containsAll(listOf("HRV", "Resting heart rate", "Steps")))
    }

    @Test fun elevatedBreathingRateLowersScoreAndWarns() {
        val base = ReadinessScore.calculate(goodNight, 1)!!
        val ill = ReadinessScore.calculate(goodNight.copy(respiratoryRate = 17.5, respiratoryRateBaseline = 14.5), 1)!!
        assertEquals(base.score - 1, ill.score)
        assertTrue(ill.flags.any { it.contains("Breathing rate") })
    }

    @Test fun checkInIsIncludedWhenLogged() {
        val tired = RecoveryLog(date = Date(), sleepHours = 8.0, sleepQuality = 4, soreness = 5, energy = 1, stress = 5)
        val without = ReadinessScore.calculate(goodNight, 1)!!
        val with = ReadinessScore.calculate(goodNight, 1, tired)!!
        assertTrue(with.score < without.score)
        assertTrue(with.components.any { it.key == "check_in" })
    }

    @Test fun storedResultRoundTrips() {
        val r = ReadinessScore.calculate(badNight, 2)!!
        val back = ReadinessScore.fromStored(r.score, r.label, r.advice, r.toJson())
        assertEquals(r.level, back.level)
        assertEquals(r.components, back.components)
        assertEquals(r.flags, back.flags)
        assertEquals(r.missing, back.missing)
    }

    @Test fun bands() {
        assertEquals(AdjustmentLevel.NONE, ReadinessScore.band(8).third)
        assertEquals(AdjustmentLevel.LIGHT, ReadinessScore.band(6).third)
        assertEquals(AdjustmentLevel.REDUCE, ReadinessScore.band(4).third)
        assertEquals(AdjustmentLevel.RECOVERY, ReadinessScore.band(3).third)
    }
}
