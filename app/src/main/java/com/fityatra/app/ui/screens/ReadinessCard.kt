package com.fityatra.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fityatra.app.data.entities.AdjustmentStatus
import com.fityatra.app.data.entities.DailyReadiness
import com.fityatra.app.domain.AdjustmentMode
import com.fityatra.app.domain.PlanAdjustment
import com.fityatra.app.domain.Progression.fmt
import com.fityatra.app.domain.ReadinessScore
import com.fityatra.app.health.HealthConnectStatus
import com.fityatra.app.health.ReadinessOutcome
import com.fityatra.app.ui.LocalContainer
import com.fityatra.app.ui.components.SectionCard
import com.fityatra.app.ui.components.scoreColor
import java.text.DateFormat

/**
 * Returns a function that asks for notification permission (Android 13+) and then the Health Connect
 * read permissions. [onDone] runs after the Health Connect screen closes.
 */
@Composable
fun rememberHealthConnectRequest(onDone: () -> Unit): () -> Unit {
    val health = LocalContainer.current.health
    val context = LocalContext.current
    val hcLauncher = rememberLauncherForActivityResult(health.permissionContract()) { onDone() }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hcLauncher.launch(health.permissions) }
    return {
        when (health.status()) {
            HealthConnectStatus.AVAILABLE ->
                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else hcLauncher.launch(health.permissions)
            HealthConnectStatus.NEEDS_UPDATE -> runCatching { context.startActivity(health.installIntent()) }
            HealthConnectStatus.NOT_SUPPORTED -> Unit
        }
    }
}

@Composable
fun ReadinessBadge(score: Int, size: Int = 56) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = scoreColor(score * 10), modifier = Modifier.size(size.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text("$score", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
fun ReadinessCard(
    row: DailyReadiness?,
    outcome: ReadinessOutcome?,
    busy: Boolean,
    unit: String,
    onConnect: () -> Unit,
    onRecalculate: () -> Unit,
    onAccept: (DailyReadiness) -> Unit,
    onDismiss: (DailyReadiness) -> Unit,
    onUndo: (DailyReadiness) -> Unit,
    onAskAi: (DailyReadiness) -> Unit
) {
    SectionCard("Readiness", action = {
        if (row != null || outcome == ReadinessOutcome.WaitingForSleep) TextButton(onClick = onRecalculate, enabled = !busy) { Text(if (row == null) "Calculate now" else "Recalculate") }
    }) {
        when {
            row == null && outcome == null -> Text("Checking Health Connect…")
            row == null && outcome == ReadinessOutcome.Unavailable -> {
                val needsUpdate = LocalContainer.current.health.status() == HealthConnectStatus.NEEDS_UPDATE
                Text(if (needsUpdate) "Install or update Health Connect to get a daily readiness score from your sleep and heart rate." else "Health Connect isn't available on this phone, so there's no readiness score. Your plan stays as it is.")
                if (needsUpdate) Button(onClick = onConnect) { Text("Get Health Connect") }
            }
            row == null && outcome == ReadinessOutcome.NotConnected -> {
                Text("Connect Health Connect and FitYatra will score your recovery from 1 to 10 each morning from your sleep, heart rate, HRV and activity, then suggest how to adjust today's workout.")
                Button(onClick = onConnect) { Text("Connect Health Connect") }
            }
            row == null -> {
                Text("Waiting for last night's sleep to sync from your watch or ring. Your score appears once you're up.", style = MaterialTheme.typography.bodyMedium)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            row.score == null -> {
                Text(row.advice)
                Text("Today's plan is unchanged.", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            else -> ScoredReadiness(row, busy, unit, onAccept, onDismiss, onUndo, onAskAi)
        }
    }
}

@Composable
private fun ScoredReadiness(
    row: DailyReadiness,
    busy: Boolean,
    unit: String,
    onAccept: (DailyReadiness) -> Unit,
    onDismiss: (DailyReadiness) -> Unit,
    onUndo: (DailyReadiness) -> Unit,
    onAskAi: (DailyReadiness) -> Unit
) {
    var showDetails by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ReadinessBadge(row.score ?: 0)
        Column(Modifier.weight(1f)) {
            Text("${row.score}/10 · ${row.label}", fontWeight = FontWeight.Bold)
            Text(row.advice, style = MaterialTheme.typography.bodySmall)
        }
    }
    ReadinessScore.parseStrings(row.detailsJson, "flags").forEach {
        Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    TextButton(onClick = { showDetails = !showDetails }, contentPadding = PaddingValues(0.dp)) { Text(if (showDetails) "Hide details" else "What's behind this score") }
    if (showDetails) {
        ReadinessScore.parseComponents(row.detailsJson).forEach {
            Row {
                Text(it.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text(it.value, style = MaterialTheme.typography.bodySmall)
            }
        }
        val missing = ReadinessScore.parseStrings(row.detailsJson, "missing")
        if (missing.isNotEmpty()) Text("Not available today: ${missing.joinToString()}", style = MaterialTheme.typography.labelSmall)
        Text("Calculated on this phone at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(row.computedAt)}", style = MaterialTheme.typography.labelSmall)
    }
    HorizontalDivider()

    val adj = PlanAdjustment.fromJson(row.adjustmentJson)
    when (row.adjustmentStatus) {
        AdjustmentStatus.NOT_NEEDED -> Text("No changes needed. Train as planned.", fontWeight = FontWeight.Medium)
        AdjustmentStatus.NO_PLAN -> Text("No active plan to adjust.", style = MaterialTheme.typography.bodySmall)
        AdjustmentStatus.PENDING -> {
            Text("Asking your coach how to adjust today's workout…", style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        AdjustmentStatus.SUGGESTED, AdjustmentStatus.ACCEPTED, AdjustmentStatus.DISMISSED -> if (adj != null) {
            val accepted = row.adjustmentStatus == AdjustmentStatus.ACCEPTED
            Text(
                when (row.adjustmentStatus) {
                    AdjustmentStatus.ACCEPTED -> if (adj.mode == AdjustmentMode.RECOVERY) "Today is a recovery day" else "Today's workout is adjusted"
                    AdjustmentStatus.DISMISSED -> "You kept the original plan"
                    else -> "Suggested change for today"
                },
                fontWeight = FontWeight.Bold
            )
            Text(adj.summary, style = MaterialTheme.typography.bodyMedium)
            if (row.adjustmentStatus != AdjustmentStatus.DISMISSED) AdjustmentDetails(adj, unit)
            Text(
                if (row.adjustmentSource == "rules") "Offline suggestion" + (row.adjustmentError.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
                else "Suggested by AI coach (${row.adjustmentSource})",
                style = MaterialTheme.typography.labelSmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (row.adjustmentStatus) {
                    AdjustmentStatus.SUGGESTED -> {
                        Button(onClick = { onAccept(row) }, enabled = !busy) { Text("Accept") }
                        OutlinedButton(onClick = { onDismiss(row) }, enabled = !busy) { Text("Keep plan") }
                    }
                    AdjustmentStatus.ACCEPTED -> OutlinedButton(onClick = { onUndo(row) }, enabled = !busy) { Text("Undo") }
                    else -> OutlinedButton(onClick = { onUndo(row) }, enabled = !busy) { Text("Show suggestion") }
                }
                if (!accepted && row.adjustmentSource == "rules") TextButton(onClick = { onAskAi(row) }, enabled = !busy) { Text("Ask AI") }
            }
            if (accepted) Text("Your saved plan hasn't changed. This only applies to today.", style = MaterialTheme.typography.labelSmall)
        }
    }
    if (busy && row.adjustmentStatus != AdjustmentStatus.PENDING) LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
private fun AdjustmentDetails(adj: PlanAdjustment, unit: String) {
    fun target(sets: Int, reps: Int, w: Double) = "$sets×$reps" + if (w > 0) " @ ${fmt(w)} $unit" else ""
    adj.exercises.filter { it.changed }.forEach { e ->
        Column {
            Text(
                "${e.name}: " + if (e.skipped) "skip today" else "${target(e.originalSets, e.originalReps, e.originalWeight)} → ${target(e.sets, e.reps, e.weight)}",
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium
            )
            if (e.note.isNotBlank()) Text(e.note, style = MaterialTheme.typography.labelSmall)
        }
    }
    if (adj.exercises.none { it.changed } && adj.mode != AdjustmentMode.RECOVERY) Text("All exercises as planned.", style = MaterialTheme.typography.bodySmall)
    if (adj.recoveryActivities.isNotEmpty()) {
        Text("Recovery", style = MaterialTheme.typography.labelLarge)
        adj.recoveryActivities.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
    }
}

/** Health Connect status and permissions, for the Settings screen. */
@Composable
fun HealthConnectSettings() {
    val health = LocalContainer.current.health
    val context = LocalContext.current
    var connected by remember { mutableStateOf<Boolean?>(null) }
    var background by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(refreshKey) {
        connected = health.isConnected()
        background = health.canReadInBackground()
    }
    val request = rememberHealthConnectRequest { refreshKey++ }
    val status = health.status()
    SectionCard("Health Connect") {
        Text("Reads sleep, heart rate, HRV, steps and activity to score your readiness from 1 to 10 each morning. The score is calculated on this phone.", style = MaterialTheme.typography.bodySmall)
        Text(
            when {
                status == HealthConnectStatus.NOT_SUPPORTED -> "Not available on this phone"
                status == HealthConnectStatus.NEEDS_UPDATE -> "Health Connect needs to be installed or updated"
                connected == null -> "Checking…"
                connected == true && background -> "Connected · morning score runs in the background"
                connected == true -> "Connected · score is calculated when you open the app (allow background access for a morning notification)"
                else -> "Not connected"
            },
            style = MaterialTheme.typography.labelLarge
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status != HealthConnectStatus.NOT_SUPPORTED) Button(onClick = request) {
                Text(when { status == HealthConnectStatus.NEEDS_UPDATE -> "Get Health Connect"; connected == true -> "Review permissions"; else -> "Connect" })
            }
            if (status == HealthConnectStatus.AVAILABLE) OutlinedButton(onClick = { runCatching { context.startActivity(health.settingsIntent()) } }) { Text("Open Health Connect") }
        }
    }
}
