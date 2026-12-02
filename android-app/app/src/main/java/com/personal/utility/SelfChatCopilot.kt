package com.personal.utility

import org.json.JSONArray
import wabridge.Wabridge

object SelfChatCopilot {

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
        val rawMatches = Regex("""(?:\+?880|880|0)?1[3-9]\d{8}|\+?\d{10,15}""").findAll(text)
        return rawMatches.mapNotNull { match ->
            val norm = normalizePhoneDigits(match.value)
            norm.ifEmpty { null }
        }.distinct().toList()
    }

    private fun stripCommandRouting(rawText: String, phones: List<String>): String {
        var out = rawText
        for (p in phones) {
            val tail = p.takeLast(10)
            out = out.replace(Regex("""(?:\+?88)?0?$tail"""), " ")
        }
        out = out.replace(
            Regex("""(?:^\.?send\b|কে|কেউ|এই নাম্বারে|এই নম্বরে|পাঠাও|পাঠিয়ে দাও|মেসেজ দাও|বলে দাও|জানিয়ে দাও|নক দাও|বলো যে|send to|dm to)""", RegexOption.IGNORE_CASE),
            " "
        )
        return out.replace(Regex("""\s{2,}"""), " ").trim(' ', ':', '-', ',', '"', '“', '”')
    }

    private fun parseModerationAction(lower: String): String {
        return when {
            Regex("""(?<![a-z])(?:off|disable)(?![a-z])|অফ|বন্ধ""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "off"
            Regex("""(?<![a-z])kick(?![a-z])|কিক""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "kick"
            Regex("""(?<![a-z])(?:warn|warning)(?![a-z])|ওয়ার্ন|ওয়ার্ন|সতর্ক""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "warn"
            else -> "delete"
        }
    }

    private fun resolveTargetGroup(lower: String, groups: List<Pair<String, String>>): Pair<String, String>? {
        val idxMatch = Regex("""(?:#|group\s*#?)(\d{1,3})\b""", RegexOption.IGNORE_CASE).find(lower)
        if (idxMatch != null) {
            val idx = idxMatch.groupValues[1].toIntOrNull()?.minus(1) ?: -1
            if (idx in groups.indices) return groups[idx]
        }
        return groups.firstOrNull { (_, name) ->
            name.isNotBlank() && lower.contains(name.lowercase())
        }
    }

    fun handleCommand(
        rawText: String,
        store: BotConfigStore,
        statusLabel: String,
        onSettingsChanged: (BotSettings) -> Unit
    ): String {
        val cleanText = rawText.trim().removePrefix(".").trim()
        val lower = cleanText.lowercase()
        val settings = store.loadSettings()

        // 1. Full English Command List (on demand)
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
            return buildString {
                appendLine("📊 *WaNexus 24/7 Live Status*")
                appendLine("• Connection: *$statusLabel*")
                appendLine("• Master Bot: *${if (settings.masterEnabled) "ON" else "OFF"}*")
                appendLine("• Auto-Reply (DM): *${if (settings.autoReplyEnabled) "ON" else "OFF"}* | Cooldown: *${settings.dmCooldownSec}s*")
                appendLine("• Group AI: *${if (settings.groupAiEnabled) "ON" else "OFF"}* (${settings.groupAiMode})")
                appendLine("• Reactions: *${if (settings.reactionsEnabled) "ON" else "OFF"}* | Story Auto: *${if (settings.storyAutoEnabled) "ON" else "OFF"}*")
                appendLine("• Anti-Link (Global): *${if (settings.antiLinkEnabled) "ON (${settings.antiLinkAction})" else "OFF"}*")
                appendLine("• Anti-Sticker (Global): *${if (settings.antiStickerEnabled) "ON (${settings.antiStickerAction})" else "OFF"}*")
                appendLine("• Strict Admin Mod: *${if (settings.strictAdminModeration) "ON" else "OFF"}*")
                appendLine("• Typing Delay: *${if (settings.humanTypingEnabled) "ON" else "OFF"}* | Owner Pause: *${if (settings.ownerTakeoverEnabled) "ON (${settings.takeoverPauseMin}m)" else "OFF"}*")
                appendLine("• AI Model: *${settings.geminiModel}* | Tone: *${settings.assistantTone}*")
                appendLine("• Group People Cap: *${if (settings.groupMaxPeople <= 0) "ALL" else "${settings.groupMaxPeople}"}* | Cooldown: *${settings.groupCooldownSec}s*")
                appendLine("• Group Rule: *${settings.groupCustomRule.take(90)}*")
                appendLine("• Daily Replies: *$daily / ${settings.dailyLimit}*")
                append("• Active Contact Rules: *${policies.size}* | Badwords: *${store.getBadWords().size}*")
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

        // 9. Global Anti-Link & Anti-Sticker controls
        if (Regex("""^(?:antilink|anti-link|অ্যান্টি\s*লিংক|এন্টি\s*লিংক)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            Regex("""(?:অ্যান্টি\s*লিংক|এন্টি\s*লিংক|antilink)\s*(?:delete|warn|kick|অন|অফ|on|off)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            val mode = parseModerationAction(lower)
            val updated = if (mode == "off") {
                settings.copy(antiLinkEnabled = false)
            } else {
                settings.copy(antiLinkEnabled = true, antiLinkAction = mode)
            }
            store.saveSettings(updated); onSettingsChanged(updated)
            return when (mode) {
                "off" -> "🛑 *Global Anti-Link* turned OFF."
                "warn" -> "⚠️ *Global Anti-Link WARN Mode* turned ON (warns link senders across groups)."
                "kick" -> "💥 *Global Anti-Link KICK Mode* turned ON (deletes link + kicks sender)."
                else -> "🛡️ *Global Anti-Link DELETE Mode* turned ON (silently deletes links, no SMS)."
            }
        }

        if (Regex("""^(?:antisticker|anti-sticker|এন্টি\s*স্টিকার|অ্যান্টি\s*স্টিকার)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            Regex("""(?:এন্টি\s*স্টিকার|অ্যান্টি\s*স্টিকার|antisticker)\s*(?:delete|warn|kick|অন|অফ|on|off)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            val mode = parseModerationAction(lower)
            val updated = if (mode == "off") {
                settings.copy(antiStickerEnabled = false)
            } else {
                settings.copy(antiStickerEnabled = true, antiStickerAction = mode)
            }
            store.saveSettings(updated); onSettingsChanged(updated)
            return when (mode) {
                "off" -> "🛑 *Global Anti-Sticker* turned OFF."
                "warn" -> "⚠️ *Global Anti-Sticker WARN Mode* turned ON (warns sticker senders across groups)."
                "kick" -> "💥 *Global Anti-Sticker KICK Mode* turned ON (deletes sticker + kicks sender)."
                else -> "🛡️ *Global Anti-Sticker DELETE Mode* turned ON (silently deletes stickers, no SMS)."
            }
        }

        // 9b. Global Group Rules, Group People Cap, Group Cooldown & Strict Admin
        if (Regex("""^(?:group\s*rule|গ্রুপ(?:ের)?\s*রুল|আমার\s*গ্রুপের\s*রুল)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            (Regex("""গ্রুপে""", RegexOption.IGNORE_CASE).containsMatchIn(lower) && Regex("""(?:কথা বলবে|যুক্তি|আলাদা|জনের সাথে)""", RegexOption.IGNORE_CASE).containsMatchIn(lower))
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
            Regex("""^(?:autoreply|auto[\s-]?reply|অটোরিপ্লাই)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(autoReplyEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Private DM Auto-Reply* turned ON!"
            }
            Regex("""^(?:autoreply|auto[\s-]?reply|অটোরিপ্লাই)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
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
            Regex("""^(?:typing|humantyping)\s*(?:on|enable|অন|চালু)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
                val updated = settings.copy(humanTypingEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Human Typing Delay* turned ON!"
            }
            Regex("""^(?:typing|humantyping)\s*(?:off|disable|অফ|বন্ধ)$""", RegexOption.IGNORE_CASE).matches(lower) -> {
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
                policies.joinToString("\n") { "• +${it.key} -> *${it.mode}*" }
        }

        // 12. Per-contact policies: mute / hold / engage / normal
        val isMute = Regex("""(?:^mute\b|মিউট|অফ করে দাও|রিপ্লাই বন্ধ|stop reply)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val isHold = Regex("""(?:^hold\b|হোল্ডে রাখ|আটকে রাখ|হোল্ড কর)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val isLong = Regex("""(?:^engage\b|দীর্ঘক্ষণ|অনেকক্ষণ|এনগেজ|long\s*engage)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val isNormal = Regex("""(?:^normal\b|নরমাল কর|আনব্লক|রিজিউম|হোল্ড ছাড়|resume)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)

        if (isMute || isHold || isLong || isNormal) {
            val phones = extractPhones(cleanText)
            if (phones.isEmpty()) {
                return "Include phone number (e.g. *mute 01711223344* or *hold 01711223344*)."
            }
            val mode = when {
                isNormal -> "normal"
                isMute -> "mute_ai"
                isHold -> "hold_wait"
                else -> "long_engage"
            }
            for (p in phones) {
                store.upsertContactPolicy(p, "+$p", mode, "Self-Chat rule")
            }
            return "✅ Contact policy set to *$mode* for ${phones.joinToString(", ") { "+$it" }}."
        }

        // 13. Direct DM send ("send 01711... Hello!" or "01711... কে পাঠাও ...")
        val phones = extractPhones(cleanText)
        if (phones.isNotEmpty() && Regex("""(?:^send\b|পাঠাও|পাঠিয়ে দাও|মেসেজ দাও|বলে দাও|জানিয়ে দাও)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val body = stripCommandRouting(cleanText, phones)
            if (body.length < 2) {
                return "Include the message text (e.g. *send 01711223344 Hello bro!*)."
            }
            var sentCount = 0
            for (p in phones.take(10)) {
                try {
                    Wabridge.sendPresence("$p@s.whatsapp.net", true)
                    Thread.sleep(600)
                    Wabridge.sendText("$p@s.whatsapp.net", body, "", "", "", "")
                    Wabridge.sendPresence("$p@s.whatsapp.net", false)
                    store.appendTurn("$p@s.whatsapp.net", "assistant", body)
                    store.incrementDailyReplyCount()
                    sentCount += 1
                } catch (_: Exception) {
                }
            }
            return "✅ Sent message to *$sentCount contact(s)*:\n\"$body\""
        }

        return buildFullEnglishCommandList(settings, store, statusLabel)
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

📌 *1. SELF-CHAT COMMANDS (Use in Your Own Number Chat — with or without `.`)*
• *help* / *commands* -> Show this full list
• *status* -> Live bot, group rule & moderation status
• *ping* -> Check connection latency
• *groups* -> List joined groups with #numbers
• *ai <question>* -> Ask Gemini/OpenRouter directly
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

👤 *4. CONTACT POLICY COMMANDS (Self-Chat)*
• *mute <phone>* -> Stop AI replies to number
• *hold <phone>* -> Tell number owner is busy
• *engage <phone>* -> Longer engaging AI replies
• *normal <phone>* -> Reset contact to normal
• *policies* -> List active contact rules
    """.trimIndent()
}
