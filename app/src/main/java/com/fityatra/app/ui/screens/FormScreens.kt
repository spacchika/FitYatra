package com.fityatra.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.fityatra.app.AppContainer
import com.fityatra.app.ai.InsightType
import com.fityatra.app.data.entities.FormAnalysis
import com.fityatra.app.data.entities.UserSettings
import com.fityatra.app.data.toLocalDate
import com.fityatra.app.pose.*
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.Routes
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.concurrent.Executors

private val dayFmt = DateTimeFormatter.ofPattern("d MMM")

fun movementName(m: String) = FormExercise.from(m)?.displayName ?: m

// ------------------------------ Hub ------------------------------

class FormHubViewModel(c: AppContainer) : ViewModel() {
    val analyses = c.repository.formAnalyses.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
}

@Composable
fun FormHubScreen(nav: NavHostController) {
    val vm = appViewModel { FormHubViewModel(it) }
    val analyses by vm.analyses.collectAsStateWithLifecycle()
    val movements = analyses.map { it.movement }.distinct()
    var trendMovement by remember { mutableStateOf<String?>(null) }
    Column {
        AppTopBar("Form & posture")
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard("Check your form") {
                    Text("Prop your phone up, film a set, and get rep counts, a form score and fixes. Pose tracking runs on the phone.", style = MaterialTheme.typography.bodySmall)
                    FormExercise.entries.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { m ->
                                (if (m == FormExercise.POSTURE) Modifier.weight(1f) else Modifier.weight(1f)).let { mod ->
                                    if (m == FormExercise.POSTURE) Button(onClick = { nav.navigate(Routes.formCamera(m.name)) }, modifier = mod) { Text(m.displayName) }
                                    else OutlinedButton(onClick = { nav.navigate(Routes.formCamera(m.name)) }, modifier = mod) { Text(m.displayName) }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            val posture = analyses.filter { it.movement == FormExercise.POSTURE.name }.sortedBy { it.recordedAt }
            item {
                SectionCard("Posture trend") {
                    if (posture.isEmpty()) Text("Do a posture check every week or two to track your alignment over time.")
                    else {
                        LineChart(posture.map { ChartPoint(dayFmt.format(it.recordedAt.toLocalDate()), it.postureScore.toFloat()) }, fixedRange = 0f..100f)
                        postureMetricTrend(posture)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            if (movements.any { it != FormExercise.POSTURE.name }) item {
                val exMoves = movements.filter { it != FormExercise.POSTURE.name }
                val current = trendMovement?.takeIf { it in exMoves } ?: exMoves.first()
                val list = analyses.filter { it.movement == current }.sortedBy { it.recordedAt }
                SectionCard("Form score trend") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(exMoves) { m -> FilterChip(m == current, { trendMovement = m }, { Text(movementName(m)) }) }
                    }
                    LineChart(list.map { ChartPoint(dayFmt.format(it.recordedAt.toLocalDate()), it.formScore.toFloat()) }, fixedRange = 0f..100f)
                    Text("Posture during the lift: " + list.takeLast(3).joinToString(" → ") { "${it.postureScore}" }, style = MaterialTheme.typography.bodySmall)
                }
            }
            item { Text("History", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            if (analyses.isEmpty()) item { EmptyState("No form checks yet.") }
            items(analyses, key = { it.id }) { a ->
                OutlinedCard(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.formResult(a.id)) }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ScoreBadge(if (a.movement == FormExercise.POSTURE.name) a.postureScore else a.formScore, size = 44)
                        Column(Modifier.weight(1f)) {
                            Text(movementName(a.movement), fontWeight = FontWeight.Medium)
                            Text("${dayFmt.format(a.recordedAt.toLocalDate())} · ${a.repCount} ${if (FormExercise.from(a.movement)?.isHold == true) "s" else "reps"}" +
                                    (if (a.videoPath != null) " · 🎥" else "") + (if (a.aiFeedback.isNotBlank()) " · AI reviewed" else ""),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

private fun postureMetricTrend(list: List<FormAnalysis>): String? {
    if (list.size < 2) return null
    fun m(a: FormAnalysis, k: String) = runCatching { JSONObject(a.metricsJson).optDouble(k, Double.NaN) }.getOrDefault(Double.NaN)
    val first = list.first(); val last = list.last()
    val parts = listOf("avg_shoulderTilt" to "shoulder tilt", "avg_hipTilt" to "hip tilt", "avg_headForward" to "forward head").mapNotNull { (k, label) ->
        val a = m(first, k); val b = m(last, k)
        if (a.isNaN() || b.isNaN()) null else "$label ${String.format("%.1f", a)} → ${String.format("%.1f", b)}"
    }
    return if (parts.isEmpty()) null else "Since first check: " + parts.joinToString(", ")
}

// ------------------------------ Camera ------------------------------

class FormCameraViewModel(private val c: AppContainer) : ViewModel() {
    val settings = c.repository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    val recordingsDir: File get() = c.recordingsDir
    suspend fun save(summary: FormSummary, exerciseId: Long?, video: File?): Long =
        c.repository.saveFormAnalysis(
            FormAnalysis(
                movement = summary.exercise.name, exerciseId = exerciseId, recordedAt = Date(), repCount = summary.reps,
                formScore = summary.formScore, postureScore = summary.postureScore,
                metricsJson = JSONObject(summary.metrics as Map<*, *>).toString(), issues = summary.issuesEncoded(),
                videoPath = video?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
            )
        )
}

private enum class CamState { READY, COUNTDOWN, RUNNING, SAVING }

@Composable
fun FormCameraScreen(nav: NavHostController, movementName: String, exerciseId: Long?) {
    val movement = FormExercise.from(movementName) ?: FormExercise.SQUAT
    val vm = appViewModel { FormCameraViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(movement.displayName, nav)
        if (!granted) {
            EmptyState("FitYatra needs the camera to track your form. Video is analysed on this phone.")
            Button(onClick = { permission.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(16.dp)) { Text("Allow camera") }
            return@Column
        }
        CameraSession(nav, vm, movement, exerciseId, settings.saveFormRecordings)
    }
}

@Composable
private fun CameraSession(nav: NavHostController, vm: FormCameraViewModel, movement: FormExercise, exerciseId: Long?, saveVideo: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var front by remember { mutableStateOf(movement == FormExercise.POSTURE) }
    var state by remember { mutableStateOf(CamState.READY) }
    var countdown by remember { mutableIntStateOf(0) }
    var pose by remember { mutableStateOf<PoseFrame?>(null) }
    var frameSize by remember { mutableStateOf(FrameSize(480, 640)) }
    var feedback by remember { mutableStateOf<LiveFeedback?>(null) }
    var analyzer by remember { mutableStateOf<FormAnalyzer?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var videoFile by remember { mutableStateOf<File?>(null) }
    var videoAvailable by remember { mutableStateOf(true) }
    val videoCapture = remember { VideoCapture.withOutput(Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.SD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build()) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val poseAnalyzer = remember {
        PoseFrameAnalyzer { frame, size ->
            pose = frame; frameSize = size
            analyzer?.let { feedback = it.onFrame(frame) }
        }
    }
    DisposableEffect(Unit) { onDispose { poseAnalyzer.close(); executor.shutdown(); recording?.stop() } }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }

    LaunchedEffect(front, saveVideo) {
        val provider = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ProcessCameraProvider.getInstance(context).get() }
        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build().also { it.setAnalyzer(executor, poseAnalyzer) }
        val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        provider.unbindAll()
        videoAvailable = if (saveVideo) {
            try { provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis, videoCapture); true }
            catch (e: Exception) { provider.unbindAll(); provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis); false }
        } else { provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis); false }
    }

    fun start() {
        state = CamState.COUNTDOWN
        scope.launch {
            for (i in 3 downTo 1) { countdown = i; delay(1000) }
            analyzer = FormAnalyzer(movement)
            feedback = null
            if (saveVideo && videoAvailable) {
                val f = File(vm.recordingsDir, "${movement.name.lowercase()}_${System.currentTimeMillis()}.mp4")
                videoFile = f
                recording = videoCapture.output.prepareRecording(context, FileOutputOptions.Builder(f).build())
                    .start(ContextCompat.getMainExecutor(context)) { }
            }
            state = CamState.RUNNING
            if (movement == FormExercise.POSTURE) { delay(10_000); if (state == CamState.RUNNING) stopAndSave(nav, vm, exerciseId, { state = it }, { analyzer }, { recording?.stop(); recording = null }, { videoFile }, scope) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val p = pose ?: return@Canvas
            val scale = maxOf(size.width / frameSize.width, size.height / frameSize.height)
            val dx = (size.width - frameSize.width * scale) / 2
            val dy = (size.height - frameSize.height * scale) / 2
            fun map(pt: P): Offset {
                val x = pt.x * scale + dx
                return Offset(if (front) size.width - x else x, pt.y * scale + dy)
            }
            skeletonBones.forEach { (a, b) ->
                val pa = p.visible(a); val pb = p.visible(b)
                if (pa != null && pb != null) drawLine(Color(0xFF00E676), map(pa), map(pb), strokeWidth = 8f)
            }
            p.points.values.filter { it.visibility > 0.5f }.forEach { drawCircle(Color.White, 9f, map(it)) }
        }
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0x99000000)).padding(12.dp)) {
            when (state) {
                CamState.READY -> {
                    Text(movement.cameraTip, color = Color.White)
                    if (saveVideo && !videoAvailable) Text("This phone can't record and analyse at the same time; the set will be analysed without saving video.", color = Color.Yellow, style = MaterialTheme.typography.bodySmall)
                }
                CamState.COUNTDOWN -> Text("Get ready… $countdown", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                CamState.RUNNING -> {
                    val fb = feedback
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (movement.isHold) "${fb?.holdSeconds ?: 0} s" else "${fb?.reps ?: 0} reps", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (recording != null) Text("● REC", color = Color.Red, fontWeight = FontWeight.Bold)
                    }
                    fb?.cue?.let { Text(it, color = if (it == "Good rep") Color(0xFF69F0AE) else Color(0xFFFFD740), style = MaterialTheme.typography.titleMedium) }
                }
                CamState.SAVING -> Text("Analysing…", color = Color.White)
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            when (state) {
                CamState.READY -> {
                    OutlinedButton(onClick = { front = !front }, colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0x99000000), contentColor = Color.White)) { Text("Flip") }
                    Button(onClick = { start() }, modifier = Modifier.weight(1f)) { Text(if (movement == FormExercise.POSTURE) "Start 10 s check" else "Start set") }
                }
                CamState.RUNNING -> Button(
                    onClick = { stopAndSave(nav, vm, exerciseId, { state = it }, { analyzer }, { recording?.stop(); recording = null }, { videoFile }, scope) },
                    modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Finish set") }
                else -> {}
            }
        }
    }
}

private fun stopAndSave(
    nav: NavHostController, vm: FormCameraViewModel, exerciseId: Long?,
    setState: (CamState) -> Unit, analyzer: () -> FormAnalyzer?, stopRecording: () -> Unit, video: () -> File?,
    scope: kotlinx.coroutines.CoroutineScope
) {
    setState(CamState.SAVING)
    stopRecording()
    scope.launch {
        delay(600) // let the recorder finalise the file
        val summary = analyzer()?.finish() ?: return@launch
        val id = vm.save(summary, exerciseId, video())
        nav.navigate(Routes.formResult(id)) { popUpTo("form/camera/{movement}?exerciseId={exerciseId}") { inclusive = true } }
    }
}

// ------------------------------ Result ------------------------------

class FormResultViewModel(private val c: AppContainer, id: Long) : ViewModel() {
    val analysis = c.repository.observeFormAnalysis(id).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val all = c.repository.formAnalyses.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var reviewing by mutableStateOf(false)
        private set
    fun review() {
        val a = analysis.value ?: return
        reviewing = true
        viewModelScope.launch { try { c.coach.run(InsightType.FORM, formAnalysis = a) } finally { reviewing = false } }
    }
    fun deleteVideo() = viewModelScope.launch { analysis.value?.let { c.repository.deleteRecording(it) } }
    fun delete(done: () -> Unit) = viewModelScope.launch { analysis.value?.let { c.repository.deleteFormAnalysis(it) }; done() }
}

private val metricLabels = mapOf(
    "avgBottomAngle" to "Bottom joint angle (°)", "avgTopAngle" to "Top joint angle (°)", "avgRepSeconds" to "Seconds per rep",
    "bottom_torsoLean" to "Torso lean at bottom (°)", "avg_shoulderTilt" to "Shoulder tilt (°)", "avg_hipTilt" to "Hip tilt (°)",
    "avg_headForward" to "Forward head (× torso)", "bottom_kneeWidthRatio" to "Knee/ankle width at bottom", "bottom_kneeAsymmetry" to "Left/right knee difference (°)",
    "avg_bodyLine" to "Body line (° , 180 = straight)", "holdSeconds" to "Hold time (s)", "avg_torsoLean" to "Average torso lean (°)",
    "avg_shoulderHipShift" to "Sideways shift (× torso)", "avg_elbowDrift" to "Elbow drift (× torso)"
)

@Composable
fun FormResultScreen(nav: NavHostController, id: Long) {
    val vm = appViewModel(key = "form$id") { FormResultViewModel(it, id) }
    val a by vm.analysis.collectAsStateWithLifecycle()
    val all by vm.all.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val analysis = a ?: run { AppTopBar("Form result", nav); return }
    val previous = all.filter { it.movement == analysis.movement && it.recordedAt.before(analysis.recordedAt) }.maxByOrNull { it.recordedAt }
    val isPosture = analysis.movement == FormExercise.POSTURE.name
    Column {
        AppTopBar(movementName(analysis.movement), nav)
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!isPosture) ScoreBadge(analysis.formScore, "form", 64)
                        ScoreBadge(analysis.postureScore, "posture", 64)
                        Column {
                            Text("${analysis.repCount} ${if (FormExercise.from(analysis.movement)?.isHold == true) "seconds" else "reps"}", fontWeight = FontWeight.Bold)
                            Text(dayFmt.format(analysis.recordedAt.toLocalDate()), style = MaterialTheme.typography.bodySmall)
                            previous?.let {
                                val d = (if (isPosture) analysis.postureScore - it.postureScore else analysis.formScore - it.formScore)
                                Text("${if (d >= 0) "+" else ""}$d vs last time", style = MaterialTheme.typography.bodySmall, color = if (d >= 0) Color(0xFF2E7D32) else Color(0xFFC62828))
                            }
                        }
                    }
                }
            }
            analysis.videoPath?.takeIf { File(it).exists() }?.let { path ->
                item {
                    SectionCard("Recording", action = { TextButton(onClick = { vm.deleteVideo() }) { Text("Delete video") } }) {
                        AndroidView(
                            factory = { ctx -> VideoView(ctx).apply {
                                setVideoURI(Uri.fromFile(File(path)))
                                setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                                setOnPreparedListener { mp -> mp.isLooping = true; seekTo(1) }
                            } },
                            modifier = Modifier.fillMaxWidth().height(320.dp)
                        )
                    }
                }
            }
            item {
                val issues = FormSummary.decodeIssues(analysis.issues)
                SectionCard("What to fix") {
                    if (issues.isEmpty()) Text("No problems detected. Nice work.")
                    issues.forEach { i ->
                        Text("${i.title}${if (i.occurrences > 1) " (${i.occurrences}×)" else ""}", fontWeight = FontWeight.Medium)
                        Text(i.fix, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                SectionCard("AI form review") {
                    if (analysis.aiFeedback.isNotBlank()) CoachText(analysis.aiFeedback)
                    else Text("Get cues, likely causes and corrective drills from your coach.", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { vm.review() }, enabled = !vm.reviewing) { Text(if (vm.reviewing) "Reviewing…" else if (analysis.aiFeedback.isBlank()) "Review my form" else "Review again") }
                }
            }
            item {
                val metrics = runCatching { JSONObject(analysis.metricsJson) }.getOrNull()
                SectionCard("Measurements") {
                    metrics?.keys()?.asSequence()?.filter { it in metricLabels }?.forEach { k ->
                        Row { Text(metricLabels[k]!!, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall); Text(String.format("%.1f", metrics.getDouble(k)), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { nav.navigate(Routes.formCamera(analysis.movement, analysis.exerciseId)) }, modifier = Modifier.weight(1f)) { Text("Film again") }
                    OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) { Text("Delete") }
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this result?") },
        text = { Text("The analysis and any saved video will be removed.") },
        confirmButton = { TextButton(onClick = { vm.delete { nav.popBackStack() } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
    )
}
