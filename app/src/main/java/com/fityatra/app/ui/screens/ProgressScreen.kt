package com.fityatra.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.fityatra.app.AppContainer
import com.fityatra.app.data.dao.SetWithContext
import com.fityatra.app.data.entities.*
import com.fityatra.app.data.toDate
import com.fityatra.app.data.toLocalDate
import com.fityatra.app.domain.*
import com.fityatra.app.domain.Progression.fmt
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Date

class ProgressViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    val summary = combine(repo.completedSessions, repo.completedSets) { s, sets -> TrainingStats.summarize(s, sets) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val body = repo.bodyMetrics.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun addWeight(w: Double) = viewModelScope.launch { repo.saveBodyMetric(BodyMetric(date = Date(), bodyWeight = w)) }
}

private val shortDate = DateTimeFormatter.ofPattern("d MMM")

@Composable
fun ProgressScreen(nav: NavHostController) {
    val vm = appViewModel { ProgressViewModel(it) }
    val summary by vm.summary.collectAsStateWithLifecycle()
    val body by vm.body.collectAsStateWithLifecycle()
    val unit = vm.settings.collectAsStateWithLifecycle().value.unitSystem
    var selected by remember { mutableStateOf<Long?>(null) }
    var addingWeight by remember { mutableStateOf(false) }
    Column {
        AppTopBar("Progress", actions = { TextButton(onClick = { nav.navigate("calendar") }) { Text("Calendar") } })
        val s = summary
        if (s == null) { EmptyState("Loading…"); return@Column }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Workouts", "${s.totalWorkouts}", Modifier.weight(1f))
                    StatTile("Week streak", "${s.weekStreak}", Modifier.weight(1f))
                    StatTile("Avg time", if (s.averageDurationMinutes > 0) "${s.averageDurationMinutes}m" else "–", Modifier.weight(1f))
                }
            }
            item {
                SectionCard("Weekly volume") {
                    val change = if (s.volumePrevious7Days > 0) ((s.volumeLast7Days - s.volumePrevious7Days) / s.volumePrevious7Days * 100).toInt() else null
                    Text("${s.volumeLast7Days.toInt()} $unit lifted in the last 7 days" + (change?.let { " (${if (it >= 0) "+" else ""}$it% vs previous week)" } ?: ""))
                }
            }
            if (s.exercises.isEmpty()) item { EmptyState("Finish a workout to see your progress here.") }
            else {
                val current = s.exercises.firstOrNull { it.exerciseId == selected } ?: s.exercises.first()
                item {
                    SectionCard("Strength trend") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(s.exercises) { e -> FilterChip(e.exerciseId == current.exerciseId, { selected = e.exerciseId }, { Text(e.name) }) }
                        }
                        val usesWeight = current.points.any { it.bestE1rm > 0 }
                        Text(if (usesWeight) "Estimated 1-rep max ($unit)" else "Best reps", style = MaterialTheme.typography.labelMedium)
                        LineChart(current.points.map { ChartPoint(shortDate.format(it.date), (if (usesWeight) it.bestE1rm else it.topReps.toDouble()).toFloat()) })
                        if (usesWeight) Text("Best: ${fmt(Math.round(current.bestE1rm * 10) / 10.0)} $unit", style = MaterialTheme.typography.bodySmall)
                    }
                }
                items(s.exercises, key = { it.exerciseId }) { e ->
                    OutlinedCard(Modifier.fillMaxWidth().clickable { selected = e.exerciseId }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.name, fontWeight = FontWeight.Medium)
                                val last = e.lastTop?.let { if (it.weight > 0) "${fmt(it.weight)} $unit × ${it.reps}" else "${it.reps} reps" } ?: "–"
                                val prev = e.previousTop?.let { if (it.weight > 0) "${fmt(it.weight)} × ${it.reps}" else "${it.reps}" }
                                Text("Last top set: $last" + (prev?.let { " · before: $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                when (e.trend) { Trend.UP -> "▲"; Trend.DOWN -> "▼"; Trend.FLAT -> "■"; Trend.NEW -> "•" },
                                color = when (e.trend) { Trend.UP -> Color(0xFF2E7D32); Trend.DOWN -> Color(0xFFC62828); else -> MaterialTheme.colorScheme.outline },
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                    }
                }
            }
            item {
                SectionCard("Body weight", action = { TextButton(onClick = { addingWeight = true }) { Text("Add") } }) {
                    if (body.isEmpty()) Text("No weigh-ins yet.")
                    else LineChart(body.map { ChartPoint(shortDate.format(it.date.toLocalDate()), it.bodyWeight.toFloat()) }, valueSuffix = " $unit")
                }
            }
            item { OutlinedButton(onClick = { nav.navigate("form") }, modifier = Modifier.fillMaxWidth()) { Text("Form & posture trends") } }
            item { OutlinedButton(onClick = { nav.navigate("aesthetic") }, modifier = Modifier.fillMaxWidth()) { Text("Aesthetic mode: physique check") } }
        }
    }
    if (addingWeight) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addingWeight = false },
            title = { Text("Log body weight") },
            text = { OutlinedTextField(text, { text = it }, label = { Text("Weight ($unit)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true) },
            confirmButton = { TextButton(onClick = { text.toDoubleOrNull()?.let { vm.addWeight(it) }; addingWeight = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { addingWeight = false }) { Text("Cancel") } }
        )
    }
}

// ------------------------------ Calendar ------------------------------

class CalendarViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository
    val plan = repo.activePlan.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    val sessions = repo.completedSessions.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val sets = repo.completedSets.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
}

@Composable
fun CalendarScreen(nav: NavHostController) {
    val vm = appViewModel { CalendarViewModel(it) }
    val plan by vm.plan.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val sets by vm.sets.collectAsStateWithLifecycle()
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selected by remember { mutableStateOf(LocalDate.now()) }
    val doneDays = sessions.groupBy { it.date.toLocalDate() }
    val start = plan?.startDate?.toLocalDate()
    fun planned(d: LocalDate) = plan != null && (start == null || !d.isBefore(start)) && Schedule.plannedDay(d, plan!!.daysPerWeek) != null
    fun deload(d: LocalDate) = start != null && !d.isBefore(start) && Progression.isDeloadWeek(Schedule.weeksSince(start, d), settings.deloadFrequencyWeeks)

    Column {
        AppTopBar("Calendar", nav)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { month = month.minusMonths(1) }) { Text("‹") }
            Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            TextButton(onClick = { month = month.plusMonths(1) }) { Text("›") }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium) }
        }
        val first = month.atDay(1)
        val offset = first.dayOfWeek.value - 1
        val cells = (0 until offset).map { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        LazyVerticalGrid(GridCells.Fixed(7), Modifier.padding(horizontal = 8.dp).heightIn(max = 340.dp)) {
            items(cells) { d ->
                Box(Modifier.aspectRatio(1f).padding(3.dp), contentAlignment = Alignment.Center) {
                    if (d != null) {
                        val done = d in doneDays
                        val bg = when {
                            done -> MaterialTheme.colorScheme.primary
                            deload(d) && planned(d) -> MaterialTheme.colorScheme.tertiaryContainer
                            planned(d) -> MaterialTheme.colorScheme.secondaryContainer
                            else -> Color.Transparent
                        }
                        Box(
                            Modifier.fillMaxSize().clip(CircleShape).background(bg).clickable { selected = d },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("${d.dayOfMonth}", color = if (done) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (d == selected || d == LocalDate.now()) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Done", MaterialTheme.colorScheme.primaryContainer)
            Pill("Planned", MaterialTheme.colorScheme.secondaryContainer)
            Pill("Deload", MaterialTheme.colorScheme.tertiaryContainer)
        }
        val daySessions = doneDays[selected].orEmpty()
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text(selected.format(DateTimeFormatter.ofPattern("EEEE d MMMM")), fontWeight = FontWeight.Bold) }
            if (daySessions.isEmpty()) item {
                Text(if (planned(selected)) "Planned: day ${Schedule.plannedDay(selected, plan!!.daysPerWeek)} of your plan" + (if (deload(selected)) " (deload)" else "") else "Rest day")
            }
            items(daySessions) { w ->
                SectionCard("Day ${w.planDay} · ${w.durationMinutes} min" + if (w.perceivedEffort > 0) " · RPE ${w.perceivedEffort}" else "") {
                    sets.filter { it.sessionId == w.id }.groupBy { it.exerciseName }.forEach { (name, list) ->
                        Text("$name: " + list.joinToString { if (it.weight > 0) "${fmt(it.weight)}×${it.reps}" else "${it.reps}" }, style = MaterialTheme.typography.bodySmall)
                    }
                    if (w.notes.isNotBlank()) Text(w.notes, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
