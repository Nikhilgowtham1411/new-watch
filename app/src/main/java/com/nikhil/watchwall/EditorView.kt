package com.nikhil.watchwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class EditorView(context: Context) : View(context) {

    var photo: Bitmap? = null
    var outW = 360
    var outH = 360
    var round = true

    // photo transform: zoom relative to "cover", offsets as fraction of W/H
    var zoom = 1f
    var offX = 0f
    var offY = 0f

    var clockMode = false
    var clockX = 0.5f
    var clockY = 0.5f
    var clockSize = 0.28f // fraction of width
    var clockStyle = 0
    var clockFont = 0
    var clockColor = Color.WHITE
    var clockAlpha = 255
    var showDate = false
    var use24 = true
    var bake = false

    var onClockSizeChanged: ((Float) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xCCFFFFFF.toInt()
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val bezel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF3A3A42.toInt()
    }

    private var lastX = 0f
    private var lastY = 0f
    private var k = 1f
    private var ox = 0f
    private var oy = 0f

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            if (clockMode) {
                clockSize = (clockSize * d.scaleFactor).coerceIn(0.08f, 0.6f)
                onClockSizeChanged?.invoke(clockSize)
            } else {
                zoom = (zoom * d.scaleFactor).coerceIn(1f, 6f)
                clamp()
            }
            invalidate()
            return true
        }
    })

    fun resetPhoto() {
        zoom = 1f
        offX = 0f
        offY = 0f
        invalidate()
    }

    private fun clamp() {
        val p = photo ?: return
        val cover = max(outW.toFloat() / p.width, outH.toFloat() / p.height)
        val s = cover * zoom
        val maxX = max(0f, (p.width * s - outW) / 2f) / outW
        val maxY = max(0f, (p.height * s - outH) / 2f) / outH
        offX = offX.coerceIn(-maxX, maxX)
        offY = offY.coerceIn(-maxY, maxY)
    }

    fun exportBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        render(Canvas(bmp), outW, outH, bake, false)
        return bmp
    }

    private fun shapePath(): Path {
        val path = Path()
        if (round) {
            path.addOval(0f, 0f, outW.toFloat(), outH.toFloat(), Path.Direction.CW)
        } else {
            val r = min(outW, outH) * 0.2f
            path.addRoundRect(0f, 0f, outW.toFloat(), outH.toFloat(), r, r, Path.Direction.CW)
        }
        return path
    }

    override fun onDraw(canvas: Canvas) {
        val W = outW
        val H = outH
        k = min(width.toFloat() / W, height.toFloat() / H) * 0.94f
        ox = (width - W * k) / 2f
        oy = (height - H * k) / 2f
        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(k, k)
        val path = shapePath()
        canvas.save()
        canvas.clipPath(path)
        render(canvas, W, H, true, true)
        canvas.restore()
        bezel.strokeWidth = 10f / k
        canvas.drawPath(path, bezel)
        canvas.restore()
    }

    fun render(c: Canvas, W: Int, H: Int, drawClock: Boolean, preview: Boolean) {
        c.drawColor(if (photo == null) 0xFF1B1B20.toInt() else Color.BLACK)
        val p = photo
        if (p != null) {
            val cover = max(W.toFloat() / p.width, H.toFloat() / p.height)
            val s = cover * zoom
            val cx = W / 2f + offX * W
            val cy = H / 2f + offY * H
            val m = Matrix()
            m.postScale(s, s)
            m.postTranslate(cx - p.width * s / 2f, cy - p.height * s / 2f)
            c.drawBitmap(p, m, paint)
        } else if (preview) {
            textPaint.typeface = Typeface.DEFAULT
            textPaint.color = 0xFF888890.toInt()
            textPaint.alpha = 255
            textPaint.textSize = W * 0.07f
            c.drawText("Pick a photo", W / 2f, H / 2f + W * 0.12f, textPaint)
        }
        if (drawClock) drawClockOn(c, W, H, preview)
    }

    private fun two(n: Int) = if (n < 10) "0$n" else "$n"

    private fun drawClockOn(c: Canvas, W: Int, H: Int, preview: Boolean) {
        val cal = Calendar.getInstance()
        val cx = clockX * W
        val cy = clockY * H
        val ts = clockSize * W
        textPaint.typeface = when (clockFont) {
            0 -> Typeface.create("sans-serif", Typeface.BOLD)
            1 -> Typeface.create("sans-serif-thin", Typeface.NORMAL)
            2 -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            3 -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            else -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        textPaint.color = clockColor
        textPaint.alpha = clockAlpha
        linePaint.color = clockColor
        linePaint.alpha = clockAlpha

        var h = if (use24) cal.get(Calendar.HOUR_OF_DAY) else cal.get(Calendar.HOUR)
        if (!use24 && h == 0) h = 12
        val mi = cal.get(Calendar.MINUTE)
        val b = RectF()

        when (clockStyle) {
            0 -> {
                textPaint.textSize = ts
                val fm = textPaint.fontMetrics
                val base = cy - (fm.ascent + fm.descent) / 2f
                val txt = two(h) + ":" + two(mi)
                c.drawText(txt, cx, base, textPaint)
                val w = textPaint.measureText(txt)
                b.set(cx - w / 2f, cy - ts * 0.4f, cx + w / 2f, cy + ts * 0.4f)
            }
            1 -> {
                textPaint.textSize = ts * 1.2f
                val fm = textPaint.fontMetrics
                val gap = ts * 1.0f
                val mid = (fm.ascent + fm.descent) / 2f
                c.drawText(two(h), cx, cy - gap / 2f - mid, textPaint)
                c.drawText(two(mi), cx, cy + gap / 2f - mid, textPaint)
                val w = max(textPaint.measureText(two(h)), textPaint.measureText(two(mi)))
                b.set(cx - w / 2f, cy - gap, cx + w / 2f, cy + gap)
            }
            else -> {
                val r = ts * 0.9f
                linePaint.strokeWidth = max(2f, r * 0.04f)
                c.drawCircle(cx, cy, r, linePaint)
                for (i in 0 until 12) {
                    val a = i * PI / 6.0
                    val r1 = r * 0.88f
                    val r2 = r * 0.97f
                    c.drawLine(
                        cx + (sin(a) * r1).toFloat(), cy - (cos(a) * r1).toFloat(),
                        cx + (sin(a) * r2).toFloat(), cy - (cos(a) * r2).toFloat(), linePaint
                    )
                }
                val hh = cal.get(Calendar.HOUR) + mi / 60.0
                val ah = hh * PI / 6.0
                val am = mi * PI / 30.0
                linePaint.strokeWidth = r * 0.07f
                c.drawLine(cx, cy, cx + (sin(ah) * r * 0.5).toFloat(), cy - (cos(ah) * r * 0.5).toFloat(), linePaint)
                linePaint.strokeWidth = r * 0.045f
                c.drawLine(cx, cy, cx + (sin(am) * r * 0.78).toFloat(), cy - (cos(am) * r * 0.78).toFloat(), linePaint)
                b.set(cx - r, cy - r, cx + r, cy + r)
            }
        }

        if (showDate) {
            val sz = if (clockStyle == 2) ts * 0.26f else ts * 0.3f
            textPaint.textSize = sz
            val fm = textPaint.fontMetrics
            val dy = b.bottom + sz * 0.9f
            val txt = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(cal.time).uppercase()
            c.drawText(txt, cx, dy - (fm.ascent + fm.descent) / 2f, textPaint)
            val w = textPaint.measureText(txt)
            b.union(cx - w / 2f, dy - sz / 2f, cx + w / 2f, dy + sz / 2f)
        }

        if (preview) {
            val pad = ts * 0.12f
            b.inset(-pad, -pad)
            dashPaint.strokeWidth = 2f / k
            c.drawRoundRect(b, pad, pad, dashPaint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                val i = if (e.actionMasked == MotionEvent.ACTION_POINTER_UP) (if (e.actionIndex == 0) 1 else 0) else 0
                lastX = e.getX(i)
                lastY = e.getY(i)
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount == 1 && !scaler.isInProgress) {
                    val dx = (e.x - lastX) / k
                    val dy = (e.y - lastY) / k
                    if (clockMode) {
                        clockX = (clockX + dx / outW).coerceIn(0f, 1f)
                        clockY = (clockY + dy / outH).coerceIn(0f, 1f)
                    } else {
                        offX += dx / outW
                        offY += dy / outH
                        clamp()
                    }
                    invalidate()
                }
                lastX = e.x
                lastY = e.y
            }
        }
        return true
    }
}
