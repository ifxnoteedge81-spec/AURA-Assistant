package com.personal.utility

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        val rawMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    WhatsAppBotService.emitProgress("update", 98, 1, "Confirm Update popup on screen...")
                    if (!MainActivity.launchInstallerDialog(confirmIntent)) {
                        try {
                            context.startActivity(confirmIntent)
                        } catch (e: Exception) {
                            WhatsAppBotService.appendLog("Popup blocked; trying fallback installer: ${e.message}")
                            UpdateHelper.fallbackViewApk(context)
                        }
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                WhatsAppBotService.emitProgress("update", 100, 0, "App updated successfully!")
                WhatsAppBotService.appendLog("In-place APK update succeeded!")
                Toast.makeText(context, "WaNexus updated cleanly!", Toast.LENGTH_LONG).show()
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                WhatsAppBotService.emitProgress("update", 0, 0, "Update cancelled by user")
                WhatsAppBotService.appendLog("Update prompt cancelled.")
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                val msg = "Signature conflict with existing app ($rawMsg). Uninstall old app once, or use Browser Download."
                WhatsAppBotService.emitProgress("error", 0, 0, "Signature conflict: Uninstall old app once")
                WhatsAppBotService.appendLog(msg)
                Toast.makeText(context, "Old APK has different signing key—uninstall old version once then install.", Toast.LENGTH_LONG).show()
            }
            else -> {
                WhatsAppBotService.appendLog("PackageInstaller error ($status): $rawMsg — launching fallback installer...")
                WhatsAppBotService.emitProgress("update", 95, 2, "Opening fallback system installer...")
                UpdateHelper.fallbackViewApk(context)
            }
        }
    }
}
