package com.personal.utility

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

data class ConversationAnalysis(
    val phoneKey: String,
    val category: String, // official, client_business, flirt, sister_apu, sister_bon, debate_logic, public_friendly
    val honorific: String, // স্যার, ভাই, আপু, বোন, তুমি, আপনি
    val recommendedTone: String, // executive_formal, flirt, debate, warm_polite, witty_flirty, sharp_shut_down
    val detectedDialect: String,
    val dialectHint: String,
    val moodTags: String,
    val memorySummary: String,
    val recalledOlderTurns: List<ChatTurn>,
    val urgentNoteSummary: String,
    val confidenceLabel: String
)

object ConversationAlgorithmEngine {

    private val OFFICIAL_REGEX = Regex(
        """(?:\bsir\b|\bboss\b|\bmd\b|\bhr\b|\bmanager\b|\bclient\b|\bproject\b|\bmeeting\b|\binvoice\b|\bdeadline\b|\breport\b|\boffice\b|\bcompany\b|\bquotation\b|\border\b|\bdelivery\b|\bsalary\b|\bbudget\b|স্যার|বস|অফিস|মিটিং|প্রজেক্ট|ক্লায়েন্ট|ক্লায়েন্ট|ইনভয়েস|অর্ডার|ডেলিভারি|কোম্পানি|বেতন|চাকরি|দায়িত্ব|বাজেট|হিসাব|পেমেন্ট|টাকা\s*পাঠা|বিকাশ\s*কর)""",
        RegexOption.IGNORE_CASE
    )

    private val BUSINESS_CLIENT_REGEX = Regex(
        """(?:\bprice\b|\brate\b|\bbuy\b|\bservice\b|\bdeal\b|\bpackage\b|\bwork\b|দাম\s*কত|সার্ভিস|কাজ\s*কর|ডিল|প্যাকেজ|রেট)""",
        RegexOption.IGNORE_CASE
    )

    private val FLIRT_REGEX = Regex(
        """(?:\bflirt\b|\bjaan\b|\bbaby\b|\bsweetheart\b|\blove\b|\bmiss\s*you\b|\bcute\b|\bhandsome\b|\bbeautiful\b|\bgorgeous\b|\bcrush\b|\bdate\b|ফ্লার্ট|জান|সোনা|মিস\s*কর|ভালোবাস|ভালবাস|কিউট|সুন্দর|অভিমান|রাগ\s*করে|স্বপ্নে|পাগল\s*কর|খুনসুটি|মনে\s*পড়|তোমায়|তোমাকে\s*ভালো|😉|😘|😍|🥰|🤭|❤️|💖|💘|💋)""",
        RegexOption.IGNORE_CASE
    )

    private val APU_REGEX = Regex(
        """(?:\bapu\b|\bapa\b|\bdidi\b|\bmadam\b|\bma'am\b|আপু|আপা|দিদি|ম্যাডাম|ম্যাম)""",
        RegexOption.IGNORE_CASE
    )

    private val BON_EXPLICIT_REGEX = Regex(
        """(?:\bchoto\s*bon\b|\bsister\b|\bbon\b|ছোট\s*বোন|বোন|বইন|আপন\s*বোন|বোনের\s*মতো)""",
        RegexOption.IGNORE_CASE
    )

    private val CALLER_SAYS_BHAIYA_REGEX = Regex(
        """(?:ভাইয়া|ভাইয়া|ভইয়া|ভাইজান|দাদা|\bbhaiya\b|\bbhiya\b|\bdada\b)""",
        RegexOption.IGNORE_CASE
    )

    private val BHAI_PEER_REGEX = Regex(
        """(?:\bbhai\b|\bbro\b|\bmama\b|\bdost\b|\bbondhu\b|\bmia\b|\bmate\b|ভাই|মামা|দোস্ত|বন্ধু|কিরে|আড্ডা|চা\s*খ|গেম\s*খেল|ট্যুর|ঘুরতে)""",
        RegexOption.IGNORE_CASE
    )

    private val DEBATE_REGEX = Regex(
        """(?:\bprove\b|\blogic\b|\bdebate\b|\bwrong\b|\bwhy\b|\bargument\b|যুক্তি|যুক্তিতর্ক|তর্ক|প্রমাণ|ভুল\s*বল|ভুল\s*কথা|কেমন\s*করে\s*হয়|কোন\s*হিসাবে)""",
        RegexOption.IGNORE_CASE
    )

    private val URGENT_NOTE_REGEX = Regex(
        """(?:\burgent\b|\bemergency\b|\bmeeting\b|\bcall\s*me\b|\binvoice\b|\bpayment\b|\bflat\b|\bloan\b|জরুরি|দরকার|কল\s*দেন|কল\s*করুন|মিটিং|টাকা|ধার|বাসা\s*ভাড়া|ফ্ল্যাট|প্রজেক্ট|অর্ডার)""",
        RegexOption.IGNORE_CASE
    )

    private val NOISE_ONLY_REGEX = Regex(
        """^(ok|okay|k|kk|hmm+|hm+|ha+|haa+|ji|achha|accha|lol|lmao|haha+|nice|thik ase|ঠিক আছে|হুম+|ওকে|হাহা+|[\s.,!?-]+)$""",
        RegexOption.IGNORE_CASE
    )

    fun analyzeAndPersist(
        store: BotConfigStore,
        settings: BotSettings,
        chatJid: String,
        senderJid: String,
        senderPhone: String,
        contactName: String,
        incomingText: String,
        policy: ContactPolicy?,
        isGroup: Boolean
    ): ConversationAnalysis {
        val phoneKey = BotConfigStore.normalizePhoneKey(senderPhone.ifBlank { senderJid.ifBlank { chatJid } })
            .ifEmpty { senderJid.substringBefore('@').ifEmpty { chatJid.substringBefore('@') } }

        val historyTurns = store.getExtendedTurns(chatJid, limit = 60)
        val recentSlice = historyTurns.takeLast(14)
        val existingProfile = store.getContactProfile(senderJid, senderPhone)
        val dictionary = store.getDialectEntries()

        // 1. Decay existing historical weights softly so longitudinal memory persists without locking forever
        var offScore = (existingProfile?.officialScore ?: 0.0) * 0.85
        var flirtScore = (existingProfile?.flirtScore ?: 0.0) * 0.85
        var casualScore = (existingProfile?.casualScore ?: 0.0) * 0.85
        var apuScore = (existingProfile?.apuScore ?: 0.0) * 0.85
        var bonScore = (existingProfile?.bonScore ?: 0.0) * 0.85
        var debateScore = 0.0
        var clientScore = 0.0

        // 2. Contact name signals
        val lowerName = contactName.lowercase()
        if (Regex("""(?:\bsir\b|\bboss\b|\bmd\b|\bhr\b|\bclient\b|স্যার|বস)""").containsMatchIn(lowerName)) {
            offScore += 4.5
        }
        if (Regex("""(?:\bapu\b|\bapa\b|\bdidi\b|আপু|আপা|দিদি)""").containsMatchIn(lowerName)) {
            apuScore += 5.0
        }
        if (Regex("""(?:\bbon\b|\bsister\b|বোন|ছোট\s*বোন)""").containsMatchIn(lowerName)) {
            bonScore += 5.0
        }
        if (Regex("""(?:\bbhai\b|\bbro\b|\bmama\b|ভাই)""").containsMatchIn(lowerName)) {
            casualScore += 3.5
        }

        // 3. Scan past conversation turns + latest incoming message with recency weighting
        val allTextSamples = ArrayList<Pair<String, Double>>(recentSlice.size + 2)
        val totalTurns = historyTurns.size
        historyTurns.forEachIndexed { idx, turn ->
            val recencyWeight = when {
                idx >= totalTurns - 4 -> 1.6
                idx >= totalTurns - 15 -> 1.1
                else -> 0.7
            }
            allTextSamples.add(turn.text to recencyWeight)
        }
        allTextSamples.add(incomingText to 2.8)

        var callerSaidBhaiya = false
        for ((txt, w) in allTextSamples) {
            if (txt.isBlank()) continue
            if (OFFICIAL_REGEX.containsMatchIn(txt)) offScore += 1.8 * w
            if (BUSINESS_CLIENT_REGEX.containsMatchIn(txt)) {
                clientScore += 1.4 * w
                offScore += 0.9 * w
            }
            if (FLIRT_REGEX.containsMatchIn(txt)) flirtScore += 2.2 * w
            if (APU_REGEX.containsMatchIn(txt)) apuScore += 2.5 * w
            if (BON_EXPLICIT_REGEX.containsMatchIn(txt)) bonScore += 2.6 * w
            if (CALLER_SAYS_BHAIYA_REGEX.containsMatchIn(txt)) {
                callerSaidBhaiya = true
                bonScore += 1.5 * w
            }
            if (BHAI_PEER_REGEX.containsMatchIn(txt)) casualScore += 1.9 * w
            if (DEBATE_REGEX.containsMatchIn(txt)) debateScore += 1.7 * w
        }

        // If owner manually locked honorific or category earlier, preserve it; policy also takes strict priority
        val policyMode = policy?.mode.orEmpty()
        val isManualLocked = existingProfile?.manualLock == true

        val resolvedCategory: String
        val resolvedHonorific: String

        when {
            policyMode == "flirt" -> {
                resolvedCategory = "flirt"
                resolvedHonorific = "তুমি"
                flirtScore = max(flirtScore, 10.0)
            }
            policyMode == "formal" -> {
                resolvedCategory = "official"
                resolvedHonorific = "স্যার"
                offScore = max(offScore, 10.0)
            }
            policyMode == "debate" -> {
                resolvedCategory = "debate_logic"
                resolvedHonorific = if (isManualLocked && existingProfile != null) existingProfile.honorific else pickNonFlirtHonorific(offScore, apuScore, bonScore, casualScore)
            }
            policyMode == "polite" -> {
                resolvedCategory = if (offScore >= 3.0) "official" else "public_friendly"
                resolvedHonorific = if (isManualLocked && existingProfile != null) existingProfile.honorific else pickNonFlirtHonorific(offScore, apuScore, bonScore, casualScore).let { if (it == "তুমি") "আপনি" else it }
            }
            isManualLocked && existingProfile != null -> {
                resolvedCategory = existingProfile.category
                resolvedHonorific = existingProfile.honorific
            }
            else -> {
                val scores = listOf(
                    "flirt" to flirtScore,
                    "official" to offScore,
                    "sister_apu" to apuScore,
                    "sister_bon" to (if (callerSaidBhaiya && flirtScore >= 3.0) 0.0 else bonScore),
                    "public_friendly" to casualScore,
                    "client_business" to clientScore,
                    "debate_logic" to debateScore
                )
                val best = scores.maxByOrNull { it.second } ?: ("public_friendly" to 0.0)
                resolvedCategory = if (best.second < 1.2) "public_friendly" else best.first

                resolvedHonorific = when (resolvedCategory) {
                    "flirt" -> "তুমি"
                    "official" -> "স্যার"
                    "client_business" -> if (offScore >= 2.5) "স্যার" else "আপনি"
                    "sister_apu" -> "আপু"
                    "sister_bon" -> "বোন"
                    "public_friendly" -> if (casualScore >= 1.5) "ভাই" else "আপনি"
                    "debate_logic" -> pickNonFlirtHonorific(offScore, apuScore, bonScore, casualScore)
                    else -> "আপনি"
                }
            }
        }

        // 4. Recommended AI conversational tone aligned with classified relationship
        val recommendedTone = when (policyMode) {
            "flirt" -> "flirt"
            "debate" -> "debate"
            "polite" -> "warm_polite"
            "formal" -> "executive_formal"
            "sharp" -> "sharp_shut_down"
            else -> when (resolvedCategory) {
                "flirt" -> "flirt"
                "official", "client_business" -> "executive_formal"
                "sister_apu", "sister_bon" -> "warm_polite"
                "debate_logic" -> "debate"
                else -> settings.assistantTone
            }
        }

        // 5. Dialect Detection via SQLite 64-district dictionary
        val combinedRecent = (recentSlice.takeLast(5).map { it.text } + incomingText).joinToString(" ").lowercase()
        var detectedDialect = existingProfile?.detectedDialect?.takeIf { it.isNotBlank() } ?: "Standard"
        var dialectHint = ""
        for (entry in dictionary) {
            val terms = entry.term.split('/').map { it.trim().lowercase() }.filter { it.length >= 2 }
            if (terms.any { combinedRecent.contains(it) }) {
                detectedDialect = entry.district
                dialectHint = "${entry.district}: ${entry.replyHint}"
                break
            }
        }

        // 6. Zero-Token Deterministic Mood Tags + Memory Summary
        val moodTags = buildMoodTags(resolvedCategory, resolvedHonorific, detectedDialect, combinedRecent)
        val archiveCount = store.getArchiveCount(chatJid) + 1
        val summary = buildZeroTokenSummary(
            contactName = contactName,
            isGroup = isGroup,
            category = resolvedCategory,
            honorific = resolvedHonorific,
            moodTags = moodTags,
            turns = historyTurns,
            incomingText = incomingText,
            archiveCount = archiveCount,
            ownerName = settings.ownerName,
            existingSummary = existingProfile?.lastSummary.orEmpty()
        )

        // 7. Recall relevant older conversation turns from unlimited SQLite archive
        val recalledOlder = store.recallOlderTurns(chatJid, incomingText, recentSlice, maxResults = 4)

        // 8. Urgent Inbox Note Extraction
        var urgentSummary = ""
        if (!isGroup && URGENT_NOTE_REGEX.containsMatchIn(incomingText) && incomingText.length >= 8) {
            val tsLabel = SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date())
            urgentSummary = "[$resolvedCategory/$resolvedHonorific · $tsLabel] ${incomingText.replace(Regex("""\s+"""), " ").take(180)}"
            store.addInboxNote(chatJid, contactName, urgentSummary, "important")
        }

        // 9. Persist updated profile into SQLite contact_profiles table
        if (phoneKey.isNotBlank() && !isGroup) {
            store.upsertContactProfile(
                ContactRelationshipProfile(
                    phoneKey = phoneKey,
                    chatJid = chatJid,
                    contactName = contactName.ifBlank { existingProfile?.contactName ?: "+$phoneKey" },
                    category = resolvedCategory,
                    honorific = resolvedHonorific,
                    manualLock = isManualLocked,
                    detectedDialect = detectedDialect,
                    moodTags = moodTags,
                    lastSummary = summary,
                    officialScore = offScore,
                    flirtScore = flirtScore,
                    casualScore = casualScore,
                    apuScore = apuScore,
                    bonScore = bonScore,
                    msgCount = (existingProfile?.msgCount ?: 0) + 1,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }

        return ConversationAnalysis(
            phoneKey = phoneKey,
            category = resolvedCategory,
            honorific = resolvedHonorific,
            recommendedTone = recommendedTone,
            detectedDialect = detectedDialect,
            dialectHint = dialectHint,
            moodTags = moodTags,
            memorySummary = summary,
            recalledOlderTurns = recalledOlder,
            urgentNoteSummary = urgentSummary,
            confidenceLabel = "$resolvedCategory | $resolvedHonorific"
        )
    }

    fun inferGroupMemberHonorific(senderName: String, incomingText: String, turns: List<ChatTurn>): String {
        val sample = (turns.takeLast(6).map { it.text } + incomingText).joinToString(" ")
        return when {
            OFFICIAL_REGEX.containsMatchIn(sample) -> "স্যার"
            APU_REGEX.containsMatchIn(sample) || APU_REGEX.containsMatchIn(senderName) -> "আপু"
            BON_EXPLICIT_REGEX.containsMatchIn(sample) -> "বোন"
            FLIRT_REGEX.containsMatchIn(sample) -> "তুমি"
            BHAI_PEER_REGEX.containsMatchIn(sample) || BHAI_PEER_REGEX.containsMatchIn(senderName) -> "ভাই"
            else -> "ভাই"
        }
    }

    private fun pickNonFlirtHonorific(offScore: Double, apuScore: Double, bonScore: Double, casualScore: Double): String {
        return when {
            offScore >= max(apuScore, max(bonScore, casualScore)) && offScore >= 1.5 -> "স্যার"
            apuScore >= max(bonScore, casualScore) && apuScore >= 1.5 -> "আপু"
            bonScore >= casualScore && bonScore >= 1.5 -> "বোন"
            casualScore >= 1.2 -> "ভাই"
            else -> "আপনি"
        }
    }

    private fun buildMoodTags(category: String, honorific: String, dialect: String, joinedLower: String): String {
        val tags = mutableListOf<String>()
        tags.add(
            when (category) {
                "official" -> "Official/Formal"
                "client_business" -> "Client/Business"
                "flirt" -> "Flirty/Romantic"
                "sister_apu" -> "Respectful-Apu"
                "sister_bon" -> "Care-Bon"
                "debate_logic" -> "Logical/Debate"
                else -> "Public/Friendly"
            }
        )
        if (Regex("""(রাগ|অভিমান|মন খারাপ|কষ্ট|sad|angry|😭|😢)""").containsMatchIn(joinedLower)) {
            tags.add("Emotional")
        }
        if (dialect != "Standard" && dialect != "General") {
            tags.add("Dialect:$dialect")
        }
        tags.add("সম্বোধন:$honorific")
        return tags.distinct().take(4).joinToString(" · ")
    }

    private fun buildZeroTokenSummary(
        contactName: String,
        isGroup: Boolean,
        category: String,
        honorific: String,
        moodTags: String,
        turns: List<ChatTurn>,
        incomingText: String,
        archiveCount: Int,
        ownerName: String,
        existingSummary: String
    ): String {
        if (turns.isEmpty() && incomingText.isBlank()) return existingSummary
        val label = contactName.ifBlank { if (isGroup) "WhatsApp Group" else "Contact" }
        val userHighlights = mutableListOf<String>()
        val assistantHighlights = mutableListOf<String>()
        val seen = HashSet<String>()

        for (t in turns.takeLast(14)) {
            val clean = t.text.replace(Regex("""\s+"""), " ").trim()
            if (clean.isEmpty() || NOISE_ONLY_REGEX.matches(clean)) continue
            val snippet = if (clean.length > 85) clean.take(84) + "…" else clean
            if (!seen.add(snippet.lowercase())) continue
            if (t.role == "user") userHighlights.add(snippet) else assistantHighlights.add(snippet)
        }
        val curClean = incomingText.replace(Regex("""\s+"""), " ").trim()
        if (curClean.isNotEmpty() && !NOISE_ONLY_REGEX.matches(curClean)) {
            val curSnippet = if (curClean.length > 85) curClean.take(84) + "…" else curClean
            if (seen.add(curSnippet.lowercase())) userHighlights.add(curSnippet)
        }

        val parts = mutableListOf<String>()
        parts.add("${if (isGroup) "Group" else "Contact"}: $label ($archiveCount msgs, Type: $category [$honorific], $moodTags)")
        if (userHighlights.isNotEmpty()) {
            parts.add("User Topics: ${userHighlights.takeLast(3).joinToString(" | ")}")
        }
        if (assistantHighlights.isNotEmpty()) {
            parts.add("$ownerName/Bot Stance: ${assistantHighlights.takeLast(2).joinToString(" | ")}")
        }
        return parts.joinToString(" • ").take(880)
    }
}
