package com.personal.utility

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import kotlin.math.max

data class MediaAnalysisResult(
    val summaryTag: String,
    val visualClass: String,
    val spokenTranscript: String,
    val visionNote: String,
    val effectivePromptText: String,
    val matchedSkills: List<SkillRecord>,
    val method: String,
    val beautyScore: Int = 70,
    val moodTag: String = "natural"
)

private data class BitmapVisualMetrics(
    val width: Int,
    val height: Int,
    val visualClass: String,
    val toneDesc: String,
    val summaryDesc: String
)

object MediaAnalyzerEngine {

    private const val MAX_GEMINI_VISION_BYTES = 4 * 1024 * 1024

    fun analyzeIncomingMedia(
        context: Context,
        store: BotConfigStore,
        settings: BotSettings,
        geminiKeys: List<String>,
        mediaKind: String,
        mediaPath: String,
        mediaMime: String,
        mediaWidth: Int,
        mediaHeight: Int,
        mediaDurationSec: Int,
        fileName: String,
        caption: String,
        senderName: String,
        isStory: Boolean
    ): MediaAnalysisResult {
        return when (mediaKind) {
            "image" -> analyzeImage(
                context, store, settings, geminiKeys,
                mediaPath, mediaMime, mediaWidth, mediaHeight,
                caption, senderName, isStory
            )
            "sticker" -> analyzeSticker(
                store, settings, geminiKeys,
                mediaPath, mediaMime, mediaWidth, mediaHeight, fileName,
                caption, senderName
            )
            "video", "gif" -> analyzeVideo(
                context, store, settings, geminiKeys,
                mediaKind, mediaPath, mediaMime, mediaWidth, mediaHeight, mediaDurationSec,
                caption, senderName, isStory
            )
            "document" -> analyzeDocument(
                store, settings, mediaPath, mediaMime, fileName, caption, senderName
            )
            "audio" -> {
                val vr = VoiceEngine.readIncomingVoiceNote(
                    context, store, settings, geminiKeys, mediaPath, mediaMime, mediaDurationSec, senderName
                )
                val prompt = if (isStory) {
                    if (vr.transcript.isNotBlank()) {
                        "[Story (Voice Note ${mediaDurationSec}s) Transcript: \"${vr.transcript}\"]"
                    } else {
                        "[Story (Voice Note ${mediaDurationSec}s from $senderName · ${vr.acousticNote})]"
                    }
                } else {
                    vr.effectivePromptText
                }
                val (score, mood) = scoreTextStory(vr.transcript.ifBlank { caption })
                MediaAnalysisResult(
                    summaryTag = "audio:${vr.method}",
                    visualClass = "voice_note",
                    spokenTranscript = vr.transcript,
                    visionNote = vr.acousticNote,
                    effectivePromptText = prompt,
                    matchedSkills = vr.matchedSkills,
                    method = vr.method,
                    beautyScore = (score + if (vr.transcript.isNotBlank()) 8 else 0).coerceIn(50, 96),
                    moodTag = mood
                )
            }
            else -> {
                val (score, mood) = scoreTextStory(caption)
                val prompt = when {
                    isStory && caption.isNotBlank() -> "[Story ($mediaKind): $caption]"
                    isStory -> "[Story ($mediaKind) from $senderName]"
                    caption.isNotBlank() -> "[$mediaKind: $caption]"
                    else -> "[$mediaKind message from $senderName]"
                }
                MediaAnalysisResult("text_meta", mediaKind, "", "", prompt, emptyList(), "meta", score, mood)
            }
        }
    }

    private fun analyzeImage(
        context: Context,
        store: BotConfigStore,
        settings: BotSettings,
        geminiKeys: List<String>,
        mediaPath: String,
        mediaMime: String,
        mediaWidth: Int,
        mediaHeight: Int,
        caption: String,
        senderName: String,
        isStory: Boolean
    ): MediaAnalysisResult {
        val file = mediaPath.takeIf { it.isNotBlank() }?.let { File(it) }
        val metrics = if (file != null && file.exists() && file.length() > 0) {
            inspectBitmapFile(file, mediaWidth, mediaHeight)
        } else {
            val w = mediaWidth.coerceAtLeast(0)
            val h = mediaHeight.coerceAtLeast(0)
            val fallbackClass = if (h > w && h > 0) "portrait_photo" else "photo"
            BitmapVisualMetrics(w, h, fallbackClass, "photo", "${w}x${h} photo")
        }

        var visionNote = ""
        var method = "0token_bitmap_algo"
        val slotKeys = store.getActiveGeminiKeysWithSlots().ifEmpty {
            geminiKeys.mapIndexed { i, k -> (i + 1) to k }
        }
        if (!settings.zeroTokenMode && slotKeys.isNotEmpty() && file != null && file.exists() && file.length() in 1..MAX_GEMINI_VISION_BYTES) {
            val (vOut, vMethod) = describeImageWithGeminiVision(
                store = store,
                slotKeys = slotKeys,
                model = settings.geminiModel,
                imageFile = file,
                mimeType = mediaMime.ifBlank { "image/jpeg" },
                caption = caption,
                isStory = isStory,
                isSticker = false
            )
            if (vOut.isNotBlank()) {
                visionNote = vOut
                method = vMethod
            }
        }

        val cleanCap = caption.trim()
        val detailParts = mutableListOf<String>()
        detailParts.add(metrics.visualClass)
        if (metrics.width > 0 && metrics.height > 0) detailParts.add("${metrics.width}x${metrics.height}")
        detailParts.add(metrics.toneDesc)
        if (visionNote.isNotBlank()) detailParts.add("Vision: $visionNote")
        val prefix = if (isStory) "Story Photo" else "Photo"
        val prompt = buildString {
            append("[$prefix (${detailParts.joinToString(" · ")})")
            if (cleanCap.isNotBlank()) append(" Caption: \"$cleanCap\"")
            append("]")
        }
        val skills = if (settings.skillsEnabled) {
            store.matchRelevantSkills(
                incomingText = listOf(cleanCap, metrics.visualClass, visionNote, senderName).filter { it.isNotBlank() }.joinToString(" "),
                isVoiceNote = false,
                category = "",
                maxSkills = 2
            )
        } else emptyList()

        val (bScore, mood) = computeVisualStoryScore(
            visualClass = metrics.visualClass,
            toneDesc = metrics.toneDesc,
            visionNote = visionNote,
            caption = cleanCap,
            spoken = "",
            width = metrics.width,
            height = metrics.height,
            durationSec = 0
        )

        return MediaAnalysisResult(
            summaryTag = "$prefix:${metrics.visualClass}",
            visualClass = metrics.visualClass,
            spokenTranscript = "",
            visionNote = visionNote.ifBlank { metrics.summaryDesc },
            effectivePromptText = prompt,
            matchedSkills = skills,
            method = method,
            beautyScore = bScore,
            moodTag = mood
        )
    }

    private fun analyzeSticker(
        store: BotConfigStore,
        settings: BotSettings,
        geminiKeys: List<String>,
        mediaPath: String,
        mediaMime: String,
        mediaWidth: Int,
        mediaHeight: Int,
        fileName: String,
        caption: String,
        senderName: String
    ): MediaAnalysisResult {
        val isAnimated = fileName.contains("animated", ignoreCase = true)
        val isAvatar = fileName.contains("avatar", ignoreCase = true)
        val kindTag = when {
            isAnimated && isAvatar -> "animated_avatar_sticker"
            isAnimated -> "animated_sticker"
            isAvatar -> "avatar_sticker"
            else -> "static_sticker"
        }

        val file = mediaPath.takeIf { it.isNotBlank() }?.let { File(it) }
        val metrics = if (file != null && file.exists() && file.length() > 0) {
            inspectBitmapFile(file, mediaWidth.takeIf { it > 0 } ?: 512, mediaHeight.takeIf { it > 0 } ?: 512)
        } else {
            val w = mediaWidth.coerceAtLeast(0)
            val h = mediaHeight.coerceAtLeast(0)
            BitmapVisualMetrics(w, h, kindTag, "sticker", "${w}x${h} $kindTag")
        }

        var visionNote = ""
        var method = "0token_sticker_reader"
        val slotKeys = store.getActiveGeminiKeysWithSlots().ifEmpty {
            geminiKeys.mapIndexed { i, k -> (i + 1) to k }
        }
        if (!isAnimated && !settings.zeroTokenMode && slotKeys.isNotEmpty() && file != null && file.exists() && file.length() in 1..MAX_GEMINI_VISION_BYTES) {
            val (vOut, vMethod) = describeImageWithGeminiVision(
                store = store,
                slotKeys = slotKeys,
                model = settings.geminiModel,
                imageFile = file,
                mimeType = mediaMime.ifBlank { "image/webp" },
                caption = caption,
                isStory = false,
                isSticker = true
            )
            if (vOut.isNotBlank()) {
                visionNote = vOut
                method = vMethod
            }
        }

        val detailParts = mutableListOf<String>()
        detailParts.add(kindTag)
        if (metrics.width > 0 && metrics.height > 0) detailParts.add("${metrics.width}x${metrics.height}")
        detailParts.add(metrics.toneDesc)
        if (visionNote.isNotBlank()) detailParts.add("Vision: $visionNote")

        val cleanCap = caption.trim()
        val prompt = buildString {
            append("[Sticker (${detailParts.joinToString(" · ")})")
            if (cleanCap.isNotBlank()) append(" Caption: \"$cleanCap\"")
            append(" from $senderName]")
        }
        val skills = if (settings.skillsEnabled) {
            store.matchRelevantSkills(
                incomingText = listOf("sticker", kindTag, visionNote, cleanCap, senderName).filter { it.isNotBlank() }.joinToString(" "),
                isVoiceNote = false,
                category = "",
                maxSkills = 2
            )
        } else emptyList()

        return MediaAnalysisResult(
            summaryTag = "Sticker:$kindTag",
            visualClass = kindTag,
            spokenTranscript = "",
            visionNote = visionNote.ifBlank { "$kindTag (${metrics.toneDesc})" },
            effectivePromptText = prompt,
            matchedSkills = skills,
            method = method,
            beautyScore = 72,
            moodTag = if (isAnimated) "expressive" else "visual"
        )
    }

    private fun analyzeVideo(
        context: Context,
        store: BotConfigStore,
        settings: BotSettings,
        geminiKeys: List<String>,
        mediaKind: String,
        mediaPath: String,
        mediaMime: String,
        mediaWidth: Int,
        mediaHeight: Int,
        mediaDurationSec: Int,
        caption: String,
        senderName: String,
        isStory: Boolean
    ): MediaAnalysisResult {
        val file = mediaPath.takeIf { it.isNotBlank() }?.let { File(it) }
        var width = mediaWidth
        var height = mediaHeight
        var durationSec = mediaDurationSec
        var hasAudio = false
        var frameMetrics: BitmapVisualMetrics? = null

        if (file != null && file.exists() && file.length() > 0) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                if (durationSec <= 0) {
                    val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    durationSec = (durMs / 1000L).toInt()
                }
                val vw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val vh = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                if (vw > 0) width = vw
                if (vh > 0) height = vh
                hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"

                val probeUs = ((durationSec.coerceAtLeast(2) * 250_000L)).coerceAtLeast(300_000L)
                val frame = retriever.getFrameAtTime(probeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    frameMetrics = inspectBitmap(frame, width, height)
                    try { frame.recycle() } catch (_: Exception) {}
                }
            } catch (_: Exception) {
            } finally {
                try { retriever.release() } catch (_: Exception) {}
            }
        }

        // Extract spoken audio track inside video (0-token on-device STT or Whisper)
        var spoken = ""
        var method = "0token_video_algo"
        var audioSkills: List<SkillRecord> = emptyList()
        if (mediaKind == "video" && hasAudio && settings.voiceReadEnabled && file != null && file.exists()) {
            val vr = VoiceEngine.readIncomingVoiceNote(
                context = context,
                store = store,
                settings = settings,
                geminiKeys = geminiKeys,
                audioPath = file.absolutePath,
                audioMime = mediaMime.ifBlank { "video/mp4" },
                audioSeconds = durationSec,
                senderName = senderName
            )
            if (vr.transcript.isNotBlank()) {
                spoken = vr.transcript
                method = "video_${vr.method}"
            }
            audioSkills = vr.matchedSkills
        }

        val vClass = when {
            mediaKind == "gif" -> "animated_gif"
            frameMetrics?.visualClass == "screenshot_or_document" -> "screen_recording_or_tutorial"
            height > width && height > 0 -> "vertical_reel_clip"
            width > height && width > 0 -> "landscape_video"
            else -> "video_clip"
        }

        val durStr = if (durationSec > 0) "${durationSec}s" else "short"
        val cleanCap = caption.trim()
        val label = if (isStory) "Story Video" else if (mediaKind == "gif") "GIF" else "Video"
        val details = mutableListOf(durStr, vClass)
        if (width > 0 && height > 0) details.add("${width}x${height}")
        frameMetrics?.let { details.add(it.toneDesc) }
        if (hasAudio) details.add("audio_track")

        val prompt = buildString {
            append("[$label (${details.joinToString(" · ")})")
            if (spoken.isNotBlank()) append(" Spoken Audio: \"$spoken\"")
            if (cleanCap.isNotBlank()) append(" Caption: \"$cleanCap\"")
            append("]")
        }

        val skills = if (audioSkills.isNotEmpty()) {
            audioSkills
        } else if (settings.skillsEnabled) {
            store.matchRelevantSkills(
                incomingText = listOf(cleanCap, spoken, vClass, senderName).filter { it.isNotBlank() }.joinToString(" "),
                isVoiceNote = hasAudio,
                category = "",
                maxSkills = 2
            )
        } else emptyList()

        val (bScore, mood) = computeVisualStoryScore(
            visualClass = vClass,
            toneDesc = frameMetrics?.toneDesc ?: "",
            visionNote = "",
            caption = cleanCap,
            spoken = spoken,
            width = width,
            height = height,
            durationSec = durationSec
        )

        return MediaAnalysisResult(
            summaryTag = "$label:$vClass",
            visualClass = vClass,
            spokenTranscript = spoken,
            visionNote = frameMetrics?.summaryDesc ?: vClass,
            effectivePromptText = prompt,
            matchedSkills = skills,
            method = method,
            beautyScore = bScore,
            moodTag = mood
        )
    }

    private fun analyzeDocument(
        store: BotConfigStore,
        settings: BotSettings,
        mediaPath: String,
        mediaMime: String,
        fileName: String,
        caption: String,
        senderName: String
    ): MediaAnalysisResult {
        val cleanName = fileName.trim().ifBlank { "document" }
        val cleanCap = caption.trim()
        val file = mediaPath.takeIf { it.isNotBlank() }?.let { File(it) }
        val sizeKb = if (file != null && file.exists()) (file.length() / 1024L).coerceAtLeast(1L) else 0L
        var snippet = ""
        val lowerName = cleanName.lowercase()
        val lowerMime = mediaMime.lowercase()
        val textExts = listOf(".txt", ".csv", ".json", ".md", ".log", ".xml", ".yaml", ".yml", ".ini", ".conf", ".env", ".kt", ".java", ".py", ".js", ".ts", ".html")
        val isPlainText = lowerMime.startsWith("text/") || lowerMime.contains("json") ||
            lowerMime.contains("xml") || textExts.any { lowerName.endsWith(it) }
        if (isPlainText && file != null && file.exists() && file.length() in 1..(1024 * 1024)) {
            snippet = try {
                file.readText(StandardCharsets.UTF_8).replace(Regex("""\s+"""), " ").trim().take(1200)
            } catch (_: Exception) {
                ""
            }
        }
        val prompt = buildString {
            append("[Document: \"$cleanName\"")
            if (sizeKb > 0) append(" (${sizeKb}KB)")
            if (cleanCap.isNotBlank()) append(" Caption: \"$cleanCap\"")
            if (snippet.isNotBlank()) append(" Content: \"$snippet\"")
            append(" from $senderName]")
        }
        val skills = if (settings.skillsEnabled) {
            store.matchRelevantSkills("$cleanName $cleanCap $snippet", isVoiceNote = false, category = "", maxSkills = 2)
        } else emptyList()
        return MediaAnalysisResult(
            summaryTag = "Doc:$cleanName",
            visualClass = "document",
            spokenTranscript = snippet,
            visionNote = cleanName,
            effectivePromptText = prompt,
            matchedSkills = skills,
            method = "0token_doc_algo"
        )
    }

    private fun inspectBitmapFile(file: File, hintW: Int, hintH: Int): BitmapVisualMetrics {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = if (bounds.outWidth > 0) bounds.outWidth else hintW
        val rawH = if (bounds.outHeight > 0) bounds.outHeight else hintH
        val maxSide = max(rawW, rawH).coerceAtLeast(1)
        var sample = 1
        while (maxSide / sample > 240) sample *= 2

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts)
            ?: return BitmapVisualMetrics(rawW, rawH, "photo", "photo", "${rawW}x${rawH} photo")
        return try {
            inspectBitmap(bmp, rawW, rawH)
        } finally {
            try { bmp.recycle() } catch (_: Exception) {}
        }
    }

    private fun inspectBitmap(bmp: Bitmap, origW: Int, origH: Int): BitmapVisualMetrics {
        val w = bmp.width.coerceAtLeast(1)
        val h = bmp.height.coerceAtLeast(1)
        val finalW = if (origW > 0) origW else w
        val finalH = if (origH > 0) origH else h

        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)

        var sumLuma = 0L
        var whiteCount = 0
        var darkCount = 0
        var warmCount = 0
        var greenCount = 0
        var blueCount = 0
        var edgeHits = 0
        var totalSamples = 0

        val step = max(1, (w * h) / 4500)
        var prevLuma = -1
        for (idx in pixels.indices step step) {
            val px = pixels[idx]
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            val luma = (299 * r + 587 * g + 114 * b) / 1000
            sumLuma += luma
            totalSamples++

            val spread = max(r, max(g, b)) - minOf(r, minOf(g, b))
            if (luma >= 218 && spread <= 32) whiteCount++
            if (luma <= 48) darkCount++
            if (r > g + 22 && r > b + 28) warmCount++
            if (g > r + 16 && g > b + 14) greenCount++
            if (b > r + 20 && b > g + 10) blueCount++

            if (prevLuma >= 0 && abs(luma - prevLuma) >= 34) edgeHits++
            prevLuma = luma
        }

        val count = totalSamples.coerceAtLeast(1)
        val meanLuma = (sumLuma / count).toInt()
        val whiteRatio = whiteCount.toDouble() / count
        val darkRatio = darkCount.toDouble() / count
        val edgeRatio = edgeHits.toDouble() / count
        val isTallScreen = finalH > 0 && finalW > 0 && (finalH.toDouble() / finalW >= 1.55)

        val visualClass = when {
            whiteRatio >= 0.42 && edgeRatio >= 0.14 -> "screenshot_or_document"
            isTallScreen && edgeRatio >= 0.18 && (whiteRatio >= 0.25 || darkRatio >= 0.38) -> "screenshot_or_document"
            darkRatio >= 0.60 -> "dark_night_photo"
            finalH > finalW * 1.15 -> "portrait_vertical_photo"
            finalW > finalH * 1.25 -> "landscape_or_scene_photo"
            else -> "square_photo"
        }

        val toneDesc = when {
            visualClass == "screenshot_or_document" -> "bright UI/text screenshot or slip"
            meanLuma < 70 -> "low-light/dark tone"
            warmCount > count * 0.22 -> "warm/golden tone"
            greenCount > count * 0.22 -> "outdoor/nature green tone"
            blueCount > count * 0.22 -> "cool/blue screen or sky tone"
            meanLuma > 185 -> "bright daylight tone"
            else -> "natural balanced tone"
        }
        return BitmapVisualMetrics(finalW, finalH, visualClass, toneDesc, "$visualClass ($toneDesc)")
    }

    private fun describeImageWithGeminiVision(
        store: BotConfigStore,
        slotKeys: List<Pair<Int, String>>,
        model: String,
        imageFile: File,
        mimeType: String,
        caption: String,
        isStory: Boolean,
        isSticker: Boolean = false
    ): Pair<String, String> {
        val bytes = try { imageFile.readBytes() } catch (_: Exception) { return "" to "" }
        if (bytes.isEmpty() || bytes.size > MAX_GEMINI_VISION_BYTES) return "" to ""
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val prompt = buildString {
            when {
                isSticker -> append("Read this WhatsApp sticker in 1 short line: mention character/emoji expression, mood, and any embedded Bangla/English text.")
                isStory -> append("Briefly describe this WhatsApp Story image in 1-2 short Bangla/English lines (key subject, mood, and any readable text).")
                else -> append("Briefly describe this WhatsApp image in 1-2 short Bangla/English lines (subject, mood, and any key text/receipt amount).")
            }
            if (caption.isNotBlank()) append(" Caption: $caption")
        }
        val payload = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", prompt))
                        put(JSONObject().put("inline_data", JSONObject().apply {
                            put("mime_type", mimeType)
                            put("data", b64)
                        }))
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.2)
                put("maxOutputTokens", 120)
            })
        }

        for ((slotNum, rawKey) in slotKeys) {
            val key = rawKey.trim()
            if (key.isEmpty()) continue
            val candidateModels = AiBrainEngine.resolveGeminiModelsForKey(key, multimodalOnly = true)
            var slotLastErr = ""
            var slotLastLatency = 0L
            for (candModel in candidateModels) {
                var conn: HttpURLConnection? = null
                val t0 = System.currentTimeMillis()
                try {
                    val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$candModel:generateContent?key=$key")
                    conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 9000
                        readTimeout = 20000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    }
                    conn.outputStream.use { it.write(payload.toString().toByteArray(StandardCharsets.UTF_8)) }
                    val code = conn.responseCode
                    val latency = System.currentTimeMillis() - t0
                    slotLastLatency = latency
                    if (code in 200..299) {
                        val body = BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { it.readText() }
                        val txt = JSONObject(body)
                            .optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                            ?.optJSONObject(0)
                            ?.optString("text", "")
                            ?.trim()
                            .orEmpty()
                        if (txt.isNotBlank()) {
                            AiBrainEngine.markGeminiModelWorking(key, candModel)
                            store.recordApiSlotHealth("gemini_$slotNum", "OK", "Active ✅ (${latency}ms · Auto Vision: $candModel)", latency)
                            return txt to "gemini_vision_slot_${slotNum}_$candModel"
                        }
                        slotLastErr = "Empty response ($candModel Vision)"
                    } else {
                        val errText = try {
                            conn.errorStream?.let { BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
                        } catch (_: Exception) { "" }
                        slotLastErr = AiBrainEngine.formatHttpFailureReason(code, errText, candModel)
                        if (code == 401 || code == 403) break
                    }
                } catch (e: Exception) {
                    slotLastLatency = System.currentTimeMillis() - t0
                    slotLastErr = "Network error ($candModel): ${e.message ?: "Timeout"}"
                } finally {
                    conn?.disconnect()
                }
            }
            if (slotLastErr.isNotBlank()) {
                store.recordApiSlotHealth("gemini_$slotNum", "FAIL", slotLastErr, slotLastLatency)
            }
        }
        return "" to ""
    }

    fun scoreTextStory(text: String): Pair<Int, String> {
        val clean = text.trim()
        if (clean.isEmpty()) return 62 to "minimal"
        val lower = clean.lowercase()
        var score = 68
        if (clean.length in 18..180) score += 8
        if (Regex("""(?:❤️|✨|🌙|🌸|🔥|😊|😌|🥀|🌿)""").containsMatchIn(clean)) score += 6
        if (Regex("""(?:ভালোবাস|মিস|স্বপ্ন|কবিতা|আলহামদুলিল্লাহ|শুভ|সুন্দর|প্রকৃতি|জীবন|স্মৃতি|হাসি|বন্ধু|love|life|dream|alhamdulillah|blessed)""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            score += 9
        }
        val mood = when {
            Regex("""(?:sad|কষ্ট|মন খারাপ|😢|😭|🥀|একাকী|হারিয়ে)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "emotional"
            Regex("""(?:haha|হাহা|😂|🤣|lol|মজা)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "funny"
            Regex("""(?:❤️|😍|🥰|ভালোবাস|প্রেম|মিস|জান|সোনা)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "romantic"
            Regex("""(?:আলহামদুলিল্লাহ|আল্লাহ|নামাজ|দোয়া|জুম্মা|blessed|dua)""", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> "spiritual"
            else -> "thoughtful"
        }
        return score.coerceIn(52, 95) to mood
    }

    private fun computeVisualStoryScore(
        visualClass: String,
        toneDesc: String,
        visionNote: String,
        caption: String,
        spoken: String,
        width: Int,
        height: Int,
        durationSec: Int
    ): Pair<Int, String> {
        var score = 68
        when (visualClass) {
            "portrait_vertical_photo", "vertical_reel_clip" -> score += 10
            "landscape_or_scene_photo", "landscape_video" -> score += 9
            "square_photo" -> score += 7
            "screenshot_or_document", "screen_recording_or_tutorial" -> score -= 4
            "dark_night_photo" -> score += 4
        }
        when {
            toneDesc.contains("warm/golden") -> score += 8
            toneDesc.contains("outdoor/nature") -> score += 8
            toneDesc.contains("bright daylight") -> score += 6
            toneDesc.contains("natural balanced") -> score += 6
        }
        if (width >= 720 || height >= 720) score += 4
        if (durationSec in 4..30) score += 5
        if (caption.isNotBlank()) score += 4
        if (spoken.isNotBlank()) score += 5
        if (visionNote.isNotBlank()) score += 4

        val combined = "$caption $spoken $visionNote $toneDesc".lowercase()
        val mood = when {
            Regex("""(?:portrait|selfie|smile|warm|golden|sunset|প্রেম|সুন্দর|হাসি|❤️|✨)""", RegexOption.IGNORE_CASE).containsMatchIn(combined) -> "aesthetic"
            Regex("""(?:outdoor|nature|sky|tree|travel|পাহাড়|নদী|সমুদ্র|প্রকৃতি|🌿)""", RegexOption.IGNORE_CASE).containsMatchIn(combined) -> "scenic"
            Regex("""(?:haha|😂|🤣|funny|meme|মজা)""", RegexOption.IGNORE_CASE).containsMatchIn(combined) -> "funny"
            Regex("""(?:sad|dark|night|কষ্ট|রাত|🌙)""", RegexOption.IGNORE_CASE).containsMatchIn(combined) -> "moody"
            visualClass.contains("screenshot") -> "informative"
            else -> "vibrant"
        }
        return score.coerceIn(50, 98) to mood
    }
}
