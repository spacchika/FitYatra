package com.fityatra.app

import com.fityatra.app.data.PrefilledData
import com.fityatra.app.domain.*
import org.junit.Assert.*
import org.junit.Test

class ProgramGeneratorTest {
    private val library = PrefilledData.exercises.map { it.name }.toSet()

    @Test
    fun everyGeneratedExerciseExistsInLibrary() {
        for (goal in FitnessGoal.entries) for (exp in Experience.entries) for (eq in Equipment.entries) for (days in 1..6) {
            val p = ProgramGenerator.generate(TraineeProfile(goal, exp, days, 60, eq))
            val missing = p.exercises.map { it.name }.filter { it !in library }
            assertTrue("Missing for $goal/$exp/$eq/$days: $missing", missing.isEmpty())
        }
    }

    @Test
    fun daysAreFilledWithoutDuplicates() {
        val p = ProgramGenerator.generate(TraineeProfile(FitnessGoal.BUILD_MUSCLE, Experience.INTERMEDIATE, 4, 60))
        assertEquals(4, p.daysPerWeek)
        for (d in 1..4) {
            val day = p.exercises.filter { it.day == d }
            assertTrue("Day $d has too few exercises", day.count { it.type == "main" } >= 4)
            assertEquals(day.size, day.map { it.name }.toSet().size)
            assertEquals((1..day.size).toList(), day.map { it.order })
        }
    }

    @Test
    fun goalChangesDose() {
        val strength = ProgramGenerator.generate(TraineeProfile(FitnessGoal.STRENGTH, Experience.ADVANCED, 3, 75))
        val squat = strength.exercises.first { it.name == "Squat" }
        assertEquals(5, squat.reps)
        assertEquals(180, squat.restSeconds)
        val fatLoss = ProgramGenerator.generate(TraineeProfile(FitnessGoal.LOSE_FAT, Experience.BEGINNER, 3, 45))
        assertTrue(fatLoss.exercises.any { it.type == "cooldown" })
    }

    @Test
    fun shortSessionsHaveFewerExercises() {
        val short = ProgramGenerator.generate(TraineeProfile(FitnessGoal.BUILD_MUSCLE, Experience.ADVANCED, 3, 30))
        assertTrue(short.exercises.filter { it.day == 1 && it.type == "main" }.size <= 3)
    }
}
