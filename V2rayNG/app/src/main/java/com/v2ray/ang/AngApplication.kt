package com.v2ray.ang

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkManager
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig.ANG_PACKAGE
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.compose.ThemeManager

class AngApplication : Application() {
    companion object {
        lateinit var application: AngApplication
    }

    /**
     * Attaches the base context to the application.
     * @param base The base context.
     */
    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        application = this
    }

    private val workManagerConfiguration: Configuration = Configuration.Builder()
        .setDefaultProcessName("${ANG_PACKAGE}:bg")
        .build()

    /**
     * Initializes the application.
     */
    override fun onCreate() {
        super.onCreate()

        MMKV.initialize(this)

        // Initialize WorkManager with the custom configuration
        WorkManager.initialize(this, workManagerConfiguration)

        // Ensure critical preference defaults are present in MMKV early
        SettingsManager.initApp(this)

        // Initialize theme state from MMKV
        ThemeManager.refresh()

        // "Reduce effects" (forces glass tier C) is persisted; GlassTokens only holds it in memory.
        com.v2ray.ang.ui.glass.GlassTokens.reduceEffects =
            com.v2ray.ang.handler.MmkvManager.decodeSettingsBool(AppConfig.PREF_REDUCE_EFFECTS, false)

        // The previous AutoEngine stored records in a different schema; drop them once.
        if (!com.v2ray.ang.handler.MmkvManager.decodeSettingsBool("pref_auto_legacy_cleared", false)) {
            com.v2ray.ang.handler.MmkvManager.clearLegacyAutoEngineData()
            com.v2ray.ang.handler.MmkvManager.encodeSettings("pref_auto_legacy_cleared", true)
        }
    }
}
