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
import android.view.MotionEvent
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
    private var cursor = 0f
    private var replacing: String? = null
    private var redo: String? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val saved = state?.getString("project") ?: intent.getStringExtra("project")
        project = saved?.let { Project.load(File(Project.root(this), it)) }
        if (project == null) home() else studio()
        // Lets the device test open the autotune window.
        if (intent.getBooleanExtra("voice", false)) project?.let { p -> p.tracks.firstOrNull { it.vocal }?.let { voiceDialog(p, it) } }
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
        root.addView(StudioArt(this), LinearLayout.LayoutParams(MATCH, dp(190)))
        fun card(res: Int, text: String, color: Int, action: () -> Unit) = tile(res, text, color, action).apply { background = shape(CARD) }
        bar(root, button("● سجّل الآن", Color.parseColor("#DC2626")) { quickStart("record") },
            button("+ مشروع جديد", GOLD) { newProject() })
        val cards = row()
        for (v in listOf(card(R.drawable.ic_drum, "استوديو الإيقاع", TRACK_COLORS[0]) { quickStart("beat") },
            card(R.drawable.ic_keys, "بيانو وجيتار ودرامز", TRACK_COLORS[1]) { quickStart("play") },
            card(R.drawable.ic_file, "إضافة أغنية", TRACK_COLORS[2]) { quickStart("file") }))
            cards.addView(v, LinearLayout.LayoutParams(0, dp(86), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        root.addView(cards)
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

    private fun newProject() {
        val input = EditText(this).apply { setText("أغنية " + DateFormat.getDateInstance(DateFormat.SHORT).format(Date())) }
        AlertDialog.Builder(this).setTitle("اسم المشروع").setView(input)
            .setPositiveButton("إنشاء") { _, _ -> project = Project.create(this, input.text.toString()); cursor = 0f; studio() }
            .setNegativeButton("إلغاء", null).show()
    }

    /** Home shortcuts: a new project that opens straight into one tool. */
    private fun quickStart(what: String) {
        val current = Project.create(this, "أغنية " + DateFormat.getDateInstance(DateFormat.SHORT).format(Date()))
        project = current
        cursor = 0f
        studio()
        when (what) {
            "record" -> startRecording()
            "beat" -> open(BeatActivity::class.java)
            "play" -> open(PlayActivity::class.java)
            else -> pickFile()
        }
    }

    private fun open(screen: Class<out Activity>, instruments: Boolean = false) {
        val current = project ?: return
        player.stop()
        startActivity(Intent(this, screen).putExtra("project", current.directory.name).putExtra("instruments", instruments))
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
        transport.addView(round(R.drawable.ic_fx, "المكسر", CARD, 48) { open(MixerActivity::class.java) })
        transport.addView(round(R.drawable.ic_stop, "إيقاف", CARD, 48) {
            // A second press returns to the beginning.
            if (player.isPlaying) player.stop() else { player.stop(); cursor = 0f; studio() }
        })
        transport.addView(round(R.drawable.ic_mic, "تسجيل", Color.parseColor("#DC2626"), 72) { startRecording() })
        transport.addView(round(R.drawable.ic_play, "تشغيل", GOLD, 52) {
            work("جارٍ تجهيز المكس", { Renderer.mix(current) }) { if (it.size > 0) player.play(it, cursor) }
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
        headers.addView(View(this), LinearLayout.LayoutParams(dp(92), dp(28)))

        var longest = 0f
        val lengths = current.tracks.map { t ->
            val raw = waves[t.file]?.seconds ?: 0f
            val length = maxOf(0f, raw - t.trimStart - t.trimEnd) / t.fx.speed
            longest = maxOf(longest, t.offsetMs / 1000f + length)
            length
        }
        val width = maxOf(resources.displayMetrics.widthPixels - dp(116), ((longest + 8) * second).toInt())
        val ruler = Ruler(this, second)
        ruler.setOnTouchListener { view, event ->
            view.parent.requestDisallowInterceptTouchEvent(true)
            player.stop()
            cursor = maxOf(0f, event.x / second)
            true
        }
        lanes.addView(ruler, LinearLayout.LayoutParams(width, dp(28)))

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
                if (t === chosen) draggable(current, t, clip, second)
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
                playhead.translationX = (if (player.isPlaying) player.position else cursor) * second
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
        addView(button("🎤 الأوتوتون والمكسات العالمية", GOLD) { voiceDialog(current, t) })
        val more = row()
        fun extra(view: View) = more.addView(view, LinearLayout.LayoutParams(0, WRAP, 1f))
        extra(tile(R.drawable.ic_split, "قص عند المؤشر") { split(current, t) })
        extra(tile(R.drawable.ic_merge, "دمج") { merge(current, t) })
        extra(tile(R.drawable.ic_mic, "إعادة التسجيل", if (t.vocal) Color.WHITE else Color.DKGRAY) {
            if (t.vocal) confirm("استبدال هذا التسجيل بتسجيل جديد؟") { replacing = t.file; startRecording() }
        })
        extra(tile(R.drawable.ic_separate, "عزل الغناء") { separate(current, t) })
        addView(more)
    }

    /** Drag the selected clip sideways to move it in the song. */
    private fun draggable(current: Project, t: Track, clip: View, second: Float) {
        var downX = 0f
        var startMargin = 0
        clip.setOnTouchListener { view, event ->
            val params = view.layoutParams as FrameLayout.LayoutParams
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    downX = event.rawX
                    startMargin = params.leftMargin
                }
                MotionEvent.ACTION_MOVE -> {
                    params.leftMargin = maxOf(0, startMargin + (event.rawX - downX).toInt())
                    view.layoutParams = params
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (params.leftMargin != startMargin) {
                    player.stop()
                    t.offsetMs = (params.leftMargin / second * 1000).toInt()
                    current.save()
                    studio()
                }
            }
            true
        }
    }

    private fun piece(current: Project, source: Track, name: String, audio: Audio): Track {
        val t = Track(name, current.newFile().replace(".wav", "_${current.tracks.size}${name.hashCode()}.wav"))
        Wav.write(current.file(t), audio)
        t.gain = source.gain; t.pan = source.pan; t.vocal = source.vocal
        return t
    }

    private fun split(current: Project, t: Track) {
        player.stop()
        // Where the cursor falls inside the original recording.
        val at = (cursor - t.offsetMs / 1000f) * t.fx.speed + t.trimStart
        val length = waves[t.file]?.seconds ?: return
        if (at <= t.trimStart + 0.2f || at >= length - t.trimEnd - 0.2f)
            return message("حرّك المؤشر أولًا", "اضغط على المسطرة فوق المسارات عند نقطة القص داخل المقطع.")
        work("جارٍ القص", {
            val (first, second) = Edit.split(Wav.read(current.file(t)), at)
            val a = piece(current, t, t.name, first)
            val b = piece(current, t, "${t.name} (٢)", second)
            for (p in listOf(a, b)) copyFx(t, p)
            a.offsetMs = t.offsetMs; a.trimStart = t.trimStart
            b.offsetMs = (cursor * 1000).toInt(); b.trimEnd = t.trimEnd
            val index = current.tracks.indexOf(t)
            current.tracks[index] = a
            current.tracks.add(index + 1, b)
            current.save()
            current.file(t).delete()
            b.file
        }) { selected = it; studio() }
    }

    private fun copyFx(from: Track, to: Track) {
        for (field in Settings::class.java.declaredFields) {
            field.isAccessible = true
            field.set(to.fx, field.get(from.fx))
        }
    }

    private fun merge(current: Project, t: Track) {
        val others = current.tracks.filter { it !== t }
        if (others.isEmpty()) return message("لا يوجد مسار آخر للدمج معه")
        player.stop()
        AlertDialog.Builder(this).setTitle("دمج «${t.name}» مع").setItems(others.map { it.name }.toTypedArray()) { _, i ->
            val other = others[i]
            work("جارٍ الدمج", {
                // The result carries both tracks' effects, so it starts with clean settings.
                val start = minOf(t.offsetMs, other.offsetMs)
                val audio = Mixer.mix(listOf(t, other).map {
                    Layer(Renderer.track(current, it), it.gain, it.pan, (it.offsetMs - start) * (RATE / 1000))
                })
                val merged = Track("دمج ${t.name}", current.newFile())
                merged.vocal = t.vocal && other.vocal
                merged.offsetMs = start
                Wav.write(current.file(merged), Dsp.limit(audio, -0.3f))
                current.tracks[current.tracks.indexOf(t)] = merged
                current.tracks.remove(other)
                current.save()
                current.file(t).delete()
                current.file(other).delete()
                merged.file
            }) { selected = it; studio() }
        }.show()
    }

    private fun separate(current: Project, t: Track) {
        player.stop()
        confirm("عزل الغناء عن الموسيقى؟ النتيجة تقريبية، وتنجح أكثر مع أغاني الستيريو التي يكون المغني في وسطها.") {
            work("جارٍ العزل", {
                val (voice, music) = Edit.separate(Wav.read(current.file(t)))
                val a = piece(current, t, "غناء معزول", voice).apply { vocal = true; offsetMs = t.offsetMs }
                val b = piece(current, t, "موسيقى معزولة", music).apply { vocal = false; offsetMs = t.offsetMs }
                t.mute = true
                current.tracks.add(a)
                current.tracks.add(b)
                current.save()
            }) { studio() }
        }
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
            choice(R.drawable.ic_keys, "تركيب آلات", TRACK_COLORS[1]) { beats(true) })
        box.addView(choice(R.drawable.ic_keys, "اعزف بيدك: بيانو وجيتار ودرامز", GOLD) { open(PlayActivity::class.java) },
            LinearLayout.LayoutParams(MATCH, dp(80)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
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

    /** Reads the raw recordings (not the processed ones) and guesses the key of the whole song. */
    private fun detectKey(current: Project): Pair<Int, Int>? {
        fun raw(vocal: Boolean) = current.tracks.filter { it.vocal == vocal }.map { Wav.read(current.file(it)).left }
        return Voice.detectKey(raw(true).map { Studio.level(it) }, raw(false))
    }

    /** Autotune on a drag bar, and ready mixes. */
    private fun voiceDialog(current: Project, t: Track) {
        player.stop()
        // Opening this for a track means it is singing.
        t.vocal = true
        val s = t.fx
        val box = column().apply { setPadding(dp(16), dp(8), dp(16), dp(8)); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        var dialog: AlertDialog? = null
        fun reopen() { current.save(); dialog?.dismiss(); voiceDialog(current, t) }
        box.addView(label("قوة الأوتوتون: اسحب الشريط", 16f, GOLD))
        slider(box, "بسيط ← وسط ← كامل", 0f, 1f, s.tune) { s.tune = it }
        bar(box, button("بدون", BACKGROUND) { s.tune = 0f; reopen() },
            button("بسيط", BACKGROUND) { s.tune = 0.25f; s.scale = 0; reopen() },
            button("وسط", BACKGROUND) { s.tune = 0.55f; s.scale = 0; reopen() },
            button("كامل", BACKGROUND) {
                // The hard effect sounds best on the song's own scale.
                work("جارٍ تحليل النغمات", { detectKey(current) }) { found ->
                    if (found != null) { s.key = found.first; s.scale = found.second }
                    s.tune = 1f
                    reopen()
                }
            })
        box.addView(label("مكسات عالمية", 16f, GOLD))
        MIXES.chunked(2).forEach { group ->
            bar(box, *group.map { mix -> button(mix.name, BACKGROUND) {
                s.applyMix(mix); current.save()
                work("جارٍ تطبيق «${mix.name}»", { Renderer.track(current, t) }) { player.play(it) }
            } }.toTypedArray())
        }
        bar(box, button("▶ استمع", GOLD) { work("جارٍ معالجة الصوت", { Renderer.track(current, t) }) { player.play(it) } },
            button("■ إيقاف", BACKGROUND) { player.stop() })
        dialog = AlertDialog.Builder(this).setTitle(t.name).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("تم", null)
            .setOnDismissListener { player.stop(); current.save() }
            .show()
    }

    private fun effects(current: Project, t: Track) {
        player.stop()
        val box = column().apply { setPadding(dp(16), dp(8), dp(16), dp(8)); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val s = t.fx
        fun title(text: String) = box.addView(label(text, 16f, GOLD))
        var dialog: AlertDialog? = null
        box.addView(button("✨ صوت الاستديو (بضغطة واحدة)", GOLD) {
            s.vocalPreset(); current.save(); dialog?.dismiss(); effects(current, t)
        })
        box.addView(CheckBox(this).apply {
            text = "هذا المسار غناء"; setTextColor(Color.WHITE); isChecked = t.vocal
            setOnCheckedChangeListener { _, on -> t.vocal = on }
        })
        bar(box, button("▶ استمع قبل", BACKGROUND) { player.play(Wav.read(current.file(t))) },
            button("▶ استمع بعد", BACKGROUND) { work("جارٍ معالجة الصوت", { Renderer.track(current, t) }) { player.play(it) } },
            button("■ إيقاف", BACKGROUND) { player.stop() })
        title("أنماط جاهزة للصوت")
        STYLES.chunked(3).forEach { group ->
            bar(box, *group.map { style ->
                button(style.name, BACKGROUND) { style.apply(s); current.save(); dialog?.dismiss(); effects(current, t) }
            }.toTypedArray())
        }
        spinner(box, "لون الصوت", COLORS_FX, s.color) { s.color = it }
        title("غرف الصوت")
        ROOMS.chunked(3).forEach { group ->
            bar(box, *group.map { room ->
                button(room.name, BACKGROUND) { s.enter(room); current.save(); dialog?.dismiss(); effects(current, t) }
            }.toTypedArray())
        }
        title("التنقية")
        box.addView(CheckBox(this).apply {
            text = "ضبط مستوى التسجيل تلقائيًا"; setTextColor(Color.WHITE); isChecked = s.level
            setOnCheckedChangeListener { _, on -> s.level = on }
        })
        slider(box, "إزالة الضجيج", 0f, 1f, s.denoise) { s.denoise = it }
        box.addView(CheckBox(this).apply {
            text = "قطع الترددات المنخفضة المزعجة"; setTextColor(Color.WHITE); isChecked = s.lowCut
            setOnCheckedChangeListener { _, on -> s.lowCut = on }
        })
        slider(box, "إزالة صدى الغرفة", 0f, 1f, s.deRoom) { s.deRoom = it }
        title("هندسة الاستديو")
        slider(box, "موازنة الترددات التلقائية", 0f, 1f, s.autoEq) { s.autoEq = it }
        slider(box, "تثبيت مستوى الصوت", 0f, 1f, s.ride) { s.ride = it }
        slider(box, "دفء الصوت", 0f, 1f, s.warmth) { s.warmth = it }
        slider(box, "إفساح الموسيقى للصوت (لمسار الموسيقى)", 0f, 1f, s.duck) { s.duck = it }
        title("تصحيح النغمة التلقائي (الأوتوتون)")
        box.addView(button("🎯 اكتشف المقام من الأغنية", BACKGROUND) {
            work("جارٍ تحليل النغمات", { detectKey(current) ?: error("لم أجد نغمات واضحة") }) { (key, scale) ->
                s.key = key; s.scale = scale; if (s.tune == 0f) s.tune = 0.45f
                current.save(); dialog?.dismiss(); effects(current, t)
                message("المقام المقترح", KEYS[key] + " " + SCALES[scale].first)
            }
        })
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
            .setOnDismissListener { player.stop(); current.save() }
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
                work("جارٍ التصدير", { export(this, render(), chosen, current.name) }) { saved ->
                    AlertDialog.Builder(this).setTitle("تم الحفظ").setMessage(saved.path)
                        .setPositiveButton("مشاركة") { _, _ ->
                            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(saved.mime)
                                .putExtra(Intent.EXTRA_STREAM, saved.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "مشاركة الأغنية"))
                        }
                        .setNegativeButton("إغلاق", null).show()
                }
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
        val old = current.tracks.firstOrNull { it.file == replacing }
        replacing = null
        work("جارٍ تجهيز الموسيقى", { Renderer.mix(current, old) }) { backing ->
            val t = Track("تسجيل ${current.tracks.size + 1}", current.newFile())
            t.vocal = true
            // Typical phone round-trip delay; adjustable afterwards with the sync slider.
            val from = if (old != null) maxOf(0f, old.offsetMs / 1000f) else cursor
            t.offsetMs = (from * 1000).toInt() - if (backing.size > 0) 120 else 0
            if (old != null) { copyFx(old, t); t.gain = old.gain; t.pan = old.pan; t.name = old.name }
            redo = old?.file
            try {
                recorder.start(current.file(t))
            } catch (e: Exception) {
                return@work message("تعذر التسجيل", e.message ?: "")
            }
            recording = t
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (backing.size > 0) player.play(backing, from)
            recordingScreen(t)
        }
    }

    private fun recordingScreen(t: Track) {
        val root = screen()
        root.gravity = Gravity.CENTER
        root.addView(label("● على الهواء", 26f, Color.RED).apply { gravity = Gravity.CENTER })
        val art = StudioArt(this)
        root.addView(art, LinearLayout.LayoutParams(MATCH, dp(220)))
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
                art.level = meter.progress / 100f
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
            val index = current.tracks.indexOfFirst { it.file == redo }
            if (index >= 0) {
                current.file(current.tracks[index]).delete()
                current.tracks[index] = t
            } else current.tracks.add(t)
            selected = t.file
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
