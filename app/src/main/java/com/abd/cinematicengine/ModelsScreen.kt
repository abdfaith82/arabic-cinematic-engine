package com.abd.cinematicengine

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v1.6 «🧠 نماذجي»: our own three models built from scratch —
 * Arabic voice, realistic face warp, depth. Each card shows licence,
 * size, status, toggle and a live test. Fallbacks stay honest.
 */
@Composable
fun OwnModelsTab(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ownmodels", Context.MODE_PRIVATE) }
    var voiceOn by remember { mutableStateOf(prefs.getBoolean("voiceOn", false)) }
    var faceOn by remember { mutableStateOf(prefs.getBoolean("faceOn", true)) }
    var depthOn by remember { mutableStateOf(prefs.getBoolean("depthOn", true)) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("🧠 نماذجي — مبنية من الصفر", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            "ثلاثة نماذج درّبناها وبنيناها بنفسنا برخص آمنة للربح: صوت عربي، " +
                "وجه واقعي، وعمق. كل بطاقة فيها الرخصة والحجم والحالة واختبار حي. " +
                "إذا نموذج مو جاهز، البديل شغال ومكتوب صراحة.",
            fontSize = 14.sp)

        OwnModels.CATALOG.forEach { spec ->
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(spec.title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        val on = when (spec.id) {
                            "abd-voice" -> voiceOn; "abd-face" -> faceOn; else -> depthOn
                        }
                        Switch(checked = on, onCheckedChange = { v ->
                            prefs.edit().putBoolean(
                                when (spec.id) {
                                    "abd-voice" -> "voiceOn"
                                    "abd-face" -> "faceOn"; else -> "depthOn"
                                }, v).apply()
                            when (spec.id) {
                                "abd-voice" -> voiceOn = v
                                "abd-face" -> faceOn = v; else -> depthOn = v
                            }
                        })
                    }
                    Text(spec.subtitle, fontSize = 13.sp)
                    Text("الرخصة: ${spec.licence}", fontSize = 12.sp)
                    Text("الحجم: ${spec.sizeNote}", fontSize = 12.sp)
                    Text(
                        "الحالة: " + when (spec.status) {
                            OwnModelStatus.BUNDLED -> "مدمج بالتطبيق وجاهز"
                            OwnModelStatus.DOWNLOADABLE -> "قابل للتنزيل الاختياري"
                            OwnModelStatus.PILOT_SLOT ->
                                "خانة تجريبية: التدريب جارٍ، لا نعد بصوت جاهز قبل سماعه"
                        }, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("البديل عند الإطفاء: ${spec.fallback}", fontSize = 12.sp)
                }
            }
        }

        // ---- Voice G2P live test ----
        var sample by remember { mutableStateOf("مرحباً عبد، أنا صوتك العربي الجديد") }
        var g2pOut by remember { mutableStateOf("") }
        Text("اختبار نطق الصوت العربي", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        OutlinedTextField(sample, { sample = it }, Modifier.fillMaxWidth(),
            label = { Text("جملة عربية") })
        Button(onClick = {
            val ph = ArabicG2P.phonemes(sample)
            g2pOut = "الأصوات: ${ph.joinToString(" ")}\n" +
                "المدة التقديرية: ${"%.1f".format(ArabicG2P.estimateSeconds(sample))} ثانية"
        }) { Text("حلّل النطق") }
        if (g2pOut.isNotEmpty()) Text(g2pOut, fontSize = 13.sp)
        Button(enabled = busy.isEmpty(), onClick = {
            busy = "voice"
            scope.launch {
                try {
                    val pcm = withContext(Dispatchers.Default) {
                        OwnModelRuntime.synthesizeVoice(context,
                            "أَهْلًا بِكُمْ فِي مُحَرِّكِ الْوَثَائِقِيِّ الْعَرَبِيِّ")
                    }
                    val track = AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(AudioFormat.Builder()
                            .setSampleRate(16000)
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(pcm.size * 4)
                        .setTransferMode(AudioTrack.MODE_STATIC).build()
                    track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
                    track.play()
                    onMessage("سمعت صوت عبد التجريبي (${pcm.size / 16000} ثوانٍ). " +
                        "هيدا Pilot خشن درّبناه من الصفر، الحكم لأذنك.")
                } catch (e: Exception) {
                    onMessage("تعذّر تشغيل صوت عبد: ${e.message}. البديل صوت التلفون شغال.")
                } finally { busy = "" }
            }
        }) { Text(if (busy == "voice") "عم يركّب الصوت…" else "🔊 اسمع صوت عبد التجريبي") }
        Text("الصوت مدرَّب على ClArTTS © Kulkarni et al./MBZUAI — CC BY 4.0",
            fontSize = 11.sp)

        // ---- Face warp live test ----
        var smile by remember { mutableFloatStateOf(0.4f) }
        var jaw by remember { mutableFloatStateOf(0.3f) }
        var blink by remember { mutableFloatStateOf(0f) }
        Text("اختبار وجه عبد الواقعي", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text("ابتسامة ${"%.0f".format(smile * 100)}%")
        Slider(smile, { smile = it }, valueRange = -1f..1f)
        Text("فتح فك ${"%.0f".format(jaw * 100)}%")
        Slider(jaw, { jaw = it }, valueRange = 0f..1f)
        Text("غمزة ${"%.0f".format(blink * 100)}%")
        Slider(blink, { blink = it }, valueRange = 0f..1f)
        val expr = FaceExpression(smile = smile, jawOpen = jaw,
            blinkL = blink, blinkR = blink)
        Canvas(Modifier.fillMaxWidth().height(220.dp)) {
            val w = size.width; val h = size.height
            // mesh grid warped by expression (same math as render)
            val steps = 10
            for (i in 0..steps) for (j in 0..steps) {
                val x = i / steps.toFloat(); val y = j / steps.toFloat()
                val p = FaceRetarget.displace(x, y, expr)
                drawCircle(Color(0xFF3A6EA5), radius = 3f,
                    center = Offset(p.first * w, p.second * h))
            }
            // eyes / mouth guides
            fun pt(x: Float, y: Float): Offset {
                val p = FaceRetarget.displace(x, y, expr)
                return Offset(p.first * w, p.second * h)
            }
            drawCircle(Color.Black, 7f, pt(0.32f, 0.38f))
            drawCircle(Color.Black, 7f, pt(0.68f, 0.38f))
            drawLine(Color(0xFFB03050), pt(0.32f, 0.72f), pt(0.68f, 0.72f), 5f)
        }
        Text("شبكة الوجه بتتحرك بنفس رياضيات الإخراج. على صورتك بتتطبق " +
            "على معالم الوجه الحقيقية.", fontSize = 12.sp)

        // ---- Depth live test ----
        var phase by remember { mutableFloatStateOf(0.6f) }
        Text("اختبار عمق عبد", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text("حركة الكاميرا ${"%.0f".format(phase * 100)}%")
        Slider(phase, { phase = it }, valueRange = -1f..1f)
        Canvas(Modifier.fillMaxWidth().height(160.dp)) {
            val w = size.width; val h = size.height
            // three depth layers shift by true depth parallax formula
            val layers = listOf(
                Triple(0.15f, Color(0xFFB9CFE8), 0.25f),
                Triple(0.55f, Color(0xFF6E9CC4), 0.55f),
                Triple(0.92f, Color(0xFF2E5A86), 0.85f))
            for ((depth, color, yFrac) in layers) {
                val shift = DepthPost.parallaxShift(depth, 36f, phase)
                drawCircle(color, radius = 34f + depth * 30f,
                    center = Offset(w * 0.5f + shift, h * yFrac))
            }
        }
        Text("القريب بيتحرك أكثر من البعيد — هيك بيشتغل البارالاكس بخريطة " +
            "العمق على صورتك ومشهدك.", fontSize = 12.sp)
        Button(enabled = busy.isEmpty(), onClick = {
            busy = "depth"
            scope.launch {
                try {
                    val bmp = Bitmap.createBitmap(256, 192, Bitmap.Config.ARGB_8888)
                    val c = AndroidCanvas(bmp); val paint = Paint()
                    paint.color = android.graphics.Color.rgb(135, 190, 235)
                    c.drawRect(0f, 0f, 256f, 110f, paint)
                    paint.color = android.graphics.Color.rgb(90, 160, 90)
                    c.drawRect(0f, 110f, 256f, 192f, paint)
                    paint.color = android.graphics.Color.rgb(200, 60, 60)
                    c.drawCircle(128f, 120f, 42f, paint)
                    val depth = withContext(Dispatchers.Default) {
                        OwnModelRuntime.depthMap(context, bmp)
                    }
                    val center = depth[120 * 256 + 128]
                    val corner = depth[10 * 256 + 10]
                    onMessage("عمق عبد اشتغل: عمق الكرة القريبة ${"%.2f".format(center)} " +
                        "مقابل السماء البعيدة ${"%.2f".format(corner)} (1 = الأقرب).")
                } catch (e: Exception) {
                    onMessage("تعذّر نموذج العمق: ${e.message}. البديل بارالاكس الطبقات شغال.")
                } finally { busy = "" }
            }
        }) { Text(if (busy == "depth") "عم يحسب العمق…" else "🏔️ اختبر عمق عبد فعلياً") }
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            onMessage("نماذج عبد: الصوت ${if (voiceOn) "مفعّل" else "مطفأ (صوت التلفون)"}، " +
                "الوجه ${if (faceOn) "مفعّل" else "مطفأ"}، " +
                "العمق ${if (depthOn) "مفعّل" else "مطفأ (بارالاكس طبقات)"}. " +
                "المفاتيح بتنحفظ وبتتطبق بقصة بضغطة واحدة والمشهد السريع.")
        }) { Text("تأكيد حالة النماذج") }
    }
}
