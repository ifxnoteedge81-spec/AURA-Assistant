package com.personal.utility

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity(), WhatsAppBotService.ServiceUiListener {

    private lateinit var store: BotConfigStore
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private lateinit var statusText: TextView
    private lateinit var masterSwitch: Switch
    private lateinit var phoneInput: EditText
    private lateinit var pairingCodeText: TextView
    private lateinit var geminiKeysInput: EditText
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
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun bindViews() {
        statusText = findViewById(R.id.statusText)
        masterSwitch = findViewById(R.id.masterSwitch)
        phoneInput = findViewById(R.id.phoneInput)
        pairingCodeText = findViewById(R.id.pairingCodeText)
        geminiKeysInput = findViewById(R.id.geminiKeysInput)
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

    private fun setupSpinners() {
        geminiModelSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, modelOptions)
        toneSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, toneOptions)
        groupModeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, groupModeOptions)
    }

    private fun loadUiFromStore() {
        val s = store.loadSettings()
        masterSwitch.isChecked = s.masterEnabled
        phoneInput.setText(s.phoneNumber)
        geminiKeysInput.setText(s.geminiKeysRaw)
        openRouterKeyInput.setText(s.openRouterKey)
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

    private fun saveUiToStore(): BotSettings {
        val prev = store.loadSettings()
        val updated = prev.copy(
            masterEnabled = masterSwitch.isChecked,
            phoneNumber = phoneInput.text.toString().trim(),
            geminiKeysRaw = geminiKeysInput.text.toString().trim(),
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
            githubRepo = githubRepoInput.text.toString().trim()
        )
        store.saveSettings(updated)
        return updated
    }

    private fun wireActions() {
        findViewById<Button>(R.id.btnSaveConfig).setOnClickListener {
            saveUiToStore()
            Toast.makeText(this, "All settings saved locally.", Toast.LENGTH_SHORT).show()
        }

        masterSwitch.setOnCheckedChangeListener { _, isChecked ->
            val current = store.loadSettings()
            store.saveSettings(current.copy(masterEnabled = isChecked))
            WhatsAppBotService.appendLog(if (isChecked) "Master Bot enabled." else "Master Bot paused (OFF).")
        }

        findViewById<Button>(R.id.btnStartService).setOnClickListener {
            saveUiToStore()
            val intent = Intent(this, WhatsAppBotService::class.java).setAction(WhatsAppBotService.ACTION_START)
            startForegroundService(intent)
        }

        findViewById<Button>(R.id.btnRequestPairing).setOnClickListener {
            val s = saveUiToStore()
            if (s.phoneNumber.filter { it.isDigit() }.length < 10) {
                Toast.makeText(this, "Enter phone with country code first (e.g. 88017...)", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val intent = Intent(this, WhatsAppBotService::class.java).apply {
                action = WhatsAppBotService.ACTION_PAIR
                putExtra(WhatsAppBotService.EXTRA_PHONE, s.phoneNumber)
            }
            startForegroundService(intent)
        }

        findViewById<Button>(R.id.btnStopService).setOnClickListener {
            val intent = Intent(this, WhatsAppBotService::class.java).setAction(WhatsAppBotService.ACTION_STOP)
            startService(intent)
        }

        findViewById<Button>(R.id.btnLogoutWa).setOnClickListener {
            val intent = Intent(this, WhatsAppBotService::class.java).setAction(WhatsAppBotService.ACTION_LOGOUT)
            startForegroundService(intent)
        }

        findViewById<Button>(R.id.btnCheckUpdate).setOnClickListener {
            val s = saveUiToStore()
            if (s.githubRepo.isBlank() || !s.githubRepo.contains('/')) {
                Toast.makeText(this, "Enter GitHub repo (username/repo) first.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            Toast.makeText(this, "Checking GitHub Release...", Toast.LENGTH_SHORT).show()
            ioExecutor.execute {
                val res = UpdateHelper.checkGitHubRelease(this, s.githubRepo)
                WhatsAppBotService.appendLog(res.message)
                if (res.hasUpdate && res.apkDownloadUrl.isNotBlank()) {
                    val installMsg = UpdateHelper.downloadAndPromptInstall(this, res.apkDownloadUrl)
                    WhatsAppBotService.appendLog(installMsg)
                    runOnUiThread { Toast.makeText(this, installMsg, Toast.LENGTH_LONG).show() }
                } else {
                    runOnUiThread { Toast.makeText(this, res.message, Toast.LENGTH_LONG).show() }
                }
            }
        }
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
            pairingCodeText.text = if (pairingCode.isNotBlank()) {
                "Code: $pairingCode\n(WhatsApp -> Linked Devices -> Link with phone number)"
            } else {
                "Pairing Code will appear here"
            }
        }
    }

    override fun onLogsUpdated(logsText: String) {
        runOnUiThread {
            logText.text = logsText
        }
    }
}
