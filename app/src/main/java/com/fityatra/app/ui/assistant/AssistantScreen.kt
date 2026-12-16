package com.fityatra.app.ui.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.fityatra.app.AppContainer
import com.fityatra.app.ai.InsightType
import com.fityatra.app.assistant.*
import com.fityatra.app.data.entities.RecoveryLog
import com.fityatra.app.data.toLocalDate
import com.fityatra.app.domain.Schedule
import com.fityatra.app.ui.components.scoreColor
import com.fityatra.app.ui.screens.planDayName
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.IsoFields
import java.util.Date

/** Palette for the assistant: a deep night-sky backdrop with a teal-to-violet orb. */
object YatriColors {
    val Night = Color(0xFF070B18)
    val Deep = Color(0xFF111A33)
    val Teal = Color(0xFF2EE6C5)
    val Cyan = Color(0xFF7FE9FF)
    val Violet = Color(0xFF7C5CFF)
    val Text = Color(0xFFEAF2FF)
    val Muted = Color(0xFF9BA8C7)
    val Bubble = Color(0x1FFFFFFF)
}

enum class OrbMode { IDLE, SPEAKING, LISTENING, THINKING }

data class ChatLine(val fromUser: Boolean, val text: String, val card: AssistantCard? = null)

/** Runs one conversation: feeds the brain, speaks its turns and performs its actions. */
class AssistantController(
    context: Context,
    private val c: AppContainer,
    private val prefs: AssistantPrefs,
    private val micAllowed: () -> Boolean,
    private val onStartWorkout: (Long) -> Unit,
    private val onClose: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val voice = VoiceIO(context)
    private var brain: AssistantBrain? = null

    val lines = mutableStateListOf<ChatLine>()
    var chips by mutableStateOf<List<String>>(emptyList()); private set
    var mode by mutableStateOf(OrbMode.THINKING); private set
    var partial by mutableStateOf(""); private set
    var level by mutableFloatStateOf(0f); private set
    var voiceOn by mutableStateOf(prefs.voiceOn); private set
    var handsFree by mutableStateOf(prefs.handsFree); private set
    var greetMode by mutableStateOf(prefs.greetMode); private set
    /** Bumped when the user interrupts, so a half-played reply stops. */
    private var generation = 0

    init {
        voice.onState = { s ->
            mode = when (s) {
                VoiceIO.State.SPEAKING -> OrbMode.SPEAKING
                VoiceIO.State.LISTENING -> OrbMode.LISTENING
                VoiceIO.State.IDLE -> if (mode == OrbMode.THINKING) OrbMode.THINKING else OrbMode.IDLE
            }
            if (s != VoiceIO.State.LISTENING) partial = ""
        }
        voice.onPartial = { partial = it }
        voice.onLevel = { level = it }
        scope.launch {
            val facts = withContext(Dispatchers.IO) { loadFacts() }
            brain = AssistantBrain(facts).also { play(it.start()) }
        }
    }

    private suspend fun loadFacts(): AssistantFacts {
        val repo = c.repository
        val settings = repo.getSettings()
        val data = repo.coachData()
        val today = LocalDate.now()
        val workout = repo.getActivePlan()?.let { plan ->
            val inProgress = repo.inProgressSession()
            val day = inProgress?.planDay ?: repo.nextPlanDay(plan)
            TodayWorkout(
                planName = plan.name,
                day = day,
                dayName = planDayName(plan, day),
                scheduledToday = Schedule.plannedDay(today, plan.daysPerWeek) != null,
                inProgress = inProgress != null,
                deload = repo.isDeloadNow(plan, settings),
                minutes = settings.sessionMinutes,
                exercises = data.planExercises
                    .filter { it.first.dayOfWeek == day && it.first.exerciseType == "main" }
                    .sortedBy { it.first.orderInDay }
                    .map { (pe, name) -> PlannedExercise(name, pe.sets, pe.reps) }
            )
        }
        val week = today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        val existing = data.recovery.firstOrNull()?.takeIf { it.date.toLocalDate() == today }?.let {
            CheckInValues(it.sleepHours, it.sleepQuality, it.energy, it.soreness, it.stress,
                it.soreAreas.split(',').map(String::trim).filter(String::isNotEmpty), it.notes)
        }
        return AssistantFacts(
            name = settings.displayName,
            hour = LocalTime.now().hour,
            workout = workout,
            workoutsLast3Days = data.workoutsLast3Days,
            workoutsThisWeek = data.sessions.count { it.isCompleted && it.date.toLocalDate().let { d -> d.year == today.year && d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) == week } },
            daysPerWeek = workout?.let { repo.getActivePlan()?.daysPerWeek } ?: settings.trainingDaysPerWeek,
            existingCheckIn = existing,
            aiAvailable = settings.aiEnabled && c.coach.hasAi(settings.aiProvider)
        )
    }

    /** Shows and speaks turns one after another, then runs the last turn's follow-up. */
    private fun play(turns: List<Turn>, gen: Int = generation) {
        if (turns.isEmpty() || gen != generation) return
        val turn = turns.first()
        lines += ChatLine(false, turn.say, turn.card)
        if (turns.size == 1) chips = turn.chips
        turn.action?.let { perform(it) }
        val next = {
            if (gen == generation) { if (turns.size > 1) play(turns.drop(1), gen) else afterTurn(turn) }
        }
        mode = OrbMode.IDLE
        if (voiceOn) voice.speak(turn.say) { next() } else scope.launch { delay(350); next() }
    }

    private fun afterTurn(turn: Turn) {
        when (val a = turn.action) {
            AssistantAction.Close -> scope.launch { delay(300); onClose() }
            AssistantAction.StartWorkout -> startWorkout()
            is AssistantAction.AskCoach -> ask(a.question)
            else -> if (turn.listen && handsFree && voiceOn && micAllowed()) listen()
        }
    }

    private fun perform(a: AssistantAction) {
        if (a is AssistantAction.SaveCheckIn) scope.launch(Dispatchers.IO) {
            val v = a.values
            c.repository.saveRecovery(
                RecoveryLog(date = Date(), sleepHours = v.sleepHours, sleepQuality = v.sleepQuality, soreness = v.soreness,
                    energy = v.energy, stress = v.stress, soreAreas = v.soreAreas.joinToString(","), notes = v.notes)
            )
        }
    }

    private fun startWorkout() = scope.launch {
        val id = withContext(Dispatchers.IO) {
            val repo = c.repository
            val plan = repo.getActivePlan() ?: return@withContext null
            repo.startWorkout(plan, repo.inProgressSession()?.planDay ?: repo.nextPlanDay(plan))
        }
        if (id != null) onStartWorkout(id) else onClose()
    }

    private fun ask(question: String) = scope.launch {
        mode = OrbMode.THINKING
        chips = emptyList()
        val insight = runCatching { withContext(Dispatchers.IO) { c.coach.run(InsightType.QUESTION, question) } }.getOrNull()
        mode = OrbMode.IDLE
        val content = insight?.content ?: "I couldn't reach the coach just now. Try again in a moment."
        lines += ChatLine(false, content)
        chips = listOf("Start workout", "Not now").takeIf { brain != null } ?: emptyList()
        val spoken = AssistantBrain.speakable(content)
        if (voiceOn) voice.speak(spoken) { if (handsFree && micAllowed()) listen() }
    }

    /** User input from a chip, the keyboard or speech. */
    fun send(text: String) {
        val b = brain ?: return
        val t = text.trim()
        if (t.isEmpty()) return
        generation++
        voice.stopSpeaking(); voice.stopListening()
        lines += ChatLine(true, t)
        chips = emptyList()
        play(b.reply(t))
    }

    /** Orb tap: talk (or stop talking). */
    fun orbTapped(requestMic: () -> Unit) {
        when (mode) {
            OrbMode.SPEAKING -> { voice.stopSpeaking(); mode = OrbMode.IDLE }
            OrbMode.LISTENING -> { voice.stopListening(); mode = OrbMode.IDLE }
            OrbMode.THINKING -> {}
            OrbMode.IDLE -> if (micAllowed()) listen() else requestMic()
        }
    }

    fun listen() {
        if (!voice.canListen) return
        voice.listen { heard ->
            if (!heard.isNullOrBlank()) send(heard)
        }
    }

    fun toggleVoice(on: Boolean) { voiceOn = on; prefs.voiceOn = on; if (!on) voice.stopSpeaking() }
    fun toggleHandsFree(on: Boolean) { handsFree = on; prefs.handsFree = on }
    fun chooseGreet(m: AssistantPrefs.GreetMode) { greetMode = m; prefs.greetMode = m }

    fun dispose() {
        scope.cancel()
        voice.release()
    }
}

/**
 * Full-screen voice coach. Opens on app start (see [AssistantPrefs]) and from the orb on Today.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(container: AppContainer, onStartWorkout: (Long) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { AssistantPrefs(context) }
    var micGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val controller = remember {
        AssistantController(context, container, prefs, { micGranted }, onStartWorkout, onClose)
    }
    DisposableEffect(Unit) { onDispose { controller.dispose() } }
    val micRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        micGranted = ok
        if (ok) controller.listen()
    }
    // Ask for the microphone once, up front, so hands-free answers work from the first question.
    LaunchedEffect(Unit) {
        if (!micGranted && prefs.handsFree) micRequest.launch(Manifest.permission.RECORD_AUDIO)
    }
    BackHandler { onClose() }

    var typed by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(controller.lines.size) { if (controller.lines.isNotEmpty()) listState.animateScrollToItem(controller.lines.size - 1) }

    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(YatriColors.Night, YatriColors.Deep, Color(0xFF1A1440))))
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .systemBarsPadding()
            .imePadding()
    ) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Yatri", color = YatriColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                    Text(
                        when (controller.mode) {
                            OrbMode.SPEAKING -> "Speaking"
                            OrbMode.LISTENING -> "Listening…"
                            OrbMode.THINKING -> "Thinking…"
                            OrbMode.IDLE -> if (micGranted) "Tap the orb to talk" else "Type or tap a reply"
                        },
                        color = YatriColors.Muted, style = MaterialTheme.typography.labelMedium
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Voice settings", tint = YatriColors.Muted) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Speak replies") },
                            trailingIcon = { Switch(controller.voiceOn, onCheckedChange = null) },
                            onClick = { controller.toggleVoice(!controller.voiceOn) }
                        )
                        DropdownMenuItem(
                            text = { Text("Listen after questions") },
                            trailingIcon = { Switch(controller.handsFree, onCheckedChange = null) },
                            onClick = { controller.toggleHandsFree(!controller.handsFree) }
                        )
                        HorizontalDivider()
                        Text("Greet me when I open the app", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        AssistantPrefs.GreetMode.entries.forEach { m ->
                            DropdownMenuItem(
                                text = { Text(m.label) },
                                leadingIcon = { RadioButton(controller.greetMode == m, onClick = null) },
                                onClick = { controller.chooseGreet(m) }
                            )
                        }
                    }
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close", tint = YatriColors.Text) }
            }

            // Orb
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                Orb(
                    mode = controller.mode, level = controller.level, size = 150.dp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { controller.orbTapped { micRequest.launch(Manifest.permission.RECORD_AUDIO) } }
                        .semantics { contentDescription = "Talk to Yatri" }
                )
            }
            if (controller.partial.isNotBlank()) {
                Text(
                    "“${controller.partial}”", color = YatriColors.Cyan, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp), maxLines = 2
                )
            }

            // Conversation
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(controller.lines) { _, line -> ChatRow(line) }
            }

            // Quick replies
            AnimatedVisibility(controller.chips.isNotEmpty(), enter = fadeIn() + slideInVertically { it / 2 }) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(controller.chips) { chip ->
                        Text(
                            chip,
                            color = YatriColors.Text,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .border(1.dp, YatriColors.Teal.copy(alpha = 0.6f), RoundedCornerShape(50))
                                .background(YatriColors.Teal.copy(alpha = 0.10f))
                                .clickable { controller.send(chip) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // Keyboard input
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    placeholder = { Text("Message Yatri", color = YatriColors.Muted) },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { controller.send(typed); typed = "" }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = YatriColors.Text, unfocusedTextColor = YatriColors.Text,
                        focusedBorderColor = YatriColors.Teal, unfocusedBorderColor = YatriColors.Bubble,
                        cursorColor = YatriColors.Teal
                    ),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { controller.send(typed); typed = "" }, enabled = typed.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = if (typed.isNotBlank()) YatriColors.Teal else YatriColors.Muted)
                }
            }
        }
    }
}

@Composable
private fun ChatRow(line: ChatLine) {
    if (line.fromUser) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(
                line.text, color = YatriColors.Night,
                modifier = Modifier.clip(RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp))
                    .background(Brush.horizontalGradient(listOf(YatriColors.Teal, YatriColors.Cyan)))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .widthIn(max = 280.dp)
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(line.text, color = YatriColors.Text, style = MaterialTheme.typography.bodyLarge)
            when (val card = line.card) {
                is AssistantCard.ReadinessCard -> ReadinessChip(card)
                is AssistantCard.WorkoutCard -> WorkoutChip(card)
                null -> {}
            }
        }
    }
}

@Composable
private fun ReadinessChip(card: AssistantCard.ReadinessCard) {
    val sweep by animateFloatAsState(card.score / 100f, tween(900, easing = FastOutSlowInEasing), label = "ring")
    val color = scoreColor(card.score)
    Row(
        Modifier.clip(RoundedCornerShape(20.dp)).background(YatriColors.Bubble).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 7.dp.toPx()
                drawArc(Color.White.copy(alpha = 0.12f), 0f, 360f, false, style = Stroke(stroke))
                drawArc(color, -90f, 360f * sweep, false, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Text("${card.score}", color = YatriColors.Text, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        Column {
            Text("Readiness", color = YatriColors.Muted, style = MaterialTheme.typography.labelMedium)
            Text(card.label, color = YatriColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        }
    }
}

@Composable
private fun WorkoutChip(card: AssistantCard.WorkoutCard) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(YatriColors.Bubble).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(card.title, color = YatriColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Text(card.subtitle, color = YatriColors.Teal, style = MaterialTheme.typography.labelMedium)
        card.exercises.forEach { e ->
            Row(Modifier.fillMaxWidth()) {
                Text(e.name, color = YatriColors.Text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text("${e.sets} × ${e.reps}", color = YatriColors.Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * The assistant's face: a glowing orb that breathes when idle, pulses while speaking,
 * ripples with your voice while listening and spins a ring while thinking.
 */
@Composable
fun Orb(mode: OrbMode, level: Float = 0f, size: Dp = 150.dp, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "orb")
    val breathe by t.animateFloat(0.96f, 1.04f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")
    val talk by t.animateFloat(0.92f, 1.10f, infiniteRepeatable(tween(260, easing = LinearEasing), RepeatMode.Reverse), label = "talk")
    val ripple by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "ripple")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "spin")
    val smoothLevel by animateFloatAsState(level, tween(120), label = "level")
    val scale = when (mode) {
        OrbMode.SPEAKING -> talk
        OrbMode.LISTENING -> 1f + smoothLevel * 0.12f
        else -> breathe
    }
    Box(modifier.size(size * 1.35f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2, this.size.height / 2)
            val r = size.toPx() / 2
            // Soft halo
            drawCircle(Brush.radialGradient(listOf(YatriColors.Teal.copy(alpha = 0.35f), Color.Transparent), center, r * 1.35f * scale), r * 1.35f * scale, center)
            if (mode == OrbMode.LISTENING) {
                listOf(ripple, (ripple + 0.5f) % 1f).forEach { p ->
                    drawCircle(YatriColors.Cyan.copy(alpha = (1f - p) * 0.5f), r * (0.9f + p * 0.45f), center, style = Stroke(2.dp.toPx()))
                }
            }
            if (mode == OrbMode.THINKING) {
                drawArc(
                    Brush.sweepGradient(listOf(Color.Transparent, YatriColors.Cyan, YatriColors.Violet, Color.Transparent), center),
                    spin, 220f, false, Offset(center.x - r * 1.08f, center.y - r * 1.08f),
                    androidx.compose.ui.geometry.Size(r * 2.16f, r * 2.16f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
        Canvas(Modifier.size(size).scale(scale)) {
            val r = this.size.minDimension / 2
            drawCircle(Brush.radialGradient(listOf(YatriColors.Violet, Color(0xFF2A1E7A)), center, r), r)
            drawCircle(Brush.radialGradient(listOf(YatriColors.Cyan.copy(alpha = 0.95f), YatriColors.Teal.copy(alpha = 0.6f), Color.Transparent), Offset(center.x - r * 0.2f, center.y - r * 0.25f), r * 0.95f), r)
            drawCircle(Color.White.copy(alpha = 0.55f), r * 0.14f, Offset(center.x - r * 0.32f, center.y - r * 0.36f))
        }
    }
}

/** Small orb button that opens the assistant. */
@Composable
fun OrbButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(64.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = "Talk to Yatri" },
        contentAlignment = Alignment.Center
    ) { Orb(OrbMode.IDLE, size = 46.dp) }
}
