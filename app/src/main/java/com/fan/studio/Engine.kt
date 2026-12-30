package com.fan.studio

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.media.*
import android.net.Uri
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Player {
    @Volatile private var playing = false
    @Volatile var position = 0f
        private set
    private var thread: Thread? = null

    /** [position] is in seconds from the start of the song. */
    fun play(audio: Audio, from: Float = 0f, finished: () -> Unit = {}) {
        stop()
        playing = true
        thread = Thread {
            val format = AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            val size = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            val out = AudioTrack.Builder().setAudioFormat(format).setBufferSizeInBytes(maxOf(size, 16384)).build()
            out.play()
            val block = FloatArray(2048)
            var at = (from * RATE).toInt().coerceIn(0, audio.size)
            position = at / RATE.toFloat()
            while (playing && at < audio.size) {
                val count = minOf(1024, audio.size - at)
                for (i in 0 until count) {
                    block[2 * i] = audio.left[at + i].coerceIn(-1f, 1f)
                    block[2 * i + 1] = audio.right[at + i].coerceIn(-1f, 1f)
                }
                out.write(block, 0, count * 2, AudioTrack.WRITE_BLOCKING)
                at += count
                position = at / RATE.toFloat()
            }
            if (playing) out.stop() else out.pause()
            out.release()
            if (playing) finished()
        }.apply { start() }
    }

    val isPlaying get() = playing && thread?.isAlive == true

    fun stop() {
        playing = false
        thread?.join(500)
        thread = null
        position = 0f
    }
}

/** Records the microphone as 48 kHz float, with no automatic gain where the phone allows it. */
class Recorder(private val context: Context) {
    @Volatile private var running = false
    @Volatile var level = 0f
        private set
    private var thread: Thread? = null

    @SuppressLint("MissingPermission") // the caller asks for RECORD_AUDIO first
    fun start(file: File) {
        val manager = context.getSystemService(AudioManager::class.java)
        val source = if (manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true")
            MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val size = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val input = AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(size * 4, 65536))
        check(input.state == AudioRecord.STATE_INITIALIZED) { "الميكروفون غير متاح" }
        input.startRecording()
        running = true
        thread = Thread {
            FileOutputStream(file).use { out ->
                out.write(Wav.header(0, 1, 32, true))
                val block = FloatArray(1024)
                val bytes = ByteBuffer.allocate(block.size * 4).order(ByteOrder.LITTLE_ENDIAN)
                var total = 0
                // Six minutes is the limit, to stay within phone memory.
                while (running && total < RATE * 360) {
                    val read = input.read(block, 0, block.size, AudioRecord.READ_BLOCKING)
                    if (read <= 0) break
                    bytes.clear()
                    var peak = 0f
                    for (i in 0 until read) {
                        bytes.putFloat(block[i])
                        peak = maxOf(peak, kotlin.math.abs(block[i]))
                    }
                    level = peak
                    out.write(bytes.array(), 0, read * 4)
                    total += read
                }
            }
            input.stop()
            input.release()
            Wav.finish(file)
        }.apply { start() }
    }

    fun stop() {
        running = false
        thread?.join(2000)
        thread = null
    }
}

/** Decodes any audio or video file the phone understands into 48 kHz float. */
object Importer {
    fun decode(context: Context, uri: Uri): Audio {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        val index = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
        } ?: error("لا يوجد صوت في الملف")
        extractor.selectTrack(index)
        var format = extractor.getTrackFormat(index)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
        val pcm = ByteArrayOutputStream()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        while (true) {
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format = codec.outputFormat
            if (o >= 0) {
                val chunk = ByteArray(info.size)
                codec.getOutputBuffer(o)!!.apply { position(info.offset) }.get(chunk)
                pcm.write(chunk)
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                check(pcm.size() < 48000 * 2 * 2 * 480) { "الملف أطول من اللازم (الحد 8 دقائق)" }
            }
        }
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        codec.stop()
        codec.release()
        extractor.release()
        val samples = ByteBuffer.wrap(pcm.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val frames = samples.limit() / channels
        fun channel(c: Int) = Voice.resample(FloatArray(frames) { samples.get(it * channels + c) / 32768f }, rate / RATE.toFloat())
        return if (channels == 1) Audio(channel(0)) else Audio(channel(0), channel(1))
    }
}

object Mp3 {
    init {
        System.loadLibrary("fanmp3")
    }

    private external fun encode(left: FloatArray, right: FloatArray, rate: Int, kbps: Int, path: String): Boolean

    fun write(file: File, audio: Audio) = check(encode(audio.left, audio.right, RATE, 320, file.path)) { "فشل ترميز MP3" }
}

object Flac {
    fun write(file: File, audio: Audio) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_FLAC, RATE, 2)
        format.setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_FLAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var at = 0
        var inputDone = false
        file.outputStream().buffered().use { out ->
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buffer = codec.getInputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buffer.clear()
                        val time = at * 1_000_000L / RATE
                        var count = 0
                        while (at < audio.size && buffer.remaining() >= 4 && count < 4096) {
                            buffer.putShort((audio.left[at].coerceIn(-1f, 1f) * 32767).toInt().toShort())
                            buffer.putShort((audio.right[at].coerceIn(-1f, 1f) * 32767).toInt().toShort())
                            at++
                            count++
                        }
                        inputDone = at >= audio.size
                        codec.queueInputBuffer(i, 0, count * 4, time, if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o >= 0) {
                    // The first buffer is the "fLaC" header, the rest are frames: together they are the file.
                    val chunk = ByteArray(info.size)
                    codec.getOutputBuffer(o)!!.apply { position(info.offset) }.get(chunk)
                    out.write(chunk)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
        codec.stop()
        codec.release()
    }
}

val FORMATS = listOf("WAV (24-bit)", "FLAC", "MP3 (320)")

/** Writes the song in the chosen format to the phone's Music/Fan folder. */
class Exported(val path: String, val uri: Uri, val mime: String)

fun export(context: Context, audio: Audio, format: Int, name: String): Exported {
    val extension = listOf("wav", "flac", "mp3")[format]
    val temp = File(context.cacheDir, "export.$extension")
    when (format) {
        0 -> Wav.write(temp, audio, 24)
        1 -> Flac.write(temp, audio)
        else -> Mp3.write(temp, audio)
    }
    val title = name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").ifBlank { "fan" } + "_" + System.currentTimeMillis() % 100000
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "$title.$extension")
        put(MediaStore.MediaColumns.MIME_TYPE, listOf("audio/x-wav", "audio/flac", "audio/mpeg")[format])
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/Fan")
    }
    val uri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: error("تعذر الحفظ")
    context.contentResolver.openOutputStream(uri)!!.use { out -> temp.inputStream().use { it.copyTo(out) } }
    temp.delete()
    return Exported("Music/Fan/$title.$extension", uri, listOf("audio/x-wav", "audio/flac", "audio/mpeg")[format])
}
