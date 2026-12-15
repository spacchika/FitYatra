package com.fityatra.app.pose

import com.fityatra.app.pose.Joint.*
import com.fityatra.app.pose.PoseMath.angle
import com.fityatra.app.pose.PoseMath.distance
import com.fityatra.app.pose.PoseMath.leanFromVertical
import com.fityatra.app.pose.PoseMath.mid
import com.fityatra.app.pose.PoseMath.tiltFromHorizontal
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Turns a stream of pose frames into rep counts, live cues and a scored summary.
 * Pure Kotlin so it can be unit tested without a camera.
 */
class FormAnalyzer(val exercise: FormExercise) {

    private enum class Phase { UNKNOWN, TOP, BOTTOM }

    private data class RepRange(val down: Double, val up: Double)

    private val range: RepRange? = when (exercise) {
        FormExercise.SQUAT -> RepRange(115.0, 155.0)
        FormExercise.LUNGE -> RepRange(115.0, 155.0)
        FormExercise.HINGE -> RepRange(125.0, 160.0)
        FormExercise.PUSH_UP -> RepRange(110.0, 150.0)
        FormExercise.OVERHEAD_PRESS -> RepRange(95.0, 150.0)
        FormExercise.BICEP_CURL -> RepRange(75.0, 140.0)
        FormExercise.PLANK, FormExercise.POSTURE -> null
    }

    private var smoothed: Double? = null
    private var phase = Phase.UNKNOWN
    private var reps = 0
    private var firstTs = -1L
    private var lastTs = -1L
    private var lastVisibleTs = -1L
    private var visibleMs = 0L

    // Current rep tracking
    private var bottomAngle = Double.MAX_VALUE
    private var bottomFeatures: Map<String, Double> = emptyMap()
    private var topAngle = -1.0
    private var topFeatures: Map<String, Double> = emptyMap()
    private val repMax = mutableMapOf<String, Double>()
    private val repMin = mutableMapOf<String, Double>()
    private var repStartTs = -1L

    // Totals
    private val issues = linkedMapOf<String, FormIssue>()
    private val repBottomAngles = mutableListOf<Double>()
    private val repTopAngles = mutableListOf<Double>()
    private val repDurations = mutableListOf<Double>()
    private val featureSums = mutableMapOf<String, Pair<Double, Int>>()
    private val bottomFeatureSums = mutableMapOf<String, Pair<Double, Int>>()
    private var repsWithIssues = 0
    private var goodHoldFrames = 0
    private var badHoldFrames = 0
    private var lastCue: String? = null
    private var lastCueTs = 0L

    fun onFrame(frame: PoseFrame): LiveFeedback {
        if (firstTs < 0) firstTs = frame.timestampMs
        lastTs = frame.timestampMs
        val features = features(frame)
        val main = features[MAIN]
        val inFrame = main != null
        if (!inFrame) {
            lastVisibleTs = -1L
            return LiveFeedback(reps, "Not in frame", null, "Step back so your whole body is visible", false, (visibleMs / 1000).toInt())
        }
        if (lastVisibleTs >= 0) visibleMs += (frame.timestampMs - lastVisibleTs).coerceIn(0, 500)
        lastVisibleTs = frame.timestampMs
        features.forEach { (k, v) -> featureSums[k] = (featureSums[k]?.let { it.first + v to it.second + 1 } ?: (v to 1)) }

        if (exercise.isHold) return onHoldFrame(frame, features)

        val s = smoothed?.let { it * 0.5 + main!! * 0.5 } ?: main!!
        smoothed = s
        features.forEach { (k, v) ->
            repMax[k] = maxOf(repMax[k] ?: v, v)
            repMin[k] = minOf(repMin[k] ?: v, v)
        }
        val r = range!!
        when (phase) {
            Phase.UNKNOWN -> {
                if (s > r.up) { phase = Phase.TOP; topAngle = s; topFeatures = features }
                else if (s < r.down) { phase = Phase.BOTTOM; repStartTs = frame.timestampMs }
            }
            Phase.TOP -> if (s < r.down) {
                // The previous rep's lockout is known now; score it, then start the next rep.
                if (pendingRep) scorePendingRep(frame.timestampMs)
                phase = Phase.BOTTOM
                resetRep(frame.timestampMs)
            }
            Phase.BOTTOM -> if (s > r.up) {
                phase = Phase.TOP
                reps++
                pendingRep = true
                repEndTs = frame.timestampMs
                topAngle = s; topFeatures = features
            }
        }
        if (phase == Phase.BOTTOM) {
            if (s < bottomAngle) { bottomAngle = s; bottomFeatures = features }
        } else if (phase == Phase.TOP && s > topAngle) {
            topAngle = s; topFeatures = features
        }
        val cue = lastCue?.takeIf { frame.timestampMs - lastCueTs < 2500 }
        return LiveFeedback(reps, if (phase == Phase.BOTTOM) "Down" else "Up", s, cue, true)
    }

    private var pendingRep = false
    private var repEndTs = -1L

    private fun resetRep(ts: Long) {
        repStartTs = ts
        bottomAngle = Double.MAX_VALUE
        bottomFeatures = emptyMap()
        topAngle = -1.0
        topFeatures = emptyMap()
        repMax.clear(); repMin.clear()
    }

    private fun scorePendingRep(ts: Long) {
        pendingRep = false
        if (bottomAngle == Double.MAX_VALUE) return
        repBottomAngles += bottomAngle
        if (topAngle > 0) repTopAngles += topAngle
        if (repStartTs >= 0 && repEndTs > repStartTs) repDurations += (repEndTs - repStartTs) / 1000.0
        bottomFeatures.forEach { (k, v) -> bottomFeatureSums[k] = (bottomFeatureSums[k]?.let { it.first + v to it.second + 1 } ?: (v to 1)) }
        val found = checkRep(bottomAngle, bottomFeatures, topFeatures, repMax, repMin)
        if (found.isNotEmpty()) {
            repsWithIssues++
            found.forEach { addIssue(it) }
            lastCue = found.first().title
        } else {
            lastCue = "Good rep"
        }
        lastCueTs = ts
    }

    private fun addIssue(i: FormIssue) {
        val prev = issues[i.code]
        issues[i.code] = prev?.copy(occurrences = prev.occurrences + 1) ?: i
    }

    private fun onHoldFrame(frame: PoseFrame, f: Map<String, Double>): LiveFeedback {
        var cue: String? = null
        if (exercise == FormExercise.PLANK) {
            val line = f[MAIN]!!
            if (line >= 163) goodHoldFrames++ else {
                badHoldFrames++
                val sag = (f["hipOffset"] ?: 0.0) > 0
                val issue = if (sag) FormIssue("hips_sag", "Hips sagging", "Squeeze glutes and brace your abs so shoulders, hips and ankles form one line.")
                else FormIssue("hips_pike", "Hips too high", "Lower your hips until they line up with shoulders and ankles.")
                addIssue(issue)
                cue = issue.title
            }
        } else {
            goodHoldFrames++
        }
        return LiveFeedback(0, "Hold", f[MAIN], cue, true, (visibleMs / 1000).toInt())
    }

    fun finish(): FormSummary {
        if (pendingRep) scorePendingRep(lastTs)
        val duration = if (firstTs >= 0) ((lastTs - firstTs) / 1000).toInt() else 0
        val metrics = linkedMapOf<String, Double>()
        featureSums.forEach { (k, v) -> if (k != MAIN) metrics["avg_$k"] = round1(v.first / v.second) }
        bottomFeatureSums.forEach { (k, v) -> if (k != MAIN) metrics["bottom_$k"] = round1(v.first / v.second) }
        if (repBottomAngles.isNotEmpty()) metrics["avgBottomAngle"] = round1(repBottomAngles.average())
        if (repTopAngles.isNotEmpty()) metrics["avgTopAngle"] = round1(repTopAngles.average())
        if (repDurations.isNotEmpty()) metrics["avgRepSeconds"] = round1(repDurations.average())
        if (exercise.isHold) metrics["holdSeconds"] = (visibleMs / 1000.0)

        val postureIssues = postureIssues(metrics)
        val posture = postureScore(metrics)
        val allIssues = issues.values.toMutableList()
        val formScore: Int
        if (exercise == FormExercise.POSTURE) {
            allIssues += postureIssues
            formScore = posture
        } else if (exercise.isHold) {
            val total = goodHoldFrames + badHoldFrames
            formScore = if (total == 0) 0 else (100.0 * goodHoldFrames / total).roundToInt()
        } else if (reps == 0) {
            allIssues += FormIssue("no_reps", "No reps detected", "Film side-on with your whole body in frame and move through the full range.")
            formScore = 0
        } else {
            // Each issue costs up to its weight, scaled by how many reps showed it.
            var penalty = 0.0
            issues.values.forEach { penalty += 30.0 * (it.occurrences.toDouble() / reps).coerceAtMost(1.0) }
            formScore = (100 - penalty).roundToInt().coerceIn(0, 100)
        }
        val repsOrSeconds = if (exercise.isHold) (visibleMs / 1000).toInt() else reps
        return FormSummary(exercise, repsOrSeconds, duration, formScore, posture, metrics, allIssues)
    }

    // ---- Features ----

    private fun features(f: PoseFrame): Map<String, Double> {
        val side = f.bestSide()
        val shoulder = f.side(side, LEFT_SHOULDER, RIGHT_SHOULDER)
        val elbow = f.side(side, LEFT_ELBOW, RIGHT_ELBOW)
        val wrist = f.side(side, LEFT_WRIST, RIGHT_WRIST)
        val hip = f.side(side, LEFT_HIP, RIGHT_HIP)
        val knee = f.side(side, LEFT_KNEE, RIGHT_KNEE)
        val ankle = f.side(side, LEFT_ANKLE, RIGHT_ANKLE)
        val ear = f.side(side, LEFT_EAR, RIGHT_EAR)
        val out = mutableMapOf<String, Double>()
        val torsoLen = if (shoulder != null && hip != null) distance(shoulder, hip).coerceAtLeast(1.0) else null

        if (shoulder != null && hip != null) out["torsoLean"] = leanFromVertical(hip, shoulder)
        val ls = f.visible(LEFT_SHOULDER); val rs = f.visible(RIGHT_SHOULDER)
        val lh = f.visible(LEFT_HIP); val rh = f.visible(RIGHT_HIP)
        if (ls != null && rs != null && torsoLen != null && distance(ls, rs) / torsoLen > 0.35) {
            out["shoulderTilt"] = tiltFromHorizontal(ls, rs)
            if (lh != null && rh != null) out["hipTilt"] = tiltFromHorizontal(lh, rh)
            out["frontView"] = 1.0
        } else {
            out["frontView"] = 0.0
            if (ear != null && shoulder != null && torsoLen != null) out["headForward"] = abs(ear.x - shoulder.x) / torsoLen
        }

        when (exercise) {
            FormExercise.SQUAT -> {
                val lk = kneeAngle(f, Side.LEFT); val rk = kneeAngle(f, Side.RIGHT)
                val k = listOfNotNull(lk, rk).takeIf { it.isNotEmpty() }?.average()
                if (k != null) out[MAIN] = k
                if (lk != null && rk != null) out["kneeAsymmetry"] = abs(lk - rk)
                val lK = f.visible(LEFT_KNEE); val rK = f.visible(RIGHT_KNEE)
                val lA = f.visible(LEFT_ANKLE); val rA = f.visible(RIGHT_ANKLE)
                if (out["frontView"] == 1.0 && lK != null && rK != null && lA != null && rA != null) {
                    val ankleW = distance(lA, rA)
                    if (ankleW > 1) out["kneeWidthRatio"] = distance(lK, rK) / ankleW
                }
            }
            FormExercise.LUNGE -> {
                val ks = listOfNotNull(kneeAngle(f, Side.LEFT), kneeAngle(f, Side.RIGHT))
                if (ks.isNotEmpty()) { out[MAIN] = ks.min(); out["backKnee"] = ks.max() }
            }
            FormExercise.HINGE -> {
                if (shoulder != null && hip != null && knee != null) out[MAIN] = angle(shoulder, hip, knee)
                if (hip != null && knee != null && ankle != null) out["knee"] = angle(hip, knee, ankle)
            }
            FormExercise.PUSH_UP, FormExercise.PLANK -> {
                if (exercise == FormExercise.PUSH_UP && shoulder != null && elbow != null && wrist != null) out[MAIN] = angle(shoulder, elbow, wrist)
                if (shoulder != null && hip != null && ankle != null) {
                    val line = angle(shoulder, hip, ankle)
                    out["bodyLine"] = line
                    // Positive when the hip sits below the shoulder-ankle line (sagging).
                    val t = ((hip.x - shoulder.x) / (ankle.x - shoulder.x).let { if (abs(it) < 1) 1f else it }).coerceIn(0f, 1f)
                    val lineY = shoulder.y + (ankle.y - shoulder.y) * t
                    out["hipOffset"] = (hip.y - lineY).toDouble()
                    if (exercise == FormExercise.PLANK) out[MAIN] = line
                }
            }
            FormExercise.OVERHEAD_PRESS, FormExercise.BICEP_CURL -> {
                if (shoulder != null && elbow != null && wrist != null) out[MAIN] = angle(shoulder, elbow, wrist)
                if (torsoLen != null && shoulder != null) {
                    if (wrist != null) out["wristForward"] = abs(wrist.x - shoulder.x) / torsoLen
                    if (elbow != null) out["elbowDrift"] = abs(elbow.x - shoulder.x) / torsoLen
                }
            }
            FormExercise.POSTURE -> {
                if (shoulder != null && hip != null && (ankle != null || (lh != null && rh != null))) out[MAIN] = out["torsoLean"] ?: 0.0
                if (ls != null && rs != null && lh != null && rh != null) {
                    out["shoulderHipShift"] = abs(mid(ls, rs).x - mid(lh, rh).x) / (torsoLen ?: 1.0)
                }
            }
        }
        return out
    }

    private fun kneeAngle(f: PoseFrame, side: Side): Double? {
        val hip = f.side(side, LEFT_HIP, RIGHT_HIP) ?: return null
        val knee = f.side(side, LEFT_KNEE, RIGHT_KNEE) ?: return null
        val ankle = f.side(side, LEFT_ANKLE, RIGHT_ANKLE) ?: return null
        return angle(hip, knee, ankle)
    }

    // ---- Rules ----

    private fun checkRep(
        bottom: Double,
        b: Map<String, Double>,
        top: Map<String, Double>,
        max: Map<String, Double>,
        min: Map<String, Double>
    ): List<FormIssue> {
        val out = mutableListOf<FormIssue>()
        when (exercise) {
            FormExercise.SQUAT -> {
                if (bottom > 100) out += FormIssue("squat_depth", "Squat too shallow", "Sit down until your hip crease is level with or below your knees. Widen your stance a little if mobility limits you.")
                if ((b["torsoLean"] ?: 0.0) > 50 && b["frontView"] == 0.0) out += FormIssue("squat_lean", "Chest falling forward", "Brace your core, keep your chest proud and push knees out. Heels on small plates or a goblet squat can help.")
                if ((b["kneeWidthRatio"] ?: 1.0) < 0.8) out += FormIssue("knee_valgus", "Knees caving in", "Push your knees out over your toes on the way up. Lighten the load and add banded glute work.")
                if ((b["kneeAsymmetry"] ?: 0.0) > 15) out += FormIssue("squat_shift", "Uneven between legs", "Keep weight even through both feet. Check ankle mobility on the side that bends less.")
            }
            FormExercise.LUNGE -> {
                if (bottom > 105) out += FormIssue("lunge_depth", "Lunge too shallow", "Lower until your back knee nearly touches the floor.")
                if ((b["torsoLean"] ?: 0.0) > 30) out += FormIssue("lunge_lean", "Leaning forward", "Stay tall with ribs stacked over hips.")
            }
            FormExercise.HINGE -> {
                if (top.isNotEmpty() && (top[MAIN] ?: 180.0) < 165) out += FormIssue("hinge_lockout", "Incomplete lockout", "Finish every rep standing tall: squeeze your glutes until hips are fully through.")
                if ((top["torsoLean"] ?: 0.0) > 15 && (top[MAIN] ?: 0.0) >= 165) out += FormIssue("hinge_overextend", "Leaning back at the top", "Stop when your hips are under your shoulders. Don't lean back.")
                if ((b["knee"] ?: 180.0) < 95) out += FormIssue("hinge_squat", "Hips dropping too low", "This is a hinge, not a squat: push hips back and keep shins close to vertical.")
            }
            FormExercise.PUSH_UP -> {
                if (bottom > 100) out += FormIssue("pushup_depth", "Partial push-up", "Lower until your chest is about a fist from the floor.")
                val worstLine = min["bodyLine"] ?: 180.0
                if (worstLine < 160) {
                    out += if ((max["hipOffset"] ?: 0.0) > 0) FormIssue("hips_sag", "Hips sagging", "Squeeze glutes and brace abs to keep one straight line from head to heels.")
                    else FormIssue("hips_pike", "Hips piking up", "Lower your hips in line with shoulders and ankles.")
                }
            }
            FormExercise.OVERHEAD_PRESS -> {
                if (top.isNotEmpty() && (top[MAIN] ?: 180.0) < 160) out += FormIssue("press_lockout", "Incomplete lockout", "Press until your arms are straight with biceps by your ears.")
                if ((top["torsoLean"] ?: 0.0) > 15) out += FormIssue("press_lean", "Leaning back", "Squeeze glutes and brace so the press stays vertical.")
                if ((top["wristForward"] ?: 0.0) > 0.3) out += FormIssue("press_path", "Bar drifting forward", "Move your head back and press straight up over mid-foot.")
            }
            FormExercise.BICEP_CURL -> {
                if (bottom > 70) out += FormIssue("curl_top", "Partial curl", "Curl until your forearm nearly touches your bicep.")
                if (top.isNotEmpty() && (top[MAIN] ?: 180.0) < 145) out += FormIssue("curl_bottom", "Not lowering fully", "Lower until your arm is nearly straight on every rep.")
                if ((max["elbowDrift"] ?: 0.0) > 0.35) out += FormIssue("curl_elbow", "Elbows drifting forward", "Pin your elbows to your sides.")
                val swing = (max["torsoLean"] ?: 0.0) - (min["torsoLean"] ?: 0.0)
                if (swing > 12) out += FormIssue("curl_swing", "Swinging your body", "Use a lighter weight and keep your torso still.")
            }
            else -> {}
        }
        return out
    }

    private fun postureIssues(m: Map<String, Double>): List<FormIssue> {
        val out = mutableListOf<FormIssue>()
        val st = m["avg_shoulderTilt"]; val ht = m["avg_hipTilt"]; val hf = m["avg_headForward"]; val lean = m["avg_torsoLean"]
        if (st != null && st > 3) out += FormIssue("shoulder_tilt", "Uneven shoulders", "One shoulder sits higher. Stretch the high side, strengthen the low side's upper back, and switch the side you carry bags on.")
        if (ht != null && ht > 3) out += FormIssue("hip_tilt", "Uneven hips", "Stand with weight on both feet. Side planks and clamshells strengthen the hip stabilisers.")
        if (hf != null && hf > 0.25) out += FormIssue("forward_head", "Forward head posture", "Do chin tucks and upper-back extensions daily, and raise your screen to eye level.")
        if (lean != null && lean > 8 && (m["avg_frontView"] ?: 0.0) < 0.5) out += FormIssue("trunk_lean", "Leaning trunk", "Stack ribs over hips. Strengthen glutes and core and stretch hip flexors.")
        if ((m["avg_shoulderHipShift"] ?: 0.0) > 0.12) out += FormIssue("lateral_shift", "Shifted to one side", "Your shoulders sit off-centre over your hips. Practise standing with even weight and work on single-leg balance.")
        return out
    }

    private fun postureScore(m: Map<String, Double>): Int {
        var p = 100.0
        m["avg_shoulderTilt"]?.let { p -= ((it - 2).coerceAtLeast(0.0) * 4) }
        m["avg_hipTilt"]?.let { p -= ((it - 2).coerceAtLeast(0.0) * 4) }
        m["avg_headForward"]?.let { p -= ((it - 0.15).coerceAtLeast(0.0) * 100) }
        if ((m["avg_frontView"] ?: 0.0) < 0.5) m["avg_torsoLean"]?.let { if (exercise == FormExercise.POSTURE) p -= ((it - 5).coerceAtLeast(0.0) * 2) }
        m["avg_shoulderHipShift"]?.let { p -= ((it - 0.05).coerceAtLeast(0.0) * 100) }
        return p.roundToInt().coerceIn(0, 100)
    }

    private fun round1(v: Double) = (v * 10).roundToInt() / 10.0

    companion object { const val MAIN = "main" }
}
