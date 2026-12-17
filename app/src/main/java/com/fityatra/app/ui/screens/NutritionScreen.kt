package com.fityatra.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.fityatra.app.AppContainer
import com.fityatra.app.data.entities.FoodEntry
import com.fityatra.app.data.entities.UserSettings
import com.fityatra.app.data.entities.WaterEntry
import com.fityatra.app.domain.Meal
import com.fityatra.app.domain.Nutrition
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.EmptyState
import com.fityatra.app.ui.components.SectionCard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

val WaterBlue = Color(0xFF2F80ED)

@OptIn(ExperimentalCoroutinesApi::class)
class NutritionViewModel(c: AppContainer) : ViewModel() {
    private val repo = c.repository
    val day = MutableStateFlow(LocalDate.now())
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    val food = day.flatMapLatest { repo.foodFor(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val water = day.flatMapLatest { repo.waterFor(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val weekCalories = day.flatMapLatest { repo.weeklyCalories(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val weekWater = day.flatMapLatest { repo.weeklyWater(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recentFoods = repo.recentFoods.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun shiftDay(by: Long) { day.value = day.value.plusDays(by).coerceAtMost(LocalDate.now()) }
    fun addFood(name: String, calories: Int, protein: Double?, meal: Meal) =
        viewModelScope.launch { repo.addFood(day.value, name, calories, protein, meal.name) }
    fun updateFood(e: FoodEntry) = viewModelScope.launch { repo.updateFood(e) }
    fun deleteFood(e: FoodEntry) = viewModelScope.launch { repo.deleteFood(e) }
    fun addWater(ml: Int) = viewModelScope.launch { if (ml > 0) repo.addWater(day.value, ml) }
    fun deleteWater(e: WaterEntry) = viewModelScope.launch { repo.deleteWater(e) }
    fun saveGoals(calories: Int, waterMl: Int) =
        viewModelScope.launch { repo.saveSettings(settings.value.copy(calorieGoal = calories, waterGoalMl = waterMl)) }
}

@Composable
fun NutritionScreen(nav: NavHostController) {
    val vm = appViewModel { NutritionViewModel(it) }
    val day by vm.day.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val food by vm.food.collectAsStateWithLifecycle()
    val water by vm.water.collectAsStateWithLifecycle()
    val weekCalories by vm.weekCalories.collectAsStateWithLifecycle()
    val weekWater by vm.weekWater.collectAsStateWithLifecycle()
    val recent by vm.recentFoods.collectAsStateWithLifecycle()
    var addFoodFor by remember { mutableStateOf<FoodEntry?>(null) }
    var showAddFood by remember { mutableStateOf(false) }
    var showWaterInput by remember { mutableStateOf(false) }
    var showGoals by remember { mutableStateOf(false) }

    val unit = settings.unitSystem
    val calorieGoal = Nutrition.calorieGoal(settings)
    val waterGoal = Nutrition.waterGoalMl(settings)
    val proteinGoal = Nutrition.proteinGoalG(settings)
    val calories = food.sumOf { it.calories }
    val protein = food.mapNotNull { it.proteinG }.sum()
    val waterMl = water.sumOf { it.ml }
    val isToday = day == LocalDate.now()

    Column {
        AppTopBar("Calories & water", nav, actions = {
            IconButton(onClick = { showGoals = true }) { Icon(Icons.Filled.Edit, contentDescription = "Edit goals") }
        })
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.shiftDay(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous day") }
            Text(
                when (day) {
                    LocalDate.now() -> "Today"
                    LocalDate.now().minusDays(1) -> "Yesterday"
                    else -> day.format(DateTimeFormatter.ofPattern("EEE, d MMM"))
                },
                Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium
            )
            IconButton(onClick = { vm.shiftDay(1) }, enabled = !isToday) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next day") }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard("Calories", action = { Button(onClick = { addFoodFor = null; showAddFood = true }) { Text("Add food") } }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ProgressRing(calories.toFloat() / calorieGoal, MaterialTheme.colorScheme.primary, overColor = Color(0xFFF76707)) {
                            Text("$calories", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                            Text("kcal", style = MaterialTheme.typography.labelSmall)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val left = calorieGoal - calories
                            Text(if (left >= 0) "$left kcal left" else "${-left} kcal over", fontWeight = FontWeight.Bold)
                            Text("Goal $calorieGoal kcal${if (settings.calorieGoal == 0) " (suggested)" else ""}", style = MaterialTheme.typography.bodySmall)
                            if (protein > 0 || proteinGoal != null) {
                                Text("Protein ${protein.roundToInt()} g" + (proteinGoal?.let { " of $it g" } ?: ""), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (recent.isNotEmpty()) {
                        Text("Add again", style = MaterialTheme.typography.labelMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(recent, key = { it.id }) { r ->
                                AssistChip(
                                    onClick = { vm.addFood(r.name, r.calories, r.proteinG, Meal.forHour(LocalTime.now().hour)) },
                                    label = { Text("${r.name} · ${r.calories}") }
                                )
                            }
                        }
                    }
                }
            }
            item {
                SectionCard("Water", action = { TextButton(onClick = { showWaterInput = true }) { Text("Custom") } }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ProgressRing(waterMl.toFloat() / waterGoal, WaterBlue) {
                            Text("${(waterMl * 100f / waterGoal).roundToInt()}%", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${Nutrition.formatWater(waterMl, unit)} of ${Nutrition.formatWater(waterGoal, unit)}", fontWeight = FontWeight.Bold)
                            Text(if (settings.waterGoalMl == 0) "Suggested from your body weight and training" else "Your goal", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Nutrition.quickAddsMl(unit).forEach { ml ->
                            FilledTonalButton(onClick = { vm.addWater(ml) }, modifier = Modifier.weight(1f)) { Text("+ ${Nutrition.formatWater(ml, unit)}") }
                        }
                        OutlinedButton(onClick = { water.lastOrNull()?.let(vm::deleteWater) }, enabled = water.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("Undo") }
                    }
                    if (water.isNotEmpty()) {
                        Text(
                            water.joinToString("  ·  ") { "${time(it.loggedAt)} ${Nutrition.formatWater(it.ml, unit)}" },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            item {
                SectionCard("Food log") {
                    if (food.isEmpty()) EmptyState("Nothing logged ${if (isToday) "today" else "this day"} yet.")
                    Meal.entries.forEach { meal ->
                        val entries = food.filter { Meal.from(it.meal) == meal }
                        if (entries.isNotEmpty()) {
                            Row(Modifier.fillMaxWidth()) {
                                Text(meal.displayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Text("${entries.sumOf { it.calories }} kcal", style = MaterialTheme.typography.titleSmall)
                            }
                            entries.forEach { e ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { addFoodFor = e; showAddFood = true },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(e.name)
                                        Text(
                                            listOfNotNull(time(e.loggedAt), e.proteinG?.let { "${it.roundToInt()} g protein" }).joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text("${e.calories}")
                                    IconButton(onClick = { vm.deleteFood(e) }) { Icon(Icons.Filled.Close, contentDescription = "Delete ${e.name}") }
                                }
                            }
                        }
                    }
                }
            }
            item {
                SectionCard("Last 7 days") {
                    Text("Calories", style = MaterialTheme.typography.labelMedium)
                    WeekBars(weekCalories, calorieGoal, MaterialTheme.colorScheme.primary)
                    Text("Water", style = MaterialTheme.typography.labelMedium)
                    WeekBars(weekWater, waterGoal, WaterBlue)
                }
            }
        }
    }

    if (showAddFood) {
        FoodDialog(
            initial = addFoodFor,
            onDismiss = { showAddFood = false },
            onSave = { name, kcal, protein, meal ->
                val editing = addFoodFor
                if (editing != null) vm.updateFood(editing.copy(name = name.trim(), calories = kcal, proteinG = protein, meal = meal.name))
                else vm.addFood(name, kcal, protein, meal)
                showAddFood = false
            }
        )
    }
    if (showWaterInput) {
        NumberDialog("Add water", "Amount (${Nutrition.waterUnit(unit)})", "", onDismiss = { showWaterInput = false }) {
            vm.addWater(Nutrition.toMl(it, unit)); showWaterInput = false
        }
    }
    if (showGoals) {
        GoalsDialog(settings, onDismiss = { showGoals = false }) { kcal, ml -> vm.saveGoals(kcal, ml); showGoals = false }
    }
}

private fun time(d: java.util.Date) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(d)

/** A ring that fills to [fraction] (it turns [overColor] past 100%). */
@Composable
fun ProgressRing(fraction: Float, color: Color, size: Int = 96, overColor: Color = color, content: @Composable ColumnScope.() -> Unit) {
    val sweep by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(600), label = "ring")
    val track = MaterialTheme.colorScheme.surfaceVariant
    val c = if (fraction > 1f) overColor else color
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = (size / 10f).dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(c, -90f, 360f * sweep, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

/** Thin horizontal progress bar used on the Today card. */
@Composable
fun GoalBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val v by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(600), label = "bar")
    LinearProgressIndicator(progress = { v }, modifier = modifier.fillMaxWidth().height(8.dp), color = color, trackColor = MaterialTheme.colorScheme.surfaceVariant, strokeCap = StrokeCap.Round, drawStopIndicator = {})
}

@Composable
private fun WeekBars(days: List<Pair<LocalDate, Int>>, goal: Int, color: Color) {
    if (days.isEmpty()) return
    val max = maxOf(goal, days.maxOf { it.second }).toFloat().coerceAtLeast(1f)
    val goalLine = MaterialTheme.colorScheme.outline
    val track = MaterialTheme.colorScheme.surfaceVariant
    Column {
        Canvas(Modifier.fillMaxWidth().height(72.dp)) {
            val slot = size.width / days.size
            val barW = slot * 0.55f
            days.forEachIndexed { i, (_, v) ->
                val x = i * slot + (slot - barW) / 2
                drawRoundRect(track, Offset(x, 0f), Size(barW, size.height), CornerRadius(6f))
                val h = size.height * v / max
                if (h > 0) drawRoundRect(color, Offset(x, size.height - h), Size(barW, h), CornerRadius(6f))
            }
            val gy = size.height - size.height * goal / max
            drawLine(goalLine, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 2f)
        }
        Row(Modifier.fillMaxWidth()) {
            days.forEach { (d, _) ->
                Text(d.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodDialog(initial: FoodEntry?, onDismiss: () -> Unit, onSave: (String, Int, Double?, Meal) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var kcal by remember { mutableStateOf(initial?.calories?.toString() ?: "") }
    var protein by remember { mutableStateOf(initial?.proteinG?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "") }
    var meal by remember { mutableStateOf(initial?.let { Meal.from(it.meal) } ?: Meal.forHour(LocalTime.now().hour)) }
    val kcalValue = kcal.toIntOrNull()
    val valid = name.isNotBlank() && kcalValue != null && kcalValue in 0..10000
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add food" else "Edit food") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Food") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(kcal, { kcal = it.filter(Char::isDigit).take(5) }, label = { Text("Calories") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(protein, { protein = it.filter { c -> c.isDigit() || c == '.' }.take(5) }, label = { Text("Protein g") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Meal.entries.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(m.displayName) }) }
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(name, kcalValue!!, protein.toDoubleOrNull(), meal) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun NumberDialog(title: String, label: String, initial: String, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val v = text.toDoubleOrNull()?.takeIf { it > 0 && it < 10000 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it.filter { c -> c.isDigit() || c == '.' }.take(6) }, label = { Text(label) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        },
        confirmButton = { TextButton(enabled = v != null, onClick = { onSave(v!!) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun GoalsDialog(s: UserSettings, onDismiss: () -> Unit, onSave: (Int, Int) -> Unit) {
    val unit = s.unitSystem
    val suggestedKcal = Nutrition.calorieGoal(s.copy(calorieGoal = 0))
    val suggestedWater = Nutrition.waterGoalMl(s.copy(waterGoalMl = 0))
    var kcal by remember { mutableStateOf(if (s.calorieGoal > 0) s.calorieGoal.toString() else "") }
    var water by remember { mutableStateOf(if (s.waterGoalMl > 0) Nutrition.fromMl(s.waterGoalMl, unit).toString() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Daily goals") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Leave a field empty to use the suggested goal, worked out from your body weight, goal and training days in Settings.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(kcal, { kcal = it.filter(Char::isDigit).take(5) }, label = { Text("Calories (suggested $suggestedKcal)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(water, { water = it.filter(Char::isDigit).take(5) },
                    label = { Text("Water, ${Nutrition.waterUnit(unit)} (suggested ${Nutrition.fromMl(suggestedWater, unit)})") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (s.bodyWeight <= 0) Text("Add your body weight in Settings for better suggestions.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(kcal.toIntOrNull()?.takeIf { it in 800..8000 } ?: 0, water.toDoubleOrNull()?.let { Nutrition.toMl(it, unit) }?.takeIf { it in 500..10000 } ?: 0)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
