package com.george.pulsefeed.grid

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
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

class GridFragment : Fragment() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var fetchJob: Job? = null
    private var lastSnapshot: GridSnapshot? = null

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var heroLabel: TextView
    private lateinit var statusPill: TextView
    private lateinit var priceHero: TextView
    private lateinit var deltaText: TextView
    private lateinit var chart: EnergyChartView
    private lateinit var bestWindow: TextView
    private lateinit var bestWindowAvg: TextView
    private lateinit var minText: TextView
    private lateinit var avgText: TextView
    private lateinit var maxText: TextView
    private lateinit var greenScore: TextView
    private lateinit var greenBar: ProgressBar
    private lateinit var windText: TextView
    private lateinit var solarText: TextView
    private lateinit var tempText: TextView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_grid, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        swipeRefresh = view.findViewById(R.id.gridSwipeRefresh)
        heroLabel = view.findViewById(R.id.gridHeroLabel)
        statusPill = view.findViewById(R.id.gridStatusPill)
        priceHero = view.findViewById(R.id.gridPriceHero)
        deltaText = view.findViewById(R.id.gridDeltaText)
        chart = view.findViewById(R.id.energyChart)
        bestWindow = view.findViewById(R.id.gridBestWindow)
        bestWindowAvg = view.findViewById(R.id.gridBestWindowAvg)
        minText = view.findViewById(R.id.gridMinText)
        avgText = view.findViewById(R.id.gridAvgText)
        maxText = view.findViewById(R.id.gridMaxText)
        greenScore = view.findViewById(R.id.gridGreenScore)
        greenBar = view.findViewById(R.id.gridGreenBar)
        windText = view.findViewById(R.id.gridWindText)
        solarText = view.findViewById(R.id.gridSolarText)
        tempText = view.findViewById(R.id.gridTempText)

        swipeRefresh.setColorSchemeColors(ContextCompat.getColor(requireContext(), R.color.accent_cyan))
        swipeRefresh.setProgressBackgroundColorSchemeColor(
            ContextCompat.getColor(requireContext(), R.color.bg_surface_elevated)
        )
        swipeRefresh.setOnRefreshListener { loadData() }

        chart.onHourScrubbed = { scrubbed ->
            val snap = lastSnapshot
            if (snap != null) {
                if (scrubbed == null) {
                    renderHeroPrice(snap.currentPrice, snap.avgPrice, "NL SPOT ELECTRICITY • NOW (${String.format(Locale.US, "%02d:00", snap.currentHour)})")
                } else {
                    renderHeroPrice(
                        scrubbed.priceEur,
                        snap.avgPrice,
                        String.format(Locale.US, "SCRUBBED HOUR • %02d:00–%02d:00", scrubbed.hourLocal, (scrubbed.hourLocal + 1) % 24)
                    )
                }
            }
        }

        loadData()
    }

    private fun loadData() {
        fetchJob?.cancel()
        swipeRefresh.isRefreshing = true
        fetchJob = scope.launch {
            try {
                val snap = withContext(Dispatchers.IO) { GridFetcher.fetch() }
                lastSnapshot = snap
                bindSnapshot(snap)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                deltaText.text = "Offline or API unreachable: ${e.localizedMessage ?: "retry"}"
                statusPill.text = "OFFLINE"
                statusPill.setBackgroundResource(R.drawable.bg_pill_coral)
                statusPill.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_coral))
            } finally {
                swipeRefresh.isRefreshing = false
            }
        }
    }

    private fun bindSnapshot(snap: GridSnapshot) {
        renderHeroPrice(
            snap.currentPrice,
            snap.avgPrice,
            String.format(Locale.US, "NL SPOT ELECTRICITY • %02d:00", snap.currentHour)
        )
        chart.setData(snap.prices, snap.currentHour, snap.avgPrice)

        bestWindow.text = String.format(Locale.US, "%02d:00 – %02d:00", snap.bestWindowStart, snap.bestWindowEnd)
        bestWindowAvg.text = String.format(Locale.US, "AVG €%.3f", snap.bestWindowAvg)

        minText.text = String.format(Locale.US, "€%.3f", snap.minPrice)
        avgText.text = String.format(Locale.US, "€%.3f", snap.avgPrice)
        maxText.text = String.format(Locale.US, "€%.3f", snap.maxPrice)

        greenScore.text = "${snap.greenScorePct}% GREEN"
        greenBar.progress = snap.greenScorePct
        windText.text = String.format(Locale.US, "WIND %.0f km/h", snap.windKmh)
        solarText.text = String.format(Locale.US, "SOLAR %.0f W/m²", snap.solarWm2)
        tempText.text = String.format(Locale.US, "%.1f°C • %d%% CLD", snap.tempC, snap.cloudCoverPct)
    }

    private fun renderHeroPrice(price: Double, avg: Double, label: String) {
        heroLabel.text = label
        priceHero.text = String.format(Locale.US, "€%.3f", price)

        val diffPct = if (avg != 0.0) ((price - avg) / kotlin.math.abs(avg)) * 100.0 else 0.0
        val sign = if (diffPct >= 0) "+" else ""
        deltaText.text = String.format(Locale.US, "%s%.0f%% vs today's avg (€%.3f) • EnergyZero NL", sign, diffPct, avg)

        val ctx = context ?: return
        when {
            price <= 0.0 -> {
                statusPill.text = "NEGATIVE ⚡"
                statusPill.setBackgroundResource(R.drawable.bg_pill_emerald)
                statusPill.setTextColor(ContextCompat.getColor(ctx, R.color.accent_emerald))
            }
            price <= avg * 0.88 -> {
                statusPill.text = "CHEAP"
                statusPill.setBackgroundResource(R.drawable.bg_pill_emerald)
                statusPill.setTextColor(ContextCompat.getColor(ctx, R.color.accent_emerald))
            }
            price >= avg * 1.12 -> {
                statusPill.text = "PEAK"
                statusPill.setBackgroundResource(R.drawable.bg_pill_coral)
                statusPill.setTextColor(ContextCompat.getColor(ctx, R.color.accent_coral))
            }
            else -> {
                statusPill.text = "MODERATE"
                statusPill.setBackgroundResource(R.drawable.bg_pill_cyan)
                statusPill.setTextColor(ContextCompat.getColor(ctx, R.color.accent_cyan))
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        scope.cancel()
    }
}
