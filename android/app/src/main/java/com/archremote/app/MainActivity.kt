package com.archremote.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import com.archremote.app.ui.DeM0nstrationApp
import com.archremote.app.ui.theme.DeM0nstrationTheme

class MainActivity : ComponentActivity() {
    private lateinit var rustCore: RustCore

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = DeviceStore(this)
        val initialSettings = store.loadAppSettings()
        rustCore = RustCore(initialSensitivity = initialSettings.defaultSensitivity)

        setContent {
            var appSettings by remember { mutableStateOf(initialSettings) }

            LaunchedEffect(appSettings.keepScreenOn) {
                if (appSettings.keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            LaunchedEffect(appSettings.defaultSensitivity) {
                rustCore.setSensitivity(appSettings.defaultSensitivity)
            }

            DeM0nstrationTheme(settings = appSettings.theme) {
                DeM0nstrationApp(
                    rustCore = rustCore,
                    store = store,
                    appSettings = appSettings,
                    onSettingsChange = { updated ->
                        appSettings = updated
                        store.saveAppSettings(updated)
                    },
                )
            }
        }
    }

    override fun onDestroy() {
        rustCore.close()
        super.onDestroy()
    }
}
