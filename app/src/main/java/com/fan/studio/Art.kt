package com.fan.studio

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** The studio scene: condenser microphone, headphones and level lights. [level] 0..1 drives the lights. */
class StudioArt(context: Context) : View(context) {
    var level = 0.45f
        set(value) { field = value; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val u = h / 100f
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(w / 2, h * 0.4f, w * 0.7f, Color.parseColor("#3A2A1A"), BACKGROUND, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(0f, 0f, w, h, 6 * u, 6 * u, paint)
        paint.shader = null
        // Level lights on both sides.
        for (side in 0..1) for (i in 0 until 10) {
            val x = if (side == 0) 5 * u else w - 17 * u
            val lit = i < level * 10
            paint.color = if (i >= 8) Color.parseColor("#EF4444") else if (i >= 6) GOLD else Color.parseColor("#34D399")
            paint.alpha = if (lit) 255 else 45
            val y = h - 12 * u - i * 7.5f * u
            canvas.drawRoundRect(x, y, x + 12 * u, y + 4.5f * u, u, u, paint)
        }
        paint.alpha = 255
        val cx = w / 2
        // Headphones around the microphone.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4 * u
        paint.color = Color.parseColor("#6B7280")
        canvas.drawArc(cx - 42 * u, 8 * u, cx + 42 * u, 92 * u, 180f, 180f, false, paint)
        paint.style = Paint.Style.FILL
        for (sign in intArrayOf(-1, 1)) {
            paint.color = Color.parseColor("#27272F")
            canvas.drawRoundRect(cx + sign * 42 * u - 9 * u, 42 * u, cx + sign * 42 * u + 9 * u, 74 * u, 7 * u, 7 * u, paint)
            paint.color = GOLD
            canvas.drawCircle(cx + sign * 42 * u, 58 * u, 3.5f * u, paint)
        }
        // Microphone body and grille.
        paint.shader = LinearGradient(cx - 14 * u, 0f, cx + 14 * u, 0f,
            intArrayOf(0xFF8A6D2A.toInt(), 0xFFF7DC8B.toInt(), 0xFF8A6D2A.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(cx - 14 * u, 14 * u, cx + 14 * u, 68 * u, 14 * u, 14 * u, paint)
        paint.shader = null
        paint.color = 0x88000000.toInt()
        paint.strokeWidth = 0.7f * u
        var y = 20f
        while (y < 44) { canvas.drawLine(cx - 12 * u, y * u, cx + 12 * u, y * u, paint); y += 3.5f }
        for (x in -10..10 step 5) canvas.drawLine(cx + x * u, 17 * u, cx + x * u, 45 * u, paint)
        paint.color = Color.parseColor("#1F1F27")
        canvas.drawRect(cx - 15 * u, 46 * u, cx + 15 * u, 50 * u, paint)
        paint.color = GOLD
        paint.textSize = 12 * u
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText("فن", cx, 63 * u, paint)
        // Stand.
        paint.color = Color.parseColor("#6B7280")
        canvas.drawRect(cx - 2 * u, 68 * u, cx + 2 * u, 88 * u, paint)
        canvas.drawRoundRect(cx - 18 * u, 87 * u, cx + 18 * u, 92 * u, 3 * u, 3 * u, paint)
    }
}

/** A mixing-desk fader. Value runs from 0 to 2, with unity in the middle. */
class Fader(context: Context, private var value: Float, private val color: Int, private val changed: (Float) -> Unit) : View(context) {
    var meter = 0f
        set(v) { field = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val x = width * 0.4f
        val pad = width * 0.25f
        val travel = height - 2 * pad
        paint.color = Color.BLACK
        canvas.drawRoundRect(x - 5, pad, x + 5, height - pad, 5f, 5f, paint)
        paint.color = Color.GRAY
        for (i in 0..10) canvas.drawLine(x - width * 0.2f, pad + travel * i / 10, x - width * 0.12f, pad + travel * i / 10, paint)
        // Level meter beside the slot.
        paint.color = 0xFF26262E.toInt()
        canvas.drawRect(width * 0.78f, pad, width * 0.9f, height - pad, paint)
        paint.color = if (meter > 0.92f) Color.RED else Color.parseColor("#34D399")
        canvas.drawRect(width * 0.78f, height - pad - travel * meter.coerceIn(0f, 1f), width * 0.9f, height - pad, paint)
        val y = height - pad - travel * value / 2
        paint.color = 0xFFD1D5DB.toInt()
        canvas.drawRoundRect(x - width * 0.26f, y - pad * 0.45f, x + width * 0.26f, y + pad * 0.45f, 8f, 8f, paint)
        paint.color = color
        canvas.drawRect(x - width * 0.26f, y - 3, x + width * 0.26f, y + 3, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(true)
        val pad = width * 0.25f
        value = ((height - pad - event.y) / (height - 2 * pad) * 2).coerceIn(0f, 2f)
        changed(value)
        invalidate()
        return true
    }
}

/** A rotary knob from -1 to 1; drag up and down to turn it. */
class Knob(context: Context, private var value: Float, private val changed: (Float) -> Unit) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastY = 0f

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) * 0.8f
        paint.color = 0xFF3F3F4A.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = 0xFF18181F.toInt()
        canvas.drawCircle(cx, cy, r * 0.75f, paint)
        val angle = Math.toRadians(-90.0 + value * 135)
        paint.color = GOLD
        paint.strokeWidth = r * 0.14f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(cx, cy, cx + (cos(angle) * r * 0.72).toFloat(), cy + (sin(angle) * r * 0.72).toFloat(), paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(true)
        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            value = (value + (lastY - event.y) / (height * 1.5f)).coerceIn(-1f, 1f)
            changed(value)
            invalidate()
        }
        lastY = event.y
        return true
    }
}
