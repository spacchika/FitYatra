package com.fityatra.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.fityatra.app.AppContainer
import com.fityatra.app.data.WorkoutItem
import com.fityatra.app.data.entities.*
import com.fityatra.app.data.toLocalDate
import com.fityatra.app.domain.*
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.Routes
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.*
import com.fityatra.app.health.ReadinessOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate

data class TodayInfo(
    val plan: WorkoutPlan,
    val nextDay: Int,
    val dayName: String,
    val plannedToday: Boolean,
    val deload: Boolean,
    /** The next day's exercises with today's targets, as the workout screen would show them. */
    val items: List<WorkoutItem>,
    val inProgressId: Long?
)

@OptIn(ExperimentalCoroutinesApi::class)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    val recovery = repo.recoveryLogs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val insights = repo.insights.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val sessions = repo.completedSessions.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var today by mutableStateOf<TodayInfo?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set

    private val day = MutableStateFlow(LocalDate.now())
    val readiness = day.flatMapLatest { repo.observeReadiness(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    var readinessOutcome by mutableStateOf<ReadinessOutcome?>(null)
        private set
    var readinessBusy by mutableStateOf(false)
        private set

    /** Scores today if sleep has ended and it hasn't been scored yet; [force] recalculates now. */
    fun refreshReadiness(force: Boolean = false) {
        if (readinessBusy) return
        day.value = LocalDate.now()
        readinessBusy = true
        viewModelScope.launch {
            readinessOutcome = runCatching { c.readiness.refreshToday(force) }.getOrNull()
            readinessBusy = false
        }
    }

    private fun readinessAction(block: suspend () -> Unit) {
        readinessBusy = true
        viewModelScope.launch { runCatching { block() }; readinessBusy = false }
    }
    fun acceptAdjustment(r: DailyReadiness) = readinessAction { c.readiness.accept(r) }
    fun dismissAdjustment(r: DailyReadiness) = readinessAction { c.readiness.dismiss(r) }
    fun undoAdjustment(r: DailyReadiness) = readinessAction { c.readiness.undo(r) }
    fun askAi(r: DailyReadiness) = readinessAction { c.readiness.resuggest(r) }

    init {
        viewModelScope.launch {
            // Readiness is included so the preview picks up an accepted or undone adjustment.
            combine(repo.activePlan, repo.completedSessions, readiness) { plan, _, _ -> plan }.collect { refresh(it) }
        }
    }

    private suspend fun refresh(plan: WorkoutPlan?) {
        loaded = true
        if (plan == null) { today = null; return }
        val next = repo.nextPlanDay(plan)
        val planned = Schedule.plannedDay(LocalDate.now(), plan.daysPerWeek) != null
        val inProgress = repo.inProgressSession()
        val planDay = inProgress?.takeIf { it.planId == plan.id }?.planDay ?: next
        today = TodayInfo(
            plan, planDay, planDayName(plan, planDay), planned,
            repo.isDeloadNow(plan, repo.getSettings()), repo.previewWorkout(plan, planDay), inProgress?.id
        )
    }

    fun startWorkout(day: Int, open: (Long) -> Unit) = viewModelScope.launch {
        val plan = today?.plan ?: return@launch
        open(repo.startWorkout(plan, day))
    }

    fun saveCheckIn(log: RecoveryLog) = viewModelScope.launch { repo.saveRecovery(log) }

    val caloriesToday = day.flatMapLatest { repo.foodFor(it) }.map { l -> l.sumOf { it.calories } }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val waterToday = day.flatMapLatest { repo.waterFor(it) }.map { l -> l.sumOf { it.ml } }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    fun addWater(ml: Int) = viewModelScope.launch { repo.addWater(LocalDate.now(), ml) }
}

@Composable
fun HomeScreen(nav: NavHostController) {
    val vm = appViewModel { HomeViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val recovery by vm.recovery.collectAsStateWithLifecycle()
    val insights by vm.insights.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val readiness by vm.readiness.collectAsStateWithLifecycle()
    val caloriesToday by vm.caloriesToday.collectAsStateWithLifecycle()
    val waterToday by vm.waterToday.collectAsStateWithLifecycle()
    val connectHealth = rememberHealthConnectRequest { vm.refreshReadiness() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshReadiness() }
    var showCheckIn by remember { mutableStateOf(false) }
    var showDayPicker by remember { mutableStateOf(false) }
    val today = vm.today
    val todayLog = recovery.firstOrNull()?.takeIf { it.date.toLocalDate() == LocalDate.now() }
    val workoutsLast3 = sessions.count { !it.date.toLocalDate().isBefore(LocalDate.now().minusDays(2)) }

    Column {
        AppTopBar(if (settings.displayName.isNotBlank()) "Hi, ${settings.displayName}" else "Today", actions = {
            IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
        })
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                if (today == null) {
                    SectionCard("No active plan") {
                        Text(if (vm.loaded) "Create a plan to get daily workouts." else "Loading…")
                        Button(onClick = { nav.navigate("plans") }) { Text("Go to plans") }
                    }
                } else {
                    SectionCard(if (today.inProgressId != null) "Workout in progress" else "Next workout") {
                        Text("${today.plan.name}", style = MaterialTheme.typography.bodySmall)
                        Text("Day ${today.nextDay} · ${today.dayName}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill(if (today.plannedToday) "Scheduled today" else "Rest day on your schedule")
                            if (today.deload) Pill("Deload week", MaterialTheme.colorScheme.tertiaryContainer)
                            val adj = readiness?.takeIf { it.adjustmentStatus == AdjustmentStatus.ACCEPTED }
                                ?.let { PlanAdjustment.fromJson(it.adjustmentJson) }?.takeIf { it.planId == today.plan.id && it.planDay == today.nextDay }
                            if (adj != null) Pill(if (adj.mode == AdjustmentMode.RECOVERY) "Recovery day" else "Adjusted for readiness", MaterialTheme.colorScheme.primaryContainer)
                        }
                        if (today.items.isNotEmpty()) TodayExerciseList(today.items, settings.unitSystem)
                        else Text("No exercises on this day.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { nav.navigate(Routes.preview(today.nextDay)) }, contentPadding = PaddingValues(0.dp)) {
                            Text("See exercise details")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.startWorkout(today.nextDay) { nav.navigate(Routes.workout(it)) } }) {
                                Text(if (today.inProgressId != null) "Resume" else "Start workout")
                            }
                            if (today.inProgressId == null) OutlinedButton(onClick = { showDayPicker = true }) { Text("Other day") }
                        }
                    }
                }
            }
            item {
                ReadinessCard(
                    row = readiness, outcome = vm.readinessOutcome, busy = vm.readinessBusy, unit = settings.unitSystem,
                    onConnect = connectHealth, onRecalculate = { vm.refreshReadiness(force = true) },
                    onAccept = vm::acceptAdjustment, onDismiss = vm::dismissAdjustment, onUndo = vm::undoAdjustment, onAskAi = vm::askAi
                )
            }
            item {
                FuelCard(settings, caloriesToday, waterToday, onOpen = { nav.navigate("nutrition") }, onAddWater = vm::addWater)
            }
            item {
                SectionCard("Daily check-in", action = { TextButton(onClick = { showCheckIn = true }) { Text(if (todayLog == null) "Check in" else "Update") } }) {
                    if (todayLog == null) Text("How do you feel? A 20-second check-in tunes the coach's advice and adds energy, soreness and stress to your readiness score when you recalculate.")
                    else {
                        val r = Readiness.score(todayLog, workoutsLast3)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ScoreBadge(r.score)
                            Column {
                                Text(r.label, fontWeight = FontWeight.Bold)
                                Text(r.advice, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        TextButton(onClick = { nav.navigate("coach") }) { Text("Get recovery advice") }
                    }
                }
            }
            item {
                val thisWeek = sessions.count { val d = it.date.toLocalDate(); d.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR) == LocalDate.now().get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR) && d.year == LocalDate.now().year }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("This week", "$thisWeek/${today?.plan?.daysPerWeek ?: settings.trainingDaysPerWeek}", Modifier.weight(1f))
                    StatTile("Workouts", "${sessions.size}", Modifier.weight(1f))
                    StatTile("Last", sessions.firstOrNull()?.let { "${java.time.temporal.ChronoUnit.DAYS.between(it.date.toLocalDate(), LocalDate.now())}d ago" } ?: "–", Modifier.weight(1f))
                }
            }
            item {
                SectionCard("Quick actions") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { nav.navigate("form") }, modifier = Modifier.weight(1f)) { Text("Check form") }
                        OutlinedButton(onClick = { nav.navigate("coach") }, modifier = Modifier.weight(1f)) { Text("Ask coach") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { nav.navigate("calendar") }, modifier = Modifier.weight(1f)) { Text("Calendar") }
                        OutlinedButton(onClick = { nav.navigate("library") }, modifier = Modifier.weight(1f)) { Text("Exercises") }
                    }
                }
            }
            insights.firstOrNull()?.let { latest ->
                item {
                    SectionCard("Latest from your coach", action = { TextButton(onClick = { nav.navigate("coach") }) { Text("More") } }) {
                        Text(latest.title, fontWeight = FontWeight.Medium)
                        Text(latest.content.lines().filter { it.isNotBlank() }.take(4).joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    if (showCheckIn) RecoveryCheckInDialog(onDismiss = { showCheckIn = false }) { vm.saveCheckIn(it); showCheckIn = false }
    if (showDayPicker && today != null) {
        AlertDialog(
            onDismissRequest = { showDayPicker = false },
            title = { Text("Choose a day") },
            text = {
                Column {
                    (1..today.plan.daysPerWeek).forEach { d ->
                        TextButton(onClick = { showDayPicker = false; nav.navigate(Routes.preview(d)) }) {
                            Text("Day $d · ${planDayName(today.plan, d)}")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDayPicker = false }) { Text("Cancel") } }
        )
    }
}

/** Today's calories and water at a glance, with a one-tap glass of water. */
@Composable
private fun FuelCard(settings: UserSettings, calories: Int, waterMl: Int, onOpen: () -> Unit, onAddWater: (Int) -> Unit) {
    val unit = settings.unitSystem
    val calorieGoal = Nutrition.calorieGoal(settings)
    val waterGoal = Nutrition.waterGoalMl(settings)
    val glass = Nutrition.quickAddsMl(unit).first()
    SectionCard("Calories & water", action = { TextButton(onClick = onOpen) { Text("Log food") } }) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row { Text("Calories", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text("$calories / $calorieGoal kcal", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) }
            GoalBar(calories.toFloat() / calorieGoal, if (calories > calorieGoal) androidx.compose.ui.graphics.Color(0xFFF76707) else MaterialTheme.colorScheme.primary)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row { Text("Water", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text("${Nutrition.formatWater(waterMl, unit)} / ${Nutrition.formatWater(waterGoal, unit)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) }
            GoalBar(waterMl.toFloat() / waterGoal, WaterBlue)
        }
        FilledTonalButton(onClick = { onAddWater(glass) }) { Text("+ ${Nutrition.formatWater(glass, unit)} water") }
    }
}
