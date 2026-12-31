package com.bioos.ui

import android.os.Bundle
import android.os.Parcel
import androidx.compose.ui.platform.LocalContext
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import java.util.UUID

/** Przechowuje w pamięci również listy wyników. Do stanu systemu trafiają tylko pola edycji. */
internal class Drafts : ViewModel() {
    private val saved = android.util.LruCache<String, Any>(12)
    fun retain(id: String, data: Any) { saved.put(id, data) }
    fun take(id: String): Any? = saved.remove(id)
}

private fun Bundle.fitsSavedState(): Boolean {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeBundle(this)
        parcel.dataSize() <= 96 * 1024
    } finally { parcel.recycle() }
}

@Composable
internal fun <T : Any> draftSaver(encode: (T) -> Bundle?, decode: (Bundle) -> T?): Saver<T, Bundle> {
    val context = LocalContext.current
    val owner = remember(context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<ViewModelStoreOwner>().firstOrNull()
    }
    val drafts = remember(owner) { owner?.let { ViewModelProvider(it)[Drafts::class.java] } }
    val token = remember { UUID.randomUUID().toString() }
    return Saver(
        save = { value ->
            drafts?.retain(token, value)
            Bundle().apply {
                putString("token", token)
                encode(value)?.takeIf { it.fitsSavedState() }?.let { putBundle("fields", it) }
            }
        },
        restore = { data ->
            @Suppress("UNCHECKED_CAST")
            val cached = data.getString("token")?.let { drafts?.take(it) } as? T
            cached ?: data.getBundle("fields")?.let(decode)
        }
    )
}
