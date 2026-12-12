package com.personal.utility

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import wabridge.Wabridge
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ChatTurn(
    val role: String,
    val text: String,
    val timestampMs: Long
)

data class ContactPolicy(
    val key: String,
    val name: String,
    val mode: String, // normal, long_engage, hold_wait, mute_ai, flirt, debate, formal, polite
    val note: String
)

data class SavedContact(
    val phoneKey: String,
    val jid: String,
    val name: String,
    val lastSeenMs: Long
)

data class GroupFocusRule(
    val groupJid: String,
    val targetKey: String,
    val targetName: String,
    val excludeOthers: Boolean,
    val ruleText: String,
    val preferredTone: String
)

data class ApiSlotHealth(
    val slotId: String,
    val label: String,
    val state: String, // OK, FAIL, DISABLED, EMPTY, UNTESTED
    val message: String,
    val checkedAtMs: Long,
    val latencyMs: Long,
    val tokenCapacity: Long = 0L,
    val modelName: String = "",
    val extraInfo: String = ""
)

data class ContactHistoryInspection(
    val queryLabel: String,
    val resolvedName: String,
    val phoneKey: String,
    val primaryJid: String,
    val matchedJids: List<String>,
    val profile: ContactRelationshipProfile?,
    val policy: ContactPolicy?,
    val turns: List<ChatTurn>,
    val totalArchiveCount: Int,
    val vaultItems: List<VaultItemRecord>,
    val inboxNotes: List<InboxNoteRecord>
)

data class ContactChannelAudit(
    val inspection: ContactHistoryInspection,
    val waConnected: Boolean,
    val devicePermStatus: String,
    val inPhoneContacts: Boolean,
    val inWaSavedContacts: Boolean,
    val inLiveWaBridgeContacts: Boolean,
    val activeInstructionsCount: Int,
    val pendingScheduleCount: Int,
    val takeoverPausedUntilMs: Long,
    val activeWatchTasks: List<AgentTaskRecord>,
    val availableChannels: List<String>,
    val blockers: List<String>
)

data class DisambiguationCandidate(
    val index: Int,
    val label: String,
    val detail: String,
    val targetJid: String,
    val targetPhone: String
)

data class PendingAgentConfirmation(
    val id: String,
    val actionType: String,
    val title: String,
    val summary: String,
    val rawCommand: String,
    val payloadJson: String,
    val candidates: List<DisambiguationCandidate>,
    val requiresSelection: Boolean,
    val source: String,
    val createdAtMs: Long
)

interface PendingConfirmationListener {
    fun onPendingConfirmationChanged(pending: PendingAgentConfirmation?)
}

data class BotSettings(
    val masterEnabled: Boolean = true,
    val phoneNumber: String = "",
    val geminiKey1: String = "",
    val geminiKey2: String = "",
    val geminiKey3: String = "",
    val geminiKey4: String = "",
    val geminiKey1Enabled: Boolean = true,
    val geminiKey2Enabled: Boolean = true,
    val geminiKey3Enabled: Boolean = true,
    val geminiKey4Enabled: Boolean = true,
    val geminiKeysRaw: String = "",
    val openRouterKey: String = "",
    val openRouterEnabled: Boolean = true,
    val geminiModel: String = "auto",
    val assistantTone: String = "witty_flirty",
    val groupAiMode: String = "smart_blend",
    val ownerName: String = "Sir",
    val ownerBio: String = "স্যার একজন প্রযুক্তিপ্রেমী, দায়িত্বশীল এবং পেশাদার মানুষ। তিনি কাজ ও প্রজেক্ট নিয়ে ব্যস্ত থাকেন, তবে পরিচিতজন ও ক্লায়েন্টদের যথেষ্ট গুরুত্ব দেন।",
    val ownerBoundaries: String = "স্যার বাসা/ফ্ল্যাট/রুম ভাড়া বা মেস খোঁজার কাজ করেন না। টাকা ধার দেওয়া বা অজানা বিনিয়োগ গ্রহণ করেন না—কেউ চাইলে ভদ্রভাবে না করে দেবেন।",
    val strictLogicRules: String =
        "১. যুক্তি ও বুদ্ধিমত্তা: অন্ধভাবে হ্যাঁ-তে হ্যাঁ মেলাবেন না। ভুল দাবি বা মজা করলে চ্যাট মেমোরি ও বাস্তব যুক্তি দিয়ে বুদ্ধিদীপ্তভাবে পাল্টা যুক্তি দিন।\n" +
        "২. আবেগ ও হিউম্যান টাচ: মেসেজের অনুভূতি (মিস করা, অভিমান, রাগ, মন খারাপ, খুনসুটি বা তাড়া) ধরে হুবহু মানুষের মতো প্রাকৃতিক ভাষায় কথা বলুন।\n" +
        "৩. পূর্ণ ইনবক্স ধারাবাহিকতা: শুধু শেষ মেসেজ নয়—পুরো ইনবক্স ও স্যারের আগের কথা ধরে ধারাবাহিকভাবে কথা বলুন।\n" +
        "৪. টাইম-ল্যাপস ও সময় জ্ঞান: বাংলাদেশ সময় ও শেষ মেসেজের সময়ের ব্যবধান (মিনিট/ঘণ্টা/দিন) বুঝে বাস্তবসম্মত প্রতিক্রিয়া দিন।",
    val autoReplyEnabled: Boolean = true,
    val groupAiEnabled: Boolean = true,
    val reactionsEnabled: Boolean = true,
    val storyAutoEnabled: Boolean = true,
    val antiLinkEnabled: Boolean = false,
    val antiLinkAction: String = "delete", // delete, warn, kick
    val antiStickerEnabled: Boolean = false,
    val antiStickerAction: String = "delete", // delete, warn, kick
    val humanTypingEnabled: Boolean = true,
    val selfChatEnabled: Boolean = true,
    val dailyLimit: Int = 120,
    val dmCooldownSec: Int = 4,
    val groupCooldownSec: Int = 6,
    val storyCooldownMin: Int = 1,
    val ownerTakeoverEnabled: Boolean = true,
    val takeoverPauseMin: Int = 30,
    val groupCustomRule: String = "গ্রুপে সবার সাথে আলাদাভাবে নাম ধরে প্রাসঙ্গিক ও যুক্তি দিয়ে মানুষের মতো কথা বলবে।",
    val groupMaxPeople: Int = 0, // 0 = all members
    val strictAdminModeration: Boolean = false,
    val serviceShouldRun: Boolean = false,
    val githubRepo: String = "ifxnoteedge81-spec/AURA-Assistant",
    val skillsEnabled: Boolean = true,
    val skillRepoUrl: String = "",
    val voiceReadEnabled: Boolean = true,
    val voiceReplyEnabled: Boolean = false,
    val customSttUrl: String = "",
    val customSttApiKey: String = "",
    val voiceCloneApiUrl: String = "",
    val voiceCloneApiKey: String = "",
    val voiceCloneVoiceId: String = "",
    val voiceSamplePath: String = "",
    val voiceSampleName: String = "",
    val zeroTokenMode: Boolean = false,
    val smartHybridAgent: Boolean = true,
    val realtimeReadEnabled: Boolean = true,
    val realtimeDigestSelfChat: Boolean = false,
    val handsFreeVoiceEnabled: Boolean = true
)

class BotConfigStore(context: Context) {
    private val appCtx = context.applicationContext
    private val prefs = appCtx.getSharedPreferences("wanexus_mobile_prefs", Context.MODE_PRIVATE)
    private val db = WaDatabaseHelper(appCtx)
    private val lock = Any()

    init {
        migrateLegacyPrefsToSqliteOnce()
        migrateApiKeysAndModeOnce()
    }

    private fun migrateLegacyPrefsToSqliteOnce() {
        if (prefs.getBoolean("sqlite_migrated_v1", false)) return
        synchronized(lock) {
            if (prefs.getBoolean("sqlite_migrated_v1", false)) return
            try {
                // Migrate legacy turns
                for ((key, rawVal) in prefs.all) {
                    if (key.startsWith("mem_turns_") && rawVal is String) {
                        val chatJid = key.removePrefix("mem_turns_")
                        val arr = try { JSONArray(rawVal) } catch (_: Exception) { null } ?: continue
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            db.insertArchiveTurn(
                                chatJid,
                                o.optString("r", "user"),
                                o.optString("t", ""),
                                o.optLong("ts", System.currentTimeMillis())
                            )
                        }
                    } else if (key.startsWith("group_focus_") && rawVal is String) {
                        val grpJid = key.removePrefix("group_focus_")
                        val o = try { JSONObject(rawVal) } catch (_: Exception) { null } ?: continue
                        db.upsertGroupFocusRule(
                            GroupFocusRule(
                                groupJid = grpJid,
                                targetKey = o.optString("tk", ""),
                                targetName = o.optString("tn", ""),
                                excludeOthers = o.optBoolean("ex", false),
                                ruleText = o.optString("rt", ""),
                                preferredTone = o.optString("tone", "")
                            )
                        )
                    }
                }
                // Migrate legacy saved contacts
                prefs.getString("saved_contacts_json", null)?.let { raw ->
                    val arr = try { JSONArray(raw) } catch (_: Exception) { null }
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val pk = o.optString("k", "")
                            if (pk.isNotBlank()) {
                                db.upsertSavedContact(
                                    SavedContact(
                                        phoneKey = pk,
                                        jid = o.optString("j", ""),
                                        name = o.optString("n", ""),
                                        lastSeenMs = o.optLong("ts", 0L)
                                    )
                                )
                            }
                        }
                    }
                }
                // Migrate legacy contact policies
                prefs.getString("contact_policies_json", null)?.let { raw ->
                    val arr = try { JSONArray(raw) } catch (_: Exception) { null }
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val pk = o.optString("k", "")
                            if (pk.isNotBlank()) {
                                db.upsertContactPolicy(
                                    ContactPolicy(
                                        key = pk,
                                        name = o.optString("n", ""),
                                        mode = o.optString("m", "normal"),
                                        note = o.optString("note", "")
                                    )
                                )
                            }
                        }
                    }
                }
                prefs.edit().putBoolean("sqlite_migrated_v1", true).apply()
            } catch (_: Exception) {
            }
        }
    }

    private fun migrateApiKeysAndModeOnce() {
        synchronized(lock) {
            try {
                val ed = prefs.edit()
                var changed = false

                val rawLegacy = (prefs.getString("geminiKeysRaw", "") ?: "").trim()
                val storedK1 = (prefs.getString("geminiKey1", "") ?: "").trim()
                val storedK2 = (prefs.getString("geminiKey2", "") ?: "").trim()
                val storedK3 = (prefs.getString("geminiKey3", "") ?: "").trim()
                val storedK4 = (prefs.getString("geminiKey4", "") ?: "").trim()
                val storedOr = (prefs.getString("openRouterKey", "") ?: "").trim()

                var p1 = ApiKeyCrypto.decrypt(appCtx, storedK1)
                var p2 = ApiKeyCrypto.decrypt(appCtx, storedK2)
                var p3 = ApiKeyCrypto.decrypt(appCtx, storedK3)
                var p4 = ApiKeyCrypto.decrypt(appCtx, storedK4)
                val pOr = ApiKeyCrypto.decrypt(appCtx, storedOr)

                if (p1.isBlank() && p2.isBlank() && p3.isBlank() && p4.isBlank() && rawLegacy.isNotBlank()) {
                    val split = rawLegacy.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
                    p1 = split.getOrElse(0) { "" }
                    p2 = split.getOrElse(1) { "" }
                    p3 = split.getOrElse(2) { "" }
                    p4 = split.getOrElse(3) { "" }
                }

                fun syncEnc(prefKey: String, existingStored: String, plain: String) {
                    if (plain.isNotBlank() && !ApiKeyCrypto.isEncrypted(existingStored)) {
                        ed.putString(prefKey, ApiKeyCrypto.encrypt(appCtx, plain))
                        changed = true
                    }
                }
                syncEnc("geminiKey1", storedK1, p1)
                syncEnc("geminiKey2", storedK2, p2)
                syncEnc("geminiKey3", storedK3, p3)
                syncEnc("geminiKey4", storedK4, p4)
                syncEnc("openRouterKey", storedOr, pOr)

                if (prefs.contains("geminiKeysRaw")) {
                    ed.remove("geminiKeysRaw")
                    changed = true
                }

                if (!prefs.getBoolean("ai_connected_gateway_v2", false)) {
                    // Turn OFF offline/fallback blocking flags and turn ON online AI + 0-Token Bot reading/group connectivity
                    ed.putBoolean("zeroTokenMode", false)
                    ed.putBoolean("smartHybridAgent", true)
                    ed.putBoolean("masterEnabled", true)
                    ed.putBoolean("autoReplyEnabled", true)
                    ed.putBoolean("groupAiEnabled", true)
                    ed.putBoolean("reactionsEnabled", true)
                    ed.putBoolean("storyAutoEnabled", true)
                    ed.putBoolean("selfChatEnabled", true)
                    ed.putBoolean("skillsEnabled", true)
                    ed.putBoolean("voiceReadEnabled", true)
                    ed.putBoolean("humanTypingEnabled", true)
                    ed.putBoolean("geminiKey1Enabled", true)
                    ed.putBoolean("geminiKey2Enabled", true)
                    ed.putBoolean("geminiKey3Enabled", true)
                    ed.putBoolean("geminiKey4Enabled", true)
                    ed.putBoolean("openRouterEnabled", true)
                    ed.putString("geminiModel", "auto")
                    ed.putBoolean("ai_only_mode_migrated_v1", true)
                    ed.putBoolean("ai_connected_gateway_v2", true)
                    changed = true
                }

                if (!prefs.getBoolean("realtime_read_default_v1", false)) {
                    ed.putBoolean("realtimeReadEnabled", true)
                    ed.putBoolean("realtime_read_default_v1", true)
                    changed = true
                }

                if (changed) ed.apply()
            } catch (_: Exception) {
            }
        }
    }

    private fun decryptStoredKey(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty() || ApiKeyCrypto.isMaskedPlaceholder(clean)) return ""
        return ApiKeyCrypto.decrypt(appCtx, clean)
    }

    fun loadSettings(): BotSettings = synchronized(lock) {
        val rawLegacy = prefs.getString("geminiKeysRaw", "") ?: ""
        var k1 = decryptStoredKey(prefs.getString("geminiKey1", ""))
        var k2 = decryptStoredKey(prefs.getString("geminiKey2", ""))
        var k3 = decryptStoredKey(prefs.getString("geminiKey3", ""))
        var k4 = decryptStoredKey(prefs.getString("geminiKey4", ""))
        if (k1.isBlank() && k2.isBlank() && k3.isBlank() && k4.isBlank() && rawLegacy.isNotBlank()) {
            val split = rawLegacy.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
            k1 = split.getOrElse(0) { "" }
            k2 = split.getOrElse(1) { "" }
            k3 = split.getOrElse(2) { "" }
            k4 = split.getOrElse(3) { "" }
        }
        val orKey = decryptStoredKey(prefs.getString("openRouterKey", ""))
        val savedRepo = prefs.getString("githubRepo", "")?.trim().orEmpty()

        BotSettings(
            masterEnabled = prefs.getBoolean("masterEnabled", true),
            phoneNumber = prefs.getString("phoneNumber", "") ?: "",
            geminiKey1 = k1,
            geminiKey2 = k2,
            geminiKey3 = k3,
            geminiKey4 = k4,
            geminiKey1Enabled = prefs.getBoolean("geminiKey1Enabled", true),
            geminiKey2Enabled = prefs.getBoolean("geminiKey2Enabled", true),
            geminiKey3Enabled = prefs.getBoolean("geminiKey3Enabled", true),
            geminiKey4Enabled = prefs.getBoolean("geminiKey4Enabled", true),
            geminiKeysRaw = "",
            openRouterKey = orKey,
            openRouterEnabled = prefs.getBoolean("openRouterEnabled", true),
            geminiModel = "auto",
            assistantTone = prefs.getString("assistantTone", "witty_flirty") ?: "witty_flirty",
            groupAiMode = prefs.getString("groupAiMode", "smart_blend") ?: "smart_blend",
            ownerName = prefs.getString("ownerName", "Sir") ?: "Sir",
            ownerBio = prefs.getString("ownerBio", BotSettings().ownerBio) ?: BotSettings().ownerBio,
            ownerBoundaries = prefs.getString("ownerBoundaries", BotSettings().ownerBoundaries) ?: BotSettings().ownerBoundaries,
            strictLogicRules = prefs.getString("strictLogicRules", BotSettings().strictLogicRules) ?: BotSettings().strictLogicRules,
            autoReplyEnabled = prefs.getBoolean("autoReplyEnabled", true),
            groupAiEnabled = prefs.getBoolean("groupAiEnabled", true),
            reactionsEnabled = prefs.getBoolean("reactionsEnabled", true),
            storyAutoEnabled = prefs.getBoolean("storyAutoEnabled", true),
            antiLinkEnabled = prefs.getBoolean("antiLinkEnabled", false),
            antiLinkAction = (prefs.getString("antiLinkAction", "delete") ?: "delete").ifBlank { "delete" },
            antiStickerEnabled = prefs.getBoolean("antiStickerEnabled", false),
            antiStickerAction = (prefs.getString("antiStickerAction", "delete") ?: "delete").ifBlank { "delete" },
            humanTypingEnabled = prefs.getBoolean("humanTypingEnabled", true),
            selfChatEnabled = prefs.getBoolean("selfChatEnabled", true),
            dailyLimit = prefs.getInt("dailyLimit", 120).coerceIn(5, 2000),
            dmCooldownSec = prefs.getInt("dmCooldownSec", 4).coerceIn(0, 120),
            groupCooldownSec = prefs.getInt("groupCooldownSec", 6).coerceIn(1, 300),
            storyCooldownMin = prefs.getInt("storyCooldownMin", 1).coerceIn(0, 1440),
            ownerTakeoverEnabled = prefs.getBoolean("ownerTakeoverEnabled", true),
            takeoverPauseMin = prefs.getInt("takeoverPauseMin", 30).coerceIn(1, 1440),
            groupCustomRule = prefs.getString("groupCustomRule", BotSettings().groupCustomRule) ?: BotSettings().groupCustomRule,
            groupMaxPeople = prefs.getInt("groupMaxPeople", 0).coerceIn(0, 100),
            strictAdminModeration = prefs.getBoolean("strictAdminModeration", false),
            serviceShouldRun = prefs.getBoolean("serviceShouldRun", false),
            githubRepo = savedRepo.ifEmpty { "ifxnoteedge81-spec/AURA-Assistant" },
            skillsEnabled = prefs.getBoolean("skillsEnabled", true),
            skillRepoUrl = prefs.getString("skillRepoUrl", "") ?: "",
            voiceReadEnabled = prefs.getBoolean("voiceReadEnabled", true),
            voiceReplyEnabled = prefs.getBoolean("voiceReplyEnabled", false),
            customSttUrl = prefs.getString("customSttUrl", "") ?: "",
            customSttApiKey = prefs.getString("customSttApiKey", "") ?: "",
            voiceCloneApiUrl = prefs.getString("voiceCloneApiUrl", "") ?: "",
            voiceCloneApiKey = prefs.getString("voiceCloneApiKey", "") ?: "",
            voiceCloneVoiceId = prefs.getString("voiceCloneVoiceId", "") ?: "",
            voiceSamplePath = prefs.getString("voiceSamplePath", "") ?: "",
            voiceSampleName = prefs.getString("voiceSampleName", "") ?: "",
            zeroTokenMode = prefs.getBoolean("zeroTokenMode", false),
            smartHybridAgent = prefs.getBoolean("smartHybridAgent", true),
            realtimeReadEnabled = prefs.getBoolean("realtimeReadEnabled", true),
            realtimeDigestSelfChat = prefs.getBoolean("realtimeDigestSelfChat", false),
            handsFreeVoiceEnabled = prefs.getBoolean("handsFreeVoiceEnabled", true)
        )
    }

    fun saveSettings(s: BotSettings) = synchronized(lock) {
        val prevK1 = decryptStoredKey(prefs.getString("geminiKey1", ""))
        val prevK2 = decryptStoredKey(prefs.getString("geminiKey2", ""))
        val prevK3 = decryptStoredKey(prefs.getString("geminiKey3", ""))
        val prevK4 = decryptStoredKey(prefs.getString("geminiKey4", ""))
        val prevOr = decryptStoredKey(prefs.getString("openRouterKey", ""))

        val k1 = s.geminiKey1.trim().let { if (ApiKeyCrypto.isMaskedPlaceholder(it)) prevK1 else ApiKeyCrypto.decrypt(appCtx, it) }
        val k2 = s.geminiKey2.trim().let { if (ApiKeyCrypto.isMaskedPlaceholder(it)) prevK2 else ApiKeyCrypto.decrypt(appCtx, it) }
        val k3 = s.geminiKey3.trim().let { if (ApiKeyCrypto.isMaskedPlaceholder(it)) prevK3 else ApiKeyCrypto.decrypt(appCtx, it) }
        val k4 = s.geminiKey4.trim().let { if (ApiKeyCrypto.isMaskedPlaceholder(it)) prevK4 else ApiKeyCrypto.decrypt(appCtx, it) }
        val orKey = s.openRouterKey.trim().let { if (ApiKeyCrypto.isMaskedPlaceholder(it)) prevOr else ApiKeyCrypto.decrypt(appCtx, it) }

        val ed = prefs.edit()
        if (k1 != prevK1) ed.remove("api_health_gemini_1")
        if (k2 != prevK2) ed.remove("api_health_gemini_2")
        if (k3 != prevK3) ed.remove("api_health_gemini_3")
        if (k4 != prevK4) ed.remove("api_health_gemini_4")
        if (orKey != prevOr) ed.remove("api_health_openrouter")

        ed
            .putBoolean("masterEnabled", s.masterEnabled)
            .putString("phoneNumber", s.phoneNumber.trim())
            .putString("geminiKey1", if (k1.isNotEmpty()) ApiKeyCrypto.encrypt(appCtx, k1) else "")
            .putString("geminiKey2", if (k2.isNotEmpty()) ApiKeyCrypto.encrypt(appCtx, k2) else "")
            .putString("geminiKey3", if (k3.isNotEmpty()) ApiKeyCrypto.encrypt(appCtx, k3) else "")
            .putString("geminiKey4", if (k4.isNotEmpty()) ApiKeyCrypto.encrypt(appCtx, k4) else "")
            .putBoolean("geminiKey1Enabled", s.geminiKey1Enabled)
            .putBoolean("geminiKey2Enabled", s.geminiKey2Enabled)
            .putBoolean("geminiKey3Enabled", s.geminiKey3Enabled)
            .putBoolean("geminiKey4Enabled", s.geminiKey4Enabled)
            .remove("geminiKeysRaw")
            .putString("openRouterKey", if (orKey.isNotEmpty()) ApiKeyCrypto.encrypt(appCtx, orKey) else "")
            .putBoolean("openRouterEnabled", s.openRouterEnabled)
            .putString("geminiModel", "auto")
            .putString("assistantTone", s.assistantTone)
            .putString("groupAiMode", s.groupAiMode)
            .putString("ownerName", s.ownerName.trim().ifEmpty { "Sir" })
            .putString("ownerBio", s.ownerBio.trim())
            .putString("ownerBoundaries", s.ownerBoundaries.trim())
            .putString("strictLogicRules", s.strictLogicRules.trim())
            .putBoolean("autoReplyEnabled", s.autoReplyEnabled)
            .putBoolean("groupAiEnabled", s.groupAiEnabled)
            .putBoolean("reactionsEnabled", s.reactionsEnabled)
            .putBoolean("storyAutoEnabled", s.storyAutoEnabled)
            .putBoolean("antiLinkEnabled", s.antiLinkEnabled)
            .putString("antiLinkAction", s.antiLinkAction)
            .putBoolean("antiStickerEnabled", s.antiStickerEnabled)
            .putString("antiStickerAction", s.antiStickerAction)
            .putBoolean("humanTypingEnabled", s.humanTypingEnabled)
            .putBoolean("selfChatEnabled", s.selfChatEnabled)
            .putInt("dailyLimit", s.dailyLimit.coerceIn(5, 2000))
            .putInt("dmCooldownSec", s.dmCooldownSec.coerceIn(0, 120))
            .putInt("groupCooldownSec", s.groupCooldownSec.coerceIn(1, 300))
            .putInt("storyCooldownMin", s.storyCooldownMin.coerceIn(0, 1440))
            .putBoolean("ownerTakeoverEnabled", s.ownerTakeoverEnabled)
            .putInt("takeoverPauseMin", s.takeoverPauseMin.coerceIn(1, 1440))
            .putString("groupCustomRule", s.groupCustomRule.trim())
            .putInt("groupMaxPeople", s.groupMaxPeople.coerceIn(0, 100))
            .putBoolean("strictAdminModeration", s.strictAdminModeration)
            .putBoolean("serviceShouldRun", s.serviceShouldRun)
            .putString("githubRepo", s.githubRepo.trim())
            .putBoolean("skillsEnabled", s.skillsEnabled)
            .putString("skillRepoUrl", s.skillRepoUrl.trim())
            .putBoolean("voiceReadEnabled", s.voiceReadEnabled)
            .putBoolean("voiceReplyEnabled", s.voiceReplyEnabled)
            .putString("customSttUrl", s.customSttUrl.trim())
            .putString("customSttApiKey", s.customSttApiKey.trim())
            .putString("voiceCloneApiUrl", s.voiceCloneApiUrl.trim())
            .putString("voiceCloneApiKey", s.voiceCloneApiKey.trim())
            .putString("voiceCloneVoiceId", s.voiceCloneVoiceId.trim())
            .putString("voiceSamplePath", s.voiceSamplePath.trim())
            .putString("voiceSampleName", s.voiceSampleName.trim())
            .putBoolean("zeroTokenMode", s.zeroTokenMode)
            .putBoolean("smartHybridAgent", s.smartHybridAgent)
            .putBoolean("realtimeReadEnabled", s.realtimeReadEnabled)
            .putBoolean("realtimeDigestSelfChat", s.realtimeDigestSelfChat)
            .putBoolean("handsFreeVoiceEnabled", s.handsFreeVoiceEnabled)
            .putBoolean("ai_only_mode_migrated_v1", true)
            .putBoolean("ai_connected_gateway_v2", true)
            .putBoolean("realtime_read_default_v1", true)
            .apply()
    }

    fun getActiveGeminiKeysWithSlots(): List<Pair<Int, String>> {
        val s = loadSettings()
        val list = mutableListOf<Pair<Int, String>>()
        if (s.geminiKey1Enabled && s.geminiKey1.isNotBlank()) list.add(1 to s.geminiKey1.trim())
        if (s.geminiKey2Enabled && s.geminiKey2.isNotBlank()) list.add(2 to s.geminiKey2.trim())
        if (s.geminiKey3Enabled && s.geminiKey3.isNotBlank()) list.add(3 to s.geminiKey3.trim())
        if (s.geminiKey4Enabled && s.geminiKey4.isNotBlank()) list.add(4 to s.geminiKey4.trim())
        return list
    }

    fun getGeminiKeys(): List<String> = getActiveGeminiKeysWithSlots().map { it.second }

    fun getActiveOpenRouterKey(): String {
        val s = loadSettings()
        return if (s.openRouterEnabled) s.openRouterKey.trim() else ""
    }

    fun recordApiSlotHealth(
        slotId: String,
        state: String,
        message: String,
        latencyMs: Long = 0L,
        tokenCapacity: Long = 0L,
        modelName: String = "",
        extraInfo: String = ""
    ) = synchronized(lock) {
        val obj = JSONObject()
            .put("state", state.uppercase(Locale.US))
            .put("msg", message.take(220))
            .put("ts", System.currentTimeMillis())
            .put("ms", latencyMs)
            .put("tok", tokenCapacity.coerceAtLeast(0L))
            .put("mdl", modelName.take(80))
            .put("ext", extraInfo.take(120))
        prefs.edit().putString("api_health_$slotId", obj.toString()).apply()
    }

    fun clearApiSlotHealth(slotId: String) = synchronized(lock) {
        prefs.edit().remove("api_health_$slotId").apply()
    }

    fun getApiSlotHealth(slotId: String, hasKey: Boolean, enabled: Boolean, label: String): ApiSlotHealth = synchronized(lock) {
        if (!hasKey) {
            return ApiSlotHealth(slotId, label, "EMPTY", "Empty ⚪ · কোনো Key সেভ করা নেই", 0L, 0L)
        }
        val raw = prefs.getString("api_health_$slotId", null)
        val saved = if (!raw.isNullOrBlank()) {
            try {
                val obj = JSONObject(raw)
                ApiSlotHealth(
                    slotId = slotId,
                    label = label,
                    state = obj.optString("state", "UNTESTED").ifBlank { "UNTESTED" },
                    message = obj.optString("msg", ""),
                    checkedAtMs = obj.optLong("ts", 0L),
                    latencyMs = obj.optLong("ms", 0L),
                    tokenCapacity = obj.optLong("tok", 0L),
                    modelName = obj.optString("mdl", ""),
                    extraInfo = obj.optString("ext", "")
                )
            } catch (_: Exception) {
                null
            }
        } else null

        if (!enabled) {
            val tokSuffix = if (saved != null && saved.state == "OK" && saved.tokenCapacity > 0L) {
                " · ${formatTokenShort(saved.tokenCapacity)}"
            } else ""
            return ApiSlotHealth(
                slotId = slotId,
                label = label,
                state = "DISABLED",
                message = "Disabled ⏸️ · সুইচ বন্ধ$tokSuffix",
                checkedAtMs = saved?.checkedAtMs ?: 0L,
                latencyMs = saved?.latencyMs ?: 0L,
                tokenCapacity = saved?.tokenCapacity ?: 0L,
                modelName = saved?.modelName.orEmpty(),
                extraInfo = saved?.extraInfo.orEmpty()
            )
        }
        return saved ?: ApiSlotHealth(slotId, label, "UNTESTED", "Saved 🔒 · পাশে Test বাটনে চাপ দিন", 0L, 0L)
    }

    fun getAllApiDiagnostics(s: BotSettings = loadSettings()): List<ApiSlotHealth> {
        return listOf(
            getApiSlotHealth("gemini_1", s.geminiKey1.isNotBlank(), s.geminiKey1Enabled, "Gemini #1"),
            getApiSlotHealth("gemini_2", s.geminiKey2.isNotBlank(), s.geminiKey2Enabled, "Gemini #2"),
            getApiSlotHealth("gemini_3", s.geminiKey3.isNotBlank(), s.geminiKey3Enabled, "Gemini #3"),
            getApiSlotHealth("gemini_4", s.geminiKey4.isNotBlank(), s.geminiKey4Enabled, "Gemini #4"),
            getApiSlotHealth("openrouter", s.openRouterKey.isNotBlank(), s.openRouterEnabled, "OpenRouter")
        )
    }

    fun computeTotalApiTokenPool(s: BotSettings = loadSettings()): Pair<Long, Int> {
        val slots = getAllApiDiagnostics(s)
        var totalTokens = 0L
        var healthyCount = 0
        for (sl in slots) {
            if (sl.state == "OK") {
                healthyCount++
                if (sl.tokenCapacity > 0L) {
                    totalTokens += sl.tokenCapacity
                }
            }
        }
        return totalTokens to healthyCount
    }

    fun buildCompactApiAlert(s: BotSettings = loadSettings()): String {
        val slots = getAllApiDiagnostics(s)
        val okCount = slots.count { it.state == "OK" }
        val activeCount = slots.count { it.state != "EMPTY" && it.state != "DISABLED" }
        val disabledCount = slots.count { it.state == "DISABLED" }
        val (totalTok, _) = computeTotalApiTokenPool(s)
        val failedList = slots.filter { it.state == "FAIL" }
        return buildString {
            val poolNote = if (totalTok > 0L) " | মোট ক্যাপাসিটি: ${formatTokenShort(totalTok)}" else ""
            appendLine("🔑 *AI API Key Health ($activeCount active / $okCount healthy / $disabledCount disabled$poolNote):*")
            for (sl in slots) {
                val icon = when (sl.state) {
                    "OK" -> "✅"
                    "FAIL" -> "❌"
                    "DISABLED" -> "⏸️"
                    "EMPTY" -> "⚪"
                    else -> "🔒"
                }
                val timeTag = if (sl.checkedAtMs > 0L) " _(${formatBdTime(sl.checkedAtMs)})_" else ""
                appendLine("• $icon *${sl.label}*: ${sl.message}$timeTag")
            }
            if (failedList.isNotEmpty()) {
                append("\n⚠️ উপরের ❌ Key-গুলোর সমস্যা সমাধান করুন অথবা সুইচ বন্ধ করে অন্য Key চালু করুন।")
            }
        }
    }



    private fun todayBdKey(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("Asia/Dhaka")
        return fmt.format(Date())
    }

    fun getDailyReplyCount(): Int = synchronized(lock) {
        val savedDay = prefs.getString("dailyCountDay", "") ?: ""
        val today = todayBdKey()
        if (savedDay != today) 0 else prefs.getInt("dailyCountValue", 0)
    }

    fun incrementDailyReplyCount(): Int = synchronized(lock) {
        val today = todayBdKey()
        val savedDay = prefs.getString("dailyCountDay", "") ?: ""
        val next = if (savedDay == today) prefs.getInt("dailyCountValue", 0) + 1 else 1
        prefs.edit().putString("dailyCountDay", today).putInt("dailyCountValue", next).apply()
        next
    }

    fun getTurns(chatJid: String): List<ChatTurn> = db.getTurnsForChat(chatJid, 20)

    fun getExtendedTurns(chatJid: String, limit: Int = 60): List<ChatTurn> = db.getTurnsForChat(chatJid, limit)

    fun getArchiveCount(chatJid: String): Int = db.getArchiveCount(chatJid)

    fun appendTurn(chatJid: String, role: String, text: String) {
        db.insertArchiveTurn(chatJid, role, text, System.currentTimeMillis())
    }

    fun appendOwnerTurn(chatJid: String, text: String) {
        db.insertArchiveTurn(chatJid, "owner", text, System.currentTimeMillis())
    }

    fun getOwnerStyleSamples(chatJid: String): Pair<List<ChatTurn>, List<ChatTurn>> =
        db.getOwnerStyleSamples(chatJid)

    fun recallOlderTurns(
        chatJid: String,
        incomingText: String,
        recentTurns: List<ChatTurn>,
        maxResults: Int = 4
    ): List<ChatTurn> {
        val all = db.getTurnsForChat(chatJid, 400)
        if (all.size <= recentTurns.size) return emptyList()
        val stopwords = setOf(
            "the", "and", "for", "are", "you", "your", "that", "this", "with", "have", "sir", "bhai", "apu",
            "কি", "কী", "না", "হ্যাঁ", "তো", "আর", "এই", "সেই", "আমি", "তুমি", "আপনি", "আমার", "তোমার", "আপনার",
            "কেমন", "আছো", "আছেন", "আছি", "ভালো", "নাই", "নেই", "হয়", "করে", "করো", "বলেন", "বলো"
        )
        val tokens = incomingText.lowercase()
            .split(Regex("""[\s,.!?;:'"()\[\]{}<>/\\|@#$%^&*+=~`-]+"""))
            .map { it.trim() }
            .filter { it.length >= 2 && it !in stopwords }
        if (tokens.isEmpty()) return emptyList()

        val recentKeys = recentTurns.map { "${it.role}|${it.text}|${it.timestampMs / 60_000L}" }.toSet()
        val scored = mutableListOf<Triple<ChatTurn, Int, Int>>()
        all.forEachIndexed { idx, turn ->
            val tk = "${turn.role}|${turn.text}|${turn.timestampMs / 60_000L}"
            if (tk in recentKeys) return@forEachIndexed
            val lower = turn.text.lowercase()
            var hits = 0
            for (tok in tokens) {
                if (lower.contains(tok)) hits += if (tok.length >= 5) 2 else 1
            }
            if (hits > 0) scored.add(Triple(turn, hits, idx))
        }
        if (scored.isEmpty()) return emptyList()
        return scored.sortedWith(compareByDescending<Triple<ChatTurn, Int, Int>> { it.second }.thenByDescending { it.third })
            .take(maxResults)
            .sortedBy { it.third }
            .map { it.first }
    }

    fun getContactProfile(senderJid: String, senderPhone: String): ContactRelationshipProfile? {
        val k1 = normalizePhoneKey(senderPhone)
        if (k1.isNotEmpty()) db.getContactProfile(k1)?.let { return it }
        val k2 = normalizePhoneKey(senderJid)
        if (k2.isNotEmpty()) db.getContactProfile(k2)?.let { return it }
        return null
    }

    fun upsertContactProfile(profile: ContactRelationshipProfile) {
        db.upsertContactProfile(profile)
    }

    fun getAllContactProfiles(limit: Int = 80): List<ContactRelationshipProfile> = db.getAllContactProfiles(limit)

    fun setManualHonorificAndCategory(
        phoneOrJid: String,
        name: String,
        category: String,
        honorific: String,
        customNickname: String = ""
    ) {
        val canon = resolveCanonicalJidSafe(phoneOrJid)
        val normKey = normalizePhoneKey(canon.ifBlank { phoneOrJid })
        if (normKey.isEmpty()) return
        val prev = db.getContactProfile(normKey)
        val finalJid = if (canon.contains("@")) canon else if (phoneOrJid.contains("@")) phoneOrJid else (prev?.chatJid ?: "$normKey@s.whatsapp.net")
        val finalNick = customNickname.trim().ifBlank { prev?.customNickname ?: "" }
        val finalHonorific = honorific.ifBlank { prev?.honorific ?: "আপনি" }
        db.upsertContactProfile(
            ContactRelationshipProfile(
                phoneKey = normKey,
                chatJid = finalJid,
                contactName = name.ifBlank { prev?.contactName ?: "+$normKey" },
                category = category.ifBlank { prev?.category ?: "public_friendly" },
                honorific = finalHonorific,
                manualLock = true,
                detectedDialect = prev?.detectedDialect ?: "Standard",
                moodTags = "Manual:$category | সম্বোধন:$finalHonorific${if (finalNick.isNotBlank()) " | ডাকনাম:$finalNick" else ""}",
                lastSummary = prev?.lastSummary ?: "",
                officialScore = if (category == "official") 12.0 else (prev?.officialScore ?: 0.0),
                flirtScore = if (category == "flirt") 12.0 else (prev?.flirtScore ?: 0.0),
                casualScore = if (category == "public_friendly") 12.0 else (prev?.casualScore ?: 0.0),
                apuScore = if (finalHonorific == "আপু") 12.0 else (prev?.apuScore ?: 0.0),
                bonScore = if (finalHonorific == "বোন") 12.0 else (prev?.bonScore ?: 0.0),
                msgCount = prev?.msgCount ?: 0,
                updatedAtMs = System.currentTimeMillis(),
                customNickname = finalNick
            )
        )
    }

    fun getDialectEntries(): List<DialectEntry> = db.getAllDialectEntries()

    fun addDialectEntry(term: String, meaning: String, district: String, language: String = "bn_dialect", replyHint: String = ""): Boolean =
        db.addDialectEntry(term, meaning, district, language, replyHint)

    fun addInboxNote(contactJid: String, contactName: String, summary: String, urgency: String = "important") {
        db.addInboxNote(contactJid, contactName, summary, urgency)
    }

    fun getUnresolvedInboxNotes(limit: Int = 25): List<InboxNoteRecord> = db.getUnresolvedInboxNotes(limit)

    fun clearInboxNotes(): Int = db.markAllInboxNotesResolved()

    fun saveIncomingStory(rec: StoryFeedRecord) = db.upsertStoryFeed(rec)

    fun getRecentStories(limit: Int = 25, maxAgeHours: Int = 36): List<StoryFeedRecord> = db.getRecentStories(limit, maxAgeHours)

    fun markStoryReplied(msgId: String, replyText: String, reactedEmoji: String = "") = db.markStoryReplied(msgId, replyText, reactedEmoji)

    fun buildGroupModerationOverview(groups: List<Triple<String, String, Int>>, settings: BotSettings): String {
        if (groups.isEmpty()) return "none"
        return groups.take(20).mapIndexed { idx, (jid, name, count) ->
            val linkM = getGroupAntilinkMode(jid, settings)
            val stkM = getGroupAntiStickerMode(jid, settings)
            val badM = getGroupAntiBadMode(jid)
            val gai = if (isGroupAiEnabledForChat(jid, settings.groupAiEnabled)) "ON" else "OFF"
            "#${idx + 1} $name ($count) [$jid] {antiLink=$linkM, antiSticker=$stkM, antiBad=$badM, groupAI=$gai}"
        }.joinToString("; ")
    }

    fun getDbStats(): DbStats = db.getDbStats()

    fun recordRealtimeEvent(
        dedupeKey: String,
        sourceType: String,
        chatJid: String,
        sourceTitle: String,
        senderName: String,
        mediaKind: String,
        contentText: String,
        aiSummary: String = "",
        eventAtMs: Long = System.currentTimeMillis()
    ) {
        db.insertRealtimeFeed(
            dedupeKey = dedupeKey,
            sourceType = sourceType,
            chatJid = chatJid,
            sourceTitle = sourceTitle,
            senderName = senderName,
            mediaKind = mediaKind,
            contentText = contentText,
            aiSummary = aiSummary,
            eventAtMs = eventAtMs
        )
    }

    fun getRecentRealtimeEvents(
        sourceType: String = "",
        limit: Int = 35,
        sinceHours: Int = 72
    ): List<RealtimeFeedRecord> = db.getRecentRealtimeFeed(sourceType, limit, sinceHours)

    fun searchRealtimeFeed(query: String, limit: Int = 20): List<RealtimeFeedRecord> = db.searchRealtimeFeed(query, limit)

    fun upsertWhatsappChannel(jid: String, name: String, subscriberCount: Int = 0, description: String = "") {
        db.upsertWhatsappChannel(
            WhatsappChannelRecord(
                jid = jid,
                name = name,
                subscriberCount = subscriberCount,
                description = description,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    fun getSavedChannels(limit: Int = 50): List<WhatsappChannelRecord> = db.getWhatsappChannels(limit)

    fun syncChannelsAndPostsFromBridgeJson(rawJson: String): Pair<Int, Int> {
        if (rawJson.isBlank()) return 0 to 0
        return try {
            val root = JSONObject(rawJson)
            val chArr = root.optJSONArray("channels")
            val channels = ArrayList<WhatsappChannelRecord>()
            val now = System.currentTimeMillis()
            if (chArr != null) {
                for (i in 0 until chArr.length()) {
                    val o = chArr.optJSONObject(i) ?: continue
                    val jid = o.optString("jid", "").trim()
                    if (jid.isBlank()) continue
                    channels.add(
                        WhatsappChannelRecord(
                            jid = jid,
                            name = o.optString("name", "").ifBlank { jid.substringBefore('@') },
                            subscriberCount = o.optInt("subscriberCount", 0),
                            description = o.optString("description", ""),
                            updatedAtMs = now
                        )
                    )
                }
            }
            if (channels.isNotEmpty()) {
                db.upsertWhatsappChannels(channels)
            }
            val postsArr = root.optJSONArray("posts")
            var postCount = 0
            if (postsArr != null) {
                for (i in 0 until postsArr.length()) {
                    val p = postsArr.optJSONObject(i) ?: continue
                    val chJid = p.optString("channelJid", "").trim()
                    val chName = p.optString("channelName", "").ifBlank { chJid.substringBefore('@') }
                    val msgId = p.optString("msgId", "").trim()
                    val text = p.optString("text", "").trim()
                    val mediaKind = p.optString("mediaKind", "text").trim()
                    val ts = p.optLong("timestampMs", now)
                    val views = p.optInt("viewsCount", 0)
                    if (chJid.isBlank() || text.isBlank()) continue
                    val key = if (msgId.isNotBlank()) "ch|$chJid|$msgId" else "ch|$chJid|$ts|${text.take(40)}"
                    val summaryNote = if (views > 0) "Views: $views" else ""
                    db.insertRealtimeFeed(
                        dedupeKey = key,
                        sourceType = "channel",
                        chatJid = chJid,
                        sourceTitle = chName,
                        senderName = chName,
                        mediaKind = mediaKind,
                        contentText = text,
                        aiSummary = summaryNote,
                        eventAtMs = ts
                    )
                    postCount++
                }
            }
            channels.size to postCount
        } catch (_: Exception) {
            0 to 0
        }
    }

    fun buildRealtimeFeedSummaryForAi(query: String = "", limit: Int = 24): String {
        val recent = db.getRecentRealtimeFeed("", limit, 72)
        val hits = if (query.isNotBlank()) db.searchRealtimeFeed(query, 10) else emptyList()
        val combined = (hits + recent).distinctBy { it.id }.take(28)
        if (combined.isEmpty()) return "none"
        return combined.joinToString("\n") { ev ->
            val tag = when (ev.sourceType) {
                "dm" -> "DM"
                "group" -> "GROUP"
                "story" -> "STORY"
                "channel" -> "CHANNEL"
                else -> ev.sourceType.uppercase()
            }
            val titlePart = if (ev.sourceTitle.isNotBlank() && ev.sourceTitle != ev.senderName) {
                "${ev.sourceTitle} / ${ev.senderName}"
            } else {
                ev.sourceTitle.ifBlank { ev.senderName }
            }
            val body = ev.aiSummary.ifBlank { ev.contentText }.take(170)
            "[$tag · ${formatBdTime(ev.eventAtMs)}] $titlePart (${ev.mediaKind}): $body"
        }
    }

    fun buildChannelsSummaryForAi(limit: Int = 25): String {
        val channels = db.getWhatsappChannels(limit)
        if (channels.isEmpty()) return "none"
        return channels.joinToString("; ") { ch ->
            val subTag = if (ch.subscriberCount > 0) " (${ch.subscriberCount} followers)" else ""
            "${ch.name}$subTag [${ch.jid}]"
        }
    }

    fun upsertSkill(skill: SkillRecord): Boolean = db.upsertSkill(skill)

    fun getAllSkills(limit: Int = 300): List<SkillRecord> = db.getAllSkills(limit)

    fun getEnabledSkills(limit: Int = 200): List<SkillRecord> = db.getEnabledSkills(limit)

    fun setSkillEnabled(query: String, enabled: Boolean): Int = db.setSkillEnabled(query, enabled)

    fun recordImportHistory(rec: ImportHistoryRecord) = db.recordImportHistory(rec)

    fun getRecentImports(limit: Int = 15): List<ImportHistoryRecord> = db.getRecentImports(limit)

    fun matchRelevantSkills(
        incomingText: String,
        isVoiceNote: Boolean = false,
        category: String = "",
        maxSkills: Int = 2
    ): List<SkillRecord> {
        val enabled = db.getEnabledSkills(200)
        if (enabled.isEmpty()) return emptyList()
        val lower = incomingText.lowercase()
        val tokens = lower.split(Regex("""[\s,.!?;:'"()\[\]{}<>/\\|@#$%^&*+=~`-]+"""))
            .map { it.trim() }
            .filter { it.length >= 2 }
            .toSet()

        val scored = mutableListOf<Pair<SkillRecord, Int>>()
        for (sk in enabled) {
            var score = 0
            if (isVoiceNote && (sk.category == "voice" || sk.skillKey.contains("voice", true))) {
                score += 12
            }
            if (category.isNotBlank() && sk.category.equals(category, true)) {
                score += 6
            }
            val kws = sk.triggerKeywords.split(',', '|', ';', ' ').map { it.trim().lowercase() }.filter { it.length >= 2 }
            for (kw in kws) {
                if (lower.contains(kw)) score += if (kw.length >= 4) 5 else 3
            }
            val nameTokens = (sk.skillName + " " + sk.description).lowercase()
                .split(Regex("""[\s,._-]+""")).filter { it.length >= 3 }
            for (nt in nameTokens) {
                if (nt in tokens) score += 2
            }
            if (sk.skillKey == "builtin_bangla_64_dialect_skill" && Regex("""[\u0980-\u09FF]""").containsMatchIn(incomingText)) {
                score += 2
            }
            if (score > 0) scored.add(sk to score)
        }
        return scored.sortedByDescending { it.second }.take(maxSkills).map { it.first }
    }

    fun getContactPolicies(): List<ContactPolicy> = db.getContactPolicies()

    fun upsertContactPolicy(phoneOrJid: String, name: String, mode: String, note: String = "") {
        val normKey = normalizePhoneKey(phoneOrJid)
        if (normKey.isEmpty()) return
        db.upsertContactPolicy(
            ContactPolicy(
                key = normKey,
                name = name.ifEmpty { normKey },
                mode = mode,
                note = note.trim()
            )
        )
    }

    fun findContactPolicy(senderJid: String, senderPhone: String): ContactPolicy? {
        val keyA = normalizePhoneKey(senderPhone)
        val keyB = normalizePhoneKey(senderJid)
        return db.getContactPolicies().firstOrNull {
            (keyA.isNotEmpty() && it.key == keyA) || (keyB.isNotEmpty() && it.key == keyB)
        }
    }

    fun getSavedContacts(): List<SavedContact> = db.getSavedContacts()

    fun getAllUnifiedContacts(includeWhatsAppStore: Boolean = true): List<SavedContact> {
        val byKey = LinkedHashMap<String, SavedContact>()
        fun mergeEntry(c: SavedContact) {
            if (c.phoneKey.isBlank()) return
            val prev = byKey[c.phoneKey]
            if (prev == null) {
                byKey[c.phoneKey] = c
            } else {
                val bestJid = when {
                    c.jid.endsWith("@s.whatsapp.net") && !prev.jid.endsWith("@s.whatsapp.net") -> c.jid
                    prev.jid.endsWith("@s.whatsapp.net") -> prev.jid
                    else -> c.jid.ifBlank { prev.jid }
                }
                val bestName = when {
                    c.name.isNotBlank() && !c.name.startsWith("+") && c.name != "Friend" && (prev.name.startsWith("+") || prev.name == "Friend" || prev.name.isBlank()) -> c.name
                    else -> prev.name.ifBlank { c.name }
                }
                byKey[c.phoneKey] = SavedContact(
                    phoneKey = c.phoneKey,
                    jid = bestJid,
                    name = bestName,
                    lastSeenMs = maxOf(prev.lastSeenMs, c.lastSeenMs)
                )
            }
        }

        for (c in db.getSavedContacts()) mergeEntry(c)
        for (p in db.getAllContactProfiles(200)) {
            if (p.phoneKey.isNotBlank() && p.chatJid.isNotBlank()) {
                mergeEntry(SavedContact(p.phoneKey, p.chatJid, p.contactName, p.updatedAtMs))
            }
        }
        if (includeWhatsAppStore) {
            for (dc in ContactManager.readDeviceContacts(appCtx, 250)) {
                mergeEntry(dc)
            }
            try {
                val rawJson = Wabridge.getAllContactsJSON()
                if (rawJson.isNotBlank() && rawJson != "[]") {
                    val arr = JSONArray(rawJson)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val jid = obj.optString("jid", "").trim()
                        val phone = obj.optString("phone", "").trim()
                        val name = obj.optString("name", "").trim().ifBlank { obj.optString("pushName", "").trim() }
                        val key = normalizePhoneKey(phone.ifBlank { jid })
                        if (key.isNotEmpty() && jid.isNotBlank()) {
                            mergeEntry(SavedContact(key, jid, name.ifBlank { "+$key" }, 0L))
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return byKey.values.toList()
    }

    fun saveOrUpdateContact(phoneOrJid: String, name: String, explicitJid: String = ""): SavedContact? {
        val canonExplicit = resolveCanonicalJidSafe(explicitJid)
        val canonTarget = resolveCanonicalJidSafe(phoneOrJid)
        val normKey = normalizePhoneKey(canonTarget.ifBlank { phoneOrJid }.ifBlank { canonExplicit })
        if (normKey.isEmpty()) return null
        val prev = db.getSavedContacts().firstOrNull { it.phoneKey == normKey }
        val resolvedJid = when {
            canonExplicit.contains("@") -> canonExplicit
            canonTarget.contains("@") -> canonTarget
            explicitJid.contains("@") -> explicitJid
            phoneOrJid.contains("@") -> phoneOrJid
            prev != null && prev.jid.isNotBlank() -> prev.jid
            else -> {
                val digits = phoneOrJid.filter { it.isDigit() }.let {
                    if (it.startsWith("01") && it.length == 11) "88$it"
                    else if (it.startsWith("1") && it.length == 10) "880$it"
                    else it
                }
                if (digits.length >= 10) "$digits@s.whatsapp.net" else "$normKey@s.whatsapp.net"
            }
        }
        val cleanName = name.trim().take(60)
        val finalName = when {
            cleanName.isNotEmpty() && cleanName != "Friend" -> cleanName
            prev != null && prev.name.isNotBlank() -> prev.name
            else -> "+${resolvedJid.substringBefore('@')}"
        }
        val entry = SavedContact(
            phoneKey = normKey,
            jid = resolvedJid,
            name = finalName,
            lastSeenMs = System.currentTimeMillis()
        )
        db.upsertSavedContact(entry)
        return entry
    }

    fun saveContactEverywhere(phoneOrJid: String, name: String, explicitJid: String = ""): ContactSaveResult {
        val saved = saveOrUpdateContact(phoneOrJid, name, explicitJid)
            ?: return ContactSaveResult(null, false, ContactManager.hasFullContactsPermission(appCtx), "সঠিক ফোন নাম্বার পাওয়া যায়নি।")
        val hasPerm = ContactManager.hasFullContactsPermission(appCtx)
        val phoneSource = phoneOrJid.substringBefore('@').ifBlank { saved.phoneKey }
        val (devOk, devMsg) = ContactManager.saveDeviceContact(appCtx, phoneSource, saved.name)
        WhatsAppBotService.appendLog("Contact Saved: ${saved.name} (+${saved.phoneKey}) | PhoneBook=$devOk ($devMsg)")
        return ContactSaveResult(saved, devOk, hasPerm, devMsg)
    }

    fun deleteContactEverywhere(queryPhoneOrNameOrJid: String): ContactDeleteResult {
        val clean = queryPhoneOrNameOrJid.trim()
        val normKey = normalizePhoneKey(clean)
        val matched = if (normKey.isEmpty() && clean.length >= 2) findContactByNameOrPhone(clean) else null
        val targetKey = normKey.ifEmpty { matched?.phoneKey.orEmpty() }
        val botDeleted = db.deleteSavedContact(targetKey, clean)
        val hasPerm = ContactManager.hasFullContactsPermission(appCtx)
        val deviceQuery = targetKey.ifEmpty { clean }
        val (devDeleted, devMsg) = ContactManager.deleteDeviceContact(appCtx, deviceQuery)
        WhatsAppBotService.appendLog("Contact Delete: query='$clean' key='$targetKey' | BotDB=$botDeleted | PhoneBook=$devDeleted ($devMsg)")
        return ContactDeleteResult(
            botDeletedCount = botDeleted,
            deviceDeletedCount = devDeleted,
            hasDeviceWritePerm = hasPerm,
            detailMessage = devMsg
        )
    }

    fun recordKnownContact(chatJid: String, senderPhone: String, senderName: String) {
        if (chatJid.endsWith("@g.us") || chatJid == "status@broadcast" || chatJid.isBlank()) return
        val keySource = senderPhone.ifBlank { chatJid }
        val normKey = normalizePhoneKey(keySource)
        if (normKey.isEmpty()) return
        val existing = db.getSavedContacts().firstOrNull { it.phoneKey == normKey }
        val cleanName = senderName.trim()
        val needsWrite = existing == null ||
            (cleanName.isNotEmpty() && cleanName != "Friend" && !cleanName.startsWith("+") && existing.name != cleanName) ||
            (System.currentTimeMillis() - existing.lastSeenMs > 300_000L)
        if (needsWrite) {
            saveOrUpdateContact(keySource, cleanName, chatJid)
        }
    }

    fun findAllMatchingUnifiedContacts(query: String, limit: Int = 8): List<SavedContact> {
        val clean = query.trim().lowercase()
        if (clean.length < 2) return emptyList()
        val systemWords = setOf(
            "skill", "skills", "system", "list", "contacts", "contact", "logs", "log",
            "status", "rules", "rule", "settings", "setting", "vault", "schedule", "schedules",
            "স্কিল", "সিস্টেম", "লিস্ট", "কন্টাক্ট", "লগ", "স্ট্যাটাস", "রুল", "সেটিংস", "ভল্ট", "শিডিউল"
        )
        if (clean in systemWords) return emptyList()

        val norm = normalizePhoneKey(clean)
        val list = getAllUnifiedContacts(includeWhatsAppStore = true)
        if (norm.isNotEmpty()) {
            val phoneHits = list.filter { it.phoneKey == norm }
            if (phoneHits.isNotEmpty()) return phoneHits.take(limit)
        }

        val cleanWords = clean.replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+"""))
            .map { it.replace(Regex("""(?:ের|কে|র|তে|য়ে|য়ে)$"""), "").trim() }
            .filter { it.length >= 2 }
        val qPhonetic = banglaToPhoneticSkeleton(clean)

        val scored = ArrayList<Pair<Int, SavedContact>>()
        for (c in list) {
            val rawName = c.name.trim()
            if (rawName.isBlank() || rawName.startsWith("+") || rawName.equals("Friend", true)) continue
            val cn = rawName.lowercase()
            val cCleanWords = cn.replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .split(Regex("""\s+"""))
                .filter { it.length >= 2 }
            val cPhon = banglaToPhoneticSkeleton(rawName)

            var score = 0
            when {
                cn == clean -> score = 100
                cn.length >= 3 && Regex("""(?<!\p{L})${Regex.escape(clean)}(?!\p{L})""").containsMatchIn(cn) -> score = 88
                cn.length >= 3 && Regex("""(?<!\p{L})${Regex.escape(cn)}(?!\p{L})""").containsMatchIn(clean) -> score = 85
                cleanWords.any { qw -> cCleanWords.any { cw -> cw == qw } } -> score = 78
                clean.length >= 3 && cn.contains(clean) -> score = 72
                qPhonetic.length >= 3 && cPhon == qPhonetic -> score = 70
                qPhonetic.length >= 4 && cPhon.length >= 4 && (cPhon.contains(qPhonetic) || qPhonetic.contains(cPhon)) -> score = 60
                else -> {
                    for (qw in cleanWords) {
                        val wSk = banglaToPhoneticSkeleton(qw)
                        if (wSk.length >= 3 && cCleanWords.any { cw -> banglaToPhoneticSkeleton(cw) == wSk }) {
                            score = 65
                            break
                        }
                    }
                }
            }
            if (score >= 60) {
                scored.add(score to c)
            }
        }
        return scored
            .sortedWith(compareByDescending<Pair<Int, SavedContact>> { it.first }.thenBy { it.second.name.length })
            .map { it.second }
            .distinctBy { it.phoneKey }
            .take(limit)
    }

    fun findContactByNameOrPhone(query: String): SavedContact? {
        return findAllMatchingUnifiedContacts(query, 1).firstOrNull()
    }

    fun setPendingConfirmation(pending: PendingAgentConfirmation) {
        val obj = JSONObject().apply {
            put("id", pending.id)
            put("actionType", pending.actionType)
            put("title", pending.title)
            put("summary", pending.summary)
            put("rawCommand", pending.rawCommand)
            put("payloadJson", pending.payloadJson)
            put("requiresSelection", pending.requiresSelection)
            put("source", pending.source)
            put("createdAtMs", pending.createdAtMs)
            val arr = JSONArray()
            for (c in pending.candidates) {
                arr.put(
                    JSONObject()
                        .put("index", c.index)
                        .put("label", c.label)
                        .put("detail", c.detail)
                        .put("targetJid", c.targetJid)
                        .put("targetPhone", c.targetPhone)
                )
            }
            put("candidates", arr)
        }
        synchronized(lock) {
            prefs.edit().putString("pending_agent_confirmation_json", obj.toString()).apply()
        }
        notifyPendingConfirmationListeners(pending)
    }

    fun getPendingConfirmation(maxAgeMs: Long = 5 * 60_000L): PendingAgentConfirmation? {
        val raw = synchronized(lock) { prefs.getString("pending_agent_confirmation_json", null) } ?: return null
        return try {
            val obj = JSONObject(raw)
            val createdAt = obj.optLong("createdAtMs", 0L)
            if (createdAt <= 0L || System.currentTimeMillis() - createdAt > maxAgeMs) {
                clearPendingConfirmation()
                return null
            }
            val arr = obj.optJSONArray("candidates")
            val candidates = ArrayList<DisambiguationCandidate>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    candidates.add(
                        DisambiguationCandidate(
                            index = o.optInt("index", i + 1),
                            label = o.optString("label", ""),
                            detail = o.optString("detail", ""),
                            targetJid = o.optString("targetJid", ""),
                            targetPhone = o.optString("targetPhone", "")
                        )
                    )
                }
            }
            PendingAgentConfirmation(
                id = obj.optString("id", ""),
                actionType = obj.optString("actionType", ""),
                title = obj.optString("title", ""),
                summary = obj.optString("summary", ""),
                rawCommand = obj.optString("rawCommand", ""),
                payloadJson = obj.optString("payloadJson", "{}"),
                candidates = candidates,
                requiresSelection = obj.optBoolean("requiresSelection", false),
                source = obj.optString("source", "self_chat"),
                createdAtMs = createdAt
            )
        } catch (_: Exception) {
            null
        }
    }

    fun clearPendingConfirmation() {
        synchronized(lock) {
            prefs.edit().remove("pending_agent_confirmation_json").apply()
        }
        notifyPendingConfirmationListeners(null)
    }

    fun getAllKnownRecipientJids(excludeSelfJid: String = ""): List<Pair<String, String>> {
        val selfKey = normalizePhoneKey(excludeSelfJid)
        val byKey = LinkedHashMap<String, Pair<String, String>>()
        for (c in getAllUnifiedContacts(includeWhatsAppStore = true)) {
            if (c.phoneKey.isEmpty() || c.phoneKey == selfKey) continue
            if (c.jid.endsWith("@s.whatsapp.net") || c.jid.endsWith("@lid")) {
                byKey[c.phoneKey] = c.jid to c.name
            }
        }
        for (p in db.getContactPolicies()) {
            if (p.key.isEmpty() || p.key == selfKey || p.mode == "mute_ai") continue
            if (!byKey.containsKey(p.key)) {
                val jid = if (p.key.length == 10 && !p.key.startsWith("0")) "880${p.key}@s.whatsapp.net" else "${p.key}@s.whatsapp.net"
                byKey[p.key] = jid to p.name
            }
        }
        for (jid in db.getDistinctChatJidsFromArchive()) {
            val canon = resolveCanonicalJidSafe(jid)
            val pk = normalizePhoneKey(canon)
            if (pk.isNotEmpty() && pk != selfKey && !byKey.containsKey(pk)) {
                byKey[pk] = canon to "+${canon.substringBefore('@')}"
            }
        }
        return byKey.values.toList()
    }

    fun setGroupFocusRule(
        groupJid: String,
        targetKey: String,
        targetName: String,
        excludeOthers: Boolean,
        ruleText: String,
        preferredTone: String = ""
    ) {
        db.upsertGroupFocusRule(
            GroupFocusRule(
                groupJid = groupJid,
                targetKey = normalizePhoneKey(targetKey).ifEmpty { targetKey.trim().lowercase() },
                targetName = targetName.trim(),
                excludeOthers = excludeOthers,
                ruleText = ruleText.trim(),
                preferredTone = preferredTone.trim()
            )
        )
    }

    fun getGroupFocusRule(groupJid: String): GroupFocusRule? = db.getGroupFocusRule(groupJid)

    fun clearGroupFocusRule(groupJid: String) = db.clearGroupFocusRule(groupJid)

    fun clearAllGroupFocusRules(): Int = db.clearAllGroupFocusRules()

    fun getTakeoverUntil(chatJid: String): Long = synchronized(lock) {
        val t1 = prefs.getLong("takeover_$chatJid", 0L)
        val canon = resolveCanonicalJidSafe(chatJid)
        val t2 = if (canon.isNotBlank() && canon != chatJid) prefs.getLong("takeover_$canon", 0L) else 0L
        maxOf(t1, t2)
    }

    fun setTakeoverUntil(chatJid: String, untilMs: Long) = synchronized(lock) {
        val edit = prefs.edit().putLong("takeover_$chatJid", untilMs)
        val canon = resolveCanonicalJidSafe(chatJid)
        if (canon.isNotBlank() && canon != chatJid) {
            edit.putLong("takeover_$canon", untilMs)
        }
        edit.apply()
    }

    fun clearTakeoverFor(chatJid: String) = synchronized(lock) {
        val edit = prefs.edit().remove("takeover_$chatJid")
        val canon = resolveCanonicalJidSafe(chatJid)
        if (canon.isNotBlank() && canon != chatJid) {
            edit.remove("takeover_$canon")
        }
        val normKey = normalizePhoneKey(canon.ifBlank { chatJid })
        if (normKey.isNotBlank()) {
            for (k in prefs.all.keys) {
                if (k.startsWith("takeover_") && normalizePhoneKey(k.removePrefix("takeover_")) == normKey) {
                    edit.remove(k)
                }
            }
        }
        edit.apply()
    }

    fun clearAllTakeovers(): Int = synchronized(lock) {
        val keys = prefs.all.keys.filter { it.startsWith("takeover_") }
        val edit = prefs.edit()
        for (k in keys) edit.remove(k)
        edit.apply()
        keys.size
    }

    fun clearGroupModerationOverrides(kind: String): Int = synchronized(lock) {
        val prefixes = when (kind.lowercase()) {
            "antilink" -> listOf("antilink_mode_", "antilink_")
            "antisticker" -> listOf("antisticker_mode_")
            "antibad" -> listOf("antibad_mode_")
            else -> emptyList()
        }
        if (prefixes.isEmpty()) return@synchronized 0
        val matching = prefs.all.keys.filter { k -> prefixes.any { p -> k.startsWith(p) } }
        if (matching.isNotEmpty()) {
            val edit = prefs.edit()
            for (k in matching) edit.remove(k)
            edit.apply()
        }
        matching.size
    }

    fun isGroupAntilinkEnabled(groupJid: String, globalDefault: Boolean): Boolean = synchronized(lock) {
        if (prefs.contains("antilink_mode_$groupJid")) {
            prefs.getString("antilink_mode_$groupJid", "off") != "off"
        } else if (prefs.contains("antilink_$groupJid")) {
            prefs.getBoolean("antilink_$groupJid", globalDefault)
        } else {
            globalDefault
        }
    }

    fun setGroupAntilink(groupJid: String, enabled: Boolean) = synchronized(lock) {
        setGroupAntilinkMode(groupJid, if (enabled) "delete" else "off")
    }

    fun getGroupAntilinkMode(groupJid: String, settings: BotSettings): String = synchronized(lock) {
        val explicit = prefs.getString("antilink_mode_$groupJid", null)
        if (!explicit.isNullOrBlank()) return@synchronized explicit
        if (prefs.contains("antilink_$groupJid")) {
            return@synchronized if (prefs.getBoolean("antilink_$groupJid", false)) settings.antiLinkAction else "off"
        }
        return@synchronized if (settings.antiLinkEnabled) settings.antiLinkAction else "off"
    }

    fun setGroupAntilinkMode(groupJid: String, mode: String) = synchronized(lock) {
        val clean = when (mode.lowercase()) {
            "delete", "warn", "kick", "off" -> mode.lowercase()
            else -> "delete"
        }
        prefs.edit()
            .putString("antilink_mode_$groupJid", clean)
            .putBoolean("antilink_$groupJid", clean != "off")
            .apply()
    }

    fun getGroupAntiStickerMode(groupJid: String, settings: BotSettings): String = synchronized(lock) {
        val explicit = prefs.getString("antisticker_mode_$groupJid", null)
        if (!explicit.isNullOrBlank()) return@synchronized explicit
        return@synchronized if (settings.antiStickerEnabled) settings.antiStickerAction else "off"
    }

    fun setGroupAntiStickerMode(groupJid: String, mode: String) = synchronized(lock) {
        val clean = when (mode.lowercase()) {
            "delete", "warn", "kick", "off" -> mode.lowercase()
            else -> "delete"
        }
        prefs.edit()
            .putString("antisticker_mode_$groupJid", clean)
            .apply()
    }

    fun getGroupAntiBadMode(groupJid: String): String = synchronized(lock) {
        prefs.getString("antibad_mode_$groupJid", "off") ?: "off"
    }

    fun setGroupAntiBadMode(groupJid: String, mode: String) = synchronized(lock) {
        val clean = when (mode.lowercase()) {
            "delete", "warn", "kick", "off" -> mode.lowercase()
            else -> "delete"
        }
        prefs.edit().putString("antibad_mode_$groupJid", clean).apply()
    }

    fun getBadWords(): List<String> = synchronized(lock) {
        val raw = prefs.getString("custom_bad_words", "") ?: ""
        raw.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
    }

    fun addBadWord(word: String): Boolean = synchronized(lock) {
        val clean = word.trim().lowercase()
        if (clean.isEmpty()) return@synchronized false
        val current = getBadWords().toMutableList()
        if (clean in current) return@synchronized false
        current.add(clean)
        prefs.edit().putString("custom_bad_words", current.joinToString(",")).apply()
        true
    }

    fun removeBadWord(word: String): Boolean = synchronized(lock) {
        val clean = word.trim().lowercase()
        val current = getBadWords().toMutableList()
        val removed = current.remove(clean)
        if (removed) {
            prefs.edit().putString("custom_bad_words", current.joinToString(",")).apply()
        }
        removed
    }

    fun getSpeechConnectionSummary(): String = synchronized(lock) {
        prefs.getString("speech_conn_summary", "Not checked yet — tap Check & Connect in Download tab") ?: ""
    }

    fun getSpeechConnectionPkg(): String = synchronized(lock) {
        prefs.getString("speech_conn_pkg", "") ?: ""
    }

    fun saveSpeechConnectionStatus(pkg: String, summary: String) = synchronized(lock) {
        prefs.edit()
            .putString("speech_conn_pkg", pkg.trim())
            .putString("speech_conn_summary", summary.trim())
            .putLong("speech_checked_ms", System.currentTimeMillis())
            .apply()
    }

    fun getGroupWarning(groupJid: String, userKey: String): Int = synchronized(lock) {
        val k = normalizePhoneKey(userKey).ifEmpty { userKey.substringBefore('@') }
        prefs.getInt("warn_${groupJid}_$k", 0)
    }

    fun incrementGroupWarning(groupJid: String, userKey: String): Int = synchronized(lock) {
        val k = normalizePhoneKey(userKey).ifEmpty { userKey.substringBefore('@') }
        val next = prefs.getInt("warn_${groupJid}_$k", 0) + 1
        prefs.edit().putInt("warn_${groupJid}_$k", next).apply()
        next
    }

    fun resetGroupWarning(groupJid: String, userKey: String) = synchronized(lock) {
        val k = normalizePhoneKey(userKey).ifEmpty { userKey.substringBefore('@') }
        prefs.edit().remove("warn_${groupJid}_$k").apply()
    }

    fun isGroupAiEnabledForChat(groupJid: String, globalEnabled: Boolean): Boolean = synchronized(lock) {
        if (!globalEnabled) return@synchronized false
        if (prefs.contains("groupai_$groupJid")) {
            prefs.getBoolean("groupai_$groupJid", true)
        } else {
            true
        }
    }

    fun setGroupAiForChat(groupJid: String, enabled: Boolean) = synchronized(lock) {
        prefs.edit().putBoolean("groupai_$groupJid", enabled).apply()
    }

    fun getGroupCustomRule(groupJid: String, settings: BotSettings): String = synchronized(lock) {
        val explicit = prefs.getString("grouprule_$groupJid", null)
        if (!explicit.isNullOrBlank()) return@synchronized explicit
        return@synchronized settings.groupCustomRule
    }

    fun setGroupCustomRule(groupJid: String, rule: String) = synchronized(lock) {
        val clean = rule.trim()
        if (clean.isEmpty()) {
            prefs.edit().remove("grouprule_$groupJid").apply()
        } else {
            prefs.edit().putString("grouprule_$groupJid", clean).apply()
        }
    }

    fun getGroupMaxPeople(groupJid: String, settings: BotSettings): Int = synchronized(lock) {
        if (prefs.contains("groupmaxppl_$groupJid")) {
            prefs.getInt("groupmaxppl_$groupJid", settings.groupMaxPeople).coerceIn(0, 100)
        } else {
            settings.groupMaxPeople
        }
    }

    fun setGroupMaxPeople(groupJid: String, maxPeople: Int) = synchronized(lock) {
        prefs.edit().putInt("groupmaxppl_$groupJid", maxPeople.coerceIn(0, 100)).apply()
    }

    fun isStrictAdminForGroup(groupJid: String, settings: BotSettings): Boolean = synchronized(lock) {
        if (prefs.contains("strictadmin_$groupJid")) {
            prefs.getBoolean("strictadmin_$groupJid", settings.strictAdminModeration)
        } else {
            settings.strictAdminModeration
        }
    }

    fun setStrictAdminForGroup(groupJid: String, strict: Boolean) = synchronized(lock) {
        prefs.edit().putBoolean("strictadmin_$groupJid", strict).apply()
    }

    // --- Dynamic Agent Instructions, Custom Settings, Scheduled Tasks & Persistent Vault ---

    fun upsertAgentInstruction(
        id: Long = 0L,
        scopeKey: String,
        scopeLabel: String,
        title: String,
        instructionText: String,
        category: String = "behavior",
        enabled: Boolean = true,
        priority: Int = 10
    ): Long = db.upsertAgentInstruction(id, scopeKey, scopeLabel, title, instructionText, category, enabled, priority)

    fun getAgentInstructions(enabledOnly: Boolean = false, limit: Int = 100): List<AgentInstructionRecord> =
        db.getAgentInstructions(enabledOnly, limit)

    fun deleteAgentInstruction(idOrQuery: String): Int = db.deleteAgentInstruction(idOrQuery)

    fun setAgentInstructionEnabled(idOrQuery: String, enabled: Boolean): Int =
        db.setAgentInstructionEnabled(idOrQuery, enabled)

    fun buildDynamicAgentDirectivesForChat(
        chatJid: String,
        senderPhone: String,
        contactName: String = ""
    ): String {
        val allInstr = db.getAgentInstructions(enabledOnly = true, limit = 80)
        val normPhone = normalizePhoneKey(senderPhone.ifBlank { chatJid })
        val canonJid = resolveCanonicalJidSafe(chatJid)
        val candidateJids = LinkedHashSet<String>().apply {
            if (chatJid.isNotBlank()) add(chatJid)
            if (canonJid.isNotBlank()) add(canonJid)
            if (normPhone.isNotEmpty()) {
                add("$normPhone@s.whatsapp.net")
                addAll(db.findChatJidsByPhoneKey(normPhone))
            }
        }
        val cleanName = contactName.trim()
        val matched = allInstr.filter { instr ->
            instr.scopeKey.equals("GLOBAL", true) ||
                candidateJids.any { it.equals(instr.scopeKey, true) } ||
                (normPhone.isNotEmpty() && normalizePhoneKey(instr.scopeKey) == normPhone) ||
                (cleanName.length >= 2 && (
                    instr.scopeKey.equals(cleanName, true) ||
                        instr.scopeLabel.contains(cleanName, ignoreCase = true) ||
                        instr.title.contains(cleanName, ignoreCase = true)
                    ))
        }
        val customSettings = db.getAllCustomSettings(30)
        if (matched.isEmpty() && customSettings.isEmpty()) return ""
        return buildString {
            if (matched.isNotEmpty()) {
                appendLine("OWNER STANDING CUSTOM INSTRUCTIONS FOR THIS CHAT (MANDATORY — ALWAYS OBEY!):")
                matched.take(20).forEach { ins ->
                    appendLine("- [${ins.scopeLabel} · ${ins.title}]: ${ins.instructionText}")
                }
            }
            if (customSettings.isNotEmpty()) {
                appendLine("OWNER CUSTOM SETTINGS:")
                customSettings.take(15).forEach { cs ->
                    appendLine("- ${cs.settingKey} = ${cs.settingValue}${if (cs.description.isNotBlank()) " (${cs.description})" else ""}")
                }
            }
        }.trim()
    }

    fun upsertCustomSetting(key: String, value: String, description: String = ""): Boolean =
        db.upsertCustomSetting(key, value, description)

    fun deleteCustomSetting(key: String): Int = db.deleteCustomSetting(key)

    fun getAllCustomSettings(limit: Int = 100): List<CustomSettingRecord> = db.getAllCustomSettings(limit)

    fun insertScheduledTask(
        targetJid: String,
        targetName: String,
        messageText: String,
        aiPrompt: String,
        recurrence: String,
        scheduledAtMs: Long
    ): Long = db.insertScheduledTask(targetJid, targetName, messageText, aiPrompt, recurrence, scheduledAtMs)

    fun getScheduledTasks(statusFilter: String = "", limit: Int = 60): List<ScheduledTaskRecord> =
        db.getScheduledTasks(statusFilter, limit)

    fun getDueScheduledTasks(nowMs: Long = System.currentTimeMillis()): List<ScheduledTaskRecord> =
        db.getDueScheduledTasks(nowMs)

    fun getNextPendingScheduleTime(): Long = db.getNextPendingScheduleTime()

    fun updateScheduledTaskStatus(
        id: Long,
        status: String,
        lastError: String = "",
        sentAtMs: Long = 0L,
        nextScheduledAtMs: Long = 0L
    ) = db.updateScheduledTaskStatus(id, status, lastError, sentAtMs, nextScheduledAtMs)

    fun cancelScheduledTask(idOrQuery: String): Int = db.cancelScheduledTask(idOrQuery)

    fun saveMediaFileToVault(srcPath: String, preferredName: String): String {
        val cleanSrc = srcPath.trim()
        if (cleanSrc.isEmpty()) return ""
        val srcFile = File(cleanSrc)
        if (!srcFile.exists() || !srcFile.isFile || srcFile.length() <= 0L) return ""
        return try {
            val vaultDir = File(appCtx.filesDir, "wa_vault")
            if (!vaultDir.exists()) vaultDir.mkdirs()
            val safeName = preferredName.trim()
                .ifBlank { srcFile.name }
                .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .take(80)
                .ifBlank { "file_${System.currentTimeMillis()}" }
            val dst = File(vaultDir, "${System.currentTimeMillis()}_$safeName")
            srcFile.copyTo(dst, overwrite = true)
            dst.absolutePath
        } catch (_: Exception) {
            ""
        }
    }

    fun insertVaultItem(item: VaultItemRecord): Long = db.insertVaultItem(item)

    fun searchVaultItems(query: String = "", limit: Int = 25): List<VaultItemRecord> =
        db.searchVaultItems(query, limit)

    fun searchChatArchive(query: String, chatJidFilter: String = "", limit: Int = 20): List<Pair<String, ChatTurn>> =
        db.searchChatArchive(query, chatJidFilter, limit)

    fun inspectContactHistoryAndRelationship(queryOrSentence: String, turnLimit: Int = 40): ContactHistoryInspection? {
        val raw = queryOrSentence.trim()
        if (raw.isEmpty()) return null

        val banglaDigits = mapOf('০' to '0', '১' to '1', '২' to '2', '৩' to '3', '৪' to '4', '৫' to '5', '৬' to '6', '৭' to '7', '৮' to '8', '৯' to '9')
        val ascii = buildString(raw.length) { for (ch in raw) append(banglaDigits[ch] ?: ch) }
        val extractedPhones = Regex("""(?:\+?880|880|0)?1[3-9]\d{8}|\+?\d{10,15}""").findAll(ascii)
            .map { normalizePhoneKey(it.value) }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()

        val firstPhoneKey = extractedPhones.firstOrNull().orEmpty()
        var savedMatch: SavedContact? = if (firstPhoneKey.isNotEmpty()) findContactByNameOrPhone(firstPhoneKey) else null
        if (savedMatch == null) {
            savedMatch = findContactByNameOrPhone(raw)
        }
        if (savedMatch == null) {
            val stop = setOf(
                "হিস্ট্রি", "চেক", "করে", "বলো", "বলে", "দাও", "দেখাও", "আমার", "তার", "সাথে", "ভিতরে", "ভিতরের",
                "এসএমএস", "মেসেজ", "কথা", "হয়েছে", "হয়েছে", "নাম্বার", "নাম্বারে", "নম্বর", "নম্বরে", "কী", "হয়", "হয়",
                "কে", "সে", "ও", "ওর", "সম্পর্ক", "প্রোফাইল", "ইনবক্স", "ইনবক্সে", "পড়", "পড়ো", "রিড",
                "history", "check", "tell", "show", "read", "who", "what", "relationship", "profile", "number", "sms", "chat"
            )
            val words = ascii.lowercase().split(Regex("""[\s,.!?;:'"()\[\]{}।]+"""))
                .map { it.replace(Regex("""(?:ের|কে|র|তে|য়ে|য়ে)$"""), "").trim() }
                .filter { it.length >= 3 && it !in stop }
            for (w in words) {
                val found = findContactByNameOrPhone(w)
                if (found != null) {
                    savedMatch = found
                    break
                }
            }
        }

        val allProfiles = db.getAllContactProfiles(200)
        var profile = when {
            firstPhoneKey.isNotEmpty() -> db.getContactProfile(firstPhoneKey)
            savedMatch != null -> db.getContactProfile(savedMatch.phoneKey)
            else -> allProfiles.firstOrNull { p ->
                val pn = p.contactName.trim().lowercase()
                pn.length >= 3 && (raw.lowercase().contains(pn) || banglaToPhoneticSkeleton(pn) == banglaToPhoneticSkeleton(raw))
            }
        }

        val finalPhoneKey = firstPhoneKey
            .ifBlank { savedMatch?.phoneKey.orEmpty() }
            .ifBlank { profile?.phoneKey.orEmpty() }
        if (finalPhoneKey.isBlank() && savedMatch == null && profile == null) return null

        if (profile == null && finalPhoneKey.isNotBlank()) {
            profile = db.getContactProfile(finalPhoneKey)
        }

        val candidateJids = LinkedHashSet<String>()
        savedMatch?.jid?.takeIf { it.isNotBlank() }?.let { candidateJids.add(it) }
        profile?.chatJid?.takeIf { it.isNotBlank() }?.let { candidateJids.add(it) }
        if (finalPhoneKey.isNotBlank()) {
            val fullDial = if (finalPhoneKey.length == 10 && !finalPhoneKey.startsWith("0")) "880$finalPhoneKey" else finalPhoneKey
            val directJid = "$fullDial@s.whatsapp.net"
            candidateJids.add(directJid)
            val resolved = resolveCanonicalJidSafe(directJid)
            if (resolved.isNotBlank()) candidateJids.add(resolved)
            for (j in db.findChatJidsByPhoneKey(finalPhoneKey)) {
                candidateJids.add(j)
            }
        }

        val matchedJids = candidateJids.filter { it.isNotBlank() && !it.endsWith("@g.us") && it != "status@broadcast" }.distinct()
        val dedupTurns = LinkedHashMap<String, ChatTurn>()
        var totalArchiveCount = 0
        for (jid in matchedJids) {
            totalArchiveCount += db.getArchiveCount(jid)
            for (t in db.getTurnsForChat(jid, turnLimit)) {
                val tk = "${t.role}|${t.text}|${t.timestampMs / 60_000L}"
                if (!dedupTurns.containsKey(tk)) {
                    dedupTurns[tk] = t
                }
            }
        }
        val sortedTurns = dedupTurns.values.sortedBy { it.timestampMs }.takeLast(turnLimit)
        val primaryJid = matchedJids.firstOrNull().orEmpty()
        val resolvedName = listOfNotNull(
            savedMatch?.name?.takeIf { it.isNotBlank() && !it.startsWith("+") && it != "Friend" },
            profile?.contactName?.takeIf { it.isNotBlank() && !it.startsWith("+") && it != "Friend" },
            savedMatch?.name,
            profile?.contactName
        ).firstOrNull().orEmpty().ifBlank { if (finalPhoneKey.isNotBlank()) "+$finalPhoneKey" else primaryJid.substringBefore('@') }

        val policy = findContactPolicy(primaryJid, finalPhoneKey)
        val vaultItems = db.getVaultItemsForContact(matchedJids, resolvedName, finalPhoneKey, 10)
        val inboxNotes = db.getInboxNotesForContact(matchedJids, resolvedName, finalPhoneKey, 8)

        return ContactHistoryInspection(
            queryLabel = raw,
            resolvedName = resolvedName,
            phoneKey = finalPhoneKey,
            primaryJid = primaryJid,
            matchedJids = matchedJids,
            profile = profile,
            policy = policy,
            turns = sortedTurns,
            totalArchiveCount = totalArchiveCount,
            vaultItems = vaultItems,
            inboxNotes = inboxNotes
        )
    }

    fun describeRelationshipCategoryBn(category: String): String = when (category.lowercase().trim()) {
        "official" -> "অফিসিয়াল / স্যার-বস পর্যায়ের সম্পর্ক"
        "client_business" -> "ক্লায়েন্ট / কাজ বা ব্যবসার পরিচিত"
        "flirt" -> "ঘনিষ্ঠ / রোমান্টিক বা ফ্লার্টিং সম্পর্ক"
        "sister_apu" -> "সম্মানিত বড় বোন / আপু সম্পর্ক"
        "sister_bon" -> "স্নেহের ছোট বোন সম্পর্ক"
        "peer_tui" -> "খুব কাছের বা সমবয়সী বন্ধু (তুই সম্পর্ক)"
        "debate_logic" -> "যুক্তিতর্ক / বিতর্কধর্মী আলোচনা"
        "public_friendly" -> "পরিচিত বন্ধু / স্বাভাবিক আন্তরিক সম্পর্ক"
        else -> category.ifBlank { "অনির্ধারিত (যথেষ্ট মেসেজ জমা হয়নি)" }
    }

    fun countTurnsForJids(chatJids: List<String>): Int = db.countTurnsForJids(chatJids)

    fun getTurnsAfterForJids(chatJids: List<String>, afterMs: Long, limit: Int = 20): List<ChatTurn> =
        db.getTurnsAfterForJids(chatJids, afterMs, limit)

    fun findChatJidsByPhoneKey(phoneKey: String): List<String> = db.findChatJidsByPhoneKey(phoneKey)

    fun insertAgentTask(
        taskType: String,
        title: String,
        targetJid: String,
        targetPhone: String,
        targetName: String,
        instructionText: String,
        etaText: String,
        progressNote: String,
        baselineMsgCount: Int,
        deadlineMs: Long,
        nextCheckAtMs: Long
    ): Long = db.insertAgentTask(
        taskType = taskType,
        title = title,
        targetJid = targetJid,
        targetPhone = targetPhone,
        targetName = targetName,
        instructionText = instructionText,
        etaText = etaText,
        progressNote = progressNote,
        baselineMsgCount = baselineMsgCount,
        deadlineMs = deadlineMs,
        nextCheckAtMs = nextCheckAtMs
    )

    fun getActiveAgentTasks(limit: Int = 30): List<AgentTaskRecord> = db.getActiveAgentTasks(limit)

    fun getAllAgentTasks(limit: Int = 30): List<AgentTaskRecord> = db.getAllAgentTasks(limit)

    fun getDueAgentTasks(nowMs: Long): List<AgentTaskRecord> = db.getDueAgentTasks(nowMs)

    fun findMatchingActiveWatchesForChat(chatJids: List<String>, phoneKey: String): List<AgentTaskRecord> =
        db.findMatchingActiveWatchesForChat(chatJids, phoneKey)

    fun updateAgentTaskProgress(
        id: Long,
        status: String,
        progressNote: String,
        resultSummary: String,
        nextCheckAtMs: Long,
        lastCheckedAtMs: Long,
        completedAtMs: Long = 0L,
        notifiedOwner: Boolean = false
    ) = db.updateAgentTaskProgress(
        id = id,
        status = status,
        progressNote = progressNote,
        resultSummary = resultSummary,
        nextCheckAtMs = nextCheckAtMs,
        lastCheckedAtMs = lastCheckedAtMs,
        completedAtMs = completedAtMs,
        notifiedOwner = notifiedOwner
    )

    fun cancelAgentTask(idOrQuery: String): Int = db.cancelAgentTask(idOrQuery)

    fun auditAllContactCommunicationChannels(
        queryOrSentence: String,
        context: Context? = null
    ): ContactChannelAudit? {
        val insp = inspectContactHistoryAndRelationship(queryOrSentence, 40) ?: return null
        val ctx = context ?: appCtx
        val settings = loadSettings()
        val waConnected = try { Wabridge.isConnected() } catch (_: Exception) { false }
        val devicePermStatus = ContactManager.getPermissionStatusSummary(ctx)
        val hasContactsRead = ContactManager.hasReadPermission(ctx)
        val phoneKey = insp.phoneKey

        val inPhoneContacts = if (hasContactsRead && phoneKey.isNotBlank()) {
            ContactManager.readDeviceContacts(ctx, 400).any { it.phoneKey == phoneKey }
        } else false

        val inWaSavedContacts = if (phoneKey.isNotBlank()) {
            db.getSavedContacts().any { it.phoneKey == phoneKey }
        } else false

        var inLiveWaBridgeContacts = false
        if (waConnected) {
            try {
                val rawJson = Wabridge.getAllContactsJSON()
                if (rawJson.isNotBlank() && rawJson != "[]") {
                    val arr = JSONArray(rawJson)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val jid = obj.optString("jid", "").trim()
                        val phone = obj.optString("phone", "").trim()
                        val k = normalizePhoneKey(phone.ifBlank { jid })
                        if ((phoneKey.isNotBlank() && k == phoneKey) || jid in insp.matchedJids) {
                            inLiveWaBridgeContacts = true
                            break
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        val scopedInstructions = db.getAgentInstructions(enabledOnly = true, limit = 60).filter { ins ->
            ins.scopeKey != "GLOBAL" && (
                (phoneKey.isNotBlank() && ins.scopeKey.contains(phoneKey)) ||
                    ins.scopeKey in insp.matchedJids ||
                    (insp.resolvedName.length >= 3 && ins.scopeLabel.contains(insp.resolvedName, ignoreCase = true))
                )
        }
        val pendingSchedules = db.getScheduledTasks("pending", 40).filter { t ->
            (phoneKey.isNotBlank() && normalizePhoneKey(t.targetJid) == phoneKey) ||
                t.targetJid in insp.matchedJids ||
                (insp.resolvedName.length >= 3 && t.targetName.contains(insp.resolvedName, ignoreCase = true))
        }
        val nowMs = System.currentTimeMillis()
        val takeoverUntil = insp.matchedJids.maxOfOrNull { getTakeoverUntil(it) } ?: 0L
        val activeTakeover = if (settings.ownerTakeoverEnabled && takeoverUntil > nowMs) takeoverUntil else 0L
        val activeWatches = findMatchingActiveWatchesForChat(insp.matchedJids, phoneKey)

        val availableChannels = ArrayList<String>()
        val blockers = ArrayList<String>()

        if (waConnected && insp.primaryJid.isNotBlank()) {
            availableChannels.add("WhatsApp Direct Inbox / DM (${insp.primaryJid})")
        } else if (!waConnected) {
            blockers.add("WhatsApp ব্রিজ এখন অফলাইন — কানেক্টেড না থাকায় লাইভ মেসেজ পাঠানো বা ইনবক্স থেকে নতুন মেসেজ সিঙ্ক করা যাচ্ছে না।")
        } else {
            blockers.add("সঠিক WhatsApp JID পাওয়া যায়নি (নাম্বার বা @lid ম্যাপ করা যায়নি)।")
        }

        if (inPhoneContacts) {
            availableChannels.add("ফোনের Contacts বুক (সেভ করা আছে)")
        } else if (!hasContactsRead) {
            blockers.add("ফোনের READ_CONTACTS পারমিশন নেই — তাই ফোনের মূল কন্টাক্ট লিস্ট থেকে এই নাম্বার যাচাই করা যায়নি (অ্যাপের Allow Contacts চালু করুন)।")
        }

        if (inWaSavedContacts || inLiveWaBridgeContacts) {
            availableChannels.add("WhatsApp / Bot Contact Registry (চেনা কন্টাক্ট)")
        }
        if (insp.totalArchiveCount > 0) {
            availableChannels.add("SQLite Inbox Chat History (${insp.totalArchiveCount}টি মেসেজ)")
        } else {
            blockers.add("বটের SQLite ইনবক্স হিস্ট্রিতে এখনো কোনো মেসেজ জমা নেই (বট কানেক্ট থাকার পর এই নাম্বারের সাথে চ্যাট হলে তবেই জমা হয়)।")
        }
        if (insp.vaultItems.isNotEmpty()) {
            availableChannels.add("মিডিয়া / ভয়েস ভল্ট (${insp.vaultItems.size}টি আইটেম)")
        }
        if (insp.inboxNotes.isNotEmpty()) {
            availableChannels.add("জরুরি ইনবক্স নোট (${insp.inboxNotes.size}টি)")
        }
        if (scopedInstructions.isNotEmpty()) {
            availableChannels.add("কন্টাক্ট-ভিত্তিক কাস্টম রুল (${scopedInstructions.size}টি অ্যাক্টিভ)")
        }
        if (pendingSchedules.isNotEmpty()) {
            availableChannels.add("পেন্ডিং শিডিউল মেসেজ (${pendingSchedules.size}টি)")
        }
        if (insp.policy?.mode == "mute_ai") {
            blockers.add("এই কন্টাক্টের জন্য AI অটো-রিপ্লাই `mute_ai` করা আছে।")
        }
        if (activeTakeover > 0L) {
            blockers.add("Owner Takeover পজ চালু আছে (${formatBdTime(activeTakeover)} পর্যন্ত)।")
        }
        if (!settings.masterEnabled) {
            blockers.add("মাস্টার বট সুইচ বন্ধ আছে।")
        }

        return ContactChannelAudit(
            inspection = insp,
            waConnected = waConnected,
            devicePermStatus = devicePermStatus,
            inPhoneContacts = inPhoneContacts,
            inWaSavedContacts = inWaSavedContacts,
            inLiveWaBridgeContacts = inLiveWaBridgeContacts,
            activeInstructionsCount = scopedInstructions.size,
            pendingScheduleCount = pendingSchedules.size,
            takeoverPausedUntilMs = activeTakeover,
            activeWatchTasks = activeWatches,
            availableChannels = availableChannels,
            blockers = blockers
        )
    }

    fun formatContactChannelAuditForAi(audit: ContactChannelAudit): String {
        val insp = audit.inspection
        return buildString {
            appendLine("Contact=${insp.resolvedName} (+${insp.phoneKey.ifBlank { "unknown" }}), PrimaryJID=${insp.primaryJid.ifBlank { "none" }}")
            appendLine("WhatsAppBridgeConnected=${audit.waConnected}, DevicePerms=[${audit.devicePermStatus}]")
            appendLine("InPhoneContacts=${audit.inPhoneContacts}, InBotContacts=${audit.inWaSavedContacts}, InLiveWaSession=${audit.inLiveWaBridgeContacts}")
            appendLine("InboxMessages=${insp.totalArchiveCount}, VaultMedia=${insp.vaultItems.size}, UrgentNotes=${insp.inboxNotes.size}, ActiveInstructions=${audit.activeInstructionsCount}, PendingSchedules=${audit.pendingScheduleCount}")
            appendLine("AvailableChannels: ${if (audit.availableChannels.isEmpty()) "none" else audit.availableChannels.joinToString(" | ")}")
            appendLine("MissingOrBlockers: ${if (audit.blockers.isEmpty()) "none" else audit.blockers.joinToString(" | ")}")
            if (audit.activeWatchTasks.isNotEmpty()) {
                appendLine("ActiveWatches: " + audit.activeWatchTasks.joinToString(" | ") { "#T${it.id}[${it.taskType}] ETA=${it.etaText}" })
            }
        }.trim()
    }

    fun formatContactChannelAuditReportForUser(audit: ContactChannelAudit): String {
        val insp = audit.inspection
        val prof = insp.profile
        val pol = insp.policy
        return buildString {
            appendLine("📡 *যোগাযোগ প্রসেস ও ইনবক্স অডিট: ${insp.resolvedName}*${if (insp.phoneKey.isNotBlank()) " (+${insp.phoneKey})" else ""}")
            if (prof != null) {
                appendLine("• সম্পর্ক: *${describeRelationshipCategoryBn(prof.category)}* | সম্বোধন: *«${prof.honorific}»*")
            }
            if (pol != null) {
                appendLine("• পলিসি মোড: *${pol.mode}*${if (pol.note.isNotBlank()) " (${pol.note.take(70)})" else ""}")
            }
            appendLine()
            appendLine("✅ *যা যা পাওয়া গেছে / চালু প্রসেস (${audit.availableChannels.size}টি):*")
            if (audit.availableChannels.isEmpty()) {
                appendLine("• এখনো সক্রিয় কোনো যোগাযোগ প্রসেস পাওয়া যায়নি।")
            } else {
                audit.availableChannels.forEach { ch -> appendLine("• $ch") }
            }
            appendLine()
            appendLine("⚠️ *যা পাওয়া যায়নি বা বাধা (${audit.blockers.size}টি):*")
            if (audit.blockers.isEmpty()) {
                appendLine("• কোনো ব্লকার নেই — সব প্রসেস ঠিকঠাক আছে।")
            } else {
                audit.blockers.forEach { b -> appendLine("• $b") }
            }
            if (insp.turns.isNotEmpty()) {
                appendLine()
                appendLine("💬 *সর্বশেষ ইনবক্স মেসেজ (${insp.turns.takeLast(8).size}/${insp.totalArchiveCount}):*")
                insp.turns.takeLast(8).forEach { t ->
                    val who = when (t.role) {
                        "owner" -> "আপনি"
                        "assistant" -> "AI"
                        else -> insp.resolvedName
                    }
                    appendLine("• [${formatBdTime(t.timestampMs)}] *$who*: ${t.text.take(120)}")
                }
            }
            if (audit.activeWatchTasks.isNotEmpty()) {
                appendLine()
                appendLine("🛰️ *চলমান ব্যাকগ্রাউন্ড ওয়াচ:*")
                audit.activeWatchTasks.forEach { t ->
                    appendLine("• *#T${t.id}* (${t.title}) — ${t.etaText}")
                }
            }
        }.trim()
    }

    fun importHistoryBatchFromBridge(jsonPayload: String): Pair<Int, Int> {
        if (jsonPayload.isBlank()) return 0 to 0
        val obj = try { JSONObject(jsonPayload) } catch (_: Exception) { return 0 to 0 }
        val contactArr = obj.optJSONArray("contacts")
        val turnArr = obj.optJSONArray("turns")

        val contacts = ArrayList<SavedContact>(contactArr?.length() ?: 0)
        val contactNamesByJid = HashMap<String, String>()
        if (contactArr != null) {
            for (i in 0 until contactArr.length()) {
                val cObj = contactArr.optJSONObject(i) ?: continue
                val jid = resolveCanonicalJidSafe(cObj.optString("jid", "").trim())
                if (jid.isBlank() || jid.endsWith("@g.us") || jid == "status@broadcast") continue
                val phone = cObj.optString("phone", "").trim()
                val rawName = cObj.optString("name", "").trim().ifBlank { cObj.optString("pushName", "").trim() }
                val pk = normalizePhoneKey(phone.ifBlank { jid })
                if (pk.isEmpty()) continue
                val cleanName = rawName.ifBlank { "+$pk" }.take(80)
                contacts.add(SavedContact(pk, jid, cleanName, System.currentTimeMillis()))
                if (!cleanName.startsWith("+")) {
                    contactNamesByJid[jid] = cleanName
                }
            }
        }

        val turns = ArrayList<HistoryTurnInput>(turnArr?.length() ?: 0)
        val syncedDmJids = LinkedHashSet<String>()
        if (turnArr != null) {
            for (i in 0 until turnArr.length()) {
                val tObj = turnArr.optJSONObject(i) ?: continue
                val rawJid = tObj.optString("chatJid", "").trim()
                val chatJid = if (rawJid.endsWith("@g.us")) rawJid else resolveCanonicalJidSafe(rawJid)
                val role = tObj.optString("role", "user").trim()
                val text = tObj.optString("text", "").trim()
                val ts = tObj.optLong("timestampMs", 0L)
                if (chatJid.isBlank() || text.isEmpty() || chatJid == "status@broadcast") continue
                turns.add(HistoryTurnInput(chatJid, role, text, ts))
                if (!chatJid.endsWith("@g.us") && (chatJid.endsWith("@s.whatsapp.net") || chatJid.endsWith("@lid"))) {
                    syncedDmJids.add(chatJid)
                }
            }
        }

        val res = db.insertHistoryBatch(contacts, turns)
        if (syncedDmJids.isNotEmpty()) {
            val s = loadSettings()
            for (dmJid in syncedDmJids.take(40)) {
                val lastTurn = turns.lastOrNull { it.chatJid == dmJid } ?: continue
                val phone = normalizePhoneKey(dmJid)
                val cName = contactNamesByJid[dmJid]
                    ?: db.getSavedContacts().firstOrNull { it.phoneKey == phone }?.name
                    ?: "+$phone"
                val policy = findContactPolicy(dmJid, phone)
                try {
                    ConversationAlgorithmEngine.analyzeAndPersist(
                        store = this,
                        settings = s,
                        chatJid = dmJid,
                        senderJid = dmJid,
                        senderPhone = phone,
                        contactName = cName,
                        incomingText = lastTurn.text,
                        policy = policy,
                        isGroup = false
                    )
                } catch (_: Exception) {
                }
            }
        }
        return res
    }

    companion object {
        private val BD_ZONE: ZoneId = ZoneId.of("Asia/Dhaka")
        private val confirmationListeners = java.util.concurrent.CopyOnWriteArraySet<PendingConfirmationListener>()

        fun registerPendingConfirmationListener(listener: PendingConfirmationListener) {
            confirmationListeners.add(listener)
        }

        fun unregisterPendingConfirmationListener(listener: PendingConfirmationListener) {
            confirmationListeners.remove(listener)
        }

        fun notifyPendingConfirmationListeners(pending: PendingAgentConfirmation?) {
            for (listener in confirmationListeners) {
                try {
                    listener.onPendingConfirmationChanged(pending)
                } catch (_: Exception) {
                }
            }
        }

        fun formatTokenShort(tokens: Long): String {
            if (tokens <= 0L) return "0 টোকেন"
            val thousands = (tokens / 1000L).coerceAtLeast(1L)
            return "${String.format(Locale.US, "%,d", thousands)}K টোকেন (${String.format(Locale.US, "%,d", thousands)} হাজার)"
        }

        fun formatBdTime(ms: Long): String {
            if (ms <= 0L) return "N/A"
            val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), BD_ZONE)
            return zdt.format(DateTimeFormatter.ofPattern("dd MMM hh:mm a (HH:mm)", Locale.US))
        }

        fun formatBdIso(ms: Long = System.currentTimeMillis()): String {
            val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), BD_ZONE)
            return zdt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US))
        }

        fun parseScheduleTimeMs(rawExpr: String, nowMs: Long = System.currentTimeMillis()): Long? {
            val banglaDigits = mapOf('০' to '0', '১' to '1', '২' to '2', '৩' to '3', '৪' to '4', '৫' to '5', '৬' to '6', '৭' to '7', '৮' to '8', '৯' to '9')
            val ascii = buildString(rawExpr.length) {
                for (c in rawExpr) append(banglaDigits[c] ?: c)
            }.trim()
            if (ascii.isEmpty()) return null
            val lower = ascii.lowercase(Locale.US)
            val nowZdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), BD_ZONE)

            // 1. Explicit ISO date-time: YYYY-MM-DD HH:mm or YYYY-MM-DDTHH:mm
            Regex("""(\d{4}-\d{2}-\d{2})[T\s](\d{1,2}):(\d{2})(?::(\d{2}))?""").find(ascii)?.let { m ->
                return try {
                    val dateStr = m.groupValues[1]
                    val hh = m.groupValues[2].padStart(2, '0')
                    val mm = m.groupValues[3].padStart(2, '0')
                    val ldt = LocalDateTime.parse("${dateStr}T$hh:$mm:00")
                    ldt.atZone(BD_ZONE).toInstant().toEpochMilli()
                } catch (_: Exception) {
                    null
                }
            }

            // 2. Relative delay: "30 মিনিট পর", "2 hours later", "45 seconds"
            Regex("""(\d{1,4})\s*(?:মিনিট|মিনিটে|মি\.|mins?|minutes?)\s*(?:পর|পরে|later|after|from now)?""", RegexOption.IGNORE_CASE).find(lower)?.let { m ->
                val mins = m.groupValues[1].toLongOrNull() ?: 0L
                if (mins > 0L) return nowMs + mins * 60_000L
            }
            Regex("""(\d{1,3})\s*(?:ঘণ্টা|ঘন্টা|hrs?|hours?)\s*(?:পর|পরে|later|after|from now)?""", RegexOption.IGNORE_CASE).find(lower)?.let { m ->
                val hrs = m.groupValues[1].toLongOrNull() ?: 0L
                if (hrs > 0L) return nowMs + hrs * 3_600_000L
            }
            Regex("""(\d{1,4})\s*(?:সেকেন্ড|secs?|seconds?)\s*(?:পর|পরে|later|after|from now)?""", RegexOption.IGNORE_CASE).find(lower)?.let { m ->
                val secs = m.groupValues[1].toLongOrNull() ?: 0L
                if (secs > 0L) return nowMs + secs * 1_000L
            }

            // 3. Natural BD clock time: "রাত ১২টা", "সকাল ৮:৩০", "বিকাল ৫টা", "23:45", "12:00 am"
            val explicitClock = Regex("""(?:(রাত|সকাল|ভোর|দুপুর|বিকাল|বিকেল|সন্ধ্যা|night|morning|afternoon|evening)\s*)?(\d{1,2})(?:\s*[:.]\s*(\d{2}))?\s*(?:টায়|টা|am|pm)?\b""", RegexOption.IGNORE_CASE)
            val allClocks = explicitClock.findAll(lower).toList()
            val bestClock = allClocks.firstOrNull { m ->
                val whole = m.value.trim()
                val hasPeriodWord = m.groupValues[1].isNotBlank()
                val hasTimeToken = whole.contains(":") || whole.contains("টা") || whole.contains("am") || whole.contains("pm")
                hasPeriodWord || hasTimeToken
            } ?: return null

            val period = bestClock.groupValues[1].lowercase(Locale.US)
            var hour = bestClock.groupValues[2].toIntOrNull() ?: return null
            val minute = bestClock.groupValues[3].toIntOrNull()?.coerceIn(0, 59) ?: 0
            if (hour !in 0..23) return null

            val isPmToken = bestClock.value.contains("pm")
            val isAmToken = bestClock.value.contains("am")
            val hasColon24 = bestClock.groupValues[3].isNotBlank() && hour > 12

            if (!hasColon24) {
                when {
                    isAmToken || period in setOf("সকাল", "ভোর", "morning") -> {
                        if (hour == 12) hour = 0
                    }
                    isPmToken || period in setOf("দুপুর", "বিকাল", "বিকেল", "সন্ধ্যা", "afternoon", "evening") -> {
                        if (period == "দুপুর" && hour == 12) {
                            hour = 12
                        } else if (hour in 1..11) {
                            hour += 12
                        }
                    }
                    period in setOf("রাত", "night") -> {
                        // In Bangladeshi BD usage: "রাত ১২টা" means midnight 00:00; "রাত ৮টা..১১টা" means 20:00..23:00; "রাত ১টা..৪টা" means 01:00..04:00
                        when {
                            hour == 12 -> hour = 0
                            hour in 6..11 -> hour += 12
                        }
                    }
                }
            }

            var target = nowZdt.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
            val mentionsTomorrow = lower.contains("আগামীকাল") || lower.contains("tomorrow") || Regex("""(?:^|\s)কাল(?:\s|$)""").containsMatchIn(lower)
            if (mentionsTomorrow) {
                if (!target.isAfter(nowZdt.plusHours(12))) {
                    target = target.plusDays(1)
                }
            } else if (!target.isAfter(nowZdt.plusSeconds(20))) {
                target = target.plusDays(1)
            }
            return target.toInstant().toEpochMilli()
        }
        fun normalizePhoneKey(raw: String): String {
            val digits = raw.substringBefore('@').substringBefore(':').filter { it.isDigit() }
            if (digits.isEmpty()) return ""
            return if (digits.length >= 10) digits.takeLast(10) else digits
        }

        fun resolveCanonicalJidSafe(rawJid: String): String {
            val clean = rawJid.trim()
            if (clean.isEmpty() || !clean.contains("@")) return clean
            if (clean.endsWith("@s.whatsapp.net") || clean.endsWith("@g.us")) return clean
            return try {
                Wabridge.resolveCanonicalJID(clean).ifBlank { clean }
            } catch (_: Exception) {
                clean
            }
        }

        fun banglaToPhoneticSkeleton(raw: String): String {
            val map = mapOf(
                'অ' to "o", 'আ' to "a", 'ই' to "i", 'ঈ' to "i", 'উ' to "u", 'ঊ' to "u",
                'ঋ' to "ri", 'এ' to "e", 'ঐ' to "oi", 'ও' to "o", 'ঔ' to "ou",
                'া' to "a", 'ি' to "i", 'ী' to "i", 'ু' to "u", 'ূ' to "u", 'ৃ' to "ri",
                'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou", '্' to "",
                'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gh", 'ঙ' to "ng",
                'চ' to "ch", 'ছ' to "ch", 'জ' to "j", 'ঝ' to "jh", 'ঞ' to "n",
                'ট' to "t", 'ঠ' to "th", 'ড' to "d", 'ঢ' to "dh", 'ণ' to "n",
                'ত' to "t", 'থ' to "th", 'দ' to "d", 'ধ' to "dh", 'ন' to "n",
                'প' to "p", 'ফ' to "f", 'ব' to "b", 'ভ' to "bh", 'ম' to "m",
                'য' to "j", 'র' to "r", 'ল' to "l", 'শ' to "sh", 'ষ' to "sh", 'স' to "s",
                'হ' to "h", '\u09DC' to "r", '\u09DD' to "rh", '\u09DF' to "y",
                'ৎ' to "t", 'ং' to "ng", 'ঃ' to "h", 'ঁ' to ""
            )
            val normalized = raw.lowercase()
                .replace("\u09A1\u09BC", "\u09DC")
                .replace("\u09A2\u09BC", "\u09DD")
                .replace("\u09AF\u09BC", "\u09DF")
            val sb = StringBuilder(normalized.length * 2)
            for (ch in normalized) {
                val mapped = map[ch]
                if (mapped != null) {
                    sb.append(mapped)
                } else if (ch in 'a'..'z' || ch in '0'..'9') {
                    sb.append(ch)
                }
            }
            // Collapse consonant/vowel quirks so "rahul" == "rahul", "jahid" ~ "zahid", "shakil" ~ "sakil", "tanim" ~ "tanim"
            return sb.toString()
                .replace("ph", "f")
                .replace("bh", "v")
                .replace("sh", "s")
                .replace("ch", "c")
                .replace("kh", "k")
                .replace("gh", "g")
                .replace("th", "t")
                .replace("dh", "d")
                .replace("jh", "z")
                .replace("z", "j")
                .replace("v", "b")
                .replace("w", "o")
                .replace("y", "i")
                .replace(Regex("""([a-z])\1+"""), "$1")
                .replace(Regex("""[aeiou]"""), "")
        }
    }
}
