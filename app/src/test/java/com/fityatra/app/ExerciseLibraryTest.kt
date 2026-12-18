package com.fityatra.app

import com.fityatra.app.data.LibrarySeeder
import com.fityatra.app.data.MIGRATION_5_6_SQL
import com.fityatra.app.data.PrefilledData
import com.fityatra.app.data.entities.Exercise
import com.fityatra.app.domain.ExerciseLibrary
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExerciseLibraryTest {
    private val library by lazy { ExerciseLibrary.parse(File("src/main/assets/${ExerciseLibrary.ASSET}").readText()) }
    private val categoryIds = PrefilledData.categories.associate { it.name to it.id }

    @Test fun bundledLibraryParses() {
        assertEquals(887, library.size)
        val zottman = library.first { it.name == "Zottman Curl" }
        assertEquals(listOf("biceps"), zottman.primaryMuscles)
        assertEquals(listOf("forearms"), zottman.secondaryMuscles)
        assertEquals("dumbbell", zottman.equipment)
        assertEquals(8, zottman.steps.size)
        assertTrue(zottman.steps.first().startsWith("Stand up"))
        assertTrue(library.all { it.primaryMuscles.isNotEmpty() })
    }

    @Test fun everyAliasPointsAtARealLibraryEntryAndBuiltin() {
        val names = library.map { it.name }.toSet()
        val builtins = PrefilledData.exercises.map { it.name }.toSet()
        ExerciseLibrary.ALIASES.forEach { (builtin, lib) ->
            assertTrue("missing library entry $lib", lib in names)
            assertTrue("missing built-in $builtin", builtin in builtins)
        }
    }

    @Test fun categoriesCoverEveryEntry() {
        assertTrue(ExerciseLibrary.CATEGORY_NAMES.all { it in categoryIds })
        assertTrue(library.all { ExerciseLibrary.categoryFor(it) in ExerciseLibrary.CATEGORY_NAMES })
        assertEquals("Stretching", ExerciseLibrary.categoryFor(library.first { it.type == "stretching" }))
    }

    @Test fun seedingEnrichesBuiltinsWithoutDuplicates() {
        val existing = PrefilledData.exercises + Exercise(id = 500, name = "My Curl", categoryId = 4, isBuiltin = false)
        val plan = LibrarySeeder.plan(library, existing, categoryIds)
        val all = existing.filter { e -> plan.updates.none { it.id == e.id } } + plan.updates + plan.inserts
        // No name appears twice and nothing from the library is lost.
        assertEquals(all.size, all.map { it.name.lowercase() }.toSet().size)
        val bench = plan.updates.first { it.name == "Bench Press" }
        assertEquals(1L, bench.id)
        assertEquals("chest", bench.primaryMuscles)
        assertTrue(bench.instructions.isNotBlank())
        assertFalse(plan.inserts.any { it.name == "Barbell Bench Press - Medium Grip" })
        assertTrue(plan.inserts.all { it.isBuiltin && it.id == 0L })
        assertEquals(887 - plan.updates.size, plan.inserts.size)

        // A second run finds nothing to do.
        val again = LibrarySeeder.plan(library, all.mapIndexed { i, e -> if (e.id == 0L) e.copy(id = 1000L + i) else e }, categoryIds)
        assertTrue(again.inserts.isEmpty() && again.updates.isEmpty())
    }

    @Test fun migrationMatchesExportedSchema() {
        val schema = JSONObject(File("schemas/com.fityatra.app.data.FitYatraDatabase/6.json").readText())
        val entities = schema.getJSONObject("database").getJSONArray("entities")
        val ex = (0 until entities.length()).map { entities.getJSONObject(it) }.first { it.getString("tableName") == "exercises" }
        val fields = ex.getJSONArray("fields").let { f -> (0 until f.length()).map { f.getJSONObject(it) } }
        MIGRATION_5_6_SQL.forEach { sql ->
            val col = Regex("ADD COLUMN `(\\w+)`").find(sql)!!.groupValues[1]
            val f = fields.first { it.getString("columnName") == col }
            assertEquals("TEXT", f.getString("affinity"))
            assertTrue(f.getBoolean("notNull"))
            assertEquals("''", f.getString("defaultValue"))
        }
    }
}
