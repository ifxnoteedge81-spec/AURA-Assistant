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
        const val EXTRA_PHONE = "extra_phone"
        private const val CHANNEL_ID = "wanexus_wa_channel_v2"
        private const val NOTIF_ID = 1001
        private const val HEARTBEAT_REQ_CODE = 2003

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
                if (recentLogs.size > 60) recentLogs.removeAt(recentLogs.lastIndex)
            }
            val snap = getLogsSnapshot()
            synchronized(listeners) {
                for (l in listeners) l.onLogsUpdated(snap)
            }
        }
    }

    interface ServiceUiListener {
        fun onStatusUpdate(status: String, pairingCode: String)
        fun onProgressUpdate(task: String, percent: Int, etaSec: Int, detail: String)
        fun onLogsUpdated(logsText: String)
    }

    private lateinit var store: BotConfigStore
    private val workerExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val watchdogExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val chatQueues = ConcurrentHashMap<String, ExecutorService>()
    private val dmCooldowns = ConcurrentHashMap<String, Long>()
    private val groupCooldowns = ConcurrentHashMap<String, Long>()
    private val storyCooldowns = ConcurrentHashMap<String, Long>()
    private val seenIncomingIds = Collections.synchronizedSet(LinkedHashSet<String>())
    private val seenStoryIds = Collections.synchronizedSet(LinkedHashSet<String>())
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var audioKeepAlive: KeepAliveAudioEngine? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var stopRequested = false

    override fun onCreate() {
        super.onCreate()
        store = BotConfigStore(this)
        audioKeepAlive = KeepAliveAudioEngine(this)
        createNotificationChannel()
        acquireWakeLock()
        registerNetworkWatchdog()
        startKeepAliveWatchdog()
        AiBrainEngine.progressReporter = { pct, eta, detail ->
            emitProgress("ai", pct, eta, detail)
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
                workerExecutor.execute {
                    if (hasInternetConnection()) {
                        try {
                            Wabridge.reconnectIfNeeded(dbFile)
                        } catch (_: Exception) {}
                    } else {
                        updateStatus("Waiting for Data (24/7 Standby)", lastPairingCode)
                        ensureForeground("WaNexus 24/7 Standby · Waiting for Data")
                    }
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
                workerExecutor.execute {
                    startBridgeIfNeeded()
                }
                return START_STICKY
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
            store.appendTurn(chatJid, "assistant", text)
            if (s.ownerTakeoverEnabled && s.takeoverPauseMin > 0) {
                val until = System.currentTimeMillis() + s.takeoverPauseMin * 60_000L
                store.setTakeoverUntil(chatJid, until)
                appendLog("Owner typed in ${chatJid.substringBefore('@')}; AI paused ${s.takeoverPauseMin}m.")
            }
        }

        override fun onIncomingMessage(jsonPayload: String) {
            val data = try { JSONObject(jsonPayload) } catch (_: Exception) { return }
            val msgId = data.optString("msgId", "")
            val chatJid = data.optString("chatJid", "")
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

            enqueueForChat(chatJid) {
                handleIncomingQueued(data)
            }
        }
    }

    private fun enqueueForChat(chatJid: String, task: () -> Unit) {
        val queue = chatQueues.computeIfAbsent(chatJid) { Executors.newSingleThreadExecutor() }
        queue.execute {
            try {
                if (hasInternetConnection()) task()
            } catch (e: Exception) {
                appendLog("Queue error (${chatJid.substringBefore('@')}): ${e.message}")
            }
        }
    }

    private fun handleIncomingQueued(data: JSONObject) {
        val settings = store.loadSettings()
        val msgId = data.optString("msgId", "")
        val chatJid = data.optString("chatJid", "")
        val senderJid = data.optString("senderJid", chatJid)
        val rawSenderJid = data.optString("rawSenderJid", senderJid).ifBlank { senderJid }
        val senderPhone = data.optString("senderPhone", "")
        val senderName = data.optString("senderName", "").ifBlank { senderPhone.ifBlank { "Friend" } }
        val groupName = data.optString("groupName", "WhatsApp Group")
        val rawText = data.optString("text", "")
        val matchedUrl = data.optString("matchedUrl", "")
        val linkInspectText = listOf(rawText, matchedUrl).filter { it.isNotBlank() }.joinToString(" ")
        val mediaKind = data.optString("mediaKind", "text")
        val isGroup = data.optBoolean("isGroup", false)
        val isStory = data.optBoolean("isStory", false)
        val isSelfChat = data.optBoolean("isSelfChat", false)
        val isDirectlyAddressed = data.optBoolean("isDirectlyAddressed", false)
        val senderIsAdmin = data.optBoolean("senderIsAdmin", false)
        val botIsAdmin = data.optBoolean("botIsAdmin", false)

        // 1. Self-Chat Copilot (works directly from your own WhatsApp chat!)
        if (isSelfChat) {
            if (!settings.selfChatEnabled || rawText.isBlank()) return
            if (rawText.startsWith(".")) {
                if (handleDotCommand(rawText, chatJid, rawSenderJid, msgId, false, senderIsAdmin, botIsAdmin, isSelfChat = true, settings = settings)) {
                    return
                }
            }
            val reply = SelfChatCopilot.handleCommand(rawText, store, currentStatus) { updated ->
                appendLog("Settings updated via Self-Chat.")
                ensureForeground("WaNexus: ${if (updated.masterEnabled) "Active" else "Paused"}")
            }
            sendHumanizedText(chatJid, rawSenderJid, msgId, reply, msgId, rawSenderJid, rawText, settings, markReadFirst = false, useHumanDelay = false)
            appendLog("Self-Chat handled command.")
            return
        }

        // Master Switch Check (Single Engine Guard)
        if (!settings.masterEnabled) return

        // 2. Story Automation (status@broadcast)
        if (isStory) {
            if (!settings.storyAutoEnabled) return
            if (msgId.isNotEmpty()) {
                synchronized(seenStoryIds) {
                    if (!seenStoryIds.add(msgId)) return
                    if (seenStoryIds.size > 300) {
                        val it = seenStoryIds.iterator()
                        if (it.hasNext()) { it.next(); it.remove() }
                    }
                }
            }

            // Always mark status as viewed + react to new story
            try { Wabridge.markRead(chatJid, rawSenderJid, msgId) } catch (_: Exception) {}

            val storyEmoji = when {
                Regex("(haha|হাহা|😂|lol|funny)", RegexOption.IGNORE_CASE).containsMatchIn(rawText) -> "😂"
                Regex("(sad|কষ্ট|মন খারাপ|😢|😭)", RegexOption.IGNORE_CASE).containsMatchIn(rawText) -> "🫂"
                else -> "❤️"
            }
            var reacted = false
            if (settings.reactionsEnabled) {
                try {
                    Wabridge.sendReaction(chatJid, rawSenderJid, msgId, storyEmoji)
                    reacted = true
                } catch (e: Exception) {
                    appendLog("Story react error ($senderName): ${e.message}")
                }
            }

            val cooldownMs = settings.storyCooldownMin * 60_000L
            val last = storyCooldowns[senderJid] ?: 0L
            if (cooldownMs > 0L && System.currentTimeMillis() - last < cooldownMs) {
                appendLog("Story viewed${if (reacted) " + $storyEmoji" else ""} -> $senderName (reply cooldown active)")
                return
            }
            if (store.getDailyReplyCount() >= settings.dailyLimit) {
                appendLog("Story viewed${if (reacted) " + $storyEmoji" else ""} -> $senderName (daily cap reached)")
                return
            }

            storyCooldowns[senderJid] = System.currentTimeMillis()
            val captionDesc = if (rawText.isNotBlank()) "[Story ($mediaKind): $rawText]" else "[Story ($mediaKind) from $senderName]"
            val turns = store.getTurns(senderJid)
            val dmRes = AiBrainEngine.generateDmReply(
                settings = settings,
                geminiKeys = store.getGeminiKeys(),
                contactName = senderName,
                incomingText = captionDesc,
                turns = turns,
                policy = store.findContactPolicy(senderJid, senderPhone),
                isStoryReply = true
            )
            if (dmRes.replyText.isNotBlank()) {
                try {
                    if (settings.humanTypingEnabled) {
                        Thread.sleep(Random.nextLong(900L, 1800L))
                    }
                    Wabridge.sendStoryReply(senderJid, rawSenderJid, msgId, rawText, dmRes.replyText)
                    store.appendTurn(senderJid, "user", captionDesc)
                    store.appendTurn(senderJid, "assistant", dmRes.replyText)
                    store.incrementDailyReplyCount()
                    appendLog("Story viewed + ${if (reacted) "react ($storyEmoji) + " else ""}reply -> $senderName")
                } catch (e: Exception) {
                    appendLog("Story reply failed ($senderName): ${e.message}")
                }
            }
            return
        }

        // 3. Group Anti-Link Protection
        if (isGroup && linkInspectText.isNotBlank() && !rawText.startsWith(".antilink", true)) {
            if (store.isGroupAntilinkEnabled(chatJid, settings.antiLinkEnabled) && AiBrainEngine.containsLink(linkInspectText)) {
                if (!botIsAdmin) {
                    appendLog("Anti-Link skipped in $groupName: Make this WhatsApp account a Group Admin to delete links.")
                } else if (senderIsAdmin) {
                    appendLog("Anti-Link allowed link from group admin $senderName in $groupName.")
                } else {
                    try {
                        Wabridge.deleteMessage(chatJid, rawSenderJid, msgId)
                        val tag = senderPhone.ifBlank { rawSenderJid.substringBefore('@') }
                        Wabridge.sendText(
                            chatJid,
                            "🚫 *Anti-Link Protection*\n@$tag, এই গ্রুপে লিংক দেওয়া নিষেধ। আপনার মেসেজ ডিলিট করা হয়েছে।",
                            "", "", "", rawSenderJid
                        )
                        appendLog("Anti-Link deleted message in $groupName from $senderName")
                    } catch (e: Exception) {
                        appendLog("Anti-Link delete error: ${e.message}")
                    }
                    return
                }
            }
        }

        // 4. Dot Commands (.)
        if (rawText.startsWith(".")) {
            if (handleDotCommand(rawText, chatJid, rawSenderJid, msgId, isGroup, senderIsAdmin, botIsAdmin, isSelfChat = false, settings = settings)) {
                return
            }
        }

        // Effective text (supports media tags too)
        val effectiveText = when {
            rawText.isNotBlank() && mediaKind == "text" -> rawText
            rawText.isNotBlank() -> "[$mediaKind: $rawText]"
            mediaKind == "reaction" -> return
            else -> "[$mediaKind message from $senderName]"
        }

        // Contact policy check (mute_ai applies to both DM & Group)
        val policy = store.findContactPolicy(senderJid, senderPhone)
        if (policy?.mode == "mute_ai") {
            store.appendTurn(chatJid, "user", if (isGroup) "$senderName: $effectiveText" else effectiveText)
            return
        }

        // Owner Manual Takeover Pause Check
        if (settings.ownerTakeoverEnabled && System.currentTimeMillis() < store.getTakeoverUntil(chatJid)) {
            store.appendTurn(chatJid, "user", if (isGroup) "$senderName: $effectiveText" else effectiveText)
            return
        }

        // Daily Limit Check
        if (store.getDailyReplyCount() >= settings.dailyLimit) {
            store.appendTurn(chatJid, "user", if (isGroup) "$senderName: $effectiveText" else effectiveText)
            appendLog("Daily reply safety limit reached (${settings.dailyLimit}).")
            return
        }

        // 5. Group AI Clone
        if (isGroup) {
            if (!store.isGroupAiEnabledForChat(chatJid, settings.groupAiEnabled)) {
                store.appendTurn(chatJid, "user", "$senderName: $effectiveText")
                return
            }
            val now = System.currentTimeMillis()
            val lastGrp = groupCooldowns[chatJid] ?: 0L
            val canTextReply = now - lastGrp >= settings.groupCooldownSec * 1000L

            val turns = store.getTurns(chatJid)
            val decision = AiBrainEngine.generateGroupAction(
                settings = settings,
                geminiKeys = store.getGeminiKeys(),
                groupName = groupName,
                senderName = senderName,
                incomingText = effectiveText,
                turns = turns,
                isDirectlyAddressed = isDirectlyAddressed,
                canTextReply = canTextReply
            )

            store.appendTurn(chatJid, "user", "$senderName: $effectiveText")

            if ((decision.action == "react" || decision.action == "reply_and_react") &&
                settings.reactionsEnabled && decision.reactionEmoji.isNotEmpty()
            ) {
                try {
                    Wabridge.sendReaction(chatJid, rawSenderJid, msgId, decision.reactionEmoji)
                    appendLog("Group react ${decision.reactionEmoji} in $groupName")
                } catch (_: Exception) {}
            }

            if ((decision.action == "reply" || decision.action == "reply_and_react") && decision.replyText.isNotBlank()) {
                groupCooldowns[chatJid] = System.currentTimeMillis()
                val quoteId = if (decision.shouldQuote) msgId else ""
                val quoteSender = if (decision.shouldQuote) rawSenderJid else ""
                val quoteTxt = if (decision.shouldQuote) rawText else ""
                sendHumanizedText(chatJid, rawSenderJid, msgId, decision.replyText, quoteId, quoteSender, quoteTxt, settings)
                store.appendTurn(chatJid, "assistant", decision.replyText)
                store.incrementDailyReplyCount()
                appendLog("Group reply ($groupName · ${decision.providerUsed})")
            }
            return
        }

        // 6. Private DM Auto-Reply
        if (!settings.autoReplyEnabled) {
            store.appendTurn(chatJid, "user", effectiveText)
            return
        }

        val effectiveCooldownMs = if (policy?.mode == "long_engage") 2000L else settings.dmCooldownSec * 1000L
        val lastDm = dmCooldowns[chatJid] ?: 0L
        if (System.currentTimeMillis() - lastDm < effectiveCooldownMs) {
            store.appendTurn(chatJid, "user", effectiveText)
            return
        }

        val turns = store.getTurns(chatJid)
        if (policy?.mode == "hold_wait") {
            dmCooldowns[chatJid] = System.currentTimeMillis()
            val prev = turns.filter { it.role == "assistant" }.map { it.text }
            val holdText = AiBrainEngine.generateHoldReply(senderName, policy.note, settings.ownerName, prev)
            sendHumanizedText(chatJid, rawSenderJid, msgId, holdText, msgId, rawSenderJid, rawText, settings)
            store.appendTurn(chatJid, "user", effectiveText)
            store.appendTurn(chatJid, "assistant", holdText)
            store.incrementDailyReplyCount()
            appendLog("DM Hold/Wait -> $senderName")
            return
        }

        val aiRes = AiBrainEngine.generateDmReply(
            settings = settings,
            geminiKeys = store.getGeminiKeys(),
            contactName = senderName,
            incomingText = effectiveText,
            turns = turns,
            policy = policy
        )

        store.appendTurn(chatJid, "user", effectiveText)
        dmCooldowns[chatJid] = System.currentTimeMillis()

        if (settings.reactionsEnabled && aiRes.reactionEmoji.isNotEmpty()) {
            try { Wabridge.sendReaction(chatJid, rawSenderJid, msgId, aiRes.reactionEmoji) } catch (_: Exception) {}
        }

        val shouldQuote = Random.nextFloat() < 0.45f && rawText.isNotBlank()
        sendHumanizedText(
            chatJid = chatJid,
            senderJid = rawSenderJid,
            incomingMsgId = msgId,
            replyText = aiRes.replyText,
            quoteMsgId = if (shouldQuote) msgId else "",
            quoteSender = if (shouldQuote) rawSenderJid else "",
            quoteText = if (shouldQuote) rawText else "",
            settings = settings
        )
        store.appendTurn(chatJid, "assistant", aiRes.replyText)
        store.incrementDailyReplyCount()
        appendLog("DM reply -> $senderName (${aiRes.providerUsed})")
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
        settings: BotSettings
    ): Boolean {
        val parts = rawText.trim().drop(1).split(Regex("""\s+"""), limit = 2)
        val cmd = parts.getOrNull(0)?.lowercase().orEmpty()
        val arg = parts.getOrNull(1)?.trim().orEmpty()

        when (cmd) {
            "ping" -> {
                sendHumanizedText(chatJid, senderJid, msgId, "🏓 Pong! WaNexus Mobile is active.", msgId, senderJid, rawText, settings, markReadFirst = !isSelfChat, useHumanDelay = !isSelfChat)
                return true
            }
            "ai", "gemini" -> {
                val reply = if (arg.isBlank()) "ব্যবহার: *.ai আপনার প্রশ্ন লিখুন*" else AiBrainEngine.askDirectAi(settings, store.getGeminiKeys(), arg)
                sendHumanizedText(chatJid, senderJid, msgId, reply, msgId, senderJid, rawText, settings, markReadFirst = !isSelfChat, useHumanDelay = !isSelfChat)
                return true
            }
            "autoreply" -> {
                if (!isSelfOrAdminAllowed(isSelfChat, isGroup, senderIsAdmin)) return false
                when (arg.lowercase()) {
                    "on" -> {
                        store.saveSettings(settings.copy(autoReplyEnabled = true))
                        sendHumanizedText(chatJid, senderJid, msgId, "✅ Private Auto-Reply ON.", msgId, senderJid, rawText, settings, markReadFirst = !isSelfChat, useHumanDelay = !isSelfChat)
                    }
                    "off" -> {
                        store.saveSettings(settings.copy(autoReplyEnabled = false))
                        sendHumanizedText(chatJid, senderJid, msgId, "🛑 Private Auto-Reply OFF.", msgId, senderJid, rawText, settings, markReadFirst = !isSelfChat, useHumanDelay = !isSelfChat)
                    }
                    else -> sendHumanizedText(chatJid, senderJid, msgId, "Usage: *.autoreply on* | *.autoreply off*", msgId, senderJid, rawText, settings, markReadFirst = !isSelfChat, useHumanDelay = !isSelfChat)
                }
                return true
            }
            "antilink" -> {
                if (!isGroup || !senderIsAdmin) return false
                when (arg.lowercase()) {
                    "delete on", "on" -> {
                        store.setGroupAntilink(chatJid, true)
                        val note = if (botIsAdmin) "" else "\n⚠️ বটকে গ্রুপ অ্যাডমিন বানালে তবেই লিংক ডিলিট করতে পারবে।"
                        sendHumanizedText(chatJid, senderJid, msgId, "🛡️ *Anti-Link Delete ON* এই গ্রুপের জন্য।$note", msgId, senderJid, rawText, settings)
                    }
                    "delete off", "off" -> {
                        store.setGroupAntilink(chatJid, false)
                        sendHumanizedText(chatJid, senderJid, msgId, "🛑 *Anti-Link Delete OFF*।", msgId, senderJid, rawText, settings)
                    }
                    else -> sendHumanizedText(chatJid, senderJid, msgId, "Usage: *.antilink delete on* | *.antilink delete off*", msgId, senderJid, rawText, settings)
                }
                return true
            }
            "groupai" -> {
                if (!isSelfOrAdminAllowed(isSelfChat, isGroup, senderIsAdmin)) return false
                when (arg.lowercase()) {
                    "on" -> {
                        store.saveSettings(settings.copy(groupAiEnabled = true))
                        if (isGroup) store.setGroupAiForChat(chatJid, true)
                        sendHumanizedText(chatJid, senderJid, msgId, "✅ *Group AI ON* (${settings.groupAiMode})।", msgId, senderJid, rawText, settings, markReadFirst = !isSelfChat, useHumanDelay = !isSelfChat)
                    }
                    "off" -> {
                        if (isGroup) {
                            store.setGroupAiForChat(chatJid, false)
                            sendHumanizedText(chatJid, senderJid, msgId, "🛑 *Group AI OFF* এই গ্রুপের জন্য।", msgId, senderJid, rawText, settings)
                        } else {
                            store.saveSettings(settings.copy(groupAiEnabled = false))
                            sendHumanizedText(chatJid, senderJid, msgId, "🛑 *Group AI OFF* গ্লোবালি।", msgId, senderJid, rawText, settings, markReadFirst = false, useHumanDelay = false)
                        }
                    }
                    "mode smart", "smart" -> {
                        store.saveSettings(settings.copy(groupAiMode = "smart_blend"))
                        sendHumanizedText(chatJid, senderJid, msgId, "🎭 Group AI mode: *smart_blend*", msgId, senderJid, rawText, settings, markReadFirst = !isSelfChat, useHumanDelay = !isSelfChat)
                    }
                    "mode mention", "mention" -> {
                        store.saveSettings(settings.copy(groupAiMode = "mention_only"))
                        sendHumanizedText(chatJid, senderJid, msgId, "🏷️ Group AI mode: *mention_only*", msgId, senderJid, rawText, settings, markReadFirst = !isSelfChat, useHumanDelay = !isSelfChat)
                    }
                    "mode active", "active" -> {
                        store.saveSettings(settings.copy(groupAiMode = "active_chat"))
                        sendHumanizedText(chatJid, senderJid, msgId, "⚡ Group AI mode: *active_chat*", msgId, senderJid, rawText, settings, markReadFirst = !isSelfChat, useHumanDelay = !isSelfChat)
                    }
                    else -> sendHumanizedText(chatJid, senderJid, msgId, "Usage: *.groupai on|off|mode smart|mention|active*", msgId, senderJid, rawText, settings, markReadFirst = !isSelfChat, useHumanDelay = !isSelfChat)
                }
                return true
            }
        }
        return false
    }

    private fun isSelfOrAdminAllowed(isSelfChat: Boolean, isGroup: Boolean, senderIsAdmin: Boolean): Boolean =
        isSelfChat || (isGroup && senderIsAdmin)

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
        val applyDelay = useHumanDelay && settings.humanTypingEnabled
        if (applyDelay) {
            try {
                Thread.sleep(Random.nextLong(800L, 1500L))
                if (markReadFirst && incomingMsgId.isNotEmpty()) {
                    Wabridge.markRead(chatJid, senderJid, incomingMsgId)
                }
                Wabridge.sendPresence(chatJid, true)
                val typingDelayMs = (replyText.length * 40L + Random.nextLong(300L, 900L)).coerceIn(1500L, 5500L)
                Thread.sleep(typingDelayMs)
            } catch (_: InterruptedException) {
            }
        }

        try {
            Wabridge.sendText(chatJid, replyText, quoteMsgId, quoteSender, quoteText, "")
        } catch (e: Exception) {
            appendLog("Send failed: ${e.message}")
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
                if (hasInternetConnection()) {
                    val dbFile = File(filesDir, "whatsmeow_session.db").absolutePath
                    Wabridge.reconnectIfNeeded(dbFile)
                }
            } catch (_: Exception) {
            }
        }, 20L, 20L, TimeUnit.SECONDS)
    }

    private fun scheduleWatchdogPulse() {
        if (stopRequested) return
        try {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pulseIntent = Intent(applicationContext, WhatsAppBotService::class.java).setAction(ACTION_HEARTBEAT)
            val pi = PendingIntent.getForegroundService(
                applicationContext,
                HEARTBEAT_REQ_CODE,
                pulseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val triggerAt = SystemClock.elapsedRealtime() + 60_000L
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
            val pulseIntent = Intent(applicationContext, WhatsAppBotService::class.java).setAction(ACTION_HEARTBEAT)
            val pi = PendingIntent.getForegroundService(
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
                val restartIntent = Intent(applicationContext, WhatsAppBotService::class.java).setAction(ACTION_START)
                val pi = PendingIntent.getForegroundService(
                    applicationContext,
                    2004,
                    restartIntent,
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                )
                val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                am?.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 1500L, pi)
            } catch (_: Exception) {
            }
        }
        stopSelf(startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val s = store.loadSettings()
        if (!stopRequested && s.serviceShouldRun) {
            try {
                val restartIntent = Intent(applicationContext, WhatsAppBotService::class.java).setAction(ACTION_START)
                val pi = PendingIntent.getForegroundService(
                    applicationContext,
                    2002,
                    restartIntent,
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                )
                val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                am?.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 1000L, pi)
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
