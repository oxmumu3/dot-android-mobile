package ai.finvo.dot.mobile

import android.app.Application
import ai.finvo.dot.mobile.core.DotLocalStorage
import ai.finvo.dot.mobile.system.DotLiveGuardService
import ai.finvo.dot.mobile.system.DotNotificationHelper
import ai.finvo.dot.mobile.system.DotProactiveWorker

class DotApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DotNotificationHelper.ensureChannels(this)
        val storage = DotLocalStorage(this)
        if (storage.loadConnection() != null) {
            DotProactiveWorker.schedule(this)
            if (storage.liveGuardEnabled) {
                DotLiveGuardService.syncState(this, true)
            }
        }
    }
}
