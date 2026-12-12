package com.personal.utility

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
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

class MainActivity : Activity(), WhatsAppBotService.ServiceUiListener, PendingConfirmationListener {

    companion object {
        private const val REQ_CONTACTS_PERMISSION = 102
        private const val REQ_ALL_RUNTIME_PERMS = 103
        private const val REQ_RECORD_AUDIO_PERMISSION = 104
        private const val REQ_PICK_ZIP_OR_BACKUP = 301
        private const val REQ_PICK_VOICE_SAMPLE = 302
        private const val REQ_PICK_API_ENV_FILE = 303

        @Volatile
        private var activeRef: WeakReference<MainActivity>? = null

        @Volatile
        private var isActivityForeground: Boolean = false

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

        fun launchExternalIntent(intent: Intent): Boolean {
            val act = activeRef?.get() ?: return false
            if (!isActivityForeground || act.isFinishing || act.isDestroyed) return false
            act.runOnUiThread {
                try {
                    act.startActivity(intent)
                } catch (e: Exception) {
                    WhatsAppBotService.appendLog("External Intent launch failed: ${e.message}")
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

    private val editingSlots = mutableSetOf<String>()
    private var globalLayoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    private var lastImeBottomPx = 0

    private data class KeySlotUi(
        val slotId: String,
        val label: String,
        val input: EditText,
        val testBtn: Button,
        val enabledSwitch: Switch,
        val editBtn: Button,
        val delBtn: Button,
        val statusView: TextView
    )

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
    private lateinit var contactsPermissionStatusText: TextView
    private lateinit var btnAllowContactsPerm: Button
    private lateinit var btnAllowAllPerms: Button
    private lateinit var phoneInput: EditText
    private lateinit var pairingCodeText: TextView
    private lateinit var pairingTimerText: TextView
    private lateinit var apiStatusBadge: TextView
    private lateinit var apiTotalTokensBadge: TextView
    private lateinit var btnImportEnvFile: Button
    private lateinit var apiDiagnosticsText: TextView
    private lateinit var geminiKey1Input: EditText
    private lateinit var geminiKey2Input: EditText
    private lateinit var geminiKey3Input: EditText
    private lateinit var geminiKey4Input: EditText
    private lateinit var openRouterKeyInput: EditText
    private lateinit var btnTestGemini1: Button
    private lateinit var btnTestGemini2: Button
    private lateinit var btnTestGemini3: Button
    private lateinit var btnTestGemini4: Button
    private lateinit var btnTestOpenRouter: Button
    private lateinit var switchGemini1Enabled: Switch
    private lateinit var switchGemini2Enabled: Switch
    private lateinit var switchGemini3Enabled: Switch
    private lateinit var switchGemini4Enabled: Switch
    private lateinit var switchOpenRouterEnabled: Switch
    private lateinit var btnEditGemini1: Button
    private lateinit var btnEditGemini2: Button
    private lateinit var btnEditGemini3: Button
    private lateinit var btnEditGemini4: Button
    private lateinit var btnEditOpenRouter: Button
    private lateinit var btnRemoveGemini1: Button
    private lateinit var btnRemoveGemini2: Button
    private lateinit var btnRemoveGemini3: Button
    private lateinit var btnRemoveGemini4: Button
    private lateinit var btnRemoveOpenRouter: Button
    private lateinit var statusGemini1Text: TextView
    private lateinit var statusGemini2Text: TextView
    private lateinit var statusGemini3Text: TextView
    private lateinit var statusGemini4Text: TextView
    private lateinit var statusOpenRouterText: TextView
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
    private lateinit var switchStrictAdminMod: Switch
    private lateinit var switchHumanTyping: Switch
    private lateinit var switchSelfChat: Switch
    private lateinit var switchRealtimeRead: Switch
    private lateinit var switchRealtimeAlert: Switch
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
    private lateinit var btnQuickRealtime: Button
    private lateinit var btnQuickChannels: Button
    private lateinit var btnRefreshDbStats: Button
    private lateinit var logText: TextView

    private lateinit var hudVoiceStatusText: TextView
    private lateinit var hudVoiceTranscriptText: TextView
    private lateinit var btnHudVoiceMic: Button
    private lateinit var btnHudVoiceStop: Button
    private lateinit var switchHandsFreeVoice: Switch
    private lateinit var btnSelfChatVoiceMic: Button

    private var activeConfirmationDialog: AlertDialog? = null
    private var activeConfirmationId: String = ""
    private var activeDialogMicBtn: Button? = null
    private var activeDialogVoiceHint: TextView? = null
    private var isListeningVoice = false
    private var pendingVoiceAfterPermissionForDialog = false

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
        refreshPermissionStatus()
        refreshSpeechEngineStatus(showToast = false)
        if (store.loadSettings().serviceShouldRun && WhatsAppBotService.currentStatus == "Disconnected") {
            startForegroundService(Intent(this, WhatsAppBotService::class.java).setAction(WhatsAppBotService.ACTION_START))
        }
    }

    override fun onStart() {
        super.onStart()
        activeRef = WeakReference(this)
        WhatsAppBotService.addUiListener(this)
        BotConfigStore.registerPendingConfirmationListener(this)
        refreshBatteryStatus()
        refreshPermissionStatus()
        loadUiFromStore()
        refreshSpeechEngineStatus(showToast = false)
        store.getPendingConfirmation()?.let { showAgentConfirmationPopup(it) }
    }

    override fun onResume() {
        super.onResume()
        isActivityForeground = true
    }

    override fun onPause() {
        isActivityForeground = false
        super.onPause()
    }

    override fun onStop() {
        isActivityForeground = false
        BotConfigStore.unregisterPendingConfirmationListener(this)
        WhatsAppBotService.removeUiListener(this)
        super.onStop()
    }

    override fun onDestroy() {
        VoiceEngine.cancelLiveVoiceCommand()
        VoiceEngine.stopSpeaking()
        dismissConfirmationDialog()
        globalLayoutListener?.let { listener ->
            try {
                window.decorView.viewTreeObserver.removeOnGlobalLayoutListener(listener)
            } catch (_: Exception) {
            }
        }
        globalLayoutListener = null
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
        contactsPermissionStatusText = findViewById(R.id.contactsPermissionStatusText)
        btnAllowContactsPerm = findViewById(R.id.btnAllowContactsPerm)
        btnAllowAllPerms = findViewById(R.id.btnAllowAllPerms)
        phoneInput = findViewById(R.id.phoneInput)
        pairingCodeText = findViewById(R.id.pairingCodeText)
        pairingTimerText = findViewById(R.id.pairingTimerText)
        apiStatusBadge = findViewById(R.id.apiStatusBadge)
        apiTotalTokensBadge = findViewById(R.id.apiTotalTokensBadge)
        btnImportEnvFile = findViewById(R.id.btnImportEnvFile)
        apiDiagnosticsText = findViewById(R.id.apiDiagnosticsText)
        geminiKey1Input = findViewById(R.id.geminiKey1Input)
        geminiKey2Input = findViewById(R.id.geminiKey2Input)
        geminiKey3Input = findViewById(R.id.geminiKey3Input)
        geminiKey4Input = findViewById(R.id.geminiKey4Input)
        openRouterKeyInput = findViewById(R.id.openRouterKeyInput)
        btnTestGemini1 = findViewById(R.id.btnTestGemini1)
        btnTestGemini2 = findViewById(R.id.btnTestGemini2)
        btnTestGemini3 = findViewById(R.id.btnTestGemini3)
        btnTestGemini4 = findViewById(R.id.btnTestGemini4)
        btnTestOpenRouter = findViewById(R.id.btnTestOpenRouter)
        switchGemini1Enabled = findViewById(R.id.switchGemini1Enabled)
        switchGemini2Enabled = findViewById(R.id.switchGemini2Enabled)
        switchGemini3Enabled = findViewById(R.id.switchGemini3Enabled)
        switchGemini4Enabled = findViewById(R.id.switchGemini4Enabled)
        switchOpenRouterEnabled = findViewById(R.id.switchOpenRouterEnabled)
        btnEditGemini1 = findViewById(R.id.btnEditGemini1)
        btnEditGemini2 = findViewById(R.id.btnEditGemini2)
        btnEditGemini3 = findViewById(R.id.btnEditGemini3)
        btnEditGemini4 = findViewById(R.id.btnEditGemini4)
        btnEditOpenRouter = findViewById(R.id.btnEditOpenRouter)
        btnRemoveGemini1 = findViewById(R.id.btnRemoveGemini1)
        btnRemoveGemini2 = findViewById(R.id.btnRemoveGemini2)
        btnRemoveGemini3 = findViewById(R.id.btnRemoveGemini3)
        btnRemoveGemini4 = findViewById(R.id.btnRemoveGemini4)
        btnRemoveOpenRouter = findViewById(R.id.btnRemoveOpenRouter)
        statusGemini1Text = findViewById(R.id.statusGemini1Text)
        statusGemini2Text = findViewById(R.id.statusGemini2Text)
        statusGemini3Text = findViewById(R.id.statusGemini3Text)
        statusGemini4Text = findViewById(R.id.statusGemini4Text)
        statusOpenRouterText = findViewById(R.id.statusOpenRouterText)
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
        switchStrictAdminMod = findViewById(R.id.switchStrictAdminMod)
        switchHumanTyping = findViewById(R.id.switchHumanTyping)
        switchSelfChat = findViewById(R.id.switchSelfChat)
        switchRealtimeRead = findViewById(R.id.switchRealtimeRead)
        switchRealtimeAlert = findViewById(R.id.switchRealtimeAlert)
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
        btnQuickRealtime = findViewById(R.id.btnQuickRealtime)
        btnQuickChannels = findViewById(R.id.btnQuickChannels)
        btnRefreshDbStats = findViewById(R.id.btnRefreshDbStats)
        logText = findViewById(R.id.logText)
        hudVoiceStatusText = findViewById(R.id.hudVoiceStatusText)
        hudVoiceTranscriptText = findViewById(R.id.hudVoiceTranscriptText)
        btnHudVoiceMic = findViewById(R.id.btnHudVoiceMic)
        btnHudVoiceStop = findViewById(R.id.btnHudVoiceStop)
        switchHandsFreeVoice = findViewById(R.id.switchHandsFreeVoice)
        btnSelfChatVoiceMic = findViewById(R.id.btnSelfChatVoiceMic)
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

    private fun executeSelfChatCommandFromApp(rawCmd: String, source: String = "app_console") {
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
                context = this@MainActivity,
                source = source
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
            WhatsAppBotService.appendLog("App Console Command ($source): ${clean.take(50)}")
            val pendingAfter = store.getPendingConfirmation()
            val handsFree = store.loadSettings().handsFreeVoiceEnabled
            runOnUiThread {
                loadUiFromStore()
                selfChatOutputText.text = "$reply$mirroredNote"
                hudVoiceTranscriptText.text = reply.replace("*", "").replace("`", "").lines().firstOrNull { it.isNotBlank() }?.take(120)
                    ?: "সম্পন্ন হয়েছে।"
                onProgressUpdate("self_chat", 100, 0, "Self-Chat command synced")
                if (pendingAfter != null) {
                    showAgentConfirmationPopup(pendingAfter)
                } else if (source == "app_voice" && handsFree && reply.isNotBlank()) {
                    val spokenSummary = reply.lines().take(4).joinToString(". ").take(320)
                    hudVoiceStatusText.text = "🔊 এজেন্ট উত্তর বলছে..."
                    VoiceEngine.speakAsync(this@MainActivity, spokenSummary) {
                        hudVoiceStatusText.text = "🎙️ Futuristic Voice Agent · Ready (bn-BD / en-US)"
                    }
                }
            }
        }
    }

    private fun executeConfirmationDecision(choiceIndex: Int?, approve: Boolean) {
        VoiceEngine.stopSpeaking()
        VoiceEngine.cancelLiveVoiceCommand()
        resetVoiceMicVisuals()
        onProgressUpdate("confirm_exec", 35, 1, if (approve) "Executing confirmed action..." else "Cancelling action...")
        ioExecutor.execute {
            val reply = SelfChatCopilot.resolvePendingConfirmation(
                choiceIndex = choiceIndex,
                approve = approve,
                store = store,
                statusLabel = WhatsAppBotService.currentStatus,
                context = this@MainActivity
            ) { _ ->
                WhatsAppBotService.notifySettingsChanged()
            }
            if (switchMirrorWaSelfChat.isChecked) {
                try {
                    val selfJid = Wabridge.getSelfJID()
                    if (Wabridge.isConnected() && selfJid.isNotBlank()) {
                        Wabridge.sendText(selfJid, "📱 *[Agent Confirmation Result]*\n\n$reply", "", "", "", "")
                    }
                } catch (_: Exception) {
                }
            }
            val handsFree = store.loadSettings().handsFreeVoiceEnabled
            val nextPending = store.getPendingConfirmation()
            runOnUiThread {
                loadUiFromStore()
                selfChatOutputText.text = reply
                hudVoiceTranscriptText.text = reply.replace("*", "").replace("`", "").lines().firstOrNull { it.isNotBlank() }?.take(120) ?: ""
                onProgressUpdate("confirm_exec", 100, 0, if (approve) "Confirmed action completed" else "Action cancelled")
                if (nextPending != null) {
                    showAgentConfirmationPopup(nextPending)
                } else if (handsFree && reply.isNotBlank()) {
                    val spoken = reply.lines().take(3).joinToString(". ").take(260)
                    hudVoiceStatusText.text = "🔊 এজেন্ট উত্তর বলছে..."
                    VoiceEngine.speakAsync(this@MainActivity, spoken) {
                        hudVoiceStatusText.text = "🎙️ Futuristic Voice Agent · Ready (bn-BD / en-US)"
                    }
                }
            }
        }
    }

    override fun onPendingConfirmationChanged(pending: PendingAgentConfirmation?) {
        runOnUiThread {
            if (pending == null) {
                dismissConfirmationDialog()
            } else {
                showAgentConfirmationPopup(pending)
            }
        }
    }

    private fun dismissConfirmationDialog() {
        try {
            activeConfirmationDialog?.dismiss()
        } catch (_: Exception) {
        }
        activeConfirmationDialog = null
        activeConfirmationId = ""
        activeDialogMicBtn = null
        activeDialogVoiceHint = null
    }

    private fun showAgentConfirmationPopup(pending: PendingAgentConfirmation) {
        if (isFinishing || isDestroyed) return
        if (activeConfirmationDialog?.isShowing == true && activeConfirmationId == pending.id) return
        dismissConfirmationDialog()

        val view = layoutInflater.inflate(R.layout.dialog_agent_confirmation, null)
        val titleTv = view.findViewById<TextView>(R.id.confirmTitleText)
        val summaryTv = view.findViewById<TextView>(R.id.confirmSummaryText)
        val candidatesBox = view.findViewById<LinearLayout>(R.id.confirmCandidatesContainer)
        val hintTv = view.findViewById<TextView>(R.id.confirmVoiceHintText)
        val micBtn = view.findViewById<Button>(R.id.confirmVoiceMicBtn)
        val cancelBtn = view.findViewById<Button>(R.id.confirmCancelBtn)
        val approveBtn = view.findViewById<Button>(R.id.confirmApproveBtn)

        titleTv.text = pending.title.replace("*", "")
        summaryTv.text = pending.summary.replace("*", "")
        candidatesBox.removeAllViews()

        val density = resources.displayMetrics.density
        for (cand in pending.candidates) {
            val optBtn = Button(this).apply {
                setBackgroundResource(R.drawable.bg_futuristic_option_item)
                isAllCaps = false
                setTextColor(Color.parseColor("#F8FAFC"))
                textSize = 13f
                gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                val padH = (14 * density).toInt()
                val padV = (10 * density).toInt()
                setPadding(padH, padV, padH, padV)
                val detailPart = if (cand.detail.isNotBlank() && cand.detail != cand.label) "\n   ${cand.detail}" else ""
                text = "${cand.index}. ${cand.label}$detailPart"
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (8 * density).toInt()
                }
                setOnClickListener {
                    dismissConfirmationDialog()
                    executeConfirmationDecision(choiceIndex = cand.index - 1, approve = true)
                }
            }
            candidatesBox.addView(optBtn)
        }

        if (pending.requiresSelection && pending.candidates.size > 1) {
            approveBtn.visibility = View.GONE
            hintTv.text = "🎙️ তালিকা থেকে ট্যাপ করুন অথবা মুখে বলুন: '১ নম্বর', '২ নম্বর' বা 'না'"
        } else {
            approveBtn.visibility = View.VISIBLE
            hintTv.text = "🎙️ মুখে বলুন: 'হ্যাঁ' / 'কনফার্ম' অথবা 'না' / 'বাতিল'"
            approveBtn.setOnClickListener {
                dismissConfirmationDialog()
                val idx = if (pending.candidates.isNotEmpty()) 0 else null
                executeConfirmationDecision(choiceIndex = idx, approve = true)
            }
        }

        cancelBtn.setOnClickListener {
            dismissConfirmationDialog()
            executeConfirmationDecision(choiceIndex = null, approve = false)
        }

        micBtn.setOnClickListener {
            startVoiceCommandCapture(forDialog = true)
        }

        val dialog = AlertDialog.Builder(this)
            .setView(view)
            .setCancelable(true)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setOnCancelListener {
            val closedId = activeConfirmationId
            activeConfirmationDialog = null
            activeConfirmationId = ""
            activeDialogMicBtn = null
            activeDialogVoiceHint = null
            if (closedId == pending.id && store.getPendingConfirmation()?.id == pending.id) {
                executeConfirmationDecision(choiceIndex = null, approve = false)
            }
        }

        activeConfirmationDialog = dialog
        activeConfirmationId = pending.id
        activeDialogMicBtn = micBtn
        activeDialogVoiceHint = hintTv
        dialog.show()

        if (store.loadSettings().handsFreeVoiceEnabled) {
            val spokenPrompt = buildString {
                append(pending.title.replace("*", ""))
                append(". ")
                append(pending.summary.replace("*", ""))
                if (pending.candidates.isNotEmpty() && pending.requiresSelection) {
                    append(". অপশন: ")
                    pending.candidates.take(4).forEach { c ->
                        append("${c.index} নম্বর ${c.label}. ")
                    }
                    append("নম্বর বলুন অথবা না বলুন।")
                } else {
                    append(". নিশ্চিত করতে হ্যাঁ বলুন, বা না বলুন।")
                }
            }
            VoiceEngine.speakAsync(this, spokenPrompt) {
                if (activeConfirmationDialog?.isShowing == true &&
                    activeConfirmationId == pending.id &&
                    VoiceEngine.hasRecordAudioPermission(this@MainActivity)
                ) {
                    startVoiceCommandCapture(forDialog = true)
                }
            }
        }
    }

    private fun resetVoiceMicVisuals() {
        isListeningVoice = false
        btnHudVoiceMic.setBackgroundResource(R.drawable.bg_futuristic_mic_btn)
        btnHudVoiceMic.text = "🎙️ বলুন / Voice Command"
        btnSelfChatVoiceMic.setBackgroundResource(R.drawable.bg_futuristic_mic_btn)
        btnSelfChatVoiceMic.text = "🎙️ বলুন"
        activeDialogMicBtn?.setBackgroundResource(R.drawable.bg_futuristic_mic_btn)
        activeDialogMicBtn?.text = "🎙️ মুখে উত্তর দিন (Voice Confirm)"
    }

    private fun stopAllVoiceActivity() {
        VoiceEngine.cancelLiveVoiceCommand()
        VoiceEngine.stopSpeaking()
        resetVoiceMicVisuals()
        hudVoiceStatusText.text = "⏹️ ভয়েস থামানো হয়েছে · Ready"
        activeDialogVoiceHint?.text = "🎙️ মাইক বাটনে চাপ দিয়ে উত্তর দিন"
    }

    private fun startVoiceCommandCapture(forDialog: Boolean) {
        VoiceEngine.stopSpeaking()
        if (!VoiceEngine.hasRecordAudioPermission(this)) {
            pendingVoiceAfterPermissionForDialog = forDialog
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_RECORD_AUDIO_PERMISSION)
            return
        }
        isListeningVoice = true
        hudVoiceStatusText.text = "🔴 শুনছি... বাংলা বা ইংরেজিতে বলুন"
        hudVoiceTranscriptText.text = "🎙️ কথা বলুন..."
        btnHudVoiceMic.setBackgroundResource(R.drawable.bg_futuristic_mic_listening)
        btnHudVoiceMic.text = "🔴 শুনছি..."
        btnSelfChatVoiceMic.setBackgroundResource(R.drawable.bg_futuristic_mic_listening)
        btnSelfChatVoiceMic.text = "🔴 শুনছি..."
        if (forDialog) {
            activeDialogMicBtn?.setBackgroundResource(R.drawable.bg_futuristic_mic_listening)
            activeDialogMicBtn?.text = "🔴 শুনছি... বলুন"
            activeDialogVoiceHint?.text = "🎙️ শুনছি... বলুন '১ নম্বর', 'হ্যাঁ' বা 'না'"
        }

        VoiceEngine.listenLiveVoiceCommand(
            context = this,
            localeTag = "bn-BD",
            onPartial = { partial ->
                hudVoiceTranscriptText.text = "🎙️ $partial"
                if (forDialog) {
                    activeDialogVoiceHint?.text = "🎙️ শুনছি: $partial"
                }
            },
            onResult = { spoken ->
                resetVoiceMicVisuals()
                hudVoiceStatusText.text = "✅ শুনেছি (প্রসেস হচ্ছে...)"
                hudVoiceTranscriptText.text = "🗣️ \"$spoken\""
                if (forDialog) {
                    val pending = store.getPendingConfirmation()
                    if (pending != null) {
                        val decision = VoiceEngine.parseSpokenConfirmationDecision(spoken, pending.candidates.size)
                        when (decision.kind) {
                            "cancel" -> {
                                dismissConfirmationDialog()
                                executeConfirmationDecision(choiceIndex = null, approve = false)
                            }
                            "select" -> {
                                dismissConfirmationDialog()
                                executeConfirmationDecision(choiceIndex = decision.optionIndex, approve = true)
                            }
                            "confirm" -> {
                                if (!pending.requiresSelection || pending.candidates.size <= 1) {
                                    dismissConfirmationDialog()
                                    val idx = if (pending.candidates.isNotEmpty()) 0 else null
                                    executeConfirmationDecision(choiceIndex = idx, approve = true)
                                } else {
                                    activeDialogVoiceHint?.text = "⚠️ বলুন কোন নম্বর চান (১ থেকে ${pending.candidates.size})"
                                    if (store.loadSettings().handsFreeVoiceEnabled) {
                                        VoiceEngine.speakAsync(this@MainActivity, "দয়া করে ১ থেকে ${pending.candidates.size}-এর মধ্যে নম্বর বলুন")
                                    }
                                }
                            }
                            else -> {
                                activeDialogVoiceHint?.text = "⚠️ \"$spoken\" স্পষ্ট হয়নি — বলুন ১, ২, হ্যাঁ বা না"
                            }
                        }
                    }
                } else {
                    selfChatCommandInput.setText(spoken)
                    executeSelfChatCommandFromApp(spoken, source = "app_voice")
                }
            },
            onError = { err ->
                resetVoiceMicVisuals()
                hudVoiceStatusText.text = "⚠️ $err"
                if (forDialog) {
                    activeDialogVoiceHint?.text = "⚠️ $err"
                }
            }
        )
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
        val density = resources.displayMetrics.density
        val basePadH = (14 * density).toInt()
        val basePadTop = (14 * density).toInt()
        val basePadBottom = (28 * density).toInt()

        rootScrollView.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sys = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                lastImeBottomPx = ime.bottom
                val bottomPad = maxOf(sys.bottom, ime.bottom) + basePadBottom
                view.setPadding(sys.left, sys.top, sys.right, bottomPad)
                if (ime.bottom > 0) {
                    currentFocus?.let { focused ->
                        view.postDelayed({ ensureViewVisible(focused) }, 60L)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val bottomInset = insets.systemWindowInsetBottom
                @Suppress("DEPRECATION")
                val topInset = insets.systemWindowInsetTop
                lastImeBottomPx = bottomInset
                view.setPadding(0, topInset, 0, bottomInset + basePadBottom)
            }
            rootContainer.setPadding(basePadH, basePadTop, basePadH, basePadBottom)
            insets
        }
        rootScrollView.requestApplyInsets()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            rootScrollView.setWindowInsetsAnimationCallback(
                object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                    override fun onProgress(
                        insets: WindowInsets,
                        runningAnimations: MutableList<WindowInsetsAnimation>
                    ): WindowInsets {
                        val ime = insets.getInsets(WindowInsets.Type.ime())
                        if (ime.bottom > 0) {
                            currentFocus?.let { ensureViewVisible(it) }
                        }
                        return insets
                    }

                    override fun onEnd(animation: WindowInsetsAnimation) {
                        super.onEnd(animation)
                        currentFocus?.let { focused ->
                            rootScrollView.post { ensureViewVisible(focused) }
                        }
                    }
                }
            )
        }

        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            val visibleRect = Rect()
            val decor = window.decorView
            decor.getWindowVisibleDisplayFrame(visibleRect)
            val decorHeight = decor.height
            if (decorHeight <= 0) return@OnGlobalLayoutListener
            val keypadHeight = decorHeight - visibleRect.bottom
            if (keypadHeight > (110 * density).toInt()) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    lastImeBottomPx = keypadHeight
                    if (rootScrollView.paddingBottom < keypadHeight + basePadBottom) {
                        rootScrollView.setPadding(
                            rootScrollView.paddingLeft,
                            rootScrollView.paddingTop,
                            rootScrollView.paddingRight,
                            keypadHeight + basePadBottom
                        )
                    }
                }
                currentFocus?.let { focused ->
                    rootScrollView.postDelayed({ ensureViewVisible(focused, visibleRect.bottom) }, 70L)
                }
            } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && lastImeBottomPx > 0) {
                lastImeBottomPx = 0
                rootScrollView.setPadding(
                    rootScrollView.paddingLeft,
                    rootScrollView.paddingTop,
                    rootScrollView.paddingRight,
                    basePadBottom
                )
            }
        }
        globalLayoutListener = listener
        window.decorView.viewTreeObserver.addOnGlobalLayoutListener(listener)

        val allInputs = listOf(
            phoneInput, geminiKey1Input, geminiKey2Input, geminiKey3Input, geminiKey4Input,
            openRouterKeyInput, ownerNameInput, ownerBioInput, ownerBoundariesInput,
            dailyLimitInput, dmCooldownSecInput, takeoverPauseMinInput, githubRepoInput,
            skillRepoUrlInput, customSttUrlInput, voiceCloneUrlInput, voiceCloneKeyInput,
            voiceCloneIdInput, selfChatCommandInput
        )
        val focusScroll = View.OnFocusChangeListener { focused, hasFocus ->
            if (hasFocus) {
                rootScrollView.postDelayed({ ensureViewVisible(focused) }, 220L)
            }
        }
        for (input in allInputs) {
            input.onFocusChangeListener = focusScroll
            input.setOnClickListener { clicked ->
                rootScrollView.postDelayed({ ensureViewVisible(clicked) }, 220L)
            }
        }
    }

    private fun ensureViewVisible(target: View, overrideVisibleBottom: Int = 0) {
        if (!target.isAttachedToWindow) return
        try {
            val visibleRect = Rect()
            window.decorView.getWindowVisibleDisplayFrame(visibleRect)
            val safeBottom = if (overrideVisibleBottom > 0) overrideVisibleBottom else visibleRect.bottom
            if (safeBottom <= 0) return

            val density = resources.displayMetrics.density
            val margin = (24 * density).toInt()
            val loc = IntArray(2)
            target.getLocationInWindow(loc)
            val targetTop = loc[1]
            val targetBottom = targetTop + target.height

            if (targetBottom + margin > safeBottom) {
                val delta = (targetBottom + margin) - safeBottom
                rootScrollView.smoothScrollBy(0, delta)
            } else if (targetTop < visibleRect.top + margin) {
                val delta = targetTop - (visibleRect.top + margin)
                rootScrollView.smoothScrollBy(0, delta)
            }
        } catch (_: Exception) {
        }
    }

    private fun setupSpinners() {
        toneSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, toneOptions).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        groupModeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, groupModeOptions).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
    }

    private fun slotRows(): List<KeySlotUi> = listOf(
        KeySlotUi("gemini_1", "Gemini Key #1", geminiKey1Input, btnTestGemini1, switchGemini1Enabled, btnEditGemini1, btnRemoveGemini1, statusGemini1Text),
        KeySlotUi("gemini_2", "Gemini Key #2", geminiKey2Input, btnTestGemini2, switchGemini2Enabled, btnEditGemini2, btnRemoveGemini2, statusGemini2Text),
        KeySlotUi("gemini_3", "Gemini Key #3", geminiKey3Input, btnTestGemini3, switchGemini3Enabled, btnEditGemini3, btnRemoveGemini3, statusGemini3Text),
        KeySlotUi("gemini_4", "Gemini Key #4", geminiKey4Input, btnTestGemini4, switchGemini4Enabled, btnEditGemini4, btnRemoveGemini4, statusGemini4Text),
        KeySlotUi("openrouter", "OpenRouter Key", openRouterKeyInput, btnTestOpenRouter, switchOpenRouterEnabled, btnEditOpenRouter, btnRemoveOpenRouter, statusOpenRouterText)
    )

    private fun storedKeyForSlot(s: BotSettings, slotId: String): String = when (slotId) {
        "gemini_1" -> s.geminiKey1
        "gemini_2" -> s.geminiKey2
        "gemini_3" -> s.geminiKey3
        "gemini_4" -> s.geminiKey4
        else -> s.openRouterKey
    }

    private fun isSlotEnabledInSettings(s: BotSettings, slotId: String): Boolean = when (slotId) {
        "gemini_1" -> s.geminiKey1Enabled
        "gemini_2" -> s.geminiKey2Enabled
        "gemini_3" -> s.geminiKey3Enabled
        "gemini_4" -> s.geminiKey4Enabled
        else -> s.openRouterEnabled
    }

    private fun loadUiFromStore() {
        isBindingUi = true
        val s = store.loadSettings()
        masterSwitch.isChecked = s.masterEnabled
        phoneInput.setText(s.phoneNumber)

        for (row in slotRows()) {
            val storedKey = storedKeyForSlot(s, row.slotId)
            val slotEnabled = isSlotEnabledInSettings(s, row.slotId)
            row.enabledSwitch.isChecked = slotEnabled
            if (editingSlots.contains(row.slotId)) {
                row.input.isEnabled = true
                row.editBtn.visibility = View.VISIBLE
                row.editBtn.text = "Cancel"
                row.delBtn.visibility = if (storedKey.isNotBlank()) View.VISIBLE else View.GONE
            } else if (storedKey.isNotBlank()) {
                row.input.setText(ApiKeyCrypto.maskEncryptedLabel(storedKey))
                row.input.isEnabled = false
                row.editBtn.visibility = View.VISIBLE
                row.editBtn.text = "Edit"
                row.delBtn.visibility = View.VISIBLE
            } else {
                row.input.setText("")
                row.input.isEnabled = true
                row.editBtn.visibility = View.GONE
                row.delBtn.visibility = View.GONE
            }
        }
        renderApiDiagnosticsUI(s)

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
        switchStrictAdminMod.isChecked = s.strictAdminModeration
        switchHumanTyping.isChecked = s.humanTypingEnabled
        switchSelfChat.isChecked = s.selfChatEnabled
        switchRealtimeRead.isChecked = s.realtimeReadEnabled
        switchRealtimeAlert.isChecked = s.realtimeDigestSelfChat
        githubRepoInput.setText(s.githubRepo)

        skillRepoUrlInput.setText(s.skillRepoUrl)
        switchZeroToken.isChecked = !s.zeroTokenMode
        switchSmartHybridAgent.isChecked = s.smartHybridAgent
        switchHandsFreeVoice.isChecked = s.handsFreeVoiceEnabled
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
        agentMemoryStatsText.text = "Rules: ${dbStats.instructionCount} | Schedules: ${dbStats.pendingScheduleCount} | Vault: ${dbStats.vaultItemCount} | Live Reads: ${dbStats.realtimeEventCount} | Channels: ${dbStats.channelCount} | Archive: ${dbStats.totalArchiveTurns}"
        speechStatusBadge.text = store.getSpeechConnectionSummary()
        updateSelfChatBridgeHeader(s)

        val (vCode, vName) = UpdateHelper.getInstalledVersionInfo(this)
        currentVersionText.text = "Installed: v$vName (build $vCode)"
        isBindingUi = false
    }

    private fun renderApiDiagnosticsUI(s: BotSettings) {
        val activeGemCount = store.getActiveGeminiKeysWithSlots().size
        val orReady = s.openRouterEnabled && s.openRouterKey.isNotBlank()
        val totalActive = activeGemCount + (if (orReady) 1 else 0)
        apiStatusBadge.text = when {
            s.zeroTokenMode -> "⏸️ AI Paused (Bot Group/Settings/Read Only · No Fallback)"
            totalActive > 0 -> "🌐 Online: AI Primary + 0-Token Bot Connected ($activeGemCount Gemini${if (orReady) " + OpenRouter" else ""} slot(s) · No Fallback)"
            else -> "⚠️ AI Idle (Add & enable an API Key · Zero Offline Fallback)"
        }
        apiStatusBadge.setTextColor(
            when {
                s.zeroTokenMode -> Color.parseColor("#FBBF24")
                totalActive > 0 -> Color.parseColor("#34D399")
                else -> Color.parseColor("#F87171")
            }
        )

        val (totalTokens, healthyCount) = store.computeTotalApiTokenPool(s)
        apiTotalTokensBadge.text = when {
            totalTokens > 0L ->
                "🔋 মোট হেলদি টোকেন ($healthyCount/$totalActive Key): ${BotConfigStore.formatTokenShort(totalTokens)}"
            healthyCount > 0 ->
                "🔋 মোট হেলদি ($healthyCount Key): ক্যাপাসিটি অটো-ডিটেক্টেড"
            totalActive > 0 ->
                "🔋 মোট টোকেন পুল: এখনো টেস্ট হয়নি — প্রতিটি Key-এর পাশে Test চাপুন"
            else ->
                "🔋 মোট টোকেন পুল: 0 টোকেন (.env ইম্পোর্ট করুন অথবা Key যোগ করুন)"
        }
        apiTotalTokensBadge.setTextColor(
            when {
                healthyCount > 0 -> Color.parseColor("#34D399")
                totalActive > 0 -> Color.parseColor("#38BDF8")
                else -> Color.parseColor("#94A3B8")
            }
        )

        for (row in slotRows()) {
            val storedKey = storedKeyForSlot(s, row.slotId)
            val enabled = isSlotEnabledInSettings(s, row.slotId)
            val health = store.getApiSlotHealth(row.slotId, storedKey.isNotBlank(), enabled, row.label)
            when {
                storedKey.isBlank() -> {
                    row.statusView.text = "Empty ⚪"
                    row.statusView.setTextColor(Color.parseColor("#94A3B8"))
                }
                !enabled -> {
                    val tokPart = if (health.tokenCapacity > 0L) " · ${BotConfigStore.formatTokenShort(health.tokenCapacity)}" else ""
                    row.statusView.text = "Disabled ⏸️ (সুইচ বন্ধ)$tokPart"
                    row.statusView.setTextColor(Color.parseColor("#FBBF24"))
                }
                health.state == "OK" -> {
                    val tokPart = if (health.tokenCapacity > 0L) BotConfigStore.formatTokenShort(health.tokenCapacity) else "Auto Context"
                    val modelPart = if (health.modelName.isNotBlank()) " · ${health.modelName}" else ""
                    val extraPart = if (row.slotId == "openrouter" && health.extraInfo.isNotBlank()) " · ${health.extraInfo}" else ""
                    row.statusView.text = "Healthy ✅ · $tokPart$modelPart$extraPart (${health.latencyMs}ms)"
                    row.statusView.setTextColor(Color.parseColor("#34D399"))
                }
                health.state == "FAIL" -> {
                    row.statusView.text = "Failed ❌ · ${health.message}"
                    row.statusView.setTextColor(Color.parseColor("#F87171"))
                }
                else -> {
                    row.statusView.text = "Saved 🔒 · Encrypted (পাশে Test বাটনে চাপ দিন)"
                    row.statusView.setTextColor(Color.parseColor("#38BDF8"))
                }
            }
        }
        val diagnostics = store.getAllApiDiagnostics(s)
        apiDiagnosticsText.text = buildString {
            if (totalTokens > 0L) {
                appendLine("🔋 মোট হেলদি টোকেন পুল ($healthyCount Key): ${BotConfigStore.formatTokenShort(totalTokens)}")
            }
            for (d in diagnostics) {
                val icon = when (d.state) {
                    "OK" -> "✅"
                    "FAIL" -> "❌"
                    "DISABLED" -> "⏸️"
                    "EMPTY" -> "⚪"
                    else -> "🔒"
                }
                val ts = if (d.checkedAtMs > 0L) " [${BotConfigStore.formatBdTime(d.checkedAtMs)}]" else ""
                appendLine("$icon ${d.label}: ${d.message}$ts")
            }
        }.trim()
    }

    private fun resolveEditedKey(slotId: String, rawInput: String, prevKey: String): String {
        val trimmed = rawInput.trim()
        if (ApiKeyCrypto.isMaskedPlaceholder(trimmed)) return prevKey
        if (trimmed.isBlank()) {
            // Preserve previously encrypted key unless user explicitly deletes via Del button
            return prevKey
        }
        editingSlots.remove(slotId)
        return trimmed
    }

    private fun saveUiToStore(): BotSettings {
        val prev = store.loadSettings()
        val updated = prev.copy(
            masterEnabled = masterSwitch.isChecked,
            phoneNumber = phoneInput.text.toString().trim(),
            geminiKey1 = resolveEditedKey("gemini_1", geminiKey1Input.text.toString(), prev.geminiKey1),
            geminiKey2 = resolveEditedKey("gemini_2", geminiKey2Input.text.toString(), prev.geminiKey2),
            geminiKey3 = resolveEditedKey("gemini_3", geminiKey3Input.text.toString(), prev.geminiKey3),
            geminiKey4 = resolveEditedKey("gemini_4", geminiKey4Input.text.toString(), prev.geminiKey4),
            openRouterKey = resolveEditedKey("openrouter", openRouterKeyInput.text.toString(), prev.openRouterKey),
            geminiKey1Enabled = switchGemini1Enabled.isChecked,
            geminiKey2Enabled = switchGemini2Enabled.isChecked,
            geminiKey3Enabled = switchGemini3Enabled.isChecked,
            geminiKey4Enabled = switchGemini4Enabled.isChecked,
            openRouterEnabled = switchOpenRouterEnabled.isChecked,
            geminiModel = "auto",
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
            strictAdminModeration = switchStrictAdminMod.isChecked,
            humanTypingEnabled = switchHumanTyping.isChecked,
            selfChatEnabled = switchSelfChat.isChecked,
            realtimeReadEnabled = switchRealtimeRead.isChecked,
            realtimeDigestSelfChat = switchRealtimeAlert.isChecked,
            githubRepo = githubRepoInput.text.toString().trim().ifEmpty { "ifxnoteedge81-spec/AURA-Assistant" },
            zeroTokenMode = !switchZeroToken.isChecked,
            smartHybridAgent = switchSmartHybridAgent.isChecked,
            handsFreeVoiceEnabled = switchHandsFreeVoice.isChecked,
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
        val saved = store.loadSettings()
        renderApiDiagnosticsUI(saved)
        return saved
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
            executeSelfChatCommandFromApp(selfChatCommandInput.text.toString(), source = "app_console")
        }
        btnHudVoiceMic.setOnClickListener {
            startVoiceCommandCapture(forDialog = false)
        }
        btnSelfChatVoiceMic.setOnClickListener {
            startVoiceCommandCapture(forDialog = false)
        }
        btnHudVoiceStop.setOnClickListener {
            stopAllVoiceActivity()
        }
        btnQuickStatus.setOnClickListener { executeSelfChatCommandFromApp("status") }
        btnQuickZeroToken.setOnClickListener { executeSelfChatCommandFromApp("zerotoken off") }
        btnQuickAntiLink.setOnClickListener { executeSelfChatCommandFromApp("antilink delete on") }
        btnQuickClearPause.setOnClickListener { executeSelfChatCommandFromApp("clearpause") }
        btnQuickContacts.setOnClickListener { executeSelfChatCommandFromApp("contacts") }
        btnQuickSpeech.setOnClickListener { executeSelfChatCommandFromApp("speech") }
        btnQuickRules.setOnClickListener { executeSelfChatCommandFromApp("instructions") }
        btnQuickSchedules.setOnClickListener { executeSelfChatCommandFromApp("schedules") }
        btnQuickVault.setOnClickListener { executeSelfChatCommandFromApp("vault") }
        btnQuickRealtime.setOnClickListener { executeSelfChatCommandFromApp("realtime") }
        btnQuickChannels.setOnClickListener { executeSelfChatCommandFromApp("channels") }

        btnRefreshDbStats.setOnClickListener {
            loadUiFromStore()
            refreshBatteryStatus()
            refreshPermissionStatus()
            refreshSpeechEngineStatus(showToast = false)
            logText.text = WhatsAppBotService.getLogsSnapshot()
            Toast.makeText(this, "Logs & Engine DB refreshed.", Toast.LENGTH_SHORT).show()
        }

        btnAllowContactsPerm.setOnClickListener {
            requestContactsPermissionFlow()
        }

        btnAllowAllPerms.setOnClickListener {
            requestAllRuntimePermissionsFlow()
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
            loadUiFromStore()
            onProgressUpdate("saved", 100, 0, "All settings & encrypted keys saved locally")
            Toast.makeText(this, "Settings saved & API keys encrypted.", Toast.LENGTH_SHORT).show()
        }

        btnImportEnvFile.setOnClickListener {
            saveUiToStore()
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            try {
                startActivityForResult(picker, REQ_PICK_API_ENV_FILE)
            } catch (_: Exception) {
                Toast.makeText(this, "ফাইল ম্যানেজার পাওয়া যায়নি (.env ফাইল সিলেক্ট করতে)।", Toast.LENGTH_LONG).show()
            }
        }

        for (row in slotRows()) {
            row.testBtn.setOnClickListener {
                saveUiToStore()
                loadUiFromStore()
                onProgressUpdate("api_test_${row.slotId}", 20, 2, "Testing ${row.label} & token capacity...")
                ioExecutor.execute {
                    val result = AiBrainEngine.testSingleSlot(store, row.slotId) { pct, eta, detail ->
                        runOnUiThread { onProgressUpdate("api_test_${row.slotId}", pct, eta, detail) }
                    }
                    WhatsAppBotService.appendLog("Single Key Test (${row.label}) -> ${result.message}")
                    runOnUiThread {
                        renderApiDiagnosticsUI(store.loadSettings())
                        Toast.makeText(this, "${row.label}: ${result.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
            row.editBtn.setOnClickListener {
                if (editingSlots.contains(row.slotId)) {
                    editingSlots.remove(row.slotId)
                    loadUiFromStore()
                } else {
                    editingSlots.add(row.slotId)
                    row.input.setText("")
                    row.input.hint = "Paste new ${row.label}, then Save"
                    row.input.isEnabled = true
                    row.editBtn.text = "Cancel"
                    row.input.requestFocus()
                    rootScrollView.postDelayed({ ensureViewVisible(row.input) }, 180L)
                }
            }
            row.delBtn.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Remove ${row.label}?")
                    .setMessage("This will permanently delete the encrypted API key in this slot and clear its health status.")
                    .setPositiveButton("Remove") { _, _ ->
                        val cur = store.loadSettings()
                        val updated = when (row.slotId) {
                            "gemini_1" -> cur.copy(geminiKey1 = "")
                            "gemini_2" -> cur.copy(geminiKey2 = "")
                            "gemini_3" -> cur.copy(geminiKey3 = "")
                            "gemini_4" -> cur.copy(geminiKey4 = "")
                            else -> cur.copy(openRouterKey = "")
                        }
                        store.saveSettings(updated)
                        store.clearApiSlotHealth(row.slotId)
                        editingSlots.remove(row.slotId)
                        loadUiFromStore()
                        WhatsAppBotService.appendLog("${row.label} removed.")
                        Toast.makeText(this, "${row.label} removed.", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }

        val immediateSwitches = listOf(
            masterSwitch, switchAutoReply, switchGroupAi, switchReactions,
            switchStoryAuto, switchAntiLink, switchAntiSticker, switchStrictAdminMod,
            switchHumanTyping, switchSelfChat, switchRealtimeRead, switchRealtimeAlert,
            switchOwnerPause, switchZeroToken, switchSmartHybridAgent, switchHandsFreeVoice,
            switchSkillsEnabled, switchVoiceRead, switchVoiceReply, switchGemini1Enabled,
            switchGemini2Enabled, switchGemini3Enabled, switchGemini4Enabled, switchOpenRouterEnabled
        )
        for (sw in immediateSwitches) {
            sw.setOnCheckedChangeListener { _, isChecked ->
                if (isBindingUi) return@setOnCheckedChangeListener
                takeoverPauseMinInput.isEnabled = switchOwnerPause.isChecked
                val updated = saveUiToStore()
                if (sw.id == R.id.switchOwnerPause && !isChecked) {
                    val cleared = store.clearAllTakeovers()
                    WhatsAppBotService.appendLog("Owner Auto-Pause OFF ($cleared active pause(s) cleared).")
                } else if (sw.id == R.id.switchAntiLink) {
                    val cleared = store.clearGroupModerationOverrides("antilink")
                    WhatsAppBotService.appendLog("Group Anti-Link Auto-Delete ${if (isChecked) "ON" else "OFF"} (cleared $cleared per-group override(s)).")
                } else if (sw.id == R.id.switchAntiSticker) {
                    val cleared = store.clearGroupModerationOverrides("antisticker")
                    WhatsAppBotService.appendLog("Group Anti-Sticker Auto-Delete ${if (isChecked) "ON" else "OFF"} (cleared $cleared per-group override(s)).")
                } else if (sw.id == R.id.switchStrictAdminMod) {
                    WhatsAppBotService.appendLog("Group Strict Admin Moderation ${if (isChecked) "ON (Admins included)" else "OFF (Admins exempt)"}.")
                } else if (sw.id == R.id.masterSwitch) {
                    WhatsAppBotService.appendLog(if (updated.masterEnabled) "Master Bot enabled." else "Master Bot paused (OFF).")
                } else if (sw.id == R.id.switchZeroToken) {
                    WhatsAppBotService.appendLog(if (!updated.zeroTokenMode) "0-Token Bot Connectivity wired to AI (No Fallback)." else "AI API Replies PAUSED (Bot Group/Settings/Read Only · No Fallback).")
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
            saveUiToStore()
            loadUiFromStore()
            onProgressUpdate("api_test", 10, 4, "Testing all configured API slots...")
            ioExecutor.execute {
                val report = AiBrainEngine.testAllSlots(store) { pct, eta, detail ->
                    runOnUiThread { onProgressUpdate("api_test", pct, eta, detail) }
                }
                WhatsAppBotService.appendLog("API Health Test ->\n$report")
                runOnUiThread {
                    val latest = store.loadSettings()
                    renderApiDiagnosticsUI(latest)
                    Toast.makeText(this, "API diagnostic complete.", Toast.LENGTH_LONG).show()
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

        if (requestCode == REQ_PICK_API_ENV_FILE) {
            onProgressUpdate("env_import", 10, 4, "Importing .env / API keys from storage...")
            ioExecutor.execute {
                val res = SkillAndBackupImporter.importApiEnvFromUri(this, uri, store) { pct, eta, detail ->
                    runOnUiThread { onProgressUpdate("env_import", pct / 2, eta, detail) }
                }
                val testReport = if (res.keysFound > 0) {
                    AiBrainEngine.testAllSlots(store) { pct, eta, detail ->
                        runOnUiThread { onProgressUpdate("env_import", 50 + (pct / 2), eta, detail) }
                    }
                } else ""
                WhatsAppBotService.appendLog(".env Key Import -> ${res.message}${if (testReport.isNotBlank()) "\n$testReport" else ""}")
                runOnUiThread {
                    loadUiFromStore()
                    val fullMsg = if (testReport.isNotBlank()) "${res.message}\n\n🔍 Auto Test & Token Pool:\n$testReport" else res.message
                    Toast.makeText(this, res.message, Toast.LENGTH_LONG).show()
                    AlertDialog.Builder(this)
                        .setTitle(if (res.success) ".env API Keys Imported" else "Import Info")
                        .setMessage(fullMsg)
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        } else if (requestCode == REQ_PICK_ZIP_OR_BACKUP) {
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

    private fun refreshPermissionStatus() {
        val readOk = ContactManager.hasReadPermission(this)
        val writeOk = ContactManager.hasWritePermission(this)
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        contactsPermissionStatusText.text = "Permissions: Contacts Read ${if (readOk) "✅" else "❌"} | Write/Delete ${if (writeOk) "✅" else "❌"} | Notif ${if (notifOk) "✅" else "❌"}"
        btnAllowContactsPerm.text = if (readOk && writeOk) "Contacts Allowed ✅" else "Allow Contacts"
    }

    private fun requestContactsPermissionFlow() {
        if (ContactManager.hasFullContactsPermission(this)) {
            refreshPermissionStatus()
            WhatsAppBotService.appendLog("Permissions Check: Contacts Read & Write/Delete already granted.")
            Toast.makeText(this, "Contacts Read/Save/Delete permission already granted!", Toast.LENGTH_SHORT).show()
            return
        }
        requestPermissions(
            arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS),
            REQ_CONTACTS_PERMISSION
        )
    }

    private fun requestAllRuntimePermissionsFlow() {
        val missing = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.READ_CONTACTS)
        }
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.WRITE_CONTACTS)
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.RECORD_AUDIO)
        }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), REQ_ALL_RUNTIME_PERMS)
        } else {
            refreshPermissionStatus()
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm?.isIgnoringBatteryOptimizations(packageName) != true) {
                promptBatteryOptimizationExemption()
            } else {
                WhatsAppBotService.appendLog("All Permissions Check: Contacts, Mic, Notifications & Battery all granted.")
                Toast.makeText(this, "All Contacts, Mic, Notification & 24/7 permissions are active!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPermissionStatus()
        if (requestCode == REQ_RECORD_AUDIO_PERMISSION) {
            val micOk = VoiceEngine.hasRecordAudioPermission(this)
            if (micOk) {
                startVoiceCommandCapture(forDialog = pendingVoiceAfterPermissionForDialog)
            } else {
                Toast.makeText(this, "ভয়েস কমান্ডের জন্য Microphone পারমিশন দিন।", Toast.LENGTH_LONG).show()
            }
            return
        }
        if (requestCode == REQ_CONTACTS_PERMISSION || requestCode == REQ_ALL_RUNTIME_PERMS || requestCode == 101) {
            val contactsOk = ContactManager.hasFullContactsPermission(this)
            WhatsAppBotService.appendLog("Permission Result (code=$requestCode): ${ContactManager.getPermissionStatusSummary(this)}")
            if (requestCode != 101) {
                if (contactsOk) {
                    Toast.makeText(this, "Contacts Read/Save/Delete permission granted!", Toast.LENGTH_SHORT).show()
                } else {
                    val canAskAgain = shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) ||
                        shouldShowRequestPermissionRationale(Manifest.permission.WRITE_CONTACTS)
                    if (!canAskAgain) {
                        AlertDialog.Builder(this)
                            .setTitle("Contacts Permission Needed")
                            .setMessage("ফোনের কন্টাক্ট পড়া, সেভ ও ডিলিট করার জন্য App Settings -> Permissions -> Contacts থেকে Allow করে দিন।")
                            .setPositiveButton("Open Settings") { _, _ ->
                                try {
                                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                                } catch (_: Exception) {}
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    } else {
                        Toast.makeText(this, "Contacts permission denied. Tap Allow Contacts when ready.", Toast.LENGTH_LONG).show()
                    }
                }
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
