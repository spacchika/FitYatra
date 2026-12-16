package com.fityatra.app.domain

import com.fityatra.app.data.entities.RecoveryLog
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Overnight and recent health metrics read from Health Connect for one morning.
 * Every field is optional: devices write different subsets. Baselines are 14-day averages
 * of the days before today and are null when fewer than 3 days of data exist.
 */
data class HealthMetrics(
    val sleepMinutes: Int? = null,
    val deepMinutes: Int? = null,
    val remMinutes: Int? = null,
    val awakeMinutes: Int? = null,
    /** True when the sleep record has stage data (deep/REM/light). */
    val hasSleepStages: Boolean = false,
    val restingHeartRate: Double? = null,
    val restingHeartRateBaseline: Double? = null,
    val hrvRmssd: Double? = null,
    val hrvBaseline: Double? = null,
    val stepsYesterday: Long? = null,
    val stepsBaseline: Double? = null,
    val exerciseMinutesYesterday: Int? = null,
    val activeCaloriesYesterday: Double? = null,
    val respiratoryRate: Double? = null,
    val respiratoryRateBaseline: Double? = null,
    val oxygenSaturation: Double? = null
) {
    /** The score needs sleep or an overnight heart signal; steps alone are not enough. */
    val hasCoreData: Boolean get() = sleepMinutes != null || restingHeartRate != null || hrvRmssd != null
}

/** One input to the score: [score] is 0..1 (1 = fully recovered), [weight] its share before renormalising. */
data class ReadinessComponent(val key: String, val label: String, val value: String, val score: Double, val weight: Double)

data class ReadinessScoreResult(
    /** 1..10. */
    val score: Int,
    val label: String,
    val advice: String,
    val level: AdjustmentLevel,
    val components: List<ReadinessComponent>,
    /** Warnings that lowered the score (elevated breathing rate, low SpO2). */
    val flags: List<String>,
    /** Metrics that were not available today. */
    val missing: List<String>
) {
    fun toJson(): String = JSONObject()
        .put("components", JSONArray().apply {
            components.forEach { put(JSONObject().put("key", it.key).put("label", it.label).put("value", it.value).put("score", it.score).put("weight", it.weight)) }
        })
        .put("flags", JSONArray(flags))
        .put("missing", JSONArray(missing))
        .put("level", level.name)
        .put("advice", advice)
        .toString()
}

/** How much today's plan should change. */
enum class AdjustmentLevel { NONE, LIGHT, REDUCE, RECOVERY }

object ReadinessScore {
    const val NO_DATA_MESSAGE =
        "No Health Connect data for last night yet, so there is no readiness score today. Train as planned and listen to your body. " +
            "Wear your watch or ring to bed and check that it syncs to Health Connect."

    // Base weights; renormalised over the components that are present.
    private const val W_SLEEP = 0.30
    private const val W_SLEEP_QUALITY = 0.10
    private const val W_HRV = 0.20
    private const val W_RHR = 0.15
    private const val W_LOAD = 0.15
    private const val W_CHECK_IN = 0.15

    /**
     * Calculates the 1..10 readiness score on the device. Returns null when there is no sleep,
     * resting heart rate or HRV data, so the caller shows [NO_DATA_MESSAGE] and leaves the plan alone.
     *
     * @param workoutsLast3Days completed FitYatra workouts in the last 3 days (today included)
     * @param checkIn today's manual check-in, if the user logged one
     */
    fun calculate(m: HealthMetrics, workoutsLast3Days: Int = 0, checkIn: RecoveryLog? = null): ReadinessScoreResult? {
        if (!m.hasCoreData) return null
        val parts = mutableListOf<ReadinessComponent>()
        val missing = mutableListOf<String>()

        // Sleep duration: 4 h -> 0, 8 h -> 1.
        if (m.sleepMinutes != null) {
            val h = m.sleepMinutes / 60.0
            parts += ReadinessComponent("sleep", "Sleep", "${m.sleepMinutes / 60}h ${m.sleepMinutes % 60}m", ((h - 4.0) / 4.0).coerceIn(0.0, 1.0), W_SLEEP)
        } else missing += "Sleep"

        // Sleep quality from stages: deep + REM share (40%+ is excellent), minus time awake.
        if (m.sleepMinutes != null && m.sleepMinutes > 0 && m.hasSleepStages) {
            val restorative = ((m.deepMinutes ?: 0) + (m.remMinutes ?: 0)).toDouble() / m.sleepMinutes
            val awakePenalty = ((m.awakeMinutes ?: 0) / 60.0 * 0.25).coerceAtMost(0.5)
            val q = (restorative / 0.40 - awakePenalty).coerceIn(0.0, 1.0)
            parts += ReadinessComponent("sleep_quality", "Deep + REM sleep", "${(restorative * 100).roundToInt()}%", q, W_SLEEP_QUALITY)
        }

        // HRV (RMSSD): against personal baseline when we have one (+20% -> 1, -20% -> 0), else absolute.
        if (m.hrvRmssd != null) {
            val s = if (m.hrvBaseline != null && m.hrvBaseline > 0) 0.5 + (m.hrvRmssd / m.hrvBaseline - 1) * 2.5
            else (m.hrvRmssd - 20) / 60.0
            val vs = m.hrvBaseline?.let { " (usual ${it.roundToInt()})" } ?: ""
            parts += ReadinessComponent("hrv", "HRV", "${m.hrvRmssd.roundToInt()} ms$vs", s.coerceIn(0.0, 1.0), W_HRV)
        } else missing += "HRV"

        // Resting heart rate: 5 bpm above baseline -> 0, 5 below -> 1; else absolute (50 -> 1, 75 -> 0).
        if (m.restingHeartRate != null) {
            val s = if (m.restingHeartRateBaseline != null) 0.5 - (m.restingHeartRate - m.restingHeartRateBaseline) / 10.0
            else (75 - m.restingHeartRate) / 25.0
            val vs = m.restingHeartRateBaseline?.let { " (usual ${it.roundToInt()})" } ?: ""
            parts += ReadinessComponent("rhr", "Resting heart rate", "${m.restingHeartRate.roundToInt()} bpm$vs", s.coerceIn(0.0, 1.0), W_RHR)
        } else missing += "Resting heart rate"

        // Training load: FitYatra workouts in the last 3 days plus yesterday's activity from Health Connect.
        run {
            var s = 1.0 - 0.2 * (workoutsLast3Days - 1).coerceAtLeast(0)
            val ex = m.exerciseMinutesYesterday ?: 0
            s -= when { ex > 90 -> 0.2; ex > 45 -> 0.1; else -> 0.0 }
            val steps = m.stepsYesterday
            if (steps != null && steps > 15000 && (m.stepsBaseline == null || steps > m.stepsBaseline * 1.5)) s -= 0.1
            val desc = buildList {
                add("$workoutsLast3Days workout${if (workoutsLast3Days == 1) "" else "s"} in 3 days")
                if (ex > 0) add("$ex min exercise yesterday")
                if (steps != null) add("${"%,d".format(steps)} steps")
            }.joinToString(", ")
            parts += ReadinessComponent("load", "Training load", desc, s.coerceIn(0.0, 1.0), W_LOAD)
        }
        if (m.stepsYesterday == null) missing += "Steps"

        // Optional manual check-in: energy, soreness and how stressed the user feels.
        if (checkIn != null) {
            val energy = (checkIn.energy - 1) / 4.0
            val soreness = 1 - (checkIn.soreness - 1) / 4.0
            val stress = 1 - (checkIn.stress - 1) / 4.0
            parts += ReadinessComponent("check_in", "How you feel", "energy ${checkIn.energy}/5, soreness ${checkIn.soreness}/5, stress ${checkIn.stress}/5",
                (energy + soreness + stress) / 3, W_CHECK_IN)
        }

        // Health Connect has no stress record, so physiological stress is read from HRV and resting HR.
        val stress = stressLevel(m)

        val totalWeight = parts.sumOf { it.weight }
        val weighted = parts.sumOf { it.score * it.weight } / totalWeight
        var score = (1 + 9 * weighted).roundToInt()

        val flags = mutableListOf<String>()
        if (m.respiratoryRate != null && m.respiratoryRateBaseline != null && m.respiratoryRate - m.respiratoryRateBaseline >= 2) {
            flags += "Breathing rate is ${"%.1f".format(m.respiratoryRate)}/min, above your usual ${"%.1f".format(m.respiratoryRateBaseline)}. This can be an early sign of illness."
            score -= 1
        }
        if (m.oxygenSaturation != null && m.oxygenSaturation < 94) {
            flags += "Overnight blood oxygen was ${m.oxygenSaturation.roundToInt()}%."
            score -= 1
        }
        if (stress == "High") flags += "Physiological stress looks high (HRV down and resting heart rate up)."
        score = score.coerceIn(1, 10)

        val (label, advice, level) = band(score)
        return ReadinessScoreResult(score, label, advice, level, parts, flags, missing)
    }

    /** Low / Normal / High from HRV and resting HR against baseline, or null without baselines. */
    fun stressLevel(m: HealthMetrics): String? {
        val signals = mutableListOf<Double>()
        if (m.hrvRmssd != null && m.hrvBaseline != null && m.hrvBaseline > 0) signals += (1 - m.hrvRmssd / m.hrvBaseline) * 5      // -20% HRV -> +1
        if (m.restingHeartRate != null && m.restingHeartRateBaseline != null) signals += (m.restingHeartRate - m.restingHeartRateBaseline) / 5.0 // +5 bpm -> +1
        if (signals.isEmpty()) return null
        val avg = signals.average()
        return when { avg >= 0.8 -> "High"; avg <= -0.5 -> "Low"; else -> "Normal" }
    }

    fun band(score: Int): Triple<String, String, AdjustmentLevel> = when {
        score >= 9 -> Triple("Peak", "Fully recovered. A good day to push for a PR.", AdjustmentLevel.NONE)
        score >= 8 -> Triple("Ready", "Well recovered. Train as planned.", AdjustmentLevel.NONE)
        score >= 6 -> Triple("Moderate", "Mostly recovered. Train, but keep 1-2 reps in reserve and trim a little volume.", AdjustmentLevel.LIGHT)
        score >= 4 -> Triple("Low", "Under-recovered. Cut volume and load today.", AdjustmentLevel.REDUCE)
        else -> Triple("Recover", "Your body needs rest. Take a recovery day: walk, stretch, sleep early.", AdjustmentLevel.RECOVERY)
    }

    /** Rebuilds a result from what was stored for the day (score, label, advice and [toJson] output). */
    fun fromStored(score: Int, label: String, advice: String, json: String): ReadinessScoreResult {
        val level = runCatching { AdjustmentLevel.valueOf(JSONObject(json).getString("level")) }.getOrDefault(band(score).third)
        return ReadinessScoreResult(score, label, advice, level, parseComponents(json), parseStrings(json, "flags"), parseStrings(json, "missing"))
    }

    fun parseComponents(json: String): List<ReadinessComponent> = runCatching {
        val a = JSONObject(json).getJSONArray("components")
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            ReadinessComponent(it.getString("key"), it.getString("label"), it.getString("value"), it.getDouble("score"), it.getDouble("weight"))
        }
    }.getOrDefault(emptyList())

    fun parseStrings(json: String, key: String): List<String> = runCatching {
        val a = JSONObject(json).getJSONArray(key)
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())
}
