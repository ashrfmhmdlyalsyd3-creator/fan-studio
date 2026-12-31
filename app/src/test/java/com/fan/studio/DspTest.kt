package com.fan.studio

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.*
import kotlin.random.Random

class DspTest {
    private fun tone(hz: Float, seconds: Float = 1.5f, level: Float = 0.3f) =
        FloatArray((seconds * RATE).toInt()) { (sin(2 * PI * hz * it / RATE) * level).toFloat() }

    private fun rms(x: FloatArray, from: Int = 0, to: Int = x.size): Float {
        var s = 0.0
        for (i in from until to) s += (x[i] * x[i]).toDouble()
        return sqrt(s / (to - from)).toFloat()
    }

    private fun hz(x: FloatArray) = Voice.pitch(x).filter { it > 0 }.sorted().let { it[it.size / 2] }

    @Test fun detectsPitch() = assertEquals(220f, hz(tone(220f)), 1.5f)

    @Test fun autotuneMovesToNearestNote() {
        // 228 Hz is between A3 (220) and A#3; in C major it must land on A3.
        assertEquals(220f, hz(Voice.autotune(tone(228f), 0, SCALES[1].second, 1f)), 2.5f)
    }

    @Test fun denoiseLowersNoiseAndKeepsTone() {
        val random = Random(1)
        val x = FloatArray(RATE * 3) {
            (random.nextFloat() - 0.5f) * 0.02f + if (it > RATE) (sin(2 * PI * 440 * it / RATE) * 0.3).toFloat() else 0f
        }
        val y = Dsp.denoise(x, 0.8f)
        assertTrue("noise", rms(y, 2000, RATE - 4000) < rms(x, 2000, RATE - 4000) * 0.35f)
        assertEquals(rms(x, RATE * 2, RATE * 3 - 4000), rms(y, RATE * 2, RATE * 3 - 4000), 0.03f)
    }

    @Test fun limiterHoldsCeiling() {
        val y = Dsp.limit(Audio(tone(100f, level = 2f)), -1f)
        assertTrue(y.peak() <= db(-1f) + 1e-4f)
        assertTrue(y.peak() > 0.8f)
    }

    @Test fun masterReachesTargetLoudness() {
        val random = Random(2)
        val x = FloatArray(RATE * 4) { (random.nextFloat() - 0.5f) * 0.1f }
        val y = Master.run(Audio(x, x.copyOf()), MASTERS[0])
        assertEquals(-14f, Dsp.loudness(y), 1.5f)
        assertTrue(y.peak() <= db(-1f) + 1e-4f)
    }

    @Test fun pitchAndSpeedAreIndependent() {
        val up = Voice.pitchAndSpeed(tone(220f), 12f, 1f)
        assertEquals(440f, hz(up), 5f)
        assertEquals(RATE * 1.5f, up.size.toFloat(), 300f)
        val fast = Voice.pitchAndSpeed(tone(220f), 0f, 1.5f)
        assertEquals(220f, hz(fast), 3f)
        assertEquals(RATE * 1f, fast.size.toFloat(), 300f)
    }

    @Test fun everyEffectAndBeatIsClean() {
        val s = Settings().apply {
            vocalPreset(); tune = 0.7f; bass = 3f; delay = 0.3f; chorus = 0.3f; flanger = 0.3f
        }
        val out = Mixer.process(Audio(tone(200f)), s)
        assertTrue(out.peak() > 0.05f && out.peak().isFinite())
        for (p in PATTERNS) {
            val beat = Beats.render(List(INSTRUMENTS.size) { p.hits[it] ?: ".".repeat(p.steps) }, p.bpm, 2, 0)
            assertTrue(p.name, beat.peak() > 0.2f && beat.peak() < 1f)
        }
    }

    @Test fun wavRoundTrip() {
        val file = File.createTempFile("fan", ".wav")
        Wav.write(file, Audio(tone(300f, 0.1f), tone(500f, 0.1f)))
        val back = Wav.read(file)
        assertEquals(4800, back.size)
        assertEquals(tone(500f, 0.1f)[100], back.right[100], 1e-6f)
    }

    @Test fun smartMixPutsVoiceAboveMusic() {
        val voice = Audio(tone(400f, level = 0.02f))
        val music = Audio(tone(200f, level = 0.8f))
        val gains = SmartMix.gains(listOf(voice, music), listOf(true, false))
        assertTrue(gains[0] > 1f && gains[1] < 1f)
    }

    @Test fun separationTakesCentreAndLeavesSides() {
        val centre = tone(440f, level = 0.2f)
        val side = tone(1500f, level = 0.2f)
        val (voice, music) = Edit.separate(Audio(FloatArray(centre.size) { centre[it] + side[it] }, centre.copyOf()))
        assertEquals(440f, hz(voice.left), 6f)
        assertTrue(rms(music.left) > rms(side) * 0.8f)
        assertTrue(rms(music.right) < rms(centre) * 0.5f)
    }

    @Test fun splitAndColoursAndInstruments() {
        val (a, b) = Edit.split(Audio(tone(200f)), 0.5f)
        assertEquals(RATE / 2, a.size)
        assertEquals(RATE, b.size)
        for (i in COLORS_FX.indices) assertTrue(colorFx(tone(300f), i).all { it.isFinite() })
        for (i in 13..15) assertTrue(Beats.sound(i, 2, 0).any { kotlin.math.abs(it) > 0.05f })
        assertTrue(Edit.performance(listOf(Triple(0f, 13, 0), Triple(0.5f, 0, 0)), 0).peak() > 0.1f)
    }

    /** A voice-like tone: harmonics, vibrato, and an optional pitch given over time. */
    private fun sung(seconds: Float, hz: (Float) -> Float): FloatArray {
        var phase = 0.0
        return FloatArray((seconds * RATE).toInt()) { i ->
            val t = i / RATE.toFloat()
            phase += 2 * PI * hz(t) * (1 + 0.006 * sin(2 * PI * 5.5 * t)) / RATE
            var v = 0.0
            for (h in 1..12) v += sin(h * phase) / h
            (v * 0.15).toFloat()
        }
    }

    private fun cents(a: Float, b: Float) = 1200 * log2(a / b)

    @Test fun autotuneFixesAWholeOffKeyPhrase() {
        // C D E G sung 35-45 cents off.
        val wanted = floatArrayOf(261.63f, 293.66f, 329.63f, 392.00f)
        val off = floatArrayOf(40f, -35f, 45f, -40f)
        val x = sung(4f) { t -> val n = minOf(3, t.toInt()); wanted[n] * 2f.pow(off[n] / 1200f) }
        for (strength in floatArrayOf(0.7f, 1f)) {
            val y = Voice.autotune(x, 0, SCALES[1].second, strength)
            for (n in 0 until 4) {
                val part = y.copyOfRange(n * RATE + RATE / 4, n * RATE + RATE * 3 / 4)
                val error = abs(cents(hz(part), wanted[n]))
                println("      strength $strength note $n: ${abs(off[n])} -> $error cents")
                assertTrue("note $n strength $strength error $error", error < 12f)
            }
            // No clicks or dropouts.
            assertEquals(rms(x), rms(y), rms(x) * 0.25f)
            var jump = 0f
            for (i in 1 until y.size) jump = maxOf(jump, abs(y[i] - y[i - 1]))
            var before = 0f
            for (i in 1 until x.size) before = maxOf(before, abs(x[i] - x[i - 1]))
            assertTrue("click $jump vs $before", jump < before * 1.6f)
        }
    }

    @Test fun detectsTheKey() {
        // A phrase in E minor (E F# G A B C D E), centred on E and B.
        val line = floatArrayOf(329.63f, 369.99f, 392f, 493.88f, 440f, 392f, 523.25f, 493.88f, 293.66f, 329.63f, 493.88f, 329.63f)
        val x = sung(6f) { t -> line[minOf(line.size - 1, (t * 2).toInt())] }
        val (key, scale) = Voice.detectKey(listOf(x))!!
        println("      detected ${KEYS[key]} ${SCALES[scale].first}")
        assertTrue("$key $scale", (key == 4 && scale == 2) || (key == 7 && scale == 1))
    }

    @Test fun studioChainRaisesAQuietNoisyTake() {
        val random = Random(5)
        val voice = sung(3f) { 220f }
        // A quiet phone recording: -40 dB voice with room hiss, silent for the first second.
        val x = FloatArray(RATE * 4) { (random.nextFloat() - 0.5f) * 0.001f + if (it >= RATE) voice[it - RATE] * 0.05f else 0f }
        val s = Settings().apply { vocalPreset() }
        val y = Mixer.process(Audio(x), s)
        val loud = Dsp.loudness(y)
        val gap = rms(y.left, RATE / 4, RATE * 3 / 4)
        val body = rms(y.left, RATE * 2, RATE * 3)
        println("      loudness ${Dsp.loudness(Audio(x))} -> $loud, voice/noise ${toDb(rms(x, RATE * 2, RATE * 3) / rms(x, RATE / 4, RATE * 3 / 4))} -> ${toDb(body / gap)} dB")
        assertTrue("loudness $loud", loud > -22f && loud < -10f)
        assertTrue(toDb(body / gap) > 33f)
    }

    @Test fun musicStepsBackForTheVoice() {
        val music = Audio(tone(2000f, 2f, 0.3f))
        val voice = Audio(FloatArray(RATE * 2) { if (it < RATE) (sin(2 * PI * 300 * it / RATE) * 0.3).toFloat() else 0f })
        val mix = Mixer.mix(listOf(Layer(voice, 0f, 0f, 0, true), Layer(music, 1f, 0f, 0, false, 0.7f)))
        // The voice itself is at gain 0, so nothing ducks.
        assertEquals(rms(music.left), rms(mix.left), 0.01f)
        val ducked = Mixer.mix(listOf(Layer(voice, 1f, 0f, 0, true), Layer(music, 1f, 0f, 0, false, 0.7f)))
        val alone = FloatArray(RATE * 2) { ducked.left[it] - voice.left[it] }
        assertTrue(rms(alone, RATE / 4, RATE * 3 / 4) < rms(alone, RATE * 7 / 4, RATE * 2) * 0.8f)
    }

    /** Share of the signal that is not a harmonic of [f0]: roughness and clicks land here. */
    private fun dirt(x: FloatArray, f0: Float): Float {
        val from = RATE / 2
        val n = RATE
        var total = 0.0
        for (i in from until from + n) total += (x[i] * x[i]).toDouble()
        var clean = 0.0
        for (h in 1..12) {
            var c = 0.0
            var s = 0.0
            for (i in from until from + n) {
                val w = 2 * PI * f0 * h * i / RATE
                c += x[i] * cos(w); s += x[i] * sin(w)
            }
            clean += 2 * (c * c + s * s) / n
        }
        return (10 * log10(maxOf(total - clean, 1e-12) / total)).toFloat()
    }

    @Test fun naturalAutotuneStaysSmooth() {
        for (off in floatArrayOf(0f, 30f, -30f)) {
            val start = 220f * 2f.pow(off / 1200f)
            val x = FloatArray(RATE * 2) { i -> var v = 0.0; for (h in 1..12) v += sin(2 * PI * start * h * i / RATE) / h; (v * 0.15).toFloat() }
            val y = Voice.autotune(x, 0, SCALES[0].second, 0.45f)
            val got = hz(y.copyOfRange(RATE / 2, RATE * 3 / 2))
            val expected = start * 2f.pow((hz(y) .let { 1200 * log2(it / start) }) / 1200f)
            val noise = dirt(y, expected)
            println("      $off cents off -> ${cents(got, 220f)} cents, roughness $noise dB")
            assertTrue("rough $noise", noise < -25f)
            assertTrue(abs(cents(got, 220f)) <= abs(off) * 0.35f + 4f)
        }
    }

    @Test fun processedVoiceNeverClips() {
        val loud = sung(3f) { 220f }.let { x -> FloatArray(x.size) { x[it] * 3f } }
        val y = Mixer.process(Audio(loud), Settings().apply { vocalPreset(); bass = 9f; presence = 9f })
        assertTrue("peak ${y.peak()}", y.peak() <= db(-1f) + 1e-4f)
    }

    @Test fun everyWorldMixIsCleanAndKeepsAutotune() {
        val voice = Audio(sung(2f) { 233f })
        for (mix in MIXES) {
            val s = Settings().apply { tune = 1f; scale = 1; key = 2 }
            s.applyMix(mix)
            assertTrue(mix.name, s.tune == 1f && s.scale == 1 && s.key == 2)
            val y = Mixer.process(voice, s)
            assertTrue(mix.name, y.peak() > 0.1f && y.peak() <= db(-1f) + 1e-4f)
        }
    }
}
