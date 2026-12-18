package com.fityatra.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.fityatra.app.AppContainer
import com.fityatra.app.ai.AiProviders
import com.fityatra.app.ai.InsightType
import com.fityatra.app.data.entities.CoachInsight
import com.fityatra.app.data.entities.RecoveryLog
import com.fityatra.app.data.entities.UserSettings
import com.fityatra.app.data.toLocalDate
import com.fityatra.app.domain.Readiness
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Date

class CoachViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository
    val insights = repo.insights.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recovery = repo.recoveryLogs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    var running by mutableStateOf<InsightType?>(null)
        private set
    var expandedId by mutableStateOf<Long?>(null)

    fun hasKey(providerId: String) = c.coach.hasAi(providerId)

    fun run(type: InsightType, question: String? = null) {
        if (running != null) return
        running = type
        viewModelScope.launch {
            try {
                expandedId = c.coach.run(type, question).id
            } finally {
                running = null
            }
        }
    }

    fun delete(i: CoachInsight) = viewModelScope.launch { repo.deleteInsight(i) }
    fun saveCheckIn(log: RecoveryLog) = viewModelScope.launch { repo.saveRecovery(log) }
}

private val dateFmt = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")

@Composable
fun CoachScreen(nav: NavHostController, autoRun: String? = null) {
    val vm = appViewModel { CoachViewModel(it) }
    val insights by vm.insights.collectAsStateWithLifecycle()
    val recovery by vm.recovery.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var question by remember { mutableStateOf("") }
    var showCheckIn by remember { mutableStateOf(false) }
    var autoDone by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(autoRun) {
        if (!autoDone) autoRun?.let { t -> InsightType.entries.firstOrNull { it.name == t }?.let { vm.run(it) } }
        autoDone = true
    }
    val provider = AiProviders.byId(settings.aiProvider)
    val aiOn = settings.aiEnabled && vm.hasKey(provider.id)

    Column {
        AppTopBar("AI coach", if (autoRun != null) nav else null)
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (aiOn) "Using ${provider.suggestedModels.firstOrNull { it.id == settings.aiModel }?.label ?: settings.aiModel}" else "Offline coach",
                                fontWeight = FontWeight.Bold)
                            Text(if (aiOn) "Your training summary is sent to ${if (provider.needsBaseUrl) "your AI server" else provider.displayName} for each request. Videos never leave the phone."
                                else "Set up an AI model in Settings for AI analysis. The offline coach uses built-in rules.", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { nav.navigate("settings") }) { Text("Settings") }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CoachButton("Analyse my training", InsightType.ANALYSIS, vm, Modifier.weight(1f))
                        CoachButton("Plan next workouts", InsightType.RECOMMENDATION, vm, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CoachButton("Recovery advice", InsightType.RECOVERY, vm, Modifier.weight(1f))
                        OutlinedButton(onClick = { showCheckIn = true }, modifier = Modifier.weight(1f)) { Text("Recovery check-in") }
                    }
                    if (vm.running != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            recovery.firstOrNull()?.let { log ->
                item {
                    val r = Readiness.score(log)
                    SectionCard("Last check-in · ${log.date.toLocalDate()}") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ScoreBadge(r.score, "readiness")
                            Text("Sleep ${com.fityatra.app.domain.Progression.fmt(log.sleepHours)}h · energy ${log.energy}/5 · soreness ${log.soreness}/5 · stress ${log.stress}/5" +
                                    if (log.soreAreas.isNotBlank()) "\nSore: ${log.soreAreas}" else "", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item {
                SectionCard("Ask your coach") {
                    OutlinedTextField(question, { question = it }, placeholder = { Text("e.g. Should I train legs with sore knees?") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { vm.run(InsightType.QUESTION, question.trim()); question = "" }, enabled = question.isNotBlank() && vm.running == null) { Text("Ask") }
                }
            }
            if (insights.isEmpty()) item { EmptyState("Coach replies will appear here.") }
            items(insights, key = { it.id }) { i ->
                val expanded = vm.expandedId == i.id || (vm.expandedId == null && i == insights.first())
                ElevatedCard(Modifier.fillMaxWidth().clickable { vm.expandedId = if (expanded) -1 else i.id }) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(i.title, fontWeight = FontWeight.Bold)
                                Text("${dateFmt.format(i.createdAt.toInstant().atZone(java.time.ZoneId.systemDefault()))} · ${if (i.source == "rules") "offline coach" else i.source}",
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            IconButton(onClick = { vm.delete(i) }) { Icon(Icons.Filled.Delete, contentDescription = "Delete") }
                        }
                        if (expanded) CoachText(i.content)
                        else Text(i.content.lines().firstOrNull { it.isNotBlank() } ?: "", style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    }
                }
            }
        }
    }
    if (showCheckIn) RecoveryCheckInDialog(onDismiss = { showCheckIn = false }) { vm.saveCheckIn(it); showCheckIn = false }
}

@Composable
private fun CoachButton(label: String, type: InsightType, vm: CoachViewModel, modifier: Modifier) {
    Button(onClick = { vm.run(type) }, enabled = vm.running == null, modifier = modifier) {
        Text(if (vm.running == type) "Thinking…" else label)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecoveryCheckInDialog(onDismiss: () -> Unit, onSave: (RecoveryLog) -> Unit) {
    var sleep by remember { mutableFloatStateOf(7f) }
    var quality by remember { mutableIntStateOf(3) }
    var energy by remember { mutableIntStateOf(3) }
    var soreness by remember { mutableIntStateOf(2) }
    var stress by remember { mutableIntStateOf(2) }
    var areas by remember { mutableStateOf(setOf<String>()) }
    var notes by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recovery check-in") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Sleep: ${com.fityatra.app.domain.Progression.fmt(sleep.toDouble())} hours")
                Slider(sleep, { sleep = (it * 2).toInt() / 2f }, valueRange = 3f..11f)
                ScaleRow("Sleep quality", quality, "poor", "great") { quality = it }
                ScaleRow("Energy", energy, "drained", "fresh") { energy = it }
                ScaleRow("Muscle soreness", soreness, "none", "very sore") { soreness = it }
                ScaleRow("Stress", stress, "calm", "very stressed") { stress = it }
                if (soreness >= 2) {
                    Text("Where are you sore?")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("legs", "glutes", "back", "chest", "shoulders", "arms", "core").forEach { a ->
                            FilterChip(a in areas, { areas = if (a in areas) areas - a else areas + a }, { Text(a) })
                        }
                    }
                }
                OutlinedTextField(notes, { notes = it }, label = { Text("Anything else? (optional)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(RecoveryLog(date = Date(), sleepHours = sleep.toDouble(), sleepQuality = quality, soreness = soreness, energy = energy,
                    stress = stress, soreAreas = areas.joinToString(","), notes = notes.trim()))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
