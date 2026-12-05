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
        "আমাকে", "আমার", "তোমার", "তোমাকে", "তার", "তাকে", "ওকে", "এটা", "এটাকে", "এই", "ওই",
        "শুধু", "বাদ", "দিয়ে", "দিয়ে", "ছাড়া", "ছাড়া", "কথা", "বলো", "কথা বলো", "সাথে", "একসাথে",
        "স্কিল", "স্কিলস", "সিস্টেম", "সিস্টেমের", "ভিতর", "ভিতরে", "মধ্যে", "লিস্ট", "তালিকা", "যত",
        "আছে", "থাকা", "দাও", "দেখাও", "পাঠাও", "করো", "কর", "করে", "করবে", "করবা", "সেভ",
        "ডিলিট", "ডিলেট", "রিমুভ", "মুছে", "মুছ", "না", "নয়", "পারমিশন", "লগ", "লগস", "সিস্টেম লগ",
        "সেটিংস", "সেটিং", "রুল", "নিয়ম", "নিয়ম", "ইনস্ট্রাকশন", "ইন্সট্রাকশন", "এপিআই", "স্ট্যাটাস",
        "রিপোর্ট", "ভল্ট", "শিডিউল", "প্রোফাইল", "পলিসি", "নোট", "স্টোরি", "অটো", "রিপ্লাই",
        "মেসেজ", "এসএমএস", "হ্যালো", "হাই", "সব", "সমস্ত", "কিছু", "কোন", "কি", "কী", "কয়টি", "কতগুলো",
        "কিভাবে", "কেমন", "পড়", "পড়ো", "রিড", "চেক", "অ্যাড", "যোগ",
        "everyone", "everybody", "all", "group", "member", "person", "someone", "contact", "contacts",
        "number", "him", "her", "them", "only", "skill", "skills", "system", "list", "show", "give",
        "inside", "delete", "remove", "save", "without", "dont", "don't", "logs", "log", "permission",
        "permissions", "settings", "setting", "rules", "rule", "status", "vault", "schedule", "schedules",
        "sms", "message", "send", "read", "check", "there", "your", "this", "that", "here"
    )

    private val ANTI_LINK_PAT = Regex(
        """(?<![a-z])anti[\s-]?link(?![a-z])|অ্যান্টি\s*লি[ংঙ]্?ক|এন্টি\s*লি[ংঙ]্?ক|এন্ট্রি\s*লি[ংঙ]্?ক|লিংক\s*(?:ব্লক|ডিলিট|বন্ধ|অফ|চালু|অন|সতর্ক|কিক)""",
        RegexOption.IGNORE_CASE
    )
    private val ANTI_STICKER_PAT = Regex(
        """(?<![a-z])anti[\s-]?sticker(?![a-z])|অ্যান্টি\s*স্টিকার|এন্টি\s*স্টিকার|এন্ট্রি\s*স্টিকার|স্টিকার\s*(?:ব্লক|ডিলিট|বন্ধ|অফ|চালু|অন|সতর্ক|কিক)""",
        RegexOption.IGNORE_CASE
    )
    private val ANTI_BAD_PAT = Regex(
        """(?<![a-z])(?:anti[\s-]?bad|bad\s*word)(?![a-z])|অ্যান্টি\s*ব্যাড|এন্টি\s*ব্যাড|এন্ট্রি\s*ব্যাড|গালি\s*(?:ব্লক|ফিল্টার|বন্ধ|অফ|চালু|অন)""",
        RegexOption.IGNORE_CASE
    )
    private val STRICT_ADMIN_PAT = Regex(
        """(?<![a-z])strict[\s-]?admin(?![a-z])|স্ট্রিক্ট\s*(?:এডমিন|অ্যাডমিন)""",
        RegexOption.IGNORE_CASE
    )
    private val GROUP_AI_PAT = Regex("""(?:গ্রুপ\s*এআই|group\s*ai|groupai)""", RegexOption.IGNORE_CASE)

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
            Regex("""(?:^\.?send\b|আমার|তুমি|আপনি|দয়া করে|প্লিজ|কে|কেউ|এই নাম্বারটা|এই নাম্বারে|এই নম্বরে|নাম্বারটা|নম্বরটা|নাম্বারে|নম্বরে|সেভ\s*না\s*করে|সেভ\s*করবা\s*না|সেভ\s*করো\s*না|সেভ\s*ছাড়া|সেভ\s*ছাড়া|without\s*sav(?:e|ing)|don'?t\s*save|এসএমএস|মেসেজ|পাঠাও|পাঠিয়ে দাও|পাঠিয়ে দাও|মেসেজ দাও|এসএমএস দাও|বলে দাও|জানিয়ে দাও|জানিয়ে দাও|নক দাও|নক দে|নক করো|বলো যে|লিখে|লিখো|বলে|প্রথমে|শুরু করো|send to|dm to|knock)""", RegexOption.IGNORE_CASE),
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

    private fun isStatusQuestionNotCommand(lower: String): Boolean {
        val asksQuestion = Regex(
            """(?:\?|কতগুলো|কোন\s*কোন|আছে\s*কিনা|হয়েছে\s*কিনা|অবস্থা\s*কী|দেখাও\s*তো|বলতে\s*পারো|নাকি|ভালো\s*হবে|সুবিধা|অসুবিধা|ভালো\s*মন্দ|ভালো\s*না|কেমন\s*হবে|কি\s*হবে|কী\s*হবে|প্রবলেম\s*হবে|সমস্যা\s*হবে|pros|cons)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lower)
        val hasImperativeVerb = Regex("""(?:করে\s*দাও|করে\s*দিন|করো\b|কর\b|দাও\b|রাখো\b|সেট\s*কর|turn\b|enable|disable|set\b)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        return asksQuestion && !hasImperativeVerb
    }

    private fun hasUnresolvedGroupPlaceholder(lower: String, resolvedGroup: Pair<String, String>?): Boolean {
        if (resolvedGroup != null) return false
        return Regex("""(?:অমুক\s*গ্রুপ|কোনো\s*(?:একটা|একটি)\s*গ্রুপ|একটা\s*গ্রুপ|একটি\s*গ্রুপ|that\s*group)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
    }

    private fun resolveTargetGroup(rawOrLower: String, groups: List<Pair<String, String>>): Pair<String, String>? {
        if (groups.isEmpty()) return null
        val lower = rawOrLower.lowercase()
        val asciiLower = banglaDigitsToAscii(lower)
        val idxMatch = Regex("""(?:#|group\s*#?|গ্রুপ\s*#?)(\d{1,3})\b|(\d{1,3})\s*(?:নং|নম্বর)\s*গ্রুপ""", RegexOption.IGNORE_CASE).find(asciiLower)
        if (idxMatch != null) {
            val numStr = idxMatch.groupValues[1].ifBlank { idxMatch.groupValues[2] }
            val idx = numStr.toIntOrNull()?.minus(1) ?: -1
            if (idx in groups.indices) return groups[idx]
        }

        // Exact substring match (longest group name first)
        groups.filter { it.second.isNotBlank() }
            .sortedByDescending { it.second.length }
            .firstOrNull { (_, name) -> lower.contains(name.lowercase()) }
            ?.let { return it }

        // Symbol-stripped clean substring match
        fun cleanWords(s: String): String = s.lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        val cleanCmd = cleanWords(asciiLower)
        groups.filter { it.second.isNotBlank() }
            .sortedByDescending { it.second.length }
            .firstOrNull { (_, name) ->
                val cn = cleanWords(name)
                cn.length >= 2 && cleanCmd.contains(cn)
            }
            ?.let { return it }

        // Token + Bangla-to-English phonetic skeleton matching
        val cmdTokens = cleanCmd.split(Regex("""\s+"""))
            .map { it.replace(Regex("""(?:ের|কে|র|তে|য়ে|য়ে)$"""), "").trim() }
            .filter { it.length >= 2 && it !in NON_NAME_STOPWORDS && it !in setOf("অ্যান্টি", "এন্টি", "এন্ট্রি", "লিংক", "স্টিকার", "চালু", "বন্ধ", "অফ", "অন", "delete", "warn", "kick", "off", "on") }
        if (cmdTokens.isEmpty()) return null
        val cmdSkeletons = cmdTokens.map { BotConfigStore.banglaToPhoneticSkeleton(it) }.filter { it.length >= 2 }

        var bestGroup: Pair<String, String>? = null
        var bestScore = 0
        for (grp in groups) {
            val gClean = cleanWords(grp.second)
            if (gClean.isBlank()) continue
            val gTokens = gClean.split(Regex("""\s+""")).filter { it.length >= 2 }
            val gFullSkel = BotConfigStore.banglaToPhoneticSkeleton(gClean)
            var score = 0
            for (tok in cmdTokens) {
                if (gTokens.any { it == tok || (tok.length >= 4 && it.contains(tok)) }) score += 5
            }
            for (cSkel in cmdSkeletons) {
                if (gFullSkel.isNotEmpty() && cSkel.length >= 3 && gFullSkel.contains(cSkel)) score += 3
                for (gt in gTokens) {
                    val gs = BotConfigStore.banglaToPhoneticSkeleton(gt)
                    if (gs.length >= 2 && (gs == cSkel || (cSkel.length >= 3 && gs.contains(cSkel)))) {
                        score += 5
                    }
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestGroup = grp
            }
        }
        return if (bestScore >= 5) bestGroup else null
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
            .filter {
                val n = it.name.trim()
                n.length >= 2 && !n.startsWith("+") && n != "Friend" && n.lowercase() !in NON_NAME_STOPWORDS
            }
            .sortedByDescending { it.name.length }
        for (c in contacts) {
            val cname = c.name.trim().lowercase()
            if (cname.length >= 3 && Regex("""(?<!\p{L})${Regex.escape(cname)}(?!\p{L})""").containsMatchIn(lower)) {
                return c
            }
        }
        // Bangla-to-English / Banglish phonetic matching on each non-stopword candidate word
        val words = lower.split(Regex("""[\s,.!?;:'"()\[\]{}।]+""")).filter { it.length >= 2 && it !in NON_NAME_STOPWORDS }
        for (w in words) {
            val cleanWord = w.replace(Regex("""(?:ের|কে|র|তে|য়ে|য়ে)$"""), "").trim()
            if (cleanWord.length < 3 || cleanWord in NON_NAME_STOPWORDS) continue
            val wSkel = BotConfigStore.banglaToPhoneticSkeleton(cleanWord)
            if (wSkel.length < 3) continue
            val match = contacts.firstOrNull { c ->
                val cSkel = BotConfigStore.banglaToPhoneticSkeleton(c.name)
                cSkel.length >= 3 && (
                    cSkel == wSkel ||
                        (wSkel.length >= 4 && cSkel.length >= 4 && (cSkel.contains(wSkel) || wSkel.contains(cSkel)))
                    )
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

    private fun isSystemReadOrListClause(lower: String): Boolean {
        val hasActionWrite = Regex("""(?:সেভ\s*কর|ডিলিট\s*কর|ডিলেট\s*কর|রিমুভ\s*কর|মুছে\s*ফেল|পাঠাও|পাঠিয়ে\s*দাও|পাঠিয়ে\s*দাও|নক\s*দাও|নক\s*দে|যোগ\s*কর|যুক্ত\s*কর|অ্যাড\s*কর|চালু\s*কর|বন্ধ\s*কর|অন\s*কর|অফ\s*কর|\bsave\b|\bdelete\b|\bremove\b|\bsend\b|\badd\b)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (hasActionWrite) return false
        val hasSystemTopic = Regex("""(?:স্কিল|skills?|কন্টাক্ট|contacts?|লগ|logs?|পারমিশন|permissions?|ইনস্ট্রাকশন|ইন্সট্রাকশন|instructions?|রুল|rules?|নিয়ম|নিয়ম|শিডিউল|schedules?|ভল্ট|vault|এপিআই|apikeys?|প্রোফাইল|profiles?|পলিসি|policies|নোট|notes?|গ্রুপ|groups?|স্ট্যাটাস|status|সিস্টেম)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val hasReadCue = Regex("""(?:লিস্ট|তালিকা|সব|যত|কয়টি|কতগুলো|দেখাও|দাও|আছে|কি\s*কি|কী\s*কী|পড়|পড়ো|রিড|চেক|list|show|all|read|check|get|give|what)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        return hasSystemTopic && hasReadCue
    }

    private fun buildSkillsReport(store: BotConfigStore): String {
        val all = store.getAllSkills(60)
        val stats = store.getDbStats()
        WhatsAppBotService.appendLog("Agent Read: Listed ${all.size} SQLite skill(s) (active=${all.count { it.enabled }}).")
        return buildString {
            appendLine("🧩 *WaNexus System & Absorbed Skills (${all.count { it.enabled }}/${all.size} active):*")
            appendLine("• Core Built-in Capabilities: Voice Note Reader, Media/Sticker Vault, Group Moderation (Anti-Link/Sticker/Badword), Relationship Classifier, BD Scheduler, Contacts Manager (Read/Save/Delete), Live System Logs")
            appendLine("• Dialect Dictionary Entries: *${stats.dialectCount}* | Active Rules: *${stats.instructionCount}*")
            appendLine()
            if (all.isEmpty()) {
                appendLine("📦 *Absorbed SQLite Skills (0):* এখনো কোনো অতিরিক্ত স্কিল ইম্পোর্ট করা হয়নি।")
                append("💡 অ্যাপের Download ট্যাব থেকে .zip বা *import owner/repo* দিয়ে নতুন স্কিল যুক্ত করতে পারবেন।")
            } else {
                appendLine("📦 *Absorbed SQLite Skills (${all.size}):*")
                all.take(35).forEachIndexed { idx, sk ->
                    val state = if (sk.enabled) "✅" else "⏸️"
                    appendLine("${idx + 1}. $state *${sk.skillName}* [${sk.category}] _(${sk.sourceLabel})_")
                }
                if (all.size > 35) appendLine("... এবং আরও ${all.size - 35}টি স্কিল আছে।")
                append("\nচালু/বন্ধ: *skill off <name>* অথবা *skill on <name>* | *import owner/repo*")
            }
        }
    }

    private fun buildContactsReport(store: BotConfigStore, context: android.content.Context?): String {
        val saved = store.getAllUnifiedContacts(includeWhatsAppStore = true)
        val permLine = context?.let { ContactManager.getPermissionStatusSummary(it) } ?: "Unknown"
        WhatsAppBotService.appendLog("Agent Read: Listed ${saved.size} unified contacts ($permLine).")
        if (saved.isEmpty()) {
            return "📇 এখনো কোনো কন্টাক্ট পাওয়া যায়নি ($permLine)।\n" +
                "• ফোনের কন্টাক্ট পড়তে অ্যাপের হোম স্ক্রিন থেকে *Allow Contacts* চাপুন।\n" +
                "• নতুন সেভ করতে লিখুন: *01711223344 রাহুল নামে সেভ করো*"
        }
        return buildString {
            appendLine("📇 *Contacts List (${saved.size})* · $permLine")
            saved.take(40).forEachIndexed { i, c ->
                appendLine("${i + 1}. *${c.name}* (+${c.phoneKey})")
            }
            if (saved.size > 40) appendLine("... এবং আরও ${saved.size - 40}টি কন্টাক্ট আছে।")
            append("\n• সেভ: *017... নাম নামে সেভ করো*\n• ডিলিট: *017... ডিলিট করো* | মেসেজ: *017... এ ... পাঠাও*")
        }
    }

    private fun buildSystemLogsReport(): String {
        WhatsAppBotService.appendLog("Agent Read: Inspected live system logs.")
        val snap = WhatsAppBotService.getLogsSnapshot()
        val lines = snap.lines().take(25).joinToString("\n")
        return "📜 *WaNexus Live System Logs (Latest):*\n```\n$lines\n```"
    }

    private fun buildPermissionsReport(context: android.content.Context?): String {
        if (context == null) return "⚠️ Context unavailable to inspect permissions."
        val permLine = ContactManager.getPermissionStatusSummary(context)
        val hasFullContacts = ContactManager.hasFullContactsPermission(context)
        val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        val batteryOk = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        val notifOk = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else true
        WhatsAppBotService.appendLog("Agent Read: Checked Permissions ($permLine | Notif=$notifOk | Battery=$batteryOk).")
        return buildString {
            appendLine("🔐 *App Permissions Status:*")
            appendLine("• $permLine")
            appendLine("• Notifications: ${if (notifOk) "✅ Granted" else "❌ Missing"}")
            appendLine("• 24/7 Battery Unrestricted: ${if (batteryOk) "✅ Granted" else "⚠️ Restricted"}")
            if (!hasFullContacts) {
                append("\n💡 ফোনের মেইন কন্টাক্ট পড়া/সেভ/ডিলিট করতে অ্যাপের উপরে থাকা *Allow Contacts* বাটনে চাপ দিন।")
            }
        }
    }

    fun handleCommand(
        rawText: String,
        store: BotConfigStore,
        statusLabel: String,
        contextChatJid: String = "",
        contextGroupName: String = "",
        context: android.content.Context? = null,
        onSettingsChanged: (BotSettings) -> Unit
    ): String {
        val trimmedRaw = rawText.trim()
        val hasDotPrefix = trimmedRaw.startsWith(".")
        val cleanText = trimmedRaw.removePrefix(".").trim()
        if (cleanText.isNotBlank()) {
            WhatsAppBotService.appendLog("Copilot Rx: ${cleanText.take(70)}")
        }
        val reply = processCommandInternal(cleanText, hasDotPrefix, store, statusLabel, contextChatJid, contextGroupName, context, onSettingsChanged)
        if (cleanText.isNotBlank() && reply.isNotBlank()) {
            store.appendTurn("SELF_COPILOT", "user", cleanText.take(1200))
            store.appendTurn("SELF_COPILOT", "assistant", reply.take(1500))
        }
        return reply
    }

    private fun isHistoryOrQuestionRequest(cleanText: String, lower: String): Boolean {
        val hasInspectCue = Regex(
            """(?:হিস্ট্রি|হিস্ত্রি|আগের\s*(?:কথা|মেসেজ|এসএমএস|চ্যাট)|ভিতরের\s*(?:মেসেজ|এসএমএস|কথা|চ্যাট)|ইনবক্সে?\s*(?:কী|কি|কথা|মেসেজ)|কী\s*কথা\s*হয়েছে|কি\s*কথা\s*হয়েছে|কী\s*হয়|কি\s*হয়|কে\s*হয়|সম্পর্ক\s*(?:কী|কি)|চেক\s*(?:দাও|করে|দিয়ে|করে\s*বলো)|পড়ে\s*(?:দেখাও|বলো)|রিড\s*(?:করে|করো)|history|relationship|who\s+is\s+(?:he|she|this)|what\s+did\s+(?:he|she|they)\s+say)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lower)
        return hasInspectCue || isStatusQuestionNotCommand(lower)
    }

    private fun buildTargetedContactContextForAi(
        cleanText: String,
        selfHistory: List<ChatTurn>,
        store: BotConfigStore
    ): String {
        var insp = store.inspectContactHistoryAndRelationship(cleanText, 35)
        if (insp == null && Regex("""(?:সে|তার|ওর|ওকে|তাকে|এই\s*নাম্বার|ওই\s*নাম্বার|him|her|that\s*number)""", RegexOption.IGNORE_CASE).containsMatchIn(cleanText.lowercase())) {
            for (turn in selfHistory.asReversed().take(4)) {
                val candidate = store.inspectContactHistoryAndRelationship(turn.text, 35)
                if (candidate != null) {
                    insp = candidate
                    break
                }
            }
        }
        if (insp == null) return "none"
        return formatContactInspectionForAi(insp, store)
    }

    private fun resolveChannelAuditWithPronouns(
        cleanText: String,
        selfHistory: List<ChatTurn>,
        store: BotConfigStore,
        context: android.content.Context?
    ): ContactChannelAudit? {
        var audit = store.auditAllContactCommunicationChannels(cleanText, context)
        if (audit == null && Regex("""(?:সে|তার|ওর|ওকে|তাকে|এই\s*নাম্বার|ওই\s*নাম্বার|him|her|that\s*number)""", RegexOption.IGNORE_CASE).containsMatchIn(cleanText.lowercase())) {
            for (turn in selfHistory.asReversed().take(4)) {
                val candidate = store.auditAllContactCommunicationChannels(turn.text, context)
                if (candidate != null) {
                    audit = candidate
                    break
                }
            }
        }
        return audit
    }

    private fun buildTargetedChannelAuditForAi(
        cleanText: String,
        selfHistory: List<ChatTurn>,
        store: BotConfigStore,
        context: android.content.Context?
    ): String {
        val audit = resolveChannelAuditWithPronouns(cleanText, selfHistory, store, context) ?: return "none"
        return store.formatContactChannelAuditForAi(audit)
    }

    private fun buildActiveAgentTasksSummaryForAi(store: BotConfigStore): String {
        val tasks = store.getAllAgentTasks(10)
        if (tasks.isEmpty()) return "none"
        return tasks.joinToString(" | ") { t ->
            "#T${t.id}[${t.status}/${t.taskType}] target=${t.targetName.ifBlank { t.targetPhone }} ETA=${t.etaText}" +
                if (t.resultSummary.isNotBlank()) " res=${t.resultSummary.take(80)}" else ""
        }
    }

    private fun createTrackedAgentTaskAndReport(
        taskType: String,
        title: String,
        rawQuery: String,
        explicitPhone: String,
        explicitName: String,
        instructionText: String,
        waitMinutes: Int,
        store: BotConfigStore,
        selfHistory: List<ChatTurn>
    ): String {
        val cleanPhone = normalizePhoneDigits(explicitPhone).ifBlank { extractPhones(rawQuery).firstOrNull().orEmpty() }
        var insp = store.inspectContactHistoryAndRelationship(
            listOf(cleanPhone, explicitName, rawQuery).firstOrNull { it.isNotBlank() }.orEmpty(),
            20
        )
        if (insp == null) {
            for (turn in selfHistory.asReversed().take(4)) {
                val cand = store.inspectContactHistoryAndRelationship(turn.text, 20)
                if (cand != null) {
                    insp = cand
                    break
                }
            }
        }
        val targetJid = insp?.primaryJid.orEmpty().ifBlank {
            if (cleanPhone.isNotBlank()) "$cleanPhone@s.whatsapp.net" else ""
        }
        val finalPhone = insp?.phoneKey.orEmpty().ifBlank { cleanPhone }
        val targetLabel = insp?.resolvedName.orEmpty()
            .ifBlank { explicitName }
            .ifBlank { if (finalPhone.isNotBlank()) "+$finalPhone" else "WhatsApp Inbox / System" }
        val jids = insp?.matchedJids?.takeIf { it.isNotEmpty() }
            ?: listOfNotNull(targetJid.takeIf { it.isNotBlank() })
        val baseline = if (jids.isNotEmpty()) store.countTurnsForJids(jids) else 0
        val effMinutes = waitMinutes.coerceIn(1, 1440)
        val now = System.currentTimeMillis()
        val deadlineMs = now + effMinutes * 60_000L
        val nextCheckAtMs = now + 20_000L
        val etaText = "প্রতি ২০ সেকেন্ডে চেক · সর্বোচ্চ ${effMinutes} মিনিট (${BotConfigStore.formatBdTime(deadlineMs)} পর্যন্ত)"
        val finalTitle = title.ifBlank {
            when (taskType) {
                "watch_reply" -> "$targetLabel-এর রিপ্লাই পর্যবেক্ষণ"
                "watch_inbox" -> "$targetLabel-এর ইনবক্স মনিটরিং"
                "retry_command" -> "পুনরায় চেষ্টা ও আপডেট: ${instructionText.take(40)}"
                else -> "$targetLabel চেক ও ফলো-আপ"
            }
        }
        val id = store.insertAgentTask(
            taskType = taskType.ifBlank { "watch_reply" },
            title = finalTitle,
            targetJid = targetJid,
            targetPhone = finalPhone,
            targetName = targetLabel,
            instructionText = instructionText.ifBlank { rawQuery },
            etaText = etaText,
            progressNote = "টাস্ক শুরু হয়েছে (${BotConfigStore.formatBdTime(now)})",
            baselineMsgCount = baseline,
            deadlineMs = deadlineMs,
            nextCheckAtMs = nextCheckAtMs
        )
        WhatsAppBotService.appendLog("Agent Task Created #T$id ($taskType) -> $targetLabel ($effMinutes min)")
        return buildString {
            appendLine("🛰️ *ব্যাকগ্রাউন্ড এজেন্ট টাস্ক #T$id চালু হয়েছে!*")
            appendLine("• কাজ: *$finalTitle*")
            appendLine("• সময়সীমা (ETA): *$etaText*")
            appendLine("• অটো নক-ব্যাক: তথ্য/রিপ্লাই পাওয়ামাত্রই (অথবা সময় শেষ হলে কেন পাওয়া গেল না তা জানিয়ে) আমি নিজেই সেলফ-চ্যাটে আপনাকে নক করে আপডেট দেব।")
            append("💡 অবস্থা দেখতে *tasks* বা বাতিল করতে *canceltask #$id* লিখুন।")
        }
    }

    private fun formatAgentTasksListReport(store: BotConfigStore): String {
        val tasks = store.getAllAgentTasks(20)
        if (tasks.isEmpty()) {
            return "🛰️ এখনো কোনো ব্যাকগ্রাউন্ড এজেন্ট টাস্ক চালু নেই।"
        }
        val activeCount = tasks.count { it.status == "running" }
        return buildString {
            appendLine("🛰️ *Agent Background Tasks ($activeCount running / ${tasks.size} recent):*")
            tasks.take(15).forEach { t ->
                val icon = when (t.status) {
                    "running" -> "🔄"
                    "completed" -> "✅"
                    "not_found" -> "⚠️"
                    "cancelled" -> "🚫"
                    else -> "❌"
                }
                appendLine("*#T${t.id}* $icon *${t.title}* [${t.status}]")
                appendLine("   • ETA: ${t.etaText}")
                if (t.resultSummary.isNotBlank()) {
                    appendLine("   • ফলাফল: _${t.resultSummary.take(110)}_")
                } else if (t.progressNote.isNotBlank()) {
                    appendLine("   • সর্বশেষ চেক: _${t.progressNote.take(90)}_")
                }
            }
            append("\nবাতিল করতে লিখুন: *canceltask #id*")
        }.trim()
    }

    private fun formatContactInspectionForAi(insp: ContactHistoryInspection, store: BotConfigStore): String {
        val prof = insp.profile
        val pol = insp.policy
        return buildString {
            appendLine("Contact: ${insp.resolvedName} (+${insp.phoneKey.ifBlank { "unknown" }}) | JIDs=${insp.matchedJids.joinToString(",")}")
            if (prof != null) {
                appendLine(
                    "RelationshipProfile: Category=${prof.category} (${store.describeRelationshipCategoryBn(prof.category)}), " +
                        "Honorific=${prof.honorific}, ManualLock=${prof.manualLock}, Nickname=${prof.customNickname.ifBlank { "none" }}, " +
                        "Dialect=${prof.detectedDialect}, MoodTags=${prof.moodTags}, ProfileMsgCount=${prof.msgCount}, " +
                        "Summary=${prof.lastSummary.ifBlank { "none" }}"
                )
            } else {
                appendLine("RelationshipProfile: none (not classified yet in SQLite contact_profiles)")
            }
            if (pol != null) {
                appendLine("ContactPolicy: mode=${pol.mode}, note=${pol.note}")
            }
            appendLine("TotalArchivedTurns=${insp.totalArchiveCount} (showing latest ${insp.turns.size}):")
            if (insp.turns.isEmpty()) {
                appendLine("  (No chat turns stored in SQLite chat_archive yet for this contact)")
            } else {
                insp.turns.takeLast(30).forEach { t ->
                    val roleTag = when (t.role) {
                        "owner" -> "Owner"
                        "assistant" -> "AI"
                        else -> insp.resolvedName
                    }
                    appendLine("  [${BotConfigStore.formatBdTime(t.timestampMs)}] $roleTag: ${t.text.take(240)}")
                }
            }
            if (insp.vaultItems.isNotEmpty()) {
                appendLine("ContactVaultMedia (${insp.vaultItems.size}): " + insp.vaultItems.take(5).joinToString(" | ") {
                    "[${it.itemType}] ${(it.extractedText.ifBlank { it.summaryText }).take(100)}"
                })
            }
            if (insp.inboxNotes.isNotEmpty()) {
                appendLine("ContactUrgentNotes (${insp.inboxNotes.size}): " + insp.inboxNotes.take(5).joinToString(" | ") { it.summary })
            }
        }.trim()
    }

    private fun formatContactInspectionReportForUser(insp: ContactHistoryInspection, store: BotConfigStore): String {
        val prof = insp.profile
        val pol = insp.policy
        return buildString {
            appendLine("🔎 *কন্টাক্ট ও চ্যাট হিস্ট্রি রিপোর্ট: ${insp.resolvedName}*${if (insp.phoneKey.isNotBlank()) " (+${insp.phoneKey})" else ""}")
            if (prof != null) {
                val catBn = store.describeRelationshipCategoryBn(prof.category)
                val lockTag = if (prof.manualLock) " 🔒(লক করা)" else ""
                appendLine("• সম্পর্ক: *$catBn*$lockTag")
                appendLine("• সম্বোধন: *«${prof.honorific}»*${if (prof.customNickname.isNotBlank()) " | ডাকনাম: *«${prof.customNickname}»*" else ""}")
                if (prof.detectedDialect.isNotBlank() && prof.detectedDialect != "Standard") {
                    appendLine("• আঞ্চলিক ভাষা: *${prof.detectedDialect}*")
                }
                if (prof.lastSummary.isNotBlank()) {
                    appendLine("• অ্যালগরিদম নোট: _${prof.lastSummary.take(180)}_")
                }
            } else {
                appendLine("• সম্পর্ক প্রোফাইল: এখনো অ্যালগরিদম প্রোফাইল তৈরি হয়নি (পর্যাপ্ত ইনকামিং মেসেজ আসেনি)।")
            }
            if (pol != null) {
                appendLine("• অ্যাক্টিভ পলিসি: *${pol.mode}*${if (pol.note.isNotBlank()) " (${pol.note.take(80)})" else ""}")
            }
            appendLine()
            appendLine("💬 *সংরক্ষিত চ্যাট হিস্ট্রি (মোট ${insp.totalArchiveCount}টি মেসেজ, সর্বশেষ ${insp.turns.takeLast(12).size}টি):*")
            if (insp.turns.isEmpty()) {
                appendLine("• এই নাম্বারের কোনো মেসেজ এখনো বটের SQLite ডাটাবেসে জমা নেই (হোয়াটসঅ্যাপ কানেক্ট থাকার পর নতুন মেসেজ এলে বা পাঠালে অটো সেভ হবে)।")
            } else {
                insp.turns.takeLast(12).forEach { t ->
                    val who = when (t.role) {
                        "owner" -> "আপনি"
                        "assistant" -> "AI"
                        else -> insp.resolvedName
                    }
                    appendLine("• [${BotConfigStore.formatBdTime(t.timestampMs)}] *$who*: ${t.text.take(140)}")
                }
            }
            if (insp.vaultItems.isNotEmpty()) {
                appendLine("\n🗄️ *ভল্ট মিডিয়া/ভয়েস (${insp.vaultItems.size}টি):*")
                insp.vaultItems.take(4).forEach { v ->
                    appendLine("• [${v.itemType}] ${(v.extractedText.ifBlank { v.summaryText }).take(100)}")
                }
            }
            if (insp.inboxNotes.isNotEmpty()) {
                appendLine("\n📝 *জরুরি নোট:* ${insp.inboxNotes.take(3).joinToString("; ") { it.summary }}")
            }
        }.trim()
    }

    private fun tryHandleContactHistoryInspectOffline(
        cleanText: String,
        lower: String,
        selfHistory: List<ChatTurn>,
        store: BotConfigStore,
        context: android.content.Context?
    ): String? {
        val asksChannelAudit = Regex(
            """(?:যোগাযোগ\s*করার|যতগুলো\s*প্রসেস|প্রসেস\s*(?:আছে|গুলো|সব)|চ্যানেল|মাধ্যম|কোন\s*কোন\s*ভাবে|audit|channels?|processes?)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lower)
        val wantsAsyncWatch = Regex(
            """(?:রিপ্লাই\s*দিলে|উত্তর\s*দিলে|মেসেজ\s*দিলে|আসলে\s*(?:জানা|নক)|পাওয়ার\s*পর|পেলে\s*(?:জানা|নক)|নক\s*(?:দিও|করো|দেবে)|follow\s*up|watch|monitor)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lower)
        val asksHistoryOrRel = Regex(
            """(?:হিস্ট্রি|হিস্ত্রি|আগের\s*(?:কথা|মেসেজ|এসএমএস|চ্যাট)|ভিতরের\s*(?:মেসেজ|এসএমএস|কথা|চ্যাট)|ইনবক্সে?\s*(?:কী|কি|কথা|মেসেজ|চেক)|কী\s*কথা\s*হয়েছে|কি\s*কথা\s*হয়েছে|কী\s*হয়|কি\s*হয়|কে\s*হয়|সম্পর্ক|history|relationship|who\s+is\s+(?:he|she|this))""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lower)
        if (!asksChannelAudit && !asksHistoryOrRel && !wantsAsyncWatch) return null

        val audit = resolveChannelAuditWithPronouns(cleanText, selfHistory, store, context)
        if (audit != null) {
            WhatsAppBotService.appendLog("Gateway Offline Audit/Inspect: ${audit.inspection.resolvedName} (+${audit.inspection.phoneKey}, turns=${audit.inspection.turns.size})")
            val baseReport = if (asksChannelAudit) {
                store.formatContactChannelAuditReportForUser(audit)
            } else {
                formatContactInspectionReportForUser(audit.inspection, store)
            }
            if (!wantsAsyncWatch) return baseReport
            val mins = Regex("""(\d{1,3})\s*(?:মিনিট|min)""", RegexOption.IGNORE_CASE)
                .find(banglaDigitsToAscii(lower))?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 10
            val watchBlock = createTrackedAgentTaskAndReport(
                taskType = "watch_reply",
                title = "",
                rawQuery = cleanText,
                explicitPhone = audit.inspection.phoneKey,
                explicitName = audit.inspection.resolvedName,
                instructionText = cleanText,
                waitMinutes = mins,
                store = store,
                selfHistory = selfHistory
            )
            return "$baseReport\n\n$watchBlock"
        }

        if (wantsAsyncWatch) {
            val mins = Regex("""(\d{1,3})\s*(?:মিনিট|min)""", RegexOption.IGNORE_CASE)
                .find(banglaDigitsToAscii(lower))?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 10
            return createTrackedAgentTaskAndReport(
                taskType = "watch_inbox",
                title = "",
                rawQuery = cleanText,
                explicitPhone = "",
                explicitName = "",
                instructionText = cleanText,
                waitMinutes = mins,
                store = store,
                selfHistory = selfHistory
            )
        }

        return "⚠️ কোন নাম্বার বা কন্টাক্টের হিস্ট্রি, যোগাযোগ প্রসেস বা সম্পর্ক চেক করতে চান, তা স্পষ্টভাবে লিখুন (যেমন: *017XXXXXXXX এর সব প্রসেস ও হিস্ট্রি চেক করে বলো*)।"
    }

    private fun processCommandInternal(
        cleanText: String,
        hasDotPrefix: Boolean,
        store: BotConfigStore,
        statusLabel: String,
        contextChatJid: String,
        contextGroupName: String,
        context: android.content.Context?,
        onSettingsChanged: (BotSettings) -> Unit
    ): String {
        val lower = cleanText.lowercase()
        val settings = store.loadSettings()

        // 1. Full Command List (on demand)
        if (Regex("""^(?:help|commands?|command\s*list|cmd|cmds|list|menu|কমান্ড|কমান্ড\s*লিস্ট|হেল্প|মেনু|\?)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return buildFullEnglishCommandList(settings, store, statusLabel)
        }

        // 2. Ping
        if (Regex("""^ping$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return "🏓 Pong! WaNexus 24/7 is active ($statusLabel) · BD Time: ${BotConfigStore.formatBdTime(System.currentTimeMillis())}."
        }

        // 3. Status
        if (Regex("""^(?:status|স্ট্যাটাস|খবর|রিপোর্ট|ড্যাশবোর্ড)$""", RegexOption.IGNORE_CASE).matches(lower) ||
            Regex("""(?:bot\s*status|show\s*status|বট\s*স্ট্যাটাস)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            val daily = store.getDailyReplyCount()
            val policies = store.getContactPolicies()
            val savedContacts = store.getAllUnifiedContacts(includeWhatsAppStore = true)
            val storyCount = store.getRecentStories(25, 36).size
            val dbStats = store.getDbStats()
            val activeFocus = if (contextChatJid.endsWith("@g.us")) {
                store.getGroupFocusRule(contextChatJid)
            } else {
                store.getGroupFocusRule("GLOBAL")
            }
            val apiSummary = store.buildCompactApiAlert(settings)
            return buildString {
                appendLine("📊 *WaNexus 24/7 Live Status*")
                appendLine("• Connection: *$statusLabel* | BD: *${BotConfigStore.formatBdTime(System.currentTimeMillis())}*")
                appendLine("• Bot Engine: *${if (settings.masterEnabled) "ACTIVE (Read-Only + Rules/Vault)" else "PAUSED"}* | AI API Replies: *${if (settings.zeroTokenMode) "PAUSED ⏸️" else "ACTIVE 🌐"}*")
                appendLine("• Auto-Reply (DM): *${if (settings.autoReplyEnabled) "ON" else "OFF"}* | Cooldown: *${settings.dmCooldownSec}s*")
                appendLine("• Group AI: *${if (settings.groupAiEnabled) "ON" else "OFF"}* (${settings.groupAiMode})")
                appendLine("• Reactions: *${if (settings.reactionsEnabled) "ON" else "OFF"}* | Story Auto: *${if (settings.storyAutoEnabled) "ON" else "OFF"}* (Saved: *$storyCount*)")
                appendLine("• Anti-Link (Global): *${if (settings.antiLinkEnabled) "ON (${settings.antiLinkAction})" else "OFF"}*")
                appendLine("• Anti-Sticker (Global): *${if (settings.antiStickerEnabled) "ON (${settings.antiStickerAction})" else "OFF"}*")
                appendLine("• Strict Admin Mod: *${if (settings.strictAdminModeration) "ON" else "OFF"}*")
                appendLine("• Typing Delay: *${if (settings.humanTypingEnabled) "ON" else "OFF"}* | Owner Pause: *${if (settings.ownerTakeoverEnabled) "ON (${settings.takeoverPauseMin}m)" else "OFF"}*")
                appendLine("• AI Model: *Auto (All Available Models)* | Tone: *${settings.assistantTone}*")
                appendLine("• Group People Cap: *${if (settings.groupMaxPeople <= 0) "ALL" else "${settings.groupMaxPeople}"}* | Cooldown: *${settings.groupCooldownSec}s*")
                if (activeFocus != null) {
                    appendLine("• Group Focus: *${activeFocus.targetName.ifBlank { activeFocus.targetKey }}* (Exclude Others: *${activeFocus.excludeOthers}*, Tone: *${activeFocus.preferredTone.ifBlank { "default" }}*)")
                }
                appendLine("• Autonomous Memory: *${dbStats.instructionCount}* Rules | *${dbStats.customSettingCount}* Custom Settings | *${dbStats.pendingScheduleCount}* Pending Schedules | *${dbStats.vaultItemCount}* Vault Files")
                appendLine("• Speech Engine: *${store.getSpeechConnectionSummary().take(120)}*")
                appendLine("• Daily Replies: *$daily / ${settings.dailyLimit}*")
                appendLine("• Known Contacts: *${savedContacts.size}* | Contact Rules: *${policies.size}* | Badwords: *${store.getBadWords().size}*")
                append(apiSummary)
            }
        }

        // 3a00. API Keys & Health Diagnostics from Self-Chat
        if (Regex("""^(?:api|apikeys?|api\s*health|key\s*status|এপিআই|কি\s*অবস্থা)$""", RegexOption.IGNORE_CASE).matches(lower) ||
            (Regex("""(?:এপিআই|api\s*keys?)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
                Regex("""(?:লিস্ট|দেখাও|দাও|অবস্থা|স্ট্যাটাস|list|show|status)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
                !Regex("""(?:অন|অফ|চালু|বন্ধ|\bon\b|\boff\b)""", RegexOption.IGNORE_CASE).containsMatchIn(lower))
        ) {
            WhatsAppBotService.appendLog("Agent Read: Checked API keys health.")
            return store.buildCompactApiAlert(settings)
        }

        // 3a01. Live System Logs & Permissions Diagnostics
        if (Regex("""^(?:logs?|system\s*logs?|লগ|লগস|সিস্টেম\s*লগ)$""", RegexOption.IGNORE_CASE).matches(lower) ||
            (Regex("""(?:লগ|লগস|logs?)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
                Regex("""(?:লিস্ট|সব|যত|দেখাও|দাও|পড়|পড়ো|রিড|চেক|list|show|read|check|give)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
                !Regex("""(?:লগআউট|logout)""", RegexOption.IGNORE_CASE).containsMatchIn(lower))
        ) {
            return buildSystemLogsReport()
        }
        if (Regex("""^(?:perms?|permissions?|পারমিশন|পারমিশনস)$""", RegexOption.IGNORE_CASE).matches(lower) ||
            (Regex("""(?:পারমিশন|permissions?)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
                Regex("""(?:স্ট্যাটাস|অবস্থা|চেক|দেখাও|দাও|লিস্ট|কি\s*কি|কী\s*কী|status|check|show|list)""", RegexOption.IGNORE_CASE).containsMatchIn(lower))
        ) {
            return buildPermissionsReport(context)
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
                appendLine("• Recent Stories Tracked: *${st.storyCount}* (write *stories* to review & reply)")
                appendLine("• Saved Contacts: *${st.savedContactCount}* | Policies: *${st.policyCount}*")
                append("• Unread Urgent Notes: *${st.unresolvedNoteCount}* (write *notes* to view)")
            }
        }

        // 3a2. Absorbed Skills management (exact technical commands ONLY in Layer 0)
        if (Regex("""^(?:skills?|skill\s*list|স্কিল|স্কিল\s*লিস্ট)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return buildSkillsReport(store)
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

        // 3a3. Dynamic Custom Instructions, Scheduled Tasks & Persistent Vault (exact commands ONLY in Layer 0)
        if (Regex("""^(?:instructions?|rules?|custom\s*rules?|ইনস্ট্রাকশন|নিয়ম|নিয়ম|কাস্টম\s*সেটিংস)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val rules = store.getAgentInstructions(enabledOnly = false, limit = 40)
            val customSettings = store.getAllCustomSettings(30)
            WhatsAppBotService.appendLog("Agent Read: Listed ${rules.size} custom instruction(s) and ${customSettings.size} custom setting(s).")
            return buildString {
                appendLine("📜 *Agent Custom Instructions (${rules.size}):*")
                if (rules.isEmpty()) {
                    appendLine("• কোনো কাস্টম ইনস্ট্রাকশন এখনো যোগ করা হয়নি। প্রাকৃতিক বাংলায় বললেই যুক্ত হবে!")
                } else {
                    rules.forEach { r ->
                        val mark = if (r.enabled) "✅" else "⏸️"
                        appendLine("#${r.id} $mark [${r.scopeLabel} · ${r.title}]: ${r.instructionText.take(150)}")
                    }
                }
                if (customSettings.isNotEmpty()) {
                    appendLine("\n⚙️ *Custom Named Settings (${customSettings.size}):*")
                    customSettings.forEach { cs ->
                        appendLine("• *${cs.settingKey}* = `${cs.settingValue}`${if (cs.description.isNotBlank()) " _(${cs.description})_" else ""}")
                    }
                }
                append("\nচালু/বন্ধ/মুছতে: *rule on/off <#id>* | *delrule <#id>*")
            }
        }
        Regex("""^(?:delrule|clearrule|deleterule)\s+(.+)$""", RegexOption.IGNORE_CASE).find(cleanText)?.let { m ->
            val q = m.groupValues[1].trim().removePrefix("#")
            val deleted = store.deleteAgentInstruction(q)
            WhatsAppBotService.appendLog("Rule Delete ($q): removed=$deleted")
            return if (deleted > 0) "🗑️ Deleted *$deleted* custom instruction(s) matching \"$q\"." else "⚠️ কোনো ম্যাচিং ইনস্ট্রাকশন পাওয়া যায়নি।"
        }
        Regex("""^rule\s+(on|off)\s+(.+)$""", RegexOption.IGNORE_CASE).find(cleanText)?.let { m ->
            val en = m.groupValues[1].equals("on", true)
            val q = m.groupValues[2].trim().removePrefix("#")
            val count = store.setAgentInstructionEnabled(q, en)
            WhatsAppBotService.appendLog("Rule Toggle ($q -> $en): updated=$count")
            return if (count > 0) "${if (en) "✅" else "⏸️"} Updated *$count* instruction(s) -> *${if (en) "ON" else "OFF"}*." else "⚠️ কোনো ম্যাচিং ইনস্ট্রাকশন পাওয়া যায়নি।"
        }

        if (Regex("""^(?:schedules?|reminders?|শিডিউল|রিমাইন্ডার|অটো\s*শিডিউল)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            val tasks = store.getScheduledTasks("", 30)
            WhatsAppBotService.appendLog("Agent Read: Listed ${tasks.size} scheduled task(s).")
            if (tasks.isEmpty()) {
                return "⏰ এখনো কোনো শিডিউল করা মেসেজ বা টাস্ক নেই। স্বাভাবিক বাংলায় বলুন—যেমন: _\"রাত ১২টায় ...-কে শুভেচ্ছা পাঠাও\"_ বা _\"৩০ মিনিট পর ...-কে নক দাও\"_।"
            }
            return buildString {
                appendLine("⏰ *Scheduled Tasks (${tasks.count { it.status == "pending" }} pending / ${tasks.size} total):*")
                tasks.take(20).forEach { t ->
                    val icon = when (t.status) {
                        "sent" -> "✅"
                        "cancelled" -> "🚫"
                        "failed" -> "❌"
                        else -> "⏳"
                    }
                    val preview = t.messageText.ifBlank { t.aiPrompt }.take(70)
                    appendLine("#${t.id} $icon *${t.targetName}* · ${BotConfigStore.formatBdTime(t.scheduledAtMs)} [${t.recurrence}/${t.status}]")
                    appendLine("   ↳ _${preview}_${if (t.lastError.isNotBlank()) " (${t.lastError.take(50)})" else ""}")
                }
                append("\nবাতিল করতে লিখুন: *cancel schedule <#id>*")
            }
        }
        Regex("""^(?:cancel\s*schedule|delschedule|শিডিউল\s*বাতিল)\s+(.+)$""", RegexOption.IGNORE_CASE).find(cleanText)?.let { m ->
            val q = m.groupValues[1].trim().removePrefix("#")
            val cancelled = store.cancelScheduledTask(q)
            context?.let { WhatsAppBotService.scheduleNextTaskAlarm(it) }
            return if (cancelled > 0) "🚫 Cancelled *$cancelled* scheduled task(s) matching \"$q\"." else "⚠️ কোনো পেন্ডিং শিডিউল পাওয়া যায়নি।"
        }

        if (Regex("""^(?:tasks?|jobs?|agent\s*tasks?|টাস্ক|কাজ|চলমান\s*কাজ)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return formatAgentTasksListReport(store)
        }
        Regex("""^(?:cancel\s*task|canceltask|deltask|টাস্ক\s*বাতিল)\s+(.+)$""", RegexOption.IGNORE_CASE).find(cleanText)?.let { m ->
            val q = m.groupValues[1].trim()
            val cancelled = store.cancelAgentTask(q)
            return if (cancelled > 0) "🚫 Cancelled *$cancelled* running agent task(s) matching \"$q\"." else "⚠️ কোনো চলমান ব্যাকগ্রাউন্ড এজেন্ট টাস্ক পাওয়া যায়নি।"
        }

        Regex("""^(?:vault|savedfiles|ভল্ট|ফাইল\s*দেখাও|পুরানো\s*চ্যাট)(?:\s+(.*))?$""", RegexOption.IGNORE_CASE).find(cleanText)?.let { m ->
            val q = m.groupValues[1].trim()
            val items = store.searchVaultItems(q, 20)
            val archiveHits = if (q.isNotBlank()) store.searchChatArchive(q, "", 12) else emptyList()
            if (items.isEmpty() && archiveHits.isEmpty()) {
                return if (q.isBlank()) "🗄️ ভল্ট এখনো খালি আছে। সেলফ-চ্যাট বা ইনকামিং যেকোনো ছবি, ভিডিও, ডকুমেন্ট, ভয়েস নোট ও নোট এখানে স্থায়ীভাবে জমা হবে।" else "🗄️ ভল্ট বা আর্কাইভে \"$q\" নিয়ে কিছু পাওয়া যায়নি।"
            }
            return buildString {
                appendLine("🗄️ *Persistent Vault & Chat Archive${if (q.isNotBlank()) " (Query: $q)" else ""}:*")
                items.take(12).forEach { v ->
                    val content = v.extractedText.ifBlank { v.summaryText }.take(90)
                    appendLine("• [${v.itemType}] *${v.originalName.ifBlank { v.senderName }}* _(${BotConfigStore.formatBdTime(v.createdAtMs)})_${if (content.isNotBlank()) ": $content" else ""}")
                }
                if (archiveHits.isNotEmpty()) {
                    appendLine("\n💬 *Archive Matches (${archiveHits.size}):*")
                    archiveHits.take(8).forEach { (jid, turn) ->
                        appendLine("• [${jid.substringBefore('@')} · ${turn.role}]: ${turn.text.take(90)}")
                    }
                }
            }
        }

        // 3aa. Classified Contact Relationship Profiles (exact word only)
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

        // 3ab. Urgent Inbox Notes (exact word only)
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

        // 3b. Unified Contacts list (exact shortcut ONLY in Layer 0)
        if (Regex("""^(?:contacts?|saved|saved\s*contacts?|কন্টাক্ট|সেভড\s*নাম্বার|সেভ\s*লিস্ট)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return buildContactsReport(store, context)
        }

        // 3c. Stories list (exact shortcut ONLY in Layer 0; natural story chat goes to AI #1)
        if (Regex("""^(?:stories|story\s*list|স্টোরি|স্টোরি\s*লিস্ট)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return formatStoriesDigest(store.getRecentStories(20, 36), settings)
        }

        // 4. Direct AI Question (.ai <question> / ai <question>)
        Regex("""^(?:ai|gemini)\s+(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(cleanText)?.let { m ->
            val q = m.groupValues[1].trim()
            return if (q.isBlank()) "Usage: *ai <your question>*" else AiBrainEngine.askDirectAi(settings, store.getGeminiKeys(), q, store = store)
        }

        // 5. Joined groups list (exact shortcut ONLY in Layer 0)
        val groupSummaries = fetchJoinedGroupsWithCount()
        val groups = groupSummaries.map { it.first to it.second }
        if (Regex("""^(?:groups?|grouplist|group\s*list|গ্রুপ\s*লিস্ট)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            WhatsAppBotService.appendLog("Agent Read: Listed ${groupSummaries.size} joined WhatsApp group(s).")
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

        // 6. Takeover pause clear & timer controls (exact commands)
        if (Regex("""^(?:clearpause|resumeall|unlockall)$""", RegexOption.IGNORE_CASE).matches(lower)) {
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

        // 7. Badwords management (exact commands)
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

        // 7b. Exact single-line technical switches & limits (NO loose natural-language regexes here!)
        Regex("""^strictadmin\s+(on|off)$""", RegexOption.IGNORE_CASE).find(lower)?.let { m ->
            val on = m.groupValues[1].equals("on", true)
            val updated = settings.copy(strictAdminModeration = on)
            store.saveSettings(updated); onSettingsChanged(updated)
            return if (on) "🛡️ *Strict Admin Moderation ON* (even admins' links/stickers will be deleted)." else "🛑 *Strict Admin Moderation OFF* (group admins exempt)."
        }
        when {
            Regex("""^(?:master|bot|মাস্টার\s*বট|পুরো\s*বট)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(masterEnabled = true); store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Master Bot* turned ON!"
            }
            Regex("""^(?:master|bot|মাস্টার\s*বট|পুরো\s*বট)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(masterEnabled = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Master Bot* turned OFF (no auto-replies will be sent)."
            }
            Regex("""^(?:autoreply|auto[\s-]?reply|অটোরিপ্লাই|অটো\s*রিপ্লাই)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(autoReplyEnabled = true); store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Private DM Auto-Reply* turned ON!"
            }
            Regex("""^(?:autoreply|auto[\s-]?reply|অটোরিপ্লাই|অটো\s*রিপ্লাই)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(autoReplyEnabled = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Private DM Auto-Reply* turned OFF!"
            }
            Regex("""^(?:groupai|group\s*ai|গ্রুপ\s*এআই)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(groupAiEnabled = true); store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Group AI* turned ON globally (${updated.groupAiMode})!"
            }
            Regex("""^(?:groupai|group\s*ai|গ্রুপ\s*এআই)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(groupAiEnabled = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Group AI* turned OFF globally!"
            }
            Regex("""^(?:groupai|group\s*ai)\s*(?:mode\s*)?(smart|smart_blend|mention|mention_only|active|active_chat)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val modeVal = when {
                    lower.contains("mention") -> "mention_only"
                    lower.contains("active") -> "active_chat"
                    else -> "smart_blend"
                }
                val updated = settings.copy(groupAiEnabled = true, groupAiMode = modeVal); store.saveSettings(updated); onSettingsChanged(updated)
                return "🎭 *Group AI Mode* set to *$modeVal*!"
            }
            Regex("""^(?:react|reactions?|রিয়্যাকশন|রিয়্যাকশন)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(reactionsEnabled = true); store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Emoji Reactions* turned ON!"
            }
            Regex("""^(?:react|reactions?|রিয়্যাকশন|রিয়্যাকশন)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(reactionsEnabled = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Emoji Reactions* turned OFF!"
            }
            Regex("""^(?:story|status\s*auto|স্টোরি)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(storyAutoEnabled = true); store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Story Auto-View/React/Reply* turned ON!"
            }
            Regex("""^(?:story|status\s*auto|স্টোরি)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(storyAutoEnabled = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Story Auto-View/React/Reply* turned OFF!"
            }
            Regex("""^(?:typing|humantyping|টাইপিং)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(humanTypingEnabled = true); store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Human Typing Delay* turned ON!"
            }
            Regex("""^(?:typing|humantyping|টাইপিং)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(humanTypingEnabled = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Human Typing Delay* turned OFF (instant replies)."
            }
            Regex("""^(?:tone|টোন)\s*[:\-]?\s*(?:formal|executive|ফর্মাল|অফিসিয়াল)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(assistantTone = "executive_formal"); store.saveSettings(updated); onSettingsChanged(updated)
                return "👔 AI Tone set to *executive_formal*!"
            }
            Regex("""^(?:tone|টোন)\s*[:\-]?\s*(?:polite|warm|পোলাইট|ভদ্র|নরম)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(assistantTone = "warm_polite"); store.saveSettings(updated); onSettingsChanged(updated)
                return "🌸 AI Tone set to *warm_polite*!"
            }
            Regex("""^(?:tone|টোন)\s*[:\-]?\s*(?:flirty|witty|ফ্লার্টি|দুষ্টু|উইটি)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(assistantTone = "witty_flirty"); store.saveSettings(updated); onSettingsChanged(updated)
                return "😉 AI Tone set to *witty_flirty*!"
            }
            Regex("""^(?:tone|টোন)\s*[:\-]?\s*(?:sharp|shut|shutdown|কড়া|সাটডাউন)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(assistantTone = "sharp_shut_down"); store.saveSettings(updated); onSettingsChanged(updated)
                return "🔥 AI Tone set to *sharp_shut_down*!"
            }
            Regex("""^(?:model|মডেল)(?:\s+.+)?$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(geminiModel = "auto"); store.saveSettings(updated); onSettingsChanged(updated)
                return "🧠 কাস্টম মডেল সিলেকশন রিমুভ করা হয়েছে — এখন *Auto Multi-Model Mode* চালু আছে (যতগুলো Gemini ও OpenRouter মডেল অ্যাভেইলেবল আছে সব অটোমেটিক কাজ করবে)!"
            }
            Regex("""^(?:voice|voiceread|ভয়েস|ভয়েস)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(voiceReadEnabled = true); store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Voice Note Auto-Reader* turned ON!"
            }
            Regex("""^(?:voice|voiceread|ভয়েস|ভয়েস)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(voiceReadEnabled = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Voice Note Auto-Reader* turned OFF."
            }
            Regex("""^(?:voicereply|ভয়েস\s*রিপ্লাই|ভয়েস\s*রিপ্লাই)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(voiceReplyEnabled = true); store.saveSettings(updated); onSettingsChanged(updated)
                return if (VoiceEngine.canSynthesizeClonedVoice(updated)) "✅ *Cloned Voice Note Reply* turned ON!"
                else "⚠️ *Voice Reply* ON হয়েছে, তবে আপনার কণ্ঠে অডিও বানাতে অ্যাপে Voice Clone API সেট করতে হবে। না থাকলে সাধারণ টেক্সট রিপ্লাই যাবে।"
            }
            Regex("""^(?:voicereply|ভয়েস\s*রিপ্লাই|ভয়েস\s*রিপ্লাই)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(voiceReplyEnabled = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Cloned Voice Note Reply* turned OFF (text replies only)."
            }
            Regex("""^(?:skills|স্কিল)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(skillsEnabled = true); store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Absorbed Skills Routing* turned ON!"
            }
            Regex("""^(?:skills|স্কিল)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(skillsEnabled = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Absorbed Skills Routing* turned OFF."
            }
            Regex("""^(?:zerotoken|zero[\s-]?token|জিরো\s*টোকেন)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(zeroTokenMode = true); store.saveSettings(updated); onSettingsChanged(updated)
                return "⏸️ *AI API Replies PAUSED (Bot Read-Only Mode)!*\n• বট এখন শুধু ইনকামিং SMS/স্টিকার/ভয়েস/ছবি পড়বে, ভল্ট ও সেটিংস সামলাবে—নিজে বাইরে কোনো টেক্সট বা রিপ্লাই পাঠাবে না।"
            }
            Regex("""^(?:zerotoken|zero[\s-]?token|জিরো\s*টোকেন)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(zeroTokenMode = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "🌐 *AI API Replies ACTIVE!*\n• সেলফ-চ্যাটে এখন AI #1 প্রাইমারি এবং সক্রিয় Gemini/OpenRouter API Key দিয়ে কাজ করবে।\n${store.buildCompactApiAlert(updated)}"
            }
            Regex("""^(?:smarthybrid|hybrid\s*agent|স্মার্ট\s*হাইব্রিড)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(smartHybridAgent = true); store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *AI-First Self-Chat Gateway ON!* (এখন সেলফ-চ্যাটের সব স্বাভাবিক কথা আগে AI #1 বুঝবে, বট দখলদারি করবে না)।"
            }
            Regex("""^(?:smarthybrid|hybrid\s*agent|স্মার্ট\s*হাইব্রিড)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(smartHybridAgent = false); store.saveSettings(updated); onSettingsChanged(updated)
                return "⏸️ *Bot Direct Offline Rule Mode ON!* (সেলফ-চ্যাটে অফলাইন বট-রুল আগে চলবে)।"
            }
            Regex("""^(?:policies|policy\s*list|পলিসি\s*লিস্ট|কন্টাক্ট\s*রুল)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val policies = store.getContactPolicies()
                if (policies.isEmpty()) return "No per-contact rules configured yet."
                return "📋 *Active Contact Rules (${policies.size}):*\n" +
                    policies.joinToString("\n") { "• ${it.name.ifBlank { "+${it.key}" }} (+${it.key}) -> *${it.mode}*${if (it.note.isNotBlank()) " (${it.note.take(40)})" else ""}" }
            }
        }
        Regex("""^(?:limit|daily\s*limit|ডেইলি\s*লিমিট)\s*[:\-]?\s*(\d{1,4})$""", RegexOption.IGNORE_CASE).find(banglaDigitsToAscii(cleanText))?.let { m ->
            val cap = m.groupValues[1].toIntOrNull()?.coerceIn(5, 2000) ?: 120
            val updated = settings.copy(dailyLimit = cap); store.saveSettings(updated); onSettingsChanged(updated)
            return "✅ Daily Safety Limit set to *$cap*!"
        }
        Regex("""^cooldown\s*[:\-]?\s*(\d{1,3})$""", RegexOption.IGNORE_CASE).find(banglaDigitsToAscii(cleanText))?.let { m ->
            val sec = m.groupValues[1].toIntOrNull()?.coerceIn(0, 120) ?: 4
            val updated = settings.copy(dmCooldownSec = sec); store.saveSettings(updated); onSettingsChanged(updated)
            return "⏳ DM Reply Cooldown set to *${sec}s*!"
        }
        Regex("""^(?:group\s*cooldown|groupcooldown)\s*[:\-]?\s*(\d{1,3})$""", RegexOption.IGNORE_CASE).find(banglaDigitsToAscii(lower))?.let { m ->
            val sec = m.groupValues[1].toIntOrNull()?.coerceIn(1, 300) ?: 6
            val updated = settings.copy(groupCooldownSec = sec); store.saveSettings(updated); onSettingsChanged(updated)
            return "⏳ *Group Per-Member Cooldown* set to *${sec}s*."
        }
        Regex("""^(?:group\s*people|grouppeople)\s+(.+)$""", RegexOption.IGNORE_CASE).find(lower)?.let { m ->
            val rawVal = banglaDigitsToAscii(m.groupValues[1].trim())
            val cap = if (rawVal == "all" || rawVal == "সব" || rawVal == "0") 0 else rawVal.filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 100)
            if (cap == null) return "Usage: *grouppeople 5* or *grouppeople all*"
            val updated = settings.copy(groupMaxPeople = cap); store.saveSettings(updated); onSettingsChanged(updated)
            return "👥 *Global Group People Cap* set to *${if (cap == 0) "ALL members" else "$cap members"}*."
        }

        // Strict dot-prefixed explicit Bot shortcuts (only when owner intentionally starts with '.')
        if (hasDotPrefix && Regex("""^(?:antilink|antisticker|antibad|kick|add|mute|unmute|lock|unlock|grouprule)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            runBotOfflineRulesSection(cleanText, lower, store, groupSummaries, groups, contextChatJid, contextGroupName, onSettingsChanged)?.let { return it }
        }

        // ============================================================================================
        // GATEWAY LAYER 1: AI CO-PILOT #1 PRIMARY IN SELF-CHAT (NO BOT NATURAL-LANGUAGE HIJACKING!)
        // Runs FIRST for ALL natural Bengali/Banglish/English sentences when AI API is active.
        // ============================================================================================
        val currentSettings = store.loadSettings()
        val selfHistory = store.getExtendedTurns("SELF_COPILOT", 24)
        if (!currentSettings.zeroTokenMode && currentSettings.smartHybridAgent && cleanText.isNotBlank()) {
            val geminiKeys = store.getGeminiKeys()
            val activeOrKey = store.getActiveOpenRouterKey()
            if (geminiKeys.isNotEmpty() || activeOrKey.isNotBlank()) {
                val groupsOverview = store.buildGroupModerationOverview(groupSummaries, currentSettings)
                val profileByPhone = store.getAllContactProfiles(200).associateBy { it.phoneKey }
                val contactsSummary = store.getAllUnifiedContacts(true).takeLast(45).joinToString("; ") { c ->
                    val p = profileByPhone[c.phoneKey]
                    if (p != null) "${c.name} (+${c.phoneKey}) [${p.category}/${p.honorific}, msgs=${p.msgCount}]"
                    else "${c.name} (+${c.phoneKey})"
                }.ifBlank { "none" }
                val targetedContactContext = buildTargetedContactContextForAi(cleanText, selfHistory, store)
                val targetedChannelAudit = buildTargetedChannelAuditForAi(cleanText, selfHistory, store, context)
                val activeAgentTasksSummary = buildActiveAgentTasksSummaryForAi(store)
                val storiesSummary = buildStoriesSummaryForAi(store)
                val notesList = store.getUnresolvedInboxNotes(10)
                val notesSummary = if (notesList.isEmpty()) "none" else notesList.joinToString("; ") { "${it.contactName}: ${it.summary}" }
                val instructionsSummary = store.getAgentInstructions(enabledOnly = false, limit = 30).let { list ->
                    if (list.isEmpty()) "none" else list.joinToString(" | ") { "#${it.id}[${if (it.enabled) "ON" else "OFF"}·${it.scopeLabel}·${it.title}]: ${it.instructionText.take(120)}" }
                }
                val customSettingsSummary = store.getAllCustomSettings(30).let { list ->
                    if (list.isEmpty()) "none" else list.joinToString(" | ") { "${it.settingKey}=${it.settingValue}" }
                }
                val schedulesSummary = store.getScheduledTasks("", 20).let { list ->
                    if (list.isEmpty()) "none" else list.joinToString(" | ") { "#${it.id}[${it.status}] ${it.targetName} @ ${BotConfigStore.formatBdIso(it.scheduledAtMs)} (${it.recurrence}): ${(it.messageText.ifBlank { it.aiPrompt }).take(70)}" }
                }
                val matchedVault = store.searchVaultItems(cleanText, 8)
                val recentVault = store.searchVaultItems("", 8)
                val combinedVault = (matchedVault + recentVault).distinctBy { it.id }.take(10)
                val matchedArchive = store.searchChatArchive(cleanText, "", 6)
                val vaultSummary = buildString {
                    if (combinedVault.isNotEmpty()) {
                        append("Vault: ")
                        append(combinedVault.joinToString("; ") { "[${it.itemType}] ${it.originalName.ifBlank { it.senderName }}: ${(it.extractedText.ifBlank { it.summaryText }).take(100)}" })
                    }
                    if (matchedArchive.isNotEmpty()) {
                        if (isNotEmpty()) append(" || ")
                        append("ArchiveHits: ")
                        append(matchedArchive.joinToString("; ") { (j, t) -> "${j.substringBefore('@')}(${t.role}): ${t.text.take(90)}" })
                    }
                    if (isEmpty()) append("none")
                }

                val skillsSummary = store.getAllSkills(40).let { list ->
                    if (list.isEmpty()) "none (0 absorbed skills; built-in capabilities active)"
                    else list.joinToString(" | ") { "${it.skillName}[${it.category},${if (it.enabled) "ON" else "OFF"}]" }
                }
                val logsSummary = WhatsAppBotService.getLogsSnapshot().lines().take(15).joinToString(" || ")
                val contactsPermSummary = context?.let { ContactManager.getPermissionStatusSummary(it) } ?: "unknown"

                WhatsAppBotService.appendLog("Gateway L1 -> AI Co-Pilot #1: ${cleanText.take(55)}")
                val plan = AiBrainEngine.converseAndPlanInSelfChat(
                    settings = currentSettings,
                    geminiKeys = geminiKeys,
                    rawMessage = cleanText,
                    selfChatHistory = selfHistory,
                    groupsSummary = groupsOverview,
                    savedContactsSummary = contactsSummary,
                    storiesSummary = storiesSummary,
                    inboxNotesSummary = notesSummary,
                    contextGroupJid = contextChatJid,
                    instructionsSummary = instructionsSummary,
                    customSettingsSummary = customSettingsSummary,
                    schedulesSummary = schedulesSummary,
                    vaultSummary = vaultSummary,
                    skillsSummary = skillsSummary,
                    logsSummary = logsSummary,
                    contactsPermSummary = contactsPermSummary,
                    targetedContactContext = targetedContactContext,
                    targetedChannelAudit = targetedChannelAudit,
                    activeAgentTasksSummary = activeAgentTasksSummary,
                    store = store
                )
                if (plan != null) {
                    val (executedSummary, executedTypes) = executeAiActionPlanWithMeta(
                        plan = plan,
                        rawMessage = cleanText,
                        store = store,
                        groups = groups,
                        contextChatJid = contextChatJid,
                        context = context,
                        selfHistory = selfHistory,
                        onSettingsChanged = onSettingsChanged
                    )
                    val verifiedReply = enforceNoFakeStallGuard(
                        cleanText = cleanText,
                        rawReply = executedSummary,
                        executedTypes = executedTypes,
                        store = store,
                        context = context,
                        selfHistory = selfHistory,
                        statusLabel = statusLabel
                    )
                    if (verifiedReply.isNotBlank()) return verifiedReply
                }
            }
        }

        // ============================================================================================
        // GATEWAY LAYER 2: BOT OFFLINE / FALLBACK GATEWAY
        // ONLY runs when AI is paused (zeroTokenMode), smartHybridAgent=OFF, no API keys, or AI failed.
        // ============================================================================================
        tryHandleContactHistoryInspectOffline(cleanText, lower, selfHistory, store, context)?.let { return it }

        val isNaturalSkillList = Regex("""(?:স্কিল|skills?)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            Regex("""(?:লিস্ট|তালিকা|সব|যত|কয়টা|কতগুলো|দেখাও|দাও|আছে|কি\s*কি|কী\s*কী|list|show|all|available|what)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            !Regex("""(?:অন|অফ|চালু|বন্ধ|ইম্পোর্ট|ডিলিট|\bon\b|\boff\b|enable|disable|import)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (isNaturalSkillList) return buildSkillsReport(store)

        val isNaturalRulesList = Regex("""(?:ইনস্ট্রাকশন|ইন্সট্রাকশন|নিয়ম|নিয়ম|রুল|কাস্টম\s*সেটিংস|instructions?|rules?)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            Regex("""(?:লিস্ট|তালিকা|সব|যত|কয়টা|দেখাও|দাও|আছে|পড়|list|show|all|read)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            !Regex("""(?:যুক্ত|যোগ|অ্যাড|সেট|রাখ|ডিলিট|মুছ|বন্ধ|চালু|add|create|delete|remove|set\b|on\b|off\b)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (isNaturalRulesList) {
            val rules = store.getAgentInstructions(enabledOnly = false, limit = 40)
            val customSettings = store.getAllCustomSettings(30)
            return buildString {
                appendLine("📜 *Agent Custom Instructions (${rules.size}):*")
                if (rules.isEmpty()) appendLine("• কোনো কাস্টম ইনস্ট্রাকশন এখনো যোগ করা হয়নি।")
                else rules.forEach { r -> appendLine("#${r.id} ${if (r.enabled) "✅" else "⏸️"} [${r.scopeLabel} · ${r.title}]: ${r.instructionText.take(150)}") }
                if (customSettings.isNotEmpty()) {
                    appendLine("\n⚙️ *Custom Named Settings (${customSettings.size}):*")
                    customSettings.forEach { cs -> appendLine("• *${cs.settingKey}* = `${cs.settingValue}`") }
                }
            }
        }

        val isNaturalScheduleList = Regex("""(?:শিডিউল|রিমাইন্ডার|schedules?|reminders?)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            Regex("""(?:লিস্ট|তালিকা|সব|যত|কয়টা|দেখাও|দাও|আছে|list|show|all|read)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            !Regex("""(?:বাতিল|ডিলিট|ক্যানসেল|cancel|delete|পাঠাও|রিমাইন্ডার\s*দাও)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (isNaturalScheduleList) {
            val tasks = store.getScheduledTasks("", 30)
            if (tasks.isEmpty()) return "⏰ এখনো কোনো শিডিউল করা মেসেজ বা টাস্ক নেই।"
            return buildString {
                appendLine("⏰ *Scheduled Tasks (${tasks.count { it.status == "pending" }} pending / ${tasks.size} total):*")
                tasks.take(20).forEach { t ->
                    appendLine("#${t.id} [${t.status}] *${t.targetName}* · ${BotConfigStore.formatBdTime(t.scheduledAtMs)}")
                }
            }
        }

        val isNaturalContactList = Regex("""(?:কন্টাক্ট|সেভড\s*নাম্বার|সেভ\s*লিস্ট|নাম্বার\s*লিস্ট|contacts?)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            Regex("""(?:লিস্ট|তালিকা|সব|যত|কয়টা|দেখাও|দাও|আছে|পড়|পড়ো|রিড|list|show|all|read)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            extractPhones(cleanText).isEmpty() &&
            !Regex("""(?:সেভ\s*কর|ডিলিট|ডিলেট|রিমুভ|মুছে|পাঠাও|নক|delete|remove|save|send|knock)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (isNaturalContactList) return buildContactsReport(store, context)

        val isNaturalGroupList = Regex("""(?:গ্রুপ|গ্রুপগুলো|groups?)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            Regex("""(?:লিস্ট|তালিকা|সব|যত|কয়টা|দেখাও|দাও|আছে|list|show|all)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            !ANTI_LINK_PAT.containsMatchIn(lower) && !ANTI_STICKER_PAT.containsMatchIn(lower) && !ANTI_BAD_PAT.containsMatchIn(lower) &&
            !Regex("""(?:অন|অফ|চালু|বন্ধ|ডিলিট|কিক|বাদ|শুধু|রিমুভ)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (isNaturalGroupList) {
            if (groupSummaries.isEmpty()) return "⚠️ No joined groups loaded yet (make sure WhatsApp is Connected)."
            return buildString {
                appendLine("👥 *Joined WhatsApp Groups (${groupSummaries.size}):*")
                groupSummaries.forEachIndexed { idx, (_, name, count) -> appendLine("${idx + 1}. *$name* ($count members) -> use *#${idx + 1}*") }
            }
        }

        tryHandleStoryInspectOrReply(cleanText, lower, store, currentSettings)?.let { return it }

        if (!isHistoryOrQuestionRequest(cleanText, lower)) {
            runBotOfflineRulesSection(cleanText, lower, store, groupSummaries, groups, contextChatJid, contextGroupName, onSettingsChanged)?.let { return it }
            val universalResult = executeUniversalNaturalCommand(cleanText, store, groupSummaries, groups, contextChatJid, contextGroupName, onSettingsChanged)
            if (universalResult != null) {
                return universalResult
            }
        }

        // 15. Natural Offline / Zero-Token Conversational Co-Pilot
        return handleZeroTokenConversation(
            cleanText = cleanText,
            lower = lower,
            store = store,
            settings = currentSettings,
            groupSummaries = groupSummaries,
            groups = groups,
            context = context,
            selfHistory = selfHistory
        )
    }

    private fun runBotOfflineRulesSection(
        cleanText: String,
        lower: String,
        store: BotConfigStore,
        groupSummaries: List<Triple<String, String, Int>>,
        groups: List<Pair<String, String>>,
        contextChatJid: String,
        contextGroupName: String,
        onSettingsChanged: (BotSettings) -> Unit
    ): String? {
        val settings = store.loadSettings()
        if (Regex("""টেকওভার\s*(?:ক্লিয়ার|রিসেট|খুল|clear|reset)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val count = store.clearAllTakeovers()
            return "✅ Cleared all Owner Manual Takeover Pauses ($count chat(s) resumed)."
        }

        // 8. Group-targeted remote commands (single clause; multi-clause goes to Section 13)
        val isSingleClause = splitCompoundClauses(cleanText).size == 1
        val isQuestionNotCmd = isStatusQuestionNotCommand(lower)
        val matchedGroup = resolveTargetGroup(lower, groups)
        if (isSingleClause && matchedGroup != null && !isQuestionNotCmd) {
            val (gJid, gName) = matchedGroup

            if (ANTI_LINK_PAT.containsMatchIn(lower)) {
                val mode = parseModerationAction(lower)
                store.setGroupAntilinkMode(gJid, mode)
                return when (mode) {
                    "off" -> "🛑 *$gName* গ্রুপের *Anti-Link OFF* করা হয়েছে।"
                    "warn" -> "⚠️ *$gName* গ্রুপে *Anti-Link WARN Mode ON* (লিংক দিলে ৩ বারে কিক)।"
                    "kick" -> "💥 *$gName* গ্রুপে *Anti-Link KICK Mode ON* (লিংক ডিলিট + কিক)।"
                    else -> "🛡️ *$gName* গ্রুপে *Anti-Link DELETE Mode ON* (নীরবে লিংক ডিলিট করবে)।"
                }
            }

            if (ANTI_STICKER_PAT.containsMatchIn(lower)) {
                val mode = parseModerationAction(lower)
                store.setGroupAntiStickerMode(gJid, mode)
                return when (mode) {
                    "off" -> "🛑 *$gName* গ্রুপের *Anti-Sticker OFF* করা হয়েছে।"
                    "warn" -> "⚠️ *$gName* গ্রুপে *Anti-Sticker WARN Mode ON* (স্টিকারে সতর্কবার্তা, ৩/৩ = কিক)।"
                    "kick" -> "💥 *$gName* গ্রুপে *Anti-Sticker KICK Mode ON* (স্টিকার ডিলিট + কিক)।"
                    else -> "🛡️ *$gName* গ্রুপে *Anti-Sticker DELETE Mode ON* (নীরবে স্টিকার ডিলিট করবে)।"
                }
            }

            if (ANTI_BAD_PAT.containsMatchIn(lower)) {
                val mode = parseModerationAction(lower)
                store.setGroupAntiBadMode(gJid, mode)
                return if (mode == "off") {
                    "🛑 *$gName* গ্রুপের *Anti-Badword OFF* করা হয়েছে।"
                } else {
                    "🛡️ *$gName* গ্রুপে *Anti-Badword ($mode)* চালু করা হয়েছে।"
                }
            }

            if (STRICT_ADMIN_PAT.containsMatchIn(lower)) {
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

            if (GROUP_AI_PAT.containsMatchIn(lower)) {
                val turnOn = Regex("""(?:অন|চালু|\bon\b|enable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
                val turnOff = Regex("""(?:অফ|বন্ধ|\boff\b|disable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
                if (turnOn || turnOff) {
                    store.setGroupAiForChat(gJid, turnOn)
                    return "${if (turnOn) "✅" else "🛑"} *$gName* গ্রুপের *Group AI ${if (turnOn) "ON" else "OFF"}* করা হয়েছে!"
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

        // Guard: if user says "অমুক গ্রুপের এন্ট্রি লিংক অফ..." without naming a real group, ask instead of overwriting Global!
        val hasExplicitToggleVerb = Regex("""(?:অন|অফ|চালু|বন্ধ|delete|warn|kick|\bon\b|\boff\b|enable|disable|ডিলিট|সতর্ক|কিক|ব্লক)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (isSingleClause && !isQuestionNotCmd && hasExplicitToggleVerb && hasUnresolvedGroupPlaceholder(lower, matchedGroup) &&
            (ANTI_LINK_PAT.containsMatchIn(lower) || ANTI_STICKER_PAT.containsMatchIn(lower) || ANTI_BAD_PAT.containsMatchIn(lower) || GROUP_AI_PAT.containsMatchIn(lower))
        ) {
            return buildGroupPickerPrompt(groupSummaries)
        }

        // 9. Global Anti-Link, Anti-Sticker & Anti-Badword controls (only when no specific group is mentioned & not a status question)
        val mentionsNamedGroupOnly = matchedGroup == null &&
            !Regex("""(?:সব\s*গ্রুপ|সকল\s*গ্রুপ|global|all\s*groups)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            Regex("""[A-Za-z0-9\u0980-\u09FF._-]{2,}\s*গ্রুপ(?:ের|ে)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)

        if (isSingleClause && !isQuestionNotCmd && matchedGroup == null && !mentionsNamedGroupOnly) {
            if (ANTI_LINK_PAT.containsMatchIn(lower) &&
                Regex("""(?:delete|warn|kick|অন|অফ|চালু|বন্ধ|on|off|ডিলিট|সতর্ক|কিক|ব্লক)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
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
                    "off" -> "🛑 *Global Anti-Link* turned OFF (সব গ্রুপে বন্ধ করা হয়েছে)।"
                    "warn" -> "⚠️ *Global Anti-Link WARN Mode* turned ON (সব গ্রুপে সতর্কবার্তা মোড চালু)।"
                    "kick" -> "💥 *Global Anti-Link KICK Mode* turned ON (সব গ্রুপে লিংক ডিলিট + কিক চালু)।"
                    else -> "🛡️ *Global Anti-Link DELETE Mode* turned ON (সব গ্রুপে নীরবে লিংক ডিলিট করবে)।"
                }
            }

            if (ANTI_STICKER_PAT.containsMatchIn(lower) &&
                Regex("""(?:delete|warn|kick|অন|অফ|চালু|বন্ধ|on|off|ডিলিট|সতর্ক|কিক|ব্লক)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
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
                    "off" -> "🛑 *Global Anti-Sticker* turned OFF (সব গ্রুপে বন্ধ করা হয়েছে)।"
                    "warn" -> "⚠️ *Global Anti-Sticker WARN Mode* turned ON (সব গ্রুপে সতর্কবার্তা মোড চালু)।"
                    "kick" -> "💥 *Global Anti-Sticker KICK Mode* turned ON (সব গ্রুপে স্টিকার ডিলিট + কিক চালু)।"
                    else -> "🛡️ *Global Anti-Sticker DELETE Mode* turned ON (সব গ্রুপে নীরবে স্টিকার ডিলিট করবে)।"
                }
            }

            if (ANTI_BAD_PAT.containsMatchIn(lower) &&
                Regex("""(?:delete|warn|kick|অন|অফ|চালু|বন্ধ|on|off|ডিলিট|সতর্ক|কিক|ব্লক)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
            ) {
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
        } else if (isSingleClause && !isQuestionNotCmd && hasExplicitToggleVerb && mentionsNamedGroupOnly &&
            (ANTI_LINK_PAT.containsMatchIn(lower) || ANTI_STICKER_PAT.containsMatchIn(lower) || ANTI_BAD_PAT.containsMatchIn(lower))
        ) {
            return "⚠️ আপনি যে গ্রুপটির কথা বলছেন সেটি স্পষ্টভাবে চেনা যায়নি। নির্দিষ্ট গ্রুপের নম্বর (#1, #2) বা নাম লিখুন:\n" +
                buildGroupPickerPrompt(groupSummaries)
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

        // 10. Remaining offline fallback switches & limits
        when {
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
        return null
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

    private fun isAutonomousPlanningRequest(cleanText: String): Boolean {
        val lower = cleanText.lowercase()
        val hasFutureScheduleCue = BotConfigStore.parseScheduleTimeMs(cleanText) != null ||
            Regex("""(?:আগামীকাল|প্রতিদিন|শিডিউল|schedule|remind|রিমাইন্ড|সময়মতো|রাত\s*\d|সকাল\s*\d|বিকাল\s*\d|দুপুর\s*\d|মিনিট\s*পর|ঘণ্টা\s*পর|ঘন্টা\s*পর)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val hasDynamicRuleOrSettingCue = Regex("""(?:ইনস্ট্রাকশন|ইন্সট্রাকশন|নতুন\s*(?:সেটিংস|সেটিং|নিয়ম|নিয়ম|রুল)|নিজের\s*মতো\s*সেট|মনে\s*রাখবে|ভবিষ্যতে\s*(?:সবসময়|কখনো)|save\s*(?:rule|instruction|note|this)|custom\s*setting|create\s*(?:rule|setting)|add\s*instruction|ভল্টে\s*রাখ)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val hasVaultRecallCue = Regex("""(?:আগের\s*(?:কথা|চ্যাট|ফাইল|ছবি|ভিডিও|ডকুমেন্ট|কনভারসেশন)|কি\s*পাঠিয়েছিলাম|কী\s*পাঠিয়েছিলাম|সেভ\s*করে\s*রাখা)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val hasCallOrUnsupportedCue = Regex("""(?:ফোন\s*কল|ভয়েস\s*কল|ভিডিও\s*কল|অডিও\s*কল|কল\s*দাও|কল\s*করো|\bcall\s+(?:him|her|them|now)\b)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        return hasFutureScheduleCue || hasDynamicRuleOrSettingCue || hasVaultRecallCue || hasCallOrUnsupportedCue
    }

    private fun executeUniversalNaturalCommand(
        cleanText: String,
        store: BotConfigStore,
        groupSummaries: List<Triple<String, String, Int>>,
        groups: List<Pair<String, String>>,
        contextChatJid: String,
        contextGroupName: String,
        onSettingsChanged: (BotSettings) -> Unit
    ): String? {
        if (isAutonomousPlanningRequest(cleanText) || isHistoryOrQuestionRequest(cleanText, cleanText.lowercase())) {
            return null
        }
        val clauses = splitCompoundClauses(cleanText)
        val ctx = ClauseContext()
        val logs = mutableListOf<String>()
        var anyHandled = false

        val overallStyle = detectStyleFromText(cleanText)
        val overallStarter = extractStarterHint(cleanText)

        for (clause in clauses) {
            val cLower = clause.lowercase()
            if (isSystemReadOrListClause(cLower) || isHistoryOrQuestionRequest(clause, cLower)) {
                continue
            }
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

            val hasDontSave = Regex("""(?:সেভ\s*(?:না\s*করে|করবা\s*না|করবে\s*না|করো\s*না|করিস\s*না|ছাড়া|ছাড়া)|না\s*সেভ\s*করে|without\s*sav(?:e|ing)|don'?t\s*save|do\s*not\s*save|no\s*save)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)
            val hasDontSend = Regex("""(?:মেসেজ\s*(?:না|পাঠাবা\s*না|দিবা\s*না|পাঠাও\s*না)|এসএমএস\s*(?:না|পাঠাবা\s*না|পাঠাও\s*না)|(?:don'?t|do\s*not|without)\s*(?:send|message|sms|text))""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)

            val hasDeleteVerb = Regex("""(?:ডিলিট|ডিলেট|রিমুভ|মুছে\s*ফেল|মুছে\s*দাও|মুছ|বাদ\s*দাও|হটাও|\bdelete\b|\bremove\b|\berase\b)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)
            val isGroupModOrRuleDelete = ANTI_LINK_PAT.containsMatchIn(cLower) || ANTI_STICKER_PAT.containsMatchIn(cLower) || ANTI_BAD_PAT.containsMatchIn(cLower) ||
                Regex("""(?:গ্রুপ|group|ইনস্ট্রাকশন|রুল|rule|শিডিউল|schedule|badword|ব্যাডওয়ার্ড)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)
            val isDeleteContactAction = hasDeleteVerb && !isGroupModOrRuleDelete && (
                phones.isNotEmpty() || mentionedContact != null ||
                    Regex("""(?:কন্টাক্ট|নাম্বার|নম্বর|contact|number)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)
                )

            val isKnockAll = Regex("""(?:সবাইকে\s*(?:একসাথে\s*)?(?:নক|মেসেজ|হাই|হ্যালো)|সব\s*নাম্বারে\s*নক|knock\s*(?:everyone|all)|message\s*all)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)
            val hasSaveVerb = Regex("""(?:সেভ\s*কর|সেভ\s*দাও|সেভ\s*রাখ|কন্টাক্টে?\s*(?:অ্যাড|যোগ)\s*কর|add\s*to\s*contacts?|save\s*(?:contact|number|this)?)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower)
            val isSaveAction = hasSaveVerb && !hasDontSave && !isDeleteContactAction
            val isSendOrKnockAction = !hasDontSend && !isHistoryOrQuestionRequest(clause, cLower) && Regex(
                """(?:^send\b|\bsend\s+(?:sms|msg|message|dm|text)\b|নক\s*দে|নক\s*দাও|নক\s*কর|পাঠাও|পাঠিয়ে\s*দাও|পাঠিয়ে\s*দাও|মেসেজ\s*(?:দাও|পাঠাও|কর)|এসএমএস\s*(?:দাও|পাঠাও|কর)|লিখে\s*পাঠাও|knock\b|\bdm\b)""",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(cLower)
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
                            customNickname = prof?.customNickname.orEmpty(),
                            store = store
                        )
                        if (clauseStyle.isNotBlank()) {
                            store.upsertContactPolicy(canonJid, rName, clauseStyle, clause.take(160))
                        }
                        if (msgBody.isBlank()) continue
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
                if (sent == 0) {
                    logs.add("⚠️ *সবাইকে নক করা যায়নি:* AI API বন্ধ/অকার্যকর আছে (বট নিজে কোনো টেক্সট পাঠায় না)। কোটেশনে টেক্সট দিন অথবা API Key চালু করুন।\n${store.buildCompactApiAlert(updated)}")
                } else {
                    logs.add("✅ *সবাইকে নক করা সম্পন্ন:* মোট *$sent/${recipients.take(20).size}* জনকে মেসেজ পাঠানো হয়েছে${if (clauseStyle.isNotBlank()) " (মোড: *$clauseStyle*)" else ""}।")
                    WhatsAppBotService.appendLog("Copilot Knock All: sent $sent messages.")
                }
                continue
            }

            // Case B0: Delete / Remove Contact ONLY (NEVER sends SMS, respects "সেভ না করে ডিলিট করো")
            if (isDeleteContactAction) {
                anyHandled = true
                val deleteTarget = phones.firstOrNull()
                    ?: mentionedContact?.phoneKey
                    ?: mentionedContact?.name
                    ?: targetPhone.ifBlank { targetName }
                if (deleteTarget.isBlank()) {
                    logs.add("⚠️ যে কন্টাক্ট/নাম্বারটি ডিলিট করতে চান সেটি লিখুন (যেমন: *01711223344 ডিলিট করো* বা *রাহুল কন্টাক্ট ডিলিট করো*)।")
                    continue
                }
                val res = store.deleteContactEverywhere(deleteTarget)
                val label = mentionedContact?.name ?: if (phones.isNotEmpty()) "+${phones.first()}" else deleteTarget
                val msgOut = buildString {
                    append("🗑️ *কন্টাক্ট ডিলিট ($label):*")
                    append(" অ্যাপ DB থেকে *${res.botDeletedCount}* রেকর্ড মুছে ফেলা হয়েছে")
                    if (res.hasDeviceWritePerm) {
                        append(" | ফোনের কন্টাক্ট বুক: *${res.deviceDeletedCount}*টি ডিলিট (${res.detailMessage})।")
                    } else {
                        append("। ⚠️ ফোনের মেইন কন্টাক্ট বুক থেকে ডিলিট করতে অ্যাপের হোম স্ক্রিন থেকে *Allow Contacts* পারমিশন দিন।")
                    }
                }
                logs.add(msgOut)
                continue
            }

            // Case B: Save Contact ONLY ("এই নাম্বারটা সেভ করো" / "01711223344 রাহুল নামে সেভ করো")
            if (isSaveAction) {
                anyHandled = true
                if (targetPhone.isBlank() && targetJid.isBlank()) {
                    logs.add("⚠️ যে নাম্বারটি সেভ করতে চান সেটি লিখুন (যেমন: *01711223344 রাহুল নামে সেভ করো*)।")
                    continue
                }
                val explicitName = extractSaveName(clause, phones)
                val saveRes = store.saveContactEverywhere(targetPhone.ifBlank { targetJid }, explicitName, targetJid)
                val saved = saveRes.savedContact
                if (saved != null) {
                    ctx.lastPhone = saved.phoneKey
                    ctx.lastJid = saved.jid
                    ctx.lastName = saved.name
                    val phoneNote = when {
                        saveRes.deviceSaved -> " (ফোনের কন্টাক্ট বুকেও সেভ হয়েছে ✅)"
                        !saveRes.hasDeviceWritePerm -> " (অ্যাপ DB-তে সেভ হয়েছে; ফোনের কন্টাক্ট বুকে সেভ করতে *Allow Contacts* দিন)"
                        else -> ""
                    }
                    logs.add("✅ কন্টাক্ট সেভ হয়েছে: *${saved.name}* (+${saved.phoneKey})$phoneNote")
                }
                // Strictly ONLY save unless user also explicitly asked to send a message in the same clause
                if (!isSendOrKnockAction) {
                    continue
                }
            }

            // Case C: Feature toggles inside natural Bengali sentences (respects group scope + voice-typing variants)
            if (tryHandleNaturalToggleClause(clause, cLower, store, groupSummaries, groups, contextChatJid, onSettingsChanged, logs)) {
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
                store.setManualHonorificAndCategory(targetJid, resolvedName, cat, finalHonorific, petChain)
                WhatsAppBotService.appendLog("Copilot Profile Lock: $resolvedName -> $cat ($finalHonorific)")
                val nickNote = if (petChain.isNotBlank()) " | ডাকনাম *«$petChain»*" else ""
                logs.add("✅ *$resolvedName*-এর প্রোফাইল লক হয়েছে: ক্যাটাগরি *$cat* | সম্বোধন *«$finalHonorific»*$nickNote")
                continue
            }

            // Case D: Targeted DM Knock / Message ONLY (NEVER auto-saves contact unless Case B explicitly ran!)
            if (!hasDontSend && !isDeleteContactAction && (isSendOrKnockAction || (clauseStyle.isNotBlank() && !isSaveAction))) {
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
                            logs.add("⚠️ WhatsApp কানেক্টেড নেই, তাই *$resolvedName*-কে মেসেজ পাঠানো যায়নি।")
                            continue
                        }
                        val explicitBody = if (Regex("""(?:^send\b|পাঠাও|পাঠিয়ে দাও|পাঠিয়ে দাও|মেসেজ দাও|এসএমএস দাও|এসএমএস পাঠাও|বলে দাও|জানিয়ে দাও|জানিয়ে দাও)""", RegexOption.IGNORE_CASE).containsMatchIn(cLower) && clauseStyle.isBlank()) {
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
                                customNickname = prof?.customNickname.orEmpty(),
                                store = store
                            )
                        }
                        if (finalMsg.isBlank()) {
                            logs.add("⚠️ *$resolvedName*-কে মেসেজ পাঠানো যায়নি—AI API বন্ধ বা ব্যর্থ (বট নিজে কোনো টেক্সট পাঠায় না)।\n${store.buildCompactApiAlert(settings)}")
                        } else {
                            try {
                                Wabridge.sendPresence(targetJid, true)
                                Thread.sleep(600L)
                                Wabridge.sendText(targetJid, finalMsg, "", "", "", "")
                                Wabridge.sendPresence(targetJid, false)
                                store.appendOwnerTurn(targetJid, finalMsg)
                                store.incrementDailyReplyCount()
                                ctx.alreadyMessagedTarget = true
                                val unsavedTag = if (hasDontSave) " _(সেভ ছাড়াই পাঠানো হয়েছে)_" else ""
                                logs.add("📩 *$resolvedName*-কে পাঠানো হয়েছে: \"$finalMsg\"$unsavedTag")
                                WhatsAppBotService.appendLog("Copilot DM Sent -> $resolvedName (saved=${isSaveAction})")
                            } catch (e: Exception) {
                                logs.add("⚠️ মেসেজ পাঠানো যায়নি (WhatsApp কানেকশন দেখুন): ${e.message}")
                            }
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
        rawClause: String,
        lower: String,
        store: BotConfigStore,
        groupSummaries: List<Triple<String, String, Int>>,
        groups: List<Pair<String, String>>,
        contextChatJid: String,
        onSettingsChanged: (BotSettings) -> Unit,
        logs: MutableList<String>
    ): Boolean {
        if (isStatusQuestionNotCommand(lower)) return false
        val turnOn = Regex("""(?:অন|চালু|সক্রিয়|\bon\b|enable|start)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val turnOff = Regex("""(?:অফ|বন্ধ|\boff\b|disable|stop)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val hasModAction = Regex("""(?<![a-z])(?:delete|warn|kick)(?![a-z])|ডিলিট|ওয়ার্ন|ওয়ার্ন|সতর্ক|কিক""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (!turnOn && !turnOff && !hasModAction) return false

        val clauseGroup = resolveTargetGroup(rawClause, groups)
            ?: contextChatJid.takeIf { it.endsWith("@g.us") }?.let { gj -> groups.firstOrNull { it.first == gj } }

        if (hasUnresolvedGroupPlaceholder(lower, clauseGroup) &&
            (ANTI_LINK_PAT.containsMatchIn(lower) || ANTI_STICKER_PAT.containsMatchIn(lower) || ANTI_BAD_PAT.containsMatchIn(lower) || GROUP_AI_PAT.containsMatchIn(lower))
        ) {
            logs.add(buildGroupPickerPrompt(groupSummaries))
            return true
        }

        if (clauseGroup != null) {
            val (gJid, gName) = clauseGroup
            when {
                ANTI_LINK_PAT.containsMatchIn(lower) -> {
                    val mode = if (turnOff) "off" else parseModerationAction(lower)
                    store.setGroupAntilinkMode(gJid, mode)
                    logs.add("${if (mode == "off") "🛑" else "🛡️"} *$gName* গ্রুপের অ্যান্টি-লিংক ${if (mode == "off") "বন্ধ" else "চালু ($mode)"} করা হয়েছে।")
                    return true
                }
                ANTI_STICKER_PAT.containsMatchIn(lower) -> {
                    val mode = if (turnOff) "off" else parseModerationAction(lower)
                    store.setGroupAntiStickerMode(gJid, mode)
                    logs.add("${if (mode == "off") "🛑" else "🛡️"} *$gName* গ্রুপের অ্যান্টি-স্টিকার ${if (mode == "off") "বন্ধ" else "চালু ($mode)"} করা হয়েছে।")
                    return true
                }
                ANTI_BAD_PAT.containsMatchIn(lower) -> {
                    val mode = if (turnOff) "off" else parseModerationAction(lower)
                    store.setGroupAntiBadMode(gJid, mode)
                    logs.add("${if (mode == "off") "🛑" else "🛡️"} *$gName* গ্রুপের অ্যান্টি-ব্যাডওয়ার্ড ${if (mode == "off") "বন্ধ" else "চালু ($mode)"} করা হয়েছে।")
                    return true
                }
                GROUP_AI_PAT.containsMatchIn(lower) -> {
                    store.setGroupAiForChat(gJid, turnOn)
                    logs.add("${if (turnOn) "✅" else "🛑"} *$gName* গ্রুপের Group AI ${if (turnOn) "চালু" else "বন্ধ"} করা হয়েছে।")
                    return true
                }
                STRICT_ADMIN_PAT.containsMatchIn(lower) -> {
                    store.setStrictAdminForGroup(gJid, turnOn)
                    logs.add("${if (turnOn) "🛡️" else "🛑"} *$gName* গ্রুপের Strict Admin ${if (turnOn) "চালু" else "বন্ধ"} করা হয়েছে।")
                    return true
                }
            }
        }

        val mentionsNamedGroupOnly = clauseGroup == null &&
            !Regex("""(?:সব\s*গ্রুপ|সকল\s*গ্রুপ|global|all\s*groups)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            Regex("""[A-Za-z0-9\u0980-\u09FF._-]{2,}\s*গ্রুপ(?:ের|ে)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (mentionsNamedGroupOnly &&
            (ANTI_LINK_PAT.containsMatchIn(lower) || ANTI_STICKER_PAT.containsMatchIn(lower) || ANTI_BAD_PAT.containsMatchIn(lower))
        ) {
            logs.add("⚠️ নির্দিষ্ট গ্রুপটি চেনা যায়নি। নম্বর (#1, #2) বা সঠিক নাম বলুন:\n" + buildGroupPickerPrompt(groupSummaries))
            return true
        }

        val s = store.loadSettings()
        return when {
            Regex("""(?:জিরো\s*টোকেন|zero[\s-]?token)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(zeroTokenMode = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "⚡" else "🌐"} জিরো-টোকেন অফলাইন মোড ${if (turnOn) "চালু (০ টোকেন)" else "বন্ধ"} হয়েছে।"); true
            }
            ANTI_LINK_PAT.containsMatchIn(lower) -> {
                val mode = if (turnOff) "off" else parseModerationAction(lower)
                val u = if (mode == "off") s.copy(antiLinkEnabled = false) else s.copy(antiLinkEnabled = true, antiLinkAction = mode)
                store.clearGroupModerationOverrides("antilink")
                store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (mode != "off") "🛡️" else "🛑"} গ্লোবাল অ্যান্টি-লিংক ${if (mode == "off") "বন্ধ" else "চালু ($mode)"} হয়েছে।"); true
            }
            ANTI_STICKER_PAT.containsMatchIn(lower) -> {
                val mode = if (turnOff) "off" else parseModerationAction(lower)
                val u = if (mode == "off") s.copy(antiStickerEnabled = false) else s.copy(antiStickerEnabled = true, antiStickerAction = mode)
                store.clearGroupModerationOverrides("antisticker")
                store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (mode != "off") "🛡️" else "🛑"} গ্লোবাল অ্যান্টি-স্টিকার ${if (mode == "off") "বন্ধ" else "চালু ($mode)"} হয়েছে।"); true
            }
            ANTI_BAD_PAT.containsMatchIn(lower) -> {
                val mode = if (turnOff) "off" else parseModerationAction(lower)
                if (groups.isEmpty()) {
                    logs.add("⚠️ কোনো জয়েন করা গ্রুপ পাওয়া যায়নি।")
                } else {
                    for ((gJid, _) in groups) store.setGroupAntiBadMode(gJid, mode)
                    logs.add("${if (mode != "off") "🛡️" else "🛑"} সব গ্রুপে (${groups.size}টি) অ্যান্টি-ব্যাডওয়ার্ড ${if (mode == "off") "বন্ধ" else "চালু ($mode)"} হয়েছে।")
                }
                true
            }
            Regex("""(?:মাস্টার\s*বট|পুরো\s*বট)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(masterEnabled = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "✅" else "🛑"} মাস্টার বট ${if (turnOn) "চালু" else "বন্ধ"} হয়েছে।"); true
            }
            Regex("""(?:অটোরিপ্লাই|অটো\s*রিপ্লাই|ডিম|\bdm\b)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val u = s.copy(autoReplyEnabled = turnOn); store.saveSettings(u); onSettingsChanged(u)
                logs.add("${if (turnOn) "✅" else "🛑"} প্রাইভেট অটো-রিপ্লাই ${if (turnOn) "চালু" else "বন্ধ"} হয়েছে।"); true
            }
            GROUP_AI_PAT.containsMatchIn(lower) -> {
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

    private fun applyBuiltInOrCustomSetting(
        store: BotConfigStore,
        key: String,
        rawVal: String,
        description: String,
        groups: List<Pair<String, String>>,
        onSettingsChanged: (BotSettings) -> Unit
    ): String {
        val k = key.trim().lowercase().replace("_", "").replace("-", "").replace(" ", "")
        val vTrim = rawVal.trim()
        val vLower = vTrim.lowercase()
        val boolVal = vLower in setOf("true", "on", "1", "yes", "enable", "enabled", "চালু", "অন")
        val cur = store.loadSettings()

        fun saveAndNotify(updated: BotSettings, label: String): String {
            store.saveSettings(updated)
            onSettingsChanged(updated)
            return "⚙️ Setting updated: *$label* -> `$vTrim`"
        }

        return when (k) {
            "masterenabled", "master", "bot" -> saveAndNotify(cur.copy(masterEnabled = boolVal), "masterEnabled")
            "autoreplyenabled", "autoreply" -> saveAndNotify(cur.copy(autoReplyEnabled = boolVal), "autoReplyEnabled")
            "groupaienabled", "groupai" -> saveAndNotify(cur.copy(groupAiEnabled = boolVal), "groupAiEnabled")
            "groupaimode" -> {
                val mapped = when {
                    vLower.contains("mention") -> "mention_only"
                    vLower.contains("active") -> "active_chat"
                    else -> "smart_blend"
                }
                saveAndNotify(cur.copy(groupAiEnabled = true, groupAiMode = mapped), "groupAiMode ($mapped)")
            }
            "storyautoenabled", "storyauto", "story" -> saveAndNotify(cur.copy(storyAutoEnabled = boolVal), "storyAutoEnabled")
            "antilinkenabled", "antilink" -> {
                store.clearGroupModerationOverrides("antilink")
                if (vLower in setOf("delete", "warn", "kick")) {
                    saveAndNotify(cur.copy(antiLinkEnabled = true, antiLinkAction = vLower), "antiLinkAction ($vLower)")
                } else {
                    saveAndNotify(cur.copy(antiLinkEnabled = boolVal), "antiLinkEnabled")
                }
            }
            "antilinkaction" -> {
                val act = if (vLower in setOf("delete", "warn", "kick")) vLower else "delete"
                store.clearGroupModerationOverrides("antilink")
                saveAndNotify(cur.copy(antiLinkEnabled = true, antiLinkAction = act), "antiLinkAction ($act)")
            }
            "antistickerenabled", "antisticker" -> {
                store.clearGroupModerationOverrides("antisticker")
                if (vLower in setOf("delete", "warn", "kick")) {
                    saveAndNotify(cur.copy(antiStickerEnabled = true, antiStickerAction = vLower), "antiStickerAction ($vLower)")
                } else {
                    saveAndNotify(cur.copy(antiStickerEnabled = boolVal), "antiStickerEnabled")
                }
            }
            "antistickeraction" -> {
                val act = if (vLower in setOf("delete", "warn", "kick")) vLower else "delete"
                store.clearGroupModerationOverrides("antisticker")
                saveAndNotify(cur.copy(antiStickerEnabled = true, antiStickerAction = act), "antiStickerAction ($act)")
            }
            "antibad" -> {
                val act = if (vLower in setOf("delete", "warn", "kick", "off")) vLower else if (boolVal) "delete" else "off"
                for ((gJid, _) in groups) store.setGroupAntiBadMode(gJid, act)
                "🛡️ All Groups Anti-Badword -> `$act`"
            }
            "reactionsenabled", "reactions", "react" -> saveAndNotify(cur.copy(reactionsEnabled = boolVal), "reactionsEnabled")
            "humantypingenabled", "humantyping", "typing" -> saveAndNotify(cur.copy(humanTypingEnabled = boolVal), "humanTypingEnabled")
            "ownertakeoverenabled", "ownertakeover", "takeover", "ownerpause" -> {
                if (!boolVal) store.clearAllTakeovers()
                saveAndNotify(cur.copy(ownerTakeoverEnabled = boolVal), "ownerTakeoverEnabled")
            }
            "takeoverpausemin", "takeoverminutes" -> {
                val m = banglaDigitsToAscii(vTrim).filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 1440) ?: 30
                saveAndNotify(cur.copy(ownerTakeoverEnabled = true, takeoverPauseMin = m), "takeoverPauseMin (${m}m)")
            }
            "strictadminmoderation", "strictadmin" -> saveAndNotify(cur.copy(strictAdminModeration = boolVal), "strictAdminModeration")
            "skillsenabled", "skills" -> saveAndNotify(cur.copy(skillsEnabled = boolVal), "skillsEnabled")
            "voicereadenabled", "voiceread" -> saveAndNotify(cur.copy(voiceReadEnabled = boolVal), "voiceReadEnabled")
            "voicereplyenabled", "voicereply" -> saveAndNotify(cur.copy(voiceReplyEnabled = boolVal), "voiceReplyEnabled")
            "zerotokenmode", "zerotoken" -> saveAndNotify(cur.copy(zeroTokenMode = boolVal), "zeroTokenMode")
            "smarthybridagent", "smarthybrid", "hybridagent" -> saveAndNotify(cur.copy(smartHybridAgent = boolVal), "smartHybridAgent")
            "selfchatenabled", "selfchat" -> saveAndNotify(cur.copy(selfChatEnabled = boolVal), "selfChatEnabled")
            "geminikey1enabled", "gemini1" -> saveAndNotify(cur.copy(geminiKey1Enabled = boolVal), "geminiKey1Enabled")
            "geminikey2enabled", "gemini2" -> saveAndNotify(cur.copy(geminiKey2Enabled = boolVal), "geminiKey2Enabled")
            "geminikey3enabled", "gemini3" -> saveAndNotify(cur.copy(geminiKey3Enabled = boolVal), "geminiKey3Enabled")
            "geminikey4enabled", "gemini4" -> saveAndNotify(cur.copy(geminiKey4Enabled = boolVal), "geminiKey4Enabled")
            "openrouterenabled", "openrouter" -> saveAndNotify(cur.copy(openRouterEnabled = boolVal), "openRouterEnabled")
            "ownername" -> saveAndNotify(cur.copy(ownerName = vTrim.ifEmpty { "Sir" }), "ownerName")
            "ownerbio" -> saveAndNotify(cur.copy(ownerBio = vTrim), "ownerBio")
            "ownerboundaries" -> saveAndNotify(cur.copy(ownerBoundaries = vTrim), "ownerBoundaries")
            "strictlogicrules" -> saveAndNotify(cur.copy(strictLogicRules = vTrim), "strictLogicRules")
            "groupcustomrule", "grouprule" -> saveAndNotify(cur.copy(groupCustomRule = vTrim), "groupCustomRule")
            "assistanttone", "tone" -> {
                val mapped = when {
                    vLower.contains("formal") -> "executive_formal"
                    vLower.contains("polite") || vLower.contains("warm") -> "warm_polite"
                    vLower.contains("sharp") || vLower.contains("shut") -> "sharp_shut_down"
                    else -> "witty_flirty"
                }
                saveAndNotify(cur.copy(assistantTone = mapped), "assistantTone ($mapped)")
            }
            "geminimodel", "model" -> {
                saveAndNotify(cur.copy(geminiModel = "auto"), "geminiModel (auto)")
            }
            "dailylimit", "limit" -> {
                val n = banglaDigitsToAscii(vTrim).filter { it.isDigit() }.toIntOrNull()?.coerceIn(5, 2000) ?: cur.dailyLimit
                saveAndNotify(cur.copy(dailyLimit = n), "dailyLimit ($n)")
            }
            "dmcooldownsec", "dmcooldown" -> {
                val n = banglaDigitsToAscii(vTrim).filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 120) ?: cur.dmCooldownSec
                saveAndNotify(cur.copy(dmCooldownSec = n), "dmCooldownSec (${n}s)")
            }
            "groupcooldownsec", "groupcooldown" -> {
                val n = banglaDigitsToAscii(vTrim).filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 300) ?: cur.groupCooldownSec
                saveAndNotify(cur.copy(groupCooldownSec = n), "groupCooldownSec (${n}s)")
            }
            "groupmaxpeople", "grouppeople" -> {
                val n = banglaDigitsToAscii(vTrim).filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 100) ?: cur.groupMaxPeople
                saveAndNotify(cur.copy(groupMaxPeople = n), "groupMaxPeople ($n)")
            }
            "storycooldownmin" -> {
                val n = banglaDigitsToAscii(vTrim).filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 1440) ?: cur.storyCooldownMin
                saveAndNotify(cur.copy(storyCooldownMin = n), "storyCooldownMin (${n}m)")
            }
            "customstturl" -> saveAndNotify(cur.copy(customSttUrl = vTrim), "customSttUrl")
            "githubrepo" -> saveAndNotify(cur.copy(githubRepo = vTrim), "githubRepo")
            "skillrepourl" -> saveAndNotify(cur.copy(skillRepoUrl = vTrim), "skillRepoUrl")
            else -> {
                store.upsertCustomSetting(key.trim(), vTrim, description.trim())
                onSettingsChanged(cur)
                "⚙️ Custom Setting Saved: *${key.trim()}* = `$vTrim`"
            }
        }
    }

    private fun enforceNoFakeStallGuard(
        cleanText: String,
        rawReply: String,
        executedTypes: Set<String>,
        store: BotConfigStore,
        context: android.content.Context?,
        selfHistory: List<ChatTurn>,
        statusLabel: String
    ): String {
        val realActions = executedTypes.filter { it.isNotBlank() && it != "reply_only" }
        val isStallingReply = Regex(
            """(?:জানাচ্ছি|জানাবো|জানাব|চেক\s*(?:করছি|করে\s*(?:দেখছি|বলছি|জানা))|একটু\s*অপেক্ষা|সময়\s*(?:নিচ্ছে|লাগবে|দিন)|প্রক্রিয়াধীন|একটু\s*পরে\s*(?:জানা|বল)|getting\s*back\s*to\s*you|will\s*let\s*you\s*know|checking\s*now|please\s*wait)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(rawReply)
        if (realActions.isNotEmpty() || !isStallingReply) {
            return rawReply
        }

        WhatsAppBotService.appendLog("Anti-Stall Guard intercepted empty promise -> running immediate audit/watch.")
        val lower = cleanText.lowercase()
        val wantsAsyncWatch = Regex(
            """(?:রিপ্লাই\s*দিলে|উত্তর\s*দিলে|মেসেজ\s*দিলে|আসলে\s*(?:জানা|নক)|পাওয়ার\s*পর|পেলে\s*(?:জানা|নক)|পরে\s*আবার\s*চেক|অপেক্ষা\s*করে|নক\s*(?:দিও|করো|দেবে)|follow\s*up|watch|monitor)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lower)

        val audit = resolveChannelAuditWithPronouns(cleanText, selfHistory, store, context)
        val out = StringBuilder()
        if (audit != null) {
            out.append(store.formatContactChannelAuditReportForUser(audit))
        } else {
            val st = store.getDbStats()
            val waOk = try { Wabridge.isConnected() } catch (_: Exception) { false }
            out.appendLine("🔎 *তাৎক্ষণিক সিস্টেম ও ইনবক্স যাচাই (অপেক্ষা না করে লাইভ রিপোর্ট):*")
            out.appendLine("• WhatsApp ব্রিজ: *${if (waOk) "Connected ($statusLabel)" else "Offline ($statusLabel)"}*")
            out.appendLine("• সংরক্ষিত চ্যাট আর্কাইভ: *${st.totalArchiveTurns}* মেসেজ | কন্টাক্ট: *${st.savedContactCount}* | প্রোফাইল: *${st.profileCount}* | ভল্ট: *${st.vaultItemCount}*")
            out.appendLine("• API অবস্থা: ${store.buildCompactApiAlert(store.loadSettings()).lineSequence().firstOrNull().orEmpty()}")
            if (rawReply.isNotBlank()) {
                out.appendLine("\nℹ️ নোট: _${rawReply.take(260)}_")
            }
        }

        if (wantsAsyncWatch) {
            val mins = Regex("""(\d{1,3})\s*(?:মিনিট|min)""", RegexOption.IGNORE_CASE)
                .find(banglaDigitsToAscii(lower))?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 10
            val watchBlock = createTrackedAgentTaskAndReport(
                taskType = "watch_reply",
                title = "",
                rawQuery = cleanText,
                explicitPhone = audit?.inspection?.phoneKey.orEmpty(),
                explicitName = audit?.inspection?.resolvedName.orEmpty(),
                instructionText = cleanText,
                waitMinutes = mins,
                store = store,
                selfHistory = selfHistory
            )
            out.append("\n\n").append(watchBlock)
        }
        return out.toString().trim()
    }

    private fun executeAiActionPlanWithMeta(
        plan: JSONObject,
        rawMessage: String,
        store: BotConfigStore,
        groups: List<Pair<String, String>>,
        contextChatJid: String,
        context: android.content.Context?,
        selfHistory: List<ChatTurn>,
        onSettingsChanged: (BotSettings) -> Unit
    ): Pair<String, Set<String>> {
        val replyText = plan.optString("replyText", "").ifBlank { plan.optString("confirmText", "") }.trim()
        val actions = plan.optJSONArray("actions")
        if (actions == null || actions.length() == 0) {
            return replyText to emptySet()
        }
        val rawLower = rawMessage.lowercase()
        val rawHasDontSave = Regex("""(?:সেভ\s*(?:না\s*করে|করবা\s*না|করবে\s*না|করো\s*না|ছাড়া|ছাড়া)|without\s*sav(?:e|ing)|don'?t\s*save)""", RegexOption.IGNORE_CASE).containsMatchIn(rawLower)
        val rawHasDontSend = Regex("""(?:মেসেজ\s*(?:না|পাঠাবা\s*না|পাঠাও\s*না)|এসএমএস\s*(?:না|পাঠাবা\s*না|পাঠাও\s*না)|don'?t\s*(?:send|message|sms))""", RegexOption.IGNORE_CASE).containsMatchIn(rawLower)
        val rawHasDeleteVerb = Regex("""(?:ডিলিট|ডিলেট|রিমুভ|মুছে\s*ফেল|মুছে\s*দাও|\bdelete\b|\bremove\b)""", RegexOption.IGNORE_CASE).containsMatchIn(rawLower)
        val rawHasExplicitSend = Regex("""(?:পাঠাও|পাঠিয়ে\s*দাও|পাঠিয়ে\s*দাও|মেসেজ\s*(?:দাও|পাঠাও)|এসএমএস\s*(?:দাও|পাঠাও)|নক\s*দাও|নক\s*দে|\bsend\b|\bdm\b|\bknock\b)""", RegexOption.IGNORE_CASE).containsMatchIn(rawLower)
        val rawIsReadOnlyList = isSystemReadOrListClause(rawLower) || (isHistoryOrQuestionRequest(rawMessage, rawLower) && !rawHasExplicitSend)

        val results = mutableListOf<String>()
        val executedTypes = LinkedHashSet<String>()
        val settings = store.loadSettings()
        val geminiKeys = store.getGeminiKeys()
        var lastTargetJid = ""
        var lastTargetName = ""

        for (i in 0 until actions.length()) {
            val a = actions.optJSONObject(i) ?: continue
            val type = a.optString("type", "").lowercase().trim()
            if (type.isNotBlank()) executedTypes.add(type)
            val phone = normalizePhoneDigits(a.optString("phone", ""))
            val name = a.optString("name", "").trim()
            val style = a.optString("style", "").trim()
            val honorific = a.optString("honorific", "").trim()
            val nickname = a.optString("nickname", "").trim()
            val rule = a.optString("rule", "").trim()
            val starter = a.optString("starter", "").trim()
            val msg = a.optString("message", "").trim()

            when (type) {
                "audit_contact_channels" -> {
                    val queryStr = phone.ifBlank { name }.ifBlank { a.optString("query", "").trim() }.ifBlank { rawMessage }
                    val audit = store.auditAllContactCommunicationChannels(queryStr, context)
                        ?: resolveChannelAuditWithPronouns(rawMessage, selfHistory, store, context)
                    if (audit != null) {
                        WhatsAppBotService.appendLog("Gateway Channel Audit: ${audit.inspection.resolvedName} (ok=${audit.availableChannels.size}, blockers=${audit.blockers.size})")
                        results.add(store.formatContactChannelAuditReportForUser(audit))
                    } else {
                        results.add("⚠️ কোন কন্টাক্ট বা নাম্বারের যোগাযোগ প্রসেস ও ইনবক্স অডিট করতে চান, তা স্পষ্টভাবে লিখুন (যেমন: *017XXXXXXXX-এর সব প্রসেস ইনবক্সে চেক দিয়ে জানাও*)।")
                    }
                }
                "create_agent_task" -> {
                    val tType = a.optString("taskType", "watch_reply").trim()
                    val waitMin = a.optInt("waitMinutes", 10).takeIf { it > 0 } ?: 10
                    val goal = a.optString("instruction", "").trim().ifBlank { a.optString("title", "").trim() }.ifBlank { rawMessage }
                    val report = createTrackedAgentTaskAndReport(
                        taskType = tType,
                        title = a.optString("title", "").trim(),
                        rawQuery = rawMessage,
                        explicitPhone = phone,
                        explicitName = name,
                        instructionText = goal,
                        waitMinutes = waitMin,
                        store = store,
                        selfHistory = selfHistory
                    )
                    results.add(report)
                }
                "list_agent_tasks" -> {
                    results.add(formatAgentTasksListReport(store))
                }
                "cancel_agent_task" -> {
                    val q = a.optString("id", "").ifBlank { a.optString("query", "") }.ifBlank { name }.ifBlank { phone }
                    val cancelled = store.cancelAgentTask(q)
                    results.add(if (cancelled > 0) "🚫 *$cancelled* টি ব্যাকগ্রাউন্ড এজেন্ট টাস্ক বাতিল করা হয়েছে।" else "⚠️ কোনো চলমান এজেন্ট টাস্ক পাওয়া যায়নি।")
                }
                "inspect_contact_history" -> {
                    val queryStr = phone.ifBlank { name }.ifBlank { a.optString("query", "").trim() }.ifBlank { rawMessage }
                    val insp = store.inspectContactHistoryAndRelationship(queryStr, 35)
                    if (insp != null) {
                        WhatsAppBotService.appendLog("Gateway Inspect: ${insp.resolvedName} (+${insp.phoneKey}, turns=${insp.turns.size})")
                        if (replyText.isBlank()) {
                            results.add(formatContactInspectionReportForUser(insp, store))
                        }
                    } else if (replyText.isBlank()) {
                        results.add("⚠️ এই নাম্বার বা নামের কোনো চ্যাট হিস্ট্রি বা প্রোফাইল এখনো SQLite ডাটাবেসে পাওয়া যায়নি।")
                    }
                }
                "list_skills" -> {
                    results.add(buildSkillsReport(store))
                }
                "list_contacts" -> {
                    results.add(buildContactsReport(store, context))
                }
                "list_logs" -> {
                    results.add(buildSystemLogsReport())
                }
                "check_permissions" -> {
                    results.add(buildPermissionsReport(context))
                }
                "list_profiles" -> {
                    val profs = store.getAllContactProfiles(25)
                    if (profs.isEmpty()) {
                        results.add("🧠 এখনো কোনো কন্টাক্টের অ্যালগরিদম প্রোফাইল তৈরি হয়নি।")
                    } else {
                        results.add(buildString {
                            appendLine("🧠 *Classified Contact Profiles (${profs.size}):*")
                            profs.forEachIndexed { idx, p ->
                                appendLine("${idx + 1}. *${p.contactName}* (+${p.phoneKey}) -> *${store.describeRelationshipCategoryBn(p.category)}* | সম্বোধন: *${p.honorific}* (${p.msgCount} msgs)")
                            }
                        }.trim())
                    }
                }
                "list_groups" -> {
                    val gList = fetchJoinedGroupsWithCount()
                    if (gList.isEmpty()) {
                        results.add("⚠️ কোনো জয়েন করা গ্রুপ পাওয়া যায়নি।")
                    } else {
                        results.add(buildString {
                            appendLine("👥 *Joined WhatsApp Groups (${gList.size}):*")
                            gList.forEachIndexed { idx, (_, gName, cnt) -> appendLine("${idx + 1}. *$gName* ($cnt members) -> *#${idx + 1}*") }
                        }.trim())
                    }
                }
                "group_member_action" -> {
                    val subAction = a.optString("subAction", "").lowercase().trim()
                    val gTarget = a.optString("groupTarget", "").trim()
                    val matched = when {
                        gTarget.isNotBlank() -> resolveTargetGroup(gTarget, groups) ?: groups.firstOrNull { it.first == gTarget }
                        contextChatJid.endsWith("@g.us") -> groups.firstOrNull { it.first == contextChatJid } ?: (contextChatJid to contextChatJid.substringBefore('@'))
                        else -> null
                    }
                    if (matched == null) {
                        results.add("⚠️ কোন গ্রুপে এই কাজটি করতে চান তার নাম বা #নম্বর উল্লেখ করুন।")
                    } else if (!Wabridge.isConnected()) {
                        results.add("⚠️ WhatsApp কানেক্টেড নেই—গ্রুপ অ্যাকশন চালানো যায়নি।")
                    } else {
                        val (gJid, gName) = matched
                        val rawTargetPhone = phone.ifBlank { store.findContactByNameOrPhone(name)?.phoneKey.orEmpty() }
                        val targetPhone = normalizePhoneDigits(rawTargetPhone).ifBlank { rawTargetPhone.filter { it.isDigit() } }
                        val memberJid = if (targetPhone.isNotBlank()) "${targetPhone}@s.whatsapp.net" else ""
                        try {
                            when (subAction) {
                                "add" -> {
                                    if (memberJid.isBlank()) results.add("⚠️ *$gName* গ্রুপে অ্যাড করার জন্য সঠিক ফোন নাম্বার দিন।")
                                    else { Wabridge.addGroupMember(gJid, memberJid); results.add("✅ *+$targetPhone*-কে *$gName* গ্রুপে অ্যাড করা হয়েছে।") }
                                }
                                "kick", "remove" -> {
                                    if (memberJid.isBlank()) results.add("⚠️ *$gName* গ্রুপ থেকে রিমুভ করার জন্য সঠিক ফোন নাম্বার দিন।")
                                    else { Wabridge.kickGroupMember(gJid, memberJid); results.add("🗑️ *+$targetPhone*-কে *$gName* গ্রুপ থেকে রিমুভ করা হয়েছে।") }
                                }
                                "close", "mute" -> {
                                    Wabridge.setGroupAnnounce(gJid, true); results.add("🔒 *$gName* গ্রুপ ক্লোজ করা হয়েছে (শুধু অ্যাডমিন মেসেজ দেবে)।")
                                }
                                "open", "unmute" -> {
                                    Wabridge.setGroupAnnounce(gJid, false); results.add("🔓 *$gName* গ্রুপ ওপেন করা হয়েছে (সব মেম্বার মেসেজ দেবে)।")
                                }
                                "lock" -> {
                                    Wabridge.setGroupLocked(gJid, true); results.add("🔐 *$gName* গ্রুপের তথ্য লক করা হয়েছে।")
                                }
                                "unlock" -> {
                                    Wabridge.setGroupLocked(gJid, false); results.add("🔓 *$gName* গ্রুপের তথ্য আনলক করা হয়েছে।")
                                }
                            }
                            WhatsAppBotService.appendLog("Gateway Group Action ($subAction) on $gName")
                        } catch (e: Exception) {
                            results.add("⚠️ *$gName* গ্রুপে অ্যাকশন ব্যর্থ (বট অ্যাডমিন কিনা দেখুন): ${e.message}")
                        }
                    }
                }
                "update_setting" -> {
                    val key = a.optString("key", "").trim()
                    val value = a.optString("value", "").trim()
                    val desc = a.optString("description", "").trim()
                    if (key.isNotBlank()) {
                        WhatsAppBotService.appendLog("AI Setting Update: $key=$value")
                        results.add(applyBuiltInOrCustomSetting(store, key, value, desc, groups, onSettingsChanged))
                    }
                }
                "save_instruction" -> {
                    val rawScope = a.optString("scope", "global").trim()
                    val title = a.optString("title", "Custom Rule").trim().ifBlank { "Custom Rule" }
                    val instrText = a.optString("instruction", "").trim()
                        .ifBlank { rule }
                        .ifBlank { msg }
                    val cat = a.optString("category", "behavior").trim().ifBlank { "behavior" }
                    if (instrText.isNotBlank()) {
                        val (scopeKey, scopeLabel) = when {
                            rawScope.isBlank() || rawScope.equals("global", true) || rawScope.equals("all", true) -> "GLOBAL" to "Global"
                            else -> {
                                val grp = resolveTargetGroup(rawScope, groups)
                                if (grp != null) {
                                    grp.first to "Group: ${grp.second}"
                                } else {
                                    val pDigits = normalizePhoneDigits(rawScope)
                                    val cMatch = store.findContactByNameOrPhone(rawScope)
                                    when {
                                        cMatch != null -> cMatch.jid to "Contact: ${cMatch.name}"
                                        pDigits.isNotBlank() -> BotConfigStore.resolveCanonicalJidSafe("$pDigits@s.whatsapp.net") to "+$pDigits"
                                        else -> rawScope to rawScope
                                    }
                                }
                            }
                        }
                        val id = store.upsertAgentInstruction(
                            scopeKey = scopeKey,
                            scopeLabel = scopeLabel,
                            title = title,
                            instructionText = instrText,
                            category = cat,
                            enabled = true
                        )
                        onSettingsChanged(store.loadSettings())
                        results.add("📜 Custom Instruction Saved (#$id · *$scopeLabel* — $title): \"$instrText\"")
                    }
                }
                "delete_instruction" -> {
                    val q = a.optString("id", "").ifBlank { a.optString("query", "") }.trim().removePrefix("#")
                    if (q.isNotBlank()) {
                        val c = store.deleteAgentInstruction(q)
                        onSettingsChanged(store.loadSettings())
                        results.add(if (c > 0) "🗑️ Removed *$c* custom instruction(s) matching \"$q\"." else "⚠️ No instruction found for \"$q\".")
                    }
                }
                "toggle_instruction" -> {
                    val q = a.optString("id", "").ifBlank { a.optString("query", "") }.trim().removePrefix("#")
                    val en = a.optBoolean("enabled", true)
                    if (q.isNotBlank()) {
                        val c = store.setAgentInstructionEnabled(q, en)
                        onSettingsChanged(store.loadSettings())
                        results.add(if (c > 0) "${if (en) "✅" else "⏸️"} Instruction \"$q\" -> *${if (en) "ON" else "OFF"}*" else "⚠️ No instruction found for \"$q\".")
                    }
                }
                "schedule_message" -> {
                    val gTarget = a.optString("groupTarget", "").trim()
                    val matchedGrp = if (gTarget.isNotBlank()) resolveTargetGroup(gTarget, groups) else null
                    val savedMatch = if (matchedGrp == null && phone.isBlank() && name.isNotBlank()) store.findContactByNameOrPhone(name) else null
                    val rawJid = when {
                        matchedGrp != null -> matchedGrp.first
                        phone.isNotBlank() -> "$phone@s.whatsapp.net"
                        savedMatch != null -> savedMatch.jid
                        else -> lastTargetJid
                    }
                    val targetJid = if (matchedGrp != null) matchedGrp.first else BotConfigStore.resolveCanonicalJidSafe(rawJid)
                    val targetLabel = when {
                        matchedGrp != null -> matchedGrp.second
                        name.isNotBlank() -> name
                        savedMatch != null -> savedMatch.name
                        phone.isNotBlank() -> "+$phone"
                        else -> lastTargetName
                    }
                    val delayMins = a.optInt("delayMinutes", 0)
                    val rawTime = a.optString("scheduleTime", "").trim()
                    val nowMs = System.currentTimeMillis()
                    val scheduledMs = when {
                        delayMins > 0 -> nowMs + delayMins * 60_000L
                        rawTime.isNotBlank() -> BotConfigStore.parseScheduleTimeMs(rawTime, nowMs)
                        else -> null
                    }
                    val aiPrompt = a.optString("aiPrompt", "").trim()
                    val recurrence = if (a.optString("recurrence", "once").equals("daily", true)) "daily" else "once"
                    if (targetJid.isBlank()) {
                        results.add("⚠️ শিডিউল করার জন্য সঠিক কন্টাক্ট নাম, ফোন নাম্বার বা গ্রুপ পাওয়া যায়নি।")
                    } else if (scheduledMs == null) {
                        results.add("⚠️ *$targetLabel*-এর জন্য শিডিউলের সময়টি পরিষ্কারভাবে বোঝা যায়নি।")
                    } else if (msg.isBlank() && aiPrompt.isBlank()) {
                        results.add("⚠️ *$targetLabel*-কে শিডিউলে কী মেসেজ পাঠানো হবে তা পাওয়া যায়নি।")
                    } else {
                        val taskId = store.insertScheduledTask(
                            targetJid = targetJid,
                            targetName = targetLabel,
                            messageText = msg,
                            aiPrompt = aiPrompt,
                            recurrence = recurrence,
                            scheduledAtMs = scheduledMs
                        )
                        context?.let { WhatsAppBotService.scheduleNextTaskAlarm(it) }
                        onSettingsChanged(store.loadSettings())
                        results.add("⏰ Scheduled (#$taskId) -> *$targetLabel* at *${BotConfigStore.formatBdTime(scheduledMs)}* [$recurrence]")
                    }
                }
                "cancel_schedule" -> {
                    val q = a.optString("id", "").ifBlank { a.optString("query", "") }.trim().removePrefix("#")
                    if (q.isNotBlank()) {
                        val c = store.cancelScheduledTask(q)
                        context?.let { WhatsAppBotService.scheduleNextTaskAlarm(it) }
                        onSettingsChanged(store.loadSettings())
                        results.add(if (c > 0) "🚫 Cancelled *$c* scheduled task(s) matching \"$q\"." else "⚠️ কোনো ম্যাচিং পেন্ডিং শিডিউল পাওয়া যায়নি।")
                    }
                }
                "save_vault_note" -> {
                    val title = a.optString("title", "Owner Note").trim().ifBlank { "Owner Note" }
                    val content = a.optString("content", "").trim().ifBlank { msg }
                    val tags = a.optString("tags", "self_chat,note").trim()
                    if (content.isNotBlank()) {
                        val id = store.insertVaultItem(
                            VaultItemRecord(
                                id = 0L,
                                chatJid = "SELF_COPILOT",
                                senderName = settings.ownerName,
                                itemType = "text",
                                originalName = title,
                                vaultPath = "",
                                mimeType = "text/plain",
                                summaryText = tags.ifBlank { title },
                                extractedText = content,
                                isSelfChat = true,
                                createdAtMs = System.currentTimeMillis()
                            )
                        )
                        onSettingsChanged(store.loadSettings())
                        results.add("🗄️ Saved to Vault (#$id): *$title*")
                    }
                }
                "save_contact" -> {
                    if (rawHasDontSave || rawIsReadOnlyList || rawHasDeleteVerb) {
                        WhatsAppBotService.appendLog("AI Action Guard blocked save_contact for: ${rawMessage.take(50)}")
                        continue
                    }
                    val key = phone.ifBlank { name }
                    if (key.isNotBlank()) {
                        val saveRes = store.saveContactEverywhere(key, name)
                        val saved = saveRes.savedContact
                        if (saved != null) {
                            lastTargetJid = saved.jid
                            lastTargetName = saved.name
                            val devNote = when {
                                saveRes.deviceSaved -> " (ফোনের কন্টাক্ট বুকেও সেভ হয়েছে ✅)"
                                !saveRes.hasDeviceWritePerm -> " (অ্যাপ DB-তে সেভ হয়েছে; ফোনের কন্টাক্ট বুকের জন্য *Allow Contacts* দিন)"
                                else -> ""
                            }
                            results.add("✅ কন্টাক্ট সেভ: *${saved.name}* (+${saved.phoneKey})$devNote")
                        }
                    }
                }
                "delete_contact" -> {
                    val queryKey = phone.ifBlank { name }.ifBlank { a.optString("query", "").trim() }.ifBlank { lastTargetName }
                    if (queryKey.isNotBlank()) {
                        val delRes = store.deleteContactEverywhere(queryKey)
                        val note = if (delRes.hasDeviceWritePerm) {
                            "ফোনের কন্টাক্ট বুক: *${delRes.deviceDeletedCount}*টি ডিলিট"
                        } else {
                            "ফোনের কন্টাক্ট বুক থেকে ডিলিট করতে *Allow Contacts* দিন"
                        }
                        results.add("🗑️ কন্টাক্ট ডিলিট ($queryKey): অ্যাপ DB *${delRes.botDeletedCount}* রেকর্ড মুছেছে | $note")
                    }
                }
                "send_dm" -> {
                    if (rawHasDontSend || rawIsReadOnlyList || (rawHasDeleteVerb && !rawHasExplicitSend)) {
                        WhatsAppBotService.appendLog("AI Action Guard blocked send_dm for: ${rawMessage.take(50)}")
                        continue
                    }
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
                        if (style.isNotBlank() || rule.isNotBlank()) {
                            store.upsertContactPolicy(jid, targetLabel, style.ifBlank { "normal" }, rule)
                        }
                        if (!Wabridge.isConnected()) {
                            results.add("⚠️ WhatsApp কানেক্টেড নেই—*$targetLabel*-কে মেসেজ পাঠানো যায়নি।")
                            continue
                        }
                        val prof = store.getContactProfile(jid, phone)
                        val directives = store.buildDynamicAgentDirectivesForChat(jid, phone)
                        val outMsg = msg.ifBlank {
                            AiBrainEngine.generateStarterMessage(
                                settings = settings,
                                geminiKeys = geminiKeys,
                                targetName = targetLabel,
                                instructionText = rule.ifBlank { msg },
                                desiredStyle = style,
                                starterHint = starter,
                                honorific = honorific.ifBlank { prof?.honorific.orEmpty() },
                                customNickname = nickname.ifBlank { prof?.customNickname.orEmpty() },
                                dynamicDirectives = directives,
                                store = store
                            )
                        }
                        if (outMsg.isBlank()) {
                            results.add("⚠️ *$targetLabel*-কে পাঠানো যায়নি—AI API বন্ধ বা ব্যর্থ (বট নিজে কোনো মেসেজ পাঠায় না)।\n${store.buildCompactApiAlert(settings)}")
                        } else {
                            try {
                                Wabridge.sendPresence(jid, true)
                                Thread.sleep(550L)
                                Wabridge.sendText(jid, outMsg, "", "", "", "")
                                Wabridge.sendPresence(jid, false)
                                store.appendOwnerTurn(jid, outMsg)
                                store.incrementDailyReplyCount()
                                WhatsAppBotService.appendLog("AI Co-Pilot DM Sent -> $targetLabel")
                                results.add("📩 *$targetLabel*-কে পাঠানো হয়েছে: \"$outMsg\"")
                            } catch (e: Exception) {
                                results.add("⚠️ মেসেজ পাঠানো যায়নি: ${e.message}")
                            }
                        }
                    }
                }
                "reply_story" -> {
                    val stories = store.getRecentStories(30, 48)
                    val storyMsgId = a.optString("msgId", "").trim()
                    val matchedStory = when {
                        storyMsgId.isNotBlank() -> stories.firstOrNull { it.msgId == storyMsgId }
                        name.isNotBlank() -> findStoryByQuery(name, stories)
                        phone.isNotBlank() -> findStoryByQuery(phone, stories)
                        else -> stories.maxByOrNull { it.beautyScore }
                    }
                    if (matchedStory == null) {
                        results.add("⚠️ এই নামে/আইডিতে কোনো সাম্প্রতিক স্ট্যাটাস/স্টোরি পাওয়া যায়নি।")
                    } else {
                        val outReply = msg.ifBlank { matchedStory.suggestedReply }.trim()
                        if (outReply.isBlank()) {
                            results.add("⚠️ *${matchedStory.senderName}*-এর স্ট্যাটাসে পাঠানোর মতো AI সাজেস্টেড রিপ্লাই নেই। সরাসরি রিপ্লাই টেক্সট লিখুন অথবা AI API চালু রাখুন।")
                        } else {
                            results.add(sendStoryReplyAction(matchedStory, outReply, store))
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
                            AiBrainEngine.generateStarterMessage(settings, geminiKeys, rName, rule, style, starter, dynamicDirectives = store.buildDynamicAgentDirectivesForChat(jid, ""), store = store)
                        }
                        if (outMsg.isBlank()) continue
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
                    if (sent == 0) {
                        results.add("⚠️ কাউকেই নক করা যায়নি—AI API বন্ধ/ব্যর্থ (বট নিজে কোনো টেক্সট পাঠায় না)।\n${store.buildCompactApiAlert(settings)}")
                    } else {
                        results.add("✅ মোট *$sent* জনকে নক করা হয়েছে।")
                    }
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
                    val resolvedGrp = resolveTargetGroup(gTarget, groups)?.first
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
                    val resolvedGrp = resolveTargetGroup(gTarget, groups)?.first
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
                "toggle_group_feature" -> {
                    val gTarget = a.optString("groupTarget", "").trim()
                    val feat = a.optString("feature", "").lowercase().trim()
                    val on = a.optBoolean("enabled", true)
                    val value = a.optString("value", if (on) "delete" else "off").ifBlank { if (on) "delete" else "off" }
                    val matched = when {
                        gTarget.isNotBlank() && !gTarget.equals("ALL", true) -> resolveTargetGroup(gTarget, groups)
                            ?: groups.firstOrNull { it.first == gTarget }
                        contextChatJid.endsWith("@g.us") -> groups.firstOrNull { it.first == contextChatJid }
                            ?: (contextChatJid to contextChatJid.substringBefore('@'))
                        else -> null
                    }
                    if (matched == null) {
                        results.add("⚠️ নির্দিষ্ট গ্রুপের নাম বা #নম্বর স্পষ্ট না হওয়ায় কোনো গ্রুপ বদলানো হয়নি।")
                    } else {
                        val (gJid, gName) = matched
                        val mode = if (!on || value.equals("off", true)) "off" else value.lowercase()
                        when (feat) {
                            "antilink" -> {
                                store.setGroupAntilinkMode(gJid, mode)
                                results.add("${if (mode == "off") "🛑" else "🛡️"} *$gName* গ্রুপের Anti-Link -> *$mode*")
                            }
                            "antisticker" -> {
                                store.setGroupAntiStickerMode(gJid, mode)
                                results.add("${if (mode == "off") "🛑" else "🛡️"} *$gName* গ্রুপের Anti-Sticker -> *$mode*")
                            }
                            "antibad" -> {
                                store.setGroupAntiBadMode(gJid, mode)
                                results.add("${if (mode == "off") "🛑" else "🛡️"} *$gName* গ্রুপের Anti-Badword -> *$mode*")
                            }
                            "groupai" -> {
                                store.setGroupAiForChat(gJid, on)
                                results.add("${if (on) "✅" else "🛑"} *$gName* গ্রুপের Group AI -> *${if (on) "ON" else "OFF"}*")
                            }
                            "strictadmin" -> {
                                store.setStrictAdminForGroup(gJid, on)
                                results.add("${if (on) "🛡️" else "🛑"} *$gName* গ্রুপের Strict Admin -> *${if (on) "ON" else "OFF"}*")
                            }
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
                    val u = settings.copy(geminiModel = "auto")
                    store.saveSettings(u); onSettingsChanged(u)
                    results.add("🧠 কাস্টম মডেল লক রিমুভ করা হয়েছে — সব অ্যাভেইলেবল মডেল অটো মোডে চলবে।")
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
                        "voicereply" -> cur.copy(voiceReplyEnabled = on)
                        "zerotoken" -> cur.copy(zeroTokenMode = on)
                        "smarthybrid" -> cur.copy(smartHybridAgent = on)
                        else -> cur
                    }
                    store.saveSettings(updated); onSettingsChanged(updated)
                    results.add("✅ $feat -> ${if (on) "ON" else "OFF"}")
                }
                "reply_only" -> {
                    if (replyText.isNotBlank()) results.add(replyText)
                }
            }
        }
        val joined = results.distinct().joinToString("\n")
        val finalOut = when {
            joined.isNotBlank() && replyText.isNotBlank() && !joined.contains(replyText.take(40)) -> "$joined\n\n$replyText"
            joined.isNotBlank() -> joined
            else -> replyText
        }
        return finalOut to executedTypes
    }

    private fun buildGroupPickerPrompt(groupSummaries: List<Triple<String, String, Int>>): String {
        if (groupSummaries.isEmpty()) {
            return "⚠️ কোন গ্রুপে পরিবর্তন করতে চান? এখনো কোনো জয়েন করা গ্রুপ লোড হয়নি (WhatsApp Connected আছে কিনা দেখুন)।"
        }
        return buildString {
            appendLine("🤔 কোন নির্দিষ্ট গ্রুপে পরিবর্তন করতে চান? নিচের লিস্ট থেকে *গ্রুপের নাম* বা *#নম্বর* বলুন:")
            groupSummaries.take(15).forEachIndexed { idx, (_, name, count) ->
                appendLine("  #${idx + 1} *$name* ($count জন)")
            }
            append("উদাহরণ: _#1 গ্রুপের এন্ট্রি লিংক অফ করো_ অথবা _${groupSummaries.first().second} এর এন্ট্রি লিংক বন্ধ করো_")
        }
    }

    private fun findStoryByQuery(query: String, stories: List<StoryFeedRecord>): StoryFeedRecord? {
        if (stories.isEmpty()) return null
        val ascii = banglaDigitsToAscii(query).lowercase()
        val idxM = Regex("""(?:#|নম্বর\s*|story\s*#?)(\d{1,2})\b|(\d{1,2})\s*(?:নং|নম্বর)""", RegexOption.IGNORE_CASE).find(ascii)
        if (idxM != null) {
            val idx = idxM.groupValues[1].ifBlank { idxM.groupValues[2] }.toIntOrNull()?.minus(1) ?: -1
            if (idx in stories.indices) return stories[idx]
        }
        if (Regex("""(?:প্রথম|১ম|first)""", RegexOption.IGNORE_CASE).containsMatchIn(ascii)) return stories.firstOrNull()
        if (Regex("""(?:দ্বিতীয়|২য়|second)""", RegexOption.IGNORE_CASE).containsMatchIn(ascii) && stories.size >= 2) return stories[1]
        if (Regex("""(?:সেরা|বেস্ট|সুন্দর|top|best|nicest)""", RegexOption.IGNORE_CASE).containsMatchIn(ascii)) {
            return stories.maxByOrNull { it.beautyScore }
        }
        val phone = extractPhones(query).firstOrNull()
        if (phone != null) {
            stories.firstOrNull {
                BotConfigStore.normalizePhoneKey(it.senderJid) == BotConfigStore.normalizePhoneKey(phone)
            }?.let { return it }
        }
        val clean = ascii.replace(Regex("""[^\p{L}\p{N}\s]"""), " ").trim()
        stories.firstOrNull { s ->
            val sn = s.senderName.lowercase()
            sn.isNotBlank() && (clean.contains(sn) || sn.contains(clean))
        }?.let { return it }

        val words = clean.split(Regex("""\s+"""))
            .map { it.replace(Regex("""(?:ের|কে|র|তে|য়ে|য়ে)$"""), "").trim() }
            .filter { it.length >= 2 && it !in NON_NAME_STOPWORDS }
        for (w in words) {
            val wSkel = BotConfigStore.banglaToPhoneticSkeleton(w)
            if (wSkel.length < 2) continue
            stories.firstOrNull { s ->
                val sSkel = BotConfigStore.banglaToPhoneticSkeleton(s.senderName)
                sSkel.isNotEmpty() && (sSkel == wSkel || sSkel.contains(wSkel) || (sSkel.length >= 3 && wSkel.contains(sSkel)))
            }?.let { return it }
        }
        return null
    }

    private fun sendStoryReplyAction(story: StoryFeedRecord, replyText: String, store: BotConfigStore): String {
        if (!Wabridge.isConnected()) {
            return "⚠️ WhatsApp কানেক্টেড নেই—*${story.senderName}*-এর স্টোরিতে রিপ্লাই পাঠানো যায়নি।"
        }
        val targetJid = story.senderJid
        val participantJid = story.rawSenderJid.ifBlank { story.senderJid }
        val quoteLabel = story.caption.ifBlank { story.summaryText }.take(120)
        return try {
            try { Wabridge.markRead("status@broadcast", participantJid, story.msgId) } catch (_: Exception) {}
            Wabridge.sendStoryReply(targetJid, participantJid, story.msgId, quoteLabel, replyText)
            store.markStoryReplied(story.msgId, replyText, story.reactedEmoji)
            store.appendOwnerTurn(targetJid, replyText)
            store.incrementDailyReplyCount()
            "📩 *${story.senderName}*-এর স্ট্যাটাস/স্টোরিতে রিপ্লাই পাঠানো হয়েছে:\n\"$replyText\""
        } catch (e: Exception) {
            "⚠️ স্টোরি রিপ্লাই পাঠানো যায়নি: ${e.message}"
        }
    }

    private fun tryHandleStoryInspectOrReply(
        cleanText: String,
        lower: String,
        store: BotConfigStore,
        settings: BotSettings
    ): String? {
        val mentionsStory = Regex("""(?:stories|story|স্টোরি|স্ট্যাটাস|status\s*list|স্টোরি\s*লিস্ট)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        if (!mentionsStory) return null
        // Let Section 8/10/toggle handle "story on/off/চালু/বন্ধ" unless it asks about content or replying
        val isAutoToggleOnly = Regex("""^(?:story|status\s*auto|স্টোরি)\s*(?:on|off|enable|disable|অন|অফ|চালু|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower)
        if (isAutoToggleOnly) return null
        // Let Section 3 handle bare "স্ট্যাটাস" / "bot status"
        if (Regex("""^(?:status|স্ট্যাটাস)$""", RegexOption.IGNORE_CASE).matches(lower)) return null

        val stories = store.getRecentStories(20, 36)
        val wantsReplySend = Regex("""(?:রিপ্লাই\s*দাও|রিপ্লাই\s*কর|পাঠাও|পাঠিয়ে\s*দাও|পাঠিয়ে\s*দাও|লিখে\s*দাও|reply\s*(?:to|with)|send\s*reply)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) &&
            !Regex("""(?:কী\s*রিপ্লাই|কি\s*রিপ্লাই|কোন\s*রিপ্লাই|রিপ্লাই\s*দেওয়া\s*যায়|রিপ্লাই\s*দিবো|সুন্দর\s*রিপ্লাই)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)

        if (wantsReplySend) {
            if (stories.isEmpty()) {
                return "📭 গত ৩৬ ঘণ্টায় কোনো WhatsApp স্ট্যাটাস/স্টোরি এখনো সংরক্ষিত হয়নি। কেউ স্ট্যাটাস দিলে সাথে সাথেই সেভ হবে।"
            }
            val target = findStoryByQuery(cleanText, stories)
                ?: if (stories.size == 1) stories.first() else null
            if (target == null) {
                return "🤔 কার স্ট্যাটাসে রিপ্লাই পাঠাবো? নম্বর (#1, #2) অথবা নাম লিখুন।\n\n" + formatStoriesDigest(stories, settings)
            }
            val quoted = Regex("""["“'`](.{1,180}?)["”'`]""").find(cleanText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val stripped = quoted.ifBlank {
                cleanText
                    .replace(Regex("""(?:স্টোরিতে|স্ট্যাটাসে|story|status|রিপ্লাই\s*দাও|রিপ্লাই\s*কর|রিপ্লাই|পাঠাও|পাঠিয়ে\s*দাও|পাঠিয়ে\s*দাও|লিখে\s*দাও|প্রথম|দ্বিতীয়|সেরা|সুন্দর|নম্বর|নং|#\d+|\d+)""", RegexOption.IGNORE_CASE), " ")
                    .replace(target.senderName, " ", ignoreCase = true)
                    .replace(Regex("""(?:ের|কে|এ|তে)\b"""), " ")
                    .replace(Regex("""\s{2,}"""), " ")
                    .trim(' ', ':', '-', ',', '।', '.')
            }
            val finalReply = if (stripped.length >= 2) stripped else target.suggestedReply.trim()
            if (finalReply.isBlank()) {
                return "⚠️ *${target.senderName}*-এর স্ট্যাটাসে পাঠানোর মতো AI সাজেস্টেড রিপ্লাই নেই। সরাসরি রিপ্লাই টেক্সট লিখে পাঠান (যেমন: _#1 স্টোরিতে \"দারুণ ছবি\" রিপ্লাই দাও_)।"
            }
            return sendStoryReplyAction(target, finalReply, store)
        }

        val isStoryInspectQuery = Regex(
            """^(?:stories|story\s*list|স্টোরি|স্টোরি\s*লিস্ট|স্টোরি\s*দেখাও|স্ট্যাটাস\s*লিস্ট)$""",
            RegexOption.IGNORE_CASE
        ).matches(lower) || Regex(
            """(?:কার\s*কার|কার\s*স্ট্যাটাস|কার\s*স্টোরি|কোন\s*স্ট্যাটাস|কোন\s*স্টোরি|সেরা\s*স্ট্যাটাস|সেরা\s*স্টোরি|সবচেয়ে\s*সুন্দর|সবচেয়ে\s*সুন্দর|কেমন\s*স্ট্যাটাস|কী\s*রিপ্লাই|কি\s*রিপ্লাই|রিপ্লাই\s*দেওয়া\s*যায়|স্ট্যাটাস\s*দিছে|স্টোরি\s*দিছে|দেখাও|বলো|list)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lower)

        if (isStoryInspectQuery) {
            return formatStoriesDigest(stories, settings)
        }
        return null
    }

    private fun formatStoriesDigest(stories: List<StoryFeedRecord>, settings: BotSettings): String {
        if (stories.isEmpty()) {
            return "📭 এখনো কোনো WhatsApp স্ট্যাটাস/স্টোরি পড়া হয়নি (গত ৩৬ ঘণ্টায় ০টি)।\n" +
                "• স্টোরি অটো সেভ ও রিডিং সার্বক্ষণিক চালু আছে—ফোনে কারো নতুন স্ট্যাটাস আসা মাত্রই ছবি/ভিডিও/ভয়েস বিশ্লেষণ করে এখানে জমা হবে।\n" +
                "• অটো রিয়্যাকশন/রিপ্লাই: *${if (settings.storyAutoEnabled) "ON" else "OFF"}* (*story on* দিলে অটো রিপ্লাইও যাবে)"
        }
        val best = stories.maxByOrNull { it.beautyScore }
        return buildString {
            appendLine("📸 *WhatsApp স্ট্যাটাস/স্টোরি রিপোর্ট (${stories.size}টি):*")
            if (best != null) {
                appendLine("🏆 *সবচেয়ে সুন্দর/আকর্ষণীয় স্ট্যাটাস:* *${best.senderName}* (${best.beautyScore}/100 · _${best.moodTag}_)")
                appendLine("   ↳ _${best.summaryText.take(120)}_")
                if (best.suggestedReply.isNotBlank()) {
                    appendLine("   💡 সেরা সাজেস্টেড রিপ্লাই: \"${best.suggestedReply}\"")
                }
                appendLine()
            }
            stories.take(12).forEachIndexed { idx, s ->
                val tag = if (s.botReplyText.isNotBlank()) "✅ Replied" else if (s.reactedEmoji.isNotBlank()) "Reacted ${s.reactedEmoji}" else "⏳ Unreplied"
                val kindIcon = when (s.mediaKind) {
                    "image", "gif" -> "🖼️"
                    "video" -> "🎬"
                    "audio", "voice" -> "🎙️"
                    else -> "📝"
                }
                appendLine("#${idx + 1} $kindIcon *${s.senderName}* [${s.beautyScore}/100 · ${s.moodTag}] ($tag)")
                appendLine("   • কনটেন্ট: ${s.summaryText.take(130)}")
                if (s.suggestedReply.isNotBlank()) {
                    appendLine("   • সাজেস্টেড রিপ্লাই: \"${s.suggestedReply.take(110)}\"")
                }
            }
            append("\n💬 রিপ্লাই দিতে লিখুন: _#1 স্টোরিতে \"...\" রিপ্লাই দাও_ অথবা _${best?.senderName ?: "নাম"} এর স্ট্যাটাসে রিপ্লাই দাও_")
        }
    }

    private fun buildStoriesSummaryForAi(store: BotConfigStore): String {
        val stories = store.getRecentStories(15, 36)
        if (stories.isEmpty()) return "none"
        return stories.mapIndexed { idx, s ->
            "#${idx + 1} [msgId=${s.msgId}] ${s.senderName} (${s.mediaKind}, score=${s.beautyScore}/100, mood=${s.moodTag}): ${s.summaryText.take(110)} | suggestedReply=\"${s.suggestedReply.take(80)}\" | replied=${s.botReplyText.isNotBlank()}"
        }.joinToString(" ; ")
    }

    private fun handleZeroTokenConversation(
        cleanText: String,
        lower: String,
        store: BotConfigStore,
        settings: BotSettings,
        groupSummaries: List<Triple<String, String, Int>>,
        groups: List<Pair<String, String>>,
        context: android.content.Context?,
        selfHistory: List<ChatTurn>
    ): String {
        val prevAssistantMsg = selfHistory.lastOrNull { it.role == "assistant" }?.text.orEmpty()
        val modeLabel = if (settings.zeroTokenMode) "🔒 Bot Read-Only (AI Paused)" else "🤖 Bot + AI API Co-Pilot"

        // 0. Capability Honesty Check (never fake unsupported calls, SMS, OS hacks)
        if (Regex("""(?:ফোন\s*কল|ভয়েস\s*কল|ভিডিও\s*কল|অডিও\s*কল|কল\s*দাও|কল\s*করো|\bcall\s+(?:him|her|them|now)\b|জিএসএম\s*এসএমএস|send\s*sms)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            return "ℹ️ সত্যি কথা বলতে, বর্তমান অ্যাপ ও WhatsApp ব্রিজে সরাসরি *ভয়েস/ভিডিও কল বা ফোন/SMS* করার কোড যুক্ত নেই—আমি শুধু WhatsApp টেক্সট মেসেজ, মিডিয়া/ভয়েস/ডকুমেন্ট পড়া, কাস্টম ইনস্ট্রাকশন, শিডিউল ও ভল্ট সামলাতে পারি। কল করার সুবিধা চাইলে অ্যাপের কোডে আলাদা আপগ্রেড যোগ করতে হবে।"
        }

        // 0b. Deterministic Offline Time-Based Scheduler fallback
        val parsedScheduleMs = BotConfigStore.parseScheduleTimeMs(cleanText)
        if (parsedScheduleMs != null) {
            val phones = extractPhones(cleanText)
            val savedContact = if (phones.isEmpty()) findMentionedSavedContact(cleanText, store) else null
            val targetGrp = if (phones.isEmpty() && savedContact == null) resolveTargetGroup(cleanText, groups) else null
            val targetJid = when {
                phones.isNotEmpty() -> BotConfigStore.resolveCanonicalJidSafe("${phones.first()}@s.whatsapp.net")
                savedContact != null -> BotConfigStore.resolveCanonicalJidSafe(savedContact.jid)
                targetGrp != null -> targetGrp.first
                else -> ""
            }
            val targetName = when {
                savedContact != null -> savedContact.name
                phones.isNotEmpty() -> "+${phones.first()}"
                targetGrp != null -> targetGrp.second
                else -> ""
            }
            if (targetJid.isNotBlank()) {
                val quoted = Regex("""["“'`](.{2,300}?)["”'`]""").find(cleanText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val recurrence = if (Regex("""(?:প্রতিদিন|daily|every\s*day)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) "daily" else "once"
                val taskId = store.insertScheduledTask(
                    targetJid = targetJid,
                    targetName = targetName,
                    messageText = quoted,
                    aiPrompt = if (quoted.isBlank()) cleanText else "",
                    recurrence = recurrence,
                    scheduledAtMs = parsedScheduleMs
                )
                context?.let { WhatsAppBotService.scheduleNextTaskAlarm(it) }
                return "⏰ *অফলাইন শিডিউল সেভ হয়েছে!* (#$taskId)\n" +
                    "• টার্গেট: *$targetName*\n" +
                    "• সময় (BD): *${BotConfigStore.formatBdTime(parsedScheduleMs)}* [$recurrence]\n" +
                    "• ${if (quoted.isNotBlank()) "মেসেজ: \"$quoted\"" else "নির্দেশনা: _${cleanText.take(120)}_"}"
            } else {
                return "⏰ সময়টি চিনতে পেরেছি (*${BotConfigStore.formatBdTime(parsedScheduleMs)}*), তবে কাকে মেসেজ পাঠাবো তা বুঝতে পারিনি—সঠিক নাম্বার, সেভ করা নাম বা গ্রুপের নাম লিখুন।"
            }
        }

        // 0c. Offline Custom Instruction / Vault Note Save fallback
        if (Regex("""(?:ইনস্ট্রাকশন|ইন্সট্রাকশন|মনে\s*রাখবে|ভল্টে\s*রাখ|সেভ\s*করে\s*রাখো|নিয়ম\s*(?:যোগ|সেট|রাখ))""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val savedContact = findMentionedSavedContact(cleanText, store)
            val phones = extractPhones(cleanText)
            val scopeKey = when {
                savedContact != null -> savedContact.jid
                phones.isNotEmpty() -> BotConfigStore.resolveCanonicalJidSafe("${phones.first()}@s.whatsapp.net")
                else -> "GLOBAL"
            }
            val scopeLabel = when {
                savedContact != null -> "Contact: ${savedContact.name}"
                phones.isNotEmpty() -> "+${phones.first()}"
                else -> "Global"
            }
            val id = store.upsertAgentInstruction(
                scopeKey = scopeKey,
                scopeLabel = scopeLabel,
                title = cleanText.take(36),
                instructionText = cleanText,
                category = "behavior",
                enabled = true
            )
            return "📜 আপনার ইনস্ট্রাকশন স্থায়ীভাবে সংরক্ষিত হয়েছে (#$id · *$scopeLabel*)। পরবর্তী সব রিপ্লাইতে এটি অনুসরণ করা হবে! (দেখতে লিখুন: *instructions*)"
        }

        // 1. Greetings
        if (Regex("""^(?:hi+|hello+|hey+|হাই|হ্যালো|কেমন আছ|সালাম|আসসালামু).*$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return "👋 ওয়ালাইকুম আসসালাম / হ্যালো! *WaNexus Co-Pilot* আপনার সাথে কথা বলার জন্য প্রস্তুত ($modeLabel)!\n" +
                "• যেকোনো প্রশ্ন, কাস্টম ইনস্ট্রাকশন, সেটিংস পরিবর্তন, নির্দিষ্ট সময়ের শিডিউল, ফাইল/ভল্ট খোঁজা বা স্ট্যাটাস রিভিউ—সব এখান থেকেই করতে পারবেন 😊"
        }

        // 2. Follow-up referencing previous Story listing ("১ নম্বর", "কোনটা ভালো", "ওতে রিপ্লাই দাও")
        if (prevAssistantMsg.contains("স্ট্যাটাস/স্টোরি রিপোর্ট") || Regex("""(?:স্ট্যাটাস|স্টোরি|story)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val stories = store.getRecentStories(20, 36)
            if (Regex("""(?:সেরা|ভালো|সুন্দর|কোনটা|best)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                return formatStoriesDigest(stories, settings)
            }
            val matched = findStoryByQuery(cleanText, stories)
            if (matched != null && Regex("""(?:রিপ্লাই|পাঠা|দাও|send)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                val reply = matched.suggestedReply.trim()
                if (reply.isBlank()) {
                    return "⚠️ *${matched.senderName}*-এর স্ট্যাটাসের জন্য কোনো AI সাজেস্টেড রিপ্লাই নেই—বট নিজে থেকে কোনো স্টোরি রিপ্লাই পাঠায় না। সরাসরি কোটেশনে টেক্সট দিয়ে রিপ্লাই লিখুন।"
                }
                return sendStoryReplyAction(matched, reply, store)
            }
        }

        // 3. Group Moderation / Anti-Link / Anti-Sticker questions
        if (ANTI_LINK_PAT.containsMatchIn(lower) || ANTI_STICKER_PAT.containsMatchIn(lower) || ANTI_BAD_PAT.containsMatchIn(lower) ||
            Regex("""(?:কোন\s*গ্রুপ|গ্রুপের\s*অবস্থা|গ্রুপগুলো)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            if (groupSummaries.isEmpty()) {
                return "👥 এখনো কোনো জয়েন করা গ্রুপ পাওয়া যায়নি (WhatsApp Connected আছে কিনা দেখুন)।"
            }
            return buildString {
                appendLine("🛡️ *আপনার গ্রুপগুলোর মডারেশন অবস্থা:*")
                groupSummaries.take(15).forEachIndexed { idx, (jid, name, count) ->
                    val lm = store.getGroupAntilinkMode(jid, settings)
                    val sm = store.getGroupAntiStickerMode(jid, settings)
                    val bm = store.getGroupAntiBadMode(jid)
                    val ai = if (store.isGroupAiEnabledForChat(jid, settings.groupAiEnabled)) "ON" else "OFF"
                    appendLine("#${idx + 1} *$name* ($count জন) · AntiLink:*$lm* · Sticker:*$sm* · Bad:*$bm* · AI:*$ai*")
                }
                append("\n💡 পরিবর্তন করতে স্বাভাবিক ভাষায় বলুন—যেমন: _#1 গ্রুপের এন্ট্রি লিংক অফ করে দাও_")
            }
        }

        // 4. Pros / Cons / Comparison / Strategy advice
        if (Regex("""(?:ভালো\s*মন্দ|সুবিধা\s*অসুবিধা|পার্থক্য|কোনটা\s*ভালো|pros|cons|কেন\s*(?:ব্যবহার|চালু|বন্ধ)|পরামর্শ|মতামত|বুঝিয়ে\s*বল|কিভাবে\s*কাজ)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            return when {
                Regex("""(?:জিরো\s*টোকেন|zero|api|এপিআই|টোকেন|বট|হাইব্রিড|hybrid)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ->
                    "⚖️ *Bot Read-Only বনাম AI API-Only Reply সিস্টেম:*\n" +
                        "• *বটের কাজ (Read-Only + Control):* সব SMS, স্টিকার, ছবি, ভয়েস নোট পড়া, ভল্ট/মেমোরি ও ডায়ালেক্ট শেখা এবং আপনার সব সেটিংস, শিডিউল ও গ্রুপ রুল পরিচালনা করা।\n" +
                        "• *AI-এর কাজ (External Reply):* বাইরের কোনো মানুষ বা গ্রুপে রিপ্লাই/রিয়্যাকশন কেবল সক্রিয় Gemini/OpenRouter AI API-ই পাঠায়। API বন্ধ বা ব্যর্থ থাকলে বাইরে কোনো রিপ্লাই যায় না।"
                Regex("""(?:লিংক|স্টিকার|delete|warn|kick|মডারেশন)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ->
                    "⚖️ *গ্রুপ মডারেশনের ৩টি মোডের সুবিধা-অসুবিধা:*\n" +
                        "• *DELETE Mode:* শুধু স্প্যাম লিংক/স্টিকার নীরবে মুছে দেয়—সবচেয়ে পরিচ্ছন্ন।\n" +
                        "• *WARN Mode:* সতর্কবার্তা দিয়ে ৩ বার ভুল হলে রিমুভ করে।\n" +
                        "• *KICK Mode:* তাৎক্ষণিক মুছে কিক করে।"
                else ->
                    "💡 *বর্তমান সিস্টেমের বাস্তব তথ্য:*\n" +
                        "• বট লোকাল SQLite মেমোরি, পারসিসটেন্ট ফাইল/স্টিকার ভল্ট, BD সময়ভিত্তিক শিডিউলার এবং সেটিংস-রুলস নিয়ন্ত্রণ করে।\n" +
                        "• বাইরের চ্যাটে AI রিপ্লাইয়ের জন্য অন্তত ১টি Gemini বা OpenRouter Key চালু রাখুন।"
            }
        }

        // 5. Urgent notes / Pending items check
        if (Regex("""(?:নোট|জরুরি|ভুলে|কি কি আসছে|কে নক|কে মেসেজ)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val notes = store.getUnresolvedInboxNotes(10)
            if (notes.isEmpty()) return "📝 এখন পর্যন্ত কোনো অমীমাংসিত জরুরি নোট বা মিসড মেসেজ নেই।"
            return "📝 *সাম্প্রতিক গুরুত্বপূর্ণ নোট (${notes.size}টি):*\n" +
                notes.joinToString("\n") { "• *${it.contactName}*: ${it.summary}" }
        }

        // 6. Search Persistent Vault & Archive offline before giving general guidance
        val vaultMatches = store.searchVaultItems(cleanText, 5)
        val archiveMatches = store.searchChatArchive(cleanText, "", 4)
        if (vaultMatches.isNotEmpty() || archiveMatches.isNotEmpty()) {
            return buildString {
                appendLine("🗄️ *ভল্ট ও চ্যাট আর্কাইভ থেকে প্রাসঙ্গিক তথ্য:*")
                vaultMatches.forEach { v ->
                    appendLine("• [${v.itemType}] *${v.originalName.ifBlank { v.senderName }}*: ${(v.extractedText.ifBlank { v.summaryText }).take(100)}")
                }
                archiveMatches.forEach { (jid, turn) ->
                    appendLine("• [${jid.substringBefore('@')} · ${turn.role}]: ${turn.text.take(90)}")
                }
            }
        }

        // 7. Self-Chat Bot Command Console Status (No fabricated AI conversation)
        val dbStats = store.getDbStats()
        val apiDiag = store.buildCompactApiAlert(settings)
        return "🤖 *Bot Read-Only + Settings Console* ($modeLabel)\n" +
            "• বর্তমানে *${groupSummaries.size}*টি গ্রুপ, *${dbStats.instructionCount}*টি রুল, *${dbStats.pendingScheduleCount}*টি শিডিউল এবং *${dbStats.vaultItemCount}*টি ভল্ট আইটেম (SMS/স্টিকার/মিডিয়া) সংরক্ষিত আছে।\n" +
            "• আমি আপনার সেটিংস, রুল, শিডিউল, ভল্ট এবং API কী নিয়ন্ত্রণ করতে পারি (কমান্ড তালিকা দেখতে লিখুন: *help* বা *apikeys*)।\n" +
            "• $apiDiag"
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

    fun buildFullEnglishCommandList(settings: BotSettings, store: BotConfigStore, statusLabel: String): String {
        val st = store.getDbStats()
        return """
🤖 *WaNexus Two-Engine Gateway Console*
Status: *$statusLabel* | Replies Today: *${store.getDailyReplyCount()}/${settings.dailyLimit}*
Gateway: *${if (settings.zeroTokenMode) "🔒 Bot Offline Fallback (AI Paused)" else if (settings.smartHybridAgent) "🧠 AI #1 Primary + Bot Separated" else "⚙️ Bot Direct Rule Mode"}*
${store.buildCompactApiAlert(settings)}

🌟 *0. AI-FIRST SELF-CHAT GATEWAY (AI #1 + BOT EXECUTOR)*
• সেলফ-চ্যাটে স্বাভাবিক বাংলা/বাংলিশে যা লিখবেন সব আগে *AI Co-Pilot #1* বুঝবে—বট কখনো দখলদারি করবে না।
• যেকোনো নাম্বার/নামের হিস্ট্রি ও সম্পর্ক দেখতে লিখুন: _"017... এর হিস্ট্রি চেক করে বলো সে আমার কী হয়"_।
• বট অটোমেটিক গ্রুপে অ্যান্টি-লিংক/স্টিকার/ব্যাডওয়ার্ড, মিডিয়া/ভয়েস/স্টোরি ভল্ট, ও শিডিউল চালায় এবং AI-এর Verified কমান্ড এক্সিকিউট করে।

📌 *1. STRICT QUICK SHORTCUTS (0-Token Layer 0)*
• *status* / *apikeys* / *stats* / *logs* / *permissions* -> Live bot, API health, system logs & Contacts permissions
• *skills* / *skill on|off <name>* -> View & manage absorbed SQLite skills
• *instructions* / *delrule <#id>* / *rule on|off <#id>* -> Custom agent rules & settings
• *gemini1 on|off* .. *gemini4 on|off* / *openrouter on|off* -> Enable/disable API slots
• *schedules* / *cancel schedule <#id>* -> Scheduled messages & exact BD alarms
• *tasks* / *canceltask <#id>* -> Running background Agent watches & ETA (auto knock-back)
• *vault [query]* -> Search archived stickers, files, notes & conversations
• *zerotoken on|off* | *smarthybrid on|off* -> Pause AI vs AI #1 Primary Gateway
• *stories* / *groups* / *contacts* / *policies* / *profiles* / *notes* / *speech*
• *bot on|off* | *autoreply on|off* | *groupai on|off|mode* | *react on|off* | *story on|off*
• *tone formal|polite|flirty|sharp* | *limit <n>* | *cooldown <s>* (AI Models: Auto)

🛡️ *2. GROUP MODERATION & ADMIN (`.cmd` inside group OR `#1` via Self-Chat)*
• *.groupinfo* | *.grouprule <rule>* | *.grouppeople <n|all>* | *.groupcooldown <s>*
• *.antilink delete|warn|kick|off* | *.antisticker delete|warn|kick|off* | *.antibad ...*
• *.kick* / *.add <phone>* / *.promote* / *.demote* / *.warn* / *.del* / *.tagall* / *.hidetag*
• *.mute* / *.unmute* / *.lock* / *.unlock* | *(Rules saved: ${st.instructionCount} · Vault: ${st.vaultItemCount})*
        """.trimIndent()
    }
}
