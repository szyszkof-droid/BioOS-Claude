package com.bioos.ui.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** Zestawy uprawnień potrzebnych funkcjom — proszone dopiero wtedy, gdy użytkownik uruchamia daną funkcję. */
object Perms {
    /** Skanowanie i łączenie z paskiem H9 (Android 12+: tylko BLUETOOTH_*, bez lokalizacji). */
    fun ble(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION)

    /** GPS w treningu terenowym. */
    fun location(): List<String> = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Notatki głosowe i cichy czat. */
    fun microphone(): List<String> = listOf(Manifest.permission.RECORD_AUDIO)

    /** Skaner kodów kreskowych (ekran Produkty). */
    fun camera(): List<String> = listOf(Manifest.permission.CAMERA)

    /** Licznik kroków (czujnik aktywności). */
    fun activity(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listOf(Manifest.permission.ACTIVITY_RECOGNITION) else emptyList()

    fun granted(context: Context, permissions: List<String>): Boolean =
        permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
}

/**
 * Bramka uprawnień: zwraca funkcję `gate(action)`, która wykonuje [action] od razu, gdy uprawnienia są nadane, a w przeciwnym razie
 * prosi o nie w kontekście kliknięcia i wykonuje [action] po zgodzie. Odmowa NIE jest ciszą — [onDenied] dostaje komunikat po polsku.
 */
@Composable
fun rememberPermissionGate(
    permissions: List<String>, deniedMessage: String, required: List<String> = permissions, onDenied: (String) -> Unit
): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val perms = rememberUpdatedState(required)
    val denied = rememberUpdatedState(onDenied)
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val action = pending
        pending = null
        if (Perms.granted(context, perms.value)) action?.invoke()
        else denied.value("$deniedMessage Zezwól w: Ustawienia → Aplikacje → BioOS → Uprawnienia.")
    }
    return { action ->
        if (required.isEmpty() || Perms.granted(context, required)) action()
        else {
            pending = action
            launcher.launch(permissions.toTypedArray())
        }
    }
}
