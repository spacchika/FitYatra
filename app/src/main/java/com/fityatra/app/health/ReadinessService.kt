package com.fityatra.app.health

import com.fityatra.app.ai.CoachService
import com.fityatra.app.data.AppRepository
import com.fityatra.app.data.entities.AdjustmentStatus
import com.fityatra.app.data.entities.DailyReadiness
import com.fityatra.app.domain.AdjustmentLevel
import com.fityatra.app.domain.ReadinessScore
import com.fityatra.app.ui.screens.planDayName
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZonedDateTime
import java.util.Date

sealed interface ReadinessOutcome {
    /** [fresh] is true when this call calculated a new score. */
    data class Ready(val row: DailyReadiness, val fresh: Boolean) : ReadinessOutcome
    /** Connected, but last night's sleep hasn't ended or synced yet. */
    data object WaitingForSleep : ReadinessOutcome
    data object NotConnected : ReadinessOutcome
    data object Unavailable : ReadinessOutcome
}

/**
 * Calculates the daily readiness score once each morning after sleep has ended, stores it, and asks
 * the AI coach for a plan adjustment. The user accepts or dismisses the suggestion; accepting changes
 * only today's workout (see AppRepository.workoutItems).
 */
class ReadinessService(
    private val repo: AppRepository,
    private val health: HealthConnectManager,
    private val coach: CoachService
) {
    private val lock = Mutex()

    companion object {
        /** No score before this hour, so a brief wake-up at 2 am doesn't count as the end of the night. */
        const val EARLIEST_HOUR = 4
        /** If no sleep has synced by this hour, score from whatever data exists (or show the no-data message). */
        const val SLEEP_CUTOFF_HOUR = 11
    }

    /**
     * Scores today if it hasn't been scored yet. [force] recalculates now (the "Recalculate" button),
     * even if sleep hasn't synced. An adjustment the user already accepted is kept.
     */
    suspend fun refreshToday(force: Boolean = false, now: ZonedDateTime = ZonedDateTime.now()): ReadinessOutcome = lock.withLock {
        val today = now.toLocalDate()
        val existing = repo.readinessFor(today)
        if (existing?.score != null && !force) {
            return@withLock ReadinessOutcome.Ready(suggestIfPending(existing), false)
        }
        if (health.status() != HealthConnectStatus.AVAILABLE) return@withLock existing?.let { ReadinessOutcome.Ready(it, false) } ?: ReadinessOutcome.Unavailable
        if (!health.isConnected()) return@withLock existing?.let { ReadinessOutcome.Ready(it, false) } ?: ReadinessOutcome.NotConnected
        if (!force && now.hour < EARLIEST_HOUR) return@withLock existing?.let { ReadinessOutcome.Ready(it, false) } ?: ReadinessOutcome.WaitingForSleep

        val metrics = health.readMorningMetrics(today, now.toInstant(), now.zone)
        if (metrics.sleepMinutes == null && !force && now.hour < SLEEP_CUTOFF_HOUR) {
            return@withLock existing?.let { ReadinessOutcome.Ready(it, false) } ?: ReadinessOutcome.WaitingForSleep
        }
        val result = ReadinessScore.calculate(metrics, repo.workoutsInLast3Days(today), repo.checkInFor(today))
        // Same no-data outcome as before: nothing new to store.
        if (result == null && existing != null && existing.score == null && !force) return@withLock ReadinessOutcome.Ready(existing, false)

        val keepAccepted = existing?.adjustmentStatus == AdjustmentStatus.ACCEPTED
        val row = if (result == null) {
            DailyReadiness(
                id = existing?.id ?: 0, epochDay = today.toEpochDay(), computedAt = Date.from(now.toInstant()),
                score = null, label = "No data", advice = ReadinessScore.NO_DATA_MESSAGE,
                detailsJson = JSONObject().put("components", JSONArray()).put("flags", JSONArray()).put("missing", JSONArray(listOf("Sleep", "HRV", "Resting heart rate"))).toString(),
                adjustmentStatus = if (keepAccepted) AdjustmentStatus.ACCEPTED else AdjustmentStatus.NONE,
                adjustmentJson = if (keepAccepted) existing!!.adjustmentJson else "",
                adjustmentSource = if (keepAccepted) existing!!.adjustmentSource else ""
            )
        } else {
            val status = when {
                keepAccepted -> AdjustmentStatus.ACCEPTED
                result.level == AdjustmentLevel.NONE -> AdjustmentStatus.NOT_NEEDED
                else -> AdjustmentStatus.PENDING
            }
            DailyReadiness(
                id = existing?.id ?: 0, epochDay = today.toEpochDay(), computedAt = Date.from(now.toInstant()),
                score = result.score, label = result.label, advice = result.advice, detailsJson = result.toJson(),
                adjustmentStatus = status,
                adjustmentJson = if (keepAccepted) existing!!.adjustmentJson else "",
                adjustmentSource = if (keepAccepted) existing!!.adjustmentSource else ""
            )
        }
        val id = repo.saveReadiness(row)
        ReadinessOutcome.Ready(suggestIfPending(row.copy(id = id)), true)
    }

    /** Gets the AI suggestion for a PENDING row and stores it. */
    private suspend fun suggestIfPending(row: DailyReadiness): DailyReadiness {
        if (row.adjustmentStatus != AdjustmentStatus.PENDING || row.score == null) return row
        val plan = repo.getActivePlan()
        val day = plan?.let { repo.nextPlanDay(it) }
        val planned = if (plan != null && day != null) repo.todayExercises(plan, day) else emptyList()
        if (plan == null || day == null || planned.isEmpty()) {
            return row.copy(adjustmentStatus = AdjustmentStatus.NO_PLAN).also { repo.saveReadiness(it) }
        }
        val result = ReadinessScore.fromStored(row.score, row.label, row.advice, row.detailsJson)
        val s = coach.suggestReadinessAdjustment(result, plan.id, day, planDayName(plan, day), planned)
        val updated = row.copy(
            adjustmentStatus = AdjustmentStatus.SUGGESTED,
            adjustmentJson = s.adjustment.toJson(),
            adjustmentSource = s.source,
            adjustmentError = s.error.orEmpty()
        )
        repo.saveReadiness(updated)
        return updated
    }

    suspend fun accept(row: DailyReadiness) = lock.withLock { repo.saveReadiness(row.copy(adjustmentStatus = AdjustmentStatus.ACCEPTED)) }
    suspend fun dismiss(row: DailyReadiness) = lock.withLock { repo.saveReadiness(row.copy(adjustmentStatus = AdjustmentStatus.DISMISSED)) }
    /** Puts the original plan back for today; the suggestion stays so it can be accepted again. */
    suspend fun undo(row: DailyReadiness) = lock.withLock { repo.saveReadiness(row.copy(adjustmentStatus = AdjustmentStatus.SUGGESTED)) }

    /** Asks the AI again (for example after adding a key or when the plan changed). */
    suspend fun resuggest(row: DailyReadiness): DailyReadiness = lock.withLock {
        if (row.score == null) return@withLock row
        suggestIfPending(row.copy(adjustmentStatus = AdjustmentStatus.PENDING))
    }
}
