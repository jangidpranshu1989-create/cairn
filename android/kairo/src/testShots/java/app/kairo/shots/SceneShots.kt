package app.kairo.shots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.kairo.ui.mascot.MascotState
import app.kairo.ui.scene.DayPart
import app.kairo.ui.scene.LampCorner
import app.kairo.ui.theme.KairoTheme
import app.kairo.ui.theme.ThemeMode
import app.kairo.ui.theme.K
import org.junit.Rule
import org.junit.Test

/** The lamp-lit corner at every time of day, both themes (master prompt v3 §2). */
class SceneShots {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(softButtons = false), maxPercentDifference = 1.0)

    @Composable private fun All(mode: ThemeMode) = KairoTheme(mode) {
        Column(Modifier.fillMaxSize().background(K.c.bg).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LampCorner(DayPart.Morning, MascotState.Idle, Modifier.fillMaxWidth())
            LampCorner(DayPart.Day, MascotState.Working, Modifier.fillMaxWidth())
            LampCorner(DayPart.Evening, MascotState.NeedsYou, Modifier.fillMaxWidth())
            LampCorner(DayPart.Night, MascotState.Sleeping, Modifier.fillMaxWidth())
        }
    }

    @Test fun scenesLight() = paparazzi.snapshot { All(ThemeMode.Light) }
    @Test fun scenesDark() = paparazzi.snapshot { All(ThemeMode.Dark) }
}
