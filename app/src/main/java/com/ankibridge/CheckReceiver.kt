package com.ankibridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action != null && action != "com.ankibridge.CHECK_PENDING") return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        Thread {
            try {
                val res = AnkiCounter.countPending(appContext)
                if (res.ok && res.totalPending > 0) {
                    val httpStatus = AnkiCounter.notifyMacroDroid()
                    AnkiCounter.saveLastLog(appContext, "Broadcast -> ${res.totalPending} pendientes -> $httpStatus")
                } else if (res.ok) {
                    AnkiCounter.saveLastLog(appContext, "Broadcast -> 0 pendientes (no se abrió Anki)")
                } else {
                    AnkiCounter.saveLastLog(appContext, "Broadcast -> ${res.message}")
                }
            } finally {
                pendingResult.finish()
            }
        }.start()
    }
}
