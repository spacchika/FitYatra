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
import com.fityatra.app.ai.AiModelOption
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
    /** Bumped on every key or address change so the screen re-reads the encrypted store. */
    var connectionVersion by mutableStateOf(0)
        private set
    /** Model ids the self-hosted server reported, keyed by provider id. */
    var serverModels by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set
    var loadingModels by mutableStateOf(false)
        private set

    fun hasKey(provider: String) = c.apiKeys.get(provider) != null
    fun setKey(provider: String, key: String?) { c.apiKeys.set(provider, key); connectionVersion++; message = if (key.isNullOrBlank()) "API key removed" else "API key saved" }
    fun baseUrl(provider: String) = c.apiKeys.baseUrl(provider)
    fun setBaseUrl(provider: String, url: String?) {
        val clean = url?.trim()?.takeIf { it.isNotBlank() }?.let { com.fityatra.app.ai.OpenAiCompatibleProvider.normalizeBaseUrl(it) }
        c.apiKeys.setBaseUrl(provider, clean); connectionVersion++
        message = if (clean == null) "Server address removed" else "Server address saved: $clean"
        if (clean != null) loadModels()
    }

    fun loadModels(provider: com.fityatra.app.ai.AiProvider = AiProviders.byId(settings.value.aiProvider)) {
        loadingModels = true
        viewModelScope.launch {
            try {
                val models = provider.listModels(c.apiKeys.connection(provider.id))
                serverModels = serverModels + (provider.id to models)
                // Pick the server's model when the saved one belongs to another provider.
                if (models.isNotEmpty() && settings.value.aiModel !in models) save(settings.value.copy(aiProvider = provider.id, aiModel = models.first()))
                message = if (models.isEmpty()) "Server is reachable but listed no models. Type the model name below." else "Found ${models.size} model(s) on your server"
            } catch (e: AiException) { message = e.message } finally { loadingModels = false }
        }
    }

    fun switchProvider(p: com.fityatra.app.ai.AiProvider) {
        val s = settings.value
        save(s.copy(aiProvider = p.id, aiModel = p.suggestedModels.firstOrNull()?.id ?: serverModels[p.id]?.firstOrNull() ?: s.aiModel))
        if (p.needsBaseUrl && c.apiKeys.baseUrl(p.id) != null && serverModels[p.id] == null) loadModels(p)
    }

    fun testAi() {
        val s = settings.value
        val provider = AiProviders.byId(s.aiProvider)
        val connection = c.apiKeys.connection(provider.id)
        if (!provider.isConfigured(connection)) { message = if (provider.needsBaseUrl) "Add your server address first" else "Add an API key first"; return }
        testing = true
        viewModelScope.launch {
            message = try {
                val r = provider.complete(AiRequest(s.aiModel, "Reply with one short sentence.", "Say hello to a FitYatra user.", 200), connection)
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
            repo.ensureSeedData(forceLibrary = true)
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
    val provider = AiProviders.byId(s.aiProvider)
    var keyText by remember { mutableStateOf("") }
    // Local copies so typing isn't interrupted by database round-trips.
    var nameText by remember { mutableStateOf<String?>(null) }
    var limitsText by remember { mutableStateOf<String?>(null) }
    var customModel by remember(s.aiModel) { mutableStateOf(s.aiModel) }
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

            SectionCard("AI coach") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Use AI coach", modifier = Modifier.weight(1f))
                    Switch(s.aiEnabled, { vm.save(s.copy(aiEnabled = it)) })
                }
                Label("Provider")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiProviders.all.forEach { p -> FilterChip(s.aiProvider == p.id, { if (s.aiProvider != p.id) vm.switchProvider(p) }, { Text(p.displayName) }) }
                }
                if (provider.needsBaseUrl) {
                    val savedUrl = remember(provider.id, vm.connectionVersion) { vm.baseUrl(provider.id) }
                    var urlText by remember(provider.id, vm.connectionVersion) { mutableStateOf(savedUrl.orEmpty()) }
                    Text(provider.apiKeyHelp, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(urlText, { urlText = it }, label = { Text("Server address") }, placeholder = { Text("http://192.168.1.50:8000/v1") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
                    if (urlText.trim().startsWith("http://", ignoreCase = true) && !isPrivateAddress(urlText)) {
                        Text("This address is not encrypted (http) and looks public. Your training data would be sent in plain text; use https for servers reached over the internet.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.setBaseUrl(provider.id, urlText) }, enabled = urlText.isNotBlank() && urlText.trim() != savedUrl) { Text("Save address") }
                        OutlinedButton(onClick = { vm.loadModels() }, enabled = savedUrl != null && !vm.loadingModels) { Text(if (vm.loadingModels) "Loading…" else "Load models") }
                    }
                }
                Label("Model")
                val options = provider.suggestedModels + vm.serverModels[provider.id].orEmpty().map { AiModelOption(it, it) }
                options.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(s.aiModel == m.id, { vm.save(s.copy(aiModel = m.id)) })
                        Text(m.label)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(customModel, { customModel = it }, label = { Text(if (options.isEmpty()) "Model name" else "Or any model id") }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(onClick = { if (customModel.isNotBlank()) vm.save(s.copy(aiModel = customModel.trim())) }) { Text("Use") }
                }
                if (!provider.needsBaseUrl) Text(provider.apiKeyHelp, style = MaterialTheme.typography.bodySmall)
                val keyLabel = if (provider.requiresApiKey) "API key" else "API key (optional)"
                Text("$keyLabel: " + if (remember(provider.id, vm.connectionVersion) { vm.hasKey(provider.id) }) "saved" else "not set", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(keyText, { keyText = it }, label = { Text("Paste API key") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.setKey(provider.id, keyText); keyText = "" }, enabled = keyText.isNotBlank()) { Text("Save key") }
                    OutlinedButton(onClick = { vm.setKey(provider.id, null) }) { Text("Remove") }
                    OutlinedButton(onClick = { vm.testAi() }, enabled = !vm.testing) { Text(if (vm.testing) "Testing…" else "Test") }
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

/** True for localhost, private LAN ranges, link-local, Tailscale/CGNAT and .local/.lan/.internal names, where plain http stays on a private network. */
internal fun isPrivateAddress(url: String): Boolean {
    val host = url.trim().substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
    if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".internal") || host.endsWith(".home.arpa") || host.endsWith(".ts.net")) return true
    val p = host.split('.').mapNotNull { it.toIntOrNull() }
    if (p.size != 4) return false
    return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) ||
        (p[0] == 169 && p[1] == 254) || (p[0] == 100 && p[1] in 64..127)
}
