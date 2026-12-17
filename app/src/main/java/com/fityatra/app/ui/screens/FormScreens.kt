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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
            item {
                SectionCard("Aesthetic mode") {
                    Text("Physique photos (head removed, kept encrypted on this phone) to find lagging areas, like a flat upper chest, and add the right exercises.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { nav.navigate("aesthetic") }, modifier = Modifier.fillMaxWidth()) { Text("Open aesthetic mode") }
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
    var exerciseName by mutableStateOf<String?>(null)
        private set
    fun loadExercise(id: Long?) { if (id != null) viewModelScope.launch { exerciseName = c.repository.exerciseById(id)?.name } }

    suspend fun save(summary: FormSummary, exerciseId: Long?, video: File?, shots: SetShots): Long {
        val id = c.repository.saveFormAnalysis(
            FormAnalysis(
                movement = summary.exercise.name, exerciseId = exerciseId, recordedAt = Date(), repCount = summary.reps,
                formScore = summary.formScore, postureScore = summary.postureScore,
                metricsJson = JSONObject(summary.metrics as Map<*, *>).toString(), issues = summary.issuesEncoded(),
                videoPath = video?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
            )
        )
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { c.snapshots.save(id, shots.worst(), shots.reference, shots.referenceRep) }
        }
        return id
    }
}

/**
 * Snapshots kept while filming: the current rep's key frames, the worst example of each deviation,
 * and the cleanest rep to compare against.
 */
class SetShots {
    private val pending = mutableMapOf<KeyFrame, KeyShot>()
    private val worstByCode = linkedMapOf<String, Pair<Deviation, KeyShot>>()
    val reference = mutableMapOf<KeyFrame, KeyShot>()
    var referenceRep: Int? = null
        private set
    var deviationCount by mutableIntStateOf(0)
        private set

    fun keep(key: KeyFrame, shot: KeyShot) { pending[key] = shot }

    fun onScored(r: RepResult) {
        if (r.deviations.isEmpty()) {
            // First clean rep becomes the reference.
            if (referenceRep == null && pending.isNotEmpty()) { reference.putAll(pending); referenceRep = r.rep }
        } else r.deviations.forEach { d ->
            val shot = pending[d.keyFrame] ?: return@forEach
            val prev = worstByCode[d.issue.code]
            if (prev == null || d.off > prev.first.off) worstByCode[d.issue.code] = d to shot
        }
        deviationCount = worstByCode.size
    }

    fun worst(): List<Pair<Deviation, KeyShot>> = worstByCode.values.take(6)
}

private enum class CamState { READY, COUNTDOWN, RUNNING, SAVING }

@Composable
fun FormCameraScreen(nav: NavHostController, movementName: String, exerciseId: Long?) {
    val movement = FormExercise.from(movementName) ?: FormExercise.GENERAL
    val vm = appViewModel { FormCameraViewModel(it) }
    LaunchedEffect(exerciseId) { vm.loadExercise(exerciseId) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(vm.exerciseName ?: movement.displayName, nav)
        if (!granted) {
            EmptyState("FitYatra needs the camera to track your form. Video is analysed on this phone.")
            Button(onClick = { permission.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(16.dp)) { Text("Allow camera") }
            return@Column
        }
        CameraSession(nav, vm, movement, exerciseId, settings.saveFormRecordings)
    }
}

private fun statusColor(s: MetricStatus) = when (s) {
    MetricStatus.GOOD -> Color(0xFF69F0AE)
    MetricStatus.WARN -> Color(0xFFFFD740)
    MetricStatus.BAD -> Color(0xFFFF6E40)
    MetricStatus.INFO -> Color.White
}

@OptIn(ExperimentalLayoutApi::class)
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
    var shots by remember { mutableStateOf(SetShots()) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var videoFile by remember { mutableStateOf<File?>(null) }
    var videoAvailable by remember { mutableStateOf(true) }
    val videoCapture = remember { VideoCapture.withOutput(Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.SD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build()) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val frontNow = rememberUpdatedState(front)
    val poseAnalyzer = remember {
        PoseFrameAnalyzer { frame, size, snapshot ->
            pose = frame; frameSize = size
            val a = analyzer ?: return@PoseFrameAnalyzer
            val fb = a.onFrame(frame)
            feedback = fb
            // Score finished reps against the key frames kept so far, then keep this frame if it is a new key moment.
            a.takeScoredReps().forEach { shots.onScored(it) }
            fb.keyFrame?.let { key -> snapshot()?.let { bmp -> shots.keep(key, KeyShot(bmp, frame, size, frontNow.value)) } }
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

    fun finishSet() = stopAndSave(nav, vm, exerciseId, { state = it }, { analyzer }, { shots }, { recording?.stop(); recording = null }, { videoFile }, scope)

    fun start() {
        state = CamState.COUNTDOWN
        scope.launch {
            for (i in 3 downTo 1) { countdown = i; delay(1000) }
            shots = SetShots()
            analyzer = FormAnalyzer(movement)
            feedback = null
            if (saveVideo && videoAvailable) {
                val f = File(vm.recordingsDir, "${movement.name.lowercase()}_${System.currentTimeMillis()}.mp4")
                videoFile = f
                recording = videoCapture.output.prepareRecording(context, FileOutputOptions.Builder(f).build())
                    .start(ContextCompat.getMainExecutor(context)) { }
            }
            state = CamState.RUNNING
            if (movement == FormExercise.POSTURE) { delay(10_000); if (state == CamState.RUNNING) finishSet() }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val p = pose ?: return@Canvas
            val alert = if (state == CamState.RUNNING) feedback?.alertJoints ?: emptySet() else emptySet()
            val scale = maxOf(size.width / frameSize.width, size.height / frameSize.height)
            val dx = (size.width - frameSize.width * scale) / 2
            val dy = (size.height - frameSize.height * scale) / 2
            fun map(pt: P): Offset {
                val x = pt.x * scale + dx
                return Offset(if (front) size.width - x else x, pt.y * scale + dy)
            }
            skeletonBones.forEach { (a, b) ->
                val pa = p.visible(a); val pb = p.visible(b)
                val bad = a in alert && b in alert
                if (pa != null && pb != null) drawLine(if (bad) Color(0xFFFF3D00) else Color(0xFF00E676), map(pa), map(pb), strokeWidth = if (bad) 12f else 8f)
            }
            p.points.forEach { (j, pt) -> if (pt.visibility > 0.5f) drawCircle(if (j in alert) Color(0xFFFF3D00) else Color.White, if (j in alert) 13f else 9f, map(pt)) }
        }
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0x99000000)).padding(12.dp)) {
            when (state) {
                CamState.READY -> {
                    Text(movement.cameraTip, color = Color.White)
                    if (movement == FormExercise.GENERAL) Text("FitYatra finds the joint that moves most in your first rep, then checks range, balance and swing on every rep.", color = Color.White, style = MaterialTheme.typography.bodySmall)
                    if (saveVideo && !videoAvailable) Text("This phone can't record and analyse at the same time; the set will be analysed without saving video.", color = Color.Yellow, style = MaterialTheme.typography.bodySmall)
                }
                CamState.COUNTDOWN -> Text("Get ready… $countdown", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                CamState.RUNNING -> {
                    val fb = feedback
                    if (fb == null) Text("Starting… step into frame", color = Color.White)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (movement.isHold) "${fb?.holdSeconds ?: 0} s" else "${fb?.reps ?: 0} reps", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            fb?.scoreSoFar?.let { Text("Form $it/100", color = statusColor(if (it >= 80) MetricStatus.GOOD else if (it >= 60) MetricStatus.WARN else MetricStatus.BAD), fontWeight = FontWeight.Bold) }
                            fb?.lastRepScore?.let { Text("Last rep $it/100", color = Color.White, style = MaterialTheme.typography.bodySmall) }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            val t = fb?.elapsedSeconds ?: 0
                            Text("${t / 60}:${(t % 60).toString().padStart(2, '0')}", color = Color.White)
                            if (recording != null) Text("● REC", color = Color.Red, fontWeight = FontWeight.Bold)
                        }
                    }
                    fb?.cue?.let { Text(it, color = if (it == "Good rep") Color(0xFF69F0AE) else Color(0xFFFFD740), style = MaterialTheme.typography.titleMedium) }
                    if (fb != null && fb.metrics.isNotEmpty()) {
                        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            fb.metrics.forEach { m ->
                                Column(Modifier.background(Color(0x66000000), MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 4.dp)) {
                                    Text(m.label, color = Color(0xFFBDBDBD), style = MaterialTheme.typography.labelSmall)
                                    Text(m.value, color = statusColor(m.status), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    if (shots.deviationCount > 0) Text("📸 ${shots.deviationCount} form ${if (shots.deviationCount == 1) "issue" else "issues"} captured", color = Color(0xFFFFD740), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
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
                    onClick = { finishSet() },
                    modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Finish set") }
                else -> {}
            }
        }
    }
}

private fun stopAndSave(
    nav: NavHostController, vm: FormCameraViewModel, exerciseId: Long?,
    setState: (CamState) -> Unit, analyzer: () -> FormAnalyzer?, shots: () -> SetShots, stopRecording: () -> Unit, video: () -> File?,
    scope: kotlinx.coroutines.CoroutineScope
) {
    setState(CamState.SAVING)
    stopRecording()
    scope.launch {
        delay(600) // let the recorder finalise the file
        val a = analyzer() ?: return@launch
        val summary = a.finish()
        val set = shots()
        a.takeScoredReps().forEach { set.onScored(it) }
        val id = vm.save(summary, exerciseId, video(), set)
        nav.navigate(Routes.formResult(id)) { popUpTo("form/camera/{movement}?exerciseId={exerciseId}") { inclusive = true } }
    }
}

// ------------------------------ Result ------------------------------

class FormResultViewModel(private val c: AppContainer, private val id: Long) : ViewModel() {
    val analysis = c.repository.observeFormAnalysis(id).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    var snapshots by mutableStateOf<List<SnapshotEntry>>(emptyList())
        private set
    init { viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { snapshots = c.snapshots.load(id) } }
    fun snapshotFile(name: String): File = c.snapshots.file(id, name)
    val all = c.repository.formAnalyses.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var reviewing by mutableStateOf(false)
        private set
    fun review() {
        val a = analysis.value ?: return
        reviewing = true
        viewModelScope.launch { try { c.coach.run(InsightType.FORM, formAnalysis = a) } finally { reviewing = false } }
    }
    fun deleteVideo() = viewModelScope.launch { analysis.value?.let { c.repository.deleteRecording(it) } }
    fun delete(done: () -> Unit) = viewModelScope.launch { analysis.value?.let { c.repository.deleteFormAnalysis(it) }; c.snapshots.delete(id); done() }
}

private val metricLabels = mapOf(
    "avgBottomAngle" to "Bottom joint angle (°)", "avgTopAngle" to "Top joint angle (°)", "avgRepSeconds" to "Seconds per rep",
    "bottom_torsoLean" to "Torso lean at bottom (°)", "avg_shoulderTilt" to "Shoulder tilt (°)", "avg_hipTilt" to "Hip tilt (°)",
    "avg_headForward" to "Forward head (× torso)", "bottom_kneeWidthRatio" to "Knee/ankle width at bottom", "bottom_kneeAsymmetry" to "Left/right knee difference (°)",
    "avg_bodyLine" to "Body line (° , 180 = straight)", "holdSeconds" to "Hold time (s)", "avg_torsoLean" to "Average torso lean (°)",
    "avg_shoulderHipShift" to "Sideways shift (× torso)", "avg_elbowDrift" to "Elbow drift (× torso)",
    "avgRangeOfMotion" to "Range of motion (°)", "bottom_forearmLean" to "Forearm angle at bottom (°)",
    "avg_armRaise" to "Average arm raise (°)", "avgRepToRepSeconds" to "Average rep-to-rep time (s)", "goodHoldSeconds" to "Hold time in good form (s)", "bottom_elbowAsymmetry" to "Left/right elbow difference (°)"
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
            if (vm.snapshots.isNotEmpty()) item { SnapshotsCard(vm.snapshots, vm::snapshotFile) }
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

// ------------------------------ Snapshots ------------------------------

@Composable
private fun SnapshotsCard(entries: List<SnapshotEntry>, file: (String) -> File) {
    var zoom by remember { mutableStateOf<String?>(null) }
    val deviations = entries.filter { it.kind == "deviation" }
    SectionCard(if (deviations.isEmpty()) "Your clean rep" else "Form snapshots") {
        if (deviations.isEmpty()) {
            Text("No deviations were captured. This is your reference rep for next time.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.forEach { e -> SnapshotImage(file(e.file), "Rep ${e.rep} · ${if (e.keyFrame == KeyFrame.BOTTOM.name) "bottom" else "top"}", Modifier.weight(1f)) { zoom = e.file } }
            }
        } else {
            Text("The worst moment of each problem, captured while you filmed. Red marks the body parts off target; the dashed blue line shows where they should be.", style = MaterialTheme.typography.bodySmall)
        }
        deviations.forEach { e ->
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("${e.title} · rep ${e.rep}", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SnapshotImage(file(e.file), "This rep", Modifier.weight(1f)) { zoom = e.file }
                if (e.referenceFile != null) SnapshotImage(file(e.referenceFile), "Your cleanest rep", Modifier.weight(1f)) { zoom = e.referenceFile }
            }
            Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                DiffRow("", "You", "Target", header = true)
                DiffRow(e.metric, e.measured, e.target)
                e.referenceMeasured?.let { DiffRow("Your clean rep", it, "") }
                Text("Difference: ${e.off}", color = Color(0xFFC62828), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }
            Text(e.fix, style = MaterialTheme.typography.bodySmall)
        }
    }
    zoom?.let { name ->
        val bmp = remember(name) { FormSnapshotStore.decode(file(name)) }
        androidx.compose.ui.window.Dialog(onDismissRequest = { zoom = null }) {
            bmp?.let {
                androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().clickable { zoom = null }, contentScale = ContentScale.FillWidth)
            }
        }
    }
}

@Composable
private fun SnapshotImage(f: File, label: String, modifier: Modifier, onClick: () -> Unit) {
    var bmp by remember(f) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(f) { bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { FormSnapshotStore.decode(f) } }
    Column(modifier) {
        bmp?.let {
            androidx.compose.foundation.Image(it.asImageBitmap(), label, Modifier.fillMaxWidth().aspectRatio(it.width.toFloat() / it.height).clickable(onClick = onClick), contentScale = ContentScale.Crop)
        } ?: Box(Modifier.fillMaxWidth().aspectRatio(0.75f).background(Color(0xFFE0E0E0)))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun DiffRow(label: String, you: String, target: String, header: Boolean = false) {
    val style = if (header) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
    Row {
        Text(label, Modifier.weight(1.4f), style = style)
        Text(you, Modifier.weight(1f), style = style, fontWeight = if (header) FontWeight.Normal else FontWeight.Bold)
        Text(target, Modifier.weight(1f), style = style)
    }
}
