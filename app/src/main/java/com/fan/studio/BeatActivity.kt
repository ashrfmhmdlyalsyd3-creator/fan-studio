package com.fan.studio

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.File

/** Step sequencer: tap a square to place a hit; on pitched rows each tap steps through the notes. */
class BeatActivity : Activity() {
    private val player = Player()
    private var pattern = 0
    private var bpm = PATTERNS[0].bpm
    private var bars = 8
    private var key = 0
    private var grid = load(PATTERNS[0])
    private val pitched = setOf(5, 11, 12)

    private fun load(p: Pattern) = MutableList(INSTRUMENTS.size) { (p.hits[it] ?: ".".repeat(p.steps)).toCharArray() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (intent.getBooleanExtra("instruments", false)) {
            // An empty board with a short melody to start from; the instrument rows come first.
            grid = MutableList(INSTRUMENTS.size) { ".".repeat(16).toCharArray() }
            grid[11] = "0...2...4...2...".toCharArray()
        }
        show()
    }

    override fun onStop() {
        super.onStop()
        player.stop()
    }

    private fun render(count: Int) = Beats.render(grid.map { String(it) }, bpm, count, key)

    private fun show() {
        val root = screen()
        root.addView(label("صانع الإيقاع", 20f, GOLD))
        var ready = false
        spinner(root, "النمط", PATTERNS.map { it.name }, pattern) {
            if (ready && it != pattern) {
                player.stop()
                pattern = it
                bpm = PATTERNS[it].bpm
                grid = load(PATTERNS[it])
                show()
            }
            ready = true
        }
        slider(root, "السرعة (نبضة في الدقيقة)", 60f, 180f, bpm.toFloat()) { bpm = it.toInt() }
        spinner(root, "النغمة الأساسية", KEYS, key) { key = it }

        val rows = column()
        rows.layoutDirection = View.LAYOUT_DIRECTION_LTR
        val order = if (intent.getBooleanExtra("instruments", false)) listOf(11, 12, 5) + (grid.indices - setOf(11, 12, 5))
        else grid.indices.toList()
        order.forEach { instrument ->
            val cells = grid[instrument]
            val line = row()
            line.addView(label(INSTRUMENTS[instrument], 12f).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(80), dp(40)))
            cells.forEachIndexed { step, _ ->
                lateinit var cell: Button
                fun paint() {
                    val c = cells[step]
                    cell.text = if (c.isDigit()) "${c - '0' + 1}" else ""
                    val off = if ((step / if (cells.size == 12) 3 else 4) % 2 == 0) CARD else Color.parseColor("#2A2A35")
                    cell.background = shape(if (c == '.') off else GOLD, 6)
                    cell.setTextColor(Color.BLACK)
                }
                cell = button("") {
                    val c = cells[step]
                    cells[step] = if (instrument in pitched) {
                        if (c == '.') '0' else if (c >= '4') '.' else c + 1
                    } else if (c == '.') 'x' else '.'
                    paint()
                }
                cell.setPadding(0, 0, 0, 0)
                paint()
                line.addView(cell, LinearLayout.LayoutParams(dp(36), dp(38)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            }
            rows.addView(line)
        }
        val sideways = HorizontalScrollView(this).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR; addView(rows) }
        root.addView(ScrollView(this).apply { addView(sideways) }, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val counts = listOf(4, 8, 16, 32)
        spinner(root, "عدد المازورات", counts.map { "$it" }, counts.indexOf(bars)) { bars = counts[it] }
        bar(root,
            button("▶ تجربة") { work("جارٍ التوليد", { render(4) }) { player.play(it) } },
            button("■ إيقاف") { player.stop() },
            button("إضافة للمشروع", GOLD) { add() })
    }

    private fun add() {
        player.stop()
        val id = intent.getStringExtra("project") ?: return finish()
        work("جارٍ إضافة الإيقاع", {
            val project = Project.load(File(Project.root(this), id)) ?: error("المشروع غير موجود")
            val title = if (intent.getBooleanExtra("instruments", false)) "آلة موسيقية" else "إيقاع: ${PATTERNS[pattern].name}"
            val t = Track(title, project.newFile())
            Wav.write(project.file(t), render(bars))
            project.tracks.add(t)
            project.save()
        }) { finish() }
    }
}
