package com.fityatra.app.ui.screens

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.fityatra.app.AppContainer
import com.fityatra.app.data.WorkoutItem
import com.fityatra.app.data.entities.*
import com.fityatra.app.domain.ProgramGenerator
import com.fityatra.app.domain.Progression
import com.fityatra.app.domain.Progression.fmt
import com.fityatra.app.pose.FormExercise
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.Routes
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class WorkoutViewModel(private val c: AppContainer, private val sessionId: Long) : ViewModel() {
    private val repo = c.repository
    var session by mutableStateOf<WorkoutSession?>(null)
        private set
    var plan by mutableStateOf<WorkoutPlan?>(null)
        private set
    var items by mutableStateOf<List<WorkoutItem>>(emptyList())
        private set
    val sets = repo.setsForSession(sessionId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    val exercises = repo.exercises.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var restRemaining by mutableIntStateOf(0)
        private set
    private var restJob: Job? = null
    private val extra = mutableListOf<Long>()

    init { viewModelScope.launch { load() } }

    private suspend fun load() {
        val s = repo.sessionById(sessionId) ?: return
        session = s
        plan = repo.observePlan(s.planId).first()
        items = repo.workoutItems(s, extra)
    }

    fun logSet(item: WorkoutItem, reps: Int, weight: Double, rpe: Int) = viewModelScope.launch {
        val rest = item.planExercise?.restSeconds ?: settings.value.restTimerDefault
        repo.logSet(sessionId, item.exercise.id, reps, weight, rpe, rest)
        startRest(rest)
    }

    fun deleteSet(set: WorkoutSet) = viewModelScope.launch { repo.deleteSet(set) }

    fun addExercise(id: Long) = viewModelScope.launch {
        if (id !in extra) extra += id
        session?.let { items = repo.workoutItems(it, extra) }
    }

    fun startRest(seconds: Int) {
        restJob?.cancel()
        restRemaining = seconds
        restJob = viewModelScope.launch {
            while (restRemaining > 0) { delay(1000); restRemaining-- }
            runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80).startTone(ToneGenerator.TONE_PROP_BEEP2, 400) }
        }
    }

    fun addRest(seconds: Int) { restRemaining = (restRemaining + seconds).coerceAtLeast(0) }
    fun skipRest() { restJob?.cancel(); restRemaining = 0 }

    fun finish(effort: Int, notes: String, done: () -> Unit) = viewModelScope.launch {
        repo.finishWorkout(sessionId, effort, notes); done()
    }

    fun discard(done: () -> Unit) = viewModelScope.launch { repo.discardWorkout(sessionId); done() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutScreen(nav: NavHostController, sessionId: Long) {
    val vm = appViewModel(key = "workout$sessionId") { WorkoutViewModel(it, sessionId) }
    val sets by vm.sets.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val library by vm.exercises.collectAsStateWithLifecycle()
    val session = vm.session
    var showFinish by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    val unit = settings.unitSystem
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(session) {
        while (session != null) { elapsed = (System.currentTimeMillis() - session.date.time) / 1000; delay(1000) }
    }

    Column {
        AppTopBar(
            session?.let { s -> vm.plan?.let { "Day ${s.planDay} · ${planDayName(it, s.planDay)}" } } ?: "Workout", nav,
            actions = { IconButton(onClick = { showDiscard = true }) { Icon(Icons.Filled.Close, contentDescription = "Discard workout") } }
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("⏱ ${elapsed / 60}:${(elapsed % 60).toString().padStart(2, '0')}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (session?.isDeload == true) Pill("Deload week", MaterialTheme.colorScheme.tertiaryContainer)
            Spacer(Modifier.width(8.dp))
            Text("${sets.size} sets", style = MaterialTheme.typography.bodyMedium)
        }
        if (vm.restRemaining > 0) {
            Card(Modifier.fillMaxWidth().padding(16.dp, 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Rest ${vm.restRemaining / 60}:${(vm.restRemaining % 60).toString().padStart(2, '0')}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.addRest(15) }) { Text("+15s") }
                    TextButton(onClick = { vm.skipRest() }) { Text("Skip") }
                }
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (vm.items.isEmpty()) item { EmptyState(if (session == null) "Loading…" else "No exercises for this day (or all skipped for a readiness recovery day). Add one below.") }
            items(vm.items, key = { it.exercise.id }) { item ->
                ExerciseLogCard(
                    item = item, unit = unit, logged = sets.filter { it.exerciseId == item.exercise.id },
                    onLog = { reps, w, rpe -> vm.logSet(item, reps, w, rpe) },
                    onDelete = { vm.deleteSet(it) },
                    onFilm = { nav.navigate(Routes.formCamera(FormExercise.forExerciseName(item.exercise.name).name, item.exercise.id)) }
                )
            }
            item {
                OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("Add exercise")
                }
            }
        }
        Button(
            onClick = { showFinish = true }, enabled = sets.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) { Text("Finish workout") }
    }

    if (showFinish) {
        var effort by remember { mutableFloatStateOf(7f) }
        var notes by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFinish = false },
            title = { Text("Finish workout") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("How hard was it overall? RPE ${effort.toInt()} / 10")
                    Slider(value = effort, onValueChange = { effort = it }, valueRange = 1f..10f, steps = 8)
                    OutlinedTextField(notes, { notes = it }, label = { Text("Notes (optional)") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showFinish = false
                    vm.finish(effort.toInt(), notes) { nav.navigate("coach/run/ANALYSIS") { popUpTo("home") } }
                }) { Text("Save & analyse") }
            },
            dismissButton = {
                TextButton(onClick = { showFinish = false; vm.finish(effort.toInt(), notes) { nav.popBackStack("home", false) } }) { Text("Save") }
            }
        )
    }
    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text("Discard this workout?") },
            text = { Text("Logged sets for this session will be deleted.") },
            confirmButton = { TextButton(onClick = { vm.discard { nav.popBackStack() } }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { showDiscard = false }) { Text("Keep") } }
        )
    }
    if (showPicker) ExercisePickerDialog(library, onDismiss = { showPicker = false }) { vm.addExercise(it.id); showPicker = false }
}

@Composable
private fun ExerciseLogCard(
    item: WorkoutItem,
    unit: String,
    logged: List<WorkoutSet>,
    onLog: (Int, Double, Int) -> Unit,
    onDelete: (WorkoutSet) -> Unit,
    onFilm: (() -> Unit)?
) {
    val timed = item.exercise.name in ProgramGenerator.timedExercises
    val step = if (unit == "lb") 5.0 else 2.5
    var weight by remember(item.exercise.id, unit) { mutableDoubleStateOf(logged.lastOrNull()?.weight ?: item.suggestedWeight) }
    var reps by remember(item.exercise.id) { mutableIntStateOf(logged.lastOrNull()?.reps ?: item.targetReps) }
    var rpe by remember(item.exercise.id) { mutableIntStateOf(0) }
    val done = logged.size >= item.targetSets
    var howTo by remember(item.exercise.id) { mutableStateOf(false) }
    if (howTo) ExerciseHowToDialog(item.exercise) { howTo = false }
    SectionCard(
        item.exercise.name + if (done) " ✓" else "",
        action = {
            Row {
                TextButton(onClick = { howTo = true }) { Text("How to") }
                if (onFilm != null) TextButton(onClick = onFilm) { Text("Film form") }
            }
        }
    ) {
        item.exercise.primaryMuscles.takeIf { it.isNotBlank() }?.let {
            Text("Targets: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val target = "${item.targetSets} × ${item.targetReps}${if (timed) " s" else ""}" + if (item.suggestedWeight > 0) " @ ${fmt(item.suggestedWeight)} $unit" else ""
        Text("Target: $target", fontWeight = FontWeight.Medium)
        item.suggestion?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        item.readinessNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.tertiary) }
        if (item.lastTime.isNotEmpty()) Text("Last time: " + item.lastTime.joinToString { if (it.weight > 0) "${fmt(it.weight)}×${it.reps}" else "${it.reps}" }, style = MaterialTheme.typography.bodySmall)
        item.planExercise?.notes?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        logged.forEachIndexed { i, s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Set ${i + 1}: " + (if (s.weight > 0) "${fmt(s.weight)} $unit × " else "") + "${s.reps}${if (timed) " s" else " reps"}" + if (s.rpe > 0) " · RPE ${s.rpe}" else "",
                    modifier = Modifier.weight(1f))
                IconButton(onClick = { onDelete(s) }) { Icon(Icons.Filled.Delete, contentDescription = "Delete set") }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Stepper("Weight ($unit)", fmt(weight), { weight = (weight - step).coerceAtLeast(0.0) }, { weight += step })
            Stepper(if (timed) "Seconds" else "Reps", "$reps", { reps = (reps - if (timed) 5 else 1).coerceAtLeast(0) }, { reps += if (timed) 5 else 1 })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("RPE", style = MaterialTheme.typography.labelMedium)
            listOf(0, 6, 7, 8, 9, 10).forEach { v ->
                FilterChip(selected = rpe == v, onClick = { rpe = v }, label = { Text(if (v == 0) "–" else "$v") })
            }
        }
        Button(onClick = { onLog(reps, weight, rpe) }, enabled = reps > 0, modifier = Modifier.fillMaxWidth()) { Text("Log set ${logged.size + 1}") }
    }
}

@Composable
fun ExercisePickerDialog(exercises: List<Exercise>, onDismiss: () -> Unit, onPick: (Exercise) -> Unit) {
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add exercise") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text("Search name, muscle or equipment") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(exercises.filter { it.matchesQuery(query) }, key = { it.id }) { e ->
                        TextButton(onClick = { onPick(e) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(e.name)
                                e.summary().takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
