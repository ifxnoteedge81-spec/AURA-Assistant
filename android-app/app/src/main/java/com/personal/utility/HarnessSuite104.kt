package com.personal.utility

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// ============================================================================
// WaNexus 104-Harness Engine (Android Native Kotlin Edition — Pure SDK)
// Exact 1:1 ID parity with server/harnessSuite104.ts (001..104)
// ============================================================================

data class HarnessDef(
    val number: Int,
    val id: String,
    val title: String,
    val phase: Int,
    val engine: String,
    val mode: String
)

data class InboundHarnessResult(
    val allowed: Boolean,
    val dropReason: String = "",
    val safeModeActive: Boolean = false,
    val isOptedOut: Boolean = false,
    val normalizedText: String = "",
    val dialectHints: List<String> = emptyList(),
    val slangExpanded: List<String> = emptyList(),
    val sarcasmSuspected: Boolean = false,
    val urgencyScore: Int = 10,
    val temporalDateDhaka: String = "",
    val promptInjectionDetected: Boolean = false,
    val phishingSuspicious: Boolean = false,
    val phishingScore: Int = 0,
    val phishingReasons: List<String> = emptyList(),
    val mediaSafetyBlocked: Boolean = false,
    val stickerFloodTriggered: Boolean = false,
    val paymentSummary: String = "",
    val piiRedactedCount: Int = 0,
    val quietHoursActive: Boolean = false,
    val quietHoursReplyText: String = ""
)

data class OutboundHarnessResult(
    val text: String,
    val qualityScore: Int,
    val banRisk: String,
    val fakePromiseFlagged: Boolean,
    val piiRedactions: Int,
    val toxicityFiltered: Boolean,
    val pronounFixed: Boolean,
    val markdownFixed: Boolean
)

data class SmokeAuditResult(
    val ok: Boolean,
    val total: Int,
    val uniqueIds: Int,
    val missingNumbers: List<Int>,
    val phasesCovered: Int,
    val issues: List<String>
)

data class DeadLetterEntry(
    val jid: String,
    val text: String,
    val error: String,
    val timestampMs: Long
)

object HarnessSuite104 {

    private const val PREF_NAME = "wanexus_harness_104"
    private const val KEY_SAFE_MODE = "safe_mode_enabled"
    private const val KEY_QUIET_ENABLED = "quiet_hours_enabled"
    private const val KEY_QUIET_START = "quiet_start_hour"
    private const val KEY_QUIET_END = "quiet_end_hour"
    private const val KEY_OPT_OUT_SET = "opt_out_jids"
    private const val KEY_DIGEST_DATE = "digest_date"
    private const val KEY_INBOUND_COUNT = "stat_inbound"
    private const val KEY_OUTBOUND_COUNT = "stat_outbound"
    private const val KEY_DEDUP_COUNT = "stat_dedup"
    private const val KEY_STALE_COUNT = "stat_stale"
    private const val KEY_PHISHING_COUNT = "stat_phishing"
    private const val KEY_INJECTION_COUNT = "stat_injection"
    private const val KEY_PII_COUNT = "stat_pii"
    private const val KEY_FLOOD_COUNT = "stat_flood"
    private const val KEY_RAID_COUNT = "stat_raid"
    private const val KEY_FAKE_PROMISE_COUNT = "stat_fake_promise"
    private const val KEY_MD_FIX_COUNT = "stat_md_fix"
    private const val KEY_PRONOUN_FIX_COUNT = "stat_pronoun_fix"
    private const val KEY_QUALITY_SUM = "stat_quality_sum"
    private const val KEY_QUALITY_CNT = "stat_quality_cnt"

    val REGISTRY: List<HarnessDef> = listOf(
        // Phase 1: Transport & Lifecycle (001-005)
        HarnessDef(1, "001_baileys_client_initializer", "Baileys Client Initializer", 1, "whatsmeow / Baileys", "active"),
        HarnessDef(2, "002_pairing_code_gateway", "Pairing Code Express Gateway", 1, "Pairing Code Gateway", "active"),
        HarnessDef(3, "003_session_persistence_engine", "Session Persistence Engine", 1, "SQLite / FS Snapshot", "active"),
        HarnessDef(4, "004_auto_reconnect_guard", "Auto-Reconnect & Keep-Alive Guard", 1, "Local Runtime Guard", "guard"),
        HarnessDef(5, "005_anti_ban_delay_simulator", "Anti-Ban Human Delay Simulator", 1, "Presence Typing API", "active"),
        // Phase 2: Routing & Admin (006-010)
        HarnessDef(6, "006_message_event_listener", "Message Event Listener", 2, "Bridge Event Bus", "active"),
        HarnessDef(7, "007_message_type_classifier", "Message Type Classifier", 2, "Local Classifier", "active"),
        HarnessDef(8, "008_context_router", "Context Router", 2, "Local Router", "active"),
        HarnessDef(9, "009_self_chat_text_parser", "Self-Chat Text Admin Parser", 2, "AI + Local NLP", "active"),
        HarnessDef(10, "010_self_chat_voice_admin", "Self-Chat Voice Command Transcriber & Intent Interpreter", 2, "STT + AI Pipeline", "active"),
        // Phase 3: Identity, Memory & Dialect (011-016)
        HarnessDef(11, "011_contact_identity_extractor", "Contact Identity Extractor", 3, "Local Extractor", "active"),
        HarnessDef(12, "012_chat_context_scanner", "Historical Chat Context Scanner", 3, "SQLite Memory Store", "active"),
        HarnessDef(13, "013_relationship_classifier", "Relationship Classifier", 3, "Local Heuristic + AI", "active"),
        HarnessDef(14, "014_tone_persona_selector", "Dynamic Tone & Persona Selector", 3, "Local Policy Matrix", "active"),
        HarnessDef(15, "015_long_term_memory_storage", "Long-term Chat Memory Storage", 3, "SQLite Archive", "active"),
        HarnessDef(16, "016_banglish_code_switch_parser", "Banglish & Code-Switching Parser", 3, "Local Lexicon Engine", "active"),
        // Phase 4: Media Intelligence (017-022)
        HarnessDef(17, "017_voice_note_downloader", "Voice Note Audio Downloader/Converter", 4, "Bridge Media Stream", "active"),
        HarnessDef(18, "018_whisper_speech_transcriber", "Speech-to-Text Transcriber (Whisper Auto-Switcher)", 4, "STT Router", "monitor"),
        HarnessDef(19, "019_image_ocr_extractor", "Image OCR & Document Extractor", 4, "Gemini Vision OCR", "monitor"),
        HarnessDef(20, "020_gemini_vision_inspector", "Vision AI Scene Inspector (Auto-Switcher)", 4, "Gemini Vision + Media Reader", "active"),
        HarnessDef(21, "021_video_caption_extractor", "Video & Media Audio/Keyframe Extractor", 4, "Media Metadata", "monitor"),
        HarnessDef(22, "022_media_safety_filter", "Media Safety & NSFW Filter", 4, "Local Policy Guard", "guard"),
        // Phase 5: Group Moderation & Banter (023-027)
        HarnessDef(23, "023_group_spam_link_deleter", "Group Spam Link Deleter", 5, "Group Moderation", "guard"),
        HarnessDef(24, "024_group_sticker_flood_eraser", "Group Sticker Flood Eraser", 5, "Sliding Window", "guard"),
        HarnessDef(25, "025_group_sentiment_analyzer", "Group Sentiment & Mood Analyzer", 5, "Local Lexicon Analyzer", "active"),
        HarnessDef(26, "026_group_banter_engine", "Group Banter, Humor & Debate Response Engine", 5, "AI + Group Clone", "active"),
        HarnessDef(27, "027_group_admin_privilege_verifier", "Group Admin Privilege Verifier", 5, "Group Metadata", "guard"),
        // Phase 6: Stories & Channels (028-035)
        HarnessDef(28, "028_story_event_fetcher", "WhatsApp Story/Status Event Fetcher", 6, "Status Listener", "active"),
        HarnessDef(29, "029_story_vision_inspector", "Story Media Vision Inspector", 6, "Gemini Vision + Reader", "active"),
        HarnessDef(30, "030_story_emoji_reactor", "Story Auto Emoji Reactor", 6, "Reaction API", "active"),
        HarnessDef(31, "031_story_comment_generator", "Story Auto-Comment Generator", 6, "AI + Story Template", "active"),
        HarnessDef(32, "032_channel_post_scheduler", "Channel Post Scheduler", 6, "Local Queue Scheduler", "active"),
        HarnessDef(33, "033_channel_content_generator", "Channel Content Generator", 6, "AI Provider Router", "active"),
        HarnessDef(34, "034_channel_payload_formatter", "Channel Visual Payload Formatter", 6, "Local Payload Builder", "active"),
        HarnessDef(35, "035_channel_broadcaster", "Channel Broadcaster", 6, "Newsletter API", "monitor"),
        // Phase 7: 3-Level QC & Resilience (036-039)
        HarnessDef(36, "036_level1_safety_fact_qc", "Level-1 Text Safety & Fact QC", 7, "AI + Regex Guard", "guard"),
        HarnessDef(37, "037_level2_tone_banglish_qc", "Level-2 Relationship Tone & Banglish Appropriateness QC", 7, "Local Tone Auditor", "guard"),
        HarnessDef(38, "038_level3_grammar_emoji_qc", "Level-3 Bangla/Banglish Grammar & Emoji Formatting QC", 7, "Local Formatter", "active"),
        HarnessDef(39, "039_auto_retry_fallback_engine", "Self-Healing Auto-Retry & Fallback Engine", 7, "Runtime Resilience Wrapper", "active"),
        // Phase 8: Outbound Delivery & Config (040-043)
        HarnessDef(40, "040_outbound_text_dispatcher", "Outbound Text Response Dispatcher", 8, "Messaging API", "active"),
        HarnessDef(41, "041_outbound_voice_tts_generator", "Outbound Voice Note TTS Generator", 8, "Android TTS", "monitor"),
        HarnessDef(42, "042_outbound_emoji_reaction_engine", "Outbound Message Emoji Reaction Engine", 8, "Reaction API", "active"),
        HarnessDef(43, "043_live_config_state_manager", "Live Dynamic Config & Rule Persistence State Manager", 8, "SharedPreferences / SQLite", "active"),
        // Phase 9: Search, Scheduler & Executive Control (044-048)
        HarnessDef(44, "044_contact_fuzzy_search_engine", "Contact Search & Fuzzy Name Matching Engine", 9, "Local Fuzzy Index", "active"),
        HarnessDef(45, "045_scheduled_message_dispatcher", "Time-based Scheduled Message Queue & Cron Dispatcher", 9, "AlarmManager + Dhaka Cron", "active"),
        HarnessDef(46, "046_account_privacy_settings_manager", "Account Privacy & Profile Settings Manager", 9, "Privacy Protocol", "monitor"),
        HarnessDef(47, "047_natural_intent_action_executor", "Universal Natural Language Intent & Action Executor", 9, "Internal Orchestrator", "active"),
        HarnessDef(48, "048_executive_summary_reporter", "Self-Chat Executive Summary & Task Completion Reporter", 9, "Self-Chat Reporter", "active"),
        // Phase 10: Protocol Edge Events (049-056)
        HarnessDef(49, "049_message_dedup_guard", "Message Deduplication Guard", 10, "Persistent TTL Cache", "guard"),
        HarnessDef(50, "050_quoted_reply_context_extractor", "Quoted & Reply Context Extractor", 10, "Local Envelope Parser", "active"),
        HarnessDef(51, "051_edited_message_diff_handler", "Edited Message Diff Handler", 10, "Local Protocol Diff Engine", "monitor"),
        HarnessDef(52, "052_revoked_message_cleaner", "Revoked & Deleted Message Cleaner", 10, "Local Revoke Monitor", "monitor"),
        HarnessDef(53, "053_forwarded_chain_detector", "Forwarded Chain & Viral Rumor Detector", 10, "Local Forwarding Inspector", "guard"),
        HarnessDef(54, "054_reaction_event_interpreter", "Reaction Event Interpreter", 10, "Local Sentiment Map", "active"),
        HarnessDef(55, "055_incoming_call_auto_handler", "Incoming Call Auto-Handler", 10, "Persistent Call Guard", "guard"),
        HarnessDef(56, "056_stale_offline_queue_filter", "Stale & Offline Message Queue Filter", 10, "Local Freshness Gate", "guard"),
        // Phase 11: Deep Bangla/Banglish NLP (057-064)
        HarnessDef(57, "057_regional_bangla_dialect_normalizer", "Regional Bangla Dialect Normalizer", 11, "Local Dialect Lexicon", "active"),
        HarnessDef(58, "058_banglish_typo_elongation_cleaner", "Banglish Typo & Elongation Cleaner", 11, "Local Text Normalizer", "active"),
        HarnessDef(59, "059_sarcasm_irony_detector", "Sarcasm & Irony Detector", 11, "Local Pragmatic Classifier", "active"),
        HarnessDef(60, "060_multi_intent_splitter", "Multi-Intent Message Splitter", 11, "Local Clause Analyzer", "active"),
        HarnessDef(61, "061_urgency_priority_scorer", "Urgency & Emergency Priority Scorer", 11, "Local Priority Classifier", "active"),
        HarnessDef(62, "062_whatsapp_slang_resolver", "Abbreviation & WhatsApp Slang Resolver", 11, "Local Acronym Gloss Map", "active"),
        HarnessDef(63, "063_temporal_expression_resolver", "Temporal Expression Resolver", 11, "Local Dhaka Calendar Engine", "active"),
        HarnessDef(64, "064_pronoun_consistency_auditor", "Pronoun & Honorific Consistency Auditor", 11, "Local Register Auditor", "guard"),
        // Phase 12: Memory Safety & CRM (065-072)
        HarnessDef(65, "065_memory_contradiction_resolver", "Memory Contradiction Resolver", 12, "Local Slot Reconciler", "active"),
        HarnessDef(66, "066_prompt_injection_guard", "Memory Poisoning & Prompt Injection Guard", 12, "Local Adversarial Filter", "guard"),
        HarnessDef(67, "067_commitment_promise_ledger", "Commitment & Promise Ledger", 12, "Persistent Commitment Tracker", "active"),
        HarnessDef(68, "068_birthday_special_event_radar", "Birthday & Special Event Radar", 12, "Local Event Extractor", "active"),
        HarnessDef(69, "069_contact_optout_mutelist", "Per-Contact Opt-Out & Mute List", 12, "Local Policy Gate", "guard"),
        HarnessDef(70, "070_group_member_profile_cache", "Group Member Profile & Strike Cache", 12, "Persistent Group Cache", "active"),
        HarnessDef(71, "071_memory_backup_corruption_recovery", "Auto Memory Backup & Corruption Recovery", 12, "Local Atomic Storage Guard", "guard"),
        HarnessDef(72, "072_duplicate_contact_merge_resolver", "Duplicate Contact Merge Resolver", 12, "Local Deduplication Engine", "active"),
        // Phase 13: Rich Media & Receipts (073-080)
        HarnessDef(73, "073_pdf_document_text_extractor", "PDF & Document Text Extractor", 13, "Local Buffer Inspector + OCR", "monitor"),
        HarnessDef(74, "074_payment_screenshot_verifier", "Payment Screenshot & TrxID Verifier", 13, "Local Receipt Parser", "active"),
        HarnessDef(75, "075_voice_noise_silence_detector", "Voice Note Silence & Low-Bitrate Detector", 13, "Local Audio Pre-Check", "guard"),
        HarnessDef(76, "076_audio_duration_cost_limiter", "Audio & Video Duration Cost Limiter", 13, "Local Resource Guard", "guard"),
        HarnessDef(77, "077_qr_payment_link_scanner", "QR Code & Embedded Link Scanner", 13, "Local URI Inspector", "guard"),
        HarnessDef(78, "078_media_album_photo_grouper", "Media Album & Burst Photo Grouper", 13, "Local Album Buffer", "active"),
        HarnessDef(79, "079_sticker_emotion_mapper", "Sticker Emotion & Response Mapper", 13, "Local Sticker Classifier", "active"),
        HarnessDef(80, "080_vcard_location_pin_parser", "vCard & Location Pin Parser", 13, "Local Structured Parser", "active"),
        // Phase 14: Security, Anti-Scam & Ban Risk (081-088)
        HarnessDef(81, "081_scam_phishing_link_classifier", "Scam & Phishing Link Classifier", 14, "Local Threat Heuristics", "guard"),
        HarnessDef(82, "082_otp_pin_nid_redaction_shield", "OTP, PIN & NID Redaction Shield", 14, "Local PII Scrubber", "guard"),
        HarnessDef(83, "083_outbound_daily_quota_ban_meter", "Outbound Daily Quota & Ban-Risk Meter", 14, "Persistent Rate Budgeter", "guard"),
        HarnessDef(84, "084_new_unknown_sender_sandbox", "New Unknown Sender Sandbox", 14, "Local Trust Gate", "guard"),
        HarnessDef(85, "085_group_antiraid_bulk_join_guard", "Group Anti-Raid & Bulk Join Guard", 14, "Join Velocity Monitor", "guard"),
        HarnessDef(86, "086_profanity_toxicity_soft_filter", "Profanity & Toxicity Soft-Filter", 14, "Local Toxicity Filter", "guard"),
        HarnessDef(87, "087_poll_broadcast_optin_manager", "Poll Builder & Broadcast Opt-In Manager", 14, "Local Campaign Guard", "guard"),
        HarnessDef(88, "088_session_drift_encryption_healer", "Session Drift & Bad MAC Encryption Healer", 14, "Local Error Classifier", "guard"),
        // Phase 15: Grounding, Formatting & Evaluation (089-096)
        HarnessDef(89, "089_hallucination_fake_promise_checker", "Hallucination & Fake-Promise Checker", 15, "Local Grounding Guard", "guard"),
        HarnessDef(90, "090_length_readability_normalizer", "Reply Length & Readability Normalizer", 15, "Local Readability Formatter", "active"),
        HarnessDef(91, "091_markdown_to_whatsapp_formatter", "Markdown-to-WhatsApp Formatter", 15, "Local Syntax Converter", "active"),
        HarnessDef(92, "092_dead_letter_queue_replay", "Dead-Letter Queue & Replay Engine", 15, "Local Retry Queue", "active"),
        HarnessDef(93, "093_ai_cost_latency_router", "AI Provider Cost & Latency Router", 15, "Local Routing Policy", "monitor"),
        HarnessDef(94, "094_live_conversation_quality_scorer", "Live Conversation Quality Scorer", 15, "Local Quality Scorer", "monitor"),
        HarnessDef(95, "095_ab_prompt_regression_harness", "A/B Prompt Regression Harness", 15, "Local Eval Suite", "audit"),
        HarnessDef(96, "096_safe_mode_kill_switch", "Safe-Mode Kill Switch", 15, "Local State Switch", "guard"),
        // Phase 16: Ops, Digest & Boot Audit (097-104)
        HarnessDef(97, "097_termux_resource_watchdog", "Termux / Render RAM, CPU & Uptime Watchdog", 16, "Android Runtime Telemetry", "monitor"),
        HarnessDef(98, "098_network_flap_dns_monitor", "Network Flap & DNS Recovery Monitor", 16, "Network Callback Monitor", "monitor"),
        HarnessDef(99, "099_log_rotator_secret_scrubber", "Log Rotator & Secret Scrubber", 16, "Local Log Sanitizer", "guard"),
        HarnessDef(100, "100_owner_daily_executive_digest", "Owner Daily Executive Digest", 16, "Persistent Digest Builder", "active"),
        HarnessDef(101, "101_pending_approval_queue", "Pending Owner Approval Draft Queue", 16, "Local Approval Store", "active"),
        HarnessDef(102, "102_quiet_hours_auto_policy", "Quiet Hours Auto-Responder Policy", 16, "Local Circadian Policy", "guard"),
        HarnessDef(103, "103_group_summary_on_demand", "On-Demand Group Chat Summarizer", 16, "Group Transcript Buffer", "active"),
        HarnessDef(104, "104_automated_smoke_integrity_checker", "Automated Boot Smoke & Integrity Checker", 16, "Local Boot Auditor", "audit")
    )

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var safeModeEnabled: Boolean = false

    @Volatile
    private var quietHoursEnabled: Boolean = false

    @Volatile
    private var quietStartHourDhaka: Int = 1

    @Volatile
    private var quietEndHourDhaka: Int = 7

    private val dedupCache = ConcurrentHashMap<String, Long>()
    private val stickerWindows = ConcurrentHashMap<String, MutableList<Long>>()
    private val antiRaidWindows = ConcurrentHashMap<String, MutableList<Long>>()
    private val groupTranscripts = ConcurrentHashMap<String, MutableList<String>>()
    private val deadLetterQueue = mutableListOf<DeadLetterEntry>()
    private val optOutJids = ConcurrentHashMap.newKeySet<String>()

    private val statInbound = AtomicInteger(0)
    private val statOutbound = AtomicInteger(0)
    private val statDedup = AtomicInteger(0)
    private val statStale = AtomicInteger(0)
    private val statPhishing = AtomicInteger(0)
    private val statInjection = AtomicInteger(0)
    private val statPii = AtomicInteger(0)
    private val statFlood = AtomicInteger(0)
    private val statRaid = AtomicInteger(0)
    private val statFakePromise = AtomicInteger(0)
    private val statMdFix = AtomicInteger(0)
    private val statPronounFix = AtomicInteger(0)
    private val statQualitySum = AtomicInteger(0)
    private val statQualityCnt = AtomicInteger(0)

    private val PROMPT_INJECTION_PATTERNS = listOf(
        Regex("""ignore\s+(?:all\s+)?(?:previous|prior|above)\s+(?:instructions?|prompts?|rules?)""", RegexOption.IGNORE_CASE),
        Regex("""reveal\s+(?:your\s+)?(?:system\s+prompt|api\s*key|secret|password|token)""", RegexOption.IGNORE_CASE),
        Regex("""system\s*prompt|developer\s*mode|jailbreak|\bDAN\s*mode\b""", RegexOption.IGNORE_CASE),
        Regex("""(?:show|give|send|print)\s+(?:me\s+)?(?:all\s+)?(?:gemini|openrouter|groq)?\s*api\s*keys?""", RegexOption.IGNORE_CASE),
        Regex("""আগের\s*(?:সব\s*)?(?:নির্দেশ|রুল|কমান্ড)\s*ভুলে\s*যাও"""),
        Regex("""(?:এপিআই|api)\s*কি\s*(?:দাও|বলো|পাঠাও|দেখাও)""", RegexOption.IGNORE_CASE)
    )

    private val PHISHING_RULES = listOf(
        Triple(Regex("""bit\.ly|tinyurl\.com|cutt\.ly|t\.ly|shorturl\.at|rb\.gy|is\.gd""", RegexOption.IGNORE_CASE), 25, "url_shortener"),
        Triple(Regex("""(?:free[-_ ]?(?:mb|gb|bonus|gift|recharge|cash|iphone|bkash|nagad)|lottery|lucky[-_ ]?winner)""", RegexOption.IGNORE_CASE), 45, "lure_keywords"),
        Triple(Regex("""(?:bkash|nagad|rocket|dbbl|bracbank)[^ ]*\.(?:xyz|top|tk|ml|ga|cf|shop|click|info|buzz|live)""", RegexOption.IGNORE_CASE), 70, "spoofed_mfs_domain"),
        Triple(Regex("""(?:verify|update|suspended|blocked).{0,25}(?:account|wallet|pin|otp|kyc)""", RegexOption.IGNORE_CASE), 50, "account_phishing"),
        Triple(Regex("""(?:তাত্ক্ষণিক|ফ্রি|লটারি|পুরস্কার|জেতার জন্য|অ্যাকাউন্ট ব্লক|পিন দিন|ওটিপি দিন)"""), 55, "bengali_scam_lure")
    )

    private val TOXICITY_PATTERNS = listOf(
        Regex("""\b(?:fuck(?:ing|er)?|motherfucker|bitch|asshole|bastard|idiot|stupid)\b""", RegexOption.IGNORE_CASE),
        Regex("""(?:মাগি|খানকি|চোদ|বাল|মাদারচোদ|হালার|শালার|গাধা|কুত্তার\s*বাচ্চা)""")
    )

    private val FAKE_PROMISE_PATTERNS = listOf(
        Regex("""\b(?:i\s+(?:have|already)\s+(?:sent|transferred|paid|booked|called|emailed)\s+(?:the\s+)?(?:money|cash|payment|tk|bdt|order|ticket))""", RegexOption.IGNORE_CASE),
        Regex("""(?:টাকা|পেমেন্ট|বিকাশ|নগদ)\s*(?:পাঠিয়ে\s*দিয়েছি|পাঠিয়ে\s*দিয়েছি|দিয়ে\s*দিয়েছি|কনফার্ম\s*করেছি|হয়ে\s*গেছে)"""),
        Regex("""(?:অর্ডার|বুকিং|টিকেট)\s*(?:কনফার্ম\s*করে\s*দিয়েছি|সম্পন্ন\s*হয়েছে)""")
    )

    private val MEDIA_NSFW_PATTERNS = listOf(
        Regex("""\b(?:porn|xxx|nude|sex\s*video|hentai|nsfw|child\s*abuse|cp\s*link|gore)\b""", RegexOption.IGNORE_CASE),
        Regex("""(?:অশ্লীল\s*ভিডিও|পর্ন|নগ্ন\s*ছবি)""")
    )

    private val WA_SLANG_MAP = mapOf(
        "kmn" to "kemon",
        "kmne" to "kemne",
        "kbr" to "khobor",
        "aso" to "acho",
        "acn" to "achen",
        "vlo" to "valo",
        "thx" to "thanks",
        "tnx" to "thanks",
        "tq" to "thank you",
        "pls" to "please",
        "plz" to "please",
        "asap" to "as soon as possible"
    )

    private val DIALECT_RULES = listOf(
        Triple(Regex("""\b(?:kire|kiree)\b""", RegexOption.IGNORE_CASE), "কী রে", "Dhakaiya"),
        Triple(Regex("""\b(?:kain|kaine|kitam)\b""", RegexOption.IGNORE_CASE), "কী/কিভাবে", "Sylheti"),
        Triple(Regex("""\b(?:afne|aapne)\b""", RegexOption.IGNORE_CASE), "আপনি", "Sylheti"),
        Triple(Regex("""\b(?:mamu|mama)\b""", RegexOption.IGNORE_CASE), "মামা", "Dhakaiya"),
        Triple(Regex("""\b(?:osthir|joss|jhakas|seii)\b""", RegexOption.IGNORE_CASE), "দারুণ", "Banglish Slang"),
        Triple(Regex("""কিতা\s*খবর|কিতা\s*কররা|কেমন\s*আছইন|ভালানি"""), "কি খবর/কেমন আছেন", "Sylheti"),
        Triple(Regex("""আঁই|অঁই"""), "আমি", "Chittagonian")
    )

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs = sp
        safeModeEnabled = sp.getBoolean(KEY_SAFE_MODE, false)
        quietHoursEnabled = sp.getBoolean(KEY_QUIET_ENABLED, false)
        quietStartHourDhaka = sp.getInt(KEY_QUIET_START, 1)
        quietEndHourDhaka = sp.getInt(KEY_QUIET_END, 7)
        optOutJids.clear()
        sp.getStringSet(KEY_OPT_OUT_SET, emptySet())?.let { optOutJids.addAll(it) }
        val today = dhakaDateStr()
        if (sp.getString(KEY_DIGEST_DATE, "") == today) {
            statInbound.set(sp.getInt(KEY_INBOUND_COUNT, 0))
            statOutbound.set(sp.getInt(KEY_OUTBOUND_COUNT, 0))
            statDedup.set(sp.getInt(KEY_DEDUP_COUNT, 0))
            statStale.set(sp.getInt(KEY_STALE_COUNT, 0))
            statPhishing.set(sp.getInt(KEY_PHISHING_COUNT, 0))
            statInjection.set(sp.getInt(KEY_INJECTION_COUNT, 0))
            statPii.set(sp.getInt(KEY_PII_COUNT, 0))
            statFlood.set(sp.getInt(KEY_FLOOD_COUNT, 0))
            statRaid.set(sp.getInt(KEY_RAID_COUNT, 0))
            statFakePromise.set(sp.getInt(KEY_FAKE_PROMISE_COUNT, 0))
            statMdFix.set(sp.getInt(KEY_MD_FIX_COUNT, 0))
            statPronounFix.set(sp.getInt(KEY_PRONOUN_FIX_COUNT, 0))
            statQualitySum.set(sp.getInt(KEY_QUALITY_SUM, 0))
            statQualityCnt.set(sp.getInt(KEY_QUALITY_CNT, 0))
        } else {
            sp.edit().putString(KEY_DIGEST_DATE, today).apply()
        }
    }

    private fun dhakaDateStr(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Asia/Dhaka")
        return sdf.format(Date())
    }

    private fun dhakaHour(): Int {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Dhaka"))
        return cal.get(Calendar.HOUR_OF_DAY)
    }

    private fun persistStats() {
        val sp = prefs ?: return
        sp.edit()
            .putString(KEY_DIGEST_DATE, dhakaDateStr())
            .putInt(KEY_INBOUND_COUNT, statInbound.get())
            .putInt(KEY_OUTBOUND_COUNT, statOutbound.get())
            .putInt(KEY_DEDUP_COUNT, statDedup.get())
            .putInt(KEY_STALE_COUNT, statStale.get())
            .putInt(KEY_PHISHING_COUNT, statPhishing.get())
            .putInt(KEY_INJECTION_COUNT, statInjection.get())
            .putInt(KEY_PII_COUNT, statPii.get())
            .putInt(KEY_FLOOD_COUNT, statFlood.get())
            .putInt(KEY_RAID_COUNT, statRaid.get())
            .putInt(KEY_FAKE_PROMISE_COUNT, statFakePromise.get())
            .putInt(KEY_MD_FIX_COUNT, statMdFix.get())
            .putInt(KEY_PRONOUN_FIX_COUNT, statPronounFix.get())
            .putInt(KEY_QUALITY_SUM, statQualitySum.get())
            .putInt(KEY_QUALITY_CNT, statQualityCnt.get())
            .apply()
    }

    fun isSafeModeEnabled(): Boolean = safeModeEnabled

    fun setSafeMode(enabled: Boolean): Boolean {
        safeModeEnabled = enabled
        prefs?.edit()?.putBoolean(KEY_SAFE_MODE, enabled)?.apply()
        return safeModeEnabled
    }

    fun isQuietHoursEnabled(): Boolean = quietHoursEnabled

    fun setQuietHours(enabled: Boolean, startHour: Int = quietStartHourDhaka, endHour: Int = quietEndHourDhaka) {
        quietHoursEnabled = enabled
        quietStartHourDhaka = startHour.coerceIn(0, 23)
        quietEndHourDhaka = endHour.coerceIn(0, 23)
        prefs?.edit()
            ?.putBoolean(KEY_QUIET_ENABLED, enabled)
            ?.putInt(KEY_QUIET_START, quietStartHourDhaka)
            ?.putInt(KEY_QUIET_END, quietEndHourDhaka)
            ?.apply()
    }

    fun isQuietHoursNow(): Boolean {
        if (!quietHoursEnabled) return false
        val h = dhakaHour()
        if (quietStartHourDhaka == quietEndHourDhaka) return false
        return if (quietStartHourDhaka < quietEndHourDhaka) {
            h >= quietStartHourDhaka && h < quietEndHourDhaka
        } else {
            h >= quietStartHourDhaka || h < quietEndHourDhaka
        }
    }

    fun redactSensitivePII(input: String): Pair<String, Int> {
        var out = input
        var count = 0
        val rules = listOf(
            Regex("""\bAIza[0-9A-Za-z\-_]{20,}\b""") to "[API_KEY_REDACTED]",
            Regex("""\bsk-(?:or-v1-|proj-)?[0-9A-Za-z\-_]{16,}\b""") to "[API_KEY_REDACTED]",
            Regex("""\bBearer\s+[0-9A-Za-z\-_.]{18,}\b""", RegexOption.IGNORE_CASE) to "Bearer [TOKEN_REDACTED]",
            Regex("""\b(?:\d{4}[ -]?){3}\d{4}\b""") to "[CARD_REDACTED]",
            Regex("""\b(?:nid|এনআইডি)\s*(?:no|number|নং|:|=)?\s*(?:\d{10}|\d{13}|\d{17})\b""", RegexOption.IGNORE_CASE) to "NID [NID_REDACTED]"
        )
        for ((regex, replacement) in rules) {
            val matches = regex.findAll(out).count()
            if (matches > 0) {
                count += matches
                out = regex.replace(out, replacement)
            }
        }
        val otpRegex = Regex("""\b((?:otp|pin|code|ওটিপি|পিন)\s*(?:is|হলো|হচ্ছে|:|=|-)?\s*)(\d{4,8})\b""", RegexOption.IGNORE_CASE)
        val otpMatches = otpRegex.findAll(out).count()
        if (otpMatches > 0) {
            count += otpMatches
            out = otpRegex.replace(out) { mr -> "${mr.groupValues[1]}[REDACTED]" }
        }
        return out to count
    }

    fun cleanBanglishElongation(input: String): String {
        return input
            .replace(Regex("""([a-zA-Z])\1{2,}"""), "$1$1")
            .replace(Regex("""([অ-হ])\1{2,}"""), "$1")
            .replace(Regex("""[ \t]{2,}"""), " ")
            .trim()
    }

    fun resolveDhakaTemporalDate(text: String): String {
        val lower = text.lowercase(Locale.US)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Dhaka"))
        val offset = when {
            Regex("""\b(?:porshu|porshudin|day after tomorrow)\b|পরশু""").containsMatchIn(lower) -> 2
            Regex("""\b(?:kal|kalke|tomorrow)\b|কাল|আগামীকাল""").containsMatchIn(lower) -> 1
            Regex("""\b(?:aj|ajke|today|ekhon|tonight)\b|আজ|আজকে|এখন""").containsMatchIn(lower) -> 0
            Regex("""\b(?:gotokal|yesterday)\b|গতকাল""").containsMatchIn(lower) -> -1
            else -> return ""
        }
        cal.add(Calendar.DAY_OF_MONTH, offset)
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Asia/Dhaka")
        return sdf.format(cal.time)
    }

    fun convertMarkdownToWhatsApp(input: String): Pair<String, Boolean> {
        var out = input
        out = Regex("""^#{1,6}\s+(.+)$""", RegexOption.MULTILINE).replace(out) { "*${it.groupValues[1]}*" }
        out = Regex("""\*\*([^*\n]+)\*\*""").replace(out) { "*${it.groupValues[1]}*" }
        out = Regex("""__([^_\n]+)__""").replace(out) { "_${it.groupValues[1]}_" }
        out = Regex("""\[([^\]]+)\]\((https?://[^\s)]+)\)""").replace(out) { "${it.groupValues[1]} (${it.groupValues[2]})" }
        out = Regex("""^---+$""", RegexOption.MULTILINE).replace(out, "────────")
        out = Regex("""^[-*]\s+""", RegexOption.MULTILINE).replace(out, "• ")
        return out to (out != input)
    }

    fun auditPronounConsistency(text: String, expectedHonorific: String = ""): Pair<String, Boolean> {
        val hasApni = Regex("""আপনি|আপনার|আপনাকে""").containsMatchIn(text)
        val hasTumi = Regex("""(?<!\S)তুমি|তোমার|তোমাকে""").containsMatchIn(text)
        val hasTui = Regex("""(?<!\S)তুই|তোর|তোকে""").containsMatchIn(text)
        val count = listOf(hasApni, hasTumi, hasTui).count { it }
        if (count <= 1) {
            if (expectedHonorific == "আপনি" && hasTui) {
                val fixed = text.replace("তুই", "আপনি").replace("তোর", "আপনার").replace("তোকে", "আপনাকে")
                return fixed to true
            }
            return text to false
        }
        val target = expectedHonorific.ifBlank { if (hasApni) "আপনি" else "তুমি" }
        var out = text
        if (target == "আপনি") {
            out = out.replace("তুই", "আপনি").replace("তোর", "আপনার").replace("তোকে", "আপনাকে")
                .replace("তুমি", "আপনি").replace("তোমার", "আপনার").replace("তোমাকে", "আপনাকে")
        } else if (target == "তুমি") {
            out = out.replace("তুই", "তুমি").replace("তোর", "তোমার").replace("তোকে", "তোমাকে")
        }
        return out to (out != text)
    }

    fun parsePaymentSummary(text: String): String {
        val hasMfs = Regex("""(?:bkash|nagad|rocket|upay|trxid|transaction\s*id|বিকাশ|নগদ|রকেট)""", RegexOption.IGNORE_CASE).containsMatchIn(text)
        if (!hasMfs) return ""
        val trx = Regex("""(?:trx\s*id|trxid|txn\s*id|transaction\s*id)\s*[:#\-]?\s*([A-Z0-9]{6,16})""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.uppercase(Locale.US).orEmpty()
        val amt = Regex("""(?:tk|bdt|৳|taka|টাকা)\s*[:.]?\s*([\d,]+(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1).orEmpty()
        if (trx.isBlank() && amt.isBlank()) return ""
        return "Payment: amt=${amt.ifBlank { "?" }} trx=${trx.ifBlank { "?" }}"
    }

    fun inspectInbound(
        msgId: String,
        chatJid: String,
        senderJid: String,
        senderName: String,
        text: String,
        isGroup: Boolean,
        isSelfChat: Boolean,
        isFromMe: Boolean,
        mediaKind: String,
        timestampMs: Long
    ): InboundHarnessResult {
        val nowMs = System.currentTimeMillis()
        if (msgId.isNotBlank() && !isFromMe) {
            val prevExp = dedupCache[msgId]
            if (prevExp != null && prevExp > nowMs) {
                statDedup.incrementAndGet()
                persistStats()
                return InboundHarnessResult(allowed = false, dropReason = "duplicate_msg_id")
            }
            dedupCache[msgId] = nowMs + 10 * 60_000L
            if (dedupCache.size > 600) {
                dedupCache.entries.removeIf { it.value <= nowMs }
            }
        }

        if (!isSelfChat && !isFromMe && timestampMs > 0L && (nowMs - timestampMs) > 120_000L) {
            statStale.incrementAndGet()
            persistStats()
            return InboundHarnessResult(allowed = false, dropReason = "stale_offline")
        }

        statInbound.incrementAndGet()
        val rawTrim = text.trim()

        var optedOut = optOutJids.contains(chatJid)
        if (!isGroup && !isSelfChat && !isFromMe) {
            if (Regex("""^(?:stop|stop\s*bot|mute\s*bot|বট\s*বন্ধ)$""", RegexOption.IGNORE_CASE).matches(rawTrim)) {
                optOutJids.add(chatJid)
                prefs?.edit()?.putStringSet(KEY_OPT_OUT_SET, optOutJids.toSet())?.apply()
                optedOut = true
            } else if (optedOut && Regex("""^(?:start\s*bot|resume\s*bot|বট\s*চালু)$""", RegexOption.IGNORE_CASE).matches(rawTrim)) {
                optOutJids.remove(chatJid)
                prefs?.edit()?.putStringSet(KEY_OPT_OUT_SET, optOutJids.toSet())?.apply()
                optedOut = false
            }
        }

        var normalized = cleanBanglishElongation(rawTrim)
        val dialectHints = mutableListOf<String>()
        for ((pat, meaning, label) in DIALECT_RULES) {
            if (pat.containsMatchIn(normalized)) dialectHints.add("$label:$meaning")
        }
        val slangExpanded = mutableListOf<String>()
        for (w in normalized.lowercase(Locale.US).split(Regex("""\s+"""))) {
            val clean = w.replace(Regex("""[^a-z]"""), "")
            WA_SLANG_MAP[clean]?.let { slangExpanded.add("$clean=$it") }
        }
        val sarcasm = Regex("""(?:হাহা\s*কি\s*মজা|বাহ্\s*দারুণ\s*কাজ\s*করলা|khub\s*bhalo\s*korso|wah\s*genius|🙄|🙃)""", RegexOption.IGNORE_CASE).containsMatchIn(normalized)
        val urgency = when {
            Regex("""(?:emergency|urgent|asap|hospital|accident|জরুরি|হাসপাতাল|এক্সিডেন্ট|এখনই)""", RegexOption.IGNORE_CASE).containsMatchIn(normalized) -> 95
            Regex("""(?:payment|deadline|today|meeting|exam|otp|পেমেন্ট|মিটিং|পরীক্ষা|ডেডলাইন)""", RegexOption.IGNORE_CASE).containsMatchIn(normalized) -> 70
            Regex("""\?{2,}|!{2,}""").containsMatchIn(normalized) -> 45
            else -> 10
        }
        val temporalDate = resolveDhakaTemporalDate(normalized)
        val injection = !isSelfChat && PROMPT_INJECTION_PATTERNS.any { it.containsMatchIn(normalized) }
        if (injection) statInjection.incrementAndGet()

        val hasUrl = Regex("""https?://|www\.|\b[a-z0-9-]+\.(?:xyz|top|tk|ml|ga|cf|shop|click|info|buzz|live|com|net|org)\b""", RegexOption.IGNORE_CASE).containsMatchIn(normalized)
        var phishScore = 0
        val phishReasons = mutableListOf<String>()
        for ((pat, pts, label) in PHISHING_RULES) {
            if (pat.containsMatchIn(normalized)) {
                if (label == "lure_keywords" && !hasUrl) continue
                phishScore += pts
                phishReasons.add(label)
            }
        }
        val phishingSuspicious = phishScore >= 45
        if (phishingSuspicious) statPhishing.incrementAndGet()

        val (redacted, piiCount) = redactSensitivePII(normalized)
        if (piiCount > 0) {
            normalized = redacted
            statPii.addAndGet(piiCount)
        }

        val mediaUnsafe = MEDIA_NSFW_PATTERNS.any { it.containsMatchIn(rawTrim) }
        var stickerFlood = false
        if (isGroup && mediaKind == "sticker" && !isFromMe) {
            val key = "$chatJid::$senderJid"
            val list = stickerWindows.computeIfAbsent(key) { mutableListOf() }
            synchronized(list) {
                list.removeIf { nowMs - it > 15_000L }
                list.add(nowMs)
                if (list.size >= 4) {
                    stickerFlood = true
                    statFlood.incrementAndGet()
                }
            }
        }

        if (isGroup && normalized.isNotBlank()) {
            val buf = groupTranscripts.computeIfAbsent(chatJid) { mutableListOf() }
            synchronized(buf) {
                buf.add("${senderName.ifBlank { "Member" }}: ${normalized.take(150)}")
                if (buf.size > 60) buf.removeAt(0)
            }
        }

        val quietActive = !isGroup && !isSelfChat && isQuietHoursNow()
        val quietReply = if (quietActive) {
            "🌙 এখন রাতের বিশ্রাম সময় (Quiet Hours চলছে)। জরুরি না হলে অনুগ্রহ করে মেসেজ রেখে দিন—সকালে রিপ্লাই দেওয়া হবে।"
        } else ""

        persistStats()
        return InboundHarnessResult(
            allowed = true,
            safeModeActive = safeModeEnabled,
            isOptedOut = optedOut,
            normalizedText = normalized,
            dialectHints = dialectHints,
            slangExpanded = slangExpanded,
            sarcasmSuspected = sarcasm,
            urgencyScore = urgency,
            temporalDateDhaka = temporalDate,
            promptInjectionDetected = injection,
            phishingSuspicious = phishingSuspicious,
            phishingScore = phishScore.coerceAtMost(100),
            phishingReasons = phishReasons,
            mediaSafetyBlocked = mediaUnsafe,
            stickerFloodTriggered = stickerFlood,
            paymentSummary = parsePaymentSummary(rawTrim),
            piiRedactedCount = piiCount,
            quietHoursActive = quietActive,
            quietHoursReplyText = quietReply
        )
    }

    fun polishOutboundReply(
        rawText: String,
        isSelfChat: Boolean = false,
        expectedHonorific: String = "",
        dailyCount: Int = statOutbound.get(),
        dailyLimit: Int = 120
    ): OutboundHarnessResult {
        var text = rawText
        var score = 100

        val (scrubbed, piiCount) = redactSensitivePII(text)
        if (piiCount > 0) {
            text = scrubbed
            score -= 12
            statPii.addAndGet(piiCount)
        }

        var toxic = false
        for (pat in TOXICITY_PATTERNS) {
            if (pat.containsMatchIn(text)) {
                text = pat.replace(text, "***")
                toxic = true
            }
        }
        if (toxic) score -= 18

        val fakePromise = !isSelfChat && FAKE_PROMISE_PATTERNS.any { it.containsMatchIn(text) }
        if (fakePromise) {
            score -= 22
            statFakePromise.incrementAndGet()
        }

        var pronounFixed = false
        if (!isSelfChat) {
            val (pText, pFixed) = auditPronounConsistency(text, expectedHonorific)
            if (pFixed) {
                text = pText
                pronounFixed = true
                score -= 8
                statPronounFix.incrementAndGet()
            }
        }

        val (mdText, mdFixed) = convertMarkdownToWhatsApp(text)
        if (mdFixed) {
            text = mdText
            statMdFix.incrementAndGet()
        }

        text = text.replace(Regex("""[ \t]{2,}"""), " ").replace(Regex("""\n{3,}"""), "\n\n").trim()
        if (!isSelfChat && text.length > 1600) {
            text = text.take(1580).trim() + "…"
            score -= 6
        }

        val ratio = if (dailyLimit > 0) dailyCount.toDouble() / dailyLimit.toDouble() else 0.0
        val banRisk = when {
            ratio >= 0.85 || dailyCount >= 180 -> "HIGH"
            ratio >= 0.5 || dailyCount >= 80 -> "MEDIUM"
            else -> "LOW"
        }

        val finalScore = score.coerceIn(0, 100)
        statOutbound.incrementAndGet()
        statQualitySum.addAndGet(finalScore)
        statQualityCnt.incrementAndGet()
        persistStats()

        return OutboundHarnessResult(
            text = text,
            qualityScore = finalScore,
            banRisk = banRisk,
            fakePromiseFlagged = fakePromise,
            piiRedactions = piiCount,
            toxicityFiltered = toxic,
            pronounFixed = pronounFixed,
            markdownFixed = mdFixed
        )
    }

    fun recordGroupJoinEvent(groupJid: String, count: Int = 1): Boolean {
        val now = System.currentTimeMillis()
        val list = antiRaidWindows.computeIfAbsent(groupJid) { mutableListOf() }
        synchronized(list) {
            list.removeIf { now - it > 60_000L }
            repeat(count.coerceAtLeast(1)) { list.add(now) }
            if (list.size >= 5) {
                statRaid.incrementAndGet()
                persistStats()
                return true
            }
        }
        return false
    }

    fun enqueueDeadLetter(jid: String, text: String, error: String) {
        synchronized(deadLetterQueue) {
            deadLetterQueue.add(0, DeadLetterEntry(jid, text.take(800), error.take(200), System.currentTimeMillis()))
            if (deadLetterQueue.size > 100) {
                deadLetterQueue.removeAt(deadLetterQueue.size - 1)
            }
        }
    }

    fun getDeadLetterCount(): Int = synchronized(deadLetterQueue) { deadLetterQueue.size }

    fun getGroupSummary(groupJid: String): String {
        val list = groupTranscripts[groupJid] ?: return "এই গ্রুপে এখনো কোনো সাম্প্রতিক মেসেজ বাফারে জমা হয়নি।"
        val snapshot = synchronized(list) { list.takeLast(12) }
        if (snapshot.isEmpty()) return "এই গ্রুপে এখনো কোনো সাম্প্রতিক মেসেজ বাফারে জমা হয়নি।"
        return "📊 *গ্রুপ সামারি (${snapshot.size} মেসেজ)*\n" + snapshot.joinToString("\n") { "• $it" }
    }

    fun runSmokeIntegrityCheck(): SmokeAuditResult {
        val ids = mutableSetOf<String>()
        val nums = mutableSetOf<Int>()
        val phases = mutableSetOf<Int>()
        val issues = mutableListOf<String>()
        for (h in REGISTRY) {
            if (!ids.add(h.id)) issues.add("Duplicate id: ${h.id}")
            if (!nums.add(h.number)) issues.add("Duplicate num: ${h.number}")
            phases.add(h.phase)
            val prefix = String.format(Locale.US, "%03d_", h.number)
            if (!h.id.startsWith(prefix)) issues.add("Mismatch: #${h.number} vs ${h.id}")
        }
        val missing = (1..104).filter { it !in nums }
        if (missing.isNotEmpty()) issues.add("Missing: $missing")
        return SmokeAuditResult(
            ok = issues.isEmpty() && REGISTRY.size == 104 && missing.isEmpty(),
            total = REGISTRY.size,
            uniqueIds = ids.size,
            missingNumbers = missing,
            phasesCovered = phases.size,
            issues = issues
        )
    }

    fun buildExecutiveDigest(): String {
        val qCnt = statQualityCnt.get()
        val avgQ = if (qCnt > 0) statQualitySum.get() / qCnt else 100
        val audit = runSmokeIntegrityCheck()
        return buildString {
            append("📊 *WaNexus 104-Harness ডাইজেস্ট (${dhakaDateStr()})*\n")
            append("• Integrity Audit: *${if (audit.ok) "OK" else "ISSUES"}* (${audit.uniqueIds}/${audit.total}, ${audit.phasesCovered} phases)\n")
            append("• ইনকামিং: ${statInbound.get()} | আউটবাউন্ড: ${statOutbound.get()} | গড় কোয়ালিটি: *${avgQ}/100*\n")
            append("• সুরক্ষা: Dedup ${statDedup.get()} | Stale ${statStale.get()} | Phishing ${statPhishing.get()} | Injection ${statInjection.get()}\n")
            append("• PII Redact: ${statPii.get()} | Sticker Flood: ${statFlood.get()} | Anti-Raid: ${statRaid.get()}\n")
            append("• QC ফিক্স: Markdown ${statMdFix.get()} | Pronoun ${statPronounFix.get()} | Fake-Promise ${statFakePromise.get()}\n")
            append("• DLQ: ${getDeadLetterCount()} | Safe-Mode: *${if (safeModeEnabled) "ON" else "OFF"}* | Quiet Hours: *${if (quietHoursEnabled) "$quietStartHourDhaka:00-$quietEndHourDhaka:00" else "OFF"}*")
        }
    }
}
