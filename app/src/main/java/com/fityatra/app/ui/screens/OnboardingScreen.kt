package com.fityatra.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fityatra.app.AppContainer
import com.fityatra.app.ai.AiProviders
import com.fityatra.app.data.entities.BodyMetric
import com.fityatra.app.domain.*
import com.fityatra.app.ui.appViewModel
import kotlinx.coroutines.launch
import java.util.Date

data class OnboardingState(
    val name: String = "",
    val goal: FitnessGoal = FitnessGoal.BUILD_MUSCLE,
    val experience: Experience = Experience.BEGINNER,
    val days: Int = 3,
    val minutes: Int = 60,
    val equipment: Equipment = Equipment.FULL_GYM,
    val limitations: String = "",
    val unit: String = "kg",
    val bodyWeight: String = "",
    val age: String = "",
    val apiKey: String = "",
    val model: String = AiProviders.all.first().suggestedModels.first().id
) {
    fun profile() = TraineeProfile(goal, experience, days, minutes, equipment, limitations)
}

class OnboardingViewModel(private val c: AppContainer) : ViewModel() {
    var state by mutableStateOf(OnboardingState())
    var saving by mutableStateOf(false)

    fun finish(onDone: () -> Unit) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            val s = state
            val repo = c.repository
            val weight = s.bodyWeight.toDoubleOrNull() ?: 0.0
            repo.saveSettings(
                repo.getSettings().copy(
                    onboardingComplete = true, displayName = s.name.trim(), goal = s.goal.name, experience = s.experience.name,
                    trainingDaysPerWeek = s.days, sessionMinutes = s.minutes, equipment = s.equipment.name,
                    limitations = s.limitations.trim(), unitSystem = s.unit, bodyWeight = weight,
                    age = s.age.toIntOrNull() ?: 0, aiModel = s.model, aiProvider = AiProviders.all.first().id
                )
            )
            if (weight > 0) repo.saveBodyMetric(BodyMetric(date = Date(), bodyWeight = weight))
            if (s.apiKey.isNotBlank()) c.apiKeys.set(AiProviders.all.first().id, s.apiKey)
            repo.createPlan(ProgramGenerator.generate(s.profile()), s.goal, activate = true)
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val vm = appViewModel { OnboardingViewModel(it) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    val s = vm.state
    val steps = 7
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        LinearProgressIndicator(progress = { (step + 1f) / steps }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                0 -> {
                    Text("Welcome to FitYatra", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Your personal trainer: a plan built for you, smart weight targets, form checks with your camera and an AI coach that reviews your training and recovery.")
                    OutlinedTextField(s.name, { vm.state = s.copy(name = it) }, label = { Text("What should we call you?") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                1 -> {
                    Title("What's your main goal?")
                    FitnessGoal.entries.forEach { g -> ChoiceCard(g.displayName, g.blurb, s.goal == g) { vm.state = s.copy(goal = g) } }
                }
                2 -> {
                    Title("How experienced are you?")
                    Experience.entries.forEach { e -> ChoiceCard(e.displayName, e.blurb, s.experience == e) { vm.state = s.copy(experience = e) } }
                }
                3 -> {
                    Title("How often can you train?")
                    Text("Days per week")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (2..6).forEach { d -> FilterChip(selected = s.days == d, onClick = { vm.state = s.copy(days = d) }, label = { Text("$d") }) }
                    }
                    Text("Minutes per session")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(30, 45, 60, 75, 90).forEach { m -> FilterChip(selected = s.minutes == m, onClick = { vm.state = s.copy(minutes = m) }, label = { Text("$m") }) }
                    }
                }
                4 -> {
                    Title("Where do you train?")
                    Equipment.entries.forEach { e -> ChoiceCard(e.displayName, null, s.equipment == e) { vm.state = s.copy(equipment = e) } }
                    OutlinedTextField(
                        s.limitations, { vm.state = s.copy(limitations = it) },
                        label = { Text("Injuries or limitations (optional)") },
                        placeholder = { Text("e.g. left knee pain on deep squats") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                5 -> {
                    Title("About you")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("kg", "lb").forEach { u -> FilterChip(selected = s.unit == u, onClick = { vm.state = s.copy(unit = u) }, label = { Text(u) }) }
                    }
                    OutlinedTextField(s.bodyWeight, { vm.state = s.copy(bodyWeight = it) }, label = { Text("Body weight (${s.unit}, optional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(s.age, { vm.state = s.copy(age = it) }, label = { Text("Age (optional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                else -> {
                    Title("AI coach (optional)")
                    val provider = AiProviders.all.first()
                    Text("Paste an Anthropic API key to turn on AI analysis of your workouts, recovery and form. Without one, FitYatra uses its built-in offline coach. You can add or change this later in Settings, including pointing the coach at your own model server.")
                    Text(provider.apiKeyHelp, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(s.apiKey, { vm.state = s.copy(apiKey = it) }, label = { Text("API key") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    Text("Model")
                    provider.suggestedModels.forEach { m -> ChoiceCard(m.label, m.id, s.model == m.id) { vm.state = s.copy(model = m.id) } }
                    HorizontalDivider()
                    val program = remember(s.goal, s.experience, s.days, s.minutes, s.equipment) { ProgramGenerator.generate(s.profile()) }
                    Text("Your starting plan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(program.name, fontWeight = FontWeight.Medium)
                    program.dayNames.forEachIndexed { i, dayName ->
                        Text("Day ${i + 1} · $dayName: " + program.exercises.filter { it.day == i + 1 && it.type == "main" }.joinToString { it.name },
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (step > 0) OutlinedButton(onClick = { step-- }) { Text("Back") } else Spacer(Modifier.width(1.dp))
            if (step < steps - 1) Button(onClick = { step++ }) { Text("Next") }
            else Button(onClick = { vm.finish(onDone) }, enabled = !vm.saving) { Text(if (vm.saving) "Creating…" else "Create my plan") }
        }
    }
}

@Composable
private fun Title(t: String) = Text(t, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

@Composable
fun ChoiceCard(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = if (selected) CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.outlinedCardColors()
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = onClick)
            Column {
                Text(title, fontWeight = FontWeight.Medium)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
