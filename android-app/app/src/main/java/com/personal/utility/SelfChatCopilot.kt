package com.personal.utility

import org.json.JSONArray
import org.json.JSONObject
import wabridge.Wabridge

object SelfChatCopilot {

    private data class ClauseContext(
        var lastPhone: String = "",
        var lastJid: String = "",
        var lastName: String = "",
        var alreadyMessagedTarget: Boolean = false
    )

    private val NON_NAME_STOPWORDS = setOf(
        "সবার", "সবাই", "সবাইকে", "সকল", "গ্রুপ", "গ্রুপের", "গ্রুপে", "অমুক", "একজন", "একটা",
        "নাম্বার", "নাম্বারে", "নম্বর", "নম্বরে", "নামে", "ছেলে", "ছেলেটা", "ছেলেটার", "মেয়ে",
        "মেয়েটা", "মেয়েটার", "লোক", "মানুষ", "বন্ধু", "ভাই", "আপু", "তুমি", "আপনি", "আমি",
        "তার", "তাকে", "ওকে", "এটা", "এটাকে", "শুধু", "বাদ", "দিয়ে", "দিয়ে", "ছাড়া", "ছাড়া",
        "কথা", "বলো", "কথা বলো", "সাথে", "একসাথে", "everyone", "everybody", "all", "group",
        "member", "person", "someone", "contact", "number", "him", "her", "them", "only"
    )

    fun banglaDigitsToAscii(raw: String): String {
        val map = mapOf('০' to '0', '১' to '1', '২' to '2', '৩' to '3', '৪' to '4', '৫' to '5', '৬' to '6', '৭' to '7', '৮' to '8', '৯' to '9')
        val sb = StringBuilder(raw.length)
        for (ch in raw) sb.append(map[ch] ?: ch)
        return sb.toString()
    }

    fun normalizePhoneDigits(raw: String): String {
        var digits = banglaDigitsToAscii(raw).filter { it.isDigit() }
        if (digits.startsWith("01") && digits.length == 11) {
            digits = "88$digits"
        } else if (digits.startsWith("1") && digits.length == 10) {
            digits = "880$digits"
        }
        return if (digits.length in 10..15) digits else ""
    }

    fun extractPhones(text: String): List<String> {
        val ascii = banglaDigitsToAscii(text)
        val rawMatches = Regex("""(?:\+?880|880|0)?1[3-9]\d{8}|\+?\d{10,15}""").findAll(ascii)
        return rawMatches.mapNotNull { match ->
            val norm = normalizePhoneDigits(match.value)
            norm.ifEmpty { null }
        }.distinct().toList()
    }

    private fun stripCommandRouting(rawText: String, phones: List<String>, matchedContactName: String = ""): String {
        var out = banglaDigitsToAscii(rawText)
        for (p in phones) {
            val tail = p.takeLast(10)
            out = out.replace(Regex("""(?:\+?88)?0?$tail"""), " ")
        }
        if (matchedContactName.isNotBlank()) {
            out = out.replace(matchedContactName, " ", ignoreCase = true)
        }
        out = out.replace(
            Regex("""(?:^\.?send\b|আমার|তুমি|আপনি|দয়া করে|প্লিজ|কে|কেউ|এই নাম্বারে|এই নম্বরে|নাম্বারে|নম্বরে|পাঠাও|পাঠিয়ে দাও|পাঠিয়ে দাও|মেসেজ দাও|বলে দাও|জানিয়ে দাও|জানিয়ে দাও|নক দাও|নক দে|নক করো|বলো যে|লিখে|লিখো|বলে|প্রথমে|শুরু করো|send to|dm to|knock)""", RegexOption.IGNORE_CASE),
            " "
        )
        return out.replace(Regex("""\s{2,}"""), " ").trim(' ', ':', '-', ',', '"', '“', '”', '।', '.')
    }

    private fun parseModerationAction(lower: String): String {
        return when {
            Regex("""(?<![a-z])(?:off|disable|stop)(?![a-z])|অফ|বন্ধ""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "off"
            Regex("""(?<![a-z])kick(?![a-z])|কিক""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "kick"
            Regex("""(?<![a-z])(?:warn|warning)(?![a-z])|ওয়ার্ন|ওয়ার্ন|সতর্ক""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "warn"
            else -> "delete"
        }
    }

    private fun resolveTargetGroup(lower: String, groups: List<Pair<String, String>>): Pair<String, String>? {
        val asciiLower = banglaDigitsToAscii(lower)
        val idxMatch = Regex("""(?:#|group\s*#?)(\d{1,3})\b""", RegexOption.IGNORE_CASE).find(asciiLower)
        if (idxMatch != null) {
            val idx = idxMatch.groupValues[1].toIntOrNull()?.minus(1) ?: -1
            if (idx in groups.indices) return groups[idx]
        }
        return groups.firstOrNull { (_, name) ->
            name.isNotBlank() && lower.contains(name.lowercase())
        }
    }

    private fun detectStyleFromText(text: String): String {
        val lower = text.lowercase()
        return when {
            Regex("""(?:flirt|flirty|flirting|ফ্লার্ট|ফ্লার্টিং|ফ্লার্টি|প্রেম|দুষ্টু|রোমান্টিক|লাইন মার)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "flirt"
            Regex("""(?:debate|argue|logic|যুক্তি|যুক্তিতর্ক|তর্ক|বিতর্ক)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "debate"
            Regex("""(?:polite|warm|ভদ্র|নরম|পোলাইট|বিনয়ী)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "polite"
            Regex("""(?:formal|executive|ফর্মাল|অফিসিয়াল|অফিশিয়াল|পেশাদার)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "formal"
            Regex("""(?:sharp|strict|কড়া|কড়া|সাটডাউন|ঝাড়ি)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "sharp"
            Regex("""(?:long\s*engage|engage|দীর্ঘক্ষণ|অনেকক্ষণ|গল্প করো|এনগেজ)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "long_engage"
            Regex("""(?:hold|হোল্ড|অপেক্ষা|ব্যস্ত বলো)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "hold_wait"
            Regex("""(?:mute|মিউট|রিপ্লাই বন্ধ|stop reply)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "mute_ai"
            else -> ""
        }
    }

    private fun extractStarterHint(text: String): String {
        val quoted = Regex("""["“'`](.{1,60}?)["”'`]""").find(text)?.groupValues?.getOrNull(1)?.trim()
        if (!quoted.isNullOrBlank()) return quoted
        val beforeWrite = Regex("""([^\s,।.]+(?:\s+[^\s,।.]+){0,3})\s*(?:লিখে|লিখো|বলে|বোলো)""", RegexOption.IGNORE_CASE).find(text)
            ?.groupValues?.getOrNull(1)?.trim()
        if (!beforeWrite.isNullOrBlank()) {
            val cleaned = beforeWrite
                .replace(Regex("""^(?:আমার|তুমি|আপনি|তাকে|ওকে|নাম্বারে|নম্বরে|প্রথমে|আগে)\s+"""), "")
                .trim()
            if (cleaned.isNotBlank() && cleaned.length <= 45 && !extractPhones(cleaned).any() && cleaned.lowercase() !in NON_NAME_STOPWORDS) {
                return cleaned
            }
        }
        return when {
            Regex("""(?:^|\s)(?:হাই|হ্যালো|hi+|hello+|hey+)(?:\s|$|[!,.।])""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> {
                when {
                    text.contains("হাই") -> "হাই"
                    text.contains("হ্যালো") -> "হ্যালো"
                    else -> "Hi"
                }
            }
            Regex("""(?:সালাম|salam|assalamu)""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "আসসালামু আলাইকুম"
            else -> ""
        }
    }

    private fun extractSaveName(text: String, phones: List<String>): String {
        val asNameMatch = Regex("""([^\s,।.]{2,25}(?:\s+[^\s,।.]{2,20})?)\s*নামে""", RegexOption.IGNORE_CASE).find(text)
            ?: Regex("""(?:name|as|নামে)\s*[:\-]?\s*([A-Za-z\u0980-\u09FF][A-Za-z0-9\u0980-\u09FF\s]{1,25})""", RegexOption.IGNORE_CASE).find(text)
        val raw = asNameMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        var candidate = raw
        for (p in phones) {
            val tail = p.takeLast(10)
            candidate = candidate.replace(Regex("""(?:\+?88)?0?$tail"""), " ")
        }
        candidate = candidate.replace(Regex("""(?:সেভ|করো|কর|নাম্বারটা|নাম্বার|নম্বর|save|number|contact|this)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s{2,}"""), " ").trim()
        return if (candidate.lowercase() in NON_NAME_STOPWORDS) "" else candidate.take(40)
    }

    private fun findMentionedSavedContact(text: String, store: BotConfigStore): SavedContact? {
        val lower = text.lowercase()
        val contacts = store.getAllUnifiedContacts(includeWhatsAppStore = true)
            .filter { it.name.trim().length >= 2 && !it.name.startsWith("+") && it.name != "Friend" }
            .sortedByDescending { it.name.length }
        for (c in contacts) {
            val cname = c.name.trim()
            if (lower.contains(cname.lowercase())) return c
        }
        // Bangla-to-English / Banglish phonetic matching on each candidate word
        val words = lower.split(Regex("""[\s,.!?;:'"()\[\]{}]+""")).filter { it.length >= 2 && it !in NON_NAME_STOPWORDS }
        for (w in words) {
            val cleanWord = w.replace(Regex("""(?:ের|কে|র|তে|য়ে|য়ে)$"""), "").trim()
            if (cleanWord.length < 2 || cleanWord in NON_NAME_STOPWORDS) continue
            val wSkel = BotConfigStore.banglaToPhoneticSkeleton(cleanWord)
            if (wSkel.length < 2) continue
            val match = contacts.firstOrNull { c ->
                val cSkel = BotConfigStore.banglaToPhoneticSkeleton(c.name)
                cSkel.isNotEmpty() && (cSkel == wSkel || (wSkel.length >= 3 && cSkel.contains(wSkel)))
            }
            if (match != null) return match
        }
        return null
    }

    private fun extractTargetPersonFromGroupCommand(text: String, store: BotConfigStore): Pair<String, String> {
        val phones = extractPhones(text)
        if (phones.isNotEmpty()) {
            val p = phones.first()
            val saved = store.findContactByNameOrPhone(p)
            return p to (saved?.name ?: "+$p")
        }
        val saved = findMentionedSavedContact(text, store)
        if (saved != null) {
            return saved.phoneKey to saved.name
        }
        val patterns = listOf(
            Regex("""(?:বাদ\s*দিয়ে|বাদ\s*দিয়ে|ছাড়া|ছাড়া|শুধু|কেবল|except(?:\s+for)?|only(?:\s+talk\s+to)?)\s+([A-Za-z0-9\u0980-\u09FF._-]{2,25})(?:ের|র|কে)?\s*(?:এর\s*)?(?:সাথে|সঙ্গে|কে|with)""", RegexOption.IGNORE_CASE),
            Regex("""([A-Za-z0-9\u0980-\u09FF._-]{2,25})(?:ের)?\s+(?:এর\s+)?(?:সাথে|সঙ্গে)\s+(?:যুক্তি|যুক্তিতর্ক|ফ্লার্ট|ফ্লার্টিং|আলাদা|শুধু|কথা\s*বল|debate|flirt)""", RegexOption.IGNORE_CASE),
            Regex("""(?:talk\s+to|focus\s+on|reply\s+to)\s+([A-Za-z0-9\u0980-\u09FF._-]{2,25})""", RegexOption.IGNORE_CASE)
        )
        for (pat in patterns) {
            val m = pat.find(text) ?: continue
            var name = m.groupValues[1].trim()
            name = name.replace(Regex("""(?:ের|কে)$"""), "").trim()
            if (name.length >= 2 && name.lowercase() !in NON_NAME_STOPWORDS) {
                store.findContactByNameOrPhone(name)?.let { matched ->
                    return matched.phoneKey to matched.name
                }
                return name.lowercase() to name
            }
        }
        return "" to ""
    }

    private fun splitCompoundClauses(text: String): List<String> {
        val normalized = text.trim()
        val parts = normalized.split(
            Regex("""\s*(?:তারপর|এরপর|দেন\s+হচ্ছে|দেন|পড়ে|এবং\s+তারপর|\band\s+then\b|\bthen\b)\s*""", RegexOption.IGNORE_CASE)
        ).map { it.trim(' ', ',', '।', '.') }.filter { it.isNotBlank() }
        return if (parts.size > 1) parts else listOf(normalized)
    }

    fun handleCommand(
        rawText: String,
        store: BotConfigStore,
        statusLabel: String,
        contextChatJid: String = "",
        contextGroupName: String = "",
        onSettingsChanged: (BotSettings) -> Unit
    ): String {
        val cleanText = rawText.trim().removePrefix(".").trim()
        val lower = cleanText.lowercase()
        val settings = store.loadSettings()

        // 1. Full Command List (on demand)
        if (Regex("""^(?:help|commands?|command\s*list|cmd|cmds|list|menu|কমান্ড|কমান্ড\s*লিস্ট|হেল্প|মেনু|\?)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return buildFullEnglishCommandList(settings, store, statusLabel)
        }

        // 2. Ping
        if (Regex("""^ping$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return "🏓 Pong! WaNexus 24/7 is active ($statusLabel)."
        }

        // 3. Status
        if (Regex("""^(?:status|স্ট্যাটাস|খবর|রিপোর্ট|ড্যাশবোর্ড)$""", RegexOption.IGNORE_CASE).matches(lower) ||
            Regex("""(?:bot\s*status|show\s*status|স্ট্যাটাস\s*দেখাও)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            val daily = store.getDailyReplyCount()
            val policies = store.getContactPolicies()
            val savedContacts = store.getAllUnifiedContacts(includeWhatsAppStore = true)
            val activeFocus = if (contextChatJid.endsWith("@g.us")) {
                store.getGroupFocusRule(contextChatJid)
            } else {
                store.getGroupFocusRule("GLOBAL")
            }
            return buildString {
                appendLine("📊 *WaNexus 24/7 Live Status*")
                appendLine("• Connection: *$statusLabel*")
                appendLine("• Master Bot: *${if (settings.masterEnabled) "ON" else "OFF"}* | Zero-Token: *${if (settings.zeroTokenMode) "ON (0 API Tokens)" else "OFF (AI API)"}*")
                appendLine("• Auto-Reply (DM): *${if (settings.autoReplyEnabled) "ON" else "OFF"}* | Cooldown: *${settings.dmCooldownSec}s*")
                appendLine("• Group AI: *${if (settings.groupAiEnabled) "ON" else "OFF"}* (${settings.groupAiMode})")
                appendLine("• Reactions: *${if (settings.reactionsEnabled) "ON" else "OFF"}* | Story Auto: *${if (settings.storyAutoEnabled) "ON" else "OFF"}*")
                appendLine("• Anti-Link (Global): *${if (settings.antiLinkEnabled) "ON (${settings.antiLinkAction})" else "OFF"}*")
                appendLine("• Anti-Sticker (Global): *${if (settings.antiStickerEnabled) "ON (${settings.antiStickerAction})" else "OFF"}*")
                appendLine("• Strict Admin Mod: *${if (settings.strictAdminModeration) "ON" else "OFF"}*")
                appendLine("• Typing Delay: *${if (settings.humanTypingEnabled) "ON" else "OFF"}* | Owner Pause: *${if (settings.ownerTakeoverEnabled) "ON (${settings.takeoverPauseMin}m)" else "OFF"}*")
                appendLine("• AI Model: *${settings.geminiModel}* | Tone: *${settings.assistantTone}*")
                appendLine("• Group People Cap: *${if (settings.groupMaxPeople <= 0) "ALL" else "${settings.groupMaxPeople}"}* | Cooldown: *${settings.groupCooldownSec}s*")
                if (activeFocus != null) {
                    appendLine("• Group Focus: *${activeFocus.targetName.ifBlank { activeFocus.targetKey }}* (Exclude Others: *${activeFocus.excludeOthers}*, Tone: *${activeFocus.preferredTone.ifBlank { "default" }}*)")
                }
                appendLine("• Group Rule: *${settings.groupCustomRule.take(90)}*")
                appendLine("• Speech Engine: *${store.getSpeechConnectionSummary().take(120)}*")
                appendLine("• Daily Replies: *$daily / ${settings.dailyLimit}*")
                append("• Known Contacts: *${savedContacts.size}* | Contact Rules: *${policies.size}* | Badwords: *${store.getBadWords().size}*")
            }
        }

        // 3a0. Google Speech Services status from Self-Chat
        if (Regex("""^(?:speech|stt|স্পিচ|ভয়েস\s*ইঞ্জিন|ডাউনলোড)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return buildString {
                appendLine("🎙️ *Google Speech Services & Offline STT Status*")
                appendLine("• Status: *${store.getSpeechConnectionSummary()}*")
                appendLine("• Voice Note Reader: *${if (settings.voiceReadEnabled) "ON" else "OFF"}*")
                appendLine("• Whisper STT URL: *${settings.customSttUrl.ifBlank { "Not set (using Android Google Speech)" }}*")
                append("💡 বাংলা অফলাইন ভয়েস প্যাক ডাউনলোড ও কানেক্ট করতে অ্যাপের *Download* ট্যাবে গিয়ে *Download Bangla (bn-BD)* চাপুন।")
            }
        }

        // 3a. SQLite Database & Algorithm Engine Stats
        if (Regex("""^(?:stats?|db|database|algorithm|algo|ডাটাবেজ|অ্যালগরিদম|সামারি)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val st = store.getDbStats()
            val voiceStatus = if (settings.voiceReadEnabled) "ON" else "OFF"
            val sampleTag = if (settings.voiceSampleName.isNotBlank()) settings.voiceSampleName else "Not imported"
            return buildString {
                appendLine("🧠 *WaNexus Algorithm & SQLite DB Status*")
                appendLine("• Archived Messages: *${st.totalArchiveTurns}* turns saved")
                appendLine("• Classified Profiles: *${st.profileCount}* contacts")
                appendLine("  ├─ Official / Client (স্যার/আপনি): *${st.officialCount}*")
                appendLine("  ├─ Flirt / Romantic (তুমি): *${st.flirtCount}*")
                appendLine("  ├─ Public / Friends (ভাই/আপনি): *${st.publicCount}*")
                appendLine("  ├─ Respectful আপু: *${st.apuCount}* | Care বোন: *${st.bonCount}*")
                appendLine("• Absorbed Skills: *${st.enabledSkillCount}/${st.skillCount}* active (0-token matching)")
                appendLine("• Dialect Dictionary: *${st.dialectCount}* regional entries")
                appendLine("• Voice Reader: *$voiceStatus* | Voice Sample: *$sampleTag*")
                appendLine("• Saved Contacts: *${st.savedContactCount}* | Policies: *${st.policyCount}*")
                append("• Unread Urgent Notes: *${st.unresolvedNoteCount}* (write *notes* to view)")
            }
        }

        // 3a2. Absorbed Skills management (skills / skill on|off / imports / import <repo>)
        if (Regex("""^(?:skills?|skill\s*list|স্কিল|স্কিল\s*লিস্ট)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val all = store.getAllSkills(40)
            if (all.isEmpty()) return "🧩 এখনো কোনো স্কিল লোড করা নেই। অ্যাপ থেকে .zip অথবা *import owner/repo* দিয়ে স্কিল লোড করুন।"
            return buildString {
                appendLine("🧩 *Absorbed SQLite Skills (${all.count { it.enabled }}/${all.size} active):*")
                all.take(25).forEachIndexed { idx, sk ->
                    val state = if (sk.enabled) "✅" else "⏸️"
                    appendLine("${idx + 1}. $state *${sk.skillName}* [${sk.category}] _(${sk.sourceLabel})_")
                }
                append("\nচালু/বন্ধ: *skill off <name>* অথবা *skill on <name>* | *import owner/repo*")
            }
        }
        Regex("""^skill\s+(on|off)\s+(.+)$""", RegexOption.IGNORE_CASE).find(cleanText)?.let { m ->
            val enable = m.groupValues[1].equals("on", true)
            val query = m.groupValues[2].trim()
            val updatedRows = store.setSkillEnabled(query, enable)
            return if (updatedRows > 0) {
                "${if (enable) "✅" else "⏸️"} Updated *$updatedRows* skill(s) matching \"$query\" -> *${if (enable) "ENABLED" else "DISABLED"}*."
            } else {
                "⚠️ \"$query\" নামে কোনো স্কিল পাওয়া যায়নি। লিস্ট দেখতে লিখুন: *skills*"
            }
        }
        if (Regex("""^(?:imports?|ইম্পোর্ট\s*লিস্ট|import\s*history)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val list = store.getRecentImports(10)
            if (list.isEmpty()) return "📦 এখনো কোনো .zip বা GitHub repo ইম্পোর্ট করা হয়নি।"
            return buildString {
                appendLine("📦 *Recent Streaming Imports (${list.size}):*")
                list.forEachIndexed { idx, r ->
                    appendLine("${idx + 1}. *${r.sourceLabel}* (${r.sourceType}) -> ${r.skillsAdded} skills, ${r.keysFound} keys, ${r.memoriesAdded} chats")
                }
            }
        }
        Regex("""^(?:import|স্কিল\s*ইম্পোর্ট)\s+(.+)$""", RegexOption.IGNORE_CASE).find(cleanText)?.let { m ->
            val target = m.groupValues[1].trim()
            val res = SkillAndBackupImporter.importFromUrlOrRepo(target, store)
            return if (res.success) {
                "✅ *0-Token Streaming Import Complete!*\n${res.message}"
            } else {
                "⚠️ ${res.message}"
            }
        }

        // 3aa. Classified Contact Relationship Profiles
        if (Regex("""^(?:profiles?|relationships?|প্রোফাইল|সম্পর্ক|ক্লাসিফিকেশন)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val profs = store.getAllContactProfiles(25)
            if (profs.isEmpty()) {
                return "🧠 এখনো কোনো কন্টাক্টের অ্যালগরিদম প্রোফাইল তৈরি হয়নি। মেসেজ এলে স্বয়ংক্রিয়ভাবে ক্লাসিফাই হয়ে যাবে।"
            }
            return buildString {
                appendLine("🧠 *Auto-Classified Contact Profiles (${profs.size}):*")
                profs.forEachIndexed { idx, p ->
                    val lockTag = if (p.manualLock) " 🔒" else ""
                    appendLine("${idx + 1}. *${p.contactName}* (+${p.phoneKey}) -> *${p.category}* | সম্বোধন: *${p.honorific}*$lockTag (${p.msgCount} msgs)")
                }
            }
        }

        // 3ab. Urgent Inbox Notes (captured automatically by Algorithm)
        if (Regex("""^(?:notes?|inboxnotes?|নোট|জরুরি\s*নোট)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val notes = store.getUnresolvedInboxNotes(20)
            if (notes.isEmpty()) return "📝 কোনো পেন্ডিং জরুরি নোট নেই।"
            return buildString {
                appendLine("📝 *Pending Inbox Notes (${notes.size}):*")
                notes.forEachIndexed { i, n ->
                    appendLine("${i + 1}. *${n.contactName}*: ${n.summary}")
                }
                append("\nমুছতে লিখুন: *clearnotes*")
            }
        }
        if (Regex("""^(?:clearnotes?|নোট\s*ক্লিয়ার)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val cleared = store.clearInboxNotes()
            return "✅ Marked *$cleared* inbox note(s) as resolved."
        }

        // 3ac. Add custom Dialect Dictionary entry (.adddict term | meaning | district | hint)
        Regex("""^adddict\s+(.+)$""", RegexOption.IGNORE_CASE).find(cleanText)?.let { m ->
            val segs = m.groupValues[1].split("|").map { it.trim() }
            val term = segs.getOrElse(0) { "" }
            val meaning = segs.getOrElse(1) { term }
            val district = segs.getOrElse(2) { "General" }
            val hint = segs.getOrElse(3) { "" }
            val ok = store.addDialectEntry(term, meaning, district, "bn_dialect", hint)
            return if (ok) "✅ Added to SQLite Dialect Dictionary: *$term* ($district)." else "⚠️ Provide valid format: *adddict term | meaning | district | hint*"
        }

        // 3b. Unified Saved + WhatsApp Contacts list
        if (Regex("""^(?:contacts?|saved|saved\s*contacts?|কন্টাক্ট|সেভড\s*নাম্বার|সেভ\s*লিস্ট)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val saved = store.getAllUnifiedContacts(includeWhatsAppStore = true)
            if (saved.isEmpty()) {
                return "📇 এখনো কোনো কন্টাক্ট পাওয়া যায়নি। লিখুন: *01711223344 রাহুল নামে সেভ করো*"
            }
            return buildString {
                appendLine("📇 *Known WhatsApp & Saved Contacts (${saved.size}):*")
                saved.takeLast(35).forEachIndexed { i, c ->
                    appendLine("${i + 1}. *${c.name}* (+${c.phoneKey})")
                }
                append("\nউদাহরণ: *রাহুল কে হাই লিখে ফ্লার্টিং শুরু করো* অথবা *সবাইকে একসাথে নক দে*")
            }
        }

        // 4. Direct AI Question (.ai <question> / ai <question>)
        Regex("""^(?:ai|gemini)\s+(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(cleanText)?.let { m ->
            val q = m.groupValues[1].trim()
            return if (q.isBlank()) "Usage: *ai <your question>*" else AiBrainEngine.askDirectAi(settings, store.getGeminiKeys(), q)
        }

        // 5. List joined groups with #numbers
        val groupSummaries = fetchJoinedGroupsWithCount()
        val groups = groupSummaries.map { it.first to it.second }
        if (Regex("""^(?:groups?|grouplist|group\s*list|গ্রুপ\s*লিস্ট)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            if (groupSummaries.isEmpty()) {
                return "⚠️ No joined groups loaded yet (make sure WhatsApp is Connected)."
            }
            return buildString {
                appendLine("👥 *Joined WhatsApp Groups (${groupSummaries.size}):*")
                groupSummaries.forEachIndexed { idx, (_, name, count) ->
                    appendLine("${idx + 1}. *$name* ($count members) -> use *#${idx + 1}*")
                }
                append("\nExample: *antilink delete on #1* or *antisticker delete on #1*")
            }
        }

        // 6. Takeover pause clear & timer controls
        if (Regex("""^(?:clearpause|resumeall|unlockall)$""", RegexOption.IGNORE_CASE).matches(lower) ||
            Regex("""টেকওভার\s*(?:ক্লিয়ার|রিসেট|খুল|clear|reset)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            val count = store.clearAllTakeovers()
            return "✅ Cleared all Owner Manual Takeover Pauses ($count chat(s) resumed)."
        }

        Regex("""^takeover\s+(\d{1,4})$""", RegexOption.IGNORE_CASE).find(banglaDigitsToAscii(lower))?.let { m ->
            val mins = m.groupValues[1].toIntOrNull()?.coerceIn(1, 1440) ?: 30
            val updated = settings.copy(ownerTakeoverEnabled = true, takeoverPauseMin = mins)
            store.saveSettings(updated); onSettingsChanged(updated)
            return "⏱️ *Owner Auto-Pause* set to *$mins minute(s)* (ON)."
        }

        if (Regex("""^takeover\s+(on|off)$""", RegexOption.IGNORE_CASE).find(lower) != null) {
            val on = lower.endsWith("on")
            val updated = settings.copy(ownerTakeoverEnabled = on)
            store.saveSettings(updated); onSettingsChanged(updated)
            if (!on) store.clearAllTakeovers()
            return if (on) "✅ *Owner Auto-Pause* turned ON (${updated.takeoverPauseMin}m)." else "🛑 *Owner Auto-Pause* turned OFF & all pauses cleared."
        }

        // 7. Badwords management
        if (Regex("""^badwords$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val list = store.getBadWords()
            return if (list.isEmpty()) {
                "No custom bad words added yet. Use: *addbadword <word>*"
            } else {
                "🚫 *Blocked Words (${list.size}):* ${list.joinToString(", ")}"
            }
        }
        Regex("""^addbadword\s+(.+)$""", RegexOption.IGNORE_CASE).find(cleanText)?.let { m ->
            val word = m.groupValues[1].trim()
            val added = store.addBadWord(word)
            return if (added) "✅ Added *$word* to Anti-Badword list." else "⚠️ Already in list or invalid word."
        }
        Regex("""^delbadword\s+(.+)$""", RegexOption.IGNORE_CASE).find(cleanText)?.let { m ->
            val word = m.groupValues[1].trim()
            val removed = store.removeBadWord(word)
            return if (removed) "✅ Removed *$word* from Anti-Badword list." else "⚠️ Word not found in list."
        }

        // 8. Group-targeted remote commands from Self-Chat (by #number or group name)
        val matchedGroup = resolveTargetGroup(lower, groups)
        if (matchedGroup != null) {
            val (gJid, gName) = matchedGroup

            if (Regex("""(?<![a-z])anti[\s-]?link(?![a-z])|অ্যান্টি\s*লিংক|এন্টি\s*লিংক""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                val mode = parseModerationAction(lower)
                store.setGroupAntilinkMode(gJid, mode)
                return when (mode) {
                    "off" -> "🛑 *Anti-Link OFF* for group *$gName*."
                    "warn" -> "⚠️ *Anti-Link WARN Mode ON* for group *$gName* (warns link senders, 3/3 = kick)."
                    "kick" -> "💥 *Anti-Link KICK Mode ON* for group *$gName* (deletes link + kicks sender)."
                    else -> "🛡️ *Anti-Link DELETE Mode ON* for group *$gName* (silently deletes links, no SMS)."
                }
            }

            if (Regex("""(?<![a-z])anti[\s-]?sticker(?![a-z])|এন্টি\s*স্টিকার|অ্যান্টি\s*স্টিকার""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                val mode = parseModerationAction(lower)
                store.setGroupAntiStickerMode(gJid, mode)
                return when (mode) {
                    "off" -> "🛑 *Anti-Sticker OFF* for group *$gName*."
                    "warn" -> "⚠️ *Anti-Sticker WARN Mode ON* for group *$gName* (warns sticker senders, 3/3 = kick)."
                    "kick" -> "💥 *Anti-Sticker KICK Mode ON* for group *$gName* (deletes sticker + kicks sender)."
                    else -> "🛡️ *Anti-Sticker DELETE Mode ON* for group *$gName* (silently deletes stickers, no SMS)."
                }
            }

            if (Regex("""(?<![a-z])(?:antibad|anti-bad|badword)(?![a-z])""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                val mode = parseModerationAction(lower)
                store.setGroupAntiBadMode(gJid, mode)
                return if (mode == "off") {
                    "🛑 *Anti-Badword OFF* for group *$gName*."
                } else {
                    "🛡️ *Anti-Badword ($mode)* enabled for group *$gName*."
                }
            }

            if (Regex("""(?<![a-z])strictadmin(?![a-z])|স্ট্রিক্ট\s*এডমিন""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                val turnOn = Regex("""(?<![a-z])(?:on|enable)(?![a-z])|অন|চালু""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
                val turnOff = Regex("""(?<![a-z])(?:off|disable)(?![a-z])|অফ|বন্ধ""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
                if (turnOn || turnOff) {
                    store.setStrictAdminForGroup(gJid, turnOn)
                    return if (turnOn) "🛡️ *Strict Admin Moderation ON* for *$gName* (even group admins' links/stickers will be deleted)." else "🛑 *Strict Admin Moderation OFF* for *$gName* (admins exempt)."
                }
            }

            if (Regex("""(?<![a-z])group\s*rule(?![a-z])|গ্রুপ(?:ের)?\s*রুল""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                val strippedRule = cleanText
                    .replace(Regex("""^(?:আমার\s*)?(?:group\s*rule|গ্রুপ(?:ের)?\s*রুল)\s*[:\-]?\s*""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""(?:#|group\s*#?)\d{1,3}\b""", RegexOption.IGNORE_CASE), "")
                    .replace(gName, "", ignoreCase = true)
                    .trim()
                if (strippedRule.equals("show", true) || strippedRule.isBlank()) {
                    return "📜 *Rule for $gName:*\n${store.getGroupCustomRule(gJid, settings)}"
                }
                if (strippedRule.equals("clear", true) || strippedRule.equals("reset", true)) {
                    store.setGroupCustomRule(gJid, "")
                    return "✅ Custom rule cleared for *$gName* (using global rule)."
                }
                store.setGroupCustomRule(gJid, strippedRule)
                val pplMatch = Regex("""(\d{1,3})\s*(?:জন|জনের|people|members?)""", RegexOption.IGNORE_CASE).find(banglaDigitsToAscii(strippedRule))
                if (pplMatch != null) {
                    val cap = pplMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 100) ?: 0
                    store.setGroupMaxPeople(gJid, cap)
                }
                return "✅ *Group Rule Saved for $gName:*\n\"$strippedRule\""
            }

            if (Regex("""(?<![a-z])group\s*people(?![a-z])""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                val ascii = banglaDigitsToAscii(lower)
                val num = Regex("""\b(\d{1,3})\b""").find(ascii)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val cap = if (ascii.contains("all") || ascii.contains("সব")) 0 else (num ?: -1)
                if (cap >= 0) {
                    store.setGroupMaxPeople(gJid, cap)
                    return "👥 *Group People Cap* for *$gName*: *${if (cap == 0) "ALL" else "$cap"}*"
                }
            }

            if (Regex("""(?:গ্রুপ\s*এআই|group\s*ai|groupai)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                val turnOn = Regex("""(?:অন|চালু|\bon\b|enable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
                val turnOff = Regex("""(?:অফ|বন্ধ|\boff\b|disable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
                if (turnOn || turnOff) {
                    store.setGroupAiForChat(gJid, turnOn)
                    return "${if (turnOn) "✅" else "🛑"} *Group AI ${if (turnOn) "ON" else "OFF"}* for *$gName*!"
                }
            }

            if (Regex("""(?<![a-z])kick(?![a-z])|রিমুভ|বের করে দাও|কিক""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                val phones = extractPhones(cleanText)
                if (phones.isEmpty()) {
                    return "Provide phone number to kick from *$gName* (e.g. *kick 01711223344 $gName*)."
                }
                return try {
                    Wabridge.kickGroupMember(gJid, "${phones.first()}@s.whatsapp.net")
                    "✅ Removed *+${phones.first()}* from *$gName*."
                } catch (e: Exception) {
                    "⚠️ Kick failed (check bot admin status): ${e.message}"
                }
            }

            if (Regex("""^\s*add\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                val phones = extractPhones(cleanText)
                if (phones.isEmpty()) {
                    return "Provide phone number to add to *$gName* (e.g. *add 01711223344 $gName*)."
                }
                return try {
                    Wabridge.addGroupMember(gJid, "${phones.first()}@s.whatsapp.net")
                    "✅ Added *+${phones.first()}* to *$gName*."
                } catch (e: Exception) {
                    "⚠️ Add failed (check privacy/admin): ${e.message}"
                }
            }

            if (Regex("""\b(?:close|mute)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower) && extractPhones(cleanText).isEmpty()) {
                return try {
                    Wabridge.setGroupAnnounce(gJid, true)
                    "🔒 Group *$gName* closed (Admins only can message)."
                } catch (e: Exception) {
                    "⚠️ Failed: ${e.message}"
                }
            }

            if (Regex("""\b(?:open|unmute)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower) && extractPhones(cleanText).isEmpty()) {
                return try {
                    Wabridge.setGroupAnnounce(gJid, false)
                    "🔓 Group *$gName* opened (All members can message)."
                } catch (e: Exception) {
                    "⚠️ Failed: ${e.message}"
                }
            }

            if (Regex("""\block\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                return try {
                    Wabridge.setGroupLocked(gJid, true)
                    "🔐 Group info locked for *$gName* (Admins only)."
                } catch (e: Exception) {
                    "⚠️ Failed: ${e.message}"
                }
            }

            if (Regex("""\bunlock\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                return try {
                    Wabridge.setGroupLocked(gJid, false)
                    "🔓 Group info unlocked for *$gName*."
                } catch (e: Exception) {
                    "⚠️ Failed: ${e.message}"
                }
            }
        }

        // 9. Global Anti-Link, Anti-Sticker & Anti-Badword controls (clears per-group overrides so global rules apply everywhere)
        if (Regex("""^(?:antilink|anti-link|অ্যান্টি\s*লিংক|এন্টি\s*লিংক)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            Regex("""(?:অ্যান্টি\s*লিংক|এন্টি\s*লিংক|antilink)\s*(?:delete|warn|kick|অন|অফ|চালু|বন্ধ|on|off)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            val mode = parseModerationAction(lower)
            val updated = if (mode == "off") {
                settings.copy(antiLinkEnabled = false)
            } else {
                settings.copy(antiLinkEnabled = true, antiLinkAction = mode)
            }
            store.clearGroupModerationOverrides("antilink")
            store.saveSettings(updated); onSettingsChanged(updated)
            return when (mode) {
                "off" -> "🛑 *Global Anti-Link* turned OFF (applied to all groups)."
                "warn" -> "⚠️ *Global Anti-Link WARN Mode* turned ON (warns link senders across all groups)."
                "kick" -> "💥 *Global Anti-Link KICK Mode* turned ON (deletes link + kicks sender in all groups)."
                else -> "🛡️ *Global Anti-Link DELETE Mode* turned ON (silently deletes links across all groups)."
            }
        }

        if (Regex("""^(?:antisticker|anti-sticker|এন্টি\s*স্টিকার|অ্যান্টি\s*স্টিকার)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            Regex("""(?:এন্টি\s*স্টিকার|অ্যান্টি\s*স্টিকার|antisticker)\s*(?:delete|warn|kick|অন|অফ|চালু|বন্ধ|on|off)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            val mode = parseModerationAction(lower)
            val updated = if (mode == "off") {
                settings.copy(antiStickerEnabled = false)
            } else {
                settings.copy(antiStickerEnabled = true, antiStickerAction = mode)
            }
            store.clearGroupModerationOverrides("antisticker")
            store.saveSettings(updated); onSettingsChanged(updated)
            return when (mode) {
                "off" -> "🛑 *Global Anti-Sticker* turned OFF (applied to all groups)."
                "warn" -> "⚠️ *Global Anti-Sticker WARN Mode* turned ON (warns sticker senders across all groups)."
                "kick" -> "💥 *Global Anti-Sticker KICK Mode* turned ON (deletes sticker + kicks sender in all groups)."
                else -> "🛡️ *Global Anti-Sticker DELETE Mode* turned ON (silently deletes stickers across all groups)."
            }
        }

        if (Regex("""^(?:antibad|anti-bad|অ্যান্টি\s*ব্যাড)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val mode = parseModerationAction(lower)
            if (groups.isEmpty()) return "⚠️ কোনো জয়েন করা গ্রুপ পাওয়া যায়নি।"
            for ((gJid, _) in groups) {
                store.setGroupAntiBadMode(gJid, mode)
            }
            return if (mode == "off") {
                "🛑 *Anti-Badword* turned OFF across all *${groups.size}* groups."
            } else {
                "🛡️ *Anti-Badword ($mode)* enabled across all *${groups.size}* groups."
            }
        }

        // 9b. Explicit Group Focus Clear / "Talk to everyone together"
        if (isTalkToEveryoneCommand(lower)) {
            val cleared = if (contextChatJid.endsWith("@g.us")) {
                store.clearGroupFocusRule(contextChatJid)
                store.setGroupMaxPeople(contextChatJid, 0)
                store.setGroupAiForChat(contextChatJid, true)
                1
            } else {
                val c = store.clearAllGroupFocusRules()
                val updated = settings.copy(
                    masterEnabled = true,
                    autoReplyEnabled = true,
                    groupAiEnabled = true,
                    groupAiMode = "active_chat",
                    groupMaxPeople = 0
                )
                store.saveSettings(updated); onSettingsChanged(updated)
                c
            }
            return "✅ *সবার সাথে একসাথে কথা বলা চালু!* (Active Chat + ALL Members)\n• গ্রুপ ফোকাস বাধা সরানো হয়েছে ($cleared rule(s) cleared) এবং সব মেম্বারের সাথে প্রাসঙ্গিক কথাবার্তা সক্রিয় আছে।"
        }

        // 9c. Group Focus Target ("গ্রুপের সবার সাথে বাদ দিয়ে অমুক ছেলেটার সাথে যুক্তিতর্ক দিয়ে কথা বলো")
        if (isGroupFocusCommand(cleanText, lower)) {
            val (targetKey, targetName) = extractTargetPersonFromGroupCommand(cleanText, store)
            if (targetKey.isEmpty()) {
                return "⚠️ গ্রুপের কার সাথে শুধু কথা বলবো তার নাম বা নাম্বার দিন।\nউদাহরণ: *গ্রুপের সবার সাথে বাদ দিয়ে রাহুল এর সাথে যুক্তিতর্ক দিয়ে কথা বলো* অথবা *শুধু 01711223344 এর সাথে কথা বলো*"
            }
            val excludeOthers = Regex("""(?:বাদ\s*দিয়ে|বাদ\s*দিয়ে|ছাড়া|ছাড়া|শুধু|কেবল|only|except)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
            val style = detectStyleFromText(cleanText)
            val targetGroupPair = when {
                matchedGroup != null -> matchedGroup
                contextChatJid.endsWith("@g.us") -> contextChatJid to contextGroupName.ifBlank { "এই গ্রুপ" }
                else -> "GLOBAL" to "সব গ্রুপ"
            }
            val ruleNote = cleanText.take(240)
            store.setGroupFocusRule(
                groupJid = targetGroupPair.first,
                targetKey = targetKey,
                targetName = targetName,
                excludeOthers = excludeOthers,
                ruleText = ruleNote,
                preferredTone = style
            )
            if (targetGroupPair.first.endsWith("@g.us")) {
                store.setGroupAiForChat(targetGroupPair.first, true)
            }
            val updated = settings.copy(masterEnabled = true, groupAiEnabled = true, groupAiMode = "active_chat")
            store.saveSettings(updated); onSettingsChanged(updated)
            val styleLabel = if (style.isNotBlank()) " | স্টাইল: *$style*" else ""
            return "✅ *গ্রুপ ফোকাস রুল সেট হয়েছে!* (${targetGroupPair.second})\n" +
                "• টার্গেট: *$targetName*$styleLabel\n" +
                "• অন্য সবাই বাদ (Only Target Reply): *${if (excludeOthers) "YES" else "NO"}*\n" +
                "_(নোট: লিংক/স্টিকার মডারেশন সবার ওপরই আগের মতো কাজ করবে)_"
        }

        // 9d. Global Group Rules, Group People Cap, Group Cooldown & Strict Admin
        if (Regex("""^(?:group\s*rule|গ্রুপ(?:ের)?\s*রুল|আমার\s*গ্রুপের\s*রুল)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            (Regex("""গ্রুপে""", RegexOption.IGNORE_CASE).containsMatchIn(lower) && Regex("""(?:কথা বলবে|যুক্তি|আলাদা|জনের সাথে)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) && !Regex("""(?:বাদ\s*দিয়ে|বাদ\s*দিয়ে|শুধু)""", RegexOption.IGNORE_CASE).containsMatchIn(lower))
        ) {
            val ruleText = cleanText
                .replace(Regex("""^(?:আমার\s*)?(?:group\s*rule|গ্রুপ(?:ের)?\s*রুল)\s*[:\-]?\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
            if (ruleText.equals("show", true) || ruleText == "দেখাও" || ruleText.isBlank()) {
                return "📜 *Current Global Group Rule:*\n${settings.groupCustomRule}\n• Active People Cap: *${if (settings.groupMaxPeople <= 0) "ALL" else settings.groupMaxPeople}* | Cooldown: *${settings.groupCooldownSec}s*"
            }
            if (ruleText.equals("clear", true) || ruleText.equals("reset", true)) {
                val defRule = BotSettings().groupCustomRule
                val updated = settings.copy(groupCustomRule = defRule, groupMaxPeople = 0)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ Group Rule reset to default:\n\"$defRule\""
            }
            val ascii = banglaDigitsToAscii(ruleText)
            val pplMatch = Regex("""(\d{1,3})\s*(?:জন|জনের|people|members?)""", RegexOption.IGNORE_CASE).find(ascii)
            val newMaxPpl = when {
                pplMatch != null -> pplMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 100) ?: settings.groupMaxPeople
                Regex("""(?:সবার সাথে|সবাইকে|all)""", RegexOption.IGNORE_CASE).containsMatchIn(ruleText) -> 0
                else -> settings.groupMaxPeople
            }
            val updated = settings.copy(groupCustomRule = ruleText, groupMaxPeople = newMaxPpl)
            store.saveSettings(updated); onSettingsChanged(updated)
            return "✅ *Global Group Rule Updated!*\n📜 Rule: \"$ruleText\"\n👥 People Cap: *${if (newMaxPpl == 0) "ALL members" else "$newMaxPpl members"}*"
        }

        Regex("""^(?:group\s*people|grouppeople)\s+(.+)$""", RegexOption.IGNORE_CASE).find(lower)?.let { m ->
            val rawVal = banglaDigitsToAscii(m.groupValues[1].trim())
            val cap = if (rawVal == "all" || rawVal == "সব" || rawVal == "0") 0 else rawVal.filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 100)
            if (cap == null) return "Usage: *grouppeople 5* or *grouppeople all*"
            val updated = settings.copy(groupMaxPeople = cap)
            store.saveSettings(updated); onSettingsChanged(updated)
            return "👥 *Global Group People Cap* set to *${if (cap == 0) "ALL members" else "$cap members"}*."
        }

        Regex("""^(?:group\s*cooldown|groupcooldown)\s*[:\-]?\s*(\d{1,3})$""", RegexOption.IGNORE_CASE).find(banglaDigitsToAscii(lower))?.let { m ->
            val sec = m.groupValues[1].toIntOrNull()?.coerceIn(1, 300) ?: 6
            val updated = settings.copy(groupCooldownSec = sec)
            store.saveSettings(updated); onSettingsChanged(updated)
            return "⏳ *Group Per-Member Cooldown* set to *${sec}s*."
        }

        Regex("""^strictadmin\s+(on|off)$""", RegexOption.IGNORE_CASE).find(lower)?.let { m ->
            val on = m.groupValues[1].equals("on", true)
            val updated = settings.copy(strictAdminModeration = on)
            store.saveSettings(updated); onSettingsChanged(updated)
            return if (on) "🛡️ *Strict Admin Moderation ON* (even admins' links/stickers will be deleted)." else "🛑 *Strict Admin Moderation OFF* (group admins exempt)."
        }

        // 10. Global switches & AI mode / tone / model
        when {
            Regex("""^(?:master|bot|মাস্টার\s*বট|পুরো\s*বট)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(masterEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Master Bot* turned ON!"
            }
            Regex("""^(?:master|bot|মাস্টার\s*বট|পুরো\s*বট)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(masterEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Master Bot* turned OFF (no auto-replies will be sent)."
            }
            Regex("""^(?:autoreply|auto[\s-]?reply|অটোরিপ্লাই|অটো\s*রিপ্লাই)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(autoReplyEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Private DM Auto-Reply* turned ON!"
            }
            Regex("""^(?:autoreply|auto[\s-]?reply|অটোরিপ্লাই|অটো\s*রিপ্লাই)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(autoReplyEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Private DM Auto-Reply* turned OFF!"
            }
            Regex("""^(?:groupai|group\s*ai|গ্রুপ\s*এআই)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(groupAiEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Group AI* turned ON globally (${updated.groupAiMode})!"
            }
            Regex("""^(?:groupai|group\s*ai|গ্রুপ\s*এআই)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(groupAiEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Group AI* turned OFF globally!"
            }
            Regex("""^(?:groupai|group\s*ai)\s*(?:mode\s*)?(smart|smart_blend|mention|mention_only|active|active_chat)$""", RegexOption.IGNORE_CASE).find(lower) != null -> {
                val modeVal = when {
                    lower.contains("mention") -> "mention_only"
                    lower.contains("active") -> "active_chat"
                    else -> "smart_blend"
                }
                val updated = settings.copy(groupAiEnabled = true, groupAiMode = modeVal)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🎭 *Group AI Mode* set to *$modeVal*!"
            }
            Regex("""^(?:react|reactions?|রিয়্যাকশন|রিয়্যাকশন)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(reactionsEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Emoji Reactions* turned ON!"
            }
            Regex("""^(?:react|reactions?|রিয়্যাকশন|রিয়্যাকশন)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(reactionsEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Emoji Reactions* turned OFF!"
            }
            Regex("""^(?:story|status\s*auto|স্টোরি)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(storyAutoEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Story Auto-View/React/Reply* turned ON!"
            }
            Regex("""^(?:story|status\s*auto|স্টোরি)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(storyAutoEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Story Auto-View/React/Reply* turned OFF!"
            }
            Regex("""^(?:typing|humantyping|টাইপিং)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(humanTypingEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Human Typing Delay* turned ON!"
            }
            Regex("""^(?:typing|humantyping|টাইপিং)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(humanTypingEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Human Typing Delay* turned OFF (instant replies)."
            }
            Regex("""(?:tone|টোন)\s*[:\-]?\s*(?:formal|executive|ফর্মাল|অফিসিয়াল)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(assistantTone = "executive_formal")
                store.saveSettings(updated); onSettingsChanged(updated)
                return "👔 AI Tone set to *executive_formal*!"
            }
            Regex("""(?:tone|টোন)\s*[:\-]?\s*(?:polite|warm|পোলাইট|ভদ্র|নরম)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(assistantTone = "warm_polite")
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🌸 AI Tone set to *warm_polite*!"
            }
            Regex("""(?:tone|টোন)\s*[:\-]?\s*(?:flirty|witty|ফ্লার্টি|দুষ্টু|উইটি)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(assistantTone = "witty_flirty")
                store.saveSettings(updated); onSettingsChanged(updated)
                return "😉 AI Tone set to *witty_flirty*!"
            }
            Regex("""(?:tone|টোন)\s*[:\-]?\s*(?:sharp|shut|shutdown|কড়া|সাটডাউন)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(assistantTone = "sharp_shut_down")
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🔥 AI Tone set to *sharp_shut_down*!"
            }
            Regex("""^model\s+(flash|2\.5|2\.0|pro)$""", RegexOption.IGNORE_CASE).find(lower) != null -> {
                val m = when {
                    lower.contains("pro") -> "gemini-2.5-pro"
                    lower.contains("2.0") -> "gemini-2.0-flash"
                    else -> "gemini-2.5-flash"
                }
                val updated = settings.copy(geminiModel = m)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🧠 Gemini Model switched to *$m*!"
            }
            Regex("""^(?:voice|voiceread|ভয়েস|ভয়েস)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(voiceReadEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Voice Note Auto-Reader* turned ON!"
            }
            Regex("""^(?:voice|voiceread|ভয়েস|ভয়েস)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(voiceReadEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Voice Note Auto-Reader* turned OFF."
            }
            Regex("""^(?:voicereply|ভয়েস\s*রিপ্লাই|ভয়েস\s*রিপ্লাই)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(voiceReplyEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                val ready = VoiceEngine.canSynthesizeClonedVoice(updated)
                return if (ready) {
                    "✅ *Cloned Voice Note Reply* turned ON!"
                } else {
                    "⚠️ *Voice Reply* ON হয়েছে, তবে আপনার কণ্ঠে অডিও বানাতে অ্যাপে Voice Clone API (যেমন ElevenLabs / XTTS URL + Key) সেট করতে হবে। না থাকলে সাধারণ টেক্সট রিপ্লাই যাবে।"
                }
            }
            Regex("""^(?:voicereply|ভয়েস\s*রিপ্লাই|ভয়েস\s*রিপ্লাই)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(voiceReplyEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Cloned Voice Note Reply* turned OFF (text replies only)."
            }
            Regex("""^(?:skills|স্কিল)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(skillsEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Absorbed Skills Routing* turned ON!"
            }
            Regex("""^(?:skills|স্কিল)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(skillsEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Absorbed Skills Routing* turned OFF."
            }
            Regex("""^(?:zerotoken|zero[\s-]?token|জিরো\s*টোকেন)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(zeroTokenMode = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "⚡ *100% Zero-Token Mode ON!* এখন পুরো বট ০ API টোকেনে সম্পূর্ণ লোকাল অ্যালগরিদমে চলবে।"
            }
            Regex("""^(?:zerotoken|zero[\s-]?token|জিরো\s*টোকেন)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(zeroTokenMode = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🌐 *Zero-Token Mode OFF!* কনফিগার করা Gemini/OpenRouter API ব্যবহার করে চলবে।"
            }
        }

        // Daily limit & DM Cooldown
        Regex("""^(?:limit|daily\s*limit|ডেইলি\s*লিমিট)\s*[:\-]?\s*(\d{1,4})$""", RegexOption.IGNORE_CASE).find(banglaDigitsToAscii(cleanText))?.let { m ->
            val cap = m.groupValues[1].toIntOrNull()?.coerceIn(5, 2000) ?: 120
            val updated = settings.copy(dailyLimit = cap)
            store.saveSettings(updated); onSettingsChanged(updated)
            return "✅ Daily Safety Limit set to *$cap*!"
        }
        Regex("""^cooldown\s*[:\-]?\s*(\d{1,3})$""", RegexOption.IGNORE_CASE).find(banglaDigitsToAscii(cleanText))?.let { m ->
            val sec = m.groupValues[1].toIntOrNull()?.coerceIn(0, 120) ?: 4
            val updated = settings.copy(dmCooldownSec = sec)
            store.saveSettings(updated); onSettingsChanged(updated)
            return "⏳ DM Reply Cooldown set to *${sec}s*!"
        }

        // 11. Contact Policy list
        if (Regex("""^(?:policies|policy\s*list|পলিসি\s*লিস্ট|কন্টাক্ট\s*রুল)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val policies = store.getContactPolicies()
            if (policies.isEmpty()) return "No per-contact rules configured yet."
            return "📋 *Active Contact Rules (${policies.size}):*\n" +
                policies.joinToString("\n") { "• ${it.name.ifBlank { "+${it.key}" }} (+${it.key}) -> *${it.mode}*${if (it.note.isNotBlank()) " (${it.note.take(40)})" else ""}" }
        }

        // 12. Explicit Per-contact policies: mute / hold / engage / normal / unflirt
        val isMute = Regex("""(?:^mute\b|মিউট|অফ করে দাও|রিপ্লাই বন্ধ|stop reply)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val isHold = Regex("""(?:^hold\b|হোল্ডে রাখ|আটকে রাখ|হোল্ড কর)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val isLong = Regex("""(?:^engage\b|দীর্ঘক্ষণ|অনেকক্ষণ|এনগেজ|long\s*engage)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val isNormal = Regex("""(?:^normal\b|নরমাল কর|আনব্লক|রিজিউম|হোল্ড ছাড়|হোল্ড ছাড়|resume|ফ্লার্টিং\s*(?:অফ|বন্ধ)|ফ্লার্ট\s*(?:অফ|বন্ধ)|disable\s*flirt|stop\s*flirt)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)

        if (isMute || isHold || isLong || isNormal) {
            val phones = extractPhones(cleanText)
            val savedContact = if (phones.isEmpty()) findMentionedSavedContact(cleanText, store) else null
            if (phones.isEmpty() && savedContact == null) {
                return "⚠️ নাম বা নাম্বার পাওয়া যায়নি (যেমন: *mute 01711223344* বা *hold রাহুল*)"
            }
            val mode = when {
                isNormal -> "normal"
                isMute -> "mute_ai"
                isHold -> "hold_wait"
                else -> "long_engage"
            }
            if (phones.isNotEmpty()) {
                for (p in phones) {
                    val jid = BotConfigStore.resolveCanonicalJidSafe("$p@s.whatsapp.net")
                    store.clearTakeoverFor(jid)
                    store.upsertContactPolicy(jid, "+$p", mode, "Self-Chat rule")
                }
                return "✅ Contact policy set to *$mode* for ${phones.joinToString(", ") { "+$it" }}."
            } else if (savedContact != null) {
                val canonJid = BotConfigStore.resolveCanonicalJidSafe(savedContact.jid)
                store.clearTakeoverFor(canonJid)
                store.upsertContactPolicy(canonJid, savedContact.name, mode, "Self-Chat rule")
                return "✅ Contact policy set to *$mode* for *${savedContact.name}*."
            }
        }

        // 13. Universal Natural-Language Multi-Clause Engine (Bengali First, English Second, Works 100% Zero-Token)
        val universalResult = executeUniversalNaturalCommand(cleanText, store, groups, contextChatJid, contextGroupName, onSettingsChanged)
        if (universalResult != null) {
            return universalResult
        }

        // 14. AI Command Planner Fallback (ONLY when Zero-Token Mode is OFF and API keys exist)
        val currentSettings = store.loadSettings()
        if (!currentSettings.zeroTokenMode && cleanText.length >= 6) {
            val geminiKeys = store.getGeminiKeys()
            if (geminiKeys.isNotEmpty() || currentSettings.openRouterKey.isNotBlank()) {
                val groupsSummary = groupSummaries.take(20).mapIndexed { i, (jid, name, count) ->
                    "#${i + 1} $name ($count) [$jid]"
                }.joinToString("; ").ifBlank { "none" }
                val contactsSummary = store.getAllUnifiedContacts(true).takeLast(25).joinToString("; ") {
                    "${it.name} (+${it.phoneKey})"
                }.ifBlank { "none" }
                val plan = AiBrainEngine.parseUniversalCommandWithAi(
                    settings = currentSettings,
                    geminiKeys = geminiKeys,
                    rawCommand = cleanText,
                    groupsSummary = groupsSummary,
                    savedContactsSummary = contactsSummary,
                    contextGroupJid = contextChatJid
                )
                if (plan != null) {
                    val executedSummary = executeAiActionPlan(plan, store, groups, contextChatJid, onSettingsChanged)
                    if (executedSummary.isNotBlank()) return executedSummary
                }
            }
        }

        // 15. Polite greeting or honest diagnostic when command was not recognized
        if (Regex("""^(?:hi+|hello+|hey+|হাই|হ্যালো|কেমন আছ|সালাম).*$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return "👋 হ্যালো! *WaNexus 24/7* প্রস্তুত আছে (${if (currentSettings.zeroTokenMode) "0-Token Mode" else "API Mode"})।\n" +
                "• সব কমান্ড দেখতে লিখুন: *commands*\n" +
                "• স্ট্যাটাস দেখতে: *status*\n" +
                "• উদাহরণ: _01711223344 নাম্বারে হাই লিখে ফ্লার্টিং শুরু করো_ বা _রাহুল কে তুই করে বলো_"
        }

        return "⚠️ আপনার নির্দেশটি স্পষ্টভাবে কমান্ড হিসেবে বোঝা যায়নি (কোনো অ্যাকশন চালানো হয়নি)।\n" +
            "• কোন নির্দিষ্ট মানুষকে নির্দেশ দিতে সঠিক নাম্বার (যেমন *017XXXXXXXX*) বা সেভড নাম লিখুন।\n" +
            "• উদাহরণ:\n" +
            "  - _01711223344 রাহুল নামে সেভ করো তারপর ওকে নক করো_\n" +
            "  - _রাহুল কে তুই বলো_ / _017... কে জান সোনা পাখি ময়না বলো_\n" +
            "  - _অ্যান্টি লিংক চালু করো_ | _গ্রুপ #1 অ্যান্টি স্টিকার অন_\n" +
            "• পুরো লিস্ট দেখতে লিখুন: *commands*"
    }

    private fun isTalkToEveryoneCommand(lower: String): Boolean {
        val hasEveryone = Regex("""(?:সবার\s*সাথে|সবাই\s*সাথে|গ্রুপের\s*সবার|everyone|everybody|all\s*members)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val hasExclude = Regex("""(?:বাদ\s*দিয়ে|বাদ\s*দিয়ে|ছাড়া|ছাড়া|শুধু|কেবল|only|except)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val hasTalk = Regex("""(?:কথা\s*বল|আড্ডা|চ্যাট|রিপ্লাই|talk|reply|chat)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val hasClearFocus = Regex("""(?:clear\s*focus|reset\s*focus|ফোকাস\s*(?:ক্লিয়ার|বন্ধ|রিসেট))""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        return hasClearFocus || (hasEveryone && hasTalk && !hasExclude)
    }

    private fun isGroupFocusCommand(cleanText: String, lower: String): Boolean {
        val mentionsGroupOrExclude = Regex("""(?:গ্রুপে|গ্রুপের|group|বাদ\s*দিয়ে|বাদ\s*দিয়ে|ছাড়া|ছাড়া|শুধু|কেবল|only\s+talk|except)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val mentionsTalkOrStyle = Regex("""(?:কথা\s*বল|যুক্তি|যুক্তিতর্ক|তর্ক|বিতর্ক|ফ্লার্ট|ফ্লার্টিং|আলাদা|রিপ্লাই|talk|debate|flirt|reply)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val isKnockBlast = Regex("""(?:নক\s*দে|নক\s*দাও|নক\s*কর|knock)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val hasEveryone = Regex("""(?:সবার|সবাই|everyone|all)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val hasExclude = Regex("""(?:বাদ\s*দিয়ে|বাদ\s*দিয়ে|ছাড়া|ছাড়া|শুধু|কেবল|only|except)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        return !isKnockBlast && mentionsTalkOrStyle && (hasExclude || (mentionsGroupOrExclude && !hasEveryone))
    }

    private fun executeUniversalNaturalCommand(
        cleanText: String,
        store: BotConfigStore,
        groups: List<Pair<String, String>>,
        contextChatJid: String,
        contextGroupName: String,
        onSettingsChanged: (BotSettings) -> Unit
    ): String? {
        val clauses = splitCompoundClauses(cleanText)
        val ctx = ClauseContext()
        val logs = mutableListOf<String>()
        var anyHandled = false

        val overallStyle = detectStyleFromText(cleanText)
        val overallStarter = extractStarterHint(cleanText)

        for (clause in clauses) {
            val cLower = clause.lowercase()
            val phones = extractPhones(clause)
            val mentionedContact = if (phones.isEmpty()) findMentionedSavedContact(clause, store) else null
            val targetPhone = phones.firstOrNull() ?: mentionedContact?.phoneKey ?: ctx.lastPhone
            val rawTargetJid = when {
                phones.isNotEmpty() -> "${phones.first()}@s.whatsapp.net"
                mentionedContact != null -> mentionedContact.jid
                ctx.lastJid.isNotBlank() -> ctx.lastJid
                else -> ""
            }
            val targetJid = BotConfigStore.resolveCanonicalJidSafe(rawTargetJid)
            val targetName = when {
                mentionedContact != null -> mentionedContact.name
                phones.isNotEmpty() -> {
                    val s = store.findContactByNameOrPhone(phones.first())
                    s?.name ?: "+${phones.first()}"
                }
                ctx.lastName.isNotBlank() -> ctx.lastName
                else -> ""
            }

            if (phones.isNotEmpty()) {
                ctx.lastPhone = phones.first()
                ctx.lastJid = targetJid
                ctx.lastName = targetName
            } else if (mentionedContact != null) {
                ctx.lastPhone = mentionedContact.phoneKey
                ctx.lastJid = targetJid
                ctx.lastName = mentionedContact.name
            }

            val isKnockAll = Regex("""(?:সবাইকে\s*(?:একসাথে\s*)?(?:নক|মেসেজ|হাই|হ্যালো)|সব\s*নাম্বারে\s*নক|knock\s*(?:everyone|all)|message\s*all)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)
            val isSaveAction = Regex("""(?:সেভ\s*কর|সেভ\s*দাও|সেভ\s*রাখ|save\b)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)
            val isSendOrKnockAction = Regex("""(?:^send\b|নক\s*দে|নক\s*দাও|নক\s*কর|পাঠাও|পাঠিয়ে\s*দাও|পাঠিয়ে\s*দাও|মেসেজ\s*দাও|বলে\s*দাও|জানিয়ে\s*দাও|জানিয়ে\s*দাও|লিখে\s*দাও|লিখে|লিখো|শুরু\s*কর|knock\b|dm\b|text\b)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)
            val clauseStyle = detectStyleFromText(clause).ifBlank { overallStyle }
            val clauseStarter = extractStarterHint(clause).ifBlank { if (clauses.size == 1) overallStarter else "" }

            // Case A: Knock Everyone ("সবাইকে একসাথে নক দে")
            if (isKnockAll) {
                anyHandled = true
                if (!Wabridge.isConnected()) {
                    logs.add("⚠️ WhatsApp কানেক্টেড নেই—আগে অ্যাপ থেকে Connect করুন।")
                    continue
                }
                val selfJid = try { Wabridge.getSelfJID() } catch (_: Exception) { "" }
                val recipients = resolveBatchRecipients(store, contextChatJid, selfJid, cLower)
                if (recipients.isEmpty()) {
                    logs.add("⚠️ নক করার মতো কোনো সেভড বা পরিচিত কন্টাক্ট পাওয়া যায়নি। আগে অন্তত একটি নাম্বার সেভ করুন বা মেসেজ রিসিভ হলে অটো সেভ হবে।")
                    continue
                }
                val settings = store.loadSettings()
                val geminiKeys = store.getGeminiKeys()
                val literalMsg = Regex("""["“'`](.{2,160}?)["”'`]""").find(clause)?.groupValues?.getOrNull(1)?.trim()
                var sent = 0
                for ((jid, rName) in recipients.take(20)) {
                    try {
                        val canonJid = BotConfigStore.resolveCanonicalJidSafe(jid)
                        val prof = store.getContactProfile(canonJid, "")
                        val msgBody = literalMsg ?: AiBrainEngine.generateStarterMessage(
                            settings = settings,
                            geminiKeys = geminiKeys,
                            targetName = rName,
                            instructionText = clause,
                            desiredStyle = clauseStyle,
                            starterHint = clauseStarter,
                            honorific = prof?.honorific.orEmpty(),
                            customNickname = prof?.customNickname.orEmpty()
                        )
                        if (clauseStyle.isNotBlank()) {
                            store.upsertContactPolicy(canonJid, rName, clauseStyle, clause.take(160))
                        }
                        store.clearTakeoverFor(canonJid)
                        Wabridge.sendPresence(canonJid, true)
                        Thread.sleep(650L)
                        Wabridge.sendText(canonJid, msgBody, "", "", "", "")
                        Wabridge.sendPresence(canonJid, false)
                        store.appendOwnerTurn(canonJid, msgBody)
                        store.incrementDailyReplyCount()
                        sent += 1
                    } catch (_: Exception) {
                    }
                }
                val updated = settings.copy(masterEnabled = true, autoReplyEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                logs.add("✅ *সবাইকে নক করা সম্পন্ন:* মোট *$sent/${recipients.take(20).size}* জনকে মেসেজ পাঠানো হয়েছে${if (clauseStyle.isNotBlank()) " (মোড: *$clauseStyle*)" else ""}।")
                continue
            }

            // Case B: Save Contact ("এই নাম্বারটা সেভ করো" / "01711223344 রাহুল নামে সেভ করো")
            if (isSaveAction) {
                anyHandled = true
                if (targetPhone.isBlank() && targetJid.isBlank()) {
                    logs.add("⚠️ যে নাম্বারটি সেভ করতে চান সেটি লিখুন (যেমন: *01711223344 রাহুল নামে সেভ করো*)।")
                    continue
                }
                val explicitName = extractSaveName(clause, phones)
                val saved = store.saveOrUpdateContact(targetPhone.ifBlank { targetJid }, explicitName, targetJid)
                if (saved != null) {
                    ctx.lastPhone = saved.phoneKey
                    ctx.lastJid = saved.jid
                    ctx.lastName = saved.name
                    logs.add("✅ কন্টাক্ট সেভ হয়েছে: *${saved.name}* (+${saved.phoneKey})")
                }
                if (!isSendOrKnockAction) {
                    continue
                }
            }

            // Case C: Feature toggles inside natural Bengali sentences ("অটোরিপ্লাই চালু করো", "অ্যান্টি লিংক বন্ধ করো")
            if (tryHandleNaturalToggleClause(cLower, store, onSettingsChanged, logs)) {
                anyHandled = true
                continue
            }

            // Case C2: Manual Honorific / Relationship / Custom Pet-Name Lock
            // Supports: "স্যার/ভাই/আপু/বোন/তুই/তুমি/আপনি বলো" + pet-names like "জান সোনা পাখি ময়না বলো"
            val petChain = ConversationAlgorithmEngine.extractPetNameChain(clause)
            val requestedHonorific = when {
                Regex("""(?:স্যার\s*বল|স্যার\s*ডাক|কে\s*স্যার|call\s*sir|অফিসিয়াল|অফিশিয়াল)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower) -> "স্যার"
                Regex("""(?:আপু\s*বল|আপু\s*ডাক|কে\s*আপু|call\s*apu)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower) -> "আপু"
                Regex("""(?:বোন\s*বল|বোন\s*ডাক|কে\s*বোন|call\s*bon|ছোট\s*বোন)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower) -> "বোন"
                Regex("""(?:ভাই\s*বল|ভাই\s*ডাক|কে\s*ভাই|call\s*bhai)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower) -> "ভাই"
                Regex("""(?:তুই\s*বল|তুই\s*করে|তুই\s*ডাক|call\s*tui)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower) -> "তুই"
                Regex("""(?:আপনি\s*বল|আপনি\s*করে|আপনি\s*ডাক|call\s*apni)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower) -> "আপনি"
                Regex("""(?:তুমি\s*বল|তুমি\s*করে|তুমি\s*ডাক)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower) || petChain.isNotBlank() -> "তুমি"
                else -> ""
            }
            if ((requestedHonorific.isNotBlank() || petChain.isNotBlank()) && targetJid.isNotBlank() && !isSendOrKnockAction) {
                anyHandled = true
                val resolvedName = targetName.ifBlank { "+${targetJid.substringBefore('@')}" }
                val finalHonorific = requestedHonorific.ifBlank { "তুমি" }
                val cat = when {
                    finalHonorific == "স্যার" -> "official"
                    finalHonorific == "আপু" -> "sister_apu"
                    finalHonorific == "বোন" -> "sister_bon"
                    finalHonorific == "তুই" -> "peer_tui"
                    finalHonorific == "তুমি" || petChain.isNotBlank() -> "flirt"
                    else -> "public_friendly"
                }
                store.clearTakeoverFor(targetJid)
                store.saveOrUpdateContact(targetPhone.ifBlank { targetJid }, resolvedName, targetJid)
                store.setManualHonorificAndCategory(targetJid, resolvedName, cat, finalHonorific, petChain)
                val nickNote = if (petChain.isNotBlank()) " | ডাকনাম *«$petChain»*" else ""
                logs.add("✅ *$resolvedName*-এর প্রোফাইল লক হয়েছে: ক্যাটাগরি *$cat* | সম্বোধন *«$finalHonorific»*$nickNote")
                continue
            }

            // Case D: Targeted DM Knock / Message + Optional Ongoing Style ("017... নাম্বারে হাই লিখে ফ্লার্টিং শুরু করো")
            if (isSendOrKnockAction || clauseStyle.isNotBlank()) {
                val mentionsUnresolvedPlaceholder = targetJid.isBlank() &&
                    Regex("""(?:অমুক|এই\s*নাম্বার|ওই\s*নাম্বার|নাম্বারে|নম্বরে|নক|তার\s*সাথে|এটাকে)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)
                if (mentionsUnresolvedPlaceholder) {
                    anyHandled = true
                    logs.add("⚠️ সঠিক নাম্বার (যেমন 017XXXXXXXX) বা আগে সেভ করা নাম উল্লেখ করুন।")
                    continue
                }
                if (targetJid.isNotBlank()) {
                    anyHandled = true
                    val settings = store.loadSettings()
                    val resolvedName = targetName.ifBlank { "+${targetJid.substringBefore('@')}" }
                    store.clearTakeoverFor(targetJid)
                    store.saveOrUpdateContact(targetPhone.ifBlank { targetJid }, resolvedName, targetJid)

                    if (requestedHonorific.isNotBlank() || petChain.isNotBlank()) {
                        val fh = requestedHonorific.ifBlank { if (clauseStyle == "flirt") "তুমি" else "আপনি" }
                        val cat = when (fh) {
                            "স্যার" -> "official"
                            "আপু" -> "sister_apu"
                            "বোন" -> "sister_bon"
                            "তুই" -> "peer_tui"
                            "তুমি" -> "flirt"
                            else -> "public_friendly"
                        }
                        store.setManualHonorificAndCategory(targetJid, resolvedName, cat, fh, petChain)
                    }

                    if (clauseStyle.isNotBlank()) {
                        store.upsertContactPolicy(targetJid, resolvedName, clauseStyle, cleanText.take(200))
                        logs.add("🎭 *$resolvedName*-এর জন্য অটো-রিপ্লাই মোড সেট হয়েছে: *$clauseStyle*")
                    }

                    val shouldSendNow = isSendOrKnockAction && (!ctx.alreadyMessagedTarget || clauseStarter.isNotBlank())
                    if (shouldSendNow) {
                        if (!Wabridge.isConnected()) {
                            logs.add("⚠️ WhatsApp কানেক্টেড নেই, তাই *$resolvedName*-কে মেসেজ পাঠানো যায়নি (পলিসি সেভ আছে)।")
                            continue
                        }
                        val explicitBody = if (Regex("""(?:^send\b|পাঠাও|পাঠিয়ে দাও|পাঠিয়ে দাও|মেসেজ দাও|বলে দাও|জানিয়ে দাও|জানিয়ে দাও)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower) && clauseStyle.isBlank()) {
                            stripCommandRouting(clause, phones, resolvedName)
                        } else ""

                        val prof = store.getContactProfile(targetJid, targetPhone)
                        val finalMsg = when {
                            explicitBody.length >= 2 -> explicitBody
                            clauseStarter.isNotBlank() && clauses.size > 1 -> clauseStarter
                            else -> AiBrainEngine.generateStarterMessage(
                                settings = settings,
                                geminiKeys = store.getGeminiKeys(),
                                targetName = resolvedName,
                                instructionText = cleanText,
                                desiredStyle = clauseStyle,
                                starterHint = clauseStarter,
                                honorific = prof?.honorific.orEmpty(),
                                customNickname = prof?.customNickname.orEmpty()
                            )
                        }
                        try {
                            Wabridge.sendPresence(targetJid, true)
                            Thread.sleep(600L)
                            Wabridge.sendText(targetJid, finalMsg, "", "", "", "")
                            Wabridge.sendPresence(targetJid, false)
                            store.appendOwnerTurn(targetJid, finalMsg)
                            store.incrementDailyReplyCount()
                            ctx.alreadyMessagedTarget = true
                            logs.add("📩 *$resolvedName*-কে পাঠানো হয়েছে: \"$finalMsg\"")
                        } catch (e: Exception) {
                            logs.add("⚠️ মেসেজ পাঠানো যায়নি (WhatsApp কানেকশন দেখুন): ${e.message}")
                        }
                    }
                    val updated = settings.copy(masterEnabled = true, autoReplyEnabled = true)
                    store.saveSettings(updated); onSettingsChanged(updated)
                }
            }
        }

        if (!anyHandled || logs.isEmpty()) return null
        return logs.joinToString("\n")
    }

    private fun tryHandleNaturalToggleClause(
        lower: String,
        store: BotConfigStore,
        onSettingsChanged: (BotSettings) -> Unit,
        logs: MutableList<String>
    ): Boolean {
        val turnOn = Regex("""(?:অন|চালু|সক্রিয়|\bon\b|enable|start)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val turnOff = Regex("""(?:অফ|বন্ধ|\boff\b|disable|stop)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (!turnOn && !turnOff) return false
        val s = store.loadSettings()
        return when {
            Regex("""(?:জিরো\s*টোকেন|zero[\s-]?token)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(zeroTokenMode = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "⚡" else "🌐"} জিরো-টোকেন অফলাইন মোড ${if (turnOn) "চালু (০ টোকেন)" else "বন্ধ"} হয়েছে।"); true
            }
            Regex("""(?:অ্যান্টি\s*লিংক|এন্টি\s*লিংক|anti[\s-]?link)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val mode = if (turnOff) "off" else parseModerationAction(lower)
                val u = if (mode == "off") s.copy(antiLinkEnabled = false) else s.copy(antiLinkEnabled = true, antiLinkAction = mode)
                store.clearGroupModerationOverrides("antilink")
                store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (mode != "off") "🛡️" else "🛑"} গ্লোবাল অ্যান্টি-লিংক ${if (mode == "off") "বন্ধ" else "চালু ($mode)"} হয়েছে।"); true
            }
            Regex("""(?:অ্যান্টি\s*স্টিকার|এন্টি\s*স্টিকার|anti[\s-]?sticker)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val mode = if (turnOff) "off" else parseModerationAction(lower)
                val u = if (mode == "off") s.copy(antiStickerEnabled = false) else s.copy(antiStickerEnabled = true, antiStickerAction = mode)
                store.clearGroupModerationOverrides("antisticker")
                store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (mode != "off") "🛡️" else "🛑"} গ্লোবাল অ্যান্টি-স্টিকার ${if (mode == "off") "বন্ধ" else "চালু ($mode)"} হয়েছে।"); true
            }
            Regex("""(?:মাস্টার\s*বট|পুরো\s*বট)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(masterEnabled = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "✅" else "🛑"} মাস্টার বট ${if (turnOn) "চালু" else "বন্ধ"} হয়েছে।"); true
            }
            Regex("""(?:অটোরিপ্লাই|অটো\s*রিপ্লাই|ডিম|\bdm\b)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(autoReplyEnabled = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "✅" else "🛑"} প্রাইভেট অটো-রিপ্লাই ${if (turnOn) "চালু" else "বন্ধ"} হয়েছে।"); true
            }
            Regex("""(?:গ্রুপ\s*এআই|group\s*ai)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(groupAiEnabled = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "✅" else "🛑"} গ্রুপ এআই ${if (turnOn) "চালু" else "বন্ধ"} হয়েছে।"); true
            }
            Regex("""(?:রিয়্যাকশন|রিয়্যাকশন|react)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(reactionsEnabled = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "✅" else "🛑"} ইমোজি রিয়্যাকশন ${if (turnOn) "চালু" else "বন্ধ"} হয়েছে।"); true
            }
            Regex("""(?:স্টোরি|স্ট্যাটাস\s*অটো|story)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(storyAutoEnabled = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "✅" else "🛑"} স্টোরি অটোমেশন ${if (turnOn) "চালু" else "বন্ধ"} হয়েছে।"); true
            }
            Regex("""(?:টাইপিং|typing)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(humanTypingEnabled = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "✅" else "🛑"} হিউম্যান টাইপিং ডিলে ${if (turnOn) "চালু" else "বন্ধ"} হয়েছে।"); true
            }
            Regex("""(?:ভয়েস\s*রিড|ভয়েস\s*রিড|voiceread)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(voiceReadEnabled = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "✅" else "🛑"} ভয়েস নোট রিডার ${if (turnOn) "চালু" else "বন্ধ"} হয়েছে।"); true
            }
            Regex("""(?:স্কিল|skills)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(skillsEnabled = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "✅" else "🛑"} স্কিল রাউটিং ${if (turnOn) "চালু" else "বন্ধ"} হয়েছে।"); true
            }
            else -> false
        }
    }

    private fun resolveBatchRecipients(
        store: BotConfigStore,
        contextChatJid: String,
        selfJid: String,
        lowerCommand: String
    ): List<Pair<String, String>> {
        if (contextChatJid.endsWith("@g.us") && Regex("""(?:গ্রুপের|এই\s*গ্রুপ|group)""", RegexOption.IGNORE_CASE).containsMatchIn(lowerCommand)) {
            val csv = try { Wabridge.getGroupParticipantsCSV(contextChatJid) } catch (_: Exception) { "" }
            if (csv.isNotBlank()) {
                return csv.split(',').mapNotNull { j ->
                    val clean = j.trim()
                    if (clean.isBlank()) null else clean to "+${clean.substringBefore('@')}"
                }
            }
        }
        return store.getAllKnownRecipientJids(selfJid)
    }

    private fun executeAiActionPlan(
        plan: JSONObject,
        store: BotConfigStore,
        groups: List<Pair<String, String>>,
        contextChatJid: String,
        onSettingsChanged: (BotSettings) -> Unit
    ): String {
        val actions = plan.optJSONArray("actions") ?: return ""
        if (actions.length() == 0) return ""
        val results = mutableListOf<String>()
        val settings = store.loadSettings()
        val geminiKeys = store.getGeminiKeys()
        var lastTargetJid = ""
        var lastTargetName = ""

        for (i in 0 until actions.length()) {
            val a = actions.optJSONObject(i) ?: continue
            val type = a.optString("type", "").lowercase().trim()
            val phone = normalizePhoneDigits(a.optString("phone", ""))
            val name = a.optString("name", "").trim()
            val style = a.optString("style", "").trim()
            val honorific = a.optString("honorific", "").trim()
            val nickname = a.optString("nickname", "").trim()
            val rule = a.optString("rule", "").trim()
            val starter = a.optString("starter", "").trim()
            val msg = a.optString("message", "").trim()

            when (type) {
                "save_contact" -> {
                    val key = phone.ifBlank { name }
                    if (key.isNotBlank()) {
                        val saved = store.saveOrUpdateContact(key, name)
                        if (saved != null) {
                            lastTargetJid = saved.jid
                            lastTargetName = saved.name
                            results.add("✅ কন্টাক্ট সেভ: *${saved.name}* (+${saved.phoneKey})")
                        }
                    }
                }
                "send_dm" -> {
                    val savedMatch = if (phone.isBlank() && name.isNotBlank()) store.findContactByNameOrPhone(name) else null
                    val rawJid = when {
                        phone.isNotBlank() -> "$phone@s.whatsapp.net"
                        savedMatch != null -> savedMatch.jid
                        else -> lastTargetJid
                    }
                    val jid = BotConfigStore.resolveCanonicalJidSafe(rawJid)
                    val targetLabel = name.ifBlank { savedMatch?.name ?: lastTargetName.ifBlank { "+$phone" } }
                    if (jid.isNotBlank()) {
                        lastTargetJid = jid
                        lastTargetName = targetLabel
                        store.clearTakeoverFor(jid)
                        store.saveOrUpdateContact(phone.ifBlank { jid }, targetLabel, jid)
                        if (style.isNotBlank() || rule.isNotBlank()) {
                            store.upsertContactPolicy(jid, targetLabel, style.ifBlank { "normal" }, rule)
                        }
                        if (!Wabridge.isConnected()) {
                            results.add("⚠️ WhatsApp কানেক্টেড নেই—*$targetLabel*-কে মেসেজ পাঠানো যায়নি।")
                            continue
                        }
                        val prof = store.getContactProfile(jid, phone)
                        val outMsg = msg.ifBlank {
                            AiBrainEngine.generateStarterMessage(
                                settings = settings,
                                geminiKeys = geminiKeys,
                                targetName = targetLabel,
                                instructionText = rule.ifBlank { msg },
                                desiredStyle = style,
                                starterHint = starter,
                                honorific = honorific.ifBlank { prof?.honorific.orEmpty() },
                                customNickname = nickname.ifBlank { prof?.customNickname.orEmpty() }
                            )
                        }
                        try {
                            Wabridge.sendPresence(jid, true)
                            Thread.sleep(550L)
                            Wabridge.sendText(jid, outMsg, "", "", "", "")
                            Wabridge.sendPresence(jid, false)
                            store.appendOwnerTurn(jid, outMsg)
                            store.incrementDailyReplyCount()
                            results.add("📩 *$targetLabel*-কে পাঠানো হয়েছে: \"$outMsg\"")
                        } catch (e: Exception) {
                            results.add("⚠️ মেসেজ পাঠানো যায়নি: ${e.message}")
                        }
                    }
                }
                "knock_all" -> {
                    if (!Wabridge.isConnected()) {
                        results.add("⚠️ WhatsApp কানেক্টেড নেই—নক পাঠানো যায়নি।")
                        continue
                    }
                    val selfJid = try { Wabridge.getSelfJID() } catch (_: Exception) { "" }
                    val list = store.getAllKnownRecipientJids(selfJid)
                    var sent = 0
                    for ((rawJid, rName) in list.take(20)) {
                        val jid = BotConfigStore.resolveCanonicalJidSafe(rawJid)
                        val outMsg = msg.ifBlank {
                            AiBrainEngine.generateStarterMessage(settings, geminiKeys, rName, rule, style, starter)
                        }
                        try {
                            if (style.isNotBlank()) store.upsertContactPolicy(jid, rName, style, rule)
                            store.clearTakeoverFor(jid)
                            Wabridge.sendText(jid, outMsg, "", "", "", "")
                            store.appendOwnerTurn(jid, outMsg)
                            store.incrementDailyReplyCount()
                            sent += 1
                            Thread.sleep(500L)
                        } catch (_: Exception) {}
                    }
                    results.add("✅ মোট *$sent* জনকে নক করা হয়েছে।")
                }
                "set_contact_rule", "set_honorific" -> {
                    val savedMatch = if (phone.isBlank() && name.isNotBlank()) store.findContactByNameOrPhone(name) else null
                    val rawKey = phone.ifBlank { savedMatch?.jid ?: lastTargetJid }
                    val canonKey = BotConfigStore.resolveCanonicalJidSafe(rawKey)
                    val targetLabel = name.ifBlank { savedMatch?.name ?: "+$phone" }
                    if (canonKey.isNotBlank()) {
                        store.clearTakeoverFor(canonKey)
                        if (style.isNotBlank() || rule.isNotBlank()) {
                            store.upsertContactPolicy(canonKey, targetLabel, style.ifBlank { "normal" }, rule)
                        }
                        if (honorific.isNotBlank() || nickname.isNotBlank()) {
                            val h = honorific.ifBlank { "তুমি" }
                            val cat = when (h) {
                                "স্যার" -> "official"
                                "আপু" -> "sister_apu"
                                "বোন" -> "sister_bon"
                                "তুই" -> "peer_tui"
                                "তুমি" -> "flirt"
                                else -> "public_friendly"
                            }
                            store.setManualHonorificAndCategory(canonKey, targetLabel, cat, h, nickname)
                        }
                        results.add("🎭 *$targetLabel*: রুল/সম্বোধন আপডেট হয়েছে (*${honorific.ifBlank { style.ifBlank { "custom" } }}*)")
                    }
                }
                "set_group_focus" -> {
                    val gTarget = a.optString("groupTarget", "")
                    val resolvedGrp = resolveTargetGroup(gTarget.lowercase(), groups)?.first
                        ?: contextChatJid.takeIf { it.endsWith("@g.us") }
                        ?: "GLOBAL"
                    val key = phone.ifBlank { name.lowercase() }
                    if (key.isNotBlank()) {
                        store.setGroupFocusRule(resolvedGrp, key, name.ifBlank { "+$phone" }, a.optBoolean("excludeOthers", true), rule, style)
                        val u = settings.copy(masterEnabled = true, groupAiEnabled = true, groupAiMode = "active_chat")
                        store.saveSettings(u); onSettingsChanged(u)
                        results.add("✅ গ্রুপ ফোকাস সেট: *${name.ifBlank { key }}*")
                    }
                }
                "clear_group_focus" -> {
                    store.clearAllGroupFocusRules()
                    val u = settings.copy(masterEnabled = true, groupAiEnabled = true, groupAiMode = "active_chat", groupMaxPeople = 0)
                    store.saveSettings(u); onSettingsChanged(u)
                    results.add("✅ গ্রুপ ফোকাস রিসেট—সবার সাথে একসাথে কথা বলা চালু!")
                }
                "set_group_rule" -> {
                    val gTarget = a.optString("groupTarget", "")
                    val resolvedGrp = resolveTargetGroup(gTarget.lowercase(), groups)?.first
                        ?: contextChatJid.takeIf { it.endsWith("@g.us") }
                    val newRule = rule.ifBlank { a.optString("value", "").trim() }
                    if (newRule.isNotBlank()) {
                        if (resolvedGrp != null) {
                            store.setGroupCustomRule(resolvedGrp, newRule)
                            results.add("✅ গ্রুপ রুল সেভ হয়েছে।")
                        } else {
                            val u = settings.copy(groupCustomRule = newRule)
                            store.saveSettings(u); onSettingsChanged(u)
                            results.add("✅ গ্লোবাল গ্রুপ রুল সেভ হয়েছে।")
                        }
                    }
                }
                "set_tone" -> {
                    val valTone = a.optString("value", style).lowercase().trim()
                    val mapped = when {
                        valTone.contains("formal") -> "executive_formal"
                        valTone.contains("polite") || valTone.contains("warm") -> "warm_polite"
                        valTone.contains("sharp") || valTone.contains("shut") -> "sharp_shut_down"
                        else -> "witty_flirty"
                    }
                    val u = settings.copy(assistantTone = mapped)
                    store.saveSettings(u); onSettingsChanged(u)
                    results.add("🎭 AI টোন পরিবর্তন হয়েছে: *$mapped*")
                }
                "set_model" -> {
                    val valMod = a.optString("value", "").lowercase()
                    val mapped = when {
                        valMod.contains("pro") -> "gemini-2.5-pro"
                        valMod.contains("2.0") -> "gemini-2.0-flash"
                        else -> "gemini-2.5-flash"
                    }
                    val u = settings.copy(geminiModel = mapped)
                    store.saveSettings(u); onSettingsChanged(u)
                    results.add("🧠 মডেল পরিবর্তন হয়েছে: *$mapped*")
                }
                "set_limit" -> {
                    val cap = a.optString("value", "").filter { it.isDigit() }.toIntOrNull()?.coerceIn(5, 2000)
                    if (cap != null) {
                        val u = settings.copy(dailyLimit = cap)
                        store.saveSettings(u); onSettingsChanged(u)
                        results.add("✅ Daily Limit -> *$cap*")
                    }
                }
                "set_cooldown" -> {
                    val sec = a.optString("value", "").filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 120)
                    if (sec != null) {
                        val u = settings.copy(dmCooldownSec = sec)
                        store.saveSettings(u); onSettingsChanged(u)
                        results.add("⏳ DM Cooldown -> *${sec}s*")
                    }
                }
                "clear_pause" -> {
                    val c = store.clearAllTakeovers()
                    results.add("✅ টেকওভার পজ রিসেট হয়েছে ($c চ্যাট)।")
                }
                "toggle_feature" -> {
                    val feat = a.optString("feature", "").lowercase()
                    val on = a.optBoolean("enabled", true)
                    val value = a.optString("value", "delete").ifBlank { "delete" }
                    val cur = store.loadSettings()
                    val updated = when (feat) {
                        "master" -> cur.copy(masterEnabled = on)
                        "autoreply" -> cur.copy(autoReplyEnabled = on)
                        "groupai" -> cur.copy(groupAiEnabled = on)
                        "reactions" -> cur.copy(reactionsEnabled = on)
                        "story" -> cur.copy(storyAutoEnabled = on)
                        "antilink" -> {
                            store.clearGroupModerationOverrides("antilink")
                            cur.copy(antiLinkEnabled = on, antiLinkAction = value)
                        }
                        "antisticker" -> {
                            store.clearGroupModerationOverrides("antisticker")
                            cur.copy(antiStickerEnabled = on, antiStickerAction = value)
                        }
                        "antibad" -> {
                            for ((gJid, _) in groups) store.setGroupAntiBadMode(gJid, if (on) value else "off")
                            cur
                        }
                        "typing" -> cur.copy(humanTypingEnabled = on)
                        "takeover" -> cur.copy(ownerTakeoverEnabled = on)
                        "strictadmin" -> cur.copy(strictAdminModeration = on)
                        "skills" -> cur.copy(skillsEnabled = on)
                        "voiceread" -> cur.copy(voiceReadEnabled = on)
                        "zerotoken" -> cur.copy(zeroTokenMode = on)
                        else -> cur
                    }
                    store.saveSettings(updated); onSettingsChanged(updated)
                    results.add("✅ $feat -> ${if (on) "ON" else "OFF"}")
                }
                "reply_only" -> {
                    val confirm = plan.optString("confirmText", "")
                    if (confirm.isNotBlank()) results.add(confirm)
                }
            }
        }
        return if (results.isNotEmpty()) results.joinToString("\n") else ""
    }

    private fun fetchJoinedGroupsWithCount(): List<Triple<String, String, Int>> {
        return try {
            val arr = JSONArray(Wabridge.getJoinedGroupsJSON())
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                Triple(
                    obj.optString("jid"),
                    obj.optString("name"),
                    obj.optInt("participantCount", 0)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun buildFullEnglishCommandList(settings: BotSettings, store: BotConfigStore, statusLabel: String): String = """
🤖 *WaNexus Complete Command List*
Status: *$statusLabel* | Replies Today: *${store.getDailyReplyCount()}/${settings.dailyLimit}*
Mode: *${if (settings.zeroTokenMode) "⚡ 100% Zero-Token Offline" else "🌐 API Mode"}*

🌟 *0. UNIVERSAL NATURAL COMMANDS (বাংলা / English — যেকোনোভাবে লিখুন!)*
• *01711223344 রাহুল নামে সেভ করো তারপর ওকে নক করো* -> কন্টাক্ট সেভ + সাথে সাথে নক
• *01711223344 নাম্বারে হাই লিখে প্রথমে দেন তার সাথে ফ্লার্টিং শুরু করো* -> হাই মেসেজ + ফ্লার্টিং মোড চালু
• *গ্রুপের সবার সাথে বাদ দিয়ে রাহুল এর সাথে যুক্তিতর্ক দিয়ে কথা বলো* -> শুধু টার্গেটের সাথে যুক্তি-তর্ক, অন্যরা বাদ
• *সবার সাথে একসাথে কথা বলো* -> গ্রুপ ফোকাস ক্লিয়ার ও সবার সাথে চালু
• *সবাইকে একসাথে নক দে* -> সব পরিচিত/সেভড নাম্বারে একসাথে নক
• *contacts* / *সেভড নাম্বার* -> সব হোয়াটসঅ্যাপ ও সেভড কন্টাক্ট দেখুন

📌 *1. SELF-CHAT COMMANDS (Use in Your Own Number Chat — with or without `.`)*
• *help* / *commands* -> Show this full list
• *status* -> Live bot, group rule, focus & moderation status
• *zerotoken on* / *zerotoken off* -> 100% 0-Token Offline Mode ON/OFF
• *ping* -> Check connection latency
• *groups* -> List joined groups with #numbers
• *ai <question>* -> Ask Offline Smart / API assistant
• *bot on* / *bot off* -> Master Bot ON/OFF
• *autoreply on* / *autoreply off* -> DM Auto-Reply ON/OFF
• *groupai on* / *groupai off* -> Global Group AI ON/OFF
• *groupai mode smart|mention|active* -> Group AI mode
• *grouprule <your rule>* -> Set custom Group AI rule (or *grouprule #1 <rule>*)
• *grouprule show* / *grouprule clear* -> View or reset Group rule
• *grouppeople <number|all>* -> Max active members in group (e.g. *5* or *all*)
• *groupcooldown <seconds>* -> Group per-member reply cooldown (1-300s)
• *strictadmin on|off* -> Enforce Anti-Link/Sticker even on group admins
• *react on* / *react off* -> Emoji Reactions ON/OFF
• *story on* / *story off* -> Story Auto View/React/Reply
• *typing on* / *typing off* -> Human typing delay ON/OFF
• *takeover on* / *takeover off* -> Owner pause ON/OFF
• *takeover <minutes>* -> Set pause timer (e.g. 30)
• *clearpause* -> Unlock all paused chats
• *tone formal|polite|flirty|sharp* -> AI personality
• *model flash|2.0|pro* -> Switch Gemini model
• *limit <number>* -> Daily safety cap (5-2000)
• *cooldown <seconds>* -> DM cooldown (0-120s)
• *send <phone> <message>* -> Direct DM from self-chat

🛡️ *2. MODERATION COMMANDS (Use in Group as `.cmd` OR Self-Chat with `#1`)*
• *.antilink delete on* / *.antilink on* -> Silent delete links (no spam SMS)
• *.antilink warn* -> Warn link senders (3/3 kick)
• *.antilink kick* -> Delete link + instant kick
• *.antilink off* -> Disable Anti-Link
• *.antisticker delete on* / *.antisticker on* -> Silent delete stickers
• *.antisticker warn* -> Warn sticker senders (3/3 kick)
• *.antisticker kick* -> Delete sticker + instant kick
• *.antisticker off* -> Disable Anti-Sticker
• *.antibad delete on* / *.antibad warn* / *.antibad off* -> Badword filter
• *.addbadword <word>* / *.delbadword <word>* / *.badwords*
• *.strictadmin on|off* -> Also moderate group admins

👥 *3. GROUP ADMIN COMMANDS (Use Inside Any Group)*
• *.groupinfo* -> Check group protections, rule & admin status
• *.grouprule <rule>* -> Set custom rule for this group
• *.grouppeople <count|all>* -> Set active people limit for this group
• *.kick* (@tag / reply / phone) -> Remove member
• *.add <phone>* -> Add member to group
• *.promote* / *.demote* (@tag / reply / phone) -> Admin role
• *.warn* / *.resetwarn* (@tag / reply / phone) -> Warnings (3/3 kick)
• *.del* (reply to message) -> Delete message for everyone
• *.tagall [msg]* -> Mention all members visibly
• *.hidetag [msg]* -> Silent tag all members
• *.mute* / *.close* -> Admins-only group chat
• *.unmute* / *.open* -> Open group chat to all
• *.lock* / *.unlock* -> Lock/unlock group info edits

👤 *4. CONTACT POLICY & MIRROR COMMANDS (Self-Chat)*
• *mute <phone>* / *hold <phone>* / *engage <phone>* / *normal <phone>*
• *ফ্লার্টিং অফ করো <name/phone>* -> Flirt বন্ধ করে normal মোড
• *policies* -> List active contact rules
• *stats* / *profiles* -> SQLite DB & auto-classified contacts
• *notes* / *clearnotes* -> View or clear urgent inbox notes
• *017... কে তুই/তুমি/আপনি/স্যার/ভাই/আপু/বোন বলো* -> Lock exact address tier
• *017... কে জান সোনা পাখি ময়না বলো* -> Lock custom pet-name mirroring

🧩 *5. STREAMING SKILLS & VOICE COMMANDS (Self-Chat)*
• *skills* -> List all absorbed SQLite skills (0-token)
• *skill on/off <name>* -> Enable or pause any skill
• *import <owner/repo or github-url>* -> Stream & absorb GitHub skills/configs (0-token)
• *imports* -> Show recent .zip / GitHub imports
• *voice on/off* -> Auto-read incoming WhatsApp voice notes (0-token Android STT)
• *voicereply on/off* -> Cloned voice note replies (requires Voice Clone API)
    """.trimIndent()
}
