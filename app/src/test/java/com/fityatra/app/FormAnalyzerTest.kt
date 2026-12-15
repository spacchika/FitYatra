package com.fityatra.app

import com.fityatra.app.pose.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class FormAnalyzerTest {
    /** Side-on squatter (left side visible) with the given knee angle and torso lean from vertical. */
    private fun squatFrame(t: Long, kneeDeg: Double, leanDeg: Double = 10.0): PoseFrame {
        val ankle = P(200f, 600f, 0.95f)
        val knee = P(200f, 500f, 0.95f)
        val r = Math.toRadians(kneeDeg)
        val hip = P((200 + 100 * sin(r)).toFloat(), (500 + 100 * cos(r)).toFloat(), 0.95f)
        val l = Math.toRadians(leanDeg)
        val shoulder = P((hip.x + 150 * sin(l)).toFloat(), (hip.y - 150 * cos(l)).toFloat(), 0.95f)
        val hidden = P(0f, 0f, 0.05f)
        return PoseFrame(t, mapOf(
            Joint.LEFT_ANKLE to ankle, Joint.LEFT_KNEE to knee, Joint.LEFT_HIP to hip, Joint.LEFT_SHOULDER to shoulder,
            Joint.LEFT_EAR to P(shoulder.x, shoulder.y - 40, 0.9f),
            Joint.RIGHT_ANKLE to hidden, Joint.RIGHT_KNEE to hidden, Joint.RIGHT_HIP to hidden, Joint.RIGHT_SHOULDER to hidden
        ))
    }

    private fun runReps(a: FormAnalyzer, reps: Int, bottom: Double, lean: Double = 10.0) {
        var t = 0L
        repeat(reps) {
            val down = (0..20).map { 175.0 - (175.0 - bottom) * it / 20 }
            (down + down.reversed()).forEach { k -> a.onFrame(squatFrame(t, k, lean)); t += 50 }
        }
        repeat(10) { a.onFrame(squatFrame(t, 175.0, lean)); t += 50 }
    }

    @Test
    fun countsDeepSquatsWithoutIssues() {
        val a = FormAnalyzer(FormExercise.SQUAT)
        runReps(a, 3, bottom = 80.0)
        val s = a.finish()
        assertEquals(3, s.reps)
        assertTrue("issues: ${s.issues}", s.issues.isEmpty())
        assertEquals(100, s.formScore)
    }

    @Test
    fun flagsShallowSquats() {
        val a = FormAnalyzer(FormExercise.SQUAT)
        runReps(a, 4, bottom = 108.0)
        val s = a.finish()
        assertEquals(4, s.reps)
        assertEquals("squat_depth", s.issues.first().code)
        assertEquals(4, s.issues.first().occurrences)
        assertTrue(s.formScore < 80)
    }

    @Test
    fun flagsForwardLean() {
        val a = FormAnalyzer(FormExercise.SQUAT)
        runReps(a, 2, bottom = 85.0, lean = 60.0)
        assertTrue(a.finish().issues.any { it.code == "squat_lean" })
    }

    @Test
    fun noRepsWhenBodyOutOfFrame() {
        val a = FormAnalyzer(FormExercise.SQUAT)
        repeat(30) { a.onFrame(PoseFrame(it * 50L, emptyMap())) }
        val s = a.finish()
        assertEquals(0, s.reps)
        assertEquals(0, s.formScore)
    }

    @Test
    fun postureDetectsShoulderTilt() {
        val a = FormAnalyzer(FormExercise.POSTURE)
        repeat(60) { i ->
            a.onFrame(PoseFrame(i * 100L, mapOf(
                Joint.LEFT_SHOULDER to P(300f, 300f), Joint.RIGHT_SHOULDER to P(150f, 315f),
                Joint.LEFT_HIP to P(280f, 500f), Joint.RIGHT_HIP to P(170f, 500f),
                Joint.LEFT_ANKLE to P(280f, 800f), Joint.RIGHT_ANKLE to P(170f, 800f)
            )))
        }
        val s = a.finish()
        assertTrue(s.issues.any { it.code == "shoulder_tilt" })
        assertTrue(s.postureScore < 100)
    }

    @Test
    fun angleMath() {
        assertEquals(90.0, PoseMath.angle(P(0f, 0f), P(0f, 10f), P(10f, 10f)), 0.01)
        assertEquals(180.0, PoseMath.angle(P(0f, 0f), P(0f, 10f), P(0f, 20f)), 0.01)
        assertEquals(0.0, PoseMath.leanFromVertical(P(0f, 10f), P(0f, 0f)), 0.01)
    }

    @Test
    fun exerciseMapping() {
        assertEquals(FormExercise.SQUAT, FormExercise.forExerciseName("Front Squat"))
        assertEquals(FormExercise.LUNGE, FormExercise.forExerciseName("Bulgarian Split Squat"))
        assertEquals(FormExercise.HINGE, FormExercise.forExerciseName("Romanian Deadlift"))
        assertEquals(FormExercise.GENERAL, FormExercise.forExerciseName("Leg Curl"))
        assertEquals(FormExercise.BENCH_PRESS, FormExercise.forExerciseName("Bench Press"))
        assertEquals(FormExercise.BENCH_PRESS, FormExercise.forExerciseName("Incline Dumbbell Press"))
        assertEquals(FormExercise.OVERHEAD_PRESS, FormExercise.forExerciseName("Dumbbell Shoulder Press"))
        assertEquals(FormExercise.ROW, FormExercise.forExerciseName("Barbell Row"))
        assertEquals(FormExercise.ROW, FormExercise.forExerciseName("Inverted Row"))
        assertEquals(FormExercise.GENERAL, FormExercise.forExerciseName("Upright Row"))
        assertEquals(FormExercise.VERTICAL_PULL, FormExercise.forExerciseName("Lat Pulldown"))
        assertEquals(FormExercise.RAISE, FormExercise.forExerciseName("Lateral Raises"))
        assertEquals(FormExercise.TRICEP_EXTENSION, FormExercise.forExerciseName("Tricep Pushdown"))
        assertEquals(FormExercise.PUSH_UP, FormExercise.forExerciseName("Diamond Push-ups"))
    }

    @Test
    fun everyLibraryExerciseCanBeFilmed() {
        com.fityatra.app.data.PrefilledData.exercises.forEach { assertNotNull(it.name, FormExercise.forExerciseName(it.name)) }
    }

    /** Side-on arm (left side visible): torso upright or leaning, elbow at the given angle. */
    private fun armFrame(t: Long, elbowDeg: Double, leanDeg: Double = 0.0): PoseFrame {
        val hip = P(300f, 600f, 0.95f)
        val l = Math.toRadians(leanDeg)
        val shoulder = P((hip.x + 200 * sin(l)).toFloat(), (hip.y - 200 * cos(l)).toFloat(), 0.95f)
        val elbow = P(shoulder.x, shoulder.y + 120, 0.95f)
        val r = Math.toRadians(elbowDeg)
        // Forearm rotates forward from pointing straight down (180°) toward the shoulder.
        val wrist = P((elbow.x + 110 * sin(Math.PI - r)).toFloat(), (elbow.y + 110 * cos(Math.PI - r)).toFloat(), 0.95f)
        val hidden = P(0f, 0f, 0.05f)
        return PoseFrame(t, mapOf(
            Joint.LEFT_HIP to hip, Joint.LEFT_SHOULDER to shoulder, Joint.LEFT_ELBOW to elbow, Joint.LEFT_WRIST to wrist,
            Joint.LEFT_KNEE to P(hip.x, hip.y + 200, 0.95f), Joint.LEFT_ANKLE to P(hip.x, hip.y + 400, 0.95f),
            Joint.RIGHT_HIP to hidden, Joint.RIGHT_SHOULDER to hidden, Joint.RIGHT_ELBOW to hidden, Joint.RIGHT_WRIST to hidden,
            Joint.RIGHT_KNEE to hidden, Joint.RIGHT_ANKLE to hidden
        ))
    }

    private fun runArm(a: FormAnalyzer, reps: Int, low: Double, high: Double = 175.0, lean: Double = 0.0, framesPerHalf: Int = 20): List<LiveFeedback> {
        var t = 0L
        val out = mutableListOf<LiveFeedback>()
        repeat(reps) {
            val down = (0..framesPerHalf).map { high - (high - low) * it / framesPerHalf }
            (down + down.reversed()).forEach { e -> out += a.onFrame(armFrame(t, e, lean)); t += 50 }
        }
        repeat(10) { out += a.onFrame(armFrame(t, high, lean)); t += 50 }
        return out
    }

    @Test
    fun rowFlagsShortPullAndUprightTorsoWithSnapshots() {
        val a = FormAnalyzer(FormExercise.ROW)
        val live = runArm(a, 3, low = 103.0, lean = 10.0)
        val s = a.finish()
        assertEquals(3, s.reps)
        assertTrue(s.issues.any { it.code == "row_short" })
        assertTrue(s.issues.any { it.code == "row_upright" })
        val scored = a.takeScoredReps()
        assertEquals(3, scored.size)
        val short = scored.first().deviations.first { it.issue.code == "row_short" }
        assertEquals(KeyFrame.BOTTOM, short.keyFrame)
        assertTrue(short.off > 0)
        assertTrue(short.ghost is Ghost.Angle)
        // Live metrics and key frames are reported while filming.
        assertTrue(live.any { f -> f.metrics.any { it.label == "Elbow angle" } })
        assertTrue(live.any { it.keyFrame == KeyFrame.BOTTOM })
        assertTrue(live.any { it.scoreSoFar != null })
    }

    @Test
    fun timingMetricsShowLive() {
        val a = FormAnalyzer(FormExercise.ROW)
        val live = runArm(a, 3, low = 70.0, lean = 45.0)
        // Rep-to-rep time appears after the first rep and set time is on every frame.
        assertTrue(live.all { f -> f.metrics.any { it.label == "Set time" } })
        val r2r = live.last().metrics.first { it.label == "Rep-to-rep" }
        assertEquals("2.1 s", r2r.value)
        assertTrue(live.last().metrics.any { it.label == "Avg rep-to-rep" })
        // Out of frame still shows the clock.
        val out = a.onFrame(PoseFrame(99_000, emptyMap()))
        assertTrue(out.metrics.any { it.label == "Set time" })
    }

    @Test
    fun plankShowsHoldTimeLive() {
        val a = FormAnalyzer(FormExercise.PLANK)
        var last: LiveFeedback? = null
        repeat(41) { i ->
            last = a.onFrame(PoseFrame(i * 100L, mapOf(
                Joint.LEFT_SHOULDER to P(100f, 300f), Joint.LEFT_HIP to P(300f, 300f), Joint.LEFT_ANKLE to P(500f, 300f),
                Joint.RIGHT_SHOULDER to P(0f, 0f, 0.05f), Joint.RIGHT_HIP to P(0f, 0f, 0.05f), Joint.RIGHT_ANKLE to P(0f, 0f, 0.05f)
            )))
        }
        val m = last!!.metrics
        assertEquals("0:04", m.first { it.label == "Hold time" }.value)
        assertTrue(m.first { it.label == "Good-form hold" }.value.startsWith("0:04"))
    }

    @Test
    fun cleanRowHasNoDeviations() {
        val a = FormAnalyzer(FormExercise.ROW)
        runArm(a, 3, low = 70.0, lean = 45.0)
        val s = a.finish()
        assertEquals(3, s.reps)
        assertTrue("issues: ${s.issues}", s.issues.isEmpty())
        assertTrue(a.takeScoredReps().all { it.deviations.isEmpty() && it.score == 100 })
    }

    @Test
    fun benchFlagsPartialRange() {
        val a = FormAnalyzer(FormExercise.BENCH_PRESS)
        runArm(a, 3, low = 108.0)
        assertTrue(a.finish().issues.any { it.code == "bench_depth" })
    }

    @Test
    fun generalModeFindsMovingJointAndCountsReps() {
        val a = FormAnalyzer(FormExercise.GENERAL)
        runArm(a, 4, low = 60.0)
        val s = a.finish()
        assertTrue("reps ${s.reps}", s.reps >= 3)
    }

    @Test
    fun ghostGeometryReachesTarget() {
        val a = P(0f, 0f); val b = P(0f, 100f); val c = P(100f, 100f)
        val t = PoseMath.targetForAngle(a, b, c, 45.0)
        assertEquals(45.0, PoseMath.angle(a, b, t), 0.5)
        val up = PoseMath.targetForLean(P(0f, 100f), P(50f, 10f), 10.0)
        assertEquals(10.0, PoseMath.leanFromVertical(P(0f, 100f), up), 0.5)
    }
}
