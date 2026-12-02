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
        """((?:https?://|ftp://|www\.)\S+|\b(?:t\.me|wa\.me|chat\.whatsapp\.com|whatsapp\.com|youtube\.com|youtu\.be|fb\.watch|fb\.me|fb\.com|facebook\.com|l\.facebook\.com|m\.facebook\.com|instagram\.com|instagr\.am|tiktok\.com|vm\.tiktok\.com|vt\.tiktok\.com|x\.com|twitter\.com|discord\.gg|discord\.com|t\.co|bit\.ly|tinyurl\.com|cutt\.ly|rb\.gy|shorturl\.at|goo\.gl|is\.gd|ow\.ly|lnkd\.in|t\.ly)\S*|\b(?:[a-z0-9-]+\.)+(?:com|net|org|edu|gov|info|biz|io|co|ai|me|tv|app|dev|xyz|site|online|link|top|club|shop|store|live|pro|vip|click|buzz|tech|cloud|page|space|fun|cc|ws|gg|ly|tk|ml|ga|cf|gq|bd|in|uk|us|ca|au|de|ru|pk|my|sg|ae|sa|id|ph|vn|th|to|so|icu)(?:\.[a-z]{2,4})?(?:/\S*|\?\S*|#\S*|\b)|\b\d{1,3}(?:\.\d{1,3}){3}(?::\d{2,5})?(?:/\S*)?)""",
        RegexOption.IGNORE_CASE
    )
    private val SPACED_DOMAIN_REGEX = Regex(
        """\b[a-z0-9-]{2,}\s*\.\s*(?:com|net|org|bd|xyz|io|me|ly|gg|info|site|online|link|top|shop|store)\b""",
        RegexOption.IGNORE_CASE
    )
    private val keyIndex = AtomicInteger(0)

    @Volatile
    var progressReporter: ((percent: Int, etaSec: Int, detail: String) -> Unit)? = null

    @Volatile
    var errorReporter: ((String) -> Unit)? = null

    private fun reportAiProgress(percent: Int, etaSec: Int, detail: String) {
        progressReporter?.invoke(percent, etaSec, detail)
    }

    private fun reportAiError(msg: String) {
        errorReporter?.invoke(msg)
    }

    fun testApiKeys(
        geminiKeys: List<String>,
        openRouterKey: String,
        model: String,
        onProgress: (percent: Int, etaSec: Int, detail: String) -> Unit
    ): String {
        val total = geminiKeys.size + if (openRouterKey.isNotBlank()) 1 else 0
        if (total == 0) {
            onProgress(100, 0, "No API keys (Offline Smart Engine active)")
            return "No API keys configured (Offline Smart Engine active). Add Gemini Key #1 for full AI."
        }
        val results = mutableListOf<String>()
        var done = 0
        for ((idx, key) in geminiKeys.withIndex()) {
            val pct = ((done * 90) / total).coerceIn(10, 95)
            onProgress(pct, (total - done) * 2, "Testing Gemini Key #${idx + 1}...")
            val t0 = System.currentTimeMillis()
            val (out, errNote) = callGeminiRestDetailed(key, model, "Reply OK", "Say OK", expectJson = false)
            val ms = System.currentTimeMillis() - t0
            results.add(if (out.isNotBlank()) "Key#${idx + 1}: OK (${ms}ms)" else "Key#${idx + 1}: FAIL ($errNote)")
            done += 1
        }
        if (openRouterKey.isNotBlank()) {
            val pct = ((done * 90) / total).coerceIn(10, 95)
            onProgress(pct, 2, "Testing OpenRouter Key...")
            val t0 = System.currentTimeMillis()
            val (out, errNote) = callOpenRouterRestDetailed(openRouterKey, "Reply OK", "Say OK")
            val ms = System.currentTimeMillis() - t0
            results.add(if (out.isNotBlank()) "OpenRouter: OK (${ms}ms)" else "OpenRouter: FAIL ($errNote)")
        }
        val summary = results.joinToString(" | ")
        onProgress(100, 0, summary)
        return summary
    }

    fun containsLink(text: String): Boolean {
        if (text.isBlank()) return false
        return LINK_REGEX.containsMatchIn(text) || SPACED_DOMAIN_REGEX.containsMatchIn(text)
    }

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
            replyText = offlineDmFallback(contactName, incomingText, settings, timeLapse, prevAssistant, policy, isStoryReply),
            reactionEmoji = pickOfflineReaction(incomingText, settings.reactionsEnabled),
            providerUsed = "offline_smart"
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
        canTextReply: Boolean,
        effectiveGroupRule: String = settings.groupCustomRule
    ): GroupAiResult {
        val mode = settings.groupAiMode
        if (mode == "mention_only" && !isDirectlyAddressed) {
            return GroupAiResult("silent", "", "", false, "offline_rule")
        }

        val trimmedLower = incomingText.trim().lowercase()
        val isFiller = trimmedLower.length <= 2 ||
            Regex("^(ok|okay|hmm+|hm+|ha+|ji|accha|lol|lmao|haha+|k|kk|ঠিক আছে|হুম+|ওকে|হাহা+)$", RegexOption.IGNORE_CASE).matches(trimmedLower)

        if (!isDirectlyAddressed && ((mode == "smart_blend" && isFiller) || !canTextReply)) {
            val react = if (settings.reactionsEnabled) pickOfflineReaction(trimmedLower, true) else ""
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
            "Address \"$senderName\" individually and logically when appropriate so each group member feels directly answered.",
            if (effectiveGroupRule.isNotBlank()) "OWNER CUSTOM GROUP RULE (MUST OBEY):\n$effectiveGroupRule" else "",
            "STRICT LOGIC & CONTINUITY RULES:\n${settings.strictLogicRules}",
            "Tone: ${toneInstruction(settings.assistantTone)}",
            "Mode: $mode. ${if (isDirectlyAddressed) "You were directly @mentioned/quoted—DO NOT choose silent." else if (!canTextReply) "Cooldown active—pick ONLY react or silent." else "Respond naturally and logically to \"$senderName\" (avoid staying silent unless it's spam/noise)."}",
            "Keep replies natural and punchy (1-3 lines), Bangla/Banglish matching the sender.",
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

        if (isDirectlyAddressed || (canTextReply && mode != "mention_only")) {
            val smartReply = offlineGroupFallback(senderName, incomingText, prevReplies, effectiveGroupRule, timeLapse)
            val react = pickOfflineReaction(incomingText, settings.reactionsEnabled)
            return GroupAiResult(
                action = if (react.isNotEmpty()) "reply_and_react" else "reply",
                replyText = smartReply,
                reactionEmoji = react,
                shouldQuote = true,
                providerUsed = "offline_smart"
            )
        }
        return GroupAiResult("silent", "", "", false, "offline_smart")
    }

    fun askDirectAi(settings: BotSettings, geminiKeys: List<String>, prompt: String): String {
        val sys = "You are a concise, helpful assistant inside WhatsApp. Answer clearly in the user's language in short WhatsApp-friendly paragraphs."
        val (raw, _) = callAiWithFailover(geminiKeys, settings.openRouterKey, settings.geminiModel, sys, prompt, expectJson = false)
        return raw.ifBlank { "AI API Key কাজ করেনি বা কনফিগার করা নেই (Live Log দেখুন)। Offline Smart উত্তর:\n" + offlineDmFallback("Sir", prompt, settings, buildTimeLapse(emptyList()), emptyList(), null, false) }
    }

    private fun pickOfflineReaction(text: String, enabled: Boolean): String {
        if (!enabled) return ""
        val lower = text.lowercase()
        return when {
            Regex("(haha|হাহা|😂|🤣|lol|lmao|মজা|হাস)", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "😂"
            Regex("(love|ভালোবাস|miss|❤️|😍|😘|সুন্দর|দারুণ|অসাধারণ)", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "❤️"
            Regex("(fire|অস্থির|বস|সেরা|🔥|💯|জোস)", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "🔥"
            Regex("(sad|কষ্ট|মন খারাপ|😢|😭|দুঃখ)", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "🫂"
            Regex("(thanks|ধন্যবাদ|থ্যাংকস|🙏|👍|ok|ঠিক আছে)", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "👍"
            else -> ""
        }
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
        val candidateModels = listOf(model.ifBlank { "gemini-2.5-flash" }, "gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.0-flash").distinct()
        var lastError = ""

        if (geminiKeys.isNotEmpty()) {
            val count = geminiKeys.size
            val startIdx = (keyIndex.getAndIncrement() and 0x7fffffff) % count
            for (offset in 0 until count) {
                val slotNum = ((startIdx + offset) % count) + 1
                val key = geminiKeys[slotNum - 1]
                for (m in candidateModels) {
                    val pct = 35 + ((offset * 40) / count)
                    reportAiProgress(pct, 3, "AI processing via Gemini Key #$slotNum ($m)...")
                    val (res, err) = callGeminiRestDetailed(key, m, systemInstruction, userPrompt, expectJson)
                    if (res.isNotBlank()) {
                        reportAiProgress(95, 1, "AI response ready (Gemini Key #$slotNum · $m)")
                        return res to "gemini_k$slotNum($m)"
                    }
                    lastError = "Gemini Key#$slotNum ($m): $err"
                    if (err.contains("HTTP 400") && expectJson) {
                        val (retryRes, retryErr) = callGeminiRestDetailed(key, m, systemInstruction, userPrompt, expectJson = false)
                        if (retryRes.isNotBlank()) {
                            reportAiProgress(95, 1, "AI response ready (Gemini Key #$slotNum)")
                            return retryRes to "gemini_k$slotNum"
                        }
                        lastError = "Gemini Key#$slotNum ($m): $retryErr"
                    }
                    if (err.contains("API_KEY_INVALID") || err.contains("HTTP 401") || err.contains("HTTP 403")) {
                        break
                    }
                }
            }
        }
        if (openRouterKey.isNotBlank()) {
            reportAiProgress(78, 3, "Gemini unavailable -> Failover to OpenRouter...")
            val (res, err) = callOpenRouterRestDetailed(openRouterKey, systemInstruction, userPrompt)
            if (res.isNotBlank()) {
                reportAiProgress(95, 1, "AI response ready (OpenRouter)")
                return res to "openrouter"
            }
            lastError = "OpenRouter: $err"
        }
        if (lastError.isNotBlank()) {
            reportAiError("AI API fallback -> $lastError")
        }
        reportAiProgress(90, 1, "Using offline smart engine")
        return "" to "offline_smart"
    }

    private fun callGeminiRestDetailed(
        apiKey: String,
        model: String,
        systemInstruction: String,
        userPrompt: String,
        expectJson: Boolean
    ): Pair<String, String> {
        var conn: HttpURLConnection? = null
        return try {
            val cleanModel = model.ifBlank { "gemini-2.5-flash" }
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$apiKey")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 9000
                readTimeout = 15000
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
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = try {
                    conn.errorStream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
                } catch (_: Exception) { "" }
                val shortErr = errBody.replace(Regex("""\s+"""), " ").take(140)
                return "" to "HTTP $code ${shortErr.ifBlank { "" }}".trim()
            }
            val responseText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val json = JSONObject(responseText)
            val txt = json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text", "")
                ?.trim()
                .orEmpty()
            if (txt.isEmpty()) "" to "Empty/Blocked candidate" else txt to ""
        } catch (e: Exception) {
            "" to (e.message ?: "Network error")
        } finally {
            conn?.disconnect()
        }
    }

    private fun callOpenRouterRestDetailed(apiKey: String, systemInstruction: String, userPrompt: String): Pair<String, String> {
        val orModels = listOf("openrouter/free", "meta-llama/llama-3.3-70b-instruct:free", "google/gemini-2.0-flash-001")
        var lastErr = "Error"
        for (m in orModels) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("https://openrouter.ai/api/v1/chat/completions")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 9000
                    readTimeout = 16000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
                val messages = JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemInstruction))
                    .put(JSONObject().put("role", "user").put("content", userPrompt))
                val body = JSONObject()
                    .put("model", m)
                    .put("messages", messages)
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val errBody = try {
                        conn.errorStream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
                    } catch (_: Exception) { "" }
                    lastErr = "HTTP $code ($m) ${errBody.take(100)}".trim()
                    continue
                }
                val responseText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                val json = JSONObject(responseText)
                val out = json.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content", "")
                    ?.trim()
                    .orEmpty()
                if (out.isNotBlank()) return out to ""
                lastErr = "Empty response ($m)"
            } catch (e: Exception) {
                lastErr = e.message ?: "Network error"
            } finally {
                conn?.disconnect()
            }
        }
        return "" to lastErr
    }

    private fun offlineDmFallback(
        contactName: String,
        incomingText: String,
        settings: BotSettings,
        timeLapse: TimeLapseInfo,
        prevReplies: List<String>,
        policy: ContactPolicy?,
        isStoryReply: Boolean
    ): String {
        val lower = incomingText.lowercase()
        val prevLower = prevReplies.map { it.lowercase().trim() }.toSet()
        val who = if (contactName.isNotBlank() && !contactName.startsWith("+") && contactName != "Friend") "$contactName, " else ""
        fun pick(list: List<String>): String? = list.firstOrNull { it.lowercase().trim() !in prevLower }

        if (isStoryReply) {
            pick(listOf(
                "${who}স্ট্যাটাসটা দারুণ হয়েছে তো! ✨👀",
                "${who}বাহ, বেশ সুন্দর পোস্ট দিয়েছেন তো! 😌✨",
                "স্ট্যাটাস দেখে ভালো লাগলো ${who.trimEnd(',', ' ')} 🔥"
            ))?.let { return it }
        }

        if (policy?.mode == "long_engage") {
            pick(listOf(
                "${who}শুনতে বেশ ইন্টারেস্টিং লাগছে তো! 😌 এই ব্যাপারটা নিয়ে আরেকটু বিস্তারিত বলুন না—আপনার আসল মতামত শুনতে চাই।",
                "${who}বাহ দারুণ! আমি মন দিয়েই শুনছি—তারপর কী হলো বলুন দেখি? ✨"
            ))?.let { return it }
        }

        if (Regex("(টাকা|ধার|লোন|loan|tk|invest|বিনিয়োগ|ফ্ল্যাট|বাসা ভাড়া|রুম ভাড়া|মেস)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "${who}দুঃখিত, ${settings.ownerName} টাকা ধার, অজানা বিনিয়োগ বা বাসা/রুম ভাড়ার বিষয়ে কোনো কাজ করেন না। এ ব্যাপারে সরাসরি ওনাকে জানালেও একই উত্তর পাবেন।",
                "আসলে ${settings.ownerName}-এর পলিসি অনুযায়ী এই ধরনের আর্থিক বা বাসা-ভাড়া সংক্রান্ত অনুরোধ নেওয়া হয় না। আশা করি বিষয়টি বুঝবেন।"
            ))?.let { return it }
        }

        if (Regex("(assalamu|salam|সালাম|আসসালামু)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "ওয়ালাইকুম আসসালাম $who কেমন আছেন? বলুন, কীভাবে সাহায্য করতে পারি? 😊",
                "ওয়ালাইকুম আসসালাম! জি বলুন, ${settings.ownerName} একটু ব্যস্ত আছেন—কাজের কথাটা এখানে বলে রাখতে পারেন।"
            ))?.let { return it }
        }

        if (Regex("(hi+|hello+|hey+|হাই|হ্যালো|নমস্কার|কেমন আছ|kemon acho|ki khobor|কি খবর|কি অবস্থা)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "হ্যালো ${who}আলহামদুলিল্লাহ ভালো আছি! আপনি কেমন আছেন? আজকের দিনটা কেমন যাচ্ছে? ✨",
                "এইতো ${who}চলছে বেশ! আপনি কেমন আছেন, আর হঠাৎ কোনো দরকার ছিল নাকি? 😌",
                "হাই ${who}সব ঠিকঠাক! বলুন কী নিয়ে কথা বলতে চাইছিলেন?"
            ))?.let { return it }
        }

        if (Regex("(কে তুমি|আপনি কে|বট নাকি|who are you|bot|ai নাকি|নাম কি)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "আমি ${settings.ownerName}-এর পার্সোনাল অ্যাসিস্ট্যান্ট বলছি। উনি কাজের ব্যস্ততায় থাকলে আমিই জরুরি মেসেজগুলো সামলাই আর ওনাকে পৌঁছে দিই ✨",
                "আমি ${settings.ownerName}-এর পক্ষ থেকে কথা বলছি। আপনার জরুরি কোনো বার্তা থাকলে বলুন, ওনাকে জানিয়ে দেব।"
            ))?.let { return it }
        }

        if (Regex("(কোথায়|kothay|কি কর|ki kor|ব্যস্ত|busy|call|কল)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "${settings.ownerName} এই মুহূর্তে একটি জরুরি কাজে ব্যস্ত আছেন। কল ধরার সময় হলে উনি নিজেই আপনাকে কল ব্যাক করবেন 👍",
                "এখন একটু কাজের চাপে আছেন, তাই সাথে সাথে কথা বলা যাচ্ছে না। আসল বিষয়টা লিখে রাখুন—ফ্রি হয়েই দেখবেন।"
            ))?.let { return it }
        }

        if (Regex("(miss|ভালোবাস|love|jaan|cute|sweet|মন খারাপ|কষ্ট|রাগ)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "ইশ! আপনার মেসেজের অনুভূতিটা সত্যিই ছুঁয়ে গেল 😉✨ আমি ${settings.ownerName}-কে আপনার কথাটা গুরুত্ব দিয়ে পৌঁছে দিচ্ছি!",
                "${who}মন খারাপ বা রাগ করে থাকবেন না প্লিজ 😌 ${settings.ownerName} ফ্রি হওয়ামাত্রই আপনার সাথে মন খুলে কথা বলবেন।"
            ))?.let { return it }
        }

        if (Regex("(thanks|ধন্যবাদ|থ্যাংকস|thank you)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "স্বাগতম ${who.trimEnd(',', ' ')}! কোনো কিছু লাগলে নিঃসংকোচে নক দেবেন ✨",
                "অনেক ধন্যবাদ আপনাকেও! ভালো থাকবেন 😊"
            ))?.let { return it }
        }

        if (incomingText.contains("?") || Regex("(কেন|কিভাবে|কখন|কয়টা|কোন|হবে|পারব|please|প্লিজ)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "${who}আপনার প্রশ্ন/বিষয়টি নোট করে নিলাম। ${settings.ownerName} এখন কাজের মাঝে আছেন—দেখেই একদম সঠিক ও যুক্তিযুক্ত উত্তরটা দেবেন 👍",
                "বিষয়টা বুঝলাম ${who.trimEnd(',', ' ')}। আরেকটু বিস্তারিত লিখে রাখুন তো, যাতে ${settings.ownerName} দেখামাত্র সরাসরি সমাধান দিতে পারেন।"
            ))?.let { return it }
        }

        if (timeLapse.isLateNight) {
            pick(listOf(
                "এত গভীর রাতেও জেগে আছেন দেখছি! 🌙✨ ${settings.ownerName} বিশ্রামে আছেন, জরুরি কথা থাকলে লিখে রাখুন—সকালেই দেখে নেবেন।",
                "রাত অনেক হয়ে গেছে কিন্তু 😉 কথাটা নোট করে রাখলাম, সময়মতো রিপ্লাই পাবেন।"
            ))?.let { return it }
        }

        return pick(listOf(
            "${who}${settings.ownerName} এখন কাজে ব্যস্ত আছেন, তবে আপনার মেসেজটি যত্ন করে নোট করে রাখলাম ✨ ফ্রি হওয়ামাত্রই রিপ্লাই দেবেন।",
            "জি বুঝেছি! ${settings.ownerName} অনলাইনে ফিরলেই আপনার বার্তা দেখে নক করবেন 😌",
            "${who}আপনার কথাটি পৌঁছে দেওয়া হবে। জরুরি কিছু হলে সংক্ষেপে লিখে রাখতে পারেন 👍"
        )) ?: "আপনার মেসেজটি নোট করা হয়েছে—${settings.ownerName} ফ্রি হলেই যোগাযোগ করবেন ✨"
    }

    private fun offlineGroupFallback(
        senderName: String,
        incomingText: String,
        prevReplies: List<String>,
        effectiveGroupRule: String,
        timeLapse: TimeLapseInfo
    ): String {
        val lower = incomingText.lowercase()
        val prevLower = prevReplies.map { it.lowercase().trim() }.toSet()
        fun pick(list: List<String>): String? = list.firstOrNull { it.lowercase().trim() !in prevLower }
        val cleanName = senderName.ifBlank { "বন্ধু" }

        if (Regex("(assalamu|salam|সালাম)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "ওয়ালাইকুম আসসালাম $cleanName ভাই! কী অবস্থা সবার?",
                "ওয়ালাইকুম আসসালাম $cleanName! গ্রুপে এসে ভালো করেছো ✨"
            ))?.let { return it }
        }
        if (Regex("(কেমন আছ|কি খবর|hi+|hello+|হাই|হ্যালো)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "এইতো $cleanName, আলহামদুলিল্লাহ ভালো! তোমার কী অবস্থা বলো?",
                "হ্যালো $cleanName! আজকের আড্ডায় কী নিয়ে আলোচনা চলছে? 😎"
            ))?.let { return it }
        }
        if (incomingText.contains("?") || Regex("(কেন|কিভাবে|কখন|সত্যি|আসল|ব্যাপার|যুক্তি|ভুল|ঠিক)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "$cleanName, তোমার কথাটার পেছনে কিন্তু যুক্তি আছে—তবে আরেকটু ভেবে দেখো, দুই দিক থেকেই ব্যাপারটা আলাদা হতে পারে 🤔",
                "ভালো প্রশ্ন তুলেছো $cleanName! পুরো বিষয়টা পরিষ্কার করে বলো তো, সবাই মিলে লজিক ধরে দেখি।",
                "$cleanName, কথাটা একদিক থেকে ঠিক মনে হলেও বাস্তব দিকটাও মাথায় রাখতে হবে কিন্তু 😌"
            ))?.let { return it }
        }
        if (Regex("(haha|হাহা|😂|🤣|lol|মজা)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "হাহা $cleanName, তুমি পারোও বটে! 😂",
                "$cleanName আজকে পুরো মুডে আছে দেখছি 🤣🔥"
            ))?.let { return it }
        }
        if (timeLapse.isLateNight) {
            pick(listOf(
                "$cleanName এত রাতেও গ্রুপে পাহারা দিচ্ছ নাকি? 🌙😂",
                "রাত অনেক হলো $cleanName, কালকে আবার বড় আলোচনা হবে! ✨"
            ))?.let { return it }
        }
        return pick(listOf(
            "$cleanName, তোমার পয়েন্টটা ইন্টারেস্টিং—আরেকটু গুছিয়ে বলো তো শুনি! 😎",
            "আরে $cleanName, এটা বেশ কাজের কথা বলেছো! বাকিদের মতামত কী? 👀",
            "$cleanName, ঠিক ধরেছো—বিষয়টা নিয়ে একটু গভীরে ভাবলেই আসল উত্তর পাওয়া যাবে ✨"
        )) ?: "$cleanName, তোমার কথাটা বেশ জমলো! বাকি কথা শুনি 😌"
    }
}
