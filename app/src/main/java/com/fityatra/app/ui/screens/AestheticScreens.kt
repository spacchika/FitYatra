package com.fityatra.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.fityatra.app.AppContainer
import com.fityatra.app.data.entities.WorkoutPlan
import com.fityatra.app.data.toLocalDate
import com.fityatra.app.domain.Equipment
import com.fityatra.app.physique.*
import com.fityatra.app.pose.FrameSize
import com.fityatra.app.pose.Joint
import com.fityatra.app.pose.PoseFrame
import com.fityatra.app.pose.PoseFrameAnalyzer
import com.fityatra.app.ui.AppTopBar
import com.fityatra.app.ui.appViewModel
import com.fityatra.app.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private val checkDateFmt = DateTimeFormatter.ofPattern("d MMM yyyy")
private fun Long.toDay(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

/** Blocks screenshots, screen recording and the recent-apps thumbnail while a physique screen is open. */
@Composable
fun SecureScreen() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// ------------------------------ Hub & consent ------------------------------

class AestheticHubViewModel(private val c: AppContainer) : ViewModel() {
    var consent by mutableStateOf(c.physique.hasConsent)
        private set
    var checks by mutableStateOf<List<PhysiqueCheck>>(emptyList())
        private set
    var storageBytes by mutableLongStateOf(0L)
        private set

    fun refresh() = viewModelScope.launch {
        consent = c.physique.hasConsent
        withContext(Dispatchers.IO) {
            val list = c.physique.list()
            val size = c.physique.sizeBytes()
            withContext(Dispatchers.Main) { checks = list; storageBytes = size }
        }
    }

    fun grant() { c.physique.grantConsent(); refresh() }
    fun deleteAll() = viewModelScope.launch { withContext(Dispatchers.IO) { c.physique.deleteAll() }; refresh() }
    fun withdraw() = viewModelScope.launch { withContext(Dispatchers.IO) { c.physique.withdrawConsent() }; refresh() }
}

@Composable
fun AestheticHubScreen(nav: NavHostController) {
    SecureScreen()
    val vm = appViewModel { AestheticHubViewModel(it) }
    LaunchedEffect(Unit) { vm.refresh() }
    Column(Modifier.fillMaxSize()) {
        AppTopBar("Aesthetic mode", nav)
        if (!vm.consent) ConsentContent(onAgree = { vm.grant() }, onCancel = { nav.popBackStack() })
        else HubContent(nav, vm)
    }
}

@Composable
private fun ConsentContent(onAgree: () -> Unit, onCancel: () -> Unit) {
    var adult by remember { mutableStateOf(false) }
    var understood by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard("Before you start") {
            Text("Aesthetic mode looks at physique photos to find areas your training may be missing, like a flat upper chest or narrow shoulders, and suggests add-on exercises.")
            Text("You'll take up to three photos (front, side, back) in underwear or shorts only, so the camera can see your muscle outline.", style = MaterialTheme.typography.bodyMedium)
        }
        SectionCard("How your photos are protected") {
            PrivacyLine("No face", "Everything above your shoulders is cut off before a photo is saved. A face detector then checks the photo again and blacks out anything it finds.")
            PrivacyLine("On this phone only", "Photos are analysed on the phone. They are never uploaded, never sent to the AI coach and never shared.")
            PrivacyLine("Encrypted", "Saved photos are encrypted with a key kept in the phone's secure hardware, and left out of backups and data exports.")
            PrivacyLine("No screenshots", "Screens that show your photos block screenshots and screen recording.")
            PrivacyLine("Yours to delete", "Delete one check or everything at any time. Withdrawing consent deletes all photos.")
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { adult = !adult }) {
            Checkbox(adult, { adult = it }); Text("I am 18 or older.")
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { understood = !understood }) {
            Checkbox(understood, { understood = it }); Text("I understand how my photos are used and stored, and I agree.")
        }
        Button(onClick = onAgree, enabled = adult && understood, modifier = Modifier.fillMaxWidth()) { Text("Agree and continue") }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Not now") }
    }
}

@Composable
private fun PrivacyLine(title: String, text: String) {
    Column {
        Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HubContent(nav: NavHostController, vm: AestheticHubViewModel) {
    var confirm by remember { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionCard("New physique check") {
                Text("Three photos, about two minutes. Prop your phone at chest height, step back 2–3 m, and use the 10-second timer.", style = MaterialTheme.typography.bodyMedium)
                Text("• Underwear or shorts only, plain background, even light\n• Same spot, time of day and lighting each time, so checks compare fairly\n• Your head is cut out automatically: the shaded band in the camera is never saved",
                    style = MaterialTheme.typography.bodySmall)
                Button(onClick = { nav.navigate("aesthetic/capture") }, modifier = Modifier.fillMaxWidth()) { Text("Start check") }
            }
        }
        item { Text("Your checks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (vm.checks.isEmpty()) item { EmptyState("No checks yet. Do one every 4–6 weeks to track how your add-on work is paying off.") }
        items(vm.checks, key = { it.id }) { c ->
            OutlinedCard(Modifier.fillMaxWidth().clickable { nav.navigate("aesthetic/result/${c.id}") }) {
                Column(Modifier.padding(12.dp)) {
                    Text(checkDateFmt.format(c.createdAt.toDay()), fontWeight = FontWeight.Medium)
                    val ratio = c.views[PhysiqueView.FRONT]?.measures?.get("shoulderToWaist")
                    Text(c.views.keys.joinToString(" · ") { it.label } + (ratio?.let { " · shoulder/waist ${"%.2f".format(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            SectionCard("Privacy") {
                Text("${vm.checks.size} checks · ${"%.1f".format(vm.storageBytes / 1_048_576.0)} MB, encrypted on this phone.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { confirm = "delete" }, enabled = vm.checks.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("Delete all photos") }
                    OutlinedButton(onClick = { confirm = "withdraw" }, modifier = Modifier.weight(1f)) { Text("Withdraw consent") }
                }
            }
        }
    }
    confirm?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == "delete") "Delete all physique photos?" else "Withdraw consent?") },
            text = { Text(if (what == "delete") "Every check and photo is erased from this phone. This can't be undone." else "All physique photos and checks are erased and aesthetic mode is switched off until you agree again.") },
            confirmButton = { TextButton(onClick = { if (what == "delete") vm.deleteAll() else vm.withdraw(); confirm = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
}

// ------------------------------ Capture ------------------------------

class AestheticCaptureViewModel(private val c: AppContainer) : ViewModel() {
    private val processor = PhysiqueProcessor()
    val views = PhysiqueView.entries
    var step by mutableIntStateOf(0)
        private set
    val captured = mutableStateMapOf<PhysiqueView, ProcessResult.Ok>()
    /** The processed photo waiting for "Use photo" / "Retake". */
    var pending by mutableStateOf<ProcessResult.Ok?>(null)
        private set
    var error by mutableStateOf<String?>(null)
    var processing by mutableStateOf(false)
        private set
    var choosingAreas by mutableStateOf(false)
        private set
    val selfFlags = mutableStateListOf<Zone>()

    val current: PhysiqueView get() = views[step.coerceAtMost(views.lastIndex)]

    fun process(frame: Bitmap) {
        processing = true; error = null
        viewModelScope.launch {
            try {
                when (val r = processor.process(frame, current)) {
                    is ProcessResult.Ok -> pending = r
                    is ProcessResult.Rejected -> error = r.reason
                }
            } catch (e: Exception) {
                error = "Couldn't analyse that photo (${e.message ?: "unknown error"}). Try again."
            } finally {
                frame.recycle()
                processing = false
            }
        }
    }

    fun retake() { pending?.photo?.recycle(); pending = null }

    fun accept() {
        val p = pending ?: return
        captured[current] = p
        pending = null
        next()
    }

    fun skip() { next() }

    private fun next() { if (step < views.lastIndex) step++ else choosingAreas = true }

    fun toggle(z: Zone) { if (z in selfFlags) selfFlags.remove(z) else selfFlags.add(z) }

    fun save(done: (Long) -> Unit) = viewModelScope.launch {
        val id = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            captured.forEach { (v, r) -> c.physique.savePhoto(id, v, r.photo) }
            c.physique.save(PhysiqueCheck(id, id, captured.mapValues { it.value.meta }, selfFlags.toSet()))
        }
        done(id)
    }

    override fun onCleared() {
        processor.close()
        captured.values.forEach { it.photo.recycle() }
        pending?.photo?.recycle()
    }
}

@Composable
fun AestheticCaptureScreen(nav: NavHostController) {
    SecureScreen()
    val vm = appViewModel { AestheticCaptureViewModel(it) }
    val context = LocalContext.current
    val c = com.fityatra.app.ui.LocalContainer.current
    LaunchedEffect(Unit) { if (!c.physique.hasConsent) nav.popBackStack() }
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(if (vm.choosingAreas) "Your focus areas" else "${vm.current.label} photo (${vm.step + 1} of 3)", nav)
        when {
            vm.choosingAreas -> AreaPicker(vm) { vm.save { id -> nav.navigate("aesthetic/result/$id") { popUpTo("aesthetic") } } }
            vm.pending != null -> PhotoReview(vm)
            !granted -> {
                EmptyState("Aesthetic mode needs the camera. Photos are processed on this phone and never uploaded.")
                Button(onClick = { permission.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(16.dp)) { Text("Allow camera") }
            }
            else -> PhysiqueCamera(vm)
        }
    }
}

@Composable
private fun PhysiqueCamera(vm: AestheticCaptureViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var front by remember { mutableStateOf(false) }
    var pose by remember { mutableStateOf<PoseFrame?>(null) }
    var frameSize by remember { mutableStateOf(FrameSize(480, 640)) }
    var countdown by remember { mutableIntStateOf(0) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val tones = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) }.getOrNull() }
    val analyzer = remember { PoseFrameAnalyzer { frame, size, _ -> pose = frame; frameSize = size } }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build() }
    DisposableEffect(Unit) { onDispose { analyzer.close(); executor.shutdown(); tones?.release() } }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER } }

    LaunchedEffect(front) {
        val provider = withContext(Dispatchers.IO) { ProcessCameraProvider.getInstance(context).get() }
        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build().also { it.setAnalyzer(executor, analyzer) }
        provider.unbindAll()
        provider.bindToLifecycle(lifecycleOwner, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis, capture)
    }

    fun shoot() {
        capture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                // Kept in memory only; the processor crops the head off before anything is saved.
                val rotation = image.imageInfo.rotationDegrees
                val raw = image.toBitmap()
                image.close()
                val upright = if (rotation == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rotation.toFloat()) }, true).also { raw.recycle() }
                scope.launch { vm.process(upright) }
            }
            override fun onError(exception: ImageCaptureException) { scope.launch { vm.error = "Camera error: ${exception.message}" } }
        })
    }

    fun startTimer() = scope.launch {
        vm.error = null
        for (i in 10 downTo 1) {
            countdown = i
            if (i <= 3) tones?.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            delay(1000)
        }
        countdown = 0
        tones?.startTone(ToneGenerator.TONE_PROP_ACK, 200)
        shoot()
    }

    val p = pose
    val inFrame = p != null && listOf(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER, Joint.LEFT_HIP, Joint.RIGHT_HIP, Joint.LEFT_KNEE, Joint.RIGHT_KNEE)
        .count { p.visible(it) != null } >= 4
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val frame = pose ?: return@Canvas
            val face = listOfNotNull(frame.points[Joint.NOSE], frame.points[Joint.LEFT_EAR], frame.points[Joint.RIGHT_EAR])
            val cut = PhysiqueMath.headCropY(frame, face) ?: return@Canvas
            // FIT_CENTER: the whole frame is shown, letterboxed.
            val scale = minOf(size.width / frameSize.width, size.height / frameSize.height)
            val dy = (size.height - frameSize.height * scale) / 2
            val y = cut * scale + dy
            drawRect(Color(0xE6000000), Offset.Zero, Size(size.width, y.coerceAtLeast(0f)))
            drawLine(Color(0xFFFFD740), Offset(0f, y), Offset(size.width, y), strokeWidth = 4f)
        }
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0x99000000)).padding(12.dp)) {
            Text(vm.current.tip, color = Color.White)
            Text("Shaded area above the yellow line is cut off and never saved.", color = Color(0xFFFFD740), style = MaterialTheme.typography.bodySmall)
            Text(if (inFrame) "✓ Body in frame" else "Step back until your shoulders to knees are visible", color = if (inFrame) Color(0xFF69F0AE) else Color.White, style = MaterialTheme.typography.bodySmall)
            vm.error?.let { Text(it, color = Color(0xFFFF8A65), style = MaterialTheme.typography.bodyMedium) }
        }
        if (countdown > 0) Text("$countdown", color = Color.White, style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        if (vm.processing) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(); Text("Removing head and measuring…", color = Color.White)
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val busy = countdown > 0 || vm.processing
            OutlinedButton(onClick = { front = !front }, enabled = !busy, colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0x99000000), contentColor = Color.White)) { Text("Flip") }
            if (vm.current == PhysiqueView.BACK) OutlinedButton(onClick = { vm.skip() }, enabled = !busy, colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0x99000000), contentColor = Color.White)) { Text("Skip") }
            Button(onClick = { startTimer() }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("10 s timer") }
        }
    }
}

@Composable
private fun PhotoReview(vm: AestheticCaptureViewModel) {
    val r = vm.pending ?: return
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Image(r.photo.asImageBitmap(), "${vm.current.label} photo", Modifier.weight(1f).fillMaxWidth(), contentScale = ContentScale.Fit)
        if (r.meta.faceRedacted) Text("A face was still detected after cropping and has been blacked out. Retake with the phone lower if you'd like a cleaner photo.", style = MaterialTheme.typography.bodySmall)
        if (r.meta.measures.isEmpty()) Text("Couldn't measure your outline in this photo. It will still be saved for comparison; a plain background helps.", style = MaterialTheme.typography.bodySmall)
        else if (r.meta.measures["armsTouching"] == 1.0) Text("Your arms touch your sides, so waist ratios will be skipped. Retake with arms a little out for a better read.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.retake() }, modifier = Modifier.weight(1f)) { Text("Retake") }
            Button(onClick = { vm.accept() }, modifier = Modifier.weight(1f)) { Text("Use photo") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AreaPicker(vm: AestheticCaptureViewModel, onDone: () -> Unit) {
    var saving by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Which areas do you feel are lagging? Optional; your picks count alongside the photos and your training log.", style = MaterialTheme.typography.bodyMedium)
        Zone.entries.groupBy { it.group }.forEach { (group, zones) ->
            Text(group, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                zones.forEach { z -> FilterChip(z in vm.selfFlags, { vm.toggle(z) }, { Text(z.displayName) }) }
            }
        }
        Button(onClick = { saving = true; onDone() }, enabled = !saving && (vm.captured.isNotEmpty() || vm.selfFlags.isNotEmpty()), modifier = Modifier.fillMaxWidth()) {
            Text(if (saving) "Saving…" else "See my add-on exercises")
        }
    }
}

// ------------------------------ Result ------------------------------

class AestheticResultViewModel(private val c: AppContainer, private val id: Long) : ViewModel() {
    var check by mutableStateOf<PhysiqueCheck?>(null)
        private set
    var previous by mutableStateOf<PhysiqueCheck?>(null)
        private set
    var report by mutableStateOf<AestheticReport?>(null)
        private set
    val photos = mutableStateMapOf<Pair<Long, PhysiqueView>, Bitmap>()
    var plan by mutableStateOf<WorkoutPlan?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    init {
        viewModelScope.launch {
            val (chk, prev) = withContext(Dispatchers.IO) {
                val all = c.physique.list()
                val cur = all.firstOrNull { it.id == id }
                cur to all.filter { cur != null && it.createdAt < cur.createdAt }.maxByOrNull { it.createdAt }
            }
            check = chk; previous = prev
            plan = c.repository.getActivePlan()
            chk ?: return@launch
            val settings = c.repository.getSettings()
            val since = LocalDate.now().minusDays(AestheticAnalyzer.WINDOW_DAYS.toLong())
            val sets = c.repository.completedSetsSince(Date.from(since.atStartOfDay(ZoneId.systemDefault()).toInstant()))
                .map { LoggedSet(it.exerciseName, it.date.toLocalDate().toEpochDay()) }
            val balance = AestheticAnalyzer.balance(sets, chk.createdAt.toDay().toEpochDay())
            report = AestheticAnalyzer.analyze(chk.measures, balance, chk.selfFlags, Equipment.from(settings.equipment))
            val loaded = withContext(Dispatchers.IO) {
                listOfNotNull(chk, prev).flatMap { k -> k.views.keys.mapNotNull { v -> c.physique.loadPhoto(k.id, v)?.let { (k.id to v) to it } } }.toMap()
            }
            photos.putAll(loaded)
        }
    }

    fun addToPlan(addOn: AddOn, day: Int) = viewModelScope.launch {
        val p = plan ?: return@launch
        val ex = c.repository.exerciseByName(addOn.name)
        if (ex == null) { message = "${addOn.name} isn't in your exercise library."; return@launch }
        c.repository.addExerciseToPlan(p.id, day, ex.id, addOn.sets, addOn.reps, 0.0, c.repository.getSettings().restTimerDefault)
        message = "Added ${addOn.name} to day $day of ${p.name}."
    }

    fun delete(done: () -> Unit) = viewModelScope.launch { withContext(Dispatchers.IO) { c.physique.delete(id) }; done() }

    override fun onCleared() { photos.values.forEach { it.recycle() } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AestheticResultScreen(nav: NavHostController, id: Long) {
    SecureScreen()
    val vm = appViewModel(key = "aesthetic_$id") { AestheticResultViewModel(it, id) }
    var compare by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf<Bitmap?>(null) }
    var adding by remember { mutableStateOf<AddOn?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val check = vm.check
    Column(Modifier.fillMaxSize()) {
        AppTopBar(check?.let { checkDateFmt.format(it.createdAt.toDay()) } ?: "Physique check", nav,
            actions = { TextButton(onClick = { confirmDelete = true }) { Text("Delete") } })
        if (check == null) { EmptyState("Loading…"); return@Column }
        val report = vm.report
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard("Photos", action = {
                    if (vm.previous != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Compare", style = MaterialTheme.typography.labelMedium); Spacer(Modifier.width(6.dp)); Switch(compare, { compare = it })
                    }
                }) {
                    check.views.keys.sortedBy { it.ordinal }.forEach { v ->
                        Text(v.label + if (compare) " · ${vm.previous?.let { checkDateFmt.format(it.createdAt.toDay()) }} → now" else "", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val prev = vm.previous?.let { vm.photos[it.id to v] }
                            if (compare && prev != null) PhotoThumb(prev, Modifier.weight(1f)) { zoom = prev }
                            vm.photos[check.id to v]?.let { bmp -> PhotoThumb(bmp, Modifier.weight(1f)) { zoom = bmp } }
                        }
                    }
                    if (check.views.isEmpty()) Text("No photos in this check.", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (report == null) item { EmptyState("Analysing…") }
            else {
                item {
                    Text(if (report.focus.isEmpty()) "Nothing stands out" else "Add-on focus areas", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (report.focus.isEmpty()) Text("Your photos and training log look balanced. Keep your current plan and check again in 4–6 weeks.", style = MaterialTheme.typography.bodyMedium)
                    else Text("Add these on top of your plan, 2 days a week, for the next 6–8 weeks.", style = MaterialTheme.typography.bodySmall)
                }
                items(report.focus, key = { it.zone.name }) { f -> FocusCard(f, vm.plan != null) { adding = it } }
                vm.message?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
                if (vm.plan == null && report.focus.isNotEmpty()) item { Text("Make a plan active to add these exercises to it with one tap.", style = MaterialTheme.typography.bodySmall) }
                if (report.balance.enoughData) item { BalanceCard(report.balance) }
                item {
                    SectionCard("How this was worked out") {
                        report.photoNotes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        Text("Photo readings are estimates from your body outline in a single photo. Lighting, pose and clothing change them, so trust the trend across checks more than any one number.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    zoom?.let { bmp ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { zoom = null }) {
            Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().clickable { zoom = null }, contentScale = ContentScale.FillWidth)
        }
    }
    adding?.let { a ->
        val plan = vm.plan
        AlertDialog(
            onDismissRequest = { adding = null },
            title = { Text("Add ${a.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${a.sets} × ${a.repText} to which day of ${plan?.name ?: "your plan"}?")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..(plan?.daysPerWeek ?: 0)).forEach { d -> OutlinedButton(onClick = { vm.addToPlan(a, d); adding = null }) { Text("Day $d") } }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { adding = null }) { Text("Cancel") } }
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this check?") },
        text = { Text("Its photos are erased from this phone.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete { nav.popBackStack() } }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
    )
}

@Composable
private fun PhotoThumb(bmp: Bitmap, modifier: Modifier, onClick: () -> Unit) {
    Image(bmp.asImageBitmap(), null, modifier.heightIn(max = 260.dp).clickable(onClick = onClick), contentScale = ContentScale.Fit)
}

@Composable
private fun FocusCard(f: FocusArea, canAdd: Boolean, onAdd: (AddOn) -> Unit) {
    SectionCard(f.zone.displayName) {
        f.reasons.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Pill(r.source.label)
                Text(r.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            }
        }
        HorizontalDivider()
        f.addOns.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${a.name} · ${a.sets} × ${a.repText}", fontWeight = FontWeight.Medium)
                    Text(a.cue, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (canAdd) TextButton(onClick = { onAdd(a) }) { Text("Add") }
            }
        }
    }
}

@Composable
private fun BalanceCard(b: TrainingBalance) {
    SectionCard("Weekly sets by area (last ${b.weeks.roundToInt()} weeks)") {
        val max = (b.weekly.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        Zone.entries.forEach { z ->
            val v = b.weekly[z] ?: 0.0
            val floor = AestheticAnalyzer.weeklyFloor[z] ?: 0.0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(z.displayName, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(150.dp))
                LinearProgressIndicator(
                    progress = { (v / max).toFloat() }, modifier = Modifier.weight(1f).height(8.dp),
                    color = if (v < floor) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
                Text(" %.1f".format(v), style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(40.dp))
            }
        }
    }
}
