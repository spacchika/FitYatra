package com.fityatra.app

import com.fityatra.app.data.PrefilledData
import com.fityatra.app.domain.Equipment
import com.fityatra.app.physique.*
import org.junit.Assert.*
import org.junit.Test

class AestheticAnalyzerTest {
    private val today = 20_000L

    /** [perWeek] sets of each exercise, every week for 6 weeks, spread over 3 days a week. */
    private fun log(vararg perWeek: Pair<String, Int>): List<LoggedSet> = (0 until 6).flatMap { week ->
        perWeek.flatMap { (name, n) -> (0 until n).map { i -> LoggedSet(name, today - week * 7 - (i % 3) * 2) } }
    }

    private fun balanced() = log(
        "Bench Press" to 4, "Incline Dumbbell Press" to 4, "Dips" to 3,
        "Lateral Raises" to 8, "Face Pull" to 5, "Overhead Press" to 3,
        "Pull-ups" to 6, "Barbell Row" to 6, "Barbell Curl" to 5, "Tricep Pushdown" to 5,
        "Crunches" to 5, "Side Plank" to 3, "Squat" to 6, "Leg Curl" to 5, "Hip Thrust" to 5, "Calf Raises" to 4
    )

    @Test fun flatBenchOnlyFlagsUpperChest() {
        val sets = balanced().filterNot { it.exerciseName == "Incline Dumbbell Press" } + log("Bench Press" to 4)
        val r = AestheticAnalyzer.analyze(emptyMap(), AestheticAnalyzer.balance(sets, today), emptySet(), Equipment.FULL_GYM)
        val upper = r.focus.firstOrNull { it.zone == Zone.UPPER_CHEST }
        assertNotNull(r.focus.map { it.zone }.toString(), upper)
        assertTrue(upper!!.reasons.all { it.source == Source.TRAINING })
        assertEquals(listOf("Incline Dumbbell Press", "Low-to-High Cable Fly"), upper.addOns.map { it.name })
    }

    @Test fun balancedTrainingAndPhotosFlagNothing() {
        val photos = mapOf(
            PhysiqueView.FRONT to mapOf("shoulderToWaist" to 1.5),
            PhysiqueView.SIDE to mapOf("upperChestFill" to 0.9, "bellyToChest" to 0.6, "gluteShelf" to 0.1)
        )
        val r = AestheticAnalyzer.analyze(photos, AestheticAnalyzer.balance(balanced(), today), emptySet(), Equipment.FULL_GYM)
        assertEquals(emptyList<Zone>(), r.focus.map { it.zone })
    }

    @Test fun flatUpperChestPhotoIsFlaggedEvenWithGoodTraining() {
        val photos = mapOf(PhysiqueView.SIDE to mapOf("upperChestFill" to 0.5))
        val r = AestheticAnalyzer.analyze(photos, AestheticAnalyzer.balance(balanced(), today), emptySet(), Equipment.BODYWEIGHT)
        val upper = r.focus.single()
        assertEquals(Zone.UPPER_CHEST, upper.zone)
        assertEquals(Source.PHOTO, upper.reasons.single().source)
        assertEquals("Decline Push-ups", upper.addOns.first().name)
    }

    @Test fun selfFlagRanksFirst() {
        val photos = mapOf(PhysiqueView.FRONT to mapOf("shoulderToWaist" to 1.1))
        val r = AestheticAnalyzer.analyze(photos, AestheticAnalyzer.balance(balanced(), today), setOf(Zone.LOWER_CHEST), Equipment.FULL_GYM)
        assertEquals(listOf(Zone.LOWER_CHEST, Zone.SIDE_DELTS), r.focus.map { it.zone })
    }

    @Test fun tooFewWorkoutsSkipsTrainingLog() {
        val sets = listOf(LoggedSet("Bench Press", today), LoggedSet("Bench Press", today))
        val r = AestheticAnalyzer.analyze(emptyMap(), AestheticAnalyzer.balance(sets, today), emptySet(), Equipment.FULL_GYM)
        assertTrue(r.focus.isEmpty())
        assertTrue(r.photoNotes.any { it.contains("Log at least") })
    }

    @Test fun oldSetsAreIgnored() {
        val b = AestheticAnalyzer.balance(listOf(LoggedSet("Bench Press", today - 100)), today)
        assertEquals(0, b.workouts)
    }

    @Test fun customExercisesMapByKeyword() {
        assertEquals(1.0, ExerciseZones.of("Incline Smith Machine Press")[Zone.UPPER_CHEST]!!, 0.0)
        assertEquals(1.0, ExerciseZones.of("Seated Cable Row")[Zone.UPPER_BACK]!!, 0.0)
        assertEquals(1.0, ExerciseZones.of("Incline Push-ups")[Zone.LOWER_CHEST]!!, 0.0)
        assertTrue(ExerciseZones.of("Yoga").isEmpty())
    }

    @Test fun everyAddOnIsInTheLibraryAndMapsBackToItsZone() {
        val library = PrefilledData.exercises.map { it.name }.toSet()
        Zone.entries.forEach { z ->
            Equipment.entries.forEach { eq ->
                val adds = AestheticAnalyzer.addOns(z, eq)
                assertEquals("$z $eq", 2, adds.size)
                adds.forEach { a -> assertTrue("${a.name} missing from library", a.name in library) }
                if (z != Zone.CALVES) assertTrue("$z $eq: no add-on trains it", adds.any { (ExerciseZones.of(it.name)[z] ?: 0.0) > 0 })
            }
        }
    }

    @Test fun everyLibraryExerciseOutsideCardioHasZones() {
        PrefilledData.exercises.filter { it.categoryId != 8L }.forEach { e ->
            assertTrue("${e.name} has no zones", ExerciseZones.of(e.name).isNotEmpty())
        }
    }
}
