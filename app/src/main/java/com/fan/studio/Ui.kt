package com.fan.studio

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.*
import kotlin.math.roundToInt

const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
val GOLD = Color.parseColor("#E9B949")
val BACKGROUND = Color.parseColor("#0E0E12")
val CARD = Color.parseColor("#1C1C24")

fun Activity.dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

fun Activity.shape(color: Int, radius: Int = 14) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

fun Activity.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Activity.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

fun Activity.screen(): LinearLayout {
    val root = column()
    root.layoutDirection = View.LAYOUT_DIRECTION_RTL
    root.setBackgroundColor(BACKGROUND)
    root.setOnApplyWindowInsetsListener { view, insets ->
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            view.setPadding(bars.left + dp(12), bars.top + dp(8), bars.right + dp(12), bars.bottom + dp(8))
        } else view.setPadding(dp(12), dp(8), dp(12), dp(8))
        insets
    }
    root.fitsSystemWindows = android.os.Build.VERSION.SDK_INT < 30
    setContentView(root)
    return root
}

fun Activity.label(text: String, size: Float = 15f, color: Int = Color.WHITE) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(color)
    setPadding(dp(4), dp(6), dp(4), dp(6))
}

fun Activity.button(text: String, fill: Int = CARD, action: () -> Unit) = Button(this).apply {
    this.text = text
    isAllCaps = false
    setTextColor(if (fill == GOLD) Color.BLACK else Color.WHITE)
    background = shape(fill)
    stateListAnimator = null
    minWidth = 0
    minimumWidth = 0
    setPadding(dp(14), 0, dp(14), 0)
    setOnClickListener { action() }
}

/** Adds views side by side with equal widths. */
fun Activity.bar(parent: LinearLayout, vararg views: View) {
    val line = row()
    views.forEach { line.addView(it, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
    parent.addView(line)
}

fun Activity.slider(parent: LinearLayout, title: String, min: Float, max: Float, value: Float, unit: String = "", set: (Float) -> Unit) {
    val text = label("", 13f, Color.LTGRAY)
    fun show(v: Float) { text.text = "$title: ${(v * 100).roundToInt() / 100f}$unit" }
    val seek = SeekBar(this)
    seek.max = 200
    seek.progress = ((value - min) / (max - min) * 200).roundToInt()
    seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
            if (!user) return
            val v = min + (max - min) * p / 200f
            show(v)
            set(v)
        }
        override fun onStartTrackingTouch(s: SeekBar?) {}
        override fun onStopTrackingTouch(s: SeekBar?) {}
    })
    show(value)
    parent.addView(text)
    parent.addView(seek)
}

fun Activity.spinner(parent: LinearLayout, title: String, items: List<String>, selected: Int, set: (Int) -> Unit = {}): Spinner {
    parent.addView(label(title, 13f, Color.LTGRAY))
    val spinner = Spinner(this)
    spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, items)
    spinner.setSelection(selected)
    spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p: AdapterView<*>?, v: View?, position: Int, id: Long) = set(position)
        override fun onNothingSelected(p: AdapterView<*>?) {}
    }
    parent.addView(spinner)
    return spinner
}

fun Activity.message(title: String, body: String = "") {
    AlertDialog.Builder(this).setTitle(title).setMessage(body).setPositiveButton("موافق", null).show()
}

fun Activity.confirm(title: String, done: () -> Unit) {
    AlertDialog.Builder(this).setTitle(title).setPositiveButton("نعم") { _, _ -> done() }.setNegativeButton("إلغاء", null).show()
}

/** Runs heavy audio work off the main thread behind a waiting dialog. */
fun <T> Activity.work(title: String, task: () -> T, done: (T) -> Unit) {
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    val waiting = AlertDialog.Builder(this).setTitle(title).setView(ProgressBar(this)).setCancelable(false).show()
    Thread {
        val result = try {
            Result.success(task())
        } catch (e: Throwable) {
            Result.failure(e)
        }
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            waiting.dismiss()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            result.onSuccess(done).onFailure {
                message("تعذر إتمام العملية", if (it is OutOfMemoryError) "ذاكرة الهاتف لا تكفي. قصّر المقطع." else it.message ?: "")
            }
        }
    }.start()
}

val TRACK_COLORS = listOf("#E9B949", "#34D399", "#60A5FA", "#F472B6", "#A78BFA", "#FB923C").map { Color.parseColor(it) }

fun Activity.icon(res: Int, tint: Int = Color.WHITE, size: Int = 24) = ImageView(this).apply {
    setImageResource(res)
    setColorFilter(tint)
    scaleType = ImageView.ScaleType.FIT_CENTER
    layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
}

/** Icon with a caption underneath. */
fun Activity.tile(res: Int, text: String, tint: Int = Color.WHITE, action: () -> Unit) = column().apply {
    gravity = Gravity.CENTER
    setPadding(dp(4), dp(8), dp(4), dp(8))
    addView(icon(res, tint, 26))
    addView(label(text, 12f, Color.LTGRAY).apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(0, dp(4), 0, 0) })
    isClickable = true
    setOnClickListener { action() }
}

/** A round transport button. */
fun Activity.round(res: Int, description: String, fill: Int, size: Int, action: () -> Unit) = ImageView(this).apply {
    setImageResource(res)
    contentDescription = description
    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill) }
    setColorFilter(if (fill == GOLD) Color.BLACK else Color.WHITE)
    val pad = dp(size / 4)
    // Five buttons (276 dp) must fit side by side on narrow phones too.
    val side = (((resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt() - 276) / 10).coerceIn(2, 12)
    setPadding(pad, pad, pad, pad)
    layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { setMargins(dp(side), dp(4), dp(side), dp(4)) }
    setOnClickListener { action() }
}

/** What the timeline needs to know about a recording. */
class Wave(val peaks: FloatArray, val seconds: Float)

fun peaksOf(audio: Audio, count: Int = 400) = FloatArray(count) { i ->
    var p = 0f
    var j = (i.toLong() * audio.size / count).toInt()
    val end = ((i + 1L) * audio.size / count).toInt()
    while (j < end) {
        p = maxOf(p, kotlin.math.abs(audio.left[j]))
        j += 16
    }
    p
}

/** A coloured block on the timeline with the waveform inside. */
class ClipView(context: Context, private val peaks: FloatArray, private val color: Int, private val selectedClip: Boolean) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = if (selectedClip) 110 else 60
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 16f, 16f, paint)
        paint.color = color
        paint.strokeWidth = 2f
        val middle = height / 2f
        var x = 2f
        while (x < width - 2) {
            val h = maxOf(1f, peaks[(x / width * peaks.size).toInt().coerceIn(0, peaks.size - 1)].coerceAtMost(1f) * middle * 0.9f)
            canvas.drawLine(x, middle - h, x, middle + h, paint)
            x += 4f
        }
        if (selectedClip) {
            paint.style = Paint.Style.STROKE
            paint.color = Color.WHITE
            canvas.drawRoundRect(1f, 1f, width - 1f, height - 1f, 16f, 16f, paint)
        }
    }
}

/** Second marks above the lanes. */
class Ruler(context: Context, private val secondWidth: Float) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GRAY; textSize = 10 * resources.displayMetrics.scaledDensity }
    override fun onDraw(canvas: Canvas) {
        var second = 0
        while (second * secondWidth < width) {
            val x = second * secondWidth
            canvas.drawLine(x, height * 0.7f, x, height.toFloat(), paint)
            if (second % 5 == 0) canvas.drawText("%d:%02d".format(second / 60, second % 60), x + 4, height * 0.6f, paint)
            second++
        }
    }
}
