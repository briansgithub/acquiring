package com.acquiring.android

import android.app.Application
import android.content.ComponentCallbacks2
import okhttp3.OkHttpClient

/** Shared process-wide OkHttpClient so downloads reuse one connection & thread pool. */
internal object AppHttpClient {
    val client: OkHttpClient by lazy { OkHttpClient() }
}

/**
 * Application entry point that evicts recreatable caches when Android trims memory
 * or hides the UI, preventing permanently pinned heap across audio and catalog caches.
 */
class AcquiringApplication : Application() {
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            AuralCatalogStore.trimIfInitialized()
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            PlaybackController.trimVoiceCaches()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        AuralCatalogStore.trimIfInitialized()
        PlaybackController.trimVoiceCaches()
    }
}
