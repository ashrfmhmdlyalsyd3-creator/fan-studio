package com.fan.studio

import kotlin.math.*

/** Set on the phone to the native network; stays null in plain JVM tests. */
object Neural {
    var engine: ((FloatArray) -> FloatArray)? = null
}

/** The "studio room" stages: everything a phone recording in an ordinary closed room usually lacks. */
object Studio {
    private const val N = 1024
    private const val HOP = 256
    private val window = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }

    /** Brings a recording to a known working level, so every later threshold means the same on every phone. */
    fun level(x: FloatArray, target: Float = -19f): FloatArray {
        val now = Dsp.loudness(Audio(x))
        if (now <= -69f) return x
        val gain = db((target - now).coerceIn(-18f, 40f))
        return FloatArray(x.size) { x[it] * gain }
    }

    /** Neural noise removal blended with the original; the classic spectral method is the fallback. */
    fun denoise(x: FloatArray, amount: Float): FloatArray {
        if (amount <= 0f) return x
        return quiet(remove(x, amount), amount)
    }

    /** Gentle downward expander: what stays far below the singing (hiss, breathing room) sinks further. */
    private fun quiet(x: FloatArray, amount: Float): FloatArray {
        val up = exp(-1f / (0.003f * RATE))
        val down = exp(-1f / (0.15f * RATE))
        val threshold = db(-42f)
        var level = 0f
        return FloatArray(x.size) { i ->
            // Look 5 ms ahead so the start of a word is not clipped.
            val v = abs(x[minOf(i + RATE / 200, x.size - 1)])
            val c = if (v > level) up else down
            level = c * level + (1 - c) * v
            val gain = if (level >= threshold) 1f else (level / threshold).pow(amount * 1.5f).coerceAtLeast(db(-18f))
            x[i] * gain
        }
    }

    private fun remove(x: FloatArray, amount: Float): FloatArray {
        val engine = Neural.engine ?: return Dsp.denoise(x, amount)
        val clean = engine(x)
        // Keep a little of the original: the network was trained on speech and can thin out singing.
        val wet = (0.4f + 0.55f * amount).coerceAtMost(0.95f)
        return FloatArray(x.size) { x[it] * (1 - wet) + clean[it] * wet }
    }

    private fun stft(x: FloatArray, frame: (re: FloatArray, im: FloatArray) -> Unit): FloatArray {
        val out = FloatArray(x.size)
        val re = FloatArray(N)
        val im = FloatArray(N)
        var start = -N + HOP
        while (start < x.size) {
            for (i in 0 until N) {
                val at = start + i
                re[i] = if (at in x.indices) x[at] * window[i] else 0f
                im[i] = 0f
            }
            fft(re, im, false)
            frame(re, im)
            fft(re, im, true)
            for (i in 0 until N) {
                val at = start + i
                if (at in out.indices) out[at] += re[i] * window[i] / 1.5f
            }
            start += HOP
        }
        return out
    }

    /** Reduces the room's own ringing: estimates what is left over from about 40 ms ago and turns it down. */
    fun deRoom(x: FloatArray, amount: Float): FloatArray {
        if (amount <= 0f || x.size < N) return x
        val bins = N / 2 + 1
        val history = Array(8) { FloatArray(bins) }
        val smooth = FloatArray(bins)
        val last = FloatArray(bins) { 1f }
        val floor = db(-11f * amount)
        var frame = 0
        return stft(x) { re, im ->
            val old = history[frame % history.size]
            for (k in 0 until bins) {
                val power = re[k] * re[k] + im[k] * im[k]
                val late = 0.5f * old[k]
                var gain = maxOf(floor, 1f - amount * late / maxOf(power, 1e-12f))
                gain = if (gain > last[k]) gain else 0.5f * (last[k] + gain)
                last[k] = gain
                smooth[k] = 0.7f * smooth[k] + 0.3f * power
                old[k] = smooth[k]
                re[k] *= gain
                im[k] *= gain
                if (k in 1 until N / 2) {
                    re[N - k] = re[k]
                    im[N - k] = -im[k]
                }
            }
            frame++
        }
    }

    private val BANDS = floatArrayOf(150f, 300f, 600f, 1200f, 2400f, 4800f, 9600f)
    /** Typical balance of a finished vocal, as level per hertz in each band (dB). */
    private val TARGET = floatArrayOf(-1f, 1f, 0f, -6f, -11f, -17f, -24f)

    private fun bandLevels(x: FloatArray): FloatArray? {
        val size = 4096
        val sum = DoubleArray(BANDS.size)
        val re = FloatArray(size)
        val im = FloatArray(size)
        var used = 0
        var start = 0
        while (start + size <= x.size) {
            var energy = 0f
            for (i in 0 until size) energy += x[start + i] * x[start + i]
            if (energy / size > 1e-4f) {
                for (i in 0 until size) {
                    re[i] = x[start + i] * (0.5 - 0.5 * cos(2 * PI * i / size)).toFloat()
                    im[i] = 0f
                }
                fft(re, im, false)
                for (b in BANDS.indices) {
                    val lo = (BANDS[b] / 1.414f * size / RATE).toInt()
                    val hi = (BANDS[b] * 1.414f * size / RATE).toInt()
                    var p = 0.0
                    for (k in lo until hi) p += (re[k] * re[k] + im[k] * im[k]).toDouble()
                    sum[b] += p / maxOf(1, hi - lo)
                }
                used++
            }
            start += size
        }
        if (used < 3) return null
        return FloatArray(BANDS.size) { (10 * log10(maxOf(sum[it] / used, 1e-12))).toFloat() }
    }

    /** Gentle corrective EQ toward the balance above: less boxiness, more clarity, as the take needs it. */
    fun autoEq(x: FloatArray, amount: Float): FloatArray {
        if (amount <= 0f) return x
        val levels = bandLevels(x) ?: return x
        val mean = (1..4).map { levels[it] - TARGET[it] }.average().toFloat()
        var y = x
        for (b in BANDS.indices) {
            val gain = ((TARGET[b] - (levels[b] - mean)) * 0.4f * amount).coerceIn(-5f, 4f)
            if (abs(gain) > 0.5f) y = Biquad.peak(BANDS[b], gain, 1f).run(y)
        }
        return y
    }

    /** Vocal rider: evens out phrases sung nearer to or farther from the microphone. */
    fun ride(x: FloatArray, amount: Float): FloatArray {
        val block = RATE / 10
        if (amount <= 0f || x.size < block * 4) return x
        val levels = FloatArray(x.size / block) { n ->
            var sum = 0f
            for (i in n * block until (n + 1) * block) sum += x[i] * x[i]
            sqrt(sum / block)
        }
        val loud = levels.filter { it > 0.01f }.sorted()
        if (loud.size < 4) return x
        val middle = loud[loud.size / 2]
        var held = 1f
        val gains = FloatArray(levels.size) { n ->
            if (levels[n] > middle * 0.2f) held = (middle / levels[n]).pow(0.6f * amount).coerceIn(0.5f, 2f)
            held
        }
        return FloatArray(x.size) { i ->
            val p = (i.toFloat() / block - 0.5f).coerceIn(0f, gains.size - 1f)
            val n = p.toInt()
            val f = p - n
            x[i] * (gains[n] * (1 - f) + gains[minOf(n + 1, gains.size - 1)] * f)
        }
    }

    /** Soft tube-like saturation for body and density. */
    fun warmth(x: FloatArray, amount: Float): FloatArray {
        if (amount <= 0f) return x
        val mix = 0.6f * amount
        return FloatArray(x.size) { x[it] * (1 - mix) + tanh(x[it] * 2.5f) / 2.3f * mix }
    }

    /** Makes room for the singer: while the voice is heard, the music dips a little, mostly in the voice's range. */
    fun duck(music: Audio, voice: FloatArray, offset: Int, amount: Float): Audio {
        if (amount <= 0f) return music
        val up = exp(-1f / (0.02f * RATE))
        val down = exp(-1f / (0.3f * RATE))
        var level = 0f
        val active = FloatArray(music.size) { i ->
            val v = voice.getOrElse(i + offset) { 0f }
            val x = abs(v)
            val c = if (x > level) up else down
            level = c * level + (1 - c) * x
            (level / 0.08f).coerceAtMost(1f) * amount
        }
        return music.map { x ->
            val band = Biquad.lowPass(4500f).run(Biquad.highPass(900f).run(x))
            FloatArray(x.size) { (x[it] - band[it] * active[it] * 0.35f) * (1 - active[it] * 0.18f) }
        }
    }
}
