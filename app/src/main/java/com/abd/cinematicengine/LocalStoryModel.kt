package com.abd.cinematicengine

import android.app.ActivityManager
import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/** JNI bridge to llama.cpp (app/native). Never fakes output. */
object StoryLlmNative {
    val available: Boolean =
        android.os.Build.SUPPORTED_ABIS.contains("arm64-v8a") && try {
            System.loadLibrary("story_llm"); true
        } catch (e: Throwable) { false }

    external fun generate(modelPath: String, adapterPath: String,
                          adapterScale: Float, system: String, user: String,
                          maxTokens: Int, template: String): String
    external fun cancel()
    external fun progress(): Int
}

data class LocalModelSpec(
    val id: String, val label: String, val fileName: String,
    val url: String, val sizeBytes: Long, val sha256: String,
    val ramNote: String, val licence: String
)

/**
 * Optional local story models (NOT bundled in the APK). Official Qwen
 * GGUF files, pinned revision, SHA-256 verified after resumable
 * download. Apache-2.0. See docs/بحث-القصة-بضغطة-واحدة.md.
 */
object LocalStoryModel {
    // Filled from official Qwen HF repos (pinned revision) — see research doc.
    val CATALOG: List<LocalModelSpec> = listOf(
        // Official Qwen GGUF repos ship Q8_0 only; third-party Q4 quants
        // are NOT used (provenance). Sizes/SHA verified 2026-12-23.
        LocalModelSpec(
            id = "qwen3-0.6b-q8", label = "Qwen3-0.6B Q8 الرسمي (الأخف، موصى به للتلفون)",
            fileName = "Qwen3-0.6B-Q8_0.gguf",
            url = "https://huggingface.co/Qwen/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q8_0.gguf",
            sizeBytes = 0L, // approx 639MB; SHA is the gate
            sha256 = "9465e63a22add5354d9bb4b99e90117043c7124007664907259bd16d043bb031",
            ramNote = "نحو 639MB تنزيل، يحتاج رام 3GB+، أسرع محلياً وجودة عربية تحتاج تجربة تلفونك",
            licence = "Apache-2.0"),
        LocalModelSpec(
            id = "qwen3-1.7b-q8", label = "Qwen3-1.7B Q8 الرسمي (الأقوى محلياً، ثقيل)",
            fileName = "Qwen3-1.7B-Q8_0.gguf",
            url = "https://huggingface.co/Qwen/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q8_0.gguf",
            sizeBytes = 0L, // approx 1.83GB; SHA is the gate
            sha256 = "061b54daade076b5d3362dac252678d17da8c68f07560be70818cace6590cb1a",
            ramNote = "نحو 1.83GB تنزيل، يحتاج رام 6GB+ وواي فاي، توليد أبطأ",
            licence = "Apache-2.0")
    )

    fun dir(context: Context): File =
        File(context.filesDir, "story-models").apply { mkdirs() }
    fun file(context: Context, spec: LocalModelSpec): File =
        File(dir(context), spec.fileName)
    fun partFile(context: Context, spec: LocalModelSpec): File =
        File(dir(context), spec.fileName + ".part")
    fun isReady(context: Context, spec: LocalModelSpec): Boolean {
        val f = file(context, spec)
        return f.exists() && f.length() > 50_000_000 &&
            (spec.sizeBytes == 0L || f.length() == spec.sizeBytes)
    }
    fun delete(context: Context, spec: LocalModelSpec) {
        file(context, spec).delete(); partFile(context, spec).delete()
    }
    fun totalRamGb(context: Context): Float = try {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo(); am.getMemoryInfo(info)
        info.totalMem / 1_000_000_000f
    } catch (e: Exception) { 0f }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buf); if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Resumable download (HTTP Range) + SHA verify. Blocking; call off
     * main thread with foreground service running. onProgress 0..1 (-1
     * unknown total). Throws Arabic reason; .part kept for resume.
     */
    fun download(context: Context, spec: LocalModelSpec,
                 cancel: AtomicBoolean,
                 onProgress: (Float, String) -> Unit) {
        val part = partFile(context, spec)
        var existing = if (part.exists()) part.length() else 0L
        if (spec.sizeBytes > 0 && existing > spec.sizeBytes) {
            part.delete(); existing = 0L
        }
        var conn = (URL(spec.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30000; readTimeout = 60000
            instanceFollowRedirects = true
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            val code = conn.responseCode
            val append = code == 206 && existing > 0
            if (code !in 200..299) throw IllegalStateException(
                "التنزيل رد بخطأ $code — تأكد من الإنترنت وجرّب على واي فاي.")
            if (!append) existing = 0L
            val total = when {
                spec.sizeBytes > 0 -> spec.sizeBytes
                conn.contentLengthLong > 0 -> existing + conn.contentLengthLong
                else -> -1L
            }
            var done = existing
            conn.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(1 shl 18)
                    while (true) {
                        if (cancel.get()) throw IllegalStateException(
                            "أُلغي التنزيل — الجزء المنزّل محفوظ، فيك تكمّل لاحقاً.")
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val p = if (total > 0) done.toFloat() / total else -1f
                        onProgress(p.coerceIn(0f, 1f),
                            "عم ننزّل ${spec.label}: ${done / 1_000_000}MB" +
                                if (total > 0) " من ${total / 1_000_000}MB" else "")
                    }
                }
            }
        } finally { conn.disconnect() }

        if (spec.sizeBytes > 0 && part.length() != spec.sizeBytes)
            throw IllegalStateException(
                "الملف ناقص (${part.length() / 1_000_000}MB) — كمّل التنزيل على واي فاي.")
        if (spec.sha256.isNotBlank()) {
            onProgress(1f, "عم نتحقق من بصمة النموذج SHA-256...")
            val actual = sha256(part)
            if (!actual.equals(spec.sha256, ignoreCase = true)) {
                part.delete()
                throw IllegalStateException(
                    "بصمة النموذج ما طابقت — حذفناه للأمان، نزّله من جديد على واي فاي.")
            }
        }
        val dest = file(context, spec)
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) {
            part.copyTo(dest, overwrite = true); part.delete()
        }
        onProgress(1f, "جاهز: ${spec.label} صار على تلفونك وبيشتغل دون إنترنت.")
    }

    /** Generate a structured story locally. Blocking; cancellable. */
    fun story(context: Context, spec: LocalModelSpec, idea: String,
              genre: String, audience: String, dialect: String,
              seconds: Int): StoryDraft {
        if (!StoryLlmNative.available) throw IllegalStateException(
            "محرك النموذج المحلي ما اشتغل على معالج تلفونك (يحتاج arm64). " +
                "استعمل الأونلاين المجاني أو القوالب الذكية.")
        val f = file(context, spec)
        if (!isReady(context, spec)) throw IllegalStateException(
            "النموذج المحلي مش منزّل بعد — نزّله مرة واحدة على واي فاي.")
        val system = "أنت كاتب قصص فيديو عربية. أعد JSON فقط بالصيغة المطلوبة."
        val user = StoryJson.prompt(idea, genre, audience, dialect, seconds)
        val out = StoryLlmNative.generate(
            f.absolutePath, "", 0f, system, user, 2200, "chatml")
        if (out.startsWith("ERROR:")) throw IllegalStateException(
            out.removePrefix("ERROR:").trim())
        return StoryJson.parseDraft(out, "محلي على تلفونك: ${spec.label}")
            ?: throw IllegalStateException(
                "النموذج المحلي ما أعطى قصة منظمة صالحة — جرّب فكرة أوضح، " +
                    "أو النموذج الأقوى، أو الأونلاين المجاني.")
    }
}
