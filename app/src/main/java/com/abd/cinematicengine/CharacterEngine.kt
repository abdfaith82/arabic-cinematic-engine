package com.abd.cinematicengine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import java.io.File
import java.util.Base64
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Character studio engine: rigid-part 2D animation (pure rotation around
 * joints, no stretching), designed characters, places, multi-actor scenes
 * and story projects. Ported in spirit from the v9.2 local engine. */

data class Pt(val x: Float, val y: Float) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    fun dist(o: Pt): Float { val dx = x - o.x; val dy = y - o.y; return sqrt(dx * dx + dy * dy) }
    fun rotated(deg: Float, around: Pt): Pt {
        val r = Math.toRadians(deg.toDouble()); val c = cos(r).toFloat(); val s = sin(r).toFloat()
        val dx = x - around.x; val dy = y - around.y
        return Pt(around.x + dx * c - dy * s, around.y + dx * s + dy * c)
    }
}

enum class Joint(val label: String) {
    NECK("الرقبة"), SHOULDER_L("الكتف الأيسر"), ELBOW_L("المرفق الأيسر"), WRIST_L("المعصم الأيسر"),
    SHOULDER_R("الكتف الأيمن"), ELBOW_R("المرفق الأيمن"), WRIST_R("المعصم الأيمن"),
    HIP_L("الورك الأيسر"), KNEE_L("الركبة اليسرى"), ANKLE_L("الكاحل الأيسر"),
    HIP_R("الورك الأيمن"), KNEE_R("الركبة اليمنى"), ANKLE_R("الكاحل الأيمن")
}

fun defaultJoints(): Map<Joint, Pt> = mapOf(
    Joint.NECK to Pt(0.50f, 0.40f),
    Joint.SHOULDER_L to Pt(0.32f, 0.45f), Joint.ELBOW_L to Pt(0.26f, 0.58f), Joint.WRIST_L to Pt(0.24f, 0.70f),
    Joint.SHOULDER_R to Pt(0.68f, 0.45f), Joint.ELBOW_R to Pt(0.74f, 0.58f), Joint.WRIST_R to Pt(0.76f, 0.70f),
    Joint.HIP_L to Pt(0.43f, 0.68f), Joint.KNEE_L to Pt(0.42f, 0.82f), Joint.ANKLE_L to Pt(0.42f, 0.95f),
    Joint.HIP_R to Pt(0.57f, 0.68f), Joint.KNEE_R to Pt(0.58f, 0.82f), Joint.ANKLE_R to Pt(0.58f, 0.95f)
)

fun catJoints(): Map<Joint, Pt> = mapOf(
    Joint.NECK to Pt(540f / 1080, 775f / 1920),
    Joint.SHOULDER_L to Pt(318f / 1080, 885f / 1920), Joint.ELBOW_L to Pt(305f / 1080, 1010f / 1920),
    Joint.WRIST_L to Pt(290f / 1080, 1175f / 1920),
    Joint.SHOULDER_R to Pt(762f / 1080, 885f / 1920), Joint.ELBOW_R to Pt(775f / 1080, 1010f / 1920),
    Joint.WRIST_R to Pt(770f / 1080, 1175f / 1920),
    Joint.HIP_L to Pt(450f / 1080, 1300f / 1920), Joint.KNEE_L to Pt(435f / 1080, 1500f / 1920),
    Joint.ANKLE_L to Pt(435f / 1080, 1660f / 1920),
    Joint.HIP_R to Pt(630f / 1080, 1300f / 1920), Joint.KNEE_R to Pt(645f / 1080, 1500f / 1920),
    Joint.ANKLE_R to Pt(645f / 1080, 1660f / 1920)
)

enum class CharKind { BUILTIN_CAT, IMPORTED, DESIGNED }
enum class DesignType(val label: String) {
    CAT("قط"), DOG("كلب"), RABBIT("أرنب"), ROBOT("روبوت"), HUMAN("إنسان كرتوني")
}
data class DesignSpec(
    val type: DesignType = DesignType.CAT,
    val bodyColor: Int = 0xFFF59E0B.toInt(),
    val clothesColor: Int = 0xFF2563EB.toInt(),
    val eyeStyle: Int = 0,      // 0 big, 1 happy arcs, 2 sleepy
    val earStyle: Int = 0,      // 0 pointy/long, 1 round/short, 2 none/flat
    val clothes: Int = 0,       // 0 shirt+apron, 1 dress/robe, 2 jacket, 3 plain
    val accessory: Int = 0,     // 0 none, 1 hammer, 2 star, 3 bow, 4 tie
    val hat: Int = 0            // 0 none, 1 cap, 2 crown, 3 chef
)

data class CharacterDef(
    val id: String, val name: String, val kind: CharKind,
    val imageFile: String = "", val design: DesignSpec = DesignSpec(),
    val joints: Map<Joint, Pt> = defaultJoints(), val halfBody: Boolean = false
) {
    fun joint(j: Joint): Pt = joints[j] ?: defaultJoints()[j]!!
}

enum class PlaceKind(val label: String) {
    WORKSHOP("ورشة حدادة"), NATURE("طبيعة وحديقة"), SHOP("متجر"), HOME("منزل وغرفة معيشة"),
    CAFE("مقهى"), OFFICE("مكتب"), STREET("شارع"), SEA("بحر وشاطئ"), GRADIENT("خلفية ملونة"), PHOTO("صورة من عندي")
}
enum class DayTime(val label: String) { DAY("نهار"), SUNSET("غروب"), NIGHT("ليل") }
data class PlaceDef(
    val id: String, val name: String, val kind: PlaceKind,
    val dayTime: DayTime = DayTime.DAY,
    val wallColor: Int = 0xFF8B5E34.toInt(), val accentColor: Int = 0xFFFFB020.toInt(),
    val elements: Set<String> = setOf("نباتات", "إضاءة", "نوافذ"),
    val imageFile: String = ""
)
val PLACE_ELEMENTS = listOf("نباتات", "إضاءة", "نوافذ", "لافتة", "أثاث", "رفوف")

enum class ActionKind(val label: String) {
    IDLE("وقوف هادئ"), WAVE("تلويح"), WINK("غمزة"), TALK("كلام"),
    WALK("مشي"), JOG("هرولة"), DANCE("رقص"), BOW("انحناءة"),
    LAUGH("ضحك"), THINK("تفكير"), POINT("إشارة"), CARRY("حمل شيء"),
    SIT("جلوس"), ROTATE("دوران 360 (القط فقط)")
}
data class ActionSeg(val kind: ActionKind, val durSec: Float)
enum class Expression(val label: String) {
    NEUTRAL("عادي"), HAPPY("فرح"), SAD("حزن"), SURPRISED("دهشة"), ANGRY("غضب")
}
enum class WeatherKind(val label: String) {
    NONE("بلا طقس"), RAIN("مطر"), SNOW("ثلج"), WIND("رياح"), LIGHTNING("برق")
}
enum class PropKind(val label: String) {
    NONE("بلا عنصر"), TREE("شجرة"), TABLE("طاولة"), CAR("سيارة"), DOOR("باب"), LAMP("مصباح"), SIGN("لافتة")
}
enum class CameraKind(val label: String) {
    WIDE("بعيد"), CLOSE("قريب"), FACE("لقطة وجه"), MOVE("كاميرا تتحرك"), PAN("مسح جانبي")
}
enum class TransitionKind2(val label: String) {
    CUT("قطع"), FADE("تلاشي"), SLIDE("انزلاق"), ZOOM("زوم")
}

data class ActorScene(
    val charId: String, val x: Float = 0.5f, val scale: Float = 1f,
    val flip: Boolean = false, val layer: Int = 0, val startAt: Float = 0f,
    val actions: List<ActionSeg> = listOf(ActionSeg(ActionKind.WAVE, 3f), ActionSeg(ActionKind.TALK, 4f)),
    val dialogue: String = "", val expression: Expression = Expression.NEUTRAL,
    val voicePitch: Float = 1f
)
data class SceneDef(
    val id: String, val title: String, val placeId: String,
    val durationSec: Float = 8f, val actors: List<ActorScene> = emptyList(),
    val camera: CameraKind = CameraKind.WIDE, val transition: TransitionKind2 = TransitionKind2.FADE,
    val weather: WeatherKind = WeatherKind.NONE, val props: List<PropKind> = emptyList(),
    val effects: Set<String> = setOf("شرر"), val bubbles: Boolean = true,
    val caption: String = "",
    val parallax25d: Boolean = true // v1.5 layered depth camera
)
data class EpisodeDef(val id: String, val title: String, val scenes: List<SceneDef> = emptyList())
enum class ProjectKind(val label: String) { SERIES("مسلسل"), FILM("فيلم قصير"), AD("دعاية") }
data class StoryProject(
    val id: String, val name: String, val kind: ProjectKind,
    val episodes: List<EpisodeDef> = emptyList(),
    val openingTitle: String = "", val endingTitle: String = "",
    val credits: String = "", val logoText: String = "",
    val music: Boolean = true, val sfx: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun totalDuration(ep: EpisodeDef): Float =
        2.5f + ep.scenes.sumOf { it.durationSec.toDouble() }.toFloat() + 2.5f
}

/* ---------------- pose math (pure, unit-tested) ---------------- */

data class Pose(
    val rootDx: Float = 0f, val rootDy: Float = 0f, val lean: Float = 0f,
    val head: Float = 0f, val headNod: Float = 0f,
    val shL: Float = 0f, val elL: Float = 0f, val wrL: Float = 0f,
    val shR: Float = 0f, val elR: Float = 0f, val wrR: Float = 0f,
    val hipL: Float = 0f, val kneeL: Float = 0f, val ankL: Float = 0f,
    val hipR: Float = 0f, val kneeR: Float = 0f, val ankR: Float = 0f,
    val mouth: Float = 0f, val blink: Float = 0f, val wink: Boolean = false,
    val rotateView: Int = -1 // cat only: 0 front 1 3q 2 side 3 back3q 4 back
)

fun smooth(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3 - 2 * c) }
fun easeInOut(x: Float): Float = smooth(x)

/** Pose for an actor at scene time t. Actions run in sequence after startAt. */
fun poseAt(
    actions: List<ActionSeg>, t: Float, speed: Float = 0.8f,
    halfBody: Boolean = false, speakingAmp: Float = 0f, isCat: Boolean = false
): Pose {
    if (actions.isEmpty()) return Pose(mouth = speakingAmp)
    var acc = 0f; var seg = actions.last(); var local = seg.durSec
    for (a in actions) {
        if (t < acc + a.durSec) { seg = a; local = t - acc; break }
        acc += a.durSec
    }
    val p = (local / max(0.1f, seg.durSec)).coerceIn(0f, 1f)
    val env = smooth(min(p * 4f, (1f - p) * 4f).coerceIn(0f, 1f)) // in/out envelope
    val w = (2 * PI * speed).toFloat()
    val blink = FaceRetarget.blinkAt(t) // v1.6 وجه عبد: natural blink curve
    val base = Pose(mouth = speakingAmp, blink = blink)
    val legsAllowed = !halfBody
    return when (seg.kind) {
        ActionKind.IDLE -> base.copy(
            rootDy = sin(t * w * 0.5f) * 0.004f, head = sin(t * w * 0.35f) * 2.5f,
            shL = sin(t * w * 0.5f) * 2f, shR = -sin(t * w * 0.5f) * 2f)
        ActionKind.WAVE -> base.copy(
            shR = -128f * env, elR = -18f * env,
            wrR = sin(local * w * 1.6f) * 16f * env, head = 4f * env)
        ActionKind.WINK -> base.copy(head = 6f * env, wink = p in 0.25f..0.7f,
            shR = -30f * env, elR = -55f * env)
        ActionKind.TALK -> base.copy(
            headNod = sin(local * w * 1.1f) * 3f,
            shL = sin(local * w * 0.9f) * 9f, elL = -22f + sin(local * w * 1.3f) * 10f,
            shR = -sin(local * w * 0.9f) * 9f, elR = -22f - sin(local * w * 1.3f) * 10f,
            mouth = max(speakingAmp, (0.35f + 0.3f * sin(local * w * 2.2f)).coerceIn(0f, 1f)))
        ActionKind.WALK, ActionKind.JOG -> {
            if (!legsAllowed) return base.copy(rootDy = abs(sin(local * w)) * -0.01f)
            val jog = seg.kind == ActionKind.JOG
            val f = if (jog) 1.55f else 1f
            val ph = local * w * f
            val hip = if (jog) 17f else 11f; val knee = if (jog) 26f else 15f
            base.copy(
                rootDy = -abs(sin(ph)) * (if (jog) 0.016f else 0.008f),
                lean = if (jog) 5f else 2f,
                hipL = sin(ph) * hip, kneeL = max(0f, -cos(ph)) * knee, ankL = sin(ph + 0.6f) * 8f,
                hipR = sin(ph + PI.toFloat()) * hip, kneeR = max(0f, cos(ph)) * knee,
                ankR = sin(ph + PI.toFloat() + 0.6f) * 8f,
                shL = sin(ph + PI.toFloat()) * hip * 0.8f, elL = -14f,
                shR = sin(ph) * hip * 0.8f, elR = -14f,
                head = sin(ph) * 1.6f)
        }
        ActionKind.DANCE -> {
            val ph = local * w * 1.15f
            base.copy(
                rootDy = -abs(sin(ph)) * 0.014f, rootDx = sin(ph * 0.5f) * 0.012f,
                lean = sin(ph) * 5f, head = sin(ph) * 6f,
                shL = -55f + sin(ph) * 26f, elL = -25f + cos(ph) * 18f, wrL = sin(ph * 2) * 10f,
                shR = -55f - sin(ph) * 26f, elR = -25f - cos(ph) * 18f, wrR = -sin(ph * 2) * 10f,
                hipL = if (legsAllowed) sin(ph) * 8f else 0f,
                kneeL = if (legsAllowed) max(0f, sin(ph)) * 14f else 0f,
                hipR = if (legsAllowed) -sin(ph) * 8f else 0f,
                kneeR = if (legsAllowed) max(0f, -sin(ph)) * 14f else 0f)
        }
        ActionKind.BOW -> {
            val bend = when {
                p < 0.2f -> -4f * smooth(p / 0.2f)
                p < 0.55f -> -4f + 30f * smooth((p - 0.2f) / 0.35f)
                p < 0.75f -> 26f
                else -> 26f * (1f - smooth((p - 0.75f) / 0.25f))
            }
            base.copy(lean = bend * 0.55f, headNod = bend * 0.8f,
                shL = bend * 0.5f, shR = bend * 0.5f, rootDy = bend * 0.0006f)
        }
        ActionKind.LAUGH -> base.copy(
            headNod = -6f * env + sin(local * w * 2.4f) * 4f * env,
            rootDy = abs(sin(local * w * 2.4f)) * -0.008f * env,
            shL = -18f * env, elL = -70f * env, shR = -18f * env, elR = -70f * env,
            mouth = max(speakingAmp, 0.85f * env))
        ActionKind.THINK -> base.copy(
            head = 7f * env, headNod = 8f * env,
            shR = -38f * env, elR = -118f * env, wrR = 10f * env,
            shL = 8f * env, elL = -30f * env)
        ActionKind.POINT -> base.copy(
            shR = -82f * env, elR = -4f * env, head = -5f * env, lean = -3f * env)
        ActionKind.CARRY -> base.copy(
            shL = -52f * env, elL = -38f * env, shR = -52f * env, elR = -38f * env,
            lean = 4f * env, rootDy = sin(local * w * 0.8f) * 0.003f)
        ActionKind.SIT -> {
            if (!legsAllowed) return base
            base.copy(rootDy = 0.085f * env, lean = 3f * env,
                hipL = -78f * env, kneeL = 82f * env, hipR = -78f * env, kneeR = 82f * env,
                shL = -12f * env, elL = -30f * env, shR = -12f * env, elR = -30f * env)
        }
        ActionKind.ROTATE -> {
            if (!isCat) return base.copy(head = sin(local * w) * 4f)
            val views = intArrayOf(0, 1, 2, 3, 4, 3, 2, 1, 0)
            val idx = min(views.size - 1, (p * views.size).toInt())
            base.copy(rotateView = views[idx], rootDy = -sin(p * PI.toFloat()) * 0.02f)
        }
    }
}

/** Forward kinematics: current joint positions (normalized) for a pose. */
fun fkJoints(def: CharacterDef, pose: Pose): Map<Joint, Pt> {
    val j = def.joints
    fun g(k: Joint) = j[k] ?: defaultJoints()[k]!!
    val root = Pt(pose.rootDx, pose.rootDy)
    val hipMid = Pt((g(Joint.HIP_L).x + g(Joint.HIP_R).x) / 2, (g(Joint.HIP_L).y + g(Joint.HIP_R).y) / 2)
    // torso lean rotates upper body around hip midpoint
    fun upper(p: Pt) = p.rotated(pose.lean, hipMid) + root
    val out = HashMap<Joint, Pt>()
    out[Joint.NECK] = upper(g(Joint.NECK))
    fun arm(sh: Joint, el: Joint, wr: Joint, aSh: Float, aEl: Float) {
        val s = upper(g(sh)); out[sh] = s
        val e = g(el).rotated(pose.lean, hipMid).rotated(aSh, g(sh).rotated(pose.lean, hipMid)) + root
        out[el] = e
        val w = g(wr).rotated(pose.lean, hipMid)
            .rotated(aSh, g(sh).rotated(pose.lean, hipMid))
            .rotated(aSh + aEl, e - root) + root
        out[wr] = w
    }
    fun leg(hip: Joint, knee: Joint, ank: Joint, aHip: Float, aKnee: Float) {
        val h = g(hip) + root; out[hip] = h
        val k = g(knee).rotated(aHip, g(hip)) + root; out[knee] = k
        val a = g(ank).rotated(aHip, g(hip)).rotated(aHip + aKnee, k - root) + root
        out[ank] = a
    }
    arm(Joint.SHOULDER_L, Joint.ELBOW_L, Joint.WRIST_L, pose.shL, pose.elL)
    arm(Joint.SHOULDER_R, Joint.ELBOW_R, Joint.WRIST_R, pose.shR, pose.elR)
    leg(Joint.HIP_L, Joint.KNEE_L, Joint.ANKLE_L, pose.hipL, pose.kneeL)
    leg(Joint.HIP_R, Joint.KNEE_R, Joint.ANKLE_R, pose.hipR, pose.kneeR)
    return out
}

/* ---------------- encoding (pure) ---------------- */

object StudioCodec {
    fun b64(s: String): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(s.toByteArray(Charsets.UTF_8))
    fun unb64(s: String): String = try {
        String(Base64.getUrlDecoder().decode(s), Charsets.UTF_8)
    } catch (e: Exception) { "" }

    fun encodeCharacter(c: CharacterDef): String {
        val joints = Joint.values().joinToString(",") {
            val p = c.joint(it); "${p.x},${p.y}"
        }
        val d = c.design
        return listOf(c.id, b64(c.name), c.kind.name, b64(c.imageFile),
            d.type.name, d.bodyColor.toString(), d.clothesColor.toString(),
            d.eyeStyle.toString(), d.earStyle.toString(), d.clothes.toString(),
            d.accessory.toString(), d.hat.toString(), joints,
            if (c.halfBody) "1" else "0").joinToString("|")
    }
    fun decodeCharacter(line: String): CharacterDef? {
        val p = line.split("|"); if (p.size < 14) return null
        return try {
            val nums = p[12].split(",").map { it.toFloat() }
            val joints = Joint.values().mapIndexed { i, j ->
                j to Pt(nums.getOrElse(i * 2) { 0.5f }, nums.getOrElse(i * 2 + 1) { 0.5f })
            }.toMap()
            CharacterDef(p[0], unb64(p[1]), CharKind.valueOf(p[2]), unb64(p[3]),
                DesignSpec(DesignType.valueOf(p[4]), p[5].toInt(), p[6].toInt(),
                    p[7].toInt(), p[8].toInt(), p[9].toInt(), p[10].toInt(), p[11].toInt()),
                joints, p[13] == "1")
        } catch (e: Exception) { null }
    }
    fun encodePlace(pl: PlaceDef): String = listOf(pl.id, b64(pl.name), pl.kind.name,
        pl.dayTime.name, pl.wallColor.toString(), pl.accentColor.toString(),
        pl.elements.joinToString("+") { b64(it) }, b64(pl.imageFile)).joinToString("|")
    fun decodePlace(line: String): PlaceDef? {
        val p = line.split("|"); if (p.size < 8) return null
        return try {
            PlaceDef(p[0], unb64(p[1]), PlaceKind.valueOf(p[2]), DayTime.valueOf(p[3]),
                p[4].toInt(), p[5].toInt(),
                if (p[6].isEmpty()) emptySet() else p[6].split("+").map { unb64(it) }.toSet(),
                unb64(p[7]))
        } catch (e: Exception) { null }
    }
    private fun encActor(a: ActorScene): String = listOf(a.charId, a.x.toString(),
        a.scale.toString(), if (a.flip) "1" else "0", a.layer.toString(), a.startAt.toString(),
        a.actions.joinToString("+") { "${it.kind.name}:${it.durSec}" }, b64(a.dialogue),
        a.expression.name, a.voicePitch.toString()).joinToString("~")
    private fun decActor(s: String): ActorScene? {
        val p = s.split("~"); if (p.size < 10) return null
        return try {
            ActorScene(p[0], p[1].toFloat(), p[2].toFloat(), p[3] == "1", p[4].toInt(),
                p[5].toFloat(),
                if (p[6].isEmpty()) emptyList() else p[6].split("+").map {
                    val q = it.split(":"); ActionSeg(ActionKind.valueOf(q[0]), q[1].toFloat())
                }, unb64(p[7]), Expression.valueOf(p[8]), p[9].toFloat())
        } catch (e: Exception) { null }
    }
    private fun encScene(s: SceneDef): String = listOf(s.id, b64(s.title), s.placeId,
        s.durationSec.toString(), s.actors.joinToString(";") { encActor(it) },
        s.camera.name, s.transition.name, s.weather.name,
        s.props.joinToString("+") { it.name },
        s.effects.joinToString("+") { b64(it) }, if (s.bubbles) "1" else "0",
        b64(s.caption), if (s.parallax25d) "1" else "0").joinToString("^")
    private fun decScene(s: String): SceneDef? {
        val p = s.split("^"); if (p.size < 12) return null
        return try {
            SceneDef(p[0], unb64(p[1]), p[2], p[3].toFloat(),
                if (p[4].isEmpty()) emptyList() else p[4].split(";").mapNotNull { decActor(it) },
                CameraKind.valueOf(p[5]), TransitionKind2.valueOf(p[6]), WeatherKind.valueOf(p[7]),
                if (p[8].isEmpty()) emptyList() else p[8].split("+").map { PropKind.valueOf(it) },
                if (p[9].isEmpty()) emptySet() else p[9].split("+").map { unb64(it) }.toSet(),
                p[10] == "1", unb64(p[11]))
        } catch (e: Exception) { null }
    }
    fun encodeProject(pr: StoryProject): String {
        val eps = pr.episodes.joinToString("\u0002") { ep ->
            listOf(ep.id, b64(ep.title),
                ep.scenes.joinToString("\u0003") { encScene(it) }).joinToString("\u0001")
        }
        return listOf(pr.id, b64(pr.name), pr.kind.name, b64(pr.openingTitle),
            b64(pr.endingTitle), b64(pr.credits), b64(pr.logoText),
            if (pr.music) "1" else "0", if (pr.sfx) "1" else "0",
            pr.updatedAt.toString(), b64(eps)).joinToString("|")
    }
    fun decodeProject(line: String): StoryProject? {
        val p = line.split("|"); if (p.size < 11) return null
        return try {
            val epsRaw = unb64(p[10])
            val eps = if (epsRaw.isEmpty()) emptyList() else epsRaw.split("\u0002").mapNotNull { e ->
                val q = e.split("\u0001"); if (q.size < 3) null else EpisodeDef(q[0], unb64(q[1]),
                    if (q[2].isEmpty()) emptyList() else q[2].split("\u0003").mapNotNull { decScene(it) })
            }
            StoryProject(p[0], unb64(p[1]), ProjectKind.valueOf(p[2]), eps,
                unb64(p[3]), unb64(p[4]), unb64(p[5]), unb64(p[6]),
                p[7] == "1", p[8] == "1", p[9].toLong())
        } catch (e: Exception) { null }
    }
}

fun newId(prefix: String): String = prefix + System.currentTimeMillis().toString(36) +
    (0..9999).random().toString(36)

fun builtinCat(): CharacterDef = CharacterDef(
    "builtin-cat", "القط الحداد", CharKind.BUILTIN_CAT, joints = catJoints())
fun builtinPlaces(): List<PlaceDef> = listOf(
    PlaceDef("place-workshop", "ورشة الحداد", PlaceKind.WORKSHOP),
    PlaceDef("place-nature", "حديقة خضراء", PlaceKind.NATURE, wallColor = 0xFF7EC8E3.toInt(), accentColor = 0xFF2E7D32.toInt()),
    PlaceDef("place-shop", "متجر الحي", PlaceKind.SHOP, wallColor = 0xFFF3E5D8.toInt(), accentColor = 0xFFD84315.toInt()),
    PlaceDef("place-home", "غرفة المعيشة", PlaceKind.HOME, wallColor = 0xFFE8DCC8.toInt(), accentColor = 0xFF6D4C41.toInt()),
    PlaceDef("place-cafe", "مقهى دافئ", PlaceKind.CAFE, wallColor = 0xFFEFEBE9.toInt(), accentColor = 0xFF4E342E.toInt()),
    PlaceDef("place-office", "مكتب", PlaceKind.OFFICE, wallColor = 0xFFECEFF1.toInt(), accentColor = 0xFF1565C0.toInt()),
    PlaceDef("place-street", "شارع المدينة", PlaceKind.STREET, wallColor = 0xFFB0BEC5.toInt(), accentColor = 0xFFFFB020.toInt()),
    PlaceDef("place-sea", "شاطئ البحر", PlaceKind.SEA, wallColor = 0xFF81D4FA.toInt(), accentColor = 0xFF0277BD.toInt()),
    PlaceDef("place-gradient", "خلفية ملونة", PlaceKind.GRADIENT, wallColor = 0xFF311B92.toInt(), accentColor = 0xFFFF4081.toInt())
)

/* ---------------- drawing ---------------- */

private fun paint(color: Int, style: Paint.Style = Paint.Style.FILL): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; this.style = style }
private fun shade(color: Int, f: Float): Int {
    val r = (Color.red(color) * f).toInt().coerceIn(0, 255)
    val g = (Color.green(color) * f).toInt().coerceIn(0, 255)
    val b = (Color.blue(color) * f).toInt().coerceIn(0, 255)
    return Color.rgb(r, g, b)
}
private fun Canvas.rr(x: Float, y: Float, w: Float, h: Float, rad: Float, p: Paint) =
    drawRoundRect(RectF(x, y, x + w, y + h), rad, rad, p)
private fun Canvas.circle(x: Float, y: Float, r: Float, p: Paint) = drawCircle(x, y, r, p)
private fun Canvas.ellipse(cx: Float, cy: Float, rx: Float, ry: Float, p: Paint) =
    drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), p)
private fun Canvas.line(x1: Float, y1: Float, x2: Float, y2: Float, p: Paint) =
    drawLine(x1, y1, x2, y2, p)
private fun strokePaint(color: Int, w: Float): Paint =
    paint(color, Paint.Style.STROKE).apply { strokeWidth = w; strokeCap = Paint.Cap.ROUND }

/** Draw a designed character in the default pose onto a transparent bitmap.
 * Joints match defaultJoints() in a 720x1280 box. */
fun renderDesigned(spec: DesignSpec): Bitmap {
    val W = 720; val H = 1280
    val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val body = spec.bodyColor; val dark = shade(body, 0.72f); val light = shade(body, 1.18f)
    val cloth = spec.clothesColor; val clothDark = shade(cloth, 0.7f)
    fun X(f: Float) = f * W
    fun Y(f: Float) = f * H
    // tail (animals)
    if (spec.type == DesignType.CAT || spec.type == DesignType.DOG) {
        val tp = strokePaint(dark, 34f)
        val path = Path().apply {
            moveTo(X(0.58f), Y(0.66f)); quadTo(X(0.86f), Y(0.64f), X(0.84f), Y(0.48f))
        }
        c.drawPath(path, tp)
        c.circle(X(0.84f), Y(0.47f), 20f, paint(light))
    }
    // legs + boots
    for (side in listOf(0.43f, 0.57f)) {
        c.rr(X(side) - 42, Y(0.66f), 84f, Y(0.30f), 36f, paint(if (spec.type == DesignType.HUMAN) clothDark else body))
        c.rr(X(side) - 48, Y(0.925f), 104f, 58f, 20f, paint(0xFF5D4037.toInt()))
        c.rr(X(side) - 48, Y(0.925f), 104f, 18f, 9f, paint(0xFF795548.toInt()))
    }
    // arms
    for ((sx, ex, wx) in listOf(Triple(0.32f, 0.26f, 0.24f), Triple(0.68f, 0.74f, 0.76f))) {
        c.line(X(sx), Y(0.46f), X(ex), Y(0.58f), strokePaint(cloth, 74f))
        c.line(X(ex), Y(0.58f), X(wx), Y(0.695f), strokePaint(body, 58f))
        c.circle(X(wx), Y(0.71f), 40f, paint(body))
        if (spec.type != DesignType.HUMAN && spec.type != DesignType.ROBOT) {
            for (i in -1..1) c.line(X(wx) + i * 18, Y(0.725f), X(wx) + i * 20, Y(0.745f),
                strokePaint(dark, 6f))
        }
    }
    // torso clothes
    when (spec.clothes) {
        1 -> { // robe/dress
            val path = Path().apply {
                moveTo(X(0.33f), Y(0.44f)); lineTo(X(0.67f), Y(0.44f))
                lineTo(X(0.72f), Y(0.72f)); lineTo(X(0.28f), Y(0.72f)); close()
            }
            c.drawPath(path, paint(cloth))
            c.rr(X(0.36f), Y(0.56f), X(0.28f), 26f, 12f, paint(0xFFFFD54F.toInt()))
        }
        2 -> { // jacket
            c.rr(X(0.31f), Y(0.43f), X(0.38f), Y(0.27f), 44f, paint(cloth))
            c.rr(X(0.455f), Y(0.44f), X(0.09f), Y(0.25f), 18f, paint(0xFFFFFFFF.toInt()))
            c.line(X(0.50f), Y(0.45f), X(0.50f), Y(0.69f), strokePaint(clothDark, 8f))
        }
        3 -> c.rr(X(0.32f), Y(0.43f), X(0.36f), Y(0.26f), 48f, paint(cloth))
        else -> { // shirt + apron
            c.rr(X(0.31f), Y(0.43f), X(0.38f), Y(0.27f), 44f, paint(0xFFF5EFE0.toInt()))
            c.rr(X(0.37f), Y(0.475f), X(0.26f), Y(0.235f), 26f, paint(cloth))
            c.line(X(0.40f), Y(0.44f), X(0.42f), Y(0.49f), strokePaint(clothDark, 16f))
            c.line(X(0.60f), Y(0.44f), X(0.58f), Y(0.49f), strokePaint(clothDark, 16f))
            c.rr(X(0.44f), Y(0.60f), X(0.12f), Y(0.07f), 12f, paint(clothDark))
        }
    }
    // accessory
    when (spec.accessory) {
        1 -> { // hammer in right hand
            c.line(X(0.76f), Y(0.71f), X(0.82f), Y(0.60f), strokePaint(0xFF8D6E63.toInt(), 18f))
            c.rr(X(0.775f), Y(0.565f), 84f, 40f, 10f, paint(0xFF616161.toInt()))
        }
        2 -> { // star badge
            val cx = X(0.50f); val cy = Y(0.52f)
            val path = Path()
            for (i in 0 until 10) {
                val ang = -PI / 2 + i * PI / 5
                val r = if (i % 2 == 0) 44f else 19f
                val px = cx + (cos(ang) * r).toFloat(); val py = cy + (sin(ang) * r).toFloat()
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close(); c.drawPath(path, paint(0xFFFFD54F.toInt()))
        }
        3 -> { // bow at neck
            c.ellipse(X(0.455f), Y(0.435f), 34f, 20f, paint(0xFFE91E63.toInt()))
            c.ellipse(X(0.545f), Y(0.435f), 34f, 20f, paint(0xFFE91E63.toInt()))
            c.circle(X(0.50f), Y(0.435f), 14f, paint(0xFFC2185B.toInt()))
        }
        4 -> { // tie
            val path = Path().apply {
                moveTo(X(0.485f), Y(0.44f)); lineTo(X(0.515f), Y(0.44f))
                lineTo(X(0.525f), Y(0.56f)); lineTo(X(0.50f), Y(0.60f)); lineTo(X(0.475f), Y(0.56f)); close()
            }
            c.drawPath(path, paint(0xFFC62828.toInt()))
        }
    }
    // head
    val hx = X(0.50f); val hy = Y(0.265f); val hrx = X(0.205f); val hry = Y(0.145f)
    // ears behind head
    when (spec.type) {
        DesignType.CAT, DesignType.DOG -> if (spec.earStyle != 2) {
            for (s in listOf(-1f, 1f)) {
                if (spec.earStyle == 0 && spec.type == DesignType.CAT) {
                    val path = Path().apply {
                        moveTo(hx + s * hrx * 0.78f, hy - hry * 0.72f)
                        lineTo(hx + s * hrx * 0.95f, hy - hry * 1.45f)
                        lineTo(hx + s * hrx * 0.25f, hy - hry * 0.95f); close()
                    }
                    c.drawPath(path, paint(body))
                    val inner = Path().apply {
                        moveTo(hx + s * hrx * 0.72f, hy - hry * 0.82f)
                        lineTo(hx + s * hrx * 0.85f, hy - hry * 1.28f)
                        lineTo(hx + s * hrx * 0.42f, hy - hry * 0.95f); close()
                    }
                    c.drawPath(inner, paint(0xFFF8BBD0.toInt()))
                } else {
                    c.ellipse(hx + s * hrx * 0.92f, hy - hry * 0.25f, 42f, 92f, paint(dark))
                }
            }
        }
        DesignType.RABBIT -> if (spec.earStyle != 2) {
            for (s in listOf(-1f, 1f)) {
                val len = if (spec.earStyle == 0) 1.9f else 1.2f
                c.ellipse(hx + s * hrx * 0.45f, hy - hry * len * 0.72f, 40f, hry * len * 0.62f, paint(body))
                c.ellipse(hx + s * hrx * 0.45f, hy - hry * len * 0.72f, 20f, hry * len * 0.45f, paint(0xFFF8BBD0.toInt()))
            }
        }
        DesignType.ROBOT -> {
            c.line(hx, hy - hry, hx, hy - hry - 70f, strokePaint(0xFF90A4AE.toInt(), 12f))
            c.circle(hx, hy - hry - 84f, 20f, paint(0xFFFF5252.toInt()))
            for (s in listOf(-1f, 1f)) c.rr(hx + s * hrx - 16f, hy - 40f, 32f, 80f, 14f, paint(0xFF90A4AE.toInt()))
        }
        DesignType.HUMAN -> Unit
    }
    if (spec.type == DesignType.ROBOT) {
        c.rr(hx - hrx, hy - hry, hrx * 2, hry * 2, 54f, paint(0xFFCFD8DC.toInt()))
        c.rr(hx - hrx * 0.8f, hy - hry * 0.55f, hrx * 1.6f, hry * 1.05f, 40f, paint(0xFF263238.toInt()))
    } else {
        c.ellipse(hx, hy, hrx, hry, paint(body))
        // muzzle / cheeks
        if (spec.type != DesignType.HUMAN) {
            c.ellipse(hx, hy + hry * 0.48f, hrx * 0.52f, hry * 0.42f, paint(light))
            c.ellipse(hx, hy + hry * 0.30f, 22f, 15f, paint(0xFFE91E63.toInt()))
            for (s in listOf(-1f, 1f)) for (i in 0..2) {
                c.line(hx + s * hrx * 0.45f, hy + hry * (0.38f + i * 0.12f),
                    hx + s * hrx * 1.12f, hy + hry * (0.30f + i * 0.16f),
                    strokePaint(0xAAFFFFFF.toInt(), 5f))
            }
            if (spec.type == DesignType.CAT) for (i in -1..1) {
                c.line(hx + i * 42f, hy - hry * 0.98f, hx + i * 46f, hy - hry * 0.72f,
                    strokePaint(dark, 11f))
            }
            if (spec.type == DesignType.RABBIT) {
                c.rr(hx - 20f, hy + hry * 0.55f, 40f, 34f, 8f, paint(0xFFFFFFFF.toInt()))
                c.line(hx, hy + hry * 0.55f, hx, hy + hry * 0.55f + 34f, strokePaint(0xFFBDBDBD.toInt(), 5f))
            }
        } else {
            // hair
            val path = Path().apply {
                moveTo(hx - hrx, hy - hry * 0.1f)
                quadTo(hx - hrx, hy - hry * 1.15f, hx, hy - hry * 1.08f)
                quadTo(hx + hrx, hy - hry * 1.15f, hx + hrx, hy - hry * 0.1f)
                quadTo(hx + hrx * 0.4f, hy - hry * 0.62f, hx, hy - hry * 0.55f)
                quadTo(hx - hrx * 0.4f, hy - hry * 0.62f, hx - hrx, hy - hry * 0.1f)
                close()
            }
            c.drawPath(path, paint(0xFF4E342E.toInt()))
            c.ellipse(hx - hrx * 0.62f, hy + hry * 0.42f, 30f, 18f, paint(0x55FF8A80))
            c.ellipse(hx + hrx * 0.62f, hy + hry * 0.42f, 30f, 18f, paint(0x55FF8A80))
        }
    }
    // eyes
    val eyeY = hy - hry * 0.08f; val eyeDx = hrx * 0.42f
    for (s in listOf(-1f, 1f)) {
        when (spec.eyeStyle) {
            1 -> { // happy arcs
                val path = Path().apply {
                    moveTo(hx + s * eyeDx - 30f, eyeY + 8f)
                    quadTo(hx + s * eyeDx, eyeY - 30f, hx + s * eyeDx + 30f, eyeY + 8f)
                }
                c.drawPath(path, strokePaint(0xFF263238.toInt(), 11f))
            }
            2 -> c.line(hx + s * eyeDx - 28f, eyeY, hx + s * eyeDx + 28f, eyeY,
                strokePaint(0xFF263238.toInt(), 10f))
            else -> {
                c.ellipse(hx + s * eyeDx, eyeY, 34f, 42f, paint(0xFFFFFFFF.toInt()))
                c.circle(hx + s * eyeDx, eyeY + 4f, 21f,
                    paint(if (spec.type == DesignType.ROBOT) 0xFF69F0AE.toInt() else 0xFF2E7D32.toInt()))
                c.circle(hx + s * eyeDx, eyeY + 4f, 11f, paint(0xFF111111.toInt()))
                c.circle(hx + s * eyeDx + 8f, eyeY - 8f, 6f, paint(0xFFFFFFFF.toInt()))
            }
        }
    }
    // mouth (neutral smile; animated mouth overlays when speaking)
    val mouthY = hy + hry * (if (spec.type == DesignType.HUMAN) 0.48f else 0.52f)
    val mp = Path().apply {
        moveTo(hx - 34f, mouthY); quadTo(hx, mouthY + 26f, hx + 34f, mouthY)
    }
    c.drawPath(mp, strokePaint(0xFF6D4C41.toInt(), 9f))
    // hat
    when (spec.hat) {
        1 -> { // cap
            c.ellipse(hx, hy - hry * 0.82f, hrx * 0.92f, hry * 0.5f, paint(cloth))
            c.ellipse(hx + hrx * 0.75f, hy - hry * 0.68f, hrx * 0.55f, 20f, paint(clothDark))
        }
        2 -> { // crown
            val path = Path().apply {
                moveTo(hx - 80f, hy - hry * 0.92f); lineTo(hx - 80f, hy - hry * 1.35f)
                lineTo(hx - 40f, hy - hry * 1.05f); lineTo(hx, hy - hry * 1.45f)
                lineTo(hx + 40f, hy - hry * 1.05f); lineTo(hx + 80f, hy - hry * 1.35f)
                lineTo(hx + 80f, hy - hry * 0.92f); close()
            }
            c.drawPath(path, paint(0xFFFFD54F.toInt()))
            c.circle(hx, hy - hry * 1.08f, 13f, paint(0xFFE91E63.toInt()))
        }
        3 -> { // chef
            c.rr(hx - 78f, hy - hry * 1.02f, 156f, 44f, 16f, paint(0xFFFFFFFF.toInt()))
            c.circle(hx - 52f, hy - hry * 1.18f, 46f, paint(0xFFFFFFFF.toInt()))
            c.circle(hx + 52f, hy - hry * 1.18f, 46f, paint(0xFFFFFFFF.toInt()))
            c.circle(hx, hy - hry * 1.32f, 54f, paint(0xFFFFFFFF.toInt()))
        }
    }
    return bmp
}

/** Simple local background removal: flood fill from the borders with a
 * colour-distance threshold. Honest limits: works on fairly uniform
 * backgrounds; it is not AI segmentation. */
fun removeBackground(src: Bitmap, sensitivity: Float): Bitmap {
    val maxSide = 900
    val scale = min(1f, maxSide.toFloat() / max(src.width, src.height))
    val w = max(1, (src.width * scale).toInt()); val h = max(1, (src.height * scale).toInt())
    val bmp = Bitmap.createScaledBitmap(src, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
    val pixels = IntArray(w * h); bmp.getPixels(pixels, 0, w, 0, 0, w, h)
    // reference colour = average of corners
    val corners = listOf(pixels[0], pixels[w - 1], pixels[(h - 1) * w], pixels[h * w - 1])
    val rr = corners.sumOf { Color.red(it) } / 4
    val gg = corners.sumOf { Color.green(it) } / 4
    val bb = corners.sumOf { Color.blue(it) } / 4
    val thresh = 30f + sensitivity * 190f
    fun isBg(px: Int): Boolean {
        if (Color.alpha(px) < 16) return true
        val dr = Color.red(px) - rr; val dg = Color.green(px) - gg; val db = Color.blue(px) - bb
        return sqrt((dr * dr + dg * dg + db * db).toFloat()) < thresh
    }
    val visited = BooleanArray(w * h)
    val queue = ArrayDeque<Int>()
    fun seed(i: Int) { if (!visited[i] && isBg(pixels[i])) { visited[i] = true; queue.add(i) } }
    for (x in 0 until w) { seed(x); seed((h - 1) * w + x) }
    for (y in 0 until h) { seed(y * w); seed(y * w + w - 1) }
    while (queue.isNotEmpty()) {
        val i = queue.removeFirst()
        pixels[i] = Color.TRANSPARENT
        val x = i % w; val y = i / w
        if (x > 0) seed(i - 1); if (x < w - 1) seed(i + 1)
        if (y > 0) seed(i - w); if (y < h - 1) seed(i + w)
    }
    bmp.setPixels(pixels, 0, w, 0, 0, w, h)
    return bmp
}

/** Layered programmatic places with light parallax (offset in px). */
fun drawPlace(c: Canvas, w: Int, h: Int, place: PlaceDef, t: Float,
              parallax: Float, photo: Bitmap?, workshop: Bitmap?) {
    val W = w.toFloat(); val H = h.toFloat()
    val wall = place.wallColor; val accent = place.accentColor
    fun sky(top: Int, bottom: Int) {
        val p = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, H, top, bottom, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, W, H, p)
    }
    fun sunMoon() {
        when (place.dayTime) {
            DayTime.DAY -> { c.circle(W * 0.82f, H * 0.12f, W * 0.055f, paint(0xFFFFF59D.toInt()))
                c.circle(W * 0.82f, H * 0.12f, W * 0.04f, paint(0xFFFFEE58.toInt())) }
            DayTime.SUNSET -> c.circle(W * 0.5f, H * 0.52f, W * 0.09f, paint(0xFFFF8A65.toInt()))
            DayTime.NIGHT -> {
                c.circle(W * 0.82f, H * 0.12f, W * 0.045f, paint(0xFFECEFF1.toInt()))
                c.circle(W * 0.845f, H * 0.105f, W * 0.04f, paint(0xFF1A237E.toInt()))
                for (i in 0 until 40) {
                    val sx = ((i * 137) % 100) / 100f * W; val sy = ((i * 89) % 45) / 100f * H
                    c.circle(sx, sy, 2.5f, paint(0xCCFFFFFF.toInt()))
                }
            }
        }
    }
    fun clouds(off: Float) {
        val cp = paint(0xB3FFFFFF.toInt())
        for (i in 0..2) {
            val cx = ((i * 0.37f + 0.15f) * W + off + t * 6f) % (W * 1.2f) - W * 0.1f
            val cy = H * (0.10f + i * 0.05f)
            c.ellipse(cx, cy, W * 0.11f, H * 0.022f, cp)
            c.ellipse(cx + W * 0.07f, cy + H * 0.012f, W * 0.08f, H * 0.018f, cp)
        }
    }
    fun window_(x: Float, y: Float, ww: Float, hh: Float) {
        c.rr(x - 8, y - 8, ww + 16, hh + 16, 14f, paint(0xFF6D4C41.toInt()))
        val glass = when (place.dayTime) {
            DayTime.DAY -> 0xFFB3E5FC.toInt(); DayTime.SUNSET -> 0xFFFFCC80.toInt(); DayTime.NIGHT -> 0xFF1A237E.toInt()
        }
        c.rr(x, y, ww, hh, 10f, paint(glass))
        c.line(x + ww / 2, y, x + ww / 2, y + hh, strokePaint(0xFF6D4C41.toInt(), 8f))
        c.line(x, y + hh / 2, x + ww, y + hh / 2, strokePaint(0xFF6D4C41.toInt(), 8f))
        if (place.dayTime != DayTime.NIGHT)
            c.circle(x + ww * 0.72f, y + hh * 0.28f, ww * 0.13f, paint(0xFFFFF59D.toInt()))
    }
    fun lamp(x: Float, y: Float) {
        c.line(x, 0f, x, y, strokePaint(0xFF37474F.toInt(), 6f))
        val glow = paint(0x55FFD54F.toInt())
        c.circle(x, y + H * 0.03f, W * 0.09f, glow)
        val path = Path().apply {
            moveTo(x - W * 0.05f, y + H * 0.045f); lineTo(x + W * 0.05f, y + H * 0.045f)
            lineTo(x + W * 0.028f, y); lineTo(x - W * 0.028f, y); close()
        }
        c.drawPath(path, paint(accent))
        c.circle(x, y + H * 0.038f, W * 0.016f, paint(0xFFFFF9C4.toInt()))
    }
    fun plant(x: Float, y: Float, s: Float) {
        c.rr(x - 26f * s, y, 52f * s, 44f * s, 10f, paint(0xFFB3541E.toInt()))
        for (i in -2..2) {
            c.ellipse(x + i * 20f * s, y - 34f * s - abs(i) * -8f * s, 20f * s, 42f * s,
                paint(if (i % 2 == 0) 0xFF2E7D32.toInt() else 0xFF43A047.toInt()))
        }
    }
    fun shelf(x: Float, y: Float, ww: Float) {
        for (row in 0..2) {
            val sy = y + row * H * 0.085f
            c.rr(x, sy + H * 0.055f, ww, 12f, 6f, paint(0xFF6D4C41.toInt()))
            for (i in 0 until 5) {
                val bx = x + 14f + i * (ww - 28f) / 5f
                val cols = intArrayOf(0xFFEF5350.toInt(), 0xFF42A5F5.toInt(), 0xFFFFCA28.toInt(),
                    0xFF66BB6A.toInt(), 0xFFAB47BC.toInt())
                c.rr(bx, sy + H * 0.055f - H * 0.045f, (ww - 40f) / 5f, H * 0.045f, 6f,
                    paint(cols[(i + row) % cols.size]))
            }
        }
    }
    fun sign(x: Float, y: Float, ww: Float, text: String) {
        c.rr(x, y, ww, H * 0.055f, 16f, paint(accent))
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = H * 0.032f; textAlign = Paint.Align.CENTER
            typeface = Fonts.typeface(FontKind.KUFI)
        }
        c.drawText(text, x + ww / 2, y + H * 0.04f, tp)
    }
    val far = parallax * 0.35f; val near = parallax
    when (place.kind) {
        PlaceKind.PHOTO -> {
            if (photo != null) drawCover(c, photo, w, h, near * 0.4f)
            else sky(0xFF37474F.toInt(), 0xFF102027.toInt())
        }
        PlaceKind.WORKSHOP -> {
            if (workshop != null) drawCover(c, workshop, w, h, near * 0.4f)
            else { sky(shade(wall, 0.7f), shade(wall, 1.1f)) }
            // forge glow flicker
            val flick = 0.75f + 0.25f * sin(t * 9f)
            c.circle(W * 0.84f, H * 0.62f, W * 0.20f * flick, paint(0x33FF8F00.toInt()))
        }
        PlaceKind.GRADIENT -> {
            sky(shade(wall, 0.65f), accent)
            for (i in 0 until 26) {
                val bx = ((i * 173) % 100) / 100f * W + far * 0.3f
                val by = ((i * 61) % 100) / 100f * H
                c.circle(bx, by, 3f + (i % 4) * 2f, paint(0x66FFFFFF.toInt()))
            }
            c.ellipse(W / 2, H * 0.93f, W * 0.42f, H * 0.045f, paint(0x33000000.toInt()))
        }
        PlaceKind.NATURE, PlaceKind.SEA -> {
            val top = when (place.dayTime) {
                DayTime.DAY -> 0xFF81D4FA.toInt(); DayTime.SUNSET -> 0xFFFFAB91.toInt(); DayTime.NIGHT -> 0xFF1A237E.toInt()
            }
            val bot = when (place.dayTime) {
                DayTime.DAY -> 0xFFE1F5FE.toInt(); DayTime.SUNSET -> 0xFFFFE0B2.toInt(); DayTime.NIGHT -> 0xFF283593.toInt()
            }
            sky(top, bot); sunMoon(); clouds(far)
            if (place.kind == PlaceKind.NATURE) {
                c.ellipse(W * 0.15f + far, H * 0.72f, W * 0.55f, H * 0.16f, paint(0xFF81C784.toInt()))
                c.ellipse(W * 0.9f + far, H * 0.74f, W * 0.5f, H * 0.15f, paint(0xFF66BB6A.toInt()))
                c.drawRect(0f, H * 0.78f, W, H, paint(0xFF43A047.toInt()))
                for (i in 0 until 30) {
                    val fx = ((i * 149) % 100) / 100f * W + near * 0.5f
                    val fy = H * 0.82f + ((i * 37) % 16) / 100f * H
                    c.circle(fx, fy, 5f, paint(intArrayOf(0xFFFFEB3B.toInt(), 0xFFF48FB1.toInt(), 0xFFFFFFFF.toInt())[i % 3]))
                }
                if ("نباتات" in place.elements) {
                    drawProp(c, w, h, PropKind.TREE, 0.14f, 0.80f, 1.15f, t)
                    drawProp(c, w, h, PropKind.TREE, 0.88f, 0.82f, 0.9f, t)
                }
            } else {
                c.drawRect(0f, H * 0.55f, W, H * 0.82f, paint(0xFF0288D1.toInt()))
                for (row in 0..4) {
                    val wy = H * (0.59f + row * 0.05f)
                    val wp = strokePaint(0x88FFFFFF.toInt(), 5f)
                    val path = Path()
                    var x = -20f
                    path.moveTo(x, wy)
                    while (x < W + 40) {
                        path.quadTo(x + 30f, wy - 9f + sin(t * 2f + row) * 3f, x + 60f, wy)
                        x += 60f
                    }
                    c.drawPath(path, wp)
                }
                c.drawRect(0f, H * 0.82f, W, H, paint(0xFFFFE0B2.toInt()))
                // boat
                val bx = W * 0.72f + far; val by = H * 0.60f + sin(t * 1.4f) * 5f
                val hull = Path().apply {
                    moveTo(bx - W * 0.09f, by); lineTo(bx + W * 0.09f, by)
                    lineTo(bx + W * 0.06f, by + H * 0.03f); lineTo(bx - W * 0.06f, by + H * 0.03f); close()
                }
                c.drawPath(hull, paint(0xFF6D4C41.toInt()))
                val sail = Path().apply {
                    moveTo(bx, by - H * 0.11f); lineTo(bx, by); lineTo(bx + W * 0.07f, by); close()
                }
                c.drawPath(sail, paint(0xFFFFFFFF.toInt()))
                if ("نباتات" in place.elements) drawProp(c, w, h, PropKind.TREE, 0.10f, 0.86f, 0.8f, t)
            }
        }
        PlaceKind.STREET -> {
            val top = when (place.dayTime) {
                DayTime.DAY -> 0xFF90CAF9.toInt(); DayTime.SUNSET -> 0xFFFFAB91.toInt(); DayTime.NIGHT -> 0xFF1A237E.toInt()
            }
            sky(top, shade(top, 1.25f)); sunMoon(); clouds(far)
            val cols = intArrayOf(0xFFB0BEC5.toInt(), 0xFFFFCCBC.toInt(), 0xFFC5CAE9.toInt(), 0xFFFFE0B2.toInt())
            for (i in 0 until 5) {
                val bw = W * 0.24f; val bx = i * bw - W * 0.04f + far
                val bh = H * (0.34f + (i % 3) * 0.07f)
                c.rr(bx, H * 0.78f - bh, bw * 0.92f, bh, 8f, paint(cols[i % cols.size]))
                for (r in 0 until 4) for (col in 0 until 3) {
                    val lit = place.dayTime == DayTime.NIGHT && (r + col + i) % 2 == 0
                    c.rr(bx + 14f + col * bw * 0.28f, H * 0.78f - bh + 18f + r * bh * 0.22f,
                        bw * 0.18f, bh * 0.14f, 5f,
                        paint(if (lit) 0xFFFFF59D.toInt() else 0xFF78909C.toInt()))
                }
            }
            c.drawRect(0f, H * 0.78f, W, H, paint(0xFF616161.toInt()))
            c.drawRect(0f, H * 0.78f, W, H * 0.035f, paint(0xFF9E9E9E.toInt()))
            for (i in 0 until 6) {
                val dx = ((i * W * 0.2f + near * 1.6f) % (W * 1.2f)) - W * 0.1f
                c.rr(dx, H * 0.90f, W * 0.09f, 10f, 5f, paint(0xFFFFFFFF.toInt()))
            }
            if ("إضاءة" in place.elements) {
                drawProp(c, w, h, PropKind.LAMP, 0.08f, 0.80f, 1f, t)
                drawProp(c, w, h, PropKind.LAMP, 0.92f, 0.80f, 1f, t)
            }
            if ("لافتة" in place.elements) sign(W * 0.30f, H * 0.16f, W * 0.40f, place.name)
        }
        else -> { // interiors: SHOP HOME CAFE OFFICE
            sky(shade(wall, 1.08f), shade(wall, 0.82f))
            // wall panels
            for (i in 0 until 6) c.line(i * W / 5f + far * 0.2f, 0f, i * W / 5f + far * 0.2f,
                H * 0.80f, strokePaint(0x22000000.toInt(), 4f))
            // floor
            val floor = Path().apply {
                moveTo(0f, H * 0.80f); lineTo(W, H * 0.80f); lineTo(W, H); lineTo(0f, H); close()
            }
            c.drawPath(floor, paint(shade(wall, 0.55f)))
            for (i in 0 until 7) c.line(i * W / 6f + near * 0.6f, H * 0.80f,
                i * W / 6f - W * 0.06f + near * 0.6f, H, strokePaint(0x33000000.toInt(), 5f))
            c.ellipse(W / 2, H * 0.925f, W * 0.38f, H * 0.04f, paint(accent))
            c.ellipse(W / 2, H * 0.925f, W * 0.30f, H * 0.03f, paint(shade(accent, 0.75f)))
            if ("نوافذ" in place.elements) {
                window_(W * 0.06f + far * 0.3f, H * 0.10f, W * 0.26f, H * 0.30f)
                if (place.kind != PlaceKind.SHOP)
                    window_(W * 0.68f + far * 0.3f, H * 0.10f, W * 0.26f, H * 0.30f)
            }
            if ("إضاءة" in place.elements) { lamp(W * 0.5f, H * 0.07f) }
            if ("رفوف" in place.elements || place.kind == PlaceKind.SHOP || place.kind == PlaceKind.OFFICE)
                shelf(W * 0.62f + far * 0.3f, H * 0.42f, W * 0.32f)
            if ("لافتة" in place.elements || place.kind == PlaceKind.SHOP || place.kind == PlaceKind.CAFE)
                sign(W * 0.24f, H * 0.045f, W * 0.52f, place.name)
            if ("أثاث" in place.elements || place.kind == PlaceKind.HOME || place.kind == PlaceKind.CAFE) {
                // sofa / counter
                val sy = H * 0.68f
                if (place.kind == PlaceKind.CAFE || place.kind == PlaceKind.SHOP) {
                    c.rr(W * 0.04f + near * 0.3f, sy, W * 0.34f, H * 0.13f, 14f, paint(shade(accent, 0.8f)))
                    c.rr(W * 0.04f + near * 0.3f, sy, W * 0.34f, H * 0.025f, 10f, paint(0xFF8D6E63.toInt()))
                } else {
                    c.rr(W * 0.03f + near * 0.3f, sy - H * 0.05f, W * 0.36f, H * 0.10f, 26f, paint(accent))
                    c.rr(W * 0.03f + near * 0.3f, sy + H * 0.03f, W * 0.36f, H * 0.07f, 20f, paint(shade(accent, 0.85f)))
                    c.rr(W * 0.08f + near * 0.3f, sy - H * 0.035f, W * 0.12f, H * 0.06f, 14f, paint(0xFFFFF3E0.toInt()))
                }
            }
            if (place.kind == PlaceKind.OFFICE) {
                c.rr(W * 0.05f, H * 0.70f, W * 0.34f, H * 0.02f, 8f, paint(0xFF6D4C41.toInt()))
                c.rr(W * 0.13f, H * 0.60f, W * 0.18f, H * 0.10f, 8f, paint(0xFF263238.toInt()))
                c.rr(W * 0.145f, H * 0.612f, W * 0.15f, H * 0.076f, 5f, paint(0xFF4FC3F7.toInt()))
            }
            if ("نباتات" in place.elements) {
                plant(W * 0.92f + near * 0.4f, H * 0.76f, W / 720f * 1.2f)
                plant(W * 0.07f + near * 0.4f, H * 0.78f, W / 720f)
            }
            if (place.kind == PlaceKind.HOME) {
                // picture frame
                c.rr(W * 0.40f, H * 0.14f, W * 0.20f, H * 0.13f, 10f, paint(0xFF6D4C41.toInt()))
                c.rr(W * 0.415f, H * 0.15f, W * 0.17f, H * 0.11f, 8f, paint(0xFFB3E5FC.toInt()))
                c.circle(W * 0.50f, H * 0.20f, W * 0.035f, paint(0xFFFFEE58.toInt()))
                c.ellipse(W * 0.50f, H * 0.255f, W * 0.07f, H * 0.02f, paint(0xFF66BB6A.toInt()))
            }
        }
    }
    // day-time wash
    when (place.dayTime) {
        DayTime.SUNSET -> c.drawRect(0f, 0f, W, H, paint(0x2AFF7043.toInt()))
        DayTime.NIGHT -> c.drawRect(0f, 0f, W, H, paint(0x381A237E.toInt()))
        DayTime.DAY -> Unit
    }
}

fun drawCover(c: Canvas, bmp: Bitmap, w: Int, h: Int, offsetX: Float = 0f) {
    val scale = max(w.toFloat() / bmp.width, h.toFloat() / bmp.height) * 1.06f
    val dw = bmp.width * scale; val dh = bmp.height * scale
    val dx = (w - dw) / 2 + offsetX.coerceIn(-w * 0.03f, w * 0.03f)
    val dy = (h - dh) / 2
    c.drawBitmap(bmp, null, RectF(dx, dy, dx + dw, dy + dh),
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
}

fun drawProp(c: Canvas, w: Int, h: Int, prop: PropKind, fx: Float, fy: Float, s: Float, t: Float) {
    val W = w.toFloat(); val H = h.toFloat()
    val x = fx * W; val y = fy * H; val u = W / 720f * s
    when (prop) {
        PropKind.TREE -> {
            c.rr(x - 16f * u, y - 150f * u, 32f * u, 150f * u, 12f * u, paint(0xFF6D4C41.toInt()))
            val sway = sin(t * 1.2f + fx * 9f) * 6f * u
            c.circle(x + sway, y - 215f * u, 88f * u, paint(0xFF2E7D32.toInt()))
            c.circle(x - 62f * u + sway, y - 165f * u, 60f * u, paint(0xFF43A047.toInt()))
            c.circle(x + 62f * u + sway, y - 165f * u, 60f * u, paint(0xFF388E3C.toInt()))
            for (i in 0 until 6) c.circle(x + ((i * 53) % 120 - 60) * u + sway,
                y - (150 + (i * 37) % 110) * u, 9f * u, paint(0xFFEF5350.toInt()))
        }
        PropKind.TABLE -> {
            c.rr(x - 110f * u, y - 92f * u, 220f * u, 22f * u, 10f * u, paint(0xFF8D6E63.toInt()))
            for (dx in listOf(-92f, 78f)) c.rr(x + dx * u, y - 72f * u, 16f * u, 72f * u, 6f * u, paint(0xFF6D4C41.toInt()))
            c.rr(x - 30f * u, y - 128f * u, 60f * u, 36f * u, 8f * u, paint(0xFF42A5F5.toInt()))
        }
        PropKind.CAR -> {
            c.rr(x - 150f * u, y - 86f * u, 300f * u, 62f * u, 26f * u, paint(0xFFC62828.toInt()))
            c.rr(x - 96f * u, y - 140f * u, 180f * u, 62f * u, 26f * u, paint(0xFFAD1457.toInt()))
            c.rr(x - 82f * u, y - 132f * u, 72f * u, 44f * u, 12f * u, paint(0xFFB3E5FC.toInt()))
            c.rr(x + 6f * u, y - 132f * u, 64f * u, 44f * u, 12f * u, paint(0xFFB3E5FC.toInt()))
            for (dx in listOf(-92f, 92f)) {
                c.circle(x + dx * u, y - 22f * u, 34f * u, paint(0xFF212121.toInt()))
                c.circle(x + dx * u, y - 22f * u, 16f * u, paint(0xFFBDBDBD.toInt()))
            }
            c.circle(x + 142f * u, y - 62f * u, 12f * u, paint(0xFFFFF59D.toInt()))
        }
        PropKind.DOOR -> {
            c.rr(x - 72f * u, y - 280f * u, 144f * u, 280f * u, 12f * u, paint(0xFF6D4C41.toInt()))
            c.rr(x - 56f * u, y - 262f * u, 112f * u, 110f * u, 10f * u, paint(0xFF8D6E63.toInt()))
            c.rr(x - 56f * u, y - 132f * u, 112f * u, 110f * u, 10f * u, paint(0xFF8D6E63.toInt()))
            c.circle(x + 46f * u, y - 140f * u, 11f * u, paint(0xFFFFD54F.toInt()))
        }
        PropKind.LAMP -> {
            c.line(x, y, x, y - 240f * u, strokePaint(0xFF37474F.toInt(), 12f * u))
            c.circle(x, y - 258f * u, 52f * u, paint(0x44FFD54F.toInt()))
            c.circle(x, y - 258f * u, 24f * u, paint(0xFFFFF9C4.toInt()))
            c.rr(x - 30f * u, y - 292f * u, 60f * u, 20f * u, 8f * u, paint(0xFF37474F.toInt()))
        }
        PropKind.SIGN -> {
            c.line(x, y, x, y - 190f * u, strokePaint(0xFF6D4C41.toInt(), 14f * u))
            c.rr(x - 95f * u, y - 290f * u, 190f * u, 104f * u, 16f * u, paint(0xFFFFB020.toInt()))
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF4E342E.toInt(); textSize = 44f * u; textAlign = Paint.Align.CENTER
                typeface = Fonts.typeface(FontKind.KUFI)
            }
            c.drawText("أهلاً", x, y - 222f * u, tp)
        }
        PropKind.NONE -> Unit
    }
}

fun drawWeather(c: Canvas, w: Int, h: Int, weather: WeatherKind, t: Float) {
    val W = w.toFloat(); val H = h.toFloat()
    when (weather) {
        WeatherKind.RAIN -> {
            val p = strokePaint(0x99B3E5FC.toInt(), 4f)
            for (i in 0 until 90) {
                val x = ((i * 97) % 100) / 100f * W + sin(t * 3f + i) * 8f
                val y = (((i * 57) % 100) / 100f + t * 0.85f) % 1f * H
                c.line(x, y, x - 9f, y + 30f, p)
            }
            c.drawRect(0f, 0f, W, H, paint(0x1837474F.toInt()))
        }
        WeatherKind.SNOW -> {
            for (i in 0 until 80) {
                val x = ((i * 83) % 100) / 100f * W + sin(t * 1.3f + i * 1.7f) * 26f
                val y = (((i * 41) % 100) / 100f + t * 0.14f) % 1f * H
                c.circle(x, y, 4f + (i % 4) * 2.2f, paint(0xE6FFFFFF.toInt()))
            }
        }
        WeatherKind.WIND -> {
            val p = strokePaint(0x77FFFFFF.toInt(), 6f)
            for (i in 0 until 14) {
                val y = ((i * 71) % 90 + 5) / 100f * H
                val x = (((i * 37) % 100) / 100f + t * 0.55f) % 1.3f * W - W * 0.15f
                val path = Path().apply {
                    moveTo(x, y); quadTo(x + W * 0.10f, y - 16f, x + W * 0.20f, y)
                }
                c.drawPath(path, p)
                c.circle(x + W * 0.22f, y + 8f, 6f, paint(0xFFA1887F.toInt()))
            }
        }
        WeatherKind.LIGHTNING -> {
            c.drawRect(0f, 0f, W, H, paint(0x2A1A237E.toInt()))
            val flash = (t % 3.7f) < 0.12f || ((t + 0.18f) % 3.7f) < 0.07f
            if (flash) {
                c.drawRect(0f, 0f, W, H, paint(0x66FFFFFF.toInt()))
                val bx = W * 0.72f
                val bolt = Path().apply {
                    moveTo(bx, 0f); lineTo(bx - W * 0.07f, H * 0.22f); lineTo(bx - W * 0.01f, H * 0.22f)
                    lineTo(bx - W * 0.09f, H * 0.42f); lineTo(bx + W * 0.05f, H * 0.18f)
                    lineTo(bx - W * 0.01f, H * 0.18f); lineTo(bx + W * 0.04f, 0f); close()
                }
                c.drawPath(bolt, paint(0xFFFFEE58.toInt()))
            }
            drawWeather(c, w, h, WeatherKind.RAIN, t)
        }
        WeatherKind.NONE -> Unit
    }
}

fun drawEffects(c: Canvas, w: Int, h: Int, effects: Set<String>, t: Float) {
    val W = w.toFloat(); val H = h.toFloat()
    if ("شرر" in effects) for (i in 0 until 42) {
        val x = ((i * 131) % 100) / 100f * W + sin(t * 2f + i) * 14f
        val y = H - (((i * 47) % 100) / 100f + t * 0.16f) % 1f * H * 0.85f
        c.circle(x, y, 2.5f + (i % 3) * 1.8f, paint(0xCCFFB020.toInt()))
    }
    if ("قلوب" in effects) for (i in 0 until 14) {
        val x = ((i * 89) % 92 + 4) / 100f * W + sin(t * 1.6f + i * 2f) * 18f
        val y = H - (((i * 61) % 100) / 100f + t * 0.11f) % 1f * H * 0.8f
        val s = 11f + (i % 3) * 5f
        val path = Path().apply {
            moveTo(x, y + s * 0.9f)
            cubicTo(x - s * 1.5f, y - s * 0.2f, x - s * 0.6f, y - s * 1.2f, x, y - s * 0.35f)
            cubicTo(x + s * 0.6f, y - s * 1.2f, x + s * 1.5f, y - s * 0.2f, x, y + s * 0.9f)
        }
        c.drawPath(path, paint(0xCCE91E63.toInt()))
    }
    if ("غبار" in effects) for (i in 0 until 30) {
        val x = ((i * 113) % 100) / 100f * W
        val y = H * 0.86f + ((i * 29) % 12) / 100f * H - abs(sin(t * 2.2f + i)) * 16f
        c.circle(x, y, 7f + (i % 4) * 4f, paint(0x33D7CCC8.toInt()))
    }
    if ("نجوم" in effects) for (i in 0 until 22) {
        val x = ((i * 149) % 96 + 2) / 100f * W
        val y = ((i * 67) % 55) / 100f * H
        val s = 7f + 5f * abs(sin(t * 2.6f + i))
        val path = Path().apply {
            moveTo(x, y - s); lineTo(x + s * 0.28f, y - s * 0.28f); lineTo(x + s, y)
            lineTo(x + s * 0.28f, y + s * 0.28f); lineTo(x, y + s); lineTo(x - s * 0.28f, y + s * 0.28f)
            lineTo(x - s, y); lineTo(x - s * 0.28f, y - s * 0.28f); close()
        }
        c.drawPath(path, paint(0xCCFFD54F.toInt()))
    }
}

/** Rigid-part character drawing. Each part is clipped from the source image
 * and rotated purely around its joint: no stretching, no distortion. */
object CharacterPainter {
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private fun quadPath(a: Pt, b: Pt, halfW: Float, extendA: Float, extendB: Float): Path {
        val d = b - a; val len = max(0.001f, d.dist(Pt(0f, 0f)))
        val ux = d.x / len; val uy = d.y / len
        val px = -uy * halfW; val py = ux * halfW
        val a2 = Pt(a.x - ux * extendA, a.y - uy * extendA)
        val b2 = Pt(b.x + ux * extendB, b.y + uy * extendB)
        return Path().apply {
            moveTo(a2.x + px, a2.y + py); lineTo(b2.x + px, b2.y + py)
            lineTo(b2.x - px, b2.y - py); lineTo(a2.x - px, a2.y - py); close()
        }
    }

    /**
     * Draw character into box (cx = center x px, groundY = feet y px,
     * heightPx = character height). Source bitmap is the full character.
     */
    fun draw(
        c: Canvas, bmp: Bitmap, def: CharacterDef, pose: Pose,
        cx: Float, groundY: Float, heightPx: Float, flip: Boolean,
        expression: Expression, speaking: Boolean, catViews: List<Bitmap> = emptyList()
    ) {
        // shadow
        c.ellipse(cx, groundY + heightPx * 0.012f, heightPx * 0.20f, heightPx * 0.022f,
            paint(0x40000000.toInt()))
        if (pose.rotateView >= 0 && catViews.isNotEmpty()) {
            val view = catViews[min(pose.rotateView, catViews.size - 1)]
            val vw = heightPx * view.width / view.height
            val top = groundY - heightPx + pose.rootDy * heightPx
            c.drawBitmap(view, null, RectF(cx - vw / 2, top, cx + vw / 2, top + heightPx), bmpPaint)
            return
        }
        val aspect = bmp.width.toFloat() / bmp.height
        val boxW = heightPx * aspect
        val boxX = cx - boxW / 2
        val boxY = groundY - heightPx
        fun src(p: Pt) = Pt(p.x * bmp.width, p.y * bmp.height)
        fun dst(p: Pt): Pt {
            val fx = if (flip) 1f - p.x else p.x
            return Pt(boxX + fx * boxW, boxY + p.y * heightPx)
        }
        val j = def.joints
        fun g(k: Joint) = j[k] ?: defaultJoints()[k]!!
        val cur = fkJoints(def, pose)
        fun curPt(k: Joint): Pt {
            val p = cur[k] ?: g(k)
            return if (flip) Pt(1f - p.x, p.y) else p
        }
        val sx = boxW / bmp.width; val sy = heightPx / bmp.height
        val flipSign = if (flip) -1f else 1f

        fun part(clip: Path, pivotSrc: Joint, pivotCur: Pt, angleDeg: Float) {
            c.save()
            val pc = dst(pivotCur); val ps = src(g(pivotSrc))
            c.translate(pc.x, pc.y)
            c.rotate(angleDeg * flipSign)
            c.scale(sx * flipSign, sy)
            c.translate(-ps.x, -ps.y)
            c.clipPath(clip)
            c.drawBitmap(bmp, 0f, 0f, bmpPaint)
            c.restore()
        }
        fun limb(a: Joint, b: Joint, halfWNorm: Float, angle: Float,
                 extendA: Float = 0.035f, extendB: Float = 0.03f) {
            val pa = src(g(a)); val pb = src(g(b))
            val halfW = halfWNorm * bmp.width
            part(quadPath(pa, pb, halfW, extendA * bmp.height, extendB * bmp.height),
                a, curPt(a), angle)
        }
        val shoulderW = abs(g(Joint.SHOULDER_R).x - g(Joint.SHOULDER_L).x)
        val armW = max(0.045f, shoulderW * 0.20f)
        val legW = max(0.055f, shoulderW * 0.26f)
        val lean = pose.lean
        // far limbs first (left = far when facing viewer, simple draw order)
        if (!def.halfBody) {
            limb(Joint.HIP_L, Joint.KNEE_L, legW, pose.hipL)
            limb(Joint.KNEE_L, Joint.ANKLE_L, legW * 0.9f, pose.hipL + pose.kneeL, 0.02f, 0.075f)
        }
        limb(Joint.SHOULDER_L, Joint.ELBOW_L, armW, lean + pose.shL)
        limb(Joint.ELBOW_L, Joint.WRIST_L, armW * 0.9f, lean + pose.shL + pose.elL, 0.02f, 0.02f)
        // hand L rigid around wrist
        run {
            val wr = src(g(Joint.WRIST_L)); val r = armW * 1.25f * bmp.width
            val clip = Path().apply { addCircle(wr.x, wr.y + r * 0.55f, r, Path.Direction.CW) }
            part(clip, Joint.WRIST_L, curPt(Joint.WRIST_L), lean + pose.shL + pose.elL + pose.wrL)
        }
        if (!def.halfBody) {
            limb(Joint.HIP_R, Joint.KNEE_R, legW, pose.hipR)
            limb(Joint.KNEE_R, Joint.ANKLE_R, legW * 0.9f, pose.hipR + pose.kneeR, 0.02f, 0.075f)
        }
        // torso (covers shoulder/hip roots: no cut lines)
        run {
            val sl = src(g(Joint.SHOULDER_L)); val sr = src(g(Joint.SHOULDER_R))
            val hl = src(g(Joint.HIP_L)); val hr = src(g(Joint.HIP_R))
            val neck = src(g(Joint.NECK))
            val padX = shoulderW * 0.22f * bmp.width
            val topY = min(sl.y, sr.y) - 0.045f * bmp.height
            val botY = max(hl.y, hr.y) + 0.075f * bmp.height
            val clip = Path().apply {
                moveTo(neck.x - padX * 0.7f, topY)
                lineTo(min(sl.x, sr.x) - padX, topY + 0.02f * bmp.height)
                lineTo(min(hl.x, hr.x) - padX * 0.8f, botY)
                lineTo(max(hl.x, hr.x) + padX * 0.8f, botY)
                lineTo(max(sl.x, sr.x) + padX, topY + 0.02f * bmp.height)
                lineTo(neck.x + padX * 0.7f, topY)
                close()
            }
            val hipMid = Pt((g(Joint.HIP_L).x + g(Joint.HIP_R).x) / 2 + pose.rootDx,
                (g(Joint.HIP_L).y + g(Joint.HIP_R).y) / 2 + pose.rootDy)
            // torso rotates around hip midpoint: use custom transform
            c.save()
            val pc = dst(if (flip) Pt(1f - hipMid.x, hipMid.y) else hipMid)
            val ps = Pt((hl.x + hr.x) / 2, (hl.y + hr.y) / 2)
            c.translate(pc.x, pc.y); c.rotate(lean * flipSign)
            c.scale(sx * flipSign, sy); c.translate(-ps.x, -ps.y)
            c.clipPath(clip); c.drawBitmap(bmp, 0f, 0f, bmpPaint)
            c.restore()
        }
        // head rigid around neck, deep overlap under collar area
        run {
            val neck = src(g(Joint.NECK))
            val headH = max(0.10f, g(Joint.NECK).y * 0.98f) * bmp.height
            val headRx = max(shoulderW * 0.78f, 0.13f) * bmp.width
            val clip = Path().apply {
                addOval(RectF(neck.x - headRx, neck.y - headH, neck.x + headRx,
                    neck.y + 0.055f * bmp.height), Path.Direction.CW)
            }
            part(clip, Joint.NECK, curPt(Joint.NECK), lean + pose.head + pose.headNod * 0.4f)
            // face overlays: blink / wink / mouth / expression
            val nc = dst(curPt(Joint.NECK))
            val headTopY = nc.y - headH * sy
            val faceCx = nc.x
            val eyeY = headTopY + headH * sy * 0.46f
            val eyeDx = headRx * sx * 0.42f
            val skin = 0xFFF2C894.toInt()
            if (pose.blink > 0.5f || pose.wink) {
                val lp = strokePaint(0xFF37474F.toInt(), max(3f, heightPx * 0.006f))
                if (pose.blink > 0.5f) {
                    c.line(faceCx - eyeDx - heightPx * 0.02f, eyeY, faceCx - eyeDx + heightPx * 0.02f, eyeY, lp)
                    c.line(faceCx + eyeDx - heightPx * 0.02f, eyeY, faceCx + eyeDx + heightPx * 0.02f, eyeY, lp)
                } else {
                    c.line(faceCx + eyeDx - heightPx * 0.02f, eyeY, faceCx + eyeDx + heightPx * 0.02f, eyeY, lp)
                }
            }
            // brows for expressions (designed characters read best)
            if (expression != Expression.NEUTRAL && def.kind == CharKind.DESIGNED) {
                val bp = strokePaint(0xFF37474F.toInt(), max(3.5f, heightPx * 0.008f))
                val browY = eyeY - heightPx * 0.045f
                val bw = heightPx * 0.028f
                when (expression) {
                    Expression.HAPPY -> {
                        c.line(faceCx - eyeDx - bw, browY + 4f, faceCx - eyeDx + bw, browY - 6f, bp)
                        c.line(faceCx + eyeDx - bw, browY - 6f, faceCx + eyeDx + bw, browY + 4f, bp)
                    }
                    Expression.SAD -> {
                        c.line(faceCx - eyeDx - bw, browY - 8f, faceCx - eyeDx + bw, browY + 6f, bp)
                        c.line(faceCx + eyeDx - bw, browY + 6f, faceCx + eyeDx + bw, browY - 8f, bp)
                    }
                    Expression.SURPRISED -> {
                        c.line(faceCx - eyeDx - bw, browY - 14f, faceCx - eyeDx + bw, browY - 14f, bp)
                        c.line(faceCx + eyeDx - bw, browY - 14f, faceCx + eyeDx + bw, browY - 14f, bp)
                    }
                    Expression.ANGRY -> {
                        c.line(faceCx - eyeDx - bw, browY - 10f, faceCx - eyeDx + bw, browY + 8f, bp)
                        c.line(faceCx + eyeDx - bw, browY + 8f, faceCx + eyeDx + bw, browY - 10f, bp)
                    }
                    Expression.NEUTRAL -> Unit
                }
            }
            // mouth
            val mouthY = headTopY + headH * sy * 0.74f
            val open = if (speaking) pose.mouth else when (expression) {
                Expression.SURPRISED -> 0.7f; Expression.HAPPY -> 0.35f; else -> 0f
            }
            if (open > 0.06f) {
                c.ellipse(faceCx, mouthY, heightPx * 0.020f, heightPx * 0.030f * open + 2f,
                    paint(0xFF7B1F2A.toInt()))
                c.ellipse(faceCx, mouthY + heightPx * 0.012f * open, heightPx * 0.013f,
                    heightPx * 0.012f * open + 1f, paint(0xFFE57373.toInt()))
            } else if (expression == Expression.SAD || expression == Expression.ANGRY) {
                val mp = Path().apply {
                    moveTo(faceCx - heightPx * 0.024f, mouthY + heightPx * 0.014f)
                    quadTo(faceCx, mouthY - heightPx * 0.012f, faceCx + heightPx * 0.024f, mouthY + heightPx * 0.014f)
                }
                c.drawPath(mp, strokePaint(0xFF6D4C41.toInt(), max(3f, heightPx * 0.006f)))
            }
            if (expression == Expression.HAPPY && def.kind == CharKind.DESIGNED) {
                c.ellipse(faceCx - eyeDx * 1.5f, mouthY - heightPx * 0.01f, heightPx * 0.022f,
                    heightPx * 0.013f, paint(0x55FF8A80))
                c.ellipse(faceCx + eyeDx * 1.5f, mouthY - heightPx * 0.01f, heightPx * 0.022f,
                    heightPx * 0.013f, paint(0x55FF8A80))
            }
        }
        // near arm over torso
        limb(Joint.SHOULDER_R, Joint.ELBOW_R, armW, lean + pose.shR)
        limb(Joint.ELBOW_R, Joint.WRIST_R, armW * 0.9f, lean + pose.shR + pose.elR, 0.02f, 0.02f)
        run {
            val wr = src(g(Joint.WRIST_R)); val r = armW * 1.25f * bmp.width
            val clip = Path().apply { addCircle(wr.x, wr.y + r * 0.55f, r, Path.Direction.CW) }
            part(clip, Joint.WRIST_R, curPt(Joint.WRIST_R), lean + pose.shR + pose.elR + pose.wrR)
        }
        // carried box
        if (pose.shL < -40f && pose.shR < -40f && abs(pose.shL - pose.shR) < 12f) {
            val wl = dst(curPt(Joint.WRIST_L)); val wr = dst(curPt(Joint.WRIST_R))
            val mx = (wl.x + wr.x) / 2; val my = (wl.y + wr.y) / 2
            val bw2 = heightPx * 0.20f; val bh2 = heightPx * 0.15f
            c.rr(mx - bw2 / 2, my - bh2 * 0.72f, bw2, bh2, 12f, paint(0xFFBCAAA4.toInt()))
            c.line(mx - bw2 / 2, my - bh2 * 0.72f, mx + bw2 / 2, my - bh2 * 0.72f,
                strokePaint(0xFF8D6E63.toInt(), 6f))
            c.line(mx, my - bh2 * 0.72f, mx, my + bh2 * 0.28f, strokePaint(0xFF8D6E63.toInt(), 6f))
        }
    }
}

/** Speech bubble with wrapped Arabic text. */
fun drawBubble(c: Canvas, w: Int, h: Int, text: String, anchorX: Float, anchorY: Float) {
    if (text.isBlank()) return
    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF263238.toInt(); textSize = h * 0.026f; textAlign = Paint.Align.CENTER
        typeface = Fonts.typeface(FontKind.KUFI)
    }
    val maxW = w * 0.72f
    val words = text.split(" "); val lines = ArrayList<String>(); var cur = ""
    for (word in words) {
        val test = if (cur.isEmpty()) word else "$cur $word"
        if (tp.measureText(test) > maxW && cur.isNotEmpty()) { lines.add(cur); cur = word }
        else cur = test
        if (lines.size >= 3) break
    }
    if (cur.isNotEmpty() && lines.size < 4) lines.add(cur)
    val bw = min(maxW + 36f, (lines.maxOfOrNull { tp.measureText(it) } ?: 0f) + 44f)
    val bh = lines.size * h * 0.034f + 30f
    val bx = (anchorX - bw / 2).coerceIn(14f, w - bw - 14f)
    val by = max(16f, anchorY - bh - h * 0.045f)
    c.rr(bx + 4, by + 6, bw, bh, 30f, paint(0x33000000.toInt()))
    c.rr(bx, by, bw, bh, 30f, paint(0xFFFFFFFF.toInt()))
    val tail = Path().apply {
        moveTo(anchorX - 16f, by + bh - 4f); lineTo(anchorX + 16f, by + bh - 4f)
        lineTo(anchorX, by + bh + h * 0.038f); close()
    }
    c.drawPath(tail, paint(0xFFFFFFFF.toInt()))
    lines.forEachIndexed { i, line ->
        c.drawText(line, bx + bw / 2, by + 34f + i * h * 0.034f, tp)
    }
}

/** Full scene frame: place + props + actors (sorted by layer) + weather. */
fun drawSceneFrame(
    c: Canvas, w: Int, h: Int, scene: SceneDef, t: Float,
    place: PlaceDef, placePhoto: Bitmap?, workshop: Bitmap?,
    bitmaps: Map<String, Bitmap>, defs: Map<String, CharacterDef>,
    catViews: List<Bitmap>, speaking: Map<String, Float>,
    bubbleText: Map<String, String>, speed: Float = 0.8f
) {
    // camera
    var camScale = 1f; var camDx = 0f; var camDy = 0f
    val dur = max(0.1f, scene.durationSec)
    val p = (t / dur).coerceIn(0f, 1f)
    when (scene.camera) {
        CameraKind.WIDE -> Unit
        CameraKind.CLOSE -> camScale = 1.35f
        CameraKind.FACE -> { camScale = 2.1f; camDy = h * 0.42f }
        CameraKind.MOVE -> { camScale = 1f + 0.30f * smooth(p); camDy = h * 0.10f * smooth(p) }
        CameraKind.PAN -> camDx = (0.5f - p) * w * 0.14f
    }
    val anyWalk = scene.actors.any { a ->
        a.actions.any { it.kind == ActionKind.WALK || it.kind == ActionKind.JOG }
    }
    val drift = if (scene.parallax25d) Parallax25.cameraDrift(t, dur) else 0f
    val parallax = (if (anyWalk) sin(t * 2.2f) * w * 0.012f else sin(t * 0.5f) * w * 0.004f) +
        Parallax25.backgroundOffsetPx(drift, w) * 2.2f
    c.save()
    c.translate(w / 2f + camDx, h / 2f + camDy)
    c.scale(camScale, camScale)
    c.translate(-w / 2f, -h / 2f)
    drawPlace(c, w, h, place, t, parallax, placePhoto, workshop)
    scene.props.filter { it != PropKind.NONE }.forEachIndexed { i, prop ->
        val fx = when (i % 3) { 0 -> 0.13f; 1 -> 0.87f; else -> 0.5f }
        drawProp(c, w, h, prop, fx, 0.88f, 1f, t)
    }
    val sorted = scene.actors.sortedBy { it.layer }
    for (actor in sorted) {
        val def = defs[actor.charId] ?: continue
        val bmp = bitmaps[actor.charId] ?: continue
        val localT = t - actor.startAt
        if (localT < 0) continue
        val amp = speaking[actor.charId] ?: 0f
        val pose = poseAt(actor.actions, localT, speed, def.halfBody, amp,
            def.kind == CharKind.BUILTIN_CAT)
        val heightPx = h * 0.62f * actor.scale
        val cx = actor.x * w + Parallax25.layerOffsetPx(drift, actor.layer, w)
        val groundY = h * 0.94f - (actor.layer.coerceIn(-2, 2)) * h * 0.012f
        CharacterPainter.draw(c, bmp, def, pose, cx, groundY, heightPx, actor.flip,
            actor.expression, amp > 0.03f, catViews)
        val bubble = bubbleText[actor.charId]
        if (scene.bubbles && !bubble.isNullOrBlank()) {
            drawBubble(c, w, h, bubble, cx, groundY - heightPx)
        }
    }
    // light/color match with place time of day (v1.5 realism)
    when (place.dayTime) {
        DayTime.SUNSET -> c.drawRect(0f, 0f, w.toFloat(), h.toFloat(),
            paint(0x1FFF8F00.toInt()))
        DayTime.NIGHT -> c.drawRect(0f, 0f, w.toFloat(), h.toFloat(),
            paint(0x261A237E.toInt()))
        DayTime.DAY -> Unit
    }
    drawEffects(c, w, h, scene.effects, t)
    drawWeather(c, w, h, scene.weather, t)
    if (scene.caption.isNotBlank()) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = h * 0.028f; textAlign = Paint.Align.CENTER
            typeface = Fonts.typeface(FontKind.KUFI)
            setShadowLayer(8f, 0f, 3f, 0xCC000000.toInt())
        }
        c.rr(w * 0.08f, h * 0.925f, w * 0.84f, h * 0.05f, 22f, paint(0x99000000.toInt()))
        c.drawText(scene.caption.take(60), w / 2f, h * 0.959f, tp)
    }
    c.restore()
}
