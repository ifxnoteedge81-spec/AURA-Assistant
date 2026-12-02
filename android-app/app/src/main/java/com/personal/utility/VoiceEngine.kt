package com.personal.utility

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

data class VoiceReadResult(
    val transcript: String,
    val method: String, // custom_stt_0token, gemini_audio, offline_skill_meta
    val matchedSkills: List<SkillRecord>,
    val effectivePromptText: String
)

data class SynthesizedAudio(
    val file: File,
    val mimeType: String,
    val estimatedSeconds: Int
)

object VoiceEngine {
    private const val MAX_VOICE_SAMPLE_BYTES = 15 * 1024 * 1024L
    private const val MAX_TTS_REF_INLINE_BYTES = 3 * 1024 * 1024L
    private var previewTts: TextToSpeech? = null

    fun importVoiceSampleUri(context: Context, uri: Uri, store: BotConfigStore): Pair<Boolean, String> {
        val displayName = resolveDisplayName(context, uri)
        val ext = displayName.substringAfterLast('.', "ogg").lowercase(Locale.US).let {
            if (it in setOf("ogg", "mp3", "wav", "m4a", "aac", "opus")) it else "ogg"
        }
        val dir = File(context.filesDir, "voice_clone").apply { mkdirs() }
        dir.listFiles()?.forEach { old ->
            if (old.name.startsWith("owner_voice.")) old.delete()
        }
        val outFile = File(dir, "owner_voice.$ext")

        return try {
            var total = 0L
            val buf = ByteArray(16384)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { out ->
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        total += n
                        if (total > MAX_VOICE_SAMPLE_BYTES) {
                            out.close()
                            outFile.delete()
                            return false to "Voice sample too large (max 15 MB)."
                        }
                        out.write(buf, 0, n)
                    }
                }
            } ?: return false to "Cannot read selected audio file."

            if (total < 512L) {
                outFile.delete()
                return false to "Selected audio file appears empty."
            }

            val cur = store.loadSettings()
            store.saveSettings(
                cur.copy(
                    voiceSamplePath = outFile.absolutePath,
                    voiceSampleName = "$displayName (${total / 1024} KB)"
                )
            )
            true to "Imported voice sample: $displayName (${total / 1024} KB)"
        } catch (e: Exception) {
            false to "Voice import failed: ${e.message}"
        }
    }

    fun readIncomingVoiceNote(
        store: BotConfigStore,
        settings: BotSettings,
        geminiKeys: List<String>,
        audioPath: String,
        audioMime: String,
        audioSeconds: Int,
        senderName: String
    ): VoiceReadResult {
        val audioFile = if (audioPath.isNotBlank()) File(audioPath) else null
        val audioBytes = if (audioFile != null && audioFile.exists() && audioFile.length() in 1..(6 * 1024 * 1024)) {
            try { audioFile.readBytes() } catch (_: Exception) { ByteArray(0) }
        } else {
            ByteArray(0)
        }

        var transcript = ""
        var method = "offline_skill_meta"

        // 1. Zero-Gemini-Token custom / local Whisper STT endpoint (if configured)
        if (audioBytes.isNotEmpty() && settings.customSttUrl.isNotBlank()) {
            val sttOut = callCustomWhisperStt(
                endpointUrl = settings.customSttUrl,
                apiKey = settings.customSttApiKey,
                audioBytes = audioBytes,
                fileName = audioFile?.name ?: "voice.ogg",
                mimeType = audioMime
            )
            if (sttOut.isNotBlank()) {
                transcript = sttOut
                method = "custom_stt_0token"
            }
        }

        // 2. Gemini native multimodal audio reader (understands Bangla + 64 dialects directly from .ogg)
        if (transcript.isBlank() && audioBytes.isNotEmpty() && geminiKeys.isNotEmpty()) {
            val (gText, gMethod) = AiBrainEngine.transcribeAudioWithGemini(
                geminiKeys = geminiKeys,
                model = settings.geminiModel,
                audioBytes = audioBytes,
                mimeType = audioMime
            )
            if (gText.isNotBlank()) {
                transcript = gText
                method = gMethod
            }
        }

        val durTag = if (audioSeconds > 0) "${audioSeconds}s" else "short"
        val promptText = if (transcript.isNotBlank()) {
            "[Voice Note ($durTag) Transcript: \"$transcript\"]"
        } else {
            "[Voice Note ($durTag audio from $senderName — offline 0-token mode, no raw transcript)]"
        }

        val matchedSkills = if (settings.skillsEnabled) {
            store.matchRelevantSkills(
                incomingText = transcript.ifBlank { "voice audio ptt $senderName" },
                isVoiceNote = true,
                category = "",
                maxSkills = 2
            )
        } else emptyList()

        return VoiceReadResult(
            transcript = transcript,
            method = method,
            matchedSkills = matchedSkills,
            effectivePromptText = promptText
        )
    }

    fun canSynthesizeClonedVoice(settings: BotSettings): Boolean {
        if (!settings.voiceReplyEnabled) return false
        if (settings.voiceCloneApiUrl.isNotBlank()) return true
        return settings.voiceCloneApiKey.isNotBlank() && settings.voiceCloneVoiceId.isNotBlank()
    }

    fun synthesizeVoiceReplyIfConfigured(context: Context, settings: BotSettings, replyText: String): SynthesizedAudio? {
        if (!canSynthesizeClonedVoice(settings)) return null
        val cleanText = replyText.trim()
        if (cleanText.isEmpty()) return null

        val outDir = File(context.cacheDir, "wa_voice_out").apply { mkdirs() }
        outDir.listFiles()?.sortedBy { it.lastModified() }?.let { files ->
            if (files.size > 15) {
                for (i in 0 until (files.size - 15)) files[i].delete()
            }
        }

        val isElevenLabs = settings.voiceCloneApiUrl.contains("elevenlabs.io", ignoreCase = true) ||
            (settings.voiceCloneApiUrl.isBlank() && settings.voiceCloneApiKey.isNotBlank() && settings.voiceCloneVoiceId.isNotBlank())

        return if (isElevenLabs) {
            callElevenLabsTts(settings, cleanText, outDir)
        } else {
            callCustomVoiceCloneTts(settings, cleanText, outDir)
        }
    }

    fun speakLocalPreview(context: Context, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        try {
            if (previewTts == null) {
                previewTts = TextToSpeech(context.applicationContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        try {
                            previewTts?.language = Locale("bn", "BD")
                            previewTts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "wanexus_preview")
                        } catch (_: Exception) {}
                    }
                }
            } else {
                previewTts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "wanexus_preview")
            }
        } catch (_: Exception) {
        }
    }

    private fun callCustomWhisperStt(
        endpointUrl: String,
        apiKey: String,
        audioBytes: ByteArray,
        fileName: String,
        mimeType: String
    ): String {
        var conn: HttpURLConnection? = null
        val boundary = "----WaNexusBoundary${System.currentTimeMillis()}"
        return try {
            val url = URL(endpointUrl.trim())
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 9000
                readTimeout = 25000
                doOutput = true
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                if (apiKey.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
                }
            }
            DataOutputStream(conn.outputStream).use { dos ->
                dos.writeBytes("--$boundary\r\n")
                dos.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"$fileName\"\r\n")
                dos.writeBytes("Content-Type: ${mimeType.substringBefore(';').ifBlank { "audio/ogg" }}\r\n\r\n")
                dos.write(audioBytes)
                dos.writeBytes("\r\n--$boundary\r\n")
                dos.writeBytes("Content-Disposition: form-data; name=\"model\"\r\n\r\n")
                dos.writeBytes("whisper-1\r\n")
                dos.writeBytes("--$boundary--\r\n")
                dos.flush()
            }
            if (conn.responseCode !in 200..299) return ""
            val raw = BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { it.readText() }.trim()
            if (raw.startsWith("{")) {
                val j = JSONObject(raw)
                j.optString("text", j.optString("transcript", "")).trim()
            } else {
                raw
            }
        } catch (_: Exception) {
            ""
        } finally {
            conn?.disconnect()
        }
    }

    private fun callElevenLabsTts(settings: BotSettings, text: String, outDir: File): SynthesizedAudio? {
        val voiceId = settings.voiceCloneVoiceId.trim()
        if (voiceId.isBlank() || settings.voiceCloneApiKey.isBlank()) return null
        val baseUrl = settings.voiceCloneApiUrl.trim().ifBlank {
            "https://api.elevenlabs.io/v1/text-to-speech/$voiceId?output_format=opus_48000_64"
        }
        val finalUrl = if (baseUrl.contains("{voice_id}")) baseUrl.replace("{voice_id}", voiceId) else baseUrl

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(finalUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 25000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("xi-api-key", settings.voiceCloneApiKey.trim())
            }
            val body = JSONObject().apply {
                put("text", text)
                put("model_id", "eleven_multilingual_v2")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val bytes = readBytes(conn.inputStream)
            if (bytes.size < 256) return null
            val ct = conn.contentType?.lowercase(Locale.US).orEmpty()
            val (ext, mime) = if (ct.contains("mpeg") || ct.contains("mp3")) {
                "mp3" to "audio/mpeg"
            } else {
                "ogg" to "audio/ogg; codecs=opus"
            }
            val outFile = File(outDir, "reply_${System.currentTimeMillis()}.$ext")
            FileOutputStream(outFile).use { it.write(bytes) }
            val estSec = (text.length / 12).coerceIn(2, 45)
            SynthesizedAudio(outFile, mime, estSec)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun callCustomVoiceCloneTts(settings: BotSettings, text: String, outDir: File): SynthesizedAudio? {
        val urlStr = settings.voiceCloneApiUrl.trim()
        if (urlStr.isBlank()) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                if (settings.voiceCloneApiKey.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer ${settings.voiceCloneApiKey.trim()}")
                }
            }
            val body = JSONObject().apply {
                put("text", text)
                put("language", "bn")
                if (settings.voiceCloneVoiceId.isNotBlank()) {
                    put("voice_id", settings.voiceCloneVoiceId.trim())
                }
                val sampleFile = settings.voiceSamplePath.takeIf { it.isNotBlank() }?.let { File(it) }
                if (sampleFile != null && sampleFile.exists() && sampleFile.length() in 1..MAX_TTS_REF_INLINE_BYTES) {
                    put("reference_audio_base64", Base64.encodeToString(sampleFile.readBytes(), Base64.NO_WRAP))
                    put("reference_audio_name", sampleFile.name)
                }
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val bytes = readBytes(conn.inputStream)
            if (bytes.size < 256) return null
            val ct = conn.contentType?.lowercase(Locale.US).orEmpty()
            val (ext, mime) = when {
                ct.contains("mpeg") || ct.contains("mp3") -> "mp3" to "audio/mpeg"
                ct.contains("wav") -> "wav" to "audio/wav"
                else -> "ogg" to "audio/ogg; codecs=opus"
            }
            val outFile = File(outDir, "reply_${System.currentTimeMillis()}.$ext")
            FileOutputStream(outFile).use { it.write(bytes) }
            val estSec = (text.length / 12).coerceIn(2, 45)
            SynthesizedAudio(outFile, mime, estSec)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun readBytes(stream: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n == -1) break
            total += n
            if (total > 8 * 1024 * 1024) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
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
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "voice_sample.ogg" } ?: "voice_sample.ogg"
    }
}
