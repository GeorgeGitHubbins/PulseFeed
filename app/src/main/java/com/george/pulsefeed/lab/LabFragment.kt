package com.george.pulsefeed.lab

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.george.pulsefeed.R
import com.google.android.material.chip.Chip
import kotlin.math.sqrt

class LabFragment : Fragment(), SensorEventListener {

    private lateinit var simView: ComplexSystemsView
    private lateinit var hudText: TextView
    private lateinit var hintText: TextView
    private lateinit var slider1Label: TextView
    private lateinit var slider2Label: TextView
    private lateinit var btnSensors: TextView

    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var magSensor: Sensor? = null
    private var isTabVisible = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_lab, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        simView = view.findViewById(R.id.simView)
        hudText = view.findViewById(R.id.labHudText)
        hintText = view.findViewById(R.id.labHintText)
        slider1Label = view.findViewById(R.id.slider1Label)
        slider2Label = view.findViewById(R.id.slider2Label)
        btnSensors = view.findViewById(R.id.btnSensorsToggle)

        val chipBoids: Chip = view.findViewById(R.id.chipBoids)
        val chipPhysarum: Chip = view.findViewById(R.id.chipPhysarum)
        val chipSir: Chip = view.findViewById(R.id.chipSir)
        val btnReset: TextView = view.findViewById(R.id.btnLabReset)
        val sliderPrimary: SeekBar = view.findViewById(R.id.sliderPrimary)
        val sliderSecondary: SeekBar = view.findViewById(R.id.sliderSecondary)

        sensorManager = requireContext().getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        simView.onHudUpdate = { hud ->
            hudText.text = hud
        }

        chipBoids.setOnClickListener {
            simView.mode = SimMode.BOIDS
            slider1Label.text = "COHESION"
            slider2Label.text = "VELOCITY"
            hintText.text = "TOUCH TO ATTRACT • TILT TO STEER • MAGNETS WARP"
        }
        chipPhysarum.setOnClickListener {
            simView.mode = SimMode.PHYSARUM
            slider1Label.text = "TRAIL MEM"
            slider2Label.text = "SENSING"
            hintText.text = "TAP TO DROP FOOD NODES • WATCH NETWORKS FORM"
        }
        chipSir.setOnClickListener {
            simView.mode = SimMode.SIR_WAVE
            slider1Label.text = "CONTAGION"
            slider2Label.text = "RECOVERY"
            hintText.text = "TAP ANYWHERE TO SPARK AN OUTBREAK WAVE"
        }

        btnReset.setOnClickListener { simView.resetSimulation() }

        btnSensors.setOnClickListener {
            simView.sensorsEnabled = !simView.sensorsEnabled
            val ctx = requireContext()
            if (simView.sensorsEnabled) {
                btnSensors.text = "IMU: ON"
                btnSensors.setBackgroundResource(R.drawable.bg_pill_emerald)
                btnSensors.setTextColor(ContextCompat.getColor(ctx, R.color.accent_emerald))
            } else {
                btnSensors.text = "IMU: OFF"
                btnSensors.setBackgroundResource(R.drawable.bg_surface_pill)
                btnSensors.setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
            }
        }

        sliderPrimary.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                simView.paramPrimary = progress / 100f
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        sliderSecondary.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                simView.paramSecondary = progress / 100f
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    override fun onResume() {
        super.onResume()
        isTabVisible = !isHidden
        if (isTabVisible) activate()
    }

    override fun onPause() {
        super.onPause()
        deactivate()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        isTabVisible = !hidden
        if (isTabVisible && isResumed) activate() else deactivate()
    }

    private fun activate() {
        simView.start()
        accelSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        magSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    private fun deactivate() {
        simView.stop()
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                simView.tiltX = (-event.values[0] / 9.8f).coerceIn(-1f, 1f)
                simView.tiltY = (event.values[1] / 9.8f).coerceIn(-1f, 1f)
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                simView.magStrengthUt = sqrt(x * x + y * y + z * z)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
