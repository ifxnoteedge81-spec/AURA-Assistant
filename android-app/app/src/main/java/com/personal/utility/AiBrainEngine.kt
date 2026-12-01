package com.personal.utility

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.roundToInt

data class TimeLapseInfo(
    val bdTimeLabel: String,
    val dayPhase: String,
    val isLateNight: Boolean,
    val gapCategory: String,
    val guidance: String
)

data class DmAiResult(
    val replyText: String,
    val reactionEmoji: String,
    val providerUsed: String
)

data class GroupAiResult(
    val action: String, // reply, react, reply_and_react, silent
    val replyText: String,
    val reactionEmoji: String,
    val shouldQuote: Boolean,
    val providerUsed: String
)

object AiBrainEngine {
    private val VALID_REACTIONS = setOf("😂", "🤣", "🔥", "💀", "❤️", "😏", "👀", "👏", "💯", "🙌", "😭", "😎", "🤭", "👍")
    private val LINK_REGEX = Regex(
        """((?:https?://|www\.)\S+|\b(?:t\.me|wa\.me|chat\.whatsapp\.com|youtube\.com|youtu\.be|fb\.watch|fb\.com|facebook\.com|instagram\.com|tiktok\.com|x\.com|twitter\.com|discord\.gg|bit\.ly|tinyurl\.com)\b\S*|\b[a-z0-9-]+\.(?:com|net|org|io|co|xyz|site|online|link|top|bd|me|tv|app|dev|info|biz|in|club|shop|store)(?:/\S*)?)""",
        RegexOption.IGNORE_CASE
    )
    private val keyIndex = AtomicInteger(0)
    @Volatile
    var progressReporter: ((percent: Int, etaSec: Int, detail: String) -> Unit)? = null

    private fun reportAiProgress(percent: Int, etaSec: Int, detail: String) {
        progressReporter?.invoke(percent, etaSec, detail)
    }

    fun testApiKeys(
        geminiKeys: List<String>,
        openRouterKey: String,
        model: String,
        onProgress: (percent: Int, etaSec: Int, detail: String) -> Unit
    ): String {
        val total = geminiKeys.size + if (openRouterKey.isNotBlank()) 1 else 0
        if (total == 0) {
            onProgress(100, 0, "No API keys entered")
            return "No API keys configured yet. Add at least 1 Gemini Key."
        }
        val results = mutableListOf<String>()
        var done = 0
        for ((idx, key) in geminiKeys.withIndex()) {
            val pct = ((done * 90) / total).coerceIn(10, 95)
            onProgress(pct, (total - done) * 2, "Testing Gemini Key #${idx + 1}...")
            val t0 = System.currentTimeMillis()
            val out = callGeminiRest(key, model, "Reply OK", "Say OK", expectJson = false)
            val ms = System.currentTimeMillis() - t0
            results.add(if (out.isNotBlank()) "Key#${idx + 1}: OK (${ms}ms)" else "Key#${idx + 1}: FAIL")
            done += 1
        }
        if (openRouterKey.isNotBlank()) {
            val pct = ((done * 90) / total).coerceIn(10, 95)
            onProgress(pct, 2, "Testing OpenRouter Key...")
            val t0 = System.currentTimeMillis()
            val out = callOpenRouterRest(openRouterKey, "Reply OK", "Say OK")
            val ms = System.currentTimeMillis() - t0
            results.add(if (out.isNotBlank()) "OpenRouter: OK (${ms}ms)" else "OpenRouter: FAIL")
        }
        val summary = results.joinToString(" | ")
        onProgress(100, 0, summary)
        return summary
    }

    fun containsLink(text: String): Boolean = text.isNotBlank() && LINK_REGEX.containsMatchIn(text)

    fun buildTimeLapse(turns: List<ChatTurn>, nowMs: Long = System.currentTimeMillis()): TimeLapseInfo {
        val bdZone = ZoneId.of("Asia/Dhaka")
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), bdZone)
        val hour = zdt.hour
        val dayPhase = when {
            hour < 5 -> "Late Night / ভোর রাত"
            hour < 12 -> "Morning / সকাল"
            hour < 16 -> "Afternoon / দুপুর"
            hour < 19 -> "Evening / বিকাল-সন্ধ্যা"
            else -> "Night / রাত"
        }
        val isLateNight = hour < 5
        val clockStr = zdt.format(DateTimeFormatter.ofPattern("EEE HH:mm", Locale.US))
        val bdLabel = "$clockStr (BD Time - $dayPhase)"

        val lastTurn = turns.lastOrNull()
        if (lastTurn == null || lastTurn.timestampMs <= 0L) {
            return TimeLapseInfo(
                bdTimeLabel = bdLabel,
                dayPhase = dayPhase,
                isLateNight = isLateNight,
                gapCategory = "new_contact",
                guidance = if (isLateNight) "First message at $dayPhase. Notice the late hour naturally." else "First message at $dayPhase."
            )
        }

        val elapsedMs = max(0L, nowMs - lastTurn.timestampMs)
        val mins = (elapsedMs / 60_000.0).roundToInt()
        val hours = (elapsedMs / 3_600_000.0).roundToInt()
        val days = (elapsedMs / 86_400_000.0).roundToInt()

        return when {
            elapsedMs < 3 * 60_000L -> TimeLapseInfo(
                bdLabel, dayPhase, isLateNight, "active_chat",
                "Live conversation (${max(1, (elapsedMs / 1000L).toInt())}s gap). Continue smoothly without re-introducing yourself."
            )
            elapsedMs < 45 * 60_000L -> TimeLapseInfo(
                bdLabel, dayPhase, isLateNight, "short_break",
                "Short pause (${mins}m gap). Continue the ongoing thread naturally."
            )
            elapsedMs < 20 * 3_600_000L -> TimeLapseInfo(
                bdLabel, dayPhase, isLateNight, "hours_gap",
                "Hours gap (${hours}h ago). Acknowledge time passed or current BD phase ($dayPhase) subtly if natural."
            )
            days <= 6 -> TimeLapseInfo(
                bdLabel, dayPhase, isLateNight, "days_gap",
                "Re-appeared after $days day(s)! Warmly/playfully notice they popped up after days while keeping prior memory."
            )
            else -> TimeLapseInfo(
                bdLabel, dayPhase, isLateNight, "long_absence",
                "Long absence ($days+ days). React like a human who remembers them after a long break."
            )
        }
    }

    private fun toneInstruction(tone: String): String = when (tone) {
        "warm_polite" -> "Warm, heartfelt, caring, humble, and helpful in natural Bengali/Banglish/English."
        "executive_formal" -> "Crisp, respectful, executive assistant demeanor—concise, polite, and clear."
        "sharp_shut_down" -> "Confident, sharp-tongued, and logical—firmly counter flawed arguments and shut down time-wasters politely."
        else -> "Emotionally expressive, charming, playfully witty, and softly flirtatious/teasing with genuine human warmth and tasteful emojis (😉, ✨, 😌, 🤭)."
    }

    fun generateHoldReply(contactName: String, note: String, ownerName: String, prevReplies: List<String>): String {
        val prefix = if (contactName.isNotBlank() && !contactName.startsWith("+")) "$contactName, " else ""
        val cleanNote = note.trim()
        val candidates = mutableListOf<String>()
        if (cleanNote.isNotEmpty()) {
            candidates.add("${prefix}একটু হোল্ড করুন প্লিজ—$ownerName বলেছেন \"$cleanNote\"। উনি কাজটা শেষ করেই আপনার সাথে কথা বলবেন।")
        }
        candidates.add("${prefix}একটু অপেক্ষা করুন প্লিজ—$ownerName একটি জরুরি কাজে ব্যস্ত আছেন। ফ্রি হলেই নিজে নক দেবেন।")
        candidates.add("জি, আপনার কথা নোট করা আছে। $ownerName একটু পরেই বিষয়টা দেখে আপনাকে আপডেট দেবেন।")
        val prevLower = prevReplies.map { it.trim().lowercase() }.toSet()
        return candidates.firstOrNull { it.trim().lowercase() !in prevLower } ?: candidates.first()
    }

    fun generateDmReply(
        settings: BotSettings,
        geminiKeys: List<String>,
        contactName: String,
        incomingText: String,
        turns: List<ChatTurn>,
        policy: ContactPolicy?,
        isStoryReply: Boolean = false
    ): DmAiResult {
        val prevAssistant = turns.filter { it.role == "assistant" }.takeLast(5).map { it.text }
        val timeLapse = buildTimeLapse(turns)
        val hasMemory = turns.isNotEmpty()

        val identityRule = if (hasMemory) {
            "IDENTITY & MEMORY VERIFICATION: You ALREADY KNOW \"$contactName\" from the recent messages below. Reply with full continuity."
        } else {
            "IDENTITY & MEMORY VERIFICATION: \"$contactName\" is a first-time/unrecognized contact in memory. Do NOT invent fake past chats; greet warmly as ${settings.ownerName}'s personal assistant."
        }

        val longEngageDirective = if (policy?.mode == "long_engage") {
            "SPECIAL DIRECTIVE (LONG ENGAGE): Keep $contactName engaged in an enjoyable, longer chat${if (policy.note.isNotBlank()) " (Focus: ${policy.note})" else ""}. Ask 1 inviting follow-up question."
        } else ""

        val storyHint = if (isStoryReply) {
            "STORY CONTEXT: The user posted a WhatsApp Story/Status described in the message. React warmly or playfully like a close acquaintance noticing their story."
        } else ""

        val systemPrompt = listOf(
            "You are the emotionally expressive, logically sharp, human-like 24/7 WhatsApp Personal Assistant for \"${settings.ownerName}\".",
            "Bio: ${settings.ownerBio}",
            "Boundaries: ${settings.ownerBoundaries}",
            "Tone: ${toneInstruction(settings.assistantTone)}",
            identityRule,
            "STRICT LOGIC, DEBATE, EMOTION & CONTINUITY RULES:\n${settings.strictLogicRules}",
            "REAL-TIME CLOCK & TIME-LAPSE:\n- BD Time: ${timeLapse.bdTimeLabel}\n- Gap Guidance: ${timeLapse.guidance}",
            longEngageDirective,
            storyHint,
            if (prevAssistant.isNotEmpty()) "Previously sent replies (DO NOT repeat):\n" + prevAssistant.joinToString("\n") { "- \"$it\"" } else "",
            "OUTPUT FORMAT: Return STRICT JSON ONLY (no markdown fences) with keys: {\"replyText\":\"...\",\"reactionEmoji\":\"\" or single emoji like ❤️/😂/👀/🔥/👍 if fitting}",
            "Write 1-3 natural WhatsApp sentences matching the sender's language (Bangla, Banglish, or English)."
        ).filter { it.isNotBlank() }.joinToString("\n\n")

        val historyText = turns.takeLast(14).joinToString("\n") {
            val who = if (it.role == "user") contactName else "${settings.ownerName}/Assistant"
            "$who: ${it.text}"
        }
        val userPrompt = if (historyText.isNotBlank()) {
            "Recent Chat:\n$historyText\n\nLatest incoming from $contactName:\n\"$incomingText\""
        } else {
            "Incoming from $contactName:\n\"$incomingText\""
        }

        val (rawJson, provider) = callAiWithFailover(geminiKeys, settings.openRouterKey, settings.geminiModel, systemPrompt, userPrompt)
        if (rawJson.isNotBlank()) {
            val parsed = parseJsonSafe(rawJson)
            val reply = parsed?.optString("replyText", "")?.trim().orEmpty()
            val react = sanitizeReaction(parsed?.optString("reactionEmoji", "") ?: "")
            val prevLower = prevAssistant.map { it.lowercase().trim() }.toSet()
            if (reply.isNotBlank() && reply.lowercase().trim() !in prevLower) {
                return DmAiResult(replyText = reply, reactionEmoji = react, providerUsed = provider)
            }
        }

        return DmAiResult(
            replyText = offlineDmFallback(incomingText, settings, timeLapse, prevAssistant, policy),
            reactionEmoji = if (Regex("(haha|হাহা|😂|lol)", RegexOption.IGNORE_CASE).containsMatchIn(incomingText)) "😂" else "",
            providerUsed = "offline_emotion"
        )
    }

    fun generateGroupAction(
        settings: BotSettings,
        geminiKeys: List<String>,
        groupName: String,
        senderName: String,
        incomingText: String,
        turns: List<ChatTurn>,
        isDirectlyAddressed: Boolean,
        canTextReply: Boolean
    ): GroupAiResult {
        val mode = settings.groupAiMode
        if (mode == "mention_only" && !isDirectlyAddressed) {
            return GroupAiResult("silent", "", "", false, "offline_rule")
        }

        val trimmedLower = incomingText.trim().lowercase()
        val isFiller = trimmedLower.length <= 3 ||
            Regex("^(ok|okay|hmm+|hm+|ha+|ji|accha|lol|lmao|haha+|k|kk|ঠিক আছে|হুম+|ওকে|হাহা+)$", RegexOption.IGNORE_CASE).matches(trimmedLower)

        if (!isDirectlyAddressed && ((mode == "smart_blend" && isFiller) || !canTextReply)) {
            val react = if (settings.reactionsEnabled && Regex("(haha|lol|হাহা|😂|🤣)", RegexOption.IGNORE_CASE).containsMatchIn(trimmedLower)) "😂" else ""
            return GroupAiResult(
                action = if (react.isNotEmpty()) "react" else "silent",
                replyText = "",
                reactionEmoji = react,
                shouldQuote = false,
                providerUsed = "offline_rule"
            )
        }

        val prevReplies = turns.filter { it.role == "assistant" }.takeLast(6).map { it.text }
        val timeLapse = buildTimeLapse(turns)
        val ownerLabel = if (settings.ownerName.equals("Sir", true)) "আমি" else settings.ownerName

        val systemPrompt = listOf(
            "CRITICAL IDENTITY CLONE RULE: You are NOT an AI and NOT a bot! You ARE \"$ownerLabel\", chatting directly in first person inside WhatsApp group \"$groupName\".",
            "NEVER say \"স্যার\", \"বট\", or \"অ্যাসিস্ট্যান্ট\". Act 100% like a sharp Bangladeshi friend in the group.",
            "Tone: ${toneInstruction(settings.assistantTone)}",
            "Mode: $mode. ${if (isDirectlyAddressed) "You were directly @mentioned/quoted—DO NOT choose silent." else if (!canTextReply) "Cooldown active—pick ONLY react or silent." else "Choose reply, react, reply_and_react, or silent naturally."}",
            "Keep replies short & punchy (1-2 lines), natural Bangla/Banglish matching the group. Roast/tease logically when funny.",
            "BD Time: ${timeLapse.bdTimeLabel} | ${timeLapse.guidance}",
            if (prevReplies.isNotEmpty()) "Do NOT repeat:\n" + prevReplies.joinToString("\n") { "- \"$it\"" } else "",
            "OUTPUT FORMAT: Return STRICT JSON ONLY: {\"action\":\"reply|react|reply_and_react|silent\",\"replyText\":\"...\",\"reactionEmoji\":\"😂/🔥/💀/❤️/😏/👀/👏/👍 or empty\",\"shouldQuote\":true|false}"
        ).filter { it.isNotBlank() }.joinToString("\n\n")

        val historyText = turns.takeLast(14).joinToString("\n") {
            val who = if (it.role == "user") "Member" else ownerLabel
            "$who: ${it.text}"
        }
        val userPrompt = "Group \"$groupName\" recent:\n$historyText\n\nLatest from \"$senderName\"${if (isDirectlyAddressed) " (MENTIONED YOU)" else ""}:\n\"$incomingText\""

        val (rawJson, provider) = callAiWithFailover(geminiKeys, settings.openRouterKey, settings.geminiModel, systemPrompt, userPrompt)
        if (rawJson.isNotBlank()) {
            val parsed = parseJsonSafe(rawJson)
            if (parsed != null) {
                var action = parsed.optString("action", "silent").lowercase().trim()
                if (action !in setOf("reply", "react", "reply_and_react", "silent")) action = "silent"
                val replyText = parsed.optString("replyText", "").trim()
                val react = if (settings.reactionsEnabled) sanitizeReaction(parsed.optString("reactionEmoji", "")) else ""
                val quote = parsed.optBoolean("shouldQuote", isDirectlyAddressed)
                if (!canTextReply && !isDirectlyAddressed && (action == "reply" || action == "reply_and_react")) {
                    action = if (react.isNotEmpty()) "react" else "silent"
                }
                if ((action == "reply" || action == "reply_and_react") && replyText.isBlank()) {
                    action = if (react.isNotEmpty()) "react" else "silent"
                }
                return GroupAiResult(
                    action = action,
                    replyText = if (action == "reply" || action == "reply_and_react") replyText else "",
                    reactionEmoji = if (action == "react" || action == "reply_and_react") react else "",
                    shouldQuote = quote,
                    providerUsed = provider
                )
            }
        }

        if (isDirectlyAddressed || (mode == "active_chat" && canTextReply)) {
            return GroupAiResult(
                action = if (settings.reactionsEnabled) "reply_and_react" else "reply",
                replyText = "হাহা $senderName, কথাটা বেশ জমলো কিন্তু! আসল ব্যাপারটা কী বলো তো? 😎",
                reactionEmoji = if (settings.reactionsEnabled) "👀" else "",
                shouldQuote = true,
                providerUsed = "offline_emotion"
            )
        }
        return GroupAiResult("silent", "", "", false, "offline_emotion")
    }

    fun askDirectAi(settings: BotSettings, geminiKeys: List<String>, prompt: String): String {
        val sys = "You are a concise, helpful assistant inside WhatsApp. Answer clearly in the user's language in short WhatsApp-friendly paragraphs."
        val (raw, _) = callAiWithFailover(geminiKeys, settings.openRouterKey, settings.geminiModel, sys, prompt, expectJson = false)
        return raw.ifBlank { "AI API Key কনফিগার করা নেই অথবা সাময়িক নেটওয়ার্ক সমস্যা হয়েছে। Settings থেকে Gemini Key দিন।" }
    }

    private fun sanitizeReaction(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        if (clean in VALID_REACTIONS) return clean
        val first = clean.take(2)
        return if (first.any { Character.getType(it) == Character.SURROGATE.toInt() }) first else ""
    }

    private fun parseJsonSafe(raw: String): JSONObject? {
        val stripped = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = stripped.indexOf('{')
        val end = stripped.lastIndexOf('}')
        if (start == -1 || end <= start) return null
        return try {
            JSONObject(stripped.substring(start, end + 1))
        } catch (_: Exception) {
            null
        }
    }

    private fun callAiWithFailover(
        geminiKeys: List<String>,
        openRouterKey: String,
        model: String,
        systemInstruction: String,
        userPrompt: String,
        expectJson: Boolean = true
    ): Pair<String, String> {
        if (geminiKeys.isNotEmpty()) {
            val count = geminiKeys.size
            val startIdx = (keyIndex.getAndIncrement() and 0x7fffffff) % count
            for (offset in 0 until count) {
                val slotNum = ((startIdx + offset) % count) + 1
                val key = geminiKeys[slotNum - 1]
                val pct = 35 + ((offset * 40) / count)
                reportAiProgress(pct, 3, "AI processing via Gemini Key #$slotNum ($model)...")
                val res = callGeminiRest(key, model, systemInstruction, userPrompt, expectJson)
                if (res.isNotBlank()) {
                    reportAiProgress(95, 1, "AI response ready (Gemini Key #$slotNum)")
                    return res to "gemini_k$slotNum"
                }
            }
        }
        if (openRouterKey.isNotBlank()) {
            reportAiProgress(78, 3, "Gemini busy -> Failover to OpenRouter...")
            val res = callOpenRouterRest(openRouterKey, systemInstruction, userPrompt)
            if (res.isNotBlank()) {
                reportAiProgress(95, 1, "AI response ready (OpenRouter)")
                return res to "openrouter"
            }
        }
        reportAiProgress(90, 1, "Using local offline emotion fallback")
        return "" to "offline_emotion"
    }

    private fun callGeminiRest(
        apiKey: String,
        model: String,
        systemInstruction: String,
        userPrompt: String,
        expectJson: Boolean
    ): String {
        var conn: HttpURLConnection? = null
        return try {
            val cleanModel = model.ifBlank { "gemini-2.5-flash" }
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$apiKey")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 9000
                readTimeout = 14000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            val body = JSONObject().apply {
                put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction))))
                put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))))
                if (expectJson) {
                    put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
                }
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            if (conn.responseCode !in 200..299) return ""
            val responseText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val json = JSONObject(responseText)
            json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text", "")
                ?.trim()
                .orEmpty()
        } catch (_: Exception) {
            ""
        } finally {
            conn?.disconnect()
        }
    }

    private fun callOpenRouterRest(apiKey: String, systemInstruction: String, userPrompt: String): String {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://openrouter.ai/api/v1/chat/completions")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 9000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
            val messages = JSONArray()
                .put(JSONObject().put("role", "system").put("content", systemInstruction))
                .put(JSONObject().put("role", "user").put("content", userPrompt))
            val body = JSONObject()
                .put("model", "google/gemini-2.0-flash-exp:free")
                .put("messages", messages)
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            if (conn.responseCode !in 200..299) return ""
            val responseText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val json = JSONObject(responseText)
            json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content", "")
                ?.trim()
                .orEmpty()
        } catch (_: Exception) {
            ""
        } finally {
            conn?.disconnect()
        }
    }

    private fun offlineDmFallback(
        incomingText: String,
        settings: BotSettings,
        timeLapse: TimeLapseInfo,
        prevReplies: List<String>,
        policy: ContactPolicy?
    ): String {
        val lower = incomingText.lowercase()
        val prevLower = prevReplies.map { it.lowercase().trim() }.toSet()
        fun pick(list: List<String>): String? = list.firstOrNull { it.lowercase().trim() !in prevLower }

        if (policy?.mode == "long_engage") {
            pick(listOf(
                "শুনতে বেশ ইন্টারেস্টিং লাগছে তো! 😌 এই ব্যাপারটা নিয়ে একটু বিস্তারিত বলুন না—আপনার মতামত শুনতে চাই।",
                "বাহ দারুণ! আমি মন দিয়েই শুনছি—তারপর কী হলো বলুন দেখি? ✨"
            ))?.let { return it }
        }
        if (Regex("(miss|ভালোবাস|love|jaan|cute|sweet)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "ইশ! এত মিস করলে তো ${settings.ownerName} কাজ ফেলে চলে আসবেন 😉✨ আমি ওনার কাছে মেসেজ পৌঁছে দিচ্ছি!",
                "আপনার মিষ্টি বার্তাটি ${settings.ownerName}-এর ইনবক্সে সেভ করে রাখলাম ✨ ফ্রি হলেই নক দেবেন।"
            ))?.let { return it }
        }
        if (timeLapse.isLateNight) {
            pick(listOf(
                "এত গভীর রাতেও জেগে আছেন দেখছি! 🌙✨ ${settings.ownerName} বিশ্রামে/কাজে আছেন, তবে মেসেজটা নোট করে রাখলাম।",
                "রাত অনেক হয়ে গেছে কিন্তু 😉 জরুরি কথা থাকলে লিখে রাখতে পারেন, সকালেই দেখে নেবেন।"
            ))?.let { return it }
        }
        return pick(listOf(
            "${settings.ownerName} এখন কাজের চাপে ব্যস্ত আছেন, তবে আপনার মেসেজটি যত্ন করে নোট করে রাখলাম ✨ ফ্রি হওয়ামাত্রই রিপ্লাই দেবেন।",
            "হাজির আছি! ${settings.ownerName} অনলাইনে ফিরলেই আপনার বার্তা দেখে নক করবেন 😌"
        )) ?: "আপনার মেসেজটি নোট করা হয়েছে—${settings.ownerName} ফ্রি হলেই যোগাযোগ করবেন ✨"
    }
}
