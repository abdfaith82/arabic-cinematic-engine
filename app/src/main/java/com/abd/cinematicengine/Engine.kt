package com.abd.cinematicengine

import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin core of the Arabic cinematic documentary engine.
 * No Android dependencies here so the command parser, script splitter,
 * timeline builder and scene planner are unit-testable on the JVM.
 * Ported in spirit from motion_code's cinematic mode (one board, one
 * continuous camera, word-timed visual hits), rebuilt for the phone.
 */

enum class TemplateKind(val label: String, val kicker: String) {
    HISTORY("وثائقي تاريخي", "من التاريخ"),
    TECH("شرح تقني", "شرح مبسّط"),
    PRODUCT("منتج وخدمة", "تعرّف على الخدمة"),
    STORY("قصة قصيرة", "قصة قصيرة"),
    BIO("سيرة شخصية", "سيرة وحكاية"),
    NEWS("خبر عاجل وتغطية", "خبر عاجل"),
    BEFORE_AFTER("مقارنة قبل وبعد", "قبل وبعد"),
    QA("أسئلة وأجوبة", "سؤال وجواب"),
    BLACKSMITH("إعلان حدادة وخدمة", "شغل متقن"),
    KIDS("قصة أطفال", "حكاية للأطفال"),
    LESSON("درس تعليمي", "درس اليوم"),
    RECORD("إنجاز ورقم قياسي", "إنجاز يستحق")
}
enum class FontKind(val label: String, val asset: String?) {
    SYSTEM("خط الهاتف", null),
    KUFI("كوفي", "fonts/NotoKufiArabic-Bold.ttf"),
    SANS("سانس عربي", "fonts/NotoSansArabic-Bold.ttf"),
    NASKH("نسخ", "fonts/NotoNaskhArabic-Bold.ttf")
}

enum class AspectKind(val label: String, val ratioLabel: String) {
    VERTICAL("عمودي", "9:16"), SQUARE("مربع", "1:1"), WIDE("أفقي", "16:9")
}
enum class ExportPreset(val label: String, val aspect: AspectKind, val quality1080: Boolean, val fps: Int, val bitrateMbps: Int) {
    REELS("ريلز إنستغرام", AspectKind.VERTICAL, true, 30, 10),
    TIKTOK("تيك توك", AspectKind.VERTICAL, false, 30, 7),
    YOUTUBE("يوتيوب", AspectKind.WIDE, true, 30, 12),
    SHORTS("يوتيوب شورتس", AspectKind.VERTICAL, true, 30, 10),
    FIVERR("فايفر/زبون", AspectKind.WIDE, true, 30, 14),
    SQUARE_POST("منشور مربع", AspectKind.SQUARE, true, 30, 9),
    LIGHT("خفيف للبيانات", AspectKind.VERTICAL, false, 24, 4)
}
enum class ColorGrade(val label: String) {
    CINEMATIC("سينمائي"), WARM("دافئ"), COOL("بارد"), GOLDEN("ذهبي"),
    MONO("أبيض وأسود"), VIVID("حيوي"), NONE("بلا تدرج")
}
enum class ParticleKind(val label: String) {
    DUST("غبار ذهبي"), SPARKS("شرر"), STARS("نجوم"), SNOW("ثلج"), NONE("بلا جسيمات")
}
enum class TransitionKind(val label: String) {
    GLIDE("انساب"), FADE("تلاشي"), SLIDE("انزلاق"), ZOOM("تكبير"), FLASH("وميض")
}
enum class CameraStyle(val label: String) {
    GLIDE("انساب ناعم"), PUSH("دفع للداخل"), PULL("سحب للخارج"), LIVING("ثبات حي"), ORBIT("دوران خفيف")
}
enum class MusicMood(val label: String) {
    DOCUMENTARY("وثائقي"), EPIC("حماسي"), CALM("هادئ"), TECH("تقني"), STORY("قصصي"), NONE("بلا موسيقى")
}
enum class VoiceCharacter(val label: String, val rate: Float, val pitch: Float) {
    NATURAL("طبيعي", 1.0f, 1.0f), DEEP_DOC("وثائقي عميق", 0.92f, 0.82f),
    NEWS("أخباري", 1.05f, 0.96f), EPIC("حماسي", 1.08f, 0.9f),
    CALM("هادئ", 0.88f, 1.02f), STORY("قصصي", 0.94f, 1.08f),
    REELS_FAST("سريع للريلز", 1.18f, 1.04f), CHILD("لطيف", 1.0f, 1.28f)
}
enum class CaptionSize(val label: String, val scale: Float) {
    SMALL("صغيرة", 0.82f), MEDIUM("متوسطة", 1.0f), LARGE("كبيرة", 1.22f), HUGE("ضخمة", 1.45f)
}
enum class CaptionPosition(val label: String) {
    BOTTOM("أسفل"), CENTER("وسط سفلي"), TOP("أعلى")
}
enum class BackgroundPattern(val label: String) {
    DOTS("نقاط"), GRID("شبكة"), DIAGONAL("خطوط مائلة"), NONE("نظيفة")
}

data class CommandConfig(
    val template: TemplateKind = TemplateKind.HISTORY,
    val title: String? = null,
    val durationSec: Int? = null,
    val accentArgb: Int = 0xFFFFB020.toInt(),
    val accentName: String = "ذهبي",
    val stampText: String? = null,
    val bigNumber: String? = null,
    val captions: Boolean = true,
    val voiceEnabled: Boolean = true,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val quality1080: Boolean = false,
    val aspect: AspectKind = AspectKind.VERTICAL,
    val preset: ExportPreset? = null,
    val grade: ColorGrade = ColorGrade.CINEMATIC,
    val particles: ParticleKind = ParticleKind.DUST,
    val transition: TransitionKind = TransitionKind.GLIDE,
    val cameraStyle: CameraStyle = CameraStyle.GLIDE,
    val musicMood: MusicMood = MusicMood.DOCUMENTARY,
    val voiceCharacter: VoiceCharacter = VoiceCharacter.NATURAL,
    val sfxIntensity: Float = 1.0f,
    val grain: Float = 0.35f,
    val vignette: Float = 0.65f,
    val lightLeak: Boolean = true,
    val captionSize: CaptionSize = CaptionSize.MEDIUM,
    val captionPosition: CaptionPosition = CaptionPosition.BOTTOM,
    val captionBackground: Boolean = true,
    val pattern: BackgroundPattern = BackgroundPattern.DOTS,
    val font: FontKind = FontKind.KUFI,
    val cleanupVoice: Boolean = true,
    val batchAllAspects: Boolean = false,
    val fps: Int = 30,
    val bitrateMbps: Int = 8,
    // v1.7 merged video skills (all our own code)
    val visualStyle: VisualStyleKind = VisualStyleKind.BOARD,
    val fxRain: Boolean = false,
    val fxShake: Float = 0f,
    val fxFlashBeat: Boolean = false,
    val beatSync: Boolean = false,
    val manualBpm: Float = 120f,
    val manualPhase: Float = 0.25f,
    val beatBpm: Float = 0f,
    val beatPhase: Float = 0f
) {
    fun outputSize(): Pair<Int, Int> = when (aspect) {
        AspectKind.VERTICAL -> if (quality1080) 1080 to 1920 else 720 to 1280
        AspectKind.SQUARE -> if (quality1080) 1080 to 1080 else 720 to 720
        AspectKind.WIDE -> if (quality1080) 1920 to 1080 else 1280 to 720
    }
}

object CommandParser {

    private val colors = listOf(
        "ذهبي" to 0xFFFFB020.toInt(),
        "أحمر" to 0xFFFF5A4E.toInt(),
        "احمر" to 0xFFFF5A4E.toInt(),
        "أزرق" to 0xFF40C8FF.toInt(),
        "ازرق" to 0xFF40C8FF.toInt(),
        "سماوي" to 0xFF40C8FF.toInt(),
        "أخضر" to 0xFF40D28C.toInt(),
        "اخضر" to 0xFF40D28C.toInt(),
        "بنفسجي" to 0xFFB388FF.toInt(),
        "برتقالي" to 0xFFFF8A3D.toInt(),
        "وردي" to 0xFFFF7EB6.toInt()
    )

    /** Arabic-Indic digits to western so regexes and numbers work. */
    fun normalizeDigits(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    in '۰'..'۹' -> '0' + (c - '۰')
                    else -> c
                }
            )
        }
        return sb.toString()
    }

    private fun lineValue(command: String, vararg keys: String): String? {
        for (rawLine in command.lines()) {
            val line = rawLine.trim()
            for (key in keys) {
                if (line.startsWith(key)) {
                    val rest = line.removePrefix(key).trim()
                        .removePrefix(":").removePrefix("：").trim()
                        .trim('«', '»', '"', '“', '”')
                    if (rest.isNotEmpty()) return rest
                }
            }
        }
        return null
    }

    private fun quotedAfter(command: String, vararg keys: String): String? {
        for (key in keys) {
            val idx = command.indexOf(key)
            if (idx >= 0) {
                val tail = command.substring(idx + key.length)
                val m = Regex("[«\"“](.+?)[»\"”]").find(tail)
                if (m != null) return m.groupValues[1].trim()
            }
        }
        return null
    }

    fun parse(command: String): CommandConfig {
        val cmd = command.trim()
        val norm = normalizeDigits(cmd)
        var cfg = CommandConfig()

        // Template
        cfg = cfg.copy(
            template = when {
                listOf("حدادة", "حداد", "أبواب حديد", "ابواب حديد").any { cmd.contains(it) } ->
                    TemplateKind.BLACKSMITH
                listOf("خبر عاجل", "تغطية", "عاجل").any { cmd.contains(it) } -> TemplateKind.NEWS
                listOf("قبل وبعد", "مقارنة", "قارن").any { cmd.contains(it) } -> TemplateKind.BEFORE_AFTER
                listOf("أسئلة وأجوبة", "اسئلة واجوبة", "سؤال وجواب").any { cmd.contains(it) } -> TemplateKind.QA
                listOf("سيرة", "قصة حياة", "شخصية").any { cmd.contains(it) } -> TemplateKind.BIO
                listOf("رقم قياسي", "إنجاز", "انجاز", "حطّم الرقم").any { cmd.contains(it) } -> TemplateKind.RECORD
                listOf("أطفال", "اطفال").any { cmd.contains(it) } -> TemplateKind.KIDS
                listOf("درس", "تعليمي", "علّمني", "علمني").any { cmd.contains(it) } -> TemplateKind.LESSON
                listOf("منتج", "خدمة", "إعلان", "اعلان", "تسويق", "زبائن").any { cmd.contains(it) } ->
                    TemplateKind.PRODUCT
                listOf("تقني", "شرح", "كيف يعمل", "كيف تشتغل").any { cmd.contains(it) } ->
                    TemplateKind.TECH
                listOf("قصة", "حكاية").any { cmd.contains(it) } -> TemplateKind.STORY
                else -> TemplateKind.HISTORY
            }
        )

        // Title: «العنوان: X» line, or بعنوان «X», or first quoted phrase
        val title = lineValue(cmd, "العنوان", "عنوانه", "عنوانها")
            ?: quotedAfter(cmd, "بعنوان", "العنوان")
            ?: Regex("(?:العنوان|عنوانه|عنوانها|بعنوان)\\s*[:：]?\\s*([^،\\n]+)")
                .find(cmd)?.groupValues?.get(1)?.trim()?.trim('«', '»', '"')
            ?: Regex("[«\"“](.+?)[»\"”]").find(cmd)?.groupValues?.get(1)?.trim()
        if (!title.isNullOrEmpty()) cfg = cfg.copy(title = title)

        // Stamp: «الختم: X» / «اختم بـ X» / ختم «X»
        var stamp = lineValue(cmd, "الختم", "اختم بـ", "اختم ب", "اختم")
            ?: quotedAfter(cmd, "الختم", "اختم", "ختم")
            ?: Regex("(?:الختم|اختم\\s*بـ|اختم\\s*ب|اختم)\\s*[:：]?\\s*([^،\\n]+)")
                .find(cmd)?.groupValues?.get(1)?.trim()?.trim('«', '»', '"')
        if (stamp != null) {
            stamp = stamp.removePrefix("بـ").removePrefix("ب").trim()
            if (stamp.isNotEmpty()) cfg = cfg.copy(stampText = stamp)
        }

        // Duration: 45 ثانية / دقيقة / دقيقتين
        val durMatch = Regex("(\\d+)\\s*(ثانية|ثواني|ثوانٍ|دقيقة|دقائق)").find(norm)
        if (durMatch != null) {
            val n = durMatch.groupValues[1].toIntOrNull() ?: 0
            val sec = if (durMatch.groupValues[2].startsWith("دق")) n * 60 else n
            if (sec in 10..600) cfg = cfg.copy(durationSec = sec)
        } else if (cmd.contains("دقيقتين")) {
            cfg = cfg.copy(durationSec = 120)
        } else if (cmd.contains("دقيقة")) {
            cfg = cfg.copy(durationSec = 60)
        }

        // Accent color
        for ((name, argb) in colors) {
            if (cmd.contains(name)) {
                cfg = cfg.copy(accentArgb = argb, accentName = name)
                break
            }
        }

        // Big number: الرقم الكبير 200000000 / الرقم: 480
        val numMatch = Regex("(?:الرقم الكبير|رقم كبير|الرقم)\\s*[:：]?\\s*([0-9][0-9,\\. ]*[0-9]|[0-9])")
            .find(norm)
        if (numMatch != null) {
            val cleaned = numMatch.groupValues[1].replace(" ", "").trim(',', '.')
            if (cleaned.isNotEmpty()) cfg = cfg.copy(bigNumber = cleaned)
        }

        // Captions on/off
        if (listOf("بدون ترجمة", "بلا ترجمة", "أطفئ الترجمة", "اطفئ الترجمة", "بدون كلمات")
                .any { cmd.contains(it) }
        ) {
            cfg = cfg.copy(captions = false)
        } else if (cmd.contains("مع ترجمة") || cmd.contains("ترجمة كلمة")) {
            cfg = cfg.copy(captions = true)
        }

        // Voice on/off
        if (listOf("بدون تعليق", "بلا تعليق", "بدون صوت", "بلا صوت").any { cmd.contains(it) }) {
            cfg = cfg.copy(voiceEnabled = false)
        }

        // Speech rate / pitch
        val rateMatch = Regex("سرعة الصوت\\s*[:：]?\\s*([0-9]+(?:\\.[0-9]+)?)").find(norm)
        if (rateMatch != null) {
            val r = rateMatch.groupValues[1].toFloatOrNull()
            if (r != null) cfg = cfg.copy(speechRate = r.coerceIn(0.5f, 2.0f))
        } else if (cmd.contains("أسرع") || cmd.contains("اسرع")) {
            cfg = cfg.copy(speechRate = 1.15f)
        } else if (cmd.contains("أبطأ") || cmd.contains("ابطأ") || cmd.contains("على مهل")) {
            cfg = cfg.copy(speechRate = 0.85f)
        }
        if (cmd.contains("أعمق") || cmd.contains("اعمق") || cmd.contains("صوت رجالي")) {
            cfg = cfg.copy(pitch = 0.85f)
        } else if (cmd.contains("أرفع") || cmd.contains("ارفع") || cmd.contains("أحدّ")) {
            cfg = cfg.copy(pitch = 1.15f)
        }

        // Quality
        if (norm.contains("1080") || cmd.contains("جودة عالية") || cmd.contains("عالي الجودة")) {
            cfg = cfg.copy(quality1080 = true)
        } else if (norm.contains("720") || cmd.contains("خفيف") || cmd.contains("بيانات أقل")) {
            cfg = cfg.copy(quality1080 = false)
        }

        // ---- v1.1 professional additions: aspect / preset / effects / voice
        cfg = when {
            cmd.contains("مربع") || norm.contains("1:1") -> cfg.copy(aspect = AspectKind.SQUARE)
            cmd.contains("أفقي") || cmd.contains("افقي") || cmd.contains("يوتيوب طويل") || norm.contains("16:9") ->
                cfg.copy(aspect = AspectKind.WIDE)
            cmd.contains("عمودي") || norm.contains("9:16") -> cfg.copy(aspect = AspectKind.VERTICAL)
            else -> cfg
        }
        val preset = when {
            cmd.contains("فايفر") || cmd.contains("زبون") -> ExportPreset.FIVERR
            cmd.contains("تيك توك") || cmd.contains("تيكتوك") -> ExportPreset.TIKTOK
            cmd.contains("شورتس") -> ExportPreset.SHORTS
            cmd.contains("ريلز") -> ExportPreset.REELS
            cmd.contains("يوتيوب") -> ExportPreset.YOUTUBE
            cmd.contains("منشور مربع") -> ExportPreset.SQUARE_POST
            cmd.contains("خفيف للبيانات") -> ExportPreset.LIGHT
            else -> null
        }
        if (preset != null) cfg = cfg.copy(
            preset = preset, aspect = preset.aspect, quality1080 = preset.quality1080,
            fps = preset.fps, bitrateMbps = preset.bitrateMbps
        )
        cfg = cfg.copy(grade = when {
            cmd.contains("أبيض وأسود") || cmd.contains("ابيض واسود") -> ColorGrade.MONO
            cmd.contains("دافئ") || cmd.contains("دافى") -> ColorGrade.WARM
            cmd.contains("بارد") -> ColorGrade.COOL
            cmd.contains("تدرج ذهبي") || cmd.contains("لون سينمائي ذهبي") -> ColorGrade.GOLDEN
            cmd.contains("حيوي") || cmd.contains("مشبع") -> ColorGrade.VIVID
            cmd.contains("بلا تدرج") || cmd.contains("بدون فلتر") -> ColorGrade.NONE
            else -> cfg.grade
        })
        cfg = cfg.copy(particles = when {
            cmd.contains("شرر") -> ParticleKind.SPARKS
            cmd.contains("نجوم") -> ParticleKind.STARS
            cmd.contains("ثلج") -> ParticleKind.SNOW
            cmd.contains("بلا جسيمات") || cmd.contains("بدون جسيمات") -> ParticleKind.NONE
            cmd.contains("غبار") -> ParticleKind.DUST
            else -> cfg.particles
        })
        cfg = cfg.copy(transition = when {
            cmd.contains("انتقال وميض") || cmd.contains("وميض بين") -> TransitionKind.FLASH
            cmd.contains("انتقال انزلاق") -> TransitionKind.SLIDE
            cmd.contains("انتقال تكبير") -> TransitionKind.ZOOM
            cmd.contains("انتقال تلاشي") -> TransitionKind.FADE
            else -> cfg.transition
        })
        cfg = cfg.copy(cameraStyle = when {
            cmd.contains("دفع للداخل") || cmd.contains("اقتراب") -> CameraStyle.PUSH
            cmd.contains("سحب للخارج") || cmd.contains("ابتعاد") -> CameraStyle.PULL
            cmd.contains("ثبات حي") -> CameraStyle.LIVING
            cmd.contains("دوران خفيف") -> CameraStyle.ORBIT
            else -> cfg.cameraStyle
        })
        cfg = cfg.copy(musicMood = when {
            cmd.contains("بلا موسيقى") || cmd.contains("بدون موسيقى") -> MusicMood.NONE
            cmd.contains("موسيقى حماسية") || cmd.contains("موسيقى ملحمية") -> MusicMood.EPIC
            cmd.contains("موسيقى هادئة") || cmd.contains("موسيقى هادية") -> MusicMood.CALM
            cmd.contains("موسيقى تقنية") -> MusicMood.TECH
            cmd.contains("موسيقى قصصية") -> MusicMood.STORY
            else -> cfg.musicMood
        })
        val character = when {
            cmd.contains("وثائقي عميق") || cmd.contains("صوت عميق") -> VoiceCharacter.DEEP_DOC
            cmd.contains("أخباري") || cmd.contains("اخباري") -> VoiceCharacter.NEWS
            cmd.contains("صوت حماسي") -> VoiceCharacter.EPIC
            cmd.contains("صوت هادئ") || cmd.contains("صوت هادي") -> VoiceCharacter.CALM
            cmd.contains("صوت قصصي") -> VoiceCharacter.STORY
            cmd.contains("سريع للريلز") -> VoiceCharacter.REELS_FAST
            else -> null
        }
        if (character != null) cfg = cfg.copy(
            voiceCharacter = character, speechRate = character.rate, pitch = character.pitch
        )
        if (cmd.contains("مؤثرات قوية") || cmd.contains("مؤثرات اكثر") || cmd.contains("مؤثرات أكثر"))
            cfg = cfg.copy(sfxIntensity = 1.5f, grain = 0.55f)
        if (cmd.contains("مؤثرات خفيفة")) cfg = cfg.copy(sfxIntensity = 0.55f, grain = 0.15f)
        if (cmd.contains("حبيبات فيلم") || cmd.contains("غرين")) cfg = cfg.copy(grain = 0.8f)
        if (cmd.contains("ترجمة كبيرة")) cfg = cfg.copy(captionSize = CaptionSize.LARGE)
        if (cmd.contains("ترجمة ضخمة")) cfg = cfg.copy(captionSize = CaptionSize.HUGE)
        if (cmd.contains("ترجمة فوق") || cmd.contains("ترجمة أعلى")) cfg = cfg.copy(captionPosition = CaptionPosition.TOP)
        if (cmd.contains("بلا خلفية ترجمة") || cmd.contains("ترجمة بلا خلفية")) cfg = cfg.copy(captionBackground = false)
        if (cmd.contains("خلفية شبكة")) cfg = cfg.copy(pattern = BackgroundPattern.GRID)
        if (cmd.contains("خلفية نظيفة")) cfg = cfg.copy(pattern = BackgroundPattern.NONE)
        cfg = cfg.copy(font = when {
            cmd.contains("خط كوفي") || cmd.contains("خط الكوفي") -> FontKind.KUFI
            cmd.contains("خط نسخ") || cmd.contains("خط النسخ") -> FontKind.NASKH
            cmd.contains("خط سانس") || cmd.contains("خط نوتو") -> FontKind.SANS
            cmd.contains("خط الهاتف") || cmd.contains("خط افتراضي") -> FontKind.SYSTEM
            else -> cfg.font
        })
        if (listOf("نظّف الصوت", "نظف الصوت", "تنقية الصوت", "قص الصمت", "قصّ الصمت").any { cmd.contains(it) })
            cfg = cfg.copy(cleanupVoice = true)
        if (listOf("بلا تنقية", "بدون تنقية", "صوت خام").any { cmd.contains(it) })
            cfg = cfg.copy(cleanupVoice = false)
        if (listOf("كل المقاسات", "ثلاث مقاسات", "ثلاثة مقاسات", "تصدير دفعات", "دفعة مقاسات").any { cmd.contains(it) })
            cfg = cfg.copy(batchAllAspects = true)

        // ---- v1.7: merged video skills, chosen by Arabic words
        cfg = cfg.copy(visualStyle = when {
            listOf("تحريري ورقي", "أسلوب ورقي", "اسلوب ورقي", "دفتر").any { cmd.contains(it) } ->
                VisualStyleKind.EDITORIAL_PAPER
            listOf("زجاج متحر", "زجاجي", "موشن غلاس").any { cmd.contains(it) } ->
                VisualStyleKind.MOTION_GLASS
            listOf("رسم هندسي", "هندسي", "بلوبرنت").any { cmd.contains(it) } ->
                VisualStyleKind.GEOMETRIC
            listOf("برومو على الإيقاع", "برومو تطبيق", "برومو").any { cmd.contains(it) } ->
                VisualStyleKind.PROMO_BEAT
            listOf("لوح وثائقي", "الأسلوب الوثائقي").any { cmd.contains(it) } ->
                VisualStyleKind.BOARD
            else -> cfg.visualStyle
        })
        if (listOf("على الإيقاع", "شبكة إيقاع", "قص على الضربات", "مزامنة إيقاع").any { cmd.contains(it) } ||
            cfg.visualStyle == VisualStyleKind.PROMO_BEAT
        ) cfg = cfg.copy(beatSync = true)
        if (cmd.contains("مطر")) cfg = cfg.copy(fxRain = true)
        if (cmd.contains("اهتزاز")) cfg = cfg.copy(fxShake = 0.7f)
        if (cmd.contains("وميض على الضربة")) cfg = cfg.copy(fxFlashBeat = true, beatSync = true)
        val bpmMatch = Regex("(\\d{2,3})\\s*(?:BPM|نبضة)").find(norm)
        if (bpmMatch != null) {
            val b = bpmMatch.groupValues[1].toFloatOrNull()
            if (b != null && b in 50f..200f) cfg = cfg.copy(manualBpm = b, beatSync = true)
        }

        return cfg
    }

    /** Split narration script into spoken segments (sentences / lines). */
    fun splitScript(script: String): List<String> {
        val raw = ArrayList<String>()
        for (line in script.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            // split on sentence enders, keep the pieces
            var start = 0
            for (i in trimmed.indices) {
                val c = trimmed[i]
                if (c == '.' || c == '؟' || c == '!' || c == '…' || c == '?') {
                    val piece = trimmed.substring(start, i + 1).trim()
                    if (piece.isNotEmpty()) raw.add(piece)
                    start = i + 1
                }
            }
            val rest = trimmed.substring(start).trim()
            if (rest.isNotEmpty()) raw.add(rest)
        }
        // split very long segments on Arabic commas
        val split = ArrayList<String>()
        for (seg in raw) {
            if (seg.length > 220 && seg.contains('،')) {
                var cur = ""
                for (part in seg.split('،')) {
                    val p = part.trim()
                    if (p.isEmpty()) continue
                    cur = if (cur.isEmpty()) p else "$cur، $p"
                    if (cur.length >= 110) {
                        split.add(cur)
                        cur = ""
                    }
                }
                if (cur.isNotEmpty()) split.add(cur)
            } else {
                split.add(seg)
            }
        }
        // merge very short segments into the next one
        val merged = ArrayList<String>()
        var pending = ""
        for (seg in split) {
            val s = if (pending.isEmpty()) seg else "$pending $seg"
            if (s.length < 14) {
                pending = s
            } else {
                merged.add(s)
                pending = ""
            }
        }
        if (pending.isNotEmpty()) {
            if (merged.isEmpty()) merged.add(pending)
            else merged[merged.lastIndex] = merged.last() + " " + pending
        }
        // cap at 14 segments by merging neighbours
        var result: List<String> = merged
        while (result.size > 14) {
            val next = ArrayList<String>()
            var i = 0
            while (i < result.size) {
                if (i + 1 < result.size && result.size - next.size > 14 - next.size) {
                    next.add(result[i] + " " + result[i + 1])
                    i += 2
                } else {
                    next.add(result[i])
                    i += 1
                }
            }
            if (next.size == result.size) break
            result = next
        }
        return result
    }

    /** Rough spoken duration estimate when there is no voice track. */
    fun estimateDuration(text: String, speechRate: Float): Double {
        val charsPerSec = 13.0 * max(0.5f, speechRate)
        return (text.length / charsPerSec).coerceIn(2.2, 14.0)
    }

    /** First standalone number in a segment, with مليون/ألف multiplier. */
    fun numberInSegment(text: String): Long? {
        val norm = normalizeDigits(text)
        val m = Regex("([0-9][0-9,]*)\\s*(مليون|ألف|الف|مليار)?").find(norm) ?: return null
        val base = m.groupValues[1].replace(",", "").toLongOrNull() ?: return null
        val mult = when (m.groupValues[2]) {
            "مليون" -> 1_000_000L
            "مليار" -> 1_000_000_000L
            "ألف", "الف" -> 1_000L
            else -> 1L
        }
        val value = base * mult
        return if (value >= 10) value else null
    }

    /** Longest meaningful word — used for highlighter / stamp timing. */
    fun keywordOf(text: String): String {
        val words = text.split(Regex("\\s+")).map { it.trim('،', '.', '؟', '!', ':', '«', '»') }
            .filter { it.length >= 3 }
        return words.maxByOrNull { it.length } ?: text.take(12)
    }
}

// ---------------------------------------------------------------- timeline

data class WordTiming(val word: String, val start: Double, val end: Double)

data class SegmentTiming(
    val index: Int,
    val text: String,
    val start: Double,
    val end: Double,
    val words: List<WordTiming>
)

data class Timeline(
    val introDur: Double,
    val segments: List<SegmentTiming>,
    val endCardStart: Double,
    val totalDur: Double
)

object TimelineBuilder {
    const val INTRO_DUR = 2.2
    const val GAP = 0.35
    const val TAIL_DUR = 2.6

    fun build(texts: List<String>, durations: List<Double>, pausesAfter: List<Double> = emptyList()): Timeline {
        require(texts.size == durations.size) { "texts/durations size mismatch" }
        val segments = ArrayList<SegmentTiming>()
        var t = INTRO_DUR
        for (i in texts.indices) {
            val dur = max(1.2, durations[i])
            val words = distributeWords(texts[i], t, t + dur)
            segments.add(SegmentTiming(i, texts[i], t, t + dur, words))
            t += dur + GAP + (pausesAfter.getOrNull(i) ?: 0.0).coerceIn(0.0, 4.0)
        }
        val endStart = if (segments.isEmpty()) INTRO_DUR else t - GAP + 0.3
        return Timeline(INTRO_DUR, segments, endStart, endStart + TAIL_DUR)
    }

    /** Word timings distributed inside a segment proportional to word length. */
    fun distributeWords(text: String, start: Double, end: Double): List<WordTiming> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val weights = words.map { it.length + 1.0 }
        val totalWeight = weights.sum()
        val span = max(0.1, end - start)
        val out = ArrayList<WordTiming>(words.size)
        var cursor = start
        for (i in words.indices) {
            val wDur = span * weights[i] / totalWeight
            out.add(WordTiming(words[i], cursor, min(end, cursor + wDur)))
            cursor += wDur
        }
        return out
    }

    fun segmentAt(timeline: Timeline, t: Double): SegmentTiming? =
        timeline.segments.firstOrNull { t >= it.start - GAP && t < it.end + GAP }
}

// ---------------------------------------------------------------- scene plan

enum class BlockKind { TITLE, DOCUMENT, CARD, COUNTER, MAP, TIMELINE, QUOTE, END_CARD }

data class Block(
    val kind: BlockKind,
    val segmentIndex: Int, // -1 for title / end card
    val revealAt: Double,
    val heading: String,
    val body: String,
    val keyword: String,
    val numberValue: Long?,
    val stampText: String?,
    val stampAt: Double,
    val transitionOverride: TransitionKind? = null,
    val cameraOverride: CameraStyle? = null
)

data class ScenePlan(
    val title: String,
    val kicker: String,
    val template: TemplateKind,
    val accentArgb: Int,
    val captions: Boolean,
    val blocks: List<Block>,
    val timeline: Timeline,
    val config: CommandConfig = CommandConfig(),
    val brandName: String = "Arab AI Lab",
    val endCardText: String = "صُنع بمحرك الوثائقي العربي",
    val lowerThird: String? = null,
    val watermark: String? = null
) {
    val totalDur: Double get() = timeline.totalDur
}

object ScenePlanner {

    fun plan(config: CommandConfig, title: String, timeline: Timeline, brandName: String = "Arab AI Lab", endCardText: String = "صُنع بمحرك الوثائقي العربي", lowerThird: String? = null, watermark: String? = null, sceneOverrides: List<SceneItem> = emptyList()): ScenePlan {
        val blocks = ArrayList<Block>()
        blocks.add(
            Block(
                kind = BlockKind.TITLE, segmentIndex = -1, revealAt = 0.25,
                heading = config.template.kicker, body = title,
                keyword = "", numberValue = null, stampText = null, stampAt = 0.0
            )
        )
        val cycle = listOf(
            BlockKind.DOCUMENT, BlockKind.CARD, BlockKind.COUNTER, BlockKind.MAP,
            BlockKind.TIMELINE, BlockKind.CARD, BlockKind.DOCUMENT, BlockKind.QUOTE
        )
        val segs = timeline.segments
        // stamp lands on the second-to-last segment (or the one containing its word)
        var stampSeg = if (segs.size >= 2) segs.size - 2 else segs.size - 1
        if (config.stampText != null) {
            val firstWord = config.stampText.split(Regex("\\s+")).firstOrNull() ?: ""
            val found = segs.indexOfFirst { it.text.contains(firstWord) && firstWord.length >= 3 }
            if (found >= 0) stampSeg = found
        }
        for ((i, seg) in segs.withIndex()) {
            var kind = cycle[i % cycle.size]
            val number = CommandParser.numberInSegment(seg.text)
                ?: config.bigNumber?.replace(",", "")?.toLongOrNull()
            if (kind == BlockKind.COUNTER && number == null) kind = BlockKind.CARD
            if (i == segs.lastIndex && segs.size >= 3) kind = BlockKind.QUOTE
            val keyword = CommandParser.keywordOf(seg.text)
            val stamp = if (i == stampSeg) config.stampText else null
            var stampAt = seg.start + (seg.end - seg.start) * 0.45
            if (stamp != null) {
                val firstWord = stamp.split(Regex("\\s+")).firstOrNull() ?: ""
                val wt = seg.words.firstOrNull {
                    it.word.trim('،', '.', '؟', '!') == firstWord
                }
                if (wt != null) stampAt = wt.start
            }
            blocks.add(
                Block(
                    kind = kind, segmentIndex = i, revealAt = seg.start,
                    heading = headingFor(kind, config.template, i),
                    body = seg.text, keyword = keyword,
                    numberValue = if (kind == BlockKind.COUNTER) number else null,
                    stampText = stamp, stampAt = stampAt,
                    transitionOverride = sceneOverrides.getOrNull(i)?.transition,
                    cameraOverride = sceneOverrides.getOrNull(i)?.camera
                )
            )
        }
        blocks.add(
            Block(
                kind = BlockKind.END_CARD, segmentIndex = -1,
                revealAt = timeline.endCardStart + 0.2,
                heading = brandName, body = title,
                keyword = "", numberValue = null, stampText = null, stampAt = 0.0
            )
        )
        return ScenePlan(
            title = title, kicker = config.template.kicker,
            template = config.template, accentArgb = config.accentArgb,
            captions = config.captions, blocks = blocks, timeline = timeline,
            config = config, brandName = brandName, endCardText = endCardText,
            lowerThird = lowerThird, watermark = watermark
        )
    }

    private fun headingFor(kind: BlockKind, template: TemplateKind, index: Int): String =
        when (kind) {
            BlockKind.DOCUMENT -> when (template) {
                TemplateKind.HISTORY -> "من السجل"
                TemplateKind.TECH -> "الخطوة الأساسية"
                TemplateKind.PRODUCT -> "المشكلة والحل"
                TemplateKind.STORY -> "بداية الحكاية"
                TemplateKind.BIO -> "من حياته"
                TemplateKind.NEWS -> "آخر التفاصيل"
                TemplateKind.BEFORE_AFTER -> "المقارنة"
                TemplateKind.QA -> "الجواب"
                TemplateKind.BLACKSMITH -> "شغلنا بيتكلم"
                TemplateKind.KIDS -> "كان يا ما كان"
                TemplateKind.LESSON -> "النقطة الأساسية"
                TemplateKind.RECORD -> "لحظة الإنجاز"
            }
            BlockKind.COUNTER -> "الرقم اللي بيحكي"
            BlockKind.MAP -> "الرحلة"
            BlockKind.TIMELINE -> "المحطات"
            BlockKind.QUOTE -> "الخلاصة"
            else -> "المشهد ${index + 1}"
        }
}


object SubtitleBuilder {
    private fun stamp(sec: Double): String {
        val ms = (sec * 1000).toLong().coerceAtLeast(0)
        val h = ms / 3600000; val m = (ms % 3600000) / 60000
        val s = (ms % 60000) / 1000; val milli = ms % 1000
        return String.format(java.util.Locale.US, "%02d:%02d:%02d,%03d", h, m, s, milli)
    }
    fun srt(timeline: Timeline): String = buildString {
        timeline.segments.forEachIndexed { i, seg ->
            append(i + 1).append('\n')
            append(stamp(seg.start)).append(" --> ").append(stamp(seg.end)).append('\n')
            append(seg.text).append("\n\n")
        }
    }
}

data class ProjectData(
    val name: String, val command: String, val title: String, val script: String,
    val settings: String = "", val updatedAt: Long = 0L
)
object ProjectCodec {
    private fun enc(v: String): String =
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(v.toByteArray(Charsets.UTF_8))
    private fun dec(v: String): String =
        String(java.util.Base64.getUrlDecoder().decode(v), Charsets.UTF_8)
    fun encode(p: ProjectData): String = listOf(
        enc(p.name), enc(p.command), enc(p.title), enc(p.script), enc(p.settings), p.updatedAt.toString()
    ).joinToString(".")
    fun decode(raw: String): ProjectData? = try {
        val parts = raw.split(".")
        if (parts.size < 6) null else ProjectData(
            dec(parts[0]), dec(parts[1]), dec(parts[2]), dec(parts[3]), dec(parts[4]),
            parts[5].toLongOrNull() ?: 0L
        )
    } catch (e: Exception) { null }
}

fun CommandConfig.summaryArabic(): String = buildString {
    append(template.label).append("، لون ").append(accentName)
    append("، ").append(aspect.ratioLabel).append(" ").append(aspect.label)
    preset?.let { append("، إعداد ").append(it.label) }
    append("، تدرج ").append(grade.label).append("، ").append(particles.label)
    append("، انتقال ").append(transition.label).append("، كاميرا ").append(cameraStyle.label)
    append("، موسيقى ").append(musicMood.label).append("، صوت ").append(voiceCharacter.label)
    stampText?.let { append("، ختم «").append(it).append("»") }
    bigNumber?.let { append("، رقم كبير ").append(it) }
    durationSec?.let { append("، مدة مستهدفة ").append(it).append(" ثانية") }
    append("، خط ").append(font.label)
    if (cleanupVoice) append("، تنقية صوت")
    if (batchAllAspects) append("، كل المقاسات")
    if (!captions) append("، بلا ترجمة")
    if (!voiceEnabled) append("، بلا تعليق")
    append("، أسلوب ").append(visualStyle.label)
    if (beatSync) append("، قصّ على الإيقاع ").append(manualBpm.toInt()).append(" نبضة")
    if (fxRain) append("، مطر")
    if (fxShake > 0f) append("، اهتزاز")
    if (fxFlashBeat) append("، وميض على الضربة")
}
