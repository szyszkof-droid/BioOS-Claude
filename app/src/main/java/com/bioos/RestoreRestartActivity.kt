package com.bioos

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.widget.TextView

/** Keeps a foreground window while Room and the repositories reopen in a fresh main process. */
class RestoreRestartActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            gravity = android.view.Gravity.CENTER
            text = "Ponowne otwieranie bazy…"
        })
    }

    override fun onResume() {
        super.onResume()
        val pid = intent.getIntExtra("previousPid", -1)
        val manager = getSystemService(ActivityManager::class.java)
        fun previousRunning() = manager.runningAppProcesses.orEmpty().any {
            it.uid == Process.myUid() && it.pid == pid && it.processName == packageName
        }
        if (previousRunning()) Process.killProcess(pid)
        fun reopen() {
            if (isFinishing || isDestroyed) return
            if (previousRunning()) handler.postDelayed({ reopen() }, 100) else {
                startActivity(Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finishAndRemoveTask()
            }
        }
        handler.post { reopen() }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
