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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class SimMode { PENDULUM, BOIDS, PHYSARUM, SIR_WAVE }

class ComplexSystemsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var mode: SimMode = SimMode.PENDULUM
        set(value) {
            field = value
            resetSimulation()
        }

    // Tunable parameters (0f..1f)
    var paramPrimary: Float = 0.55f   // Mass+Len ratio / Cohesion / Trail Mem / Contagion
    var paramSecondary: Float = 0.15f // Damping / Velocity / Sensing / Recovery
    var sensorsEnabled: Boolean = true

    // Live hardware sensor inputs
    var tiltX: Float = 0f // -1.5..1.5 (normalized g)
    var tiltY: Float = 1f // +1.0 when held upright
    var gyroZ: Float = 0f // rad/s around screen normal
    var magStrengthUt: Float = 45f

    var onHudUpdate: ((String) -> Unit)? = null

    private var running = false
    private var frameCount = 0
    private var lastFpsTime = System.currentTimeMillis()
    private var currentFps = 60

    // Touch attractor / spawner / bob grab
    private var touchActive = false
    private var touchX = 0f
    private var touchY = 0f

    // --- CHAOTIC DOUBLE PENDULUM (RK4 Lagrangian) ---
    private var theta1 = 2.15
    private var theta2 = 2.55
    private var omega1 = 0.0
    private var omega2 = 0.0
    private val maxTrail = 240
    private val pendTrailX = FloatArray(maxTrail)
    private val pendTrailY = FloatArray(maxTrail)
    private val pendTrailSpd = FloatArray(maxTrail)
    private var pendTrailHead = 0
    private var pendTrailCount = 0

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
    private val rodPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val pivotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val gravArrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5510E88A")
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
    }
    private val pendTrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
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
            SimMode.PENDULUM -> {
                theta1 = 2.0 + (Random.nextDouble() - 0.5) * 0.4
                theta2 = 2.4 + (Random.nextDouble() - 0.5) * 0.5
                omega1 = 0.0
                omega2 = 0.0
                pendTrailHead = 0
                pendTrailCount = 0
            }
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
            SimMode.PENDULUM -> stepPendulum(w, h)
            SimMode.BOIDS -> stepBoids(w, h)
            SimMode.PHYSARUM -> stepPhysarum()
            SimMode.SIR_WAVE -> stepSir(w, h)
        }

        frameCount++
        val now = System.currentTimeMillis()
        if (now - lastFpsTime >= 350) {
            currentFps = ((frameCount * 1000L) / (now - lastFpsTime).coerceAtLeast(1)).toInt()
            frameCount = 0
            lastFpsTime = now
            val hud = when (mode) {
                SimMode.PENDULUM -> {
                    val gAngle = Math.toDegrees(atan2(tiltX.toDouble(), tiltY.toDouble())).toInt()
                    String.format("%d FPS • TILT %d° • GYRO %.1f rad/s", currentFps, gAngle, gyroZ)
                }
                SimMode.BOIDS -> "$currentFps FPS • 115 BOIDS • MAG ${magStrengthUt.toInt()}μT"
                SimMode.PHYSARUM -> "$currentFps FPS • ${moldAgents.size} SLIME • ${foodNodes.size} NODES"
                SimMode.SIR_WAVE -> {
                    val s = agents.count { it.state == 0 }
                    val inf = agents.count { it.state == 1 }
                    val r = agents.count { it.state == 2 }
                    "$currentFps FPS • S:$s  I:$inf  R:$r"
                }
            }
            onHudUpdate?.invoke(hud)
        }
    }

    // --- Double Pendulum RK4 with Tilt Gravity & Gyroscope Torque ---
    private fun pendParams(): Triple<Double, Double, Double> {
        val l1 = 1.0
        val l2 = 0.55 + paramPrimary * 0.85 // 0.55 .. 1.40
        val m2 = 0.45 + paramPrimary * 1.40 // 0.45 .. 1.85 (m1 = 1.0)
        return Triple(l1, l2, m2)
    }

    private fun pendDerivatives(
        t1: Double, t2: Double, w1: Double, w2: Double,
        l1: Double, l2: Double, m1: Double, m2: Double,
        gMag: Double, gAngle: Double
    ): DoubleArray {
        val a1 = t1 - gAngle
        val a2 = t2 - gAngle
        val delta = t1 - t2
        val sinD = sin(delta)
        val cosD = cos(delta)
        val denom = 2.0 * m1 + m2 - m2 * cos(2.0 * delta)

        val dw1 = (
            -gMag * (2.0 * m1 + m2) * sin(a1)
            - m2 * gMag * sin(a1 - 2.0 * a2)
            - 2.0 * sinD * m2 * (w2 * w2 * l2 + w1 * w1 * l1 * cosD)
        ) / (l1 * denom)

        val dw2 = (
            2.0 * sinD * (
                w1 * w1 * l1 * (m1 + m2)
                + gMag * (m1 + m2) * cos(a1)
                + w2 * w2 * l2 * m2 * cosD
            )
        ) / (l2 * denom)

        return doubleArrayOf(w1, w2, dw1, dw2)
    }

    private fun stepPendulum(w: Float, h: Float) {
        val (l1, l2, m2) = pendParams()
        val m1 = 1.0
        val pivotX = w / 2f
        val pivotY = h * 0.46f
        val scale = min(w, h) * 0.21f

        if (touchActive) {
            // Pull pendulum smoothly toward finger
            val dx = (touchX - pivotX).toDouble()
            val dy = (touchY - pivotY).toDouble()
            val targetAngle = atan2(dx, dy)
            val prevT1 = theta1
            val prevT2 = theta2
            theta1 += (targetAngle - theta1) * 0.25
            theta2 += (targetAngle - theta2) * 0.35
            omega1 = ((theta1 - prevT1) * 18.0).coerceIn(-12.0, 12.0)
            omega2 = ((theta2 - prevT2) * 20.0).coerceIn(-15.0, 15.0)
        } else {
            val gx = if (sensorsEnabled) tiltX.toDouble() else 0.0
            val gy = if (sensorsEnabled) tiltY.toDouble() else 1.0
            val gNorm = hypot(gx, gy).coerceIn(0.25, 1.8)
            val gMag = 14.5 * gNorm
            val gAngle = atan2(gx, gy) // 0 = straight down when upright

            // Gyroscope wrist twist injects angular impulse into both arms
            if (sensorsEnabled && abs(gyroZ) > 0.08f) {
                omega1 += gyroZ * 0.14
                omega2 -= gyroZ * 0.10
            }

            // 4 substeps of RK4 for rock-solid energy stability
            val dt = 0.0085
            repeat(4) {
                val k1 = pendDerivatives(theta1, theta2, omega1, omega2, l1, l2, m1, m2, gMag, gAngle)
                val k2 = pendDerivatives(
                    theta1 + 0.5 * dt * k1[0], theta2 + 0.5 * dt * k1[1],
                    omega1 + 0.5 * dt * k1[2], omega2 + 0.5 * dt * k1[3],
                    l1, l2, m1, m2, gMag, gAngle
                )
                val k3 = pendDerivatives(
                    theta1 + 0.5 * dt * k2[0], theta2 + 0.5 * dt * k2[1],
                    omega1 + 0.5 * dt * k2[2], omega2 + 0.5 * dt * k2[3],
                    l1, l2, m1, m2, gMag, gAngle
                )
                val k4 = pendDerivatives(
                    theta1 + dt * k3[0], theta2 + dt * k3[1],
                    omega1 + dt * k3[2], omega2 + dt * k3[3],
                    l1, l2, m1, m2, gMag, gAngle
                )

                theta1 += (dt / 6.0) * (k1[0] + 2 * k2[0] + 2 * k3[0] + k4[0])
                theta2 += (dt / 6.0) * (k1[1] + 2 * k2[1] + 2 * k3[1] + k4[1])
                omega1 += (dt / 6.0) * (k1[2] + 2 * k2[2] + 2 * k3[2] + k4[2])
                omega2 += (dt / 6.0) * (k1[3] + 2 * k2[3] + 2 * k3[3] + k4[3])
            }

            // Configurable damping (0 = near-perpetual chaos, 1 = smooth viscous settle)
            val damping = 1.0 - (paramSecondary * 0.022)
            omega1 = (omega1 * damping).coerceIn(-22.0, 22.0)
            omega2 = (omega2 * damping).coerceIn(-28.0, 28.0)
        }

        // Record bob 2 position in ring buffer for phase ribbon trail
        val x1 = pivotX + (l1 * scale * sin(theta1)).toFloat()
        val y1 = pivotY + (l1 * scale * cos(theta1)).toFloat()
        val x2 = x1 + (l2 * scale * sin(theta2)).toFloat()
        val y2 = y1 + (l2 * scale * cos(theta2)).toFloat()

        pendTrailX[pendTrailHead] = x2
        pendTrailY[pendTrailHead] = y2
        pendTrailSpd[pendTrailHead] = (abs(omega2) / 14.0).toFloat().coerceIn(0f, 1f)
        pendTrailHead = (pendTrailHead + 1) % maxTrail
        if (pendTrailCount < maxTrail) pendTrailCount++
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

        for ((fx, fy) in foodNodes) {
            val ix = fx.toInt().coerceIn(1, gridW - 2)
            val iy = fy.toInt().coerceIn(1, gridH - 2)
            for (dy in -1..1) {
                for (dx in -1..1) {
                    trail[(iy + dy) * gridW + (ix + dx)] = 1.0f
                }
            }
        }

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
                m.x += cos(m.angle) * stepSize + tiltX * 0.18f
                m.y += sin(m.angle) * stepSize + tiltY * 0.18f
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
                if (a.timer > recoverFrames) a.state = 2
            }
        }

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
            SimMode.PENDULUM -> drawPendulum(canvas)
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
                if (touchActive) canvas.drawCircle(touchX, touchY, 55f, touchPaint)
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

    private fun drawPendulum(canvas: Canvas) {
        drawSubtleGrid(canvas)
        val (l1, l2, m2) = pendParams()
        val pivotX = width / 2f
        val pivotY = height * 0.46f
        val scale = min(width, height) * 0.21f

        // Subtle live gravity vector indicator from pivot
        if (sensorsEnabled) {
            val gLen = 58f
            val gNorm = hypot(tiltX, tiltY).coerceAtLeast(0.1f)
            val gx = (tiltX / gNorm) * gLen
            val gy = (tiltY / gNorm) * gLen
            canvas.drawLine(pivotX, pivotY, pivotX + gx, pivotY + gy, gravArrowPaint)
            canvas.drawCircle(pivotX + gx, pivotY + gy, 4f, recoveredPaint)
        }

        // Chaotic ribbon trail behind bob 2
        if (pendTrailCount > 2) {
            val startIdx = (pendTrailHead - pendTrailCount + maxTrail) % maxTrail
            for (i in 1 until pendTrailCount) {
                val i0 = (startIdx + i - 1) % maxTrail
                val i1 = (startIdx + i) % maxTrail
                val age = i.toFloat() / pendTrailCount
                val spd = pendTrailSpd[i1]
                val r = (0 + spd * 255).toInt().coerceIn(0, 255)
                val g = (229 - spd * 150).toInt().coerceIn(40, 229)
                val b = (255 - spd * 145).toInt().coerceIn(80, 255)
                pendTrailPaint.color = Color.argb((age * 215).toInt(), r, g, b)
                pendTrailPaint.strokeWidth = 2f + age * 3.5f
                canvas.drawLine(pendTrailX[i0], pendTrailY[i0], pendTrailX[i1], pendTrailY[i1], pendTrailPaint)
            }
        }

        val x1 = pivotX + (l1 * scale * sin(theta1)).toFloat()
        val y1 = pivotY + (l1 * scale * cos(theta1)).toFloat()
        val x2 = x1 + (l2 * scale * sin(theta2)).toFloat()
        val y2 = y1 + (l2 * scale * cos(theta2)).toFloat()

        // Pivot crosshair
        canvas.drawCircle(pivotX, pivotY, 12f, pivotPaint)

        // Rods
        canvas.drawLine(pivotX, pivotY, x1, y1, rodPaint)
        canvas.drawLine(x1, y1, x2, y2, rodPaint)

        // Bob 1 (Cyan) & Bob 2 (Amber/Coral scaled by mass)
        canvas.drawCircle(x1, y1, 14f, boidPaint)
        val r2 = (11f + m2 * 7.5).toFloat()
        canvas.drawCircle(x2, y2, r2 + 8f, haloPaint)
        canvas.drawCircle(x2, y2, r2, foodPaint)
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
