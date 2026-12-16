package com.fityatra.app.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.fityatra.app.domain.HealthMetrics
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import kotlin.reflect.KClass

enum class HealthConnectStatus { AVAILABLE, NEEDS_UPDATE, NOT_SUPPORTED }

/** Reads the metrics behind the readiness score from Health Connect. Read-only; nothing is written back. */
class HealthConnectManager(private val context: Context) {

    private val providerPackage = "com.google.android.apps.healthdata"

    private val recordTypes: List<KClass<out Record>> = listOf(
        SleepSessionRecord::class,
        StepsRecord::class,
        HeartRateRecord::class,
        RestingHeartRateRecord::class,
        HeartRateVariabilityRmssdRecord::class,
        ExerciseSessionRecord::class,
        ActiveCaloriesBurnedRecord::class,
        RespiratoryRateRecord::class,
        OxygenSaturationRecord::class
    )

    /** Read permissions for every metric, plus background reads so the morning job can run with the app closed. */
    val permissions: Set<String> = recordTypes.map { HealthPermission.getReadPermission(it) }.toSet() +
        HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    /** The permissions without which there can be no score. */
    private val corePermissions = setOf(
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
    )

    fun status(): HealthConnectStatus = when (HealthConnectClient.getSdkStatus(context, providerPackage)) {
        HealthConnectClient.SDK_AVAILABLE -> HealthConnectStatus.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectStatus.NEEDS_UPDATE
        else -> HealthConnectStatus.NOT_SUPPORTED
    }

    private val client: HealthConnectClient? get() =
        if (status() == HealthConnectStatus.AVAILABLE) HealthConnectClient.getOrCreate(context) else null

    fun permissionContract() = PermissionController.createRequestPermissionResultContract()

    suspend fun grantedPermissions(): Set<String> = runCatching { client?.permissionController?.getGrantedPermissions() }.getOrNull().orEmpty()

    /** True when at least one of sleep, heart rate, resting heart rate or HRV can be read. */
    suspend fun isConnected(): Boolean = grantedPermissions().any { it in corePermissions }

    suspend fun canReadInBackground(): Boolean {
        val c = client ?: return false
        val supported = runCatching {
            c.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)
        return supported && HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in grantedPermissions()
    }

    /** Play Store page to install or update Health Connect (Android 13 and older). */
    fun installIntent(): Intent = Intent(Intent.ACTION_VIEW).apply {
        setPackage("com.android.vending")
        data = Uri.parse("market://details?id=$providerPackage&url=healthconnect%3A%2F%2Fonboarding")
        putExtra("overlay", true)
        putExtra("callerId", context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun settingsIntent(): Intent = Intent(HealthConnectClient.getHealthConnectManageDataIntent(context, providerPackage)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Main sleep that ended this morning: sessions of an hour or more that ended after 8 pm yesterday and
     * before [now]. Several sessions (for example a wake-up at 3 am) are merged. Empty if nothing has synced yet.
     */
    suspend fun lastNightSleep(today: LocalDate, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): List<SleepSessionRecord> {
        val c = client ?: return emptyList()
        val windowStart = today.minusDays(1).atTime(12, 0).atZone(zone).toInstant()
        val endAfter = today.minusDays(1).atTime(20, 0).atZone(zone).toInstant()
        return safe { c.readRecords(ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(windowStart, now))).records }
            .orEmpty()
            .filter { it.endTime.isAfter(endAfter) && !it.endTime.isAfter(now) && Duration.between(it.startTime, it.endTime).toMinutes() >= 60 }
    }

    /** Reads everything the score uses for the morning of [today]. Missing permissions or data become nulls. */
    suspend fun readMorningMetrics(today: LocalDate, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): HealthMetrics {
        val c = client ?: return HealthMetrics()
        val sleep = lastNightSleep(today, now, zone)

        var sleepMin: Int? = null
        var deep: Int? = null
        var rem: Int? = null
        var awake: Int? = null
        var hasStages = false
        if (sleep.isNotEmpty()) {
            val stages = sleep.flatMap { it.stages }
            hasStages = stages.any { it.stage in setOf(SleepSessionRecord.STAGE_TYPE_DEEP, SleepSessionRecord.STAGE_TYPE_REM, SleepSessionRecord.STAGE_TYPE_LIGHT) }
            fun minutes(vararg types: Int) = stages.filter { it.stage in types }.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }.toInt()
            if (hasStages) {
                deep = minutes(SleepSessionRecord.STAGE_TYPE_DEEP)
                rem = minutes(SleepSessionRecord.STAGE_TYPE_REM)
                awake = minutes(SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED)
                sleepMin = minutes(SleepSessionRecord.STAGE_TYPE_DEEP, SleepSessionRecord.STAGE_TYPE_REM, SleepSessionRecord.STAGE_TYPE_LIGHT, SleepSessionRecord.STAGE_TYPE_SLEEPING)
            } else {
                awake = minutes(SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED)
                sleepMin = (sleep.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() } - (awake ?: 0)).toInt()
            }
        }
        val sleepStart = sleep.minOfOrNull { it.startTime }
        val sleepEnd = sleep.maxOfOrNull { it.endTime }

        val todayStart = today.atStartOfDay(zone).toInstant()
        val yesterdayStart = today.minusDays(1).atStartOfDay(zone).toInstant()
        val baselineStart = today.minusDays(15).atStartOfDay(zone).toInstant()
        // Overnight window: the sleep itself, or midnight to now when there is no sleep record.
        val nightFrom = sleepStart ?: today.minusDays(1).atTime(22, 0).atZone(zone).toInstant()
        val nightTo = sleepEnd ?: now

        // Resting heart rate: device-written value, or the lowest-decile average of overnight heart rate.
        val rhrToday = safe { c.readRecords(ReadRecordsRequest(RestingHeartRateRecord::class, TimeRangeFilter.between(yesterdayStart.plus(Duration.ofHours(12)), now))).records }
            ?.maxByOrNull { it.time }?.beatsPerMinute?.toDouble()
            ?: overnightRestingHr(c, nightFrom, nightTo)
        val rhrBaseline = safe { c.readRecords(ReadRecordsRequest(RestingHeartRateRecord::class, TimeRangeFilter.between(baselineStart, yesterdayStart.plus(Duration.ofHours(12))))).records }
            ?.groupBy { it.time.atZone(zone).toLocalDate() }?.map { (_, v) -> v.map { it.beatsPerMinute }.average() }
            ?.takeIf { it.size >= 3 }?.average()

        val hrv = safe { c.readRecords(ReadRecordsRequest(HeartRateVariabilityRmssdRecord::class, TimeRangeFilter.between(nightFrom, nightTo.plus(Duration.ofHours(2)).coerceAtMost(now)))).records }
            ?.map { it.heartRateVariabilityMillis }?.takeIf { it.isNotEmpty() }?.average()
        val hrvBaseline = safe { c.readRecords(ReadRecordsRequest(HeartRateVariabilityRmssdRecord::class, TimeRangeFilter.between(baselineStart, nightFrom))).records }
            ?.groupBy { it.time.atZone(zone).toLocalDate() }?.map { (_, v) -> v.map { it.heartRateVariabilityMillis }.average() }
            ?.takeIf { it.size >= 3 }?.average()

        val stepsYesterday = safe { c.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(yesterdayStart, todayStart)))[StepsRecord.COUNT_TOTAL] }
        val stepsBaseline = safe {
            c.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(setOf(StepsRecord.COUNT_TOTAL),
                TimeRangeFilter.between(today.minusDays(15).atStartOfDay(), today.minusDays(1).atStartOfDay()), Period.ofDays(1)))
                .mapNotNull { it.result[StepsRecord.COUNT_TOTAL] }
        }?.takeIf { it.size >= 3 }?.average()

        val exerciseMin = safe { c.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, TimeRangeFilter.between(yesterdayStart, todayStart))).records }
            ?.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }?.toInt()
        val activeKcal = safe { c.aggregate(AggregateRequest(setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL), TimeRangeFilter.between(yesterdayStart, todayStart)))[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL] }
            ?.inKilocalories

        val resp = safe { c.readRecords(ReadRecordsRequest(RespiratoryRateRecord::class, TimeRangeFilter.between(nightFrom, nightTo))).records }
            ?.map { it.rate }?.takeIf { it.isNotEmpty() }?.average()
        val respBaseline = safe { c.readRecords(ReadRecordsRequest(RespiratoryRateRecord::class, TimeRangeFilter.between(baselineStart, nightFrom))).records }
            ?.groupBy { it.time.atZone(zone).toLocalDate() }?.map { (_, v) -> v.map { it.rate }.average() }
            ?.takeIf { it.size >= 3 }?.average()
        val spo2 = safe { c.readRecords(ReadRecordsRequest(OxygenSaturationRecord::class, TimeRangeFilter.between(nightFrom, nightTo))).records }
            ?.map { it.percentage.value }?.takeIf { it.isNotEmpty() }?.average()

        return HealthMetrics(
            sleepMinutes = sleepMin?.takeIf { it > 0 }, deepMinutes = deep, remMinutes = rem, awakeMinutes = awake, hasSleepStages = hasStages,
            restingHeartRate = rhrToday, restingHeartRateBaseline = rhrBaseline,
            hrvRmssd = hrv, hrvBaseline = hrvBaseline,
            stepsYesterday = stepsYesterday, stepsBaseline = stepsBaseline,
            exerciseMinutesYesterday = exerciseMin, activeCaloriesYesterday = activeKcal,
            respiratoryRate = resp, respiratoryRateBaseline = respBaseline, oxygenSaturation = spo2
        )
    }

    private suspend fun overnightRestingHr(c: HealthConnectClient, from: Instant, to: Instant): Double? {
        if (!to.isAfter(from)) return null
        val samples = safe { c.readRecords(ReadRecordsRequest(HeartRateRecord::class, TimeRangeFilter.between(from, to))).records }
            ?.flatMap { r -> r.samples.map { it.beatsPerMinute } }?.sorted().orEmpty()
        if (samples.size < 20) return null
        return samples.take(maxOf(1, samples.size / 10)).average()
    }

    /** Health Connect throws SecurityException for types the user didn't allow; treat those as missing data. */
    private suspend fun <T> safe(block: suspend () -> T): T? = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun Instant.coerceAtMost(max: Instant) = if (isAfter(max)) max else this
}
