package com.abd.cinematicengine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.speech.tts.Voice
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object StudioStore {
    fun dir(context: Context): File = File(context.filesDir, "charstudio").apply { mkdirs() }
    fun imagesDir(context: Context): File = File(dir(context), "images").apply { mkdirs() }

    fun loadCharacters(context: Context): List<CharacterDef> {
        val f = File(dir(context), "characters.txt")
        val saved = if (f.exists()) f.readLines().mapNotNull { StudioCodec.decodeCharacter(it.trim()) }
            .filter { it.id != "builtin-cat" } else emptyList()
        return listOf(builtinCat()) + saved
    }
    fun saveCharacters(context: Context, list: List<CharacterDef>) {
        File(dir(context), "characters.txt").writeText(
            list.filter { it.id != "builtin-cat" }
                .joinToString("\n") { StudioCodec.encodeCharacter(it) })
    }
    fun loadPlaces(context: Context): List<PlaceDef> {
        val f = File(dir(context), "places.txt")
        val saved = if (f.exists()) f.readLines().mapNotNull { StudioCodec.decodePlace(it.trim()) }
            .filter { !it.id.startsWith("place-") } else emptyList()
        return builtinPlaces() + saved
    }
    fun savePlaces(context: Context, list: List<PlaceDef>) {
        File(dir(context), "places.txt").writeText(
            list.filter { !it.id.startsWith("place-") }
                .joinToString("\n") { StudioCodec.encodePlace(it) })
    }
    fun loadProjects(context: Context): List<StoryProject> {
        val f = File(dir(context), "projects.txt")
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { StudioCodec.decodeProject(it.trim()) }
            .sortedByDescending { it.updatedAt }
    }
    fun saveProjects(context: Context, list: List<StoryProject>) {
        File(dir(context), "projects.txt").writeText(
            list.joinToString("\n") { StudioCodec.encodeProject(it) })
    }
    fun saveImage(context: Context, bmp: Bitmap, prefix: String): String {
        val name = prefix + System.currentTimeMillis().toString(36) + ".png"
        FileOutputStream(File(imagesDir(context), name)).use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        return name
    }
    fun loadImage(context: Context, name: String): Bitmap? {
        if (name.isBlank()) return null
        val f = File(imagesDir(context), name)
        return if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    }
    fun assetBitmap(context: Context, path: String): Bitmap? = try {
        context.assets.open(path).use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) { null }

    fun characterBitmap(context: Context, def: CharacterDef): Bitmap? = when (def.kind) {
        CharKind.BUILTIN_CAT -> assetBitmap(context, "character/cat.png")
        CharKind.DESIGNED -> renderDesigned(def.design)
        CharKind.IMPORTED -> loadImage(context, def.imageFile)
    }
    fun catViews(context: Context): List<Bitmap> = listOf(
        "character/cat.png", "character/cat-3q.png", "character/cat-side.png",
        "character/cat-back3q.png", "character/cat-back.png"
    ).mapNotNull { assetBitmap(context, it) }

    /** One-file backup of characters + places + projects + images. */
    fun exportBackup(context: Context, out: File) {
        ZipOutputStream(FileOutputStream(out)).use { zip ->
            for (name in listOf("characters.txt", "places.txt", "projects.txt")) {
                val f = File(dir(context), name)
                if (f.exists()) {
                    zip.putNextEntry(ZipEntry(name))
                    FileInputStream(f).use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            imagesDir(context).listFiles()?.forEach { img ->
                zip.putNextEntry(ZipEntry("images/" + img.name))
                FileInputStream(img).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
    fun importBackup(context: Context, input: java.io.InputStream): String {
        var count = 0
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                val target = when {
                    name in listOf("characters.txt", "places.txt", "projects.txt") ->
                        File(dir(context), name)
                    name.startsWith("images/") && !name.contains("..") ->
                        File(imagesDir(context), File(name).name)
                    else -> null
                }
                if (target != null && !entry.isDirectory) {
                    FileOutputStream(target).use { zip.copyTo(it) }
                    count++
                }
                entry = zip.nextEntry
            }
        }
        return "استُوردت النسخة الاحتياطية: $count ملفاً. شخصياتك وأماكنك ومشاريعك رجعوا."
    }
}

/* ---------------- story templates ---------------- */

fun templateCharacters(): List<CharacterDef> = listOf(
    CharacterDef("tpl-rabbit", "الأرنب لولو", CharKind.DESIGNED,
        design = DesignSpec(DesignType.RABBIT, 0xFFF5F5F5.toInt(), 0xFFE91E63.toInt(),
            accessory = 3)),
    CharacterDef("tpl-robot", "الروبوت برق", CharKind.DESIGNED,
        design = DesignSpec(DesignType.ROBOT, 0xFFB0BEC5.toInt(), 0xFF1565C0.toInt(),
            accessory = 2)),
    CharacterDef("tpl-teacher", "الأستاذة نور", CharKind.DESIGNED,
        design = DesignSpec(DesignType.HUMAN, 0xFFF2C894.toInt(), 0xFF6A1B9A.toInt(),
            clothes = 2, accessory = 4)),
    CharacterDef("tpl-dog", "الكلب وفا", CharKind.DESIGNED,
        design = DesignSpec(DesignType.DOG, 0xFFBCAAA4.toInt(), 0xFF2E7D32.toInt(),
            earStyle = 1, hat = 1))
)

private fun actor(id: String, x: Float, dialogue: String, vararg actions: Pair<ActionKind, Float>,
                  layer: Int = 0, pitch: Float = 1f, expr: Expression = Expression.NEUTRAL,
                  flip: Boolean = false) = ActorScene(
    charId = id, x = x, layer = layer, dialogue = dialogue, voicePitch = pitch,
    expression = expr, flip = flip,
    actions = actions.map { ActionSeg(it.first, it.second) })

fun storyTemplates(): List<StoryProject> {
    val now = System.currentTimeMillis()
    val kids = StoryProject(
        id = "tpl-kids", name = "قصة أطفال: القط والأرنب", kind = ProjectKind.SERIES,
        openingTitle = "مغامرات القط الحداد", endingTitle = "إلى اللقاء في الحلقة القادمة",
        credits = "قصة ورسوم: استوديو القصص", updatedAt = now,
        episodes = listOf(EpisodeDef("tpl-kids-ep1", "الحلقة 1: صديق جديد", listOf(
            SceneDef(newId("sc"), "في الحديقة", "place-nature", 9f, listOf(
                actor("builtin-cat", 0.34f, "مرحباً! أنا القط الحداد، شو اسمك؟",
                    ActionKind.WAVE to 3f, ActionKind.TALK to 5f, pitch = 0.95f),
                actor("tpl-rabbit", 0.68f, "أنا لولو الأرنب، بحب الجزر واللعب!",
                    ActionKind.IDLE to 4f, ActionKind.DANCE to 5f, pitch = 1.3f,
                    expr = Expression.HAPPY, flip = true)
            ), weather = WeatherKind.NONE, effects = setOf("قلوب")),
            SceneDef(newId("sc"), "في الورشة", "place-workshop", 9f, listOf(
                actor("builtin-cat", 0.40f, "هيدي ورشتي، هون بصنع كل شي حلو.",
                    ActionKind.POINT to 3f, ActionKind.TALK to 5f, pitch = 0.95f),
                actor("tpl-rabbit", 0.70f, "واو! علّمني كيف بتصنع حدوة الحصان!",
                    ActionKind.THINK to 4f, pitch = 1.3f, expr = Expression.SURPRISED, flip = true)
            ), effects = setOf("شرر"))
        ))))
    val ad = StoryProject(
        id = "tpl-ad", name = "إعلان حدادة", kind = ProjectKind.AD,
        openingTitle = "حدادة عبد", endingTitle = "اتصل الآن واطلب شغلك",
        logoText = "حدادة عبد", credits = "شغل نظيف وسعر منيح", updatedAt = now,
        episodes = listOf(EpisodeDef("tpl-ad-ep1", "الإعلان", listOf(
            SceneDef(newId("sc"), "الورشة", "place-workshop", 8f, listOf(
                actor("builtin-cat", 0.5f, "بدك باب حديد قوي وجميل؟ تعال لعنا!",
                    ActionKind.WAVE to 2.5f, ActionKind.TALK to 4.5f, pitch = 0.9f)
            ), camera = CameraKind.MOVE, effects = setOf("شرر", "نجوم")),
            SceneDef(newId("sc"), "الشارع", "place-street", 8f, listOf(
                actor("builtin-cat", 0.36f, "بنصنع أبواب وشبابيك ودرابزين على ذوقك.",
                    ActionKind.WALK to 4f, ActionKind.POINT to 3f, pitch = 0.9f),
                actor("tpl-dog", 0.72f, "أنا جرّبت، الشغل ممتاز!",
                    ActionKind.IDLE to 3f, ActionKind.LAUGH to 3f, pitch = 1.15f, flip = true)
            ), props = listOf(PropKind.DOOR), effects = setOf("نجوم"))
        ))))
    val lesson = StoryProject(
        id = "tpl-lesson", name = "درس: الألوان", kind = ProjectKind.FILM,
        openingTitle = "درس الألوان", endingTitle = "أحسنتم يا أبطال",
        credits = "درس من استوديو القصص", updatedAt = now,
        episodes = listOf(EpisodeDef("tpl-lesson-ep1", "الدرس", listOf(
            SceneDef(newId("sc"), "المكتب", "place-office", 9f, listOf(
                actor("tpl-teacher", 0.38f, "اليوم رح نتعلّم الألوان مع برق الروبوت.",
                    ActionKind.WAVE to 2.5f, ActionKind.TALK to 5.5f, pitch = 1.12f),
                actor("tpl-robot", 0.70f, "أنا جاهز! الأحمر والأزرق والأصفر!",
                    ActionKind.IDLE to 3f, ActionKind.DANCE to 5f, pitch = 0.8f, flip = true)
            ), camera = CameraKind.CLOSE, effects = setOf("نجوم"))
        ))))
    val comedy = StoryProject(
        id = "tpl-comedy", name = "كوميديا قصيرة: المطر", kind = ProjectKind.FILM,
        openingTitle = "يوم ممطر", endingTitle = "النهاية", credits = "", updatedAt = now,
        episodes = listOf(EpisodeDef("tpl-comedy-ep1", "المشهد", listOf(
            SceneDef(newId("sc"), "الحديقة", "place-nature", 9f, listOf(
                actor("tpl-dog", 0.38f, "الجو حلو اليوم، ما رح تمطر أبداً!",
                    ActionKind.WALK to 4f, ActionKind.LAUGH to 3f, pitch = 1.1f),
                actor("tpl-rabbit", 0.70f, "وفا... شوف وراك!",
                    ActionKind.POINT to 3f, ActionKind.TALK to 3f, pitch = 1.3f, flip = true)
            ), weather = WeatherKind.RAIN, effects = setOf("غبار"))
        ))))
    return listOf(kids, ad, lesson, comedy)
}


/* ---------------- rendering ---------------- */

data class SpeakWindow(val charId: String, val start: Double, val end: Double,
                       val text: String, val envelope: FloatArray = FloatArray(0))

fun drawTitleCard(c: Canvas, w: Int, h: Int, title: String, subtitle: String,
                  logo: String, t: Float, place: PlaceDef?, workshop: Bitmap?) {
    if (place != null) drawPlace(c, w, h, place, t, 0f, null, workshop)
    else {
        val p = Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(),
                0xFF1A237E.toInt(), 0xFF4A148C.toInt(), android.graphics.Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(),
        Paint().apply { color = 0x55000000.toInt() })
    val scale = 0.92f + 0.08f * smooth((t / 1.2f).coerceIn(0f, 1f))
    c.save(); c.translate(w / 2f, h * 0.46f); c.scale(scale, scale); c.translate(-w / 2f, -h * 0.46f)
    if (logo.isNotBlank()) {
        val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFB020.toInt(); textSize = h * 0.034f; textAlign = Paint.Align.CENTER
            typeface = Fonts.typeface(FontKind.KUFI)
        }
        c.drawText("★ $logo ★", w / 2f, h * 0.34f, lp)
    }
    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = h * 0.052f; textAlign = Paint.Align.CENTER
        typeface = Fonts.typeface(FontKind.KUFI)
        setShadowLayer(12f, 0f, 4f, 0xCC000000.toInt())
    }
    wrapDraw(c, title, tp, w / 2f, h * 0.46f, w * 0.84f, h * 0.062f)
    if (subtitle.isNotBlank()) {
        val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFE082.toInt(); textSize = h * 0.028f; textAlign = Paint.Align.CENTER
            typeface = Fonts.typeface(FontKind.KUFI)
        }
        wrapDraw(c, subtitle, sp, w / 2f, h * 0.60f, w * 0.8f, h * 0.038f)
    }
    c.restore()
}

private fun wrapDraw(c: Canvas, text: String, tp: Paint, cx: Float, y0: Float,
                     maxW: Float, lineH: Float) {
    val words = text.split(" "); val lines = ArrayList<String>(); var cur = ""
    for (word in words) {
        val test = if (cur.isEmpty()) word else "$cur $word"
        if (tp.measureText(test) > maxW && cur.isNotEmpty()) { lines.add(cur); cur = word }
        else cur = test
    }
    if (cur.isNotEmpty()) lines.add(cur)
    lines.forEachIndexed { i, line -> c.drawText(line, cx, y0 + i * lineH, tp) }
}

/**
 * Render scenes (quick scene or a whole episode/film/ad) into one MP4.
 * Dialogue is synthesized per actor in turn; only the speaker's mouth moves
 * and their bubble shows. Returns the output file.
 */
suspend fun renderStory(
    context: Context, voiceEngine: VoiceEngine, voice: Voice?,
    title: String, scenes: List<SceneDef>,
    characters: List<CharacterDef>, places: List<PlaceDef>,
    openingTitle: String = "", endingTitle: String = "", credits: String = "",
    logoText: String = "", music: Boolean = true, sfx: Boolean = true,
    quality1080: Boolean = false, speed: Float = 0.8f,
    overridePcm: FloatArray? = null, overrideActorId: String? = null,
    onProgress: (String, Float) -> Unit, isCancelled: () -> Boolean
): File {
    val defs = characters.associateBy { it.id }
    val placeById = places.associateBy { it.id }
    val bitmaps = HashMap<String, Bitmap>()
    for (scene in scenes) for (actor in scene.actors) {
        if (actor.charId !in bitmaps) {
            defs[actor.charId]?.let { def ->
                StudioStore.characterBitmap(context, def)?.let { bitmaps[actor.charId] = it }
            }
        }
    }
    val catViews = StudioStore.catViews(context)
    val workshop = StudioStore.assetBitmap(context, "character/workshop.jpg")
    val placePhotos = HashMap<String, Bitmap>()
    for (scene in scenes) {
        val pl = placeById[scene.placeId]
        if (pl != null && pl.kind == PlaceKind.PHOTO && pl.id !in placePhotos) {
            StudioStore.loadImage(context, pl.imageFile)?.let { placePhotos[pl.id] = it }
        }
    }
    val openingDur = if (openingTitle.isNotBlank()) 2.5 else 0.0
    val endingDur = if (endingTitle.isNotBlank() || credits.isNotBlank()) 2.5 else 0.0

    // dialogue synthesis, sequential per scene
    val windows = ArrayList<SpeakWindow>()
    val voicePlaced = ArrayList<Pair<Double, FloatArray>>()
    val sceneStarts = ArrayList<Double>()
    val sceneDurs = ArrayList<Double>()
    var cursor = openingDur
    if (overridePcm != null && scenes.size == 1) {
        val dur = max(scenes[0].durationSec.toDouble(), overridePcm.size / 44100.0 + 0.8)
        sceneStarts.add(cursor); sceneDurs.add(dur)
        voicePlaced.add(cursor + 0.4 to overridePcm)
        val aid = overrideActorId ?: scenes[0].actors.firstOrNull()?.charId ?: ""
        windows.add(SpeakWindow(aid, cursor + 0.4, cursor + 0.4 + overridePcm.size / 44100.0, "",
            LipSync.envelope(overridePcm)))
        cursor += dur
    } else {
        for ((si, scene) in scenes.withIndex()) {
            if (isCancelled()) throw RenderCancelledException()
            var sceneCursor = 0.5
            val speakers = scene.actors.filter { it.dialogue.isNotBlank() }
            for (actor in speakers) {
                onProgress("عم نولّد حوار المشهد ${si + 1}...", 0.05f + 0.15f * si / max(1, scenes.size))
                val audios = voiceEngine.synthesizeSegments(
                    listOf(actor.dialogue), voice, 1.0f, actor.voicePitch) { _, _ -> }
                val rawPcm = audios.firstOrNull()?.pcm ?: FloatArray(0)
                val pcm = normalizeLoudness(rawPcm)
                val dur = pcm.size / 44100.0
                if (dur > 0.1) {
                    voicePlaced.add(cursor + sceneCursor to pcm)
                    windows.add(SpeakWindow(actor.charId, cursor + sceneCursor,
                        cursor + sceneCursor + dur, actor.dialogue,
                        LipSync.envelope(pcm)))
                    sceneCursor += dur + 0.35
                }
            }
            val dur = max(scene.durationSec.toDouble(), sceneCursor + 0.6)
            sceneStarts.add(cursor); sceneDurs.add(dur)
            cursor += dur
        }
    }
    val totalDur = cursor + endingDur
    val sfxEvents = if (sfx) scenes.indices.map {
        AudioSynth.SfxEvent(sceneStarts[it], AudioSynth.Sfx.WHOOSH)
    } else emptyList()
    onProgress("عم نمزج الصوت والموسيقى...", 0.22f)
    val pcm = AudioSynth.mix(totalDur, voicePlaced, sfxEvents,
        withPad = music, mood = MusicMood.STORY, sfxIntensity = 0.7f)
    val outFile = VideoStore.newVideoFile(context, title)
    val w = if (quality1080) 1080 else 720
    val h = if (quality1080) 1920 else 1280
    val firstPlace = scenes.firstOrNull()?.let { placeById[it.placeId] }
    VideoRenderer.renderCustom(totalDur, pcm, outFile, w, h,
        onProgress = { p -> onProgress("عم نرسم ونخرج الفيديو، خلي التطبيق مفتوح...",
            0.25f + 0.75f * p) },
        isCancelled = isCancelled, fps = 30,
        bitrateMbps = if (quality1080) 10 else 7
    ) { canvas, cw, ch, t ->
        when {
            t < openingDur -> drawTitleCard(canvas, cw, ch, openingTitle, title,
                logoText, t.toFloat(), firstPlace, workshop)
            t >= totalDur - endingDur && endingDur > 0 ->
                drawTitleCard(canvas, cw, ch, endingTitle.ifBlank { "النهاية" }, credits,
                    logoText, (t - (totalDur - endingDur)).toFloat(), firstPlace, workshop)
            else -> {
                var idx = scenes.size - 1
                for (i in scenes.indices) {
                    if (t < sceneStarts[i] + sceneDurs[i]) { idx = i; break }
                }
                val scene = scenes[idx]
                val localT = (t - sceneStarts[idx]).toFloat()
                val place = placeById[scene.placeId] ?: builtinPlaces()[0]
                val speaking = HashMap<String, Float>()
                val bubbles = HashMap<String, String>()
                for (win in windows) {
                    if (t in win.start..win.end) {
                        // v1.5 lip-sync from real audio envelope (approx,
                        // not phoneme-perfect); sine only as fallback.
                        val envAmp = LipSync.ampAt(win.envelope, win.start, t)
                        speaking[win.charId] = if (win.envelope.isNotEmpty()) envAmp
                        else (0.5f + 0.38f * sin((t * 17.0).toFloat())).coerceIn(0.1f, 1f)
                        if (win.text.isNotBlank()) bubbles[win.charId] = win.text
                    }
                }
                // transition in
                val transP = if (idx == 0) 1f else (localT / 0.45f).coerceIn(0f, 1f)
                canvas.save()
                when (scene.transition) {
                    TransitionKind2.SLIDE -> canvas.translate((1f - smooth(transP)) * cw * 0.25f, 0f)
                    TransitionKind2.ZOOM -> {
                        val s = 1.12f - 0.12f * smooth(transP)
                        canvas.translate(cw / 2f, ch / 2f); canvas.scale(s, s)
                        canvas.translate(-cw / 2f, -ch / 2f)
                    }
                    else -> Unit
                }
                val effScene = scene.copy(durationSec = sceneDurs[idx].toFloat())
                drawSceneFrame(canvas, cw, ch, effScene, localT, place,
                    placePhotos[place.id], workshop, bitmaps, defs, catViews,
                    speaking, bubbles, speed)
                canvas.restore()
                if (scene.transition == TransitionKind2.FADE && transP < 1f) {
                    canvas.drawRect(0f, 0f, cw.toFloat(), ch.toFloat(),
                        Paint().apply { color = Color.argb(((1f - transP) * 255).toInt(), 0, 0, 0) })
                }
            }
        }
    }
    // captions sidecar (SRT) beside the MP4, timed from real dialogue
    try {
        val srt = File(outFile.parentFile, outFile.nameWithoutExtension + ".srt")
        fun ts(sec: Double): String {
            val ms = (sec * 1000).toLong()
            return String.format("%02d:%02d:%02d,%03d", ms / 3600000,
                (ms / 60000) % 60, (ms / 1000) % 60, ms % 1000)
        }
        val sb = StringBuilder(); var n = 1
        for (win in windows) {
            if (win.text.isBlank()) continue
            val speaker = defs[win.charId]?.name ?: ""
            sb.append(n++).append("\n").append(ts(win.start)).append(" --> ")
                .append(ts(win.end)).append("\n")
            if (speaker.isNotBlank()) sb.append(speaker).append(": ")
            sb.append(win.text).append("\n\n")
        }
        if (n > 1) srt.writeText(sb.toString())
    } catch (e: Exception) { /* captions are a sidecar, never fail render */ }
    VideoStore.publishToMovies(context, outFile)
    return outFile
}

/** RMS loudness normalize per dialogue line (even multi-voice levels). */
fun normalizeLoudness(pcm: FloatArray, targetRms: Float = 0.16f): FloatArray {
    if (pcm.isEmpty()) return pcm
    var sum = 0.0
    for (v in pcm) sum += v * v
    val rms = kotlin.math.sqrt(sum / pcm.size).toFloat()
    if (rms < 0.001f) return pcm
    val gain = (targetRms / rms).coerceIn(0.4f, 2.5f)
    if (kotlin.math.abs(gain - 1f) < 0.03f) return pcm
    return FloatArray(pcm.size) { (pcm[it] * gain).coerceIn(-0.95f, 0.95f) }
}
