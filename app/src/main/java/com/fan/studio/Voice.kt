package com.fan.studio

import kotlin.math.*

val SCALES = listOf(
    "كروماتيك" to intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11),
    "ماجور" to intArrayOf(0, 2, 4, 5, 7, 9, 11),
    "ماينور" to intArrayOf(0, 2, 3, 5, 7, 8, 10),
    "خماسي (سوداني) ماجور" to intArrayOf(0, 2, 4, 7, 9),
    "خماسي (سوداني) ماينور" to intArrayOf(0, 3, 5, 7, 10),
)
val KEYS = listOf("دو", "دو دييز", "ري", "ري دييز", "مي", "فا", "فا دييز", "صول", "صول دييز", "لا", "لا دييز", "سي")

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
            // Refine at the full rate: a quarter-rate lag is too coarse for tuning high notes.
            val from = frame * HOP
            val centre = (exact * 4).roundToInt()
            if (from + WINDOW + centre + 5 >= low.size) {
                result[frame] = RATE / 4f / exact
                continue
            }
            val near = FloatArray(11) { n ->
                val full = centre + n - 5
                var d = 0f
                var i = 0
                while (i < WINDOW) {
                    val e = low[from + i] - low[from + i + full]
                    d += e * e
                    i += 2
                }
                d
            }
            var m = 1
            for (n in 1..9) if (near[n] < near[m]) m = n
            val curve = near[m - 1] - 2 * near[m] + near[m + 1]
            val fine = centre + m - 5 + if (curve > 0f) (0.5f * (near[m - 1] - near[m + 1]) / curve).coerceIn(-1f, 1f) else 0f
            result[frame] = RATE / fine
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

    private fun midi(hz: Float) = 69f + 12f * log2(hz / 440f)

    /** Pitch per hop as MIDI notes (NaN = unvoiced), time aligned and cleaned of octave jumps and blips. */
    fun melody(x: FloatArray): FloatArray {
        val raw = pitch(x)
        // A YIN value describes the middle of its window, four hops after the frame start.
        val notes = FloatArray(raw.size) { val hz = raw[maxOf(0, it - 4)]; if (hz > 0) midi(hz) else Float.NaN }
        fun around(a: FloatArray, i: Int, r: Int) =
            (maxOf(0, i - r)..minOf(a.size - 1, i + r)).map { a[it] }.filter { !it.isNaN() }.sorted()
        val fixed = FloatArray(notes.size) { i ->
            var v = notes[i]
            if (!v.isNaN()) {
                val near = around(notes, i, 10)
                val m = near[near.size / 2]
                while (v - m > 9f) v -= 12f
                while (m - v > 9f) v += 12f
            }
            v
        }
        val out = FloatArray(fixed.size) { i ->
            if (fixed[i].isNaN()) Float.NaN else around(fixed, i, 2).let { it[it.size / 2] }
        }
        var i = 0
        while (i < out.size) {
            val voiced = !out[i].isNaN()
            var j = i
            while (j < out.size && !out[j].isNaN() == voiced) j++
            if (voiced && j - i < 5) for (k in i until j) out[k] = Float.NaN
            if (!voiced && j - i <= 2 && i > 0 && j < out.size && !out[i - 1].isNaN())
                for (k in i until j) out[k] = out[i - 1]
            i = j
        }
        return out
    }

    /**
     * Snaps a sung line to the scale. [strength] sets both how far notes are pulled and how fast:
     * low values keep slides and vibrato, 1 gives the hard robotic effect. The pitch is changed by
     * pitch-synchronous overlap-add, which keeps the voice's own timbre.
     */
    fun autotune(x: FloatArray, key: Int, scale: IntArray, strength: Float): FloatArray {
        if (strength <= 0f || x.size < RATE / 4) return x
        val notes = melody(x)
        val amount = minOf(1f, 0.45f + 0.65f * strength)
        val tau = 0.14f * (1 - strength) * (1 - strength)
        val alpha = if (tau < 0.002f) 1f else 1f - exp(-(HOP / RATE.toFloat()) / tau)
        val shift = FloatArray(notes.size)
        var target = Int.MIN_VALUE
        var correction = 0f
        for (i in notes.indices) {
            val note = notes[i]
            if (note.isNaN()) {
                target = Int.MIN_VALUE
                continue
            }
            val best = midi(nearest(440f * 2f.pow((note - 69) / 12f), key, scale)).roundToInt()
            val fresh = target == Int.MIN_VALUE
            // Hysteresis: do not flicker between two notes when the voice sits halfway.
            if (fresh || abs(note - best) + 0.25f < abs(note - target)) target = best
            val wanted = (target - note) * amount
            correction = if (fresh) wanted * maxOf(alpha, 0.5f) else correction + (wanted - correction) * alpha
            shift[i] = correction
        }
        val out = x.copyOf()
        var i = 0
        while (i < notes.size) {
            if (notes[i].isNaN()) {
                i++
                continue
            }
            var j = i
            while (j < notes.size && !notes[j].isNaN()) j++
            shiftRun(x, out, notes, shift, i, j)
            i = j
        }
        return out
    }

    /** Re-pitches one voiced stretch (hops [first] until [end]) and cross-fades it into [out]. */
    private fun shiftRun(x: FloatArray, out: FloatArray, notes: FloatArray, shift: FloatArray, first: Int, end: Int) {
        val from = first * HOP
        val to = minOf(x.size, end * HOP)
        fun hop(at: Int) = (at / HOP).coerceIn(first, end - 1)
        fun period(at: Int) = (RATE / (440f * 2f.pow((notes[hop(at)] - 69) / 12f))).toInt().coerceIn(40, 800)
        if (to - from < 2 * period(from)) return
        // One analysis mark per period, each placed where the wave looks most like the previous one.
        val marks = mutableListOf<Int>()
        var mark = from
        for (k in from until minOf(to, from + period(from))) if (x[k] > x[mark]) mark = k
        while (mark < to) {
            marks.add(mark)
            val p = period(mark)
            var best = mark + p
            var score = -Float.MAX_VALUE
            for (candidate in (mark + p - p / 8)..(mark + p + p / 8)) {
                var dot = 0f
                var energy = 1e-9f
                var k = -p / 2
                while (k < p / 2) {
                    val a = mark + k
                    val b = candidate + k
                    if (a >= 0 && b >= 0 && a < x.size && b < x.size) {
                        dot += x[a] * x[b]
                        energy += x[b] * x[b]
                    }
                    k += 2
                }
                val value = dot / sqrt(energy)
                if (value > score) {
                    score = value
                    best = candidate
                }
            }
            mark = best
        }
        val length = to - from
        val sum = FloatArray(length)
        val weight = FloatArray(length)
        var time = marks[0].toFloat()
        var index = 0
        while (time < to) {
            val at = time.toInt()
            while (index + 1 < marks.size && abs(marks[index + 1] - at) <= abs(marks[index] - at)) index++
            val source = marks[index]
            val p = period(source)
            for (k in -p..p) {
                val t = at + k - from
                val s = source + k
                if (t < 0 || t >= length || s < 0 || s >= x.size) continue
                val w = (0.5 + 0.5 * cos(PI * k / p)).toFloat()
                sum[t] += x[s] * w
                weight[t] += w
            }
            time += p / 2f.pow(shift[hop(at)] / 12f)
        }
        val fade = minOf(RATE / 200, length / 4)
        for (t in 0 until length) {
            if (weight[t] < 0.05f) continue
            val y = sum[t] / maxOf(weight[t], 0.6f)
            val blend = minOf(1f, t / fade.toFloat(), (length - t) / fade.toFloat()) * minOf(1f, weight[t] / 0.5f)
            out[from + t] = x[from + t] * (1 - blend) + y * blend
        }
    }

    private val MAJOR = floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f)
    private val MINOR = floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f)

    private fun sungNotes(x: FloatArray): FloatArray {
        val h = FloatArray(12)
        for (n in melody(x)) if (!n.isNaN()) {
            val low = floor(n).toInt()
            val f = n - low
            h[((low % 12) + 12) % 12] += 1 - f
            h[(((low + 1) % 12) + 12) % 12] += f
        }
        return h
    }

    private fun musicNotes(x: FloatArray): FloatArray {
        val size = 8192
        val h = FloatArray(12)
        val re = FloatArray(size)
        val im = FloatArray(size)
        var start = 0
        while (start + size <= minOf(x.size, RATE * 90)) {
            for (i in 0 until size) {
                re[i] = x[start + i] * (0.5 - 0.5 * cos(2 * PI * i / size)).toFloat()
                im[i] = 0f
            }
            fft(re, im, false)
            for (k in (65 * size / RATE)..(1500 * size / RATE)) {
                val v = sqrt(re[k] * re[k] + im[k] * im[k])
                // Only real peaks count, so drums add little.
                if (v > sqrt(re[k - 1] * re[k - 1] + im[k - 1] * im[k - 1]) && v > sqrt(re[k + 1] * re[k + 1] + im[k + 1] * im[k + 1]))
                    h[((midi(k * RATE / size.toFloat()).roundToInt() % 12) + 12) % 12] += v
            }
            start += size
        }
        return h
    }

    /** Guesses the song's key from the singing and, if present, the backing. Returns (key, scale index) or null. */
    fun detectKey(voices: List<FloatArray>, music: List<FloatArray> = emptyList()): Pair<Int, Int>? {
        fun total(parts: List<FloatArray>): FloatArray {
            val h = FloatArray(12)
            for (p in parts) for (i in 0 until 12) h[i] += p[i]
            val sum = h.sum()
            if (sum > 0) for (i in 0 until 12) h[i] /= sum
            return h
        }
        val sung = total(voices.map { sungNotes(it) })
        val played = total(music.map { musicNotes(it) })
        if (sung.sum() == 0f && played.sum() == 0f) return null
        val h = FloatArray(12) { sung[it] + played[it] }
        fun correlation(profile: FloatArray, key: Int): Float {
            val a = h.average().toFloat()
            val b = profile.average().toFloat()
            var top = 0f
            var x = 0f
            var y = 0f
            for (i in 0 until 12) {
                val p = h[(i + key) % 12] - a
                val q = profile[i] - b
                top += p * q; x += p * p; y += q * q
            }
            return top / sqrt(x * y + 1e-12f)
        }
        var best = 0
        var minor = false
        var score = -2f
        for (key in 0 until 12) for (m in listOf(false, true)) {
            val value = correlation(if (m) MINOR else MAJOR, key)
            if (value > score) {
                score = value; best = key; minor = m
            }
        }
        // Pentatonic when the two notes it leaves out are practically unused.
        val missing = if (minor) intArrayOf(2, 8) else intArrayOf(5, 11)
        val used = missing.sumOf { h[(best + it) % 12].toDouble() } / h.sum()
        return best to if (used < 0.05) (if (minor) 4 else 3) else (if (minor) 2 else 1)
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
