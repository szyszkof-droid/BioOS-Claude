package com.bioos.data.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.core.content.ContextCompat
import com.bioos.domain.voice.MicProbeInfo

/** Sprawdza stan mikrofonu bez nagrywania: uprawnienie RECORD_AUDIO, tryb dźwięku (połączenie), inne aktywne nagrywania, wyciszenie, urządzenia wejściowe. */
object MicProbe {
    fun read(context: Context): MicProbeInfo {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val mode = when (audio.mode) {
            AudioManager.MODE_NORMAL -> "normalny"
            AudioManager.MODE_RINGTONE -> "dzwonek"
            AudioManager.MODE_IN_CALL -> "rozmowa telefoniczna"
            AudioManager.MODE_IN_COMMUNICATION -> "komunikator/połączenie"
            else -> "inny (${audio.mode})"
        }
        val active = runCatching { audio.activeRecordingConfigurations.size }.getOrDefault(-1)
        val devices = runCatching { audio.getDevices(AudioManager.GET_DEVICES_INPUTS).map { typeName(it.type) }.distinct() }.getOrDefault(emptyList())
        return MicProbeInfo(granted, mode, active, audio.isMicrophoneMute, devices)
    }

    private fun typeName(t: Int) = when (t) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "mikrofon telefonu"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "słuchawki przewodowe"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth (SCO)"
        AudioDeviceInfo.TYPE_TELEPHONY -> "telefonia"
        else -> "typ $t"
    }
}
