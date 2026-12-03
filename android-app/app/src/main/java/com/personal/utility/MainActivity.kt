package com.personal.utility

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import wabridge.Wabridge
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

class MainActivity : Activity(), WhatsAppBotService.ServiceUiListener {

    companion object {
        private const val REQ_PICK_ZIP_OR_BACKUP = 301
        private const val REQ_PICK_VOICE_SAMPLE = 302

        @Volatile
        private var activeRef: WeakReference<MainActivity>? = null

        fun launchInstallerDialog(intent: Intent): Boolean {
            val act = activeRef?.get() ?: return false
            if (act.isFinishing || act.isDestroyed) return false
            act.runOnUiThread {
                try {
                    act.startActivity(intent)
                } catch (e: Exception) {
                    WhatsAppBotService.appendLog("Installer launch failed: ${e.message}")
                }
            }
            return true
        }
    }

    private lateinit var store: BotConfigStore
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var pairingCountdown: CountDownTimer? = null
    private var lastCountdownCode: String? = null
    private var isBindingUi = false
    private var activeTabIndex = 0

    private lateinit var rootScrollView: ScrollView
    private lateinit var rootContainer: LinearLayout
    private lateinit var btnTabConnect: Button
    private lateinit var btnTabDownload: Button
    private lateinit var btnTabSelfChat: Button
    private lateinit var btnTabLogs: Button
    private lateinit var tabSectionConnect: LinearLayout
    private lateinit var tabSectionDownload: LinearLayout
    private lateinit var tabSectionSelfChat: LinearLayout
    private lateinit var tabSectionLogs: LinearLayout

    private lateinit var statusOrb: View
    private lateinit var statusText: TextView
    private lateinit var mainProgressBar: ProgressBar
    private lateinit var progressPercentText: TextView
    private lateinit var progressStageText: TextView
    private lateinit var progressTimerText: TextView
    private lateinit var masterSwitch: Switch
    private lateinit var batteryStatusText: TextView
    private lateinit var phoneInput: EditText
    private lateinit var pairingCodeText: TextView
    private lateinit var pairingTimerText: TextView
    private lateinit var apiStatusBadge: TextView
    private lateinit var geminiKey1Input: EditText
    private lateinit var geminiKey2Input: EditText
    private lateinit var geminiKey3Input: EditText
    private lateinit var geminiKey4Input: EditText
    private lateinit var openRouterKeyInput: EditText
    private lateinit var geminiModelSpinner: Spinner
    private lateinit var toneSpinner: Spinner
    private lateinit var groupModeSpinner: Spinner
    private lateinit var ownerNameInput: EditText
    private lateinit var ownerBioInput: EditText
    private lateinit var ownerBoundariesInput: EditText
    private lateinit var dailyLimitInput: EditText
    private lateinit var dmCooldownSecInput: EditText
    private lateinit var switchOwnerPause: Switch
    private lateinit var takeoverPauseMinInput: EditText
    private lateinit var switchAutoReply: Switch
    private lateinit var switchGroupAi: Switch
    private lateinit var switchReactions: Switch
    private lateinit var switchStoryAuto: Switch
    private lateinit var switchAntiLink: Switch
    private lateinit var switchAntiSticker: Switch
    private lateinit var switchHumanTyping: Switch
    private lateinit var switchSelfChat: Switch
    private lateinit var currentVersionText: TextView
    private lateinit var githubRepoInput: EditText
    private lateinit var speechStatusBadge: TextView
    private lateinit var speechDownloadProgressBar: ProgressBar
    private lateinit var speechDownloadStageText: TextView
    private lateinit var btnCheckSpeechEngine: Button
    private lateinit var btnDownloadBnSpeech: Button
    private lateinit var btnDownloadEnSpeech: Button
    private lateinit var btnOpenGoogleSpeechStore: Button
    private lateinit var btnOpenOfflineSpeechSettings: Button
    private lateinit var skillImportStatusText: TextView
    private lateinit var skillRepoUrlInput: EditText
    private lateinit var btnImportRepoSkills: Button
    private lateinit var btnImportZipFile: Button
    private lateinit var btnViewAbsorbedSkills: Button
    private lateinit var switchZeroToken: Switch
    private lateinit var switchSkillsEnabled: Switch
    private lateinit var switchVoiceRead: Switch
    private lateinit var switchVoiceReply: Switch
    private lateinit var voiceSampleBadge: TextView
    private lateinit var btnImportVoiceSample: Button
    private lateinit var btnPreviewVoiceTts: Button
    private lateinit var customSttUrlInput: EditText
    private lateinit var voiceCloneUrlInput: EditText
    private lateinit var voiceCloneKeyInput: EditText
    private lateinit var voiceCloneIdInput: EditText
    private lateinit var selfChatBridgeStatusText: TextView
    private lateinit var switchMirrorWaSelfChat: Switch
    private lateinit var switchSmartHybridAgent: Switch
    private lateinit var selfChatCommandInput: EditText
    private lateinit var btnRunSelfChatCmd: Button
    private lateinit var btnQuickStatus: Button
    private lateinit var btnQuickZeroToken: Button
    private lateinit var btnQuickAntiLink: Button
    private lateinit var btnQuickClearPause: Button
    private lateinit var btnQuickContacts: Button
    private lateinit var btnQuickSpeech: Button
    private lateinit var selfChatOutputText: TextView
    private lateinit var agentMemoryStatsText: TextView
    private lateinit var btnQuickRules: Button
    private lateinit var btnQuickSchedules: Button
    private lateinit var btnQuickVault: Button
    private lateinit var btnRefreshDbStats: Button
    private lateinit var logText: TextView

    private val modelOptions = listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-2.5-pro")
    private val toneOptions = listOf("witty_flirty", "warm_polite", "executive_formal", "sharp_shut_down")
    private val groupModeOptions = listOf("smart_blend", "mention_only", "active_chat")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        activeRef = WeakReference(this)
        store = BotConfigStore(this)

        bindViews()
        setupKeyboardSafeInsets()
        setupSpinners()
        selectTab(0)
        loadUiFromStore()
        wireActions()
        requestNotificationPermissionIfNeeded()
        refreshBatteryStatus()
        refreshSpeechEngineStatus(showToast = false)
        if (store.loadSettings().serviceShouldRun && WhatsAppBotService.currentStatus == "Disconnected") {
            startForegroundService(Intent(this, WhatsAppBotService::class.java).setAction(WhatsAppBotService.ACTION_START))
        }
    }

    override fun onStart() {
        super.onStart()
        activeRef = WeakReference(this)
        WhatsAppBotService.addUiListener(this)
        refreshBatteryStatus()
        loadUiFromStore()
        refreshSpeechEngineStatus(showToast = false)
    }

    override fun onStop() {
        WhatsAppBotService.removeUiListener(this)
        super.onStop()
    }

    override fun onDestroy() {
        if (activeRef?.get() === this) activeRef = null
        pairingCountdown?.cancel()
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun bindViews() {
        rootScrollView = findViewById(R.id.rootScrollView)
        rootContainer = findViewById(R.id.rootContainer)
        btnTabConnect = findViewById(R.id.btnTabConnect)
        btnTabDownload = findViewById(R.id.btnTabDownload)
        btnTabSelfChat = findViewById(R.id.btnTabSelfChat)
        btnTabLogs = findViewById(R.id.btnTabLogs)
        tabSectionConnect = findViewById(R.id.tabSectionConnect)
        tabSectionDownload = findViewById(R.id.tabSectionDownload)
        tabSectionSelfChat = findViewById(R.id.tabSectionSelfChat)
        tabSectionLogs = findViewById(R.id.tabSectionLogs)
        statusOrb = findViewById(R.id.statusOrb)
        statusText = findViewById(R.id.statusText)
        mainProgressBar = findViewById(R.id.mainProgressBar)
        progressPercentText = findViewById(R.id.progressPercentText)
        progressStageText = findViewById(R.id.progressStageText)
        progressTimerText = findViewById(R.id.progressTimerText)
        masterSwitch = findViewById(R.id.masterSwitch)
        batteryStatusText = findViewById(R.id.batteryStatusText)
        phoneInput = findViewById(R.id.phoneInput)
        pairingCodeText = findViewById(R.id.pairingCodeText)
        pairingTimerText = findViewById(R.id.pairingTimerText)
        apiStatusBadge = findViewById(R.id.apiStatusBadge)
        geminiKey1Input = findViewById(R.id.geminiKey1Input)
        geminiKey2Input = findViewById(R.id.geminiKey2Input)
        geminiKey3Input = findViewById(R.id.geminiKey3Input)
        geminiKey4Input = findViewById(R.id.geminiKey4Input)
        openRouterKeyInput = findViewById(R.id.openRouterKeyInput)
        geminiModelSpinner = findViewById(R.id.geminiModelSpinner)
        toneSpinner = findViewById(R.id.toneSpinner)
        groupModeSpinner = findViewById(R.id.groupModeSpinner)
        ownerNameInput = findViewById(R.id.ownerNameInput)
        ownerBioInput = findViewById(R.id.ownerBioInput)
        ownerBoundariesInput = findViewById(R.id.ownerBoundariesInput)
        dailyLimitInput = findViewById(R.id.dailyLimitInput)
        dmCooldownSecInput = findViewById(R.id.dmCooldownSecInput)
        switchOwnerPause = findViewById(R.id.switchOwnerPause)
        takeoverPauseMinInput = findViewById(R.id.takeoverPauseMinInput)
        switchAutoReply = findViewById(R.id.switchAutoReply)
        switchGroupAi = findViewById(R.id.switchGroupAi)
        switchReactions = findViewById(R.id.switchReactions)
        switchStoryAuto = findViewById(R.id.switchStoryAuto)
        switchAntiLink = findViewById(R.id.switchAntiLink)
        switchAntiSticker = findViewById(R.id.switchAntiSticker)
        switchHumanTyping = findViewById(R.id.switchHumanTyping)
        switchSelfChat = findViewById(R.id.switchSelfChat)
        currentVersionText = findViewById(R.id.currentVersionText)
        githubRepoInput = findViewById(R.id.githubRepoInput)
        speechStatusBadge = findViewById(R.id.speechStatusBadge)
        speechDownloadProgressBar = findViewById(R.id.speechDownloadProgressBar)
        speechDownloadStageText = findViewById(R.id.speechDownloadStageText)
        btnCheckSpeechEngine = findViewById(R.id.btnCheckSpeechEngine)
        btnDownloadBnSpeech = findViewById(R.id.btnDownloadBnSpeech)
        btnDownloadEnSpeech = findViewById(R.id.btnDownloadEnSpeech)
        btnOpenGoogleSpeechStore = findViewById(R.id.btnOpenGoogleSpeechStore)
        btnOpenOfflineSpeechSettings = findViewById(R.id.btnOpenOfflineSpeechSettings)
        skillImportStatusText = findViewById(R.id.skillImportStatusText)
        skillRepoUrlInput = findViewById(R.id.skillRepoUrlInput)
        btnImportRepoSkills = findViewById(R.id.btnImportRepoSkills)
        btnImportZipFile = findViewById(R.id.btnImportZipFile)
        btnViewAbsorbedSkills = findViewById(R.id.btnViewAbsorbedSkills)
        switchZeroToken = findViewById(R.id.switchZeroToken)
        switchSkillsEnabled = findViewById(R.id.switchSkillsEnabled)
        switchVoiceRead = findViewById(R.id.switchVoiceRead)
        switchVoiceReply = findViewById(R.id.switchVoiceReply)
        voiceSampleBadge = findViewById(R.id.voiceSampleBadge)
        btnImportVoiceSample = findViewById(R.id.btnImportVoiceSample)
        btnPreviewVoiceTts = findViewById(R.id.btnPreviewVoiceTts)
        customSttUrlInput = findViewById(R.id.customSttUrlInput)
        voiceCloneUrlInput = findViewById(R.id.voiceCloneUrlInput)
        voiceCloneKeyInput = findViewById(R.id.voiceCloneKeyInput)
        voiceCloneIdInput = findViewById(R.id.voiceCloneIdInput)
        selfChatBridgeStatusText = findViewById(R.id.selfChatBridgeStatusText)
        switchMirrorWaSelfChat = findViewById(R.id.switchMirrorWaSelfChat)
        switchSmartHybridAgent = findViewById(R.id.switchSmartHybridAgent)
        selfChatCommandInput = findViewById(R.id.selfChatCommandInput)
        btnRunSelfChatCmd = findViewById(R.id.btnRunSelfChatCmd)
        btnQuickStatus = findViewById(R.id.btnQuickStatus)
        btnQuickZeroToken = findViewById(R.id.btnQuickZeroToken)
        btnQuickAntiLink = findViewById(R.id.btnQuickAntiLink)
        btnQuickClearPause = findViewById(R.id.btnQuickClearPause)
        btnQuickContacts = findViewById(R.id.btnQuickContacts)
        btnQuickSpeech = findViewById(R.id.btnQuickSpeech)
        selfChatOutputText = findViewById(R.id.selfChatOutputText)
        agentMemoryStatsText = findViewById(R.id.agentMemoryStatsText)
        btnQuickRules = findViewById(R.id.btnQuickRules)
        btnQuickSchedules = findViewById(R.id.btnQuickSchedules)
        btnQuickVault = findViewById(R.id.btnQuickVault)
        btnRefreshDbStats = findViewById(R.id.btnRefreshDbStats)
        logText = findViewById(R.id.logText)
    }

    private fun selectTab(tabIndex: Int) {
        activeTabIndex = tabIndex.coerceIn(0, 3)
        val sections = listOf(tabSectionConnect, tabSectionDownload, tabSectionSelfChat, tabSectionLogs)
        val tabs = listOf(btnTabConnect, btnTabDownload, btnTabSelfChat, btnTabLogs)
        for (i in sections.indices) {
            sections[i].visibility = if (i == activeTabIndex) View.VISIBLE else View.GONE
            tabs[i].setBackgroundResource(
                if (i == activeTabIndex) R.drawable.bg_3d_btn_primary else R.drawable.bg_3d_btn_secondary
            )
        }
        if (activeTabIndex == 1) {
            refreshSpeechEngineStatus(showToast = false)
        } else if (activeTabIndex == 2) {
            updateSelfChatBridgeHeader(store.loadSettings())
        }
    }

    private fun updateSelfChatBridgeHeader(s: BotSettings) {
        val selfJid = try { Wabridge.getSelfJID() } catch (_: Exception) { "" }
        val connected = try { Wabridge.isConnected() } catch (_: Exception) { false }
        selfChatBridgeStatusText.text = buildString {
            append("Copilot: ${if (s.selfChatEnabled) "ON ✅" else "OFF ⚠️"}")
            append(" · WA Socket: ${if (connected && selfJid.isNotBlank()) "Connected (${selfJid.substringBefore('@')})" else "Standby"}")
        }
    }

    private fun refreshSpeechEngineStatus(showToast: Boolean) {
        speechDownloadStageText.text = "Inspecting Google Speech Services & offline language packs..."
        VoiceEngine.inspectGoogleSpeechServices(this, store) { st ->
            runOnUiThread {
                val bnOk = st.banglaOfflineReady || st.banglaHybridReady
                speechStatusBadge.text = st.summaryText
                speechDownloadProgressBar.progress = when {
                    bnOk && st.englishOfflineReady -> 100
                    bnOk || st.englishOfflineReady -> 70
                    st.googleTtsInstalled || st.sysIntelInstalled -> 40
                    else -> 0
                }
                speechDownloadStageText.text = buildString {
                    append(
                        when {
                            st.banglaOfflineReady -> "bn-BD Offline Ready ✅"
                            st.banglaHybridReady -> "bn-BD Hybrid Ready ✅"
                            else -> "bn-BD Missing"
                        }
                    )
                    append(" | ")
                    append(if (st.englishOfflineReady) "en-US Ready ✅" else "en-US Missing")
                    if (st.installedOfflineLanguages.isNotEmpty()) {
                        append(" · Installed: ${st.installedOfflineLanguages.take(6).joinToString(", ")}")
                    }
                }
                if (showToast) {
                    Toast.makeText(this, st.summaryText, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun triggerOfflineSpeechDownload(localeTag: String) {
        speechDownloadProgressBar.progress = 10
        speechDownloadStageText.text = "Connecting Google Speech Services for $localeTag..."
        VoiceEngine.downloadOfflineSpeechPack(
            context = this,
            localeTag = localeTag,
            store = store,
            onProgress = { pct, msg ->
                runOnUiThread {
                    speechDownloadProgressBar.progress = pct.coerceIn(0, 100)
                    speechDownloadStageText.text = msg
                    onProgressUpdate("speech_dl", pct, 0, msg)
                }
            },
            onDone = { ok, msg ->
                runOnUiThread {
                    speechDownloadProgressBar.progress = if (ok) 100 else 0
                    speechDownloadStageText.text = msg
                    WhatsAppBotService.appendLog(msg)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    refreshSpeechEngineStatus(showToast = false)
                }
            }
        )
    }

    private fun executeSelfChatCommandFromApp(rawCmd: String) {
        val clean = rawCmd.trim()
        if (clean.isEmpty()) {
            Toast.makeText(this, "Enter a command first.", Toast.LENGTH_SHORT).show()
            return
        }
        onProgressUpdate("self_chat", 25, 2, "Executing command via SelfChatCopilot...")
        ioExecutor.execute {
            val reply = SelfChatCopilot.handleCommand(
                rawText = clean,
                store = store,
                statusLabel = WhatsAppBotService.currentStatus,
                contextChatJid = "",
                contextGroupName = "",
                context = this@MainActivity
            ) { _ ->
                WhatsAppBotService.notifySettingsChanged()
            }
            var mirroredNote = ""
            if (switchMirrorWaSelfChat.isChecked) {
                try {
                    val selfJid = Wabridge.getSelfJID()
                    if (Wabridge.isConnected() && selfJid.isNotBlank()) {
                        val waText = "📱 *[App -> Self-Chat Sync]*\n> _${clean}_\n\n$reply"
                        Wabridge.sendText(selfJid, waText, "", "", "", "")
                        mirroredNote = "\n\n✅ Synced & sent to WhatsApp Self-Chat (${selfJid.substringBefore('@')})."
                    } else {
                        mirroredNote = "\n\nℹ️ Executed in App DB & Bot Service (WhatsApp socket offline; will auto-apply once online)."
                    }
                } catch (e: Exception) {
                    mirroredNote = "\n\n⚠️ Executed in App, WA mirror note: ${e.message}"
                }
            }
            WhatsAppBotService.appendLog("App Console Command: ${clean.take(50)}")
            runOnUiThread {
                loadUiFromStore()
                selfChatOutputText.text = "$reply$mirroredNote"
                onProgressUpdate("self_chat", 100, 0, "Self-Chat command synced")
            }
        }
    }

    private fun refreshBatteryStatus() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(packageName) == true
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val bgDataRestricted = cm?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val exactAlarmOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am?.canScheduleExactAlarms() == true else true
        batteryStatusText.text = buildString {
            append(if (ignoringBattery) "Battery ✅" else "Battery ⚠️")
            append(" | ")
            append(if (!bgDataRestricted) "BgData ✅" else "BgData ⚠️")
            append(" | ")
            append(if (exactAlarmOk) "ExactAlarm ✅" else "ExactAlarm ⚠️")
            append(" | Anti-Freeze Active")
        }
    }

    private fun promptBatteryOptimizationExemption() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm?.isIgnoringBatteryOptimizations(packageName) == true) {
            Toast.makeText(this, "24/7 Battery Unrestricted is already granted!", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun isTranssionDevice(): Boolean {
        val id = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return id.contains("infinix") || id.contains("tecno") || id.contains("itel")
    }

    private fun launchTranssionAutoStartOrPhoneMaster(): Boolean {
        try {
            val autoStart = Intent().apply {
                component = ComponentName(
                    "com.transsion.phonemaster",
                    "com.cyin.himgr.autostart.AutoStartActivity"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(autoStart)
            Toast.makeText(this, "Auto-start থেকে WaNexus ON করে দিন", Toast.LENGTH_LONG).show()
            return true
        } catch (_: Exception) {
        }
        try {
            val phoneMaster = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setPackage("com.transsion.phonemaster")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(phoneMaster)
            Toast.makeText(this, "Phone Master -> App management / Auto-start থেকে WaNexus ON করুন", Toast.LENGTH_LONG).show()
            return true
        } catch (_: Exception) {
        }
        return false
    }

    private fun openOemAutostartOrAppInfo() {
        if (isTranssionDevice() && launchTranssionAutoStartOrPhoneMaster()) {
            return
        }
        val candidates = listOf(
            Intent().setComponent(ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity")),
            Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startupapp.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerControlActivity")),
            Intent().setComponent(ComponentName("com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerConsumptionActivity"))
        )
        for (i in candidates) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
                Toast.makeText(this, "Turn ON Auto-Launch & Allow Background Activity for WaNexus", Toast.LENGTH_LONG).show()
                return
            } catch (_: Exception) {
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Open Battery usage -> Unrestricted + Phone Master Auto-start ON", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {}
    }

    private fun openUnrestrictedDataAndShowChecklist() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS,
                        Uri.parse("package:$packageName")
                    )
                )
                return
            } catch (_: Exception) {}
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            if (am != null && !am.canScheduleExactAlarms()) {
                try {
                    startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                    Toast.makeText(this, "Allow Alarms & Reminders so 24/7 watchdog wakes reliably!", Toast.LENGTH_LONG).show()
                    return
                } catch (_: Exception) {}
            }
        }
        val builder = AlertDialog.Builder(this)
            .setTitle("24/7 Background Checklist (XOS / ColorOS)")
            .setMessage(
                "ব্যাকগ্রাউন্ড সকেট ১০০% অবিচ্ছিন্ন রাখতে নিচের ৩টি বিষয় নিশ্চিত করুন:\n\n" +
                    "1. Infinix XOS (Phone Master): Phone Master -> App management / Auto-start থেকে WaNexus ON করুন এবং App Info -> App battery usage -> Unrestricted দিন।\n" +
                    "2. App Info -> Mobile data & Wi-Fi -> Background data ON রাখুন।\n" +
                    "3. Recent Apps (মিনিমাইজ স্ক্রিন)-এ WaNexus কার্ডের মেনু থেকে 'Lock' করে দিন।"
            )
            .setPositiveButton("Open App Info") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                } catch (_: Exception) {}
            }
            .setNegativeButton("OK", null)
        if (isTranssionDevice()) {
            builder.setNeutralButton("Phone Master") { _, _ ->
                if (!launchTranssionAutoStartOrPhoneMaster()) {
                    try {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                    } catch (_: Exception) {}
                }
            }
        }
        builder.show()
    }

    private fun setupKeyboardSafeInsets() {
        val basePadH = (14 * resources.displayMetrics.density).toInt()
        val basePadTop = (14 * resources.displayMetrics.density).toInt()
        val basePadBottom = (28 * resources.displayMetrics.density).toInt()

        rootScrollView.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sys = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                val bottomPad = maxOf(sys.bottom, ime.bottom) + basePadBottom
                view.setPadding(sys.left, sys.top, sys.right, bottomPad)
                currentFocus?.let { focused ->
                    if (ime.bottom > 0) {
                        view.postDelayed({ ensureViewVisible(focused) }, 80L)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val bottomInset = insets.systemWindowInsetBottom
                @Suppress("DEPRECATION")
                val topInset = insets.systemWindowInsetTop
                view.setPadding(0, topInset, 0, bottomInset + basePadBottom)
            }
            rootContainer.setPadding(basePadH, basePadTop, basePadH, basePadBottom)
            insets
        }
        rootScrollView.requestApplyInsets()

        val allInputs = listOf(
            phoneInput, geminiKey1Input, geminiKey2Input, geminiKey3Input, geminiKey4Input,
            openRouterKeyInput, ownerNameInput, ownerBioInput, ownerBoundariesInput,
            dailyLimitInput, dmCooldownSecInput, takeoverPauseMinInput, githubRepoInput,
            skillRepoUrlInput, customSttUrlInput, voiceCloneUrlInput, voiceCloneKeyInput,
            voiceCloneIdInput, selfChatCommandInput
        )
        val focusScroll = View.OnFocusChangeListener { focused, hasFocus ->
            if (hasFocus) {
                rootScrollView.postDelayed({ ensureViewVisible(focused) }, 260L)
            }
        }
        for (input in allInputs) {
            input.onFocusChangeListener = focusScroll
        }
    }

    private fun ensureViewVisible(target: View) {
        if (!target.isAttachedToWindow) return
        try {
            val rect = android.graphics.Rect()
            target.getDrawingRect(rect)
            rootScrollView.offsetDescendantRectToMyCoords(target, rect)
            val extra = (90 * resources.displayMetrics.density).toInt()
            val scrollTargetY = (rect.top - extra).coerceAtLeast(0)
            rootScrollView.smoothScrollTo(0, scrollTargetY)
        } catch (_: Exception) {
        }
    }

    private fun setupSpinners() {
        geminiModelSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, modelOptions).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        toneSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, toneOptions).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        groupModeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, groupModeOptions).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
    }

    private fun loadUiFromStore() {
        isBindingUi = true
        val s = store.loadSettings()
        masterSwitch.isChecked = s.masterEnabled
        phoneInput.setText(s.phoneNumber)
        geminiKey1Input.setText(s.geminiKey1)
        geminiKey2Input.setText(s.geminiKey2)
        geminiKey3Input.setText(s.geminiKey3)
        geminiKey4Input.setText(s.geminiKey4)
        openRouterKeyInput.setText(s.openRouterKey)
        updateApiBadge(s)

        geminiModelSpinner.setSelection(modelOptions.indexOf(s.geminiModel).coerceAtLeast(0))
        toneSpinner.setSelection(toneOptions.indexOf(s.assistantTone).coerceAtLeast(0))
        groupModeSpinner.setSelection(groupModeOptions.indexOf(s.groupAiMode).coerceAtLeast(0))
        ownerNameInput.setText(s.ownerName)
        ownerBioInput.setText(s.ownerBio)
        ownerBoundariesInput.setText(s.ownerBoundaries)
        dailyLimitInput.setText(s.dailyLimit.toString())
        dmCooldownSecInput.setText(s.dmCooldownSec.toString())
        switchOwnerPause.isChecked = s.ownerTakeoverEnabled
        takeoverPauseMinInput.setText(s.takeoverPauseMin.toString())
        takeoverPauseMinInput.isEnabled = s.ownerTakeoverEnabled
        switchAutoReply.isChecked = s.autoReplyEnabled
        switchGroupAi.isChecked = s.groupAiEnabled
        switchReactions.isChecked = s.reactionsEnabled
        switchStoryAuto.isChecked = s.storyAutoEnabled
        switchAntiLink.isChecked = s.antiLinkEnabled
        switchAntiSticker.isChecked = s.antiStickerEnabled
        switchHumanTyping.isChecked = s.humanTypingEnabled
        switchSelfChat.isChecked = s.selfChatEnabled
        githubRepoInput.setText(s.githubRepo)

        skillRepoUrlInput.setText(s.skillRepoUrl)
        switchZeroToken.isChecked = s.zeroTokenMode
        switchSmartHybridAgent.isChecked = s.smartHybridAgent
        switchSkillsEnabled.isChecked = s.skillsEnabled
        switchVoiceRead.isChecked = s.voiceReadEnabled
        switchVoiceReply.isChecked = s.voiceReplyEnabled
        customSttUrlInput.setText(s.customSttUrl)
        voiceCloneUrlInput.setText(s.voiceCloneApiUrl)
        voiceCloneKeyInput.setText(s.voiceCloneApiKey)
        voiceCloneIdInput.setText(s.voiceCloneVoiceId)
        voiceSampleBadge.text = if (s.voiceSampleName.isNotBlank()) {
            "Owner Voice Sample: ${s.voiceSampleName}"
        } else {
            "Owner Voice Sample: Not imported"
        }
        val dbStats = store.getDbStats()
        skillImportStatusText.text = "Skills: ${dbStats.enabledSkillCount}/${dbStats.skillCount} active | Dialect: ${dbStats.dialectCount} | Chat DB: ${dbStats.totalArchiveTurns}"
        agentMemoryStatsText.text = "Rules: ${dbStats.instructionCount} | Custom Settings: ${dbStats.customSettingCount} | Pending Schedules: ${dbStats.pendingScheduleCount} | Vault Files: ${dbStats.vaultItemCount} | Archive Turns: ${dbStats.totalArchiveTurns}"
        speechStatusBadge.text = store.getSpeechConnectionSummary()
        updateSelfChatBridgeHeader(s)

        val (vCode, vName) = UpdateHelper.getInstalledVersionInfo(this)
        currentVersionText.text = "Installed: v$vName (build $vCode)"
        isBindingUi = false
    }

    private fun updateApiBadge(s: BotSettings) {
        val count = listOf(s.geminiKey1, s.geminiKey2, s.geminiKey3, s.geminiKey4).count { it.isNotBlank() }
        val orTag = if (s.openRouterKey.isNotBlank()) " + OpenRouter Backup" else ""
        apiStatusBadge.text = when {
            s.zeroTokenMode && s.smartHybridAgent -> "🧠 Smart Hybrid Mode Active (0-Token Simple · Auto-API Complex: $count Key(s)$orTag)"
            s.zeroTokenMode -> "⚡ 100% Zero-Token Offline Engine Active (0 API Tokens Used)"
            count > 0 -> "Active AI Keys: $count Gemini Slot(s)$orTag"
            else -> "AI Engine: Offline Smart Mode Active (Add Gemini Key for Full AI)"
        }
    }

    private fun saveUiToStore(): BotSettings {
        val prev = store.loadSettings()
        val updated = prev.copy(
            masterEnabled = masterSwitch.isChecked,
            phoneNumber = phoneInput.text.toString().trim(),
            geminiKey1 = geminiKey1Input.text.toString().trim(),
            geminiKey2 = geminiKey2Input.text.toString().trim(),
            geminiKey3 = geminiKey3Input.text.toString().trim(),
            geminiKey4 = geminiKey4Input.text.toString().trim(),
            openRouterKey = openRouterKeyInput.text.toString().trim(),
            geminiModel = modelOptions[geminiModelSpinner.selectedItemPosition.coerceIn(0, modelOptions.lastIndex)],
            assistantTone = toneOptions[toneSpinner.selectedItemPosition.coerceIn(0, toneOptions.lastIndex)],
            groupAiMode = groupModeOptions[groupModeSpinner.selectedItemPosition.coerceIn(0, groupModeOptions.lastIndex)],
            ownerName = ownerNameInput.text.toString().trim().ifEmpty { "Sir" },
            ownerBio = ownerBioInput.text.toString().trim(),
            ownerBoundaries = ownerBoundariesInput.text.toString().trim(),
            dailyLimit = dailyLimitInput.text.toString().toIntOrNull()?.coerceIn(5, 2000) ?: 120,
            dmCooldownSec = dmCooldownSecInput.text.toString().toIntOrNull()?.coerceIn(0, 120) ?: 4,
            ownerTakeoverEnabled = switchOwnerPause.isChecked,
            takeoverPauseMin = takeoverPauseMinInput.text.toString().toIntOrNull()?.coerceIn(1, 1440) ?: 30,
            autoReplyEnabled = switchAutoReply.isChecked,
            groupAiEnabled = switchGroupAi.isChecked,
            reactionsEnabled = switchReactions.isChecked,
            storyAutoEnabled = switchStoryAuto.isChecked,
            antiLinkEnabled = switchAntiLink.isChecked,
            antiStickerEnabled = switchAntiSticker.isChecked,
            humanTypingEnabled = switchHumanTyping.isChecked,
            selfChatEnabled = switchSelfChat.isChecked,
            githubRepo = githubRepoInput.text.toString().trim().ifEmpty { "ifxnoteedge81-spec/AURA-Assistant" },
            zeroTokenMode = switchZeroToken.isChecked,
            smartHybridAgent = switchSmartHybridAgent.isChecked,
            skillsEnabled = switchSkillsEnabled.isChecked,
            skillRepoUrl = skillRepoUrlInput.text.toString().trim(),
            voiceReadEnabled = switchVoiceRead.isChecked,
            voiceReplyEnabled = switchVoiceReply.isChecked,
            customSttUrl = customSttUrlInput.text.toString().trim(),
            voiceCloneApiUrl = voiceCloneUrlInput.text.toString().trim(),
            voiceCloneApiKey = voiceCloneKeyInput.text.toString().trim(),
            voiceCloneVoiceId = voiceCloneIdInput.text.toString().trim()
        )
        store.saveSettings(updated)
        updateApiBadge(updated)
        return updated
    }

    private fun wireActions() {
        btnTabConnect.setOnClickListener { selectTab(0) }
        btnTabDownload.setOnClickListener { selectTab(1) }
        btnTabSelfChat.setOnClickListener { selectTab(2) }
        btnTabLogs.setOnClickListener { selectTab(3) }

        btnCheckSpeechEngine.setOnClickListener { refreshSpeechEngineStatus(showToast = true) }
        btnDownloadBnSpeech.setOnClickListener { triggerOfflineSpeechDownload("bn-BD") }
        btnDownloadEnSpeech.setOnClickListener { triggerOfflineSpeechDownload("en-US") }
        btnOpenGoogleSpeechStore.setOnClickListener {
            val msg = VoiceEngine.openGoogleSpeechPlayStoreOrSettings(this)
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
        btnOpenOfflineSpeechSettings.setOnClickListener {
            val msg = VoiceEngine.openOfflineSpeechPackSettings(this)
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }

        btnRunSelfChatCmd.setOnClickListener {
            executeSelfChatCommandFromApp(selfChatCommandInput.text.toString())
        }
        btnQuickStatus.setOnClickListener { executeSelfChatCommandFromApp("status") }
        btnQuickZeroToken.setOnClickListener { executeSelfChatCommandFromApp(".zerotoken on") }
        btnQuickAntiLink.setOnClickListener { executeSelfChatCommandFromApp("antilink delete on") }
        btnQuickClearPause.setOnClickListener { executeSelfChatCommandFromApp("clearpause") }
        btnQuickContacts.setOnClickListener { executeSelfChatCommandFromApp("contacts") }
        btnQuickSpeech.setOnClickListener { executeSelfChatCommandFromApp("speech") }
        btnQuickRules.setOnClickListener { executeSelfChatCommandFromApp("instructions") }
        btnQuickSchedules.setOnClickListener { executeSelfChatCommandFromApp("schedules") }
        btnQuickVault.setOnClickListener { executeSelfChatCommandFromApp("vault") }

        btnRefreshDbStats.setOnClickListener {
            loadUiFromStore()
            refreshSpeechEngineStatus(showToast = false)
            logText.text = WhatsAppBotService.getLogsSnapshot()
            Toast.makeText(this, "Logs & Engine DB refreshed.", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnBatteryExempt).setOnClickListener {
            promptBatteryOptimizationExemption()
        }

        findViewById<Button>(R.id.btnAppAutostart).setOnClickListener {
            openOemAutostartOrAppInfo()
        }

        findViewById<Button>(R.id.btnUnrestrictedData).setOnClickListener {
            openUnrestrictedDataAndShowChecklist()
        }

        findViewById<Button>(R.id.btnSaveConfig).setOnClickListener {
            saveUiToStore()
            onProgressUpdate("saved", 100, 0, "All settings saved locally")
            Toast.makeText(this, "All settings saved locally.", Toast.LENGTH_SHORT).show()
        }

        val immediateSwitches = listOf(
            masterSwitch, switchAutoReply, switchGroupAi, switchReactions,
            switchStoryAuto, switchAntiLink, switchAntiSticker, switchHumanTyping,
            switchSelfChat, switchOwnerPause, switchZeroToken, switchSmartHybridAgent,
            switchSkillsEnabled, switchVoiceRead, switchVoiceReply
        )
        for (sw in immediateSwitches) {
            sw.setOnCheckedChangeListener { _, isChecked ->
                if (isBindingUi) return@setOnCheckedChangeListener
                takeoverPauseMinInput.isEnabled = switchOwnerPause.isChecked
                val updated = saveUiToStore()
                if (sw.id == R.id.switchOwnerPause && !isChecked) {
                    val cleared = store.clearAllTakeovers()
                    WhatsAppBotService.appendLog("Owner Auto-Pause OFF ($cleared active pause(s) cleared).")
                } else if (sw.id == R.id.masterSwitch) {
                    WhatsAppBotService.appendLog(if (updated.masterEnabled) "Master Bot enabled." else "Master Bot paused (OFF).")
                } else {
                    WhatsAppBotService.appendLog("Switch updated & saved automatically.")
                }
            }
        }

        findViewById<Button>(R.id.btnClearTakeovers).setOnClickListener {
            val count = store.clearAllTakeovers()
            WhatsAppBotService.appendLog("Resumed $count paused chat(s) immediately.")
            Toast.makeText(this, "Resumed $count paused chat(s).", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnStartService).setOnClickListener {
            saveUiToStore()
            onProgressUpdate("connecting", 20, 6, "Starting 24/7 WhatsApp background engine...")
            val intent = Intent(this, WhatsAppBotService::class.java).setAction(WhatsAppBotService.ACTION_START)
            startForegroundService(intent)
        }

        findViewById<Button>(R.id.btnRequestPairing).setOnClickListener {
            val s = saveUiToStore()
            if (s.phoneNumber.filter { it.isDigit() }.length < 10) {
                Toast.makeText(this, "Enter phone with country code first (e.g. 88017...)", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            pairingCountdown?.cancel()
            lastCountdownCode = null
            pairingTimerText.text = "Initializing handshake (ETA ~5–12s)..."
            onProgressUpdate("pairing", 15, 10, "Starting WhatsApp pairing handshake...")
            val intent = Intent(this, WhatsAppBotService::class.java).apply {
                action = WhatsAppBotService.ACTION_PAIR
                putExtra(WhatsAppBotService.EXTRA_PHONE, s.phoneNumber)
            }
            startForegroundService(intent)
        }

        findViewById<Button>(R.id.btnResetSession).setOnClickListener {
            pairingCountdown?.cancel()
            lastCountdownCode = null
            pairingTimerText.text = "Session reset. Tap 'Get Code' to pair cleanly."
            val intent = Intent(this, WhatsAppBotService::class.java).setAction(WhatsAppBotService.ACTION_RESET_SESSION)
            startForegroundService(intent)
        }

        findViewById<Button>(R.id.btnStopService).setOnClickListener {
            pairingCountdown?.cancel()
            lastCountdownCode = null
            val intent = Intent(this, WhatsAppBotService::class.java).setAction(WhatsAppBotService.ACTION_STOP)
            startService(intent)
        }

        findViewById<Button>(R.id.btnLogoutWa).setOnClickListener {
            pairingCountdown?.cancel()
            lastCountdownCode = null
            val intent = Intent(this, WhatsAppBotService::class.java).setAction(WhatsAppBotService.ACTION_LOGOUT)
            startForegroundService(intent)
        }

        findViewById<Button>(R.id.btnTestApiKeys).setOnClickListener {
            val s = saveUiToStore()
            val keys = store.getGeminiKeys()
            onProgressUpdate("api_test", 10, 4, "Checking configured API keys...")
            ioExecutor.execute {
                val report = AiBrainEngine.testApiKeys(keys, s.openRouterKey, s.geminiModel) { pct, eta, detail ->
                    runOnUiThread { onProgressUpdate("api_test", pct, eta, detail) }
                }
                WhatsAppBotService.appendLog("API Test -> $report")
                runOnUiThread {
                    apiStatusBadge.text = report
                    Toast.makeText(this, report, Toast.LENGTH_LONG).show()
                }
            }
        }

        findViewById<Button>(R.id.btnCheckUpdate).setOnClickListener {
            runApkUpdate(forceDownload = false)
        }

        findViewById<Button>(R.id.btnForceUpdate).setOnClickListener {
            runApkUpdate(forceDownload = true)
        }

        findViewById<Button>(R.id.btnBrowserDownload).setOnClickListener {
            val s = saveUiToStore()
            if (s.githubRepo.isBlank() || !s.githubRepo.contains('/')) {
                Toast.makeText(this, "Enter GitHub repo (owner/repo) first.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            UpdateHelper.openDownloadInBrowser(this, s.githubRepo)
        }

        btnImportRepoSkills.setOnClickListener {
            val s = saveUiToStore()
            val target = s.skillRepoUrl
            if (target.isBlank()) {
                Toast.makeText(this, "Enter a GitHub repo/URL or .zip link first.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            onProgressUpdate("skill_import", 8, 10, "Streaming skills (0-token) from $target...")
            ioExecutor.execute {
                val res = SkillAndBackupImporter.importFromUrlOrRepo(target, store) { pct, eta, detail ->
                    runOnUiThread { onProgressUpdate("skill_import", pct, eta, detail) }
                }
                WhatsAppBotService.appendLog(res.message)
                runOnUiThread {
                    loadUiFromStore()
                    Toast.makeText(this, res.message, Toast.LENGTH_LONG).show()
                    AlertDialog.Builder(this)
                        .setTitle(if (res.success) "Streaming Skill Import Done" else "Import Failed")
                        .setMessage(res.message)
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }

        btnImportZipFile.setOnClickListener {
            saveUiToStore()
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            try {
                startActivityForResult(picker, REQ_PICK_ZIP_OR_BACKUP)
            } catch (_: Exception) {
                Toast.makeText(this, "No file manager available to pick ZIP/.env/JSON.", Toast.LENGTH_LONG).show()
            }
        }

        btnViewAbsorbedSkills.setOnClickListener {
            val stats = store.getDbStats()
            val skills = store.getAllSkills(25)
            val imports = store.getRecentImports(6)
            val msg = buildString {
                append("SQLite Knowledge DB:\n")
                append("• Active Skills: ${stats.enabledSkillCount} / ${stats.skillCount}\n")
                append("• Dialect Dictionary: ${stats.dialectCount} entries\n")
                append("• Stored Chat Turns: ${stats.totalArchiveTurns}\n\n")
                append("--- Absorbed Skills (Top ${skills.size}) ---\n")
                if (skills.isEmpty()) {
                    append("No skills yet.\n")
                } else {
                    for ((idx, sk) in skills.withIndex()) {
                        val mark = if (sk.enabled) "ON" else "OFF"
                        append("${idx + 1}. [$mark][${sk.category}] ${sk.skillName} (${sk.sourceLabel})\n")
                    }
                }
                if (imports.isNotEmpty()) {
                    append("\n--- Recent Imports ---\n")
                    for (imp in imports) {
                        append("• ${imp.sourceLabel}: ${imp.skillsAdded} skills, ${imp.keysFound} keys, ${imp.memoriesAdded} chats\n")
                    }
                }
            }
            AlertDialog.Builder(this)
                .setTitle("Absorbed Skills & Backups (0-Token DB)")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show()
        }

        btnImportVoiceSample.setOnClickListener {
            saveUiToStore()
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "audio/*"
            }
            try {
                startActivityForResult(picker, REQ_PICK_VOICE_SAMPLE)
            } catch (_: Exception) {
                Toast.makeText(this, "No audio picker found.", Toast.LENGTH_LONG).show()
            }
        }

        btnPreviewVoiceTts.setOnClickListener {
            VoiceEngine.speakLocalPreview(
                this,
                "হ্যালো, আমি ওয়াননেক্সাস ভয়েস রিডার, বাংলা ও আঞ্চলিক কথা বুঝতে প্রস্তুত।"
            )
            Toast.makeText(this, "Playing local Android TTS Bangla preview...", Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return

        if (requestCode == REQ_PICK_ZIP_OR_BACKUP) {
            onProgressUpdate("zip_import", 10, 6, "Streaming selected ZIP / .env / JSON backup...")
            ioExecutor.execute {
                val res = SkillAndBackupImporter.importFromLocalUri(this, uri, store) { pct, eta, detail ->
                    runOnUiThread { onProgressUpdate("zip_import", pct, eta, detail) }
                }
                WhatsAppBotService.appendLog(res.message)
                runOnUiThread {
                    loadUiFromStore()
                    Toast.makeText(this, res.message, Toast.LENGTH_LONG).show()
                    AlertDialog.Builder(this)
                        .setTitle(if (res.success) "Backup & Skills Absorbed" else "Import Failed")
                        .setMessage(res.message)
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        } else if (requestCode == REQ_PICK_VOICE_SAMPLE) {
            onProgressUpdate("voice_sample", 30, 2, "Importing owner voice sample...")
            ioExecutor.execute {
                val (ok, msg) = VoiceEngine.importVoiceSampleUri(this, uri, store)
                WhatsAppBotService.appendLog(msg)
                runOnUiThread {
                    onProgressUpdate("voice_sample", if (ok) 100 else 0, 0, msg)
                    loadUiFromStore()
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun runApkUpdate(forceDownload: Boolean) {
        val s = saveUiToStore()
        if (s.githubRepo.isBlank() || !s.githubRepo.contains('/')) {
            Toast.makeText(this, "Enter GitHub repo (username/repo) first.", Toast.LENGTH_LONG).show()
            return
        }
        onProgressUpdate("update", 10, 6, "Checking GitHub Release (${s.githubRepo})...")
        ioExecutor.execute {
            val res = UpdateHelper.checkGitHubRelease(this, s.githubRepo, forceDownload)
            WhatsAppBotService.appendLog(res.message)
            if (res.hasUpdate && res.apkDownloadUrl.isNotBlank()) {
                val installMsg = UpdateHelper.downloadAndPromptInstall(this, res.apkDownloadUrl) { pct, eta, detail ->
                    runOnUiThread { onProgressUpdate("update", pct, eta, detail) }
                }
                WhatsAppBotService.appendLog(installMsg)
                runOnUiThread { Toast.makeText(this, installMsg, Toast.LENGTH_LONG).show() }
            } else {
                runOnUiThread {
                    onProgressUpdate("update", 100, 0, res.message)
                    Toast.makeText(this, res.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun startPairingCodeCountdown() {
        pairingCountdown?.cancel()
        pairingCountdown = object : CountDownTimer(160_000L, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val sec = (millisUntilFinished / 1000L).toInt()
                pairingTimerText.text = "Enter code in WhatsApp now · Expires in ${sec}s"
                progressTimerText.text = "Expires: ${sec}s"
            }

            override fun onFinish() {
                pairingTimerText.text = "Code window expired. Tap 'Get Code' again."
                progressTimerText.text = "Expired"
            }
        }.start()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }
    }

    override fun onStatusUpdate(status: String, pairingCode: String) {
        runOnUiThread {
            val daily = store.getDailyReplyCount()
            val limit = store.loadSettings().dailyLimit
            statusText.text = "Status: $status | Daily Replies: $daily/$limit"

            val orbRes = when {
                status.contains("Connected", ignoreCase = true) -> {
                    pairingCountdown?.cancel()
                    lastCountdownCode = null
                    pairingTimerText.text = "WhatsApp Linked & Active!"
                    R.drawable.bg_3d_orb_on
                }
                status.contains("Pair", ignoreCase = true) || status.contains("Connecting", ignoreCase = true) -> R.drawable.bg_3d_orb_warn
                else -> R.drawable.bg_3d_orb_off
            }
            statusOrb.setBackgroundResource(orbRes)

            if (pairingCode.isNotBlank() && !status.contains("Connected", ignoreCase = true)) {
                pairingCodeText.text = "Code: $pairingCode\n(WhatsApp -> Linked Devices -> Link with phone number)"
                if (pairingCode != lastCountdownCode) {
                    lastCountdownCode = pairingCode
                    startPairingCodeCountdown()
                }
            } else {
                lastCountdownCode = null
                if (!status.contains("Connected", ignoreCase = true) && !status.contains("Pair", ignoreCase = true)) {
                    pairingCountdown?.cancel()
                }
                pairingCodeText.text = if (status.contains("Connected", ignoreCase = true)) {
                    "Linked & Connected Online"
                } else {
                    "Pairing Code will appear here"
                }
            }
        }
    }

    override fun onProgressUpdate(task: String, percent: Int, etaSec: Int, detail: String) {
        runOnUiThread {
            mainProgressBar.progress = percent.coerceIn(0, 100)
            progressPercentText.text = "${percent.coerceIn(0, 100)}%"
            progressStageText.text = detail
            if (task != "pairing_code") {
                progressTimerText.text = if (etaSec > 0) "ETA: ~${etaSec}s" else if (percent >= 100) "Done" else "Idle"
            }
        }
    }

    override fun onLogsUpdated(logsText: String) {
        runOnUiThread {
            logText.text = logsText
        }
    }

    override fun onSettingsChanged() {
        runOnUiThread {
            loadUiFromStore()
        }
    }
}
