package com.abd.cinematicengine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Synthesised soundtrack: soft pad chords + code-generated SFX
 * (whoosh, stamp thump, counter ticks, end chime), mixed under the
 * voiceover. No external audio, no licence needed.
 */
object AudioSynth {

    const val SAMPLE_RATE = 44100

    enum class Sfx { WHOOSH, STAMP, TICK, CHIME }

    data class SfxEvent(val atSec: Double, val kind: Sfx)

    /**
     * @param voiceSegments PCM per segment with its timeline start (seconds)
     * @return mono float PCM at 44.1kHz for the whole film
     */
    fun mix(
        totalDurSec: Double,
        voiceSegments: List<Pair<Double, FloatArray>>,
        sfx: List<SfxEvent>,
        withPad: Boolean = true
    ): FloatArray {
        val total = (totalDurSec * SAMPLE_RATE).toInt()
        val out = FloatArray(total)
        if (withPad) addPad(out)
        for ((startSec, pcm) in voiceSegments) {
            val off = (startSec * SAMPLE_RATE).toInt()
            for (i in pcm.indices) {
                val idx = off + i
                if (idx in out.indices) out[idx] += pcm[i] * 0.95f
            }
        }
        for (event in sfx) {
            when (event.kind) {
                Sfx.WHOOSH -> addWhoosh(out, event.atSec)
                Sfx.STAMP -> addStampThump(out, event.atSec)
                Sfx.TICK -> addTick(out, event.atSec)
                Sfx.CHIME -> addChime(out, event.atSec)
            }
        }
        // gentle fade in/out + peak normalize
        val fade = SAMPLE_RATE / 4
        for (i in 0 until minOf(fade, total)) {
            val g = i.toFloat() / fade
            out[i] *= g
            out[total - 1 - i] *= g
        }
        var peak = 0f
        for (v in out) peak = maxOf(peak, abs(v))
        if (peak > 0.92f) {
            val g = 0.92f / peak
            for (i in out.indices) out[i] *= g
        }
        return out
    }

    /** SFX schedule derived from the scene plan. */
    fun sfxForPlan(plan: ScenePlan): List<SfxEvent> {
        val events = ArrayList<SfxEvent>()
        events.add(SfxEvent(0.3, Sfx.WHOOSH))
        for (block in plan.blocks) {
            when (block.kind) {
                BlockKind.TITLE -> Unit
                BlockKind.END_CARD -> events.add(SfxEvent(block.revealAt, Sfx.CHIME))
                BlockKind.COUNTER -> {
                    events.add(SfxEvent(block.revealAt, Sfx.WHOOSH))
                    for (k in 0..5) events.add(SfxEvent(block.revealAt + 0.25 * k, Sfx.TICK))
                }
                else -> events.add(SfxEvent(block.revealAt, Sfx.WHOOSH))
            }
            if (block.stampText != null) events.add(SfxEvent(block.stampAt, Sfx.STAMP))
        }
        return events
    }

    private fun addPad(out: FloatArray) {
        // Am - F - C - G, slow crossfading sine triads, very soft.
        val chords = listOf(
            listOf(220.0, 261.63, 329.63),
            listOf(174.61, 220.0, 261.63),
            listOf(261.63, 329.63, 392.0),
            listOf(196.0, 246.94, 293.66)
        )
        val chordDur = 4.0
        val gain = 0.045f
        for (i in out.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val idx = (t / chordDur).toInt() % chords.size
            val next = (idx + 1) % chords.size
            val frac = (t % chordDur) / chordDur
            val blend = if (frac > 0.8) ((frac - 0.8) / 0.2).toFloat() else 0f
            var v = 0.0
            for (f in chords[idx]) v += sin(2 * PI * f * t) * (1 - blend)
            for (f in chords[next]) v += sin(2 * PI * f * t) * blend
            val tremolo = 0.85 + 0.15 * sin(2 * PI * 0.1 * t)
            out[i] += (v / 3.0 * gain * tremolo).toFloat()
        }
    }

    private fun addWhoosh(out: FloatArray, atSec: Double) {
        val dur = 0.55
        val start = (atSec * SAMPLE_RATE).toInt()
        val len = (dur * SAMPLE_RATE).toInt()
        val rnd = Random(1234)
        var lp = 0f
        for (i in 0 until len) {
            val idx = start + i
            if (idx !in out.indices) continue
            val p = i.toFloat() / len
            val env = sin(PI * p).toFloat()
            val noise = rnd.nextFloat() * 2f - 1f
            // sweeping low-pass gives the whoosh movement
            val alpha = 0.05f + 0.35f * p
            lp += alpha * (noise - lp)
            out[idx] += lp * env * 0.16f
        }
    }

    private fun addStampThump(out: FloatArray, atSec: Double) {
        val dur = 0.4
        val start = (atSec * SAMPLE_RATE).toInt()
        val len = (dur * SAMPLE_RATE).toInt()
        val rnd = Random(777)
        for (i in 0 until len) {
            val idx = start + i
            if (idx !in out.indices) continue
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 14).toFloat()
            val body = sin(2 * PI * 68.0 * t).toFloat() * 0.55f
            val slap = if (t < 0.03) (rnd.nextFloat() * 2f - 1f) * 0.25f else 0f
            out[idx] += (body + slap) * env
        }
    }

    private fun addTick(out: FloatArray, atSec: Double) {
        val dur = 0.05
        val start = (atSec * SAMPLE_RATE).toInt()
        val len = (dur * SAMPLE_RATE).toInt()
        for (i in 0 until len) {
            val idx = start + i
            if (idx !in out.indices) continue
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 90).toFloat()
            out[idx] += sin(2 * PI * 1900.0 * t).toFloat() * env * 0.08f
        }
    }

    private fun addChime(out: FloatArray, atSec: Double) {
        val notes = listOf(523.25, 659.25, 783.99)
        for ((n, freq) in notes.withIndex()) {
            val start = ((atSec + n * 0.16) * SAMPLE_RATE).toInt()
            val len = (1.1 * SAMPLE_RATE).toInt()
            for (i in 0 until len) {
                val idx = start + i
                if (idx !in out.indices) continue
                val t = i.toDouble() / SAMPLE_RATE
                val env = exp(-t * 3.2).toFloat()
                out[idx] += sin(2 * PI * freq * t).toFloat() * env * 0.10f
            }
        }
    }
}
