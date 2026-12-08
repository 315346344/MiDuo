package com.aritxonly.myhypermodifier

import android.app.Application
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

/** Binds the companion app to LSPosed so settings can mirror into remote prefs. */
class SoftGlassApplication : Application(), XposedServiceHelper.OnServiceListener {
    override fun onCreate() {
        super.onCreate()
        LegacyPrefsCleanup.scrub(this)
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        LegacyPrefsCleanup.scrub(this)
        ModifierSettingsStore.onXposedServiceBound(this, service)
        ModuleFrameworkState.onServiceBound(
            apiVersion = service.apiVersion,
            frameworkName = service.frameworkName,
            frameworkVersion = service.frameworkVersion,
            frameworkVersionCode = service.frameworkVersionCode,
            scope = service.scope,
        )
    }

    override fun onServiceDied(service: XposedService) {
        ModifierSettingsStore.onXposedServiceDied()
        ModuleFrameworkState.onServiceDied()
    }

    override fun onTerminate() {
        ModifierSettingsStore.onXposedServiceDied()
        ModuleFrameworkState.onServiceDied()
        super.onTerminate()
    }
}
