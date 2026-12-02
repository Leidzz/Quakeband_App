package com.example.quickband

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.quickband.navigation.NavGraph
import com.example.quickband.ui.theme.QuickBandTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * Single-activity host for the entire QuakeBand app.
 *
 * Navigation, ViewModels, and all state live inside [NavGraph] and the
 * composable tree — this class is intentionally kept as thin as possible.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark app: light status-bar icons on the dark background.
        val darkBars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = darkBars, navigationBarStyle = darkBars)
        setContent {
            QuickBandTheme {
                NavGraph()
            }
        }
    }
}
