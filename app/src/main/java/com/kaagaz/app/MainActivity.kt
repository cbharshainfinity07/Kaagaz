package com.kaagaz.app

import android.content.ComponentCallbacks2
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.kaagaz.app.ui.KaagazApp

class MainActivity : AppCompatActivity() {
    private val scanViewModel: ScanViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.rgb(23, 61, 50))
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent { KaagazApp(scanViewModel) }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) scanViewModel.releaseModelWhenIdle()
    }
}
