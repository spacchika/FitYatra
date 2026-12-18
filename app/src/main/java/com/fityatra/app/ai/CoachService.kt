package com.fityatra.app.ai

import com.fityatra.app.data.AppRepository
import com.fityatra.app.data.entities.CoachInsight
import com.fityatra.app.data.entities.FormAnalysis
import com.fityatra.app.domain.*
import java.util.Date

/** A readiness plan adjustment and who wrote it. [error] explains why the offline rules were used. */
data class AdjustmentSuggestion(val adjustment: PlanAdjustment, val source: String, val error: String? = null)

enum class InsightType(val title: String) {
    ANALYSIS("Workout analysis"),
    RECOMMENDATION("Next workout plan"),
    RECOVERY("Recovery plan"),
    FORM("Form review"),
    QUESTION("Coach answer")
}

/** Runs coach requests through the selected AI model, falling back to the offline rules. */
class CoachService(private val repo: AppRepository, private val keys: ApiKeyStore) {

    private val system = """
        You are FitYatra Coach, an experienced strength and conditioning coach with a physiotherapy background.
        You coach one person using only the training data provided. Be specific: quote their numbers, name exercises,
        and give concrete targets (sets x reps x weight in their units). Respect their goal, experience, equipment and any
        injuries. Never diagnose; if something suggests pain or injury, advise seeing a physiotherapist or doctor.
        Write for a phone screen: plain text, short headings on their own line, '-' bullets, no tables, no markdown
        symbols like ** or #. Keep it under 300 words unless asked for more.
    """.trimIndent()

    fun hasAi(providerId: String): Boolean = AiProviders.byId(providerId).isConfigured(keys.connection(providerId))

    suspend fun run(type: InsightType, question: String? = null, formAnalysis: FormAnalysis? = null): CoachInsight {
        val data = repo.coachData()
        val settings = data.settings
        val provider = AiProviders.byId(settings.aiProvider)
        val connection = keys.connection(provider.id)
        val configured = provider.isConfigured(connection)

        val offline: () -> String = {
            when (type) {
                InsightType.ANALYSIS -> RuleBasedCoach.analysis(data)
                InsightType.RECOMMENDATION -> RuleBasedCoach.recommendation(data)
                InsightType.RECOVERY -> RuleBasedCoach.recovery(data)
                InsightType.FORM -> formAnalysis?.let { RuleBasedCoach.formReview(it, data.formAnalyses) } ?: "No form result selected."
                InsightType.QUESTION -> "Set up the AI coach in Settings to ask questions. Meanwhile:\n\n" + RuleBasedCoach.analysis(data)
            }
        }

        var source = "rules"
        val content: String = if (settings.aiEnabled && configured) {
            try {
                val response = provider.complete(
                    AiRequest(model = settings.aiModel, system = system, prompt = prompt(type, data, question, formAnalysis)),
                    connection
                )
                source = response.model
                response.text + if (response.truncated) "\n\n(Reply was cut short.)" else ""
            } catch (e: AiException) {
                "AI coach unavailable: ${e.message}\nShowing offline advice instead.\n\n" + offline()
            }
        } else offline()

        val title = when (type) {
            InsightType.FORM -> "Form review: ${formAnalysis?.movement?.lowercase()?.replace('_', ' ') ?: ""}"
            InsightType.QUESTION -> question?.take(60) ?: type.title
            else -> type.title
        }
        val insight = CoachInsight(createdAt = Date(), type = type.name, title = title, content = content, source = source)
        val id = repo.saveInsight(insight)
        if (type == InsightType.FORM && formAnalysis != null) repo.updateFormAnalysis(formAnalysis.copy(aiFeedback = content))
        return insight.copy(id = id)
    }

    /**
     * Asks the AI how to change today's workout for this readiness score. The score itself is
     * calculated on the phone; only the suggestion comes from the AI. Falls back to offline rules
     * when there is no key, AI is off, or the reply can't be used.
     */
    suspend fun suggestReadinessAdjustment(
        readiness: ReadinessScoreResult,
        planId: Long,
        planDay: Int,
        dayName: String,
        planned: List<TodayExercise>
    ): AdjustmentSuggestion {
        val data = repo.coachData()
        val settings = data.settings
        val provider = AiProviders.byId(settings.aiProvider)
        val connection = keys.connection(provider.id)
        val configured = provider.isConfigured(connection)
        val offline = { PlanAdjuster.rules(readiness.level, readiness.score, planId, planDay, planned, settings.unitSystem) }
        if (!settings.aiEnabled || !configured) {
            return AdjustmentSuggestion(offline(), "rules", if (!configured) "AI coach is not set up" else "AI coach is turned off")
        }
        val prompt = buildString {
            append(CoachContext.render(data))
            appendLine()
            appendLine()
            appendLine("READINESS TODAY (calculated on the phone from Health Connect): ${readiness.score}/10, ${readiness.label}")
            readiness.components.forEach { appendLine("- ${it.label}: ${it.value} (sub-score ${(it.score * 10).toInt()}/10)") }
            readiness.flags.forEach { appendLine("- Warning: $it") }
            if (readiness.missing.isNotEmpty()) appendLine("- Not available: ${readiness.missing.joinToString()}")
            appendLine()
            appendLine("TODAY'S PLANNED WORKOUT: day $planDay, $dayName (units: ${settings.unitSystem})")
            planned.forEach { p ->
                appendLine("- id ${p.exerciseId}: ${p.name} ${p.sets}x${p.reps}" + if (p.weight > 0) " @ ${Progression.fmt(p.weight)} ${settings.unitSystem}" else " (bodyweight or no weight set)")
            }
            appendLine()
            appendLine("REQUEST")
            appendLine("Adjust today's workout to this readiness. You may reduce sets, reps or weight, skip an exercise (sets 0), or turn the day into a recovery day (mode RECOVERY with every exercise at sets 0 and 3-5 recovery activities with durations). Never increase any target above the plan. With readiness 8 or more use AS_PLANNED and keep the plan. Respect injuries and sore areas.")
            appendLine("Reply with only this JSON object, no other text:")
            append(PlanAdjuster.AI_JSON_SHAPE)
        }
        return try {
            val response = provider.complete(
                AiRequest(model = settings.aiModel, system = "You are FitYatra Coach, an experienced strength coach. You adjust one day's training to the trainee's recovery. You reply with JSON only.", prompt = prompt, maxTokens = 2000),
                connection
            )
            if (response.refused) return AdjustmentSuggestion(offline(), "rules", response.text)
            val parsed = PlanAdjuster.parseAi(response.text, planId, planDay, planned, settings.unitSystem)
                ?: return AdjustmentSuggestion(offline(), "rules", "The AI reply could not be read")
            AdjustmentSuggestion(parsed, response.model)
        } catch (e: AiException) {
            AdjustmentSuggestion(offline(), "rules", e.message)
        }
    }

    private fun prompt(type: InsightType, d: CoachData, question: String?, form: FormAnalysis?): String {
        val ask = when (type) {
            InsightType.ANALYSIS -> "Analyse my recent training. Cover consistency against my plan, progress per lift (call out PRs and stalls with numbers), volume and fatigue trends, recovery signals and form camera findings. Finish with the 3 most important changes, numbered."
            InsightType.RECOMMENDATION -> "Recommend my next workouts. For my next 2 planned days list each exercise with target sets x reps x weight, based on my last performance and sensible progression. Say whether I should deload, swap any exercise (and to what, using my equipment), or change volume given my readiness and goal."
            InsightType.RECOVERY -> "Suggest recovery for today from my check-ins, sore areas, training load and goal: whether and how hard to train, specific mobility or stretching for sore areas with durations, sleep, nutrition and hydration targets, and stress management."
            InsightType.FORM -> buildString {
                append("Review this form camera result. For each issue explain the likely cause, give 2-3 coaching cues and 1-2 corrective drills, and say whether the load should change. Compare with my earlier results for this movement if present.\n\n")
                form?.let {
                    append("RESULT: ${it.movement}, ${it.repCount} reps, form ${it.formScore}/100, posture ${it.postureScore}/100\n")
                    append("Issues (title|fix|count):\n${it.issues.ifBlank { "none" }}\n")
                    append("Joint-angle metrics (degrees; ratios are relative to torso length): ${it.metricsJson}\n")
                }
            }
            InsightType.QUESTION -> "Answer my question: ${question.orEmpty()}"
        }
        return "${CoachContext.render(d)}\n\nREQUEST\n$ask"
    }
}
