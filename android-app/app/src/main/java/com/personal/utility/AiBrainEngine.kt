package com.personal.utility

import android.util.Base64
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

    fun shouldUseSmartApiForMessage(
        settings: BotSettings,
        geminiKeys: List<String>,
        incomingText: String,
        hasCustomDirectives: Boolean = false
    ): Boolean {
        if (geminiKeys.isEmpty() && settings.openRouterKey.isBlank()) return false
        if (!settings.zeroTokenMode) return true
        if (!settings.smartHybridAgent) return false
        if (hasCustomDirectives) return true

        val trimmed = incomingText.trim().lowercase()
        val isSimpleFiller = trimmed.length <= 28 && Regex(
            """^(?:ok+|okay|hmm+|hm+|ha+|ji|accha|lol|lmao|haha+|k|kk|hi+|hello+|hey+|হাই|হ্যালো|হুম+|ওকে|আচ্ছা|ঠিক আছে|হাহা+|কেমন আছ[োাে]?|কেমন আছেন|সালাম|আসসালামু\s*আলাইকুম|ধন্যবাদ|thanks|bye|গুড\s*নাইট|good\s*night)[\s!.,।?]*$""",
            RegexOption.IGNORE_CASE
        ).matches(trimmed)
        if (isSimpleFiller) return false

        val hasQuestionOrRichContext = incomingText.length >= 35 ||
            incomingText.contains("?") ||
            incomingText.contains("[Photo") ||
            incomingText.contains("[Video") ||
            incomingText.contains("[Document:") ||
            incomingText.contains("Spoken Audio:") ||
            incomingText.contains("Transcript:") ||
            Regex("""(?:কেন|কিভাবে|কীভাবে|কখন|কোথায়|কোনটা|কত|explain|why|how|what|when|help|সমস্যা|প্লিজ|please|যুক্তি|ভালো\s*মন্দ)""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
        return hasQuestionOrRichContext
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
        "warm_polite", "polite" -> "Warm, heartfelt, caring, humble, and helpful in natural Bengali/Banglish/English."
        "executive_formal", "formal" -> "Crisp, respectful, executive assistant demeanor—concise, polite, and clear."
        "sharp_shut_down", "sharp" -> "Confident, sharp-tongued, and logical—firmly counter flawed arguments and shut down time-wasters politely."
        "debate" -> "Sharp-minded, witty, and fiercely logical—give clear rational counter-arguments, ask probing questions, and politely win debates with facts and reasoning."
        "flirt", "witty_flirty" -> "Emotionally expressive, charming, playfully witty, and softly flirtatious/teasing with genuine human warmth and tasteful emojis (😉, ✨, 😌, 🤭)."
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

    fun generateStarterMessage(
        settings: BotSettings,
        geminiKeys: List<String>,
        targetName: String,
        instructionText: String,
        desiredStyle: String,
        starterHint: String,
        honorific: String = "",
        customNickname: String = "",
        dynamicDirectives: String = ""
    ): String {
        val cleanName = targetName.takeIf { it.isNotBlank() && !it.startsWith("+") && it != "Friend" }.orEmpty()
        val greetingLead = starterHint.trim().ifBlank { "হাই" }
        val styleNote = toneInstruction(desiredStyle.ifBlank { settings.assistantTone })
        val effHonorific = honorific.ifBlank {
            when (desiredStyle) {
                "flirt" -> "তুমি"
                "formal" -> "স্যার"
                "polite" -> "আপনি"
                else -> "তুমি"
            }
        }
        val nick = customNickname.trim()

        if ((!settings.zeroTokenMode || settings.smartHybridAgent) && (geminiKeys.isNotEmpty() || settings.openRouterKey.isNotBlank())) {
            val sys = listOf(
                "You are messaging $targetName on WhatsApp acting directly as a charming human (${settings.ownerName}).",
                "Tone: $styleNote",
                "MANDATORY ADDRESS: Use \"$effHonorific\"${if (nick.isNotBlank()) " and affectionately call them \"$nick\"" else ""}. NEVER call peers \"স্যার\".",
                if (dynamicDirectives.isNotBlank()) dynamicDirectives else "",
                "Owner's exact command: $instructionText",
                if (starterHint.isNotBlank()) "MUST open with or include: \"$starterHint\"" else "",
                "Write ONLY 1 natural, human WhatsApp opening message in Bangla/Banglish (1-2 lines). No markdown, no quotes, no explanation."
            ).filter { it.isNotBlank() }.joinToString("\n")
            val (raw, _) = callAiWithFailover(
                geminiKeys, settings.openRouterKey, settings.geminiModel,
                sys, "Write the exact first WhatsApp message to $targetName now.", expectJson = false
            )
            val cleaned = raw.trim().trim('"', '“', '”')
            if (cleaned.isNotBlank() && cleaned.length <= 320) return cleaned
        }

        val callName = when {
            nick.isNotBlank() -> " $nick"
            cleanName.isNotEmpty() -> " $cleanName"
            else -> ""
        }
        return when (desiredStyle) {
            "flirt" -> when (effHonorific) {
                "তুই" -> "$greetingLead$callName! 😉 হঠাৎ তোর কথা মনে পড়ে গেল—কেমন আছিস আজকে? ব্যস্ত না থাকলে একটু গল্প কর ✨"
                else -> "$greetingLead$callName! 😉 হঠাৎ তোমার কথা মনে পড়লো—কেমন আছো আজকে? ব্যস্ত না থাকলে একটু গল্প করি? ✨"
            }
            "debate" -> when (effHonorific) {
                "তুই" -> "$greetingLead$callName! কেমন আছিস? একটা সিরিয়াস বিষয়ে তোর যুক্তি শুনতে চাচ্ছিলাম—সময় হবে একটু? 🤔"
                "আপনি", "স্যার" -> "$greetingLead$callName! কেমন আছেন? একটি বিষয় নিয়ে আপনার যৌক্তিক মতামত জানতে চাচ্ছিলাম—সময় হবে কি? 🤔"
                else -> "$greetingLead$callName! কেমন আছো? একটা সিরিয়াস বিষয়ে তোমার যুক্তি শুনতে চাচ্ছিলাম—সময় হবে একটু? 🤔"
            }
            "polite" -> "$greetingLead$callName, কেমন আছেন? আশা করি ভালো আছেন! একটু কথা বলা যাবে? 😊"
            "formal" -> "$greetingLead$callName, আসসালামু আলাইকুম। একটি প্রয়োজনীয় বিষয়ে আপনার সাথে সংক্ষেপে কথা বলতে চাচ্ছিলাম।"
            else -> when (effHonorific) {
                "তুই" -> if (starterHint.isNotBlank()) "$greetingLead$callName! কেমন আছিস? ✨" else "কিরে$callName! কেমন আছিস? অনেকদিন পর নক দিলাম 😊"
                "আপনি", "স্যার", "আপু" -> if (starterHint.isNotBlank()) "$greetingLead$callName! কেমন আছেন? ✨" else "হ্যালো$callName, কেমন আছেন? আশা করি ভালো আছেন 😊"
                else -> if (starterHint.isNotBlank()) "$greetingLead$callName! কেমন আছো? ✨" else "হাই$callName! কেমন আছো? অনেকদিন পর নক দিলাম 😊"
            }
        }
    }

    fun parseUniversalCommandWithAi(
        settings: BotSettings,
        geminiKeys: List<String>,
        rawCommand: String,
        groupsSummary: String,
        savedContactsSummary: String,
        contextGroupJid: String = ""
    ): JSONObject? {
        return converseAndPlanInSelfChat(
            settings = settings,
            geminiKeys = geminiKeys,
            rawMessage = rawCommand,
            selfChatHistory = emptyList(),
            groupsSummary = groupsSummary,
            savedContactsSummary = savedContactsSummary,
            storiesSummary = "none",
            inboxNotesSummary = "none",
            contextGroupJid = contextGroupJid
        )
    }

    fun converseAndPlanInSelfChat(
        settings: BotSettings,
        geminiKeys: List<String>,
        rawMessage: String,
        selfChatHistory: List<ChatTurn>,
        groupsSummary: String,
        savedContactsSummary: String,
        storiesSummary: String,
        inboxNotesSummary: String,
        contextGroupJid: String = "",
        instructionsSummary: String = "none",
        customSettingsSummary: String = "none",
        schedulesSummary: String = "none",
        vaultSummary: String = "none"
    ): JSONObject? {
        if (geminiKeys.isEmpty() && settings.openRouterKey.isBlank()) return null
        if (settings.zeroTokenMode && !settings.smartHybridAgent) return null

        val bdNowIso = BotConfigStore.formatBdIso()
        val timeInfo = buildTimeLapse(emptyList())
        val liveState = buildString {
            append("BD_Time=$bdNowIso (${timeInfo.bdTimeLabel}), ")
            append("Master=${if (settings.masterEnabled) "ON" else "OFF"}, ")
            append("AutoReply=${if (settings.autoReplyEnabled) "ON" else "OFF"}, ")
            append("GroupAI=${if (settings.groupAiEnabled) "ON(${settings.groupAiMode})" else "OFF"}, ")
            append("StoryAuto=${if (settings.storyAutoEnabled) "ON" else "OFF"}, ")
            append("GlobalAntiLink=${if (settings.antiLinkEnabled) settings.antiLinkAction else "OFF"}, ")
            append("GlobalAntiSticker=${if (settings.antiStickerEnabled) settings.antiStickerAction else "OFF"}, ")
            append("Reactions=${if (settings.reactionsEnabled) "ON" else "OFF"}, ")
            append("VoiceRead=${if (settings.voiceReadEnabled) "ON" else "OFF"}, ")
            append("VoiceReply=${if (settings.voiceReplyEnabled) "ON" else "OFF"}, ")
            append("HumanTyping=${if (settings.humanTypingEnabled) "ON" else "OFF"}, ")
            append("OwnerTakeover=${if (settings.ownerTakeoverEnabled) "${settings.takeoverPauseMin}m" else "OFF"}, ")
            append("StrictAdmin=${if (settings.strictAdminModeration) "ON" else "OFF"}, ")
            append("Skills=${if (settings.skillsEnabled) "ON" else "OFF"}, ")
            append("ZeroToken=${if (settings.zeroTokenMode) "ON" else "OFF"}, ")
            append("SmartHybridAgent=${if (settings.smartHybridAgent) "ON" else "OFF"}, ")
            append("DailyLimit=${settings.dailyLimit}, DmCooldown=${settings.dmCooldownSec}s, GroupCooldown=${settings.groupCooldownSec}s, GroupPeopleCap=${settings.groupMaxPeople}, ")
            append("OwnerName=${settings.ownerName}, Model=${settings.geminiModel}, Tone=${settings.assistantTone}")
        }

        val recentChat = if (selfChatHistory.isNotEmpty()) {
            selfChatHistory.takeLast(24).joinToString("\n") {
                val who = if (it.role == "user") "Owner" else "WaNexus"
                "$who: ${it.text.take(360)}"
            }
        } else "none"

        val sys = """
You are WaNexus Autonomous Co-Pilot — the owner's intelligent, warm, sharp, completely honest Bangladeshi AI agent talking directly with the owner inside their private WhatsApp Self-Chat.
Speak naturally like a trusted human co-pilot in Bengali (আপনি) or matching the owner's Banglish/English.

YOUR AUTONOMOUS CAPABILITIES:
1. Full Settings Control: You have full read/write access to all built-in BotSettings AND can create/update custom named settings via "update_setting".
2. Dynamic Behavioral Instructions: When the owner gives new standing instructions, preferences, tone/reply rules, or contact-specific habits, persist them via "save_instruction" (scope="global" or specific contact phone/name or group target). All future DM/Group/Story replies automatically load and obey them!
3. Exact BD Time Scheduler: When the owner asks to send a message, wish, reminder, or personalized note at a future time (e.g. "রাত ১২টা", "সকাল ৮:৩০", "৩০ মিনিট পর", or ISO BD time), use "schedule_message" with exact BD time ("YYYY-MM-DD HH:mm") or "delayMinutes", plus "message" or "aiPrompt". For recurring daily tasks, set "recurrence":"daily".
4. Persistent Vault & Conversation Memory: You can see recent Self-Chat turns, saved files/notes/photos/videos/documents in the Persistent Vault, and recall previous chats. If the owner asks to save a custom note/instruction, store it via "save_vault_note" or "save_instruction".
5. Natural Spoken/Voice Bengali Understanding: Handle spoken phrasing and voice-typing quirks ("এন্ট্রি লিংক"="antilink", "এন্টি স্টিকার"="antisticker", "ব্যাড ওয়ার্ড"="antibad").
6. Group & Story Operations: Toggle per-group protections, focus rules, knock contacts, or inspect/reply to WhatsApp Stories.
7. STRICT HONESTY & CAPABILITY BOUNDARY: NEVER claim you performed, or emit fake actions for, anything the app cannot actually execute (e.g., placing WhatsApp voice/video calls, regular phone calls/SMS, editing third-party apps, modifying phone OS settings automatically, or building new UI screens at runtime). If asked for an unsupported capability, leave "actions" empty (or execute only the supported parts) and clearly tell the owner honestly in Bengali inside "replyText" that this specific capability requires an app code update.
8. Ambiguity Guard: If a group target is vague ("অমুক গ্রুপ"), do NOT guess blindly or edit Global settings — ask cleanly in "replyText" listing the matching groups from Available Groups.

OUTPUT STRICT JSON ONLY (no markdown fences):
{
  "actions": [
    {
      "type": "update_setting|save_instruction|delete_instruction|toggle_instruction|schedule_message|cancel_schedule|save_vault_note|save_contact|send_dm|knock_all|reply_story|set_contact_rule|set_group_focus|clear_group_focus|set_group_rule|set_honorific|toggle_feature|toggle_group_feature|set_tone|set_model|set_limit|set_cooldown|clear_pause|reply_only",
      "key": "setting key for update_setting (e.g. ownerName, ownerBio, ownerBoundaries, strictLogicRules, assistantTone, groupAiMode, dailyLimit, dmCooldownSec, groupCooldownSec, groupMaxPeople, zeroTokenMode, smartHybridAgent, autoReplyEnabled, groupAiEnabled, storyAutoEnabled, reactionsEnabled, voiceReadEnabled, voiceReplyEnabled, humanTypingEnabled, ownerTakeoverEnabled, takeoverPauseMin, antiLinkEnabled, antiLinkAction, antiStickerEnabled, antiStickerAction, strictAdminModeration, skillsEnabled, or a new custom key)",
      "value": "value string for update_setting / toggle_group_feature / set_tone / set_model / set_limit / set_cooldown",
      "description": "short explanation when creating a new custom setting",
      "scope": "global OR contact name/phone OR group name/JID for save_instruction",
      "title": "short title for save_instruction or save_vault_note",
      "instruction": "full standing rule text for save_instruction",
      "category": "behavior|tone|rule|memory",
      "id": "numeric id string for delete_instruction, toggle_instruction, cancel_schedule",
      "query": "search keyword if id unknown",
      "scheduleTime": "YYYY-MM-DD HH:mm in BD time (Asia/Dhaka) for schedule_message",
      "delayMinutes": 0,
      "recurrence": "once|daily",
      "aiPrompt": "what AI should compose and send when scheduled time arrives",
      "content": "text content for save_vault_note",
      "tags": "comma tags for save_vault_note",
      "phone": "digits if any",
      "name": "person/story sender name if any",
      "msgId": "exact story msgId if known for reply_story",
      "message": "exact literal text to send if provided",
      "style": "flirt|debate|polite|formal|sharp|long_engage|hold_wait|mute_ai|normal",
      "honorific": "তুই|তুমি|আপনি|স্যার|ভাই|আপু|বোন",
      "nickname": "optional pet name",
      "rule": "ongoing rule or instruction",
      "groupTarget": "group JID or #number or name or 'ALL'",
      "excludeOthers": true,
      "feature": "master|autoreply|groupai|reactions|story|antilink|antisticker|antibad|typing|takeover|strictadmin|skills|voiceread|voicereply|zerotoken|smarthybrid",
      "enabled": true,
      "starter": "opening word e.g. হাই"
    }
  ],
  "replyText": "Helpful, conversational, 100% honest Bengali/Banglish response to the owner."
}

LIVE BOT STATE & ALL SETTINGS: $liveState
ACTIVE CUSTOM INSTRUCTIONS: $instructionsSummary
CUSTOM NAMED SETTINGS: $customSettingsSummary
PENDING & RECENT SCHEDULED TASKS: $schedulesSummary
PERSISTENT VAULT & ARCHIVE MATCHES: $vaultSummary
AVAILABLE GROUPS & MODERATION: $groupsSummary
RECENT WHATSAPP STORIES/STATUSES: $storiesSummary
KNOWN CONTACTS: $savedContactsSummary
URGENT INBOX NOTES: $inboxNotesSummary
CONTEXT CHAT: ${contextGroupJid.ifBlank { "Self-Chat" }}
RECENT SELF-CHAT HISTORY:
$recentChat
        """.trimIndent()
        val (raw, _) = callAiWithFailover(geminiKeys, settings.openRouterKey, settings.geminiModel, sys, rawMessage, expectJson = true)
        return parseJsonSafe(raw)
    }

    fun generateDmReply(
        settings: BotSettings,
        geminiKeys: List<String>,
        contactName: String,
        incomingText: String,
        turns: List<ChatTurn>,
        policy: ContactPolicy?,
        isStoryReply: Boolean = false,
        analysis: ConversationAnalysis? = null,
        matchedSkills: List<SkillRecord> = emptyList(),
        dynamicDirectives: String = ""
    ): DmAiResult {
        val prevAssistant = turns.filter { it.role == "assistant" || it.role == "owner" }.takeLast(5).map { it.text }
        val timeLapse = buildTimeLapse(turns)
        val hasMemory = turns.isNotEmpty()
        val useApi = shouldUseSmartApiForMessage(
            settings = settings,
            geminiKeys = geminiKeys,
            incomingText = incomingText,
            hasCustomDirectives = dynamicDirectives.isNotBlank() || !policy?.note.isNullOrBlank()
        )

        if (!useApi) {
            return DmAiResult(
                replyText = offlineDmFallback(contactName, incomingText, settings, timeLapse, prevAssistant, policy, isStoryReply, analysis, matchedSkills),
                reactionEmoji = pickOfflineReaction(incomingText, settings.reactionsEnabled),
                providerUsed = "zero_token_algo"
            )
        }

        val identityRule = if (hasMemory) {
            "IDENTITY & MEMORY VERIFICATION: You ALREADY KNOW \"$contactName\" from the recent messages below. Reply with full continuity."
        } else {
            "IDENTITY & MEMORY VERIFICATION: \"$contactName\" is a first-time/unrecognized contact in memory. Do NOT invent fake past chats; greet warmly as ${settings.ownerName}'s personal assistant."
        }

        val activeTone = when (policy?.mode) {
            "flirt" -> "flirt"
            "debate" -> "debate"
            "polite" -> "polite"
            "formal" -> "formal"
            "sharp" -> "sharp"
            else -> analysis?.recommendedTone ?: settings.assistantTone
        }
        val honorificDirective = if (analysis != null) {
            listOf(
                "ALGORITHM CONTEXT CLASSIFICATION: Category=\"${analysis.category}\" | Mandatory Address/Honorific=\"${analysis.honorific}\" | MirrorSource=\"${analysis.mirrorSource}\" | Mood=\"${analysis.moodTags}\"",
                "HONORIFIC & MIRRORING RULE (STRICT): Always mirror the exact pronoun/address tier \"${analysis.honorific}\" (if 'তুই' use তুই/তোর/আছিস; if 'তুমি' use তুমি/তোমার/আছো; if 'আপনি' use আপনি/আপনার/আছেন; if 'স্যার' keep formal respect; if 'ভাই' use friendly ভাই; if 'আপু' address respectfully as আপু; if 'বোন' care as বোন). NEVER use 'স্যার' unless mandatory address IS 'স্যার'.",
                if (analysis.customNickname.isNotBlank()) "OWNER CUSTOM PET-NAME (MUST MIRROR NATURALLY): Call them \"${analysis.customNickname}\" affectionately!" else "",
                if (analysis.dialectHint.isNotBlank()) "REGIONAL DIALECT HINT: ${analysis.dialectHint}" else "",
                if (analysis.memorySummary.isNotBlank()) "LONGITUDINAL MEMORY SUMMARY: ${analysis.memorySummary}" else ""
            ).filter { it.isNotBlank() }.joinToString("\n")
        } else ""
        val recalledText = if (analysis != null && analysis.recalledOlderTurns.isNotEmpty()) {
            "Recalled Older Archive Context:\n" + analysis.recalledOlderTurns.joinToString("\n") {
                val who = if (it.role == "user") contactName else settings.ownerName
                "$who: ${it.text}"
            }
        } else ""

        val policyDirective = when (policy?.mode) {
            "long_engage" -> "SPECIAL DIRECTIVE (LONG ENGAGE): Keep $contactName engaged in an enjoyable, longer chat${if (policy.note.isNotBlank()) " (Instruction: ${policy.note})" else ""}. Ask 1 inviting follow-up question."
            "flirt" -> "SPECIAL DIRECTIVE (FLIRTING MODE): Owner ordered you to flirt charmingly, playfully, and romantically with $contactName${if (policy.note.isNotBlank()) " (Instruction: ${policy.note})" else ""}. Keep it captivating, natural, and responsive."
            "debate" -> "SPECIAL DIRECTIVE (DEBATE & LOGIC): Owner ordered you to engage $contactName with strong logical counter-arguments and smart reasoning${if (policy.note.isNotBlank()) " (Instruction: ${policy.note})" else ""}."
            "polite" -> "SPECIAL DIRECTIVE (POLITE): Be extra warm, humble, and respectful with $contactName${if (policy.note.isNotBlank()) " (Instruction: ${policy.note})" else ""}."
            "formal" -> "SPECIAL DIRECTIVE (FORMAL): Keep a concise, executive-formal tone with $contactName${if (policy.note.isNotBlank()) " (Instruction: ${policy.note})" else ""}."
            else -> if (!policy?.note.isNullOrBlank()) "SPECIAL OWNER DIRECTIVE FOR $contactName: ${policy?.note}" else ""
        }

        val storyHint = if (isStoryReply) {
            "STORY CONTEXT: The user posted a WhatsApp Story/Status described in the message. React warmly or playfully like a close acquaintance noticing their story."
        } else ""

        val skillsDirective = if (matchedSkills.isNotEmpty()) {
            "ABSORBED SKILLS APPLIED (${matchedSkills.size}):\n" + matchedSkills.joinToString("\n\n") { sk ->
                "[Skill: ${sk.skillName}]\n${sk.content.take(1400)}"
            }
        } else ""

        val systemPrompt = listOf(
            "You are the emotionally expressive, logically sharp, human-like 24/7 WhatsApp Personal Assistant acting for \"${settings.ownerName}\".",
            "Bio: ${settings.ownerBio}",
            "Boundaries: ${settings.ownerBoundaries}",
            "Tone: ${toneInstruction(activeTone)}",
            identityRule,
            honorificDirective,
            recalledText,
            skillsDirective,
            dynamicDirectives,
            "STRICT LOGIC, DEBATE, EMOTION & CONTINUITY RULES:\n${settings.strictLogicRules}",
            "REAL-TIME CLOCK & TIME-LAPSE:\n- BD Time: ${timeLapse.bdTimeLabel}\n- Gap Guidance: ${timeLapse.guidance}",
            policyDirective,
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
            replyText = offlineDmFallback(contactName, incomingText, settings, timeLapse, prevAssistant, policy, isStoryReply, analysis, matchedSkills),
            reactionEmoji = pickOfflineReaction(incomingText, settings.reactionsEnabled),
            providerUsed = "zero_token_algo"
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
        effectiveGroupRule: String = settings.groupCustomRule,
        preferredTone: String = "",
        memberHonorific: String = "",
        matchedSkills: List<SkillRecord> = emptyList(),
        dynamicDirectives: String = ""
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

        val prevReplies = turns.filter { it.role == "assistant" || it.role == "owner" }.takeLast(6).map { it.text }
        val timeLapse = buildTimeLapse(turns)
        val useApi = shouldUseSmartApiForMessage(
            settings = settings,
            geminiKeys = geminiKeys,
            incomingText = incomingText,
            hasCustomDirectives = dynamicDirectives.isNotBlank() || isDirectlyAddressed
        )

        if (!useApi) {
            if (isDirectlyAddressed || (canTextReply && mode != "mention_only")) {
                val smartReply = offlineGroupFallback(senderName, incomingText, prevReplies, effectiveGroupRule, timeLapse, preferredTone, memberHonorific, matchedSkills)
                val react = pickOfflineReaction(incomingText, settings.reactionsEnabled)
                return GroupAiResult(
                    action = if (react.isNotEmpty()) "reply_and_react" else "reply",
                    replyText = smartReply,
                    reactionEmoji = react,
                    shouldQuote = true,
                    providerUsed = "zero_token_algo"
                )
            }
            return GroupAiResult("silent", "", "", false, "zero_token_algo")
        }

        val ownerLabel = if (settings.ownerName.equals("Sir", true)) "আমি" else settings.ownerName
        val effectiveTone = preferredTone.ifBlank { settings.assistantTone }
        val groupSkillsDirective = if (matchedSkills.isNotEmpty()) {
            "APPLIED SKILLS:\n" + matchedSkills.joinToString("\n") { "[${it.skillName}] ${it.content.take(900)}" }
        } else ""

        val systemPrompt = listOf(
            "CRITICAL IDENTITY CLONE RULE: You are NOT an AI and NOT a bot! You ARE \"$ownerLabel\", chatting directly in first person inside WhatsApp group \"$groupName\".",
            "NEVER say \"স্যার\", \"বট\", or \"অ্যাসিস্ট্যান্ট\". Act 100% like a sharp Bangladeshi person in the group.",
            "Address \"$senderName\" individually and logically when appropriate${if (memberHonorific.isNotBlank()) " using natural Bengali honorific \"$memberHonorific\" when fitting" else ""} so each group member feels directly answered.",
            if (effectiveGroupRule.isNotBlank()) "OWNER CUSTOM GROUP RULE (MUST OBEY):\n$effectiveGroupRule" else "",
            dynamicDirectives,
            groupSkillsDirective,
            "STRICT LOGIC & CONTINUITY RULES:\n${settings.strictLogicRules}",
            "Tone: ${toneInstruction(effectiveTone)}",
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
            val smartReply = offlineGroupFallback(senderName, incomingText, prevReplies, effectiveGroupRule, timeLapse, preferredTone, memberHonorific, matchedSkills)
            val react = pickOfflineReaction(incomingText, settings.reactionsEnabled)
            return GroupAiResult(
                action = if (react.isNotEmpty()) "reply_and_react" else "reply",
                replyText = smartReply,
                reactionEmoji = react,
                shouldQuote = true,
                providerUsed = "zero_token_algo"
            )
        }
        return GroupAiResult("silent", "", "", false, "zero_token_algo")
    }

    fun askDirectAi(settings: BotSettings, geminiKeys: List<String>, prompt: String): String {
        if ((!settings.zeroTokenMode || settings.smartHybridAgent) && (geminiKeys.isNotEmpty() || settings.openRouterKey.isNotBlank())) {
            val sys = "You are a concise, helpful assistant inside WhatsApp. Answer clearly in the user's language in short WhatsApp-friendly paragraphs."
            val (raw, _) = callAiWithFailover(geminiKeys, settings.openRouterKey, settings.geminiModel, sys, prompt, expectJson = false)
            if (raw.isNotBlank()) return raw
        }
        val modeNote = if (settings.zeroTokenMode) "⚡ *0-Token Offline Engine* (API খরচ: ০):" else "ℹ️ AI API পাওয়া যায়নি — *Offline Smart Engine*:"
        val pseudoAnalysis = ConversationAnalysis(
            phoneKey = "",
            category = "public_friendly",
            honorific = "আপনি",
            recommendedTone = "warm_polite",
            detectedDialect = "Standard",
            dialectHint = "",
            moodTags = "0-Token",
            memorySummary = "",
            recalledOlderTurns = emptyList(),
            urgentNoteSummary = "",
            confidenceLabel = "public_friendly | আপনি"
        )
        return "$modeNote\n" + offlineDmFallback("", prompt, settings, buildTimeLapse(emptyList()), emptyList(), null, false, pseudoAnalysis)
    }

    fun transcribeAudioWithGemini(
        geminiKeys: List<String>,
        model: String,
        audioBytes: ByteArray,
        mimeType: String
    ): Pair<String, String> {
        if (geminiKeys.isEmpty() || audioBytes.isEmpty()) return "" to "no_key"
        val rawMime = mimeType.substringBefore(';').trim().lowercase(Locale.US)
        val cleanMime = when {
            rawMime.contains("opus") || rawMime.contains("ogg") -> "audio/ogg"
            rawMime.contains("m4a") || rawMime.contains("mp4a") -> "audio/mp4"
            rawMime.contains("x-wav") -> "audio/wav"
            rawMime.isBlank() -> "audio/ogg"
            else -> rawMime
        }
        val b64 = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
        val candidateModels = listOf(model.ifBlank { "gemini-2.5-flash" }, "gemini-2.5-flash", "gemini-2.5-flash-lite").distinct()
        val count = geminiKeys.size
        val startIdx = (keyIndex.getAndIncrement() and 0x7fffffff) % count
        val prompt = "Listen carefully to this WhatsApp voice note and transcribe every spoken word accurately in its exact language (Bangla, Banglish, regional Bangladeshi dialect, or English). Return STRICT JSON ONLY: {\"transcript\":\"...\",\"mood\":\"...\"}"
        var lastErr = "gemini_audio_failed"

        for (offset in 0 until count) {
            val slot = ((startIdx + offset) % count)
            val key = geminiKeys[slot]
            for (m in candidateModels) {
                var conn: HttpURLConnection? = null
                try {
                    val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent?key=$key")
                    conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 9000
                        readTimeout = 20000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    }
                    val parts = JSONArray()
                        .put(JSONObject().put("text", prompt))
                        .put(JSONObject().put("inlineData", JSONObject().put("mimeType", cleanMime).put("data", b64)))
                    val body = JSONObject()
                        .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                        .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
                    val code = conn.responseCode
                    if (code in 200..299) {
                        val responseText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                        val json = JSONObject(responseText)
                        val rawTxt = json.optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                            ?.optJSONObject(0)
                            ?.optString("text", "")
                            ?.trim()
                            .orEmpty()
                        val parsed = parseJsonSafe(rawTxt)
                        val transcript = parsed?.optString("transcript", "")?.trim().orEmpty().ifBlank { rawTxt }
                        if (transcript.isNotBlank()) {
                            return transcript to "gemini_audio_k${slot + 1}"
                        }
                    } else {
                        lastErr = "gemini_audio_http_$code"
                    }
                } catch (e: Exception) {
                    lastErr = "gemini_audio_${e.javaClass.simpleName}"
                } finally {
                    conn?.disconnect()
                }
            }
        }
        reportAiError("Voice Audio Gemini fallback -> $lastErr ($cleanMime)")
        return "" to lastErr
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
        isStoryReply: Boolean,
        analysis: ConversationAnalysis? = null,
        matchedSkills: List<SkillRecord> = emptyList()
    ): String {
        val lower = incomingText.lowercase()
        val prevLower = prevReplies.map { it.lowercase().trim() }.toSet()
        fun pick(list: List<String>): String? = list.firstOrNull { it.lowercase().trim() !in prevLower }

        val cleanContact = contactName.takeIf { it.isNotBlank() && !it.startsWith("+") && it != "Friend" }.orEmpty()
        val honorific = analysis?.honorific?.ifBlank { "আপনি" } ?: "আপনি"
        val category = analysis?.category.orEmpty()
        val petName = analysis?.customNickname?.trim().orEmpty()
        val intent = analysis?.intentTag.orEmpty()
        val ownerLabel = if (settings.ownerName.equals("Sir", true)) "উনি" else settings.ownerName

        // Exact form of address: custom pet-name (e.g. "জান সোনা পাখি ময়না") > contact name + relational tag > plain honorific
        val addressTag = when {
            petName.isNotBlank() -> petName
            honorific == "স্যার" -> "স্যার"
            honorific == "আপু" -> if (cleanContact.isNotEmpty() && !cleanContact.contains("আপু")) "$cleanContact আপু" else "আপু"
            honorific == "বোন" -> if (cleanContact.isNotEmpty() && !cleanContact.contains("বোন")) "$cleanContact বোন" else "বোন"
            honorific == "ভাই" -> if (cleanContact.isNotEmpty() && !cleanContact.contains("ভাই")) "$cleanContact ভাই" else "ভাই"
            else -> cleanContact
        }
        val callPrefix = if (addressTag.isNotEmpty()) "$addressTag, " else ""
        val callSuffix = if (addressTag.isNotEmpty()) " $addressTag" else ""

        // Extract memory & dialect touches (zero-token contextual awareness)
        val recallSnippet = analysis?.recalledOlderTurns?.lastOrNull()?.text
            ?.replace(Regex("""\s+"""), " ")?.trim()?.take(42).orEmpty()
        val dialectHint = analysis?.dialectHint.orEmpty()
        val skillHint = matchedSkills.firstOrNull { it.skillKey != "builtin_bangla_64_dialect_skill" }
            ?.description?.trim()?.take(65).orEmpty()

        val cleanMediaBody = incomingText
            .replace(Regex("""\[Replying to "[^"]+"\]\s*"""), "")
            .trim()
        val quotedTarget = Regex("""\[Replying to "([^"]+)"\]""").find(incomingText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val mediaCaption = Regex("""Caption:\s*"([^"]+)"""").find(incomingText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val videoSpoken = Regex("""Spoken Audio:\s*"([^"]+)"""").find(incomingText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val visionDesc = Regex("""Vision:\s*([^\]]+?)(?:\s*Caption:|])""").find(incomingText)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        // Strict Pronoun Grammar Helpers:
        // Tier 1: তুই (Peer/Tui)
        // Tier 2: তুমি (Flirt / Close Tumi)
        // Tier 3: আপনি / স্যার / আপু / ভাই / বোন (Respectful / Official / Client)
        val isTui = honorific == "তুই"
        val isTumi = honorific == "তুমি" || honorific == "বোন"
        val isSir = honorific == "স্যার" || category == "official"

        if (isStoryReply) {
            val isPhotoStory = incomingText.contains("[Story Photo")
            val isVideoStory = incomingText.contains("[Story Video")
            val isAudioStory = incomingText.contains("[Story (Voice Note")
            val storySnippet = when {
                videoSpoken.isNotBlank() -> videoSpoken.take(45)
                visionDesc.isNotBlank() -> visionDesc.take(45)
                mediaCaption.isNotBlank() -> mediaCaption.take(45)
                else -> ""
            }
            val storyTag = if (storySnippet.isNotBlank()) " (\"$storySnippet\")" else ""
            when (honorific) {
                "তুই" -> {
                    val pool = when {
                        isVideoStory -> listOf(
                            "${callPrefix}তোর ভিডিও স্ট্যাটাসটা জব্বর হইছে রে$storyTag! 🔥🎬",
                            "আরে$callSuffix, চমৎকার ভিডিও স্টোরি দিছিস তো$storyTag! 😎✨"
                        )
                        isPhotoStory -> listOf(
                            "${callPrefix}তোর ছবির স্ট্যাটাসটা দারুণ লাগল রে$storyTag! 📸🔥",
                            "ওহ$callSuffix, ছবিটা চমৎকার আসছে তো স্টোরিতে$storyTag! 😎"
                        )
                        isAudioStory -> listOf(
                            "${callPrefix}তোর স্টোরির ভয়েসটা দারুণ হইছে রে$storyTag! 🎧🔥",
                            "আরে$callSuffix, অডিও স্টোরিটা জমে গেছে তো!"
                        )
                        else -> listOf(
                            "${callPrefix}তোর স্ট্যাটাসটা জব্বর হইছে রে$storyTag! 🔥👀",
                            "আরে$callSuffix, দারুণ স্টোরি দিছিস তো! 😎✨"
                        )
                    }
                    pick(pool)?.let { return it }
                }
                "তুমি" -> {
                    val pool = when {
                        isVideoStory -> listOf(
                            "${callPrefix}তোমার ভিডিও স্ট্যাটাসটা খুব সুন্দর হয়েছে$storyTag! 🎬✨",
                            "স্টোরির ভিডিওটা দেখে মনটা ভালো হয়ে গেল$callSuffix 😉✨"
                        )
                        isPhotoStory -> listOf(
                            "${callPrefix}তোমার স্টোরির ছবিটা অসাধারণ হয়েছে$storyTag! 📸✨",
                            "বাহ$callSuffix, ছবিটা ভীষণ সুন্দর লাগছে তো স্ট্যাটাসে 😌✨"
                        )
                        else -> listOf(
                            "${callPrefix}তোমার স্ট্যাটাসটা খুব সুন্দর হয়েছে$storyTag! ✨😌",
                            "স্ট্যাটাসটা দেখে মনটা ভালো হয়ে গেল$callSuffix 😉✨"
                        )
                    }
                    pick(pool)?.let { return it }
                }
                else -> {
                    val pool = when {
                        isVideoStory -> listOf(
                            "${callPrefix}আপনার ভিডিও স্ট্যাটাসটি বেশ সুন্দর হয়েছে$storyTag! 🎬✨",
                            "${callPrefix}চমৎকার ভিডিও স্টোরি দিয়েছেন তো! 😌✨"
                        )
                        isPhotoStory -> listOf(
                            "${callPrefix}আপনার স্টোরির ছবিটি বেশ সুন্দর হয়েছে$storyTag! 📸✨",
                            "${callPrefix}বাহ, দারুণ ছবি পোস্ট করেছেন স্ট্যাটাসে! ✨👀"
                        )
                        else -> listOf(
                            "${callPrefix}স্ট্যাটাসটা দারুণ হয়েছে তো$storyTag! ✨👀",
                            "${callPrefix}বাহ, বেশ সুন্দর পোস্ট দিয়েছেন তো! 😌✨"
                        )
                    }
                    pick(pool)?.let { return it }
                }
            }
        }

        // 1. Voice Note metadata guidance if audio STT unavailable
        if (intent == "voice_meta" || (incomingText.contains("[Voice Note") && !incomingText.contains("Transcript:"))) {
            when {
                isTui -> pick(listOf(
                    "${callPrefix}তোর ভয়েস নোটটা পাইছি, তবে এখন শোনা যাচ্ছে না—কথাটা একটু টেক্সট করে দে না? 🎧",
                    "আরে$callSuffix, অডিও প্লে করতে পারছি না রে—দরকারি কথাটা একটু লিখে পাঠা তো!"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "${callPrefix}তোমার ভয়েস নোটটা পেলাম, তবে এখন শোনা যাচ্ছে না—মূল কথাটা একটু টেক্সট করে দেবে? 🎧✨",
                    "${callPrefix}এই মুহূর্তে ভয়েস শুনতে পারছি না গো, জরুরি হলে ছোট্ট করে লিখে পাঠাও না 😊"
                ))?.let { return it }
                else -> pick(listOf(
                    "${callPrefix}আপনার ভয়েস নোটটি পেয়েছি, তবে এই মুহূর্তে অডিও শোনা সম্ভব হচ্ছে না—মূল বিষয়টি একটু টেক্সট করে দিলে সুবিধা হয়।",
                    "${callPrefix}ভয়েস নোট এসেছে দেখলাম; এখন শুনতে পারছি না বলে দুঃখিত—দয়া করে সংক্ষেপে লিখে জানাবেন।"
                ))?.let { return it }
            }
        }

        // 1b. Incoming Photo / Video / Document Reader Fallback (when no text question/rule overrides)
        if (cleanMediaBody.startsWith("[Photo ") || cleanMediaBody.startsWith("[Video ") || cleanMediaBody.startsWith("[GIF ") || cleanMediaBody.startsWith("[Document:")) {
            val isScreenshot = cleanMediaBody.contains("screenshot_or_document")
            val isVideo = cleanMediaBody.startsWith("[Video ") || cleanMediaBody.startsWith("[GIF ")
            val isDoc = cleanMediaBody.startsWith("[Document:")
            val docName = Regex("""\[Document:\s*"([^"]+)"""").find(cleanMediaBody)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val detailHit = when {
                videoSpoken.isNotBlank() -> " (ভিডিওতে বলা কথা: \"$videoSpoken\")"
                visionDesc.isNotBlank() -> " ($visionDesc)"
                mediaCaption.isNotBlank() -> " (\"$mediaCaption\")"
                else -> ""
            }
            when {
                isTui -> {
                    val pool = when {
                        isDoc -> listOf("${callPrefix}\"$docName\" ফাইলটা পাইছি রে—$ownerLabel দেখে নিচ্ছে 👍")
                        isScreenshot -> listOf("${callPrefix}তোর স্ক্রিনশট/ডকুমেন্ট ছবিটা দেখলাম$detailHit—বিষয়টা কী নিয়ে একটু লিখে দে তো?")
                        isVideo -> listOf("${callPrefix}তোর ভিডিওটা পাইছি$detailHit—$ownerLabel কাজ সেরে দেখে নেবে 🎬👍")
                        else -> listOf("${callPrefix}তোর পাঠানো ছবিটা দেখলাম$detailHit 📸—কিছু বলার থাকলে লিখে দে রে!")
                    }
                    pick(pool)?.let { return it }
                }
                isTumi -> {
                    val pool = when {
                        isDoc -> listOf("${callPrefix}\"$docName\" ডকুমেন্টটা পেলাম—$ownerLabel দেখে আপডেট দেবেন 👍")
                        isScreenshot -> listOf("${callPrefix}তোমার পাঠানো স্ক্রিনশট/ছবিটা পেলাম$detailHit—মূল বিষয়টা একটু লিখে দেবে? 😊")
                        isVideo -> listOf("${callPrefix}তোমার ভিডিওটা পেলাম$detailHit 🎬—ফ্রি হয়েই দেখে রিপ্লাই দিচ্ছি।")
                        else -> listOf("${callPrefix}তোমার পাঠানো ছবিটা দেখলাম$detailHit 📸✨ কিছু বলার থাকলে বলো?")
                    }
                    pick(pool)?.let { return it }
                }
                else -> {
                    val pool = when {
                        isDoc -> listOf("${callPrefix}\"$docName\" ডকুমেন্টটি পেয়েছি। $ownerLabel বিষয়টি দেখে শীঘ্রই আপডেট দেবেন 👍")
                        isScreenshot -> listOf("${callPrefix}আপনার পাঠানো স্ক্রিনশট/ছবিটি পেয়েছি$detailHit। কোনো নির্দিষ্ট প্রশ্ন বা বিষয় থাকলে সংক্ষেপে লিখে রাখুন—$ownerLabel দেখে উত্তর দেবেন।")
                        isVideo -> listOf("${callPrefix}আপনার ভিডিওটি পেয়েছি$detailHit 🎬। $ownerLabel কাজ শেষে দেখে রেসপন্স করবেন 👍")
                        else -> listOf("${callPrefix}আপনার পাঠানো ছবিটি পেয়েছি$detailHit 📸। এর বিষয়ে কিছু জানার থাকলে লিখে রাখুন, $ownerLabel দেখে জানাবেন।")
                    }
                    pick(pool)?.let { return it }
                }
            }
        }

        // Keep quote reference visible for general text replies if user quoted a specific earlier message
        val quotedNote = if (quotedTarget.isNotBlank() && !quotedTarget.startsWith("[Quoted")) {
            " (\"${quotedTarget.take(28)}\" প্রসঙ্গে)"
        } else ""

        // 2. Owner Hard Boundaries (টাকা ধার / বিনিয়োগ / ফ্ল্যাট)
        if (intent == "boundary_money_flat" || Regex("""(টাকা|ধার|লোন|loan|tk|invest|বিনিয়োগ|ফ্ল্যাট|বাসা ভাড়া|রুম ভাড়া|মেস)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            when {
                isTui -> pick(listOf(
                    "${callPrefix}দোস্ত, টাকা ধার বা বাসা-ফ্ল্যাটের ব্যাপারে আমি/উনি কোনো কাজ করি না রে—অন্য কোথাও দেখে নে 👍",
                    "সরি$callSuffix, এই আর্থিক বা ফ্ল্যাট সংক্রান্ত ঝামেলায় যাওয়া সম্ভব না।"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "${callPrefix}সরি, টাকা ধার বা বাসা-ফ্ল্যাটের ব্যাপারে $ownerLabel কোনো কাজ করেন না—কিছু মনে কোরো না প্লিজ।",
                    "আসলে আমাদের পলিসি অনুযায়ী এই ধরনের আর্থিক বা রুম/ফ্ল্যাট সংক্রান্ত অনুরোধ নেওয়া হয় না$callSuffix।"
                ))?.let { return it }
                else -> pick(listOf(
                    "${callPrefix}দুঃখিত, $ownerLabel টাকা ধার, অজানা বিনিয়োগ বা বাসা/রুম ভাড়ার বিষয়ে কোনো কাজ করেন না। এ ব্যাপারে সরাসরি ওনাকে জানালেও একই উত্তর পাবেন।",
                    "আসলে $ownerLabel-এর পলিসি অনুযায়ী এই ধরনের আর্থিক বা বাসা-ভাড়া সংক্রান্ত অনুরোধ নেওয়া হয় না। আশা করি বিষয়টি বুঝবেন।"
                ))?.let { return it }
            }
        }

        // 3. Flirt / Romantic Mode (explicit policy OR detected close flirt + তুমি/তুই + petName)
        if (policy?.mode == "flirt" || (policy?.mode.isNullOrBlank() && category == "flirt")) {
            val isGreetOrHowAreYou = intent == "greeting" || intent == "salam" ||
                Regex("""(কেমন আছ|কি কর|hi+|hello+|হাই|হ্যালো|ভালো|সালাম)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
            if (isTui) {
                if (isGreetOrHowAreYou) {
                    pick(listOf(
                        "আরে$callSuffix! তোর মেসেজ পাওয়ার পর থেকেই মেজাজটা ফুরফুরে হয়ে গেল 😉 তুই কেমন আছিস আজকে? ✨",
                        "কিরে$callSuffix, নক দিলি মানেই তো আজকে গল্প জমবে 😌 কী করিস এখন?"
                    ))?.let { return it }
                }
                pick(listOf(
                    "ইশ$callSuffix, তুই এত দুষ্টু মিষ্টি কথা কই থেকে শিখিস বল তো? 😉✨",
                    "${callPrefix}তোর কথাগুলো শুনলে না হেসে থাকা যায় না 😌 আর বল, আমায় মিস করছিস নাকি?"
                ))?.let { return it }
            } else {
                if (isGreetOrHowAreYou) {
                    pick(listOf(
                        "${callPrefix}তোমার মেসেজ আসার পর থেকেই তো দিনটা আরও সুন্দর লাগছে 😉 তুমি কেমন আছো আজকে? ✨",
                        "হুম$callSuffix, তুমি নক দিয়েছো মানেই এখন গল্পটা জমবে 😌 কী করছো বলো তো?",
                        "${callPrefix}ভালোই আছি, তবে তোমার সাথে একটু কথা বললে আরও ফ্রেশ লাগবে 🤭✨"
                    ))?.let { return it }
                }
                if (intent == "emotion_hurt") {
                    pick(listOf(
                        "${callPrefix}একদম মন খারাপ বা অভিমান কোরো না তো প্লিজ 🫂 তোমার মন ভালো করার দায়িত্ব আমার, কী হয়েছে বলো?",
                        "ইশ$callSuffix, তুমি মন খারাপ করে থাকলে ভালো লাগে নাকি? 😌 একটু হাসো দেখি, আমি তো আছি!"
                    ))?.let { return it }
                }
                pick(listOf(
                    "ইশ$callSuffix, কথাটা এত মিষ্টি করে বললে যে না হেসে পারা গেল না 😉✨ আর বলো, আমাকে মিস করছো নাকি?",
                    "${callPrefix}তোমার এই দুষ্টুমি ভরা কথাগুলো কিন্তু বেশ লাগে আমার 😌 তারপর কী খবর বলো?",
                    "আচ্ছা সত্যি করে বলো তো$callSuffix, এত সুন্দর করে কথা বলো কীভাবে তুমি? 🤭✨"
                ))?.let { return it }
            }
        }

        // 4. Debate / Logical Mode
        if (policy?.mode == "debate" || (policy?.mode.isNullOrBlank() && category == "debate_logic")) {
            when {
                isTui -> pick(listOf(
                    "${callPrefix}তোর কথাটার একদিক মানছি, কিন্তু মূল লজিক দেখ—বাস্তব প্রমাণ ছাড়া শুধু আন্দাজে তো কথা টিকে না! তোর আসল পয়েন্ট কী বল? 🤔",
                    "আচ্ছা$callSuffix, বিষয়টা উল্টো দিক থেকে ভেবে দেখ তো—যদি তোর কথা ঠিক হতো, তাহলে হিসাবটা মিলতো কীভাবে? 😎",
                    "লজিকটা ভালো দিছিস, কিন্তু বাস্তব পরিস্থিতি তো উল্টোটা বলে রে! প্রমাণ দিয়ে বোঝা দেখি।"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "${callPrefix}তোমার কথাটার একদিক ঠিক মানছি, কিন্তু মূল যুক্তিটা দেখো—বাস্তব প্রমাণ ছাড়া শুধু ধারণায় তো সিদ্ধান্ত হয় না! তোমার আসল পয়েন্ট কী? 🤔",
                    "আচ্ছা$callSuffix, বিষয়টা এভাবে না দেখে উল্টো দিক থেকে ভাবো তো—যদি তাই হতো, তাহলে সমীকরণ মিলতো কীভাবে? 😎"
                ))?.let { return it }
                else -> pick(listOf(
                    "${callPrefix}আপনার কথাটার একটি দিক ঠিক মানছি, কিন্তু মূল যুক্তিটা দেখুন—বাস্তব প্রমাণ ছাড়া শুধু ধারণায় তো সিদ্ধান্ত হয় না! আপনার মূল পয়েন্ট কী? 🤔",
                    "${callPrefix}বিষয়টি উল্টো দিক থেকে ভেবে দেখলে কিন্তু হিসাবটা অন্যরকম দাঁড়ায়—আপনার ব্যাখ্যা কী শুনতে চাই 😎"
                ))?.let { return it }
            }
        }

        // 5. True Sir / Formal Official Only (NEVER triggers on random peers)
        if (isSir || policy?.mode == "formal") {
            when (intent) {
                "salam" -> pick(listOf(
                    "ওয়ালাইকুম আসসালাম স্যার। জি বলুন, কীভাবে সহায়তা করতে পারি? $ownerLabel ব্যস্ত থাকলে কাজের বিষয়টি নোট করে রাখছি।",
                    "ওয়ালাইকুম আসসালাম স্যার। আপনার বার্তাটি গুরুত্বসহকারে দেখছি—প্রয়োজনীয় বিষয়টি বলুন, আমি $ownerLabel-কে পৌঁছে দিচ্ছি।"
                ))?.let { return it }
                "greeting" -> pick(listOf(
                    "আসসালামু আলাইকুম স্যার। জি ভালো আছি, আপনি কেমন আছেন? $ownerLabel একটু কাজে আছেন—কোনো জরুরি বার্তা থাকলে বলুন।",
                    "হ্যালো স্যার, আশা করি ভালো আছেন! কাজের বিষয়টি সংক্ষেপে জানালে আমি $ownerLabel-কে এখনই আপডেট দিচ্ছি।"
                ))?.let { return it }
                else -> pick(listOf(
                    "জি স্যার, আপনার বার্তাটি গুরুত্বসহকারে নোট করেছি। $ownerLabel কাজটি দেখা মাত্রই আপনাকে অফিশিয়াল আপডেট দেবেন।",
                    "আসসালামু আলাইকুম স্যার। $ownerLabel এই মুহূর্তে একটি কাজে ব্যস্ত আছেন—জরুরি বিষয়টি এখানে লিখে রাখলে আমি পৌঁছে দিচ্ছি।"
                ))?.let { return it }
            }
        }

        // 6. Long-Engage Mode
        if (policy?.mode == "long_engage") {
            when {
                isTui -> pick(listOf(
                    "${callPrefix}শুনতে বেশ ইন্টারেস্টিং লাগছে রে! 😌 পুরা ঘটনাটা খুলে বল তো—তোর আসল মতামত কী?",
                    "বাহ দারুণ! আমি মন দিয়েই শুনছি$callSuffix—তারপর কী হইলো বল দেখি? ✨"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "${callPrefix}শুনতে বেশ ইন্টারেস্টিং লাগছে তো! 😌 এই ব্যাপারটা নিয়ে আরেকটু বিস্তারিত বলো না—তোমার আসল মতামত শুনতে চাই।",
                    "${callPrefix}বাহ দারুণ! আমি মন দিয়েই শুনছি—তারপর কী হলো বলো দেখি? ✨"
                ))?.let { return it }
                else -> pick(listOf(
                    "${callPrefix}শুনতে বেশ ইন্টারেস্টিং লাগছে তো! 😌 এই ব্যাপারটা নিয়ে আরেকটু বিস্তারিত বলুন না—আপনার আসল মতামত শুনতে চাই।",
                    "${callPrefix}বাহ দারুণ! আমি মন দিয়েই শুনছি—তারপর কী হলো বলুন দেখি? ✨"
                ))?.let { return it }
            }
        }

        // 7. Salam Intent
        if (intent == "salam" || Regex("""(assalamu|salam|সালাম|আসসালামু)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            when {
                isTui -> pick(listOf(
                    "ওয়ালাইকুম আসসালাম$callSuffix! কিরে, কী অবস্থা তোর? 😊",
                    "ওয়ালাইকুম আসসালাম রে! বল কী খবর, হঠাৎ নক দিলি? ✨"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "ওয়ালাইকুম আসসালাম$callSuffix! কেমন আছো? বলো কী খবর 😊",
                    "ওয়ালাইকুম আসসালাম! সব ঠিকঠাক তো$callSuffix? ব্যস্ত না থাকলে কথা বলো ✨"
                ))?.let { return it }
                else -> pick(listOf(
                    "ওয়ালাইকুম আসসালাম ${if (addressTag.isNotEmpty()) "$addressTag! " else ""}কেমন আছেন? বলুন, কীভাবে সাহায্য করতে পারি? 😊",
                    "ওয়ালাইকুম আসসালাম! জি বলুন, $ownerLabel একটু ব্যস্ত আছেন—কাজের কথাটা এখানে বলে রাখতে পারেন।"
                ))?.let { return it }
            }
        }

        // 8. Greeting Intent (কিরে, হাই, কেমন আছো/আছিস/আছেন)
        if (intent == "greeting" || Regex("""(hi+|hello+|hey+|হাই|হ্যালো|নমস্কার|কেমন আছ|kemon ach|ki khobor|কি খবর|কি অবস্থা|কিরে)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            when {
                isTui -> pick(listOf(
                    "আরে$callSuffix! আলহামদুলিল্লাহ ভালো আছি রে, তোর কী খবর? কই আছিস এখন? 😎",
                    "কিরে$callSuffix, চলছে বেশ! তোর দিনকাল কেমন যাচ্ছে বল?",
                    "হাই রে! সব ঠিকঠাক—বল কোনো কাজ ছিল নাকি আড্ডা দেওয়ার জন্য নক দিলি? 😄"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "হ্যালো ${callPrefix}আলহামদুলিল্লাহ ভালো আছি! তুমি কেমন আছো? আজকের দিনটা কেমন যাচ্ছে? ✨",
                    "এইতো ${callPrefix}চলছে বেশ! তুমি কেমন আছো, আর হঠাৎ কী মনে করে নক দিলে? 😌",
                    "হাই ${callPrefix}সব ঠিকঠাক! বলো কী নিয়ে কথা বলতে চাইছিলে?"
                ))?.let { return it }
                else -> pick(listOf(
                    "হ্যালো ${callPrefix}আলহামদুলিল্লাহ ভালো আছি! আপনি কেমন আছেন? আজকের দিনটা কেমন যাচ্ছে? ✨",
                    "এইতো ${callPrefix}চলছে বেশ! আপনি কেমন আছেন, আর কোনো দরকার ছিল নাকি বলুন? 😌",
                    "হাই ${callPrefix}সব ঠিকঠাক! বলুন কী নিয়ে কথা বলতে চাইছিলেন?"
                ))?.let { return it }
            }
        }

        // 9. Identity Inquiry
        if (intent == "identity" || Regex("""(কে তুমি|আপনি কে|বট নাকি|who are you|\bbot\b|\bai\b নাকি|নাম কি)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            when {
                isTui -> pick(listOf(
                    "আরে আমি $ownerLabel-এর কাছ থেকেই বলছি রে—উনি একটু কাজে আছে, জরুরি কিছু হলে বলে রাখ পৌঁছে দেব 👍",
                    "আমি $ownerLabel-এর পার্সোনাল সিস্টেম/অ্যাসিস্ট্যান্ট—তোর জরুরি কথা থাকলে বলে দে, দেখামাত্রই জানাচ্ছি।"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "আমি $ownerLabel-এর পার্সোনাল অ্যাসিস্ট্যান্ট বলছি। উনি কাজের ব্যস্ততায় থাকলে আমিই জরুরি কথাগুলো গুছিয়ে ওনাকে পৌঁছে দিই ✨",
                    "আমি $ownerLabel-এর পক্ষ থেকেই কথা বলছি—তোমার জরুরি কোনো বার্তা থাকলে বলো, জানিয়ে দিচ্ছি।"
                ))?.let { return it }
                else -> pick(listOf(
                    "আমি $ownerLabel-এর পার্সোনাল অ্যাসিস্ট্যান্ট বলছি। উনি কাজের ব্যস্ততায় থাকলে আমিই জরুরি মেসেজগুলো সামলাই আর ওনাকে পৌঁছে দিই ✨",
                    "আমি $ownerLabel-এর পক্ষ থেকে কথা বলছি। আপনার জরুরি কোনো বার্তা থাকলে বলুন, ওনাকে জানিয়ে দেব।"
                ))?.let { return it }
            }
        }

        // 10. Busy / Location / Call
        if (intent == "busy_location" || Regex("""(কোথায়|kothay|কি কর|ki kor|ব্যস্ত|busy|call|কল)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            when {
                isTui -> pick(listOf(
                    "$ownerLabel এখন একটু কাজের চাপে আছে রে—কথা শেষ হলেই তোকে কল/নক দেবে 👍",
                    "এখন একটু ব্যস্ত আছি/আছে রে দোস্ত, জরুরি কথা থাকলে লিখে রাখ!"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "$ownerLabel এই মুহূর্তে একটু কাজের মাঝে আছেন—ফ্রি হওয়ামাত্রই তোমাকে কল/রিপ্লাই দেবেন 👍",
                    "এখন একটু ব্যস্ত আছি গো, আসল কথাটা লিখে রাখো—দেখেই কথা বলবো।"
                ))?.let { return it }
                else -> pick(listOf(
                    "$ownerLabel এই মুহূর্তে একটি জরুরি কাজে ব্যস্ত আছেন। ফ্রি হলেই উনি নিজে আপনাকে কল/রিপ্লাই দেবেন 👍",
                    "এখন একটু কাজের চাপে আছেন, তাই সাথে সাথে কথা বলা যাচ্ছে না। আসল বিষয়টা লিখে রাখুন—ফ্রি হয়েই দেখবেন।"
                ))?.let { return it }
            }
        }

        // 11. Emotional / Sad / Hurt
        if (intent == "emotion_hurt" || Regex("""(miss|ভালোবাস|love|jaan|cute|sweet|মন খারাপ|কষ্ট|রাগ|অভিমান)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            when {
                isTui -> pick(listOf(
                    "আরে$callSuffix, মন খারাপ করিস না তো! কী হইছে খুলে বল আমাকে 🫂",
                    "${callPrefix}রাগ করে থাকিস না রে—সব ঠিক হয়ে যাবে, কী ঝামেলা হইছে বল?"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "ইশ! তোমার মেসেজের অনুভূতিটা সত্যিই ছুঁয়ে গেল 😉✨ আমি $ownerLabel-কে তোমার কথাটা গুরুত্ব দিয়ে পৌঁছে দিচ্ছি!",
                    "${callPrefix}মন খারাপ বা রাগ করে থেকো না প্লিজ 😌 ফ্রি হওয়ামাত্রই তোমার সাথে মন খুলে কথা হবে।"
                ))?.let { return it }
                else -> pick(listOf(
                    "${callPrefix}মন খারাপ বা চিন্তিত হবেন না প্লিজ 😌 আপনার কথাটি গুরুত্ব দিয়ে নোট করেছি, $ownerLabel ফ্রি হলেই কথা বলবেন।",
                    "আপনার অনুভূতিটা বুঝতে পারছি$callSuffix—বিষয়টি আমি যত্ন করে পৌঁছে দিচ্ছি।"
                ))?.let { return it }
            }
        }

        // 12. Business / Client Work Inquiry (uses আপনি, NOT স্যার)
        if (intent == "business_inquiry" || category == "client_business") {
            pick(listOf(
                "${callPrefix}আপনার কাজের/সার্ভিস সংক্রান্ত বার্তাটি নোট করেছি। $ownerLabel এই মুহূর্তে ব্যস্ত আছেন—ফ্রি হওয়ামাত্র বিস্তারিত আপডেট দেবেন 👍",
                "${callPrefix}ধন্যবাদ মেসেজ করার জন্য! কাজের বিষয়টি এখানে সংক্ষেপে দিয়ে রাখুন, $ownerLabel দেখে শীঘ্রই রেসপন্স করবেন।"
            ))?.let { return it }
        }

        // 13. Thanks
        if (intent == "thanks" || Regex("""(thanks|ধন্যবাদ|থ্যাংকস|thank you)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            when {
                isTui -> pick(listOf(
                    "আরে ধন্যবাদের কী আছে$callSuffix! যেকোনো সময় নক দিবি 😎",
                    "ওয়েলকাম রে$callSuffix! ভালো থাকিস 👍"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "তোমাকেও অনেক ধন্যবাদ$callSuffix! কোনো কিছু লাগলে নিঃসংকোচে নক দিও ✨",
                    "আরে এতে ধন্যবাদের কিছু নেই$callSuffix 😊 ভালো থেকো!"
                ))?.let { return it }
                else -> pick(listOf(
                    "স্বাগতম$callSuffix! কোনো কিছু লাগলে নিঃসংকোচে নক দেবেন ✨",
                    "অনেক ধন্যবাদ আপনাকেও! ভালো থাকবেন 😊"
                ))?.let { return it }
            }
        }

        // 14. Questions (using memory/skill context cleanly if relevant)
        if (intent == "question" || incomingText.contains("?") || Regex("""(কেন|কিভাবে|কখন|কয়টা|কোন|হবে|পারব|please|প্লিজ)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val memoryNote = if (recallSnippet.isNotBlank()) " (আগের কথা \"$recallSnippet\" মাথায় আছে)" else ""
            val dialectTouch = if (dialectHint.isNotBlank()) " [$dialectHint]" else ""
            val skillTouch = if (skillHint.isNotBlank()) " — $skillHint" else ""
            when {
                isTui -> pick(listOf(
                    "${callPrefix}তোর প্রশ্নটা নোট করলাম$memoryNote। $ownerLabel কাজটা শেষ করেই তোকে আসল উত্তরটা দেবে 👍",
                    "ব্যাপারটা বুঝছি$callSuffix$skillTouch—আরেকটু ক্লিয়ার করে লিখে রাখ তো, দেখামাত্র সমাধান দিচ্ছি।"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "${callPrefix}তোমার প্রশ্নটি নোট করে নিলাম$memoryNote। $ownerLabel এখন কাজের মাঝে আছেন—দেখেই একদম সঠিক উত্তরটা দেবেন 👍",
                    "বিষয়টা বুঝলাম$callSuffix$skillTouch—আরেকটু বিস্তারিত লিখে রাখো তো, যেন দেখামাত্র সরাসরি সমাধান দেওয়া যায়।"
                ))?.let { return it }
                else -> pick(listOf(
                    "${callPrefix}আপনার প্রশ্ন/বিষয়টি নোট করে নিলাম$memoryNote। $ownerLabel এখন কাজের মাঝে আছেন—দেখেই একদম সঠিক ও যুক্তিযুক্ত উত্তরটা দেবেন 👍",
                    "বিষয়টি বুঝলাম$callSuffix${if (dialectTouch.isNotBlank()) "" else skillTouch}। আরেকটু বিস্তারিত লিখে রাখুন তো, যাতে $ownerLabel দেখামাত্র সরাসরি সমাধান দিতে পারেন।"
                ))?.let { return it }
            }
        }

        // 15. Late Night
        if (timeLapse.isLateNight) {
            when {
                isTui -> pick(listOf(
                    "এত রাতেও ঘুমাস নাই দেখছি$callSuffix! 🌙😂 জরুরি কিছু হলে লিখে রাখ, সকালেই দেখবো।",
                    "রাত অনেক হইছে রে$callSuffix, কথাটা রাখলাম—সময়মতো রিপ্লাই পাবি 👍"
                ))?.let { return it }
                isTumi -> pick(listOf(
                    "এত গভীর রাতেও জেগে আছো দেখছি$callSuffix! 🌙✨ জরুরি কথা থাকলে লিখে রাখো, সকালেই দেখবো।",
                    "রাত অনেক হয়ে গেছে কিন্তু$callSuffix 😉 কথাটা নোট করে রাখলাম, সময়মতো রিপ্লাই পাবে।"
                ))?.let { return it }
                else -> pick(listOf(
                    "এত গভীর রাতেও জেগে আছেন দেখছি! 🌙✨ $ownerLabel বিশ্রামে আছেন, জরুরি কথা থাকলে লিখে রাখুন—সকালেই দেখে নেবেন।",
                    "রাত অনেক হয়ে গেছে কিন্তু 😉 কথাটা নোট করে রাখলাম, সময়মতো রিপ্লাই পাবেন।"
                ))?.let { return it }
            }
        }

        // 16. General natural fallback strictly adhering to honorific tier + memory + quote
        val recallSuffix = when {
            quotedNote.isNotBlank() -> quotedNote
            recallSnippet.isNotBlank() -> " (আগের \"$recallSnippet\" প্রসঙ্গটাও নোট আছে)"
            else -> ""
        }
        return when {
            isTui -> pick(listOf(
                "${callPrefix}তোর মেসেজ দেখছি রে$recallSuffix—$ownerLabel কাজ সেরে ফ্রি হলেই তোকে নক দেবে 👍",
                "বুঝছি রে$callSuffix! কাজের কথাটা গুছিয়ে রাখ, একটু পরেই রিপ্লাই পাচ্ছিস 😊"
            )) ?: "তোর মেসেজ পাইছি রে—ফ্রি হয়েই নক দেব 👍"
            isTumi -> pick(listOf(
                "${callPrefix}তোমার মেসেজটি যত্ন করে নোট করে রাখলাম$recallSuffix ✨ ফ্রি হওয়ামাত্রই রিপ্লাই দেবো।",
                "বুঝেছি$callSuffix! অনলাইনে ফিরলেই তোমার বার্তা দেখে নক করবো 😌"
            )) ?: "তোমার মেসেজটি নোট করা হয়েছে—ফ্রি হলেই কথা বলবো ✨"
            else -> pick(listOf(
                "${callPrefix}$ownerLabel এখন কাজে ব্যস্ত আছেন, তবে আপনার মেসেজটি যত্ন করে নোট করে রাখলাম$recallSuffix ✨ ফ্রি হওয়ামাত্রই রিপ্লাই দেবেন।",
                "জি বুঝেছি! $ownerLabel অনলাইনে ফিরলেই আপনার বার্তা দেখে নক করবেন 😌",
                "${callPrefix}আপনার কথাটি পৌঁছে দেওয়া হবে। জরুরি কিছু হলে সংক্ষেপে লিখে রাখতে পারেন 👍"
            )) ?: "আপনার মেসেজটি নোট করা হয়েছে—$ownerLabel ফ্রি হলেই যোগাযোগ করবেন ✨"
        }
    }

    private fun offlineGroupFallback(
        senderName: String,
        incomingText: String,
        prevReplies: List<String>,
        effectiveGroupRule: String,
        timeLapse: TimeLapseInfo,
        preferredTone: String = "",
        memberHonorific: String = "",
        matchedSkills: List<SkillRecord> = emptyList()
    ): String {
        val lower = incomingText.lowercase()
        val prevLower = prevReplies.map { it.lowercase().trim() }.toSet()
        fun pick(list: List<String>): String? = list.firstOrNull { it.lowercase().trim() !in prevLower }
        val rawName = senderName.takeIf { it.isNotBlank() && !it.startsWith("+") && it != "Friend" } ?: "বন্ধু"
        val cleanName = when {
            memberHonorific == "তুই" || memberHonorific == "তুমি" || memberHonorific.isBlank() -> rawName
            rawName.contains(memberHonorific) -> rawName
            else -> "$rawName $memberHonorific"
        }
        val isTui = memberHonorific == "তুই"
        val isApni = memberHonorific == "আপনি" || memberHonorific == "স্যার" || memberHonorific == "আপু"
        val isDebate = preferredTone == "debate" ||
            effectiveGroupRule.contains("যুক্তি") ||
            effectiveGroupRule.contains("debate", ignoreCase = true)
        val isFlirt = preferredTone == "flirt" ||
            effectiveGroupRule.contains("ফ্লার্ট") ||
            effectiveGroupRule.contains("flirt", ignoreCase = true)

        if (isDebate) {
            if (isTui) {
                pick(listOf(
                    "$cleanName, তোর পয়েন্টটা শুনলাম—কিন্তু লজিকের দিক থেকে দেখলে ওটা পুরাপুরি খাটে না রে! আসল কারণটা কী বল তো? 🤔",
                    "$cleanName, কথাটা শুনতে ভালো লাগলেও প্রমাণ কিন্তু উল্টো কথা বলে! কীভাবে ব্যাখ্যা করবি? 😎"
                ))?.let { return it }
            } else if (isApni) {
                pick(listOf(
                    "$cleanName, আপনার পয়েন্টটা শুনলাম—কিন্তু যুক্তির দিক থেকে দেখলে ওটা পুরোপুরি খাটে না! বাস্তব কারণটা কী বলুন তো? 🤔",
                    "$cleanName, কথাটা শুনতে ভালো লাগলেও প্রমাণ ও লজিক কিন্তু ভিন্ন কথা বলছে! কীভাবে ব্যাখ্যা করবেন? 😎"
                ))?.let { return it }
            } else {
                pick(listOf(
                    "$cleanName, তোমার পয়েন্টটা শুনলাম—কিন্তু যুক্তির জায়গা থেকে দেখলে ওটা পুরোপুরি খাটে না! বাস্তব কারণটা কী বলো তো? 🤔",
                    "$cleanName, কথাটা শুনতে ভালো লাগলেও প্রমাণ আর লজিক কিন্তু উল্টোটা বলছে! তুমি কীভাবে ব্যাখ্যা করবে? 😎",
                    "ঠিক আছে $cleanName, ধরে নিলাম তোমার কথা সত্যি—তাহলে বাকি সমীকরণ মিলবে কীভাবে? যুক্তি দিয়ে প্রমাণ করো দেখি!"
                ))?.let { return it }
            }
        }

        if (isFlirt) {
            pick(listOf(
                "$cleanName, গ্রুপের মাঝেও ${if (isTui) "তোর" else "তোমার"} কথাগুলো আলাদা নজর কাড়ে কিন্তু 😉✨",
                "হাহা $cleanName, ${if (isTui) "তোর" else "তোমার"} স্টাইলটাই অন্যরকম! 😌"
            ))?.let { return it }
        }

        if (Regex("(assalamu|salam|সালাম)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "ওয়ালাইকুম আসসালাম $cleanName! কী অবস্থা সবার?",
                "ওয়ালাইকুম আসসালাম $cleanName! গ্রুপে এসে ভালো ${if (isTui) "করছিস" else if (isApni) "করেছেন" else "করেছো"} ✨"
            ))?.let { return it }
        }
        if (Regex("(কেমন আছ|কি খবর|hi+|hello+|হাই|হ্যালো)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "এইতো $cleanName, আলহামদুলিল্লাহ ভালো! ${if (isTui) "তোর কী অবস্থা বল?" else if (isApni) "আপনার কী অবস্থা বলুন?" else "তোমার কী অবস্থা বলো?"}",
                "হ্যালো $cleanName! আজকের আড্ডায় কী নিয়ে আলোচনা চলছে? 😎"
            ))?.let { return it }
        }
        if (incomingText.contains("?") || Regex("(কেন|কিভাবে|কখন|সত্যি|আসল|ব্যাপার|যুক্তি|ভুল|ঠিক)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            val skillNote = matchedSkills.firstOrNull { it.skillKey != "builtin_bangla_64_dialect_skill" }
                ?.description?.trim()?.take(48).orEmpty()
            val extra = if (skillNote.isNotBlank()) " ($skillNote)" else ""
            pick(listOf(
                "$cleanName, ${if (isTui) "তোর" else if (isApni) "আপনার" else "তোমার"} কথাটার পেছনে কিন্তু যুক্তি আছে—তবে দুই দিক থেকেই ব্যাপারটা আলাদা হতে পারে 🤔$extra",
                "ভালো প্রশ্ন তুলে${if (isTui) "ছিস" else if (isApni) "ছেন" else "ছো"} $cleanName! পুরো বিষয়টা পরিষ্কার করে ${if (isTui) "বল তো" else if (isApni) "বলুন তো" else "বলো তো"}, সবাই মিলে লজিক ধরে দেখি।",
                "$cleanName, কথাটা একদিক থেকে ঠিক মনে হলেও বাস্তব দিকটাও মাথায় রাখতে হবে কিন্তু 😌"
            ))?.let { return it }
        }
        if (Regex("(haha|হাহা|😂|🤣|lol|মজা)", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            pick(listOf(
                "হাহা $cleanName, ${if (isTui) "তুই পারিসও বটে" else if (isApni) "আপনি পারেনও বটে" else "তুমি পারোও বটে"}! 😂",
                "$cleanName আজকে পুরো মুডে ${if (isTui) "আছিস দেখছি" else if (isApni) "আছেন দেখছি" else "আছে দেখছি"} 🤣🔥"
            ))?.let { return it }
        }
        if (timeLapse.isLateNight) {
            pick(listOf(
                "$cleanName এত রাতেও গ্রুপে পাহারা দি${if (isTui) "চ্ছিস" else if (isApni) "চ্ছেন" else "চ্ছো"} নাকি? 🌙😂",
                "রাত অনেক হলো $cleanName, কালকে আবার বড় আলোচনা হবে! ✨"
            ))?.let { return it }
        }
        return pick(listOf(
            "$cleanName, ${if (isTui) "তোর" else if (isApni) "আপনার" else "তোমার"} পয়েন্টটা ইন্টারেস্টিং—আরেকটু গুছিয়ে ${if (isTui) "বল তো" else if (isApni) "বলুন তো" else "বলো তো"} শুনি! 😎",
            "আরে $cleanName, এটা বেশ কাজের কথা বলে${if (isTui) "ছিস" else if (isApni) "ছেন" else "ছো"}! বাকিদের মতামত কী? 👀",
            "$cleanName, ঠিক ধরে${if (isTui) "ছিস" else if (isApni) "ছেন" else "ছো"}—বিষয়টা নিয়ে একটু গভীরে ভাবলেই আসল উত্তর পাওয়া যাবে ✨"
        )) ?: "$cleanName, ${if (isTui) "তোর" else if (isApni) "আপনার" else "তোমার"} কথাটা বেশ জমলো! বাকি কথা শুনি 😌"
    }
}
