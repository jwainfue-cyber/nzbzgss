package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.XAppMainScreen
import com.example.ui.theme.XHybridTheme
import com.example.xapp.XAppHybridController

class MainActivity : ComponentActivity() {

    private var autoLaunchedThisSession = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        XAppHybridController.ensureLoaded(this)
        tryAutoLaunchOfficialX()

        setContent {
            XHybridTheme {
                val context = LocalContext.current
                val hybridState by XAppHybridController.state.collectAsStateWithLifecycle()
                val lifecycleOwner = LocalLifecycleOwner.current

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            XAppHybridController.ensureLoaded(context)
                            tryAutoLaunchOfficialX()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                XAppMainScreen(
                    state = hybridState,
                    onOpenAccessibilitySettings = {
                        autoLaunchedThisSession = false
                        XAppHybridController.openAccessibilitySettings(context)
                    },
                    onOpenXApp = {
                        val opened = XAppHybridController.launchOfficialXApp(context)
                        if (!opened) {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://play.google.com/store/apps/details?id=com.twitter.android")
                                    )
                                )
                            }
                        }
                        opened
                    },
                    onTogglePaused = {
                        XAppHybridController.togglePaused()
                    },
                    onNewRunIdentity = {
                        XAppHybridController.startFreshRun()
                    },
                    onUpdateConfig = { transform ->
                        XAppHybridController.updateConfig(context, transform)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        XAppHybridController.ensureLoaded(this)
        tryAutoLaunchOfficialX()
    }

    private fun tryAutoLaunchOfficialX() {
        if (autoLaunchedThisSession) return
        val st = XAppHybridController.state.value
        val serviceReady = st.isServiceConnected || st.isAccessibilityEnabledInOs
        if (serviceReady && st.isXAppInstalled && st.isEnabled) {
            autoLaunchedThisSession = true
            XAppHybridController.startFreshRun()
            XAppHybridController.launchOfficialXApp(this)
        }
    }
}
