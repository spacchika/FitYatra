package com.fityatra.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import com.fityatra.app.data.entities.*
import com.fityatra.app.domain.*
import com.fityatra.app.domain.Progression.fmt
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.Routes
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** Human name for a plan day: template names for generated plans, "Day N" otherwise. */
fun planDayName(plan: WorkoutPlan, day: Int): String =
    if (plan.goal.isNotBlank()) ProgramGenerator.dayNames(plan.daysPerWeek).getOrElse(day - 1) { "Day $day" } else "Day $day"

class PlansViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository
    val plans = repo.plans.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    fun activate(p: WorkoutPlan) = viewModelScope.launch { repo.setActivePlan(p.id) }
    fun delete(p: WorkoutPlan) = viewModelScope.launch { repo.deletePlan(p) }
    fun generate(profile: TraineeProfile, activate: Boolean, open: (Long) -> Unit) = viewModelScope.launch {
        open(repo.createPlan(ProgramGenerator.generate(profile), profile.goal, activate))
    }
    fun createBlank(name: String, days: Int, activate: Boolean, open: (Long) -> Unit) = viewModelScope.launch {
        open(repo.createEmptyPlan(name, "", days, activate))
    }
}

@Composable
fun PlansScreen(nav: NavHostController) {
    val vm = appViewModel { PlansViewModel(it) }
    val plans by vm.plans.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var showNew by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<WorkoutPlan?>(null) }
    Column {
        AppTopBar("Workout plans", actions = {
            TextButton(onClick = { nav.navigate("library") }) { Text("Exercises") }
        })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (plans.isEmpty()) item { EmptyState("No plans yet. Generate one from your profile.") }
            items(plans, key = { it.id }) { p ->
                ElevatedCard(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.plan(p.id)) }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(p.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                                if (p.isActive) Pill("Active")
                            }
                            Text("${p.daysPerWeek} days/week", style = MaterialTheme.typography.bodySmall)
                            if (p.description.isNotBlank()) Text(p.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (!p.isActive) IconButton(onClick = { vm.activate(p) }) { Icon(Icons.Filled.Check, contentDescription = "Make active") }
                        IconButton(onClick = { confirmDelete = p }) { Icon(Icons.Filled.Delete, contentDescription = "Delete plan") }
                    }
                }
            }
        }
        Button(onClick = { showNew = true }, modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text("New plan") }
    }
    if (showNew) NewPlanDialog(settings, onDismiss = { showNew = false },
        onGenerate = { profile, active -> showNew = false; vm.generate(profile, active) { nav.navigate(Routes.plan(it)) } },
        onBlank = { name, days, active -> showNew = false; vm.createBlank(name, days, active) { nav.navigate(Routes.plan(it)) } })
    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete \"${p.name}\"?") },
            text = { Text("This also deletes the workouts logged against this plan.") },
            confirmButton = { TextButton(onClick = { vm.delete(p); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewPlanDialog(
    settings: UserSettings,
    onDismiss: () -> Unit,
    onGenerate: (TraineeProfile, Boolean) -> Unit,
    onBlank: (String, Int, Boolean) -> Unit
) {
    var blank by remember { mutableStateOf(false) }
    var goal by remember { mutableStateOf(FitnessGoal.from(settings.goal)) }
    var exp by remember { mutableStateOf(Experience.from(settings.experience)) }
    var days by remember { mutableIntStateOf(settings.trainingDaysPerWeek) }
    var equipment by remember { mutableStateOf(Equipment.from(settings.equipment)) }
    var name by remember { mutableStateOf("My plan") }
    var activate by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New plan") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!blank, { blank = false }, { Text("Generate for me") })
                    FilterChip(blank, { blank = true }, { Text("Blank") })
                }
                if (blank) OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                else {
                    Text("Goal", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { FitnessGoal.entries.forEach { FilterChip(goal == it, { goal = it }, { Text(it.displayName) }) } }
                    Text("Experience", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Experience.entries.forEach { FilterChip(exp == it, { exp = it }, { Text(it.displayName) }) } }
                    Text("Equipment", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Equipment.entries.forEach { FilterChip(equipment == it, { equipment = it }, { Text(it.displayName) }) } }
                }
                Text("Days per week", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { (2..6).forEach { FilterChip(days == it, { days = it }, { Text("$it") }) } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(activate, { activate = it }); Text("Make it my active plan")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (blank) onBlank(name.ifBlank { "My plan" }, days, activate)
                else onGenerate(TraineeProfile(goal, exp, days, settings.sessionMinutes, equipment, settings.limitations), activate)
            }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ------------------------------ Plan detail ------------------------------

class PlanDetailViewModel(private val c: AppContainer, val planId: Long) : ViewModel() {
    private val repo = c.repository
    val plan = repo.observePlan(planId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val rows = repo.planExercises(planId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val exercises = repo.exercises.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    fun add(day: Int, e: Exercise) = viewModelScope.launch { repo.addExerciseToPlan(planId, day, e.id, 3, 10, 0.0, settings.value.restTimerDefault) }
    fun update(e: WorkoutPlanExercise) = viewModelScope.launch { repo.updatePlanExercise(e) }
    fun delete(e: WorkoutPlanExercise) = viewModelScope.launch { repo.deletePlanExercise(e) }
    fun move(e: WorkoutPlanExercise, up: Boolean) = viewModelScope.launch { repo.movePlanExercise(e, up) }
    fun activate() = viewModelScope.launch { repo.setActivePlan(planId) }
    fun rename(name: String, description: String, days: Int) = viewModelScope.launch {
        plan.value?.let { repo.updatePlan(it.copy(name = name, description = description, daysPerWeek = days)) }
    }
}

@Composable
fun PlanDetailScreen(nav: NavHostController, planId: Long) {
    val vm = appViewModel(key = "plan$planId") { PlanDetailViewModel(it, planId) }
    val plan by vm.plan.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val library by vm.exercises.collectAsStateWithLifecycle()
    val unit = vm.settings.collectAsStateWithLifecycle().value.unitSystem
    val p = plan ?: run { AppTopBar("Plan", nav); return }
    var day by rememberSaveableInt(1)
    var editing by remember { mutableStateOf<WorkoutPlanExercise?>(null) }
    var picking by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val names = library.associate { it.id to it.name }

    Column {
        AppTopBar(p.name, nav, actions = {
            IconButton(onClick = { renaming = true }) { Icon(Icons.Filled.Edit, contentDescription = "Edit plan") }
        })
        if (!p.isActive) {
            Button(onClick = { vm.activate() }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("Make active") }
        }
        if (p.description.isNotBlank()) Text(p.description, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp, 4.dp))
        ScrollableTabRow(selectedTabIndex = (day - 1).coerceIn(0, p.daysPerWeek - 1), edgePadding = 8.dp) {
            (1..p.daysPerWeek).forEach { d ->
                Tab(selected = day == d, onClick = { day = d }, text = { Text("Day $d\n${planDayName(p, d)}") })
            }
        }
        val dayRows = rows.filter { it.dayOfWeek == day }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (dayRows.isEmpty()) item { EmptyState("No exercises on this day yet.") }
            items(dayRows, key = { it.id }) { r ->
                OutlinedCard(Modifier.fillMaxWidth().clickable { editing = r }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(names[r.exerciseId] ?: "Exercise", fontWeight = FontWeight.Medium)
                            Text("${r.sets} × ${r.reps}" + (if (r.weight > 0) " @ ${fmt(r.weight)} $unit" else "") + " · rest ${r.restSeconds}s" +
                                    if (r.exerciseType != "main") " · ${r.exerciseType}" else "", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { vm.move(r, true) }) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up") }
                        IconButton(onClick = { vm.move(r, false) }) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down") }
                    }
                }
            }
        }
        Button(onClick = { picking = true }, modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text("Add exercise to day $day") }
    }

    editing?.let { r ->
        PlanExerciseDialog(r, names[r.exerciseId] ?: "", unit, onDismiss = { editing = null },
            onSave = { vm.update(it); editing = null }, onDelete = { vm.delete(r); editing = null })
    }
    if (picking) ExercisePickerDialog(library, onDismiss = { picking = false }) { vm.add(day, it); picking = false }
    if (renaming) {
        var name by remember { mutableStateOf(p.name) }
        var desc by remember { mutableStateOf(p.description) }
        var days by remember { mutableIntStateOf(p.daysPerWeek) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Edit plan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(desc, { desc = it }, label = { Text("Description") })
                    Text("Days per week")
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { (1..7).forEach { FilterChip(days == it, { days = it }, { Text("$it") }) } }
                }
            },
            confirmButton = { TextButton(onClick = { vm.rename(name, desc, days); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PlanExerciseDialog(r: WorkoutPlanExercise, name: String, unit: String, onDismiss: () -> Unit, onSave: (WorkoutPlanExercise) -> Unit, onDelete: () -> Unit) {
    var sets by remember { mutableIntStateOf(r.sets) }
    var reps by remember { mutableIntStateOf(r.reps) }
    var weight by remember { mutableDoubleStateOf(r.weight) }
    var rest by remember { mutableIntStateOf(r.restSeconds) }
    var notes by remember { mutableStateOf(r.notes) }
    val step = if (unit == "lb") 5.0 else 2.5
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Stepper("Sets", "$sets", { sets = (sets - 1).coerceAtLeast(1) }, { sets++ })
                    Stepper("Reps", "$reps", { reps = (reps - 1).coerceAtLeast(1) }, { reps++ })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Stepper("Start weight", fmt(weight), { weight = (weight - step).coerceAtLeast(0.0) }, { weight += step })
                    Stepper("Rest (s)", "$rest", { rest = (rest - 15).coerceAtLeast(0) }, { rest += 15 })
                }
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onSave(r.copy(sets = sets, reps = reps, weight = weight, restSeconds = rest, notes = notes)) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDelete) { Text("Remove", color = MaterialTheme.colorScheme.error) } }
    )
}

@Composable
private fun rememberSaveableInt(initial: Int): MutableIntState = androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(initial) }

// ------------------------------ Exercise library ------------------------------

class LibraryViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository
    val exercises = repo.exercises.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val categories = repo.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun add(name: String, categoryId: Long, desc: String) = viewModelScope.launch { repo.addExercise(name, categoryId, desc) }
    fun addCategory(name: String) = viewModelScope.launch { repo.addCategory(name) }
    fun delete(e: Exercise) = viewModelScope.launch { repo.deleteExercise(e) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseLibraryScreen(nav: NavHostController) {
    val vm = appViewModel { LibraryViewModel(it) }
    val exercises by vm.exercises.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<Long?>(null) }
    var adding by remember { mutableStateOf(false) }
    var addingCategory by remember { mutableStateOf(false) }
    val catNames = categories.associate { it.id to it.name }
    Column {
        AppTopBar("Exercise library", nav, actions = { TextButton(onClick = { addingCategory = true }) { Text("+ Category") } })
        OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(category == null, { category = null }, { Text("All") })
            categories.forEach { cat -> FilterChip(category == cat.id, { category = cat.id }, { Text(cat.name) }) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(exercises.filter { (category == null || it.categoryId == category) && it.name.contains(query, true) }, key = { it.id }) { e ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontWeight = FontWeight.Medium)
                            Text(listOfNotNull(catNames[e.categoryId], e.description.ifBlank { null }, if (!e.isBuiltin) "custom" else null).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        com.fityatra.app.pose.FormExercise.forExerciseName(e.name)?.let { m ->
                            TextButton(onClick = { nav.navigate(Routes.formCamera(m.name, e.id)) }) { Text("Form") }
                        }
                        if (!e.isBuiltin) IconButton(onClick = { vm.delete(e) }) { Icon(Icons.Filled.Delete, contentDescription = "Delete") }
                    }
                }
            }
        }
        Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text("Add custom exercise") }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var cat by remember { mutableStateOf(categories.firstOrNull()?.id ?: 1L) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("New exercise") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(desc, { desc = it }, label = { Text("Description") })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { categories.forEach { c -> FilterChip(cat == c.id, { cat = c.id }, { Text(c.name) }) } }
                }
            },
            confirmButton = { TextButton(onClick = { if (name.isNotBlank()) vm.add(name, cat, desc); adding = false }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } }
        )
    }
    if (addingCategory) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addingCategory = false },
            title = { Text("New category") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { if (name.isNotBlank()) vm.addCategory(name); addingCategory = false }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { addingCategory = false }) { Text("Cancel") } }
        )
    }
}
