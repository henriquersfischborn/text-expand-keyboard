package com.expansor.keyboard

import android.app.Application

/**
 * Application entry point.
 *
 * The keyboard and the management UI share one process, so the [AppContainer] is the
 * single place where repositories live: the IME service and the Compose screens read the
 * same in-memory caches instead of each opening the storage files again.
 */
class ExpansorApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
