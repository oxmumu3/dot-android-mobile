package ai.finvo.dot.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import ai.finvo.dot.mobile.core.DotStoreViewModel
import ai.finvo.dot.mobile.ui.RootShellScreen
import ai.finvo.dot.mobile.ui.rememberDotPalette
import android.graphics.Color as AndroidColor

class MainActivity : ComponentActivity() {
    private val store: DotStoreViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        store.bootstrapOnLaunch()
        handleIntentDeepLink(intent)

        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START) {
                    store.onAppForegrounded()
                } else if (event == Lifecycle.Event.ON_STOP) {
                    store.onAppBackgrounded()
                }
            }
        )

        setContent {
            val uiState by store.uiState.collectAsState()
            val palette = rememberDotPalette(uiState.appearance)

            LaunchedEffect(palette.isDark) {
                val barStyle = if (palette.isDark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            RootShellScreen(store = store)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentDeepLink(intent)
    }

    private fun handleIntentDeepLink(incoming: Intent?) {
        val uri = incoming?.data ?: return
        store.handleIncomingUri(uri)
    }
}
