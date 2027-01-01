package com.abd.cinematicengine

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v1.8 «🏗️ جناح البناء بالكود»: a code-drawn 2D/2.5D scene builder.
 * Fixed-identity character, code-drawn places/sky/weather/camera/fx,
 * synthesised sound, multi-scene editing, live preview and background
 * vertical export with black/silent/overlap guards. No generated images,
 * no external assets, no account, no key, and no claimed narration:
 * the sound is a code-synthesised pad/ambience and the words are on screen.
 */

enum class WingPlace(val label: String, val paramLabel: String) {
    WORKSHOP("ورشة", "قوة نار الكور"),
    HOUSE("بيت", "عدد الشبابيك"),
    WALL("سور", "ارتفاع السور"),
    TOWER("برج", "ارتفاع البرج"),
    DOME("قبة", "عدد الأقواس"),
    STREET("شارع/سوق", "عدد المحلات"),
    MOUNTAIN("جبل", "عدد الشجر"),
    SEA("بحر", "قوة الموج"),
    TREE("شجرة", "حجم الشجرة")
}

enum class WingSky(val label: String) { DAY("نهار"), SUNSET("غروب"), NIGHT("ليل") }
enum class WingWeather(val label: String) {
    CLEAR("صافي"), CLOUDS("غيوم"), RAIN("مطر"), FOG("ضباب")
}
enum class WingPose(val label: String) {
    STAND("واقف"), WALK("يمشي"), WORK("يشتغل"), WAVE("يلوّح"),
    FLY("يطير/ينزلق"), SIT("قاعد"), POINT("يشير")
}
enum class WingExpression(val label: String) {
    CALM("هادئ"), SMILE("مبتسم"), DETERMINED("مصمّم"),
    SURPRISED("متفاجئ"), SAD("حزين")
}
enum class WingFx(val label: String) {
    NONE("بلا مؤثر"), SPARKS("شرر"), FIRE("نار"), SMOKE("دخان"), DUST("غبار")
}
enum class WingCamera(val label: String) {
    STATIC("ثابتة"), PAN("تحريك"), ZOOM_IN("تقريب"), ZOOM_OUT("إبعاد")
}
enum class WingTransition(val label: String) {
    CUT("قصّ"), FADE("تلاشي"), SLIDE("انزلاق"), ZOOM("تقريب انتقالي")
}
enum class WingProp(val label: String) {
    NONE("بلا أداة"), WINGS("جناحان"), HAMMER("مطرقة"),
    LANTERN("فانوس"), SCROLL("لفافة")
}
enum class WingHair(val label: String) {
    SHORT("شعر قصير"), LONG("شعر طويل"), BALD("أصلع"),
    TURBAN("عمامة"), CAP("قبعة")
}
enum class WingSound(val label: String) {
    PAD("وسادة هادئة"), WIND("ريح"), SEA("بحر"),
    WORKSHOP("ورشة وطرق"), NIGHT("ليل هادئ")
}

/** One fixed identity reused in every scene: face, hair, clothes, colours. */
data class WingCharacter(
    val skin: Int = 1,
    val hair: WingHair = WingHair.TURBAN,
    val hairColor: Int = 0,
    val shirt: Int = 2,
    val pants: Int = 1,
    val beard: Boolean = true,
    val glasses: Boolean = false
) {
    companion object {
        val SKINS = listOf(0xFFF2C9A0.toInt(), 0xFFE0AC7E.toInt(), 0xFFC68642.toInt(), 0xFF8D5524.toInt())
        val SKIN_LABELS = listOf("فاتح", "قمحي", "أسمر", "داكن")
        val HAIR_COLORS = listOf(0xFF2B2118.toInt(), 0xFF000000.toInt(), 0xFF6B4423.toInt(), 0xFFB8B8B8.toInt(), 0xFFF5F0E6.toInt())
        val HAIR_LABELS = listOf("بني غامق", "أسود", "بني", "أبيض", "عمامة بيضاء")
        val SHIRTS = listOf(0xFFB03A2E.toInt(), 0xFF2471A3.toInt(), 0xFF7D6608.toInt(), 0xFF1E8449.toInt(), 0xFF6C3483.toInt(), 0xFFF5F0E6.toInt())
        val SHIRT_LABELS = listOf("أحمر", "أزرق", "ذهبي", "أخضر", "بنفسجي", "أبيض")
        val PANTS = listOf(0xFF2E4057.toInt(), 0xFF4A3728.toInt(), 0xFF1C1C1C.toInt(), 0xFF7E5109.toInt())
        val PANTS_LABELS = listOf("كحلي", "بني", "أسود", "خردلي")
    }
}

data class WingScene(
    val text: String = "اكتب جملة المشهد هنا.",
    val place: WingPlace = WingPlace.WORKSHOP,
    val placeParam: Int = 3,
    val sky: WingSky = WingSky.DAY,
    val weather: WingWeather = WingWeather.CLEAR,
    val pose: WingPose = WingPose.STAND,
    val expression: WingExpression = WingExpression.CALM,
    val fx: WingFx = WingFx.NONE,
    val camera: WingCamera = WingCamera.STATIC,
    val transition: WingTransition = WingTransition.FADE,
    val prop: WingProp = WingProp.NONE,
    val durationSec: Double = 5.0
)

data class WingProject(
    val title: String = "فيلم مرسوم بالكود",
    val character: WingCharacter = WingCharacter(),
    val scenes: List<WingScene> = listOf(WingScene()),
    val sound: WingSound = WingSound.PAD,
    val note: String = ""
) {
    val totalSec: Double get() = scenes.sumOf { it.durationSec }
    fun sceneStarts(): List<Double> {
        val out = ArrayList<Double>(); var acc = 0.0
        for (s in scenes) { out.add(acc); acc += s.durationSec }
        return out
    }
    /** Index + local progress (0..1) at absolute time [t]. */
    fun sceneAt(t: Double): Pair<Int, Double> {
        if (scenes.isEmpty()) return 0 to 0.0
        var acc = 0.0
        for ((i, s) in scenes.withIndex()) {
            if (t < acc + s.durationSec || i == scenes.lastIndex) {
                return i to ((t - acc) / s.durationSec).coerceIn(0.0, 1.0)
            }
            acc += s.durationSec
        }
        return scenes.lastIndex to 1.0
    }
}

object WingProjectOps {
    fun addScene(p: WingProject, after: Int): WingProject {
        val list = p.scenes.toMutableList()
        val base = list.getOrNull(after) ?: WingScene()
        list.add((after + 1).coerceIn(0, list.size), base.copy(text = "مشهد جديد، اكتب جملته."))
        return p.copy(scenes = list)
    }
    fun removeScene(p: WingProject, index: Int): WingProject {
        if (p.scenes.size <= 1 || index !in p.scenes.indices) return p
        return p.copy(scenes = p.scenes.filterIndexed { i, _ -> i != index })
    }
    fun duplicateScene(p: WingProject, index: Int): WingProject {
        val s = p.scenes.getOrNull(index) ?: return p
        val list = p.scenes.toMutableList(); list.add(index + 1, s)
        return p.copy(scenes = list)
    }
    fun moveScene(p: WingProject, index: Int, delta: Int): WingProject {
        val target = index + delta
        if (index !in p.scenes.indices || target !in p.scenes.indices) return p
        val list = p.scenes.toMutableList()
        val item = list.removeAt(index); list.add(target, item)
        return p.copy(scenes = list)
    }
    fun updateScene(p: WingProject, index: Int, scene: WingScene): WingProject =
        if (index in p.scenes.indices)
            p.copy(scenes = p.scenes.mapIndexed { i, s -> if (i == index) scene else s })
        else p
}

/** Persistence codec (SharedPreferences string). Pure and unit-tested. */
object WingCodec {
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun dec(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (e: Exception) { s }

    fun encode(p: WingProject): String {
        val c = p.character
        val head = listOf(
            enc(p.title), p.sound.name, enc(p.note),
            c.skin.toString(), c.hair.name, c.hairColor.toString(),
            c.shirt.toString(), c.pants.toString(), c.beard.toString(), c.glasses.toString()
        ).joinToString("|")
        val scenes = p.scenes.joinToString("\n") { s ->
            listOf(
                enc(s.text), s.place.name, s.placeParam.toString(), s.sky.name,
                s.weather.name, s.pose.name, s.expression.name, s.fx.name,
                s.camera.name, s.transition.name, s.prop.name, s.durationSec.toString()
            ).joinToString("|")
        }
        return head + "\n" + scenes
    }

    fun decode(raw: String): WingProject? {
        if (raw.isBlank()) return null
        return try {
            val lines = raw.lines().filter { it.isNotEmpty() }
            val h = lines.first().split("|")
            fun <T : Enum<T>> enumOf(values: Array<T>, name: String?, fallback: T): T =
                values.firstOrNull { it.name == name } ?: fallback
            val character = WingCharacter(
                skin = h.getOrNull(3)?.toIntOrNull() ?: 1,
                hair = enumOf(WingHair.values(), h.getOrNull(4), WingHair.TURBAN),
                hairColor = h.getOrNull(5)?.toIntOrNull() ?: 0,
                shirt = h.getOrNull(6)?.toIntOrNull() ?: 2,
                pants = h.getOrNull(7)?.toIntOrNull() ?: 1,
                beard = h.getOrNull(8) == "true",
                glasses = h.getOrNull(9) == "true"
            )
            val scenes = lines.drop(1).map { line ->
                val f = line.split("|")
                WingScene(
                    text = dec(f.getOrNull(0) ?: ""),
                    place = enumOf(WingPlace.values(), f.getOrNull(1), WingPlace.WORKSHOP),
                    placeParam = (f.getOrNull(2)?.toIntOrNull() ?: 3).coerceIn(1, 5),
                    sky = enumOf(WingSky.values(), f.getOrNull(3), WingSky.DAY),
                    weather = enumOf(WingWeather.values(), f.getOrNull(4), WingWeather.CLEAR),
                    pose = enumOf(WingPose.values(), f.getOrNull(5), WingPose.STAND),
                    expression = enumOf(WingExpression.values(), f.getOrNull(6), WingExpression.CALM),
                    fx = enumOf(WingFx.values(), f.getOrNull(7), WingFx.NONE),
                    camera = enumOf(WingCamera.values(), f.getOrNull(8), WingCamera.STATIC),
                    transition = enumOf(WingTransition.values(), f.getOrNull(9), WingTransition.FADE),
                    prop = enumOf(WingProp.values(), f.getOrNull(10), WingProp.NONE),
                    durationSec = (f.getOrNull(11)?.toDoubleOrNull() ?: 5.0).coerceIn(2.0, 10.0)
                )
            }
            if (scenes.isEmpty()) null else WingProject(
                title = dec(h.getOrNull(0) ?: "فيلم مرسوم بالكود"),
                character = character, scenes = scenes,
                sound = enumOf(WingSound.values(), h.getOrNull(1), WingSound.PAD),
                note = dec(h.getOrNull(2) ?: "")
            )
        } catch (e: Exception) { null }
    }
}

/** Pre-export guards: overlap/text fit, then black-frame and silent checks. */
object WingGuards {
    fun problems(p: WingProject): List<String> {
        val out = ArrayList<String>()
        if (p.title.isBlank()) out.add("العنوان فارغ، اكتب عنواناً قصيراً.")
        if (p.title.length > 60) out.add("العنوان طويل (${p.title.length} حرفاً)، قصّره تحت 60 حتى ما يتصادم مع المشهد.")
        if (p.scenes.isEmpty()) out.add("ما في مشاهد، أضف مشهداً واحداً على الأقل.")
        if (p.scenes.size > 24) out.add("المشاهد أكثر من 24، قصّر الفيلم حتى يخرج بسرعة معقولة على الهاتف.")
        p.scenes.forEachIndexed { i, s ->
            val n = i + 1
            if (s.text.isBlank()) out.add("المشهد $n بلا نص، اكتب جملة واحدة.")
            val lines = estimatedLines(s.text)
            if (lines > 3) out.add("نص المشهد $n طويل وبيعمل $lines أسطر وبيتصادم مع الصورة، قصّره لجملة واحدة.")
            val cps = s.text.length / s.durationSec
            if (s.text.isNotBlank() && cps > 16.0)
                out.add("نص المشهد $n سريع على مدته (${String.format("%.0f", cps)} حرفاً بالثانية)، قصّر النص أو طوّل المشهد.")
            if (s.durationSec < 2.0 || s.durationSec > 10.0)
                out.add("مدة المشهد $n خارج 2 إلى 10 ثوانٍ.")
        }
        if (p.note.length > 180) out.add("ملاحظة المصادر طويلة، قصّرها تحت 180 حرفاً حتى ما تتصادم مع الترجمة.")
        return out
    }
    fun estimatedLines(text: String): Int =
        if (text.isBlank()) 0 else max(1, (text.length + 27) / 28)

    /** Mean luminance 0..1 of sampled ARGB pixels; near 0 means black frame. */
    fun meanLuminance(pixels: IntArray): Double {
        if (pixels.isEmpty()) return 0.0
        var sum = 0.0
        for (px in pixels) {
            val r = (px shr 16) and 0xFF; val g = (px shr 8) and 0xFF; val b = px and 0xFF
            sum += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        }
        return sum / pixels.size
    }
    fun isBlackFrame(pixels: IntArray): Boolean = meanLuminance(pixels) < 0.02

    fun rms(pcm: FloatArray): Double {
        if (pcm.isEmpty()) return 0.0
        var sum = 0.0; for (v in pcm) sum += v.toDouble() * v
        return sqrt(sum / pcm.size)
    }
    fun isSilent(pcm: FloatArray): Boolean = rms(pcm) < 0.004
}

/** Camera + transition maths, pure so tests can pin them. */
object WingMotion {
    /** scale, xShift (design px) for a scene-local progress. */
    fun camera(camera: WingCamera, progress: Double): Pair<Double, Double> {
        val e = progress.coerceIn(0.0, 1.0)
        val smooth = e * e * (3 - 2 * e)
        return when (camera) {
            WingCamera.STATIC -> 1.0 to 0.0
            WingCamera.PAN -> 1.08 to (-46.0 + 92.0 * smooth)
            WingCamera.ZOOM_IN -> (1.0 + 0.22 * smooth) to 0.0
            WingCamera.ZOOM_OUT -> (1.22 - 0.22 * smooth) to 0.0
        }
    }
    /** 0 at scene start rising to 1 when the transition finished. */
    fun transitionProgress(transition: WingTransition, localSec: Double): Double =
        if (transition == WingTransition.CUT) 1.0
        else (localSec / 0.6).coerceIn(0.0, 1.0)
    fun hash01(seed: Int): Float {
        var x = seed * 1103515245 + 12345
        x = x xor (x ushr 13); x *= 1274126177; x = x xor (x ushr 16)
        return (x and 0xFFFF) / 65535f
    }
}

/**
 * Ready silent-history example on the 8-scene template:
 * «الجناح بلا ذيل» — the Ibn Firnas account, drawn by code.
 * One sentence per scene, «تروي المصادر» wording, no invented quote
 * attributed to him, and the account's limits stated in the note.
 * Sources: Anderson (earliest source, al-Muqtabis fragment),
 * Abbas ibn Firnas overview of the differing accounts, Saudi Aramco
 * World 1964 (popular account, context only). See project docs.
 */
object WingExample {
    fun ibnFirnas(): WingProject {
        val hero = WingCharacter(
            skin = 1, hair = WingHair.TURBAN, hairColor = 4,
            shirt = 2, pants = 1, beard = true, glasses = false
        )
        fun scene(
            text: String, place: WingPlace, param: Int, sky: WingSky,
            pose: WingPose, expr: WingExpression, fx: WingFx,
            camera: WingCamera, transition: WingTransition,
            prop: WingProp, dur: Double, weather: WingWeather = WingWeather.CLEAR
        ) = WingScene(text, place, param, sky, weather, pose, expr, fx, camera, transition, prop, dur)
        return WingProject(
            title = "الجناح بلا ذيل",
            character = hero,
            sound = WingSound.WIND,
            note = "تروي المصادر رواية مختلفة بالتفاصيل، وسنة 875 شائعة بالمراجع الحديثة وما بترد بالمقطع الأقدم. رسم توضيحي بالكود، مش إعادة تمثيل.",
            scenes = listOf(
                scene("قرطبة، نحو سنة 875. الإنسان ما بيطير، هيك كان معروف.",
                    WingPlace.STREET, 4, WingSky.SUNSET, WingPose.STAND,
                    WingExpression.DETERMINED, WingFx.DUST, WingCamera.PAN,
                    WingTransition.FADE, WingProp.NONE, 6.0),
                scene("إلا عباس بن فرناس، عالم وشاعر وصانع آلات بقرطبة الأموية.",
                    WingPlace.DOME, 4, WingSky.DAY, WingPose.POINT,
                    WingExpression.CALM, WingFx.NONE, WingCamera.ZOOM_IN,
                    WingTransition.SLIDE, WingProp.SCROLL, 6.0),
                scene("كسا نفسه ريشاً مثبتاً على حرير، وصنع جناحين محسوبي البنية.",
                    WingPlace.WORKSHOP, 4, WingSky.DAY, WingPose.WORK,
                    WingExpression.DETERMINED, WingFx.SPARKS, WingCamera.STATIC,
                    WingTransition.CUT, WingProp.WINGS, 7.0),
                scene("ومن جهة الرصافة، تروي الرواية أنه ارتفع عن الأرض فعلاً.",
                    WingPlace.TOWER, 5, WingSky.SUNSET, WingPose.FLY,
                    WingExpression.SURPRISED, WingFx.DUST, WingCamera.ZOOM_OUT,
                    WingTransition.ZOOM, WingProp.WINGS, 7.0),
                scene("تروي المصادر أنه حلّق أو انزلق بعيداً عن نقطة انطلاقه، والجناحان حملاه.",
                    WingPlace.STREET, 5, WingSky.DAY, WingPose.FLY,
                    WingExpression.SMILE, WingFx.NONE, WingCamera.PAN,
                    WingTransition.SLIDE, WingProp.WINGS, 7.0),
                scene("بس الهبوط ما كان محسوباً، وكان ناقصه شي واحد: الذيل.",
                    WingPlace.MOUNTAIN, 3, WingSky.NIGHT, WingPose.FLY,
                    WingExpression.SURPRISED, WingFx.SMOKE, WingCamera.ZOOM_IN,
                    WingTransition.FADE, WingProp.WINGS, 7.0, WingWeather.CLOUDS),
                scene("أصيب عند الهبوط، لأن الطائر لما يحط، بيحط على ذيله.",
                    WingPlace.TREE, 4, WingSky.SUNSET, WingPose.SIT,
                    WingExpression.SAD, WingFx.DUST, WingCamera.STATIC,
                    WingTransition.CUT, WingProp.WINGS, 6.0),
                scene("الجناح بيحملك للسما، والذيل هو اللي بينزّلك بسلام.",
                    WingPlace.DOME, 5, WingSky.SUNSET, WingPose.WAVE,
                    WingExpression.SMILE, WingFx.NONE, WingCamera.ZOOM_OUT,
                    WingTransition.FADE, WingProp.NONE, 6.0)
            )
        )
    }
    fun blank(): WingProject = WingProject(
        title = "فيلمي المرسوم بالكود",
        scenes = listOf(
            WingScene("هون بيبلّش الفيلم، عدّل الجملة والمكان والوضعية.",
                WingPlace.WORKSHOP, 3, WingSky.DAY, WingWeather.CLEAR,
                WingPose.WORK, WingExpression.DETERMINED, WingFx.SPARKS,
                WingCamera.ZOOM_IN, WingTransition.FADE, WingProp.HAMMER, 5.0)
        )
    )
}

/**
 * Code-synthesised soundtrack: pad chords + ambience (wind/sea/workshop/
 * night) + per-scene fx noise + transition whooshes. Honest limit, stated
 * in the wing: this is synthesised sound, NOT a voiceover.
 */
object WingAudio {
    private const val SR = 44100

    fun synth(p: WingProject): FloatArray {
        val total = max(1, (p.totalSec * SR).toInt())
        val out = FloatArray(total)
        // Pad: Am - F - C - G, one chord per ~4s, soft attack.
        val chords = listOf(
            listOf(220.0, 261.63, 329.63), listOf(174.61, 220.0, 261.63),
            listOf(261.63, 329.63, 392.0), listOf(196.0, 246.94, 293.66)
        )
        val padGain = when (p.sound) { WingSound.NIGHT -> 0.05; WingSound.PAD -> 0.085; else -> 0.06 }
        for (i in out.indices) {
            val t = i.toDouble() / SR
            val chord = chords[((t / 4.0).toInt()) % chords.size]
            val chordT = t % 4.0
            val env = min(1.0, chordT / 0.8) * min(1.0, (4.0 - chordT) / 0.8)
            var v = 0.0
            for (f in chord) v += sin(2 * PI * f * t) + 0.35 * sin(4 * PI * f * t)
            out[i] += (v / chord.size * padGain * env).toFloat()
        }
        // Deterministic noise source (LCG) for ambience + fx.
        var seed = 987654321
        fun noise(): Float {
            seed = seed * 1103515245 + 12345
            return (((seed ushr 9) and 0xFFFF) / 32767.5f) - 1f
        }
        var low = 0f
        for (i in out.indices) {
            val t = i.toDouble() / SR
            val n = noise()
            low += 0.04f * (n - low) // one-pole lowpass
            val amb = when (p.sound) {
                WingSound.PAD -> low * 0.012f
                WingSound.WIND -> low * (0.10f + 0.06f * sin(2 * PI * 0.13 * t).toFloat())
                WingSound.SEA -> low * (0.09f + 0.08f * max(0.0, sin(2 * PI * 0.09 * t)).toFloat())
                WingSound.WORKSHOP -> low * 0.03f
                WingSound.NIGHT -> low * 0.015f
            }
            out[i] += amb
            if (p.sound == WingSound.NIGHT) {
                // crickets: short 4.2kHz chirps in pulses
                val pulse = (t * 2.2) % 1.0
                if (pulse < 0.16) out[i] += (0.018 * sin(2 * PI * 4200 * t) *
                    sin(PI * pulse / 0.16)).toFloat()
            }
            if (p.sound == WingSound.WORKSHOP) {
                // hammer hits every 0.9s: metallic decaying partials
                val hitT = t % 0.9
                if (hitT < 0.22) {
                    val decay = kotlin.math.exp(-hitT * 22)
                    out[i] += (0.16 * decay * (sin(2 * PI * 1244 * t) +
                        0.6 * sin(2 * PI * 2093 * t) + 0.3 * n)).toFloat()
                }
            }
        }
        // Per-scene fx noise.
        val starts = p.sceneStarts()
        p.scenes.forEachIndexed { idx, s ->
            if (s.fx == WingFx.NONE) return@forEachIndexed
            val from = (starts[idx] * SR).toInt()
            val to = min(total, ((starts[idx] + s.durationSec) * SR).toInt())
            var fxLow = 0f
            for (i in from until to) {
                val n = noise(); fxLow += 0.08f * (n - fxLow)
                out[i] += when (s.fx) {
                    WingFx.SPARKS -> if (abs(n) > 0.93f) n * 0.10f else fxLow * 0.01f
                    WingFx.FIRE -> fxLow * 0.14f + if (abs(n) > 0.97f) n * 0.05f else 0f
                    WingFx.SMOKE -> fxLow * 0.05f
                    WingFx.DUST -> fxLow * 0.045f
                    WingFx.NONE -> 0f
                }
            }
        }
        // Transition whooshes + end chime from the existing synth.
        val events = ArrayList<AudioSynth.SfxEvent>()
        starts.drop(1).forEach { events.add(AudioSynth.SfxEvent(it, AudioSynth.Sfx.WHOOSH)) }
        events.add(AudioSynth.SfxEvent(max(0.1, p.totalSec - 1.2), AudioSynth.Sfx.CHIME))
        val sfx = AudioSynth.mix(p.totalSec, emptyList(), events, withPad = false)
        for (i in out.indices) if (i < sfx.size) out[i] += sfx[i] * 0.45f
        // Fade + peak normalise; never silent by construction.
        val fade = SR / 3
        for (i in 0 until min(fade, total)) {
            val g = i.toFloat() / fade
            out[i] *= g; out[total - 1 - i] *= g
        }
        var peak = 0f; for (v in out) peak = max(peak, abs(v))
        if (peak > 0.92f) { val g = 0.92f / peak; for (i in out.indices) out[i] *= g }
        return out
    }
}

/**
 * Code painter, design space 720x1280 scaled to any output size.
 * Layered 2.5D: sky, far silhouette (parallax), place, ground,
 * fixed-identity character, fx, weather, then untransformed text.
 */
object WingPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private fun mixColor(a: Int, b: Int, f: Float): Int {
        val t = f.coerceIn(0f, 1f)
        fun ch(shift: Int): Int {
            val ca = (a shr shift) and 0xFF; val cb = (b shr shift) and 0xFF
            return (ca + (cb - ca) * t).toInt()
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
    private fun withAlpha(color: Int, alpha: Int): Int =
        (alpha.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)

    @Synchronized
    fun draw(canvas: Canvas, w: Int, h: Int, p: WingProject, tSec: Double) {
        if (p.scenes.isEmpty()) return
        val (idx, progress) = p.sceneAt(tSec)
        val scene = p.scenes[idx]
        val local = tSec - p.sceneStarts()[idx]
        val s = w / 720f
        canvas.save(); canvas.scale(s, h / 1280f)
        // Camera + transition transform around centre.
        val (camScale, camX) = WingMotion.camera(scene.camera, progress)
        val tp = WingMotion.transitionProgress(scene.transition, local)
        var scale = camScale.toFloat(); var shiftX = camX.toFloat(); var shiftY = 0f
        when (scene.transition) {
            WingTransition.SLIDE -> shiftX += (1f - tp.toFloat()) * 720f
            WingTransition.ZOOM -> scale *= (0.82f + 0.18f * tp.toFloat())
            else -> Unit
        }
        canvas.save()
        canvas.translate(360f + shiftX, 640f + shiftY)
        canvas.scale(scale, scale)
        canvas.translate(-360f, -640f)
        drawSky(canvas, scene, tSec)
        drawFarLayer(canvas, scene, camX.toFloat() * 0.4f)
        drawPlace(canvas, scene, tSec)
        drawGround(canvas, scene)
        drawCharacter(canvas, p.character, scene, progress, tSec)
        drawFx(canvas, scene, tSec)
        drawWeather(canvas, scene, tSec)
        canvas.restore()
        if (scene.transition == WingTransition.FADE && tp < 1.0) {
            fill.color = withAlpha(0xFF0B1220.toInt(), ((1.0 - tp) * 255).toInt())
            canvas.drawRect(0f, 0f, 720f, 1280f, fill)
        }
        drawText(canvas, p, idx, scene)
        canvas.restore()
    }

    private fun drawSky(c: Canvas, scene: WingScene, t: Double) {
        val (top, mid, low) = when (scene.sky) {
            WingSky.DAY -> Triple(0xFF3E9BE9.toInt(), 0xFF8FD0F5.toInt(), 0xFFE8F7FF.toInt())
            WingSky.SUNSET -> Triple(0xFF3B2E63.toInt(), 0xFFD96C47.toInt(), 0xFFF7C873.toInt())
            WingSky.NIGHT -> Triple(0xFF0A1230.toInt(), 0xFF16264F.toInt(), 0xFF2A3D66.toInt())
        }
        val bands = 24
        for (i in 0 until bands) {
            val f = i.toFloat() / (bands - 1)
            fill.color = if (f < 0.55f) mixColor(top, mid, f / 0.55f)
            else mixColor(mid, low, (f - 0.55f) / 0.45f)
            c.drawRect(0f, i * 1280f / bands, 720f, (i + 1) * 1280f / bands + 1f, fill)
        }
        if (scene.sky == WingSky.NIGHT) {
            for (i in 0 until 90) {
                val x = WingMotion.hash01(i * 7 + 1) * 720f
                val y = WingMotion.hash01(i * 13 + 5) * 620f
                val tw = 0.5f + 0.5f * sin(t * 2 + i).toFloat()
                fill.color = withAlpha(0xFFFFFFFF.toInt(), (120 + 120 * tw).toInt())
                c.drawCircle(x, y, 1.6f + WingMotion.hash01(i) * 2f, fill)
            }
            fill.color = 0xFFF6EFD8.toInt(); c.drawCircle(590f, 170f, 46f, fill)
            fill.color = mixColor(0xFF0A1230.toInt(), 0xFF16264F.toInt(), 0.4f)
            c.drawCircle(568f, 155f, 40f, fill)
        } else {
            val sunY = if (scene.sky == WingSky.DAY) 175f else 560f
            val sunX = if (scene.sky == WingSky.DAY) 580f else 360f
            fill.color = withAlpha(0xFFFFD54F.toInt(), 70)
            c.drawCircle(sunX, sunY, 105f, fill)
            fill.color = if (scene.sky == WingSky.DAY) 0xFFFFE082.toInt() else 0xFFFF9E57.toInt()
            c.drawCircle(sunX, sunY, 58f, fill)
            // birds
            stroke.color = withAlpha(0xFF243447.toInt(), 190); stroke.strokeWidth = 4f
            for (i in 0 until 4) {
                val bx = ((WingMotion.hash01(i * 31) * 720f + t * 26f) % 780f).toFloat() - 30f
                val by = 150f + i * 44f + sin(t * 3 + i * 2).toFloat() * 8f
                val flap = sin(t * 9 + i * 3).toFloat() * 7f
                val path = Path()
                path.moveTo(bx - 20f, by - flap); path.quadTo(bx, by + 8f, bx + 2f, by)
                path.quadTo(bx + 12f, by + 8f, bx + 24f, by - flap)
                c.drawPath(path, stroke)
            }
        }
        val cloudCount = when (scene.weather) {
            WingWeather.CLEAR -> 3; WingWeather.CLOUDS -> 9
            WingWeather.RAIN -> 8; WingWeather.FOG -> 5
        }
        val cloudColor = when (scene.sky) {
            WingSky.DAY -> 0xFFFFFFFF.toInt(); WingSky.SUNSET -> 0xFFF6C9A8.toInt()
            WingSky.NIGHT -> 0xFF33477A.toInt()
        }
        for (i in 0 until cloudCount) {
            val speed = 9f + WingMotion.hash01(i * 3) * 14f
            val cx = ((WingMotion.hash01(i * 17 + 2) * 900f + t * speed) % 980f).toFloat() - 130f
            val cy = 90f + WingMotion.hash01(i * 23 + 4) * 330f
            val r = 34f + WingMotion.hash01(i * 29) * 42f
            fill.color = withAlpha(cloudColor, if (scene.weather == WingWeather.RAIN) 225 else 200)
            c.drawCircle(cx, cy, r, fill); c.drawCircle(cx + r * 0.9f, cy + 8f, r * 0.75f, fill)
            c.drawCircle(cx - r * 0.9f, cy + 10f, r * 0.7f, fill)
            c.drawRoundRect(RectF(cx - r * 1.5f, cy, cx + r * 1.6f, cy + r * 0.75f), r * 0.4f, r * 0.4f, fill)
        }
    }

    private fun drawFarLayer(c: Canvas, scene: WingScene, parallax: Float) {
        val color = when (scene.sky) {
            WingSky.DAY -> 0xFF7FB2D9.toInt(); WingSky.SUNSET -> 0xFF8A5570.toInt()
            WingSky.NIGHT -> 0xFF1D2C52.toInt()
        }
        fill.color = withAlpha(color, 210)
        val path = Path(); path.moveTo(-80f, 980f)
        for (i in 0..8) {
            val x = -80f + i * 110f - parallax
            val peak = 700f + WingMotion.hash01(i * 41 + scene.place.ordinal * 7) * 190f
            path.lineTo(x + 55f, peak); path.lineTo(x + 110f, 920f)
        }
        path.lineTo(800f, 980f); path.close(); c.drawPath(path, fill)
    }

    private fun drawGround(c: Canvas, scene: WingScene) {
        val (a, b) = when (scene.place) {
            WingPlace.SEA -> 0xFF1B7FA8.toInt() to 0xFF0E5A7D.toInt()
            WingPlace.MOUNTAIN, WingPlace.TREE -> 0xFF4E9A51.toInt() to 0xFF2F6B35.toInt()
            WingPlace.STREET -> 0xFF9A8B78.toInt() to 0xFF6E6152.toInt()
            else -> 0xFFC2A878.toInt() to 0xFF96794F.toInt()
        }
        val lit = when (scene.sky) {
            WingSky.DAY -> 1f; WingSky.SUNSET -> 0.82f; WingSky.NIGHT -> 0.5f
        }
        for (i in 0 until 8) {
            fill.color = mixColor(mixColor(a, 0xFF000000.toInt(), 1f - lit),
                mixColor(b, 0xFF000000.toInt(), 1f - lit), i / 7f)
            c.drawRect(0f, 980f + i * 38f, 720f, 980f + (i + 1) * 38f + 1f, fill)
        }
        if (scene.place == WingPlace.STREET) {
            fill.color = withAlpha(0xFF5A4E40.toInt(), 200)
            val road = Path()
            road.moveTo(250f, 980f); road.lineTo(470f, 980f)
            road.lineTo(640f, 1280f); road.lineTo(80f, 1280f); road.close()
            c.drawPath(road, fill)
            fill.color = withAlpha(0xFFF5E9C9.toInt(), 220)
            for (i in 0 until 4) {
                val y = 1010f + i * 72f; val wdt = 10f + i * 5f
                c.drawRect(360f - wdt / 2, y, 360f + wdt / 2, y + 34f + i * 6f, fill)
            }
        }
    }

    private fun building(c: Canvas, x: Float, yBase: Float, wdt: Float, hgt: Float,
                         wall: Int, roof: Int, windows: Int, lit: Boolean) {
        fill.color = wall; c.drawRect(x, yBase - hgt, x + wdt, yBase, fill)
        fill.color = roof
        val roofPath = Path()
        roofPath.moveTo(x - 18f, yBase - hgt); roofPath.lineTo(x + wdt / 2, yBase - hgt - hdt(wdt))
        roofPath.lineTo(x + wdt + 18f, yBase - hgt); roofPath.close(); c.drawPath(roofPath, fill)
        fill.color = if (lit) 0xFFFFD54F.toInt() else 0xFF33506B.toInt()
        val cols = max(1, windows)
        for (i in 0 until cols) {
            val wx = x + wdt * (i + 1) / (cols + 1) - 17f
            c.drawRoundRect(RectF(wx, yBase - hgt + 46f, wx + 34f, yBase - hgt + 98f), 8f, 8f, fill)
        }
        fill.color = 0xFF5D4037.toInt()
        c.drawRoundRect(RectF(x + wdt / 2 - 27f, yBase - 108f, x + wdt / 2 + 27f, yBase), 22f, 22f, fill)
    }
    private fun hdt(wdt: Float): Float = wdt * 0.34f

    private fun drawPlace(c: Canvas, scene: WingScene, t: Double) {
        val p = scene.placeParam
        val night = scene.sky == WingSky.NIGHT
        val lit = night || scene.sky == WingSky.SUNSET
        when (scene.place) {
            WingPlace.WORKSHOP -> {
                building(c, 105f, 985f, 510f, 380f, 0xFF8D6E63.toInt(), 0xFF4E342E.toInt(), 2, lit)
                // chimney + forge arch with living fire
                fill.color = 0xFF6D4C41.toInt(); c.drawRect(505f, 470f, 565f, 640f, fill)
                fill.color = 0xFF2B1B12.toInt()
                c.drawRoundRect(RectF(150f, 760f, 330f, 985f), 80f, 80f, fill)
                val flick = 0.85f + 0.3f * sin(t * 11).toFloat()
                for (i in 0 until 5) {
                    val fx = 185f + i * 28f
                    val fh = (90f + p * 16f) * flick * (0.7f + WingMotion.hash01(i * 3) * 0.5f)
                    fill.color = listOf(0xFFFF7043.toInt(), 0xFFFFA726.toInt(), 0xFFFFD54F.toInt())[i % 3]
                    val flame = Path()
                    flame.moveTo(fx - 17f, 975f)
                    flame.quadTo(fx - 14f, 975f - fh * 0.6f, fx, 975f - fh)
                    flame.quadTo(fx + 14f, 975f - fh * 0.6f, fx + 17f, 975f)
                    flame.close(); c.drawPath(flame, fill)
                }
                // anvil + sign
                fill.color = 0xFF37474F.toInt()
                c.drawRect(470f, 905f, 590f, 935f, fill); c.drawRect(505f, 935f, 555f, 985f, fill)
                val horn = Path(); horn.moveTo(590f, 905f); horn.lineTo(650f, 922f); horn.lineTo(590f, 935f)
                horn.close(); c.drawPath(horn, fill)
                fill.color = 0xFFFFB020.toInt()
                c.drawRoundRect(RectF(285f, 640f, 435f, 700f), 12f, 12f, fill)
                textPaint.typeface = Fonts.typeface(FontKind.KUFI); textPaint.textSize = 36f
                textPaint.color = 0xFF2B1B12.toInt(); c.drawText("الورشة", 360f, 685f, textPaint)
            }
            WingPlace.HOUSE -> {
                building(c, 130f, 985f, 460f, 360f + p * 22f, 0xFFF1E0C5.toInt(), 0xFFB03A2E.toInt(), p, lit)
                fill.color = 0xFF6D4C41.toInt(); c.drawRect(505f, 520f, 545f, 640f, fill)
                drawTreeShape(c, 640f, 985f, 0.62f, t)
            }
            WingPlace.WALL -> {
                val hgt = 300f + p * 55f
                fill.color = 0xFFB8A88F.toInt(); c.drawRect(20f, 985f - hgt, 700f, 985f, fill)
                fill.color = 0xFF9A8A6E.toInt()
                var x = 20f
                while (x < 680f) { c.drawRect(x, 985f - hgt - 42f, x + 44f, 985f - hgt, fill); x += 76f }
                stroke.color = withAlpha(0xFF7A6A50.toInt(), 160); stroke.strokeWidth = 3f
                var row = 0
                while (985f - hgt + 60f + row * 62f < 970f) {
                    val y = 985f - hgt + 60f + row * 62f
                    c.drawLine(20f, y, 700f, y, stroke); row++
                }
                fill.color = 0xFF3E2F22.toInt()
                c.drawRoundRect(RectF(285f, 985f - 240f, 435f, 985f), 70f, 70f, fill)
                for (tx in listOf(45f, 585f)) {
                    fill.color = 0xFFA08B6C.toInt(); c.drawRect(tx, 985f - hgt - 130f, tx + 90f, 985f, fill)
                    fill.color = 0xFF8A3324.toInt()
                    val cone = Path(); cone.moveTo(tx - 14f, 985f - hgt - 130f)
                    cone.lineTo(tx + 45f, 985f - hgt - 225f); cone.lineTo(tx + 104f, 985f - hgt - 130f)
                    cone.close(); c.drawPath(cone, fill)
                    fill.color = if (lit) 0xFFFFD54F.toInt() else 0xFF33506B.toInt()
                    c.drawRoundRect(RectF(tx + 28f, 985f - hgt - 95f, tx + 62f, 985f - hgt - 45f), 8f, 8f, fill)
                }
                drawFlag(c, 360f, 985f - hgt - 42f, t)
            }
            WingPlace.TOWER -> {
                val hgt = 430f + p * 62f
                fill.color = 0xFFC9B99B.toInt()
                val body = Path()
                body.moveTo(255f, 985f); body.lineTo(295f, 985f - hgt)
                body.lineTo(425f, 985f - hgt); body.lineTo(465f, 985f); body.close()
                c.drawPath(body, fill)
                fill.color = 0xFF8A3324.toInt()
                val cone = Path(); cone.moveTo(270f, 985f - hgt); cone.lineTo(360f, 985f - hgt - 150f)
                cone.lineTo(450f, 985f - hgt); cone.close(); c.drawPath(cone, fill)
                fill.color = if (lit) 0xFFFFD54F.toInt() else 0xFF33506B.toInt()
                for (i in 0 until p + 2) {
                    val y = 985f - hgt + 70f + i * (hgt - 160f) / (p + 2)
                    c.drawRoundRect(RectF(340f, y, 380f, y + 52f), 16f, 16f, fill)
                }
                fill.color = 0xFF5D4037.toInt()
                c.drawRoundRect(RectF(325f, 880f, 395f, 985f), 30f, 30f, fill)
                drawFlag(c, 360f, 985f - hgt - 150f, t)
                building(c, 40f, 985f, 180f, 210f, 0xFFF1E0C5.toInt(), 0xFF7E5109.toInt(), 1, lit)
                building(c, 500f, 985f, 180f, 250f, 0xFFF1E0C5.toInt(), 0xFF2471A3.toInt(), 1, lit)
            }
            WingPlace.DOME -> {
                building(c, 110f, 985f, 500f, 300f, 0xFFF5EAD2.toInt(), 0xFFD9C9A3.toInt(), p, lit)
                fill.color = 0xFF1E8449.toInt()
                c.drawArc(RectF(185f, 470f, 535f, 820f), 180f, 180f, true, fill)
                stroke.color = withAlpha(0xFFFFFFFF.toInt(), 90); stroke.strokeWidth = 5f
                for (i in -2..2) c.drawLine(360f + i * 58f, 500f, 360f + i * 82f, 680f, stroke)
                fill.color = 0xFFFFB020.toInt()
                c.drawRect(356f, 400f, 364f, 478f, fill); c.drawCircle(360f, 392f, 17f, fill)
                for (tx in listOf(70f, 590f)) {
                    fill.color = 0xFFF5EAD2.toInt(); c.drawRect(tx, 560f, tx + 58f, 985f, fill)
                    fill.color = 0xFF1E8449.toInt()
                    val cone = Path(); cone.moveTo(tx - 10f, 560f); cone.lineTo(tx + 29f, 455f)
                    cone.lineTo(tx + 68f, 560f); cone.close(); c.drawPath(cone, fill)
                    fill.color = if (lit) 0xFFFFD54F.toInt() else 0xFF33506B.toInt()
                    c.drawRoundRect(RectF(tx + 13f, 600f, tx + 45f, 665f), 12f, 12f, fill)
                }
            }
            WingPlace.STREET -> {
                val walls = listOf(0xFFF1E0C5.toInt(), 0xFFE8C39E.toInt(), 0xFFD9E6F2.toInt(), 0xFFF2D7D5.toInt(), 0xFFE4F0D8.toInt())
                val roofs = listOf(0xFFB03A2E.toInt(), 0xFF2471A3.toInt(), 0xFF7E5109.toInt(), 0xFF1E8449.toInt(), 0xFF6C3483.toInt())
                for (i in 0 until p) {
                    val left = i % 2 == 0
                    val depth = i / 2
                    val bw = 235f - depth * 38f; val bh = 430f - depth * 70f
                    val bx = if (left) -30f + depth * 62f else 720f - bw + 30f - depth * 62f
                    building(c, bx, 985f - depth * 26f, bw, bh, walls[i % walls.size], roofs[i % roofs.size], 2, lit)
                    // awning
                    fill.color = roofs[(i + 2) % roofs.size]
                    val ax = if (left) bx + bw - 95f else bx - 8f
                    val awn = Path(); awn.moveTo(ax, 985f - depth * 26f - 165f)
                    awn.lineTo(ax + 105f, 985f - depth * 26f - 165f)
                    awn.lineTo(ax + 92f, 985f - depth * 26f - 118f)
                    awn.lineTo(ax + 12f, 985f - depth * 26f - 118f); awn.close(); c.drawPath(awn, fill)
                }
                for (lx in listOf(150f, 570f)) {
                    stroke.color = 0xFF37474F.toInt(); stroke.strokeWidth = 9f
                    c.drawLine(lx, 985f, lx, 730f, stroke)
                    if (lit) { fill.color = withAlpha(0xFFFFD54F.toInt(), 80); c.drawCircle(lx, 712f, 52f, fill) }
                    fill.color = 0xFFFFD54F.toInt(); c.drawCircle(lx, 712f, 19f, fill)
                }
            }
            WingPlace.MOUNTAIN -> {
                val peaks = listOf(Triple(40f, 520f, 380f), Triple(230f, 380f, 560f), Triple(470f, 560f, 330f))
                for ((x, top, wdt) in peaks) {
                    fill.color = if (night) 0xFF3D4E73.toInt() else 0xFF6E7F8D.toInt()
                    val m = Path(); m.moveTo(x, 985f); m.lineTo(x + wdt / 2, top)
                    m.lineTo(x + wdt, 985f); m.close(); c.drawPath(m, fill)
                    fill.color = 0xFFFFFFFF.toInt()
                    val snow = Path(); snow.moveTo(x + wdt / 2 - 52f, top + 92f)
                    snow.lineTo(x + wdt / 2, top); snow.lineTo(x + wdt / 2 + 52f, top + 92f)
                    snow.lineTo(x + wdt / 2 + 18f, top + 68f); snow.lineTo(x + wdt / 2 - 14f, top + 84f)
                    snow.close(); c.drawPath(snow, fill)
                }
                for (i in 0 until p * 3) {
                    val px = 40f + WingMotion.hash01(i * 19 + 3) * 640f
                    val py = 985f - WingMotion.hash01(i * 23) * 60f
                    drawPine(c, px, py, 0.7f + WingMotion.hash01(i * 7) * 0.7f)
                }
            }
            WingPlace.SEA -> {
                // boat riding the waves
                val bob = sin(t * 1.6).toFloat() * (4f + p * 2.5f)
                val bx = 470f; val by = 905f + bob
                fill.color = 0xFF6D4C41.toInt()
                val hull = Path(); hull.moveTo(bx - 105f, by); hull.lineTo(bx + 105f, by)
                hull.lineTo(bx + 68f, by + 52f); hull.lineTo(bx - 68f, by + 52f); hull.close()
                c.drawPath(hull, fill)
                stroke.color = 0xFF4E342E.toInt(); stroke.strokeWidth = 9f
                c.drawLine(bx, by, bx, by - 185f, stroke)
                fill.color = 0xFFFFFFFF.toInt()
                val sail = Path(); sail.moveTo(bx + 8f, by - 178f); sail.lineTo(bx + 8f, by - 18f)
                sail.lineTo(bx + 92f, by - 18f); sail.close(); c.drawPath(sail, fill)
                fill.color = 0xFFF2D7D5.toInt()
                val sail2 = Path(); sail2.moveTo(bx - 8f, by - 160f); sail2.lineTo(bx - 8f, by - 18f)
                sail2.lineTo(bx - 74f, by - 18f); sail2.close(); c.drawPath(sail2, fill)
                drawFlag(c, bx, by - 185f, t)
                // shore rocks left
                fill.color = 0xFF8A7A5F.toInt()
                c.drawCircle(70f, 985f, 95f, fill); c.drawCircle(155f, 1005f, 70f, fill)
                // animated wave crests over the water band
                stroke.color = withAlpha(0xFFFFFFFF.toInt(), 190); stroke.strokeWidth = 6f
                for (row in 0 until 4) {
                    val y = 1015f + row * 62f
                    var x = -40f + ((t * (26f + p * 9f) + row * 57f) % 130f).toFloat()
                    while (x < 740f) {
                        val wave = Path(); wave.moveTo(x, y)
                        wave.quadTo(x + 32f, y - 15f - p * 2.5f, x + 64f, y)
                        c.drawPath(wave, stroke); x += 130f
                    }
                }
            }
            WingPlace.TREE -> {
                drawTreeShape(c, 360f, 985f, 0.75f + p * 0.16f, t)
                drawPine(c, 90f, 985f, 1.15f); drawPine(c, 640f, 985f, 0.95f)
                building(c, 520f, 985f, 175f, 205f, 0xFFF1E0C5.toInt(), 0xFFB03A2E.toInt(), 1, lit)
            }
        }
    }

    private fun drawFlag(c: Canvas, x: Float, y: Float, t: Double) {
        stroke.color = 0xFF37474F.toInt(); stroke.strokeWidth = 6f
        c.drawLine(x, y, x, y - 62f, stroke)
        fill.color = 0xFFB03A2E.toInt()
        val wave = sin(t * 6).toFloat() * 7f
        val flag = Path(); flag.moveTo(x, y - 62f)
        flag.quadTo(x + 34f, y - 56f + wave, x + 68f, y - 48f + wave)
        flag.quadTo(x + 34f, y - 38f + wave, x, y - 32f); flag.close(); c.drawPath(flag, fill)
    }

    private fun drawPine(c: Canvas, x: Float, yBase: Float, scale: Float) {
        fill.color = 0xFF5D4037.toInt()
        c.drawRect(x - 7f * scale, yBase - 42f * scale, x + 7f * scale, yBase, fill)
        fill.color = 0xFF1E6B3A.toInt()
        for (i in 0 until 3) {
            val wdt = (86f - i * 20f) * scale; val top = yBase - (150f + i * 52f) * scale
            val tri = Path(); tri.moveTo(x - wdt / 2, top + 82f * scale)
            tri.lineTo(x, top); tri.lineTo(x + wdt / 2, top + 82f * scale); tri.close()
            c.drawPath(tri, fill)
        }
    }

    private fun drawTreeShape(c: Canvas, x: Float, yBase: Float, scale: Float, t: Double) {
        stroke.color = 0xFF5D4037.toInt(); stroke.strokeWidth = 34f * scale
        c.drawLine(x, yBase, x + 8f * scale, yBase - 235f * scale, stroke)
        stroke.strokeWidth = 17f * scale
        c.drawLine(x, yBase - 175f * scale, x - 105f * scale, yBase - 290f * scale, stroke)
        c.drawLine(x + 6f * scale, yBase - 205f * scale, x + 115f * scale, yBase - 315f * scale, stroke)
        val sway = sin(t * 1.3).toFloat() * 5f * scale
        val greens = listOf(0xFF2E7D32.toInt(), 0xFF43A047.toInt(), 0xFF66BB6A.toInt())
        val blobs = listOf(
            Triple(0f, -385f, 132f), Triple(-118f, -315f, 96f), Triple(118f, -330f, 102f),
            Triple(-55f, -445f, 88f), Triple(66f, -452f, 84f)
        )
        blobs.forEachIndexed { i, (dx, dy, r) ->
            fill.color = greens[i % greens.size]
            c.drawCircle(x + (dx + sway) * scale, yBase + dy * scale, r * scale, fill)
        }
        fill.color = 0xFFE53935.toInt()
        for (i in 0 until 12) {
            val ax = x + (WingMotion.hash01(i * 37) * 300f - 150f + sway) * scale
            val ay = yBase - (300f + WingMotion.hash01(i * 43) * 190f) * scale
            c.drawCircle(ax, ay, 9f * scale, fill)
        }
    }

    private fun drawCharacter(c: Canvas, ch: WingCharacter, scene: WingScene,
                              progress: Double, t: Double) {
        val skin = WingCharacter.SKINS[ch.skin.coerceIn(0, WingCharacter.SKINS.lastIndex)]
        val hairColor = WingCharacter.HAIR_COLORS[ch.hairColor.coerceIn(0, WingCharacter.HAIR_COLORS.lastIndex)]
        val shirt = WingCharacter.SHIRTS[ch.shirt.coerceIn(0, WingCharacter.SHIRTS.lastIndex)]
        val pants = WingCharacter.PANTS[ch.pants.coerceIn(0, WingCharacter.PANTS.lastIndex)]
        val flying = scene.pose == WingPose.FLY
        val cx = when (scene.pose) {
            WingPose.FLY -> (150f + progress.toFloat() * 420f)
            WingPose.WALK -> 285f + progress.toFloat() * 150f
            WingPose.WORK -> 430f
            else -> 360f
        }
        val groundY = 985f
        val bob = when (scene.pose) {
            WingPose.WALK -> abs(sin(t * 7)).toFloat() * -9f
            WingPose.FLY -> sin(t * 2.4).toFloat() * 16f
            else -> sin(t * 1.8).toFloat() * 3f
        }
        val hipY = when (scene.pose) {
            WingPose.FLY -> 585f + bob
            WingPose.SIT -> 900f
            else -> 800f + bob
        }
        // shadow (smaller/fainter when flying: 2.5D height cue)
        fill.color = withAlpha(0xFF000000.toInt(), if (flying) 55 else 95)
        val shW = if (flying) 105f else 150f
        c.drawOval(RectF(cx - shW / 2, groundY - 16f, cx + shW / 2, groundY + 18f), fill)

        c.save()
        if (flying) { c.translate(cx, hipY); c.rotate(-14f); c.translate(-cx, -hipY) }
        // wings behind the body
        if (scene.prop == WingProp.WINGS) {
            val flap = sin(t * (if (flying) 5.5 else 2.0)).toFloat()
            for (side in listOf(-1f, 1f)) {
                for (feather in 0 until 5) {
                    val ang = side * (0.5f + feather * 0.24f + flap * 0.16f)
                    val len = 215f - feather * 20f
                    val ex = cx + side * 26f + sin(ang.toDouble()).toFloat() * len * side * -1f * -1f
                    val ey = hipY - 118f - cos(ang.toDouble()).toFloat() * len * 0.62f + feather * 17f
                    stroke.color = mixColor(0xFFFFFFFF.toInt(), 0xFFB9C9D6.toInt(), feather / 5f)
                    stroke.strokeWidth = 21f - feather * 2f
                    c.drawLine(cx + side * 24f, hipY - 112f, ex, ey, stroke)
                }
            }
            fill.color = 0xFF8D6E63.toInt()
            c.drawRoundRect(RectF(cx - 42f, hipY - 140f, cx + 42f, hipY - 88f), 16f, 16f, fill)
        }
        // legs
        stroke.color = pants; stroke.strokeWidth = 30f
        val walkSwing = sin(t * 7).toFloat() * 52f
        when (scene.pose) {
            WingPose.WALK -> {
                c.drawLine(cx - 20f, hipY, cx - 20f + walkSwing, groundY - 8f, stroke)
                c.drawLine(cx + 20f, hipY, cx + 20f - walkSwing, groundY - 8f, stroke)
            }
            WingPose.FLY -> {
                c.drawLine(cx - 18f, hipY, cx - 62f, hipY + 128f, stroke)
                c.drawLine(cx + 18f, hipY, cx - 30f, hipY + 140f, stroke)
            }
            WingPose.SIT -> {
                c.drawLine(cx - 22f, hipY, cx - 78f, hipY + 34f, stroke)
                c.drawLine(cx - 78f, hipY + 34f, cx - 78f, groundY - 6f, stroke)
                c.drawLine(cx + 22f, hipY, cx + 82f, hipY + 34f, stroke)
                c.drawLine(cx + 82f, hipY + 34f, cx + 82f, groundY - 6f, stroke)
            }
            else -> {
                c.drawLine(cx - 22f, hipY, cx - 34f, groundY - 8f, stroke)
                c.drawLine(cx + 22f, hipY, cx + 34f, groundY - 8f, stroke)
            }
        }
        // torso
        val shoulderY = hipY - 148f
        fill.color = shirt
        c.drawRoundRect(RectF(cx - 58f, shoulderY, cx + 58f, hipY + 26f), 34f, 34f, fill)
        fill.color = mixColor(shirt, 0xFF000000.toInt(), 0.28f)
        c.drawRect(cx - 58f, hipY - 8f, cx + 58f, hipY + 14f, fill)
        fill.color = 0xFFFFB020.toInt(); c.drawRect(cx - 16f, hipY - 6f, cx + 16f, hipY + 12f, fill)
        // arms by pose (sleeve then skin hand)
        fun arm(sx: Float, ex: Float, ey: Float, hx: Float, hy: Float) {
            stroke.color = shirt; stroke.strokeWidth = 27f
            c.drawLine(sx, shoulderY + 24f, ex, ey, stroke)
            stroke.color = skin; stroke.strokeWidth = 21f
            c.drawLine(ex, ey, hx, hy, stroke)
            fill.color = skin; c.drawCircle(hx, hy, 15f, fill)
        }
        val workSwing = sin(t * 5.2).toFloat()
        var handR = cx + 92f to hipY - 28f
        when (scene.pose) {
            WingPose.WAVE -> {
                arm(cx - 50f, cx - 88f, shoulderY + 78f, cx - 92f, hipY - 18f)
                val wv = sin(t * 8).toFloat() * 20f
                arm(cx + 50f, cx + 96f, shoulderY - 34f, cx + 104f + wv, shoulderY - 112f)
                handR = cx + 104f + wv to shoulderY - 112f
            }
            WingPose.POINT -> {
                arm(cx - 50f, cx - 88f, shoulderY + 78f, cx - 92f, hipY - 18f)
                arm(cx + 50f, cx + 112f, shoulderY + 6f, cx + 168f, shoulderY - 14f)
                handR = cx + 168f to shoulderY - 14f
            }
            WingPose.WORK -> {
                arm(cx - 50f, cx - 84f, shoulderY + 82f, cx - 60f, hipY - 6f)
                val hx = cx + 96f + workSwing * 26f; val hy = shoulderY - 6f + workSwing * 58f
                arm(cx + 50f, cx + 88f, shoulderY + 52f, hx, hy); handR = hx to hy
            }
            WingPose.FLY -> {
                val flap = sin(t * 5.5).toFloat() * 30f
                arm(cx - 50f, cx - 122f, shoulderY + 30f + flap, cx - 168f, shoulderY + 52f + flap)
                arm(cx + 50f, cx + 122f, shoulderY + 30f - flap, cx + 168f, shoulderY + 52f - flap)
                handR = cx + 168f to shoulderY + 52f - flap
            }
            WingPose.WALK -> {
                val sw = sin(t * 7).toFloat() * 38f
                arm(cx - 50f, cx - 84f, shoulderY + 80f, cx - 88f - sw, hipY - 16f)
                arm(cx + 50f, cx + 84f, shoulderY + 80f, cx + 88f + sw, hipY - 16f)
                handR = cx + 88f + sw to hipY - 16f
            }
            WingPose.SIT -> {
                arm(cx - 50f, cx - 92f, shoulderY + 84f, cx - 80f, hipY + 22f)
                arm(cx + 50f, cx + 92f, shoulderY + 84f, cx + 80f, hipY + 22f)
                handR = cx + 80f to hipY + 22f
            }
            else -> {
                arm(cx - 50f, cx - 88f, shoulderY + 78f, cx - 92f, hipY - 18f)
                arm(cx + 50f, cx + 88f, shoulderY + 78f, cx + 92f, hipY - 18f)
            }
        }
        // hand props
        when (scene.prop) {
            WingProp.HAMMER -> {
                val (hx, hy) = handR
                stroke.color = 0xFF6D4C41.toInt(); stroke.strokeWidth = 13f
                c.drawLine(hx, hy, hx + 52f, hy - 66f, stroke)
                fill.color = 0xFF455A64.toInt()
                c.save(); c.translate(hx + 58f, hy - 74f); c.rotate(38f)
                c.drawRoundRect(RectF(-38f, -17f, 38f, 17f), 7f, 7f, fill); c.restore()
            }
            WingProp.LANTERN -> {
                val (hx, hy) = handR
                fill.color = withAlpha(0xFFFFD54F.toInt(), 85); c.drawCircle(hx + 8f, hy + 48f, 58f, fill)
                stroke.color = 0xFF37474F.toInt(); stroke.strokeWidth = 6f
                c.drawLine(hx, hy, hx + 8f, hy + 22f, stroke)
                fill.color = 0xFFFFD54F.toInt()
                c.drawRoundRect(RectF(hx - 15f, hy + 22f, hx + 31f, hy + 76f), 10f, 10f, fill)
                stroke.color = 0xFF37474F.toInt(); stroke.strokeWidth = 5f
                c.drawRoundRect(RectF(hx - 15f, hy + 22f, hx + 31f, hy + 76f), 10f, 10f, stroke)
            }
            WingProp.SCROLL -> {
                val (hx, hy) = handR
                fill.color = 0xFFF7ECD2.toInt()
                c.save(); c.translate(hx + 26f, hy + 8f); c.rotate(-14f)
                c.drawRoundRect(RectF(-52f, -34f, 52f, 34f), 9f, 9f, fill)
                stroke.color = 0xFF9A8A6E.toInt(); stroke.strokeWidth = 4f
                for (i in 0 until 3) c.drawLine(-36f, -16f + i * 16f, 36f, -16f + i * 16f, stroke)
                c.restore()
            }
            else -> Unit
        }
        // head: same face in every scene
        val headCy = shoulderY - 66f; val headR = 57f
        fill.color = skin
        c.drawCircle(cx - headR, headCy + 4f, 13f, fill)
        c.drawCircle(cx + headR, headCy + 4f, 13f, fill)
        c.drawCircle(cx, headCy, headR, fill)
        if (ch.beard) {
            fill.color = hairColor
            c.drawArc(RectF(cx - 50f, headCy - 8f, cx + 50f, headCy + 78f), 18f, 144f, true, fill)
            fill.color = skin
            c.drawOval(RectF(cx - 30f, headCy + 12f, cx + 30f, headCy + 52f), fill)
        }
        // cheeks
        fill.color = withAlpha(0xFFF1948A.toInt(), 130)
        c.drawCircle(cx - 34f, headCy + 22f, 11f, fill)
        c.drawCircle(cx + 34f, headCy + 22f, 11f, fill)
        // eyes + brows by expression
        val blink = (t % 3.7) > 3.55
        fill.color = 0xFF1C1C1C.toInt()
        for (side in listOf(-1f, 1f)) {
            val ex = cx + side * 21f
            if (blink || scene.expression == WingExpression.SMILE) {
                stroke.color = 0xFF1C1C1C.toInt(); stroke.strokeWidth = 5f
                val eye = Path(); eye.moveTo(ex - 10f, headCy - 2f)
                eye.quadTo(ex, headCy - 11f, ex + 10f, headCy - 2f); c.drawPath(eye, stroke)
            } else {
                val r = if (scene.expression == WingExpression.SURPRISED) 8.5f else 6.5f
                c.drawCircle(ex, headCy - 4f, r, fill)
                fill.color = 0xFFFFFFFF.toInt(); c.drawCircle(ex + 2.5f, headCy - 7f, 2.4f, fill)
                fill.color = 0xFF1C1C1C.toInt()
            }
            stroke.color = hairColor; stroke.strokeWidth = 6.5f
            val browY = headCy - 24f + when (scene.expression) {
                WingExpression.SURPRISED -> -8f; WingExpression.DETERMINED -> 4f
                WingExpression.SAD -> -3f; else -> 0f
            }
            val tilt = when (scene.expression) {
                WingExpression.DETERMINED -> side * -7f
                WingExpression.SAD -> side * 7f
                else -> 0f
            }
            c.drawLine(ex - 13f, browY - tilt, ex + 13f, browY + tilt, stroke)
        }
        // nose + mouth
        stroke.color = mixColor(skin, 0xFF000000.toInt(), 0.3f); stroke.strokeWidth = 5f
        c.drawLine(cx, headCy + 2f, cx - 4f, headCy + 17f, stroke)
        stroke.color = 0xFF7B2D26.toInt(); stroke.strokeWidth = 6f
        val mouth = Path()
        when (scene.expression) {
            WingExpression.SMILE -> {
                mouth.moveTo(cx - 19f, headCy + 30f)
                mouth.quadTo(cx, headCy + 50f, cx + 19f, headCy + 30f); c.drawPath(mouth, stroke)
            }
            WingExpression.SAD -> {
                mouth.moveTo(cx - 16f, headCy + 44f)
                mouth.quadTo(cx, headCy + 30f, cx + 16f, headCy + 44f); c.drawPath(mouth, stroke)
            }
            WingExpression.SURPRISED -> {
                fill.color = 0xFF7B2D26.toInt(); c.drawCircle(cx, headCy + 38f, 10f, fill)
            }
            WingExpression.DETERMINED -> c.drawLine(cx - 15f, headCy + 38f, cx + 15f, headCy + 38f, stroke)
            else -> {
                mouth.moveTo(cx - 14f, headCy + 34f)
                mouth.quadTo(cx, headCy + 43f, cx + 14f, headCy + 34f); c.drawPath(mouth, stroke)
            }
        }
        if (ch.glasses) {
            stroke.color = 0xFF263238.toInt(); stroke.strokeWidth = 5f
            c.drawCircle(cx - 21f, headCy - 4f, 19f, stroke)
            c.drawCircle(cx + 21f, headCy - 4f, 19f, stroke)
            c.drawLine(cx - 2f, headCy - 6f, cx + 2f, headCy - 6f, stroke)
        }
        // hair / turban / cap: part of the fixed identity
        when (ch.hair) {
            WingHair.SHORT -> {
                fill.color = hairColor
                c.drawArc(RectF(cx - headR, headCy - headR - 4f, cx + headR, headCy + 26f), 180f, 180f, true, fill)
            }
            WingHair.LONG -> {
                fill.color = hairColor
                c.drawArc(RectF(cx - headR - 7f, headCy - headR - 6f, cx + headR + 7f, headCy + 30f), 180f, 180f, true, fill)
                c.drawRoundRect(RectF(cx - headR - 12f, headCy - 24f, cx - headR + 13f, shoulderY + 44f), 16f, 16f, fill)
                c.drawRoundRect(RectF(cx + headR - 13f, headCy - 24f, cx + headR + 12f, shoulderY + 44f), 16f, 16f, fill)
            }
            WingHair.BALD -> {
                fill.color = withAlpha(0xFFFFFFFF.toInt(), 90)
                c.drawOval(RectF(cx - 30f, headCy - 50f, cx + 4f, headCy - 30f), fill)
            }
            WingHair.TURBAN -> {
                fill.color = hairColor
                c.drawOval(RectF(cx - 64f, headCy - 82f, cx + 64f, headCy - 14f), fill)
                stroke.color = mixColor(hairColor, 0xFF000000.toInt(), 0.22f); stroke.strokeWidth = 7f
                for (i in 0 until 3) {
                    val wrap = Path()
                    wrap.moveTo(cx - 58f, headCy - 34f - i * 15f)
                    wrap.quadTo(cx, headCy - 52f - i * 15f, cx + 58f, headCy - 34f - i * 15f)
                    c.drawPath(wrap, stroke)
                }
                fill.color = mixColor(hairColor, 0xFF000000.toInt(), 0.12f)
                c.drawCircle(cx + 34f, headCy - 76f, 19f, fill)
                c.drawRoundRect(RectF(cx + 40f, headCy - 62f, cx + 64f, shoulderY + 6f), 11f, 11f, fill)
            }
            WingHair.CAP -> {
                fill.color = 0xFFB03A2E.toInt()
                c.drawArc(RectF(cx - headR, headCy - headR - 6f, cx + headR, headCy + 22f), 180f, 180f, true, fill)
                c.drawRoundRect(RectF(cx + 8f, headCy - 30f, cx + 92f, headCy - 12f), 9f, 9f, fill)
            }
        }
        c.restore()
    }

    private fun drawFx(c: Canvas, scene: WingScene, t: Double) {
        when (scene.fx) {
            WingFx.NONE -> Unit
            WingFx.SPARKS -> {
                val ox = if (scene.place == WingPlace.WORKSHOP) 530f else 430f
                val oy = if (scene.place == WingPlace.WORKSHOP) 900f else 760f
                for (i in 0 until 46) {
                    val life = ((t * 1.7 + WingMotion.hash01(i * 7)) % 1.0).toFloat()
                    val ang = -2.4f + WingMotion.hash01(i * 11) * 2.2f
                    val dist = life * (130f + WingMotion.hash01(i * 13) * 150f)
                    val x = ox + cos(ang.toDouble()).toFloat() * dist
                    val y = oy + sin(ang.toDouble()).toFloat() * dist + life * life * 150f
                    fill.color = withAlpha(
                        listOf(0xFFFFD54F.toInt(), 0xFFFFA726.toInt(), 0xFFFF7043.toInt())[i % 3],
                        ((1f - life) * 255).toInt())
                    c.drawCircle(x, y, 4.5f - life * 2.6f, fill)
                }
            }
            WingFx.FIRE -> {
                for (i in 0 until 7) {
                    val fx = 250f + i * 36f
                    val fh = 130f + sin(t * 9 + i * 2.1).toFloat() * 34f + WingMotion.hash01(i * 5) * 46f
                    fill.color = withAlpha(
                        listOf(0xFFFF7043.toInt(), 0xFFFFA726.toInt(), 0xFFFFD54F.toInt())[i % 3], 225)
                    val flame = Path()
                    flame.moveTo(fx - 24f, 985f)
                    flame.quadTo(fx - 20f, 985f - fh * 0.62f, fx + sin(t * 7 + i).toFloat() * 12f, 985f - fh)
                    flame.quadTo(fx + 20f, 985f - fh * 0.62f, fx + 24f, 985f)
                    flame.close(); c.drawPath(flame, fill)
                }
                fill.color = 0xFF4E342E.toInt()
                c.save(); c.translate(360f, 978f); c.rotate(-9f)
                c.drawRoundRect(RectF(-105f, -15f, 105f, 15f), 14f, 14f, fill); c.restore()
                c.save(); c.translate(360f, 978f); c.rotate(11f)
                c.drawRoundRect(RectF(-105f, -15f, 105f, 15f), 14f, 14f, fill); c.restore()
            }
            WingFx.SMOKE -> {
                for (i in 0 until 16) {
                    val life = ((t * 0.24 + WingMotion.hash01(i * 7)) % 1.0).toFloat()
                    val x = 360f + sin(life * 7f + i).toFloat() * 46f + life * 90f
                    val y = 940f - life * 520f
                    val r = 26f + life * 74f
                    fill.color = withAlpha(0xFF9AA5B1.toInt(), ((1f - life) * 120).toInt())
                    c.drawCircle(x, y, r, fill)
                }
            }
            WingFx.DUST -> {
                for (i in 0 until 34) {
                    val life = ((t * 0.4 + WingMotion.hash01(i * 9)) % 1.0).toFloat()
                    val x = 120f + WingMotion.hash01(i * 15) * 480f + life * 130f
                    val y = 965f - life * (70f + WingMotion.hash01(i * 17) * 130f)
                    fill.color = withAlpha(0xFFD8BE8E.toInt(), ((1f - life) * 130).toInt())
                    c.drawCircle(x, y, 9f + life * 26f, fill)
                }
            }
        }
    }

    private fun drawWeather(c: Canvas, scene: WingScene, t: Double) {
        when (scene.weather) {
            WingWeather.RAIN -> {
                stroke.color = withAlpha(0xFFBFE3FF.toInt(), 205); stroke.strokeWidth = 4f
                for (i in 0 until 90) {
                    val x = (WingMotion.hash01(i * 21) * 780f - 30f +
                        ((t * 130f) % 60f).toFloat()) % 780f - 30f
                    val y = ((WingMotion.hash01(i * 27) * 1280f + t * 880f) % 1320f).toFloat() - 20f
                    c.drawLine(x, y, x - 13f, y + 42f, stroke)
                }
            }
            WingWeather.FOG -> {
                for (i in 0 until 7) {
                    val y = 560f + i * 86f
                    val xShift = sin(t * 0.35 + i * 1.7).toFloat() * 55f
                    fill.color = withAlpha(0xFFE8EEF2.toInt(), 66)
                    c.drawRoundRect(RectF(-90f + xShift, y, 810f + xShift, y + 74f), 37f, 37f, fill)
                }
            }
            else -> Unit
        }
        if (scene.sky == WingSky.NIGHT) {
            fill.color = withAlpha(0xFF0A1230.toInt(), 52)
            c.drawRect(0f, 0f, 720f, 1280f, fill)
        }
    }

    private fun wrapLines(text: String, maxWidth: Float, paint: Paint): List<String> {
        val words = text.split(" ").filter { it.isNotEmpty() }
        val lines = ArrayList<String>(); var current = ""
        for (word in words) {
            val trial = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(trial) <= maxWidth || current.isEmpty()) current = trial
            else { lines.add(current); current = word }
        }
        if (current.isNotEmpty()) lines.add(current)
        return lines.ifEmpty { listOf("") }
    }

    private fun drawText(c: Canvas, p: WingProject, idx: Int, scene: WingScene) {
        // Title chip (top safe zone) + scene counter.
        textPaint.typeface = Fonts.typeface(FontKind.KUFI)
        textPaint.textSize = 40f
        val titleW = min(620f, textPaint.measureText(p.title) + 56f)
        fill.color = withAlpha(0xFF0B1220.toInt(), 185)
        c.drawRoundRect(RectF(360f - titleW / 2, 56f, 360f + titleW / 2, 128f), 30f, 30f, fill)
        textPaint.color = 0xFFFFD54F.toInt()
        c.drawText(p.title, 360f, 107f, textPaint)
        textPaint.textSize = 27f; textPaint.color = 0xFFFFFFFF.toInt()
        fill.color = withAlpha(0xFF0B1220.toInt(), 165)
        c.drawRoundRect(RectF(596f, 140f, 686f, 188f), 22f, 22f, fill)
        c.drawText("${idx + 1}/${p.scenes.size}", 641f, 174f, textPaint)
        // Source note on the last scene, above the caption.
        val isLast = idx == p.scenes.lastIndex
        if (isLast && p.note.isNotBlank()) {
            textPaint.typeface = Fonts.typeface(FontKind.SANS)
            textPaint.textSize = 25f
            val noteLines = wrapLines(p.note, 600f, textPaint).take(4)
            val boxH = noteLines.size * 36f + 26f
            fill.color = withAlpha(0xFF0B1220.toInt(), 175)
            c.drawRoundRect(RectF(40f, 1036f - boxH, 680f, 1036f), 18f, 18f, fill)
            textPaint.color = 0xFFD7E3F4.toInt()
            noteLines.forEachIndexed { i, line ->
                c.drawText(line, 360f, 1036f - boxH + 40f + i * 36f, textPaint)
            }
        }
        // Caption: one sentence, wrapped, bottom safe zone.
        textPaint.typeface = Fonts.typeface(FontKind.KUFI)
        var size = 43f
        textPaint.textSize = size
        var lines = wrapLines(scene.text, 604f, textPaint)
        while (lines.size > 3 && size > 30f) {
            size -= 3f; textPaint.textSize = size
            lines = wrapLines(scene.text, 604f, textPaint)
        }
        val lineH = size * 1.42f
        val boxH = lines.size * lineH + 34f
        val boxTop = 1246f - boxH
        fill.color = withAlpha(0xFF0B1220.toInt(), 205)
        c.drawRoundRect(RectF(34f, boxTop, 686f, 1246f), 24f, 24f, fill)
        fill.color = 0xFFFFB020.toInt()
        c.drawRoundRect(RectF(34f, boxTop, 48f, 1246f), 7f, 7f, fill)
        textPaint.color = 0xFFFFFFFF.toInt()
        lines.forEachIndexed { i, line ->
            c.drawText(line, 360f, boxTop + 24f + size + i * lineH, textPaint)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> WingChipRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) {
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label) })
        }
    }
}

@Composable
private fun WingSection(title: String, content: @Composable () -> Unit) {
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

@Composable
fun CodeBuildWingScreen(
    onExit: () -> Unit,
    onRendered: (File) -> Unit,
    setKeepScreenOn: (Boolean) -> Unit,
    notifyProgress: (String, Float) -> Unit,
    clearNotification: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("engine", Context.MODE_PRIVATE) }
    var project by remember {
        mutableStateOf(WingCodec.decode(prefs.getString("codeWing", "") ?: "") ?: WingExample.ibnFirnas())
    }
    var selected by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var previewT by remember { mutableFloatStateOf(0f) }
    var exporting by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<Int?>(null) }
    val cancelFlag = remember { AtomicBoolean(false) }
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { }

    fun setProject(p: WingProject) {
        project = p
        if (selected > p.scenes.lastIndex) selected = p.scenes.lastIndex.coerceAtLeast(0)
        prefs.edit().putString("codeWing", WingCodec.encode(p)).apply()
    }
    val scene = project.scenes.getOrNull(selected) ?: WingScene()
    fun setScene(s: WingScene) = setProject(WingProjectOps.updateScene(project, selected, s))

    LaunchedEffect(playing, project.totalSec) {
        while (playing) {
            delay(90)
            previewT += 0.09f
            if (previewT >= project.totalSec) previewT = 0f
        }
    }
    val previewBitmap = remember(project, (previewT * 10).toInt()) {
        val bmp = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        WingPainter.draw(Canvas(bmp), 360, 640, project, previewT.toDouble())
        bmp
    }
    val problems = remember(project) { WingGuards.problems(project) }

    fun startExport() {
        errorText = null
        if (problems.isNotEmpty()) {
            errorText = "فحص ما قبل التصدير وقّف الإخراج:\n" + problems.joinToString("\n")
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        val snapshot = project
        cancelFlag.set(false); exporting = true; progress = 0f; setKeepScreenOn(true)
        scope.launch {
            try {
                status = "عم نصنّع الصوت بالكود ونفحصه..."
                notifyProgress(status, 0.02f)
                val pcm = withContext(Dispatchers.Default) { WingAudio.synth(snapshot) }
                if (WingGuards.isSilent(pcm)) {
                    throw IllegalStateException(
                        "فحص الصامت: الصوت المصنّع طلع صامتاً، فوقفنا وما سلّمناك فيديو بلا صوت. جرّب نمط صوت ثاني.")
                }
                status = "عم نفحص إطارات المشاهد من السواد والتداخل..."
                val blackAt = withContext(Dispatchers.Default) {
                    var bad = -1
                    for ((i, start) in snapshot.sceneStarts().withIndex()) {
                        val bmp = Bitmap.createBitmap(180, 320, Bitmap.Config.ARGB_8888)
                        WingPainter.draw(Canvas(bmp), 180, 320, snapshot,
                            start + snapshot.scenes[i].durationSec / 2)
                        val px = IntArray(180 * 320)
                        bmp.getPixels(px, 0, 180, 0, 0, 180, 320)
                        val sampled = IntArray(px.size / 16) { px[it * 16] }
                        if (WingGuards.isBlackFrame(sampled)) { bad = i; break }
                    }
                    bad
                }
                if (blackAt >= 0) {
                    throw IllegalStateException(
                        "فحص الأسود: إطار المشهد ${blackAt + 1} طلع أسود، فوقفنا وما سلّمناك فيديو أسود. غيّر سماء المشهد أو مؤثره وارجع صدّر.")
                }
                if (cancelFlag.get()) throw RenderCancelledException()
                val outFile = VideoStore.newVideoFile(context, snapshot.title)
                status = "عم نرسم ونصدّر عمودياً بالخلفية، فيك تطلع من التطبيق وتقفل الهاتف..."
                notifyProgress(status, 0.05f)
                withContext(Dispatchers.Default) {
                    VideoRenderer.renderCustom(
                        snapshot.totalSec, pcm, outFile, 720, 1280,
                        onProgress = { p ->
                            progress = p
                            notifyProgress("تصدير جناح البناء بالكود: ${(p * 100).toInt()}%", p)
                        },
                        isCancelled = { cancelFlag.get() },
                        fps = 30, bitrateMbps = 7
                    ) { canvas, w, h, t -> WingPainter.draw(canvas, w, h, snapshot, t) }
                }
                if (!outFile.exists() || outFile.length() < 10_000) {
                    throw IllegalStateException("الملف الناتج غير صالح، جرّب مشاهد أقصر.")
                }
                VideoStore.publishToMovies(context, outFile)
                status = "خلص التصدير، الفيديو بفيديوهاتي وبمجلد الأفلام. الصوت مصنّع بالكود، بلا تعليق صوتي."
                progress = 1f
                Toast.makeText(context, "خلص تصدير جناح البناء", Toast.LENGTH_LONG).show()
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
            Text("🏗️ جناح البناء بالكود", fontSize = 25.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFFB020))
                .padding(horizontal = 12.dp, vertical = 5.dp)) {
                Text("الإصدار 2.0", color = Color(0xFF141414), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
        Text(
            "كل شي مرسوم ومصنّع بالكود: شخصية ثابتة الهوية، أماكن وسماء وطقس وكاميرا ومؤثرات، " +
                "بلا صور مولّدة وبلا أصول خارجية وبلا حساب أو مفتاح. حدوده بصراحة: رسم كود 2D/2.5D، " +
                "مش CGI واقعي، والصوت وسادة وأجواء مصنّعة بالكود، مش تعليق صوتي. الكلام بيظهر نصاً على الشاشة.",
            color = Color(0xFFA8B2CD), fontSize = 14.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                setProject(WingExample.ibnFirnas()); selected = 0; previewT = 0f; errorText = null
                status = "انفتح مثال «الجناح بلا ذيل» بثمانية مشاهد جاهزة، شغّل المعاينة أو صدّره من أول كبسة."
            }, modifier = Modifier.weight(1f)) { Text("مثال الجناح بلا ذيل") }
            OutlinedButton(onClick = {
                setProject(WingExample.blank()); selected = 0; previewT = 0f; errorText = null
            }, modifier = Modifier.weight(1f)) { Text("مشروع جديد") }
        }
        if (status.isNotEmpty()) Text(status, color = Color(0xFFFFD54F), fontSize = 14.sp)
        if (errorText != null) Text(errorText!!, color = Color(0xFFFF8A80), fontSize = 14.sp)

        WingSection("المعاينة الحيّة") {
            Image(
                bitmap = previewBitmap.asImageBitmap(), contentDescription = "معاينة جناح البناء",
                modifier = Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(RoundedCornerShape(14.dp)),
                contentScale = ContentScale.FillWidth
            )
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { playing = !playing }) { Text(if (playing) "إيقاف" else "تشغيل") }
                Text("${String.format("%.1f", previewT)} / ${String.format("%.0f", project.totalSec)} ثانية",
                    fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = { previewT = 0f }) { Text("من الأول") }
            }
            Slider(
                value = previewT, onValueChange = { previewT = it },
                valueRange = 0f..max(0.1f, project.totalSec.toFloat())
            )
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                project.scenes.forEachIndexed { i, _ ->
                    FilterChip(
                        selected = i == selected,
                        onClick = {
                            selected = i
                            previewT = project.sceneStarts()[i].toFloat() + 0.05f
                        },
                        label = { Text("مشهد ${i + 1}") }
                    )
                }
            }
        }

        WingSection("الفيلم والصوت المصنّع") {
            OutlinedTextField(
                value = project.title, onValueChange = { setProject(project.copy(title = it)) },
                label = { Text("عنوان الفيلم") }, modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            Text("نمط الصوت المصنّع بالكود (بلا تعليق صوتي)", fontWeight = FontWeight.Bold)
            WingChipRow(WingSound.values().map { it to it.label }, project.sound) {
                setProject(project.copy(sound = it))
            }
            OutlinedTextField(
                value = project.note, onValueChange = { setProject(project.copy(note = it)) },
                label = { Text("ملاحظة مصادر تظهر بآخر مشهد (اختياري)") },
                modifier = Modifier.fillMaxWidth(), minLines = 2
            )
        }

        WingSection("🎭 الشخصية الثابتة الهوية بكل المشاهد") {
            val ch = project.character
            Text("لون البشرة", fontWeight = FontWeight.Bold)
            WingChipRow(WingCharacter.SKIN_LABELS.mapIndexed { i, l -> i to l }, ch.skin) {
                setProject(project.copy(character = ch.copy(skin = it)))
            }
            Text("الشعر أو غطاء الرأس", fontWeight = FontWeight.Bold)
            WingChipRow(WingHair.values().map { it to it.label }, ch.hair) {
                setProject(project.copy(character = ch.copy(hair = it)))
            }
            Text("لون الشعر/العمامة", fontWeight = FontWeight.Bold)
            WingChipRow(WingCharacter.HAIR_LABELS.mapIndexed { i, l -> i to l }, ch.hairColor) {
                setProject(project.copy(character = ch.copy(hairColor = it)))
            }
            Text("لون الثوب", fontWeight = FontWeight.Bold)
            WingChipRow(WingCharacter.SHIRT_LABELS.mapIndexed { i, l -> i to l }, ch.shirt) {
                setProject(project.copy(character = ch.copy(shirt = it)))
            }
            Text("لون البنطلون", fontWeight = FontWeight.Bold)
            WingChipRow(WingCharacter.PANTS_LABELS.mapIndexed { i, l -> i to l }, ch.pants) {
                setProject(project.copy(character = ch.copy(pants = it)))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("لحية", modifier = Modifier.weight(1f))
                Switch(checked = ch.beard, onCheckedChange = {
                    setProject(project.copy(character = ch.copy(beard = it)))
                })
                Text("نظارة", modifier = Modifier.padding(start = 16.dp))
                Switch(checked = ch.glasses, onCheckedChange = {
                    setProject(project.copy(character = ch.copy(glasses = it)))
                })
            }
            Text("الوجه والشعر والملابس والألوان نفسها بكل مشهد، واللي بيتغيّر هو الوضعية والتعبير بس.",
                color = Color(0xFFA8B2CD), fontSize = 13.sp)
        }

        WingSection("المشاهد (${project.scenes.size})") {
            project.scenes.forEachIndexed { i, s ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (i == selected) Color(0xFF1D3A5F) else Color(0xFF0F1D33)),
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${i + 1}. ${s.place.label}، ${s.sky.label}، ${s.pose.label}، " +
                            "${String.format("%.0f", s.durationSec)} ثوانٍ", fontWeight = FontWeight.Bold)
                        Text(s.text, fontSize = 13.sp, color = Color(0xFFC9D6EA))
                        Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                selected = i; previewT = project.sceneStarts()[i].toFloat() + 0.05f
                            }) { Text("تعديل") }
                            OutlinedButton(onClick = {
                                setProject(WingProjectOps.moveScene(project, i, -1))
                                if (selected == i && i > 0) selected = i - 1
                            }) { Text("لأعلى") }
                            OutlinedButton(onClick = {
                                setProject(WingProjectOps.moveScene(project, i, 1))
                                if (selected == i && i < project.scenes.lastIndex) selected = i + 1
                            }) { Text("لأسفل") }
                            OutlinedButton(onClick = {
                                setProject(WingProjectOps.duplicateScene(project, i))
                            }) { Text("نسخ") }
                            OutlinedButton(
                                onClick = { confirmDelete = i },
                                enabled = project.scenes.size > 1
                            ) { Text("حذف") }
                        }
                    }
                }
            }
            Button(onClick = {
                val next = WingProjectOps.addScene(project, selected)
                setProject(next); selected = min(selected + 1, next.scenes.lastIndex)
            }, modifier = Modifier.fillMaxWidth()) { Text("＋ أضف مشهداً بعد المشهد ${selected + 1}") }
        }

        WingSection("تعديل المشهد ${selected + 1}") {
            OutlinedTextField(
                value = scene.text, onValueChange = { setScene(scene.copy(text = it)) },
                label = { Text("جملة المشهد على الشاشة") },
                modifier = Modifier.fillMaxWidth(), minLines = 2
            )
            Text("المكان", fontWeight = FontWeight.Bold)
            WingChipRow(WingPlace.values().map { it to it.label }, scene.place) {
                setScene(scene.copy(place = it))
            }
            Text("${scene.place.paramLabel}: ${scene.placeParam}")
            Slider(
                value = scene.placeParam.toFloat(),
                onValueChange = { setScene(scene.copy(placeParam = it.toInt().coerceIn(1, 5))) },
                valueRange = 1f..5f, steps = 3
            )
            Text("السماء والإضاءة", fontWeight = FontWeight.Bold)
            WingChipRow(WingSky.values().map { it to it.label }, scene.sky) {
                setScene(scene.copy(sky = it))
            }
            Text("الطقس", fontWeight = FontWeight.Bold)
            WingChipRow(WingWeather.values().map { it to it.label }, scene.weather) {
                setScene(scene.copy(weather = it))
            }
            Text("وضعية الشخصية", fontWeight = FontWeight.Bold)
            WingChipRow(WingPose.values().map { it to it.label }, scene.pose) {
                setScene(scene.copy(pose = it))
            }
            Text("التعبير", fontWeight = FontWeight.Bold)
            WingChipRow(WingExpression.values().map { it to it.label }, scene.expression) {
                setScene(scene.copy(expression = it))
            }
            Text("الأداة", fontWeight = FontWeight.Bold)
            WingChipRow(WingProp.values().map { it to it.label }, scene.prop) {
                setScene(scene.copy(prop = it))
            }
            Text("المؤثرات", fontWeight = FontWeight.Bold)
            WingChipRow(WingFx.values().map { it to it.label }, scene.fx) {
                setScene(scene.copy(fx = it))
            }
            Text("الكاميرا", fontWeight = FontWeight.Bold)
            WingChipRow(WingCamera.values().map { it to it.label }, scene.camera) {
                setScene(scene.copy(camera = it))
            }
            Text("الانتقال لدخول المشهد", fontWeight = FontWeight.Bold)
            WingChipRow(WingTransition.values().map { it to it.label }, scene.transition) {
                setScene(scene.copy(transition = it))
            }
            Text("مدة المشهد: ${String.format("%.1f", scene.durationSec)} ثانية")
            Slider(
                value = scene.durationSec.toFloat(),
                onValueChange = { setScene(scene.copy(durationSec = (it * 2).toInt() / 2.0)) },
                valueRange = 2f..10f, steps = 15
            )
        }

        WingSection("التصدير العمودي بالخلفية") {
            if (problems.isEmpty()) {
                Text("فحص التداخل والنص: سليم. وقت التصدير منفحص السواد والصمت كمان، " +
                    "وإذا طلع خلل منوقف برسالة عربية وما منسلّم فيديو أسود أو صامت.",
                    color = Color(0xFF9CCC65), fontSize = 14.sp)
            } else {
                Text("قبل التصدير صلّح:\n" + problems.joinToString("\n"),
                    color = Color(0xFFFF8A80), fontSize = 14.sp)
            }
            Text("التصدير 720×1280 عمودي وبيشتغل بالخلفية بخدمة أمامية وإشعار تقدّم، " +
                "فيك تطلع من التطبيق وتقفل الهاتف. إذا هاتفك بيقيّد التطبيقات بقوة لتوفير البطارية، " +
                "اسمح للمحرك بالعمل دون قيود: إعدادات الهاتف ← التطبيقات ← محرك الوثائقي العربي ← البطارية ← دون قيود.",
                color = Color(0xFFA8B2CD), fontSize = 13.sp)
            OutlinedButton(onClick = {
                try {
                    context.startActivity(Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + context.packageName)))
                } catch (e: Exception) {
                    Toast.makeText(context, "افتح إعدادات الهاتف يدوياً", Toast.LENGTH_LONG).show()
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("افتح إعدادات البطارية") }
            if (exporting) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text("التقدّم ${(progress * 100).toInt()}%", fontSize = 14.sp)
                OutlinedButton(onClick = { cancelFlag.set(true) },
                    modifier = Modifier.fillMaxWidth()) { Text("إلغاء التصدير") }
            } else {
                Button(onClick = { startExport() }, modifier = Modifier.fillMaxWidth()) {
                    Text("صدّر الفيلم عمودياً بالخلفية")
                }
            }
            OutlinedButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) {
                Text("رجوع للرئيسية")
            }
        }
        Spacer(Modifier.height(10.dp))
    }

    if (confirmDelete != null) {
        val index = confirmDelete!!
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("حذف المشهد ${index + 1}؟") },
            text = { Text("بينحذف المشهد من الفيلم، وباقي المشاهد بتضل متل ما هي.") },
            confirmButton = {
                TextButton(onClick = {
                    setProject(WingProjectOps.removeScene(project, index))
                    confirmDelete = null
                }) { Text("احذف") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("إلغاء") }
            }
        )
    }
}
