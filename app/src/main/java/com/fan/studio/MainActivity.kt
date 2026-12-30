package com.fan.studio

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.*
import java.io.File
import java.text.DateFormat
import java.util.Date

class MainActivity : Activity() {
    private var project: Project? = null
    private val player = Player()
    private val recorder by lazy { Recorder(this) }
    private var recording: Track? = null
    private val waves = HashMap<String, FloatArray>()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val saved = state?.getString("project") ?: intent.getStringExtra("project")
        project = saved?.let { Project.load(File(Project.root(this), it)) }
        if (project == null) home() else studio()
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putString("project", project?.directory?.name)
    }

    override fun onResume() {
        super.onResume()
        // The beat screen may have added a track.
        project?.let { project = Project.load(it.directory) ?: it; if (recording == null) studio() }
    }

    override fun onStop() {
        super.onStop()
        player.stop()
        stopRecording()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (recording != null) stopRecording()
        else if (project != null) { player.stop(); project = null; home() }
        else finish()
    }

    private fun home() {
        val root = screen()
        root.addView(label("فن", 72f, GOLD).apply { gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD })
        root.addView(button("+ مشروع جديد", GOLD) {
            val input = EditText(this).apply { setText("أغنية " + DateFormat.getDateInstance(DateFormat.SHORT).format(Date())) }
            AlertDialog.Builder(this).setTitle("اسم المشروع").setView(input)
                .setPositiveButton("إنشاء") { _, _ -> project = Project.create(this, input.text.toString()); studio() }
                .setNegativeButton("إلغاء", null).show()
        }, LinearLayout.LayoutParams(MATCH, dp(64)))
        root.addView(label("مشاريعي", 18f))
        val list = column()
        val all = Project.all(this)
        if (all.isEmpty()) list.addView(label("لا توجد مشاريع بعد", 14f, Color.GRAY))
        for (item in all) {
            val line = row()
            line.addView(button("${item.name}  •  ${item.tracks.size} مسار") { project = item; studio() },
                LinearLayout.LayoutParams(0, dp(60), 1f))
            line.addView(button("✕") { confirm("حذف المشروع وتسجيلاته؟") { item.directory.deleteRecursively(); home() } },
                LinearLayout.LayoutParams(dp(52), dp(60)).apply { marginStart = dp(6) })
            list.addView(line, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    private fun studio() {
        val current = project ?: return home()
        val root = screen()
        val top = row()
        top.addView(label("فن", 26f, GOLD).apply { typeface = Typeface.DEFAULT_BOLD })
        top.addView(label(current.name, 16f).apply { setPadding(dp(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(button("ماسترينغ وتصدير", GOLD) { exportDialog(current) })
        root.addView(top)

        val list = column()
        if (current.tracks.isEmpty()) list.addView(label(
            "ابدأ بإيقاع، أو سجّل صوتك، أو استورد ملفًا.\nضع سماعة أثناء التسجيل حتى لا يلتقط الميكروفون الموسيقى.", 14f, Color.GRAY))
        current.tracks.forEach { list.addView(trackCard(current, it), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) }) }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH, 0, 1f))

        bar(root,
            button("● تسجيل", Color.parseColor("#B91C1C")) { startRecording() },
            button("▶ تشغيل", GOLD) {
                work("جارٍ تجهيز المكس", { Renderer.mix(current) }) { if (it.size > 0) player.play(it) }
            },
            button("■ إيقاف") { player.stop() })
        if (current.tracks.isNotEmpty()) bar(root, button("✨ المكس الذكي: ضبط الغناء والموسيقى تلقائيًا", GOLD) { smartMix(current) })
        bar(root,
            button("صانع الإيقاع") {
                player.stop()
                startActivity(Intent(this, BeatActivity::class.java).putExtra("project", current.directory.name))
            },
            button("استيراد صوت") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*")), 1)
            })
    }

    private fun trackCard(current: Project, t: Track) = column().apply {
        background = shape(CARD)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        val head = row()
        head.addView(label(t.name, 15f), LinearLayout.LayoutParams(0, WRAP, 1f))
        fun toggle(text: String, on: Boolean, change: () -> Unit) {
            head.addView(button(text, if (on) GOLD else BACKGROUND) { change(); current.save(); studio() },
                LinearLayout.LayoutParams(dp(58), dp(38)).apply { marginStart = dp(6) })
        }
        toggle("كتم", t.mute) { t.mute = !t.mute }
        toggle("منفرد", t.solo) { t.solo = !t.solo }
        addView(head)
        val wave = WaveView(context, waves[t.file] ?: FloatArray(120))
        addView(wave, LinearLayout.LayoutParams(MATCH, dp(40)))
        if (t.file !in waves) Thread {
            val peaks = runCatching { WaveView.peaks(Wav.read(current.file(t))) }.getOrNull() ?: return@Thread
            runOnUiThread { waves[t.file] = peaks; if (project === current && recording == null) studio() }
        }.start()
        slider(this, "مستوى الصوت", 0f, 2f, t.gain) { t.gain = it; current.save() }
        bar(this,
            button("المؤثرات", BACKGROUND) { effects(current, t) },
            button("استماع", BACKGROUND) { work("جارٍ المعالجة", { Renderer.track(current, t) }) { player.play(it) } },
            button("حذف", BACKGROUND) {
                confirm("حذف المسار «${t.name}»؟") {
                    player.stop()
                    current.tracks.remove(t)
                    current.file(t).delete()
                    current.save()
                    studio()
                }
            })
    }

    private fun smartMix(current: Project) {
        player.stop()
        if (current.tracks.none { it.vocal }) return message("لا يوجد مسار غناء", "سجّل صوتك، أو افتح المؤثرات في مسار وفعّل «هذا المسار غناء».")
        confirm("سيغيّر المكس الذكي إعدادات المسارات. متابعة؟") {
            work("جارٍ تحليل المسارات ومزجها", {
                current.tracks.forEach { if (it.vocal) SmartMix.voice(it.fx) else SmartMix.music(it.fx) }
                val gains = SmartMix.gains(current.tracks.map { Renderer.track(current, it) }, current.tracks.map { it.vocal })
                current.tracks.forEachIndexed { i, t -> t.gain = gains[i] }
                current.save()
                Renderer.mix(current)
            }) { studio(); player.play(it) }
        }
    }

    private fun effects(current: Project, t: Track) {
        player.stop()
        val box = column().apply { setPadding(dp(16), dp(8), dp(16), dp(8)); layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL }
        val s = t.fx
        fun title(text: String) = box.addView(label(text, 16f, GOLD))
        var dialog: AlertDialog? = null
        box.addView(button("✨ إعداد الغناء الاحترافي", GOLD) {
            s.vocalPreset(); current.save(); dialog?.dismiss(); effects(current, t)
        })
        box.addView(CheckBox(this).apply {
            text = "هذا المسار غناء"; setTextColor(Color.WHITE); isChecked = t.vocal
            setOnCheckedChangeListener { _, on -> t.vocal = on }
        })
        title("غرف الصوت")
        ROOMS.chunked(3).forEach { group ->
            bar(box, *group.map { room ->
                button(room.name, BACKGROUND) { s.enter(room); current.save(); dialog?.dismiss(); effects(current, t) }
            }.toTypedArray())
        }
        title("التنقية")
        slider(box, "إزالة الضجيج", 0f, 1f, s.denoise) { s.denoise = it }
        box.addView(CheckBox(this).apply {
            text = "قطع الترددات المنخفضة المزعجة"; setTextColor(Color.WHITE); isChecked = s.lowCut
            setOnCheckedChangeListener { _, on -> s.lowCut = on }
        })
        title("تصحيح النغمة (Auto-Tune)")
        slider(box, "القوة", 0f, 1f, s.tune) { s.tune = it }
        spinner(box, "المقام: النغمة الأساسية", KEYS, s.key) { s.key = it }
        spinner(box, "السلم", SCALES.map { it.first }, s.scale) { s.scale = it }
        title("EQ")
        slider(box, "البيس", -12f, 12f, s.bass, " dB") { s.bass = it }
        slider(box, "الوسط المنخفض", -12f, 12f, s.lowMid, " dB") { s.lowMid = it }
        slider(box, "وضوح الصوت", -12f, 12f, s.presence, " dB") { s.presence = it }
        slider(box, "الترددات العالية", -12f, 12f, s.treble, " dB") { s.treble = it }
        title("الديناميكا")
        slider(box, "Compressor", 0f, 1f, s.compress) { s.compress = it }
        slider(box, "De-Esser", 0f, 1f, s.deEss) { s.deEss = it }
        title("المؤثرات")
        slider(box, "Reverb", 0f, 0.8f, s.reverb) { s.reverb = it }
        slider(box, "حجم الغرفة", 0f, 1f, s.room) { s.room = it }
        slider(box, "Delay", 0f, 0.8f, s.delay) { s.delay = it }
        slider(box, "زمن الصدى", 0.05f, 1f, s.delayTime, " ث") { s.delayTime = it }
        slider(box, "Chorus", 0f, 1f, s.chorus) { s.chorus = it }
        slider(box, "Flanger", 0f, 1f, s.flanger) { s.flanger = it }
        title("النغمة والسرعة (ريمكس)")
        slider(box, "طبقة الصوت", -12f, 12f, s.semitones, " نصف نغمة") { s.semitones = kotlin.math.round(it) }
        slider(box, "السرعة", 0.5f, 2f, s.speed, "x") { s.speed = it }
        title("الموضع والقص")
        slider(box, "التوازن يسار/يمين", -1f, 1f, t.pan) { t.pan = it }
        slider(box, "التزامن (تأخير البداية)", -500f, 500f, t.offsetMs.toFloat().coerceIn(-500f, 500f), " مللي ثانية") { t.offsetMs = it.toInt() }
        slider(box, "بداية المسار في الأغنية", 0f, 120f, maxOf(0, t.offsetMs) / 1000f, " ث") { t.offsetMs = (it * 1000).toInt() }
        slider(box, "قص من البداية", 0f, 30f, t.trimStart, " ث") { t.trimStart = it }
        slider(box, "قص من النهاية", 0f, 30f, t.trimEnd, " ث") { t.trimEnd = it }
        dialog = AlertDialog.Builder(this).setTitle(t.name).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("تم") { _, _ -> current.save() }
            .setNeutralButton("إلغاء الكل") { _, _ ->
                val fresh = Track(t.name, t.file).also { it.vocal = t.vocal; it.gain = t.gain; it.mute = t.mute; it.solo = t.solo }
                current.tracks[current.tracks.indexOf(t)] = fresh
                current.save(); studio()
            }
            .setOnDismissListener { current.save() }
            .show()
    }

    private fun exportDialog(current: Project) {
        player.stop()
        if (current.tracks.isEmpty()) return message("أضف مسارًا أولًا")
        val box = column().apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
        val preset = spinner(box, "الماسترينغ", listOf("بدون") + MASTERS.map { it.name }, 1)
        val format = spinner(box, "الصيغة", FORMATS, 0)
        fun render(): Audio {
            val mix = Renderer.mix(current)
            check(mix.size > 0) { "كل المسارات مكتومة" }
            val choice = preset.selectedItemPosition
            // Without mastering, still protect the file from clipping.
            return if (choice == 0) Dsp.limit(mix, -0.3f) else Master.run(mix, MASTERS[choice - 1])
        }
        box.addView(button("استمع للنتيجة قبل التصدير") { work("جارٍ الماسترينغ", { render() }) { player.play(it) } })
        AlertDialog.Builder(this).setTitle("ماسترينغ وتصدير").setView(box)
            .setPositiveButton("تصدير") { _, _ ->
                player.stop()
                val chosen = format.selectedItemPosition
                work("جارٍ التصدير", { export(this, render(), chosen, current.name) }) { message("تم الحفظ", it) }
            }
            .setNegativeButton("إغلاق") { _, _ -> player.stop() }
            .show()
    }

    private fun startRecording() {
        val current = project ?: return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
            return
        }
        player.stop()
        work("جارٍ تجهيز الموسيقى", { Renderer.mix(current) }) { backing ->
            val t = Track("تسجيل ${current.tracks.size + 1}", current.newFile())
            t.vocal = true
            // Typical phone round-trip delay; adjustable afterwards with the sync slider.
            if (backing.size > 0) t.offsetMs = -120
            try {
                recorder.start(current.file(t))
            } catch (e: Exception) {
                return@work message("تعذر التسجيل", e.message ?: "")
            }
            recording = t
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (backing.size > 0) player.play(backing)
            recordingScreen(t)
        }
    }

    private fun recordingScreen(t: Track) {
        val root = screen()
        root.gravity = Gravity.CENTER
        root.addView(label("● جارٍ التسجيل", 26f, Color.RED).apply { gravity = Gravity.CENTER })
        val time = label("0:00", 56f).apply { gravity = Gravity.CENTER }
        root.addView(time)
        val meter = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        root.addView(meter)
        val hint = label("", 14f, Color.LTGRAY).apply { gravity = Gravity.CENTER }
        root.addView(hint)
        root.addView(button("■ إنهاء التسجيل", GOLD) { stopRecording() }, LinearLayout.LayoutParams(MATCH, dp(64)))
        val began = System.currentTimeMillis()
        meter.post(object : Runnable {
            override fun run() {
                if (recording !== t) return
                val seconds = (System.currentTimeMillis() - began) / 1000
                time.text = "%d:%02d".format(seconds / 60, seconds % 60)
                val level = recorder.level
                meter.progress = ((toDb(level) + 60) / 60 * 100).toInt().coerceIn(0, 100)
                hint.text = if (level > 0.98f) "الصوت عالٍ جدًا: أبعد الميكروفون قليلًا" else "ابدأ بثانية صمت لتنقية الضجيج بدقة"
                meter.postDelayed(this, 100)
            }
        })
    }

    private fun stopRecording() {
        val t = recording ?: return
        val current = project ?: return
        recording = null
        recorder.stop()
        player.stop()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (current.file(t).length() > RATE) {
            current.tracks.add(t)
            current.save()
        } else current.file(t).delete()
        studio()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) startRecording()
        else message("التسجيل يحتاج إذن الميكروفون")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        val current = project ?: return
        work("جارٍ الاستيراد", {
            val t = Track("ملف ${current.tracks.size + 1}", current.newFile())
            Wav.write(current.file(t), Importer.decode(this, uri))
            current.tracks.add(t)
            current.save()
        }) { project = current; studio() }
    }
}
