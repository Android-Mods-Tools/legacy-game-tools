package net.ryuya_dev.legacygametools

import android.app.Application
import com.google.android.material.color.DynamicColors

class ModuleApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
        FrameworkServiceConnection.register(this)
    }
}
