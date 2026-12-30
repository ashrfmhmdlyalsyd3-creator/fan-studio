package com.fan.studio

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/** The mixing desk: one strip per track with pan knob, fader, meter, mute and solo. */
class MixerActivity : Activity() {
    private val player = Player()
    private var project: Project? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val id = intent.getStringExtra("project") ?: return finish()
        project = Project.load(File(Project.root(this), id)) ?: return finish()
        show()
    }

    override fun onStop() {
        super.onStop()
        player.stop()
        project?.save()
    }

    private fun show() {
        val current = project ?: return
        val root = screen()
        root.addView(label("المكسر", 22f, GOLD))
        val strips = row().apply { gravity = Gravity.FILL_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        val faders = mutableListOf<Pair<Track, Fader>>()
        val playing = HashMap<String, Audio>()
        current.tracks.forEachIndexed { index, t ->
            val color = TRACK_COLORS[index % TRACK_COLORS.size]
            val strip = column().apply { gravity = Gravity.CENTER_HORIZONTAL; background = shape(CARD); setPadding(dp(4), dp(6), dp(4), dp(6)) }
            strip.addView(label(t.name, 12f, color).apply { gravity = Gravity.CENTER; maxLines = 1 })
            strip.addView(Knob(this, t.pan) { t.pan = it }, LinearLayout.LayoutParams(dp(52), dp(52)))
            strip.addView(label("يسار · يمين", 10f, Color.GRAY))
            val value = label("${(t.gain * 100).roundToInt()}%", 12f)
            val fader = Fader(this, t.gain, color) { t.gain = it; value.text = "${(it * 100).roundToInt()}%" }
            strip.addView(fader, LinearLayout.LayoutParams(MATCH, 0, 1f))
            strip.addView(value)
            strip.addView(button("كتم", if (t.mute) GOLD else BACKGROUND) { t.mute = !t.mute; current.save(); player.stop(); show() },
                LinearLayout.LayoutParams(MATCH, dp(40)))
            strip.addView(button("منفرد", if (t.solo) GOLD else BACKGROUND) { t.solo = !t.solo; current.save(); player.stop(); show() },
                LinearLayout.LayoutParams(MATCH, dp(40)).apply { topMargin = dp(4) })
            faders.add(t to fader)
            strips.addView(strip, LinearLayout.LayoutParams(dp(84), MATCH).apply { marginEnd = dp(6) })
        }
        if (current.tracks.isEmpty()) strips.addView(label("أضف مسارات أولًا", 14f, Color.GRAY))
        root.addView(HorizontalScrollView(this).apply { isFillViewport = true; addView(strips) }, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // Level changes are heard the next time play is pressed.
        bar(root,
            button("▶ تشغيل المكس", GOLD) {
                work("جارٍ تجهيز المكس", {
                    current.tracks.forEach { playing[it.file] = Renderer.track(current, it) }
                    Renderer.mix(current)
                }) { if (it.size > 0) player.play(it) }
            },
            button("■ إيقاف") { player.stop(); current.save() })

        root.post(object : Runnable {
            override fun run() {
                if (!root.isAttachedToWindow) return
                val at = (player.position * RATE).toInt()
                for ((t, fader) in faders) {
                    var peak = 0f
                    val audio = playing[t.file]
                    if (player.isPlaying && audio != null && !t.mute) {
                        val start = at - t.offsetMs * (RATE / 1000)
                        for (i in maxOf(0, start) until minOf(audio.size, start + 2400) step 8) peak = maxOf(peak, abs(audio.left[i]))
                    }
                    fader.meter = if (peak > 0f) ((toDb(peak * t.gain) + 48) / 48).coerceIn(0f, 1f) else 0f
                }
                root.postDelayed(this, 60)
            }
        })
    }
}
