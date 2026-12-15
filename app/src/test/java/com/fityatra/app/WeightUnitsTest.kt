package com.fityatra.app

import com.fityatra.app.domain.Progression
import com.fityatra.app.domain.WeightUnits
import org.junit.Assert.assertEquals
import org.junit.Test

class WeightUnitsTest {
    @Test
    fun convertsKgToLb() {
        assertEquals(220.462, WeightUnits.convert(100.0, "kg", "lb"), 0.001)
        assertEquals(45.359, WeightUnits.convert(100.0, "lb", "kg"), 0.001)
    }

    @Test
    fun sameUnitIsUnchanged() {
        assertEquals(82.5, WeightUnits.convert(82.5, "kg", "kg"), 0.0)
    }

    @Test
    fun roundTripKeepsOriginal() {
        for (w in listOf(2.5, 20.0, 62.5, 77.3, 100.0, 142.5, 227.25)) {
            assertEquals(w, WeightUnits.convert(WeightUnits.convert(w, "kg", "lb"), "lb", "kg"), 1e-9)
            assertEquals(w, WeightUnits.convert(WeightUnits.convert(w, "lb", "kg"), "kg", "lb"), 1e-9)
        }
    }

    @Test
    fun convertedWeightsDisplayCleanly() {
        assertEquals("100", Progression.fmt(WeightUnits.convert(WeightUnits.convert(100.0, "kg", "lb"), "lb", "kg")))
        assertEquals("220.5", Progression.fmt(WeightUnits.convert(100.0, "kg", "lb")))
    }

    @Test
    fun planTargetsRoundToPlates() {
        assertEquals(220.0, WeightUnits.convertTarget(100.0, "kg", "lb"), 0.0)
        assertEquals(61.25, WeightUnits.convertTarget(135.0, "lb", "kg"), 0.0)
        assertEquals(100.0, WeightUnits.convertTarget(220.0, "lb", "kg"), 0.0)
    }

    @Test
    fun bodyweightExercisesStayAtZero() {
        assertEquals(0.0, WeightUnits.convert(0.0, "kg", "lb"), 0.0)
        assertEquals(0.0, WeightUnits.convertTarget(0.0, "lb", "kg"), 0.0)
    }
}
