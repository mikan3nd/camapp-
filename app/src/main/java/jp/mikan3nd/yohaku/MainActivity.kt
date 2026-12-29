package jp.mikan3nd.yohaku

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.camera.lifecycle.ProcessCameraProvider

private val Ink = Color(0xFF10110F)
private val Panel = Color(0xFF1A1B18)
private val WarmWhite = Color(0xFFF3F0E8)
private val Muted = Color(0xFFAAA69D)
private val Brass = Color(0xFFDDBB80)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(16, 17, 15)
        window.navigationBarColor = android.graphics.Color.rgb(16, 17, 15)
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener(
            {
                val provider = runCatching { providerFuture.get() }.getOrNull()
                setContent {
                    MaterialTheme(
                        colorScheme = darkColorScheme(
                            primary = Brass,
                            onPrimary = Ink,
                            secondary = Brass,
                            background = Ink,
                            surface = Panel,
                            onBackground = WarmWhite,
                            onSurface = WarmWhite
                        )
                    ) {
                        YohakuCameraApp(provider)
                    }
                }
            },
            ContextCompat.getMainExecutor(this)
        )
    }
}
