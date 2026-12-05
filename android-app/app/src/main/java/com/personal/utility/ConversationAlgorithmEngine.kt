package com.personal.utility

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

data class ConversationAnalysis(
    val phoneKey: String,
    val category: String, // official, client_business, flirt, sister_apu, sister_bon, debate_logic, public_friendly, peer_tui
    val honorific: String, // তুই, তুমি, আপনি, স্যার, ভাই, আপু, বোন
    val recommendedTone: String, // executive_formal, flirt, debate, warm_polite, witty_flirty, sharp_shut_down
    val detectedDialect: String,
    val dialectHint: String,
    val moodTags: String,
    val memorySummary: String,
    val recalledOlderTurns: List<ChatTurn>,
    val urgentNoteSummary: String,
    val confidenceLabel: String,
    val customNickname: String = "",
    val mirrorSource: String = "default_safe",
    val intentTag: String = "general",
    val topicHint: String = "",
    val languageStyle: String = "Bangla/Banglish",
    val lengthStyle: String = "medium",
    val burstPattern: String = "single_or_double",
    val recommendedBubbleCount: Int = 1,
    val ownerStyleExamples: List<String> = emptyList(),
    val isFirstTimeUnknown: Boolean = false
)

object ConversationAlgorithmEngine {

    // Strictly true authority/sir markers (never triggers on everyday money/work/order words)
    private val TRUE_SIR_TITLE_REGEX = Regex(
        """(?:\bsir\b|\bboss\b|\bmd\b|\bceo\b|\bdirector\b|\bprincipal\b|\bchairman\b|\bdean\b|\bprofessor\b|\bteacher\b|স্যার|বস|প্রিন্সিপাল|অধ্যক্ষ)""",
        RegexOption.IGNORE_CASE
    )

    private val OFFICIAL_AUTHORITY_REGEX = Regex(
        """(?:\bsir\b|\bboss\b|\bmanaging\s+director\b|\bhr\s+head\b|স্যার|বস|অধ্যক্ষ)""",
        RegexOption.IGNORE_CASE
    )

    private val BUSINESS_WORK_REGEX = Regex(
        """(?:\bclient\b|\bproject\b|\bmeeting\b|\binvoice\b|\bdeadline\b|\breport\b|\boffice\b|\bcompany\b|\bquotation\b|\border\b|\bdelivery\b|\bsalary\b|\bbudget\b|\bprice\b|\brate\b|\bbuy\b|\bservice\b|\bdeal\b|\bpackage\b|\bwork\b|\bpayment\b|মিটিং|প্রজেক্ট|ক্লায়েন্ট|ক্লায়েন্ট|ইনভয়েস|অর্ডার|ডেলিভারি|কোম্পানি|বেতন|চাকরি|বাজেট|হিসাব|পেমেন্ট|টাকা\s*পাঠা|বিকাশ\s*কর|দাম\s*কত|সার্ভিস|কাজ\s*কর|ডিল|প্যাকেজ|রেট)""",
        RegexOption.IGNORE_CASE
    )

    private val TUI_PRONOUN_REGEX = Regex(
        """(?:^|[\s,.!?।])(তুই|তোকে|তোর|তোরে|তোরাই|tui|toke|tor|tore|kire|কিরে|আছিস|করিস|বলিস|পাঠাস|আসিস|দেখিস|থাকিস|যাস|খাস|নিছিস|গেছিস|দিলি|নিবি|যাবি|করবি|বলবি|শালার|দোস্ত|মামা)(?=$|[\s,.!?।])""",
        RegexOption.IGNORE_CASE
    )

    private val TUMI_PRONOUN_REGEX = Regex(
        """(?:^|[\s,.!?।])(তুমি|তোমাকে|তোমার|তোমায়|তোমাকেই|tumi|tomake|tomar|tomay|আছো|করছো|খেয়েছো|খাইছো|বলো|দাও|করো|যাও|এসো|নাও|শোনো|পাঠাও|পারো|থাকো)(?=$|[\s,.!?।])""",
        RegexOption.IGNORE_CASE
    )

    private val APNI_PRONOUN_REGEX = Regex(
        """(?:^|[\s,.!?।])(আপনি|আপনাকে|আপনার|আপনাকেই|apni|apnake|apnar|আছেন|করছেন|বলুন|বলেন|দিন|দেন|করুন|করেন|যান|আসুন|আসেন|নিন|নেন|শুনুন|পাঠান|পারেন|থাকেন|জি|জ্বি)(?=$|[\s,.!?।])""",
        RegexOption.IGNORE_CASE
    )

    // Pet names like "জান সোনা পাখি ময়না", "জান", "সোনা", "পাখি", "ময়না", "কলিজা", "বাবু"
    private val PET_NAME_SEQ_REGEX = Regex(
        """(?:(?:জানু?|সোনা|সোনারে?|পাখি|ময়না|ময়না|কলিজা|বাবু|লক্ষ্মী|jaan|jaanu|shona|sona|pakhi|moyna|kolija|baby|babe|sweetheart)(?:\s+(?:জানু?|সোনা|পাখি|ময়না|ময়না|কলিজা|বাবু|লক্ষ্মী|jaan|shona|sona|pakhi|moyna|kolija|baby|babe|sweetheart)){0,4})""",
        RegexOption.IGNORE_CASE
    )

    private val FLIRT_REGEX = Regex(
        """(?:\bflirt\b|\bjaan\b|\bbaby\b|\bsweetheart\b|\blove\b|\bmiss\s*you\b|\bcute\b|\bhandsome\b|\bbeautiful\b|\bgorgeous\b|\bcrush\b|\bdate\b|ফ্লার্ট|জান|সোনা|পাখি|ময়না|ময়না|কলিজা|মিস\s*কর|ভালোবাস|ভালবাস|কিউট|সুন্দর|অভিমান|রাগ\s*করে|স্বপ্নে|পাগল\s*কর|খুনসুটি|মনে\s*পড়|তোমায়|তোমাকে\s*ভালো|😉|😘|😍|🥰|🤭|❤️|💖|💘|💋)""",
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

    private val BANGLA_UNICODE_REGEX = Regex("""[\u0980-\u09FF]""")
    private val BANGLISH_WORD_REGEX = Regex(
        """\b(?:kemon|aso|acho|korcho|korso|koro|tumi|tui|apni|bhai|vai|apu|ki|bol|bolo|hobe|na|nai|ache|ase|accha|achha|valo|bhalo|amake|toke|tomar|kothay|kire|shona|jaan|thak|jabo|khaiso|kheyecho|korbi|bolbi|keno|kn|kisu|kichu)\b""",
        RegexOption.IGNORE_CASE
    )

    data class OwnerStyleMetrics(
        val languageStyle: String,
        val lengthStyle: String,
        val burstPattern: String,
        val recommendedBubbleCount: Int,
        val examples: List<String>
    )

    fun computeOwnerStyleMetrics(
        chatSamples: List<ChatTurn>,
        globalSamples: List<ChatTurn>,
        fallbackText: String = ""
    ): OwnerStyleMetrics {
        val cleanFilter: (ChatTurn) -> Boolean = { t ->
            val s = t.text.trim()
            s.isNotEmpty() && !(s.startsWith("[") && s.endsWith("]") && s.length < 40)
        }
        val chatClean = chatSamples.filter(cleanFilter)
        val globalClean = globalSamples.filter(cleanFilter)
        val primary = when {
            chatClean.size >= 4 -> chatClean
            chatClean.isNotEmpty() -> (chatClean + globalClean).distinctBy { "${it.timestampMs}|${it.text}" }
            else -> globalClean
        }

        val textCorpus = primary.map { it.text.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { listOf(fallbackText.trim()).filter { it.isNotEmpty() } }

        var banglaCount = 0
        var banglishCount = 0
        var englishCount = 0
        var totalLen = 0
        for (txt in textCorpus) {
            totalLen += txt.length
            val hasBn = BANGLA_UNICODE_REGEX.containsMatchIn(txt)
            val hasBanglish = BANGLISH_WORD_REGEX.containsMatchIn(txt)
            when {
                hasBn && hasBanglish -> { banglaCount++; banglishCount++ }
                hasBn -> banglaCount++
                hasBanglish -> banglishCount++
                txt.any { it in 'a'..'z' || it in 'A'..'Z' } -> englishCount++
            }
        }
        val totalN = max(1, textCorpus.size)
        val languageStyle = when {
            banglaCount >= totalN * 0.45 && banglishCount >= totalN * 0.2 -> "Bangla_and_Banglish"
            banglaCount >= banglishCount && banglaCount >= englishCount && banglaCount > 0 -> "Bangla_Unicode"
            banglishCount >= englishCount && banglishCount > 0 -> "Banglish_Roman"
            englishCount > 0 -> "English"
            else -> "Bangla/Banglish"
        }

        val avgLen = totalLen / totalN
        val lengthStyle = when {
            primary.isEmpty() -> "medium"
            avgLen < 38 -> "short_punchy"
            avgLen <= 110 -> "medium"
            else -> "detailed_long"
        }

        val sorted = (if (chatClean.size >= 3) chatClean else primary)
            .filter { it.timestampMs > 0L }
            .sortedBy { it.timestampMs }
        var burstPairs = 0
        for (i in 1 until sorted.size) {
            val gap = sorted[i].timestampMs - sorted[i - 1].timestampMs
            if (gap in 1L..90_000L) burstPairs++
        }
        val burstRatio = if (sorted.size > 1) burstPairs.toDouble() / (sorted.size - 1) else 0.0
        val (burstPattern, recommendedBubbles) = when {
            burstPairs >= 2 || burstRatio >= 0.25 ->
                "multi_burst_2_4" to (if (avgLen < 55) 3 else 2)
            lengthStyle == "detailed_long" ->
                "long_detailed" to 1
            else ->
                "short_single" to 1
        }

        val examples = LinkedHashSet<String>()
        for (t in chatClean.asReversed()) {
            val clean = t.text.replace(Regex("""\s+"""), " ").trim()
            if (clean.length >= 2 && !NOISE_ONLY_REGEX.matches(clean)) {
                examples.add(clean.take(140))
            }
            if (examples.size >= 6) break
        }
        if (examples.size < 4) {
            for (t in globalClean.asReversed()) {
                val clean = t.text.replace(Regex("""\s+"""), " ").trim()
                if (clean.length >= 2 && !NOISE_ONLY_REGEX.matches(clean)) {
                    examples.add(clean.take(140))
                }
                if (examples.size >= 6) break
            }
        }

        return OwnerStyleMetrics(
            languageStyle = languageStyle,
            lengthStyle = lengthStyle,
            burstPattern = burstPattern,
            recommendedBubbleCount = recommendedBubbles,
            examples = examples.toList()
        )
    }

    fun extractPetNameChain(text: String): String {
        if (text.isBlank()) return ""
        val matches = PET_NAME_SEQ_REGEX.findAll(text).map { it.value.trim() }.toList()
        if (matches.isEmpty()) return ""
        return matches.maxByOrNull { it.length }?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
    }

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
        val canonChat = BotConfigStore.resolveCanonicalJidSafe(chatJid)
        val phoneKey = BotConfigStore.normalizePhoneKey(senderPhone.ifBlank { senderJid.ifBlank { canonChat } })
            .ifEmpty { canonChat.substringBefore('@').ifEmpty { senderJid.substringBefore('@') } }

        val historyTurns = store.getExtendedTurns(canonChat, limit = 60)
        val recentSlice = historyTurns.takeLast(14)
        val existingProfile = store.getContactProfile(canonChat, senderPhone)
        val dictionary = store.getDialectEntries()

        var offScore = (existingProfile?.officialScore ?: 0.0) * 0.85
        var flirtScore = (existingProfile?.flirtScore ?: 0.0) * 0.85
        var casualScore = (existingProfile?.casualScore ?: 0.0) * 0.85
        var apuScore = (existingProfile?.apuScore ?: 0.0) * 0.85
        var bonScore = (existingProfile?.bonScore ?: 0.0) * 0.85
        var tuiScore = 0.0
        var tumiScore = 0.0
        var apniScore = 0.0
        var debateScore = 0.0
        var clientScore = 0.0

        // Contact name explicit clues
        val lowerName = contactName.lowercase()
        val nameHasSirTitle = TRUE_SIR_TITLE_REGEX.containsMatchIn(lowerName)
        if (nameHasSirTitle) offScore += 5.5
        if (APU_REGEX.containsMatchIn(lowerName)) apuScore += 5.5
        if (BON_EXPLICIT_REGEX.containsMatchIn(lowerName)) bonScore += 5.5
        if (BHAI_PEER_REGEX.containsMatchIn(lowerName)) casualScore += 4.0

        // Separate OWNER's manual turns from incoming USER turns (ignore old "assistant" guesses!)
        val ownerTurns = historyTurns.filter { it.role == "owner" }
        val userTurns = historyTurns.filter { it.role == "user" }

        var ownerTui = 0.0
        var ownerTumi = 0.0
        var ownerApni = 0.0
        var ownerSir = 0.0
        var ownerBhai = 0.0
        var ownerApu = 0.0
        var ownerBon = 0.0
        var ownerPetName = ""

        val ownerCount = ownerTurns.size
        ownerTurns.forEachIndexed { idx, turn ->
            val w = if (idx >= ownerCount - 5) 3.0 else 1.5
            val t = turn.text
            if (TUI_PRONOUN_REGEX.containsMatchIn(t)) ownerTui += w
            if (TUMI_PRONOUN_REGEX.containsMatchIn(t)) ownerTumi += w
            if (APNI_PRONOUN_REGEX.containsMatchIn(t)) ownerApni += w
            if (OFFICIAL_AUTHORITY_REGEX.containsMatchIn(t)) ownerSir += w * 1.2
            if (BHAI_PEER_REGEX.containsMatchIn(t)) ownerBhai += w * 0.8
            if (APU_REGEX.containsMatchIn(t)) ownerApu += w
            if (BON_EXPLICIT_REGEX.containsMatchIn(t)) ownerBon += w
            val pet = extractPetNameChain(t)
            if (pet.length > ownerPetName.length) ownerPetName = pet
        }

        // Scan USER turns + latest incoming message (exclude bot's own old guesses)
        var incomingPetName = extractPetNameChain(incomingText)
        val userCount = userTurns.size
        val userSamples = ArrayList<Pair<String, Double>>(userCount + 2)
        userTurns.forEachIndexed { idx, turn ->
            val w = when {
                idx >= userCount - 4 -> 1.6
                idx >= userCount - 15 -> 1.1
                else -> 0.7
            }
            userSamples.add(turn.text to w)
        }
        userSamples.add(incomingText to 2.8)

        var callerSaidBhaiya = false
        for ((txt, w) in userSamples) {
            if (txt.isBlank()) continue
            if (TUI_PRONOUN_REGEX.containsMatchIn(txt)) tuiScore += 2.2 * w
            if (TUMI_PRONOUN_REGEX.containsMatchIn(txt)) tumiScore += 1.6 * w
            if (APNI_PRONOUN_REGEX.containsMatchIn(txt)) apniScore += 1.6 * w
            if (OFFICIAL_AUTHORITY_REGEX.containsMatchIn(txt)) offScore += 1.1 * w
            if (BUSINESS_WORK_REGEX.containsMatchIn(txt)) clientScore += 1.5 * w
            if (FLIRT_REGEX.containsMatchIn(txt)) flirtScore += 2.2 * w
            if (APU_REGEX.containsMatchIn(txt)) apuScore += 2.3 * w
            if (BON_EXPLICIT_REGEX.containsMatchIn(txt)) bonScore += 2.4 * w
            if (CALLER_SAYS_BHAIYA_REGEX.containsMatchIn(txt)) {
                callerSaidBhaiya = true
                bonScore += 1.2 * w
            }
            if (BHAI_PEER_REGEX.containsMatchIn(txt)) casualScore += 1.9 * w
            if (DEBATE_REGEX.containsMatchIn(txt)) debateScore += 1.8 * w
            if (incomingPetName.isBlank()) {
                val p = extractPetNameChain(txt)
                if (p.isNotBlank()) incomingPetName = p
            }
        }

        val detectedPetName = when {
            existingProfile?.manualLock == true && existingProfile.customNickname.isNotBlank() -> existingProfile.customNickname
            ownerPetName.isNotBlank() -> ownerPetName
            incomingPetName.isNotBlank() && tuiScore < 1.0 && offScore < 3.0 -> incomingPetName
            !existingProfile?.customNickname.isNullOrBlank() -> existingProfile?.customNickname.orEmpty()
            else -> ""
        }

        val policyMode = policy?.mode.orEmpty()
        val isManualLocked = existingProfile?.manualLock == true
        val resolvedCategory: String
        val resolvedHonorific: String
        val mirrorSource: String

        when {
            policyMode == "formal" -> {
                resolvedCategory = "official"
                resolvedHonorific = "স্যার"
                offScore = max(offScore, 10.0)
                mirrorSource = "policy_formal"
            }
            policyMode == "flirt" -> {
                resolvedCategory = "flirt"
                resolvedHonorific = if (ownerTui > ownerTumi && ownerTui >= 2.0) "তুই"
                else if (isManualLocked && existingProfile?.honorific in setOf("তুই", "তুমি")) existingProfile!!.honorific
                else "তুমি"
                flirtScore = max(flirtScore, 10.0)
                mirrorSource = "policy_flirt"
            }
            policyMode == "debate" -> {
                resolvedCategory = "debate_logic"
                resolvedHonorific = when {
                    isManualLocked && existingProfile != null -> existingProfile.honorific
                    ownerTui >= 2.0 -> "তুই"
                    ownerTumi >= 2.0 -> "তুমি"
                    ownerApni >= 2.0 -> "আপনি"
                    else -> pickBestNonSirFallback(tuiScore, tumiScore, apniScore, apuScore, bonScore, casualScore, offScore, nameHasSirTitle)
                }
                mirrorSource = "policy_debate"
            }
            policyMode == "polite" -> {
                resolvedCategory = if (nameHasSirTitle || ownerSir >= 2.0) "official" else "public_friendly"
                resolvedHonorific = when {
                    isManualLocked && existingProfile != null -> existingProfile.honorific
                    nameHasSirTitle || ownerSir >= 2.0 -> "স্যার"
                    apuScore >= 3.0 -> "আপু"
                    else -> "আপনি"
                }
                mirrorSource = "policy_polite"
            }
            isManualLocked && existingProfile != null -> {
                resolvedCategory = existingProfile.category
                resolvedHonorific = existingProfile.honorific
                mirrorSource = "manual_lock"
            }
            // Owner's own manual chat history dictates how the bot mirrors that person!
            maxOf(ownerTui, ownerTumi, ownerApni, ownerSir, ownerApu, ownerBon, ownerBhai) >= 1.5 -> {
                val ownerBest = listOf(
                    "স্যার" to ownerSir,
                    "আপু" to ownerApu,
                    "বোন" to ownerBon,
                    "তুই" to ownerTui,
                    "তুমি" to ownerTumi,
                    "ভাই" to ownerBhai,
                    "আপনি" to ownerApni
                ).maxByOrNull { it.second }!!
                resolvedHonorific = ownerBest.first
                resolvedCategory = when (resolvedHonorific) {
                    "স্যার" -> "official"
                    "তুই" -> if (flirtScore >= 4.0) "flirt" else "peer_tui"
                    "তুমি" -> if (flirtScore >= 2.5 || ownerPetName.isNotBlank()) "flirt" else "public_friendly"
                    "আপু" -> "sister_apu"
                    "বোন" -> "sister_bon"
                    "ভাই" -> "public_friendly"
                    else -> if (clientScore >= 2.0) "client_business" else "public_friendly"
                }
                mirrorSource = "owner_history"
            }
            else -> {
                // Incoming / Contact Name mirror with STRICT anti-false-Sir guard
                val genuineSir = (nameHasSirTitle || (offScore >= 4.5 && tuiScore == 0.0 && tumiScore == 0.0 && casualScore < 2.0))
                val isFlirt = flirtScore >= 3.0 || (detectedPetName.isNotBlank() && tuiScore < 1.5 && !genuineSir)

                resolvedHonorific = when {
                    genuineSir -> "স্যার"
                    apuScore >= 3.0 && !isFlirt -> "আপু"
                    bonScore >= 3.0 && !(callerSaidBhaiya && isFlirt) -> "বোন"
                    tuiScore >= 2.2 -> "তুই"
                    isFlirt || tumiScore >= 2.5 -> "তুমি"
                    casualScore >= 2.5 && apniScore < casualScore -> "ভাই"
                    apniScore >= 1.5 || clientScore >= 1.5 -> "আপনি"
                    nameHasSirTitle -> "স্যার"
                    else -> "আপনি" // Safe polite default for unrecognized strangers (never random "স্যার" or "তুই")
                }

                resolvedCategory = when {
                    genuineSir -> "official"
                    isFlirt -> "flirt"
                    debateScore >= 2.8 -> "debate_logic"
                    resolvedHonorific == "আপু" -> "sister_apu"
                    resolvedHonorific == "বোন" -> "sister_bon"
                    resolvedHonorific == "তুই" -> "peer_tui"
                    clientScore >= 2.0 -> "client_business"
                    else -> "public_friendly"
                }
                mirrorSource = if (nameHasSirTitle) "contact_name" else "incoming_mirror"
            }
        }

        val recommendedTone = when (policyMode) {
            "flirt" -> "flirt"
            "debate" -> "debate"
            "polite" -> "warm_polite"
            "formal" -> "executive_formal"
            "sharp" -> "sharp_shut_down"
            else -> when (resolvedCategory) {
                "flirt" -> "flirt"
                "official" -> "executive_formal"
                "client_business" -> "warm_polite"
                "sister_apu", "sister_bon" -> "warm_polite"
                "debate_logic" -> "debate"
                else -> settings.assistantTone
            }
        }

        // Dialect Detection via SQLite 64-district dictionary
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

        val (intentTag, topicHint) = classifyIntentAndTopic(incomingText, resolvedCategory, policyMode)
        val moodTags = buildMoodTags(resolvedCategory, resolvedHonorific, detectedDialect, combinedRecent, detectedPetName)
        val archiveCount = store.getArchiveCount(canonChat) + 1
        val summary = buildZeroTokenSummary(
            contactName = contactName,
            isGroup = isGroup,
            category = resolvedCategory,
            honorific = resolvedHonorific,
            customNickname = detectedPetName,
            moodTags = moodTags,
            turns = historyTurns,
            incomingText = incomingText,
            archiveCount = archiveCount,
            ownerName = settings.ownerName,
            existingSummary = existingProfile?.lastSummary.orEmpty()
        )

        val recalledOlder = store.recallOlderTurns(canonChat, incomingText, recentSlice, maxResults = 4)

        var urgentSummary = ""
        if (!isGroup && URGENT_NOTE_REGEX.containsMatchIn(incomingText) && incomingText.length >= 8) {
            val tsLabel = SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date())
            urgentSummary = "[$resolvedCategory/$resolvedHonorific · $tsLabel] ${incomingText.replace(Regex("""\s+"""), " ").take(180)}"
            store.addInboxNote(canonChat, contactName, urgentSummary, "important")
        }

        if (phoneKey.isNotBlank() && !isGroup) {
            store.upsertContactProfile(
                ContactRelationshipProfile(
                    phoneKey = phoneKey,
                    chatJid = canonChat,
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
                    updatedAtMs = System.currentTimeMillis(),
                    customNickname = detectedPetName
                )
            )
        }

        val (chatOwnerSamples, globalOwnerSamples) = store.getOwnerStyleSamples(canonChat)
        val ownerStyle = computeOwnerStyleMetrics(chatOwnerSamples, globalOwnerSamples, incomingText)
        val hasPriorInteraction = ownerTurns.isNotEmpty() ||
            historyTurns.any { it.role == "assistant" } ||
            userTurns.size > 1 ||
            (existingProfile != null && existingProfile.msgCount > 0)
        val isFirstTimeUnknown = !hasPriorInteraction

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
            confidenceLabel = buildString {
                append("$resolvedCategory | $resolvedHonorific")
                if (detectedPetName.isNotBlank()) append(" ($detectedPetName)")
            },
            customNickname = detectedPetName,
            mirrorSource = mirrorSource,
            intentTag = intentTag,
            topicHint = topicHint,
            languageStyle = ownerStyle.languageStyle,
            lengthStyle = ownerStyle.lengthStyle,
            burstPattern = ownerStyle.burstPattern,
            recommendedBubbleCount = ownerStyle.recommendedBubbleCount,
            ownerStyleExamples = ownerStyle.examples,
            isFirstTimeUnknown = isFirstTimeUnknown
        )
    }

    fun inferGroupMemberHonorific(
        senderName: String,
        incomingText: String,
        turns: List<ChatTurn>,
        memberProfile: ContactRelationshipProfile? = null
    ): String {
        if (memberProfile != null && memberProfile.honorific.isNotBlank()) {
            return memberProfile.honorific
        }
        val sample = (turns.takeLast(6).map { it.text } + incomingText).joinToString(" ")
        return when {
            TUI_PRONOUN_REGEX.containsMatchIn(incomingText) -> "তুই"
            APU_REGEX.containsMatchIn(sample) || APU_REGEX.containsMatchIn(senderName) -> "আপু"
            BON_EXPLICIT_REGEX.containsMatchIn(sample) -> "বোন"
            TUMI_PRONOUN_REGEX.containsMatchIn(incomingText) || FLIRT_REGEX.containsMatchIn(incomingText) -> "তুমি"
            APNI_PRONOUN_REGEX.containsMatchIn(incomingText) -> "আপনি"
            BHAI_PEER_REGEX.containsMatchIn(sample) || BHAI_PEER_REGEX.containsMatchIn(senderName) -> "ভাই"
            else -> "ভাই"
        }
    }

    private fun pickBestNonSirFallback(
        tuiScore: Double,
        tumiScore: Double,
        apniScore: Double,
        apuScore: Double,
        bonScore: Double,
        casualScore: Double,
        offScore: Double,
        nameHasSirTitle: Boolean
    ): String {
        return when {
            (nameHasSirTitle || offScore >= 4.5) && tuiScore == 0.0 -> "স্যার"
            tuiScore >= 2.2 -> "তুই"
            apuScore >= max(bonScore, casualScore) && apuScore >= 2.5 -> "আপু"
            bonScore >= casualScore && bonScore >= 2.5 -> "বোন"
            tumiScore >= 2.5 -> "তুমি"
            casualScore >= 2.0 -> "ভাই"
            apniScore >= 1.0 -> "আপনি"
            else -> "আপনি"
        }
    }

    private fun classifyIntentAndTopic(incomingText: String, category: String, policyMode: String): Pair<String, String> {
        val clean = incomingText.replace(Regex("""\[Voice Note \([^)]*\) Transcript:\s*"?([^"\]]+)"?\]"""), "$1").trim()
        val lower = clean.lowercase()
        val intent = when {
            incomingText.contains("[Voice Note") && !incomingText.contains("Transcript:") -> "voice_meta"
            Regex("""(টাকা|ধার|লোন|loan|tk|invest|বিনিয়োগ|ফ্ল্যাট|বাসা ভাড়া|রুম ভাড়া|মেস)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "boundary_money_flat"
            Regex("""(assalamu|salam|সালাম|আসসালামু)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "salam"
            Regex("""(মন খারাপ|কষ্ট|রাগ|অভিমান|sad|angry|upset|hurt|😭|😢)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "emotion_hurt"
            policyMode == "debate" || category == "debate_logic" || DEBATE_REGEX.containsMatchIn(lower) -> "debate_logic"
            FLIRT_REGEX.containsMatchIn(lower) -> "flirt_romantic"
            Regex("""(কে তুমি|আপনি কে|বট নাকি|who are you|\bbot\b|\bai\b নাকি|নাম কি)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "identity"
            Regex("""(কোথায়|kothay|কি কর|ki kor|ব্যস্ত|busy|call|কল|আসবে কখন|ফ্রি কখন)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "busy_location"
            Regex("""(price|দাম|সার্ভিস|অর্ডার|order|পেমেন্ট|payment|প্রজেক্ট|project|মিটিং|meeting|ক্লায়েন্ট)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "business_inquiry"
            Regex("""(thanks|ধন্যবাদ|থ্যাংকস|thank you|শুকরিয়া)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "thanks"
            Regex("""(hi+|hello+|hey+|হাই|হ্যালো|নমস্কার|কেমন আছ|kemon ach|ki khobor|কি খবর|কি অবস্থা|কিরে)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "greeting"
            clean.contains("?") || Regex("""(কেন|কিভাবে|কখন|কয়টা|কোন|হবে|পারব|please|প্লিজ|বলো তো|বলেন তো)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "question"
            else -> "general"
        }
        val words = clean
            .split(Regex("""[\s,.!?;:'"()\[\]{}]+"""))
            .filter { it.length >= 2 }
            .take(5)
            .joinToString(" ")
        return intent to words
    }

    private fun buildMoodTags(
        category: String,
        honorific: String,
        dialect: String,
        joinedLower: String,
        customNickname: String
    ): String {
        val tags = mutableListOf<String>()
        tags.add(
            when (category) {
                "official" -> "Official/Sir"
                "client_business" -> "Client/Business"
                "flirt" -> "Flirty/Close"
                "peer_tui" -> "Close-Peer(তুই)"
                "sister_apu" -> "Respectful-Apu"
                "sister_bon" -> "Care-Bon"
                "debate_logic" -> "Logical/Debate"
                else -> "Friendly/Polite"
            }
        )
        if (Regex("""(রাগ|অভিমান|মন খারাপ|কষ্ট|sad|angry|😭|😢)""").containsMatchIn(joinedLower)) {
            tags.add("Emotional")
        }
        if (dialect != "Standard" && dialect != "General") {
            tags.add("Dialect:$dialect")
        }
        tags.add("সম্বোধন:$honorific")
        if (customNickname.isNotBlank()) {
            tags.add("ডাকনাম:$customNickname")
        }
        return tags.distinct().take(5).joinToString(" · ")
    }

    private fun buildZeroTokenSummary(
        contactName: String,
        isGroup: Boolean,
        category: String,
        honorific: String,
        customNickname: String,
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
        val ownerHighlights = mutableListOf<String>()
        val seen = HashSet<String>()

        for (t in turns.takeLast(14)) {
            val clean = t.text.replace(Regex("""\s+"""), " ").trim()
            if (clean.isEmpty() || NOISE_ONLY_REGEX.matches(clean)) continue
            val snippet = if (clean.length > 85) clean.take(84) + "…" else clean
            if (!seen.add(snippet.lowercase())) continue
            if (t.role == "user") userHighlights.add(snippet) else ownerHighlights.add(snippet)
        }
        val curClean = incomingText.replace(Regex("""\s+"""), " ").trim()
        if (curClean.isNotEmpty() && !NOISE_ONLY_REGEX.matches(curClean)) {
            val curSnippet = if (curClean.length > 85) curClean.take(84) + "…" else curClean
            if (seen.add(curSnippet.lowercase())) userHighlights.add(curSnippet)
        }

        val nickTag = if (customNickname.isNotBlank()) " / \"$customNickname\"" else ""
        val parts = mutableListOf<String>()
        parts.add("${if (isGroup) "Group" else "Contact"}: $label ($archiveCount msgs, Type: $category [$honorific$nickTag], $moodTags)")
        if (userHighlights.isNotEmpty()) {
            parts.add("User Topics: ${userHighlights.takeLast(3).joinToString(" | ")}")
        }
        if (ownerHighlights.isNotEmpty()) {
            parts.add("$ownerName/Bot Stance: ${ownerHighlights.takeLast(2).joinToString(" | ")}")
        }
        return parts.joinToString(" • ").take(880)
    }
}
