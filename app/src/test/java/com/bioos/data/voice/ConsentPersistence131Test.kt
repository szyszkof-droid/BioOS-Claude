package com.bioos.data.voice

import android.app.Application
import android.content.*
import com.bioos.domain.voice.SttSource
import java.lang.reflect.Proxy
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ConsentPersistence131Test {
    private fun failureAt(n: Int) {
        val app = RuntimeEnvironment.getApplication()
        val backing = app.getSharedPreferences(UUID.randomUUID().toString(), Context.MODE_PRIVATE)
        var commits = 0
        val wrapped = object : SharedPreferences by backing {
            override fun edit(): SharedPreferences.Editor {
                val delegate = backing.edit()
                val type = SharedPreferences.Editor::class.java
                return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
                    val value = method.invoke(delegate, *(args ?: emptyArray()))
                    when {
                        method.name == "commit" && ++commits == n -> false
                        value === delegate -> proxy
                        else -> value
                    }
                } as SharedPreferences.Editor
            }
        }
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext() = this
            override fun getSharedPreferences(name: String?, mode: Int) = wrapped
        }
        val store = VoiceSettingsStore(context)
        val old = store.requestConsent(SttSource.GEMINI)
        assertTrue(store.grant(old))
        store.update(store.state.value.copy(consentGiven = false))
        assertFalse(store.permits(old.source, old.epoch))
        assertFalse(store.grant(old))
        assertFalse("Nie wolno wznowić bez potwierdzenia zapisu", store.grant(store.requestConsent(old.source)))
        val reopened = VoiceSettingsStore(context)
        assertFalse(reopened.state.value.consentGiven)
        assertTrue(reopened.grant(reopened.requestConsent(old.source)))
    }

    @Test fun failedRevocationCommitKeepsGateClosed() = failureAt(1)
    @Test fun failedPurgeReceiptKeepsGateClosed() = failureAt(2)
}
