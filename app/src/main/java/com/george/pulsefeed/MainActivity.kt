package com.george.pulsefeed

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.george.pulsefeed.grid.GridFragment
import com.george.pulsefeed.lab.LabFragment
import com.george.pulsefeed.radar.RadarFragment
import com.george.pulsefeed.signals.SignalsFragment
import com.google.android.material.bottomnavigation.BottomNavigationView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var headerModule: TextView
    private lateinit var headerClock: TextView

    private val gridFragment = GridFragment()
    private val signalsFragment = SignalsFragment()
    private val labFragment = LabFragment()
    private val radarFragment = RadarFragment()
    private var activeFragment: Fragment = gridFragment

    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val clockRunnable = object : Runnable {
        override fun run() {
            headerClock.text = "${clockFmt.format(Date())} NL"
            clockHandler.postDelayed(this, 15_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        headerModule = findViewById(R.id.headerModule)
        headerClock = findViewById(R.id.headerClock)
        val pulseDot: View = findViewById(R.id.livePulseDot)
        val bottomNav: BottomNavigationView = findViewById(R.id.bottomNav)

        // Subtle telemetry heartbeat animation on live status dot
        ObjectAnimator.ofFloat(pulseDot, View.ALPHA, 1f, 0.25f).apply {
            duration = 1100
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .add(R.id.fragmentContainer, radarFragment, "radar").hide(radarFragment)
                .add(R.id.fragmentContainer, labFragment, "lab").hide(labFragment)
                .add(R.id.fragmentContainer, signalsFragment, "signals").hide(signalsFragment)
                .add(R.id.fragmentContainer, gridFragment, "grid")
                .commit()
        }

        bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_grid -> {
                    switchTo(gridFragment, "GRID NL")
                    true
                }
                R.id.nav_signals -> {
                    switchTo(signalsFragment, "SIGNALS")
                    true
                }
                R.id.nav_lab -> {
                    switchTo(labFragment, "SYSTEMS LAB")
                    true
                }
                R.id.nav_radar -> {
                    switchTo(radarFragment, "SKY RADAR")
                    true
                }
                else -> false
            }
        }
    }

    private fun switchTo(target: Fragment, title: String) {
        if (target === activeFragment) return
        supportFragmentManager.beginTransaction()
            .hide(activeFragment)
            .show(target)
            .commit()
        activeFragment = target
        headerModule.text = title
    }

    override fun onResume() {
        super.onResume()
        clockHandler.post(clockRunnable)
    }

    override fun onPause() {
        super.onPause()
        clockHandler.removeCallbacks(clockRunnable)
    }
}
