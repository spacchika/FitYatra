package com.fityatra.app.ai

import com.fityatra.app.data.AppRepository
import com.fityatra.app.data.entities.CoachInsight
import com.fityatra.app.data.entities.FormAnalysis
import java.util.Date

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

    fun hasAi(providerId: String): Boolean = keys.get(providerId) != null

    suspend fun run(type: InsightType, question: String? = null, formAnalysis: FormAnalysis? = null): CoachInsight {
        val data = repo.coachData()
        val settings = data.settings
        val provider = AiProviders.byId(settings.aiProvider)
        val key = keys.get(provider.id)

        val offline: () -> String = {
            when (type) {
                InsightType.ANALYSIS -> RuleBasedCoach.analysis(data)
                InsightType.RECOMMENDATION -> RuleBasedCoach.recommendation(data)
                InsightType.RECOVERY -> RuleBasedCoach.recovery(data)
                InsightType.FORM -> formAnalysis?.let { RuleBasedCoach.formReview(it, data.formAnalyses) } ?: "No form result selected."
                InsightType.QUESTION -> "Add an AI key in Settings to ask the coach questions. Meanwhile:\n\n" + RuleBasedCoach.analysis(data)
            }
        }

        var source = "rules"
        val content: String = if (settings.aiEnabled && key != null) {
            try {
                val response = provider.complete(
                    AiRequest(model = settings.aiModel, system = system, prompt = prompt(type, data, question, formAnalysis)),
                    key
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
