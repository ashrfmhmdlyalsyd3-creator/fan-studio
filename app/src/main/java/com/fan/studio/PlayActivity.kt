package com.fan.studio

import android.app.Activity
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.*
import java.io.File

/** Play piano, guitar, bass and drums by hand, record the performance and add it as a track. */
class PlayActivity : Activity() {
    private var instrument = 13
    private var key = 0
    private var began = 0L
    private var recording = false
    private val notes = mutableListOf<Triple<Float, Int, Int>>()
    private val voices = HashMap<Int, AudioTrack>()
    private val choices = listOf(13 to "بيانو", 14 to "جيتار", 15 to "باص", 12 to "وتريات", 11 to "كيبورد", -1 to "درامز")

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        show()
    }

    override fun onDestroy() {
        silence()
        super.onDestroy()
    }

    private fun silence() {
        voices.values.forEach { it.release() }
        voices.clear()
    }

    /** Sounds are built once and replayed, so a tap answers quickly. */
    private fun voice(instrument: Int, note: Int) = voices.getOrPut(instrument * 100 + note) {
        val data = Beats.sound(instrument, note, key)
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(data.size * 4)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
            .apply { write(data, 0, data.size, AudioTrack.WRITE_BLOCKING) }
    }

    private fun hit(instrument: Int, note: Int) {
        val track = voice(instrument, note)
        track.stop()
        track.reloadStaticData()
        track.play()
        if (recording) notes.add(Triple((SystemClock.elapsedRealtime() - began) / 1000f, instrument, note))
    }

    private fun show() {
        val root = screen()
        root.addView(label("اعزف بيدك", 22f, GOLD))
        val tabs = row()
        choices.forEach { (id, name) ->
            tabs.addView(button(name, if (id == instrument) GOLD else CARD) { instrument = id; show() },
                LinearLayout.LayoutParams(WRAP, dp(42)).apply { marginEnd = dp(6) })
        }
        root.addView(HorizontalScrollView(this).apply { addView(tabs) })
        var ready = false
        spinner(root, "المقام: النغمة الأساسية", KEYS, key) {
            if (ready && it != key) { key = it; silence() }
            ready = true
        }

        val pads = column().apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
        fun pad(text: String, color: Int, id: Int, note: Int) = button(text, color) {}.apply {
            textSize = 16f
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { view.alpha = 0.5f; hit(id, note) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.alpha = 1f
                }
                true
            }
        }
        fun line(views: List<View>) {
            val line = row()
            views.forEach { line.addView(it, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
            pads.addView(line, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
        if (instrument < 0) {
            listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10).chunked(3).forEach { group ->
                line(group.map { pad(INSTRUMENTS[it], TRACK_COLORS[it % TRACK_COLORS.size], it, 0) })
            }
        } else {
            // Pentatonic keys: any order sounds in tune.
            val names = listOf("١", "٢", "٣", "٤", "٥")
            line((0..4).map { pad(names[it], Color.parseColor("#E5E7EB"), instrument, it).apply { setTextColor(Color.BLACK) } })
        }
        root.addView(pads, LinearLayout.LayoutParams(MATCH, 0, 1f))

        bar(root,
            button(if (recording) "■ إيقاف التسجيل (${notes.size})" else "● تسجيل العزف", Color.parseColor("#B91C1C")) {
                recording = !recording
                if (recording) { notes.clear(); began = SystemClock.elapsedRealtime() }
                show()
            },
            button("إضافة للمشروع", GOLD) { add() })
    }

    private fun add() {
        recording = false
        val id = intent.getStringExtra("project") ?: return finish()
        if (notes.isEmpty()) return message("لا يوجد عزف مسجل", "اضغط «تسجيل العزف» ثم اعزف.")
        work("جارٍ إضافة العزف", {
            val project = Project.load(File(Project.root(this), id)) ?: error("المشروع غير موجود")
            // Start at the first note.
            val first = notes.first().first
            val audio = Edit.performance(notes.map { Triple(it.first - first, it.second, it.third) }, key)
            val t = Track("آلة موسيقية", project.newFile())
            Wav.write(project.file(t), audio)
            project.tracks.add(t)
            project.save()
        }) { finish() }
    }
}
