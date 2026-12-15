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
 * Turns a stream of pose frames into rep counts, live metrics, per-rep deviations and a scored summary.
 * Pure Kotlin so it can be unit tested without a camera.
 */
class FormAnalyzer(val exercise: FormExercise) {

    private enum class Phase { UNKNOWN, TOP, BOTTOM }

    private data class RepRange(val down: Double, val up: Double)

    /** Joint chains the [FormExercise.GENERAL] mode can track. */
    private enum class Chain(val label: String) {
        KNEE("Knee"), HIP("Hip"), ELBOW("Elbow"), SHOULDER("Shoulder");

        fun joints(side: Side): List<Joint> = when (this) {
            KNEE -> listOf(j(side, LEFT_HIP, RIGHT_HIP), j(side, LEFT_KNEE, RIGHT_KNEE), j(side, LEFT_ANKLE, RIGHT_ANKLE))
            HIP -> listOf(j(side, LEFT_SHOULDER, RIGHT_SHOULDER), j(side, LEFT_HIP, RIGHT_HIP), j(side, LEFT_KNEE, RIGHT_KNEE))
            ELBOW -> listOf(j(side, LEFT_SHOULDER, RIGHT_SHOULDER), j(side, LEFT_ELBOW, RIGHT_ELBOW), j(side, LEFT_WRIST, RIGHT_WRIST))
            SHOULDER -> listOf(j(side, LEFT_HIP, RIGHT_HIP), j(side, LEFT_SHOULDER, RIGHT_SHOULDER), j(side, LEFT_ELBOW, RIGHT_ELBOW))
        }
    }

    private val fixedRange: RepRange? = when (exercise) {
        FormExercise.SQUAT -> RepRange(115.0, 155.0)
        FormExercise.LUNGE -> RepRange(115.0, 155.0)
        FormExercise.HINGE -> RepRange(125.0, 160.0)
        FormExercise.PUSH_UP -> RepRange(110.0, 150.0)
        FormExercise.BENCH_PRESS -> RepRange(110.0, 150.0)
        FormExercise.OVERHEAD_PRESS -> RepRange(95.0, 150.0)
        FormExercise.BICEP_CURL -> RepRange(75.0, 140.0)
        FormExercise.ROW -> RepRange(110.0, 145.0)
        FormExercise.VERTICAL_PULL -> RepRange(110.0, 145.0)
        FormExercise.RAISE -> RepRange(115.0, 150.0)
        FormExercise.TRICEP_EXTENSION -> RepRange(110.0, 145.0)
        FormExercise.PLANK, FormExercise.POSTURE, FormExercise.GENERAL -> null
    }

    /** Main-joint value a rep must reach at its most bent point (lower is deeper), if the movement has one. */
    private val depthTarget: Double? = when (exercise) {
        FormExercise.SQUAT -> 100.0
        FormExercise.LUNGE -> 105.0
        FormExercise.PUSH_UP, FormExercise.BENCH_PRESS -> 100.0
        FormExercise.BICEP_CURL -> 70.0
        FormExercise.ROW -> 95.0
        FormExercise.VERTICAL_PULL -> 90.0
        FormExercise.RAISE -> 105.0 // 180 - 75° of arm raise
        FormExercise.TRICEP_EXTENSION -> 95.0
        else -> null
    }

    /** Main-joint value a rep must reach at its most open point, if the movement has one. */
    private val lockoutTarget: Double? = when (exercise) {
        FormExercise.HINGE -> 165.0
        FormExercise.OVERHEAD_PRESS -> 160.0
        FormExercise.BENCH_PRESS -> 155.0
        FormExercise.BICEP_CURL -> 145.0
        FormExercise.ROW, FormExercise.VERTICAL_PULL -> 150.0
        FormExercise.TRICEP_EXTENSION -> 155.0
        else -> null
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
    private var pendingRep = false
    private var repEndTs = -1L
    private var prevRepEndTs = -1L
    private var lastKeyBottom = Double.MAX_VALUE
    private var lastKeyTop = -1.0

    // GENERAL mode: the chain that moves most, and its observed range
    private val chainMin = mutableMapOf<Chain, Double>()
    private val chainMax = mutableMapOf<Chain, Double>()
    private var chain: Chain? = null

    // Totals
    private val issues = linkedMapOf<String, FormIssue>()
    private val repBottomAngles = mutableListOf<Double>()
    private val repTopAngles = mutableListOf<Double>()
    private val repDurations = mutableListOf<Double>()
    private val repRoms = mutableListOf<Double>()
    private val featureSums = mutableMapOf<String, Pair<Double, Int>>()
    private val bottomFeatureSums = mutableMapOf<String, Pair<Double, Int>>()
    private var repsWithIssues = 0
    private var goodHoldFrames = 0
    private var badHoldFrames = 0
    private var lastCue: String? = null
    private var lastCueTs = 0L
    private var lastRepScore: Int? = null
    private var lastRepSeconds: Double? = null
    private val scored = mutableListOf<RepResult>()

    // Timing shown live
    private var movementStartTs = -1L
    private var lastRepDoneTs = -1L
    private val repIntervals = mutableListOf<Double>()
    private var goodHoldMs = 0L
    private var streakMs = 0L
    private var bestStreakMs = 0L

    /** Reps scored since the last call. The camera pairs them with the snapshots it kept for each [KeyFrame]. */
    fun takeScoredReps(): List<RepResult> = scored.toList().also { scored.clear() }

    fun onFrame(frame: PoseFrame): LiveFeedback {
        if (firstTs < 0) firstTs = frame.timestampMs
        lastTs = frame.timestampMs
        val elapsed = ((frame.timestampMs - firstTs) / 1000).toInt()
        val features = features(frame).toMutableMap()
        if (exercise == FormExercise.GENERAL) {
            if (!trackChains(features)) {
                val anyVisible = features.keys.any { it.startsWith("chain_") }
                return LiveFeedback(0, if (anyVisible) "Calibrating" else "Not in frame", null,
                    if (anyVisible) "Start your first rep so the joint that moves can be found" else "Step back so your body is visible",
                    anyVisible, metrics = timingMetrics(frame.timestampMs), elapsedSeconds = elapsed)
            }
        }
        val main = features[MAIN]
        if (main == null) {
            lastVisibleTs = -1L
            streakMs = 0
            return LiveFeedback(reps, "Not in frame", null, "Step back so your whole body is visible", false, (visibleMs / 1000).toInt(),
                metrics = timingMetrics(frame.timestampMs), lastRepScore = lastRepScore, scoreSoFar = scoreSoFar(), elapsedSeconds = elapsed)
        }
        val dt = if (lastVisibleTs >= 0) (frame.timestampMs - lastVisibleTs).coerceIn(0, 500) else 0L
        visibleMs += dt
        lastVisibleTs = frame.timestampMs
        features.forEach { (k, v) -> if (!k.startsWith("chain_")) featureSums[k] = (featureSums[k]?.let { it.first + v to it.second + 1 } ?: (v to 1)) }

        if (exercise.isHold) return onHoldFrame(features, elapsed, dt, frame.timestampMs)

        val s = smoothed?.let { it * 0.5 + main * 0.5 } ?: main
        smoothed = s
        features.forEach { (k, v) ->
            repMax[k] = maxOf(repMax[k] ?: v, v)
            repMin[k] = minOf(repMin[k] ?: v, v)
        }
        val r = repRange()!!
        var key: KeyFrame? = null
        when (phase) {
            Phase.UNKNOWN -> {
                if (s > r.up) { phase = Phase.TOP; topAngle = s; topFeatures = features; key = KeyFrame.TOP; lastKeyTop = s }
                else if (s < r.down) { phase = Phase.BOTTOM; repStartTs = frame.timestampMs; if (movementStartTs < 0) movementStartTs = frame.timestampMs }
            }
            Phase.TOP -> if (s < r.down) {
                // The previous rep's lockout is known now; score it, then start the next rep.
                if (pendingRep) scorePendingRep(frame.timestampMs)
                if (movementStartTs < 0) movementStartTs = frame.timestampMs
                phase = Phase.BOTTOM
                resetRep(frame.timestampMs)
            }
            Phase.BOTTOM -> if (s > r.up) {
                phase = Phase.TOP
                reps++
                pendingRep = true
                prevRepEndTs = repEndTs
                repEndTs = frame.timestampMs
                // Rep-to-rep time: from the previous rep's finish (or the first movement) to this one's.
                val from = if (lastRepDoneTs >= 0) lastRepDoneTs else movementStartTs
                if (from >= 0 && frame.timestampMs > from) repIntervals += (frame.timestampMs - from) / 1000.0
                lastRepDoneTs = frame.timestampMs
                topAngle = s; topFeatures = features
                key = KeyFrame.TOP; lastKeyTop = s
            }
        }
        if (phase == Phase.BOTTOM) {
            if (s < bottomAngle) {
                bottomAngle = s; bottomFeatures = features
                if (s < lastKeyBottom - 1.5) { key = KeyFrame.BOTTOM; lastKeyBottom = s }
            }
        } else if (phase == Phase.TOP && s > topAngle) {
            topAngle = s; topFeatures = features
            if (s > lastKeyTop + 1.5) { key = KeyFrame.TOP; lastKeyTop = s }
        }
        val cue = lastCue?.takeIf { frame.timestampMs - lastCueTs < 2500 }
        return LiveFeedback(
            reps, if (phase == Phase.BOTTOM) "Down" else "Up", s, cue, true,
            metrics = liveMetrics(features, s), lastRepScore = lastRepScore, scoreSoFar = scoreSoFar(),
            elapsedSeconds = elapsed, keyFrame = key
        )
    }

    private fun repRange(): RepRange? {
        fixedRange?.let { return it }
        if (exercise != FormExercise.GENERAL) return null
        val c = chain ?: return null
        val lo = chainMin[c]!!; val hi = chainMax[c]!!
        val span = hi - lo
        return RepRange(lo + span * 0.35, hi - span * 0.35)
    }

    /** GENERAL mode: picks the chain with the biggest range once one moves at least 40°, then feeds it as MAIN. */
    private fun trackChains(f: MutableMap<String, Double>): Boolean {
        Chain.entries.forEach { c ->
            f["chain_${c.name}"]?.let { v ->
                chainMin[c] = minOf(chainMin[c] ?: v, v)
                chainMax[c] = maxOf(chainMax[c] ?: v, v)
            }
        }
        if (chain == null) {
            val best = Chain.entries.maxByOrNull { (chainMax[it] ?: 0.0) - (chainMin[it] ?: 0.0) }
            if (best != null && (chainMax[best] ?: 0.0) - (chainMin[best] ?: 0.0) >= 40) chain = best
        }
        val c = chain ?: return false
        f["chain_${c.name}"]?.let { f[MAIN] = it } ?: f.remove(MAIN)
        f["chain_${c.name}_asym"]?.let { f["asymmetry"] = it }
        return true
    }

    private fun resetRep(ts: Long) {
        repStartTs = ts
        bottomAngle = Double.MAX_VALUE
        bottomFeatures = emptyMap()
        topAngle = -1.0
        topFeatures = emptyMap()
        lastKeyBottom = Double.MAX_VALUE
        lastKeyTop = -1.0
        repMax.clear(); repMin.clear()
    }

    private fun scorePendingRep(ts: Long) {
        pendingRep = false
        if (bottomAngle == Double.MAX_VALUE) return
        repBottomAngles += bottomAngle
        if (topAngle > 0) repTopAngles += topAngle
        if (repStartTs >= 0 && repEndTs > repStartTs) repDurations += (repEndTs - repStartTs) / 1000.0
        val fullRep = if (prevRepEndTs > 0 && repEndTs > prevRepEndTs) (repEndTs - prevRepEndTs) / 1000.0 else null
        lastRepSeconds = fullRep
        if (topAngle > 0) repRoms += topAngle - bottomAngle
        bottomFeatures.forEach { (k, v) -> bottomFeatureSums[k] = (bottomFeatureSums[k]?.let { it.first + v to it.second + 1 } ?: (v to 1)) }
        val found = checkRep(reps, bottomAngle, topAngle, bottomFeatures, topFeatures, repMax, repMin, fullRep)
        if (found.isNotEmpty()) {
            repsWithIssues++
            found.forEach { addIssue(it.issue) }
            lastCue = found.first().issue.title
        } else {
            lastCue = "Good rep"
        }
        val score = (100 - 30 * found.size).coerceAtLeast(0)
        lastRepScore = score
        scored += RepResult(reps, score, found, fullRep)
        lastCueTs = ts
    }

    private fun addIssue(i: FormIssue) {
        val prev = issues[i.code]
        issues[i.code] = prev?.copy(occurrences = prev.occurrences + 1) ?: i
    }

    private fun scoreSoFar(): Int? {
        if (exercise.isHold) {
            val total = goodHoldFrames + badHoldFrames
            return if (total == 0) null else (100.0 * goodHoldFrames / total).roundToInt()
        }
        val counted = repBottomAngles.size
        if (counted == 0) return null
        var penalty = 0.0
        issues.values.forEach { penalty += 30.0 * (it.occurrences.toDouble() / counted).coerceAtMost(1.0) }
        return (100 - penalty).roundToInt().coerceIn(0, 100)
    }

    private fun onHoldFrame(f: Map<String, Double>, elapsed: Int, dt: Long, ts: Long): LiveFeedback {
        var cue: String? = null
        val metrics = mutableListOf<LiveMetric>()
        val goodNow = exercise != FormExercise.PLANK || (f[MAIN] ?: 0.0) >= 163
        if (goodNow) { goodHoldMs += dt; streakMs += dt; bestStreakMs = maxOf(bestStreakMs, streakMs) } else streakMs = 0
        metrics += timingMetrics(ts)
        val side = sideOf(f)
        if (exercise == FormExercise.PLANK) {
            val line = f[MAIN]!!
            val good = line >= 163
            if (good) goodHoldFrames++ else {
                badHoldFrames++
                val sag = (f["hipOffset"] ?: 0.0) > 0
                val issue = if (sag) FormIssue("hips_sag", "Hips sagging", "Squeeze glutes and brace your abs so shoulders, hips and ankles form one line.")
                else FormIssue("hips_pike", "Hips too high", "Lower your hips until they line up with shoulders and ankles.")
                addIssue(issue)
                cue = issue.title
            }
            metrics += LiveMetric("Body line", "${line.toInt()}° / 180°", if (good) MetricStatus.GOOD else if (line >= 155) MetricStatus.WARN else MetricStatus.BAD,
                listOf(j(side, LEFT_SHOULDER, RIGHT_SHOULDER), j(side, LEFT_HIP, RIGHT_HIP), j(side, LEFT_ANKLE, RIGHT_ANKLE)))
        } else {
            goodHoldFrames++
            f["shoulderTilt"]?.let { metrics += LiveMetric("Shoulder tilt", "${String.format("%.1f", it)}°", status(it, 3.0, 5.0), listOf(LEFT_SHOULDER, RIGHT_SHOULDER)) }
            f["hipTilt"]?.let { metrics += LiveMetric("Hip tilt", "${String.format("%.1f", it)}°", status(it, 3.0, 5.0), listOf(LEFT_HIP, RIGHT_HIP)) }
            f["headForward"]?.let { metrics += LiveMetric("Forward head", String.format("%.2f", it), status(it, 0.25, 0.35), listOf(j(side, LEFT_EAR, RIGHT_EAR))) }
            f["torsoLean"]?.let { metrics += LiveMetric("Trunk lean", "${it.toInt()}°", if (f["frontView"] == 1.0) MetricStatus.INFO else status(it, 8.0, 12.0)) }
        }
        return LiveFeedback(0, "Hold", f[MAIN], cue, true, (visibleMs / 1000).toInt(), metrics, scoreSoFar = scoreSoFar(), elapsedSeconds = elapsed)
    }

    fun finish(): FormSummary {
        if (pendingRep) scorePendingRep(lastTs)
        val duration = if (firstTs >= 0) ((lastTs - firstTs) / 1000).toInt() else 0
        val metrics = linkedMapOf<String, Double>()
        featureSums.forEach { (k, v) -> if (k != MAIN && k != SIDE) metrics["avg_$k"] = round1(v.first / v.second) }
        bottomFeatureSums.forEach { (k, v) -> if (k != MAIN && k != SIDE && !k.startsWith("chain_")) metrics["bottom_$k"] = round1(v.first / v.second) }
        if (repBottomAngles.isNotEmpty()) metrics["avgBottomAngle"] = round1(repBottomAngles.average())
        if (repTopAngles.isNotEmpty()) metrics["avgTopAngle"] = round1(repTopAngles.average())
        if (repDurations.isNotEmpty()) metrics["avgRepSeconds"] = round1(repDurations.average())
        if (repRoms.isNotEmpty()) metrics["avgRangeOfMotion"] = round1(repRoms.average())
        if (exercise.isHold) metrics["holdSeconds"] = (visibleMs / 1000.0)
        if (exercise == FormExercise.PLANK) metrics["goodHoldSeconds"] = goodHoldMs / 1000.0
        if (repIntervals.isNotEmpty()) metrics["avgRepToRepSeconds"] = round1(repIntervals.average())
        metrics.keys.removeAll { it.startsWith("avg_chain_") }

        val postureIssues = postureIssues(metrics)
        val posture = postureScore(metrics)
        val allIssues = issues.values.toMutableList()
        val formScore: Int
        if (exercise == FormExercise.POSTURE) {
            allIssues += postureIssues
            formScore = posture
        } else if (exercise.isHold) {
            formScore = scoreSoFar() ?: 0
        } else if (reps == 0) {
            allIssues += FormIssue("no_reps", "No reps detected", "Film side-on with your whole body in frame and move through the full range.")
            formScore = 0
        } else {
            formScore = scoreSoFar() ?: 100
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
        out[SIDE] = if (side == Side.LEFT) 0.0 else 1.0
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
        val elbowAngle = if (shoulder != null && elbow != null && wrist != null) angle(shoulder, elbow, wrist) else null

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
                if (exercise == FormExercise.PUSH_UP && elbowAngle != null) out[MAIN] = elbowAngle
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
            FormExercise.BENCH_PRESS -> {
                if (elbowAngle != null) out[MAIN] = elbowAngle
                if (elbow != null && wrist != null) out["forearmLean"] = leanFromVertical(elbow, wrist)
                if (shoulder != null && hip != null && torsoLen != null) out["hipHeight"] = (shoulder.y - hip.y) / torsoLen
            }
            FormExercise.ROW, FormExercise.VERTICAL_PULL, FormExercise.TRICEP_EXTENSION -> {
                val both = listOfNotNull(elbowAngleOf(f, Side.LEFT), elbowAngleOf(f, Side.RIGHT))
                val e = if (exercise == FormExercise.VERTICAL_PULL && both.size == 2) both.average() else elbowAngle
                if (e != null) out[MAIN] = e
                if (both.size == 2) out["elbowAsymmetry"] = abs(both[0] - both[1])
                if (elbow != null && shoulder != null && torsoLen != null) {
                    out["elbowX"] = (elbow.x - shoulder.x) / torsoLen
                    out["elbowY"] = (elbow.y - shoulder.y) / torsoLen
                }
            }
            FormExercise.RAISE -> {
                val raises = listOfNotNull(raiseAngle(f, Side.LEFT), raiseAngle(f, Side.RIGHT))
                if (raises.isNotEmpty()) {
                    out[MAIN] = 180 - raises.average()
                    out["armRaise"] = raises.average()
                }
                if (raises.size == 2) out["raiseAsymmetry"] = abs(raises[0] - raises[1])
                if (elbowAngle != null) out["elbowBend"] = 180 - elbowAngle
            }
            FormExercise.OVERHEAD_PRESS, FormExercise.BICEP_CURL -> {
                if (elbowAngle != null) out[MAIN] = elbowAngle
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
            FormExercise.GENERAL -> {
                fun chainValue(c: Chain) {
                    val l = c.joints(Side.LEFT).let { angleOf(f, it) }
                    val r = c.joints(Side.RIGHT).let { angleOf(f, it) }
                    val vals = listOfNotNull(l, r)
                    if (vals.isNotEmpty()) out["chain_${c.name}"] = vals.average()
                    if (l != null && r != null) out["chain_${c.name}_asym"] = abs(l - r)
                }
                Chain.entries.forEach { chainValue(it) }
            }
        }
        return out
    }

    private fun angleOf(f: PoseFrame, js: List<Joint>): Double? {
        val a = f.visible(js[0]) ?: return null
        val b = f.visible(js[1]) ?: return null
        val c = f.visible(js[2]) ?: return null
        return angle(a, b, c)
    }

    private fun kneeAngle(f: PoseFrame, side: Side) = angleOf(f, Chain.KNEE.joints(side))
    private fun elbowAngleOf(f: PoseFrame, side: Side) = angleOf(f, Chain.ELBOW.joints(side))
    private fun raiseAngle(f: PoseFrame, side: Side) = angleOf(f, Chain.SHOULDER.joints(side))

    // ---- Live metrics ----

    private fun mainLabel(): String = when (exercise) {
        FormExercise.SQUAT, FormExercise.LUNGE -> "Knee angle"
        FormExercise.HINGE -> "Hip angle"
        FormExercise.RAISE -> "Arm raise"
        FormExercise.GENERAL -> "${chain?.label ?: "Joint"} angle"
        else -> "Elbow angle"
    }

    private fun mainJoints(side: Side): List<Joint> = when (exercise) {
        FormExercise.SQUAT, FormExercise.LUNGE -> Chain.KNEE.joints(side)
        FormExercise.HINGE -> Chain.HIP.joints(side)
        FormExercise.RAISE -> Chain.SHOULDER.joints(side)
        FormExercise.GENERAL -> chain?.joints(side) ?: emptyList()
        else -> Chain.ELBOW.joints(side)
    }

    /** Shown value of the main joint (arm raise is reported as the raise angle, not its complement). */
    private fun shown(v: Double) = if (exercise == FormExercise.RAISE) 180 - v else v

    private fun liveMetrics(f: Map<String, Double>, s: Double): List<LiveMetric> {
        val side = sideOf(f)
        val out = mutableListOf<LiveMetric>()
        val joints = mainJoints(side)
        out += LiveMetric(mainLabel(), "${shown(s).toInt()}°", MetricStatus.INFO, joints)
        // Depth of the rep in progress (or the one just finished).
        val bottom = if (bottomAngle != Double.MAX_VALUE) bottomAngle else null
        depthTarget?.let { t ->
            if (bottom != null) {
                val ok = bottom <= t
                val label = if (exercise == FormExercise.RAISE) "Peak raise" else if (exercise in pullsAndCurls) "Peak squeeze" else "Depth"
                val target = if (exercise == FormExercise.RAISE) "≥ ${(180 - t).toInt()}°" else "≤ ${t.toInt()}°"
                out += LiveMetric(label, "${shown(bottom).toInt()}° (target $target)",
                    if (ok) MetricStatus.GOOD else if (bottom <= t + 10) MetricStatus.WARN else MetricStatus.BAD, joints)
            }
        }
        if (exercise == FormExercise.GENERAL) {
            val c = chain
            if (c != null && repRoms.isNotEmpty() && bottom != null && topAngle > 0) {
                val pct = 100 * (topAngle - bottom) / repRoms.max()
                out += LiveMetric("Range vs best", "${pct.toInt()}%", if (pct >= 85) MetricStatus.GOOD else if (pct >= 75) MetricStatus.WARN else MetricStatus.BAD, joints)
            }
            f["asymmetry"]?.let { out += LiveMetric("Left/right gap", "${it.toInt()}°", status(it, 10.0, 15.0)) }
        }
        when (exercise) {
            FormExercise.SQUAT -> if (f["frontView"] == 1.0) {
                f["kneeWidthRatio"]?.let { out += LiveMetric("Knee width", String.format("%.2f × ankles", it), if (it >= 0.9) MetricStatus.GOOD else if (it >= 0.8) MetricStatus.WARN else MetricStatus.BAD, listOf(LEFT_KNEE, RIGHT_KNEE)) }
            } else f["torsoLean"]?.let { out += LiveMetric("Torso lean", "${it.toInt()}°", status(it, 45.0, 50.0), torso(side)) }
            FormExercise.LUNGE -> f["torsoLean"]?.let { out += LiveMetric("Torso lean", "${it.toInt()}°", status(it, 25.0, 30.0), torso(side)) }
            FormExercise.HINGE -> f["knee"]?.let { out += LiveMetric("Knee bend", "${it.toInt()}°", if (it >= 95) MetricStatus.GOOD else MetricStatus.BAD, Chain.KNEE.joints(side)) }
            FormExercise.PUSH_UP -> f["bodyLine"]?.let { out += LiveMetric("Body line", "${it.toInt()}°", if (it >= 165) MetricStatus.GOOD else if (it >= 160) MetricStatus.WARN else MetricStatus.BAD, listOf(j(side, LEFT_SHOULDER, RIGHT_SHOULDER), j(side, LEFT_HIP, RIGHT_HIP), j(side, LEFT_ANKLE, RIGHT_ANKLE))) }
            FormExercise.BENCH_PRESS -> {
                f["forearmLean"]?.let { out += LiveMetric("Forearm angle", "${it.toInt()}° from vertical", status(it, 15.0, 20.0), listOf(j(side, LEFT_ELBOW, RIGHT_ELBOW), j(side, LEFT_WRIST, RIGHT_WRIST))) }
                val lift = (repMax["hipHeight"] ?: 0.0) - (repMin["hipHeight"] ?: 0.0)
                out += LiveMetric("Hip movement", String.format("%.2f × torso", lift), status(lift, 0.1, 0.15), listOf(j(side, LEFT_HIP, RIGHT_HIP)))
            }
            FormExercise.ROW -> {
                f["torsoLean"]?.let { out += LiveMetric("Torso angle", "${it.toInt()}° from vertical", if (it >= 30) MetricStatus.GOOD else if (it >= 25) MetricStatus.WARN else MetricStatus.BAD, torso(side)) }
                out += swingMetric(side, 12.0, 15.0)
            }
            FormExercise.VERTICAL_PULL -> out += swingMetric(side, 12.0, 15.0)
            FormExercise.RAISE -> {
                f["raiseAsymmetry"]?.let { out += LiveMetric("Left/right gap", "${it.toInt()}°", status(it, 10.0, 15.0), listOf(LEFT_ELBOW, RIGHT_ELBOW)) }
                out += swingMetric(side, 8.0, 10.0)
            }
            FormExercise.TRICEP_EXTENSION -> {
                val drift = maxOf((repMax["elbowX"] ?: 0.0) - (repMin["elbowX"] ?: 0.0), (repMax["elbowY"] ?: 0.0) - (repMin["elbowY"] ?: 0.0))
                out += LiveMetric("Elbow movement", String.format("%.2f × torso", drift), status(drift, 0.2, 0.25), listOf(j(side, LEFT_ELBOW, RIGHT_ELBOW)))
            }
            FormExercise.OVERHEAD_PRESS -> f["torsoLean"]?.let { out += LiveMetric("Lean back", "${it.toInt()}°", status(it, 10.0, 15.0), torso(side)) }
            FormExercise.BICEP_CURL -> out += swingMetric(side, 9.0, 12.0)
            else -> {}
        }
        return timingMetrics(lastTs) + out
    }

    /** Live clock metrics, shown on every frame (also when the body is out of frame). */
    private fun timingMetrics(ts: Long): List<LiveMetric> {
        val out = mutableListOf<LiveMetric>()
        val setMs = if (firstTs >= 0) ts - firstTs else 0L
        out += LiveMetric("Set time", clock(setMs))
        if (exercise.isHold) {
            out += LiveMetric("Hold time", clock(visibleMs), MetricStatus.INFO)
            if (exercise == FormExercise.PLANK) {
                val pct = if (visibleMs > 0) 100 * goodHoldMs / visibleMs else 100
                out += LiveMetric("Good-form hold", "${clock(goodHoldMs)} ($pct%)", if (pct >= 80) MetricStatus.GOOD else if (pct >= 60) MetricStatus.WARN else MetricStatus.BAD)
                out += LiveMetric("Current streak", clock(streakMs), MetricStatus.INFO)
                out += LiveMetric("Best streak", clock(bestStreakMs), MetricStatus.INFO)
            } else {
                out += LiveMetric("Time left", clock((10_000 - setMs).coerceAtLeast(0)))
            }
            return out
        }
        val since = if (lastRepDoneTs >= 0) lastRepDoneTs else movementStartTs
        out += LiveMetric(if (reps == 0) "First rep" else "This rep", if (since >= 0) String.format("%.1f s", (ts - since) / 1000.0) else "–",
            if (since >= 0 && reps > 0 && ts - since > 8000) MetricStatus.WARN else MetricStatus.INFO)
        repIntervals.lastOrNull()?.let {
            out += LiveMetric("Rep-to-rep", String.format("%.1f s", it), if (tempoCheck && it < 1.0) MetricStatus.BAD else MetricStatus.INFO)
        }
        if (repIntervals.size >= 2) out += LiveMetric("Avg rep-to-rep", String.format("%.1f s", repIntervals.average()))
        return out
    }

    private fun clock(ms: Long): String { val sec = (ms / 1000).toInt(); return "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}" }

    private fun swingMetric(side: Side, warn: Double, bad: Double): LiveMetric {
        val swing = (repMax["torsoLean"] ?: 0.0) - (repMin["torsoLean"] ?: 0.0)
        return LiveMetric("Body swing", "${swing.toInt()}°", status(swing, warn, bad), torso(side))
    }

    private fun torso(side: Side) = listOf(j(side, LEFT_SHOULDER, RIGHT_SHOULDER), j(side, LEFT_HIP, RIGHT_HIP))

    private fun status(v: Double, warn: Double, bad: Double) = when {
        v > bad -> MetricStatus.BAD
        v > warn -> MetricStatus.WARN
        else -> MetricStatus.GOOD
    }

    private val pullsAndCurls = setOf(FormExercise.ROW, FormExercise.VERTICAL_PULL, FormExercise.BICEP_CURL)
    private val tempoCheck = exercise in setOf(FormExercise.BENCH_PRESS, FormExercise.ROW, FormExercise.VERTICAL_PULL, FormExercise.RAISE, FormExercise.TRICEP_EXTENSION, FormExercise.BICEP_CURL)

    // ---- Rules ----

    private fun checkRep(
        rep: Int,
        bottom: Double,
        topMain: Double,
        b: Map<String, Double>,
        top: Map<String, Double>,
        max: Map<String, Double>,
        min: Map<String, Double>,
        repSeconds: Double?
    ): List<Deviation> {
        val out = mutableListOf<Deviation>()
        val bs = sideOf(b)
        val ts = if (top.isNotEmpty()) sideOf(top) else bs
        val mainB = mainJoints(bs)
        val mainT = mainJoints(ts)
        fun dev(
            code: String, title: String, fix: String, key: KeyFrame, metric: String, measured: Double, unit: String,
            target: String, off: Double, joints: List<Joint>, ghost: Ghost? = null
        ) { out += Deviation(FormIssue(code, title, fix), rep, key, metric, measured, unit, target, abs(off), joints, ghost) }
        fun angleGhost(js: List<Joint>, target: Double) = if (js.size == 3) Ghost.Angle(js[0], js[1], js[2], target) else null
        fun depth(code: String, title: String, fix: String, limit: Double) {
            if (bottom > limit) dev(code, title, fix, KeyFrame.BOTTOM, mainLabel(), shown(bottom), "°",
                if (exercise == FormExercise.RAISE) "≥ ${(180 - limit).toInt()}°" else "≤ ${limit.toInt()}°", bottom - limit, mainB,
                angleGhost(mainB, if (exercise == FormExercise.RAISE) 180 - limit else limit))
        }
        fun lockout(code: String, title: String, fix: String, limit: Double) {
            if (top.isNotEmpty() && topMain in 0.0..limit) dev(code, title, fix, KeyFrame.TOP, mainLabel(), shown(topMain), "°",
                "≥ ${limit.toInt()}°", limit - topMain, mainT, angleGhost(mainT, limit))
        }
        fun swing(code: String, title: String, fix: String, limit: Double) {
            val sw = (max["torsoLean"] ?: 0.0) - (min["torsoLean"] ?: 0.0)
            if (sw > limit) dev(code, title, fix, KeyFrame.TOP, "Torso swing", sw, "°", "≤ ${limit.toInt()}°", sw - limit, torso(ts))
        }
        fun tempo() {
            if (tempoCheck && repSeconds != null && repSeconds < 1.0) dev("tempo", "Rushing the rep", "Slow down: take about 2 seconds to lower and 1 to lift so the muscle, not momentum, does the work.",
                KeyFrame.BOTTOM, "Rep time", repSeconds, "s", "≥ 1.0 s", 1.0 - repSeconds, mainB)
        }
        when (exercise) {
            FormExercise.SQUAT -> {
                depth("squat_depth", "Squat too shallow", "Sit down until your hip crease is level with or below your knees. Widen your stance a little if mobility limits you.", 100.0)
                val lean = b["torsoLean"] ?: 0.0
                if (lean > 50 && b["frontView"] == 0.0) dev("squat_lean", "Chest falling forward", "Brace your core, keep your chest proud and push knees out. Heels on small plates or a goblet squat can help.",
                    KeyFrame.BOTTOM, "Torso lean", lean, "°", "≤ 50°", lean - 50, torso(bs), Ghost.Lean(j(bs, LEFT_HIP, RIGHT_HIP), j(bs, LEFT_SHOULDER, RIGHT_SHOULDER), 45.0))
                val kw = b["kneeWidthRatio"] ?: 1.0
                if (kw < 0.8) dev("knee_valgus", "Knees caving in", "Push your knees out over your toes on the way up. Lighten the load and add banded glute work.",
                    KeyFrame.BOTTOM, "Knee width (× ankle width)", kw, "", "≥ 0.80", 0.8 - kw, listOf(LEFT_KNEE, RIGHT_KNEE, LEFT_ANKLE, RIGHT_ANKLE))
                val asym = b["kneeAsymmetry"] ?: 0.0
                if (asym > 15) dev("squat_shift", "Uneven between legs", "Keep weight even through both feet. Check ankle mobility on the side that bends less.",
                    KeyFrame.BOTTOM, "Left/right knee gap", asym, "°", "≤ 15°", asym - 15, listOf(LEFT_KNEE, RIGHT_KNEE))
            }
            FormExercise.LUNGE -> {
                depth("lunge_depth", "Lunge too shallow", "Lower until your back knee nearly touches the floor.", 105.0)
                val lean = b["torsoLean"] ?: 0.0
                if (lean > 30) dev("lunge_lean", "Leaning forward", "Stay tall with ribs stacked over hips.",
                    KeyFrame.BOTTOM, "Torso lean", lean, "°", "≤ 30°", lean - 30, torso(bs), Ghost.Lean(j(bs, LEFT_HIP, RIGHT_HIP), j(bs, LEFT_SHOULDER, RIGHT_SHOULDER), 15.0))
            }
            FormExercise.HINGE -> {
                lockout("hinge_lockout", "Incomplete lockout", "Finish every rep standing tall: squeeze your glutes until hips are fully through.", 165.0)
                val lean = top["torsoLean"] ?: 0.0
                if (lean > 15 && topMain >= 165) dev("hinge_overextend", "Leaning back at the top", "Stop when your hips are under your shoulders. Don't lean back.",
                    KeyFrame.TOP, "Torso lean", lean, "°", "≤ 15°", lean - 15, torso(ts), Ghost.Lean(j(ts, LEFT_HIP, RIGHT_HIP), j(ts, LEFT_SHOULDER, RIGHT_SHOULDER), 0.0))
                val k = b["knee"] ?: 180.0
                if (k < 95) dev("hinge_squat", "Hips dropping too low", "This is a hinge, not a squat: push hips back and keep shins close to vertical.",
                    KeyFrame.BOTTOM, "Knee angle", k, "°", "≥ 95°", 95 - k, Chain.KNEE.joints(bs), angleGhost(Chain.KNEE.joints(bs), 120.0))
            }
            FormExercise.PUSH_UP -> {
                depth("pushup_depth", "Partial push-up", "Lower until your chest is about a fist from the floor.", 100.0)
                val worstLine = min["bodyLine"] ?: 180.0
                if (worstLine < 160) {
                    val line = listOf(j(bs, LEFT_SHOULDER, RIGHT_SHOULDER), j(bs, LEFT_HIP, RIGHT_HIP), j(bs, LEFT_ANKLE, RIGHT_ANKLE))
                    if ((max["hipOffset"] ?: 0.0) > 0) dev("hips_sag", "Hips sagging", "Squeeze glutes and brace abs to keep one straight line from head to heels.",
                        KeyFrame.BOTTOM, "Body line", worstLine, "°", "≥ 160°", 160 - worstLine, line, angleGhost(line, 178.0))
                    else dev("hips_pike", "Hips piking up", "Lower your hips in line with shoulders and ankles.",
                        KeyFrame.BOTTOM, "Body line", worstLine, "°", "≥ 160°", 160 - worstLine, line, angleGhost(line, 178.0))
                }
            }
            FormExercise.BENCH_PRESS -> {
                depth("bench_depth", "Bar not reaching your chest", "Lower under control until the bar (or dumbbells) touches your lower chest, elbows about 45° from your sides.", 100.0)
                lockout("bench_lockout", "Incomplete lockout", "Press until your elbows are straight with the weight over your shoulders.", 155.0)
                val fl = b["forearmLean"] ?: 0.0
                if (fl > 20) dev("bench_forearm", "Wrists not stacked over elbows", "At the bottom keep forearms vertical: tuck elbows slightly and touch the bar a little lower on the chest.",
                    KeyFrame.BOTTOM, "Forearm angle from vertical", fl, "°", "≤ 20°", fl - 20, listOf(j(bs, LEFT_ELBOW, RIGHT_ELBOW), j(bs, LEFT_WRIST, RIGHT_WRIST)),
                    Ghost.Lean(j(bs, LEFT_ELBOW, RIGHT_ELBOW), j(bs, LEFT_WRIST, RIGHT_WRIST), 0.0))
                val lift = (max["hipHeight"] ?: 0.0) - (min["hipHeight"] ?: 0.0)
                if (lift > 0.15) dev("bench_hips", "Hips lifting off the bench", "Keep glutes on the bench: drive through your feet into the floor, not up. Lower the load if you need the bridge to finish.",
                    KeyFrame.BOTTOM, "Hip movement (× torso)", lift, "", "≤ 0.15", lift - 0.15, listOf(j(bs, LEFT_HIP, RIGHT_HIP), j(bs, LEFT_SHOULDER, RIGHT_SHOULDER)))
                tempo()
            }
            FormExercise.ROW -> {
                depth("row_short", "Short pull", "Pull until your elbow passes your torso and the weight touches your lower ribs, then squeeze your shoulder blades.", 95.0)
                lockout("row_extend", "Not lowering fully", "Let your arms straighten at the bottom of every rep for a full stretch.", 150.0)
                val lean = b["torsoLean"] ?: 90.0
                if (lean < 30) dev("row_upright", "Standing too upright", "Hinge forward until your torso is 30-45° above parallel; upright rows shift work from the back to the traps.",
                    KeyFrame.BOTTOM, "Torso angle from vertical", lean, "°", "≥ 30°", 30 - lean, torso(bs), Ghost.Lean(j(bs, LEFT_HIP, RIGHT_HIP), j(bs, LEFT_SHOULDER, RIGHT_SHOULDER), 50.0))
                swing("row_swing", "Using body momentum", "Hold your torso angle still and lower the weight if you have to jerk it up.", 15.0)
                tempo()
            }
            FormExercise.VERTICAL_PULL -> {
                depth("pull_short", "Not pulling high enough", "Pull until your chin clears the bar (or the bar reaches your upper chest) with elbows driving down.", 90.0)
                lockout("pull_hang", "Not reaching full hang", "Straighten your arms at the bottom of each rep before pulling again.", 150.0)
                swing("pull_kip", "Swinging / kipping", "Brace your core with legs slightly in front and pull without swinging.", 15.0)
                tempo()
            }
            FormExercise.RAISE -> {
                depth("raise_low", "Not reaching shoulder height", "Raise until your arms are level with your shoulders.", 105.0)
                val peak = 180 - bottom
                if (peak > 110) dev("raise_high", "Raising above shoulder height", "Stop at shoulder height; going higher shifts the work to your traps.",
                    KeyFrame.BOTTOM, mainLabel(), peak, "°", "≤ 110°", peak - 110, mainB, angleGhost(mainB, 90.0))
                val asym = b["raiseAsymmetry"] ?: 0.0
                if (asym > 15) dev("raise_uneven", "Arms uneven", "Raise both arms to the same height; use a lighter weight if one side lags.",
                    KeyFrame.BOTTOM, "Left/right gap", asym, "°", "≤ 15°", asym - 15, listOf(LEFT_ELBOW, RIGHT_ELBOW, LEFT_SHOULDER, RIGHT_SHOULDER))
                swing("raise_swing", "Swinging your body", "Keep your torso still; use a lighter weight.", 10.0)
                tempo()
            }
            FormExercise.TRICEP_EXTENSION -> {
                lockout("tri_lockout", "Incomplete lockout", "Straighten your elbows fully at the end of every rep.", 155.0)
                depth("tri_stretch", "Short range at the stretch", "Bend your elbows until your forearms pass 90° before extending.", 95.0)
                val drift = maxOf((max["elbowX"] ?: 0.0) - (min["elbowX"] ?: 0.0), (max["elbowY"] ?: 0.0) - (min["elbowY"] ?: 0.0))
                if (drift > 0.25) dev("tri_elbows", "Elbows moving", "Keep your upper arms still so only the forearms move.",
                    KeyFrame.TOP, "Elbow movement (× torso)", drift, "", "≤ 0.25", drift - 0.25, listOf(j(ts, LEFT_SHOULDER, RIGHT_SHOULDER), j(ts, LEFT_ELBOW, RIGHT_ELBOW)))
                tempo()
            }
            FormExercise.OVERHEAD_PRESS -> {
                lockout("press_lockout", "Incomplete lockout", "Press until your arms are straight with biceps by your ears.", 160.0)
                val lean = top["torsoLean"] ?: 0.0
                if (lean > 15) dev("press_lean", "Leaning back", "Squeeze glutes and brace so the press stays vertical.",
                    KeyFrame.TOP, "Torso lean", lean, "°", "≤ 15°", lean - 15, torso(ts), Ghost.Lean(j(ts, LEFT_HIP, RIGHT_HIP), j(ts, LEFT_SHOULDER, RIGHT_SHOULDER), 0.0))
                val wf = top["wristForward"] ?: 0.0
                if (wf > 0.3) dev("press_path", "Bar drifting forward", "Move your head back and press straight up over mid-foot.",
                    KeyFrame.TOP, "Hands ahead of shoulder (× torso)", wf, "", "≤ 0.30", wf - 0.3, listOf(j(ts, LEFT_SHOULDER, RIGHT_SHOULDER), j(ts, LEFT_WRIST, RIGHT_WRIST)))
            }
            FormExercise.BICEP_CURL -> {
                depth("curl_top", "Partial curl", "Curl until your forearm nearly touches your bicep.", 70.0)
                if (top.isNotEmpty() && topMain < 145) lockout("curl_bottom", "Not lowering fully", "Lower until your arm is nearly straight on every rep.", 145.0)
                val drift = max["elbowDrift"] ?: 0.0
                if (drift > 0.35) dev("curl_elbow", "Elbows drifting forward", "Pin your elbows to your sides.",
                    KeyFrame.BOTTOM, "Elbow drift (× torso)", drift, "", "≤ 0.35", drift - 0.35, listOf(j(bs, LEFT_SHOULDER, RIGHT_SHOULDER), j(bs, LEFT_ELBOW, RIGHT_ELBOW)))
                swing("curl_swing", "Swinging your body", "Use a lighter weight and keep your torso still.", 12.0)
            }
            FormExercise.GENERAL -> {
                val best = repRoms.dropLast(1).maxOrNull()
                val rom = if (topMain > 0) topMain - bottom else null
                if (best != null && rom != null && rom < best * 0.75) {
                    val pct = 100 * rom / best
                    dev("range_short", "Shorter range than your best rep", "Move through the same full range on every rep; drop the load if reps get shorter.",
                        KeyFrame.BOTTOM, "Range vs best rep", pct, "%", "≥ 75%", 75 - pct, mainB, angleGhost(mainB, topMain - best))
                }
                val asym = b["asymmetry"] ?: 0.0
                if (asym > 15) dev("uneven", "Uneven left and right", "Keep both sides moving together; check the weaker side's mobility and lighten the load.",
                    KeyFrame.BOTTOM, "Left/right gap", asym, "°", "≤ 15°", asym - 15, mainB + mainJoints(if (bs == Side.LEFT) Side.RIGHT else Side.LEFT))
                if (chain == Chain.ELBOW || chain == Chain.SHOULDER) swing("swing", "Swinging your body", "Keep your torso still so the working muscle moves the weight.", 15.0)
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

    private fun sideOf(f: Map<String, Double>) = if ((f[SIDE] ?: 0.0) == 1.0) Side.RIGHT else Side.LEFT

    private fun round1(v: Double) = (v * 10).roundToInt() / 10.0

    companion object {
        const val MAIN = "main"
        private const val SIDE = "side"
    }
}

/** Picks the left or right joint of a pair. */
fun j(side: Side, left: Joint, right: Joint) = if (side == Side.LEFT) left else right
