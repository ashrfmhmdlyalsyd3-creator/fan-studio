package com.fan.studio

import kotlin.math.*

fun db(value: Float) = 10f.pow(value / 20f)
fun toDb(value: Float) = 20f * log10(maxOf(value, 1e-9f))

/** RBJ cookbook biquad filters. */
class Biquad private constructor(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
    private val n0 = b0 / a0
    private val n1 = b1 / a0
    private val n2 = b2 / a0
    private val d1 = a1 / a0
    private val d2 = a2 / a0
    private var z1 = 0.0
    private var z2 = 0.0

    fun next(x: Float): Float {
        val y = n0 * x + z1
        z1 = n1 * x - d1 * y + z2
        z2 = n2 * x - d2 * y
        return y.toFloat()
    }

    fun run(input: FloatArray): FloatArray {
        z1 = 0.0
        z2 = 0.0
        return FloatArray(input.size) { next(input[it]) }
    }

    companion object {
        private fun w(f: Float) = 2 * PI * f / RATE

        fun highPass(f: Float, q: Float = 0.707f): Biquad {
            val c = cos(w(f))
            val a = sin(w(f)) / (2 * q)
            return Biquad((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + a, -2 * c, 1 - a)
        }

        fun lowPass(f: Float, q: Float = 0.707f): Biquad {
            val c = cos(w(f))
            val a = sin(w(f)) / (2 * q)
            return Biquad((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + a, -2 * c, 1 - a)
        }

        fun peak(f: Float, gain: Float, q: Float = 1f): Biquad {
            val g = 10.0.pow(gain / 40.0)
            val c = cos(w(f))
            val a = sin(w(f)) / (2 * q)
            return Biquad(1 + a * g, -2 * c, 1 - a * g, 1 + a / g, -2 * c, 1 - a / g)
        }

        fun shelf(f: Float, gain: Float, high: Boolean): Biquad {
            val g = 10.0.pow(gain / 40.0)
            val c = cos(w(f)) * if (high) -1 else 1
            val s = 2 * sqrt(g) * sin(w(f)) / 2 * sqrt(2.0)
            val b0 = g * ((g + 1) - (g - 1) * c + s)
            val b1 = 2 * g * ((g - 1) - (g + 1) * c)
            val b2 = g * ((g + 1) - (g - 1) * c - s)
            val a0 = (g + 1) + (g - 1) * c + s
            val a1 = -2 * ((g - 1) + (g + 1) * c)
            val a2 = (g + 1) + (g - 1) * c - s
            return Biquad(b0, if (high) -b1 else b1, b2, a0, if (high) -a1 else a1, a2)
        }
    }
}

/** In-place radix-2 FFT. */
fun fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
    val n = re.size
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while (j and bit != 0) {
            j = j xor bit
            bit = bit shr 1
        }
        j = j or bit
        if (i < j) {
            re[i] = re[j].also { re[j] = re[i] }
            im[i] = im[j].also { im[j] = im[i] }
        }
    }
    var length = 2
    while (length <= n) {
        val angle = 2 * PI / length * if (inverse) 1 else -1
        val wr = cos(angle)
        val wi = sin(angle)
        for (start in 0 until n step length) {
            var cr = 1.0
            var ci = 0.0
            for (k in 0 until length / 2) {
                val a = start + k
                val b = a + length / 2
                val tr = (re[b] * cr - im[b] * ci).toFloat()
                val ti = (re[b] * ci + im[b] * cr).toFloat()
                re[b] = re[a] - tr
                im[b] = im[a] - ti
                re[a] += tr
                im[a] += ti
                val next = cr * wr - ci * wi
                ci = cr * wi + ci * wr
                cr = next
            }
        }
        length = length shl 1
    }
    if (inverse) for (i in 0 until n) {
        re[i] /= n
        im[i] /= n
    }
}

object Dsp {
    /**
     * Spectral noise reduction. The noise profile is learned from the quietest tenth of the recording,
     * so it needs a moment of silence somewhere. [amount] 0..1.
     */
    fun denoise(x: FloatArray, amount: Float): FloatArray {
        val n = 2048
        val hop = 512
        if (x.size < n * 4 || amount <= 0f) return x
        val window = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / n)).toFloat() }
        val frames = (x.size - n) / hop + 1
        val energy = FloatArray(frames) { f ->
            var sum = 0f
            for (i in 0 until n) sum += x[f * hop + i] * x[f * hop + i]
            sum
        }
        val quiet = (0 until frames).sortedBy { energy[it] }.take(maxOf(4, frames / 10))
        val noise = FloatArray(n / 2 + 1)
        val re = FloatArray(n)
        val im = FloatArray(n)
        fun load(start: Int) {
            for (i in 0 until n) {
                val at = start + i
                re[i] = if (at in x.indices) x[at] * window[i] else 0f
                im[i] = 0f
            }
            fft(re, im, false)
        }
        for (f in quiet) {
            load(f * hop)
            for (k in noise.indices) noise[k] += (re[k] * re[k] + im[k] * im[k]) / quiet.size
        }
        val floor = db(-6f - 24f * amount)
        val out = FloatArray(x.size)
        val previous = FloatArray(n / 2 + 1) { 1f }
        var start = -n + hop
        while (start < x.size) {
            load(start)
            for (k in 0..n / 2) {
                val power = re[k] * re[k] + im[k] * im[k]
                var gain = maxOf(floor, 1f - (1f + 2f * amount) * noise[k] / maxOf(power, 1e-12f))
                // Smoothing over time avoids "musical noise" chirps.
                gain = if (gain > previous[k]) gain else 0.6f * previous[k] + 0.4f * gain
                previous[k] = gain
                re[k] *= gain
                im[k] *= gain
                if (k in 1 until n / 2) {
                    re[n - k] = re[k]
                    im[n - k] = -im[k]
                }
            }
            fft(re, im, true)
            // Hann analysis and synthesis windows at 75% overlap sum to 1.5.
            for (i in 0 until n) {
                val at = start + i
                if (at in out.indices) out[at] += re[i] * window[i] / 1.5f
            }
            start += hop
        }
        return out
    }

    private fun follow(time: Float) = exp(-1f / (time * RATE))

    /** Feed-forward compressor, stereo linked. */
    fun compress(a: Audio, threshold: Float, ratio: Float, attack: Float = 0.008f, release: Float = 0.12f, makeup: Float = 0f): Audio {
        val l = FloatArray(a.size)
        val r = if (a.mono) l else FloatArray(a.size)
        val up = follow(attack)
        val down = follow(release)
        var level = 0f
        for (i in 0 until a.size) {
            val x = maxOf(abs(a.left[i]), abs(a.right[i]))
            val c = if (x > level) up else down
            level = c * level + (1 - c) * x
            val over = toDb(level) - threshold
            val gain = db(makeup - if (over > 0) over * (1 - 1 / ratio) else 0f)
            l[i] = a.left[i] * gain
            if (!a.mono) r[i] = a.right[i] * gain
        }
        return Audio(l, r)
    }

    /** Turns down only the sibilant band when it gets loud. */
    fun deEss(x: FloatArray, amount: Float): FloatArray {
        if (amount <= 0f) return x
        val band = Biquad.highPass(5200f).run(x)
        val env = follow(0.002f)
        val rel = follow(0.05f)
        var level = 0f
        val threshold = db(-20f - 16f * amount)
        return FloatArray(x.size) { i ->
            val s = abs(band[i])
            val c = if (s > level) env else rel
            level = c * level + (1 - c) * s
            val gain = if (level > threshold) (threshold / level).pow(amount) else 1f
            x[i] - band[i] * (1 - gain)
        }
    }

    /** Look-ahead peak limiter: output never exceeds [ceiling] dB. */
    fun limit(a: Audio, ceiling: Float): Audio {
        val top = db(ceiling)
        val ahead = RATE / 500
        val need = FloatArray(a.size) { i ->
            val p = maxOf(abs(a.left[i]), abs(a.right[i]))
            if (p > top) top / p else 1f
        }
        // Lowest gain needed within the next [ahead] samples.
        val low = FloatArray(a.size)
        val queue = IntArray(a.size)
        var head = 0
        var tail = 0
        var added = 0
        for (i in 0 until a.size) {
            while (added < a.size && added <= i + ahead) {
                while (tail > head && need[queue[tail - 1]] >= need[added]) tail--
                queue[tail++] = added++
            }
            while (queue[head] < i) head++
            low[i] = need[queue[head]]
        }
        // Average the last [ahead] values: every one of them already covers this sample, so no overshoot.
        var sum = 0.0
        val ramp = FloatArray(a.size)
        for (i in 0 until a.size) {
            sum += low[i]
            if (i > ahead) sum -= low[i - ahead - 1]
            ramp[i] = (sum / minOf(i + 1, ahead + 1)).toFloat()
        }
        val release = follow(0.08f)
        var gain = 1f
        val l = FloatArray(a.size)
        val r = if (a.mono) l else FloatArray(a.size)
        for (i in 0 until a.size) {
            gain = if (ramp[i] < gain) ramp[i] else release * gain + (1 - release) * ramp[i]
            l[i] = (a.left[i] * gain).coerceIn(-top, top)
            if (!a.mono) r[i] = (a.right[i] * gain).coerceIn(-top, top)
        }
        return Audio(l, r)
    }

    /** Freeverb (public domain design). Produces stereo. */
    fun reverb(a: Audio, mix: Float, size: Float): Audio {
        if (mix <= 0f) return a
        val length = a.size + (RATE * (0.5f + 2f * size)).toInt()
        val gap = (RATE * (0.012f + 0.028f * size)).toInt()
        fun channel(x: FloatArray, spread: Int): FloatArray {
            val wet = FloatArray(length)
            val send = Biquad.lowPass(7500f).run(Biquad.highPass(220f).run(x))
            val scale = RATE / 44100f
            for (delay in intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)) {
                val buffer = FloatArray(((delay + spread) * scale).toInt())
                var at = 0
                var store = 0f
                val feedback = 0.7f + 0.28f * size
                for (i in 0 until length) {
                    val y = buffer[at]
                    store = y * 0.75f + store * 0.25f
                    buffer[at] = (if (i >= gap && i - gap < send.size) send[i - gap] * 0.015f else 0f) + store * feedback
                    at = (at + 1) % buffer.size
                    wet[i] += y
                }
            }
            for (delay in intArrayOf(556, 441, 341, 225)) {
                val buffer = FloatArray(((delay + spread) * scale).toInt())
                var at = 0
                for (i in 0 until length) {
                    val b = buffer[at]
                    val x0 = wet[i]
                    buffer[at] = x0 + b * 0.5f
                    at = (at + 1) % buffer.size
                    wet[i] = b - x0
                }
            }
            return FloatArray(length) { i -> (if (i < x.size) x[i] * (1 - mix * 0.4f) else 0f) + wet[i] * mix * 2f }
        }
        return Audio(channel(a.left, 0), channel(a.right, 23))
    }

    fun delay(x: FloatArray, seconds: Float, mix: Float, feedback: Float = 0.35f): FloatArray {
        if (mix <= 0f) return x
        val d = maxOf(1, (seconds * RATE).toInt())
        val line = FloatArray(x.size + d * 4)
        return FloatArray(line.size) { i ->
            val dry = if (i < x.size) x[i] else 0f
            val echo = if (i >= d) line[i - d] else 0f
            line[i] = dry + echo * feedback
            dry + echo * mix
        }
    }

    /** Chorus (long delay, no feedback) and flanger (short delay with feedback) share one modulated line. */
    fun modulate(x: FloatArray, mix: Float, base: Float, depth: Float, hz: Float, feedback: Float): FloatArray {
        if (mix <= 0f) return x
        val buffer = FloatArray(4096)
        return FloatArray(x.size) { i ->
            val d = (base + depth * sin(2 * PI * hz * i / RATE)).toFloat() * RATE
            val read = (i - d + buffer.size * 2) % buffer.size
            val j = read.toInt()
            val f = read - j
            val y = buffer[j % buffer.size] * (1 - f) + buffer[(j + 1) % buffer.size] * f
            buffer[i % buffer.size] = x[i] + y * feedback
            x[i] + y * mix
        }
    }

    /** Integrated loudness in the manner of ITU-R BS.1770 (K-weighting and gating). */
    fun loudness(a: Audio): Float {
        fun weighted(x: FloatArray) = Biquad.highPass(38f, 0.5f).run(Biquad.shelf(1500f, 4f, true).run(x))
        val l = weighted(a.left)
        val r = if (a.mono) l else weighted(a.right)
        val block = RATE * 2 / 5
        val powers = mutableListOf<Double>()
        var start = 0
        while (start + block <= a.size) {
            var sum = 0.0
            for (i in start until start + block) sum += (l[i] * l[i] + r[i] * r[i]).toDouble()
            powers.add(sum / block)
            start += block / 4
        }
        fun lufs(p: Double) = -0.691 + 10 * log10(maxOf(p, 1e-12))
        val loud = powers.filter { lufs(it) > -70 }
        if (loud.isEmpty()) return -70f
        val gate = lufs(loud.average()) - 10
        return lufs(loud.filter { lufs(it) > gate }.average()).toFloat()
    }
}
