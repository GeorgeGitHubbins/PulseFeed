package com.george.pulsefeed.lab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class SimMode { BOIDS, PHYSARUM, SIR_WAVE }

class ComplexSystemsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var mode: SimMode = SimMode.BOIDS
        set(value) {
            field = value
            resetSimulation()
        }

    // Tunable parameters (0f..1f)
    var paramPrimary: Float = 0.55f   // Cohesion / Trail Persistence / Contagion Radius
    var paramSecondary: Float = 0.50f // Speed / Sensor Angle / Recovery Speed
    var sensorsEnabled: Boolean = true

    // Live hardware sensor inputs
    var tiltX: Float = 0f // -1..1
    var tiltY: Float = 0f // -1..1
    var magStrengthUt: Float = 45f

    var onHudUpdate: ((String) -> Unit)? = null

    private var running = false
    private var frameCount = 0
    private var lastFpsTime = System.currentTimeMillis()
    private var currentFps = 60

    // Touch attractor / spawner
    private var touchActive = false
    private var touchX = 0f
    private var touchY = 0f

    // --- BOIDS & SIR Agents ---
    private class Agent(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var state: Int = 0, // 0=Susceptible/Boid, 1=Infected/Predator, 2=Recovered
        var timer: Int = 0
    )

    private val agents = mutableListOf<Agent>()

    // --- PHYSARUM Slime Mold ---
    private val gridW = 108
    private val gridH = 144
    private var trail = FloatArray(gridW * gridH)
    private var trailNext = FloatArray(gridW * gridH)
    private val trailPixels = IntArray(gridW * gridH)
    private val trailBitmap: Bitmap = Bitmap.createBitmap(gridW, gridH, Bitmap.Config.ARGB_8888)
    private val destRect = Rect()
    private class MoldAgent(var x: Float, var y: Float, var angle: Float)
    private val moldAgents = mutableListOf<MoldAgent>()
    private val foodNodes = mutableListOf<Pair<Float, Float>>()

    // Paints
    private val bgPaint = Paint().apply { color = Color.parseColor("#080B10") }
    private val gridPaint = Paint().apply {
        color = Color.parseColor("#111827")
        strokeWidth = 1.5f
    }
    private val boidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        strokeWidth = 3.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val predatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF4D6D")
        style = Paint.Style.FILL
    }
    private val recoveredPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10E88A")
        style = Paint.Style.FILL
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#33FF4D6D")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val touchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4400E5FF")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val foodPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFB020")
        style = Paint.Style.FILL
    }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            stepSimulation()
            invalidate()
            postOnAnimation(this)
        }
    }

    fun start() {
        if (running) return
        running = true
        lastFpsTime = System.currentTimeMillis()
        frameCount = 0
        postOnAnimation(frameRunnable)
    }

    fun stop() {
        running = false
        removeCallbacks(frameRunnable)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        destRect.set(0, 0, w, h)
        if (w > 0 && h > 0) resetSimulation()
    }

    fun resetSimulation() {
        val w = width.coerceAtLeast(300).toFloat()
        val h = height.coerceAtLeast(300).toFloat()
        agents.clear()
        moldAgents.clear()
        foodNodes.clear()
        trail.fill(0f)
        trailNext.fill(0f)

        when (mode) {
            SimMode.BOIDS -> {
                repeat(115) {
                    val ang = Random.nextFloat() * (2f * PI.toFloat())
                    val spd = 3f + Random.nextFloat() * 2.5f
                    agents.add(Agent(Random.nextFloat() * w, Random.nextFloat() * h, cos(ang) * spd, sin(ang) * spd, 0))
                }
                repeat(3) {
                    agents.add(Agent(Random.nextFloat() * w, Random.nextFloat() * h, 2f, -2f, 1))
                }
            }
            SimMode.PHYSARUM -> {
                val cx = gridW / 2f
                val cy = gridH / 2f
                repeat(650) {
                    val ang = Random.nextFloat() * (2f * PI.toFloat())
                    val r = Random.nextFloat() * (gridW * 0.38f)
                    moldAgents.add(MoldAgent(cx + cos(ang) * r, cy + sin(ang) * r, ang + PI.toFloat()))
                }
                // Seed 4 initial cities/food nodes
                foodNodes.add(Pair(gridW * 0.25f, gridH * 0.28f))
                foodNodes.add(Pair(gridW * 0.75f, gridH * 0.28f))
                foodNodes.add(Pair(gridW * 0.28f, gridH * 0.72f))
                foodNodes.add(Pair(gridW * 0.72f, gridH * 0.72f))
            }
            SimMode.SIR_WAVE -> {
                repeat(135) { i ->
                    val ang = Random.nextFloat() * (2f * PI.toFloat())
                    val spd = 1.6f + Random.nextFloat() * 1.8f
                    val st = if (i < 4) 1 else 0
                    agents.add(Agent(Random.nextFloat() * w, Random.nextFloat() * h, cos(ang) * spd, sin(ang) * spd, st, 0))
                }
            }
        }
    }

    private fun stepSimulation() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        when (mode) {
            SimMode.BOIDS -> stepBoids(w, h)
            SimMode.PHYSARUM -> stepPhysarum()
            SimMode.SIR_WAVE -> stepSir(w, h)
        }

        frameCount++
        val now = System.currentTimeMillis()
        if (now - lastFpsTime >= 500) {
            currentFps = ((frameCount * 1000L) / (now - lastFpsTime).coerceAtLeast(1)).toInt()
            frameCount = 0
            lastFpsTime = now
            val hud = when (mode) {
                SimMode.BOIDS -> "${currentFps} FPS • 115 BOIDS • MAG ${magStrengthUt.toInt()}μT"
                SimMode.PHYSARUM -> "${currentFps} FPS • ${moldAgents.size} SLIME • ${foodNodes.size} NODES"
                SimMode.SIR_WAVE -> {
                    val s = agents.count { it.state == 0 }
                    val inf = agents.count { it.state == 1 }
                    val r = agents.count { it.state == 2 }
                    "${currentFps} FPS • S:$s  I:$inf  R:$r"
                }
            }
            onHudUpdate?.invoke(hud)
        }
    }

    private fun stepBoids(w: Float, h: Float) {
        val maxSpeed = 3.2f + paramSecondary * 5.2f
        val cohesionWeight = 0.008f + paramPrimary * 0.024f
        val magAnomaly = if (sensorsEnabled && magStrengthUt > 65f) ((magStrengthUt - 65f) / 50f).coerceIn(0f, 1.5f) else 0f

        for (i in agents.indices) {
            val a = agents[i]
            var sepX = 0f; var sepY = 0f
            var aliX = 0f; var aliY = 0f
            var cohX = 0f; var cohY = 0f
            var neighbors = 0

            if (a.state == 0) {
                for (j in agents.indices) {
                    if (i == j) continue
                    val o = agents[j]
                    val dx = o.x - a.x
                    val dy = o.y - a.y
                    val d2 = dx * dx + dy * dy
                    if (o.state == 1 && d2 < 14000f && d2 > 1f) {
                        // Flee predator
                        val d = sqrt(d2)
                        a.vx -= (dx / d) * 0.65f
                        a.vy -= (dy / d) * 0.65f
                    } else if (o.state == 0 && d2 < 5200f && d2 > 1f) {
                        if (d2 < 750f) {
                            sepX -= dx * 0.06f
                            sepY -= dy * 0.06f
                        }
                        aliX += o.vx
                        aliY += o.vy
                        cohX += o.x
                        cohY += o.y
                        neighbors++
                    }
                }
                if (neighbors > 0) {
                    a.vx += sepX + (aliX / neighbors - a.vx) * 0.05f + (cohX / neighbors - a.x) * cohesionWeight
                    a.vy += sepY + (aliY / neighbors - a.vy) * 0.05f + (cohY / neighbors - a.y) * cohesionWeight
                }
            } else {
                // Predator chases nearest boid
                var bestDist = Float.MAX_VALUE
                var tx = w / 2f; var ty = h / 2f
                for (o in agents) {
                    if (o.state != 0) continue
                    val d2 = (o.x - a.x) * (o.x - a.x) + (o.y - a.y) * (o.y - a.y)
                    if (d2 < bestDist) {
                        bestDist = d2; tx = o.x; ty = o.y
                    }
                }
                val d = hypot(tx - a.x, ty - a.y).coerceAtLeast(1f)
                a.vx += ((tx - a.x) / d) * 0.28f
                a.vy += ((ty - a.y) / d) * 0.28f
            }

            if (sensorsEnabled) {
                a.vx += tiltX * 0.25f
                a.vy += tiltY * 0.25f
                if (magAnomaly > 0f) {
                    val cx = w / 2f; val cy = h / 2f
                    val dx = a.x - cx; val dy = a.y - cy
                    val d = hypot(dx, dy).coerceAtLeast(1f)
                    a.vx += (-dy / d) * magAnomaly * 0.4f
                    a.vy += (dx / d) * magAnomaly * 0.4f
                }
            }

            if (touchActive) {
                val dx = touchX - a.x
                val dy = touchY - a.y
                val d = hypot(dx, dy).coerceAtLeast(20f)
                if (d < 340f) {
                    a.vx += (dx / d) * 0.45f
                    a.vy += (dy / d) * 0.45f
                }
            }

            val spdLimit = if (a.state == 1) maxSpeed * 1.08f else maxSpeed
            val spd = hypot(a.vx, a.vy).coerceAtLeast(0.01f)
            if (spd > spdLimit) {
                a.vx = (a.vx / spd) * spdLimit
                a.vy = (a.vy / spd) * spdLimit
            }

            a.x = (a.x + a.vx + w) % w
            a.y = (a.y + a.vy + h) % h
        }
    }

    private fun stepPhysarum() {
        val sensorAngle = 0.28f + paramSecondary * 0.65f
        val sensorDist = 4.5f
        val turnSpeed = 0.32f
        val stepSize = 1.05f + paramSecondary * 0.7f
        val decay = 0.84f + paramPrimary * 0.13f

        // Reinforce food nodes
        for ((fx, fy) in foodNodes) {
            val ix = fx.toInt().coerceIn(1, gridW - 2)
            val iy = fy.toInt().coerceIn(1, gridH - 2)
            for (dy in -1..1) {
                for (dx in -1..1) {
                    trail[(iy + dy) * gridW + (ix + dx)] = 1.0f
                }
            }
        }

        // Move slime agents
        for (m in moldAgents) {
            val f = sampleTrail(m.x + cos(m.angle) * sensorDist, m.y + sin(m.angle) * sensorDist)
            val l = sampleTrail(m.x + cos(m.angle - sensorAngle) * sensorDist, m.y + sin(m.angle - sensorAngle) * sensorDist)
            val r = sampleTrail(m.x + cos(m.angle + sensorAngle) * sensorDist, m.y + sin(m.angle + sensorAngle) * sensorDist)

            when {
                f > l && f > r -> {}
                f < l && f < r -> m.angle += (Random.nextFloat() - 0.5f) * 2f * turnSpeed
                l > r -> m.angle -= turnSpeed
                r > l -> m.angle += turnSpeed
            }

            if (sensorsEnabled) {
                val gx = tiltX * 0.18f
                val gy = tiltY * 0.18f
                m.x += cos(m.angle) * stepSize + gx
                m.y += sin(m.angle) * stepSize + gy
            } else {
                m.x += cos(m.angle) * stepSize
                m.y += sin(m.angle) * stepSize
            }

            if (m.x < 1f || m.x >= gridW - 1f) {
                m.x = m.x.coerceIn(1f, gridW - 2f)
                m.angle = PI.toFloat() - m.angle
            }
            if (m.y < 1f || m.y >= gridH - 1f) {
                m.y = m.y.coerceIn(1f, gridH - 2f)
                m.angle = -m.angle
            }

            val idx = m.y.toInt() * gridW + m.x.toInt()
            trail[idx] = (trail[idx] + 0.55f).coerceAtMost(1f)
        }

        // Diffuse & evaporate
        for (y in 1 until gridH - 1) {
            val row = y * gridW
            for (x in 1 until gridW - 1) {
                val sum = trail[row + x] +
                    trail[row + x - 1] + trail[row + x + 1] +
                    trail[row - gridW + x] + trail[row + gridW + x]
                val v = (sum * 0.2f * decay).coerceIn(0f, 1f)
                trailNext[row + x] = v
                val r = (8 + v * 12).toInt()
                val g = (11 + v * 224).toInt()
                val b = (16 + v * 239).toInt()
                trailPixels[row + x] = Color.rgb(r, g, b)
            }
        }
        val tmp = trail
        trail = trailNext
        trailNext = tmp
        trailBitmap.setPixels(trailPixels, 0, gridW, 0, 0, gridW, gridH)
    }

    private fun sampleTrail(x: Float, y: Float): Float {
        val ix = x.toInt().coerceIn(0, gridW - 1)
        val iy = y.toInt().coerceIn(0, gridH - 1)
        return trail[iy * gridW + ix]
    }

    private fun stepSir(w: Float, h: Float) {
        val contagionRadius = 26f + paramPrimary * 52f
        val r2 = contagionRadius * contagionRadius
        val recoverFrames = (280 - paramSecondary * 180).toInt().coerceAtLeast(60)

        for (a in agents) {
            if (sensorsEnabled) {
                a.vx = (a.vx + tiltX * 0.08f).coerceIn(-4f, 4f)
                a.vy = (a.vy + tiltY * 0.08f).coerceIn(-4f, 4f)
            }
            a.x += a.vx
            a.y += a.vy
            if (a.x < 12f || a.x > w - 12f) a.vx = -a.vx
            if (a.y < 12f || a.y > h - 12f) a.vy = -a.vy
            a.x = a.x.coerceIn(12f, w - 12f)
            a.y = a.y.coerceIn(12f, h - 12f)

            if (a.state == 1) {
                a.timer++
                if (a.timer > recoverFrames) {
                    a.state = 2
                }
            }
        }

        // Spatial contagion
        for (i in agents.indices) {
            val a = agents[i]
            if (a.state != 1) continue
            for (j in agents.indices) {
                val b = agents[j]
                if (b.state != 0) continue
                val dx = a.x - b.x
                val dy = a.y - b.y
                if (dx * dx + dy * dy < r2 && Random.nextFloat() < 0.08f) {
                    b.state = 1
                    b.timer = 0
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        when (mode) {
            SimMode.PHYSARUM -> {
                canvas.drawBitmap(trailBitmap, null, destRect, bitmapPaint)
                val sx = width.toFloat() / gridW
                val sy = height.toFloat() / gridH
                for ((fx, fy) in foodNodes) {
                    canvas.drawCircle(fx * sx, fy * sy, 10f, foodPaint)
                    canvas.drawCircle(fx * sx, fy * sy, 18f, touchPaint)
                }
            }
            SimMode.BOIDS -> {
                drawSubtleGrid(canvas)
                for (a in agents) {
                    if (a.state == 0) {
                        val ang = atan2(a.vy, a.vx)
                        val tailX = a.x - cos(ang) * 14f
                        val tailY = a.y - sin(ang) * 14f
                        canvas.drawLine(tailX, tailY, a.x, a.y, boidPaint)
                    } else {
                        canvas.drawCircle(a.x, a.y, 10f, predatorPaint)
                        canvas.drawCircle(a.x, a.y, 22f, haloPaint)
                    }
                }
                if (touchActive) {
                    canvas.drawCircle(touchX, touchY, 55f, touchPaint)
                }
            }
            SimMode.SIR_WAVE -> {
                drawSubtleGrid(canvas)
                val contagionRadius = 26f + paramPrimary * 52f
                for (a in agents) {
                    when (a.state) {
                        0 -> canvas.drawCircle(a.x, a.y, 7f, boidPaint)
                        1 -> {
                            canvas.drawCircle(a.x, a.y, 9f, predatorPaint)
                            canvas.drawCircle(a.x, a.y, contagionRadius * 0.55f, haloPaint)
                        }
                        else -> canvas.drawCircle(a.x, a.y, 7f, recoveredPaint)
                    }
                }
            }
        }
    }

    private fun drawSubtleGrid(canvas: Canvas) {
        val step = 80f
        var x = step
        while (x < width) {
            canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
            x += step
        }
        var y = step
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            y += step
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchActive = true
                touchX = event.x
                touchY = event.y
                if (mode == SimMode.PHYSARUM && width > 0 && height > 0) {
                    val gx = (event.x / width) * gridW
                    val gy = (event.y / height) * gridH
                    if (foodNodes.size >= 10) foodNodes.removeAt(0)
                    foodNodes.add(Pair(gx, gy))
                } else if (mode == SimMode.SIR_WAVE) {
                    // Spark local outbreak at touch point
                    for (a in agents) {
                        if (hypot(a.x - touchX, a.y - touchY) < 110f) {
                            a.state = 1
                            a.timer = 0
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                touchX = event.x
                touchY = event.y
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touchActive = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
