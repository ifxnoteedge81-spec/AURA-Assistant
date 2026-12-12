package com.personal.utility

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager

class WatchdogReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_WATCHDOG_WAKE = "com.personal.utility.ACTION_WATCHDOG_WAKE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val um = context.getSystemService(Context.USER_SERVICE) as? UserManager
        if (um != null && !um.isUserUnlocked) return
        try {
            val store = BotConfigStore(context)
            val s = store.loadSettings()
            WhatsAppBotService.scheduleNextTaskAlarm(context)
            if (s.serviceShouldRun) {
                val svcIntent = Intent(context, WhatsAppBotService::class.java).apply {
                    action = WhatsAppBotService.ACTION_HEARTBEAT
                }
                context.startForegroundService(svcIntent)
            }
        } catch (_: Exception) {
        }
    }
}
