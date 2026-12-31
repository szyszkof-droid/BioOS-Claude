package com.bioos.ui

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowApplication

/** Compose host for Robolectric only. The GPT APK has no ui-test-manifest dependency. */
@Implements(Application::class)
class GptUiApplication : ShadowApplication() {
    @RealObject lateinit var app: Application

    @Implementation
    fun onCreate() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }
}
