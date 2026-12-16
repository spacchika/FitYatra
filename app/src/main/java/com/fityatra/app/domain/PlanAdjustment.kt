package com.fityatra.app.domain

import org.json.JSONArray
import org.json.JSONObject

/** One exercise of today's workout as planned, before any readiness change. */
data class TodayExercise(
    val planExerciseId: Long,
    val exerciseId: Long,
    val name: String,
    val sets: Int,
    val reps: Int,
    val weight: Double
)

/** The new target for one exercise. [sets] = 0 means skip it today. */
data class AdjustedExercise(
    val planExerciseId: Long,
    val exerciseId: Long,
    val name: String,
    val originalSets: Int,
    val originalReps: Int,
    val originalWeight: Double,
    val sets: Int,
    val reps: Int,
    val weight: Double,
    val note: String = ""
) {
    val skipped get() = sets == 0
    val changed get() = sets != originalSets || reps != originalReps || weight != originalWeight
}

enum class AdjustmentMode { AS_PLANNED, REDUCE, RECOVERY }

/**
 * A readiness-based change to one day of the active plan. It is stored next to the day's readiness
 * score and applied only to today's workout, so the saved plan never changes.
 */
data class PlanAdjustment(
    val planId: Long,
    val planDay: Int,
    val mode: AdjustmentMode,
    val summary: String,
    val exercises: List<AdjustedExercise>,
    val recoveryActivities: List<String> = emptyList()
) {
    fun toJson(): String = JSONObject()
        .put("planId", planId).put("planDay", planDay).put("mode", mode.name).put("summary", summary)
        .put("exercises", JSONArray().apply {
            exercises.forEach {
                put(JSONObject().put("planExerciseId", it.planExerciseId).put("exerciseId", it.exerciseId).put("name", it.name)
                    .put("originalSets", it.originalSets).put("originalReps", it.originalReps).put("originalWeight", it.originalWeight)
                    .put("sets", it.sets).put("reps", it.reps).put("weight", it.weight).put("note", it.note))
            }
        })
        .put("recovery", JSONArray(recoveryActivities))
        .toString()

    /**
     * The same adjustment with every weight in [to] instead of [from]. Weights are plan targets, so
     * they are rounded to a loadable plate the same way the saved plan's targets are.
     */
    fun convertWeights(from: String, to: String): PlanAdjustment = if (from == to) this else copy(
        exercises = exercises.map {
            it.copy(
                originalWeight = WeightUnits.convertTarget(it.originalWeight, from, to),
                weight = WeightUnits.convertTarget(it.weight, from, to)
            )
        }
    )

    companion object {
        fun fromJson(json: String): PlanAdjustment? = runCatching {
            val o = JSONObject(json)
            val ex = o.getJSONArray("exercises")
            val rec = o.optJSONArray("recovery") ?: JSONArray()
            PlanAdjustment(
                o.getLong("planId"), o.getInt("planDay"), AdjustmentMode.valueOf(o.getString("mode")), o.getString("summary"),
                (0 until ex.length()).map { ex.getJSONObject(it) }.map {
                    AdjustedExercise(it.getLong("planExerciseId"), it.getLong("exerciseId"), it.getString("name"),
                        it.getInt("originalSets"), it.getInt("originalReps"), it.getDouble("originalWeight"),
                        it.getInt("sets"), it.getInt("reps"), it.getDouble("weight"), it.optString("note"))
                },
                (0 until rec.length()).map { rec.getString(it) }
            )
        }.getOrNull()
    }
}

object PlanAdjuster {

    /** The JSON shape the AI is asked to return. Kept here so the prompt and the parser can't drift. */
    const val AI_JSON_SHAPE = """{
  "mode": "AS_PLANNED" | "REDUCE" | "RECOVERY",
  "summary": "one or two sentences for the trainee",
  "exercises": [ { "id": <exercise id from the list>, "sets": <int, 0 = skip>, "reps": <int>, "weight": <number in the trainee's unit>, "note": "short reason" } ],
  "recovery": [ "recovery activity with duration", "..." ]
}"""

    /**
     * Parses the AI reply. The AI may only keep or lower each target: sets, reps and weight are capped
     * at the planned values, unknown exercise ids are ignored, and exercises it leaves out stay as planned.
     */
    fun parseAi(text: String, planId: Long, planDay: Int, planned: List<TodayExercise>, unit: String): PlanAdjustment? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val o = runCatching { JSONObject(text.substring(start, end + 1)) }.getOrNull() ?: return null
        val mode = runCatching { AdjustmentMode.valueOf(o.optString("mode").uppercase()) }.getOrDefault(AdjustmentMode.REDUCE)
        val byId = mutableMapOf<Long, JSONObject>()
        o.optJSONArray("exercises")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { byId[it.optLong("id", -1)] = it } }
        val exercises = planned.map { p ->
            val e = byId[p.exerciseId]
            if (e == null) same(p)
            else {
                val sets = e.optInt("sets", p.sets).coerceIn(0, p.sets)
                val reps = e.optInt("reps", p.reps).coerceIn(1, maxOf(1, p.reps))
                val w = if (p.weight > 0) Progression.roundToPlate(e.optDouble("weight", p.weight).coerceIn(0.0, p.weight), unit) else 0.0
                AdjustedExercise(p.planExerciseId, p.exerciseId, p.name, p.sets, p.reps, p.weight, sets, reps, w, e.optString("note").take(160))
            }
        }
        val rec = o.optJSONArray("recovery")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } } }.orEmpty()
        val summary = o.optString("summary").ifBlank { "Adjusted for today's readiness." }
        return PlanAdjustment(planId, planDay, mode, summary.take(400), exercises, rec.take(6))
    }

    /** Offline suggestion used when no AI key is set or the AI call fails. */
    fun rules(level: AdjustmentLevel, score: Int, planId: Long, planDay: Int, planned: List<TodayExercise>, unit: String): PlanAdjustment = when (level) {
        AdjustmentLevel.NONE -> PlanAdjustment(planId, planDay, AdjustmentMode.AS_PLANNED, "Readiness $score/10: train as planned.", planned.map(::same))
        AdjustmentLevel.LIGHT -> PlanAdjustment(planId, planDay, AdjustmentMode.REDUCE,
            "Readiness $score/10: one set fewer on each main lift, same weights. Stop each set 1-2 reps before failure.",
            planned.map { p -> if (p.sets > 2) p.adjust(sets = p.sets - 1, note = "One set fewer") else same(p) })
        AdjustmentLevel.REDUCE -> PlanAdjustment(planId, planDay, AdjustmentMode.REDUCE,
            "Readiness $score/10: about a third less volume and 10% lighter weights today.",
            planned.map { p ->
                p.adjust(
                    sets = maxOf(1, (p.sets * 2 + 2) / 3),
                    weight = if (p.weight > 0) Progression.roundToPlate(p.weight * 0.9, unit) else 0.0,
                    note = "Lighter and fewer sets"
                )
            })
        AdjustmentLevel.RECOVERY -> PlanAdjustment(planId, planDay, AdjustmentMode.RECOVERY,
            "Readiness $score/10: skip lifting today and recover. Your planned workout moves to your next session.",
            planned.map { it.adjust(sets = 0, note = "Skipped for recovery") },
            listOf("20-30 min easy walk", "10 min full-body mobility or stretching", "5 min slow breathing (4 s in, 6 s out)", "Aim for 8+ hours in bed tonight"))
    }

    private fun same(p: TodayExercise) = AdjustedExercise(p.planExerciseId, p.exerciseId, p.name, p.sets, p.reps, p.weight, p.sets, p.reps, p.weight)
    private fun TodayExercise.adjust(sets: Int = this.sets, reps: Int = this.reps, weight: Double = this.weight, note: String) =
        AdjustedExercise(planExerciseId, exerciseId, name, this.sets, this.reps, this.weight, sets, reps, weight, note)
}
