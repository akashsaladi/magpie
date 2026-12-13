package com.akashsaladi.magpie.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akashsaladi.magpie.data.SettingsStore
import com.akashsaladi.magpie.data.findLink
import com.akashsaladi.magpie.ui.theme.MagpieTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** A link shared in from another app, waiting for the home screen to pick it up. */
    private val incoming = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        // opening animation only for a normal launch; a shared link goes straight to work
        val launch = intent?.action == null || intent?.action == Intent.ACTION_MAIN
        val playSplash = savedInstanceState == null && launch
        setContent {
            val settings by SettingsStore.state.collectAsStateWithLifecycle()
            var splash by rememberSaveable { mutableStateOf(playSplash) }
            MagpieTheme(settings) {
                Box(Modifier.fillMaxSize()) {
                    MagpieRoot(settings, incoming)
                    if (splash) SplashOverlay { splash = false }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }
        findLink(text)?.let { incoming.value = it }
    }
}
