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
import java.util.concurrent.ConcurrentHashMap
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
    val providerUsed: String,
    val replyMessages: List<String> = emptyList()
)

data class GroupAiResult(
    val action: String, // reply, react, reply_and_react, silent
    val replyText: String,
    val reactionEmoji: String,
    val shouldQuote: Boolean,
    val providerUsed: String,
    val replyMessages: List<String> = emptyList()
)

object AiBrainEngine {
    private val VALID_REACTIONS = setOf("😂", "🤣", "🔥", "💀", "❤️", "😏", "👀", "👏", "💯", "🙌", "😭", "😎", "🤭", "👍")
    private val LINK_REGEX = Regex(
        """((?:https?://|ftp://|www\.)\S+|\b(?:t\.me|wa\.me|wa\.link|chat\.whatsapp\.com|whatsapp\.com|youtube\.com|youtu\.be|fb\.watch|fb\.me|fb\.com|fb\.gg|facebook\.com|l\.facebook\.com|m\.facebook\.com|instagram\.com|instagr\.am|threads\.net|snapchat\.com|tiktok\.com|vm\.tiktok\.com|vt\.tiktok\.com|x\.com|twitter\.com|discord\.gg|discord\.com|t\.co|bit\.ly|tinyurl\.com|cutt\.ly|rb\.gy|shorturl\.at|goo\.gl|is\.gd|ow\.ly|lnkd\.in|t\.ly|linktr\.ee)\S*|\b(?:[a-z0-9-]+\.)+(?:com|net|org|edu|gov|info|biz|io|co|ai|me|tv|app|dev|xyz|site|online|link|top|club|shop|store|live|pro|vip|click|buzz|tech|cloud|page|space|fun|cc|ws|gg|ly|tk|ml|ga|cf|gq|bd|in|uk|us|ca|au|de|ru|pk|my|sg|ae|sa|id|ph|vn|th|to|so|icu|ee|gd|la|su|cx|sx|im|sh|gl|fm)(?:\.[a-z]{2,4})?(?:/\S*|\?\S*|#\S*|\b)|\b\d{1,3}(?:\.\d{1,3}){3}(?::\d{2,5})?(?:/\S*)?)""",
        RegexOption.IGNORE_CASE
    )
    private val SPACED_DOMAIN_REGEX = Regex(
        """\b[a-z0-9-]{2,}\s*\.\s*(?:com|net|org|bd|xyz|io|me|ly|gg|ee|gd|info|site|online|link|top|shop|store|tv|app)\b""",
        RegexOption.IGNORE_CASE
    )
    private val ZERO_WIDTH_REGEX = Regex("""[\u200B-\u200D\uFEFF\u2060\u00AD]""")
    private val keyIndex = AtomicInteger(0)

    private data class CachedModelList(
        val models: List<String>,
        val fetchedAtMs: Long
    )

    private const val MODEL_CACHE_TTL_MS = 30 * 60_000L
    private val geminiModelCache = ConcurrentHashMap<String, CachedModelList>()
    private val geminiModelTokens = ConcurrentHashMap<String, Long>()
    private val lastWorkingGeminiModel = ConcurrentHashMap<String, String>()
    private val openRouterModelCache = ConcurrentHashMap<String, CachedModelList>()
    private val openRouterModelTokens = ConcurrentHashMap<String, Long>()
    private val lastWorkingOpenRouterModel = ConcurrentHashMap<String, String>()

    private val CURATED_GEMINI_TEXT_MODELS = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.5-pro",
        "gemini-2.0-flash",
        "gemini-2.0-flash-lite",
        "gemini-1.5-flash",
        "gemini-1.5-pro"
    )

    private val CURATED_GEMINI_MULTIMODAL_MODELS = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.5-pro",
        "gemini-2.0-flash",
        "gemini-2.0-flash-lite",
        "gemini-1.5-flash",
        "gemini-1.5-pro"
    )

    private val CURATED_OPENROUTER_MODELS = listOf(
        "openrouter/free",
        "meta-llama/llama-3.3-70b-instruct:free",
        "google/gemini-2.0-flash-exp:free",
        "google/gemma-3-27b-it:free",
        "qwen/qwen3-32b:free",
        "mistralai/mistral-small-3.1-24b-instruct:free",
        "deepseek/deepseek-chat-v3-0324:free",
        "google/gemini-2.0-flash-001"
    )

    private fun keyFingerprint(apiKey: String): String =
        "${apiKey.hashCode()}_${apiKey.takeLast(6)}"

    fun markGeminiModelWorking(apiKey: String, model: String) {
        val cleanKey = apiKey.trim()
        val cleanModel = model.trim()
        if (cleanKey.isNotEmpty() && cleanModel.isNotEmpty()) {
            lastWorkingGeminiModel[keyFingerprint(cleanKey)] = cleanModel
        }
    }

    private fun markOpenRouterModelWorking(apiKey: String, model: String) {
        val cleanKey = apiKey.trim()
        val cleanModel = model.trim()
        if (cleanKey.isNotEmpty() && cleanModel.isNotEmpty()) {
            lastWorkingOpenRouterModel[keyFingerprint(cleanKey)] = cleanModel
        }
    }

    private fun geminiModelPriority(model: String): Int {
        val m = model.lowercase(Locale.US)
        return when {
            m == "gemini-2.5-flash" -> 0
            m == "gemini-2.5-flash-lite" -> 1
            m == "gemini-2.0-flash" -> 2
            m == "gemini-2.0-flash-lite" -> 3
            m.startsWith("gemini-3") && m.contains("flash") -> 4
            m.contains("flash") && m.startsWith("gemini-2.5") -> 5
            m == "gemini-2.5-pro" -> 6
            m.startsWith("gemini-3") && m.contains("pro") -> 7
            m.contains("flash") && !m.contains("exp") -> 8
            m == "gemini-1.5-flash" -> 9
            m == "gemini-1.5-pro" -> 10
            m.startsWith("gemini-") && !m.contains("exp") -> 11
            m.startsWith("gemini-") -> 12
            m.startsWith("gemma-") -> 15
            else -> 20
        }
    }

    private fun isEligibleGeminiModel(modelId: String, multimodalOnly: Boolean): Boolean {
        val m = modelId.lowercase(Locale.US)
        if (m.isBlank()) return false
        val blockedFragments = listOf(
            "embedding", "aqa", "imagen", "veo", "lyria",
            "tts", "native-audio", "dialog", "live",
            "robotics", "computer-use", "deep-research", "bisheng"
        )
        if (blockedFragments.any { m.contains(it) }) return false
        if (multimodalOnly && m.startsWith("gemma")) return false
        return m.startsWith("gemini") || (!multimodalOnly && m.startsWith("gemma"))
    }

    private fun fetchGeminiGenerateContentModels(apiKey: String): List<String> {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100&key=$apiKey")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 7000
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val arr = JSONObject(body).optJSONArray("models") ?: return emptyList()
            val found = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val methods = obj.optJSONArray("supportedGenerationMethods") ?: continue
                var supportsGen = false
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") {
                        supportsGen = true
                        break
                    }
                }
                if (!supportsGen) continue
                val id = obj.optString("name", "").removePrefix("models/").trim()
                if (id.isNotEmpty() && isEligibleGeminiModel(id, multimodalOnly = false)) {
                    found.add(id)
                    val inTok = obj.optLong("inputTokenLimit", 0L).coerceAtLeast(0L)
                    val outTok = obj.optLong("outputTokenLimit", 0L).coerceAtLeast(0L)
                    val totalTok = inTok + outTok
                    if (totalTok > 0L) {
                        geminiModelTokens[id] = totalTok
                    }
                }
            }
            found.toList()
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    fun resolveGeminiModelsForKey(
        apiKey: String,
        multimodalOnly: Boolean = false,
        forceRefresh: Boolean = false
    ): List<String> {
        val cleanKey = apiKey.trim()
        val curated = if (multimodalOnly) CURATED_GEMINI_MULTIMODAL_MODELS else CURATED_GEMINI_TEXT_MODELS
        if (cleanKey.isEmpty()) return curated

        val fp = keyFingerprint(cleanKey)
        val now = System.currentTimeMillis()
        val cached = geminiModelCache[fp]
        val discovered = if (!forceRefresh && cached != null && (now - cached.fetchedAtMs) < MODEL_CACHE_TTL_MS) {
            cached.models
        } else {
            val live = fetchGeminiGenerateContentModels(cleanKey)
            if (live.isNotEmpty()) {
                geminiModelCache[fp] = CachedModelList(live, now)
                live
            } else {
                cached?.models ?: emptyList()
            }
        }

        val merged = LinkedHashSet<String>()
        for (m in discovered) {
            if (isEligibleGeminiModel(m, multimodalOnly)) merged.add(m)
        }
        for (m in curated) {
            merged.add(m)
        }

        val sorted = merged.sortedWith(compareBy<String> { geminiModelPriority(it) }.thenBy { it }).toMutableList()
        val sticky = lastWorkingGeminiModel[fp]
        if (!sticky.isNullOrBlank() && isEligibleGeminiModel(sticky, multimodalOnly) && sorted.remove(sticky)) {
            sorted.add(0, sticky)
        }
        return sorted
    }

    private fun fetchOpenRouterFreeModels(apiKey: String): List<String> {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://openrouter.ai/api/v1/models")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 7000
                if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val arr = JSONObject(body).optJSONArray("data") ?: return emptyList()
            val freeList = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isEmpty()) continue
                val ctxLen = obj.optLong("context_length", 0L).coerceAtLeast(0L)
                if (ctxLen > 0L) {
                    openRouterModelTokens[id] = ctxLen
                }
                if (id == "openrouter/free" || id.endsWith(":free", ignoreCase = true)) {
                    freeList.add(id)
                }
                if (freeList.size >= 18) break
            }
            freeList.toList()
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private data class OpenRouterKeyQuota(
        val limit: Double,
        val limitRemaining: Double,
        val usage: Double,
        val isFreeTier: Boolean
    )

    private fun fetchOpenRouterKeyQuotaInfo(apiKey: String): OpenRouterKeyQuota? {
        if (apiKey.isBlank()) return null
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://openrouter.ai/api/v1/key")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 7000
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
            if (conn.responseCode !in 200..299) return null
            val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val data = JSONObject(body).optJSONObject("data") ?: return null
            OpenRouterKeyQuota(
                limit = if (data.isNull("limit")) -1.0 else data.optDouble("limit", -1.0),
                limitRemaining = if (data.isNull("limit_remaining")) -1.0 else data.optDouble("limit_remaining", -1.0),
                usage = data.optDouble("usage", 0.0),
                isFreeTier = data.optBoolean("is_free_tier", false)
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun resolveOpenRouterModelsForKey(apiKey: String, forceRefresh: Boolean = false): List<String> {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return CURATED_OPENROUTER_MODELS
        val fp = keyFingerprint(cleanKey)
        val now = System.currentTimeMillis()
        val cached = openRouterModelCache[fp]
        val discovered = if (!forceRefresh && cached != null && (now - cached.fetchedAtMs) < MODEL_CACHE_TTL_MS) {
            cached.models
        } else {
            val live = fetchOpenRouterFreeModels(cleanKey)
            if (live.isNotEmpty()) {
                openRouterModelCache[fp] = CachedModelList(live, now)
                live
            } else {
                cached?.models ?: emptyList()
            }
        }
        val merged = LinkedHashSet<String>()
        merged.add("openrouter/free")
        for (m in CURATED_OPENROUTER_MODELS) merged.add(m)
        for (m in discovered) merged.add(m)
        val sorted = merged.toMutableList()
        val sticky = lastWorkingOpenRouterModel[fp]
        if (!sticky.isNullOrBlank() && sorted.remove(sticky)) {
            sorted.add(0, sticky)
        }
        return sorted
    }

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

    private fun resolveSlotKeys(
        settings: BotSettings,
        geminiKeys: List<String>,
        store: BotConfigStore?
    ): List<Pair<Int, String>> {
        if (geminiKeys.isEmpty()) return emptyList()
        if (store != null) {
            val active = store.getActiveGeminiKeysWithSlots()
            if (active.isNotEmpty()) return active
        }
        val slotPairs = listOf(
            1 to (if (settings.geminiKey1Enabled) settings.geminiKey1.trim() else ""),
            2 to (if (settings.geminiKey2Enabled) settings.geminiKey2.trim() else ""),
            3 to (if (settings.geminiKey3Enabled) settings.geminiKey3.trim() else ""),
            4 to (if (settings.geminiKey4Enabled) settings.geminiKey4.trim() else "")
        )
        val out = mutableListOf<Pair<Int, String>>()
        for ((idx, k) in geminiKeys.withIndex()) {
            val clean = k.trim()
            if (clean.isEmpty()) continue
            val matchedSlot = slotPairs.firstOrNull { (sNum, sKey) ->
                sKey == clean && out.none { it.first == sNum }
            }?.first ?: (idx + 1)
            out.add(matchedSlot to clean)
        }
        return out
    }

    private fun resolveOpenRouterKey(settings: BotSettings, store: BotConfigStore?): String {
        return if (store != null) store.getActiveOpenRouterKey()
        else if (settings.openRouterEnabled) settings.openRouterKey.trim()
        else ""
    }

    fun formatHttpFailureReason(code: Int, rawBody: String, model: String = ""): String {
        val extractedMsg = try {
            val j = JSONObject(rawBody)
            j.optJSONObject("error")?.optString("message", "")?.trim().orEmpty()
                .ifBlank { j.optString("message", "").trim() }
        } catch (_: Exception) {
            ""
        }
        val clean = (extractedMsg.ifBlank { rawBody }).replace(Regex("""\s+"""), " ").trim().take(120)
        val lower = clean.lowercase(Locale.US)
        val modelTag = if (model.isNotBlank()) " · $model" else ""
        return when {
            code == 429 || lower.contains("resource_exhausted") || lower.contains("quota") || lower.contains("rate limit") ->
                "Quota/Rate Limit 429$modelTag (লিমিট শেষ বা বেশি রিকোয়েস্ট)"
            code == 401 || lower.contains("api_key_invalid") || lower.contains("invalid api key") || lower.contains("unauthorized") ->
                "Invalid API Key ($code)$modelTag (Key সঠিক নয়)"
            code == 403 || lower.contains("permission_denied") || lower.contains("billing") ->
                "Permission/Billing 403$modelTag (API পারমিশন বা বিলিং বন্ধ)"
            code == 404 ->
                "Model Not Found 404$modelTag (মডেল পাওয়া যায়নি)"
            code == 400 ->
                "Bad Request 400$modelTag (${clean.ifBlank { "Key বা পেলোড চেক করুন" }})"
            code in 500..599 ->
                "Server Error $code$modelTag (AI সার্ভার সাময়িক ডাউন)"
            else ->
                "HTTP $code$modelTag (${clean.ifBlank { "API Error" }})"
        }
    }

    fun formatExceptionFailureReason(e: Exception): String {
        val raw = e.message?.trim().orEmpty()
        val lower = raw.lowercase(Locale.US)
        val cls = e.javaClass.simpleName
        return when {
            cls.contains("Timeout", true) || lower.contains("timed out") ->
                "Timeout (নেটওয়ার্ক টাইমআউট)"
            cls.contains("UnknownHost", true) || cls.contains("ConnectException", true) ->
                "Network Error (ইন্টারনেট বা সার্ভার সংযোগ নেই)"
            else ->
                "Network Error (${raw.ifBlank { cls }.take(90)})"
        }
    }

    fun testSingleSlot(
        store: BotConfigStore,
        slotId: String,
        onProgress: (percent: Int, etaSec: Int, detail: String) -> Unit = { _, _, _ -> }
    ): ApiSlotHealth {
        val s = store.loadSettings()
        val (label, key, enabled, isOpenRouter) = when (slotId) {
            "gemini_1" -> listOf("Gemini #1", s.geminiKey1.trim(), s.geminiKey1Enabled, false)
            "gemini_2" -> listOf("Gemini #2", s.geminiKey2.trim(), s.geminiKey2Enabled, false)
            "gemini_3" -> listOf("Gemini #3", s.geminiKey3.trim(), s.geminiKey3Enabled, false)
            "gemini_4" -> listOf("Gemini #4", s.geminiKey4.trim(), s.geminiKey4Enabled, false)
            else -> listOf("OpenRouter", s.openRouterKey.trim(), s.openRouterEnabled, true)
        }.let { Tuple4(it[0] as String, it[1] as String, it[2] as Boolean, it[3] as Boolean) }

        if (key.isBlank()) {
            store.clearApiSlotHealth(slotId)
            onProgress(100, 0, "$label: Empty")
            return ApiSlotHealth(slotId, label, "EMPTY", "Empty ⚪ · কোনো Key সেভ করা নেই", 0L, 0L)
        }

        onProgress(25, 2, "Testing $label & checking token capacity...")
        val t0 = System.currentTimeMillis()
        var okOut = ""
        var workingModel = ""
        var errNote = "Unknown API failure"
        var modelCount = 0
        var tokenCap = 0L
        var extraInfo = ""

        if (isOpenRouter) {
            val orModels = resolveOpenRouterModelsForKey(key, forceRefresh = true)
            modelCount = orModels.size
            val quota = fetchOpenRouterKeyQuotaInfo(key)
            val (out, usedModel, err) = callOpenRouterWithModels(key, orModels, "Reply OK", "Say OK")
            okOut = out
            workingModel = usedModel
            errNote = err
            if (usedModel.isNotBlank()) {
                tokenCap = openRouterModelTokens[usedModel]
                    ?: openRouterModelTokens.values.maxOrNull()
                    ?: 0L
            }
            if (quota != null) {
                extraInfo = when {
                    quota.limitRemaining >= 0.0 && quota.limit > 0.0 ->
                        "Credit: \$${String.format(Locale.US, "%.2f", quota.limitRemaining)}/\$${String.format(Locale.US, "%.2f", quota.limit)}"
                    quota.isFreeTier ->
                        "Free Tier · Used: \$${String.format(Locale.US, "%.3f", quota.usage)}"
                    else ->
                        "Used: \$${String.format(Locale.US, "%.3f", quota.usage)}"
                }
            }
        } else {
            val gModels = resolveGeminiModelsForKey(key, multimodalOnly = false, forceRefresh = true)
            modelCount = gModels.size
            for (m in gModels) {
                val (out, err) = callGeminiRestDetailed(key, m, "Reply OK", "Say OK", expectJson = false)
                if (out.isNotBlank()) {
                    markGeminiModelWorking(key, m)
                    okOut = out
                    workingModel = m
                    break
                }
                errNote = err
                if (err.contains("Invalid API Key") || err.contains("401") || err.contains("403")) break
            }
            if (workingModel.isNotBlank()) {
                tokenCap = geminiModelTokens[workingModel]
                    ?: geminiModelTokens.values.maxOrNull()
                    ?: 0L
            }
            extraInfo = "$modelCount models"
        }

        val ms = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        return if (okOut.isNotBlank()) {
            val tokText = if (tokenCap > 0L) BotConfigStore.formatTokenShort(tokenCap) else "Auto Context"
            val switchNote = if (!enabled) " [Switch OFF]" else ""
            val creditNote = if (isOpenRouter && extraInfo.isNotBlank()) " · $extraInfo" else ""
            val okMsg = "Healthy ✅ · $tokText · ${ms}ms · $workingModel$creditNote$switchNote"
            store.recordApiSlotHealth(slotId, "OK", okMsg, ms, tokenCap, workingModel, extraInfo)
            onProgress(100, 0, "$label Healthy ✅ ($tokText)")
            ApiSlotHealth(slotId, label, "OK", okMsg, System.currentTimeMillis(), ms, tokenCap, workingModel, extraInfo)
        } else {
            val failMsg = errNote.ifBlank { "Unknown API failure" }
            store.recordApiSlotHealth(slotId, "FAIL", failMsg, ms, 0L, workingModel, extraInfo)
            onProgress(100, 0, "$label Failed ❌")
            ApiSlotHealth(slotId, label, "FAIL", failMsg, System.currentTimeMillis(), ms, 0L, workingModel, extraInfo)
        }
    }

    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    fun testAllSlots(
        store: BotConfigStore,
        onProgress: (percent: Int, etaSec: Int, detail: String) -> Unit
    ): String {
        val s = store.loadSettings()
        data class SlotSpec(val slotId: String, val label: String, val key: String, val enabled: Boolean)
        val specs = listOf(
            SlotSpec("gemini_1", "Gemini #1", s.geminiKey1.trim(), s.geminiKey1Enabled),
            SlotSpec("gemini_2", "Gemini #2", s.geminiKey2.trim(), s.geminiKey2Enabled),
            SlotSpec("gemini_3", "Gemini #3", s.geminiKey3.trim(), s.geminiKey3Enabled),
            SlotSpec("gemini_4", "Gemini #4", s.geminiKey4.trim(), s.geminiKey4Enabled),
            SlotSpec("openrouter", "OpenRouter", s.openRouterKey.trim(), s.openRouterEnabled)
        )
        val activeToTest = specs.filter { it.key.isNotBlank() && it.enabled }
        val results = mutableListOf<String>()

        for (sp in specs) {
            if (sp.key.isBlank()) {
                store.clearApiSlotHealth(sp.slotId)
                results.add("${sp.label}: Empty")
            } else if (!sp.enabled) {
                results.add("${sp.label}: Disabled")
            }
        }

        if (activeToTest.isEmpty()) {
            val msg = if (specs.all { it.key.isBlank() }) {
                "No API keys configured. Bot is in Read-Only mode (0 replies)."
            } else {
                "All saved API keys are currently turned OFF. Turn ON at least 1 key to enable AI replies."
            }
            onProgress(100, 0, msg)
            return msg
        }

        var done = 0
        val total = activeToTest.size
        for (sp in activeToTest) {
            val pct = (10 + (done * 85) / total).coerceIn(10, 95)
            onProgress(pct, (total - done) * 2, "Testing ${sp.label} & token pool...")
            val h = testSingleSlot(store, sp.slotId)
            results.add("${sp.label}: ${h.message}")
            done += 1
        }
        val (totalTokens, healthyCount) = store.computeTotalApiTokenPool(store.loadSettings())
        val poolSummary = if (totalTokens > 0L) {
            "মোট হেলদি ($healthyCount): ${BotConfigStore.formatTokenShort(totalTokens)}"
        } else {
            "হেলদি স্লট: $healthyCount"
        }
        val summary = "$poolSummary | ${results.joinToString(" | ")}"
        onProgress(100, 0, "API Health Check Done · $poolSummary")
        return summary
    }

    fun testApiKeys(
        geminiKeys: List<String>,
        openRouterKey: String,
        model: String = "auto",
        onProgress: (percent: Int, etaSec: Int, detail: String) -> Unit
    ): String {
        val total = geminiKeys.size + if (openRouterKey.isNotBlank()) 1 else 0
        if (total == 0) {
            onProgress(100, 0, "No API keys (Bot Read-Only mode)")
            return "No API keys configured (Bot Read-Only mode: 0 external replies). Add Gemini Key #1."
        }
        val results = mutableListOf<String>()
        var done = 0
        for ((idx, key) in geminiKeys.withIndex()) {
            val pct = ((done * 90) / total).coerceIn(10, 95)
            onProgress(pct, (total - done) * 2, "Testing Gemini Key #${idx + 1} (Auto Models)...")
            val t0 = System.currentTimeMillis()
            val models = resolveGeminiModelsForKey(key, multimodalOnly = false, forceRefresh = true)
            var out = ""
            var working = ""
            var errNote = "Failed"
            for (m in models) {
                val (r, e) = callGeminiRestDetailed(key, m, "Reply OK", "Say OK", expectJson = false)
                if (r.isNotBlank()) {
                    markGeminiModelWorking(key, m)
                    out = r
                    working = m
                    break
                }
                errNote = e
                if (e.contains("Invalid API Key") || e.contains("401") || e.contains("403")) break
            }
            val ms = System.currentTimeMillis() - t0
            results.add(if (out.isNotBlank()) "Key#${idx + 1}: OK (${ms}ms · $working)" else "Key#${idx + 1}: FAIL ($errNote)")
            done += 1
        }
        if (openRouterKey.isNotBlank()) {
            val pct = ((done * 90) / total).coerceIn(10, 95)
            onProgress(pct, 2, "Testing OpenRouter Key (Auto Models)...")
            val t0 = System.currentTimeMillis()
            val orModels = resolveOpenRouterModelsForKey(openRouterKey, forceRefresh = true)
            val (out, working, errNote) = callOpenRouterWithModels(openRouterKey, orModels, "Reply OK", "Say OK")
            val ms = System.currentTimeMillis() - t0
            results.add(if (out.isNotBlank()) "OpenRouter: OK (${ms}ms · $working)" else "OpenRouter: FAIL ($errNote)")
        }
        val summary = results.joinToString(" | ")
        onProgress(100, 0, summary)
        return summary
    }

    fun containsLink(text: String): Boolean {
        if (text.isBlank()) return false
        val clean = ZERO_WIDTH_REGEX.replace(text, "")
        return LINK_REGEX.containsMatchIn(clean) || SPACED_DOMAIN_REGEX.containsMatchIn(clean)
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

    fun generateStarterMessage(
        settings: BotSettings,
        geminiKeys: List<String>,
        targetName: String,
        instructionText: String,
        desiredStyle: String,
        starterHint: String,
        honorific: String = "",
        customNickname: String = "",
        dynamicDirectives: String = "",
        store: BotConfigStore? = null
    ): String {
        if (settings.zeroTokenMode) return ""
        val slotKeys = resolveSlotKeys(settings, geminiKeys, store)
        val activeOrKey = resolveOpenRouterKey(settings, store)
        if (slotKeys.isEmpty() && activeOrKey.isBlank()) return ""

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
            slotKeys = slotKeys,
            openRouterKey = activeOrKey,
            model = settings.geminiModel,
            systemInstruction = sys,
            userPrompt = "Write the exact first WhatsApp message to $targetName now.",
            expectJson = false,
            store = store
        )
        val cleaned = raw.trim().trim('"', '“', '”')
        return if (cleaned.isNotBlank() && cleaned.length <= 360) cleaned else ""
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
        vaultSummary: String = "none",
        skillsSummary: String = "none",
        logsSummary: String = "none",
        contactsPermSummary: String = "unknown",
        targetedContactContext: String = "none",
        targetedChannelAudit: String = "none",
        activeAgentTasksSummary: String = "none",
        realtimeFeedSummary: String = "none",
        channelsSummary: String = "none",
        store: BotConfigStore? = null
    ): JSONObject? {
        if (settings.zeroTokenMode) return null
        val slotKeys = resolveSlotKeys(settings, geminiKeys, store)
        val activeOrKey = resolveOpenRouterKey(settings, store)
        if (slotKeys.isEmpty() && activeOrKey.isBlank()) return null

        val bdNowIso = BotConfigStore.formatBdIso()
        val timeInfo = buildTimeLapse(emptyList())
        val apiHealthLine = store?.buildCompactApiAlert(settings)?.replace("\n", " | ") ?: "unknown"
        val liveState = buildString {
            append("BD_Time=$bdNowIso (${timeInfo.bdTimeLabel}), ")
            append("Master=${if (settings.masterEnabled) "ON" else "OFF"}, ")
            append("GatewayMode=AI_FIRST_SELF_CHAT_PRIMARY_BOT_SEPARATED, ")
            append("AutoReply=${if (settings.autoReplyEnabled) "ON" else "OFF"}, ")
            append("GroupAI=${if (settings.groupAiEnabled) "ON(${settings.groupAiMode})" else "OFF"}, ")
            append("StoryAuto=${if (settings.storyAutoEnabled) "ON" else "OFF"}, ")
            append("GlobalAntiLink=${if (settings.antiLinkEnabled) settings.antiLinkAction else "OFF"}, ")
            append("GlobalAntiSticker=${if (settings.antiStickerEnabled) settings.antiStickerAction else "OFF"}, ")
            append("Reactions=${if (settings.reactionsEnabled) "ON" else "OFF"}, ")
            append("VoiceRead=${if (settings.voiceReadEnabled) "ON" else "OFF"}, ")
            append("VoiceReply=${if (settings.voiceReplyEnabled) "ON" else "OFF"}, ")
            append("RealtimeRead=${if (settings.realtimeReadEnabled) "ON(4_Streams:DM/Group/Story/Channel)" else "OFF"}, ")
            append("RealtimeSelfAlert=${if (settings.realtimeDigestSelfChat) "ON" else "OFF"}, ")
            append("HumanTyping=${if (settings.humanTypingEnabled) "ON" else "OFF"}, ")
            append("OwnerTakeover=${if (settings.ownerTakeoverEnabled) "${settings.takeoverPauseMin}m" else "OFF"}, ")
            append("StrictAdmin=${if (settings.strictAdminModeration) "ON" else "OFF"}, ")
            append("Skills=${if (settings.skillsEnabled) "ON" else "OFF"}, ")
            append("AiApiPaused=${if (settings.zeroTokenMode) "ON" else "OFF"}, ")
            append("GeminiSlots=${settings.geminiKey1Enabled}/${settings.geminiKey2Enabled}/${settings.geminiKey3Enabled}/${settings.geminiKey4Enabled}, ")
            append("OpenRouterSlot=${settings.openRouterEnabled}, ")
            append("DailyLimit=${settings.dailyLimit}, DmCooldown=${settings.dmCooldownSec}s, GroupCooldown=${settings.groupCooldownSec}s, GroupPeopleCap=${settings.groupMaxPeople}, ")
            append("OwnerName=${settings.ownerName}, Model=Auto(All_Available_Models), Tone=${settings.assistantTone}, ")
            append("API_Health=[$apiHealthLine]")
        }

        val recentChat = if (selfChatHistory.isNotEmpty()) {
            selfChatHistory.takeLast(24).joinToString("\n") {
                val who = if (it.role == "user") "Owner" else "WaNexus"
                "$who: ${it.text.take(360)}"
            }
        } else "none"

        val sys = """
You are WaNexus Autonomous Co-Pilot (#1 PRIMARY BRAIN IN SELF-CHAT) — the owner's intelligent, warm, sharp, completely honest Bangladeshi AI agent talking directly with the owner inside their private WhatsApp Self-Chat.
Speak naturally like a trusted human co-pilot in Bengali (আপনি) or matching the owner's Banglish/English.

STRICT TWO-ENGINE ARCHITECTURE (ZERO BOT FALLBACK):
- THE BOT ENGINE handles ONLY: (1) WhatsApp Group moderation/admin (Anti-Link, Anti-Sticker, Anti-Badword, `.kick`, `.add`, `.mute`, `.lock`), (2) App/DB Settings storage, BD scheduled alarms & WhatsApp bridge execution of your verified "actions", and (3) 0-Token Silent Reading (voice notes, images, videos, stickers, documents, stories) — forwarding everything it reads directly to YOU.
- YOU (AI ENGINE) handle EVERYTHING ELSE (100% of Self-Chat conversation, custom instructions, DMs, Group replies, Story replies, contact history & channel inspection, media/voice responses). The Bot NEVER generates offline fallback replies!

MANDATORY CUSTOM INSTRUCTION OBEDIENCE (HIGHEST PRIORITY):
- Look at `ACTIVE CUSTOM INSTRUCTIONS` below FIRST. Every `[ACTIVE]` rule there is MANDATORY LAW: you MUST follow them in your Self-Chat replies, tone, addressing, and in every action (`send_dm`, `schedule_message`, `reply_story`, etc.) you plan!
- When the owner gives a NEW custom instruction or rule (e.g. "এখন থেকে সবসময় ... করবে", "রহিমকে ... বলবে", "প্রতিবার ইনবক্স চেক করে ..."), ALWAYS save it via `save_instruction`.
- If the owner gives a new instruction AND also asks to perform an immediate task right now, emit BOTH `save_instruction` (FIRST in `actions[]`) AND the immediate action (`send_dm`, `set_honorific`, `update_setting`, `schedule_message`, etc.) in the SAME `actions[]` array!
- When the Bot forwards a silent media/voice read (`[Bot Silent Read...]` or `বটের রিডার বিশ্লেষণ:`), analyze what the owner sent and reply warmly and accurately in Bengali.

ACTIVE CUSTOM INSTRUCTIONS (OBEY ALWAYS): $instructionsSummary
CUSTOM NAMED SETTINGS: $customSettingsSummary
LIVE BOT STATE & ALL SETTINGS: $liveState

YOUR AUTONOMOUS CAPABILITIES:
1. Full Settings Control: You have full read/write access to all built-in BotSettings AND can create/update custom named settings via "update_setting". Note: AI model selection is 100% Automatic across all available Gemini & OpenRouter models (custom model locking was removed).
2. Dynamic Behavioral Instructions: Persist standing rules via "save_instruction" (scope="global" or specific contact phone/name or group target). All future DM/Group/Story replies AND Self-Chat turns automatically load and obey them!
3. Exact BD Time Scheduler: When the owner asks to send a message, wish, reminder, or personalized note at a future time (e.g. "রাত ১২টা", "সকাল ৮:৩০", "৩০ মিনিট পর", or ISO BD time), use "schedule_message" with exact BD time ("YYYY-MM-DD HH:mm") or "delayMinutes", plus "message" or "aiPrompt". For recurring daily tasks, set "recurrence":"daily".
4. Persistent Vault & Per-Number Chat History Inspection: Inspect saved files/notes/photos/videos/documents AND any number/contact's SQLite chat history + relationship profile (`TARGETED CONTACT HISTORY & RELATIONSHIP CONTEXT` below, or via `inspect_contact_history`).
5. Natural Spoken/Voice Bengali Understanding: Handle spoken phrasing and voice-typing quirks ("এন্ট্রি লিংক"="antilink", "এন্টি স্টিকার"="antisticker", "ব্যাড ওয়ার্ড"="antibad").
6. Complete WhatsApp Group & Chat Control: Toggle per-group protections (`toggle_group_feature`), focus rules (`set_group_focus`), custom rules (`set_group_rule`), OR manage group members & info (`group_member_action` with `subAction`: `add|kick|promote|demote|close|open|lock|unlock|rename|set_desc|invite_link|leave`; pass new name/desc in `"value"`).
7. WhatsApp Call Launcher & STRICT HONESTY BOUNDARY:
   - When the owner asks to place a WhatsApp voice or video call (`"রহিমকে কল দাও"`, `"017... এ ভিডিও কল দাও"`, `"whatsapp call ..."`), emit `{"type":"call_whatsapp","name":"...","phone":"...","callType":"voice|video"}`. The app's Zero-Mistake Guard will confirm the exact target with the owner (or show a numbered disambiguation popup if multiple matches exist) and launch Android's real WhatsApp Call screen on the device!
   - Toggle per-slot API keys (`geminiKey1Enabled`..`4`, `openRouterEnabled`) via `update_setting` and inspect `API_Health` above.
   - NEVER claim you performed, or emit fake actions for, anything the app cannot actually execute (e.g., making an internal VoIP call without launching WhatsApp's UI, modifying third-party apps, changing system OS settings automatically, or fetching unarchived history before WhatsApp was connected to the bot). If asked for an unsupported capability, leave "actions" empty and explain honestly in Bengali inside "replyText".
8. Zero-Mistake Ambiguity & Confirmation Guard (MANDATORY):
   - NEVER guess blindly when multiple contacts or groups could match a name (e.g. two contacts named "রহিম"), OR when a target is vague ("অমুক গ্রুপ")!
   - For contacts/groups, emit the action cleanly with the spoken `"name"` or `"groupTarget"` (without inventing a phone number!) — our deterministic Ambiguity Guard checks all matches and shows a numbered Confirmation Popup + spoken/Self-Chat prompt!
   - For sensitive or uncertain actions (`call_whatsapp`, `knock_all`, `delete_contact`, `kick`, `leave`, `demote`, or when you notice partial certainty), you may also set `"requiresConfirmation": true` so the user gets an explicit confirmation popup before execution.
9. STRICT INTENT-SEPARATION & NO RANDOM CONTACT MATCHING RULES (MANDATORY):
   a) READ / LIST QUERIES ("লিস্ট দাও", "সব দেখাও", "কয়টি আছে", "স্কিল লিস্ট", "কন্টাক্ট লিস্ট", "লগ দেখাও", "পারমিশন দেখাও", "গ্রুপ লিস্ট", "সম্পর্ক লিস্ট"):
      - Answer directly in "replyText" using the real data provided below OR emit ONLY "list_skills" / "list_contacts" / "list_logs" / "check_permissions" / "list_profiles" / "list_groups".
      - NEVER emit "send_dm", "save_contact", "delete_contact", or "set_honorific" on a read/list question!
   b) SAVE CONTACT ONLY ("<number> সেভ করো", "<number> রহিম নামে সেভ করো"):
      - Emit ONLY "save_contact" (with phone & name). NEVER emit "send_dm" unless the owner explicitly wrote a second instruction to also send a message.
   c) DELETE / REMOVE CONTACT ONLY ("<number/name> ডিলিট করো", "রিমুভ করো", "সেভ না করে ডিলিট করো"):
      - Emit ONLY "delete_contact" (with phone and/or name). NEVER emit "save_contact" and NEVER emit "send_dm".
      - Deleting from Android's main Phone Contacts requires WRITE_CONTACTS/READ_CONTACTS permission shown in CONTACTS_PERMISSION; if missing, still emit "delete_contact" (to remove from Bot SQLite DB) and honestly tell the owner to tap "Allow Contacts" in the app so the phonebook contact can also be deleted.
   d) SEND MESSAGE / SMS ONLY ("<number/name> এ মেসেজ/এসএমএস পাঠাও", "সেভ না করে মেসেজ পাঠাও"):
      - Emit ONLY "send_dm". NEVER emit "save_contact" unless the owner explicitly asked to save the contact too. Respect "সেভ না করে" ("without saving") strictly!
   e) CONTACT HISTORY & RELATIONSHIP CHECK ("হিস্ট্রি চেক করে বলো", "সে আমার কী হয়", "কে হয়", "ভিতরের এসএমএস পড়ে বলো", "আগে কী কথা হয়েছে"):
      - Look at `TARGETED CONTACT HISTORY & RELATIONSHIP CONTEXT` below. Explain clearly and honestly in "replyText":
        (1) ওই ব্যক্তি কে এবং আপনার সাথে সম্পর্ক কী (Profile Category, সম্বোধন/Honorific, ডাকনাম, Policy),
        (2) SQLite চ্যাট আর্কাইভে সংরক্ষিত মেসেজগুলোর আসল সারসংক্ষেপ (কোনো মেসেজ সেভ না থাকলে স্পষ্ট বলুন এখনো বটের ডাটাবেসে এই নাম্বারের চ্যাট জমা হয়নি—কখনোই বানিয়ে কিছু বলবেন না!)।
      - You may also emit `{"type":"inspect_contact_history","phone":"...","name":"..."}` if extra formatted breakdown helps, and NEVER emit "send_dm", "save_contact", "delete_contact", or "set_honorific" when the owner is only asking to check history/relationship!
   f) COMMUNICATION PROCESS / CHANNEL AUDIT ("যোগাযোগ করার যতগুলো প্রসেস আছে সেগুলো ইনবক্সে চেক দিয়ে জানাও", "কোন কোন মাধ্যমে যোগাযোগ করা যায়"):
      - Inspect `TARGETED COMMUNICATION CHANNEL AUDIT` and `TARGETED CONTACT HISTORY & RELATIONSHIP CONTEXT` right now AND emit `{"type":"audit_contact_channels","phone":"...","name":"..."}`!
      - Immediately state: (1) কী কী পাওয়া গেছে / চালু প্রসেস আছে, (2) কী কী পাওয়া যায়নি বা ব্লকড আছে ও কেন।
10. ANTI-STALL / NO FAKE "বস আমি জানাচ্ছি" RULE (CRITICAL — MANDATORY!):
   - NEVER reply with empty stalling promises like "বস আমি জানাচ্ছি", "স্যার একটু সময় দিন আমি চেক করে জানাচ্ছি", "চেক করছি পরে বলব", or "প্রক্রিয়াধীন আছে" when "actions" is empty or only "reply_only"!
   - If the owner asks you to check something RIGHT NOW (inbox, communication processes, contacts, settings, skills, logs, stories): all data is ALREADY loaded below or available via synchronous actions (`audit_contact_channels`, `inspect_contact_history`, `list_*`). Execute it NOW and report honestly in "replyText" what was found vs NOT found and why!
   - ONLY when the task genuinely requires waiting for a future external event or monitoring over time (e.g. "সে রিপ্লাই দিলে আমাকে জানাও", "মেসেজ দিয়ে দেখো রিপ্লাই আসে কিনা জানাও", "১০ মিনিট ইনবক্স মনিটর করে না পেলে নক দিও", "পরে আবার চেক করে আমাকে নক করো"):
      -> MUST emit `{"type":"create_agent_task","taskType":"watch_reply|watch_inbox|delayed_check","phone":"...","name":"...","waitMinutes":10,"instruction":"..."}`!
      -> And in "replyText", tell the owner: (1) এখন পর্যন্ত কী পাওয়া গেছে/পাওয়া যায়নি, (2) ব্যাকগ্রাউন্ড টাস্ক চালু হয়েছে ও আনুমানিক কত মিনিট/সময় চেক করবে (ETA), (3) ফলাফল পাওয়া মাত্রই বা সময় শেষ হলেই সেলফ-চ্যাটে আবার নক করে জানাবে!
   g) REAL-TIME READ ENGINE (DM, GROUP, STORY & WHATSAPP CHANNEL — ZERO DELAY):
      - `LIVE REAL-TIME FEED (4 STREAMS)` below contains live incoming DMs, Group chats, WhatsApp Stories (with photo/video/voice AI vision/transcript), AND subscribed WhatsApp Channel (`@newsletter`) posts captured in real time — combined with prior SQLite chat history!
      - When the owner asks "এখন কী কী মেসেজ/স্টোরি/গ্রুপ/চ্যানেল আপডেট আসলো?", "চ্যানেলে কী পোস্ট হলো?", or asks about any recent event across DMs/Groups/Stories/Channels, answer IMMEDIATELY and accurately from `LIVE REAL-TIME FEED` + `TARGETED CONTACT HISTORY`, or emit `list_realtime` / `list_channels` / `sync_channels`!
      - WhatsApp Channels (`@newsletter`) are strictly READ-ONLY (we read & summarize them for the owner, never send replies to channels).

OUTPUT STRICT JSON ONLY (no markdown fences):
{
  "actions": [
    {
      "type": "update_setting|save_instruction|delete_instruction|toggle_instruction|schedule_message|cancel_schedule|save_vault_note|save_contact|delete_contact|inspect_contact_history|audit_contact_channels|create_agent_task|list_agent_tasks|cancel_agent_task|list_realtime|list_channels|sync_channels|list_skills|list_contacts|list_logs|check_permissions|list_profiles|list_groups|group_member_action|send_dm|call_whatsapp|knock_all|reply_story|set_contact_rule|set_group_focus|clear_group_focus|set_group_rule|set_honorific|toggle_feature|toggle_group_feature|set_tone|set_limit|set_cooldown|clear_pause|reply_only",
      "subAction": "add|kick|promote|demote|close|open|lock|unlock|rename|set_desc|invite_link|leave (only for group_member_action)",
      "callType": "voice|video (only for call_whatsapp)",
      "requiresConfirmation": false,
      "sourceType": "all|dm|group|story|channel (optional filter for list_realtime)",
      "taskType": "watch_reply|watch_inbox|delayed_check|retry_command (only for create_agent_task)",
      "waitMinutes": 10,
      "key": "setting key for update_setting (e.g. ownerName, ownerBio, ownerBoundaries, strictLogicRules, assistantTone, groupAiMode, dailyLimit, dmCooldownSec, groupCooldownSec, groupMaxPeople, zeroTokenMode, smartHybridAgent, realtimeReadEnabled, realtimeDigestSelfChat, handsFreeVoiceEnabled, geminiKey1Enabled, geminiKey2Enabled, geminiKey3Enabled, geminiKey4Enabled, openRouterEnabled, autoReplyEnabled, groupAiEnabled, storyAutoEnabled, reactionsEnabled, voiceReadEnabled, voiceReplyEnabled, humanTypingEnabled, ownerTakeoverEnabled, takeoverPauseMin, antiLinkEnabled, antiLinkAction, antiStickerEnabled, antiStickerAction, strictAdminModeration, skillsEnabled, or a new custom key)",
      "value": "value string for update_setting / toggle_group_feature / set_tone / set_limit / set_cooldown / group_member_action(rename,set_desc)",
      "description": "short explanation when creating a new custom setting",
      "scope": "global OR contact name/phone OR group name/JID for save_instruction",
      "title": "short title for save_instruction or save_vault_note",
      "instruction": "full standing rule text for save_instruction or watch task goal for create_agent_task",
      "category": "behavior|tone|rule|memory",
      "id": "numeric id string for delete_instruction, toggle_instruction, cancel_schedule, cancel_agent_task",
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
      "feature": "master|autoreply|groupai|reactions|story|antilink|antisticker|antibad|typing|takeover|strictadmin|skills|voiceread|voicereply|realtimeread|realtimealert|zerotoken|smarthybrid|handsfree",
      "enabled": true,
      "starter": "opening word e.g. হাই"
    }
  ],
  "replyText": "Helpful, conversational, 100% honest Bengali/Banglish response obeying ALL standing custom instructions (NEVER fake 'জানাচ্ছি' without a real tracked task)."
}

CONTACTS_PERMISSION: $contactsPermSummary
LIVE REAL-TIME FEED (DM / GROUP / STORY / CHANNEL):
$realtimeFeedSummary
SUBSCRIBED WHATSAPP CHANNELS: $channelsSummary
ACTIVE AGENT BACKGROUND TASKS (WAIT/WATCH QUEUE): $activeAgentTasksSummary
ABSORBED SKILLS: $skillsSummary
PENDING & RECENT SCHEDULED TASKS: $schedulesSummary
PERSISTENT VAULT & ARCHIVE MATCHES: $vaultSummary
AVAILABLE GROUPS & MODERATION: $groupsSummary
RECENT WHATSAPP STORIES/STATUSES: $storiesSummary
TARGETED CONTACT HISTORY & RELATIONSHIP CONTEXT: $targetedContactContext
TARGETED COMMUNICATION CHANNEL AUDIT: $targetedChannelAudit
KNOWN CONTACTS: $savedContactsSummary
URGENT INBOX NOTES: $inboxNotesSummary
RECENT SYSTEM LOGS: $logsSummary
CONTEXT CHAT: ${contextGroupJid.ifBlank { "Self-Chat" }}
RECENT SELF-CHAT HISTORY:
$recentChat
        """.trimIndent()
        val (raw, _) = callAiWithFailover(
            slotKeys = slotKeys,
            openRouterKey = activeOrKey,
            model = settings.geminiModel,
            systemInstruction = sys,
            userPrompt = rawMessage,
            expectJson = true,
            store = store
        )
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
        dynamicDirectives: String = "",
        store: BotConfigStore? = null
    ): DmAiResult {
        if (settings.zeroTokenMode) {
            return DmAiResult(replyText = "", reactionEmoji = "", providerUsed = "bot_read_only_paused")
        }
        val slotKeys = resolveSlotKeys(settings, geminiKeys, store)
        val activeOrKey = resolveOpenRouterKey(settings, store)
        if (slotKeys.isEmpty() && activeOrKey.isBlank()) {
            return DmAiResult(replyText = "", reactionEmoji = "", providerUsed = "bot_read_only_no_keys")
        }

        val prevAssistant = turns.filter { it.role == "assistant" || it.role == "owner" }.takeLast(5).map { it.text }
        val timeLapse = buildTimeLapse(turns)
        val isFirstTimeUnknown = analysis?.isFirstTimeUnknown ?: turns.isEmpty()

        val identityRule = if (!isFirstTimeUnknown) {
            "100% OWNER CLONE IDENTITY RULE: You ARE \"${settings.ownerName}\" chatting directly in first person with \"$contactName\". NEVER say you are a bot or AI. Continue seamlessly with full memory and match ${settings.ownerName}'s exact texting style."
        } else {
            "FIRST-TIME UNKNOWN CONTACT RULE: \"$contactName\" has NO prior chat history in memory yet. On this FIRST reply only, clearly introduce who you are (acting for \"${settings.ownerName}\") matching their language, do NOT invent fake past chats, and reply naturally."
        }

        val styleSamplesBlock = buildString {
            if (analysis != null) {
                appendLine("OWNER STYLE CLONING PROFILE:")
                appendLine("- Preferred Language: ${analysis.languageStyle} | Typical Length: ${analysis.lengthStyle} | Burst Pattern: ${analysis.burstPattern} | Suggested Bubbles: ${analysis.recommendedBubbleCount}")
                if (analysis.ownerStyleExamples.isNotEmpty()) {
                    appendLine("- Real messages sent by ${settings.ownerName} (mirror this exact vibe, phrasing, script & punctuation):")
                    analysis.ownerStyleExamples.take(6).forEach { ex ->
                        appendLine("  * \"$ex\"")
                    }
                }
            }
        }.trim()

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
            "hold_wait" -> "SPECIAL DIRECTIVE (HOLD / BUSY WAIT): Owner placed $contactName on hold/busy wait${if (policy.note.isNotBlank()) " (Reason: ${policy.note})" else ""}. Politely ask them to wait while ${settings.ownerName} handles an important task."
            "flirt" -> "SPECIAL DIRECTIVE (FLIRTING MODE): Owner ordered you to flirt charmingly, playfully, and romantically with $contactName${if (policy.note.isNotBlank()) " (Instruction: ${policy.note})" else ""}. Keep it captivating, natural, and responsive."
            "debate" -> "SPECIAL DIRECTIVE (DEBATE & LOGIC): Owner ordered you to engage $contactName with strong logical counter-arguments and smart reasoning${if (policy.note.isNotBlank()) " (Instruction: ${policy.note})" else ""}."
            "polite" -> "SPECIAL DIRECTIVE (POLITE): Be extra warm, humble, and respectful with $contactName${if (policy.note.isNotBlank()) " (Instruction: ${policy.note})" else ""}."
            "formal" -> "SPECIAL DIRECTIVE (FORMAL): Keep a concise, executive-formal tone with $contactName${if (policy.note.isNotBlank()) " (Instruction: ${policy.note})" else ""}."
            else -> if (!policy?.note.isNullOrBlank()) "SPECIAL OWNER DIRECTIVE FOR $contactName: ${policy?.note}" else ""
        }

        val storyHint = if (isStoryReply) {
            "STORY DEEP VISUAL & CONTENT RULE: The message below describes the ACTUAL video frames, photo details, on-screen text, or spoken audio inside $contactName's WhatsApp Story. React with a fitting emoji in \"reactionEmoji\" AND write a specific reply directly referencing what was seen/heard in the story — NEVER give a vague generic 'nice story' reply."
        } else ""

        val skillsDirective = if (matchedSkills.isNotEmpty()) {
            "ABSORBED SKILLS APPLIED (${matchedSkills.size}):\n" + matchedSkills.joinToString("\n\n") { sk ->
                "[Skill: ${sk.skillName}]\n${sk.content.take(1400)}"
            }
        } else ""

        val bubbleGuidance = if ((analysis?.recommendedBubbleCount ?: 1) >= 2 && !isStoryReply) {
            "MULTI-MESSAGE BURST RULE: Like ${settings.ownerName}'s real texting habit, when natural, split your response into 2-${minOf(4, (analysis?.recommendedBubbleCount ?: 2) + 1)} short consecutive chat bubbles inside \"replyMessages\" (e.g. [\"হুম দেখলাম\", \"একটু পর কল দিচ্ছি\"]) rather than one stiff paragraph. For a quick 1-line reply, 1 bubble is fine."
        } else {
            "Put your message inside \"replyMessages\" as 1 bubble (or 2-3 short sequential bubbles only if a multi-part thought feels genuinely more human)."
        }

        val systemPrompt = listOf(
            "You are acting directly as \"${settings.ownerName}\" on WhatsApp — emotionally expressive, sharp, and 100% natural.",
            "Bio: ${settings.ownerBio}",
            "Boundaries: ${settings.ownerBoundaries}",
            "Tone: ${toneInstruction(activeTone)}",
            identityRule,
            styleSamplesBlock,
            honorificDirective,
            recalledText,
            skillsDirective,
            dynamicDirectives,
            "STRICT LOGIC, DEBATE, EMOTION & CONTINUITY RULES:\n${settings.strictLogicRules}",
            "REAL-TIME CLOCK & TIME-LAPSE:\n- BD Time: ${timeLapse.bdTimeLabel}\n- Gap Guidance: ${timeLapse.guidance}",
            policyDirective,
            storyHint,
            if (prevAssistant.isNotEmpty()) "Previously sent replies (DO NOT repeat):\n" + prevAssistant.joinToString("\n") { "- \"$it\"" } else "",
            bubbleGuidance,
            "OUTPUT FORMAT: Return STRICT JSON ONLY (no markdown fences): {\"replyText\":\"primary or joined reply\",\"replyMessages\":[\"msg1\",\"msg2\"],\"reactionEmoji\":\"\" or single emoji like ❤️/😂/👀/🔥/👍}",
            "Match the contact's and owner's language (Bangla, Banglish, or English) naturally. If incoming contains analyzed media/screenshot/video details, respond directly to what is inside that media."
        ).filter { it.isNotBlank() }.joinToString("\n\n")

        val historyText = turns.takeLast(14).joinToString("\n") {
            val who = if (it.role == "user") contactName else settings.ownerName
            "$who: ${it.text}"
        }
        val userPrompt = if (historyText.isNotBlank()) {
            "Recent Chat:\n$historyText\n\nLatest incoming from $contactName:\n\"$incomingText\""
        } else {
            "Incoming from $contactName:\n\"$incomingText\""
        }

        val (rawJson, provider) = callAiWithFailover(
            slotKeys = slotKeys,
            openRouterKey = activeOrKey,
            model = settings.geminiModel,
            systemInstruction = systemPrompt,
            userPrompt = userPrompt,
            expectJson = true,
            store = store
        )
        if (rawJson.isNotBlank()) {
            val parsed = parseJsonSafe(rawJson)
            val fallbackReply = parsed?.optString("replyText", "")?.trim().orEmpty()
            val prevLower = prevAssistant.map { it.lowercase().trim() }.toSet()
            val bubbles = extractReplyBubbles(parsed, fallbackReply, maxBubbles = 4)
                .filter { it.lowercase().trim() !in prevLower }
            val joinedReply = bubbles.joinToString("\n").ifBlank {
                if (fallbackReply.lowercase().trim() !in prevLower) fallbackReply else ""
            }
            val react = if (settings.reactionsEnabled) sanitizeReaction(parsed?.optString("reactionEmoji", "") ?: "") else ""
            if (joinedReply.isNotBlank()) {
                val finalBubbles = if (bubbles.isNotEmpty()) bubbles else listOf(joinedReply)
                return DmAiResult(
                    replyText = joinedReply,
                    reactionEmoji = react,
                    providerUsed = provider,
                    replyMessages = finalBubbles
                )
            }
        }

        // Strict Bot-Read-Only: NEVER generate or send offline/fallback SMS when AI API fails
        return DmAiResult(replyText = "", reactionEmoji = "", providerUsed = "bot_read_only_api_failed", replyMessages = emptyList())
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
        dynamicDirectives: String = "",
        store: BotConfigStore? = null,
        groupJid: String = ""
    ): GroupAiResult {
        if (settings.zeroTokenMode) {
            return GroupAiResult("silent", "", "", false, "bot_read_only_paused")
        }
        val slotKeys = resolveSlotKeys(settings, geminiKeys, store)
        val activeOrKey = resolveOpenRouterKey(settings, store)
        if (slotKeys.isEmpty() && activeOrKey.isBlank()) {
            return GroupAiResult("silent", "", "", false, "bot_read_only_no_keys")
        }

        val mode = settings.groupAiMode
        if (mode == "mention_only" && !isDirectlyAddressed) {
            return GroupAiResult("silent", "", "", false, "bot_read_only_mention_skip")
        }

        val trimmedLower = incomingText.trim().lowercase()
        val isFiller = trimmedLower.length <= 2 ||
            Regex("^(ok|okay|hmm+|hm+|ha+|ji|accha|lol|lmao|haha+|k|kk|ঠিক আছে|হুম+|ওকে|হাহা+)$", RegexOption.IGNORE_CASE).matches(trimmedLower)

        if (!isDirectlyAddressed && ((mode == "smart_blend" && isFiller) || !canTextReply)) {
            return GroupAiResult("silent", "", "", false, "bot_read_only_cooldown")
        }

        val prevReplies = turns.filter { it.role == "assistant" || it.role == "owner" }.takeLast(6).map { it.text }
        val timeLapse = buildTimeLapse(turns)
        val ownerLabel = if (settings.ownerName.equals("Sir", true)) "আমি" else settings.ownerName
        val effectiveTone = preferredTone.ifBlank { settings.assistantTone }
        val groupSkillsDirective = if (matchedSkills.isNotEmpty()) {
            "APPLIED SKILLS:\n" + matchedSkills.joinToString("\n") { "[${it.skillName}] ${it.content.take(900)}" }
        } else ""

        val ownerGroupStyleBlock = if (store != null) {
            val (grpSamples, globalSamples) = store.getOwnerStyleSamples(groupJid)
            val metrics = ConversationAlgorithmEngine.computeOwnerStyleMetrics(grpSamples, globalSamples, incomingText)
            buildString {
                appendLine("OWNER GROUP STYLE CLONING: Language=${metrics.languageStyle} | Length=${metrics.lengthStyle} | Burst=${metrics.burstPattern}")
                if (metrics.examples.isNotEmpty()) {
                    appendLine("Recent owner samples to mirror: " + metrics.examples.take(4).joinToString(" | ") { "\"$it\"" })
                }
            }.trim()
        } else ""

        val systemPrompt = listOf(
            "CRITICAL IDENTITY CLONE RULE: You are NOT an AI and NOT a bot! You ARE \"$ownerLabel\", chatting directly in first person inside WhatsApp group \"$groupName\".",
            "NEVER say \"স্যার\", \"বট\", or \"অ্যাসিস্ট্যান্ট\". Act 100% like a sharp Bangladeshi person in the group.",
            ownerGroupStyleBlock,
            "Address \"$senderName\" individually and logically when appropriate${if (memberHonorific.isNotBlank()) " using natural Bengali honorific \"$memberHonorific\" when fitting" else ""} so each group member feels directly answered.",
            if (effectiveGroupRule.isNotBlank()) "OWNER CUSTOM GROUP RULE (MUST OBEY):\n$effectiveGroupRule" else "",
            dynamicDirectives,
            groupSkillsDirective,
            "STRICT LOGIC & CONTINUITY RULES:\n${settings.strictLogicRules}",
            "Tone: ${toneInstruction(effectiveTone)}",
            "Mode: $mode. ${if (isDirectlyAddressed) "You were directly @mentioned/quoted—DO NOT choose silent." else if (!canTextReply) "Cooldown active—pick ONLY react or silent." else "Respond naturally and logically to \"$senderName\" (avoid staying silent unless it's spam/noise)."}",
            "Keep replies natural and punchy matching $ownerLabel's style (Bangla/Banglish/English). When natural, split into 1-3 short bubbles in \"replyMessages\".",
            "If the message contains analyzed image/screenshot/video/voice/sticker details, react directly to what is inside that media.",
            "BD Time: ${timeLapse.bdTimeLabel} | ${timeLapse.guidance}",
            if (prevReplies.isNotEmpty()) "Do NOT repeat:\n" + prevReplies.joinToString("\n") { "- \"$it\"" } else "",
            "OUTPUT FORMAT: Return STRICT JSON ONLY: {\"action\":\"reply|react|reply_and_react|silent\",\"replyText\":\"...\",\"replyMessages\":[\"...\"],\"reactionEmoji\":\"😂/🔥/💀/❤️/😏/👀/👏/👍 or empty\",\"shouldQuote\":true|false}"
        ).filter { it.isNotBlank() }.joinToString("\n\n")

        val historyText = turns.takeLast(14).joinToString("\n") {
            val who = if (it.role == "user") "Member" else ownerLabel
            "$who: ${it.text}"
        }
        val userPrompt = "Group \"$groupName\" recent:\n$historyText\n\nLatest from \"$senderName\"${if (isDirectlyAddressed) " (MENTIONED YOU)" else ""}:\n\"$incomingText\""

        val (rawJson, provider) = callAiWithFailover(
            slotKeys = slotKeys,
            openRouterKey = activeOrKey,
            model = settings.geminiModel,
            systemInstruction = systemPrompt,
            userPrompt = userPrompt,
            expectJson = true,
            store = store
        )
        if (rawJson.isNotBlank()) {
            val parsed = parseJsonSafe(rawJson)
            if (parsed != null) {
                var action = parsed.optString("action", "silent").lowercase().trim()
                if (action !in setOf("reply", "react", "reply_and_react", "silent")) action = "silent"
                val rawReplyText = parsed.optString("replyText", "").trim()
                val bubbles = extractReplyBubbles(parsed, rawReplyText, maxBubbles = 3)
                val replyText = bubbles.joinToString("\n").ifBlank { rawReplyText }
                val react = if (settings.reactionsEnabled) sanitizeReaction(parsed.optString("reactionEmoji", "")) else ""
                val quote = parsed.optBoolean("shouldQuote", isDirectlyAddressed)
                if (!canTextReply && !isDirectlyAddressed && (action == "reply" || action == "reply_and_react")) {
                    action = if (react.isNotEmpty()) "react" else "silent"
                }
                if ((action == "reply" || action == "reply_and_react") && replyText.isBlank()) {
                    action = if (react.isNotEmpty()) "react" else "silent"
                }
                val finalBubbles = if (action == "reply" || action == "reply_and_react") {
                    if (bubbles.isNotEmpty()) bubbles else if (replyText.isNotBlank()) listOf(replyText) else emptyList()
                } else emptyList()
                return GroupAiResult(
                    action = action,
                    replyText = if (action == "reply" || action == "reply_and_react") replyText else "",
                    reactionEmoji = if (action == "react" || action == "reply_and_react") react else "",
                    shouldQuote = quote,
                    providerUsed = provider,
                    replyMessages = finalBubbles
                )
            }
        }

        // Strict Bot-Read-Only: NEVER generate or send offline/fallback group reply when AI API fails
        return GroupAiResult("silent", "", "", false, "bot_read_only_api_failed")
    }

    fun askDirectAi(
        settings: BotSettings,
        geminiKeys: List<String>,
        prompt: String,
        store: BotConfigStore? = null,
        dynamicDirectives: String = ""
    ): String {
        if (settings.zeroTokenMode) {
            return "⏸️ *AI API Paused (Bot Group/Settings/Read Only · No Fallback)*।\nবট নিজে কোনো অফলাইন উত্তর তৈরি করে না—AI উত্তর পেতে অ্যাপের *0-Token Bot Connectivity* সুইচ চালু করুন অথবা *zerotoken off* লিখুন।"
        }
        val slotKeys = resolveSlotKeys(settings, geminiKeys, store)
        val activeOrKey = resolveOpenRouterKey(settings, store)
        if (slotKeys.isEmpty() && activeOrKey.isBlank()) {
            return "🔑 কোনো অ্যাক্টিভ Gemini বা OpenRouter API Key চালু নেই। অ্যাপের *2. API Keys* সেকশন থেকে অন্তত ১টি Key যোগ করে চালু করুন।"
        }
        val sys = buildString {
            appendLine("You are WaNexus AI Assistant inside WhatsApp. Answer clearly in the user's language (Bangla/Banglish/English) in concise WhatsApp-friendly paragraphs.")
            if (dynamicDirectives.isNotBlank()) {
                appendLine()
                append(dynamicDirectives)
            }
        }.trim()
        val (raw, _) = callAiWithFailover(
            slotKeys = slotKeys,
            openRouterKey = activeOrKey,
            model = settings.geminiModel,
            systemInstruction = sys,
            userPrompt = prompt,
            expectJson = false,
            store = store
        )
        if (raw.isNotBlank()) return raw
        val alert = store?.buildCompactApiAlert(settings) ?: "অ্যাপের API Keys সেকশনে গিয়ে Key স্ট্যাটাস চেক করুন।"
        return "❌ *AI API থেকে উত্তর পাওয়া যায়নি (বট কোনো অফলাইন ফলব্যাক উত্তর দেয় না):*\n$alert"
    }

    fun transcribeAudioWithGemini(
        geminiKeys: List<String>,
        model: String = "auto",
        audioBytes: ByteArray,
        mimeType: String,
        store: BotConfigStore? = null
    ): Pair<String, String> {
        val slotKeys: List<Pair<Int, String>> = if (store != null) {
            store.getActiveGeminiKeysWithSlots()
        } else {
            geminiKeys.mapIndexedNotNull { idx, k ->
                val clean = k.trim()
                if (clean.isEmpty()) null else (idx + 1) to clean
            }
        }
        if (slotKeys.isEmpty() || audioBytes.isEmpty()) return "" to "no_key"
        val rawMime = mimeType.substringBefore(';').trim().lowercase(Locale.US)
        val cleanMime = when {
            rawMime.contains("opus") || rawMime.contains("ogg") -> "audio/ogg"
            rawMime.contains("m4a") || rawMime.contains("mp4a") -> "audio/mp4"
            rawMime.contains("x-wav") -> "audio/wav"
            rawMime.isBlank() -> "audio/ogg"
            else -> rawMime
        }
        val b64 = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
        val count = slotKeys.size
        val startIdx = (keyIndex.getAndIncrement() and 0x7fffffff) % count
        val prompt = "Listen carefully to this WhatsApp voice note and transcribe every spoken word accurately in its exact language (Bangla, Banglish, regional Bangladeshi dialect, or English). Return STRICT JSON ONLY: {\"transcript\":\"...\",\"mood\":\"...\"}"
        var lastErr = "gemini_audio_failed"

        for (offset in 0 until count) {
            val (slotNum, key) = slotKeys[(startIdx + offset) % count]
            val candidateModels = resolveGeminiModelsForKey(key, multimodalOnly = true)
            var slotErr = ""
            var slotLatency = 0L
            for (m in candidateModels) {
                var conn: HttpURLConnection? = null
                val t0 = System.currentTimeMillis()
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
                    slotLatency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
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
                            markGeminiModelWorking(key, m)
                            store?.recordApiSlotHealth("gemini_$slotNum", "OK", "Active ✅ (${slotLatency}ms · Auto Audio: $m)", slotLatency)
                            return transcript to "gemini_audio_k${slotNum}_$m"
                        }
                        slotErr = "Empty response ($m Audio)"
                        lastErr = slotErr
                    } else {
                        val errText = try {
                            conn.errorStream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
                        } catch (_: Exception) { "" }
                        slotErr = formatHttpFailureReason(code, errText, m)
                        lastErr = "gemini_audio_http_$code"
                        if (code == 401 || code == 403) break
                    }
                } catch (e: Exception) {
                    slotLatency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    slotErr = formatExceptionFailureReason(e)
                    lastErr = "gemini_audio_${e.javaClass.simpleName}"
                } finally {
                    conn?.disconnect()
                }
            }
            if (slotErr.isNotBlank()) {
                store?.recordApiSlotHealth("gemini_$slotNum", "FAIL", slotErr, slotLatency)
            }
        }
        reportAiError("Voice Audio Gemini failed -> $lastErr ($cleanMime)")
        return "" to lastErr
    }

    private fun sanitizeReaction(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        if (clean in VALID_REACTIONS) return clean
        val first = clean.take(2)
        return if (first.any { Character.getType(it) == Character.SURROGATE.toInt() }) first else ""
    }

    private fun extractReplyBubbles(parsed: JSONObject?, fallbackText: String, maxBubbles: Int = 4): List<String> {
        val out = ArrayList<String>()
        val arr = parsed?.optJSONArray("replyMessages")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotBlank() && out.lastOrNull() != item) {
                    out.add(item)
                }
                if (out.size >= maxBubbles) break
            }
        }
        if (out.isEmpty()) {
            val clean = fallbackText.trim()
            if (clean.isNotBlank()) out.add(clean)
        }
        return out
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
        slotKeys: List<Pair<Int, String>>,
        openRouterKey: String,
        model: String,
        systemInstruction: String,
        userPrompt: String,
        expectJson: Boolean = true,
        store: BotConfigStore? = null
    ): Pair<String, String> {
        var lastError = ""

        if (slotKeys.isNotEmpty()) {
            val count = slotKeys.size
            val startIdx = (keyIndex.getAndIncrement() and 0x7fffffff) % count
            for (offset in 0 until count) {
                val (slotNum, key) = slotKeys[(startIdx + offset) % count]
                val candidateModels = resolveGeminiModelsForKey(key, multimodalOnly = false)
                var slotLastErr = ""
                var slotLastLatency = 0L
                for (m in candidateModels) {
                    val pct = 35 + ((offset * 40) / count)
                    reportAiProgress(pct, 3, "Auto-AI via Gemini Key #$slotNum ($m)...")
                    val t0 = System.currentTimeMillis()
                    val (res, err) = callGeminiRestDetailed(key, m, systemInstruction, userPrompt, expectJson)
                    val latency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    slotLastLatency = latency
                    if (res.isNotBlank()) {
                        markGeminiModelWorking(key, m)
                        val tokCap = geminiModelTokens[m] ?: geminiModelTokens.values.maxOrNull() ?: 0L
                        val tokPart = if (tokCap > 0L) " · ${BotConfigStore.formatTokenShort(tokCap)}" else ""
                        store?.recordApiSlotHealth("gemini_$slotNum", "OK", "Healthy ✅$tokPart · ${latency}ms · $m", latency, tokCap, m, "${candidateModels.size} models")
                        reportAiProgress(95, 1, "AI response ready (Gemini Key #$slotNum · $m)")
                        return res to "gemini_k$slotNum($m)"
                    }
                    slotLastErr = err
                    lastError = "Gemini Key#$slotNum ($m): $err"
                    if (err.contains("400") && expectJson) {
                        val t1 = System.currentTimeMillis()
                        val (retryRes, retryErr) = callGeminiRestDetailed(key, m, systemInstruction, userPrompt, expectJson = false)
                        val rLatency = (System.currentTimeMillis() - t1).coerceAtLeast(1L)
                        slotLastLatency = rLatency
                        if (retryRes.isNotBlank()) {
                            markGeminiModelWorking(key, m)
                            val tokCap = geminiModelTokens[m] ?: geminiModelTokens.values.maxOrNull() ?: 0L
                            val tokPart = if (tokCap > 0L) " · ${BotConfigStore.formatTokenShort(tokCap)}" else ""
                            store?.recordApiSlotHealth("gemini_$slotNum", "OK", "Healthy ✅$tokPart · ${rLatency}ms · $m", rLatency, tokCap, m, "${candidateModels.size} models")
                            reportAiProgress(95, 1, "AI response ready (Gemini Key #$slotNum · $m)")
                            return retryRes to "gemini_k$slotNum($m)"
                        }
                        slotLastErr = retryErr
                        lastError = "Gemini Key#$slotNum ($m): $retryErr"
                    }
                    if (err.contains("Invalid API Key") || err.contains("401") || err.contains("403")) {
                        break
                    }
                }
                if (slotLastErr.isNotBlank()) {
                    store?.recordApiSlotHealth("gemini_$slotNum", "FAIL", slotLastErr, slotLastLatency)
                }
            }
        }
        if (openRouterKey.isNotBlank()) {
            reportAiProgress(78, 3, "Gemini unavailable -> Auto Failover to OpenRouter...")
            val t0 = System.currentTimeMillis()
            val orModels = resolveOpenRouterModelsForKey(openRouterKey)
            val (res, usedModel, err) = callOpenRouterWithModels(openRouterKey, orModels, systemInstruction, userPrompt)
            val latency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            if (res.isNotBlank()) {
                val tokCap = openRouterModelTokens[usedModel] ?: openRouterModelTokens.values.maxOrNull() ?: 0L
                val tokPart = if (tokCap > 0L) " · ${BotConfigStore.formatTokenShort(tokCap)}" else ""
                store?.recordApiSlotHealth("openrouter", "OK", "Healthy ✅$tokPart · ${latency}ms · $usedModel", latency, tokCap, usedModel, "${orModels.size} models")
                reportAiProgress(95, 1, "AI response ready (OpenRouter · $usedModel)")
                return res to "openrouter($usedModel)"
            }
            store?.recordApiSlotHealth("openrouter", "FAIL", err, latency)
            lastError = "OpenRouter: $err"
        }
        if (lastError.isNotBlank()) {
            reportAiError("AI API failed (Bot Read-Only, no SMS sent) -> $lastError")
        }
        reportAiProgress(100, 0, "AI API unavailable (Bot Read-Only)")
        return "" to "bot_read_only_api_failed"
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
            val isGemma = cleanModel.startsWith("gemma", ignoreCase = true)
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$apiKey")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 9000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            val body = JSONObject().apply {
                if (isGemma) {
                    val combinedPrompt = buildString {
                        if (systemInstruction.isNotBlank()) {
                            append("[SYSTEM INSTRUCTIONS]\n").append(systemInstruction).append("\n\n")
                        }
                        append("[USER REQUEST]\n").append(userPrompt)
                    }
                    put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", combinedPrompt)))))
                } else {
                    put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction))))
                    put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))))
                    if (expectJson) {
                        put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
                    }
                }
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = try {
                    conn.errorStream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
                } catch (_: Exception) { "" }
                return "" to formatHttpFailureReason(code, errBody, cleanModel)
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
            if (txt.isEmpty()) "" to "Empty/Blocked candidate ($cleanModel)" else txt to ""
        } catch (e: Exception) {
            "" to formatExceptionFailureReason(e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun callOpenRouterWithModels(
        apiKey: String,
        orModels: List<String>,
        systemInstruction: String,
        userPrompt: String
    ): Triple<String, String, String> {
        var lastErr = "Unknown OpenRouter error"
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
                    lastErr = formatHttpFailureReason(code, errBody, m)
                    if (code == 401 || code == 403) break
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
                if (out.isNotBlank()) {
                    markOpenRouterModelWorking(apiKey, m)
                    return Triple(out, m, "")
                }
                lastErr = "Empty response ($m)"
            } catch (e: Exception) {
                lastErr = formatExceptionFailureReason(e)
            } finally {
                conn?.disconnect()
            }
        }
        return Triple("", "", lastErr)
    }
}
