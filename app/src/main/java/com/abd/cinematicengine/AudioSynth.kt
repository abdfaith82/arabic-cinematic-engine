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

    enum class Sfx { WHOOSH, STAMP, TICK, CHIME, RISER, IMPACT, TYPEWRITER, SHUTTER, PAGE, POP }

    data class SfxEvent(val atSec: Double, val kind: Sfx)

    /**
     * @param voiceSegments PCM per segment with its timeline start (seconds)
     * @return mono float PCM at 44.1kHz for the whole film
     */
    fun mix(
        totalDurSec: Double,
        voiceSegments: List<Pair<Double, FloatArray>>,
        sfx: List<SfxEvent>,
        withPad: Boolean = true,
        mood: MusicMood = MusicMood.DOCUMENTARY,
        sfxIntensity: Float = 1.0f,
        musicPcm: FloatArray? = null,
        musicVolume: Float = 0.35f,
        duckUnderVoice: Boolean = true
    ): FloatArray {
        val total = (totalDurSec * SAMPLE_RATE).toInt()
        val out = FloatArray(total)
        if (withPad && mood != MusicMood.NONE && musicPcm == null) addPad(out, mood)
        if (musicPcm != null && musicPcm.isNotEmpty()) {
            // loop imported music, duck it under narration segments
            for (i in out.indices) {
                var gain = musicVolume
                if (duckUnderVoice) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val speaking = voiceSegments.any { (st, pcm) -> t >= st && t <= st + pcm.size.toDouble() / SAMPLE_RATE }
                    if (speaking) gain *= 0.35f
                }
                out[i] += musicPcm[i % musicPcm.size] * gain
            }
        }
        for ((startSec, pcm) in voiceSegments) {
            val off = (startSec * SAMPLE_RATE).toInt()
            for (i in pcm.indices) {
                val idx = off + i
                if (idx in out.indices) out[idx] += pcm[i] * 0.95f
            }
        }
        for (event in sfx) {
            when (event.kind) {
                Sfx.WHOOSH -> addWhoosh(out, event.atSec, sfxIntensity)
                Sfx.STAMP -> { addStampThump(out, event.atSec, sfxIntensity); addImpact(out, event.atSec, sfxIntensity) }
                Sfx.TICK -> addTick(out, event.atSec, sfxIntensity)
                Sfx.CHIME -> addChime(out, event.atSec, sfxIntensity)
                Sfx.RISER -> addRiser(out, event.atSec, sfxIntensity)
                Sfx.IMPACT -> addImpact(out, event.atSec, sfxIntensity)
                Sfx.TYPEWRITER -> addTypewriter(out, event.atSec, sfxIntensity)
                Sfx.SHUTTER -> addShutter(out, event.atSec, sfxIntensity)
                Sfx.PAGE -> addPage(out, event.atSec, sfxIntensity)
                Sfx.POP -> addPop(out, event.atSec, sfxIntensity)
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
        events.add(SfxEvent(0.3, Sfx.RISER))
        events.add(SfxEvent(0.55, Sfx.WHOOSH))
        for (block in plan.blocks) {
            when (block.kind) {
                BlockKind.TITLE -> Unit
                BlockKind.END_CARD -> events.add(SfxEvent(block.revealAt, Sfx.CHIME))
                BlockKind.COUNTER -> {
                    events.add(SfxEvent(block.revealAt, Sfx.WHOOSH))
                    for (k in 0..7) events.add(SfxEvent(block.revealAt + 0.22 * k, Sfx.TICK))
                    events.add(SfxEvent(block.revealAt + 1.85, Sfx.POP))
                }
                BlockKind.DOCUMENT -> {
                    events.add(SfxEvent(block.revealAt, Sfx.PAGE))
                    events.add(SfxEvent(block.revealAt + 0.35, Sfx.TYPEWRITER))
                }
                BlockKind.MAP -> events.add(SfxEvent(block.revealAt, Sfx.SHUTTER))
                BlockKind.QUOTE -> events.add(SfxEvent(block.revealAt, Sfx.CHIME))
                else -> events.add(SfxEvent(block.revealAt, Sfx.WHOOSH))
            }
            if (block.stampText != null) events.add(SfxEvent(block.stampAt, Sfx.STAMP))
        }
        // v1.7: effects land on the beat when beat sync is on
        if (plan.config.beatSync) {
            val bpm = if (plan.config.beatBpm > 0f) plan.config.beatBpm else plan.config.manualBpm
            val phase = if (plan.config.beatBpm > 0f) plan.config.beatPhase else plan.config.manualPhase
            val grid = BeatGrid(bpm.toDouble(), phase.toDouble(), 60.0 / bpm, 0.0, 0.0, 1.0)
            for (seg in plan.timeline.segments) {
                events.add(SfxEvent(grid.snap(seg.start), Sfx.IMPACT))
            }
            if (plan.config.visualStyle == VisualStyleKind.PROMO_BEAT) {
                for (beat in grid.beatsIn(plan.totalDur)) {
                    events.add(SfxEvent(beat, Sfx.TICK))
                }
            }
        }
        return events
    }

    private fun addPad(out: FloatArray, mood: MusicMood = MusicMood.DOCUMENTARY) {
        // Am - F - C - G, slow crossfading sine triads, very soft.
        val chords = when (mood) {
            MusicMood.EPIC -> listOf(
                listOf(110.0, 164.81, 220.0), listOf(98.0, 146.83, 196.0),
                listOf(130.81, 196.0, 261.63), listOf(87.31, 130.81, 174.61))
            MusicMood.CALM -> listOf(
                listOf(261.63, 329.63, 392.0), listOf(220.0, 261.63, 329.63),
                listOf(174.61, 220.0, 261.63), listOf(196.0, 246.94, 293.66))
            MusicMood.TECH -> listOf(
                listOf(220.0, 277.18, 329.63), listOf(196.0, 246.94, 293.66),
                listOf(174.61, 220.0, 277.18), listOf(164.81, 207.65, 246.94))
            MusicMood.STORY -> listOf(
                listOf(196.0, 246.94, 293.66), listOf(174.61, 220.0, 261.63),
                listOf(220.0, 261.63, 329.63), listOf(146.83, 220.0, 293.66))
            else -> listOf(
                listOf(220.0, 261.63, 329.63), listOf(174.61, 220.0, 261.63),
                listOf(261.63, 329.63, 392.0), listOf(196.0, 246.94, 293.66))
        }
        val chordDur = when (mood) { MusicMood.EPIC -> 2.6; MusicMood.TECH -> 2.0; MusicMood.CALM -> 5.0; else -> 4.0 }
        val gain = when (mood) { MusicMood.EPIC -> 0.07f; MusicMood.CALM -> 0.035f; else -> 0.045f }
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

    private fun addWhoosh(out: FloatArray, atSec: Double, gainScale: Float = 1.0f) {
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
            out[idx] += lp * env * 0.16f * gainScale
        }
    }

    private fun addStampThump(out: FloatArray, atSec: Double, gainScale: Float = 1.0f) {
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
            out[idx] += (body + slap) * env * gainScale
        }
    }

    private fun addTick(out: FloatArray, atSec: Double, gainScale: Float = 1.0f) {
        val dur = 0.05
        val start = (atSec * SAMPLE_RATE).toInt()
        val len = (dur * SAMPLE_RATE).toInt()
        for (i in 0 until len) {
            val idx = start + i
            if (idx !in out.indices) continue
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 90).toFloat()
            out[idx] += sin(2 * PI * 1900.0 * t).toFloat() * env * 0.08f * gainScale
        }
    }

    private fun addChime(out: FloatArray, atSec: Double, gainScale: Float = 1.0f) {
        val notes = listOf(523.25, 659.25, 783.99)
        for ((n, freq) in notes.withIndex()) {
            val start = ((atSec + n * 0.16) * SAMPLE_RATE).toInt()
            val len = (1.1 * SAMPLE_RATE).toInt()
            for (i in 0 until len) {
                val idx = start + i
                if (idx !in out.indices) continue
                val t = i.toDouble() / SAMPLE_RATE
                val env = exp(-t * 3.2).toFloat()
                out[idx] += sin(2 * PI * freq * t).toFloat() * env * 0.10f * gainScale
            }
        }
    }

    private fun addRiser(out: FloatArray, atSec: Double, gainScale: Float) {
        val start = (atSec * SAMPLE_RATE).toInt(); val len = (0.9 * SAMPLE_RATE).toInt()
        for (i in 0 until len) { val idx = start + i; if (idx !in out.indices) continue
            val p = i.toDouble() / len; val f = 180.0 + 720.0 * p * p
            out[idx] += (sin(2 * PI * f * i / SAMPLE_RATE) * 0.05 * p * gainScale).toFloat() }
    }
    private fun addImpact(out: FloatArray, atSec: Double, gainScale: Float) {
        val start = (atSec * SAMPLE_RATE).toInt(); val len = (0.55 * SAMPLE_RATE).toInt()
        val rnd = Random(4242)
        for (i in 0 until len) { val idx = start + i; if (idx !in out.indices) continue
            val t = i.toDouble() / SAMPLE_RATE; val env = exp(-t * 9).toFloat()
            out[idx] += ((sin(2 * PI * 52.0 * t) * 0.42 + (rnd.nextFloat() * 2 - 1) * 0.08 * exp(-t * 30)) * env * gainScale).toFloat() }
    }
    private fun addTypewriter(out: FloatArray, atSec: Double, gainScale: Float) {
        for (k in 0 until 7) {
            val start = ((atSec + k * 0.11) * SAMPLE_RATE).toInt(); val len = (0.035 * SAMPLE_RATE).toInt()
            val rnd = Random(100 + k)
            for (i in 0 until len) { val idx = start + i; if (idx !in out.indices) continue
                val t = i.toDouble() / SAMPLE_RATE
                out[idx] += ((rnd.nextFloat() * 2 - 1) * exp(-t * 120) * 0.10 * gainScale).toFloat() }
        }
    }
    private fun addShutter(out: FloatArray, atSec: Double, gainScale: Float) {
        for ((off, amp) in listOf(0.0 to 0.16f, 0.09 to 0.11f)) {
            val start = ((atSec + off) * SAMPLE_RATE).toInt(); val len = (0.03 * SAMPLE_RATE).toInt()
            val rnd = Random(99)
            for (i in 0 until len) { val idx = start + i; if (idx !in out.indices) continue
                val t = i.toDouble() / SAMPLE_RATE
                out[idx] += ((rnd.nextFloat() * 2 - 1) * exp(-t * 150) * amp * gainScale).toFloat() }
        }
    }
    private fun addPage(out: FloatArray, atSec: Double, gainScale: Float) {
        val start = (atSec * SAMPLE_RATE).toInt(); val len = (0.45 * SAMPLE_RATE).toInt()
        val rnd = Random(31337); var lp = 0f
        for (i in 0 until len) { val idx = start + i; if (idx !in out.indices) continue
            val p = i.toFloat() / len; lp += 0.22f * ((rnd.nextFloat() * 2 - 1) - lp)
            out[idx] += lp * sin(PI * p).toFloat() * 0.13f * gainScale }
    }
    private fun addPop(out: FloatArray, atSec: Double, gainScale: Float) {
        val start = (atSec * SAMPLE_RATE).toInt(); val len = (0.16 * SAMPLE_RATE).toInt()
        for (i in 0 until len) { val idx = start + i; if (idx !in out.indices) continue
            val t = i.toDouble() / SAMPLE_RATE; val f = 520.0 + 500.0 * t / 0.16
            out[idx] += (sin(2 * PI * f * t) * exp(-t * 22) * 0.14 * gainScale).toFloat() }
    }
}
