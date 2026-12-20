package io.github.smarttubemobile

import android.app.Application
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.sharedutils.rx.RxHelper

class App : Application() {
    override fun onCreate() {
        super.onCreate()

        RxHelper.setupGlobalErrorHandler()
        // Must run before any call to the core: gives it a context, its storage and the language.
        GlobalPreferences.instance(this)
    }
}
