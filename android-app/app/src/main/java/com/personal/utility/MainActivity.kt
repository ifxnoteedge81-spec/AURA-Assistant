package com.personal.utility

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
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
import java.util.concurrent.Executors

class MainActivity : Activity(), WhatsAppBotService.ServiceUiListener {

    private lateinit var store: BotConfigStore
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var pairingCountdown: CountDownTimer? = null
    private var lastCountdownCode: String? = null

    private lateinit var rootScrollView: ScrollView
    private lateinit var rootContainer: LinearLayout
    private lateinit var statusOrb: View
    private lateinit var statusText: TextView
    private lateinit var mainProgressBar: ProgressBar
    private lateinit var progressPercentText: TextView
    private lateinit var progressStageText: TextView
    private lateinit var progressTimerText: TextView
    private lateinit var masterSwitch: Switch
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
    private lateinit var switchAutoReply: Switch
    private lateinit var switchGroupAi: Switch
    private lateinit var switchReactions: Switch
    private lateinit var switchStoryAuto: Switch
    private lateinit var switchAntiLink: Switch
    private lateinit var switchHumanTyping: Switch
    private lateinit var switchSelfChat: Switch
    private lateinit var currentVersionText: TextView
    private lateinit var githubRepoInput: EditText
    private lateinit var logText: TextView

    private val modelOptions = listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-2.5-pro")
    private val toneOptions = listOf("witty_flirty", "warm_polite", "executive_formal", "sharp_shut_down")
    private val groupModeOptions = listOf("smart_blend", "mention_only", "active_chat")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = BotConfigStore(this)

        bindViews()
        setupKeyboardSafeInsets()
        setupSpinners()
        loadUiFromStore()
        wireActions()
        requestNotificationPermissionIfNeeded()
    }

    override fun onStart() {
        super.onStart()
        WhatsAppBotService.addUiListener(this)
    }

    override fun onStop() {
        WhatsAppBotService.removeUiListener(this)
        super.onStop()
    }

    override fun onDestroy() {
        pairingCountdown?.cancel()
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun bindViews() {
        rootScrollView = findViewById(R.id.rootScrollView)
        rootContainer = findViewById(R.id.rootContainer)
        statusOrb = findViewById(R.id.statusOrb)
        statusText = findViewById(R.id.statusText)
        mainProgressBar = findViewById(R.id.mainProgressBar)
        progressPercentText = findViewById(R.id.progressPercentText)
        progressStageText = findViewById(R.id.progressStageText)
        progressTimerText = findViewById(R.id.progressTimerText)
        masterSwitch = findViewById(R.id.masterSwitch)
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
        switchAutoReply = findViewById(R.id.switchAutoReply)
        switchGroupAi = findViewById(R.id.switchGroupAi)
        switchReactions = findViewById(R.id.switchReactions)
        switchStoryAuto = findViewById(R.id.switchStoryAuto)
        switchAntiLink = findViewById(R.id.switchAntiLink)
        switchHumanTyping = findViewById(R.id.switchHumanTyping)
        switchSelfChat = findViewById(R.id.switchSelfChat)
        currentVersionText = findViewById(R.id.currentVersionText)
        githubRepoInput = findViewById(R.id.githubRepoInput)
        logText = findViewById(R.id.logText)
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
            dailyLimitInput, dmCooldownSecInput, githubRepoInput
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
        switchAutoReply.isChecked = s.autoReplyEnabled
        switchGroupAi.isChecked = s.groupAiEnabled
        switchReactions.isChecked = s.reactionsEnabled
        switchStoryAuto.isChecked = s.storyAutoEnabled
        switchAntiLink.isChecked = s.antiLinkEnabled
        switchHumanTyping.isChecked = s.humanTypingEnabled
        switchSelfChat.isChecked = s.selfChatEnabled
        githubRepoInput.setText(s.githubRepo)

        val (vCode, vName) = UpdateHelper.getInstalledVersionInfo(this)
        currentVersionText.text = "Installed: v$vName (build $vCode)"
    }

    private fun updateApiBadge(s: BotSettings) {
        val count = listOf(s.geminiKey1, s.geminiKey2, s.geminiKey3, s.geminiKey4).count { it.isNotBlank() }
        val orTag = if (s.openRouterKey.isNotBlank()) " + OpenRouter Backup" else ""
        apiStatusBadge.text = if (count > 0) {
            "Active AI Keys: $count Gemini Slot(s)$orTag"
        } else {
            "AI Engine: Add Gemini Key #1 (or more for rotation)"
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
            autoReplyEnabled = switchAutoReply.isChecked,
            groupAiEnabled = switchGroupAi.isChecked,
            reactionsEnabled = switchReactions.isChecked,
            storyAutoEnabled = switchStoryAuto.isChecked,
            antiLinkEnabled = switchAntiLink.isChecked,
            humanTypingEnabled = switchHumanTyping.isChecked,
            selfChatEnabled = switchSelfChat.isChecked,
            githubRepo = githubRepoInput.text.toString().trim().ifEmpty { "ifxnoteedge81-spec/AURA-Assistant" }
        )
        store.saveSettings(updated)
        updateApiBadge(updated)
        return updated
    }

    private fun wireActions() {
        findViewById<Button>(R.id.btnSaveConfig).setOnClickListener {
            saveUiToStore()
            onProgressUpdate("saved", 100, 0, "All settings saved locally")
            Toast.makeText(this, "All settings saved locally.", Toast.LENGTH_SHORT).show()
        }

        masterSwitch.setOnCheckedChangeListener { _, isChecked ->
            val current = store.loadSettings()
            store.saveSettings(current.copy(masterEnabled = isChecked))
            WhatsAppBotService.appendLog(if (isChecked) "Master Bot enabled." else "Master Bot paused (OFF).")
        }

        findViewById<Button>(R.id.btnStartService).setOnClickListener {
            saveUiToStore()
            onProgressUpdate("connecting", 20, 6, "Starting WhatsApp background engine...")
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
            val s = saveUiToStore()
            if (s.githubRepo.isBlank() || !s.githubRepo.contains('/')) {
                Toast.makeText(this, "Enter GitHub repo (username/repo) first.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            onProgressUpdate("update", 15, 5, "Checking GitHub Release (${s.githubRepo})...")
            ioExecutor.execute {
                val res = UpdateHelper.checkGitHubRelease(this, s.githubRepo)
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
}
