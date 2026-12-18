package com.george.pulsefeed.radar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class SkyRadarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var aircraft: List<AircraftBlip> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var headingDeg: Float = 0f

    private var sweepAngle = 0f
    private var running = false

    private val bgCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B111A")
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E3147")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#152436")
        strokeWidth = 1.5f
    }
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val sweepLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        strokeWidth = 3f
    }
    private val blipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10E88A")
        style = Paint.Style.FILL
    }
    private val blipVectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8810E88A")
        strokeWidth = 2.5f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8B9BB4")
        textSize = 24f
        typeface = Typeface.MONOSPACE
    }
    private val callsignPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        textSize = 22f
        typeface = Typeface.MONOSPACE
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            sweepAngle = (sweepAngle + 2.2f) % 360f
            invalidate()
            postOnAnimation(this)
        }
    }

    fun startSweep() {
        if (running) return
        running = true
        postOnAnimation(ticker)
    }

    fun stopSweep() {
        running = false
        removeCallbacks(ticker)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy) - 24f
        if (radius <= 20f) return

        // Base scope disc
        canvas.drawCircle(cx, cy, radius, bgCirclePaint)

        // Concentric range rings (15km, 30km, 50km)
        canvas.drawCircle(cx, cy, radius * 0.30f, ringPaint)
        canvas.drawCircle(cx, cy, radius * 0.60f, ringPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)

        // Crosshairs
        canvas.drawLine(cx - radius, cy, cx + radius, cy, crossPaint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, crossPaint)

        // Rotating sweep wedge
        canvas.save()
        canvas.rotate(sweepAngle, cx, cy)
        sweepPaint.shader = SweepGradient(
            cx, cy,
            intArrayOf(
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                Color.parseColor("#1800E5FF"),
                Color.parseColor("#5500E5FF")
            ),
            floatArrayOf(0f, 0.78f, 0.94f, 1f)
        )
        canvas.drawCircle(cx, cy, radius, sweepPaint)
        canvas.drawLine(cx, cy, cx + radius, cy, sweepLinePaint)
        canvas.restore()

        // Cardinal markers rotated by compass heading
        canvas.save()
        canvas.rotate(-headingDeg, cx, cy)
        labelPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("N", cx, cy - radius + 24f, labelPaint)
        canvas.drawText("S", cx, cy + radius - 10f, labelPaint)
        canvas.drawText("E", cx + radius - 16f, cy + 8f, labelPaint)
        canvas.drawText("W", cx - radius + 16f, cy + 8f, labelPaint)

        // Plot aircraft blips
        val maxRangeKm = 50.0
        aircraft.take(40).forEachIndexed { idx, ac ->
            val normDist = (ac.distanceKm / maxRangeKm).coerceIn(0.0, 0.96).toFloat()
            val rad = Math.toRadians(ac.bearingDeg - 90.0)
            val px = cx + (cos(rad) * radius * normDist).toFloat()
            val py = cy + (sin(rad) * radius * normDist).toFloat()

            // Velocity heading tick
            val tRad = Math.toRadians(ac.trackDeg - 90.0)
            canvas.drawLine(px, py, px + (cos(tRad) * 16f).toFloat(), py + (sin(tRad) * 16f).toFloat(), blipVectorPaint)
            canvas.drawCircle(px, py, if (idx < 5) 6.5f else 4.5f, blipPaint)

            if (idx < 6) {
                canvas.drawText(ac.callsign, px + 10f, py - 6f, callsignPaint)
            }
        }
        canvas.restore()

        // Center dot (user position)
        canvas.drawCircle(cx, cy, 5f, sweepLinePaint)
    }
}
