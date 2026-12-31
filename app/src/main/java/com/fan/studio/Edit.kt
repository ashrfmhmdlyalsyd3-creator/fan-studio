package com.fan.studio

import kotlin.math.*

val COLORS_FX = listOf("بدون", "مكالمة هاتف", "راديو قديم", "صوت آلي", "خشونة الراب", "مضاعفة الصوت")

/** Character effects applied to a mono channel. */
fun colorFx(x: FloatArray, id: Int): FloatArray = when (id) {
    1 -> Biquad.lowPass(3000f).run(Biquad.highPass(400f).run(x))
    2 -> Biquad.lowPass(5000f).run(Biquad.highPass(200f).run(FloatArray(x.size) { tanh(x[it] * 3f) / 2f }))
    3 -> FloatArray(x.size) { x[it] * (0.3f + 0.9f * sin(2 * PI * 55 * it / RATE).toFloat()) }
    4 -> FloatArray(x.size) { x[it] * 0.55f + tanh(x[it] * 5f) * 0.22f }
    // A second, slightly late and drifting copy, like a doubled take.
    5 -> Dsp.modulate(x, 0.7f, 0.028f, 0.0015f, 0.6f, 0f)
    else -> x
}

class VoiceStyle(val name: String, val apply: Settings.() -> Unit)

val STYLES = listOf(
    VoiceStyle("غناء صافي") { vocalPreset(); color = 0 },
    VoiceStyle("راب وتراب") { vocalPreset(); compress = 0.75f; reverb = 0.08f; presence = 4f; bass = 2f; tune = 0.75f; color = 4 },
    VoiceStyle("طربي") { vocalPreset(); reverb = 0.3f; room = 0.7f; delay = 0.12f; delayTime = 0.28f; treble = 1f; color = 0 },
    VoiceStyle("صدى") { vocalPreset(); delay = 0.45f; delayTime = 0.35f; color = 0 },
    VoiceStyle("أوتوتون قوي") { vocalPreset(); tune = 1f; color = 0 },
    VoiceStyle("كورال") { vocalPreset(); chorus = 0.7f; reverb = 0.3f; color = 5 },
)

/** Mixes in the manner of well-known kinds of record. They leave the autotune setting alone. */
val MIXES = listOf(
    VoiceStyle("استديو نقي") { vocalPreset(); reverb = 0.06f; room = 0.2f },
    VoiceStyle("بوب عالمي") { vocalPreset(); presence = 2.5f; treble = 3f; compress = 0.5f; delay = 0.08f; delayTime = 0.25f },
    VoiceStyle("هيب هوب وتراب") { vocalPreset(); compress = 0.65f; presence = 3f; treble = 2.5f; bass = 1.5f; reverb = 0.07f; delay = 0.18f; delayTime = 0.33f },
    VoiceStyle("آر أند بي ناعم") { vocalPreset(); treble = 2f; reverb = 0.22f; room = 0.55f; delay = 0.1f; delayTime = 0.35f },
    VoiceStyle("روك قوي") { vocalPreset(); compress = 0.65f; presence = 4f; warmth = 0.25f; delay = 0.1f; delayTime = 0.12f },
    VoiceStyle("أفرو بيت") { vocalPreset(); treble = 2.5f; chorus = 0.15f; delay = 0.12f; delayTime = 0.22f },
    VoiceStyle("طربي دافئ") { vocalPreset(); treble = 0.5f; warmth = 0.15f; reverb = 0.28f; room = 0.7f; delay = 0.1f; delayTime = 0.3f },
    VoiceStyle("لوفاي هادئ") { vocalPreset(); presence = -1f; treble = -5f; warmth = 0.4f; reverb = 0.18f },
)

/** Applies a mix while keeping the singer's own autotune choice. */
fun Settings.applyMix(mix: VoiceStyle) {
    val strength = tune
    val note = key
    val notes = scale
    mix.apply(this)
    tune = strength; key = note; scale = notes
}

object Edit {
    /** Cuts raw audio in two at [seconds]. */
    fun split(a: Audio, seconds: Float): Pair<Audio, Audio> {
        val at = (seconds * RATE).toInt().coerceIn(0, a.size)
        return a.map { it.copyOfRange(0, at) } to a.map { it.copyOfRange(at, it.size) }
    }

    /**
     * Approximate voice isolation for stereo songs: a singer is usually panned to the centre, so frequencies
     * that are alike in both channels are taken as the voice. Instruments in the centre come along with it.
     * Returns (voice, music).
     */
    fun separate(a: Audio): Pair<Audio, Audio> {
        require(!a.mono) { "العزل يحتاج ملفًا بصوت ستيريو" }
        val n = 4096
        val hop = n / 4
        val window = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / n)).toFloat() }
        val voice = FloatArray(a.size)
        val lr = FloatArray(n)
        val li = FloatArray(n)
        val rr = FloatArray(n)
        val ri = FloatArray(n)
        var start = -n + hop
        while (start < a.size) {
            for (i in 0 until n) {
                val at = start + i
                lr[i] = if (at in 0 until a.size) a.left[at] * window[i] else 0f
                rr[i] = if (at in 0 until a.size) a.right[at] * window[i] else 0f
                li[i] = 0f
                ri[i] = 0f
            }
            fft(lr, li, false)
            fft(rr, ri, false)
            for (k in 0..n / 2) {
                val hz = k * RATE / n.toFloat()
                val both = lr[k] * lr[k] + li[k] * li[k] + rr[k] * rr[k] + ri[k] * ri[k]
                var alike = 0f
                if (both > 1e-12f && hz in 120f..9000f) alike = (2 * (lr[k] * rr[k] + li[k] * ri[k]) / both).coerceIn(0f, 1f)
                val mask = alike.pow(4)
                lr[k] = (lr[k] + rr[k]) / 2 * mask
                li[k] = (li[k] + ri[k]) / 2 * mask
                if (k in 1 until n / 2) {
                    lr[n - k] = lr[k]
                    li[n - k] = -li[k]
                }
            }
            fft(lr, li, true)
            for (i in 0 until n) {
                val at = start + i
                if (at in 0 until a.size) voice[at] += lr[i] * window[i] / 1.5f
            }
            start += hop
        }
        val music = Audio(FloatArray(a.size) { a.left[it] - voice[it] }, FloatArray(a.size) { a.right[it] - voice[it] })
        return Audio(voice) to music
    }

    /** Places notes played live: (time in seconds, instrument, note). */
    fun performance(notes: List<Triple<Float, Int, Int>>, key: Int): Audio {
        val cache = HashMap<Int, FloatArray>()
        val sounds = notes.map { cache.getOrPut(it.second * 100 + it.third) { Beats.sound(it.second, it.third, key) } }
        val length = notes.indices.maxOfOrNull { (notes[it].first * RATE).toInt() + sounds[it].size } ?: 0
        val out = FloatArray(length)
        notes.forEachIndexed { i, note ->
            val start = (note.first * RATE).toInt()
            for (j in sounds[i].indices) out[start + j] += sounds[i][j] * 0.6f
        }
        return Dsp.limit(Audio(out), -2f)
    }
}
