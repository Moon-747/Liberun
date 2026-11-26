package dev.locationlab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme

/** 唯一的入口：计圈（轨迹注入）。 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // adb 驱动：--ez run true --es latsStr ... --ez stop true
        handleInjectIntent(intent)
        setContent {
            MaterialTheme {
                TrackInjectScreen(openMap = false, onClose = null)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInjectIntent(intent)
    }

    private fun handleInjectIntent(intent: android.content.Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra("stop", false)) {
            TrackInjectService.stop(this)
            return
        }
        val lats = intent.getStringExtra("latsStr")?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() }
        val lons = intent.getStringExtra("lonsStr")?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() }
        if (intent.getBooleanExtra("run", false) && lats != null && lons != null &&
            lats.size == lons.size && lats.size >= 3
        ) {
            TrackInjectService.start(
                applicationContext,
                lats.indices.map { Point(lats[it], lons[it]) },
                intent.getStringExtra("speed")?.toDoubleOrNull() ?: 9.2,
                intent.getBooleanExtra("clockwise", false),
            )
        }
    }
}
