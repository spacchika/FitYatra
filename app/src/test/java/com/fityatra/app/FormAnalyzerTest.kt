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
        assertNull(FormExercise.forExerciseName("Leg Curl"))
    }
}
