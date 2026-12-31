package com.fan.studio

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class AppTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val tone = FloatArray(RATE * 2) { (sin(2 * Math.PI * 440 * it / RATE) * 0.4).toFloat() }

    @Test fun mp3AndFlacEncodeAndDecodeBack() {
        for ((name, write) in listOf<Pair<String, (File) -> Unit>>(
            "a.mp3" to { f -> Mp3.write(f, Audio(tone)) }, "a.flac" to { f -> Flac.write(f, Audio(tone)) })) {
            val file = File(context.cacheDir, name)
            write(file)
            val back = Importer.decode(context, Uri.fromFile(file))
            assertEquals(name, 2f, back.seconds, 0.15f)
            assertEquals(name, 0.4f, back.peak(), 0.06f)
        }
        for (format in 0..2) assertTrue(export(context, Audio(tone), format, "اختبار").path.startsWith("Music/Fan/"))
    }

    @Test fun projectSurvivesReload() {
        val p = Project.create(context, "x")
        val t = Track("صوت", p.newFile()).apply { fx.vocalPreset(); fx.tune = 0.5f; gain = 0.7f }
        Wav.write(p.file(t), Audio(tone))
        p.tracks.add(t)
        p.save()
        val back = Project.load(p.directory)!!
        assertEquals(t.key(), back.tracks[0].key())
        assertTrue(Renderer.mix(back).peak() > 0.05f)
        p.directory.deleteRecursively()
    }

    @Test fun recorderWritesAWav() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.RECORD_AUDIO)
        val file = File(context.cacheDir, "r.wav")
        val recorder = Recorder(context)
        recorder.start(file)
        Thread.sleep(1500)
        recorder.stop()
        assertTrue(Wav.read(file).seconds > 0.5f)
    }

    @Test fun neuralDenoiseRemovesHumAndKeepsTheVoice() {
        Rnnoise.install()
        val engine = Neural.engine
        assertNotNull("native network did not load", engine)
        val random = java.util.Random(1)
        // Two seconds of hum and hiss, then a sung-like note on top of it.
        var phase = 0.0
        val x = FloatArray(RATE * 6) { i ->
            val t = i / RATE.toDouble()
            var v = 0.006 * sin(2 * Math.PI * 50 * t) + 0.003 * sin(2 * Math.PI * 150 * t) + (random.nextDouble() - 0.5) * 0.002
            if (i >= RATE * 2) {
                phase += 2 * Math.PI * 220 * (1 + 0.012 * sin(2 * Math.PI * 5.5 * t)) / RATE
                for (h in 1..12) v += 0.1 * sin(h * phase) / h
            }
            v.toFloat()
        }
        val y = engine!!(x)
        assertEquals(x.size, y.size)
        fun rms(a: FloatArray, from: Int, to: Int) = kotlin.math.sqrt((from until to).sumOf { (a[it] * a[it]).toDouble() } / (to - from))
        assertTrue("noise", rms(y, RATE / 2, RATE * 3 / 2) < rms(x, RATE / 2, RATE * 3 / 2) * 0.3)
        assertEquals(rms(x, RATE * 3, RATE * 5), rms(y, RATE * 3, RATE * 5), rms(x, RATE * 3, RATE * 5) * 0.25)
    }

    @Test fun screenshots() {
        val p = Project.create(context, "أغنيتي الأولى")
        val beat = Track("إيقاع: تراب", p.newFile())
        val pattern = PATTERNS[1]
        Wav.write(p.file(beat), Beats.render(List(INSTRUMENTS.size) { pattern.hits[it] ?: ".".repeat(16) }, 140, 4, 0))
        p.tracks.add(beat)
        val voice = Track("تسجيل ٢", "v.wav").apply { vocal = true; offsetMs = 1500 }
        Wav.write(p.file(voice), Audio(FloatArray(RATE * 5) { tone[it % tone.size] * (0.3f + 0.7f * ((it / 9000) % 2)) }))
        p.tracks.add(voice)
        val file = Track("ملف ٣", "f.wav")
        Wav.write(p.file(file), Audio(FloatArray(RATE * 9) { tone[it % tone.size] * ((it % 40000) / 40000f) }))
        p.tracks.add(file)
        p.save()
        fun shot(name: String, intent: Intent) {
            val activity = instrumentation.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Thread.sleep(5000)
            val image = instrumentation.uiAutomation.takeScreenshot()
            File(context.getExternalFilesDir(null), "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            activity.finish()
            Thread.sleep(500)
        }
        shot("studio", Intent(context, MainActivity::class.java).putExtra("project", p.directory.name))
        shot("voice", Intent(context, MainActivity::class.java).putExtra("project", p.directory.name).putExtra("voice", true))
        shot("beat", Intent(context, BeatActivity::class.java).putExtra("project", p.directory.name))
        shot("mixer", Intent(context, MixerActivity::class.java).putExtra("project", p.directory.name))
        shot("play", Intent(context, PlayActivity::class.java).putExtra("project", p.directory.name))
        shot("home", Intent(context, MainActivity::class.java))
    }
}
