package com.fityatra.app

import com.fityatra.app.ai.CoachContext
import com.fityatra.app.ai.CoachData
import com.fityatra.app.ai.RuleBasedCoach
import com.fityatra.app.data.dao.SetWithContext
import com.fityatra.app.data.entities.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

class CoachTest {
    private fun day(daysAgo: Long): Date = Date.from(LocalDate.of(2026, 12, 14).minusDays(daysAgo).atStartOfDay(ZoneId.systemDefault()).toInstant())

    private fun data(): CoachData {
        val plan = WorkoutPlan(1, "Build muscle · 3-day full body", "", 3, true, "BUILD_MUSCLE", day(21))
        val sessions = (0 until 6).map { WorkoutSession(id = it + 1L, planId = 1, date = day(18L - it * 3), planDay = it % 3 + 1, isCompleted = true, durationMinutes = 55) }
        val sets = sessions.flatMap { s ->
            (1..3).map { n -> SetWithContext(s.id * 10 + n, s.id, 35, "Squat", n, 5, 80.0 + s.id * 2.5, 8, s.date) }
        }
        return CoachData(
            settings = UserSettings(onboardingComplete = true, bodyWeight = 75.0),
            activePlan = plan,
            planExercises = listOf(WorkoutPlanExercise(1, 1, 35, 1, 1, "main", 3, 5) to "Squat"),
            sessions = sessions,
            recentSets = sets,
            recovery = listOf(RecoveryLog(1, day(0), 5.5, 2, 4, 2, 4, "legs,back")),
            formAnalyses = listOf(FormAnalysis(1, "SQUAT", 35, day(1), 5, 62, 90, "{}", "Squat too shallow|Sit lower|3")),
            bodyMetrics = emptyList(),
            today = LocalDate.of(2026, 12, 14)
        )
    }

    @Test
    fun contextIncludesKeyFacts() {
        val text = CoachContext.render(data())
        assertTrue(text.contains("ACTIVE PLAN"))
        assertTrue(text.contains("Squat: 95x5"))
        assertTrue(text.contains("readiness"))
        assertTrue(text.contains("Squat too shallow"))
    }

    @Test
    fun offlineCoachProducesAdvice() {
        val d = data()
        assertTrue(RuleBasedCoach.analysis(d).contains("Improving"))
        val rec = RuleBasedCoach.recommendation(d)
        assertTrue(rec, rec.contains("Squat: 3 x 5 @ 100 kg"))
        val recovery = RuleBasedCoach.recovery(d)
        assertTrue(recovery.contains("Sleep"))
        assertTrue(recovery.contains("Legs"))
        assertTrue(RuleBasedCoach.formReview(d.formAnalyses.first(), d.formAnalyses).contains("Squat too shallow"))
    }
}
