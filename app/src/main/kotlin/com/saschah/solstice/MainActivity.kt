package com.saschah.solstice

import android.app.Activity
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.saschah.solstice.data.Store
import com.saschah.solstice.ui.App

class SolsticeApp : Application() {
    val store by lazy { Store(AndroidPlatform(this)) }

    /** Sample data in memory, for looking at the app without touching the real log. */
    /** Setup from scratch, also in memory. */
    val fresh by lazy { Store(AndroidPlatform(this, demo = true)) }
    val demo by lazy { AndroidPlatform(this, demo = true).let { p -> Store(p).also { seedDemo(p.db) } } }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.isNavigationBarContrastEnforced = false
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val demo = debuggable && intent.getBooleanExtra("demo", false)
        val app = application as SolsticeApp
        setContent { App(if (demo) app.demo else if (debuggable && intent.getBooleanExtra("setup", false)) app.fresh else app.store, startTab = if (debuggable) intent.getIntExtra("tab", 0) else 0) }
    }
}

/** What Health Connect shows when someone asks what the data is for. */
class PrivacyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (28 * resources.displayMetrics.density).toInt()
        setContentView(TextView(this).apply {
            setPadding(pad, pad * 3, pad, pad)
            textSize = 17f
            text = "Solstice reads your weight and burned calories from Health Connect for your weight chart and " +
                "daily calorie target. This data stays on your phone and in your own encrypted Android backup. " +
                "Solstice writes nothing to Health Connect.\n\nPhotos and descriptions of meals go to the AI model you " +
                "picked on OpenRouter; food names go to the USDA food database. Neither gets your weight or calories."
        })
    }
}
