package com.aritxonly.myhypermodifier

import android.app.Application
import com.aritxonly.myhypermodifier.fold.subscreen.ConfigPrefsBridge
import com.aritxonly.myhypermodifier.fold.subscreen.GlassMask
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

/** Binds the companion app to LSPosed so settings can mirror into remote prefs. */
class SoftGlassApplication : Application(), XposedServiceHelper.OnServiceListener {
    override fun onCreate() {
        super.onCreate()
        GlassMask.attach(this)
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        ModifierSettingsStore.onXposedServiceBound(this, service)
        ConfigPrefsBridge.onXposedServiceBound(this, service)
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
        ConfigPrefsBridge.onXposedServiceDied()
        ModuleFrameworkState.onServiceDied()
    }

    override fun onTerminate() {
        ModifierSettingsStore.onXposedServiceDied()
        ConfigPrefsBridge.onXposedServiceDied()
        ModuleFrameworkState.onServiceDied()
        super.onTerminate()
    }
}
