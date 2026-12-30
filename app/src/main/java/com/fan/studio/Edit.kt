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
    VoiceStyle("راب وتراب") { vocalPreset(); compress = 0.75f; reverb = 0.08f; presence = 4f; bass = 2f; tune = 0.6f; scale = 0; color = 4 },
    VoiceStyle("طربي") { vocalPreset(); reverb = 0.3f; room = 0.7f; delay = 0.12f; delayTime = 0.28f; treble = 1f; color = 0 },
    VoiceStyle("صدى") { vocalPreset(); delay = 0.45f; delayTime = 0.35f; color = 0 },
    VoiceStyle("أوتوتون قوي") { vocalPreset(); tune = 1f; scale = 0; color = 0 },
    VoiceStyle("كورال") { vocalPreset(); chorus = 0.7f; reverb = 0.3f; color = 5 },
)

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
