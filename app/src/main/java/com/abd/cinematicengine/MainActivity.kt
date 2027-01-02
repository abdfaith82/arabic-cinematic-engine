package com.abd.cinematicengine

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.WindowManager
import android.media.MediaPlayer
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var voiceEngine: VoiceEngine
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Fonts.init(this)
        voiceEngine = VoiceEngine(this)
        createNotificationChannel()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFFFB020), onPrimary = Color(0xFF141414),
                    background = Color(0xFF0B1220), surface = Color(0xFF13233F),
                    onSurface = Color(0xFFF2F5FA), onBackground = Color(0xFFF2F5FA)
                )
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AppRoot(
                        voiceEngine = voiceEngine,
                        setKeepScreenOn = { on ->
                            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        },
                        notifyProgress = { phase, progress ->
                            // Foreground service: render/batch keeps working
                            // when leaving the app or locking the phone.
                            RenderKeepAliveService.start(this@MainActivity, phase, progress)
                        },
                        clearNotification = { RenderKeepAliveService.stop(this@MainActivity) }
                    )
                }
            }
        }
    }
    override fun onDestroy() { voiceEngine.shutdown(); super.onDestroy() }
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "إخراج الفيديو", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }
    private fun showProgressNotification(phase: String, progress: Float) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("محرك الوثائقي العربي").setContentText(phase)
            .setProgress(100, (progress * 100).toInt(), progress <= 0f)
            .setOngoing(true).setOnlyAlertOnce(true).build()
        try { nm.notify(NOTIF_ID, notif) } catch (e: Exception) {}
    }
    companion object { private const val CHANNEL_ID = "render"; private const val NOTIF_ID = 42 }
}

private enum class Screen { CREATE, WING, CGI, CHARACTERS, SCENES, VIDEOS, PROJECTS, HELP }
private enum class NarrationSource(val label: String) {
    TTS("صوت الهاتف"), IMPORT("ملف صوتي"), RECORD("تسجيل صوتي"), NONE("بلا تعليق")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(
    voiceEngine: VoiceEngine,
    setKeepScreenOn: (Boolean) -> Unit,
    notifyProgress: (String, Float) -> Unit,
    clearNotification: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("engine", Context.MODE_PRIVATE) }

    var screen by remember { mutableStateOf(Screen.CREATE) }
    var playerFile by remember { mutableStateOf<File?>(null) }
    var command by remember { mutableStateOf(prefs.getString("command", Templates.deepBlue.command) ?: Templates.deepBlue.command) }
    var title by remember { mutableStateOf(prefs.getString("title", Templates.deepBlue.title) ?: Templates.deepBlue.title) }
    var script by remember { mutableStateOf(prefs.getString("script", Templates.deepBlue.script) ?: Templates.deepBlue.script) }
    var videos by remember { mutableStateOf(VideoStore.listVideos(context)) }

    // voice
    var voiceChecked by remember { mutableStateOf(false) }
    var arabicAvailable by remember { mutableStateOf(false) }
    var allVoices by remember { mutableStateOf<List<Voice>>(emptyList()) }
    var showAllVoices by remember { mutableStateOf(false) }
    var selectedVoiceName by remember { mutableStateOf(prefs.getString("voiceName", "") ?: "") }
    var favoriteVoices by remember {
        mutableStateOf((prefs.getString("favVoices", "") ?: "").split("\n").filter { it.isNotEmpty() }.toSet())
    }
    var character by remember { mutableStateOf(VoiceCharacter.NATURAL) }
    var rate by remember { mutableFloatStateOf(1.0f) }
    var pitch by remember { mutableFloatStateOf(1.0f) }
    var narration by remember { mutableStateOf(NarrationSource.TTS) }
    var importedAudioUri by remember { mutableStateOf<Uri?>(null) }
    var importedAudioName by remember { mutableStateOf("") }
    var musicUri by remember { mutableStateOf<Uri?>(null) }
    var musicName by remember { mutableStateOf("") }
    var musicVolume by remember { mutableFloatStateOf(0.35f) }
    var duckMusic by remember { mutableStateOf(true) }
    var recordedFile by remember { mutableStateOf<File?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<AudioImport.Recorder?>(null) }
    var photoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var photoName by remember { mutableStateOf("") }

    // effects / export / brand
    var captionsOn by remember { mutableStateOf(true) }
    var quality1080 by remember { mutableStateOf(false) }
    var aspect by remember { mutableStateOf(AspectKind.VERTICAL) }
    var preset by remember { mutableStateOf<ExportPreset?>(null) }
    var grade by remember { mutableStateOf(ColorGrade.CINEMATIC) }
    var particles by remember { mutableStateOf(ParticleKind.DUST) }
    var transition by remember { mutableStateOf(TransitionKind.GLIDE) }
    var cameraStyle by remember { mutableStateOf(CameraStyle.GLIDE) }
    var musicMood by remember { mutableStateOf(MusicMood.DOCUMENTARY) }
    var sfxIntensity by remember { mutableFloatStateOf(1.0f) }
    var grain by remember { mutableFloatStateOf(0.35f) }
    var vignette by remember { mutableFloatStateOf(0.65f) }
    var lightLeak by remember { mutableStateOf(true) }
    var captionSize by remember { mutableStateOf(CaptionSize.MEDIUM) }
    var captionPosition by remember { mutableStateOf(CaptionPosition.BOTTOM) }
    var captionBackground by remember { mutableStateOf(true) }
    var pattern by remember { mutableStateOf(BackgroundPattern.DOTS) }
    // v1.7 merged video skills
    var visualStyle by remember { mutableStateOf(VisualStyleKind.BOARD) }
    var fxRain by remember { mutableStateOf(false) }
    var fxShake by remember { mutableFloatStateOf(0f) }
    var fxFlashBeat by remember { mutableStateOf(false) }
    var beatSync by remember { mutableStateOf(false) }
    var manualBpm by remember { mutableFloatStateOf(120f) }
    var manualPhase by remember { mutableFloatStateOf(0.25f) }
    var detectedBpm by remember { mutableFloatStateOf(0f) }
    var detectedPhase by remember { mutableFloatStateOf(0f) }
    var beatInfo by remember { mutableStateOf("") }
    var directorIdea by remember { mutableStateOf(prefs.getString("directorIdea", "") ?: "") }
    var directorSummary by remember { mutableStateOf("") }
    var brandName by remember { mutableStateOf(prefs.getString("brandName", "Arab AI Lab") ?: "Arab AI Lab") }
    var endCardText by remember { mutableStateOf(prefs.getString("endCardText", "صُنع بمحرك الوثائقي العربي") ?: "صُنع بمحرك الوثائقي العربي") }
    var lowerThird by remember { mutableStateOf(prefs.getString("lowerThird", "") ?: "") }
    var watermark by remember { mutableStateOf(prefs.getString("watermark", "") ?: "") }
    var scenes by remember {
        mutableStateOf(
            SceneEditor.decode(prefs.getString("scenes", "") ?: "")
                .ifEmpty { SceneEditor.fromScript(script) }
        )
    }
    var fontKind by remember {
        mutableStateOf(FontKind.values().firstOrNull { it.name == prefs.getString("fontKind", "") } ?: FontKind.KUFI)
    }
    var cleanupEnabled by remember { mutableStateOf(prefs.getBoolean("cleanup", true)) }
    var cleanupThreshold by remember { mutableFloatStateOf(prefs.getFloat("cleanupThreshold", 0.012f)) }
    var cleanupMaxGap by remember { mutableFloatStateOf(prefs.getFloat("cleanupMaxGap", 0.45f)) }
    var cleanupStats by remember { mutableStateOf("") }
    var batchAspects by remember { mutableStateOf<Set<AspectKind>>(emptySet()) }
    fun setScenes(list: List<SceneItem>) {
        scenes = list
        script = SceneEditor.toScript(list)
    }

    var rendering by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var phase by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val cancelFlag = remember { AtomicBoolean(false) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var projects by remember {
        mutableStateOf(
            (prefs.getString("projects", "") ?: "").lines()
                .mapNotNull { ProjectCodec.decode(it.trim()) }
                .sortedByDescending { it.updatedAt }
        )
    }
    var projectName by remember { mutableStateOf("") }

    val parsed = remember(command) { CommandParser.parse(command) }
    val selectedVoice = allVoices.firstOrNull { it.name == selectedVoiceName }

    fun currentConfig(): CommandConfig = parsed.copy(
        captions = captionsOn, voiceEnabled = narration != NarrationSource.NONE,
        speechRate = rate, pitch = pitch, quality1080 = quality1080,
        aspect = aspect, preset = preset, grade = grade, particles = particles,
        transition = transition, cameraStyle = cameraStyle, musicMood = musicMood,
        voiceCharacter = character, sfxIntensity = sfxIntensity, grain = grain,
        vignette = vignette, lightLeak = lightLeak, captionSize = captionSize,
        captionPosition = captionPosition, captionBackground = captionBackground,
        pattern = pattern, font = fontKind, cleanupVoice = cleanupEnabled,
        visualStyle = visualStyle, fxRain = fxRain, fxShake = fxShake, fxFlashBeat = fxFlashBeat,
        beatSync = beatSync, manualBpm = manualBpm, manualPhase = manualPhase,
        beatBpm = detectedBpm, beatPhase = detectedPhase,
        batchAllAspects = batchAspects.size > 1,
        fps = preset?.fps ?: 30, bitrateMbps = preset?.bitrateMbps ?: if (quality1080) 10 else 7
    )
    fun settingsString(): String = listOf(
        "aspect=${aspect.name}", "grade=${grade.name}", "particles=${particles.name}",
        "transition=${transition.name}", "camera=${cameraStyle.name}", "mood=${musicMood.name}",
        "character=${character.name}", "quality1080=$quality1080", "captions=$captionsOn",
        "font=${fontKind.name}", "cleanup=$cleanupEnabled",
        "style=${visualStyle.name}", "beatSync=$beatSync", "bpm=$manualBpm", "phase=$manualPhase",
        "rain=$fxRain", "shake=$fxShake", "flashBeat=$fxFlashBeat",
        "scenes=" + SceneEditor.encode(scenes).replace("\n", "~")
    ).joinToString(";")
    fun applySettings(raw: String) {
        val map = raw.split(";").mapNotNull {
            val p = it.split("=", limit = 2); if (p.size == 2) p[0] to p[1] else null
        }.toMap()
        fun <T : Enum<T>> enumOf(values: Array<T>, name: String?): T? = values.firstOrNull { it.name == name }
        enumOf(AspectKind.values(), map["aspect"])?.let { aspect = it }
        enumOf(ColorGrade.values(), map["grade"])?.let { grade = it }
        enumOf(ParticleKind.values(), map["particles"])?.let { particles = it }
        enumOf(TransitionKind.values(), map["transition"])?.let { transition = it }
        enumOf(CameraStyle.values(), map["camera"])?.let { cameraStyle = it }
        enumOf(MusicMood.values(), map["mood"])?.let { musicMood = it }
        enumOf(VoiceCharacter.values(), map["character"])?.let { character = it; rate = it.rate; pitch = it.pitch }
        map["quality1080"]?.let { quality1080 = it == "true" }
        map["captions"]?.let { captionsOn = it == "true" }
        enumOf(FontKind.values(), map["font"])?.let { fontKind = it }
        enumOf(VisualStyleKind.values(), map["style"])?.let { visualStyle = it }
        map["beatSync"]?.let { beatSync = it == "true" }
        map["bpm"]?.toFloatOrNull()?.let { manualBpm = it }
        map["phase"]?.toFloatOrNull()?.let { manualPhase = it }
        map["rain"]?.let { fxRain = it == "true" }
        map["shake"]?.toFloatOrNull()?.let { fxShake = it }
        map["flashBeat"]?.let { fxFlashBeat = it == "true" }
        map["cleanup"]?.let { cleanupEnabled = it == "true" }
        map["scenes"]?.let { raw ->
            val decoded = SceneEditor.decode(raw.replace("~", "\n"))
            if (decoded.isNotEmpty()) setScenes(decoded)
        }
    }
    fun saveProjects(list: List<ProjectData>) {
        projects = list.sortedByDescending { it.updatedAt }
        prefs.edit().putString("projects", projects.joinToString("\n") { ProjectCodec.encode(it) }).apply()
    }

    LaunchedEffect(command) {
        val c = CommandParser.parse(command)
        rate = c.speechRate; pitch = c.pitch; captionsOn = c.captions
        quality1080 = c.quality1080; aspect = c.aspect; preset = c.preset
        grade = c.grade; particles = c.particles; transition = c.transition
        cameraStyle = c.cameraStyle; musicMood = c.musicMood; character = c.voiceCharacter
        sfxIntensity = c.sfxIntensity; grain = c.grain
        captionSize = c.captionSize; captionPosition = c.captionPosition
        captionBackground = c.captionBackground; pattern = c.pattern
        fontKind = c.font; cleanupEnabled = c.cleanupVoice
        visualStyle = c.visualStyle; fxRain = c.fxRain; fxShake = c.fxShake
        fxFlashBeat = c.fxFlashBeat; beatSync = c.beatSync; manualBpm = c.manualBpm
        if (c.batchAllAspects) batchAspects = AspectKind.values().toSet()
        if (!c.voiceEnabled) narration = NarrationSource.NONE
        else if (narration == NarrationSource.NONE) narration = NarrationSource.TTS
        if (!c.title.isNullOrEmpty()) title = c.title
    }
    LaunchedEffect(command, title, script, brandName, endCardText, lowerThird, watermark, selectedVoiceName, favoriteVoices) {
        prefs.edit().putString("command", command).putString("title", title)
            .putString("script", script).putString("brandName", brandName)
            .putString("endCardText", endCardText).putString("lowerThird", lowerThird)
            .putString("watermark", watermark).putString("voiceName", selectedVoiceName)
            .putString("favVoices", favoriteVoices.joinToString("\n"))
            .putString("scenes", SceneEditor.encode(scenes))
            .putString("fontKind", fontKind.name)
            .putBoolean("cleanup", cleanupEnabled)
            .putFloat("cleanupThreshold", cleanupThreshold)
            .putFloat("cleanupMaxGap", cleanupMaxGap).apply()
    }
    LaunchedEffect(script) {
        if (script != SceneEditor.toScript(scenes)) {
            scenes = SceneEditor.fromScript(script)
        }
    }
    LaunchedEffect(Unit) {
        arabicAvailable = voiceEngine.init()
        allVoices = voiceEngine.allVoices
        voiceChecked = true
    }
    var lastBackAt by remember { mutableStateOf(0L) }
    BackHandler(enabled = playerFile != null) { playerFile = null }
    BackHandler(enabled = playerFile == null && screen != Screen.CREATE &&
        screen != Screen.CHARACTERS) { screen = Screen.CREATE }
    BackHandler(enabled = playerFile == null && screen == Screen.CREATE) {
        val now = System.currentTimeMillis()
        if (now - lastBackAt < 2000) {
            (context as? android.app.Activity)?.finish()
        } else {
            lastBackAt = now
            Toast.makeText(context, "اضغط مرة أخرى للخروج", Toast.LENGTH_SHORT).show()
        }
    }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val f = File(context.cacheDir, "recorded-voice.wav")
            val rec = AudioImport.Recorder(f)
            if (rec.start()) { recorder = rec; recordedFile = f; isRecording = true }
            else errorText = "تعذّر بدء التسجيل، تأكد من إذن الميكروفون."
        } else errorText = "بلا إذن ميكروفون ما فينا نسجّل صوتك. فيك تستورد ملفاً صوتياً بدلاً من ذلك."
    }
    fun displayName(uri: Uri): String = try {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else uri.lastPathSegment ?: "ملف"
        } ?: (uri.lastPathSegment ?: "ملف")
    } catch (e: Exception) { uri.lastPathSegment ?: "ملف" }
    fun persist(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {}
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { persist(uri); importedAudioUri = uri; importedAudioName = displayName(uri); narration = NarrationSource.IMPORT }
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { persist(uri); musicUri = uri; musicName = displayName(uri) }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            persist(uri); photoName = displayName(uri)
            scope.launch {
                try {
                    val bmp = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val raw = BitmapFactory.decodeStream(input)
                            if (raw != null && maxOf(raw.width, raw.height) > 1600) {
                                val scale = 1600f / maxOf(raw.width, raw.height)
                                Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true)
                            } else raw
                        }
                    }
                    if (bmp == null) errorText = "تعذّرت قراءة الصورة، جرّب صورة JPG أو PNG."
                    else photoBitmap = bmp
                } catch (e: Exception) { errorText = "تعذّرت قراءة الصورة: ${e.message}" }
            }
        }
    }

    fun refreshVideos() { videos = VideoStore.listVideos(context) }

    fun applyDirector() {
        val idea = directorIdea.trim()
        if (idea.length < 4) {
            errorText = "اكتب فكرة المخرج أولاً، جملة وحدة بتكفي: إعلان لديوان، 16 ثانية، زجاج متحرّك."
            return
        }
        errorText = null
        val seconds = Regex("(\\d+)\\s*ثانية").find(
            CommandParser.normalizeDigits(idea)
        )?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(8, 60) ?: 18
        val pack = DirectorEngine.build(idea, seconds, visualStyle.takeIf { it != VisualStyleKind.BOARD })
        title = pack.title()
        script = pack.script()
        command = pack.commandArabic()
        visualStyle = pack.style
        if (pack.style == VisualStyleKind.PROMO_BEAT) beatSync = true
        setScenes(pack.scenes.map { SceneItem(it.narration) })
        directorSummary = pack.summaryArabic()
        prefs.edit().putString("directorIdea", idea).apply()
        Toast.makeText(context, "جهزت حزمة المخرج وصارت مشروع فيلم، عاينها أو أخرجها", Toast.LENGTH_LONG).show()
    }

    fun buildPreview() {
        val segments = scenes.map { it.text.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { CommandParser.splitScript(script) }
        if (segments.isEmpty()) { errorText = "اكتب نص التعليق أولاً لتشوف المعاينة."; return }
        errorText = null
        scope.launch {
            try {
                val bmp = withContext(Dispatchers.Default) {
                    val durations = segments.map { CommandParser.estimateDuration(it, rate) }
                    val timeline = TimelineBuilder.build(
                        segments, durations, scenes.map { it.pauseAfterSec }
                    )
                    val plan = ScenePlanner.plan(
                        currentConfig(), title.ifBlank { "فيديو وثائقي" }, timeline,
                        brandName, endCardText, lowerThird.ifBlank { null }, watermark.ifBlank { null },
                        sceneOverrides = scenes
                    )
                    val cols = 3
                    val rows = (plan.blocks.size + cols - 1) / cols
                    val cellW = 360; val cellH = when (aspect) {
                        AspectKind.VERTICAL -> 640; AspectKind.SQUARE -> 360; AspectKind.WIDE -> 203
                    }
                    val sheet = Bitmap.createBitmap(cols * cellW, rows * cellH, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(sheet)
                    val painter = BoardPainter().apply { this.photoBitmap = photoBitmap }
                    plan.blocks.forEachIndexed { i, block ->
                        val t = when (block.kind) {
                            BlockKind.TITLE -> 1.2
                            BlockKind.END_CARD -> timeline.endCardStart + 1.0
                            else -> timeline.segments[block.segmentIndex].start + 1.0
                        }
                        canvas.save()
                        canvas.translate((i % cols) * cellW.toFloat(), (i / cols) * cellH.toFloat())
                        canvas.clipRect(0, 0, cellW, cellH)
                        painter.draw(canvas, cellW, cellH, plan, t)
                        canvas.restore()
                    }
                    sheet
                }
                previewBitmap = bmp
            } catch (e: Exception) { errorText = "تعذّرت المعاينة: ${e.message}" }
        }
    }

    fun previewCleanup() {
        errorText = null
        if (narration != NarrationSource.IMPORT && narration != NarrationSource.RECORD) {
            cleanupStats = "معاينة التنقية لصوتك المستورد أو المسجّل. صوت الهاتف بينقّى تلقائياً وقت الإخراج إذا فعّلت التنقية."
            return
        }
        if (narration == NarrationSource.IMPORT && importedAudioUri == null) {
            errorText = "اختر ملف التعليق أولاً لمعاينة التنقية."; return
        }
        if (narration == NarrationSource.RECORD && (recordedFile == null || !recordedFile!!.exists())) {
            errorText = "سجّل صوتك أولاً لمعاينة التنقية."; return
        }
        scope.launch {
            try {
                cleanupStats = "عم ننقّي ونجهّز المعاينة..."
                val result = withContext(Dispatchers.IO) {
                    val pcm = if (narration == NarrationSource.IMPORT)
                        AudioImport.decodeUri(context, importedAudioUri!!)
                    else AudioImport.decodeFile(recordedFile!!)
                    VoiceCleanup.clean(
                        pcm, 44100,
                        CleanupSettings(cleanupThreshold, cleanupMaxGap.toDouble())
                    )
                }
                val f = File(context.cacheDir, "cleanup-preview.wav")
                withContext(Dispatchers.IO) { WavIo.write16(f, result.pcm) }
                cleanupStats = "قبل ${String.format("%.1f", result.beforeSec)} ثانية، " +
                    "بعد ${String.format("%.1f", result.afterSec)} ثانية، " +
                    "انقصّ ${String.format("%.1f", result.removedSilenceSec)} ثانية صمت. عم نشغّل المعاينة..."
                withContext(Dispatchers.Main) {
                    try {
                        MediaPlayer().apply {
                            setDataSource(f.absolutePath)
                            setOnCompletionListener { it.release() }
                            prepare(); start()
                        }
                    } catch (e: Exception) {
                        cleanupStats += " تعذّر تشغيل المعاينة: ${e.message}"
                    }
                }
            } catch (e: Exception) {
                errorText = "تعذّرت معاينة التنقية: ${e.message}"
            }
        }
    }

    fun startRender(batch: Boolean = false) {
        errorText = null
        val segments = scenes.map { it.text.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { CommandParser.splitScript(script) }
        if (segments.isEmpty()) {
            errorText = "اكتب نص التعليق أولاً، جملة أو أكثر، وبعدها اضغط إخراج الفيديو."
            return
        }
        val overlapProblems = OverlapGuard.check(
            title.ifBlank { "فيديو" }, segments, visualStyle, captionsOn
        )
        if (overlapProblems.isNotEmpty()) {
            errorText = "فحص التداخل وقّف الإخراج حتى ما يطلع نص متصادم:\n" +
                overlapProblems.joinToString("\n")
            return
        }
        when (narration) {
            NarrationSource.TTS -> if (voiceChecked && !arabicAvailable) {
                errorText = "ما في صوت عربي جاهز على هاتفك. اختر «بلا تعليق» أو استورد/سجّل صوتك، أو ثبّت صوتاً عربياً من إعدادات الصوت."
                return
            }
            NarrationSource.IMPORT -> if (importedAudioUri == null) {
                errorText = "اختر ملف التعليق الصوتي أولاً من زر الاستيراد."
                return
            }
            NarrationSource.RECORD -> if (recordedFile == null || !recordedFile!!.exists() || recordedFile!!.length() < 4000) {
                errorText = "سجّل صوتك أولاً بزر التسجيل، وبعدها أخرج الفيديو."
                return
            }
            NarrationSource.NONE -> Unit
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)

        var config = currentConfig()
        val finalTitle = title.ifBlank { config.title ?: "فيديو وثائقي" }
        cancelFlag.set(false); rendering = true; progress = 0f; setKeepScreenOn(true)
        scope.launch {
            try {
                val durations: List<Double>
                val voicePlaced: List<Pair<Double, FloatArray>>
                var singleVoicePcm: FloatArray? = null
                when (narration) {
                    NarrationSource.TTS -> {
                        phase = "عم نولّد التعليق الصوتي..."; notifyProgress(phase, 0f)
                        val audios = voiceEngine.synthesizeSegments(segments, selectedVoice, rate, pitch) { done, total ->
                            phase = "عم نولّد التعليق الصوتي: جملة $done من $total"
                            progress = 0.22f * done / total
                            notifyProgress(phase, progress)
                        }
                        val cleanedAudios = if (cleanupEnabled) audios.map { a ->
                            val r = VoiceCleanup.clean(
                                a.pcm, 44100,
                                CleanupSettings(cleanupThreshold, cleanupMaxGap.toDouble())
                            )
                            VoiceEngine.SegmentAudio(r.pcm, r.pcm.size / 44100.0)
                        } else audios
                        durations = cleanedAudios.map { it.durationSec }
                        val tl0 = TimelineBuilder.build(
                            segments, durations, scenes.map { it.pauseAfterSec }
                        )
                        voicePlaced = cleanedAudios.mapIndexed { i, a -> tl0.segments[i].start to a.pcm }
                    }
                    NarrationSource.IMPORT, NarrationSource.RECORD -> {
                        phase = "عم نقرأ صوتك ونوزّعه على المشاهد..."; notifyProgress(phase, 0.05f)
                        val pcm = withContext(Dispatchers.IO) {
                            if (narration == NarrationSource.IMPORT) AudioImport.decodeUri(context, importedAudioUri!!)
                            else AudioImport.decodeFile(recordedFile!!)
                        }
                        val finalPcm = if (cleanupEnabled) {
                            val r = VoiceCleanup.clean(
                                pcm, 44100,
                                CleanupSettings(cleanupThreshold, cleanupMaxGap.toDouble())
                            )
                            cleanupStats = "تنقية: من ${String.format("%.1f", r.beforeSec)} إلى " +
                                "${String.format("%.1f", r.afterSec)} ثانية، انقصّ " +
                                "${String.format("%.1f", r.removedSilenceSec)} ثانية صمت."
                            r.pcm
                        } else pcm
                        singleVoicePcm = finalPcm
                        val totalVoice = finalPcm.size / 44100.0
                        val weights = segments.map { it.length + 8.0 }
                        val sumW = weights.sum()
                        durations = weights.map { maxOf(1.4, totalVoice * it / sumW) }
                        voicePlaced = listOf(TimelineBuilder.INTRO_DUR to finalPcm)
                    }
                    NarrationSource.NONE -> {
                        durations = segments.map { CommandParser.estimateDuration(it, rate) }
                        voicePlaced = emptyList()
                    }
                }
                if (cancelFlag.get()) throw RenderCancelledException()
                // v1.7 measured beat grid before export
                var finalDurations = durations
                if (beatSync) {
                    phase = "عم نقيس شبكة الإيقاع..."; notifyProgress(phase, 0.23f)
                    var grid: BeatGrid? = null
                    if (musicUri != null) {
                        val mp = withContext(Dispatchers.IO) { AudioImport.decodeUri(context, musicUri!!) }
                        grid = withContext(Dispatchers.Default) { BeatDetector.detect(mp) }
                    }
                    if (grid != null) {
                        detectedBpm = grid.bpm.toFloat(); detectedPhase = grid.phase.toFloat()
                        beatInfo = "انقاست الشبكة من موسيقاك: " + grid.summaryArabic()
                    } else {
                        detectedBpm = 0f; detectedPhase = 0f
                        grid = BeatGrid(manualBpm.toDouble(), manualPhase.toDouble(),
                            60.0 / manualBpm, 0.0, 0.0, 0.0)
                        beatInfo = "شبكة يدوية: ${manualBpm.toInt()} نبضة، طور " +
                            String.format("%.2f", manualPhase) + " ثانية. الكاشف مختبر على موسيقى مصنّعة، " +
                            "والموسيقى المعقدة ممكن تحتاج ضبط المنزلقين."
                    }
                    config = config.copy(beatBpm = detectedBpm, beatPhase = detectedPhase)
                    if (narration == NarrationSource.NONE) {
                        finalDurations = BeatSyncPlanner.snapDurations(
                            durations, grid, TimelineBuilder.INTRO_DUR
                        )
                        val cuts = ArrayList<Double>()
                        var acc = TimelineBuilder.INTRO_DUR
                        for (d in finalDurations.dropLast(1)) { acc += d + TimelineBuilder.GAP; cuts.add(acc) }
                        val errs = BeatSyncPlanner.cutErrorsMs(cuts, grid)
                        if (errs.isNotEmpty()) beatInfo += " أخطاء القصّات: " +
                            errs.joinToString("، ") { String.format("%.1f", it) } + " ميلي ثانية."
                    }
                }
                val timeline = TimelineBuilder.build(
                    segments, finalDurations, scenes.map { it.pauseAfterSec }
                )
                val plan = ScenePlanner.plan(
                    config, finalTitle, timeline, brandName, endCardText,
                    lowerThird.ifBlank { null }, watermark.ifBlank { null },
                    sceneOverrides = scenes
                )
                val musicPcm = if (musicUri != null) {
                    phase = "عم نقرأ الموسيقى المستوردة..."
                    withContext(Dispatchers.IO) { AudioImport.decodeUri(context, musicUri!!) }
                } else null
                val pcm = withContext(Dispatchers.Default) {
                    AudioSynth.mix(
                        plan.totalDur, voicePlaced, AudioSynth.sfxForPlan(plan),
                        withPad = musicMood != MusicMood.NONE, mood = musicMood,
                        sfxIntensity = sfxIntensity, musicPcm = musicPcm,
                        musicVolume = musicVolume, duckUnderVoice = duckMusic
                    )
                }
                val jobs = if (batch) BatchPlanner.aspectJobs(
                    batchAspects.ifEmpty { AspectKind.values().toSet() }, aspect, quality1080
                ) else listOf(BatchJob("مقاس واحد", aspect, "", quality1080))
                val outputs = ArrayList<File>()
                for ((jobIndex, job) in jobs.withIndex()) {
                    if (cancelFlag.get()) throw RenderCancelledException()
                    val jobConfig = if (batch) config.copy(
                        aspect = job.aspect, quality1080 = job.quality1080, preset = null
                    ) else config
                    val jobPlan = if (batch) ScenePlanner.plan(
                        jobConfig, finalTitle, timeline, brandName, endCardText,
                        lowerThird.ifBlank { null }, watermark.ifBlank { null },
                        sceneOverrides = scenes
                    ) else plan
                    val outFile = VideoStore.newVideoFile(
                        context,
                        if (batch) "$finalTitle ${job.suffixArabic}" else finalTitle
                    )
                    val (w, h) = jobConfig.outputSize()
                    phase = if (batch)
                        "دفعة ${jobIndex + 1} من ${jobs.size}: ${job.label}، خلي التطبيق مفتوح..."
                    else "عم نرسم الفيديو ونخرجه، خلي التطبيق مفتوح..."
                    withContext(Dispatchers.Default) {
                        VideoRenderer.render(
                            jobPlan, pcm, outFile, w, h,
                            onProgress = { p ->
                                progress = 0.25f + 0.75f * ((jobIndex + p) / jobs.size)
                                notifyProgress(phase, progress)
                            },
                            isCancelled = { cancelFlag.get() },
                            fps = jobConfig.fps, bitrateMbps = jobConfig.bitrateMbps,
                            photoBitmap = photoBitmap
                        )
                    }
                    try {
                        VideoMeta.srtFile(outFile).writeText(SubtitleBuilder.srt(timeline))
                        val cover = withContext(Dispatchers.Default) {
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            BoardPainter().apply { this.photoBitmap = photoBitmap }
                                .draw(Canvas(bmp), w, h, jobPlan, 1.4)
                            bmp
                        }
                        FileOutputStream(VideoMeta.coverFile(outFile)).use {
                            cover.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                    } catch (e: Exception) {}
                    VideoStore.publishToMovies(context, outFile)
                    outputs.add(outFile)
                    refreshVideos()
                }
                phase = if (batch)
                    "خلصت الدفعة: ${outputs.size} فيديوهات (${jobs.joinToString("، ") { it.label }}) مع SRT وغلاف لكل واحد، بتلاقيهم بفيديوهاتي وبمجلد الأفلام."
                else "خلص الفيديو مع ترجمة SRT وغلاف، بتلاقيه بالمشغّل داخل التطبيق وبمجلد الأفلام."
                if (cleanupStats.isNotEmpty()) phase += " $cleanupStats"
                progress = 1f
                Toast.makeText(context, "خلص الإخراج", Toast.LENGTH_LONG).show()
                playerFile = outputs.firstOrNull()
            } catch (e: RenderCancelledException) {
                phase = "أُلغي الإخراج. فيك تعدّل وترجع تخرج وقت ما بدك."
            } catch (e: Exception) {
                errorText = "صار خطأ بالإخراج: ${e.message ?: e.javaClass.simpleName}. جرّب جودة أخف أو قصّر النص."
            } finally {
                rendering = false; setKeepScreenOn(false); clearNotification()
            }
        }
    }

    if (playerFile != null) {
        PlayerScreen(
            file = playerFile!!,
            onBack = { playerFile = null; refreshVideos() },
            onShare = { f -> try { context.startActivity(VideoStore.shareIntent(context, f)) } catch (e: Exception) {
                Toast.makeText(context, "تعذّرت المشاركة", Toast.LENGTH_LONG).show() } },
            onDelete = { f ->
                f.delete(); VideoMeta.srtFile(f).delete(); VideoMeta.coverFile(f).delete(); refreshVideos()
            },
            onOpenExternal = { f -> try { context.startActivity(VideoStore.playIntent(context, f)) } catch (e: Exception) {
                Toast.makeText(context, "ما في مشغّل فيديو خارجي على الهاتف", Toast.LENGTH_LONG).show() } }
        )
        return
    }

    Scaffold(
        topBar = {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("محرك الوثائقي العربي", fontWeight = FontWeight.Bold,
                    fontSize = 17.sp, modifier = Modifier.weight(1f))
                Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFFB020))
                    .padding(horizontal = 12.dp, vertical = 5.dp)) {
                    Text("الإصدار 2.2", color = Color(0xFF141414),
                        fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = screen == Screen.CREATE, onClick = { screen = Screen.CREATE },
                    icon = { Text("＋", fontSize = 20.sp) }, label = { Text("إنشاء") })
                NavigationBarItem(selected = screen == Screen.WING, onClick = { screen = Screen.WING },
                    icon = { Text("🏗️", fontSize = 18.sp) }, label = { Text("البناء") })
                NavigationBarItem(selected = screen == Screen.CGI, onClick = { screen = Screen.CGI },
                    icon = { Text("🎥", fontSize = 18.sp) }, label = { Text("CGI") })
                NavigationBarItem(selected = screen == Screen.CHARACTERS, onClick = { screen = Screen.CHARACTERS },
                    icon = { Text("🎭", fontSize = 18.sp) }, label = { Text("الشخصيات") })
                NavigationBarItem(selected = screen == Screen.SCENES, onClick = { screen = Screen.SCENES },
                    icon = { Text("☰", fontSize = 18.sp) }, label = { Text("المشاهد") })
                NavigationBarItem(selected = screen == Screen.VIDEOS, onClick = { refreshVideos(); screen = Screen.VIDEOS },
                    icon = { Text("▶", fontSize = 18.sp) }, label = { Text("فيديوهاتي") })
                NavigationBarItem(selected = screen == Screen.PROJECTS, onClick = { screen = Screen.PROJECTS },
                    icon = { Text("▦", fontSize = 18.sp) }, label = { Text("مشاريعي") })
                NavigationBarItem(selected = screen == Screen.HELP, onClick = { screen = Screen.HELP },
                    icon = { Text("؟", fontSize = 20.sp) }, label = { Text("الأوامر") })
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.background)) {
            when (screen) {
                Screen.CREATE -> CreateScreen(
                    command = command, onCommand = { command = it },
                    title = title, onTitle = { title = it },
                    script = script, onScript = { script = it },
                    parsedSummary = currentConfig().summaryArabic(),
                    accentArgb = parsed.accentArgb,
                    onTemplate = { tpl -> command = tpl.command; title = tpl.title; script = tpl.script; errorText = null },
                    voiceChecked = voiceChecked, arabicAvailable = arabicAvailable,
                    allVoices = allVoices, showAllVoices = showAllVoices, onShowAllVoices = { showAllVoices = it },
                    voiceLabel = { voiceEngine.voiceLabel(it) },
                    selectedVoiceName = selectedVoiceName, onSelectVoice = { selectedVoiceName = it },
                    favoriteVoices = favoriteVoices,
                    onToggleFavorite = { name ->
                        favoriteVoices = if (name in favoriteVoices) favoriteVoices - name else favoriteVoices + name
                    },
                    onTestVoice = { v -> voiceEngine.speakTest(v, rate, pitch) },
                    character = character,
                    onCharacter = { character = it; rate = it.rate; pitch = it.pitch },
                    rate = rate, onRate = { rate = it }, pitch = pitch, onPitch = { pitch = it },
                    narration = narration, onNarration = { narration = it },
                    importedAudioName = importedAudioName, onImportAudio = { audioPicker.launch(arrayOf("audio/*")) },
                    isRecording = isRecording, hasRecording = recordedFile?.exists() == true,
                    onRecordToggle = {
                        if (isRecording) {
                            recorder?.stop(); recorder = null; isRecording = false
                            narration = NarrationSource.RECORD
                            Toast.makeText(context, "انحفظ تسجيلك، اضغط إخراج الفيديو", Toast.LENGTH_LONG).show()
                        } else {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                val f = File(context.cacheDir, "recorded-voice.wav")
                                val rec = AudioImport.Recorder(f)
                                if (rec.start()) { recorder = rec; recordedFile = f; isRecording = true }
                                else errorText = "تعذّر بدء التسجيل."
                            } else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    musicName = musicName, onImportMusic = { musicPicker.launch(arrayOf("audio/*")) },
                    onClearMusic = { musicUri = null; musicName = "" },
                    musicVolume = musicVolume, onMusicVolume = { musicVolume = it },
                    duckMusic = duckMusic, onDuckMusic = { duckMusic = it },
                    photoName = photoName, onImportPhoto = { photoPicker.launch(arrayOf("image/*")) },
                    onClearPhoto = { photoBitmap = null; photoName = "" },
                    captionsOn = captionsOn, onCaptionsOn = { captionsOn = it },
                    quality1080 = quality1080, onQuality = { quality1080 = it; preset = null },
                    aspect = aspect, onAspect = { aspect = it; preset = null },
                    preset = preset,
                    onPreset = { p -> preset = p; if (p != null) { aspect = p.aspect; quality1080 = p.quality1080 } },
                    grade = grade, onGrade = { grade = it },
                    particles = particles, onParticles = { particles = it },
                    transition = transition, onTransition = { transition = it },
                    cameraStyle = cameraStyle, onCameraStyle = { cameraStyle = it },
                    musicMood = musicMood, onMusicMood = { musicMood = it },
                    sfxIntensity = sfxIntensity, onSfxIntensity = { sfxIntensity = it },
                    grain = grain, onGrain = { grain = it },
                    vignette = vignette, onVignette = { vignette = it },
                    lightLeak = lightLeak, onLightLeak = { lightLeak = it },
                    captionSize = captionSize, onCaptionSize = { captionSize = it },
                    captionPosition = captionPosition, onCaptionPosition = { captionPosition = it },
                    captionBackground = captionBackground, onCaptionBackground = { captionBackground = it },
                    pattern = pattern, onPattern = { pattern = it },
                    brandName = brandName, onBrandName = { brandName = it },
                    endCardText = endCardText, onEndCardText = { endCardText = it },
                    lowerThird = lowerThird, onLowerThird = { lowerThird = it },
                    watermark = watermark, onWatermark = { watermark = it },
                    fontKind = fontKind, onFontKind = { fontKind = it },
                    cleanupEnabled = cleanupEnabled, onCleanupEnabled = { cleanupEnabled = it },
                    cleanupThreshold = cleanupThreshold, onCleanupThreshold = { cleanupThreshold = it },
                    cleanupMaxGap = cleanupMaxGap, onCleanupMaxGap = { cleanupMaxGap = it },
                    cleanupStats = cleanupStats, onCleanupPreview = { previewCleanup() },
                    batchAspects = batchAspects,
                    onToggleBatchAspect = { a ->
                        batchAspects = if (a in batchAspects) batchAspects - a else batchAspects + a
                    },
                    onAiScript = { generated -> script = generated },
                    visualStyle = visualStyle, onVisualStyle = { visualStyle = it },
                    fxRain = fxRain, onFxRain = { fxRain = it },
                    fxShake = fxShake, onFxShake = { fxShake = it },
                    fxFlashBeat = fxFlashBeat, onFxFlashBeat = { fxFlashBeat = it },
                    beatSync = beatSync, onBeatSync = { beatSync = it },
                    manualBpm = manualBpm, onManualBpm = { manualBpm = it },
                    manualPhase = manualPhase, onManualPhase = { manualPhase = it },
                    beatInfo = beatInfo,
                    directorIdea = directorIdea, onDirectorIdea = { directorIdea = it },
                    directorSummary = directorSummary, onDirector = { applyDirector() },
                    rendering = rendering, progress = progress, phase = phase, errorText = errorText,
                    onPreview = { buildPreview() },
                    onRender = { startRender(false) },
                    onBatchRender = { startRender(true) },
                    onCancel = { cancelFlag.set(true) },
                    onOpenWing = { screen = Screen.WING },
                    onOpenCgi = { screen = Screen.CGI }
                )
                Screen.CGI -> CgiWingScreen(
                    onExit = { screen = Screen.CREATE },
                    onRendered = { file -> refreshVideos(); playerFile = file },
                    setKeepScreenOn = setKeepScreenOn,
                    notifyProgress = notifyProgress,
                    clearNotification = clearNotification
                )
                Screen.WING -> CodeBuildWingScreen(
                    onExit = { screen = Screen.CREATE },
                    onRendered = { file -> refreshVideos(); playerFile = file },
                    setKeepScreenOn = setKeepScreenOn,
                    notifyProgress = notifyProgress,
                    clearNotification = clearNotification
                )
                Screen.CHARACTERS -> CharacterStudioScreen(
                    voiceEngine = voiceEngine,
                    selectedVoice = selectedVoice,
                    onExit = { screen = Screen.CREATE },
                    onRendered = { file -> refreshVideos(); playerFile = file },
                    setKeepScreenOn = setKeepScreenOn,
                    notifyProgress = notifyProgress,
                    clearNotification = clearNotification
                )
                Screen.SCENES -> ScenesScreen(
                    scenes = scenes,
                    onChange = { setScenes(it) },
                    onPreview = { buildPreview() },
                    onCreate = { screen = Screen.CREATE }
                )
                Screen.VIDEOS -> VideosScreen(
                    videos = videos,
                    onPlay = { f -> playerFile = f },
                    onShare = { f -> try { context.startActivity(VideoStore.shareIntent(context, f)) } catch (e: Exception) {
                        Toast.makeText(context, "تعذّرت المشاركة", Toast.LENGTH_LONG).show() } },
                    onDelete = { f ->
                        f.delete(); VideoMeta.srtFile(f).delete(); VideoMeta.coverFile(f).delete(); refreshVideos()
                    },
                    onCreate = { screen = Screen.CREATE }
                )
                Screen.PROJECTS -> ProjectsScreen(
                    projects = projects, projectName = projectName, onProjectName = { projectName = it },
                    onSave = {
                        val name = projectName.ifBlank { title.ifBlank { "مشروع وثائقي" } }
                        val data = ProjectData(name, command, title, script, settingsString(), System.currentTimeMillis())
                        saveProjects(projects.filter { it.name != name } + data)
                        projectName = ""
                        Toast.makeText(context, "انحفظ المشروع «$name»", Toast.LENGTH_LONG).show()
                    },
                    onLoad = { p ->
                        command = p.command; title = p.title; script = p.script
                        applySettings(p.settings); screen = Screen.CREATE
                        Toast.makeText(context, "انفتح مشروع «${p.name}»", Toast.LENGTH_SHORT).show()
                    },
                    onDuplicate = { p ->
                        saveProjects(projects + p.copy(name = p.name + " نسخة", updatedAt = System.currentTimeMillis()))
                    },
                    onDelete = { p -> saveProjects(projects.filter { it != p }) }
                )
                Screen.HELP -> HelpScreen(onExample = { cmd -> command = cmd; screen = Screen.CREATE })
            }
        }
    }

    if (previewBitmap != null) {
        AlertDialog(
            onDismissRequest = { previewBitmap = null },
            title = { Text("معاينة لقطات قبل الإخراج") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Image(
                        bitmap = previewBitmap!!.asImageBitmap(), contentDescription = "معاينة",
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.FillWidth
                    )
                    Text("هيدي لقطات المشاهد قبل الإخراج الكامل. إذا الشكل عجبك، أغلق واضغط إخراج الفيديو.", fontSize = 13.sp)
                }
            },
            confirmButton = { TextButton(onClick = { previewBitmap = null }) { Text("تمام") } }
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChipRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) {
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateScreen(
    command: String, onCommand: (String) -> Unit,
    title: String, onTitle: (String) -> Unit,
    script: String, onScript: (String) -> Unit,
    parsedSummary: String, accentArgb: Int,
    onTemplate: (AppTemplate) -> Unit,
    voiceChecked: Boolean, arabicAvailable: Boolean,
    allVoices: List<Voice>, showAllVoices: Boolean, onShowAllVoices: (Boolean) -> Unit,
    voiceLabel: (Voice) -> String,
    selectedVoiceName: String, onSelectVoice: (String) -> Unit,
    favoriteVoices: Set<String>, onToggleFavorite: (String) -> Unit,
    onTestVoice: (Voice?) -> Unit,
    character: VoiceCharacter, onCharacter: (VoiceCharacter) -> Unit,
    rate: Float, onRate: (Float) -> Unit, pitch: Float, onPitch: (Float) -> Unit,
    narration: NarrationSource, onNarration: (NarrationSource) -> Unit,
    importedAudioName: String, onImportAudio: () -> Unit,
    isRecording: Boolean, hasRecording: Boolean, onRecordToggle: () -> Unit,
    musicName: String, onImportMusic: () -> Unit, onClearMusic: () -> Unit,
    musicVolume: Float, onMusicVolume: (Float) -> Unit,
    duckMusic: Boolean, onDuckMusic: (Boolean) -> Unit,
    photoName: String, onImportPhoto: () -> Unit, onClearPhoto: () -> Unit,
    captionsOn: Boolean, onCaptionsOn: (Boolean) -> Unit,
    quality1080: Boolean, onQuality: (Boolean) -> Unit,
    aspect: AspectKind, onAspect: (AspectKind) -> Unit,
    preset: ExportPreset?, onPreset: (ExportPreset?) -> Unit,
    grade: ColorGrade, onGrade: (ColorGrade) -> Unit,
    particles: ParticleKind, onParticles: (ParticleKind) -> Unit,
    transition: TransitionKind, onTransition: (TransitionKind) -> Unit,
    cameraStyle: CameraStyle, onCameraStyle: (CameraStyle) -> Unit,
    musicMood: MusicMood, onMusicMood: (MusicMood) -> Unit,
    sfxIntensity: Float, onSfxIntensity: (Float) -> Unit,
    grain: Float, onGrain: (Float) -> Unit,
    vignette: Float, onVignette: (Float) -> Unit,
    lightLeak: Boolean, onLightLeak: (Boolean) -> Unit,
    captionSize: CaptionSize, onCaptionSize: (CaptionSize) -> Unit,
    captionPosition: CaptionPosition, onCaptionPosition: (CaptionPosition) -> Unit,
    captionBackground: Boolean, onCaptionBackground: (Boolean) -> Unit,
    pattern: BackgroundPattern, onPattern: (BackgroundPattern) -> Unit,
    brandName: String, onBrandName: (String) -> Unit,
    endCardText: String, onEndCardText: (String) -> Unit,
    lowerThird: String, onLowerThird: (String) -> Unit,
    watermark: String, onWatermark: (String) -> Unit,
    fontKind: FontKind, onFontKind: (FontKind) -> Unit,
    cleanupEnabled: Boolean, onCleanupEnabled: (Boolean) -> Unit,
    cleanupThreshold: Float, onCleanupThreshold: (Float) -> Unit,
    cleanupMaxGap: Float, onCleanupMaxGap: (Float) -> Unit,
    cleanupStats: String, onCleanupPreview: () -> Unit,
    batchAspects: Set<AspectKind>, onToggleBatchAspect: (AspectKind) -> Unit,
    onAiScript: (String) -> Unit,
    visualStyle: VisualStyleKind, onVisualStyle: (VisualStyleKind) -> Unit,
    fxRain: Boolean, onFxRain: (Boolean) -> Unit,
    fxShake: Float, onFxShake: (Float) -> Unit,
    fxFlashBeat: Boolean, onFxFlashBeat: (Boolean) -> Unit,
    beatSync: Boolean, onBeatSync: (Boolean) -> Unit,
    manualBpm: Float, onManualBpm: (Float) -> Unit,
    manualPhase: Float, onManualPhase: (Float) -> Unit,
    beatInfo: String,
    directorIdea: String, onDirectorIdea: (String) -> Unit,
    directorSummary: String, onDirector: () -> Unit,
    rendering: Boolean, progress: Float, phase: String, errorText: String?,
    onPreview: () -> Unit, onRender: () -> Unit, onBatchRender: () -> Unit, onCancel: () -> Unit,
    onOpenWing: () -> Unit, onOpenCgi: () -> Unit
) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("محرك الوثائقي العربي", fontSize = 28.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFFB020))
                .padding(horizontal = 12.dp, vertical = 5.dp)) {
                Text("الإصدار 2.2", color = Color(0xFF141414), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
        Text(
            "الإصدار 2.2: قفزة واقعية «🎥 جناح CGI» — الحدّاد طبقات " +
                "مخبوزة من مشهدنا الأصلي Blender نفسه (61 وضعية " +
                "متزامنة الضربات والصوت والشرر)، وباقي المشاهد " +
                "إضاءة متعددة المصادر وظل تلامس وضباب عمق أعمق، " +
                "وثلاثة أوضاع: معاينة سريعة 720×1280، وجودة عالية " +
                "1080×1920، وجودة قصوى 1440×2560 أبطأ بالخلفية مع " +
                "تقدير زمن. أقرب بكثير للأصلي، ومش رندر Blender " +
                "حيّ ومش فوتوغرافي. وجناح البناء بالكود ومهارات " +
                "الفيديو والمؤثرات بعدها موجودة متل ما هي.",
            color = Color(0xFFA8B2CD), fontSize = 15.sp
        )
        Button(onClick = onOpenCgi, modifier = Modifier.fillMaxWidth()) {
            Text("🎥 جناح CGI — مشاهد بالوصف", fontSize = 18.sp)
        }
        Text(
            "مشاهد 3D فورية من سطر وصف واحد: حدّاد وبحر وجبل ومدينة وغابة " +
                "وصحراء وسماء وقلعة، بشخصيات ثابتة وحركة حقيقية وكاميرا ووقت " +
                "وطقس وصوت مصنّع متزامن. " + CgiWing.HONEST_AR,
            color = Color(0xFFA8B2CD), fontSize = 14.sp
        )
        Button(onClick = onOpenWing, modifier = Modifier.fillMaxWidth()) {
            Text("🏗️ جناح البناء بالكود — ابنِ فيلماً مرسوماً بالكود", fontSize = 17.sp)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (tpl in Templates.all) FilterChip(selected = false, onClick = { onTemplate(tpl) }, label = { Text(tpl.name) })
        }
        OutlinedTextField(
            value = command, onValueChange = onCommand, label = { Text("اكتب أمرك هنا") },
            placeholder = { Text("مثال: وثائقي تاريخي، ريلز، تدرج سينمائي، شرر، صوت وثائقي عميق، مؤثرات أكثر") },
            modifier = Modifier.fillMaxWidth(), minLines = 2
        )
        OutlinedTextField(value = title, onValueChange = onTitle, label = { Text("عنوان الفيديو") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(
            value = script, onValueChange = onScript,
            label = { Text("نص التعليق الصوتي، جملة بكل سطر") },
            placeholder = { Text("كل جملة بتصير مشهد، والختم والتظليل بيهبطوا على الكلمة المنطوقة.") },
            modifier = Modifier.fillMaxWidth(), minLines = 6
        )
        SectionCard("فهمت من أمرك") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(18.dp).background(Color(accentArgb), CircleShape))
                Spacer(Modifier.size(8.dp))
                Text(parsedSummary, fontSize = 15.sp)
            }
            Text(
                "المحرك بيرتّب وبيرسم وبيعلّق، بس ما بيخترع حقائق: النص اللي بتكتبه هو اللي بينقال.",
                color = Color(0xFFA8B2CD), fontSize = 13.sp
            )
            OutlinedButton(onClick = onPreview, modifier = Modifier.fillMaxWidth()) {
                Text("معاينة لقطات قبل الإخراج")
            }
        }

        SectionCard("🎬 مهارات الفيديو والمؤثرات") {
            Text("أسلوب الفيديو", fontWeight = FontWeight.Bold)
            ChipRow(VisualStyleKind.values().map { it to it.label }, visualStyle, onVisualStyle)
            Text(visualStyle.desc, color = Color(0xFFA8B2CD), fontSize = 13.sp)
            Text("🎩 قالب المخرج: فكرة وحدة ← حزمة كاملة ومشروع فيلم", fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = directorIdea, onValueChange = onDirectorIdea,
                label = { Text("فكرتك بجملة وحدة") },
                placeholder = { Text("مثال: إعلان لديوان، 16 ثانية، زجاج متحرّك") },
                modifier = Modifier.fillMaxWidth(), minLines = 2
            )
            Button(onClick = onDirector, modifier = Modifier.fillMaxWidth()) {
                Text("ابنِ حزمة المخرج وحوّلها لفيلم")
            }
            if (directorSummary.isNotEmpty()) Text(directorSummary, fontSize = 13.sp)
            Text("🥁 شبكة الإيقاع والقصّ على الضربات", fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("قصّات ومؤثرات على الضربات", modifier = Modifier.weight(1f))
                Switch(checked = beatSync, onCheckedChange = onBeatSync)
            }
            Text(
                "إذا استوردت موسيقى، منقيس شبكتها قبل الإخراج ومنعرض الأرقام. الكاشف مختبر على موسيقى مصنّعة، والموسيقى المعقدة ممكن تحتاج ضبطاً يدوياً بالمنزلقين.",
                color = Color(0xFFA8B2CD), fontSize = 13.sp
            )
            Text("الإيقاع اليدوي: ${manualBpm.toInt()} نبضة بالدقيقة")
            Slider(value = manualBpm, onValueChange = onManualBpm, valueRange = 60f..180f)
            Text("طور أول ضربة: ${String.format("%.2f", manualPhase)} ثانية")
            Slider(value = manualPhase, onValueChange = onManualPhase, valueRange = 0f..1f)
            if (beatInfo.isNotEmpty()) Text(beatInfo, fontSize = 13.sp, color = Color(0xFFFFD54F))
            Text("✨ مؤثرات موحّدة، معاينة فورية بزر المعاينة فوق", fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("مطر", modifier = Modifier.weight(1f))
                Switch(checked = fxRain, onCheckedChange = onFxRain)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("وميض على الضربة", modifier = Modifier.weight(1f))
                Switch(checked = fxFlashBeat, onCheckedChange = onFxFlashBeat)
            }
            Text("اهتزاز الشاشة: ${(fxShake * 100).toInt()}%")
            Slider(value = fxShake, onValueChange = onFxShake, valueRange = 0f..1f)
            Text(
                FxCatalog.items.joinToString("، ") { it.name },
                color = Color(0xFFA8B2CD), fontSize = 12.sp
            )
            OutlinedButton(onClick = onPreview, modifier = Modifier.fillMaxWidth()) {
                Text("معاينة الأسلوب والمؤثرات هلّق")
            }
        }

        SectionCard("التعليق الصوتي والأصوات") {
            ChipRow(NarrationSource.values().map { it to it.label }, narration, onNarration)
            when (narration) {
                NarrationSource.TTS -> {
                    when {
                        !voiceChecked -> Text("عم نفحص أصوات هاتفك...", color = Color(0xFFA8B2CD))
                        allVoices.isEmpty() -> Text("ما لقينا محرك صوت على هاتفك. استورد أو سجّل صوتك، أو ثبّت Google TTS.", color = Color(0xFFFF8A80))
                        else -> {
                            if (!arabicAvailable) Text(
                                "ما في صوت عربي جاهز. نزّل العربية من إعدادات الصوت، أو اختر صوتاً آخر/استيراد/تسجيل.",
                                color = Color(0xFFFF8A80), fontSize = 14.sp
                            )
                            Text(
                                "الأصوات المتوفرة على هاتفك: ${allVoices.size}، منها عربية ${allVoices.count { it.locale?.language == "ar" }}. صراحة: أصوات الهاتف، مو Gemini الشامي.",
                                color = Color(0xFFA8B2CD), fontSize = 13.sp
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("إظهار كل اللغات")
                                Switch(checked = showAllVoices, onCheckedChange = onShowAllVoices)
                            }
                            val shown = allVoices.filter { showAllVoices || it.locale?.language == "ar" || it.name in favoriteVoices }
                                .sortedByDescending { it.name in favoriteVoices }
                            FilterChip(
                                selected = selectedVoiceName.isEmpty(),
                                onClick = { onSelectVoice("") },
                                label = { Text("الصوت الافتراضي للهاتف") }
                            )
                            for (voice in shown.take(40)) {
                                Row(
                                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilterChip(
                                        selected = selectedVoiceName == voice.name,
                                        onClick = { onSelectVoice(voice.name) },
                                        label = { Text(voiceLabel(voice), fontSize = 12.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    TextButton(onClick = { onTestVoice(voice) }) { Text("جرّب") }
                                    TextButton(onClick = { onToggleFavorite(voice.name) }) {
                                        Text(if (voice.name in favoriteVoices) "★" else "☆", fontSize = 20.sp)
                                    }
                                }
                            }
                            if (shown.size > 40) Text("وعرضنا أول 40 صوتاً، فعّل المفضلة لتثبيت أصواتك فوق.", color = Color(0xFFA8B2CD), fontSize = 12.sp)
                        }
                    }
                    Text("شخصية الصوت", fontWeight = FontWeight.Bold)
                    ChipRow(VoiceCharacter.values().map { it to it.label }, character, onCharacter)
                    Text("سرعة الصوت: ${String.format("%.2f", rate)}")
                    Slider(value = rate, onValueChange = onRate, valueRange = 0.6f..1.5f)
                    Text("طبقة الصوت: ${String.format("%.2f", pitch)}")
                    Slider(value = pitch, onValueChange = onPitch, valueRange = 0.6f..1.5f)
                    OutlinedButton(onClick = { onTestVoice(allVoices.firstOrNull { it.name == selectedVoiceName }) }) {
                        Text("جرّب الصوت المختار")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            try { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
                            catch (e: Exception) { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                        }) { Text("إعدادات الصوت") }
                        OutlinedButton(onClick = {
                            try { context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }
                            catch (e: Exception) { Toast.makeText(context, "افتح إعدادات الصوت يدوياً", Toast.LENGTH_LONG).show() }
                        }) { Text("تنزيل أصوات أكثر") }
                    }
                }
                NarrationSource.IMPORT -> {
                    Text("استورد تعليقك الجاهز MP3/WAV/M4A، وبينوزّع على المشاهد حسب طول الجمل.", color = Color(0xFFA8B2CD), fontSize = 13.sp)
                    if (importedAudioName.isNotEmpty()) Text("الملف: $importedAudioName")
                    OutlinedButton(onClick = onImportAudio) { Text("اختر ملف التعليق") }
                }
                NarrationSource.RECORD -> {
                    Text("سجّل صوتك بنفسك واقرأ النص، وبعدها أخرج الفيديو.", color = Color(0xFFA8B2CD), fontSize = 13.sp)
                    Button(onClick = onRecordToggle) {
                        Text(if (isRecording) "إيقاف التسجيل" else if (hasRecording) "سجّل من جديد" else "ابدأ التسجيل")
                    }
                    if (isRecording) Text("عم نسجّل... اقرأ النص على مهلك.", color = Color(0xFFFF8A80))
                    else if (hasRecording) Text("عندك تسجيل جاهز.")
                }
                NarrationSource.NONE -> Text("إخراج بلا تعليق: ترجمة وموسيقى ومؤثرات بس.", color = Color(0xFFA8B2CD))
            }
            Spacer(Modifier.height(2.dp))
            Text("موسيقى خلفية مستوردة (اختياري)", fontWeight = FontWeight.Bold)
            if (musicName.isNotEmpty()) {
                Text("الموسيقى: $musicName")
                Text("حجم الموسيقى: ${(musicVolume * 100).toInt()}%")
                Slider(value = musicVolume, onValueChange = onMusicVolume, valueRange = 0f..0.9f)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("اخفض الموسيقى وقت التعليق")
                    Switch(checked = duckMusic, onCheckedChange = onDuckMusic)
                }
                OutlinedButton(onClick = onClearMusic) { Text("شيل الموسيقى المستوردة") }
            } else {
                OutlinedButton(onClick = onImportMusic) { Text("استورد موسيقى من هاتفك") }
                Text("تأكد إنها موسيقى إلك حق تستعملها تجارياً.", color = Color(0xFFA8B2CD), fontSize = 12.sp)
            }
        }

        SectionCard("المؤثرات البصرية والصوتية") {
            Text("التدرج اللوني"); ChipRow(ColorGrade.values().map { it to it.label }, grade, onGrade)
            Text("الجسيمات"); ChipRow(ParticleKind.values().map { it to it.label }, particles, onParticles)
            Text("الانتقال بين المشاهد"); ChipRow(TransitionKind.values().map { it to it.label }, transition, onTransition)
            Text("حركة الكاميرا"); ChipRow(CameraStyle.values().map { it to it.label }, cameraStyle, onCameraStyle)
            Text("جو الموسيقى المصنّعة"); ChipRow(MusicMood.values().map { it to it.label }, musicMood, onMusicMood)
            Text("خلفية اللوح"); ChipRow(BackgroundPattern.values().map { it to it.label }, pattern, onPattern)
            Text("شدة المؤثرات الصوتية: ${String.format("%.2f", sfxIntensity)}")
            Slider(value = sfxIntensity, onValueChange = onSfxIntensity, valueRange = 0f..2f)
            Text("حبيبات الفيلم: ${(grain * 100).toInt()}%")
            Slider(value = grain, onValueChange = onGrain, valueRange = 0f..1f)
            Text("تعتيم الحواف: ${(vignette * 100).toInt()}%")
            Slider(value = vignette, onValueChange = onVignette, valueRange = 0f..1.2f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("تسرب ضوء ذهبي")
                Switch(checked = lightLeak, onCheckedChange = onLightLeak)
            }
            Spacer(Modifier.height(2.dp))
            Text("صورة خاصة داخل الفيديو", fontWeight = FontWeight.Bold)
            if (photoName.isNotEmpty()) {
                Text("الصورة: $photoName")
                OutlinedButton(onClick = onClearPhoto) { Text("شيل الصورة") }
            } else OutlinedButton(onClick = onImportPhoto) { Text("استورد صورة من هاتفك") }
            Text("استعمل صورتك أو صورة مرخّصة لك، وبتظهر بإطار أرشيفي مع حركة Ken Burns.", color = Color(0xFFA8B2CD), fontSize = 12.sp)
        }

        SectionCard("الترجمة والتصدير الاحترافي") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("ترجمة كلمة كلمة")
                Switch(checked = captionsOn, onCheckedChange = onCaptionsOn)
            }
            if (captionsOn) {
                Text("حجم الترجمة"); ChipRow(CaptionSize.values().map { it to it.label }, captionSize, onCaptionSize)
                Text("موضع الترجمة"); ChipRow(CaptionPosition.values().map { it to it.label }, captionPosition, onCaptionPosition)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("خلفية للترجمة")
                    Switch(checked = captionBackground, onCheckedChange = onCaptionBackground)
                }
            }
            Text("إعداد تصدير جاهز")
            ChipRow(
                listOf<Pair<ExportPreset?, String>>(null to "يدوي") + ExportPreset.values().map { it to it.label },
                preset, onPreset
            )
            Text("المقاس")
            ChipRow(AspectKind.values().map { it to "${it.label} ${it.ratioLabel}" }, aspect, onAspect)
            Text("الجودة")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !quality1080, onClick = { onQuality(false) }, label = { Text("720 خفيفة وسريعة") })
                FilterChip(selected = quality1080, onClick = { onQuality(true) }, label = { Text("1080 عالية") })
            }
            Text("مع كل فيديو بيطلع ملف ترجمة SRT وغلاف PNG جنبه، وبيتشاركوا من المشغّل.", color = Color(0xFFA8B2CD), fontSize = 13.sp)
        }

        SectionCard("الخط العربي") {
            ChipRow(FontKind.values().map { it to it.label }, fontKind, onFontKind)
            AndroidView(
                factory = { ctx -> TextView(ctx).apply { textSize = 24f; setTextColor(0xFFF2F5FA.toInt()) } },
                update = { tv ->
                    tv.typeface = Fonts.typeface(fontKind)
                    tv.text = "عنوان تجريبي: اليوم اللي غلبت فيه الآلة بطل العالم 1997"
                },
                modifier = Modifier.fillMaxWidth()
            )
            Text("خطوط Noto عربية مرخّصة OFL ومدمجة بالتطبيق، وبتتطبق على العنوان والمشاهد والترجمة. فيك تطلبها بالأمر: خط كوفي، خط نسخ، خط سانس.", color = Color(0xFFA8B2CD), fontSize = 12.sp)
        }

        SectionCard("تنقية الصوت وقصّ الصمت") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("فعّل التنقية وقت الإخراج")
                Switch(checked = cleanupEnabled, onCheckedChange = onCleanupEnabled)
            }
            Text("حساسية الصمت: ${String.format("%.3f", cleanupThreshold)}، أعلى يعني قصّ أكثر")
            Slider(value = cleanupThreshold, onValueChange = onCleanupThreshold, valueRange = 0.004f..0.05f)
            Text("أطول صمت بيضل بين الجمل: ${String.format("%.2f", cleanupMaxGap)} ثانية")
            Slider(value = cleanupMaxGap, onValueChange = onCleanupMaxGap, valueRange = 0.15f..1.2f)
            OutlinedButton(onClick = onCleanupPreview, modifier = Modifier.fillMaxWidth()) {
                Text("معاينة التنقية بصوتي المستورد أو المسجّل")
            }
            if (cleanupStats.isNotEmpty()) Text(cleanupStats, color = Color(0xFFA8B2CD), fontSize = 13.sp)
            Text("تنقية خفيفة: قصّ صمت، خفض ضجيج وهدير، رفع مستوى وضغط ناعم. مو تنقية استوديو ذكية: الصدى والضجيج القوي بيضلوا.", color = Color(0xFFA8B2CD), fontSize = 12.sp)
        }

        SectionCard("تصدير دفعات متعدد المقاسات") {
            Text("اختر المقاسات، وبيخرج نفس المشروع بكل مقاس ورا بعضه مع SRT وغلاف لكل فيديو.", color = Color(0xFFA8B2CD), fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in AspectKind.values()) {
                    FilterChip(
                        selected = a in batchAspects,
                        onClick = { onToggleBatchAspect(a) },
                        label = { Text("${a.label} ${a.ratioLabel}") }
                    )
                }
            }
            if (!rendering) {
                OutlinedButton(
                    onClick = onBatchRender, modifier = Modifier.fillMaxWidth().height(54.dp),
                    enabled = batchAspects.isNotEmpty()
                ) {
                    Text(
                        if (batchAspects.isEmpty()) "اختر مقاساً واحداً على الأقل للدفعة"
                        else "إخراج دفعة: ${batchAspects.size} مقاسات",
                        fontSize = 17.sp, fontWeight = FontWeight.Bold
                    )
                }
            }
            Text("الدفعة بتاخد وقت أطول، بلّش بجودة 720. فيك تلغي بين المقاسات بزر الإلغاء.", color = Color(0xFFA8B2CD), fontSize = 12.sp)
        }

        AiByokSection(currentScript = script, onAiScript = onAiScript)

        SectionCard("هوية القناة") {
            OutlinedTextField(value = brandName, onValueChange = onBrandName, label = { Text("اسم القناة ببطاقة النهاية") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(value = endCardText, onValueChange = onEndCardText, label = { Text("نص بطاقة النهاية") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(value = lowerThird, onValueChange = onLowerThird, label = { Text("شريط اسم سفلي، اختياري") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(value = watermark, onValueChange = onWatermark, label = { Text("علامة مائية نصية، اختيارية") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
        }

        if (errorText != null) Text(errorText, color = Color(0xFFFF8A80), fontSize = 15.sp)
        if (rendering) {
            LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth())
            Text(phase, color = Color(0xFFA8B2CD))
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("إلغاء الإخراج") }
        } else {
            if (phase.isNotEmpty()) Text(phase, color = Color(0xFFA8B2CD))
            Button(
                onClick = onRender,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(16.dp)
            ) { Text("إخراج الفيديو", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun VideosScreen(
    videos: List<File>, onPlay: (File) -> Unit, onShare: (File) -> Unit,
    onDelete: (File) -> Unit, onCreate: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("فيديوهاتي", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("اضغط تشغيل وبيفتح بالمشغّل داخل التطبيق.", color = Color(0xFFA8B2CD), fontSize = 13.sp)
        if (videos.isEmpty()) {
            Text("لسا ما في فيديوهات. روح على إنشاء، اكتب أمرك، واضغط إخراج الفيديو.", color = Color(0xFFA8B2CD))
            Button(onClick = onCreate) { Text("إنشاء أول فيديو") }
        }
        for (file in videos) {
            val thumb by produceState<Bitmap?>(initialValue = null, file) {
                value = withContext(Dispatchers.IO) { VideoMeta.thumbnail(file) }
            }
            val dur by produceState(initialValue = 0L, file) {
                value = withContext(Dispatchers.IO) { VideoMeta.durationMs(file) }
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier.size(width = 84.dp, height = 120.dp)
                            .clip(RoundedCornerShape(12.dp)).background(Color(0xFF050A14))
                            .clickable { onPlay(file) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (thumb != null) Image(
                            bitmap = thumb!!.asImageBitmap(), contentDescription = "مصغرة",
                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                        )
                        Text("▶", color = Color.White, fontSize = 30.sp)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(file.nameWithoutExtension, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            "${VideoStore.sizeLabel(file)} • ${VideoStore.dateLabel(file)}" +
                                if (dur > 0) " • ${VideoMeta.durationLabel(dur)}" else "",
                            color = Color(0xFFA8B2CD), fontSize = 13.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onPlay(file) }) { Text("تشغيل") }
                            OutlinedButton(onClick = { onShare(file) }) { Text("مشاركة") }
                            OutlinedButton(onClick = { onDelete(file) }) { Text("حذف") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectsScreen(
    projects: List<ProjectData>, projectName: String, onProjectName: (String) -> Unit,
    onSave: () -> Unit, onLoad: (ProjectData) -> Unit,
    onDuplicate: (ProjectData) -> Unit, onDelete: (ProjectData) -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("مشاريعي", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("احفظ الأمر والنص والإعدادات باسم، وارجع افتحها أو انسخها وقت ما بدك.", color = Color(0xFFA8B2CD))
        OutlinedTextField(
            value = projectName, onValueChange = onProjectName,
            label = { Text("اسم المشروع، فاضي يعني عنوان الفيديو") },
            modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        Button(onClick = onSave, modifier = Modifier.fillMaxWidth()) { Text("حفظ المشروع الحالي") }
        if (projects.isEmpty()) Text("لسا ما في مشاريع محفوظة.", color = Color(0xFFA8B2CD))
        for (project in projects) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(project.name, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(project.title, color = Color(0xFFA8B2CD), fontSize = 13.sp)
                    Text(project.command, color = Color(0xFFA8B2CD), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onLoad(project) }) { Text("افتح") }
                        OutlinedButton(onClick = { onDuplicate(project) }) { Text("انسخ") }
                        OutlinedButton(onClick = { onDelete(project) }) { Text("حذف") }
                    }
                }
            }
        }
    }
}

@Composable
private fun HelpScreen(onExample: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("كيف تعطيه أوامر؟", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(
            "اكتب أمرك بجملة عادية وهو بيفهم: النوع، العنوان، اللون، الختم، الرقم، المدة، " +
                "المقاس (عمودي/مربع/أفقي)، إعداد المنصة (ريلز/تيك توك/يوتيوب/شورتس/فايفر)، " +
                "التدرج (سينمائي/دافئ/بارد/ذهبي/أبيض وأسود/حيوي)، الجسيمات (غبار/شرر/نجوم/ثلج)، " +
                "الانتقال (تلاشي/انزلاق/تكبير/وميض)، الكاميرا (دفع للداخل/سحب للخارج/ثبات حي)، " +
                "الموسيقى (حماسية/هادئة/تقنية/قصصية/بلا موسيقى)، شخصية الصوت " +
                "(وثائقي عميق/أخباري/حماسي/هادئ/قصصي/سريع للريلز)، مؤثرات أكثر أو خفيفة، " +
                "حجم الترجمة وموضعها، والجودة، والخط (خط كوفي/خط نسخ/خط سانس)، " +
                "وتنقية الصوت (نظّف الصوت/قص الصمت/صوت خام)، وكل المقاسات للدفعات.\n\n" +
                "نص التعليق جملة بكل سطر. الأصوات من هاتفك كلها معروضة عربي أولاً، " +
                "وفيك تستورد تعليقاً أو تسجّل صوتك أو تستورد موسيقى وصورة خاصة.",
            fontSize = 15.sp
        )
        Text("أمثلة جاهزة، اضغط وحدة وبتتعبّى لحالها:", fontWeight = FontWeight.Bold)
        for ((label, cmd) in Templates.commandExamples) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(label, fontWeight = FontWeight.Bold)
                    Text(cmd, color = Color(0xFFA8B2CD), fontSize = 13.sp)
                    OutlinedButton(onClick = { onExample(cmd) }) { Text("استعمل هالأمر") }
                }
            }
        }
        Text("المشاهد والتنقية والدفعات", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(
            "تبويب المشاهد بيقسّم نصك لمشاهد: عدّل كل مشهد، حرّكه فوق وتحت، انسخه، اقسمه، ادمجه، " +
                "احذفه، حدّد وقفة بعده وانتقاله وكاميرته، وكل شي بينحفظ بالمشروع. " +
                "تنقية الصوت بتقصّ الصمت وبتخفف الضجيج لصوتك المستورد أو المسجّل مع معاينة قبل الإخراج. " +
                "وتصدير الدفعات بيخرج عمودي ومربع وأفقي ورا بعضهم مع SRT وغلاف لكل واحد.",
            fontSize = 15.sp
        )
        Text("المشغّل والمشاريع", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(
            "فيديوهاتي فيها مصغرات ومدد، والتشغيل داخل التطبيق مع تقديم وسرعة وتكرار وكتم وملء شاشة واستئناف. " +
                "مشاريعي بتحفظ الأمر والنص والإعدادات. ومع كل فيديو بيطلع SRT وغلاف PNG.",
            fontSize = 15.sp
        )
        Text("الشغل بالخلفية والبطارية", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(
            "الإخراج والدفعات وتنزيل نموذج القص بيشتغلوا بالخلفية بخدمة أمامية وإشعار، " +
                "ففيك تطلع من التطبيق أو تقفل تلفونك والشغل بيكمّل. إذا تلفونك بيقتل " +
                "التطبيقات بقوة لتوفير البطارية، اسمح للمحرك بالعمل دون قيود: " +
                "إعدادات الهاتف ← التطبيقات ← محرك الوثائقي العربي ← البطارية ← دون قيود.",
            fontSize = 15.sp
        )
        val helpContext = LocalContext.current
        OutlinedButton(onClick = {
            try {
                helpContext.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e: Exception) {
                try {
                    helpContext.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + helpContext.packageName)))
                } catch (e2: Exception) {}
            }
        }) { Text("افتح إعدادات البطارية") }
        Text("قص الخلفية الذكي", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(
            "بقسم الشخصيات ← ضع شخصيتك، القص الذكي بالذكاء الاصطناعي بيشتغل على تلفونك. " +
                "أول مرة ممكن ينزّل النموذج عبر خدمات Google (إنترنت مرة واحدة)، وبعدها دون إنترنت. " +
                "عدّل الحساسية وتنعيم الحواف وقص/توسيع الحواف، وشوف النتيجة على مربعات شفافة " +
                "أو خلفية خضراء، وصلّح أي بقايا بالفرشاة مع تراجع وإعادة.",
            fontSize = 15.sp
        )
        Text("حدود صريحة وخطوات جاية", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(
            "الأصوات السحابية الطبيعية واستنساخ الصوت ووسائط المخزون بتحتاج اشتراكاً مدفوعاً، " +
                "فهي خارطة طريق لاحقة مو وعد مجاني. كتابة السكربت والترجمة بمفتاحك أنت صارت اختيارية " +
                "بقسم الذكاء بمفتاحي، والمحرك الأساسي بيشتغل دون إنترنت وما بيخترع حقائق.",
            fontSize = 15.sp
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScenesScreen(
    scenes: List<SceneItem>,
    onChange: (List<SceneItem>) -> Unit,
    onPreview: () -> Unit,
    onCreate: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("المشاهد", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(
            "نصك مقسّم مشاهد. عدّل كل مشهد وحرّكه وانسخه واقسمه وادمجه، " +
                "وحدّد وقفة وانتقال وكاميرا لكل مشهد. كل تعديل بينعكس على نص التعليق وبينحفظ بالمشروع.",
            color = Color(0xFFA8B2CD), fontSize = 14.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onChange(SceneEditor.add(scenes)) }) { Text("＋ مشهد") }
            OutlinedButton(onClick = onPreview) { Text("معاينة لقطات") }
            OutlinedButton(onClick = onCreate) { Text("رجوع للإنشاء") }
        }
        if (scenes.isEmpty()) Text("لسا ما في مشاهد. اكتب نص التعليق بشاشة إنشاء أولاً.", color = Color(0xFFA8B2CD))
        scenes.forEachIndexed { index, scene ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("مشهد ${index + 1}", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Row {
                            TextButton(onClick = { onChange(SceneEditor.move(scenes, index, -1)) }) { Text("↑") }
                            TextButton(onClick = { onChange(SceneEditor.move(scenes, index, 1)) }) { Text("↓") }
                            TextButton(onClick = { onChange(SceneEditor.duplicate(scenes, index)) }) { Text("انسخ") }
                            TextButton(onClick = { onChange(SceneEditor.delete(scenes, index)) }) { Text("حذف") }
                        }
                    }
                    OutlinedTextField(
                        value = scene.text,
                        onValueChange = { v ->
                            onChange(scenes.mapIndexed { i, sc -> if (i == index) sc.copy(text = v) else sc })
                        },
                        label = { Text("جملة المشهد") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onChange(SceneEditor.split(scenes, index)) }) { Text("اقسم") }
                        OutlinedButton(
                            onClick = { onChange(SceneEditor.mergeWithNext(scenes, index)) },
                            enabled = index < scenes.lastIndex
                        ) { Text("ادمج مع اللي بعده") }
                    }
                    Text("وقفة بعد المشهد: ${String.format("%.1f", scene.pauseAfterSec)} ثانية", fontSize = 13.sp)
                    Slider(
                        value = scene.pauseAfterSec.toFloat(),
                        onValueChange = { v ->
                            onChange(scenes.mapIndexed { i, sc ->
                                if (i == index) sc.copy(pauseAfterSec = v.toDouble()) else sc
                            })
                        },
                        valueRange = 0f..3f
                    )
                    Text("انتقال هالمشهد", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    ChipRow(
                        listOf<Pair<TransitionKind?, String>>(null to "عام") +
                            TransitionKind.values().map { it to it.label },
                        scene.transition
                    ) { v ->
                        onChange(scenes.mapIndexed { i, sc -> if (i == index) sc.copy(transition = v) else sc })
                    }
                    Text("كاميرا هالمشهد", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    ChipRow(
                        listOf<Pair<CameraStyle?, String>>(null to "عامة") +
                            CameraStyle.values().map { it to it.label },
                        scene.camera
                    ) { v ->
                        onChange(scenes.mapIndexed { i, sc -> if (i == index) sc.copy(camera = v) else sc })
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiByokSection(currentScript: String, onAiScript: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("byok-ui", Context.MODE_PRIVATE) }
    var provider by remember {
        mutableStateOf(
            AiProvider.values().firstOrNull { it.name == prefs.getString("provider", "") }
                ?: AiProvider.OPENROUTER
        )
    }
    var model by remember { mutableStateOf(prefs.getString("model", "") ?: "") }
    var keyInput by remember { mutableStateOf("") }
    var hasKey by remember { mutableStateOf(KeyVault.has(context)) }
    var idea by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    fun runAi(prompt: String, applyToScript: Boolean) {
        val key = KeyVault.load(context)
        if (key.isNullOrBlank()) {
            status = "حط مفتاحك أولاً واضغط حفظ المفتاح مشفّراً."
            return
        }
        busy = true
        status = "عم نتواصل مع ${provider.label}..."
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    AiScript.complete(provider, key, model, prompt)
                }
                if (applyToScript) {
                    onAiScript(text)
                    status = "انحط النص الجديد بخانة التعليق. راجعه وعدّله قبل الإخراج، وتأكد من حقائقه."
                } else {
                    status = "الاتصال شغال. رد المزوّد: ${text.take(120)}"
                }
            } catch (e: Exception) {
                status = "تعذّر الاتصال: ${e.message}. تأكد من المفتاح والموديل والإنترنت."
            } finally { busy = false }
        }
    }

    SectionCard("الذكاء بمفتاحي، اختياري") {
        Text(
            "إذا عندك مفتاح OpenRouter أو Gemini، حطّه هون لكتابة مسودة سكربت أو ترجمة نصك. " +
                "المفتاح بينحفظ مشفّراً على هاتفك بس، وما بيطلع بالمشاريع ولا بالمشاركة. " +
                "النص اللي بتبعته بيروح للمزوّد اللي اخترته وبيكلف من حسابك عنده. " +
                "المحرك الأساسي بيشتغل دون إنترنت ودون مفتاح.",
            color = Color(0xFFA8B2CD), fontSize = 13.sp
        )
        ChipRow(AiProvider.values().map { it to it.label }, provider) {
            provider = it
            prefs.edit().putString("provider", it.name).apply()
        }
        OutlinedTextField(
            value = model, onValueChange = {
                model = it
                prefs.edit().putString("model", it).apply()
            },
            label = { Text("الموديل، فاضي يعني ${provider.defaultModel}") },
            modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        if (hasKey) {
            Text("عندك مفتاح محفوظ مشفّراً: ${KeyVault.maskedHint(context)}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { runAi("رد بكلمة: جاهز", false) }, enabled = !busy) {
                    Text("اختبر الاتصال")
                }
                OutlinedButton(onClick = {
                    KeyVault.clear(context); hasKey = false; status = "انحذف المفتاح من الهاتف."
                }) { Text("احذف المفتاح") }
            }
        } else {
            OutlinedTextField(
                value = keyInput, onValueChange = { keyInput = it },
                label = { Text("مفتاح API تبعك، بينحفظ مشفّراً") },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            Button(
                onClick = {
                    if (keyInput.isBlank()) status = "الصق المفتاح أولاً."
                    else {
                        try {
                            KeyVault.save(context, keyInput.trim())
                            keyInput = ""; hasKey = true
                            status = "انحفظ المفتاح مشفّراً على هاتفك."
                        } catch (e: Exception) {
                            status = "تعذّر حفظ المفتاح مشفّراً: ${e.message}"
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("حفظ المفتاح مشفّراً") }
        }
        OutlinedTextField(
            value = idea, onValueChange = { idea = it },
            label = { Text("فكرة الفيديو لكتابة مسودة") },
            placeholder = { Text("مثال: قصة أول هاتف محمول بالعالم") },
            modifier = Modifier.fillMaxWidth(), minLines = 2
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (idea.isBlank()) status = "اكتب فكرة الفيديو أولاً."
                    else runAi(AiScript.draftPrompt(idea, 50), true)
                },
                enabled = !busy
            ) { Text("اكتب مسودة سكربت") }
            OutlinedButton(
                onClick = {
                    if (currentScript.isBlank()) status = "نص التعليق فاضي، ما في شي يترجم."
                    else runAi(AiScript.translatePrompt(currentScript, "الإنجليزية"), true)
                },
                enabled = !busy
            ) { Text("ترجم نصي للإنجليزية") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status.isNotEmpty()) Text(status, color = Color(0xFFA8B2CD), fontSize = 13.sp)
    }
}
