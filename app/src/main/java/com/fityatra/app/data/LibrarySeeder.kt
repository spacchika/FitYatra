package com.fityatra.app.data

import com.fityatra.app.data.entities.Exercise
import com.fityatra.app.domain.ExerciseLibrary
import com.fityatra.app.domain.LibraryExercise

/** What to write so the database holds the whole bundled library. Pure so it can be unit tested. */
data class LibrarySeedPlan(val inserts: List<Exercise>, val updates: List<Exercise>)

object LibrarySeeder {
    fun withLibraryData(e: Exercise, l: LibraryExercise) = e.copy(
        exerciseType = l.type,
        level = l.level,
        equipment = l.equipment,
        primaryMuscles = ExerciseLibrary.joinMuscles(l.primaryMuscles),
        secondaryMuscles = ExerciseLibrary.joinMuscles(l.secondaryMuscles),
        force = l.force,
        mechanic = l.mechanic,
        instructions = ExerciseLibrary.joinSteps(l.steps)
    )

    /**
     * @param categoryIds category name (any case) to id; must hold every name in [ExerciseLibrary.CATEGORY_NAMES].
     * Existing exercises (built-in or custom) keep their name, id and category; they only get muscles and steps
     * filled in when they have none yet. Library entries that are not in the database yet are added as built-ins.
     */
    fun plan(library: List<LibraryExercise>, existing: List<Exercise>, categoryIds: Map<String, Long>): LibrarySeedPlan {
        val byName = existing.associateBy { it.name.lowercase() }
        val catIds = categoryIds.mapKeys { it.key.lowercase() }
        val inserts = mutableListOf<Exercise>()
        val updates = mutableListOf<Exercise>()
        val seen = HashSet<String>()
        for (l in library) {
            val target = ExerciseLibrary.reverseAliases[l.name.lowercase()] ?: l.name
            if (!seen.add(target.lowercase())) continue
            val e = byName[target.lowercase()]
            if (e != null) {
                if (e.instructions.isBlank() && e.primaryMuscles.isBlank()) updates += withLibraryData(e, l)
                continue
            }
            val catId = catIds[ExerciseLibrary.categoryFor(l).lowercase()] ?: continue
            inserts += withLibraryData(Exercise(name = l.name, categoryId = catId, isBuiltin = true), l)
        }
        return LibrarySeedPlan(inserts, updates)
    }
}
