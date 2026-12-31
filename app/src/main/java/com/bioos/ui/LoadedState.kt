package com.bioos.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A single asynchronous read per input. A new key resets the previous value immediately. */
@Composable
internal fun <T> rememberLoadedState(initial: T, vararg keys: Any?, load: suspend () -> T): State<T> {
    val result = remember(*keys) { mutableStateOf(initial) }
    LaunchedEffect(*keys) {
        val loaded = load()
        withContext(Dispatchers.Main.immediate) { result.value = loaded }
    }
    return result
}
