package com.abd.cinematicengine

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * «🎥 جناح CGI — مشاهد بالوصف» (v2.0): description-first real-time
 * 3D scene library (forge, sea, mountain valley, city, forest,
 * desert, sky, castle). Original software 3D rasterizer on Canvas
 * ([CgiPainter] / [CgiScenesPainter]) so preview and the 720x1280
 * background export draw the identical frame. Honest limit stated
 * in the wing: light on-phone CGI from a fixed original library,
 * not photoreal, not free generation, not the Blender render. A
 * description that matches nothing says so and offers every scene.
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CgiSection(title: String, content: @Composable () -> Unit) {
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
fun CgiWingScreen(
    onExit: () -> Unit,
    onRendered: (File) -> Unit,
    setKeepScreenOn: (Boolean) -> Unit,
    notifyProgress: (String, Float) -> Unit,
    clearNotification: () -> Unit
) {
    val context = LocalContext.current
    remember { CgiBaked.init(context); CgiBakedScenes.init(context); true }
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("engine", Context.MODE_PRIVATE) }
    val savedDraft = remember { CgiWing.deserialize(prefs.getString("cgiDraft", "")) }
    var description by remember { mutableStateOf(savedDraft?.description ?: "") }
    var title by remember { mutableStateOf(savedDraft?.title ?: "") }
    var plan by remember { mutableStateOf(savedDraft) }
    var playing by remember { mutableStateOf(false) }
    var previewT by remember { mutableFloatStateOf(0f) }
    var exporting by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var askBlankTitle by remember { mutableStateOf(false) }
    // v2.1 explicit quality modes + measured preview frame cost
    var quality by remember { mutableStateOf(CgiQuality.FAST) }
    var measuredPreviewMs by remember { mutableFloatStateOf(0f) }
    // Back stack: dialog closes first, wing returns home; the
    // root double-press exit lives in MainActivity.
    BackHandler(enabled = askBlankTitle) { askBlankTitle = false }
    BackHandler(enabled = !askBlankTitle) { onExit() }
    val cancelFlag = remember { AtomicBoolean(false) }
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { }

    fun setPlan(p: CgiPlan) {
        plan = p
        description = p.description
        title = p.title
        prefs.edit().putString("cgiDraft", CgiWing.serialize(p)).apply()
    }

    LaunchedEffect(playing, plan?.durationSec) {
        while (playing && plan != null) {
            delay(50)
            previewT += 0.05f
            if (previewT >= (plan?.durationSec ?: 5f)) previewT = 0f
        }
    }
    val previewBitmap = remember(plan, (previewT * 20).toInt()) {
        val p = plan
        if (p == null) null else {
            val bmp = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
            // معاينة سريعة always; measure its real frame cost on
            // this phone to ground the export time estimate.
            val started = System.nanoTime()
            CgiPainter.draw(Canvas(bmp), 360f, 640f, p, previewT,
                CgiQuality.FAST)
            val ms = (System.nanoTime() - started) / 1_000_000f
            if (ms > 0.2f) measuredPreviewMs =
                if (measuredPreviewMs <= 0f) ms
                else measuredPreviewMs * 0.7f + ms * 0.3f
            bmp
        }
    }

    fun startExport() {
        val snapshot = plan ?: return
        val exportQuality = quality
        errorText = null
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        cancelFlag.set(false); exporting = true; progress = 0f; setKeepScreenOn(true)
        scope.launch {
            try {
                status = "عم نصنّع صوت المشهد بالكود ونفحصه..."
                notifyProgress(status, 0.02f)
                val pcmShort = withContext(Dispatchers.Default) {
                    CgiWing.synthPcm(snapshot, 44100)
                }
                val pcm = FloatArray(pcmShort.size) { pcmShort[it] / 32768f }
                if (WingGuards.isSilent(pcm)) {
                    throw IllegalStateException(
                        "فحص الصامت: صوت المشهد طلع صامتاً، فوقفنا وما سلّمناك فيديو بلا صوت. أعد المحاولة.")
                }
                status = "عم نفحص إطارات المشهد من السواد..."
                val black = withContext(Dispatchers.Default) {
                    var bad = false
                    for (frac in listOf(0.1f, 0.5f, 0.9f)) {
                        val bmp = Bitmap.createBitmap(180, 320, Bitmap.Config.ARGB_8888)
                        CgiPainter.draw(Canvas(bmp), 180f, 320f, snapshot,
                            snapshot.durationSec * frac, exportQuality)
                        val px = IntArray(180 * 320)
                        bmp.getPixels(px, 0, 180, 0, 0, 180, 320)
                        val sampled = IntArray(px.size / 16) { px[it * 16] }
                        if (WingGuards.isBlackFrame(sampled)) { bad = true; break }
                    }
                    bad
                }
                if (black) {
                    throw IllegalStateException(
                        "فحص الأسود: إطارات المشهد طلعت سوداء، فوقفنا وما سلّمناك فيديو أسود. غيّر وقت المشهد وارجع صدّر.")
                }
                if (cancelFlag.get()) throw RenderCancelledException()
                val outFile = VideoStore.newVideoFile(
                    context, snapshot.title.ifBlank {
                        "جناح CGI ${snapshot.scene.ar}"
                    })
                status = "عم نرسم ونصدّر ${exportQuality.ar} " +
                    "${exportQuality.exportLabelAr} بالخلفية، فيك تطلع " +
                    "من التطبيق وتقفل الهاتف..."
                notifyProgress(status, 0.05f)
                withContext(Dispatchers.Default) {
                    VideoRenderer.renderCustom(
                        snapshot.durationSec.toDouble(), pcm, outFile,
                        exportQuality.exportW, exportQuality.exportH,
                        onProgress = { p ->
                            progress = p
                            notifyProgress("تصدير جناح CGI: ${(p * 100).toInt()}%", p)
                        },
                        isCancelled = { cancelFlag.get() },
                        fps = 24, bitrateMbps = exportQuality.bitrateMbps
                    ) { canvas, w, h, t ->
                        CgiPainter.draw(canvas, w.toFloat(), h.toFloat(),
                            snapshot, t.toFloat(), exportQuality)
                    }
                }
                if (!outFile.exists() || outFile.length() < 10_000) {
                    throw IllegalStateException("الملف الناتج غير صالح، جرّب مدة أقصر.")
                }
                VideoStore.publishToMovies(context, outFile)
                status = "خلص التصدير، الفيديو بفيديوهاتي وبمجلد الأفلام."
                progress = 1f
                Toast.makeText(context, "خلص تصدير جناح CGI", Toast.LENGTH_LONG).show()
                onRendered(outFile)
            } catch (e: RenderCancelledException) {
                status = "أُلغي التصدير. فيك تعدّل وترجع تصدّر وقت ما بدك."
            } catch (e: Exception) {
                errorText = "صار خطأ بالتصدير: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                exporting = false; setKeepScreenOn(false); clearNotification()
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(CgiWing.WING_AR, fontSize = 25.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFFB020))
                .padding(horizontal = 12.dp, vertical = 5.dp)) {
                Text("الإصدار 2.2", color = Color(0xFF141414),
                    fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
        Text(CgiWing.HONEST_AR, color = Color(0xFFA8B2CD), fontSize = 14.sp)
        Text(
            "ثمانية مشاهد أصلية ثابتة بشخصيات ثابتة وحركة حقيقية: " +
                "🔨 حدّاد وورشة، ⛵ بحر وسفينة وموج، 🏔️ جبل ووادٍ ونهر، " +
                "🏙️ مدينة وشارع وسيارة أو ماشي، 🌲 غابة وحيوان، " +
                "🐪 صحراء وقافلة، 🕊️ سماء وحمامة أو طائرة، " +
                "🏰 قلعة وبوابة تاريخية. اكتب وصفك وبيختار المحلّل " +
                "المشهد وعناصره والكاميرا والوقت والطقس، مع صوت مصنّع " +
                "متزامن لكل مشهد.",
            color = Color(0xFFA8B2CD), fontSize = 14.sp
        )
        if (status.isNotEmpty()) Text(status, color = Color(0xFFFFD54F), fontSize = 14.sp)
        if (errorText != null) Text(errorText!!, color = Color(0xFFFF8A80), fontSize = 14.sp)

        CgiSection("✍️ اكتب وصف المشهد بسطر واحد") {
            OutlinedTextField(
                value = title, onValueChange = { title = it },
                label = { Text("عنوان الفيلم (فارغ حتى تعبّيه بنفسك)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            OutlinedTextField(
                value = description, onValueChange = { description = it },
                label = { Text("وصف المشهد") },
                placeholder = { Text("مثال: سفينة تبحر في البحر والموج يتحرك عند الغروب") },
                modifier = Modifier.fillMaxWidth(), minLines = 2
            )
            Text("أمثلة جاهزة بضغطة لكل مشهد", fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (scene in CgiScene.values()) {
                    FilterChip(selected = plan?.scene == scene, onClick = {
                        setPlan(CgiWing.parse(scene.exampleAr, title))
                        previewT = 0f
                        errorText = null
                        status = "انفتح مثال ${scene.emoji} ${scene.ar}، " +
                            "شغّل المعاينة أو صدّره من أول كبسة."
                    }, label = { Text("${scene.emoji} ${scene.ar}") })
                }
            }
            Button(onClick = {
                if (description.trim().length < 8) {
                    errorText = "اكتب وصف المشهد أولاً، سطر واحد واضح بيكفي."
                } else {
                    errorText = null
                    val parsed = CgiWing.parse(description, title)
                    setPlan(parsed)
                    previewT = 0f
                    status = if (parsed.matched)
                        "جهز مشهد ${parsed.scene.emoji} ${parsed.scene.ar} 🎥"
                    else
                        "وصفك ما طابق مشهداً تماماً — شوف «شو فهمت من " +
                            "وصفك» واختار المشهد اللي بدك ياه من القائمة."
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text("🎥 حلّل الوصف وابنِ المشهد")
            }
        }

        val current = plan
        if (current == null) {
            CgiSection("👀 المعاينة الحية") {
                Text(
                    "اكتب وصفك وكبس «حلّل الوصف»، أو جرّب المثال الجاهز، " +
                        "وبتظهر هون معاينة متحركة قبل التصدير.",
                    color = Color(0xFFA8B2CD), fontSize = 14.sp
                )
            }
        } else {
            CgiSection("🧭 شو فهمت من وصفك") {
                Text(current.understoodAr(), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    color = if (current.matched) Color.Unspecified
                    else Color(0xFFFFD54F))
                Text(current.summaryAr(), color = Color(0xFFA8B2CD), fontSize = 14.sp)
                Text("المحلّل محلي بقواعد عربية صريحة، مش LLM وبلا مفتاح. " +
                    "المشاهد المتاحة: " +
                    CgiScene.values().joinToString("، ") { "${it.emoji} ${it.ar}" } + ".",
                    color = Color(0xFFA8B2CD), fontSize = 13.sp)
                if (!current.matched) {
                    Text("اختار مشهداً بنفسك إذا الأقرب ما ناسبك:",
                        fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (scene in CgiScene.values()) {
                            FilterChip(selected = current.scene == scene, onClick = {
                                setPlan(current.copy(
                                    scene = scene,
                                    variant = CgiScenes.variantFor(
                                        scene, CgiScenes.normalize(scene.exampleAr)),
                                    matched = true,
                                    title = title.trim(),
                                    description = description.trim()))
                                previewT = 0f
                                status = "اخترت مشهد ${scene.emoji} ${scene.ar} بنفسك 🎥"
                            }, label = { Text("${scene.emoji} ${scene.ar}") })
                        }
                    }
                }
            }
            CgiSection("👀 معاينة حية متحركة") {
                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "معاينة جناح CGI",
                        modifier = Modifier.fillMaxWidth().aspectRatio(9f / 16f)
                            .clip(RoundedCornerShape(14.dp)),
                        contentScale = ContentScale.FillWidth
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { playing = !playing }) {
                        Text(if (playing) "⏸️ وقّف" else "▶️ شغّل المعاينة")
                    }
                    Text("${String.format("%.1f", previewT)} / " +
                        "${String.format("%.0f", current.durationSec)} ثانية", fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = { previewT = 0f }) { Text("من الأول") }
                }
            }
            CgiSection("🎛️ عدّل المشهد") {
                Text("المشهد", fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (scene in CgiScene.values()) {
                        FilterChip(selected = current.scene == scene, onClick = {
                            setPlan(current.copy(
                                scene = scene,
                                variant = CgiScenes.variantFor(
                                    scene, CgiScenes.normalize(scene.exampleAr)),
                                matched = true,
                                title = title.trim(),
                                description = description.trim()))
                            previewT = 0f
                        }, label = { Text("${scene.emoji} ${scene.ar}") })
                    }
                }
                if (current.scene != CgiScene.FORGE) {
                    Text("الطقس", fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (weather in CgiWeather.values()) {
                            FilterChip(selected = current.weather == weather,
                                onClick = {
                                    setPlan(current.copy(weather = weather,
                                        title = title.trim(),
                                        description = description.trim()))
                                }, label = { Text(weather.ar) })
                        }
                    }
                }
                if (current.scene == CgiScene.FORGE) {
                Text("عدد الضربات", fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (n in listOf(3, 5, 7, 10)) {
                        FilterChip(selected = current.strikes == n, onClick = {
                            setPlan(current.copy(strikes = n, title = title.trim(),
                                description = description.trim()))
                            previewT = 0f
                        }, label = { Text("$n") })
                    }
                }
                }
                Text("الكاميرا", fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (cam in CgiCamera.values()) {
                        FilterChip(selected = current.camera == cam, onClick = {
                            setPlan(current.copy(camera = cam, title = title.trim(),
                                description = description.trim()))
                        }, label = { Text(cam.ar) })
                    }
                }
                Text("الوقت", fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tod in CgiTimeOfDay.values()) {
                        FilterChip(selected = current.timeOfDay == tod, onClick = {
                            setPlan(current.copy(timeOfDay = tod, title = title.trim(),
                                description = description.trim()))
                        }, label = { Text(tod.ar) })
                    }
                }
                if (current.scene == CgiScene.FORGE) {
                Text("الشرر", fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (sp in CgiSparks.values()) {
                        FilterChip(selected = current.sparks == sp, onClick = {
                            setPlan(current.copy(sparks = sp, title = title.trim(),
                                description = description.trim()))
                        }, label = { Text(sp.ar) })
                    }
                }
                }
                Text("المدة", fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (d in listOf(5f, 8f, 12f)) {
                        FilterChip(selected = current.durationSec == d, onClick = {
                            setPlan(current.copy(durationSec = d, title = title.trim(),
                                description = description.trim()))
                            previewT = 0f
                        }, label = { Text("${d.toInt()} ثوانٍ") })
                    }
                }
                if (current.scene == CgiScene.FORGE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("فحص أخير: يرفع الحديد ويفحصه",
                        modifier = Modifier.weight(1f))
                    Switch(checked = current.inspect, onCheckedChange = { checked ->
                        setPlan(current.copy(inspect = checked, title = title.trim(),
                            description = description.trim()))
                    })
                }
                }
                OutlinedButton(onClick = {
                    setPlan(current.copy(title = title.trim(),
                        description = description.trim()))
                    Toast.makeText(context, "انحفظت مسودة جناح CGI ✅",
                        Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.fillMaxWidth()) { Text("💾 احفظ المسودة") }
            }
            CgiSection("⬇️ تصدير الفيلم") {
                Text("وضع الجودة", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (q in CgiQuality.values()) {
                        FilterChip(selected = quality == q,
                            onClick = { quality = q },
                            label = { Text(
                                when (q) {
                                    CgiQuality.FAST ->
                                        "⚡ معاينة سريعة 720×1280"
                                    CgiQuality.HIGH ->
                                        "🎞️ جودة عالية 1080×1920"
                                    CgiQuality.MAX ->
                                        "🏆 جودة قصوى 1440×2560"
                                }
                            ) })
                    }
                }
                Text(
                    when (quality) {
                        CgiQuality.FAST ->
                            "المعاينة سريعة والتصدير العادي 720×1280 " +
                                "بـ24 إطاراً بالثانية — الأسرع."
                        CgiQuality.HIGH ->
                            "المعاينة بتضل سريعة، والتصدير جودة " +
                                "عالية 1080×1920 أبطأ بالخلفية: " +
                                "خامات أكثف وظلال أدق."
                        CgiQuality.MAX ->
                            "المعاينة بتضل سريعة، والتصدير جودة " +
                                "قصوى 1440×2560 أبطأ وضع بالخلفية: " +
                                "أكثف خامات وجسيمات وأدق ظلال. " +
                                "الحدّاد طبقات مخبوزة من الأصلي، " +
                                "وباقي المشاهد إجرائية أقرب، ومش " +
                                "مساواة لرندر Blender حيّ."
                    },
                    color = Color(0xFFA8B2CD), fontSize = 14.sp
                )
                val estimate = CgiQualityModel.estimate(
                    current.durationSec, quality,
                    if (measuredPreviewMs > 0f) measuredPreviewMs
                    else CgiQualityModel.ASSUMED_PREVIEW_MS
                )
                Text(
                    estimate.labelAr(quality, measuredPreviewMs > 0f) +
                        if (measuredPreviewMs > 0f)
                            " كلفة إطار المعاينة المقاسة: " +
                                String.format("%.1f", measuredPreviewMs) +
                                " مللي/إطار عند 360×640."
                        else "",
                    color = Color(0xFFFFD54F), fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "تصدير عمودي ${quality.exportLabelAr} بـ24 إطاراً " +
                        "بالثانية مع " + CgiScenes.soundAr(current) +
                        ". بيشتغل بالخلفية: فيك تطلع من التطبيق أو " +
                        "تقفل الهاتف، وبيوصلك إشعار تقدم، والفيلم " +
                        "بيظهر بفيديوهاتي وبمجلد الأفلام. إذا هاتفك " +
                        "بيقيّد التطبيقات بقوة لتوفير البطارية، اسمح " +
                        "للمحرك بالعمل دون قيود: إعدادات الهاتف ← " +
                        "التطبيقات ← محرك الوثائقي العربي ← البطارية ← دون قيود.",
                    color = Color(0xFFA8B2CD), fontSize = 14.sp
                )
                OutlinedButton(onClick = {
                    try {
                        context.startActivity(Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        ))
                    } catch (e: Exception) {
                        Toast.makeText(context,
                            "افتح إعدادات الهاتف ← التطبيقات ← محرك الوثائقي العربي ← البطارية ← دون قيود",
                            Toast.LENGTH_LONG).show()
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("🔋 اسمح بالعمل بلا قيود بطارية")
                }
                if (exporting) {
                    LinearProgressIndicator(progress = { progress },
                        modifier = Modifier.fillMaxWidth())
                    Text("التقدم ${(progress * 100).toInt()}٪ — التصدير شغّال بالخلفية",
                        fontSize = 14.sp)
                    OutlinedButton(onClick = { cancelFlag.set(true) },
                        modifier = Modifier.fillMaxWidth()) { Text("إيقاف التصدير") }
                } else {
                    Button(onClick = {
                        setPlan(current.copy(title = title.trim(),
                            description = description.trim()))
                        if (title.isBlank()) askBlankTitle = true else startExport()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("⬇️ صدّر بالخلفية ${quality.ar} " +
                            quality.exportLabelAr, fontSize = 17.sp)
                    }
                }
            }
        }
        OutlinedButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) {
            Text("رجوع للإنشاء")
        }
    }

    if (askBlankTitle) {
        AlertDialog(
            onDismissRequest = { askBlankTitle = false },
            title = { Text("عنوان الفيلم فارغ") },
            text = {
                Text("لسا ما عبّيت عنوان الفيلم. فيك تعبّيه بنفسك، أو تصدّر " +
                    "بلا عنوان بقرارك — ما رح نخترع عنواناً عنك.")
            },
            confirmButton = {
                TextButton(onClick = { askBlankTitle = false }) {
                    Text("أعبّيه الآن")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    askBlankTitle = false
                    startExport()
                }) { Text("صدّر بلا عنوان") }
            }
        )
    }
}
