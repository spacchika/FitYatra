package com.fityatra.app

import com.fityatra.app.physique.BodyGeometry
import com.fityatra.app.physique.Mask
import com.fityatra.app.physique.PhysiqueMath
import com.fityatra.app.physique.PhysiqueView
import com.fityatra.app.pose.Joint
import com.fityatra.app.pose.P
import com.fityatra.app.pose.PoseFrame
import org.junit.Assert.*
import org.junit.Test

class PhysiqueMathTest {
    private val w = 400
    private val h = 600

    /** Builds a mask from a function giving the person's [left, right] span on each row (null = empty row). */
    private fun mask(vararg extra: Pair<IntRange, (Int) -> IntRange?>, body: (Int) -> IntRange?): Mask {
        val data = BooleanArray(w * h)
        for (y in 0 until h) {
            body(y)?.forEach { x -> data[y * w + x] = true }
            extra.forEach { (rows, f) -> if (y in rows) f(y)?.forEach { x -> data[y * w + x] = true } }
        }
        return Mask(w, h, data)
    }

    private fun frontPose(elbowX: Float = 60f) = PoseFrame(0, mapOf(
        Joint.LEFT_SHOULDER to P(320f, 100f), Joint.RIGHT_SHOULDER to P(80f, 100f),
        Joint.LEFT_HIP to P(260f, 300f), Joint.RIGHT_HIP to P(140f, 300f),
        Joint.LEFT_ELBOW to P(400f - elbowX, 200f), Joint.RIGHT_ELBOW to P(elbowX, 200f)
    ))

    /** V-shaped torso: 240 px across the shoulders, 150 px at the waist, arms held out. */
    private fun vTorso(y: Int): IntRange? = when (y) {
        in 0 until 80 -> null
        in 80 until 130 -> 80..319
        in 130 until 210 -> 100..299
        in 210 until 290 -> 125..274
        else -> 110..289
    }

    @Test fun cropSitsAboveShouldersWithoutFace() {
        val y = PhysiqueMath.headCropY(frontPose(), emptyList())!!
        assertEquals(100f - 0.08f * 200f, y, 0.01f)
    }

    @Test fun cropStaysBelowTheMouth() {
        val mouth = listOf(P(200f, 75f, 0.9f))
        val y = PhysiqueMath.headCropY(frontPose(), mouth)!!
        assertTrue("crop $y must be below mouth", y >= 75f + 0.14f * 200f - 0.01f)
    }

    @Test fun noCropWithoutHips() {
        val f = PoseFrame(0, mapOf(Joint.LEFT_SHOULDER to P(320f, 100f), Joint.RIGHT_SHOULDER to P(80f, 100f)))
        assertNull(PhysiqueMath.headCropY(f, emptyList()))
    }

    @Test fun shoulderToWaistFromFrontOutline() {
        val g = BodyGeometry.from(frontPose(), 0f)!!
        val m = PhysiqueMath.measure(PhysiqueView.FRONT, mask(body = ::vTorso), g)
        assertEquals(0.0, m["armsTouching"]!!, 0.0)
        assertEquals(240.0 / 150.0, m["shoulderToWaist"]!!, 0.02)
    }

    @Test fun armsTouchingSkipsRatios() {
        // Arms hang against the torso from y=130 to 290, so the elbow at x=60 is inside the outline.
        val arms = (130 until 290) to { _: Int -> 50..350 }
        val g = BodyGeometry.from(frontPose(), 0f)!!
        val m = PhysiqueMath.measure(PhysiqueView.FRONT, mask(arms, body = ::vTorso), g)
        assertEquals(1.0, m["armsTouching"]!!, 0.0)
        assertNull(m["shoulderToWaist"])
    }

    private fun sidePose() = PoseFrame(0, mapOf(
        Joint.LEFT_SHOULDER to P(200f, 100f), Joint.RIGHT_SHOULDER to P(200f, 100f),
        Joint.LEFT_HIP to P(200f, 300f), Joint.RIGHT_HIP to P(200f, 300f),
        Joint.NOSE to P(230f, 40f), Joint.LEFT_EAR to P(200f, 35f)
    ))

    /** Side outline facing right: back edge at x=150, front edge = 200 + [ahead] px. */
    private fun profile(ahead: (Int) -> Int) = mask { y -> if (y < 90) null else 150..(200 + ahead(y)) }

    @Test fun flatUpperChestShowsInSideProfile() {
        val g = BodyGeometry.from(sidePose(), 0f)!!
        assertEquals(1, g.facing)
        // Upper chest (y 116–132) sticks out 10 px, mid chest (y 140–184) 50 px.
        val m = PhysiqueMath.measure(PhysiqueView.SIDE, profile { y -> if (y < 136) 10 else if (y < 190) 50 else 30 }, g)
        assertEquals(0.2, m["upperChestFill"]!!, 0.05)
        assertTrue(m["bellyToChest"]!! < 1.0)
    }

    @Test fun fullUpperChestReadsHigh() {
        val g = BodyGeometry.from(sidePose(), 0f)!!
        val m = PhysiqueMath.measure(PhysiqueView.SIDE, profile { y -> if (y < 190) 48 else 30 }, g)
        assertTrue(m["upperChestFill"]!! > 0.9)
    }

    @Test fun sideNeedsADirection() {
        val f = PoseFrame(0, sidePose().points - Joint.NOSE - Joint.LEFT_EAR)
        val g = BodyGeometry.from(f, 0f)!!
        assertEquals(0, g.facing)
        assertTrue(PhysiqueMath.measure(PhysiqueView.SIDE, profile { 40 }, g).isEmpty())
    }

    @Test fun maskRunFindsNearbyBody() {
        val m = mask { y -> if (y == 10) 100..120 else null }
        assertEquals(100..120, m.runAt(10, 110))
        assertEquals(100..120, m.runAt(10, 95))
        assertNull(m.runAt(11, 110))
    }
}
