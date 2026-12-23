package com.personal.utility

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import wabridge.EventCallback
import wabridge.Wabridge
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class WhatsAppBotService : Service() {

    companion object {
        const val ACTION_START = "com.personal.utility.ACTION_START"
        const val ACTION_STOP = "com.personal.utility.ACTION_STOP"
        const val ACTION_PAIR = "com.personal.utility.ACTION_PAIR"
        const val ACTION_LOGOUT = "com.personal.utility.ACTION_LOGOUT"
        const val ACTION_RESET_SESSION = "com.personal.utility.ACTION_RESET_SESSION"
        const val ACTION_HEARTBEAT = "com.personal.utility.ACTION_HEARTBEAT"
        const val ACTION_RESTORE_NOTIF = "com.personal.utility.ACTION_RESTORE_NOTIF"
        const val ACTION_RUN_SCHEDULED = "com.personal.utility.ACTION_RUN_SCHEDULED"
        const val EXTRA_PHONE = "extra_phone"
        private const val CHANNEL_ID = "wanexus_wa_channel_v2"
        private const val NOTIF_ID = 1001
        private const val HEARTBEAT_REQ_CODE = 2003
        private const val SCHEDULE_REQ_CODE = 2006

        @Volatile
        var currentStatus: String = "Disconnected"
            private set

        @Volatile
        var lastPairingCode: String = ""
            private set

        @Volatile
        var lastProgressTask: String = "idle"
            private set

        @Volatile
        var lastProgressPercent: Int = 0
            private set

        @Volatile
        var lastProgressEtaSec: Int = 0
            private set

        @Volatile
        var lastProgressDetail: String = "Idle · Ready to connect"
            private set

        private val recentLogs = Collections.synchronizedList(mutableListOf<String>())
        private val listeners = Collections.synchronizedSet(mutableSetOf<ServiceUiListener>())

        fun addUiListener(l: ServiceUiListener) {
            listeners.add(l)
            l.onStatusUpdate(currentStatus, lastPairingCode)
            l.onProgressUpdate(lastProgressTask, lastProgressPercent, lastProgressEtaSec, lastProgressDetail)
            l.onLogsUpdated(getLogsSnapshot())
        }

        fun removeUiListener(l: ServiceUiListener) {
            listeners.remove(l)
        }

        fun emitProgress(task: String, percent: Int, etaSec: Int, detail: String) {
            lastProgressTask = task
            lastProgressPercent = percent.coerceIn(0, 100)
            lastProgressEtaSec = etaSec.coerceAtLeast(0)
            lastProgressDetail = detail
            synchronized(listeners) {
                for (l in listeners) l.onProgressUpdate(lastProgressTask, lastProgressPercent, lastProgressEtaSec, lastProgressDetail)
            }
        }

        fun getLogsSnapshot(): String = synchronized(recentLogs) {
            recentLogs.joinToString("\n").ifEmpty { "Ready." }
        }

        fun appendLog(msg: String) {
            val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            synchronized(recentLogs) {
                recentLogs.add(0, "[$ts] $msg")
                if (recentLogs.size > 150) recentLogs.removeAt(recentLogs.lastIndex)
            }
            val snap = getLogsSnapshot()
            synchronized(listeners) {
                for (l in listeners) l.onLogsUpdated(snap)
            }
        }

        fun notifySettingsChanged() {
            synchronized(listeners) {
                for (l in listeners) l.onSettingsChanged()
            }
        }

        fun scheduleNextTaskAlarm(context: Context) {
            try {
                val appCtx = context.applicationContext
                val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent = Intent(appCtx, WhatsAppBotService::class.java).setAction(ACTION_RUN_SCHEDULED)
                val nextAt = try { BotConfigStore(appCtx).getNextPendingScheduleTime() } catch (_: Exception) { 0L }
                if (nextAt <= 0L) {
                    val existing = PendingIntent.getForegroundService(
                        appCtx,
                        SCHEDULE_REQ_CODE,
                        intent,
                        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                    )
                    if (existing != null) am.cancel(existing)
                    return
                }
                val pi = PendingIntent.getForegroundService(
                    appCtx,
                    SCHEDULE_REQ_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val triggerAt = maxOf(nextAt, System.currentTimeMillis() + 1000L)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                }
            } catch (_: Exception) {
            }
        }

        fun postWhatsAppCallReadyNotification(
            context: Context,
            targetName: String,
            phoneDigits: String,
            videoCall: Boolean,
            callIntent: Intent
        ) {
            try {
                val appCtx = context.applicationContext
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val chId = "wanexus_call_action_v1"
                val ch = NotificationChannel(chId, "WhatsApp Call Prompts", NotificationManager.IMPORTANCE_HIGH)
                nm.createNotificationChannel(ch)
                val pi = PendingIntent.getActivity(
                    appCtx,
                    (System.currentTimeMillis() % 10000L).toInt() + 4100,
                    callIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val kind = if (videoCall) "ভিডিও কল" else "ভয়েস কল"
                val notif = Notification.Builder(appCtx, chId)
                    .setSmallIcon(R.drawable.ic_wa_shield)
                    .setContentTitle("📞 WhatsApp $kind প্রস্তুত: $targetName")
                    .setContentText("+$phoneDigits-এ $kind শুরু করতে ট্যাপ করুন")
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build()
                nm.notify(3105, notif)
            } catch (_: Exception) {
            }
        }
    }

    interface ServiceUiListener {
        fun onStatusUpdate(status: String, pairingCode: String)
        fun onProgressUpdate(task: String, percent: Int, etaSec: Int, detail: String)
        fun onLogsUpdated(logsText: String)
        fun onSettingsChanged() {}
    }

    private lateinit var store: BotConfigStore
    private val workerExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val watchdogExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val chatQueues = ConcurrentHashMap<String, ExecutorService>()
    private val dmCooldowns = ConcurrentHashMap<String, Long>()
    private val groupCooldowns = ConcurrentHashMap<String, Long>()
    private val groupActiveSpeakers = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()
    private val storyCooldowns = ConcurrentHashMap<String, Long>()
    private val seenIncomingIds = Collections.synchronizedSet(LinkedHashSet<String>())
    private val seenStoryIds = Collections.synchronizedSet(LinkedHashSet<String>())
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var audioKeepAlive: KeepAliveAudioEngine? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val scheduleLock = Any()
    private val agentTaskLock = Any()
    @Volatile
    private var stopRequested = false

    override fun onCreate() {
        super.onCreate()
        store = BotConfigStore(this)
        HarnessSuite104.init(this)
        val bootAudit = HarnessSuite104.runSmokeIntegrityCheck()
        appendLog("Harness #104 Boot Audit: ${if (bootAudit.ok) "OK" else "ISSUES"} (${bootAudit.uniqueIds}/${bootAudit.total}, ${bootAudit.phasesCovered} phases, gaps=${bootAudit.missingNumbers.size})")
        audioKeepAlive = KeepAliveAudioEngine(this)
        try {
            Wabridge.setMediaCacheDir(File(filesDir, "wa_voice_cache").absolutePath)
        } catch (_: Exception) {
        }
        createNotificationChannel()
        ensureForeground("WaNexus 24/7 Active (Screen-Off Safe)")
        acquireWakeLock()
        registerNetworkWatchdog()
        startKeepAliveWatchdog()
        scheduleWatchdogPulse()
        scheduleNextTaskAlarm(this)
        AiBrainEngine.progressReporter = { pct, eta, detail ->
            emitProgress("ai", pct, eta, detail)
        }
        AiBrainEngine.errorReporter = { errMsg ->
            appendLog(errMsg)
        }
        workerExecutor.execute {
            try {
                VoiceEngine.inspectGoogleSpeechServices(this, store) { st ->
                    appendLog(st.summaryText)
                    notifySettingsChanged()
                }
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val fgLabel = if (currentStatus == "Disconnected") "WaNexus 24/7 Active (Screen-Off Safe)" else "WaNexus 24/7 · $currentStatus"
        ensureForeground(fgLabel)
        val dbFile = File(filesDir, "whatsmeow_session.db").absolutePath

        when (intent?.action) {
            ACTION_STOP -> {
                stopRequested = true
                cancelWatchdogPulse()
                audioKeepAlive?.stop()
                val cur = store.loadSettings()
                store.saveSettings(cur.copy(serviceShouldRun = false))
                workerExecutor.execute {
                    try {
                        Wabridge.stop()
                    } catch (_: Exception) {}
                    releaseWakeLock()
                    updateStatus("Disconnected", "")
                    appendLog("WhatsApp service stopped by owner.")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_RESET_SESSION -> {
                stopRequested = false
                workerExecutor.execute {
                    try {
                        lastPairingCode = ""
                        Wabridge.setCallback(bridgeCallback)
                        Wabridge.resetSession(dbFile)
                        updateStatus("Ready to Pair (Session Reset)", "")
                    } catch (e: Exception) {
                        appendLog("Reset error: ${e.message}")
                    }
                }
                return START_STICKY
            }
            ACTION_LOGOUT -> {
                stopRequested = true
                cancelWatchdogPulse()
                audioKeepAlive?.stop()
                val cur = store.loadSettings()
                store.saveSettings(cur.copy(serviceShouldRun = false))
                workerExecutor.execute {
                    try {
                        Wabridge.logout()
                        appendLog("WhatsApp session logged out & unlinked.")
                    } catch (e: Exception) {
                        appendLog("Logout note: ${e.message}")
                    }
                    updateStatus("Logged Out", "")
                }
                return START_STICKY
            }
            ACTION_RESTORE_NOTIF -> {
                if (!stopRequested) {
                    ensureForeground("WaNexus 24/7 · $currentStatus")
                    acquireWakeLock()
                    audioKeepAlive?.start()
                }
                return START_STICKY
            }
            ACTION_HEARTBEAT -> {
                stopRequested = false
                acquireWakeLock()
                audioKeepAlive?.start()
                scheduleWatchdogPulse()
                scheduleNextTaskAlarm(this)
                workerExecutor.execute {
                    if (hasInternetConnection()) {
                        try {
                            Wabridge.reconnectIfNeeded(dbFile)
                        } catch (_: Exception) {}
                    } else {
                        updateStatus("Waiting for Data (24/7 Standby)", lastPairingCode)
                        ensureForeground("WaNexus 24/7 Standby · Waiting for Data")
                    }
                    processDueScheduledTasks()
                    processDueAgentTasks()
                }
                return START_STICKY
            }
            ACTION_RUN_SCHEDULED -> {
                stopRequested = false
                acquireWakeLock()
                audioKeepAlive?.start()
                scheduleWatchdogPulse()
                workerExecutor.execute {
                    if (hasInternetConnection()) {
                        try {
                            Wabridge.reconnectIfNeeded(dbFile)
                        } catch (_: Exception) {}
                    }
                    processDueScheduledTasks()
                    processDueAgentTasks()
                }
                return START_STICKY
            }
            ACTION_PAIR -> {
                stopRequested = false
                val cur = store.loadSettings()
                store.saveSettings(cur.copy(serviceShouldRun = true))
                acquireWakeLock()
                audioKeepAlive?.start()
                scheduleWatchdogPulse()
                val phone = intent.getStringExtra(EXTRA_PHONE)?.trim().orEmpty()
                workerExecutor.execute {
                    if (!hasInternetConnection()) {
                        updateStatus("Waiting for Data (24/7 Standby)", "")
                        emitProgress("error", 0, 0, "No active internet connection (service stays active)")
                        appendLog("No internet connection right now; service stays active waiting for data.")
                        return@execute
                    }
                    lastPairingCode = ""
                    Wabridge.setCallback(bridgeCallback)
                    try {
                        appendLog("Starting WhatsApp pairing handshake for $phone...")
                        val code = Wabridge.requestPairingCode(dbFile, phone)
                        updateStatus("Enter Code in WhatsApp", code)
                        appendLog("Pairing Code ready: $code (valid ~160s)")
                    } catch (e: Exception) {
                        emitProgress("error", 0, 0, "Pairing failed: ${e.message}")
                        updateStatus("Pairing Failed (Retry)", "")
                        appendLog("Pairing failed: ${e.message}")
                    }
                }
                return START_STICKY
            }
            else -> {
                stopRequested = false
                val cur = store.loadSettings()
                if (!cur.serviceShouldRun) {
                    store.saveSettings(cur.copy(serviceShouldRun = true))
                }
                acquireWakeLock()
                audioKeepAlive?.start()
                scheduleWatchdogPulse()
                scheduleNextTaskAlarm(this)
                workerExecutor.execute {
                    startBridgeIfNeeded()
                    processDueScheduledTasks()
                    processDueAgentTasks()
                }
                return START_STICKY
            }
        }
    }

    private fun processDueScheduledTasks() = synchronized(scheduleLock) {
        val nowMs = System.currentTimeMillis()
        val dueTasks = store.getDueScheduledTasks(nowMs)
        if (dueTasks.isEmpty()) {
            scheduleNextTaskAlarm(this)
            return@synchronized
        }

        val waOnline = try {
            hasInternetConnection() && Wabridge.isConnected()
        } catch (_: Exception) {
            false
        }
        if (!waOnline) {
            for (task in dueTasks) {
                if (nowMs - task.scheduledAtMs > 12 * 3_600_000L) {
                    store.updateScheduledTaskStatus(task.id, "failed", "Offline >12h expired", 0L, 0L)
                } else {
                    store.updateScheduledTaskStatus(task.id, "pending", "Waiting for WA connection", 0L, 0L)
                }
            }
            scheduleNextTaskAlarm(this)
            return@synchronized
        }

        val settings = store.loadSettings()
        val keys = store.getGeminiKeys()
        val selfJid = try { Wabridge.getSelfJID() } catch (_: Exception) { "" }

        for (task in dueTasks) {
            try {
                val targetPhone = BotConfigStore.normalizePhoneKey(task.targetJid)
                val finalMsg = if (task.messageText.isNotBlank()) {
                    task.messageText.trim()
                } else {
                    val prof = store.getContactProfile(task.targetJid, targetPhone)
                    val directives = store.buildDynamicAgentDirectivesForChat(task.targetJid, targetPhone, task.targetName)
                    AiBrainEngine.generateStarterMessage(
                        settings = settings,
                        geminiKeys = keys,
                        targetName = task.targetName,
                        instructionText = task.aiPrompt.ifBlank { "Scheduled message" },
                        desiredStyle = "",
                        starterHint = "",
                        honorific = prof?.honorific.orEmpty(),
                        customNickname = prof?.customNickname.orEmpty(),
                        dynamicDirectives = directives,
                        store = store
                    ).trim()
                }
                if (finalMsg.isBlank()) {
                    throw IllegalStateException("AI API unavailable (Bot Read-Only — no fallback SMS sent)")
                }

                Wabridge.sendPresence(task.targetJid, true)
                Thread.sleep(500L)
                Wabridge.sendText(task.targetJid, finalMsg, "", "", "", "")
                Wabridge.sendPresence(task.targetJid, false)
                store.appendOwnerTurn(task.targetJid, finalMsg)
                store.incrementDailyReplyCount()

                if (task.recurrence == "daily") {
                    var nextAt = task.scheduledAtMs + 86_400_000L
                    while (nextAt <= nowMs) nextAt += 86_400_000L
                    store.updateScheduledTaskStatus(task.id, "pending", "", nowMs, nextAt)
                } else {
                    store.updateScheduledTaskStatus(task.id, "sent", "", nowMs, 0L)
                }

                if (selfJid.isNotBlank() && selfJid != task.targetJid) {
                    try {
                        Wabridge.sendText(
                            selfJid,
                            "⏰ *[Scheduled Sent #${task.id}]* -> *${task.targetName}* (${BotConfigStore.formatBdTime(nowMs)}):\n\"$finalMsg\"",
                            "", "", "", ""
                        )
                    } catch (_: Exception) {}
                }
                appendLog("Scheduled #${task.id} sent -> ${task.targetName}")
            } catch (e: Exception) {
                if (nowMs - task.scheduledAtMs > 30 * 60_000L) {
                    store.updateScheduledTaskStatus(task.id, "failed", e.message ?: "send error", 0L, 0L)
                } else {
                    store.updateScheduledTaskStatus(task.id, "pending", e.message ?: "retrying", 0L, 0L)
                }
                appendLog("Scheduled #${task.id} error: ${e.message}")
            }
        }
        scheduleNextTaskAlarm(this)
        notifySettingsChanged()
    }

    private fun knockOwnerInSelfChat(messageText: String) {
        val cleanMsg = messageText.trim()
        if (cleanMsg.isBlank()) return
        store.appendTurn("SELF_COPILOT", "assistant", cleanMsg.take(1500))
        try {
            val selfJid = Wabridge.getSelfJID()
            if (Wabridge.isConnected() && selfJid.isNotBlank()) {
                Wabridge.sendText(selfJid, cleanMsg, "", "", "", "")
            }
        } catch (e: Exception) {
            appendLog("Self-Chat knock error: ${e.message}")
        }
        notifySettingsChanged()
    }

    private fun syncSubscribedChannelsOnce() {
        try {
            val json = Wabridge.fetchRecentChannelPostsJSON(6)
            val (chCount, postCount) = store.syncChannelsAndPostsFromBridgeJson(json)
            if (chCount > 0 || postCount > 0) {
                appendLog("Channels Sync: $chCount channel(s), $postCount recent post(s) indexed.")
                notifySettingsChanged()
            }
        } catch (e: Exception) {
            appendLog("Channels Sync error: ${e.message}")
        }
    }

    private fun sendRealtimeSelfAlertIfEnabled(
        settings: BotSettings,
        sourceType: String,
        title: String,
        mediaKind: String,
        summary: String
    ) {
        if (!settings.realtimeReadEnabled || !settings.realtimeDigestSelfChat || !settings.selfChatEnabled) return
        val cleanSummary = summary.trim()
        if (cleanSummary.isBlank()) return
        val icon = when (sourceType) {
            "channel" -> "📢"
            "story" -> "📸"
            "group" -> "👥"
            else -> "💬"
        }
        val label = when (sourceType) {
            "channel" -> "Channel"
            "story" -> "Story"
            "group" -> "Group"
            else -> "DM"
        }
        val msg = "$icon *[Live Read · $label]* *$title* ($mediaKind):\n_${cleanSummary.take(320)}_"
        knockOwnerInSelfChat(msg)
    }

    private fun notifyAgentWatchesForIncomingMessage(
        memoryJid: String,
        rawSenderJid: String,
        senderPhone: String,
        senderName: String,
        incomingText: String
    ) = synchronized(agentTaskLock) {
        val candidateJids = listOf(memoryJid, rawSenderJid).filter { it.isNotBlank() }.distinct()
        val watches = store.findMatchingActiveWatchesForChat(candidateJids, senderPhone)
            .filter { it.taskType in setOf("watch_reply", "watch_inbox") }
        if (watches.isEmpty()) return@synchronized
        val nowMs = System.currentTimeMillis()
        for (task in watches) {
            val summary = "[$senderName @ ${BotConfigStore.formatBdTime(nowMs)}]: ${incomingText.take(260)}"
            store.updateAgentTaskProgress(
                id = task.id,
                status = "completed",
                progressNote = "ইনকামিং মেসেজ পাওয়া গেছে (${BotConfigStore.formatBdTime(nowMs)})",
                resultSummary = summary,
                nextCheckAtMs = 0L,
                lastCheckedAtMs = nowMs,
                completedAtMs = nowMs,
                notifiedOwner = true
            )
            val knock = buildString {
                appendLine("✅ *[Agent Update #T${task.id}]* — *${senderName.ifBlank { task.targetName }}* থেকে নতুন মেসেজ পাওয়া গেছে!")
                appendLine("• সময়: *${BotConfigStore.formatBdTime(nowMs)}*")
                append("• মেসেজ: _\"${incomingText.take(400)}\"_")
            }
            knockOwnerInSelfChat(knock)
            appendLog("Agent Task #T${task.id} completed via live DM from $senderName")
        }
    }

    private fun processDueAgentTasks() = synchronized(agentTaskLock) {
        val nowMs = System.currentTimeMillis()
        val due = store.getDueAgentTasks(nowMs)
        if (due.isEmpty()) return@synchronized

        val waOnline = try {
            hasInternetConnection() && Wabridge.isConnected()
        } catch (_: Exception) {
            false
        }

        for (task in due) {
            try {
                when (task.taskType) {
                    "watch_reply", "watch_inbox" -> {
                        val candidateJids = LinkedHashSet<String>().apply {
                            if (task.targetJid.isNotBlank()) add(task.targetJid)
                            if (task.targetPhone.isNotBlank()) addAll(store.findChatJidsByPhoneKey(task.targetPhone))
                        }.toList()
                        val newUserTurns = if (candidateJids.isNotEmpty()) {
                            store.getTurnsAfterForJids(candidateJids, task.createdAtMs, 10)
                                .filter { it.role == "user" }
                        } else emptyList()

                        if (newUserTurns.isNotEmpty()) {
                            val latest = newUserTurns.last()
                            val summary = "${task.targetName}: ${latest.text.take(260)}"
                            store.updateAgentTaskProgress(
                                id = task.id,
                                status = "completed",
                                progressNote = "নতুন মেসেজ পাওয়া গেছে (${BotConfigStore.formatBdTime(nowMs)})",
                                resultSummary = summary,
                                nextCheckAtMs = 0L,
                                lastCheckedAtMs = nowMs,
                                completedAtMs = nowMs,
                                notifiedOwner = true
                            )
                            val knock = buildString {
                                appendLine("✅ *[Agent Update #T${task.id}]* — *${task.targetName}* থেকে উত্তর/মেসেজ পাওয়া গেছে!")
                                appendLine("• সময়: *${BotConfigStore.formatBdTime(latest.timestampMs)}*")
                                append("• মেসেজ: _\"${latest.text.take(400)}\"_")
                            }
                            knockOwnerInSelfChat(knock)
                            appendLog("Agent Task #T${task.id} completed (found ${newUserTurns.size} turns)")
                        } else if (nowMs >= task.deadlineMs) {
                            val reason = if (!waOnline) {
                                "WhatsApp ব্রিজ অফলাইন থাকায় নতুন মেসেজ সিঙ্ক হয়নি"
                            } else {
                                "নির্ধারিত সময়সীমা (${task.etaText}) পর্যন্ত এই নাম্বার থেকে কোনো নতুন ইনকামিং মেসেজ আসেনি"
                            }
                            store.updateAgentTaskProgress(
                                id = task.id,
                                status = "not_found",
                                progressNote = "সময় শেষ ($reason)",
                                resultSummary = reason,
                                nextCheckAtMs = 0L,
                                lastCheckedAtMs = nowMs,
                                completedAtMs = nowMs,
                                notifiedOwner = true
                            )
                            val knock = buildString {
                                appendLine("⚠️ *[Agent Update #T${task.id}]* — ফলো-আপ রিপোর্ট (পাওয়া যায়নি)")
                                appendLine("• লক্ষ্য: *${task.targetName}*")
                                appendLine("• ফলাফল: $reason।")
                                append("💡 আবার চেক করতে চাইলে লিখুন: _\"${task.targetName}-কে আবার ১০ মিনিট মনিটর করো\"_")
                            }
                            knockOwnerInSelfChat(knock)
                            appendLog("Agent Task #T${task.id} ended (not_found): $reason")
                        } else {
                            store.updateAgentTaskProgress(
                                id = task.id,
                                status = "running",
                                progressNote = "সর্বশেষ চেক ${BotConfigStore.formatBdTime(nowMs)} — নতুন মেসেজ আসেনি, ২০ সেকেন্ড পর আবার চেক হবে",
                                resultSummary = "",
                                nextCheckAtMs = nowMs + 20_000L,
                                lastCheckedAtMs = nowMs
                            )
                        }
                    }
                    "delayed_check" -> {
                        val query = task.targetPhone.ifBlank { task.targetName }.ifBlank { task.instructionText }
                        val audit = store.auditAllContactCommunicationChannels(query, this)
                        val msg = if (audit != null) {
                            "✅ *[Agent Update #T${task.id}]* — সম্পূর্ণ যাচাই সম্পন্ন:\n\n${store.formatContactChannelAuditReportForUser(audit)}"
                        } else {
                            "⚠️ *[Agent Update #T${task.id}]* — যাচাই সম্পন্ন হয়েছে, তবে নির্দিষ্ট কোনো কন্টাক্ট বা প্রসেস ডেটা পাওয়া যায়নি (${task.instructionText.take(80)})।"
                        }
                        store.updateAgentTaskProgress(
                            id = task.id,
                            status = if (audit != null) "completed" else "not_found",
                            progressNote = "অডিট সম্পন্ন",
                            resultSummary = msg.take(400),
                            nextCheckAtMs = 0L,
                            lastCheckedAtMs = nowMs,
                            completedAtMs = nowMs,
                            notifiedOwner = true
                        )
                        knockOwnerInSelfChat(msg)
                    }
                    "retry_command" -> {
                        if (!waOnline && nowMs < task.deadlineMs) {
                            store.updateAgentTaskProgress(
                                id = task.id,
                                status = "running",
                                progressNote = "WhatsApp অনলাইন হওয়ার অপেক্ষায়...",
                                resultSummary = "",
                                nextCheckAtMs = nowMs + 20_000L,
                                lastCheckedAtMs = nowMs
                            )
                        } else {
                            val reply = SelfChatCopilot.handleCommand(
                                rawText = task.instructionText,
                                store = store,
                                statusLabel = currentStatus,
                                contextChatJid = "",
                                contextGroupName = "",
                                context = this
                            ) { _ -> notifySettingsChanged() }
                            store.updateAgentTaskProgress(
                                id = task.id,
                                status = "completed",
                                progressNote = "পুনঃচেষ্টা সম্পন্ন",
                                resultSummary = reply.take(400),
                                nextCheckAtMs = 0L,
                                lastCheckedAtMs = nowMs,
                                completedAtMs = nowMs,
                                notifiedOwner = true
                            )
                            knockOwnerInSelfChat("✅ *[Agent Retry #T${task.id}]* — ফলাফল:\n\n$reply")
                        }
                    }
                    else -> {
                        store.updateAgentTaskProgress(
                            id = task.id,
                            status = "completed",
                            progressNote = "সম্পন্ন",
                            resultSummary = task.progressNote,
                            nextCheckAtMs = 0L,
                            lastCheckedAtMs = nowMs,
                            completedAtMs = nowMs,
                            notifiedOwner = true
                        )
                    }
                }
            } catch (e: Exception) {
                appendLog("Agent Task #T${task.id} error: ${e.message}")
                if (nowMs >= task.deadlineMs) {
                    store.updateAgentTaskProgress(
                        id = task.id,
                        status = "failed",
                        progressNote = "Error: ${e.message}",
                        resultSummary = e.message ?: "Unknown error",
                        nextCheckAtMs = 0L,
                        lastCheckedAtMs = nowMs,
                        completedAtMs = nowMs,
                        notifiedOwner = true
                    )
                    knockOwnerInSelfChat("❌ *[Agent Task #T${task.id}]* সম্পন্ন করা যায়নি: ${e.message}")
                } else {
                    store.updateAgentTaskProgress(
                        id = task.id,
                        status = "running",
                        progressNote = "Retry after error: ${e.message}",
                        resultSummary = "",
                        nextCheckAtMs = nowMs + 25_000L,
                        lastCheckedAtMs = nowMs
                    )
                }
            }
        }
    }

    private fun startBridgeIfNeeded() {
        Wabridge.setCallback(bridgeCallback)
        if (!hasInternetConnection()) {
            updateStatus("Waiting for Data (24/7 Standby)", lastPairingCode)
            ensureForeground("WaNexus 24/7 Standby · Waiting for Data")
            emitProgress("idle", 0, 0, "No internet right now · Service stays active 24/7")
            appendLog("No internet connection; staying active in background waiting for data.")
            return
        }
        val dbFile = File(filesDir, "whatsmeow_session.db").absolutePath
        try {
            Wabridge.start(dbFile, bridgeCallback)
        } catch (e: Exception) {
            appendLog("WhatsApp start error: ${e.message}")
            emitProgress("error", 0, 0, "Start error: ${e.message}")
            updateStatus("Error", lastPairingCode)
        }
    }

    private val bridgeCallback = object : EventCallback {
        override fun onStatus(status: String) {
            val label = when (status) {
                "connected" -> "Connected (Online)"
                "connecting" -> "Connecting..."
                "awaiting_pairing" -> "Ready to Pair (Enter Phone)"
                "logged_out" -> "Logged Out (Pair Again)"
                else -> "Disconnected"
            }
            val code = if (status == "connected" || status == "awaiting_pairing" || status == "logged_out") "" else lastPairingCode
            updateStatus(label, code)
            ensureForeground("WaNexus: $label")
            if (status == "connected") {
                workerExecutor.execute { syncSubscribedChannelsOnce() }
            }
        }

        override fun onPairingCode(code: String) {
            updateStatus("Enter Code in WhatsApp", code)
        }

        override fun onProgress(task: String, percent: Int, etaSeconds: Int, detail: String) {
            emitProgress(task, percent, etaSeconds, detail)
        }

        override fun onLog(level: String, msg: String) {
            appendLog("[$level] $msg")
        }

        override fun onOwnerManualMessage(chatJid: String, text: String) {
            val s = store.loadSettings()
            val canon = BotConfigStore.resolveCanonicalJidSafe(chatJid).ifBlank { chatJid }
            if (!canon.endsWith("@g.us") && canon != "status@broadcast") {
                val phoneKey = BotConfigStore.normalizePhoneKey(canon)
                if (phoneKey.isNotEmpty()) {
                    store.recordKnownContact(canon, phoneKey, "")
                }
            }
            store.appendOwnerTurn(canon, text)
            if (s.ownerTakeoverEnabled && s.takeoverPauseMin > 0) {
                val until = System.currentTimeMillis() + s.takeoverPauseMin * 60_000L
                store.setTakeoverUntil(canon, until)
                appendLog("Owner typed in ${canon.substringBefore('@')}; AI paused ${s.takeoverPauseMin}m.")
            }
        }

        override fun onHistoryBatch(jsonPayload: String) {
            workerExecutor.execute {
                try {
                    val (contactsSynced, turnsSynced) = store.importHistoryBatchFromBridge(jsonPayload)
                    if (contactsSynced > 0 || turnsSynced > 0) {
                        appendLog("Auto-DB Sync: +$contactsSynced contacts, +$turnsSynced historical messages saved.")
                        notifySettingsChanged()
                    }
                } catch (e: Exception) {
                    appendLog("Auto-DB Sync error: ${e.message}")
                }
            }
        }

        override fun onIncomingMessage(jsonPayload: String) {
            val data = try { JSONObject(jsonPayload) } catch (_: Exception) { return }
            val msgId = data.optString("msgId", "")
            val chatJid = data.optString("chatJid", "")
            val canonicalChatJid = data.optString("canonicalChatJid", chatJid).ifBlank { chatJid }
            if (chatJid.isEmpty()) return

            // Strictly deduplicate per msgId to prevent double processing
            if (msgId.isNotEmpty()) {
                synchronized(seenIncomingIds) {
                    if (!seenIncomingIds.add(msgId)) return
                    if (seenIncomingIds.size > 500) {
                        val iter = seenIncomingIds.iterator()
                        if (iter.hasNext()) {
                            iter.next()
                            iter.remove()
                        }
                    }
                }
            }

            // 0.0ms Immediate DB Scan & Contact/Message Persistence before queue/delay
            val receivedAtMs = System.currentTimeMillis()
            val isFromMe = data.optBoolean("isFromMe", false)
            val isSelfChat = data.optBoolean("isSelfChat", false)
            val isStory = data.optBoolean("isStory", false)
            val isGroup = data.optBoolean("isGroup", false)
            val isChannel = data.optBoolean("isChannel", false)
            val channelName = data.optString("channelName", "").trim()
            val rawText = data.optString("text", "")
            val mediaKind = data.optString("mediaKind", "text")
            val senderJid = data.optString("senderJid", chatJid)
            val senderPhone = data.optString("senderPhone", "")
            val savedContactName = data.optString("savedContactName", "").trim()
            val senderName = when {
                isChannel -> channelName.ifBlank { chatJid.substringBefore('@') }
                savedContactName.isNotBlank() -> savedContactName
                else -> data.optString("senderName", "").trim().ifBlank { senderPhone.ifBlank { "Friend" } }
            }
            val memoryJid = if (isGroup || isChannel) chatJid else canonicalChatJid
            var preArchivedText = false
            val quickSettings = store.loadSettings()

            if (!isFromMe && !isSelfChat && !isStory && !isChannel && mediaKind != "reaction") {
                if (!isGroup) {
                    store.recordKnownContact(memoryJid, senderPhone, senderName)
                } else if (senderPhone.isNotBlank()) {
                    store.recordKnownContact("$senderPhone@s.whatsapp.net", senderPhone, senderName)
                }
                if (rawText.isNotBlank() && !rawText.trim().startsWith(".")) {
                    val immediateText = if (isGroup) "$senderName: ${rawText.trim()}" else rawText.trim()
                    store.appendTurn(memoryJid, "user", immediateText)
                    preArchivedText = true
                }
            }

            if (quickSettings.masterEnabled && quickSettings.realtimeReadEnabled && !isSelfChat && mediaKind != "reaction" && (!isFromMe || isChannel)) {
                val rtType = when {
                    isChannel -> "channel"
                    isStory -> "story"
                    isGroup -> "group"
                    else -> "dm"
                }
                val rtTitle = when {
                    isChannel -> channelName.ifBlank { chatJid.substringBefore('@') }
                    isGroup -> data.optString("groupName", "WhatsApp Group").ifBlank { "WhatsApp Group" }
                    else -> senderName
                }
                if (rawText.isNotBlank() && !rawText.trim().startsWith(".")) {
                    val rtKey = if (msgId.isNotBlank()) "$rtType|$memoryJid|$msgId" else "$rtType|$memoryJid|${receivedAtMs / 2_000L}"
                    store.recordRealtimeEvent(
                        dedupeKey = rtKey,
                        sourceType = rtType,
                        chatJid = memoryJid,
                        sourceTitle = rtTitle,
                        senderName = senderName,
                        mediaKind = mediaKind,
                        contentText = rawText.trim(),
                        aiSummary = "",
                        eventAtMs = receivedAtMs
                    )
                }
            }

            enqueueForChat(canonicalChatJid) {
                handleIncomingQueued(data, preArchivedText, receivedAtMs)
            }
        }
    }

    private fun enqueueForChat(chatJid: String, task: () -> Unit) {
        val queue = chatQueues.computeIfAbsent(chatJid) { Executors.newSingleThreadExecutor() }
        queue.execute {
            try {
                task()
            } catch (e: Exception) {
                appendLog("Queue error (${chatJid.substringBefore('@')}): ${e.message}")
            }
        }
    }

    private fun handleIncomingQueued(
        data: JSONObject,
        preArchivedText: Boolean = false,
        receivedAtMs: Long = System.currentTimeMillis()
    ) {
        val settings = store.loadSettings()
        val msgId = data.optString("msgId", "")
        val chatJid = data.optString("chatJid", "")
        val canonicalChatJid = data.optString("canonicalChatJid", chatJid).ifBlank { chatJid }
        val senderJid = data.optString("senderJid", chatJid)
        val rawSenderJid = data.optString("rawSenderJid", senderJid).ifBlank { senderJid }
        val senderAltJid = data.optString("senderAltJid", "")
        val senderPhone = data.optString("senderPhone", "")
        val savedContactName = data.optString("savedContactName", "").trim()
        val senderName = savedContactName
            .ifBlank { data.optString("senderName", "").trim() }
            .ifBlank { senderPhone.ifBlank { "Friend" } }
        val groupName = data.optString("groupName", "WhatsApp Group")
        val rawText = data.optString("text", "")
        val matchedUrl = data.optString("matchedUrl", "")
        val mediaKind = data.optString("mediaKind", "text")
        val audioPath = data.optString("audioPath", "")
        val audioMime = data.optString("audioMime", "audio/ogg")
        val audioSeconds = data.optInt("audioSeconds", 0)
        val mediaPath = data.optString("mediaPath", audioPath)
        val mediaMime = data.optString("mediaMime", audioMime)
        val mediaWidth = data.optInt("mediaWidth", 0)
        val mediaHeight = data.optInt("mediaHeight", 0)
        val mediaDurationSec = data.optInt("mediaDurationSec", audioSeconds)
        val fileName = data.optString("fileName", "")
        val linkInspectText = listOf(rawText, matchedUrl, fileName).filter { it.isNotBlank() }.joinToString(" ")
        val isGroup = data.optBoolean("isGroup", false)
        val isStory = data.optBoolean("isStory", false)
        val isChannel = data.optBoolean("isChannel", false)
        val channelName = data.optString("channelName", "").trim().ifBlank { chatJid.substringBefore('@') }
        val isSelfChat = data.optBoolean("isSelfChat", false)
        val isFromMe = data.optBoolean("isFromMe", false)
        val isDirectlyAddressed = data.optBoolean("isDirectlyAddressed", false)
        val isQuotingBot = data.optBoolean("isQuotingBot", false)
        val senderIsAdmin = data.optBoolean("senderIsAdmin", false)
        val botIsAdmin = data.optBoolean("botIsAdmin", false)
        val quotedStanzaID = data.optString("quotedStanzaId", "")
        val quotedSenderJid = data.optString("quotedSenderJid", "")
        val quotedText = data.optString("quotedText", "")
        val mentionedJids = parseStringArray(data.optJSONArray("mentionedJids"))
        val memoryJid = if (isGroup || isChannel) chatJid else canonicalChatJid
        val rtSourceType = when {
            isChannel -> "channel"
            isStory -> "story"
            isGroup -> "group"
            else -> "dm"
        }
        val rtSourceTitle = when {
            isChannel -> channelName
            isGroup -> groupName
            else -> senderName
        }
        val rtDedupeKey = if (msgId.isNotBlank()) "$rtSourceType|$memoryJid|$msgId" else "$rtSourceType|$memoryJid|${receivedAtMs / 2_000L}"

        fun archiveIncomingIfNeeded(turnText: String) {
            if (!preArchivedText || mediaKind != "text" || quotedText.isNotBlank()) {
                store.appendTurn(memoryJid, "user", turnText)
            }
        }

        // 1. Self-Chat Copilot (supports text, voice notes, images, videos & documents + Vault archiving)
        if (isSelfChat) {
            if (!settings.selfChatEnabled) return
            var selfInput = rawText
            if (mediaKind == "audio") {
                if (!settings.voiceReadEnabled && selfInput.isBlank()) {
                    sendHumanizedText(chatJid, rawSenderJid, msgId, "ℹ️ ভয়েস রিডার বন্ধ আছে। চালু করতে লিখুন: *voiceread on*", msgId, rawSenderJid, "[Voice Note]", settings, markReadFirst = false, useHumanDelay = false)
                    return
                }
                val vr = if (settings.voiceReadEnabled) {
                    VoiceEngine.readIncomingVoiceNote(this, store, settings, store.getGeminiKeys(), audioPath, audioMime, audioSeconds, senderName)
                } else null
                val vaultedAudio = store.saveMediaFileToVault(audioPath, fileName.ifBlank { "self_voice_${System.currentTimeMillis()}.ogg" })
                if (vaultedAudio.isNotBlank() || (vr != null && vr.transcript.isNotBlank())) {
                    store.insertVaultItem(
                        VaultItemRecord(
                            id = 0L,
                            chatJid = "SELF_COPILOT",
                            senderName = settings.ownerName,
                            itemType = "audio",
                            originalName = fileName.ifBlank { "Self Voice (${audioSeconds}s)" },
                            vaultPath = vaultedAudio,
                            mimeType = audioMime,
                            summaryText = "Voice Note (${audioSeconds}s · ${vr?.method ?: "saved"})",
                            extractedText = vr?.transcript?.ifBlank { vr.acousticNote }.orEmpty(),
                            isSelfChat = true,
                            createdAtMs = System.currentTimeMillis()
                        )
                    )
                    notifySettingsChanged()
                }
                if (selfInput.isBlank() && vr != null) {
                    if (vr.transcript.isNotBlank()) {
                        selfInput = vr.transcript
                        appendLog("Self-Chat Voice (${audioSeconds}s · ${vr.method}): ${selfInput.take(60)}")
                    } else if (!settings.zeroTokenMode) {
                        selfInput = "আমি সেলফ-চ্যাটে ${audioSeconds} সেকেন্ডের একটি ভয়েস নোট পাঠিয়েছি যা ভল্টে সেভ হয়েছে, তবে বট স্পিচ-টু-টেক্সটে শব্দ পরিষ্কার ধরতে পারেনি (${vr.method} · ${vr.acousticNote})। সুন্দর ও ভদ্রভাবে বাংলায় আমাকে এটি জানান।"
                        appendLog("Self-Chat Voice (${vr.method}) -> forwarded to AI")
                    } else {
                        val notice = "⚠️ ভয়েস নোটটি ভল্টে সেভ হয়েছে, তবে AI পজ থাকায় ও স্পিচ-টু-টেক্সটে কথা না বোঝায় প্রসেস হয়নি (${vr.method})।\n${vr.acousticNote}"
                        sendHumanizedText(chatJid, rawSenderJid, msgId, notice, msgId, rawSenderJid, "[Voice Note]", settings, markReadFirst = false, useHumanDelay = false)
                        appendLog("Self-Chat Voice unreadable (${vr.method}): ${vr.acousticNote}")
                        return
                    }
                }
            } else if (mediaKind in setOf("image", "video", "gif", "document", "sticker")) {
                val mr = MediaAnalyzerEngine.analyzeIncomingMedia(
                    context = this,
                    store = store,
                    settings = settings,
                    geminiKeys = store.getGeminiKeys(),
                    mediaKind = mediaKind,
                    mediaPath = mediaPath,
                    mediaMime = mediaMime,
                    mediaWidth = mediaWidth,
                    mediaHeight = mediaHeight,
                    mediaDurationSec = mediaDurationSec,
                    fileName = fileName,
                    caption = rawText,
                    senderName = settings.ownerName,
                    isStory = false
                )
                val vaultedPath = store.saveMediaFileToVault(
                    mediaPath,
                    fileName.ifBlank { "self_${mediaKind}_${System.currentTimeMillis()}" }
                )
                val vaultItemType = if (mediaKind == "gif") "video" else mediaKind
                store.insertVaultItem(
                    VaultItemRecord(
                        id = 0L,
                        chatJid = "SELF_COPILOT",
                        senderName = settings.ownerName,
                        itemType = vaultItemType,
                        originalName = fileName.ifBlank { "Self $mediaKind" },
                        vaultPath = vaultedPath,
                        mimeType = mediaMime,
                        summaryText = rawText.ifBlank { mr.summaryTag },
                        extractedText = mr.effectivePromptText,
                        isSelfChat = true,
                        createdAtMs = System.currentTimeMillis()
                    )
                )
                notifySettingsChanged()
                appendLog("Self-Chat $mediaKind read & archived (${mr.summaryTag}) -> forwarding to AI")
                if (rawText.isNotBlank()) {
                    selfInput = "${rawText.trim()}\n[Bot Silent Read & Vaulted $mediaKind (${mr.summaryTag}): ${mr.effectivePromptText.take(400)}]"
                } else {
                    selfInput = "আমি একটি $vaultItemType (${fileName.ifBlank { mr.summaryTag }}) সেলফ-চ্যাটে পাঠিয়েছি যা বট নীরবে পড়ে ভল্টে সেভ করেছে। বটের রিডার বিশ্লেষণ: ${mr.effectivePromptText.take(420)}। এটি সম্পর্কে আমাকে সুন্দর ও পরিষ্কার একটি বাংলা উত্তর দিন।"
                }
            }
            if (selfInput.isBlank()) return
            val reply = SelfChatCopilot.handleCommand(
                rawText = selfInput,
                store = store,
                statusLabel = currentStatus,
                contextChatJid = "",
                contextGroupName = "",
                context = this
            ) { updated ->
                appendLog("Settings updated via Self-Chat.")
                ensureForeground("WaNexus: ${if (updated.masterEnabled) "Active" else "Paused"}")
                notifySettingsChanged()
            }
            val selfQuoteFallback = selfInput.ifBlank { "[Self-Chat Command]" }
            sendHumanizedText(chatJid, rawSenderJid, msgId, reply, msgId, rawSenderJid, selfQuoteFallback, settings, markReadFirst = false, useHumanDelay = false)
            appendLog("Self-Chat Cmd: '${selfInput.take(45)}' -> '${reply.lineSequence().firstOrNull()?.take(50).orEmpty()}'")
            return
        }

        // 1b. Owner '.' commands typed inside any Group or DM (never treat owner's normal chats as bot targets)
        if (isFromMe && !isChannel) {
            if (rawText.trim().startsWith(".")) {
                handleDotCommand(
                    rawText = rawText,
                    chatJid = chatJid,
                    senderJid = rawSenderJid,
                    msgId = msgId,
                    isGroup = isGroup,
                    senderIsAdmin = senderIsAdmin,
                    botIsAdmin = botIsAdmin,
                    isSelfChat = false,
                    isFromMe = true,
                    quotedStanzaID = quotedStanzaID,
                    quotedSenderJid = quotedSenderJid,
                    mentionedJids = mentionedJids,
                    groupName = groupName,
                    settings = settings
                )
            }
            return
        }

        // Master Switch Check (Single Engine Guard)
        if (!settings.masterEnabled) return

        // 1c. WhatsApp Channel Real-Time Reader (strictly read-only; never replies/reacts)
        if (isChannel) {
            if (!settings.realtimeReadEnabled || mediaKind == "reaction") return
            store.upsertWhatsappChannel(chatJid, channelName)
            var channelAnalysisSummary = ""
            var channelEffectiveBody = listOf(rawText, matchedUrl).filter { it.isNotBlank() }.joinToString(" ").trim()
            if (mediaKind == "audio" && settings.voiceReadEnabled) {
                val vr = VoiceEngine.readIncomingVoiceNote(this, store, settings, store.getGeminiKeys(), audioPath, audioMime, audioSeconds, channelName)
                channelAnalysisSummary = vr.effectivePromptText
                if (channelEffectiveBody.isBlank()) channelEffectiveBody = vr.transcript.ifBlank { vr.acousticNote }
            } else if (mediaKind in setOf("image", "video", "gif", "document", "sticker")) {
                val mr = MediaAnalyzerEngine.analyzeIncomingMedia(
                    context = this,
                    store = store,
                    settings = settings,
                    geminiKeys = store.getGeminiKeys(),
                    mediaKind = mediaKind,
                    mediaPath = mediaPath,
                    mediaMime = mediaMime,
                    mediaWidth = mediaWidth,
                    mediaHeight = mediaHeight,
                    mediaDurationSec = mediaDurationSec,
                    fileName = fileName,
                    caption = rawText,
                    senderName = channelName,
                    isStory = false
                )
                channelAnalysisSummary = mr.effectivePromptText
                if (channelEffectiveBody.isBlank()) channelEffectiveBody = mr.summaryTag
                val vaultedPath = store.saveMediaFileToVault(
                    mediaPath,
                    fileName.ifBlank { "channel_${channelName.take(18)}_${mediaKind}_${System.currentTimeMillis()}" }
                )
                if (vaultedPath.isNotBlank() || mr.effectivePromptText.isNotBlank()) {
                    store.insertVaultItem(
                        VaultItemRecord(
                            id = 0L,
                            chatJid = chatJid,
                            senderName = channelName,
                            itemType = if (mediaKind == "gif") "video" else mediaKind,
                            originalName = fileName.ifBlank { "$channelName ($mediaKind)" },
                            vaultPath = vaultedPath,
                            mimeType = mediaMime,
                            summaryText = rawText.ifBlank { mr.summaryTag },
                            extractedText = mr.effectivePromptText,
                            isSelfChat = false,
                            createdAtMs = receivedAtMs
                        )
                    )
                }
            }
            if (channelEffectiveBody.isBlank() && channelAnalysisSummary.isBlank()) {
                channelEffectiveBody = "[Channel $mediaKind post]"
            }
            store.recordRealtimeEvent(
                dedupeKey = rtDedupeKey,
                sourceType = "channel",
                chatJid = chatJid,
                sourceTitle = channelName,
                senderName = channelName,
                mediaKind = mediaKind,
                contentText = channelEffectiveBody,
                aiSummary = channelAnalysisSummary,
                eventAtMs = receivedAtMs
            )
            appendLog("Channel Real-Time Read ($channelName · $mediaKind): ${(channelAnalysisSummary.ifBlank { channelEffectiveBody }).take(70)}")
            notifySettingsChanged()
            sendRealtimeSelfAlertIfEnabled(
                settings = settings,
                sourceType = "channel",
                title = channelName,
                mediaKind = mediaKind,
                summary = channelAnalysisSummary.ifBlank { channelEffectiveBody }
            )
            return
        }

        // 2. Story Reader & Automation (status@broadcast)
        if (isStory) {
            if (msgId.isNotEmpty()) {
                synchronized(seenStoryIds) {
                    if (!seenStoryIds.add(msgId)) return
                    if (seenStoryIds.size > 300) {
                        val it = seenStoryIds.iterator()
                        if (it.hasNext()) { it.next(); it.remove() }
                    }
                }
            }

            val storyMediaRes: MediaAnalysisResult? = if (mediaKind in setOf("image", "video", "gif", "audio", "sticker")) {
                MediaAnalyzerEngine.analyzeIncomingMedia(
                    context = this,
                    store = store,
                    settings = settings,
                    geminiKeys = store.getGeminiKeys(),
                    mediaKind = mediaKind,
                    mediaPath = mediaPath,
                    mediaMime = mediaMime,
                    mediaWidth = mediaWidth,
                    mediaHeight = mediaHeight,
                    mediaDurationSec = mediaDurationSec,
                    fileName = fileName,
                    caption = rawText,
                    senderName = senderName,
                    isStory = true
                ).also {
                    appendLog("Story Read (${it.summaryTag} · ${it.method}): ${it.effectivePromptText.take(70)}")
                }
            } else null

            val storyPeerJid = BotConfigStore.resolveCanonicalJidSafe(senderJid).ifBlank { senderJid }
            if (storyMediaRes != null && mediaPath.isNotBlank()) {
                val vaultedStoryPath = store.saveMediaFileToVault(
                    mediaPath,
                    fileName.ifBlank { "story_${senderName.take(20)}_${mediaKind}_${System.currentTimeMillis()}" }
                )
                if (vaultedStoryPath.isNotBlank()) {
                    store.insertVaultItem(
                        VaultItemRecord(
                            id = 0L,
                            chatJid = storyPeerJid,
                            senderName = senderName,
                            itemType = if (mediaKind == "gif") "video" else mediaKind,
                            originalName = fileName.ifBlank { "$senderName Story ($mediaKind)" },
                            vaultPath = vaultedStoryPath,
                            mimeType = mediaMime,
                            summaryText = rawText.ifBlank { storyMediaRes.summaryTag },
                            extractedText = storyMediaRes.effectivePromptText,
                            isSelfChat = false,
                            createdAtMs = System.currentTimeMillis()
                        )
                    )
                }
            }
            val captionDesc = when {
                storyMediaRes != null -> listOf(storyMediaRes.effectivePromptText, matchedUrl).filter { it.isNotBlank() }.joinToString(" ")
                rawText.isNotBlank() -> "[Story ($mediaKind): $rawText]"
                else -> "[Story ($mediaKind) from $senderName]"
            }
            val storyQuoteLabel = rawText.ifBlank {
                storyMediaRes?.summaryTag?.let { "[$it]" } ?: "[Story ($mediaKind)]"
            }
            val (beautyScore, moodTag) = if (storyMediaRes != null) {
                storyMediaRes.beautyScore to storyMediaRes.moodTag
            } else {
                MediaAnalyzerEngine.scoreTextStory(rawText)
            }

            val turns = store.getTurns(storyPeerJid)
            val storyPolicy = store.findContactPolicy(storyPeerJid, senderPhone)
            val storyAnalysis = ConversationAlgorithmEngine.analyzeAndPersist(
                store = store,
                settings = settings,
                chatJid = storyPeerJid,
                senderJid = rawSenderJid,
                senderPhone = senderPhone,
                contactName = senderName,
                incomingText = captionDesc,
                policy = storyPolicy,
                isGroup = false
            )
            // Generate suggested/live reply ONLY via real AI API when storyAutoEnabled is ON
            val storyDirectives = store.buildDynamicAgentDirectivesForChat(storyPeerJid, senderPhone, senderName)
            val dmRes = if (settings.storyAutoEnabled) {
                AiBrainEngine.generateDmReply(
                    settings = settings,
                    geminiKeys = store.getGeminiKeys(),
                    contactName = senderName,
                    incomingText = captionDesc,
                    turns = turns,
                    policy = storyPolicy,
                    isStoryReply = true,
                    analysis = storyAnalysis,
                    matchedSkills = storyMediaRes?.matchedSkills ?: emptyList(),
                    dynamicDirectives = storyDirectives,
                    store = store
                ).also { notifySettingsChanged() }
            } else {
                DmAiResult("", "", "story_auto_off")
            }
            val summaryForFeed = when {
                storyMediaRes != null && storyMediaRes.visionNote.isNotBlank() && storyMediaRes.spokenTranscript.isNotBlank() ->
                    "${storyMediaRes.visionNote} · কথা: \"${storyMediaRes.spokenTranscript.take(140)}\"${if (rawText.isNotBlank()) " · ক্যাপশন: \"$rawText\"" else ""}"
                storyMediaRes != null && storyMediaRes.spokenTranscript.isNotBlank() ->
                    "ভয়েস/কথা: \"${storyMediaRes.spokenTranscript.take(180)}\"${if (rawText.isNotBlank()) " · ক্যাপশন: \"$rawText\"" else ""}"
                storyMediaRes != null && storyMediaRes.visionNote.isNotBlank() ->
                    "${storyMediaRes.visionNote}${if (rawText.isNotBlank()) " · ক্যাপশন: \"$rawText\"" else ""}"
                rawText.isNotBlank() -> rawText
                else -> "${mediaKind.uppercase()} স্ট্যাটাস"
            }

            store.saveIncomingStory(
                StoryFeedRecord(
                    id = 0L,
                    msgId = msgId.ifBlank { "${storyPeerJid}_${System.currentTimeMillis()}" },
                    senderJid = storyPeerJid,
                    rawSenderJid = rawSenderJid,
                    senderName = senderName,
                    mediaKind = mediaKind,
                    caption = rawText,
                    summaryText = summaryForFeed,
                    transcript = storyMediaRes?.spokenTranscript.orEmpty(),
                    beautyScore = beautyScore,
                    moodTag = moodTag,
                    suggestedReply = dmRes.replyText,
                    reactedEmoji = "",
                    botReplyText = "",
                    postedAtMs = System.currentTimeMillis()
                )
            )
            appendLog("Story Read & Saved ($senderName · $mediaKind · $beautyScore/100): ${summaryForFeed.take(65)}")
            if (settings.realtimeReadEnabled) {
                store.recordRealtimeEvent(
                    dedupeKey = rtDedupeKey,
                    sourceType = "story",
                    chatJid = storyPeerJid,
                    sourceTitle = senderName,
                    senderName = senderName,
                    mediaKind = mediaKind,
                    contentText = rawText.ifBlank { summaryForFeed },
                    aiSummary = summaryForFeed,
                    eventAtMs = receivedAtMs
                )
                notifySettingsChanged()
                sendRealtimeSelfAlertIfEnabled(settings, "story", senderName, mediaKind, summaryForFeed)
            }

            if (!settings.storyAutoEnabled) return

            // Mark status as viewed (silent read)
            try { Wabridge.markRead(chatJid, rawSenderJid, msgId) } catch (_: Exception) {}

            // Strict Bot-Read-Only: NEVER send reaction or reply text unless real AI API produced output
            if (dmRes.providerUsed.startsWith("bot_read_only") || (dmRes.replyText.isBlank() && dmRes.reactionEmoji.isBlank())) {
                appendLog("Bot Read-Only: Story from $senderName viewed & archived (${dmRes.providerUsed}).")
                return
            }

            val storyEmoji = dmRes.reactionEmoji.trim()
            var reacted = false
            if (settings.reactionsEnabled && storyEmoji.isNotEmpty()) {
                try {
                    Wabridge.sendReaction(chatJid, rawSenderJid, msgId, storyEmoji)
                    reacted = true
                    if (msgId.isNotBlank()) store.markStoryReplied(msgId, "", storyEmoji)
                } catch (e: Exception) {
                    appendLog("Story react error ($senderName): ${e.message}")
                }
            }

            val cooldownMs = settings.storyCooldownMin * 60_000L
            val last = storyCooldowns[storyPeerJid] ?: 0L
            if (cooldownMs > 0L && System.currentTimeMillis() - last < cooldownMs) {
                appendLog("Story viewed${if (reacted) " + $storyEmoji" else ""} -> $senderName (reply cooldown active)")
                return
            }
            if (store.getDailyReplyCount() >= settings.dailyLimit) {
                appendLog("Story viewed${if (reacted) " + $storyEmoji" else ""} -> $senderName (daily cap reached)")
                return
            }

            if (dmRes.replyText.isNotBlank()) {
                storyCooldowns[storyPeerJid] = System.currentTimeMillis()
                try {
                    if (settings.humanTypingEnabled) {
                        val bubbles = dmRes.replyMessages.ifEmpty { listOf(dmRes.replyText) }
                        val delayMs = computeHumanDelayMs(dmRes.replyText, isShortSingleBubble(bubbles))
                        Thread.sleep(delayMs)
                    }
                    Wabridge.sendStoryReply(senderJid, rawSenderJid, msgId, storyQuoteLabel, dmRes.replyText)
                    if (msgId.isNotBlank()) store.markStoryReplied(msgId, dmRes.replyText, if (reacted) storyEmoji else "")
                    store.appendTurn(storyPeerJid, "user", captionDesc)
                    store.appendTurn(storyPeerJid, "assistant", dmRes.replyText)
                    store.incrementDailyReplyCount()
                    appendLog("Story AI reply -> $senderName (${dmRes.providerUsed})")
                } catch (e: Exception) {
                    appendLog("Story reply failed ($senderName): ${e.message}")
                }
            }
            return
        }

        val senderWarnKey = senderPhone.ifBlank { rawSenderJid.substringBefore('@') }
        val strictAdmin = if (isGroup) store.isStrictAdminForGroup(chatJid, settings) else false
        val skipAdminMod = senderIsAdmin && !strictAdmin

        // 2b. 104-Harness Inbound Guard & Pre-Inspection (non-self, non-channel, non-story)
        val inboundHarness = if (!isFromMe && !rawText.trim().startsWith(".")) {
            HarnessSuite104.inspectInbound(
                msgId = msgId,
                chatJid = chatJid,
                senderJid = rawSenderJid,
                senderName = senderName,
                text = rawText,
                isGroup = isGroup,
                isSelfChat = false,
                isFromMe = false,
                mediaKind = mediaKind,
                timestampMs = receivedAtMs
            )
        } else null
        if (inboundHarness != null) {
            if (!inboundHarness.allowed) return
            if (inboundHarness.phishingSuspicious) {
                appendLog("Phishing Guard (#081) in ${if (isGroup) groupName else senderName}: score=${inboundHarness.phishingScore} (${inboundHarness.phishingReasons.joinToString(",")})")
            }
            if (inboundHarness.promptInjectionDetected) {
                appendLog("Prompt Injection Guard (#066) blocked suspicious prompt from $senderName.")
            }
            if (inboundHarness.stickerFloodTriggered && isGroup && !skipAdminMod && botIsAdmin) {
                try {
                    Wabridge.deleteMessage(chatJid, rawSenderJid, msgId)
                    val warnCnt = store.incrementGroupWarning(chatJid, senderWarnKey)
                    appendLog("Sticker Flood (#024) deleted from $senderName in $groupName (warn $warnCnt)")
                    return
                } catch (_: Exception) {}
            }
            if (!isGroup && inboundHarness.isOptedOut) {
                appendLog("Opt-Out (#069): auto-reply suppressed for $senderName.")
                return
            }
        }

        // 3. Group Anti-Link Protection (delete / warn / kick)
        if (isGroup && linkInspectText.isNotBlank() && !rawText.trim().startsWith(".")) {
            val linkMode = store.getGroupAntilinkMode(chatJid, settings)
            if (linkMode != "off" && AiBrainEngine.containsLink(linkInspectText)) {
                if (skipAdminMod) {
                    appendLog("Anti-Link skipped group admin $senderName in $groupName (Strict Admin OFF — enable 'Strict Admin' switch to delete admins' links too).")
                } else {
                    enforceGroupViolation(
                        ruleTitle = "Anti-Link Protection",
                        reasonText = "links are not allowed in this group",
                        mode = linkMode,
                        chatJid = chatJid,
                        groupName = groupName,
                        rawSenderJid = rawSenderJid,
                        altSenderJid = senderAltJid.ifBlank { senderJid },
                        senderWarnKey = senderWarnKey,
                        senderName = senderName,
                        msgId = msgId,
                        botIsAdmin = botIsAdmin
                    )
                    return
                }
            }
        }

        // 3b. Group Anti-Sticker Protection (delete / warn / kick)
        if (isGroup && mediaKind == "sticker") {
            val stickerMode = store.getGroupAntiStickerMode(chatJid, settings)
            if (stickerMode != "off") {
                if (skipAdminMod) {
                    appendLog("Anti-Sticker skipped group admin $senderName in $groupName (Strict Admin OFF — enable 'Strict Admin' switch to delete admins' stickers too).")
                } else {
                    enforceGroupViolation(
                        ruleTitle = "Anti-Sticker Protection",
                        reasonText = "stickers are not allowed in this group",
                        mode = stickerMode,
                        chatJid = chatJid,
                        groupName = groupName,
                        rawSenderJid = rawSenderJid,
                        altSenderJid = senderAltJid.ifBlank { senderJid },
                        senderWarnKey = senderWarnKey,
                        senderName = senderName,
                        msgId = msgId,
                        botIsAdmin = botIsAdmin
                    )
                    return
                }
            }
        }

        // 3c. Group Anti-Badword Protection (delete / warn / kick)
        if (isGroup && rawText.isNotBlank() && !rawText.trim().startsWith(".")) {
            val badMode = store.getGroupAntiBadMode(chatJid)
            if (badMode != "off") {
                val badWords = store.getBadWords()
                val lowerMsg = rawText.lowercase()
                if (badWords.any { w -> lowerMsg.contains(w) }) {
                    if (skipAdminMod) {
                        appendLog("Anti-Badword skipped group admin $senderName in $groupName (Strict Admin OFF).")
                    } else {
                        enforceGroupViolation(
                            ruleTitle = "Anti-Badword Protection",
                            reasonText = "restricted words are not allowed here",
                            mode = badMode,
                            chatJid = chatJid,
                            groupName = groupName,
                            rawSenderJid = rawSenderJid,
                            altSenderJid = senderJid,
                            senderWarnKey = senderWarnKey,
                            senderName = senderName,
                            msgId = msgId,
                            botIsAdmin = botIsAdmin
                        )
                        return
                    }
                }
            }
        }

        // 4. Dot Commands (.)
        if (rawText.trim().startsWith(".")) {
            if (handleDotCommand(
                    rawText = rawText,
                    chatJid = chatJid,
                    senderJid = rawSenderJid,
                    msgId = msgId,
                    isGroup = isGroup,
                    senderIsAdmin = senderIsAdmin,
                    botIsAdmin = botIsAdmin,
                    isSelfChat = false,
                    isFromMe = false,
                    quotedStanzaID = quotedStanzaID,
                    quotedSenderJid = quotedSenderJid,
                    mentionedJids = mentionedJids,
                    groupName = groupName,
                    settings = settings
                )
            ) {
                return
            }
        }

        // Effective text (analyzes incoming voice, image, video, GIF & documents using 0-token algorithms + optional Vision)
        var mediaSkills: List<SkillRecord> = emptyList()
        val coreIncomingText = when {
            rawText.isNotBlank() && mediaKind == "text" -> rawText
            mediaKind == "reaction" -> return
            mediaKind == "audio" && settings.voiceReadEnabled -> {
                val vr = VoiceEngine.readIncomingVoiceNote(this, store, settings, store.getGeminiKeys(), audioPath, audioMime, audioSeconds, senderName)
                mediaSkills = vr.matchedSkills
                val preview = if (vr.transcript.isNotBlank()) vr.transcript.take(55) else vr.acousticNote.ifBlank { "offline metadata" }
                appendLog("Voice Note (${audioSeconds}s · ${vr.method}): $preview")
                val vaultedPath = store.saveMediaFileToVault(audioPath, fileName.ifBlank { "${senderName.take(18)}_voice_${System.currentTimeMillis()}.ogg" })
                if (vaultedPath.isNotBlank() || vr.transcript.isNotBlank()) {
                    store.insertVaultItem(
                        VaultItemRecord(
                            id = 0L,
                            chatJid = memoryJid,
                            senderName = senderName,
                            itemType = "audio",
                            originalName = fileName.ifBlank { "$senderName Voice (${audioSeconds}s)" },
                            vaultPath = vaultedPath,
                            mimeType = audioMime,
                            summaryText = "Voice Note (${audioSeconds}s · ${vr.method})",
                            extractedText = vr.transcript.ifBlank { vr.acousticNote },
                            isSelfChat = false,
                            createdAtMs = System.currentTimeMillis()
                        )
                    )
                }
                vr.effectivePromptText
            }
            mediaKind in setOf("image", "video", "gif", "document", "sticker") -> {
                val mr = MediaAnalyzerEngine.analyzeIncomingMedia(
                    context = this,
                    store = store,
                    settings = settings,
                    geminiKeys = store.getGeminiKeys(),
                    mediaKind = mediaKind,
                    mediaPath = mediaPath,
                    mediaMime = mediaMime,
                    mediaWidth = mediaWidth,
                    mediaHeight = mediaHeight,
                    mediaDurationSec = mediaDurationSec,
                    fileName = fileName,
                    caption = rawText,
                    senderName = senderName,
                    isStory = false
                )
                mediaSkills = mr.matchedSkills
                appendLog("Media Read (${mr.summaryTag} · ${mr.method}): ${mr.effectivePromptText.take(68)}")
                val vaultedPath = store.saveMediaFileToVault(
                    mediaPath,
                    fileName.ifBlank { "${senderName.take(18)}_${mediaKind}_${System.currentTimeMillis()}" }
                )
                if (vaultedPath.isNotBlank() || mr.effectivePromptText.isNotBlank()) {
                    store.insertVaultItem(
                        VaultItemRecord(
                            id = 0L,
                            chatJid = memoryJid,
                            senderName = senderName,
                            itemType = if (mediaKind == "gif") "video" else mediaKind,
                            originalName = fileName.ifBlank { "$senderName $mediaKind" },
                            vaultPath = vaultedPath,
                            mimeType = mediaMime,
                            summaryText = rawText.ifBlank { mr.summaryTag },
                            extractedText = mr.effectivePromptText,
                            isSelfChat = false,
                            createdAtMs = System.currentTimeMillis()
                        )
                    )
                }
                mr.effectivePromptText
            }
            rawText.isNotBlank() -> "[$mediaKind: $rawText]"
            else -> "[$mediaKind message from $senderName]"
        }
        val quotePrefix = if (quotedText.isNotBlank()) {
            val tag = if (isQuotingBot) "Replying to Bot's msg" else "Replying to quoted msg"
            "[$tag: \"${quotedText.take(120)}\"] "
        } else ""
        val effectiveText = "$quotePrefix$coreIncomingText".trim()
        val quoteFallbackLabel = rawText.ifBlank {
            when (mediaKind) {
                "audio" -> "[Voice Note]"
                "image" -> "[Photo]"
                "video", "gif" -> "[Video]"
                "document" -> if (fileName.isNotBlank()) "[Doc: $fileName]" else "[Document]"
                "sticker" -> "[Sticker]"
                else -> "[Message]"
            }
        }

        if (settings.realtimeReadEnabled) {
            store.recordRealtimeEvent(
                dedupeKey = rtDedupeKey,
                sourceType = rtSourceType,
                chatJid = memoryJid,
                sourceTitle = rtSourceTitle,
                senderName = senderName,
                mediaKind = mediaKind,
                contentText = rawText.ifBlank { effectiveText },
                aiSummary = if (effectiveText != rawText.trim()) effectiveText else "",
                eventAtMs = receivedAtMs
            )
            sendRealtimeSelfAlertIfEnabled(
                settings = settings,
                sourceType = rtSourceType,
                title = if (isGroup) "$groupName ($senderName)" else senderName,
                mediaKind = mediaKind,
                summary = effectiveText
            )
        }

        // Notify any active Agent watch tasks immediately when a DM arrives (before cooldown/mute checks)
        if (!isGroup) {
            notifyAgentWatchesForIncomingMessage(memoryJid, rawSenderJid, senderPhone, senderName, effectiveText)
        }

        // Contact policy check (mute_ai applies to both DM & Group)
        val policy = store.findContactPolicy(memoryJid, senderPhone)
        if (policy?.mode == "mute_ai") {
            archiveIncomingIfNeeded(if (isGroup) "$senderName: $effectiveText" else effectiveText)
            return
        }

        // Owner Manual Takeover Pause Check
        if (settings.ownerTakeoverEnabled && System.currentTimeMillis() < store.getTakeoverUntil(memoryJid)) {
            archiveIncomingIfNeeded(if (isGroup) "$senderName: $effectiveText" else effectiveText)
            return
        }

        // Daily Limit Check
        if (store.getDailyReplyCount() >= settings.dailyLimit) {
            archiveIncomingIfNeeded(if (isGroup) "$senderName: $effectiveText" else effectiveText)
            appendLog("Daily reply safety limit reached (${settings.dailyLimit}).")
            return
        }

        // 5. Group AI Clone (per-member cooldown + active speaker cap + group focus + custom group rule)
        if (isGroup) {
            if (!store.isGroupAiEnabledForChat(chatJid, settings.groupAiEnabled)) {
                archiveIncomingIfNeeded("$senderName: $effectiveText")
                return
            }
            if (HarnessSuite104.isSafeModeEnabled()) {
                archiveIncomingIfNeeded("$senderName: $effectiveText")
                appendLog("Safe-Mode (#096) ON: Group AI reply paused for $groupName.")
                return
            }
            val focusRule = store.getGroupFocusRule(chatJid)
            val senderMatchesFocus = if (focusRule != null) {
                val tk = focusRule.targetKey.lowercase()
                val tn = focusRule.targetName.lowercase()
                val sNameLower = senderName.lowercase()
                val sKey = BotConfigStore.normalizePhoneKey(senderPhone.ifBlank { rawSenderJid })
                (tk.isNotEmpty() && (sKey == tk || rawSenderJid.lowercase().contains(tk) || (sNameLower.isNotBlank() && sNameLower.contains(tk)))) ||
                    (tn.isNotEmpty() && sNameLower.isNotBlank() && (sNameLower.contains(tn) || tn.contains(sNameLower)))
            } else false

            if (focusRule != null && focusRule.excludeOthers && !senderMatchesFocus && !isDirectlyAddressed) {
                archiveIncomingIfNeeded("$senderName: $effectiveText")
                return
            }

            val now = System.currentTimeMillis()
            val maxPeople = store.getGroupMaxPeople(chatJid, settings)
            val speakerMap = groupActiveSpeakers.computeIfAbsent(chatJid) { ConcurrentHashMap() }
            speakerMap.entries.removeIf { now - it.value > 15 * 60_000L }
            val withinPeopleCap = maxPeople <= 0 ||
                speakerMap.containsKey(senderWarnKey) ||
                speakerMap.size < maxPeople ||
                isDirectlyAddressed ||
                senderMatchesFocus

            val memberCooldownKey = "$chatJid::$senderWarnKey"
            val lastMemberReply = groupCooldowns[memberCooldownKey] ?: 0L
            val cooldownPassed = settings.groupCooldownSec <= 0 || (now - lastMemberReply >= settings.groupCooldownSec * 1000L)
            val canTextReply = withinPeopleCap && (cooldownPassed || isDirectlyAddressed || senderMatchesFocus)

            val baseGroupRule = store.getGroupCustomRule(chatJid, settings)
            val effectiveGroupRule = if (focusRule != null && focusRule.ruleText.isNotBlank()) {
                "$baseGroupRule\nFOCUS DIRECTIVE (${focusRule.targetName}): ${focusRule.ruleText}"
            } else {
                baseGroupRule
            }
            val preferredTone = if (focusRule != null && senderMatchesFocus) focusRule.preferredTone else ""
            val turns = store.getTurns(memoryJid)
            val priorGroupTurns = if (preArchivedText && turns.lastOrNull()?.role == "user") turns.dropLast(1) else turns
            val memberProfile = store.getContactProfile(rawSenderJid, senderPhone)
            val memberHonorific = ConversationAlgorithmEngine.inferGroupMemberHonorific(senderName, effectiveText, priorGroupTurns, memberProfile)
            val groupSkills = if (settings.skillsEnabled) {
                mediaSkills.takeIf { it.isNotEmpty() }
                    ?: store.matchRelevantSkills(effectiveText, isVoiceNote = (mediaKind == "audio"), category = "", maxSkills = 2)
            } else emptyList()
            val groupDirectives = store.buildDynamicAgentDirectivesForChat(memoryJid, senderPhone, senderName)
            val decision = AiBrainEngine.generateGroupAction(
                settings = settings,
                geminiKeys = store.getGeminiKeys(),
                groupName = groupName,
                senderName = senderName,
                incomingText = effectiveText,
                turns = priorGroupTurns,
                isDirectlyAddressed = isDirectlyAddressed,
                canTextReply = canTextReply,
                effectiveGroupRule = effectiveGroupRule,
                preferredTone = preferredTone,
                memberHonorific = memberHonorific,
                matchedSkills = groupSkills,
                dynamicDirectives = groupDirectives,
                store = store,
                groupJid = chatJid
            )

            archiveIncomingIfNeeded("$senderName: $effectiveText")
            if (!decision.providerUsed.startsWith("bot_read_only_paused") &&
                !decision.providerUsed.startsWith("bot_read_only_no_keys") &&
                !decision.providerUsed.startsWith("bot_read_only_mention_skip")
            ) {
                notifySettingsChanged()
            }

            if (decision.providerUsed.startsWith("bot_read_only")) {
                if (decision.providerUsed != "bot_read_only_mention_skip") {
                    appendLog("Bot Read-Only: Group msg ($groupName/$senderName) archived (${decision.providerUsed}).")
                }
                return
            }

            if ((decision.action == "react" || decision.action == "reply_and_react") &&
                settings.reactionsEnabled && decision.reactionEmoji.isNotEmpty()
            ) {
                try {
                    Wabridge.sendReaction(chatJid, rawSenderJid, msgId, decision.reactionEmoji)
                    appendLog("Group AI react ${decision.reactionEmoji} in $groupName")
                } catch (_: Exception) {}
            }

            if ((decision.action == "reply" || decision.action == "reply_and_react") && decision.replyText.isNotBlank()) {
                val forceQuote = decision.shouldQuote || mediaKind in setOf("image", "video", "gif", "audio", "document", "sticker") || isDirectlyAddressed
                val quoteId = if (forceQuote) msgId else ""
                val quoteSender = if (forceQuote) rawSenderJid else ""
                val quoteTxt = if (forceQuote) quoteFallbackLabel else ""
                val bubbles = decision.replyMessages.ifEmpty { listOf(decision.replyText) }
                sendHumanizedBurst(chatJid, rawSenderJid, msgId, bubbles, quoteId, quoteSender, quoteTxt, settings)
                val replyTs = System.currentTimeMillis()
                groupCooldowns[memberCooldownKey] = replyTs
                speakerMap[senderWarnKey] = replyTs
                for (b in bubbles) {
                    store.appendTurn(memoryJid, "assistant", b)
                }
                store.incrementDailyReplyCount()
                appendLog("Group AI reply ($groupName -> $senderName · ${bubbles.size}x · ${decision.providerUsed})")
            }
            return
        }

        // 6. Private DM AI-Only Auto-Reply (Bot reads & archives; only real AI API may send reply)
        if (!settings.autoReplyEnabled) {
            archiveIncomingIfNeeded(effectiveText)
            return
        }
        if (HarnessSuite104.isSafeModeEnabled()) {
            archiveIncomingIfNeeded(effectiveText)
            appendLog("Safe-Mode (#096) ON: DM auto-reply paused for $senderName.")
            return
        }
        if (inboundHarness?.quietHoursActive == true && inboundHarness.quietHoursReplyText.isNotBlank()) {
            val qLast = dmCooldowns["__quiet__$memoryJid"] ?: 0L
            if (System.currentTimeMillis() - qLast > 6 * 60 * 60_000L) {
                dmCooldowns["__quiet__$memoryJid"] = System.currentTimeMillis()
                sendHumanizedText(chatJid, rawSenderJid, msgId, inboundHarness.quietHoursReplyText, msgId, rawSenderJid, rawText, settings, markReadFirst = false, useHumanDelay = false)
            }
            archiveIncomingIfNeeded(effectiveText)
            return
        }
        if (inboundHarness?.mediaSafetyBlocked == true || inboundHarness?.promptInjectionDetected == true) {
            archiveIncomingIfNeeded(inboundHarness.normalizedText.ifBlank { effectiveText })
            appendLog("Security Guard (#022/#066): skipped AI reply for unsafe/injection DM from $senderName.")
            return
        }

        val effectiveCooldownMs = if (policy?.mode in setOf("long_engage", "flirt", "debate", "polite", "formal", "sharp")) minOf(settings.dmCooldownSec * 1000L, 2000L) else settings.dmCooldownSec * 1000L
        val lastDm = dmCooldowns[memoryJid] ?: 0L
        if (lastDm >= receivedAtMs || System.currentTimeMillis() - lastDm < effectiveCooldownMs) {
            archiveIncomingIfNeeded(effectiveText)
            return
        }

        val turns = store.getTurns(memoryJid)
        val priorDmTurns = if (preArchivedText && turns.lastOrNull()?.role == "user") turns.dropLast(1) else turns
        val dmAnalysis = ConversationAlgorithmEngine.analyzeAndPersist(
            store = store,
            settings = settings,
            chatJid = memoryJid,
            senderJid = rawSenderJid,
            senderPhone = senderPhone,
            contactName = senderName,
            incomingText = effectiveText,
            policy = policy,
            isGroup = false
        )

        val dmSkills = if (settings.skillsEnabled) {
            mediaSkills.takeIf { it.isNotEmpty() }
                ?: store.matchRelevantSkills(effectiveText, isVoiceNote = (mediaKind == "audio"), category = dmAnalysis.category, maxSkills = 2)
        } else emptyList()

        val dmDirectives = store.buildDynamicAgentDirectivesForChat(memoryJid, senderPhone, senderName)
        val aiRes = AiBrainEngine.generateDmReply(
            settings = settings,
            geminiKeys = store.getGeminiKeys(),
            contactName = senderName,
            incomingText = effectiveText,
            turns = priorDmTurns,
            policy = policy,
            isStoryReply = false,
            analysis = dmAnalysis,
            matchedSkills = dmSkills,
            dynamicDirectives = dmDirectives,
            store = store
        )

        archiveIncomingIfNeeded(effectiveText)
        if (!aiRes.providerUsed.startsWith("bot_read_only_paused") &&
            !aiRes.providerUsed.startsWith("bot_read_only_no_keys")
        ) {
            notifySettingsChanged()
        }

        if (aiRes.providerUsed.startsWith("bot_read_only") || aiRes.replyText.isBlank()) {
            appendLog("Bot Read-Only: DM from $senderName read & archived (${aiRes.providerUsed}).")
            return
        }

        if (settings.reactionsEnabled && aiRes.reactionEmoji.isNotEmpty()) {
            try { Wabridge.sendReaction(chatJid, rawSenderJid, msgId, aiRes.reactionEmoji) } catch (_: Exception) {}
        }

        var sentAsVoice = false
        if (settings.voiceReplyEnabled && VoiceEngine.canSynthesizeClonedVoice(settings)) {
            val synth = VoiceEngine.synthesizeVoiceReplyIfConfigured(this, settings, aiRes.replyText)
            if (synth != null) {
                try {
                    if (settings.humanTypingEnabled) {
                        Wabridge.markRead(chatJid, rawSenderJid, msgId)
                        val delayMs = computeHumanDelayMs(aiRes.replyText, isShortSingleBubble(listOf(aiRes.replyText)))
                        Thread.sleep(delayMs)
                    }
                    Wabridge.sendAudioFile(chatJid, synth.file.absolutePath, synth.mimeType, synth.estimatedSeconds, true)
                    sentAsVoice = true
                } catch (e: Exception) {
                    appendLog("Voice send fallback to text: ${e.message}")
                }
            }
        }

        val bubbles = aiRes.replyMessages.ifEmpty { listOf(aiRes.replyText) }
        if (!sentAsVoice) {
            val shouldQuote = quotedStanzaID.isNotBlank() ||
                mediaKind in setOf("image", "video", "gif", "audio", "document", "sticker") ||
                rawText.contains("?") ||
                Random.nextFloat() < 0.65f
            sendHumanizedBurst(
                chatJid = chatJid,
                senderJid = rawSenderJid,
                incomingMsgId = msgId,
                messages = bubbles,
                quoteMsgId = if (shouldQuote) msgId else "",
                quoteSender = if (shouldQuote) rawSenderJid else "",
                quoteText = if (shouldQuote) quoteFallbackLabel else "",
                settings = settings
            )
        }
        dmCooldowns[memoryJid] = System.currentTimeMillis()
        if (sentAsVoice) {
            store.appendTurn(memoryJid, "assistant", aiRes.replyText)
        } else {
            for (b in bubbles) {
                store.appendTurn(memoryJid, "assistant", b)
            }
        }
        store.incrementDailyReplyCount()
        appendLog("DM AI ${if (sentAsVoice) "Voice " else ""}reply -> $senderName [${dmAnalysis.confidenceLabel} · ${bubbles.size}x] (${aiRes.providerUsed})")
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optString(i, "")
            if (v.isNotBlank()) list.add(v)
        }
        return list
    }

    private fun enforceGroupViolation(
        ruleTitle: String,
        reasonText: String,
        mode: String,
        chatJid: String,
        groupName: String,
        rawSenderJid: String,
        altSenderJid: String,
        senderWarnKey: String,
        senderName: String,
        msgId: String,
        botIsAdmin: Boolean
    ) {
        val tag = senderWarnKey.ifBlank { rawSenderJid.substringBefore('@') }
        if (mode == "delete" || mode == "kick") {
            var deleted = false
            var deleteErr: Exception? = null
            val targetJids = listOf(rawSenderJid, altSenderJid).filter { it.isNotBlank() }.distinct()
            for (target in targetJids) {
                try {
                    Wabridge.deleteMessage(chatJid, target, msgId)
                    deleted = true
                    break
                } catch (e: Exception) {
                    deleteErr = e
                }
            }
            if (deleted) {
                appendLog("$ruleTitle silently deleted message from $senderName in $groupName.")
            } else {
                val hint = if (!botIsAdmin) "Bot must be Group Admin." else (deleteErr?.message ?: "unknown error")
                appendLog("$ruleTitle delete failed in $groupName ($hint)")
            }
            if (mode == "delete") {
                // Silent delete mode: NEVER send a warning SMS into the group
                return
            }
        }

        if (mode == "kick") {
            var kicked = false
            var kickErr: Exception? = null
            val targetJids = listOf(rawSenderJid, altSenderJid).filter { it.isNotBlank() }.distinct()
            for (target in targetJids) {
                try {
                    Wabridge.kickGroupMember(chatJid, target)
                    kicked = true
                    break
                } catch (e: Exception) {
                    kickErr = e
                }
            }
            if (kicked) {
                store.resetGroupWarning(chatJid, senderWarnKey)
                try {
                    Wabridge.sendText(chatJid, "💥 *$ruleTitle*\n@$tag removed because $reasonText.", "", "", "", rawSenderJid)
                } catch (_: Exception) {}
                appendLog("$ruleTitle kicked $senderName in $groupName")
            } else {
                appendLog("$ruleTitle kick failed in $groupName: ${kickErr?.message ?: "Make bot Group Admin"}")
            }
            return
        }

        val warns = store.incrementGroupWarning(chatJid, senderWarnKey)
        if (warns >= 3 && botIsAdmin) {
            try {
                Wabridge.kickGroupMember(chatJid, rawSenderJid)
                store.resetGroupWarning(chatJid, senderWarnKey)
                Wabridge.sendText(chatJid, "🚫 *$ruleTitle (Warning 3/3)*\n@$tag reached 3 warnings and was removed!", "", "", "", rawSenderJid)
                appendLog("$ruleTitle kicked $senderName after 3 warnings in $groupName")
                return
            } catch (e: Exception) {
                appendLog("$ruleTitle 3/3 kick error: ${e.message}")
            }
        }

        try {
            Wabridge.sendText(
                chatJid,
                "⚠️ *$ruleTitle*\n@$tag, $reasonText. Please stop! (Warning $warns/3)",
                msgId,
                rawSenderJid,
                "",
                rawSenderJid
            )
            appendLog("$ruleTitle (warn $warns/3) in $groupName -> $senderName")
        } catch (e: Exception) {
            appendLog("$ruleTitle warn send error: ${e.message}")
        }
    }

    private fun handleDotCommand(
        rawText: String,
        chatJid: String,
        senderJid: String,
        msgId: String,
        isGroup: Boolean,
        senderIsAdmin: Boolean,
        botIsAdmin: Boolean,
        isSelfChat: Boolean,
        isFromMe: Boolean,
        quotedStanzaID: String,
        quotedSenderJid: String,
        mentionedJids: List<String>,
        groupName: String,
        settings: BotSettings
    ): Boolean {
        val parts = rawText.trim().drop(1).split(Regex("""\s+"""), limit = 2)
        val cmd = parts.getOrNull(0)?.lowercase().orEmpty()
        val arg = parts.getOrNull(1)?.trim().orEmpty()
        val argLower = arg.lowercase()
        val authorizedControl = isSelfChat || isFromMe || (isGroup && senderIsAdmin)

        fun replyCmd(text: String) {
            sendHumanizedText(
                chatJid, senderJid, msgId, text,
                msgId, senderJid, rawText, settings,
                markReadFirst = !isSelfChat && !isFromMe,
                useHumanDelay = false
            )
        }

        when (cmd) {
            "help", "menu", "commands", "cmds" -> {
                if (!authorizedControl) return false
                replyCmd(SelfChatCopilot.buildFullEnglishCommandList(settings, store, currentStatus))
                return true
            }
            "ping" -> {
                if (!authorizedControl) return false
                replyCmd("🏓 Pong! WaNexus 24/7 is active ($currentStatus).")
                return true
            }
            "status" -> {
                if (!authorizedControl) return false
                val msg = SelfChatCopilot.handleCommand("status", store, currentStatus) { updated ->
                    ensureForeground("WaNexus: ${if (updated.masterEnabled) "Active" else "Paused"}")
                    notifySettingsChanged()
                }
                replyCmd(msg)
                return true
            }
        }
        return handleDotCommandRemaining(
            cmd, arg, argLower, rawText, chatJid, senderJid, msgId, isGroup,
            senderIsAdmin, botIsAdmin, isSelfChat, isFromMe, quotedStanzaID, quotedSenderJid, mentionedJids, groupName, settings
        )
    }

    private fun handleDotCommandRemaining(
        cmd: String,
        arg: String,
        argLower: String,
        rawText: String,
        chatJid: String,
        senderJid: String,
        msgId: String,
        isGroup: Boolean,
        senderIsAdmin: Boolean,
        botIsAdmin: Boolean,
        isSelfChat: Boolean,
        isFromMe: Boolean,
        quotedStanzaID: String,
        quotedSenderJid: String,
        mentionedJids: List<String>,
        groupName: String,
        settings: BotSettings
    ): Boolean {
        val authorizedControl = isSelfChat || isFromMe || (isGroup && senderIsAdmin)
        fun replyCmd(text: String) {
            sendHumanizedText(
                chatJid, senderJid, msgId, text,
                msgId, senderJid, rawText.ifBlank { "[Command]" }, settings,
                markReadFirst = !isSelfChat && !isFromMe,
                useHumanDelay = false
            )
            notifySettingsChanged()
        }
        fun resolveTargetMemberJid(): String {
            val firstMention = mentionedJids.firstOrNull { it.isNotBlank() }
            if (!firstMention.isNullOrBlank()) return firstMention
            if (quotedSenderJid.isNotBlank()) return quotedSenderJid
            val digits = SelfChatCopilot.normalizePhoneDigits(arg)
            if (digits.length >= 10) return "$digits@s.whatsapp.net"
            return ""
        }
        when (cmd) {
            "groupinfo", "ginfo" -> {
                if (!isGroup || !authorizedControl) return false
                val alMode = store.getGroupAntilinkMode(chatJid, settings)
                val asMode = store.getGroupAntiStickerMode(chatJid, settings)
                val abMode = store.getGroupAntiBadMode(chatJid)
                val gaiOn = store.isGroupAiEnabledForChat(chatJid, settings.groupAiEnabled)
                val strictOn = store.isStrictAdminForGroup(chatJid, settings)
                val pplCap = store.getGroupMaxPeople(chatJid, settings)
                val gRule = store.getGroupCustomRule(chatJid, settings)
                replyCmd(
                    "ℹ️ *Group Status: ${groupName.ifBlank { "WhatsApp Group" }}*\n" +
                        "• Bot is Admin: *${if (botIsAdmin) "YES" else "NO"}*\n" +
                        "• Anti-Link: *${alMode.uppercase()}*\n" +
                        "• Anti-Sticker: *${asMode.uppercase()}*\n" +
                        "• Anti-Badword: *${abMode.uppercase()}*\n" +
                        "• Strict Admin Mod: *${if (strictOn) "ON" else "OFF"}*\n" +
                        "• Group AI: *${if (gaiOn) "ON (${settings.groupAiMode})" else "OFF"}*\n" +
                        "• People Cap: *${if (pplCap <= 0) "ALL" else "$pplCap"}* | Cooldown: *${settings.groupCooldownSec}s*\n" +
                        "• Group Rule: *${gRule.take(100)}*"
                )
                return true
            }
            "ai", "gemini" -> {
                if (!authorizedControl) return false
                val reply = if (arg.isBlank()) "Usage: *.ai <your question>*" else AiBrainEngine.askDirectAi(settings, store.getGeminiKeys(), arg, store = store)
                replyCmd(reply)
                return true
            }
            "bot", "master" -> {
                if (!authorizedControl) return false
                when (argLower) {
                    "on" -> {
                        store.saveSettings(settings.copy(masterEnabled = true))
                        ensureForeground("WaNexus: Active")
                        replyCmd("✅ *Master Bot ON*.")
                    }
                    "off" -> {
                        store.saveSettings(settings.copy(masterEnabled = false))
                        ensureForeground("WaNexus: Paused")
                        replyCmd("🛑 *Master Bot OFF*.")
                    }
                    else -> replyCmd("Usage: *.bot on* | *.bot off*")
                }
                return true
            }
            "autoreply" -> {
                if (!authorizedControl) return false
                when (argLower) {
                    "on" -> {
                        store.saveSettings(settings.copy(autoReplyEnabled = true))
                        replyCmd("✅ *Private DM Auto-Reply ON*.")
                    }
                    "off" -> {
                        store.saveSettings(settings.copy(autoReplyEnabled = false))
                        replyCmd("🛑 *Private DM Auto-Reply OFF*.")
                    }
                    else -> replyCmd("Usage: *.autoreply on* | *.autoreply off*")
                }
                return true
            }
            "react", "reactions" -> {
                if (!authorizedControl) return false
                when (argLower) {
                    "on" -> { store.saveSettings(settings.copy(reactionsEnabled = true)); replyCmd("✅ *Emoji Reactions ON*.") }
                    "off" -> { store.saveSettings(settings.copy(reactionsEnabled = false)); replyCmd("🛑 *Emoji Reactions OFF*.") }
                    else -> replyCmd("Usage: *.react on* | *.react off*")
                }
                return true
            }
            "story" -> {
                if (!authorizedControl) return false
                when (argLower) {
                    "on" -> { store.saveSettings(settings.copy(storyAutoEnabled = true)); replyCmd("✅ *Story Automation ON*.") }
                    "off" -> { store.saveSettings(settings.copy(storyAutoEnabled = false)); replyCmd("🛑 *Story Automation OFF*.") }
                    else -> replyCmd("Usage: *.story on* | *.story off*")
                }
                return true
            }
            "typing" -> {
                if (!authorizedControl) return false
                when (argLower) {
                    "on" -> { store.saveSettings(settings.copy(humanTypingEnabled = true)); replyCmd("✅ *Human Typing Delay ON*.") }
                    "off" -> { store.saveSettings(settings.copy(humanTypingEnabled = false)); replyCmd("🛑 *Human Typing Delay OFF*.") }
                    else -> replyCmd("Usage: *.typing on* | *.typing off*")
                }
                return true
            }
            "zerotoken" -> {
                if (!authorizedControl) return false
                when (argLower) {
                    "on", "enable", "চালু" -> {
                        store.saveSettings(settings.copy(zeroTokenMode = true))
                        replyCmd("⏸️ *AI API Replies PAUSED (Bot Read-Only Mode)* — বট শুধু ইনকামিং SMS/স্টিকার/ভয়েস পড়বে, ভল্ট ও সেটিংস সামলাবে; নিজে কোনো টেক্সট পাঠাবে না।")
                    }
                    "off", "disable", "বন্ধ" -> {
                        store.saveSettings(settings.copy(zeroTokenMode = false))
                        replyCmd("🌐 *AI API Replies ACTIVE* — Gemini/OpenRouter API Key সচল থাকলে কেবল AI রিপ্লাই পাঠাবে; বট নিজে কখনো রিপ্লাই দেবে না।")
                    }
                    else -> replyCmd("Usage: *.zerotoken on* | *.zerotoken off*")
                }
                return true
            }
            "clearpause", "resumeall" -> {
                if (!authorizedControl) return false
                val c = store.clearAllTakeovers()
                replyCmd("✅ Cleared $c active Owner Takeover Pause(s).")
                return true
            }
            "takeover" -> {
                if (!authorizedControl) return false
                val mins = argLower.toIntOrNull()
                when {
                    argLower == "on" -> { store.saveSettings(settings.copy(ownerTakeoverEnabled = true)); replyCmd("✅ *Owner Pause ON* (${settings.takeoverPauseMin}m).") }
                    argLower == "off" -> { store.saveSettings(settings.copy(ownerTakeoverEnabled = false)); store.clearAllTakeovers(); replyCmd("🛑 *Owner Pause OFF*.") }
                    mins != null -> { val m = mins.coerceIn(1, 1440); store.saveSettings(settings.copy(ownerTakeoverEnabled = true, takeoverPauseMin = m)); replyCmd("⏱️ *Owner Pause* set to *$m min*.") }
                    else -> replyCmd("Usage: *.takeover on|off|<minutes>*")
                }
                return true
            }
            "tone" -> {
                if (!authorizedControl) return false
                val tone = when {
                    argLower.contains("formal") -> "executive_formal"
                    argLower.contains("polite") || argLower.contains("warm") -> "warm_polite"
                    argLower.contains("flirty") || argLower.contains("witty") -> "witty_flirty"
                    argLower.contains("sharp") || argLower.contains("shut") -> "sharp_shut_down"
                    else -> ""
                }
                if (tone.isEmpty()) replyCmd("Usage: *.tone formal|polite|flirty|sharp*")
                else { store.saveSettings(settings.copy(assistantTone = tone)); replyCmd("🎭 AI Tone set to *$tone*.") }
                return true
            }
            "model" -> {
                if (!authorizedControl) return false
                store.saveSettings(settings.copy(geminiModel = "auto"))
                replyCmd("🧠 Custom model selection removed. *Auto Multi-Model Mode* is active — all available Gemini & OpenRouter models run automatically.")
                return true
            }
            "limit" -> {
                if (!authorizedControl) return false
                val cap = argLower.toIntOrNull()?.coerceIn(5, 2000)
                if (cap == null) replyCmd("Usage: *.limit <5-2000>*")
                else { store.saveSettings(settings.copy(dailyLimit = cap)); replyCmd("✅ Daily limit set to *$cap*.") }
                return true
            }
            "cooldown" -> {
                if (!authorizedControl) return false
                val sec = argLower.toIntOrNull()?.coerceIn(0, 120)
                if (sec == null) replyCmd("Usage: *.cooldown <0-120>*")
                else { store.saveSettings(settings.copy(dmCooldownSec = sec)); replyCmd("⏳ DM cooldown set to *${sec}s*.") }
                return true
            }
            "antilink" -> {
                if (!authorizedControl) return false
                val mode = when {
                    argLower in setOf("off", "delete off", "warn off", "kick off", "disable") -> "off"
                    argLower in setOf("warn", "warn on", "warning", "warning on") -> "warn"
                    argLower in setOf("kick", "kick on") -> "kick"
                    argLower in setOf("on", "delete", "delete on", "enable") -> "delete"
                    else -> ""
                }
                if (mode.isEmpty()) {
                    replyCmd("Usage:\n*.antilink delete on* | *.antilink warn* | *.antilink kick* | *.antilink off*")
                    return true
                }
                if (isGroup) {
                    store.setGroupAntilinkMode(chatJid, mode)
                    val adminNote = if (!botIsAdmin && (mode == "delete" || mode == "kick")) "\n⚠️ Make this bot account a Group Admin so it can delete/kick." else ""
                    replyCmd(
                        when (mode) {
                            "off" -> "🛑 *Anti-Link OFF* for this group."
                            "warn" -> "⚠️ *Anti-Link WARN Mode ON* (warns link senders, 3/3 = kick)."
                            "kick" -> "💥 *Anti-Link KICK Mode ON* (deletes link + kicks sender).$adminNote"
                            else -> "🛡️ *Anti-Link DELETE Mode ON* (silently deletes links, no SMS).$adminNote"
                        }
                    )
                } else {
                    val updated = if (mode == "off") settings.copy(antiLinkEnabled = false) else settings.copy(antiLinkEnabled = true, antiLinkAction = mode)
                    store.saveSettings(updated)
                    replyCmd("🛡️ Global Anti-Link: *${mode.uppercase()}*")
                }
                return true
            }
            "antisticker" -> {
                if (!authorizedControl) return false
                val mode = when {
                    argLower in setOf("off", "delete off", "warn off", "kick off", "disable") -> "off"
                    argLower in setOf("warn", "warn on", "warning", "warning on") -> "warn"
                    argLower in setOf("kick", "kick on") -> "kick"
                    argLower in setOf("on", "delete", "delete on", "enable") -> "delete"
                    else -> ""
                }
                if (mode.isEmpty()) {
                    replyCmd("Usage:\n*.antisticker delete on* | *.antisticker warn* | *.antisticker kick* | *.antisticker off*")
                    return true
                }
                if (isGroup) {
                    store.setGroupAntiStickerMode(chatJid, mode)
                    val adminNote = if (!botIsAdmin && (mode == "delete" || mode == "kick")) "\n⚠️ Make this bot account a Group Admin so it can delete/kick." else ""
                    replyCmd(
                        when (mode) {
                            "off" -> "🛑 *Anti-Sticker OFF* for this group."
                            "warn" -> "⚠️ *Anti-Sticker WARN Mode ON* (warns sticker senders, 3/3 = kick)."
                            "kick" -> "💥 *Anti-Sticker KICK Mode ON* (deletes stickers + kicks sender).$adminNote"
                            else -> "🛡️ *Anti-Sticker DELETE Mode ON* (silently deletes stickers, no SMS).$adminNote"
                        }
                    )
                } else {
                    val updated = if (mode == "off") settings.copy(antiStickerEnabled = false) else settings.copy(antiStickerEnabled = true, antiStickerAction = mode)
                    store.saveSettings(updated)
                    replyCmd("🛡️ Global Anti-Sticker: *${mode.uppercase()}*")
                }
                return true
            }
            "antibad" -> {
                if (!isGroup || !authorizedControl) return false
                val mode = when {
                    argLower in setOf("off", "delete off", "warn off", "disable") -> "off"
                    argLower in setOf("warn", "warn on") -> "warn"
                    argLower in setOf("kick", "kick on") -> "kick"
                    argLower in setOf("on", "delete", "delete on", "enable") -> "delete"
                    else -> ""
                }
                if (mode.isEmpty()) replyCmd("Usage: *.antibad delete on* | *.antibad warn* | *.antibad kick* | *.antibad off*")
                else {
                    store.setGroupAntiBadMode(chatJid, mode)
                    replyCmd(if (mode == "off") "🛑 *Anti-Badword OFF*." else "🛡️ *Anti-Badword ($mode)* enabled. Add words via *.addbadword <word>*.")
                }
                return true
            }
            "addbadword" -> {
                if (!authorizedControl) return false
                if (arg.isBlank()) replyCmd("Usage: *.addbadword <word>*")
                else replyCmd(if (store.addBadWord(arg)) "✅ Added *$arg* to blocked words." else "⚠️ Already exists or invalid.")
                return true
            }
            "delbadword" -> {
                if (!authorizedControl) return false
                if (arg.isBlank()) replyCmd("Usage: *.delbadword <word>*")
                else replyCmd(if (store.removeBadWord(arg)) "✅ Removed *$arg*." else "⚠️ Not found.")
                return true
            }
            "badwords" -> {
                if (!authorizedControl) return false
                val list = store.getBadWords()
                replyCmd(if (list.isEmpty()) "No blocked words set." else "🚫 Blocked words: ${list.joinToString(", ")}")
                return true
            }
            "groupai" -> {
                if (!authorizedControl) return false
                when (argLower) {
                    "on" -> {
                        store.saveSettings(settings.copy(groupAiEnabled = true))
                        if (isGroup) store.setGroupAiForChat(chatJid, true)
                        replyCmd("✅ *Group AI ON* (${settings.groupAiMode}).")
                    }
                    "off" -> {
                        if (isGroup) {
                            store.setGroupAiForChat(chatJid, false)
                            replyCmd("🛑 *Group AI OFF* for this group.")
                        } else {
                            store.saveSettings(settings.copy(groupAiEnabled = false))
                            replyCmd("🛑 *Group AI OFF* globally.")
                        }
                    }
                    "mode smart", "smart" -> { store.saveSettings(settings.copy(groupAiEnabled = true, groupAiMode = "smart_blend")); replyCmd("🎭 Group AI mode: *smart_blend*") }
                    "mode mention", "mention" -> { store.saveSettings(settings.copy(groupAiEnabled = true, groupAiMode = "mention_only")); replyCmd("🏷️ Group AI mode: *mention_only*") }
                    "mode active", "active" -> { store.saveSettings(settings.copy(groupAiEnabled = true, groupAiMode = "active_chat")); replyCmd("⚡ Group AI mode: *active_chat*") }
                    else -> replyCmd("Usage: *.groupai on|off|mode smart|mention|active*")
                }
                return true
            }
            "grouprule" -> {
                if (!authorizedControl) return false
                when {
                    argLower.isBlank() || argLower == "show" -> {
                        val curRule = if (isGroup) store.getGroupCustomRule(chatJid, settings) else settings.groupCustomRule
                        val curCap = if (isGroup) store.getGroupMaxPeople(chatJid, settings) else settings.groupMaxPeople
                        replyCmd("📜 *Group Rule:*\n$curRule\n• People Cap: *${if (curCap <= 0) "ALL" else "$curCap"}* | Cooldown: *${settings.groupCooldownSec}s*")
                    }
                    argLower == "clear" || argLower == "reset" -> {
                        val defRule = BotSettings().groupCustomRule
                        if (isGroup) {
                            store.setGroupCustomRule(chatJid, "")
                            store.setGroupMaxPeople(chatJid, 0)
                            replyCmd("🔄 This group rule & people cap reset to default.")
                        } else {
                            store.saveSettings(settings.copy(groupCustomRule = defRule, groupMaxPeople = 0))
                            replyCmd("🔄 Global Group Rule & people cap reset to default.")
                        }
                    }
                    else -> {
                        val asciiArg = SelfChatCopilot.banglaDigitsToAscii(arg)
                        val pplMatch = Regex("(?:(\\d{1,3})\\s*জন|(\\d{1,3})\\s*(?:people|persons|members))", RegexOption.IGNORE_CASE).find(asciiArg)
                        val parsedCap = pplMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.toIntOrNull()?.coerceIn(1, 100)
                        if (isGroup) {
                            store.setGroupCustomRule(chatJid, arg)
                            if (parsedCap != null) store.setGroupMaxPeople(chatJid, parsedCap)
                            val capNow = store.getGroupMaxPeople(chatJid, settings)
                            replyCmd("✅ *Group Rule Saved for ${groupName.ifBlank { "this group" }}!*\n📜 $arg\n👥 People Cap: *${if (capNow <= 0) "ALL" else "$capNow"}*")
                        } else {
                            val updated = settings.copy(
                                groupCustomRule = arg,
                                groupMaxPeople = parsedCap ?: settings.groupMaxPeople
                            )
                            store.saveSettings(updated)
                            replyCmd("✅ *Global Group Rule Saved!*\n📜 $arg\n👥 People Cap: *${if (updated.groupMaxPeople <= 0) "ALL" else "${updated.groupMaxPeople}"}*")
                        }
                    }
                }
                return true
            }
            "grouppeople" -> {
                if (!authorizedControl) return false
                val asciiArg = SelfChatCopilot.banglaDigitsToAscii(argLower)
                val cap = when {
                    asciiArg in setOf("all", "0", "unlimited", "any", "সবাই") -> 0
                    else -> Regex("(\\d+)").find(asciiArg)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
                }
                if (cap == null) {
                    replyCmd("Usage: *.grouppeople 5* | *.grouppeople all*")
                } else if (isGroup) {
                    store.setGroupMaxPeople(chatJid, cap)
                    replyCmd("👥 Group People Cap set to *${if (cap == 0) "ALL members" else "$cap people"}*.")
                } else {
                    store.saveSettings(settings.copy(groupMaxPeople = cap))
                    replyCmd("👥 Global Group People Cap set to *${if (cap == 0) "ALL members" else "$cap people"}*.")
                }
                return true
            }
            "groupcooldown" -> {
                if (!authorizedControl) return false
                val asciiArg = SelfChatCopilot.banglaDigitsToAscii(argLower)
                val sec = Regex("(\\d+)").find(asciiArg)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 300)
                if (sec == null) {
                    replyCmd("Usage: *.groupcooldown <0-300>*")
                } else {
                    store.saveSettings(settings.copy(groupCooldownSec = sec))
                    replyCmd("⏳ Group per-member cooldown set to *${sec}s*.")
                }
                return true
            }
            "strictadmin" -> {
                if (!authorizedControl) return false
                val on = when (argLower) {
                    "on", "true", "yes" -> true
                    "off", "false", "no" -> false
                    else -> null
                }
                if (on == null) {
                    replyCmd("Usage: *.strictadmin on|off*")
                } else if (isGroup) {
                    store.setStrictAdminForGroup(chatJid, on)
                    replyCmd("🛡️ *Strict Admin Moderation ${if (on) "ON" else "OFF"}* for this group.")
                } else {
                    store.saveSettings(settings.copy(strictAdminModeration = on))
                    replyCmd("🛡️ *Global Strict Admin Moderation ${if (on) "ON" else "OFF"}*.")
                }
                return true
            }
            "kick", "remove" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                val target = resolveTargetMemberJid()
                if (target.isBlank()) { replyCmd("Usage: Reply/Mention a member or type *.kick 017...*"); return true }
                if (!botIsAdmin) { replyCmd("⚠️ Make this account a Group Admin first."); return true }
                try {
                    Wabridge.kickGroupMember(chatJid, target)
                    Wabridge.sendText(chatJid, "✅ Removed @${target.substringBefore('@')} from group.", "", "", "", target)
                } catch (e: Exception) {
                    replyCmd("⚠️ Kick failed: ${e.message}")
                }
                return true
            }
            "add" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                val digits = SelfChatCopilot.normalizePhoneDigits(arg)
                if (digits.length < 10) { replyCmd("Usage: *.add 8801711223344*"); return true }
                if (!botIsAdmin) { replyCmd("⚠️ Make this account a Group Admin first."); return true }
                try {
                    Wabridge.addGroupMember(chatJid, "$digits@s.whatsapp.net")
                    replyCmd("✅ Added *+$digits* to group.")
                } catch (e: Exception) {
                    replyCmd("⚠️ Add failed: ${e.message}")
                }
                return true
            }
            "promote" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                val target = resolveTargetMemberJid()
                if (target.isBlank()) { replyCmd("Usage: Reply/Mention a member or type *.promote 017...*"); return true }
                if (!botIsAdmin) { replyCmd("⚠️ Make this account a Group Admin first."); return true }
                try {
                    Wabridge.promoteGroupMember(chatJid, target)
                    Wabridge.sendText(chatJid, "👑 Promoted @${target.substringBefore('@')} to Group Admin!", "", "", "", target)
                } catch (e: Exception) {
                    replyCmd("⚠️ Promote failed: ${e.message}")
                }
                return true
            }
            "demote" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                val target = resolveTargetMemberJid()
                if (target.isBlank()) { replyCmd("Usage: Reply/Mention a member or type *.demote 017...*"); return true }
                if (!botIsAdmin) { replyCmd("⚠️ Make this account a Group Admin first."); return true }
                try {
                    Wabridge.demoteGroupMember(chatJid, target)
                    Wabridge.sendText(chatJid, "⬇️ Demoted @${target.substringBefore('@')} from Admin.", "", "", "", target)
                } catch (e: Exception) {
                    replyCmd("⚠️ Demote failed: ${e.message}")
                }
                return true
            }
            "warn" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                val target = resolveTargetMemberJid()
                if (target.isBlank()) { replyCmd("Usage: Reply/Mention a member or type *.warn 017...*"); return true }
                val count = store.incrementGroupWarning(chatJid, target)
                if (count >= 3 && botIsAdmin) {
                    try {
                        Wabridge.kickGroupMember(chatJid, target)
                        store.resetGroupWarning(chatJid, target)
                        Wabridge.sendText(chatJid, "🚫 @${target.substringBefore('@')} reached 3/3 warnings and was removed!", "", "", "", target)
                    } catch (e: Exception) {
                        replyCmd("⚠️ 3/3 kick failed: ${e.message}")
                    }
                } else {
                    Wabridge.sendText(chatJid, "⚠️ Warning *$count/3* issued to @${target.substringBefore('@')}!", "", "", "", target)
                }
                return true
            }
            "resetwarn" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                val target = resolveTargetMemberJid()
                if (target.isBlank()) { replyCmd("Usage: Reply/Mention a member or type *.resetwarn 017...*"); return true }
                store.resetGroupWarning(chatJid, target)
                Wabridge.sendText(chatJid, "✅ Warnings cleared for @${target.substringBefore('@')}.", "", "", "", target)
                return true
            }
            "del", "delete" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                if (quotedStanzaID.isBlank()) {
                    replyCmd("Reply to any message with *.del* to delete it.")
                    return true
                }
                if (!botIsAdmin) {
                    replyCmd("⚠️ Make this account a Group Admin to delete others' messages.")
                    return true
                }
                try {
                    Wabridge.deleteMessage(chatJid, quotedSenderJid, quotedStanzaID)
                    try { Wabridge.deleteMessage(chatJid, senderJid, msgId) } catch (_: Exception) {}
                } catch (e: Exception) {
                    replyCmd("⚠️ Delete failed: ${e.message}")
                }
                return true
            }
            "tagall", "hidetag" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                val csv = Wabridge.getGroupParticipantsCSV(chatJid)
                if (csv.isBlank()) { replyCmd("⚠️ Could not load group members."); return true }
                val body = if (cmd == "hidetag") {
                    arg.ifBlank { "📢 Important Group Notice!" }
                } else {
                    val tags = csv.split(',').joinToString(" ") { "@${it.substringBefore('@')}" }
                    "${arg.ifBlank { "📢 Attention Everyone!" }}\n\n$tags"
                }
                try {
                    Wabridge.sendText(chatJid, body, "", "", "", csv)
                } catch (e: Exception) {
                    replyCmd("⚠️ Tag failed: ${e.message}")
                }
                return true
            }
            "mute", "close" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                if (!botIsAdmin) { replyCmd("⚠️ Make this account a Group Admin first."); return true }
                try {
                    Wabridge.setGroupAnnounce(chatJid, true)
                    replyCmd("🔒 Group closed (Admins only can send messages).")
                } catch (e: Exception) {
                    replyCmd("⚠️ Failed: ${e.message}")
                }
                return true
            }
            "unmute", "open" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                if (!botIsAdmin) { replyCmd("⚠️ Make this account a Group Admin first."); return true }
                try {
                    Wabridge.setGroupAnnounce(chatJid, false)
                    replyCmd("🔓 Group opened (All members can send messages).")
                } catch (e: Exception) {
                    replyCmd("⚠️ Failed: ${e.message}")
                }
                return true
            }
            "lock" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                if (!botIsAdmin) { replyCmd("⚠️ Make this account a Group Admin first."); return true }
                try {
                    Wabridge.setGroupLocked(chatJid, true)
                    replyCmd("🔐 Group info locked (Admins only can edit).")
                } catch (e: Exception) {
                    replyCmd("⚠️ Failed: ${e.message}")
                }
                return true
            }
            "unlock" -> {
                if (!isGroup || (!senderIsAdmin && !isFromMe)) return false
                if (!botIsAdmin) { replyCmd("⚠️ Make this account a Group Admin first."); return true }
                try {
                    Wabridge.setGroupLocked(chatJid, false)
                    replyCmd("🔓 Group info unlocked (All members can edit).")
                } catch (e: Exception) {
                    replyCmd("⚠️ Failed: ${e.message}")
                }
                return true
            }
        }
        if (isSelfChat || isFromMe) {
            val universalReply = SelfChatCopilot.handleCommand(
                rawText = rawText,
                store = store,
                statusLabel = currentStatus,
                contextChatJid = if (isGroup) chatJid else "",
                contextGroupName = if (isGroup) groupName else "",
                context = this
            ) { updated ->
                ensureForeground("WaNexus: ${if (updated.masterEnabled) "Active" else "Paused"}")
            }
            replyCmd(universalReply)
            return true
        }
        return false
    }

    private fun isShortSingleBubble(messages: List<String>): Boolean {
        if (messages.size != 1) return false
        val clean = messages[0].trim()
        if (clean.isEmpty() || clean.contains('\n')) return false
        val words = clean.split(Regex("""\s+""")).filter { it.isNotBlank() }.size
        return words <= 5 && clean.length <= 48
    }

    private fun computeHumanDelayMs(replyText: String, isSingleShortBubble: Boolean): Long {
        val clean = replyText.trim()
        if (isSingleShortBubble) {
            // Short 1-line / half-line (2-5 words): strictly <= 10 seconds total
            val base = 2_000L + (clean.length * 110L) + Random.nextLong(300L, 1_800L)
            return base.coerceIn(2_200L, 9_500L)
        }
        // Normal / long / multi-bubble human-like delay: 30 to 60 seconds
        val base = 30_000L + (clean.length * 140L) + Random.nextLong(1_500L, 10_000L)
        return base.coerceIn(30_000L, 60_000L)
    }

    private fun sleepWithTypingPulses(chatJid: String, totalTypingMs: Long) {
        var remaining = totalTypingMs
        while (remaining > 0L) {
            try {
                Wabridge.sendPresence(chatJid, true)
            } catch (_: Exception) {}
            val step = minOf(remaining, 8_000L)
            Thread.sleep(step)
            remaining -= step
        }
    }

    private fun sendHumanizedText(
        chatJid: String,
        senderJid: String,
        incomingMsgId: String,
        replyText: String,
        quoteMsgId: String,
        quoteSender: String,
        quoteText: String,
        settings: BotSettings,
        markReadFirst: Boolean = true,
        useHumanDelay: Boolean = true
    ) {
        sendHumanizedBurst(
            chatJid = chatJid,
            senderJid = senderJid,
            incomingMsgId = incomingMsgId,
            messages = listOf(replyText),
            quoteMsgId = quoteMsgId,
            quoteSender = quoteSender,
            quoteText = quoteText,
            settings = settings,
            markReadFirst = markReadFirst,
            useHumanDelay = useHumanDelay
        )
    }

    private fun sendHumanizedBurst(
        chatJid: String,
        senderJid: String,
        incomingMsgId: String,
        messages: List<String>,
        quoteMsgId: String,
        quoteSender: String,
        quoteText: String,
        settings: BotSettings,
        markReadFirst: Boolean = true,
        useHumanDelay: Boolean = true
    ) {
        val isSelfTarget = !chatJid.endsWith("@g.us") && !useHumanDelay && !markReadFirst
        val cleanMessages = messages.mapNotNull { raw ->
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return@mapNotNull null
            val qc = HarnessSuite104.polishOutboundReply(
                rawText = trimmed,
                isSelfChat = isSelfTarget,
                dailyCount = store.getDailyReplyCount(),
                dailyLimit = settings.dailyLimit
            )
            if (qc.fakePromiseFlagged && !isSelfTarget) {
                appendLog("Fake-Promise Guard (#089) flagged outbound draft for $chatJid (score=${qc.qualityScore})")
                return@mapNotNull null
            }
            qc.text.takeIf { it.isNotBlank() }
        }
        if (cleanMessages.isEmpty()) return

        val applyDelay = useHumanDelay && settings.humanTypingEnabled
        val shortMode = isShortSingleBubble(cleanMessages)
        val joined = cleanMessages.joinToString("\n")
        val interBubbleGaps = if (applyDelay && cleanMessages.size > 1) {
            List(cleanMessages.size - 1) { Random.nextLong(2_200L, 4_200L) }
        } else emptyList()

        if (applyDelay) {
            try {
                val totalTargetMs = computeHumanDelayMs(joined, shortMode)
                val preReadMs = if (shortMode) {
                    Random.nextLong(600L, 1_300L)
                } else {
                    Random.nextLong(2_500L, 5_500L)
                }.coerceAtMost((totalTargetMs / 3L).coerceAtLeast(400L))

                Thread.sleep(preReadMs)
                if (markReadFirst && incomingMsgId.isNotEmpty()) {
                    try { Wabridge.markRead(chatJid, senderJid, incomingMsgId) } catch (_: Exception) {}
                }

                val totalGapMs = interBubbleGaps.sum()
                val initialTypingMs = (totalTargetMs - preReadMs - totalGapMs).coerceAtLeast(
                    if (shortMode) 1_200L else 18_000L
                )
                sleepWithTypingPulses(chatJid, initialTypingMs)
            } catch (_: InterruptedException) {
            }
        }

        try {
            cleanMessages.forEachIndexed { idx, bubble ->
                if (idx > 0 && applyDelay) {
                    try {
                        sleepWithTypingPulses(chatJid, interBubbleGaps.getOrElse(idx - 1) { 2_800L })
                    } catch (_: InterruptedException) {}
                }
                val qId = if (idx == 0) quoteMsgId else ""
                val qSender = if (idx == 0) quoteSender else ""
                val qTxt = if (idx == 0) quoteText else ""
                Wabridge.sendText(chatJid, bubble, qId, qSender, qTxt, "")
            }
        } catch (e: Exception) {
            cleanMessages.forEach { msgTxt ->
                HarnessSuite104.enqueueDeadLetter(chatJid, msgTxt, e.message ?: "sendText failed")
            }
            appendLog("Send failed (saved to DLQ #092): ${e.message}")
        } finally {
            if (applyDelay) {
                try { Wabridge.sendPresence(chatJid, false) } catch (_: Exception) {}
            }
        }
    }

    private fun hasInternetConnection(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun updateStatus(status: String, pairingCode: String) {
        currentStatus = status
        lastPairingCode = pairingCode
        synchronized(listeners) {
            for (l in listeners) l.onStatusUpdate(status, pairingCode)
        }
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "WaNexus 24/7 Engine", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun ensureForeground(contentText: String) {
        val openIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val restoreIntent = Intent(applicationContext, WhatsAppBotService::class.java).setAction(ACTION_RESTORE_NOTIF)
        val deletePi = PendingIntent.getForegroundService(
            applicationContext,
            2005,
            restoreIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("WaNexus WhatsApp 24/7")
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_wa_shield)
            .setContentIntent(pi)
            .setDeleteIntent(deletePi)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        val notif = builder.build()

        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                startForeground(
                    NOTIF_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                startForeground(
                    NOTIF_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            }
            else -> {
                startForeground(NOTIF_ID, notif)
            }
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld != true) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WaNexus:KeepAliveLock")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (_: Exception) {
        }
        try {
            if (wifiLock?.isHeld != true) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "WaNexus:WifiKeepAlive")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
        wifiLock = null
    }

    private fun registerNetworkWatchdog() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (!stopRequested) {
                        val dbFile = File(filesDir, "whatsmeow_session.db").absolutePath
                        workerExecutor.execute {
                            try {
                                Wabridge.forceReconnect(dbFile)
                            } catch (_: Exception) {}
                        }
                    }
                }

                override fun onLost(network: Network) {
                    if (!stopRequested && !hasInternetConnection()) {
                        updateStatus("Waiting for Data (24/7 Standby)", lastPairingCode)
                        ensureForeground("WaNexus 24/7 Standby · Waiting for Data")
                    }
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun startKeepAliveWatchdog() {
        watchdogExecutor.scheduleWithFixedDelay({
            if (stopRequested) return@scheduleWithFixedDelay
            try {
                acquireWakeLock()
                if (audioKeepAlive?.isRunning() != true) {
                    audioKeepAlive?.start()
                }
                if (hasInternetConnection()) {
                    val dbFile = File(filesDir, "whatsmeow_session.db").absolutePath
                    Wabridge.reconnectIfNeeded(dbFile)
                    processDueScheduledTasks()
                }
                processDueAgentTasks()
            } catch (_: Exception) {
            }
        }, 20L, 20L, TimeUnit.SECONDS)
    }

    private fun scheduleWatchdogPulse() {
        if (stopRequested) return
        try {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pulseIntent = Intent(applicationContext, WatchdogReceiver::class.java).apply {
                action = WatchdogReceiver.ACTION_WATCHDOG_WAKE
            }
            val pi = PendingIntent.getBroadcast(
                applicationContext,
                HEARTBEAT_REQ_CODE,
                pulseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val triggerAt = SystemClock.elapsedRealtime() + 45_000L
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            }
        } catch (_: Exception) {
        }
    }

    private fun cancelWatchdogPulse() {
        try {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pulseIntent = Intent(applicationContext, WatchdogReceiver::class.java).apply {
                action = WatchdogReceiver.ACTION_WATCHDOG_WAKE
            }
            val pi = PendingIntent.getBroadcast(
                applicationContext,
                HEARTBEAT_REQ_CODE,
                pulseIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) am.cancel(pi)
        } catch (_: Exception) {
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        val s = store.loadSettings()
        if (!stopRequested && s.serviceShouldRun) {
            try {
                val wakeIntent = Intent(applicationContext, WatchdogReceiver::class.java).apply {
                    action = WatchdogReceiver.ACTION_WATCHDOG_WAKE
                }
                val pi = PendingIntent.getBroadcast(
                    applicationContext,
                    2004,
                    wakeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                if (am != null) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                        am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 1500L, pi)
                    } else {
                        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 1500L, pi)
                    }
                }
            } catch (_: Exception) {
            }
        }
        stopSelf(startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val s = store.loadSettings()
        if (!stopRequested && s.serviceShouldRun) {
            try {
                val wakeIntent = Intent(applicationContext, WatchdogReceiver::class.java).apply {
                    action = WatchdogReceiver.ACTION_WATCHDOG_WAKE
                }
                val pi = PendingIntent.getBroadcast(
                    applicationContext,
                    2002,
                    wakeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                if (am != null) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                        am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 800L, pi)
                    } else {
                        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 800L, pi)
                    }
                }
            } catch (_: Exception) {
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            networkCallback?.let { cm?.unregisterNetworkCallback(it) }
        } catch (_: Exception) {}
        watchdogExecutor.shutdownNow()
        audioKeepAlive?.stop()
        releaseWakeLock()
        for (q in chatQueues.values) q.shutdownNow()
        chatQueues.clear()
        workerExecutor.shutdownNow()
        Thread {
            try {
                Wabridge.stop()
            } catch (_: Exception) {}
        }.start()
        super.onDestroy()
    }
}
