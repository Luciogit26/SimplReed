package it.piperreader.app

import android.app.Application
import it.piperreader.app.ui.ReaderController

/**
 * Holds a single application-scoped ReaderController so audio playback and document state
 * survive screen rotation and screen-off background listening cleanly.
 */
class PiperReaderApplication : Application() {

    lateinit var controller: ReaderController
        private set

    override fun onCreate() {
        super.onCreate()
        controller = ReaderController(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::controller.isInitialized) {
            controller.onTrimMemory()
        }
    }
}
