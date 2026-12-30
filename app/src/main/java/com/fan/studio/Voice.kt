package com.fan.studio

import kotlin.math.*

val SCALES = listOf(
    "كروماتيك" to intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11),
    "ماجور" to intArrayOf(0, 2, 4, 5, 7, 9, 11),
    "ماينور" to intArrayOf(0, 2, 3, 5, 7, 8, 10),
    "خماسي (سوداني) ماجور" to intArrayOf(0, 2, 4, 7, 9),
    "خماسي (سوداني) ماينور" to intArrayOf(0, 3, 5, 7, 10),
)
val KEYS = listOf("دو C", "دو# C#", "ري D", "ري# D#", "مي E", "فا F", "فا# F#", "صول G", "صول# G#", "لا A", "لا# A#", "سي B")

object Voice {
    private const val HOP = 256
    private const val WINDOW = 1600

    /** Fundamental frequency per hop (YIN), 0 where the signal is unvoiced. */
    fun pitch(x: FloatArray): FloatArray {
        val minLag = RATE / 900
        val maxLag = RATE / 70
        val result = FloatArray(x.size / HOP + 1)
        // Work at a quarter of the rate: much faster and accurate enough.
        val low = Biquad.lowPass(2500f).run(x)
        val small = FloatArray(low.size / 4) { low[it * 4] }
        val window = WINDOW / 4
        val lo = minLag / 4
        val hi = maxLag / 4
        val diff = FloatArray(hi + 2)
        for (frame in result.indices) {
            val start = frame * HOP / 4
            if (start + window + hi + 1 >= small.size) continue
            var energy = 0f
            for (i in 0 until window) energy += small[start + i] * small[start + i]
            if (energy / window < 1e-5f) continue
            var sum = 0f
            diff[0] = 1f
            for (lag in 1..hi + 1) {
                var d = 0f
                for (i in 0 until window) {
                    val e = small[start + i] - small[start + i + lag]
                    d += e * e
                }
                sum += d
                diff[lag] = if (sum > 0) d * lag / sum else 1f
            }
            var lag = lo
            while (lag < hi && diff[lag] > 0.15f) lag++
            if (lag >= hi) continue
            while (lag < hi && diff[lag + 1] < diff[lag]) lag++
            val a = diff[lag - 1]
            val b = diff[lag]
            val c = diff[lag + 1]
            val bend = a - 2 * b + c
            val exact = lag + if (bend != 0f) 0.5f * (a - c) / bend else 0f
            result[frame] = RATE / 4f / exact
        }
        return result
    }

    fun nearest(hz: Float, key: Int, scale: IntArray): Float {
        val midi = 69 + 12 * log2(hz / 440f)
        var best = midi.roundToInt()
        var distance = 99f
        for (note in (midi.toInt() - 6)..(midi.toInt() + 7)) {
            if (((note - key) % 12 + 12) % 12 in scale && abs(note - midi) < distance) {
                distance = abs(note - midi)
                best = note
            }
        }
        return 440f * 2f.pow((best - 69) / 12f)
    }

    /** Pitch-synchronous overlap-add: moves each voiced note to the scale while keeping the voice's timbre. */
    fun autotune(x: FloatArray, key: Int, scale: IntArray, strength: Float): FloatArray {
        if (strength <= 0f || x.size < RATE / 4) return x
        val track = pitch(x)
        val out = FloatArray(x.size)
        val weight = FloatArray(x.size)
        // Analysis marks: one per period in voiced parts.
        val marks = mutableListOf<Int>()
        var at = 0
        while (at < x.size) {
            val hz = track[at / HOP]
            val period = if (hz > 0) (RATE / hz).toInt() else 480
            var mark = at
            if (hz > 0 && marks.isNotEmpty()) {
                var best = -2f
                for (i in maxOf(0, at - period / 5)..minOf(x.size - 1, at + period / 5)) if (x[i] > best) {
                    best = x[i]
                    mark = i
                }
            }
            if (marks.isEmpty() || mark > marks.last()) marks.add(mark)
            at = marks.last() + period
        }
        var time = marks.firstOrNull() ?: return x
        var index = 0
        var shift = 0f
        while (time < x.size) {
            while (index + 1 < marks.size && abs(marks[index + 1] - time) <= abs(marks[index] - time)) index++
            val source = marks[index]
            val hz = track[source / HOP]
            val period = if (hz > 0) (RATE / hz).toInt() else 480
            var step = period.toFloat()
            if (hz > 0) {
                val wanted = 12 * log2(nearest(hz, key, scale) / hz) * strength
                // Gentle settings glide between notes; full strength snaps.
                shift += (wanted - shift) * (0.08f + 0.92f * strength * strength)
                step = period / 2f.pow(shift / 12f)
            } else shift = 0f
            for (i in -period until period) {
                val to = time + i
                val from = source + i
                if (to !in out.indices || from !in x.indices) continue
                val w = (0.5 + 0.5 * cos(PI * i / period)).toFloat()
                out[to] += x[from] * w
                weight[to] += w
            }
            time += maxOf(32, step.roundToInt())
        }
        for (i in out.indices) if (weight[i] > 1e-3f) out[i] /= maxOf(weight[i], 0.5f) else out[i] = x[i]
        return out
    }

    /** Changes duration without changing pitch (WSOLA). [speed] 2 means twice as fast. */
    fun stretch(x: FloatArray, speed: Float): FloatArray {
        if (speed == 1f || x.size < 4096) return x
        val frame = 2048
        val hop = frame / 2
        val search = 480
        val out = FloatArray((x.size / speed).toInt())
        val window = FloatArray(frame) { (0.5 - 0.5 * cos(2 * PI * it / frame)).toFloat() }
        var previous = 0
        var n = 0
        while (n * hop < out.size) {
            var from = (n * hop * speed).toInt()
            if (n > 0) {
                val target = previous + hop
                var best = -Float.MAX_VALUE
                var choice = from
                var offset = -search
                while (offset <= search) {
                    var score = 0f
                    var i = 0
                    while (i < hop) {
                        val a = from + offset + i
                        val b = target + i
                        if (a in x.indices && b in x.indices) score += x[a] * x[b]
                        i += 4
                    }
                    if (score > best) {
                        best = score
                        choice = from + offset
                    }
                    offset += 4
                }
                from = choice
            }
            for (i in 0 until frame) {
                val to = n * hop + i
                val at = from + i
                if (to < out.size && at in x.indices) out[to] += x[at] * if (n == 0 && i < hop) 1f else window[i]
            }
            previous = from
            n++
        }
        return out
    }

    fun resample(x: FloatArray, ratio: Float): FloatArray {
        if (ratio == 1f) return x
        return FloatArray((x.size / ratio).toInt()) { i ->
            val p = i * ratio
            val j = p.toInt()
            val f = p - j
            fun s(k: Int) = x[k.coerceIn(0, x.size - 1)]
            // Cubic interpolation.
            val a = s(j - 1)
            val b = s(j)
            val c = s(j + 1)
            val d = s(j + 2)
            b + 0.5f * f * (c - a + f * (2 * a - 5 * b + 4 * c - d + f * (3 * (b - c) + d - a)))
        }
    }

    /** [semitones] shifts pitch; [speed] changes tempo; each is independent of the other. */
    fun pitchAndSpeed(x: FloatArray, semitones: Float, speed: Float): FloatArray {
        val ratio = 2f.pow(semitones / 12f)
        return resample(stretch(x, speed / ratio), ratio)
    }
}
