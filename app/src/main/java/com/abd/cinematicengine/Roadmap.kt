package com.abd.cinematicengine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * v1.2 roadmap wave, pure Kotlin (unit-testable):
 * scene editor model + ops, voice cleanup DSP, batch export planner.
 */

// ---------------------------------------------------------------- scenes

data class SceneItem(
    val text: String,
    val pauseAfterSec: Double = 0.0,
    val transition: TransitionKind? = null,
    val camera: CameraStyle? = null
)

object SceneEditor {
    const val MAX_SCENES = 14

    fun fromScript(script: String): List<SceneItem> =
        CommandParser.splitScript(script).map { SceneItem(it) }

    fun toScript(scenes: List<SceneItem>): String =
        scenes.joinToString("\n") { it.text.trim() }.trim()

    fun move(scenes: List<SceneItem>, index: Int, delta: Int): List<SceneItem> {
        val target = index + delta
        if (index !in scenes.indices || target !in scenes.indices) return scenes
        val out = scenes.toMutableList()
        val item = out.removeAt(index)
        out.add(target, item)
        return out
    }

    fun duplicate(scenes: List<SceneItem>, index: Int): List<SceneItem> {
        if (index !in scenes.indices || scenes.size >= MAX_SCENES) return scenes
        val out = scenes.toMutableList()
        out.add(index + 1, scenes[index])
        return out
    }

    fun delete(scenes: List<SceneItem>, index: Int): List<SceneItem> =
        if (index in scenes.indices && scenes.size > 1) scenes.filterIndexed { i, _ -> i != index }
        else scenes

    fun add(scenes: List<SceneItem>, text: String = "مشهد جديد، اكتب جملته هنا."): List<SceneItem> =
        if (scenes.size >= MAX_SCENES) scenes else scenes + SceneItem(text)

    /** Split a scene at its middle sentence boundary, else middle word. */
    fun split(scenes: List<SceneItem>, index: Int): List<SceneItem> {
        if (index !in scenes.indices || scenes.size >= MAX_SCENES) return scenes
        val text = scenes[index].text.trim()
        val mid = text.length / 2
        var cut = -1
        var bestDist = Int.MAX_VALUE
        for (i in text.indices) {
            if (text[i] in ".؟!،" && i in 8 until text.length - 8) {
                val d = abs(i - mid)
                if (d < bestDist) { bestDist = d; cut = i + 1 }
            }
        }
        if (cut < 0) {
            val words = text.split(Regex("\\s+"))
            if (words.size < 4) return scenes
            val half = words.size / 2
            val first = words.take(half).joinToString(" ")
            val second = words.drop(half).joinToString(" ")
            return replaceWith(scenes, index, scenes[index].copy(text = first), SceneItem(second))
        }
        val first = text.substring(0, cut).trim()
        val second = text.substring(cut).trim()
        if (first.isEmpty() || second.isEmpty()) return scenes
        return replaceWith(scenes, index, scenes[index].copy(text = first), SceneItem(second))
    }

    fun mergeWithNext(scenes: List<SceneItem>, index: Int): List<SceneItem> {
        if (index !in scenes.indices || index + 1 !in scenes.indices) return scenes
        val merged = scenes[index].copy(
            text = (scenes[index].text.trim() + " " + scenes[index + 1].text.trim()).trim()
        )
        return scenes.filterIndexed { i, _ -> i != index && i != index + 1 }
            .toMutableList().apply { add(index, merged) }
    }

    private fun replaceWith(
        scenes: List<SceneItem>, index: Int, a: SceneItem, b: SceneItem
    ): List<SceneItem> {
        val out = scenes.toMutableList()
        out[index] = a
        out.add(index + 1, b)
        return out
    }

    /** Compact codec for prefs/projects: base64 text + pause + overrides. */
    fun encode(scenes: List<SceneItem>): String = scenes.joinToString("\n") { sc ->
        val t = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(sc.text.toByteArray(Charsets.UTF_8))
        listOf(
            t, sc.pauseAfterSec.toString(),
            sc.transition?.name ?: "-", sc.camera?.name ?: "-"
        ).joinToString("|")
    }

    fun decode(raw: String): List<SceneItem> = raw.lines().mapNotNull { line ->
        val p = line.trim().split("|")
        if (p.size < 4) null else try {
            SceneItem(
                text = String(java.util.Base64.getUrlDecoder().decode(p[0]), Charsets.UTF_8),
                pauseAfterSec = p[1].toDoubleOrNull()?.coerceIn(0.0, 4.0) ?: 0.0,
                transition = TransitionKind.values().firstOrNull { it.name == p[2] },
                camera = CameraStyle.values().firstOrNull { it.name == p[3] }
            )
        } catch (e: Exception) { null }
    }.take(MAX_SCENES)
}

// ---------------------------------------------------------------- voice cleanup

data class CleanupSettings(
    val threshold: Float = 0.012f,      // silence threshold (linear)
    val maxGapSec: Double = 0.45,       // cap internal silences to this
    val gateStrength: Float = 0.75f,    // 0..1 noise-gate depth
    val normalize: Boolean = true,
    val compress: Boolean = true
)

data class CleanupResult(
    val pcm: FloatArray,
    val beforeSec: Double,
    val afterSec: Double,
    val removedSilenceSec: Double,
    val peakBefore: Float,
    val peakAfter: Float
)

object VoiceCleanup {

    /**
     * Light, honest cleanup for recorded/imported narration:
     * rumble high-pass, envelope noise gate, long-silence capping
     * (leading/trailing trimmed, internal gaps shortened to maxGap),
     * loudness normalize + soft compression. Not studio AI cleanup:
     * echo and strong background noise remain.
     */
    fun clean(pcm: FloatArray, sampleRate: Int, settings: CleanupSettings = CleanupSettings()): CleanupResult {
        if (pcm.isEmpty()) return CleanupResult(pcm, 0.0, 0.0, 0.0, 0f, 0f)
        val beforeSec = pcm.size.toDouble() / sampleRate
        val peakBefore = pcm.maxOf { abs(it) }

        // 1) one-pole high-pass ~90Hz (rumble / handling noise)
        val rc = 1.0 / (2.0 * Math.PI * 90.0)
        val dt = 1.0 / sampleRate
        val alpha = (rc / (rc + dt)).toFloat()
        val hp = FloatArray(pcm.size)
        var prevIn = 0f
        var prevOut = 0f
        for (i in pcm.indices) {
            val out = alpha * (prevOut + pcm[i] - prevIn)
            hp[i] = out
            prevIn = pcm[i]
            prevOut = out
        }

        // 2) envelope noise gate (attack/release smoothing)
        val gated = FloatArray(hp.size)
        var env = 0f
        val attack = 0.02f
        val release = 0.0008f
        val gateFloor = 1f - settings.gateStrength.coerceIn(0f, 1f)
        for (i in hp.indices) {
            val level = abs(hp[i])
            env += (if (level > env) attack else release) * (level - env)
            val gain = when {
                env >= settings.threshold * 2f -> 1f
                env <= settings.threshold * 0.5f -> gateFloor
                else -> gateFloor + (1f - gateFloor) *
                    ((env - settings.threshold * 0.5f) / (settings.threshold * 1.5f))
            }
            gated[i] = hp[i] * gain
        }

        // 3) silence cap: keep speech runs, shorten long gaps
        val frame = max(1, sampleRate / 50) // 20ms frames
        val maxGapFrames = max(1, (settings.maxGapSec * sampleRate / frame).toInt())
        val keep = BooleanArray(gated.size)
        var i = 0
        var seenSpeech = false
        var pendingGapStart = -1
        while (i < gated.size) {
            val end = min(gated.size, i + frame)
            var peak = 0f
            for (j in i until end) peak = max(peak, abs(gated[j]))
            if (peak >= settings.threshold) {
                if (seenSpeech && pendingGapStart >= 0) {
                    // keep only maxGap of the gap before this speech
                    val keepFrom = max(pendingGapStart, i - maxGapFrames * frame)
                    for (j in keepFrom until i) keep[j] = true
                }
                for (j in i until end) keep[j] = true
                seenSpeech = true
                pendingGapStart = -1
            } else if (seenSpeech && pendingGapStart < 0) {
                pendingGapStart = i
            }
            i = end
        }
        var trimmed = if (seenSpeech) {
            val out = ArrayList<Float>(gated.size)
            for (j in gated.indices) if (keep[j]) out.add(gated[j])
            if (out.isEmpty()) gated else FloatArray(out.size) { out[it] }
        } else gated

        // 4) soft compression + normalize to -1dB peak with RMS floor
        if (settings.compress) {
            trimmed = FloatArray(trimmed.size) { idx ->
                val x = trimmed[idx]
                (tanh((x * 1.6f).toDouble()) / tanh(1.6)).toFloat() * 0.92f
            }
        }
        if (settings.normalize && trimmed.isNotEmpty()) {
            val peak = trimmed.maxOf { abs(it) }
            if (peak > 0.01f) {
                val gain = min(4f, 0.89f / peak)
                trimmed = FloatArray(trimmed.size) { (trimmed[it] * gain).coerceIn(-0.98f, 0.98f) }
            }
        }
        val afterSec = trimmed.size.toDouble() / sampleRate
        return CleanupResult(
            pcm = trimmed,
            beforeSec = beforeSec,
            afterSec = afterSec,
            removedSilenceSec = max(0.0, beforeSec - afterSec),
            peakBefore = peakBefore,
            peakAfter = if (trimmed.isEmpty()) 0f else trimmed.maxOf { abs(it) }
        )
    }

    fun rms(pcm: FloatArray): Double =
        if (pcm.isEmpty()) 0.0 else sqrt(pcm.sumOf { (it * it).toDouble() } / pcm.size)
}

// ---------------------------------------------------------------- batch export

data class BatchJob(
    val label: String,
    val aspect: AspectKind,
    val suffixArabic: String,
    val quality1080: Boolean
)

object BatchPlanner {
    /** Jobs for multi-aspect export; current aspect first, duplicates removed. */
    fun aspectJobs(
        selected: Set<AspectKind>, current: AspectKind, quality1080: Boolean
    ): List<BatchJob> {
        val ordered = (listOf(current) + AspectKind.values().toList())
            .filter { it in selected }.distinct()
        return ordered.map { aspect ->
            BatchJob(
                label = "${aspect.label} ${aspect.ratioLabel}",
                aspect = aspect,
                suffixArabic = when (aspect) {
                    AspectKind.VERTICAL -> "عمودي"
                    AspectKind.SQUARE -> "مربع"
                    AspectKind.WIDE -> "أفقي"
                },
                quality1080 = quality1080
            )
        }
    }

    fun allAspects(current: AspectKind, quality1080: Boolean): List<BatchJob> =
        aspectJobs(AspectKind.values().toSet(), current, quality1080)
}
