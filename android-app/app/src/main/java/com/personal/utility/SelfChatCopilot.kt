package com.personal.utility

import org.json.JSONArray
import wabridge.Wabridge

object SelfChatCopilot {
    private fun extractPhones(text: String): List<String> {
        val rawMatches = Regex("""(?:\+?880|880|0)?1[3-9]\d{8}|\+?\d{10,15}""").findAll(text)
        return rawMatches.mapNotNull { match ->
            var digits = match.value.filter { it.isDigit() }
            if (digits.startsWith("01") && digits.length == 11) digits = "88$digits"
            else if (digits.startsWith("1") && digits.length == 10) digits = "880$digits"
            if (digits.length in 10..15) digits else null
        }.distinct().toList()
    }

    private fun stripCommandRouting(rawText: String, phones: List<String>): String {
        var out = rawText
        for (p in phones) {
            val tail = p.takeLast(10)
            out = out.replace(Regex("""(?:\+?88)?0?$tail"""), " ")
        }
        out = out.replace(
            Regex("""(?:কে|কেউ|এই নাম্বারে|এই নম্বরে|পাঠাও|পাঠিয়ে দাও|মেসেজ দাও|বলে দাও|জানিয়ে দাও|নক দাও|বলো যে|send to|dm to)""", RegexOption.IGNORE_CASE),
            " "
        )
        return out.replace(Regex("""\s{2,}"""), " ").trim(' ', ':', '-', ',', '"', '“', '”')
    }

    fun handleCommand(
        rawText: String,
        store: BotConfigStore,
        statusLabel: String,
        onSettingsChanged: (BotSettings) -> Unit
    ): String {
        val text = rawText.trim()
        val lower = text.lowercase()
        val settings = store.loadSettings()

        if (Regex("""^(?:help|commands?|কমান্ড|কমান্ড লিস্ট|হেল্প|মেনু|menu|\?)$""", RegexOption.IGNORE_CASE).matches(lower)) {
            return buildHelp(settings, store, statusLabel)
        }

        if (Regex("""(?:স্ট্যাটাস|status|খবর|রিপোর্ট|ড্যাশবোর্ড)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val daily = store.getDailyReplyCount()
            val policies = store.getContactPolicies()
            return buildString {
                appendLine("📊 *WaNexus মোবাইল স্ট্যাটাস*")
                appendLine("• কানেকশন: *$statusLabel*")
                appendLine("• Master Bot: *${if (settings.masterEnabled) "ON" else "OFF"}*")
                appendLine("• Auto-Reply: *${if (settings.autoReplyEnabled) "ON" else "OFF"}* | Group AI: *${if (settings.groupAiEnabled) "ON" else "OFF"}* (${settings.groupAiMode})")
                appendLine("• Reactions: *${if (settings.reactionsEnabled) "ON" else "OFF"}* | Story: *${if (settings.storyAutoEnabled) "ON" else "OFF"}*")
                appendLine("• Anti-Link: *${if (settings.antiLinkEnabled) "ON" else "OFF"}* | Typing Delay: *${if (settings.humanTypingEnabled) "ON" else "OFF"}*")
                appendLine("• টোন: *${settings.assistantTone}* | আজকের রিপ্লাই: *$daily/${settings.dailyLimit}*")
                append("• অ্যাক্টিভ কন্টাক্ট রুল: *${policies.size}টি*")
            }
        }

        // Takeover clear
        if (Regex("""টেকওভার\s*(?:ক্লিয়ার|রিসেট|খুল|clear|reset)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val count = store.clearAllTakeovers()
            return "✅ সব Manual Takeover Pause ক্লিয়ার করা হয়েছে ($count টি চ্যাট আনলক)।"
        }

        // Group commands from self-chat (kick / group ai / antilink)
        val groups = try {
            val arr = JSONArray(Wabridge.getJoinedGroupsJSON())
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                obj.optString("jid") to obj.optString("name")
            }
        } catch (_: Exception) {
            emptyList()
        }
        val matchedGroup = groups.firstOrNull { (_, name) ->
            name.isNotBlank() && lower.contains(name.lowercase())
        }

        if (matchedGroup != null && Regex("""(?:কিক|kick|বের করে দাও|রিমুভ)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val phones = extractPhones(text)
            if (phones.isEmpty()) {
                return "*${matchedGroup.second}* গ্রুপ থেকে কাকে কিক করবো তার নাম্বার দিন (যেমন: *\"${matchedGroup.second} গ্রুপের 017... কে কিক করো\"*)।"
            }
            return try {
                Wabridge.kickGroupMember(matchedGroup.first, "${phones.first()}@s.whatsapp.net")
                "✅ *${matchedGroup.second}* গ্রুপ থেকে *+${phones.first()}*-কে রিমুভ করা হয়েছে!"
            } catch (e: Exception) {
                "⚠️ কিক করা যায়নি (বট অ্যাডমিন কিনা দেখুন): ${e.message}"
            }
        }

        if (matchedGroup != null && Regex("""(?:অ্যান্টি\s*লিংক|antilink|anti-link)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val turnOn = Regex("""(?:অন|চালু|on|enable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
            val turnOff = Regex("""(?:অফ|বন্ধ|off|disable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
            if (turnOn || turnOff) {
                store.setGroupAntilink(matchedGroup.first, turnOn)
                return "${if (turnOn) "🛡️ Anti-Link ON" else "🛑 Anti-Link OFF"} করা হয়েছে *${matchedGroup.second}* গ্রুপের জন্য!"
            }
        }

        if (matchedGroup != null && Regex("""(?:গ্রুপ\s*এআই|group\s*ai)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val turnOn = Regex("""(?:অন|চালু|on|enable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
            val turnOff = Regex("""(?:অফ|বন্ধ|off|disable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
            if (turnOn || turnOff) {
                store.setGroupAiForChat(matchedGroup.first, turnOn)
                return "${if (turnOn) "✅" else "🛑"} *${matchedGroup.second}* গ্রুপে Group AI এখন *${if (turnOn) "ON" else "OFF"}*!"
            }
        }

        // Global switches
        when {
            Regex("""(?:মাস্টার\s*বট|পুরো\s*বট|master)\s*(?:অন|চালু|on|enable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(masterEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Master Bot* ON করা হয়েছে!"
            }
            Regex("""(?:মাস্টার\s*বট|পুরো\s*বট|master)\s*(?:অফ|বন্ধ|off|disable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(masterEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Master Bot* OFF করা হয়েছে—এখন কোনো অটো-রিপ্লাই যাবে না।"
            }
            Regex("""(?:অটোরিপ্লাই|auto[\s-]?reply)\s*(?:অন|চালু|on|enable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(autoReplyEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Private Auto-Reply* ON করা হয়েছে!"
            }
            Regex("""(?:অটোরিপ্লাই|auto[\s-]?reply)\s*(?:অফ|বন্ধ|off|disable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(autoReplyEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Private Auto-Reply* OFF করা হয়েছে!"
            }
            Regex("""(?:গ্রুপ\s*এআই|group\s*ai)\s*(?:অন|চালু|on|enable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(groupAiEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Group AI* গ্লোবালি ON করা হয়েছে!"
            }
            Regex("""(?:গ্রুপ\s*এআই|group\s*ai)\s*(?:অফ|বন্ধ|off|disable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(groupAiEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Group AI* গ্লোবালি OFF করা হয়েছে!"
            }
            Regex("""(?:রিয়্যাকশন|রিয়্যাকশন|reaction)\s*(?:অন|চালু|on|enable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(reactionsEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Emoji Reactions* ON করা হয়েছে!"
            }
            Regex("""(?:রিয়্যাকশন|রিয়্যাকশন|reaction)\s*(?:অফ|বন্ধ|off|disable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(reactionsEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Emoji Reactions* OFF করা হয়েছে!"
            }
            Regex("""(?:স্টোরি|story)\s*(?:অন|চালু|on|enable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(storyAutoEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "✅ *Story Auto-Read/React/Reply* ON করা হয়েছে!"
            }
            Regex("""(?:স্টোরি|story)\s*(?:অফ|বন্ধ|off|disable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(storyAutoEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Story Auto-Read/React/Reply* OFF করা হয়েছে!"
            }
            Regex("""(?:অ্যান্টি\s*লিংক|antilink)\s*(?:অন|চালু|on|enable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(antiLinkEnabled = true)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛡️ *Group Anti-Link* গ্লোবালি ON করা হয়েছে!"
            }
            Regex("""(?:অ্যান্টি\s*লিংক|antilink)\s*(?:অফ|বন্ধ|off|disable)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(antiLinkEnabled = false)
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🛑 *Group Anti-Link* গ্লোবালি OFF করা হয়েছে!"
            }
            Regex("""টোন.*(?:ফর্মাল|অফিসিয়াল|formal|executive)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(assistantTone = "executive_formal")
                store.saveSettings(updated); onSettingsChanged(updated)
                return "👔 টোন *Executive Formal* করা হয়েছে!"
            }
            Regex("""টোন.*(?:পোলাইট|ভদ্র|নরম|warm|polite)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(assistantTone = "warm_polite")
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🌸 টোন *Warm Polite* করা হয়েছে!"
            }
            Regex("""টোন.*(?:ফ্লার্টি|দুষ্টু|উইটি|witty|flirty)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(assistantTone = "witty_flirty")
                store.saveSettings(updated); onSettingsChanged(updated)
                return "😉 টোন *Witty Flirty* করা হয়েছে!"
            }
            Regex("""টোন.*(?:কড়া|শার্ট|সাটডাউন|sharp|shut)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> {
                val updated = settings.copy(assistantTone = "sharp_shut_down")
                store.saveSettings(updated); onSettingsChanged(updated)
                return "🔥 টোন *Sharp Shut-Down* করা হয়েছে!"
            }
        }

        // Daily limit
        Regex("""(?:ডেইলি\s*লিমিট|daily\s*limit)\s*[:\-]?\s*(\d{1,4})""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val cap = m.groupValues[1].toIntOrNull()?.coerceIn(5, 2000) ?: 120
            val updated = settings.copy(dailyLimit = cap)
            store.saveSettings(updated); onSettingsChanged(updated)
            return "✅ ডেইলি সেফটি লিমিট *$cap* সেট করা হয়েছে!"
        }

        // Policy list
        if (Regex("""(?:পলিসি\s*লিস্ট|কন্টাক্ট\s*রুল|policy\s*list)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val policies = store.getContactPolicies()
            if (policies.isEmpty()) return "এখনো কোনো কন্টাক্ট রুল সেট করা নেই।"
            return "📋 *অ্যাক্টিভ কন্টাক্ট রুল (${policies.size}):*\n" +
                policies.joinToString("\n") { "• +${it.key} (${it.mode})" }
        }

        // Contact policy rules (mute / hold / long engage / normal)
        val isMute = Regex("""(?:মিউট|অফ করে দাও|রিপ্লাই বন্ধ|কোনো এসএমএস করবা না|mute|stop reply)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val isHold = Regex("""(?:হোল্ডে রাখ|আটকে রাখ|হোল্ড কর|hold)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val isLong = Regex("""(?:দীর্ঘক্ষণ|অনেকক্ষণ|এনগেজ|long engage)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        val isNormal = Regex("""(?:নরমাল কর|আনব্লক|রিজিউম|হোল্ড ছাড়|resume|normal)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)

        if (isMute || isHold || isLong || isNormal) {
            val phones = extractPhones(text)
            if (phones.isEmpty()) {
                return "কোন নাম্বারে রুল সেট করবো নাম্বার দিন (যেমন: *\"01711223344 কে হোল্ডে রাখো\"*)।"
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
            return "✅ ${phones.joinToString(", ") { "+$it" }}-এর জন্য মোড *$mode* সেট করা হয়েছে!"
        }

        // Direct DM send ("01711... কে পাঠাও মেসেজ")
        val phones = extractPhones(text)
        if (phones.isNotEmpty() && Regex("""(?:পাঠাও|পাঠিয়ে দাও|মেসেজ দাও|বলে দাও|জানিয়ে দাও|send)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val body = stripCommandRouting(text, phones)
            if (body.length < 2) {
                return "নাম্বারে ঠিক কী মেসেজ পাঠাবো লিখে দিন (যেমন: *\"01711223344 কে পাঠাও ভাই কেমন আছেন?\"*)।"
            }
            var sentCount = 0
            for (p in phones.take(10)) {
                try {
                    Wabridge.sendPresence("$p@s.whatsapp.net", true)
                    Thread.sleep(700)
                    Wabridge.sendText("$p@s.whatsapp.net", body, "", "", "", "")
                    Wabridge.sendPresence("$p@s.whatsapp.net", false)
                    store.appendTurn("$p@s.whatsapp.net", "assistant", body)
                    store.incrementDailyReplyCount()
                    sentCount += 1
                } catch (_: Exception) {
                }
            }
            return "✅ *$sentCount জনকে* মেসেজ পাঠানো হয়েছে:\n\"$body\""
        }

        return buildHelp(settings, store, statusLabel)
    }

    private fun buildHelp(settings: BotSettings, store: BotConfigStore, statusLabel: String): String = """
🤖 *WaNexus মোবাইল রিমোট কন্ট্রোল (Self-Chat)*
স্ট্যাটাস: *$statusLabel* | আজকের রিপ্লাই: *${store.getDailyReplyCount()}/${settings.dailyLimit}*

১) *সেটিংস কন্ট্রোল:*
• *"অটোরিপ্লাই অন/অফ"* · *"গ্রুপ এআই অন/অফ"*
• *"রিয়্যাকশন অন/অফ"* · *"স্টোরি অন/অফ"* · *"অ্যান্টিলিংক অন/অফ"*
• *"মাস্টার বট অন/অফ"* · *"টেকওভার ক্লিয়ার"*
• *"টোন ফর্মাল/পোলাইট/ফ্লার্টি/কড়া"*
• *"ডেইলি লিমিট ১৫০"* · *"স্ট্যাটাস"*

২) *কন্টাক্ট ও ডাইরেক্ট মেসেজ:*
• *"017... কে হোল্ডে রাখো / দীর্ঘক্ষণ কথা বলো / মিউট করো / নরমাল করো"*
• *"017... কে পাঠাও [মেসেজ]"* · *"পলিসি লিস্ট"*

৩) *গ্রুপ কন্ট্রোল:*
• *"[গ্রুপের নাম] গ্রুপের 017... কে কিক করো"*
• *"[গ্রুপের নাম] গ্রুপে অ্যান্টিলিংক অন/অফ"*
• *"[গ্রুপের নাম] গ্রুপে গ্রুপ এআই অন/অফ"*
    """.trimIndent()
}
