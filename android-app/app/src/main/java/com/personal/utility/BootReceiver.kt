package com.personal.utility

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val store = BotConfigStore(context)
            val s = store.loadSettings()
            WhatsAppBotService.scheduleNextTaskAlarm(context)
            if (s.serviceShouldRun) {
                try {
                    val svcIntent = Intent(context, WhatsAppBotService::class.java).apply {
                        this.action = WhatsAppBotService.ACTION_START
                    }
                    context.startForegroundService(svcIntent)
                } catch (_: Exception) {
                }
            }
        }
    }
}
