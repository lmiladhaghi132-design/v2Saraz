package com.v2ray.ang.ui.glass

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

/**
 * Debug-only host for GlassStatePreviewScreen (Stage 1D). Manifest entry:
 * <activity android:name="com.v2ray.ang.ui.glass.GlassStatePreviewActivity" android:exported="true" />
 * Launch: adb shell am start -n com.v2saraz.ng/com.v2ray.ang.ui.glass.GlassStatePreviewActivity
 */
class GlassStatePreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { GlassStatePreviewScreen() }
    }
}
