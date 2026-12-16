package com.fityatra.app

import com.fityatra.app.data.MIGRATION_3_4_SQL
import com.fityatra.app.domain.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PlanAdjustmentTest {
    private val planned = listOf(
        TodayExercise(11, 35, "Squat", 4, 8, 100.0),
        TodayExercise(12, 20, "Bench Press", 3, 10, 70.0),
        TodayExercise(13, 50, "Plank", 3, 45, 0.0)
    )

    @Test fun parsesAiReplyAndNeverRaisesTargets() {
        val reply = """Here you go:
            {"mode":"REDUCE","summary":"Lighter today.","exercises":[
              {"id":35,"sets":3,"reps":8,"weight":87.3,"note":"Back off 10%"},
              {"id":20,"sets":5,"reps":12,"weight":80,"note":"greedy"},
              {"id":999,"sets":1,"reps":1,"weight":1}
            ],"recovery":["10 min walk"]}
            Hope that helps."""
        val a = PlanAdjuster.parseAi(reply, 1, 2, planned, "kg")!!
        assertEquals(AdjustmentMode.REDUCE, a.mode)
        val squat = a.exercises.first { it.exerciseId == 35L }
        assertEquals(3, squat.sets)
        assertEquals(87.5, squat.weight, 0.001) // rounded to a 1.25 kg plate step
        val bench = a.exercises.first { it.exerciseId == 20L }
        assertEquals(3, bench.sets); assertEquals(10, bench.reps); assertEquals(70.0, bench.weight, 0.0)
        assertFalse(bench.changed)
        // Left out by the AI: stays as planned. Unknown id ignored.
        assertFalse(a.exercises.first { it.exerciseId == 50L }.changed)
        assertEquals(3, a.exercises.size)
        assertEquals(listOf("10 min walk"), a.recoveryActivities)
    }

    @Test fun recoveryModeSkipsExercises() {
        val reply = """{"mode":"RECOVERY","summary":"Rest.","exercises":[{"id":35,"sets":0},{"id":20,"sets":0},{"id":50,"sets":0}],"recovery":["Walk 30 min"]}"""
        val a = PlanAdjuster.parseAi(reply, 1, 2, planned, "kg")!!
        assertEquals(AdjustmentMode.RECOVERY, a.mode)
        assertTrue(a.exercises.all { it.skipped })
    }

    @Test fun unreadableReplyReturnsNull() {
        assertNull(PlanAdjuster.parseAi("Sorry, I can't help with that.", 1, 1, planned, "kg"))
        assertNull(PlanAdjuster.parseAi("{not json}", 1, 1, planned, "kg"))
    }

    @Test fun offlineRulesFollowTheLevel() {
        assertTrue(PlanAdjuster.rules(AdjustmentLevel.NONE, 9, 1, 1, planned, "kg").exercises.none { it.changed })
        val light = PlanAdjuster.rules(AdjustmentLevel.LIGHT, 7, 1, 1, planned, "kg")
        assertEquals(3, light.exercises[0].sets); assertEquals(100.0, light.exercises[0].weight, 0.0)
        val reduce = PlanAdjuster.rules(AdjustmentLevel.REDUCE, 5, 1, 1, planned, "kg")
        assertEquals(90.0, reduce.exercises[0].weight, 0.0)
        assertTrue(reduce.exercises.all { it.sets in 1..it.originalSets })
        val rec = PlanAdjuster.rules(AdjustmentLevel.RECOVERY, 2, 1, 1, planned, "kg")
        assertTrue(rec.exercises.all { it.skipped })
        assertTrue(rec.recoveryActivities.isNotEmpty())
    }

    @Test fun adjustmentJsonRoundTrips() {
        val a = PlanAdjuster.rules(AdjustmentLevel.REDUCE, 5, 7, 3, planned, "kg")
        assertEquals(a, PlanAdjustment.fromJson(a.toJson()))
    }

    @Test fun migrationMatchesExportedSchema() {
        val schema = JSONObject(File("schemas/com.fityatra.app.data.FitYatraDatabase/4.json").readText())
        val entities = schema.getJSONObject("database").getJSONArray("entities")
        val table = (0 until entities.length()).map { entities.getJSONObject(it) }.first { it.getString("tableName") == "daily_readiness" }
        val expected = listOf(table.getString("createSql")) +
            (0 until table.getJSONArray("indices").length()).map { table.getJSONArray("indices").getJSONObject(it).getString("createSql") }
        assertEquals(expected.map { it.replace("\${TABLE_NAME}", "daily_readiness") }, MIGRATION_3_4_SQL)
    }
}
