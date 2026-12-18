package com.fityatra.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.fityatra.app.data.entities.Exercise
import com.fityatra.app.domain.ExerciseLibrary
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.LocalContainer
import com.fityatra.app.ui.Routes
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.EmptyState
import com.fityatra.app.ui.components.Pill
import com.fityatra.app.ui.components.SectionCard
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository
    val exercises = repo.exercises.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val categories = repo.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun add(name: String, categoryId: Long, desc: String) = viewModelScope.launch { repo.addExercise(name, categoryId, desc) }
    fun addCategory(name: String) = viewModelScope.launch { repo.addCategory(name) }
    fun delete(e: Exercise) = viewModelScope.launch { repo.deleteExercise(e) }
}

private fun String.cap() = replaceFirstChar { it.uppercase() }

/** Matches name, target muscles and equipment, so "glutes" or "kettlebell" find exercises too. */
fun Exercise.matchesQuery(q: String): Boolean {
    if (q.isBlank()) return true
    return q.trim().split(Regex("\\s+")).all { w ->
        name.contains(w, true) || primaryMuscles.contains(w, true) || secondaryMuscles.contains(w, true) || equipment.contains(w, true)
    }
}

/** One-line summary for lists: target muscles · equipment (or the custom description). */
fun Exercise.summary(): String = listOfNotNull(
    primaryMuscles.ifBlank { null }?.cap(),
    equipment.ifBlank { null }?.cap(),
    description.ifBlank { null }.takeIf { primaryMuscles.isBlank() }
).joinToString(" · ")

private val LEVELS = listOf("beginner", "intermediate", "expert")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExerciseLibraryScreen(nav: NavHostController) {
    val vm = appViewModel { LibraryViewModel(it) }
    val exercises by vm.exercises.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<Long?>(null) }
    var equipment by rememberSaveable { mutableStateOf<String?>(null) }
    var level by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var addingCategory by remember { mutableStateOf(false) }
    val catNames = categories.associate { it.id to it.name }
    val equipmentOptions = remember(exercises) { exercises.map { it.equipment }.filter { it.isNotBlank() }.distinct().sorted() }
    val shown = remember(exercises, query, category, equipment, level) {
        exercises.filter {
            (category == null || it.categoryId == category) &&
                (equipment == null || it.equipment == equipment) &&
                (level == null || it.level == level) &&
                it.matchesQuery(query)
        }
    }
    Column {
        AppTopBar("Exercise library", nav, actions = { TextButton(onClick = { addingCategory = true }) { Text("+ Category") } })
        OutlinedTextField(
            query, { query = it },
            label = { Text("Search name, muscle or equipment") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(category == null, { category = null }, { Text("All") }) }
            items(categories, key = { it.id }) { cat -> FilterChip(category == cat.id, { category = if (category == cat.id) null else cat.id }, { Text(cat.name) }) }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            DropdownChip("Equipment", equipment, equipmentOptions) { equipment = it }
            DropdownChip("Level", level, LEVELS) { level = it }
            Spacer(Modifier.weight(1f))
            Text("${shown.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (shown.isEmpty()) item { EmptyState("No exercises match.") }
            items(shown, key = { it.id }) { e ->
                OutlinedCard(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.exercise(e.id)) }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontWeight = FontWeight.Medium)
                            Text(
                                listOfNotNull(catNames[e.categoryId], e.summary().ifBlank { null }, if (!e.isBuiltin) "custom" else null).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropdownChip(label: String, selected: String?, options: List<String>, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected != null,
            onClick = { open = true },
            label = { Text(selected?.cap() ?: label) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) }
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Any ${label.lowercase()}") }, onClick = { onSelect(null); open = false })
            options.forEach { o -> DropdownMenuItem(text = { Text(o.cap()) }, onClick = { onSelect(o); open = false }) }
        }
    }
}

// ------------------------------ Exercise detail ------------------------------

@Composable
fun ExerciseDetailScreen(nav: NavHostController, id: Long) {
    val repo = LocalContainer.current.repository
    val exercise by produceState<Exercise?>(null, id) { value = repo.exerciseById(id) }
    val categories by repo.categories.collectAsStateWithLifecycle(emptyList())
    val e = exercise
    Column {
        AppTopBar(e?.name ?: "Exercise", nav)
        if (e == null) { EmptyState("Loading…"); return@Column }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExerciseTags(e, categories.firstOrNull { it.id == e.categoryId }?.name)
            ExerciseHowTo(e)
        }
        Button(
            onClick = { nav.navigate(Routes.formCamera(com.fityatra.app.pose.FormExercise.forExerciseName(e.name).name, e.id)) },
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) { Text("Check my form") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseTags(e: Exercise, category: String?) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOfNotNull(
            category,
            e.exerciseType.ifBlank { null },
            e.level.ifBlank { null },
            e.equipment.ifBlank { null },
            e.mechanic.ifBlank { null },
            e.force.ifBlank { null }?.let { "$it movement" },
            if (!e.isBuiltin) "custom" else null
        ).forEach { Pill(it.cap()) }
    }
}

/** Target muscles and numbered how-to steps. Used on the detail screen and in the workout's "How to" dialog. */
@Composable
fun ExerciseHowTo(e: Exercise) {
    if (e.primaryMuscles.isNotBlank()) {
        SectionCard("Target muscles") {
            Text(e.primaryMuscles.cap(), fontWeight = FontWeight.Medium)
            if (e.secondaryMuscles.isNotBlank()) {
                Text("Also works: ${e.secondaryMuscles}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    val steps = ExerciseLibrary.splitSteps(e.instructions)
    SectionCard("How to perform") {
        when {
            steps.isNotEmpty() -> steps.forEachIndexed { i, s ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${i + 1}.", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(s, style = MaterialTheme.typography.bodyMedium)
                }
            }
            e.description.isNotBlank() -> Text(e.description)
            else -> Text("No steps for this exercise yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ExerciseHowToDialog(e: Exercise, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(e.name) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { ExerciseHowTo(e) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
