package com.george.pulsefeed.grid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

class EnergyChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var prices: List<HourlyPrice> = emptyList()
    private var currentHour: Int = 0
    private var avgPrice: Double = 0.0
    private var selectedIndex: Int = -1

    var onHourScrubbed: ((HourlyPrice?) -> Unit)? = null

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3300E5FF")
        style = Paint.Style.FILL
    }
    private val avgLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#668B9BB4")
        strokeWidth = 2f
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val gridLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A2433")
        strokeWidth = 1.5f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 26f
        typeface = Typeface.MONOSPACE
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        strokeWidth = 3f
    }

    private val barRect = RectF()

    fun setData(list: List<HourlyPrice>, nowHour: Int, avg: Double) {
        prices = list
        currentHour = nowHour
        avgPrice = avg
        selectedIndex = -1
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (prices.isEmpty()) return

        val padLeft = 16f
        val padRight = 16f
        val padTop = 28f
        val padBottom = 44f

        val chartW = width - padLeft - padRight
        val chartH = height - padTop - padBottom
        if (chartW <= 0f || chartH <= 0f) return

        val minVal = min(0.0, prices.minOf { it.priceEur })
        val maxVal = max(0.05, prices.maxOf { it.priceEur } * 1.12)
        val range = (maxVal - minVal).coerceAtLeast(0.05)

        // Subtle horizontal grid lines
        for (i in 0..3) {
            val y = padTop + chartH * (i / 3f)
            canvas.drawLine(padLeft, y, width - padRight, y, gridLinePaint)
        }

        // Average price dashed line
        val avgNorm = ((avgPrice - minVal) / range).toFloat().coerceIn(0f, 1f)
        val avgY = padTop + chartH * (1f - avgNorm)
        canvas.drawLine(padLeft, avgY, width - padRight, avgY, avgLinePaint)

        val count = prices.size
        val slotW = chartW / count
        val barW = (slotW * 0.68f).coerceAtLeast(4f)
        val baselineNorm = ((0.0 - minVal) / range).toFloat().coerceIn(0f, 1f)
        val baselineY = padTop + chartH * (1f - baselineNorm)

        val lowThreshold = avgPrice * 0.88
        val highThreshold = avgPrice * 1.12

        prices.forEachIndexed { idx, item ->
            val cx = padLeft + slotW * idx + slotW / 2f
            val norm = ((item.priceEur - minVal) / range).toFloat().coerceIn(0f, 1f)
            val yVal = padTop + chartH * (1f - norm)

            val isNow = item.hourLocal == currentHour
            val isSelected = idx == selectedIndex

            if (isSelected || isNow) {
                canvas.drawRect(
                    padLeft + slotW * idx,
                    padTop,
                    padLeft + slotW * (idx + 1),
                    padTop + chartH,
                    highlightPaint
                )
            }

            barPaint.color = when {
                isSelected -> Color.parseColor("#00E5FF")
                item.priceEur <= 0.0 -> Color.parseColor("#10E88A")
                item.priceEur <= lowThreshold -> Color.parseColor("#10E88A")
                item.priceEur >= highThreshold -> Color.parseColor("#FF4D6D")
                else -> Color.parseColor("#38BDF8")
            }
            barPaint.alpha = if (isNow || isSelected) 255 else 190

            val top = min(yVal, baselineY)
            val bottom = max(yVal, baselineY).coerceAtLeast(top + 6f)
            barRect.set(cx - barW / 2f, top, cx + barW / 2f, bottom)
            canvas.drawRoundRect(barRect, 6f, 6f, barPaint)

            if (isNow) {
                canvas.drawCircle(cx, top - 10f, 5f, markerPaint)
            }

            if (item.hourLocal % 6 == 0 || idx == count - 1) {
                val lbl = String.format("%02d", item.hourLocal)
                labelPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(lbl, cx, height - 10f, labelPaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (prices.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val padLeft = 16f
                val chartW = (width - 32f).coerceAtLeast(1f)
                val idx = (((event.x - padLeft) / chartW) * prices.size).toInt()
                    .coerceIn(0, prices.size - 1)
                if (idx != selectedIndex) {
                    selectedIndex = idx
                    onHourScrubbed?.invoke(prices[idx])
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                selectedIndex = -1
                onHourScrubbed?.invoke(null)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
