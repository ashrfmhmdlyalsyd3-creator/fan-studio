package com.fan.studio

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

const val RATE = 48000

/** Stereo audio in 32-bit float. For mono material [right] is the same array as [left]. */
class Audio(val left: FloatArray, val right: FloatArray = left) {
    val size get() = left.size
    val mono get() = left === right
    val seconds get() = size / RATE.toFloat()

    fun map(f: (FloatArray) -> FloatArray): Audio {
        val l = f(left)
        return if (mono) Audio(l) else Audio(l, f(right))
    }

    fun peak(): Float {
        var p = 0f
        for (v in left) p = maxOf(p, kotlin.math.abs(v))
        if (!mono) for (v in right) p = maxOf(p, kotlin.math.abs(v))
        return p
    }
}

/** 32-bit float WAV, used for the project's own recordings. */
object Wav {
    fun header(data: Long, channels: Int, bits: Int, float: Boolean): ByteArray {
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt((36 + data).toInt()).put("WAVEfmt ".toByteArray()).putInt(16)
        b.putShort(if (float) 3 else 1).putShort(channels.toShort()).putInt(RATE).putInt(RATE * channels * bits / 8)
        b.putShort((channels * bits / 8).toShort()).putShort(bits.toShort()).put("data".toByteArray()).putInt(data.toInt())
        return b.array()
    }

    /** [bits] 16 or 24 integer, or 32 float. */
    fun write(file: File, audio: Audio, bits: Int = 32) {
        val channels = if (audio.mono) 1 else 2
        file.outputStream().buffered().use { out ->
            out.write(header(audio.size.toLong() * channels * bits / 8, channels, bits, bits == 32))
            val block = ByteBuffer.allocate(4096 * channels * 4).order(ByteOrder.LITTLE_ENDIAN)
            var i = 0
            while (i < audio.size) {
                block.clear()
                val end = minOf(audio.size, i + 4096)
                while (i < end) {
                    for (c in 0 until channels) {
                        val v = (if (c == 0) audio.left else audio.right)[i]
                        when (bits) {
                            32 -> block.putFloat(v)
                            24 -> {
                                val s = (v.coerceIn(-1f, 1f) * 8388607f).toInt()
                                block.put(s.toByte()).put((s shr 8).toByte()).put((s shr 16).toByte())
                            }
                            else -> block.putShort((v.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                        }
                    }
                    i++
                }
                out.write(block.array(), 0, block.position())
            }
        }
    }

    /** Fills in the sizes of a file whose header was written before the data (live recording). */
    fun finish(file: File) {
        RandomAccessFile(file, "rw").use {
            val data = it.length() - 44
            it.seek(0)
            it.write(header(data, 1, 32, true))
        }
    }

    /** Reads files written by [write] with 32-bit float samples. */
    fun read(file: File): Audio {
        val bytes = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val channels = bytes.getShort(22).toInt()
        bytes.position(44)
        val floats = bytes.slice().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val frames = floats.limit() / channels
        val l = FloatArray(frames)
        val r = if (channels == 2) FloatArray(frames) else l
        for (i in 0 until frames) {
            l[i] = floats.get(i * channels)
            if (channels == 2) r[i] = floats.get(i * 2 + 1)
        }
        return Audio(l, r)
    }
}
