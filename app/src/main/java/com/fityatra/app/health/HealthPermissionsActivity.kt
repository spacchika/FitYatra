package com.fityatra.app.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fityatra.app.ui.theme.FitYatraTheme

/** Shown by Health Connect when the user asks why FitYatra wants their health data (privacy policy). */
class HealthPermissionsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FitYatraTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("How FitYatra uses your health data", style = MaterialTheme.typography.headlineSmall)
                        Text("FitYatra reads sleep, sleep stages, heart rate, resting heart rate, heart rate variability, steps, exercise sessions, active calories, breathing rate and blood oxygen from Health Connect.")
                        Text("Each morning after you wake up, it uses them to calculate a readiness score from 1 to 10. The score is calculated on your phone and stored only on your phone.")
                        Text("If you have turned on the AI coach, your score, its parts (for example \"Sleep 7h 10m\" or \"HRV 48 ms\") and today's planned workout are sent to the AI provider you chose, so it can suggest how to adjust today's workout. Raw Health Connect records are never sent.")
                        Text("FitYatra never writes to Health Connect and never shares your data with anyone else. You can remove access at any time in Health Connect settings.")
                        Button(onClick = { finish() }) { Text("Close") }
                    }
                }
            }
        }
    }
}
