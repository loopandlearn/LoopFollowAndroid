package com.loopandlearn.loopfollow.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.ambient.AmbientLifecycleObserver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.loopandlearn.loopfollow.wear.ui.WatchRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(
            AmbientLifecycleObserver(
                this,
                object : AmbientLifecycleObserver.AmbientLifecycleCallback {
                    override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
                        ambient.value = true
                    }

                    override fun onExitAmbient() {
                        ambient.value = false
                    }
                },
            ),
        )
        setContent { WatchRoot() }
        // While open, check every minute whether the watch has to fetch on its own.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    WatchSession.refreshIfNeeded()
                    delay(60_000)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isActive = true
        WatchSession.requestState()
        StandaloneRefreshWorker.schedule(this)
    }

    override fun onPause() {
        super.onPause()
        isActive = false
    }

    companion object {
        private val ambient = MutableStateFlow(false)

        /** True while the watch shows the app dimmed (always-on display). */
        val isAmbient: StateFlow<Boolean> = ambient.asStateFlow()

        @Volatile
        var isActive = false
            private set
    }
}
