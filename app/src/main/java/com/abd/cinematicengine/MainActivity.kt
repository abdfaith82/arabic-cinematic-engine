package com.abd.cinematicengine

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private lateinit var voiceEngine: VoiceEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        voiceEngine = VoiceEngine(this)
        createNotificationChannel()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFFFB020),
                    onPrimary = Color(0xFF141414),
                    background = Color(0xFF0B1220),
                    surface = Color(0xFF13233F),
                    onSurface = Color(0xFFF2F5FA),
                    onBackground = Color(0xFFF2F5FA)
                )
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AppRoot(
                        voiceEngine = voiceEngine,
                        setKeepScreenOn = { on ->
                            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        },
                        notifyProgress = { phase, progress -> showProgressNotification(phase, progress) },
                        clearNotification = {
                            val nm = getSystemService(NotificationManager::class.java)
                            nm?.cancel(NOTIF_ID)
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        voiceEngine.shutdown()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "إخراج الفيديو", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun showProgressNotification(phase: String, progress: Float) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("محرك الوثائقي العربي")
            .setContentText(phase)
            .setProgress(100, (progress * 100).toInt(), progress <= 0f)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            nm.notify(NOTIF_ID, notif)
        } catch (e: Exception) {
            // notifications are a courtesy, never block rendering
        }
    }

    companion object {
        private const val CHANNEL_ID = "render"
        private const val NOTIF_ID = 42
    }
}

private enum class Screen { CREATE, VIDEOS, HELP }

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
    var command by remember {
        mutableStateOf(prefs.getString("command", Templates.deepBlue.command) ?: Templates.deepBlue.command)
    }
    var title by remember {
        mutableStateOf(prefs.getString("title", Templates.deepBlue.title) ?: Templates.deepBlue.title)
    }
    var script by remember {
        mutableStateOf(prefs.getString("script", Templates.deepBlue.script) ?: Templates.deepBlue.script)
    }
    var videos by remember { mutableStateOf(VideoStore.listVideos(context)) }

    var voiceChecked by remember { mutableStateOf(false) }
    var arabicAvailable by remember { mutableStateOf(false) }
    var voices by remember { mutableStateOf<List<Voice>>(emptyList()) }
    var selectedVoiceIdx by remember { mutableIntStateOf(-1) }
    var rate by remember { mutableFloatStateOf(1.0f) }
    var pitch by remember { mutableFloatStateOf(1.0f) }
    var captionsOn by remember { mutableStateOf(true) }
    var voiceOn by remember { mutableStateOf(true) }
    var quality1080 by remember { mutableStateOf(false) }
    var fallbackNoVoice by remember { mutableStateOf(false) }

    var rendering by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var phase by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val cancelFlag = remember { AtomicBoolean(false) }

    val parsed = remember(command) { CommandParser.parse(command) }

    // Command text drives the switches/sliders; manual edits after that win
    // until the command itself changes again.
    LaunchedEffect(command) {
        val c = CommandParser.parse(command)
        rate = c.speechRate
        pitch = c.pitch
        captionsOn = c.captions
        voiceOn = c.voiceEnabled
        quality1080 = c.quality1080
        if (!c.title.isNullOrEmpty()) title = c.title
    }
    LaunchedEffect(command, title, script) {
        prefs.edit().putString("command", command).putString("title", title)
            .putString("script", script).apply()
    }
    LaunchedEffect(Unit) {
        arabicAvailable = voiceEngine.init()
        voices = voiceEngine.arabicVoices
        voiceChecked = true
    }

    BackHandler(enabled = screen != Screen.CREATE) { screen = Screen.CREATE }

    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun refreshVideos() {
        videos = VideoStore.listVideos(context)
    }

    fun startRender() {
        errorText = null
        val segments = CommandParser.splitScript(script)
        if (segments.isEmpty()) {
            errorText = "اكتب نص التعليق أولاً، جملة أو أكثر، وبعدها اضغط إخراج الفيديو."
            return
        }
        if (voiceOn && voiceChecked && !arabicAvailable && !fallbackNoVoice) {
            errorText = "ما في صوت عربي جاهز على هاتفك. فعّل «إخراج بلا تعليق» تحت، " +
                "أو ثبّت صوتاً عربياً من إعدادات الصوت وارجع."
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val config = parsed.copy(
            captions = captionsOn,
            voiceEnabled = voiceOn,
            speechRate = rate,
            pitch = pitch,
            quality1080 = quality1080
        )
        val finalTitle = title.ifBlank { config.title ?: "فيديو وثائقي" }
        val selectedVoice = voices.getOrNull(selectedVoiceIdx)
        cancelFlag.set(false)
        rendering = true
        progress = 0f
        setKeepScreenOn(true)
        scope.launch {
            try {
                val useVoice = voiceOn && arabicAvailable
                val durations: List<Double>
                val voicePcms: List<FloatArray>
                if (useVoice) {
                    phase = "عم نولّد التعليق الصوتي العربي..."
                    notifyProgress(phase, 0f)
                    val audios = voiceEngine.synthesizeSegments(
                        segments, selectedVoice, rate, pitch
                    ) { done, total ->
                        phase = "عم نولّد التعليق الصوتي: جملة $done من $total"
                        progress = 0.25f * done / total
                        notifyProgress(phase, progress)
                    }
                    durations = audios.map { it.durationSec }
                    voicePcms = audios.map { it.pcm }
                } else {
                    durations = segments.map { CommandParser.estimateDuration(it, rate) }
                    voicePcms = emptyList()
                }
                if (cancelFlag.get()) throw RenderCancelledException()
                val timeline = TimelineBuilder.build(segments, durations)
                val plan = ScenePlanner.plan(config, finalTitle, timeline)
                val voicePlaced = voicePcms.mapIndexed { i, pcm ->
                    timeline.segments[i].start to pcm
                }
                val pcm = withContext(Dispatchers.Default) {
                    AudioSynth.mix(plan.totalDur, voicePlaced, AudioSynth.sfxForPlan(plan))
                }
                val outFile = VideoStore.newVideoFile(context, finalTitle)
                val w = if (quality1080) 1080 else 720
                val h = if (quality1080) 1920 else 1280
                phase = "عم نرسم الفيديو ونخرجه، خلي التطبيق مفتوح..."
                withContext(Dispatchers.Default) {
                    VideoRenderer.render(plan, pcm, outFile, w, h,
                        onProgress = { p ->
                            progress = 0.25f + 0.75f * p
                            if ((p * 100).toInt() % 10 == 0) {
                                notifyProgress("عم نخرج الفيديو: ${(p * 100).toInt()}%", progress)
                            }
                        },
                        isCancelled = { cancelFlag.get() }
                    )
                }
                VideoStore.publishToMovies(context, outFile)
                refreshVideos()
                phase = "خلص الفيديو، بتلاقيه بقائمة فيديوهاتي وبمجلد الأفلام."
                progress = 1f
                Toast.makeText(context, "خلص الفيديو", Toast.LENGTH_LONG).show()
                screen = Screen.VIDEOS
            } catch (e: RenderCancelledException) {
                phase = "أُلغي الإخراج. فيك تعدّل وترجع تخرج وقت ما بدك."
            } catch (e: Exception) {
                errorText = "صار خطأ بالإخراج: ${e.message ?: e.javaClass.simpleName}. " +
                    "جرّب جودة 720 أو قصّر النص شوي."
            } finally {
                rendering = false
                setKeepScreenOn(false)
                clearNotification()
            }
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = screen == Screen.CREATE,
                    onClick = { screen = Screen.CREATE },
                    icon = { Text("＋", fontSize = 20.sp) },
                    label = { Text("إنشاء") }
                )
                NavigationBarItem(
                    selected = screen == Screen.VIDEOS,
                    onClick = { refreshVideos(); screen = Screen.VIDEOS },
                    icon = { Text("▶", fontSize = 18.sp) },
                    label = { Text("فيديوهاتي") }
                )
                NavigationBarItem(
                    selected = screen == Screen.HELP,
                    onClick = { screen = Screen.HELP },
                    icon = { Text("؟", fontSize = 20.sp) },
                    label = { Text("الأوامر") }
                )
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            when (screen) {
                Screen.CREATE -> CreateScreen(
                    command = command, onCommand = { command = it },
                    title = title, onTitle = { title = it },
                    script = script, onScript = { script = it },
                    parsed = parsed,
                    onTemplate = { tpl ->
                        command = tpl.command
                        title = tpl.title
                        script = tpl.script
                        errorText = null
                    },
                    voiceChecked = voiceChecked,
                    arabicAvailable = arabicAvailable,
                    voices = voices,
                    voiceLabel = { voiceEngine.voiceLabel(it) },
                    selectedVoiceIdx = selectedVoiceIdx,
                    onSelectVoice = { selectedVoiceIdx = it },
                    rate = rate, onRate = { rate = it },
                    pitch = pitch, onPitch = { pitch = it },
                    onTestVoice = {
                        voiceEngine.speakTest(voices.getOrNull(selectedVoiceIdx), rate, pitch)
                    },
                    voiceOn = voiceOn, onVoiceOn = { voiceOn = it },
                    captionsOn = captionsOn, onCaptionsOn = { captionsOn = it },
                    quality1080 = quality1080, onQuality = { quality1080 = it },
                    fallbackNoVoice = fallbackNoVoice,
                    onFallback = { fallbackNoVoice = it },
                    rendering = rendering, progress = progress, phase = phase,
                    errorText = errorText,
                    onRender = { startRender() },
                    onCancel = { cancelFlag.set(true) }
                )
                Screen.VIDEOS -> VideosScreen(
                    videos = videos,
                    onPlay = { f ->
                        try {
                            context.startActivity(VideoStore.playIntent(context, f))
                        } catch (e: Exception) {
                            Toast.makeText(context, "ما في مشغّل فيديو على الهاتف", Toast.LENGTH_LONG).show()
                        }
                    },
                    onShare = { f ->
                        try {
                            context.startActivity(VideoStore.shareIntent(context, f))
                        } catch (e: Exception) {
                            Toast.makeText(context, "تعذّرت المشاركة", Toast.LENGTH_LONG).show()
                        }
                    },
                    onDelete = { f ->
                        f.delete()
                        refreshVideos()
                    },
                    onCreate = { screen = Screen.CREATE }
                )
                Screen.HELP -> HelpScreen(
                    onExample = { cmd ->
                        command = cmd
                        screen = Screen.CREATE
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateScreen(
    command: String, onCommand: (String) -> Unit,
    title: String, onTitle: (String) -> Unit,
    script: String, onScript: (String) -> Unit,
    parsed: CommandConfig,
    onTemplate: (AppTemplate) -> Unit,
    voiceChecked: Boolean,
    arabicAvailable: Boolean,
    voices: List<Voice>,
    voiceLabel: (Voice) -> String,
    selectedVoiceIdx: Int,
    onSelectVoice: (Int) -> Unit,
    rate: Float, onRate: (Float) -> Unit,
    pitch: Float, onPitch: (Float) -> Unit,
    onTestVoice: () -> Unit,
    voiceOn: Boolean, onVoiceOn: (Boolean) -> Unit,
    captionsOn: Boolean, onCaptionsOn: (Boolean) -> Unit,
    quality1080: Boolean, onQuality: (Boolean) -> Unit,
    fallbackNoVoice: Boolean, onFallback: (Boolean) -> Unit,
    rendering: Boolean, progress: Float, phase: String,
    errorText: String?,
    onRender: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("محرك الوثائقي العربي", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(
            "اكتب أمرك ونص التعليق، وهو يرسم فيديو عمودي وبيعلّق عليه بصوت عربي من هاتفك.",
            color = Color(0xFFA8B2CD), fontSize = 15.sp
        )

        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (tpl in Templates.all) {
                FilterChip(
                    selected = false,
                    onClick = { onTemplate(tpl) },
                    label = { Text(tpl.name) }
                )
            }
        }

        OutlinedTextField(
            value = command, onValueChange = onCommand,
            label = { Text("اكتب أمرك هنا") },
            placeholder = { Text("مثال: وثائقي تاريخي، العنوان: أول طائرة، اللون ذهبي، الختم: طار الإنسان") },
            modifier = Modifier.fillMaxWidth(), minLines = 2
        )
        OutlinedTextField(
            value = title, onValueChange = onTitle,
            label = { Text("عنوان الفيديو") },
            modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        OutlinedTextField(
            value = script, onValueChange = onScript,
            label = { Text("نص التعليق الصوتي، جملة بكل سطر") },
            placeholder = { Text("كل جملة بتصير مشهد، والختم والتظليل بيهبطوا على الكلمة المنطوقة.") },
            modifier = Modifier.fillMaxWidth(), minLines = 6
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(18.dp)
                            .background(Color(parsed.accentArgb), CircleShape)
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "فهمت من أمرك: ${parsed.template.label}، لون ${parsed.accentName}" +
                            (parsed.stampText?.let { "، ختم «$it»" } ?: "") +
                            (parsed.bigNumber?.let { "، رقم كبير $it" } ?: "") +
                            (parsed.durationSec?.let { "، مدة مستهدفة $it ثانية" } ?: ""),
                        fontSize = 15.sp
                    )
                }
                Text(
                    "المحرك بيرتّب وبيرسم وبيعلّق، بس ما بيخترع حقائق: النص اللي بتكتبه هو اللي بينقال، عدّله براحتك.",
                    color = Color(0xFFA8B2CD), fontSize = 13.sp
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("التعليق الصوتي العربي", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Switch(checked = voiceOn, onCheckedChange = onVoiceOn)
                }
                when {
                    !voiceChecked -> Text("عم نفحص الصوت العربي على هاتفك...", color = Color(0xFFA8B2CD))
                    arabicAvailable -> {
                        Text(
                            "صوت هاتفك العربي جاهز. ملاحظة صريحة: هيدا صوت الهاتف، مو صوت Gemini الشامي.",
                            color = Color(0xFFA8B2CD), fontSize = 13.sp
                        )
                        if (voices.size > 1) {
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = selectedVoiceIdx < 0,
                                    onClick = { onSelectVoice(-1) },
                                    label = { Text("الصوت الافتراضي") }
                                )
                                voices.forEachIndexed { i, v ->
                                    FilterChip(
                                        selected = selectedVoiceIdx == i,
                                        onClick = { onSelectVoice(i) },
                                        label = { Text(voiceLabel(v)) }
                                    )
                                }
                            }
                        }
                        Text("سرعة الصوت: ${String.format("%.2f", rate)}")
                        Slider(value = rate, onValueChange = onRate, valueRange = 0.6f..1.5f)
                        Text("طبقة الصوت: ${String.format("%.2f", pitch)}")
                        Slider(value = pitch, onValueChange = onPitch, valueRange = 0.6f..1.5f)
                        OutlinedButton(onClick = onTestVoice) { Text("جرّب الصوت") }
                    }
                    else -> {
                        Text(
                            "ما لقينا صوتاً عربياً جاهزاً على هاتفك. لتفعيله:\n" +
                                "1. افتح إعدادات تحويل النص إلى كلام تحت.\n" +
                                "2. اختر محرك Google، وبعدها تثبيت بيانات الصوت.\n" +
                                "3. نزّل العربية، وارجع للتطبيق.",
                            fontSize = 14.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                try {
                                    context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                                } catch (e: Exception) {
                                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                                }
                            }) { Text("إعدادات الصوت") }
                            OutlinedButton(onClick = {
                                try {
                                    context.startActivity(
                                        Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                                    )
                                } catch (e: Exception) {
                                    Toast.makeText(context, "افتح إعدادات الصوت يدوياً", Toast.LENGTH_LONG).show()
                                }
                            }) { Text("تنزيل صوت عربي") }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("إخراج بلا تعليق، ترجمة وموسيقى بس")
                            Switch(checked = fallbackNoVoice, onCheckedChange = onFallback)
                        }
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ترجمة كلمة كلمة على الفيديو")
                    Switch(checked = captionsOn, onCheckedChange = onCaptionsOn)
                }
                Text("جودة الإخراج")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !quality1080,
                        onClick = { onQuality(false) },
                        label = { Text("720 خفيفة وسريعة") }
                    )
                    FilterChip(
                        selected = quality1080,
                        onClick = { onQuality(true) },
                        label = { Text("1080 عالية") }
                    )
                }
            }
        }

        if (errorText != null) {
            Text(errorText, color = Color(0xFFFF8A80), fontSize = 15.sp)
        }
        if (rendering) {
            LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth())
            Text(phase, color = Color(0xFFA8B2CD))
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                Text("إلغاء الإخراج")
            }
        } else {
            if (phase.isNotEmpty()) Text(phase, color = Color(0xFFA8B2CD))
            Button(
                onClick = onRender,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("إخراج الفيديو", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun VideosScreen(
    videos: List<File>,
    onPlay: (File) -> Unit,
    onShare: (File) -> Unit,
    onDelete: (File) -> Unit,
    onCreate: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("فيديوهاتي", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        if (videos.isEmpty()) {
            Text(
                "لسا ما في فيديوهات. روح على إنشاء، اكتب أمرك، واضغط إخراج الفيديو، " +
                    "وبتلاقيه هون وبمجلد الأفلام على هاتفك.",
                color = Color(0xFFA8B2CD)
            )
            Button(onClick = onCreate) { Text("إنشاء أول فيديو") }
        }
        for (file in videos) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(file.nameWithoutExtension, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(
                        "${VideoStore.sizeLabel(file)} • ${VideoStore.dateLabel(file)}",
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

@Composable
private fun HelpScreen(onExample: (String) -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("كيف تعطيه أوامر؟", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(
            "اكتب أمرك بجملة عادية بصندوق الأوامر، وهو بيفهم منها: نوع الفيديو " +
                "(وثائقي تاريخي، شرح تقني، منتج وخدمة، قصة قصيرة)، العنوان، اللون " +
                "(ذهبي، أحمر، سماوي، أخضر، بنفسجي، برتقالي، وردي)، الختم، الرقم الكبير، " +
                "المدة، سرعة الصوت وطبقته، الترجمة، والجودة 720 أو 1080.\n\n" +
                "نص التعليق: جملة بكل سطر. كل جملة بتصير مشهد على اللوح، والكاميرا " +
                "بتنساب بين المشاهد، والختم والتظليل والعدّاد بيهبطوا على الكلمة المنطوقة.",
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
        Text("الصوت العربي", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(
            "التعليق بيجي من صوت هاتفك العربي نفسه، بلا إنترنت وبلا مفتاح. " +
                "إذا ما كان مثبّت: الإعدادات، إمكانية الوصول أو اللغة، تحويل النص إلى كلام، " +
                "محرك Google، تثبيت بيانات الصوت، العربية. وصراحة: هيدا صوت الهاتف، " +
                "مو صوت Gemini الشامي اللي منستعمله بالريلز.",
            fontSize = 15.sp
        )
        Text("حدود صريحة", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(
            "المحرك ما بيخترع حقائق ولا بيبحث عنك: أنت بتكتب النص وهو بيرسم وبيعلّق. " +
                "الإخراج بيصير على هاتفك، فخلي التطبيق مفتوح وقت الإخراج، وبلّش بجودة 720 " +
                "لأنها أسرع وأخف. الفيديو بينحفظ بقائمة فيديوهاتي وبمجلد الأفلام.",
            fontSize = 15.sp
        )
    }
}
