package com.fan.studio

import kotlin.math.*
import kotlin.random.Random

/** All instruments are synthesised here, so there are no sample files or licences to worry about. */
val INSTRUMENTS = listOf("كيك", "سنير", "تصفيق", "هاي هات", "هات مفتوح", "بيس 808", "دُم", "تَك", "دلوكة", "شخشيخة", "توم", "كيبورد", "وتريات (نقر)", "بيانو", "جيتار", "باص جيتار")

/** Instruments whose squares carry a note. */
val PITCHED = setOf(5, 11, 12, 13, 14, 15)

class Pattern(val name: String, val bpm: Int, val steps: Int, val hits: Map<Int, String>)

/** One character per step: x hits, digits 0-4 pick a note of the pentatonic scale, . rests. */
val PATTERNS = listOf(
    Pattern("راب (بوم باب)", 90, 16, mapOf(0 to "x......x..x.....", 1 to "....x.......x...", 3 to "x.x.x.x.x.x.x.x.", 5 to "0.....0...3.....")),
    Pattern("تراب", 140, 16, mapOf(0 to "x.........x.....", 2 to "........x.......", 3 to "x.x.x.x.x.x.xxxx", 5 to "0.........3..2..", 11 to "4.......2.......")),
    Pattern("هيب هوب", 95, 16, mapOf(0 to "x..x....x.x.....", 1 to "....x.......x...", 3 to "x.x.x.x.x.x.x.x.", 4 to "..............x.", 5 to "0..0....2.3.....")),
    Pattern("سوداني (تقريبي 6/8)", 115, 12, mapOf(6 to "x.....x.....", 7 to "...x.x...x.x", 8 to "x..x.xx..x.x", 9 to "xxxxxxxxxxxx", 12 to "0.2.3.4.3.2.")),
    Pattern("أفرو بيت", 105, 16, mapOf(0 to "x..x..x...x..x..", 2 to "....x.......x...", 9 to "x.xxx.xxx.xxx.xx", 15 to "0..2..3...0..4..", 14 to "..4...2...4...3.")),
    Pattern("دريل", 142, 16, mapOf(0 to "x......x.x......", 1 to "........x......x", 3 to "x..x..x.x..x..x.", 5 to "0..0.....3..2...", 13 to "4.......3.......")),
    Pattern("لوفاي هادئ", 75, 16, mapOf(0 to "x.........x.....", 1 to "....x.......x...", 3 to "x.x.x.x.x.x.x.x.", 13 to "0.2.4...1.3.....", 15 to "0.......3.......")),
    Pattern("ريغيتون", 96, 16, mapOf(0 to "x...x...x...x...", 1 to "...x..x....x..x.", 3 to "x.x.x.x.x.x.x.x.", 15 to "0..0..2.3..3..4.")),
    Pattern("بوب بجيتار وبيانو", 110, 16, mapOf(0 to "x.......x.x.....", 1 to "....x.......x...", 3 to "x.x.x.x.x.x.x.x.", 14 to "0.2.3.2.1.3.4.3.", 13 to "0.......3.......", 15 to "0.......3.......")),
    Pattern("سوداني سيرة (تقريبي)", 130, 12, mapOf(8 to "x.xx.xx.xx.x", 6 to "x.....x.....", 2 to "...x..x..x.x", 9 to "xxxxxxxxxxxx", 15 to "0..2..3..2..")),
    Pattern("سوداني هادئ", 80, 12, mapOf(6 to "x.....x..x..", 7 to "...x.....x..", 9 to "x.xx.xx.xx.x", 5 to "0.....3.....", 11 to "2..3..4..3..")),
)

object Beats {
    private val PENTATONIC = intArrayOf(0, 2, 4, 7, 9)

    fun sound(instrument: Int, note: Int, key: Int): FloatArray {
        val random = Random(instrument * 31 + 7)
        fun make(seconds: Float, f: (Float) -> Float) = FloatArray((seconds * RATE).toInt()) { f(it / RATE.toFloat()) }
        fun noise() = random.nextFloat() * 2 - 1
        fun sine(phase: Double) = sin(2 * PI * phase).toFloat()
        // Phase of an exponential pitch drop from [from] to [to] Hz.
        fun drop(t: Float, from: Float, to: Float, rate: Float) = (to * t + (from - to) * (1 - exp(-rate * t)) / rate).toDouble()
        val hz = 440f * 2f.pow((key + PENTATONIC[note % 5] - 9) / 12f)
        return when (instrument) {
            0 -> make(0.45f) { t -> sine(drop(t, 150f, 48f, 30f)) * exp(-7 * t) * 0.95f }
            1 -> make(0.25f) { t -> (noise() * 0.6f * exp(-18 * t) + sine(drop(t, 260f, 180f, 40f)) * 0.5f * exp(-22 * t)) }
            2 -> make(0.25f) { t -> noise() * 0.6f * (if (t < 0.03f) if ((t * 100).toInt() % 2 == 0) 1f else 0.2f else exp(-20 * (t - 0.03f))) }
            3 -> Biquad.highPass(7000f).run(make(0.06f) { t -> noise() * 0.45f * exp(-70 * t) })
            4 -> Biquad.highPass(7000f).run(make(0.3f) { t -> noise() * 0.4f * exp(-12 * t) })
            5 -> make(0.9f) { t -> tanh(sine((hz / 4 * t).toDouble()) * 2.2f) * 0.6f * minOf(1f, t * 200) * exp(-2.5f * t) }
            6 -> make(0.4f) { t -> (sine(drop(t, 130f, 85f, 25f)) * 0.9f + noise() * 0.08f * exp(-60 * t)) * exp(-9 * t) }
            7 -> make(0.15f) { t -> (noise() * 0.35f * exp(-50 * t) + sine(420.0 * t) * 0.4f * exp(-35 * t)) }
            8 -> make(0.3f) { t -> (sine(drop(t, 230f, 175f, 30f)) * 0.6f + sine(315.0 * t) * 0.2f) * exp(-14 * t) + noise() * 0.15f * exp(-90 * t) }
            9 -> Biquad.highPass(5000f).run(make(0.09f) { t -> noise() * 0.3f * sin(PI * minOf(1f, t / 0.09f)).toFloat() })
            10 -> make(0.35f) { t -> sine(drop(t, 180f, 100f, 20f)) * 0.8f * exp(-9 * t) }
            11 -> make(0.7f) { t ->
                (sine((hz * t).toDouble()) + 0.4f * sine(hz * 2.0 * t) + 0.2f * sine(hz * 3.003 * t)) * 0.22f * minOf(1f, t * 80) * exp(-3.5f * t)
            }
            // Piano: harmonics that die away faster the higher they are, with a hammer click.
            13 -> make(1.4f) { t ->
                var v = 0f
                for (h in 1..6) v += sine(hz * h * (1 + 0.0004 * h * h) * t) / (h * h).toFloat() * exp(-(1.8f + h * 0.9f) * t)
                (v + noise() * 0.05f * exp(-200 * t)) * 0.35f * minOf(1f, t * 300)
            }
            else -> {
                // Karplus-Strong plucked string: 14 guitar, 15 bass guitar, 12 lute-like.
                val period = (RATE / if (instrument == 15) hz / 4 else if (instrument == 14) hz / 2 else hz).toInt()
                val line = FloatArray(period) { noise() * 0.5f }
                var at = 0
                make(if (instrument == 12) 0.9f else 1.3f) {
                    val v = line[at]
                    line[at] = (v + line[(at + 1) % period]) * if (instrument == 12) 0.498f else 0.4992f
                    at = (at + 1) % period
                    v
                }
            }
        }
    }

    /** [grid] has one string per instrument, in the [Pattern.hits] notation. */
    fun render(grid: List<String>, bpm: Int, bars: Int, key: Int): Audio {
        val steps = grid.maxOf { it.length }
        // A 16-step bar is four beats of sixteenths; a 12-step bar is two beats of 6/8.
        val step = RATE * 60.0 / bpm / if (steps == 12) 6 else 4
        val total = (step * steps * bars).toInt()
        val l = FloatArray(total + RATE)
        val r = FloatArray(total + RATE)
        val cache = HashMap<Int, FloatArray>()
        grid.forEachIndexed { instrument, row ->
            val pan = when (instrument) { 3, 4 -> 0.25f; 9 -> -0.35f; 7 -> -0.15f; 11 -> -0.2f; 12 -> 0.2f; 13 -> 0.15f; 14 -> -0.25f; else -> 0f }
            for (bar in 0 until bars) row.forEachIndexed { s, c ->
                if (c == '.') return@forEachIndexed
                val note = if (c.isDigit()) c - '0' else 0
                val sound = cache.getOrPut(instrument * 100 + note) { sound(instrument, note, key) }
                val start = ((bar * steps + s) * step).toInt()
                for (i in sound.indices) {
                    if (start + i >= l.size) break
                    l[start + i] += sound[i] * minOf(1f, 1f - pan) * 0.55f
                    r[start + i] += sound[i] * minOf(1f, 1f + pan) * 0.55f
                }
            }
        }
        return Dsp.limit(Audio(l.copyOf(total), r.copyOf(total)), -3f)
    }
}
