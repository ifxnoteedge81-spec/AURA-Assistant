package com.personal.utility

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream

data class ImportSummaryResult(
    val success: Boolean,
    val sourceLabel: String,
    val filesScanned: Int,
    val skillsAdded: Int,
    val memoriesAdded: Int,
    val dictAdded: Int,
    val keysFound: Int,
    val skippedServerSecrets: Int,
    val skippedEntries: Int,
    val message: String
)

object SkillAndBackupImporter {

    private const val MAX_TEXT_ENTRY_BYTES = 1_500_000
    private const val MAX_ZIP_ENTRIES = 25_000
    private const val MAX_SKILLS_PER_IMPORT = 180

    private val SKIP_DIR_SEGMENTS = setOf(
        "node_modules", ".git", "dist", "build", ".gradle", "vendor",
        "__pycache__", ".venv", "venv", "target", ".next", ".nuxt",
        "coverage", ".idea", ".vscode", "libs", "obj"
    )

    private val BINARY_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "ico", "svg",
        "mp4", "mkv", "avi", "mov", "webm", "mp3", "wav", "ogg", "m4a", "aac", "flac",
        "apk", "aab", "aar", "jar", "so", "dll", "exe", "dylib", "class", "dex",
        "pdf", "woff", "woff2", "ttf", "otf", "eot", "zip", "tar", "gz", "7z", "rar",
        "db", "sqlite", "sqlite3", "bin", "dat", "lock"
    )

    private data class ImportAccumulator(
        val sourceType: String,
        val sourceLabel: String,
        val stripFirstSegment: Boolean,
        val subpathFilter: String,
        var filesScanned: Int = 0,
        var skillsAdded: Int = 0,
        var memoriesAdded: Int = 0,
        var dictAdded: Int = 0,
        var keysFound: Int = 0,
        var skippedServerSecrets: Int = 0,
        var skippedEntries: Int = 0,
        var fallbackReadmePath: String = "",
        var fallbackReadmeContent: String = "",
        var detectedEnvNames: MutableList<String> = mutableListOf()
    )

    fun importFromLocalUri(
        context: Context,
        uri: Uri,
        store: BotConfigStore,
        onProgress: ((percent: Int, etaSec: Int, detail: String) -> Unit)? = null
    ): ImportSummaryResult {
        val displayName = resolveDisplayName(context, uri)
        val lowerName = displayName.lowercase(Locale.US)
        val resolver = context.contentResolver
        val acc = ImportAccumulator(
            sourceType = if (lowerName.endsWith(".zip")) "local_zip" else "local_file",
            sourceLabel = displayName,
            stripFirstSegment = false,
            subpathFilter = ""
        )

        return try {
            onProgress?.invoke(8, 5, "Opening $displayName (streaming)...")
            resolver.openInputStream(uri)?.use { rawStream ->
                if (lowerName.endsWith(".zip")) {
                    streamZipEntries(rawStream, store, acc, onProgress)
                } else {
                    val bytes = readCappedBytes(rawStream, MAX_TEXT_ENTRY_BYTES)
                    if (bytes != null) {
                        val text = String(bytes, StandardCharsets.UTF_8)
                        acc.filesScanned = 1
                        processTextEntry(displayName, text, store, acc)
                    }
                }
            } ?: return ImportSummaryResult(
                false, displayName, 0, 0, 0, 0, 0, 0, 0,
                "Cannot open selected file."
            )
            finalizeImport(store, acc, onProgress)
        } catch (e: Exception) {
            onProgress?.invoke(0, 0, "Import error: ${e.message}")
            ImportSummaryResult(
                false, displayName, acc.filesScanned, acc.skillsAdded, acc.memoriesAdded,
                acc.dictAdded, acc.keysFound, acc.skippedServerSecrets, acc.skippedEntries,
                "Import error ($displayName): ${e.message}"
            )
        }
    }

    fun importApiEnvFromUri(
        context: Context,
        uri: Uri,
        store: BotConfigStore,
        onProgress: ((percent: Int, etaSec: Int, detail: String) -> Unit)? = null
    ): ImportSummaryResult {
        val displayName = resolveDisplayName(context, uri)
        val acc = ImportAccumulator(
            sourceType = "api_env_file",
            sourceLabel = displayName,
            stripFirstSegment = false,
            subpathFilter = ""
        )
        return try {
            onProgress?.invoke(15, 3, "Reading $displayName...")
            val bytes = context.contentResolver.openInputStream(uri)?.use {
                readCappedBytes(it, MAX_TEXT_ENTRY_BYTES)
            } ?: return ImportSummaryResult(
                false, displayName, 0, 0, 0, 0, 0, 0, 0,
                "ফাইলটি পড়া যায়নি ($displayName)।"
            )
            acc.filesScanned = 1
            val text = String(bytes, StandardCharsets.UTF_8).trim()
            if (text.isBlank()) {
                return ImportSummaryResult(
                    false, displayName, 1, 0, 0, 0, 0, 0, 0,
                    "সিলেক্ট করা ফাইলটি খালি ($displayName)।"
                )
            }
            if (text.startsWith("{")) {
                parseConfigOrEnvJson(text, store, acc)
            } else {
                parseEnvAndKeys(text, store, acc)
            }
            val msg = if (acc.keysFound > 0) {
                "✅ $displayName থেকে ${acc.keysFound}টি API Key/সেটিংস ইম্পোর্ট ও অটো-এনাবল হয়েছে (${acc.detectedEnvNames.distinct().joinToString(", ")})।"
            } else {
                "⚠️ $displayName ফাইলে কোনো নতুন বৈধ Gemini/OpenRouter Key পাওয়া যায়নি (আগে থেকেই একই Key থাকতে পারে)।"
            }
            onProgress?.invoke(100, 0, msg)
            ImportSummaryResult(
                success = acc.keysFound > 0,
                sourceLabel = displayName,
                filesScanned = 1,
                skillsAdded = 0,
                memoriesAdded = 0,
                dictAdded = 0,
                keysFound = acc.keysFound,
                skippedServerSecrets = acc.skippedServerSecrets,
                skippedEntries = 0,
                message = msg
            )
        } catch (e: Exception) {
            onProgress?.invoke(0, 0, ".env import error: ${e.message}")
            ImportSummaryResult(
                false, displayName, acc.filesScanned, 0, 0, 0, acc.keysFound,
                acc.skippedServerSecrets, 0, "ইম্পোর্ট এরর ($displayName): ${e.message}"
            )
        }
    }

    fun importFromUrlOrRepo(
        rawInput: String,
        store: BotConfigStore,
        onProgress: ((percent: Int, etaSec: Int, detail: String) -> Unit)? = null
    ): ImportSummaryResult {
        val input = rawInput.trim()
        if (input.isBlank()) {
            return ImportSummaryResult(false, "", 0, 0, 0, 0, 0, 0, 0, "Enter a GitHub repo (owner/repo or URL) or .zip URL first.")
        }

        // Direct ZIP URL
        if ((input.startsWith("http://", true) || input.startsWith("https://", true)) &&
            input.substringBefore('?').lowercase(Locale.US).endsWith(".zip") &&
            !input.contains("github.com/", true)
        ) {
            val acc = ImportAccumulator("direct_zip_url", input, stripFirstSegment = false, subpathFilter = "")
            var conn: HttpURLConnection? = null
            return try {
                onProgress?.invoke(10, 10, "Streaming ZIP from URL...")
                conn = openFollowingRedirects(input, 15_000, 90_000)
                if (conn.responseCode !in 200..299) {
                    return ImportSummaryResult(false, input, 0, 0, 0, 0, 0, 0, 0, "HTTP ${conn.responseCode} downloading ZIP.")
                }
                conn.inputStream.use { streamZipEntries(it, store, acc, onProgress) }
                finalizeImport(store, acc, onProgress)
            } catch (e: Exception) {
                onProgress?.invoke(0, 0, "URL import failed: ${e.message}")
                ImportSummaryResult(false, input, acc.filesScanned, acc.skillsAdded, acc.memoriesAdded, acc.dictAdded, acc.keysFound, acc.skippedServerSecrets, acc.skippedEntries, "URL import failed: ${e.message}")
            } finally {
                conn?.disconnect()
            }
        }

        val parsed = parseGitHubSpec(input)
            ?: return ImportSummaryResult(false, input, 0, 0, 0, 0, 0, 0, 0, "Invalid GitHub link/repo. Use e.g. https://github.com/owner/repo or owner/repo")

        val (owner, repo, explicitBranch, subpath) = parsed
        val sourceLabel = "$owner/$repo" + if (subpath.isNotBlank()) "/$subpath" else ""
        val acc = ImportAccumulator(
            sourceType = "github_repo",
            sourceLabel = sourceLabel,
            stripFirstSegment = true,
            subpathFilter = subpath
        )

        onProgress?.invoke(8, 12, "Connecting to GitHub ($owner/$repo)...")
        val candidateBranches = mutableListOf<String>()
        if (explicitBranch.isNotBlank()) {
            candidateBranches.add(explicitBranch)
        } else {
            val detectedDefault = fetchDefaultBranch(owner, repo)
            if (detectedDefault.isNotBlank()) candidateBranches.add(detectedDefault)
            candidateBranches.add("main")
            candidateBranches.add("master")
        }

        val urlsToTry = mutableListOf<String>()
        for (br in candidateBranches.distinct()) {
            urlsToTry.add("https://codeload.github.com/$owner/$repo/zip/refs/heads/$br")
            urlsToTry.add("https://api.github.com/repos/$owner/$repo/zipball/$br")
        }
        if (input.contains("/archive/", true) && input.startsWith("https://", true)) {
            urlsToTry.add(0, input)
        }

        var lastErr = "Repository archive not reachable"
        for (zipUrl in urlsToTry.distinct()) {
            var conn: HttpURLConnection? = null
            try {
                onProgress?.invoke(15, 10, "Streaming $owner/$repo archive (0-token)...")
                conn = openFollowingRedirects(zipUrl, 12_000, 90_000)
                val code = conn.responseCode
                if (code !in 200..299) {
                    lastErr = "HTTP $code from GitHub"
                    continue
                }
                conn.inputStream.use { streamZipEntries(it, store, acc, onProgress) }
                val cur = store.loadSettings()
                if (cur.skillRepoUrl != input) {
                    store.saveSettings(cur.copy(skillRepoUrl = input))
                }
                return finalizeImport(store, acc, onProgress)
            } catch (e: Exception) {
                lastErr = e.message ?: "Network error"
            } finally {
                conn?.disconnect()
            }
        }

        onProgress?.invoke(0, 0, "GitHub import failed: $lastErr")
        return ImportSummaryResult(false, sourceLabel, acc.filesScanned, 0, 0, 0, 0, 0, 0, "GitHub import failed: $lastErr")
    }

    private fun streamZipEntries(
        rawStream: InputStream,
        store: BotConfigStore,
        acc: ImportAccumulator,
        onProgress: ((percent: Int, etaSec: Int, detail: String) -> Unit)?
    ) {
        val bis = BufferedInputStream(rawStream, 64 * 1024)
        ZipInputStream(bis).use { zis ->
            var lastUiEmit = 0L
            while (acc.filesScanned + acc.skippedEntries < MAX_ZIP_ENTRIES) {
                val entry = zis.nextEntry ?: break
                try {
                    if (entry.isDirectory) continue
                    val normPath = normalizeZipPath(entry.name, acc.stripFirstSegment)
                    if (normPath.isBlank()) {
                        acc.skippedEntries++
                        continue
                    }
                    if (acc.subpathFilter.isNotBlank() &&
                        !normPath.equals(acc.subpathFilter, true) &&
                        !normPath.startsWith(acc.subpathFilter + "/", true)
                    ) {
                        acc.skippedEntries++
                        continue
                    }
                    if (!shouldInspectEntry(normPath, entry.size)) {
                        acc.skippedEntries++
                        continue
                    }

                    val bytes = readCappedBytes(zis, MAX_TEXT_ENTRY_BYTES)
                    if (bytes == null) {
                        acc.skippedEntries++
                        continue
                    }
                    acc.filesScanned++
                    val content = String(bytes, StandardCharsets.UTF_8)
                    processTextEntry(normPath, content, store, acc)

                    val now = System.currentTimeMillis()
                    if (now - lastUiEmit >= 140L) {
                        lastUiEmit = now
                        val pct = (20 + (acc.filesScanned.coerceAtMost(70))).coerceIn(20, 90)
                        onProgress?.invoke(
                            pct,
                            2,
                            "Streaming: ${acc.filesScanned} files · Skills: ${acc.skillsAdded} · Keys: ${acc.keysFound}"
                        )
                    }
                } finally {
                    try {
                        zis.closeEntry()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun normalizeZipPath(rawName: String, stripFirstSegment: Boolean): String {
        val cleaned = rawName.replace('\\', '/').trim().trimStart('/')
        if (cleaned.isEmpty() || cleaned.contains("..")) return ""
        return if (stripFirstSegment) {
            val slash = cleaned.indexOf('/')
            if (slash > 0 && slash + 1 < cleaned.length) cleaned.substring(slash + 1) else cleaned
        } else {
            cleaned
        }
    }

    private fun shouldInspectEntry(path: String, declaredSize: Long): Boolean {
        if (declaredSize > MAX_TEXT_ENTRY_BYTES * 2L) {
            // Skip >3MB text files (e.g. minified bundles or huge dumps) early
            return false
        }
        val segments = path.split('/').filter { it.isNotBlank() }
        for (i in 0 until (segments.size - 1)) {
            if (segments[i].lowercase(Locale.US) in SKIP_DIR_SEGMENTS) return false
        }
        val fileName = segments.lastOrNull()?.lowercase(Locale.US).orEmpty()
        if (fileName.isEmpty()) return false
        if (fileName == ".env" || fileName.startsWith(".env.") || fileName.endsWith(".env")) return true
        val ext = fileName.substringAfterLast('.', "")
        if (ext in BINARY_EXTENSIONS) return false

        // Relevant text formats for configs, backups, chats, and skills
        if (ext in setOf("md", "mdx", "txt", "json", "yaml", "yml", "toml", "prompt", "env", "conf", "ini")) {
            return true
        }
        if (fileName in setOf(".cursorrules", "agents", "claude", "skill", "readme")) {
            return true
        }
        return false
    }

    private fun readCappedBytes(stream: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream(8192)
        val buf = ByteArray(16384)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n == -1) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun processTextEntry(
        path: String,
        content: String,
        store: BotConfigStore,
        acc: ImportAccumulator
    ) {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return
        val lowerPath = path.lowercase(Locale.US)
        val fileName = lowerPath.substringAfterLast('/')

        // 1. .env / environment variable files
        if (fileName == ".env" || fileName.startsWith(".env.") || fileName.endsWith(".env") ||
            fileName == "env.txt" || fileName == "secrets.txt" || fileName == "keys.txt" ||
            fileName == "render.yaml" || fileName == "render.yml"
        ) {
            parseEnvAndKeys(trimmed, store, acc)
            return
        }

        // 2. JSON files: env/config, memories, dictionary, or skill JSON
        if (fileName.endsWith(".json")) {
            if (fileName.contains("memor") || fileName.contains("archive") || fileName.contains("history")) {
                parseMemoriesJson(trimmed, store, acc)
                return
            }
            if (fileName.contains("dict") || fileName.contains("dialect")) {
                parseDictionaryJson(trimmed, store, acc)
                return
            }
            if (fileName.contains("bot-config") || fileName == "config.json" || fileName.contains("env")) {
                parseConfigOrEnvJson(trimmed, store, acc)
                return
            }
            if (fileName.contains("skill") || lowerPath.contains("/skills/") || lowerPath.startsWith("skills/")) {
                parseJsonSkill(path, trimmed, store, acc)
                return
            }
            // Sniff generic JSON keys if small
            if (trimmed.startsWith("{")) {
                try {
                    val obj = JSONObject(trimmed)
                    when {
                        obj.has("conversations") -> parseMemoriesJson(trimmed, store, acc)
                        obj.has("entries") && trimmed.contains("district") -> parseDictionaryJson(trimmed, store, acc)
                        obj.has("GEMINI_API_KEY") || obj.has("geminiKeysRaw") || obj.has("openRouterKey") -> parseConfigOrEnvJson(trimmed, store, acc)
                        obj.has("instructions") || obj.has("prompt") || obj.has("skillName") -> parseJsonSkill(path, trimmed, store, acc)
                    }
                } catch (_: Exception) {
                }
            }
            return
        }

        // 3. WhatsApp exported chat (.txt)
        if (fileName.endsWith(".txt") && looksLikeWhatsAppExportTxt(trimmed)) {
            parseWhatsAppChatTxt(path, trimmed, store, acc)
            return
        }

        // 4. Skill / Agent / Prompt Markdown & Rules files (0 AI tokens)
        if (acc.skillsAdded >= MAX_SKILLS_PER_IMPORT) return

        val isExplicitSkill = fileName == "skill.md" ||
            fileName.endsWith(".skill.md") ||
            fileName == "agents.md" ||
            fileName == "claude.md" ||
            fileName == ".cursorrules" ||
            fileName == "system_prompt.md" ||
            lowerPath.contains("/skills/") ||
            lowerPath.startsWith("skills/") ||
            lowerPath.contains("/prompts/") ||
            lowerPath.startsWith("prompts/") ||
            lowerPath.contains("/rules/") ||
            lowerPath.startsWith("rules/") ||
            fileName.endsWith(".prompt")

        if (isExplicitSkill) {
            absorbMarkdownSkill(path, trimmed, store, acc)
        } else if (fileName == "readme.md" && acc.fallbackReadmeContent.isBlank()) {
            acc.fallbackReadmePath = path
            acc.fallbackReadmeContent = trimmed.take(4500)
        } else if (fileName.endsWith(".md") && lowerPath.contains("skill")) {
            absorbMarkdownSkill(path, trimmed, store, acc)
        }
    }

    private fun stripInlineEnvComment(rawValue: String): String {
        val v = rawValue.trim()
        if (v.isEmpty()) return ""
        if (v.startsWith("\"") || v.startsWith("'")) {
            val quote = v[0]
            val endQuote = v.indexOf(quote, startIndex = 1)
            if (endQuote > 0) {
                return v.substring(1, endQuote).trim()
            }
            return v.trim(quote).trim()
        }
        val hashIdx = v.indexOf(" #")
        val cleaned = if (hashIdx >= 0) v.substring(0, hashIdx) else v
        return cleaned.trim()
    }

    private fun parseEnvAndKeys(text: String, store: BotConfigStore, acc: ImportAccumulator) {
        val envMap = LinkedHashMap<String, String>()
        val bareGeminiKeys = LinkedHashSet<String>()
        val bareOpenRouterKeys = LinkedHashSet<String>()
        val geminiBareRegex = Regex("""AIza[0-9A-Za-z_-]{25,}""")
        val orBareRegex = Regex("""sk-or-v1-[0-9A-Za-z_-]{20,}""")

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val clean = line.removePrefix("export ").trim()
            val eq = clean.indexOf('=')
            val colon = clean.indexOf(':')
            val sep = when {
                eq > 0 -> eq
                colon > 0 && clean.substring(0, colon).trim().matches(Regex("""[A-Za-z0-9_]{3,}""")) -> colon
                else -> -1
            }
            if (sep > 0) {
                val key = clean.substring(0, sep).trim().trim('"', '\'').uppercase(Locale.US)
                val value = stripInlineEnvComment(clean.substring(sep + 1))
                if (key.isNotBlank() && value.isNotBlank()) {
                    envMap[key] = value
                }
            } else {
                geminiBareRegex.findAll(clean).forEach { bareGeminiKeys.add(it.value) }
                orBareRegex.findAll(clean).forEach { bareOpenRouterKeys.add(it.value) }
            }
        }
        if (bareGeminiKeys.isNotEmpty()) {
            val existingMulti = envMap["GEMINI_API_KEYS"].orEmpty()
            val combined = (listOf(existingMulti).filter { it.isNotBlank() } + bareGeminiKeys).joinToString(",")
            envMap["GEMINI_API_KEYS"] = combined
        }
        if (bareOpenRouterKeys.isNotEmpty() && !envMap.containsKey("OPENROUTER_API_KEY")) {
            envMap["OPENROUTER_API_KEY"] = bareOpenRouterKeys.first()
        }
        applyEnvMapToStore(envMap, store, acc)
    }

    private fun applyEnvMapToStore(env: Map<String, String>, store: BotConfigStore, acc: ImportAccumulator) {
        if (env.isEmpty()) return
        var s = store.loadSettings()
        val importedGemini = mutableListOf<String>()
        val existingGemini = listOf(s.geminiKey1, s.geminiKey2, s.geminiKey3, s.geminiKey4)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        fun addGeminiKey(raw: String?) {
            val clean = raw?.trim().orEmpty()
            if (clean.length < 12 || clean.startsWith("your_", true)) return
            if (clean !in importedGemini) {
                importedGemini.add(clean)
                acc.keysFound++
                acc.detectedEnvNames.add("GEMINI")
            }
        }

        for ((k, v) in env) {
            when {
                k in setOf("DATABASE_URL", "POSTGRES_URL", "PGURL", "FIREBASE_SERVICE_ACCOUNT", "FIREBASE_SERVICE_ACCOUNT_JSON", "JWT_SECRET", "ADMIN_PASSWORD", "SESSION_SECRET", "BOT_SYNC_SECRET") -> {
                    acc.skippedServerSecrets++
                }
                k == "GEMINI_API_KEYS" -> {
                    v.split(',', ';', '\n').forEach { addGeminiKey(it) }
                }
                k == "GEMINI_API_KEY" || k == "GOOGLE_API_KEY" || k.startsWith("GEMINI_API_KEY_") -> {
                    addGeminiKey(v)
                }
                k == "OPENROUTER_API_KEY" && v.length >= 10 && !v.startsWith("your_", true) -> {
                    s = s.copy(openRouterKey = v, openRouterEnabled = true)
                    store.clearApiSlotHealth("openrouter")
                    acc.keysFound++
                    acc.detectedEnvNames.add("OPENROUTER")
                }
                k == "GEMINI_MODEL" && v.isNotBlank() -> {
                    s = s.copy(geminiModel = "auto")
                }
                k == "OWNER_NAME" && v.isNotBlank() -> {
                    s = s.copy(ownerName = v)
                }
                k == "OWNER_BIO" && v.isNotBlank() -> {
                    s = s.copy(ownerBio = v)
                }
                k in setOf("WHISPER_API_URL", "WHISPER_URL", "STT_API_URL") && v.startsWith("http", true) -> {
                    s = s.copy(customSttUrl = v)
                    acc.keysFound++
                    acc.detectedEnvNames.add("STT_URL")
                }
                k in setOf("STT_API_KEY", "WHISPER_API_KEY") && v.isNotBlank() -> {
                    s = s.copy(customSttApiKey = v)
                    acc.keysFound++
                }
                k in setOf("VOICE_CLONE_API_URL", "TTS_API_URL", "XTTS_API_URL") && v.startsWith("http", true) -> {
                    s = s.copy(voiceCloneApiUrl = v)
                    acc.keysFound++
                    acc.detectedEnvNames.add("VOICE_URL")
                }
                k in setOf("VOICE_CLONE_API_KEY", "ELEVENLABS_API_KEY", "TTS_API_KEY") && v.isNotBlank() -> {
                    s = s.copy(voiceCloneApiKey = v)
                    acc.keysFound++
                    acc.detectedEnvNames.add("VOICE_KEY")
                }
                k in setOf("VOICE_CLONE_VOICE_ID", "ELEVENLABS_VOICE_ID") && v.isNotBlank() -> {
                    s = s.copy(voiceCloneVoiceId = v)
                    acc.keysFound++
                }
            }
        }

        if (importedGemini.isNotEmpty()) {
            val merged = LinkedHashSet<String>()
            merged.addAll(importedGemini)
            merged.addAll(existingGemini)
            val finalPool = merged.toList()
            val nk1 = finalPool.getOrElse(0) { "" }
            val nk2 = finalPool.getOrElse(1) { "" }
            val nk3 = finalPool.getOrElse(2) { "" }
            val nk4 = finalPool.getOrElse(3) { "" }
            if (nk1 != s.geminiKey1) store.clearApiSlotHealth("gemini_1")
            if (nk2 != s.geminiKey2) store.clearApiSlotHealth("gemini_2")
            if (nk3 != s.geminiKey3) store.clearApiSlotHealth("gemini_3")
            if (nk4 != s.geminiKey4) store.clearApiSlotHealth("gemini_4")
            s = s.copy(
                geminiKey1 = nk1,
                geminiKey2 = nk2,
                geminiKey3 = nk3,
                geminiKey4 = nk4,
                geminiKey1Enabled = if (nk1.isNotBlank()) true else s.geminiKey1Enabled,
                geminiKey2Enabled = if (nk2.isNotBlank()) true else s.geminiKey2Enabled,
                geminiKey3Enabled = if (nk3.isNotBlank()) true else s.geminiKey3Enabled,
                geminiKey4Enabled = if (nk4.isNotBlank()) true else s.geminiKey4Enabled
            )
        }
        store.saveSettings(s)
    }

    private fun parseConfigOrEnvJson(text: String, store: BotConfigStore, acc: ImportAccumulator) {
        val obj = try { JSONObject(text) } catch (_: Exception) { return }
        val env = LinkedHashMap<String, String>()
        val iter = obj.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            val v = obj.opt(k)
            if (v is String && v.isNotBlank()) {
                env[k.uppercase(Locale.US)] = v
            }
        }
        applyEnvMapToStore(env, store, acc)

        var s = store.loadSettings()
        if (obj.has("ownerName")) s = s.copy(ownerName = obj.optString("ownerName", s.ownerName).ifBlank { s.ownerName })
        if (obj.has("ownerBio")) s = s.copy(ownerBio = obj.optString("ownerBio", s.ownerBio).ifBlank { s.ownerBio })
        if (obj.has("ownerBoundaries")) s = s.copy(ownerBoundaries = obj.optString("ownerBoundaries", s.ownerBoundaries).ifBlank { s.ownerBoundaries })
        if (obj.has("strictLogicRules")) s = s.copy(strictLogicRules = obj.optString("strictLogicRules", s.strictLogicRules).ifBlank { s.strictLogicRules })
        if (obj.has("assistantTone")) s = s.copy(assistantTone = obj.optString("assistantTone", s.assistantTone).ifBlank { s.assistantTone })
        if (obj.has("groupCustomRule")) s = s.copy(groupCustomRule = obj.optString("groupCustomRule", s.groupCustomRule).ifBlank { s.groupCustomRule })
        if (obj.has("dailyLimit")) s = s.copy(dailyLimit = obj.optInt("dailyLimit", s.dailyLimit).coerceIn(5, 2000))
        if (obj.has("dmCooldownSec")) s = s.copy(dmCooldownSec = obj.optInt("dmCooldownSec", s.dmCooldownSec).coerceIn(0, 120))
        if (obj.has("groupCooldownSec")) s = s.copy(groupCooldownSec = obj.optInt("groupCooldownSec", s.groupCooldownSec).coerceIn(1, 300))
        store.saveSettings(s)
    }

    private fun parseMemoriesJson(text: String, store: BotConfigStore, acc: ImportAccumulator) {
        try {
            val root = JSONObject(text)
            val convs = root.optJSONObject("conversations") ?: root.optJSONObject("chats")
            if (convs != null) {
                val keys = convs.keys()
                while (keys.hasNext()) {
                    val chatJid = keys.next()
                    val arr = convs.optJSONArray(chatJid) ?: continue
                    for (i in 0 until arr.length()) {
                        val turn = arr.optJSONObject(i) ?: continue
                        val role = turn.optString("role", "user")
                        val body = turn.optString("text", turn.optString("message", ""))
                        val ts = turn.optLong("timestamp", turn.optLong("timestampMs", System.currentTimeMillis()))
                        if (body.isNotBlank()) {
                            store.appendTurn(chatJid, role, body)
                            if (ts > 0L && chatJid.endsWith("@s.whatsapp.net")) {
                                store.recordKnownContact(chatJid, chatJid.substringBefore('@'), "")
                            }
                            acc.memoriesAdded++
                        }
                    }
                }
            }
            val arrRoot = root.optJSONArray("messages") ?: root.optJSONArray("turns")
            if (arrRoot != null) {
                for (i in 0 until arrRoot.length()) {
                    val item = arrRoot.optJSONObject(i) ?: continue
                    val chatJid = item.optString("chatJid", item.optString("jid", ""))
                    val role = item.optString("role", "user")
                    val body = item.optString("text", "")
                    if (chatJid.isNotBlank() && body.isNotBlank()) {
                        store.appendTurn(chatJid, role, body)
                        acc.memoriesAdded++
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun parseDictionaryJson(text: String, store: BotConfigStore, acc: ImportAccumulator) {
        try {
            val arr = if (text.startsWith("[")) {
                JSONArray(text)
            } else {
                val root = JSONObject(text)
                root.optJSONArray("entries") ?: root.optJSONArray("dictionary") ?: JSONArray()
            }
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val term = o.optString("term", "").trim()
                val meaning = o.optString("meaning", term).trim()
                val district = o.optString("district", "All Districts").trim()
                val lang = o.optString("language", "bn_dialect").trim()
                val hint = o.optString("replyHint", o.optString("reply_hint", "")).trim()
                if (term.isNotBlank() && store.addDialectEntry(term, meaning, district, lang, hint)) {
                    acc.dictAdded++
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun looksLikeWhatsAppExportTxt(sample: String): Boolean {
        val firstLines = sample.lineSequence().take(5).joinToString("\n")
        return Regex("""^\d{1,2}/\d{1,2}/\d{2,4},\s+\d{1,2}:\d{2}(?:\s*[APap][Mm])?\s*-\s*[^:]+:\s*.+""", RegexOption.MULTILINE)
            .containsMatchIn(firstLines)
    }

    private fun parseWhatsAppChatTxt(path: String, text: String, store: BotConfigStore, acc: ImportAccumulator) {
        val baseLabel = path.substringAfterLast('/').substringBeforeLast('.').replace(Regex("""[^A-Za-z0-9]"""), "_").take(24)
        val chatJid = "imported_${baseLabel.ifBlank { "chat" }}@s.whatsapp.net"
        val lineRegex = Regex("""^\d{1,2}/\d{1,2}/\d{2,4},\s+\d{1,2}:\d{2}(?:\s*[APap][Mm])?\s*-\s*([^:]{1,50}):\s*(.+)$""")
        var count = 0
        for (raw in text.lineSequence()) {
            if (count >= 1200) break
            val m = lineRegex.find(raw.trim()) ?: continue
            val sender = m.groupValues[1].trim()
            val msg = m.groupValues[2].trim()
            if (msg.isBlank() || msg.equals("<Media omitted>", true)) continue
            store.appendTurn(chatJid, "user", "$sender: $msg")
            acc.memoriesAdded++
            count++
        }
    }

    private fun parseJsonSkill(path: String, text: String, store: BotConfigStore, acc: ImportAccumulator) {
        if (acc.skillsAdded >= MAX_SKILLS_PER_IMPORT) return
        try {
            if (text.startsWith("[")) {
                val arr = JSONArray(text)
                for (i in 0 until arr.length()) {
                    if (acc.skillsAdded >= MAX_SKILLS_PER_IMPORT) break
                    val o = arr.optJSONObject(i) ?: continue
                    saveSkillFromJsonObj("$path#$i", o, store, acc)
                }
            } else {
                val o = JSONObject(text)
                if (o.has("skills")) {
                    val arr = o.optJSONArray("skills")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            if (acc.skillsAdded >= MAX_SKILLS_PER_IMPORT) break
                            val item = arr.optJSONObject(i) ?: continue
                            saveSkillFromJsonObj("$path#$i", item, store, acc)
                        }
                        return
                    }
                }
                saveSkillFromJsonObj(path, o, store, acc)
            }
        } catch (_: Exception) {
        }
    }

    private fun saveSkillFromJsonObj(path: String, o: JSONObject, store: BotConfigStore, acc: ImportAccumulator) {
        val name = o.optString("name", o.optString("title", o.optString("skillName", path.substringAfterLast('/').substringBeforeLast('.')))).trim()
        val desc = o.optString("description", "").trim()
        val body = o.optString("content", o.optString("instructions", o.optString("prompt", o.optString("rules", "")))).trim()
        if (body.isBlank()) return
        val triggers = o.optString("triggers", o.optString("triggerKeywords", o.optString("tags", ""))).trim()
        val cat = detectSkillCategory(name, desc, triggers, body)
        val rec = SkillRecord(
            skillKey = buildSkillKey(acc.sourceLabel, path),
            sourceLabel = acc.sourceLabel,
            skillName = name.take(120),
            description = desc.take(350),
            triggerKeywords = enrichTriggerKeywords(name, desc, triggers, cat),
            content = body.take(4500),
            category = cat,
            enabled = true,
            updatedAtMs = System.currentTimeMillis()
        )
        if (store.upsertSkill(rec)) acc.skillsAdded++
    }

    private fun absorbMarkdownSkill(path: String, raw: String, store: BotConfigStore, acc: ImportAccumulator) {
        var body = raw
        var fmName = ""
        var fmDesc = ""
        var fmTags = ""

        // Parse optional YAML frontmatter --- ... --- (0 AI tokens)
        if (raw.startsWith("---")) {
            val endIdx = raw.indexOf("\n---", startIndex = 3)
            if (endIdx > 3) {
                val fm = raw.substring(3, endIdx)
                body = raw.substring(endIdx + 4).trim()
                for (line in fm.lineSequence()) {
                    val idx = line.indexOf(':')
                    if (idx <= 0) continue
                    val k = line.substring(0, idx).trim().lowercase(Locale.US)
                    val v = line.substring(idx + 1).trim().trim('"', '\'', '[', ']')
                    when (k) {
                        "name", "title" -> fmName = v
                        "description", "summary" -> fmDesc = v
                        "tags", "triggers", "keywords", "trigger" -> fmTags = v
                    }
                }
            }
        }

        val heading = Regex("""^#{1,3}\s+(.+)$""", RegexOption.MULTILINE).find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val parentFolder = path.substringBeforeLast('/', "").substringAfterLast('/').takeIf {
            it.isNotBlank() && !it.equals("skills", true)
        }.orEmpty()
        val fallbackName = parentFolder.ifBlank { path.substringAfterLast('/').substringBeforeLast('.') }
        val finalName = fmName.ifBlank { heading.ifBlank { fallbackName } }.take(120)
        val cleanBody = body.replace(Regex("""\n{3,}"""), "\n\n").trim()
        if (cleanBody.length < 15) return

        val category = detectSkillCategory(finalName, fmDesc, fmTags, cleanBody)
        val triggers = enrichTriggerKeywords(finalName, fmDesc, fmTags, category)

        val rec = SkillRecord(
            skillKey = buildSkillKey(acc.sourceLabel, path),
            sourceLabel = acc.sourceLabel,
            skillName = finalName,
            description = fmDesc.ifBlank { cleanBody.lineSequence().firstOrNull { !it.startsWith("#") && it.isNotBlank() }.orEmpty() }.take(350),
            triggerKeywords = triggers,
            content = cleanBody.take(4500),
            category = category,
            enabled = true,
            updatedAtMs = System.currentTimeMillis()
        )
        if (store.upsertSkill(rec)) acc.skillsAdded++
    }

    private fun buildSkillKey(sourceLabel: String, path: String): String {
        val raw = "${sourceLabel.lowercase(Locale.US)}::${path.lowercase(Locale.US)}"
        return raw.replace(Regex("""[^a-z0-9:._/-]"""), "_").take(175)
    }

    private fun detectSkillCategory(name: String, desc: String, tags: String, body: String): String {
        val sample = "$name $desc $tags ${body.take(400)}".lowercase(Locale.US)
        return when {
            Regex("""(?:voice|audio|stt|tts|speech|whisper|ptt|ভয়েস|ভয়েস)""").containsMatchIn(sample) -> "voice"
            Regex("""(?:dialect|bangla|bengali|slang|আঞ্চলিক|বাংলা)""").containsMatchIn(sample) -> "dialect"
            Regex("""(?:flirt|romance|romantic|love|ফ্লার্ট)""").containsMatchIn(sample) -> "flirt"
            Regex("""(?:business|sales|client|office|official|support|crm|ক্লায়েন্ট|অফিস)""").containsMatchIn(sample) -> "official"
            Regex("""(?:debate|logic|argue|reason|যুক্তি)""").containsMatchIn(sample) -> "debate_logic"
            Regex("""(?:moderation|antilink|anti-link|admin|spam|group)""").containsMatchIn(sample) -> "moderation"
            else -> "chat"
        }
    }

    private fun enrichTriggerKeywords(name: String, desc: String, existing: String, category: String): String {
        val words = LinkedHashSet<String>()
        existing.split(',', '|', ';', ' ').map { it.trim().lowercase(Locale.US) }.filter { it.length >= 2 }.forEach { words.add(it) }
        "$name $desc".lowercase(Locale.US)
            .split(Regex("""[\s,._/\\\-:;()\[\]{}'"]+"""))
            .filter { it.length >= 3 }
            .take(16)
            .forEach { words.add(it) }
        words.add(category)
        return words.joinToString(",").take(580)
    }

    private fun finalizeImport(
        store: BotConfigStore,
        acc: ImportAccumulator,
        onProgress: ((percent: Int, etaSec: Int, detail: String) -> Unit)?
    ): ImportSummaryResult {
        if (acc.skillsAdded == 0 && acc.fallbackReadmeContent.isNotBlank() && acc.fallbackReadmePath.isNotBlank()) {
            absorbMarkdownSkill(acc.fallbackReadmePath, acc.fallbackReadmeContent, store, acc)
        }

        val summaryText = buildString {
            append("Imported ${acc.sourceLabel}: ")
            append("${acc.skillsAdded} skill(s), ${acc.keysFound} API key(s), ")
            append("${acc.memoriesAdded} chat turn(s), ${acc.dictAdded} dialect entry(s) ")
            append("(scanned ${acc.filesScanned} file(s), skipped ${acc.skippedEntries} binary/junk).")
            if (acc.skippedServerSecrets > 0) {
                append(" Skipped ${acc.skippedServerSecrets} server-only DB secret(s) safely.")
            }
        }

        store.recordImportHistory(
            ImportHistoryRecord(
                id = 0L,
                sourceType = acc.sourceType,
                sourceLabel = acc.sourceLabel,
                skillsAdded = acc.skillsAdded,
                memoriesAdded = acc.memoriesAdded,
                dictAdded = acc.dictAdded,
                keysFound = acc.keysFound,
                filesScanned = acc.filesScanned,
                summary = summaryText,
                importedAtMs = System.currentTimeMillis()
            )
        )
        onProgress?.invoke(100, 0, "Import complete: ${acc.skillsAdded} skills, ${acc.keysFound} keys, ${acc.memoriesAdded} chats")
        return ImportSummaryResult(
            success = true,
            sourceLabel = acc.sourceLabel,
            filesScanned = acc.filesScanned,
            skillsAdded = acc.skillsAdded,
            memoriesAdded = acc.memoriesAdded,
            dictAdded = acc.dictAdded,
            keysFound = acc.keysFound,
            skippedServerSecrets = acc.skippedServerSecrets,
            skippedEntries = acc.skippedEntries,
            message = summaryText
        )
    }

    private data class GitHubSpec(
        val owner: String,
        val repo: String,
        val branch: String,
        val subpath: String
    )

    private fun parseGitHubSpec(raw: String): GitHubSpec? {
        var clean = raw.trim().removeSuffix(".git").trim('/')
        if (clean.contains("github.com/", ignoreCase = true)) {
            clean = clean.substringAfter("github.com/", "").trim('/')
        }
        val segs = clean.split('/').filter { it.isNotBlank() }
        if (segs.size < 2) return null
        var owner = segs[0]
        var repo = segs[1]
        var branch = ""
        var subpath = ""
        if (repo.contains('@')) {
            branch = repo.substringAfter('@')
            repo = repo.substringBefore('@')
        }
        if (segs.size >= 4 && (segs[2] == "tree" || segs[2] == "blob")) {
            branch = segs[3]
            if (segs.size > 4) {
                subpath = segs.drop(4).joinToString("/")
            }
        }
        if (owner.isBlank() || repo.isBlank()) return null
        return GitHubSpec(owner, repo, branch, subpath)
    }

    private fun fetchDefaultBranch(owner: String, repo: String): String {
        var conn: HttpURLConnection? = null
        return try {
            conn = openFollowingRedirects("https://api.github.com/repos/$owner/$repo", 6000, 8000)
            if (conn.responseCode !in 200..299) return ""
            val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            JSONObject(body).optString("default_branch", "").trim()
        } catch (_: Exception) {
            ""
        } finally {
            conn?.disconnect()
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val n = c.getString(idx)
                        if (!n.isNullOrBlank()) return n
                    }
                }
            }
        } catch (_: Exception) {
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "backup.zip" } ?: "backup.zip"
    }

    private fun openFollowingRedirects(startUrl: String, connectMs: Int, readMs: Int): HttpURLConnection {
        var cur = startUrl
        repeat(6) {
            val conn = (URL(cur).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectMs
                readTimeout = readMs
                setRequestProperty("User-Agent", "WaNexus-Skill-Streamer")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw java.io.IOException("Empty redirect")
                cur = URL(URL(cur), loc).toString()
            } else {
                return conn
            }
        }
        throw java.io.IOException("Too many redirects")
    }
}
