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
import android.view.View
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
    private val loading = HashSet<String>()
    private val waves = HashMap<String, Wave>()
    private var selected: String? = null
    private var scrollAt = 0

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
        val chosen = current.tracks.firstOrNull { it.file == selected } ?: current.tracks.lastOrNull()
        selected = chosen?.file

        val top = row()
        top.addView(icon(R.drawable.ic_back, Color.WHITE, 40).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "رجوع"
            setOnClickListener { player.stop(); project = null; home() }
        })
        top.addView(label(current.name, 18f).apply { setPadding(dp(8), 0, 0, 0); maxLines = 1 }, LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(button("إخراج الأغنية", GOLD) { exportDialog(current) }, LinearLayout.LayoutParams(WRAP, dp(40)))
        root.addView(top)

        root.addView(timeline(current, chosen), LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(8) })
        if (chosen != null) root.addView(trackPanel(current, chosen))

        val transport = row().apply { gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        transport.addView(round(R.drawable.ic_stop, "إيقاف", CARD, 52) { player.stop() })
        transport.addView(round(R.drawable.ic_mic, "تسجيل", Color.parseColor("#DC2626"), 72) { startRecording() })
        transport.addView(round(R.drawable.ic_play, "تشغيل", GOLD, 52) {
            work("جارٍ تجهيز المكس", { Renderer.mix(current) }) { if (it.size > 0) player.play(it) }
        })
        transport.addView(round(R.drawable.ic_magic, "المكس الذكي", Color.parseColor("#7C3AED"), 52) { smartMix(current) })
        root.addView(transport)
    }

    /** Lanes: fixed headers on the left, clips on a scrolling time line. Time runs left to right. */
    private fun timeline(current: Project, chosen: Track?): View {
        val laneHeight = dp(64)
        val second = dp(14).toFloat()
        val headers = column()
        val lanes = column()
        headers.addView(View(this), LinearLayout.LayoutParams(dp(92), dp(22)))

        var longest = 0f
        val lengths = current.tracks.map { t ->
            val raw = waves[t.file]?.seconds ?: 0f
            val length = maxOf(0f, raw - t.trimStart - t.trimEnd) / t.fx.speed
            longest = maxOf(longest, t.offsetMs / 1000f + length)
            length
        }
        val width = maxOf(resources.displayMetrics.widthPixels - dp(116), ((longest + 8) * second).toInt())
        lanes.addView(Ruler(this, second), LinearLayout.LayoutParams(width, dp(22)))

        current.tracks.forEachIndexed { index, t ->
            val color = TRACK_COLORS[index % TRACK_COLORS.size]
            val select = View.OnClickListener { selected = t.file; studio() }
            val header = column().apply {
                gravity = Gravity.CENTER
                background = shape(if (t === chosen) Color.parseColor("#33333F") else CARD, 10)
                val kind = if (t.vocal) R.drawable.ic_mic else if (t.name.startsWith("إيقاع")) R.drawable.ic_drum
                else if (t.name.startsWith("آلة")) R.drawable.ic_keys else R.drawable.ic_wave
                addView(icon(if (t.mute) R.drawable.ic_mute else kind, color, 24))
                addView(label(t.name, 11f).apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(dp(4), dp(2), dp(4), 0) })
                setOnClickListener(select)
            }
            headers.addView(header, LinearLayout.LayoutParams(dp(92), laneHeight).apply { topMargin = dp(4) })

            val lane = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#15151B")); layoutDirection = View.LAYOUT_DIRECTION_LTR }
            val wave = waves[t.file]
            if (wave != null) {
                val from = (t.trimStart / wave.seconds * wave.peaks.size).toInt().coerceIn(0, wave.peaks.size - 1)
                val to = ((1 - t.trimEnd / wave.seconds) * wave.peaks.size).toInt().coerceIn(from + 1, wave.peaks.size)
                val clip = ClipView(this, wave.peaks.copyOfRange(from, to), color, t === chosen)
                clip.setOnClickListener(select)
                lane.addView(clip, FrameLayout.LayoutParams((lengths[index] * second).toInt().coerceAtLeast(dp(8)), MATCH).apply {
                    leftMargin = (maxOf(0, t.offsetMs) / 1000f * second).toInt()
                })
            } else load(current, t)
            lanes.addView(lane, LinearLayout.LayoutParams(width, laneHeight).apply { topMargin = dp(4) })
        }

        headers.addView(tile(R.drawable.ic_plus, "إضافة مسار", GOLD) { addTrack(current) }.apply { background = shape(CARD, 10) },
            LinearLayout.LayoutParams(dp(92), laneHeight).apply { topMargin = dp(4) })
        val hint = if (current.tracks.isEmpty()) "اضغط «إضافة مسار» لتبدأ: سجّل صوتك أو أضف إيقاعًا أو ملفًا" else ""
        lanes.addView(label(hint, 13f, Color.GRAY).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL },
            LinearLayout.LayoutParams(resources.displayMetrics.widthPixels - dp(120), WRAP).apply { topMargin = dp(12) })

        val stage = FrameLayout(this)
        stage.addView(lanes, FrameLayout.LayoutParams(width, WRAP))
        val playhead = View(this).apply { setBackgroundColor(Color.WHITE) }
        stage.addView(playhead, FrameLayout.LayoutParams(dp(2), MATCH).apply { gravity = Gravity.LEFT })
        playhead.post(object : Runnable {
            override fun run() {
                if (!playhead.isAttachedToWindow) return
                playhead.translationX = player.position * longest * second
                playhead.postDelayed(this, 40)
            }
        })

        val sideways = HorizontalScrollView(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            addView(stage)
            setOnScrollChangeListener { _, x, _, _, _ -> scrollAt = x }
            post { scrollTo(scrollAt, 0) }
        }
        val both = row().apply { gravity = Gravity.TOP; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        both.addView(headers)
        both.addView(sideways, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(4) })
        return ScrollView(this).apply { addView(both) }
    }

    private fun load(current: Project, t: Track) {
        if (!loading.add(t.file)) return
        Thread {
            val wave = runCatching { Wav.read(current.file(t)).let { Wave(peaksOf(it), it.seconds) } }.getOrNull()
            runOnUiThread {
                if (wave != null) {
                    waves[t.file] = wave
                    if (project?.directory == current.directory && recording == null && !isDestroyed) studio()
                }
            }
        }.start()
    }

    private fun trackPanel(current: Project, t: Track) = column().apply {
        background = shape(CARD)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        slider(this, "مستوى «${t.name}»", 0f, 2f, t.gain) { t.gain = it; current.save() }
        val line = row()
        fun add(view: View) = line.addView(view, LinearLayout.LayoutParams(0, WRAP, 1f))
        add(tile(R.drawable.ic_fx, "المؤثرات", GOLD) { effects(current, t) })
        add(tile(R.drawable.ic_ear, "استماع") { work("جارٍ المعالجة", { Renderer.track(current, t) }) { player.play(it) } })
        add(tile(R.drawable.ic_mute, "كتم", if (t.mute) GOLD else Color.WHITE) { t.mute = !t.mute; current.save(); studio() })
        add(tile(R.drawable.ic_solo, "منفرد", if (t.solo) GOLD else Color.WHITE) { t.solo = !t.solo; current.save(); studio() })
        add(tile(R.drawable.ic_delete, "حذف") {
            confirm("حذف المسار «${t.name}»؟") {
                player.stop()
                current.tracks.remove(t)
                current.file(t).delete()
                current.save()
                studio()
            }
        })
        addView(line)
    }

    private fun addTrack(current: Project) {
        player.stop()
        val box = column().apply { setPadding(dp(12), dp(12), dp(12), dp(12)); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val popup = AlertDialog.Builder(this).setTitle("إضافة مسار").setView(box).setNegativeButton("إلغاء", null).create()
        fun choice(res: Int, text: String, color: Int, action: () -> Unit) =
            tile(res, text, color) { popup.dismiss(); action() }.apply { background = shape(CARD) }
        fun line(a: View, b: View) {
            val line = row()
            for (v in listOf(a, b)) line.addView(v, LinearLayout.LayoutParams(0, dp(92), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            box.addView(line)
        }
        fun beats(instruments: Boolean) = startActivity(Intent(this, BeatActivity::class.java)
            .putExtra("project", current.directory.name).putExtra("instruments", instruments))
        line(choice(R.drawable.ic_mic, "تسجيل صوت", TRACK_COLORS[3]) { startRecording() },
            choice(R.drawable.ic_file, "إضافة ملف", TRACK_COLORS[2]) { pickFile() })
        line(choice(R.drawable.ic_drum, "إيقاع", TRACK_COLORS[0]) { beats(false) },
            choice(R.drawable.ic_keys, "آلة موسيقية", TRACK_COLORS[1]) { beats(true) })
        popup.show()
    }

    private fun pickFile() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*")), 1)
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
        val box = column().apply { setPadding(dp(16), dp(8), dp(16), dp(8)); layoutDirection = View.LAYOUT_DIRECTION_RTL }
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
        title("تصحيح النغمة التلقائي")
        slider(box, "القوة", 0f, 1f, s.tune) { s.tune = it }
        spinner(box, "المقام: النغمة الأساسية", KEYS, s.key) { s.key = it }
        spinner(box, "السلم", SCALES.map { it.first }, s.scale) { s.scale = it }
        title("معادل الصوت")
        slider(box, "البيس", -12f, 12f, s.bass, " ديسيبل") { s.bass = it }
        slider(box, "الوسط المنخفض", -12f, 12f, s.lowMid, " ديسيبل") { s.lowMid = it }
        slider(box, "وضوح الصوت", -12f, 12f, s.presence, " ديسيبل") { s.presence = it }
        slider(box, "الترددات العالية", -12f, 12f, s.treble, " ديسيبل") { s.treble = it }
        title("الديناميكا")
        slider(box, "ضاغط الصوت", 0f, 1f, s.compress) { s.compress = it }
        slider(box, "تنعيم حرف السين", 0f, 1f, s.deEss) { s.deEss = it }
        title("المؤثرات")
        slider(box, "ارتداد الغرفة", 0f, 0.8f, s.reverb) { s.reverb = it }
        slider(box, "حجم الغرفة", 0f, 1f, s.room) { s.room = it }
        slider(box, "الصدى المتكرر", 0f, 0.8f, s.delay) { s.delay = it }
        slider(box, "زمن الصدى", 0.05f, 1f, s.delayTime, " ث") { s.delayTime = it }
        slider(box, "تعدد الأصوات", 0f, 1f, s.chorus) { s.chorus = it }
        slider(box, "التموّج", 0f, 1f, s.flanger) { s.flanger = it }
        title("النغمة والسرعة (ريمكس)")
        slider(box, "طبقة الصوت", -12f, 12f, s.semitones, " نصف نغمة") { s.semitones = kotlin.math.round(it) }
        slider(box, "السرعة", 0.5f, 2f, s.speed, " ضعف") { s.speed = it }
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
