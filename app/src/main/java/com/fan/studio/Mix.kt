package com.fan.studio

/** Per-track processing. Every value is stored in the project; recordings are never overwritten. */
class Settings {
    var denoise = 0f
    var lowCut = false
    var tune = 0f
    var key = 0
    var scale = 1
    var bass = 0f
    var lowMid = 0f
    var presence = 0f
    var treble = 0f
    var compress = 0f
    var deEss = 0f
    var reverb = 0f
    var room = 0.5f
    var delay = 0f
    var delayTime = 0.3f
    var chorus = 0f
    var flanger = 0f
    var semitones = 0f
    var speed = 1f
    var color = 0
    /** Match the working level before processing. */
    var level = false
    var deRoom = 0f
    var autoEq = 0f
    var ride = 0f
    var warmth = 0f
    /** For music tracks: how much to step back while the voice sings. */
    var duck = 0f

    fun vocalPreset() {
        level = true; denoise = 0.35f; lowCut = true; deRoom = 0.25f; autoEq = 0.45f; ride = 0.5f
        lowMid = -1.5f; presence = 1.5f; treble = 1.5f; compress = 0.35f; deEss = 0.4f; warmth = 0f
        reverb = 0.12f; room = 0.4f
        // Natural correction: to the nearest semitone only, slow enough to keep slides and vibrato.
        tune = 0.45f; scale = 0
    }
}

class Layer(val audio: Audio, val gain: Float, val pan: Float, val offset: Int, val vocal: Boolean = false, val duck: Float = 0f)

object Mixer {
    fun process(input: Audio, s: Settings): Audio {
        var a = input.map { x ->
            var y = if (s.level) Studio.level(x) else x
            y = Studio.denoise(y, s.denoise)
            if (s.lowCut) y = Biquad.highPass(85f).run(Biquad.highPass(85f).run(y))
            y = Studio.deRoom(y, s.deRoom)
            if (s.tune > 0) y = Voice.autotune(y, s.key, SCALES[s.scale].second, s.tune)
            if (s.semitones != 0f || s.speed != 1f) y = Voice.pitchAndSpeed(y, s.semitones, s.speed)
            y = Studio.autoEq(y, s.autoEq)
            if (s.bass != 0f) y = Biquad.shelf(120f, s.bass, false).run(y)
            if (s.lowMid != 0f) y = Biquad.peak(350f, s.lowMid).run(y)
            if (s.presence != 0f) y = Biquad.peak(3500f, s.presence, 0.8f).run(y)
            if (s.treble != 0f) y = Biquad.shelf(9000f, s.treble, true).run(y)
            colorFx(Studio.ride(Dsp.deEss(y, s.deEss), s.ride), s.color)
        }
        // Studio chains compress twice: a fast stage for peaks, then a slower one for body.
        if (s.level && s.compress > 0) a = Dsp.compress(a, -12f, 4f, 0.001f, 0.06f, 1.5f)
        if (s.compress > 0) a = Dsp.compress(a, -12f - 18f * s.compress, 2f + 4f * s.compress, makeup = 8f * s.compress)
        a = a.map { x -> Studio.warmth(x, s.warmth) }.map { x ->
            var y = Dsp.modulate(x, s.chorus, 0.018f, 0.004f, 0.8f, 0f)
            y = Dsp.modulate(y, s.flanger, 0.003f, 0.002f, 0.25f, 0.5f)
            Dsp.delay(y, s.delayTime, s.delay)
        }
        val out = Dsp.reverb(a, s.reverb, s.room)
        // Never hand a clipping signal to the speaker.
        return if (out.peak() > db(-1f)) Dsp.limit(out, -1f) else out
    }

    fun mix(layers: List<Layer>): Audio {
        val length = layers.maxOfOrNull { it.offset + it.audio.size } ?: 0
        val l = FloatArray(length)
        val r = FloatArray(length)
        // The sum of all singing drives the music's ducking.
        val singing = FloatArray(if (layers.any { it.duck > 0 }) length else 0)
        if (singing.isNotEmpty()) for (layer in layers) if (layer.vocal) for (i in 0 until layer.audio.size) {
            val at = i + layer.offset
            if (at in singing.indices) singing[at] += layer.audio.left[i] * layer.gain
        }
        for (layer in layers) {
            val audio = if (layer.vocal || singing.isEmpty()) layer.audio else Studio.duck(layer.audio, singing, layer.offset, layer.duck)
            val gl = layer.gain * minOf(1f, 1f - layer.pan)
            val gr = layer.gain * minOf(1f, 1f + layer.pan)
            for (i in 0 until audio.size) {
                val at = i + layer.offset
                if (at < 0 || at >= length) continue
                l[at] += audio.left[i] * gl
                r[at] += audio.right[i] * gr
            }
        }
        return Audio(l, r)
    }
}

class MasterPreset(val name: String, val lufs: Float, val bass: Float, val treble: Float, val ratio: Float, val width: Float)

val MASTERS = listOf(
    MasterPreset("متوازن (يوتيوب وسبوتيفاي)", -14f, 1f, 1f, 2f, 1.05f),
    MasterPreset("قوي (راب وتراب)", -9f, 3f, 1.5f, 3f, 1.1f),
    MasterPreset("بيس عميق", -11f, 4.5f, 0.5f, 2.5f, 1.05f),
    MasterPreset("طربي دافئ", -13f, 1.5f, 0f, 1.8f, 1.15f),
    MasterPreset("واضح ولامع", -12f, 0f, 3f, 2f, 1.15f),
)

object Master {
    fun run(mix: Audio, p: MasterPreset): Audio {
        var a = mix.map { x ->
            var y = Biquad.highPass(28f).run(x)
            y = Biquad.shelf(100f, p.bass, false).run(y)
            y = Biquad.peak(300f, -1f, 0.8f).run(y)
            Biquad.shelf(10000f, p.treble, true).run(y)
        }
        // Start the dynamics stage from a known level.
        fun gain(x: Audio, value: Float) = x.map { c -> FloatArray(c.size) { c[it] * value } }
        if (a.peak() > 0f) a = gain(a, db(-6f) / a.peak())
        a = Dsp.compress(a, -18f, p.ratio, 0.03f, 0.2f)
        if (!a.mono) {
            val l = FloatArray(a.size)
            val r = FloatArray(a.size)
            for (i in 0 until a.size) {
                val mid = (a.left[i] + a.right[i]) / 2
                val side = (a.left[i] - a.right[i]) / 2 * p.width
                l[i] = mid + side
                r[i] = mid - side
            }
            a = Audio(l, r)
        }
        val boost = (p.lufs - Dsp.loudness(a)).coerceIn(-24f, 24f)
        return Dsp.limit(gain(a, db(boost)), -1f)
    }
}
