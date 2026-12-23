package com.abd.cinematicengine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * v1.5 «قصة بضغطة واحدة»: structured story contract shared by the
 * free-online BYOK engine, the optional local Qwen model (grammar
 * constrained) and the offline smart-template generator (labelled
 * not-LLM). Pure Kotlin (own mini JSON parser) so JVM tests cover
 * parse / repair / validation without Android stubs.
 */

data class StoryLine(
    val speaker: String, val text: String,
    val action: String = "TALK", val expression: String = "NEUTRAL",
    val voicePitch: Float = 1f
)
data class StorySceneDraft(
    val title: String, val place: String, val durationSec: Float,
    val camera: String = "WIDE", val weather: String = "NONE",
    val effects: List<String> = listOf("نجوم"), val caption: String = "",
    val lines: List<StoryLine> = emptyList()
)
data class StoryDraft(
    val title: String, val opening: String, val ending: String,
    val credits: String, val characters: List<String>,
    val scenes: List<StorySceneDraft>, val engineLabel: String
) {
    fun totalSec(): Float = scenes.sumOf { it.durationSec.toDouble() }.toFloat() + 5f
}

/* ---------------- mini JSON (pure) ---------------- */

sealed class JVal
data class JObj(val map: Map<String, JVal>) : JVal() {
    fun s(k: String, def: String = ""): String = (map[k] as? JStr)?.v ?: def
    fun f(k: String, def: Float): Float = (map[k] as? JNum)?.v?.toFloat() ?: def
    fun arr(k: String): List<JVal> = (map[k] as? JArr)?.items ?: emptyList()
}
data class JArr(val items: List<JVal>) : JVal()
data class JStr(val v: String) : JVal()
data class JNum(val v: Double) : JVal()
data class JBool(val v: Boolean) : JVal()
object JNull : JVal()

object MiniJson {
    fun parse(text: String): JVal? {
        val p = Parser(text)
        return try {
            p.ws(); val v = p.value(); p.ws()
            if (p.i < text.length) null else v
        } catch (e: Exception) { null }
    }

    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] in " \t\n\r") i++ }
        fun value(): JVal {
            ws(); if (i >= s.length) throw IllegalArgumentException("eof")
            return when (s[i]) {
                '{' -> obj(); '[' -> arr(); '"' -> JStr(str())
                't' -> { expect("true"); JBool(true) }
                'f' -> { expect("false"); JBool(false) }
                'n' -> { expect("null"); JNull }
                else -> num()
            }
        }
        fun expect(w: String) {
            if (!s.startsWith(w, i)) throw IllegalArgumentException("bad literal")
            i += w.length
        }
        fun obj(): JObj {
            i++; val m = LinkedHashMap<String, JVal>(); ws()
            if (i < s.length && s[i] == '}') { i++; return JObj(m) }
            while (true) {
                ws(); val k = str(); ws()
                if (i >= s.length || s[i] != ':') throw IllegalArgumentException("colon")
                i++; m[k] = value(); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') { i++; break }
                throw IllegalArgumentException("obj sep")
            }
            return JObj(m)
        }
        fun arr(): JArr {
            i++; val items = ArrayList<JVal>(); ws()
            if (i < s.length && s[i] == ']') { i++; return JArr(items) }
            while (true) {
                items.add(value()); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') { i++; break }
                throw IllegalArgumentException("arr sep")
            }
            return JArr(items)
        }
        fun str(): String {
            if (s[i] != '"') throw IllegalArgumentException("quote")
            i++; val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) break
                        when (val e = s[i++]) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\')
                            '/' -> sb.append('/'); 'n' -> sb.append('\n')
                            't' -> sb.append('\t'); 'r' -> sb.append('\r')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                            'u' -> {
                                if (i + 4 <= s.length) {
                                    sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4
                                }
                            }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("unterminated")
        }
        fun num(): JNum {
            val start = i
            while (i < s.length && s[i] in "-+0123456789.eE") i++
            if (start == i) throw IllegalArgumentException("num")
            return JNum(s.substring(start, i).toDouble())
        }
    }

    fun esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\r", "")

    fun draftToJson(d: StoryDraft): String {
        val sb = StringBuilder()
        sb.append("{\"title\":\"").append(esc(d.title))
            .append("\",\"opening\":\"").append(esc(d.opening))
            .append("\",\"ending\":\"").append(esc(d.ending))
            .append("\",\"credits\":\"").append(esc(d.credits))
            .append("\",\"characters\":[")
            .append(d.characters.joinToString(",") { "\"${esc(it)}\"" })
            .append("],\"scenes\":[")
        sb.append(d.scenes.joinToString(",") { sc ->
            "{\"title\":\"${esc(sc.title)}\",\"place\":\"${esc(sc.place)}\"," +
                "\"durationSec\":${sc.durationSec},\"camera\":\"${sc.camera}\"," +
                "\"weather\":\"${sc.weather}\",\"caption\":\"${esc(sc.caption)}\"," +
                "\"effects\":[${sc.effects.joinToString(",") { "\"${esc(it)}\"" }}]," +
                "\"lines\":[${sc.lines.joinToString(",") { ln ->
                    "{\"speaker\":\"${esc(ln.speaker)}\",\"text\":\"${esc(ln.text)}\"," +
                        "\"action\":\"${ln.action}\",\"expression\":\"${ln.expression}\"," +
                        "\"voicePitch\":${ln.voicePitch}}"
                }}]}"
        })
        sb.append("]}")
        return sb.toString()
    }
}

/* ---------------- repair + validation ---------------- */

object StoryJson {
    /** Extract the outermost JSON object from model chatter / code fences. */
    fun extract(text: String): String? {
        var t = text.trim()
        t = t.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = t.indexOf('{'); if (start < 0) return null
        var depth = 0; var inStr = false; var esc = false
        for (idx in start until t.length) {
            val c = t[idx]
            if (esc) { esc = false; continue }
            if (c == '\\' && inStr) { esc = true; continue }
            if (c == '"') inStr = !inStr
            else if (!inStr && c == '{') depth++
            else if (!inStr && c == '}') { depth--; if (depth == 0) return t.substring(start, idx + 1) }
        }
        // truncated output: close open string/brackets as a repair attempt
        var repaired = t.substring(start)
        if (inStr) repaired += "\""
        var d = 0; var a = 0; inStr = false; esc = false
        for (c in repaired) {
            if (esc) { esc = false; continue }
            if (c == '\\' && inStr) { esc = true; continue }
            if (c == '"') inStr = !inStr
            else if (!inStr) when (c) {
                '{' -> d++; '}' -> d--; '[' -> a++; ']' -> a--
            }
        }
        repaired = repaired.trimEnd(',', ':')
        repeat(max(0, a)) { repaired += "]" }
        repeat(max(0, d)) { repaired += "}" }
        return repaired
    }

    private val ACTIONS = ActionKind.values().map { it.name }.toSet()
    private val EXPRESSIONS = Expression.values().map { it.name }.toSet()
    private val CAMERAS = CameraKind.values().map { it.name }.toSet()
    private val WEATHERS = WeatherKind.values().map { it.name }.toSet()

    /** Parse + validate + clamp. Returns null only if unusable. */
    fun parseDraft(raw: String, engineLabel: String): StoryDraft? {
        val json = extract(raw) ?: return null
        val root = MiniJson.parse(json) as? JObj ?: return null
        val scenesRaw = root.arr("scenes").filterIsInstance<JObj>()
        if (scenesRaw.isEmpty()) return null
        val chars = LinkedHashSet<String>()
        root.arr("characters").filterIsInstance<JStr>()
            .forEach { if (it.v.isNotBlank()) chars.add(it.v.trim().take(24)) }
        val scenes = scenesRaw.take(12).map { sc ->
            val lines = sc.arr("lines").filterIsInstance<JObj>().take(6).mapNotNull { ln ->
                val text = ln.s("text").trim()
                if (text.isBlank()) null else {
                    val speaker = ln.s("speaker", "الراوي").trim().ifBlank { "الراوي" }.take(24)
                    chars.add(speaker)
                    StoryLine(
                        speaker = speaker, text = text.take(220),
                        action = ln.s("action", "TALK").uppercase()
                            .takeIf { it in ACTIONS } ?: "TALK",
                        expression = ln.s("expression", "NEUTRAL").uppercase()
                            .takeIf { it in EXPRESSIONS } ?: "NEUTRAL",
                        voicePitch = ln.f("voicePitch", 1f).coerceIn(0.6f, 1.6f))
                }
            }
            StorySceneDraft(
                title = sc.s("title", "مشهد").ifBlank { "مشهد" }.take(60),
                place = sc.s("place", "حديقة").ifBlank { "حديقة" }.take(40),
                durationSec = sc.f("durationSec", 8f).coerceIn(4f, 20f),
                camera = sc.s("camera", "WIDE").uppercase()
                    .takeIf { it in CAMERAS } ?: "WIDE",
                weather = sc.s("weather", "NONE").uppercase()
                    .takeIf { it in WEATHERS } ?: "NONE",
                effects = sc.arr("effects").filterIsInstance<JStr>()
                    .map { it.v }.filter { it in EFFECT_NAMES }.take(3)
                    .ifEmpty { listOf("نجوم") },
                caption = sc.s("caption").take(80),
                lines = lines)
        }.filter { it.lines.isNotEmpty() }
        if (scenes.isEmpty() || chars.isEmpty()) return null
        return StoryDraft(
            title = root.s("title", "قصتي").ifBlank { "قصتي" }.take(70),
            opening = root.s("opening").ifBlank { root.s("title", "قصتي") }.take(70),
            ending = root.s("ending", "النهاية").ifBlank { "النهاية" }.take(70),
            credits = root.s("credits", "قصة: محرك الوثائقي العربي").take(90),
            characters = chars.take(4), scenes = scenes, engineLabel = engineLabel)
    }

    val EFFECT_NAMES = listOf("شرر", "قلوب", "غبار", "نجوم")

    fun prompt(idea: String, genre: String, audience: String,
               dialect: String, seconds: Int): String {
        val sceneCount = when {
            seconds <= 30 -> 3; seconds <= 60 -> 4; seconds <= 120 -> 6; else -> 8
        }
        return """
أنت كاتب قصص فيديو قصيرة محترف. اكتب قصة منظمة من الفكرة التالية.
الفكرة: $idea
النوع: $genre | الجمهور: $audience | اللهجة: $dialect | المدة المستهدفة: نحو $seconds ثانية
القواعد الصارمة:
- أعد JSON فقط بلا أي شرح وبلا أسوار كود.
- $sceneCount مشاهد، كل مشهد سطرا حوار أو ثلاثة، كل سطر جملة أو جملتان قصيرتان تنطق بسهولة.
- شخصيتان إلى أربع شخصيات بأسماء عربية قصيرة، لكل شخصية صوت مميز voicePitch بين 0.7 و1.4.
- action من: WAVE,TALK,WALK,JOG,DANCE,BOW,LAUGH,THINK,POINT,CARRY,SIT,IDLE,WINK
- expression من: NEUTRAL,HAPPY,SAD,SURPRISED,ANGRY
- camera من: WIDE,CLOSE,FACE,MOVE,PAN و weather من: NONE,RAIN,SNOW,WIND,LIGHTNING
- place اسم مكان عربي قصير مثل: ورشة حدادة، حديقة، متجر، منزل، مقهى، مكتب، شارع، بحر
- effects من: شرر، قلوب، غبار، نجوم
- بداية مشوقة ووسط فيه مشكلة أو مفاجأة ونهاية مرضية، بلا حقائق مخترعة إن كان النوع وثائقياً.
الصيغة بالضبط:
{"title":"","opening":"","ending":"","credits":"","characters":["",""],"scenes":[{"title":"","place":"","durationSec":8,"camera":"WIDE","weather":"NONE","caption":"","effects":["نجوم"],"lines":[{"speaker":"","text":"","action":"TALK","expression":"NEUTRAL","voicePitch":1.0}]}]}
""".trimIndent()
    }
}

/* ---------------- offline smart templates (not an LLM) ---------------- */

object TemplateStory {
    fun generate(idea: String, genre: String, audience: String,
                 dialect: String, seconds: Int): StoryDraft {
        val clean = idea.trim().ifBlank { "مغامرة صغيرة في الحي" }
        val shami = dialect.contains("شام") || dialect.contains("أطفال")
        fun t(sh: String, fs: String) = if (shami) sh else fs
        val hero = when {
            genre.contains("إعلان") || clean.contains("حدادة") -> "القط الحداد"
            genre.contains("أطفال") -> "لولو الأرنب"
            genre.contains("وثائقي") -> "الراوي"
            else -> "سامي"
        }
        val friend = if (hero == "لولو الأرنب") "القط الحداد" else "لولو الأرنب"
        val place = placeFor(clean, genre)
        val sceneDur = max(6f, min(12f, seconds / 4f))
        val scenes = listOf(
            StorySceneDraft(t("البداية", "البداية"), place, sceneDur, "MOVE",
                caption = clean.take(50), lines = listOf(
                    StoryLine(hero, t("مرحباً! اليوم عندي فكرة حلوة: $clean",
                        "مرحباً! اليوم لدي فكرة جميلة: $clean"), "WAVE", "HAPPY", 0.95f),
                    StoryLine(friend, t("عن جد؟ احكيلي، أنا متحمس أسمع!",
                        "حقاً؟ حدثني، أنا متحمس للسماع!"), "POINT", "SURPRISED", 1.3f))),
            StorySceneDraft(t("المشكلة", "المشكلة"), place, sceneDur, "CLOSE",
                lines = listOf(
                    StoryLine(friend, t("بس في مشكلة صغيرة واقفة بطريقنا...",
                        "لكن هناك مشكلة صغيرة تقف في طريقنا..."), "THINK", "SAD", 1.3f),
                    StoryLine(hero, t("ما في مشكلة بلا حل، خلينا نفكر خطوة خطوة.",
                        "لا توجد مشكلة بلا حل، لنفكر خطوة خطوة."), "THINK", "NEUTRAL", 0.95f))),
            StorySceneDraft(t("الحل", "الحل"), place, sceneDur, "PAN",
                effects = listOf("شرر", "نجوم"), lines = listOf(
                    StoryLine(hero, t("وجدتها! إذا تعاونّا، الشغل بيصير أسهل وأحلى.",
                        "وجدتها! إذا تعاونّا صار العمل أسهل وأجمل."), "POINT", "HAPPY", 0.95f),
                    StoryLine(friend, t("يلا نشتغل سوا، أنا جاهز!",
                        "هيا نعمل معاً، أنا جاهز!"), "CARRY", "HAPPY", 1.3f))),
            StorySceneDraft(t("النهاية السعيدة", "النهاية السعيدة"), place, sceneDur,
                "WIDE", effects = listOf("قلوب", "نجوم"), lines = listOf(
                    StoryLine(friend, t("نجحنا! شفت كيف التعاون بيصنع الفرق؟",
                        "نجحنا! أرأيت كيف يصنع التعاون الفرق؟"), "DANCE", "HAPPY", 1.3f),
                    StoryLine(hero, t("وهيك خلصت حكايتنا اليوم، نشوفكم بحكاية جديدة!",
                        "وهكذا انتهت حكايتنا اليوم، نراكم في حكاية جديدة!"),
                        "BOW", "HAPPY", 0.95f))))
        return StoryDraft(
            title = clean.take(50), opening = clean.take(50),
            ending = t("إلى اللقاء في حكاية جديدة", "إلى اللقاء في حكاية جديدة"),
            credits = "قصة: قوالب ذكية داخل التطبيق (مو نموذج لغوي)",
            characters = listOf(hero, friend), scenes = scenes,
            engineLabel = "قوالب ذكية أوفلاين (مو ذكاء اصطناعي لغوي)")
    }

    fun placeFor(text: String, genre: String = ""): String = when {
        text.contains("حدادة") || text.contains("ورشة") || genre.contains("إعلان") -> "ورشة حدادة"
        text.contains("بحر") || text.contains("شاطئ") || text.contains("مرسى") -> "بحر"
        text.contains("متجر") || text.contains("سوق") || text.contains("محل") -> "متجر"
        text.contains("بيت") || text.contains("منزل") || text.contains("غرفة") -> "منزل"
        text.contains("قهوة") || text.contains("مقهى") -> "مقهى"
        text.contains("مدرسة") || text.contains("درس") || text.contains("مكتب") -> "مكتب"
        text.contains("شارع") || text.contains("مدينة") || text.contains("سيارة") -> "شارع"
        else -> "حديقة"
    }

    fun placeIdFor(placeName: String, places: List<PlaceDef>): String {
        val kind = when {
            placeName.contains("ورشة") || placeName.contains("حدادة") -> PlaceKind.WORKSHOP
            placeName.contains("بحر") || placeName.contains("شاطئ") -> PlaceKind.SEA
            placeName.contains("متجر") || placeName.contains("سوق") -> PlaceKind.SHOP
            placeName.contains("منزل") || placeName.contains("بيت") -> PlaceKind.HOME
            placeName.contains("مقهى") -> PlaceKind.CAFE
            placeName.contains("مكتب") || placeName.contains("مدرسة") -> PlaceKind.OFFICE
            placeName.contains("شارع") || placeName.contains("مدينة") -> PlaceKind.STREET
            else -> PlaceKind.NATURE
        }
        return places.firstOrNull { it.kind == kind }?.id
            ?: places.firstOrNull()?.id ?: "place-nature"
    }
}

/** Convert an approved draft into a renderable, editable project. */
fun draftToProject(
    draft: StoryDraft, assignments: Map<String, String>,
    places: List<PlaceDef>, characters: List<CharacterDef>
): StoryProject {
    val fallback = characters.firstOrNull()?.id ?: "builtin-cat"
    val scenes = draft.scenes.mapIndexed { si, sc ->
        // one actor per speaker in this scene, dialogue joined in order;
        // renderStory speaks actors sequentially, bubbles show per actor.
        val speakers = sc.lines.map { it.speaker }.distinct().take(4)
        val actors = speakers.mapIndexed { ai, speaker ->
            val lines = sc.lines.filter { it.speaker == speaker }
            val x = when (speakers.size) {
                1 -> 0.5f; 2 -> if (ai == 0) 0.34f else 0.68f
                3 -> 0.24f + ai * 0.26f; else -> 0.18f + ai * 0.21f
            }
            ActorScene(
                charId = assignments[speaker] ?: fallback, x = x,
                flip = ai % 2 == 1, layer = ai,
                actions = lines.map {
                    ActionSeg(
                        ActionKind.values().firstOrNull { a -> a.name == it.action }
                            ?: ActionKind.TALK, max(2.5f, sc.durationSec / lines.size))
                },
                dialogue = lines.joinToString(" ") { it.text },
                expression = Expression.values()
                    .firstOrNull { e -> e.name == lines.first().expression }
                    ?: Expression.NEUTRAL,
                voicePitch = lines.first().voicePitch)
        }
        SceneDef(
            id = newId("sc"), title = sc.title,
            placeId = TemplateStory.placeIdFor(sc.place, places),
            durationSec = sc.durationSec, actors = actors,
            camera = CameraKind.values().firstOrNull { it.name == sc.camera }
                ?: CameraKind.WIDE,
            transition = if (si == 0) TransitionKind2.FADE else TransitionKind2.SLIDE,
            weather = WeatherKind.values().firstOrNull { it.name == sc.weather }
                ?: WeatherKind.NONE,
            effects = sc.effects.toSet().ifEmpty { setOf("نجوم") },
            bubbles = true, caption = sc.caption)
    }
    return StoryProject(
        id = newId("pr"), name = draft.title, kind = ProjectKind.FILM,
        episodes = listOf(EpisodeDef(newId("ep"), draft.title, scenes)),
        openingTitle = draft.opening, endingTitle = draft.ending,
        credits = draft.credits, music = true, sfx = true,
        updatedAt = System.currentTimeMillis())
}

/* ---------------- pose mapping + lip envelope + parallax (pure) ---------------- */

/** ML Kit landmark type -> our joint. Types are PoseLandmark constants. */
object PoseMapping {
    // PoseLandmark: NOSE0 LEFT_SHOULDER11 RIGHT_SHOULDER12 LEFT_ELBOW13
    // RIGHT_ELBOW14 LEFT_WRIST15 RIGHT_WRIST16 LEFT_HIP23 RIGHT_HIP24
    // LEFT_KNEE25 RIGHT_KNEE26 LEFT_ANKLE27 RIGHT_ANKLE28
    val TYPE_TO_JOINT: Map<Int, Joint> = mapOf(
        11 to Joint.SHOULDER_L, 13 to Joint.ELBOW_L, 15 to Joint.WRIST_L,
        12 to Joint.SHOULDER_R, 14 to Joint.ELBOW_R, 16 to Joint.WRIST_R,
        23 to Joint.HIP_L, 25 to Joint.KNEE_L, 27 to Joint.ANKLE_L,
        24 to Joint.HIP_R, 26 to Joint.KNEE_R, 28 to Joint.ANKLE_R)

    data class Result(
        val joints: Map<Joint, Pt>, val confidence: Map<Joint, Float>,
        val halfBody: Boolean, val meanConfidence: Float
    )

    /**
     * @param points landmark type -> (normalized x, normalized y, inFrameLikelihood)
     * Low-confidence joints keep the previous/manual value (never jump).
     */
    fun map(points: Map<Int, Triple<Float, Float, Float>>,
            previous: Map<Joint, Pt>, minConfidence: Float = 0.45f): Result {
        val joints = HashMap(previous)
        val conf = HashMap<Joint, Float>()
        for ((type, joint) in TYPE_TO_JOINT) {
            val p = points[type] ?: continue
            conf[joint] = p.third
            if (p.third >= minConfidence) {
                joints[joint] = Pt(p.first.coerceIn(0.02f, 0.98f),
                    p.second.coerceIn(0.02f, 0.99f))
            }
        }
        val sl = points[11]; val sr = points[12]
        if (sl != null && sr != null && sl.third >= minConfidence && sr.third >= minConfidence) {
            joints[Joint.NECK] = Pt((sl.first + sr.first) / 2f,
                ((sl.second + sr.second) / 2f - 0.045f).coerceIn(0.02f, 0.98f))
            conf[Joint.NECK] = min(sl.third, sr.third)
        }
        val ankleConf = max(points[27]?.third ?: 0f, points[28]?.third ?: 0f)
        val hipY = max(points[23]?.second ?: 0f, points[24]?.second ?: 0f)
        val half = ankleConf < 0.4f || hipY > 0.82f
        val mean = if (conf.isEmpty()) 0f else conf.values.average().toFloat()
        return Result(joints, conf, half, mean)
    }
}

object LipSync {
    /** RMS envelope per 40ms bucket, normalized 0..1 (approx lip-sync). */
    fun envelope(pcm: FloatArray, sampleRate: Int = 44100): FloatArray {
        if (pcm.isEmpty()) return FloatArray(0)
        val bucket = max(1, sampleRate * 40 / 1000)
        val n = (pcm.size + bucket - 1) / bucket
        val out = FloatArray(n)
        var peak = 0.0001f
        for (b in 0 until n) {
            var sum = 0.0; var count = 0
            val start = b * bucket
            val end = min(pcm.size, start + bucket)
            for (i in start until end) { sum += pcm[i] * pcm[i]; count++ }
            out[b] = sqrt(sum / max(1, count)).toFloat()
            peak = max(peak, out[b])
        }
        val raw = out.copyOf()
        for (b in 0 until n) {
            // smooth with neighbours, gate silence, perceptual curve
            val prev = if (b > 0) raw[b - 1] else raw[b]
            val next = if (b < n - 1) raw[b + 1] else raw[b]
            val v = (prev + raw[b] * 2 + next) / 4f / peak
            out[b] = if (v < 0.06f) 0f else min(1f, 0.15f + v * 1.15f)
        }
        return out
    }

    fun ampAt(env: FloatArray, startSec: Double, tSec: Double): Float {
        if (env.isEmpty()) return 0f
        val idx = ((tSec - startSec) / 0.04).toInt()
        return if (idx in env.indices) env[idx] else 0f
    }
}

object Parallax25 {
    /** Camera drift -1..1 over a scene (slow push + sway). */
    fun cameraDrift(t: Float, durationSec: Float): Float {
        val p = (t / max(0.1f, durationSec)).coerceIn(0f, 1f)
        return (smooth(p) * 2f - 1f)
    }
    /** Foreground layers move more than background (depth illusion). */
    fun layerOffsetPx(drift: Float, layer: Int, widthPx: Int): Float {
        val depth = when {
            layer <= -1 -> 0.25f; layer == 0 -> 0.55f; layer == 1 -> 0.8f; else -> 1f
        }
        return -drift * widthPx * 0.018f * depth
    }
    fun backgroundOffsetPx(drift: Float, widthPx: Int): Float =
        -drift * widthPx * 0.006f
    /** Contact shadow alpha shrinks as the character rises (rootDy<0). */
    fun shadowAlpha(rootDy: Float): Int =
        (88f * (1f - min(0.55f, max(0f, -rootDy) * 22f))).toInt().coerceIn(28, 96)
}
