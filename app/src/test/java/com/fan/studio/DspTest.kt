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
}
