package com.personal.utility

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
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
    val mode: String, // normal, long_engage, hold_wait, mute_ai
    val note: String
)

data class BotSettings(
    val masterEnabled: Boolean = true,
    val phoneNumber: String = "",
    val geminiKey1: String = "",
    val geminiKey2: String = "",
    val geminiKey3: String = "",
    val geminiKey4: String = "",
    val geminiKeysRaw: String = "",
    val openRouterKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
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
    val githubRepo: String = "ifxnoteedge81-spec/AURA-Assistant"
)

class BotConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("wanexus_mobile_prefs", Context.MODE_PRIVATE)
    private val lock = Any()

    fun loadSettings(): BotSettings = synchronized(lock) {
        val rawLegacy = prefs.getString("geminiKeysRaw", "") ?: ""
        var k1 = prefs.getString("geminiKey1", "") ?: ""
        var k2 = prefs.getString("geminiKey2", "") ?: ""
        var k3 = prefs.getString("geminiKey3", "") ?: ""
        var k4 = prefs.getString("geminiKey4", "") ?: ""
        if (k1.isBlank() && k2.isBlank() && k3.isBlank() && k4.isBlank() && rawLegacy.isNotBlank()) {
            val split = rawLegacy.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
            k1 = split.getOrElse(0) { "" }
            k2 = split.getOrElse(1) { "" }
            k3 = split.getOrElse(2) { "" }
            k4 = split.getOrElse(3) { "" }
        }
        val mergedRaw = listOf(k1, k2, k3, k4).filter { it.isNotBlank() }.joinToString(",")
        val savedRepo = prefs.getString("githubRepo", "")?.trim().orEmpty()

        BotSettings(
            masterEnabled = prefs.getBoolean("masterEnabled", true),
            phoneNumber = prefs.getString("phoneNumber", "") ?: "",
            geminiKey1 = k1,
            geminiKey2 = k2,
            geminiKey3 = k3,
            geminiKey4 = k4,
            geminiKeysRaw = mergedRaw.ifEmpty { rawLegacy },
            openRouterKey = prefs.getString("openRouterKey", "") ?: "",
            geminiModel = prefs.getString("geminiModel", "gemini-2.5-flash") ?: "gemini-2.5-flash",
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
            githubRepo = savedRepo.ifEmpty { "ifxnoteedge81-spec/AURA-Assistant" }
        )
    }

    fun saveSettings(s: BotSettings) = synchronized(lock) {
        val k1 = s.geminiKey1.trim()
        val k2 = s.geminiKey2.trim()
        val k3 = s.geminiKey3.trim()
        val k4 = s.geminiKey4.trim()
        val mergedRaw = listOf(k1, k2, k3, k4).filter { it.isNotEmpty() }.joinToString(",")
        prefs.edit()
            .putBoolean("masterEnabled", s.masterEnabled)
            .putString("phoneNumber", s.phoneNumber.trim())
            .putString("geminiKey1", k1)
            .putString("geminiKey2", k2)
            .putString("geminiKey3", k3)
            .putString("geminiKey4", k4)
            .putString("geminiKeysRaw", mergedRaw)
            .putString("openRouterKey", s.openRouterKey.trim())
            .putString("geminiModel", s.geminiModel)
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
            .apply()
    }

    fun getGeminiKeys(): List<String> {
        val s = loadSettings()
        return listOf(s.geminiKey1, s.geminiKey2, s.geminiKey3, s.geminiKey4)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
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

    fun getTurns(chatJid: String): List<ChatTurn> = synchronized(lock) {
        val raw = prefs.getString("mem_turns_$chatJid", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<ChatTurn>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    ChatTurn(
                        role = obj.optString("r", "user"),
                        text = obj.optString("t", ""),
                        timestampMs = obj.optLong("ts", 0L)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun appendTurn(chatJid: String, role: String, text: String) = synchronized(lock) {
        val clean = text.trim()
        if (clean.isEmpty()) return@synchronized
        val current = getTurns(chatJid).toMutableList()
        current.add(ChatTurn(role = role, text = clean.take(600), timestampMs = System.currentTimeMillis()))
        val trimmed = if (current.size > 20) current.takeLast(20) else current
        val arr = JSONArray()
        for (t in trimmed) {
            arr.put(JSONObject().put("r", t.role).put("t", t.text).put("ts", t.timestampMs))
        }
        prefs.edit().putString("mem_turns_$chatJid", arr.toString()).apply()
    }

    fun getContactPolicies(): List<ContactPolicy> = synchronized(lock) {
        val raw = prefs.getString("contact_policies_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<ContactPolicy>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    ContactPolicy(
                        key = o.optString("k", ""),
                        name = o.optString("n", ""),
                        mode = o.optString("m", "normal"),
                        note = o.optString("note", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun upsertContactPolicy(phoneOrJid: String, name: String, mode: String, note: String = "") = synchronized(lock) {
        val normKey = normalizePhoneKey(phoneOrJid)
        if (normKey.isEmpty()) return@synchronized
        val list = getContactPolicies().filterNot { it.key == normKey }.toMutableList()
        if (mode != "normal") {
            list.add(ContactPolicy(key = normKey, name = name.ifEmpty { normKey }, mode = mode, note = note))
        }
        val arr = JSONArray()
        for (p in list.takeLast(200)) {
            arr.put(JSONObject().put("k", p.key).put("n", p.name).put("m", p.mode).put("note", p.note))
        }
        prefs.edit().putString("contact_policies_json", arr.toString()).apply()
    }

    fun findContactPolicy(senderJid: String, senderPhone: String): ContactPolicy? {
        val keyA = normalizePhoneKey(senderPhone)
        val keyB = normalizePhoneKey(senderJid)
        return getContactPolicies().firstOrNull {
            (keyA.isNotEmpty() && it.key == keyA) || (keyB.isNotEmpty() && it.key == keyB)
        }
    }

    fun getTakeoverUntil(chatJid: String): Long = synchronized(lock) {
        prefs.getLong("takeover_$chatJid", 0L)
    }

    fun setTakeoverUntil(chatJid: String, untilMs: Long) = synchronized(lock) {
        prefs.edit().putLong("takeover_$chatJid", untilMs).apply()
    }

    fun clearAllTakeovers(): Int = synchronized(lock) {
        val keys = prefs.all.keys.filter { it.startsWith("takeover_") }
        val edit = prefs.edit()
        for (k in keys) edit.remove(k)
        edit.apply()
        keys.size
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

    companion object {
        fun normalizePhoneKey(raw: String): String {
            val digits = raw.substringBefore('@').substringBefore(':').filter { it.isDigit() }
            if (digits.isEmpty()) return ""
            return if (digits.length >= 10) digits.takeLast(10) else digits
        }
    }
}
