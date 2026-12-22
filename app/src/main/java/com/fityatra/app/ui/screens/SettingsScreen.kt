package com.fityatra.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.fityatra.app.AppContainer
import com.fityatra.app.ai.AiException
import com.fityatra.app.ai.FitMonk
import com.fityatra.app.ui.components.FitMonkAccountForm
import com.fityatra.app.ai.AiProviders
import com.fityatra.app.ai.AiRequest
import com.fityatra.app.data.entities.UserSettings
import com.fityatra.app.domain.*
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    var message by mutableStateOf<String?>(null)
    var testing by mutableStateOf(false)
        private set

    fun save(s: UserSettings) = viewModelScope.launch { repo.saveSettings(s) }
    fun changeUnit(to: String) = viewModelScope.launch {
        if (repo.changeWeightUnit(to)) message = "All weights converted to $to"
    }
    /** Bumped on sign-in or sign-out so the screen re-reads the encrypted store. */
    var accountVersion by mutableStateOf(0)
        private set
    val account get() = c.account
    fun onSignedIn(email: String) { accountVersion++; message = "Signed in as $email" }
    fun signOut() { c.account.signOut(); accountVersion++; message = "Signed out. The offline coach is used until you sign in again." }

    fun testAi() {
        if (!c.account.isSignedIn) { message = "Sign in first"; return }
        testing = true
        viewModelScope.launch {
            message = try {
                val r = AiProviders.fitMonk.complete(AiRequest(FitMonk.MODEL, "Reply with one short sentence.", "Say hello to a FitYatra user.", 200), c.account.connection())
                "Connected to ${r.model}: ${r.text.take(80)}"
            } catch (e: AiException) { e.message } finally { testing = false }
        }
    }

    fun regeneratePlan() = viewModelScope.launch {
        val s = settings.value
        val profile = TraineeProfile(FitnessGoal.from(s.goal), Experience.from(s.experience), s.trainingDaysPerWeek, s.sessionMinutes, Equipment.from(s.equipment), s.limitations)
        repo.createPlan(ProgramGenerator.generate(profile), profile.goal, activate = true)
        message = "New plan created and activated"
    }

    fun recordingsSizeMb(): Double = ((c.recordingsDir.listFiles()?.sumOf { it.length() } ?: 0L) + c.snapshots.sizeBytes()) / 1_048_576.0

    fun export(uri: android.net.Uri, context: android.content.Context) = viewModelScope.launch {
        message = try {
            val json = c.backup.export()
            withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } }
            "Backup saved"
        } catch (e: Exception) { "Export failed: ${e.message}" }
    }

    fun import(uri: android.net.Uri, context: android.content.Context) = viewModelScope.launch {
        message = try {
            val json = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } } ?: error("Could not read file")
            withContext(Dispatchers.IO) { c.backup.import(json) }
            repo.ensureSeedData()
            "Backup restored"
        } catch (e: Exception) { "Import failed: ${e.message}" }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(nav: NavHostController) {
    val vm = appViewModel { SettingsViewModel(it) }
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Local copies so typing isn't interrupted by database round-trips.
    var nameText by remember { mutableStateOf<String?>(null) }
    var limitsText by remember { mutableStateOf<String?>(null) }
    var confirmImport by remember { mutableStateOf<android.net.Uri?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { vm.export(it, context) } }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> confirmImport = uri }
    LaunchedEffect(vm.message) { vm.message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); vm.message = null } }

    Column {
        AppTopBar("Settings", nav)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard("Profile") {
                OutlinedTextField(nameText ?: s.displayName, { nameText = it; vm.save(s.copy(displayName = it)) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Label("Goal"); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FitnessGoal.entries.forEach { g -> FilterChip(s.goal == g.name, { vm.save(s.copy(goal = g.name)) }, { Text(g.displayName) }) }
                }
                Label("Experience"); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Experience.entries.forEach { e -> FilterChip(s.experience == e.name, { vm.save(s.copy(experience = e.name)) }, { Text(e.displayName) }) }
                }
                Label("Equipment"); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Equipment.entries.forEach { e -> FilterChip(s.equipment == e.name, { vm.save(s.copy(equipment = e.name)) }, { Text(e.displayName) }) }
                }
                Label("Days per week"); Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (2..6).forEach { d -> FilterChip(s.trainingDaysPerWeek == d, { vm.save(s.copy(trainingDaysPerWeek = d)) }, { Text("$d") }) }
                }
                Label("Weight units"); Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WeightUnits.all.forEach { u -> FilterChip(s.unitSystem == u, { vm.changeUnit(u) }, { Text(u) }) }
                }
                Text("Switching converts your logged sets, plan targets and body weight.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(limitsText ?: s.limitations, { limitsText = it; vm.save(s.copy(limitations = it)) }, label = { Text("Injuries or limitations") }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { vm.regeneratePlan() }) { Text("Build a new plan from this profile") }
            }

            SectionCard("Training") {
                Label("Deload every ${s.deloadFrequencyWeeks} weeks")
                Slider(s.deloadFrequencyWeeks.toFloat(), { vm.save(s.copy(deloadFrequencyWeeks = it.toInt())) }, valueRange = 4f..12f, steps = 7)
                Label("Deload weight drop ${s.deloadWeightDropPercent}%")
                Slider(s.deloadWeightDropPercent.toFloat(), { vm.save(s.copy(deloadWeightDropPercent = (it / 5).toInt() * 5)) }, valueRange = 20f..60f, steps = 7)
                Label("Default rest timer ${s.restTimerDefault} s")
                Slider(s.restTimerDefault.toFloat(), { vm.save(s.copy(restTimerDefault = (it / 15).toInt() * 15)) }, valueRange = 30f..300f, steps = 17)
            }

            SectionCard("Account and AI coach") {
                val user = remember(vm.accountVersion) { vm.account.user() }
                if (user != null) {
                    Text("Signed in as ${user.email}", style = MaterialTheme.typography.labelLarge)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Use ${FitMonk.DISPLAY_NAME} AI coach", modifier = Modifier.weight(1f))
                        Switch(s.aiEnabled, { vm.save(s.copy(aiEnabled = it)) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.testAi() }, enabled = !vm.testing) { Text(if (vm.testing) "Testing…" else "Test connection") }
                        OutlinedButton(onClick = { vm.signOut() }) { Text("Log out") }
                    }
                } else {
                    Text("Sign in to turn on the ${FitMonk.DISPLAY_NAME} AI coach. Until then FitYatra uses its built-in offline coach.", style = MaterialTheme.typography.bodySmall)
                    FitMonkAccountForm(vm.account, s.displayName) { vm.onSignedIn(it.email) }
                }
            }

            HealthConnectSettings()

            SectionCard("Form camera") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Save recordings")
                        Text("Videos stay in the app's private storage on this phone. Using ${String.format("%.1f", vm.recordingsSizeMb())} MB.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(s.saveFormRecordings, { vm.save(s.copy(saveFormRecordings = it)) })
                }
            }

            SectionCard("Backup") {
                Text("Save all workouts, plans and coach history as a file. Pick Google Drive, OneDrive or local storage in the file picker. Videos are not included.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { exportLauncher.launch("fityatra-backup-${java.time.LocalDate.now()}.json") }) { Text("Export") }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Import") }
                }
            }
            Text("FitYatra 2.1", style = MaterialTheme.typography.labelSmall)
        }
    }
    confirmImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { confirmImport = null },
            title = { Text("Replace all data?") },
            text = { Text("Importing replaces every plan, workout and setting on this phone with the backup.") },
            confirmButton = { TextButton(onClick = { vm.import(uri, context); confirmImport = null }) { Text("Replace") } },
            dismissButton = { TextButton(onClick = { confirmImport = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Label(t: String) = Text(t, style = MaterialTheme.typography.labelLarge)

