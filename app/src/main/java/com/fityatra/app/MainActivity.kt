package com.fityatra.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import com.fityatra.app.ui.FitYatraRoot
import com.fityatra.app.ui.theme.FitYatraTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as FitYatraApp).container
        var ready by mutableStateOf(false)
        lifecycleScope.launch {
            container.repository.ensureSeedData()
            ready = true
        }
        setContent {
            FitYatraTheme {
                if (ready) FitYatraRoot(container)
            }
        }
    }
}
