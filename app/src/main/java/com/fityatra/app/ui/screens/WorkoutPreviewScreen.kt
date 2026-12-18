package com.fityatra.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.fityatra.app.AppContainer
import com.fityatra.app.data.WorkoutItem
import com.fityatra.app.data.entities.UserSettings
import com.fityatra.app.data.entities.WorkoutPlan
import com.fityatra.app.domain.ProgramGenerator
import com.fityatra.app.domain.Progression.fmt
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.Routes
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.*
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** "3 × 10 @ 60 kg" (or "3 × 30 s" for timed holds). */
fun WorkoutItem.targetText(unit: String): String {
    val timed = exercise.name in ProgramGenerator.timedExercises
    return "$targetSets × $targetReps${if (timed) " s" else ""}" + if (suggestedWeight > 0) " @ ${fmt(suggestedWeight)} $unit" else ""
}

private val sectionTitles = listOf("warmup" to "Warm-up", "main" to "Workout", "cooldown" to "Cool-down")

/** Plan-day exercises grouped as warm-up / workout / cool-down; extra exercises go with the workout. */
fun List<WorkoutItem>.grouped(): List<Pair<String, List<WorkoutItem>>> =
    sectionTitles.map { (type, title) ->
        title to filter { (it.planExercise?.exerciseType ?: "main") == type }
    }.filter { it.second.isNotEmpty() }

/** Compact list of a day's exercises with today's targets, for the Today card. */
@Composable
fun TodayExerciseList(items: List<WorkoutItem>, unit: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.grouped().forEach { (title, list) ->
            if (title == "Workout") {
                list.forEach { item ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.exercise.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(item.targetText(unit), style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                Text("$title: " + list.joinToString(" · ") { it.exercise.name }, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

class WorkoutPreviewViewModel(private val c: AppContainer, private val day: Int) : ViewModel() {
    private val repo = c.repository
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    var plan by mutableStateOf<WorkoutPlan?>(null)
        private set
    var items by mutableStateOf<List<WorkoutItem>>(emptyList())
        private set
    var deload by mutableStateOf(false)
        private set
    var inProgressDay by mutableStateOf<Int?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            val p = repo.activePlan.first()
            plan = p
            if (p != null) {
                deload = repo.isDeloadNow(p, repo.getSettings())
                inProgressDay = repo.inProgressSession()?.planDay
                items = repo.previewWorkout(p, day)
            }
            loaded = true
        }
    }

    fun start(open: (Long) -> Unit) = viewModelScope.launch {
        val p = plan ?: return@launch
        open(repo.startWorkout(p, day))
    }
}

/** Read-only look at a plan day's exercises and today's targets, with a button to start it. */
@Composable
fun WorkoutPreviewScreen(nav: NavHostController, day: Int) {
    val vm = appViewModel(key = "preview$day") { WorkoutPreviewViewModel(it, day) }
    val unit = vm.settings.collectAsStateWithLifecycle().value.unitSystem
    val plan = vm.plan
    val resuming = vm.inProgressDay != null

    Column {
        AppTopBar(plan?.let { "Day $day · ${planDayName(it, day)}" } ?: "Workout", nav)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    plan?.let { Text(it.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f, fill = false)) }
                    if (vm.deload) Pill("Deload week", MaterialTheme.colorScheme.tertiaryContainer)
                    val main = vm.items.filter { (it.planExercise?.exerciseType ?: "main") == "main" }
                    if (main.isNotEmpty()) Pill("${main.size} exercises · ${main.sumOf { it.targetSets }} sets")
                }
            }
            if (vm.loaded && (plan == null || vm.items.isEmpty())) {
                item { EmptyState(if (plan == null) "No active plan." else "No exercises on this day (or all skipped for a readiness recovery day).") }
            }
            vm.items.grouped().forEach { (title, list) ->
                item { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(list, key = { "${title}_${it.exercise.id}" }) { PreviewExerciseCard(it, unit) }
            }
        }
        if (plan != null) {
            Button(
                onClick = { vm.start { id -> nav.navigate(Routes.workout(id)) { popUpTo("home") } } },
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            ) {
                Text(
                    when {
                        vm.inProgressDay == day -> "Resume workout"
                        resuming -> "Resume workout in progress (Day ${vm.inProgressDay})"
                        else -> "Start workout"
                    }
                )
            }
        }
    }
}

@Composable
private fun PreviewExerciseCard(item: WorkoutItem, unit: String) {
    var howTo by remember(item.exercise.id) { mutableStateOf(false) }
    if (howTo) ExerciseHowToDialog(item.exercise) { howTo = false }
    SectionCard(item.exercise.name, action = { TextButton(onClick = { howTo = true }) { Text("How to") } }) {
        item.exercise.primaryMuscles.takeIf { it.isNotBlank() }?.let {
            Text("Targets: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val rest = item.planExercise?.restSeconds
        Text("Target: ${item.targetText(unit)}" + if (rest != null && rest > 0) " · rest ${rest}s" else "", fontWeight = FontWeight.Medium)
        item.suggestion?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        item.readinessNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.tertiary) }
        if (item.lastTime.isNotEmpty()) Text("Last time: " + item.lastTime.joinToString { if (it.weight > 0) "${fmt(it.weight)}×${it.reps}" else "${it.reps}" }, style = MaterialTheme.typography.bodySmall)
        item.planExercise?.notes?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        item.exercise.description.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
