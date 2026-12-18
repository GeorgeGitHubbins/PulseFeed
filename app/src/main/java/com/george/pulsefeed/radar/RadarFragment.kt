package com.george.pulsefeed.radar

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.george.pulsefeed.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class RadarFragment : Fragment(), SensorEventListener {

    private data class RadarSector(val name: String, val lat: Double, val lon: Double)

    private val sectors = listOf(
        RadarSector("DEN HAAG", 52.0705, 4.3007),
        RadarSector("AMSTERDAM", 52.3676, 4.9041),
        RadarSector("ROTTERDAM", 51.9244, 4.4777),
        RadarSector("GRONINGEN", 53.2194, 6.5665),
        RadarSector("PORTO", 41.1579, -8.6291),
        RadarSector("LONDON", 51.5074, -0.1278)
    )
    private var sectorIdx = 0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var fetchJob: Job? = null

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var coordsText: TextView
    private lateinit var countText: TextView
    private lateinit var headingText: TextView
    private lateinit var radarView: SkyRadarView
    private lateinit var aircraftContainer: LinearLayout
    private lateinit var marineText: TextView
    private lateinit var quakeText: TextView

    private var sensorManager: SensorManager? = null
    private var rotSensor: Sensor? = null
    private val rotMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_radar, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        swipeRefresh = view.findViewById(R.id.radarSwipeRefresh)
        coordsText = view.findViewById(R.id.radarCoordsText)
        countText = view.findViewById(R.id.radarCountText)
        headingText = view.findViewById(R.id.radarHeadingText)
        radarView = view.findViewById(R.id.skyRadarView)
        aircraftContainer = view.findViewById(R.id.aircraftListContainer)
        marineText = view.findViewById(R.id.radarMarineText)
        quakeText = view.findViewById(R.id.radarQuakeText)
        val btnCitySwitch: TextView = view.findViewById(R.id.btnCitySwitch)

        sensorManager = requireContext().getSystemService(Context.SENSOR_SERVICE) as SensorManager
        rotSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

        swipeRefresh.setColorSchemeColors(ContextCompat.getColor(requireContext(), R.color.accent_cyan))
        swipeRefresh.setProgressBackgroundColorSchemeColor(
            ContextCompat.getColor(requireContext(), R.color.bg_surface_elevated)
        )
        swipeRefresh.setOnRefreshListener { scanRadar() }

        btnCitySwitch.setOnClickListener {
            sectorIdx = (sectorIdx + 1) % sectors.size
            updateSectorHeader()
            scanRadar()
        }

        updateSectorHeader()
        scanRadar()
    }

    private fun updateSectorHeader() {
        val s = sectors[sectorIdx]
        val ns = if (s.lat >= 0) "N" else "S"
        val ew = if (s.lon >= 0) "E" else "W"
        coordsText.text = String.format(
            Locale.US,
            "%.2f°%s %.2f°%s • %s",
            kotlin.math.abs(s.lat), ns, kotlin.math.abs(s.lon), ew, s.name
        )
    }

    private fun scanRadar() {
        val s = sectors[sectorIdx]
        fetchJob?.cancel()
        swipeRefresh.isRefreshing = true
        fetchJob = scope.launch {
            try {
                val snap = withContext(Dispatchers.IO) { RadarFetcher.fetch(s.lat, s.lon) }
                bindSnapshot(snap)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                countText.text = "RADAR OFFLINE • PULL TO RETRY"
            } finally {
                swipeRefresh.isRefreshing = false
            }
        }
    }

    private fun bindSnapshot(snap: RadarSnapshot) {
        radarView.aircraft = snap.aircraft
        countText.text = "${snap.aircraft.size} AIRCRAFT IN 50KM RADIUS"

        aircraftContainer.removeAllViews()
        val ctx = requireContext()
        if (snap.aircraft.isEmpty()) {
            val empty = TextView(ctx).apply {
                text = "No transponders detected in range."
                setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                textSize = 12f
                typeface = android.graphics.Typeface.MONOSPACE
            }
            aircraftContainer.addView(empty)
        } else {
            snap.aircraft.take(7).forEach { ac ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 10, 0, 10)
                }
                val left = TextView(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    text = "${ac.callsign}  [${ac.typeCode}]"
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                    textSize = 12f
                    typeface = android.graphics.Typeface.MONOSPACE
                }
                val right = TextView(ctx).apply {
                    text = String.format(Locale.US, "%.1fkm • %,dft • %dkt", ac.distanceKm, ac.altitudeFt, ac.speedKt)
                    setTextColor(ContextCompat.getColor(ctx, R.color.accent_emerald))
                    textSize = 11f
                    typeface = android.graphics.Typeface.MONOSPACE
                }
                row.addView(left)
                row.addView(right)
                aircraftContainer.addView(row)
            }
        }

        snap.marine?.let { m ->
            marineText.text = String.format(
                Locale.US,
                "WAVES %.2fm  •  PERIOD %.1fs  •  SEA %.1f°C",
                m.waveHeightM,
                m.wavePeriodS,
                m.seaTempC
            )
        }

        snap.topQuake?.let { q ->
            quakeText.text = String.format(Locale.US, "SEISMIC M%.1f • %s", q.magnitude, q.place)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isHidden) activate()
    }

    override fun onPause() {
        super.onPause()
        deactivate()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && isResumed) activate() else deactivate()
    }

    private fun activate() {
        radarView.startSweep()
        rotSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
            SensorManager.getOrientation(rotMatrix, orientation)
            val deg = ((Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0).toFloat()
            radarView.headingDeg = deg
            headingText.text = String.format(Locale.US, "HDG %03d°", deg.toInt())
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun deactivate() {
        radarView.stopSweep()
        sensorManager?.unregisterListener(this)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        scope.cancel()
    }
}
