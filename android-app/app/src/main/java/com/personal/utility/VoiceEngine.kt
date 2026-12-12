package com.personal.utility

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import org.json.JSONObject
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.log10
import kotlin.math.sqrt

data class VoiceReadResult(
    val transcript: String,
    val method: String, // custom_stt_0token, android_stt_0token, gemini_audio_*, offline_acoustic_meta, download_failed
    val matchedSkills: List<SkillRecord>,
    val effectivePromptText: String,
    val acousticNote: String = ""
)

data class SynthesizedAudio(
    val file: File,
    val mimeType: String,
    val estimatedSeconds: Int
)

private data class DecodedPcmResult(
    val pcmFile: File?,
    val durationSec: Int,
    val rmsDb: Int,
    val speechRatio: Double
)

data class SpeechEngineStatus(
    val googleTtsInstalled: Boolean,
    val sysIntelInstalled: Boolean,
    val onDeviceAvailable: Boolean,
    val anyRecognitionAvailable: Boolean,
    val boundServiceComponent: String,
    val installedOfflineLanguages: List<String>,
    val supportedOfflineLanguages: List<String>,
    val banglaOfflineReady: Boolean,
    val englishOfflineReady: Boolean,
    val summaryText: String,
    val banglaHybridReady: Boolean = false
)

data class SpokenDecision(
    val kind: String, // "select", "confirm", "cancel", "none"
    val optionIndex: Int = -1
)

object VoiceEngine {
    private const val MAX_VOICE_SAMPLE_BYTES = 15 * 1024 * 1024L
    private const val MAX_TTS_REF_INLINE_BYTES = 3 * 1024 * 1024L
    private const val TARGET_SAMPLE_RATE = 16000
    private var previewTts: TextToSpeech? = null
    private var ttsReady: Boolean = false
    private val ttsPendingCallbackRef = AtomicReference<(() -> Unit)?>(null)
    private var liveRecognizer: SpeechRecognizer? = null
    private val mainUiHandler = Handler(Looper.getMainLooper())
    private val speechExecutor: Executor = Executors.newSingleThreadExecutor()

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
        context: Context,
        store: BotConfigStore,
        settings: BotSettings,
        geminiKeys: List<String>,
        audioPath: String,
        audioMime: String,
        audioSeconds: Int,
        senderName: String
    ): VoiceReadResult {
        val audioFile = if (audioPath.isNotBlank()) File(audioPath) else null
        val audioExists = audioFile != null && audioFile.exists() && audioFile.length() in 1..(16 * 1024 * 1024L)
        val needRawBytes = audioExists &&
            (settings.customSttUrl.isNotBlank() || (!settings.zeroTokenMode && geminiKeys.isNotEmpty())) &&
            audioFile!!.length() <= 10 * 1024 * 1024L
        val audioBytes = if (needRawBytes) {
            try { audioFile!!.readBytes() } catch (_: Exception) { ByteArray(0) }
        } else {
            ByteArray(0)
        }

        if (!audioExists) {
            val durTag = if (audioSeconds > 0) "${audioSeconds}s" else "short"
            val skills = if (settings.skillsEnabled) {
                store.matchRelevantSkills("voice audio ptt $senderName", isVoiceNote = true, category = "", maxSkills = 2)
            } else emptyList()
            return VoiceReadResult(
                transcript = "",
                method = "download_failed",
                matchedSkills = skills,
                effectivePromptText = "[Voice Note ($durTag audio from $senderName — download failed)]",
                acousticNote = "download_failed"
            )
        }

        var transcript = ""
        var method = "offline_acoustic_meta"
        var sttDebugNote = ""
        var decoded: DecodedPcmResult? = null

        try {
            // Decode .ogg/.opus/.m4a/.mp3/.mp4 -> 16kHz 16-bit mono PCM + real acoustic speech metrics (0 tokens)
            decoded = decodeAudioTo16kMonoPcmFile(context, audioFile!!)

            // 1. Custom / Local Whisper STT endpoint (0 Gemini tokens)
            if (settings.customSttUrl.isNotBlank() && audioBytes.isNotEmpty()) {
                val sttOut = callCustomWhisperStt(
                    endpointUrl = settings.customSttUrl,
                    apiKey = settings.customSttApiKey,
                    audioBytes = audioBytes,
                    fileName = audioFile.name,
                    mimeType = audioMime
                )
                if (sttOut.isNotBlank()) {
                    transcript = sttOut
                    method = "custom_stt_0token"
                }
            }

            // 2. Native Android SpeechRecognizer (0 AI tokens, works on API 33+ with EXTRA_AUDIO_SOURCE)
            if (transcript.isBlank() && decoded.pcmFile != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val (androidStt, errNote) = transcribeWithAndroidSpeechRecognizer(
                    context = context,
                    pcmFile = decoded.pcmFile,
                    preferOffline = settings.zeroTokenMode
                )
                if (androidStt.isNotBlank()) {
                    transcript = androidStt
                    method = "android_stt_0token"
                } else if (errNote.isNotBlank()) {
                    sttDebugNote = errNote
                }
            }

            // 3. Gemini native multimodal audio reader (ONLY if Zero-Token mode is OFF and Gemini key is present)
            if (transcript.isBlank() && !settings.zeroTokenMode && geminiKeys.isNotEmpty() && audioBytes.isNotEmpty() && audioBytes.size <= 6 * 1024 * 1024) {
                val (gText, gMethod) = AiBrainEngine.transcribeAudioWithGemini(
                    geminiKeys = geminiKeys,
                    model = "auto",
                    audioBytes = audioBytes,
                    mimeType = audioMime,
                    store = store
                )
                if (gText.isNotBlank()) {
                    transcript = gText
                    method = gMethod
                } else {
                    sttDebugNote = listOf(sttDebugNote, gMethod).filter { it.isNotBlank() }.joinToString(";")
                }
            }
        } finally {
            try {
                decoded?.pcmFile?.delete()
            } catch (_: Exception) {
            }
        }

        val realSeconds = if (audioSeconds > 0) audioSeconds else (decoded?.durationSec ?: 0)
        val durTag = if (realSeconds > 0) "${realSeconds}s" else "short"
        val baseAcoustic = if (decoded != null && decoded.durationSec > 0) {
            "dur=${decoded.durationSec}s, rms=${decoded.rmsDb}dB, speech=${(decoded.speechRatio * 100).toInt()}%"
        } else {
            "dur=$durTag"
        }
        val acousticNote = if (sttDebugNote.isNotBlank()) "$baseAcoustic · $sttDebugNote" else baseAcoustic

        val promptText = if (transcript.isNotBlank()) {
            "[Voice Note ($durTag) Transcript: \"$transcript\"]"
        } else {
            "[Voice Note ($durTag audio from $senderName · $acousticNote — no raw transcript)]"
        }

        val matchedSkills = if (settings.skillsEnabled) {
            store.matchRelevantSkills(
                incomingText = transcript.ifBlank { "voice audio ptt $senderName $durTag" },
                isVoiceNote = true,
                category = "",
                maxSkills = 2
            )
        } else emptyList()

        return VoiceReadResult(
            transcript = transcript,
            method = method,
            matchedSkills = matchedSkills,
            effectivePromptText = promptText,
            acousticNote = acousticNote
        )
    }

    private fun decodeAudioTo16kMonoPcmFile(context: Context, audioFile: File): DecodedPcmResult {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val cacheOut = File(context.cacheDir, "vn_${System.currentTimeMillis()}.pcm")
        return try {
            extractor.setDataSource(audioFile.absolutePath)
            var trackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    trackFormat = fmt
                    break
                }
            }
            if (trackIndex == -1 || trackFormat == null) {
                return DecodedPcmResult(null, 0, -60, 0.0)
            }
            val mime = trackFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            var sampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 48000
            var channelCount = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1

            extractor.selectTrack(trackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val maxSamplesOut = TARGET_SAMPLE_RATE * 45 // Cap at 45s of 16kHz mono PCM
            var writtenSamples = 0
            var activeFrames = 0
            var totalFrames = 0
            var sumSquares = 0.0
            var totalPcmSamples = 0L

            FileOutputStream(cacheOut).use { fos ->
                val outBuf = ByteArrayOutputStream(8192)
                var loops = 0
                while (!outputDone && loops < 3000) {
                    loops++
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(8000)
                        if (inIdx >= 0) {
                            val inBuf: ByteBuffer? = codec.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 8000)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val newFmt = codec.outputFormat
                            if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channelCount = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }
                        outIdx >= 0 -> {
                            val ob = codec.getOutputBuffer(outIdx)
                            if (ob != null && info.size > 0) {
                                ob.position(info.offset)
                                ob.limit(info.offset + info.size)
                                val shortCount = info.size / 2
                                val sb = ob.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val rawShorts = ShortArray(shortCount)
                                sb.get(rawShorts)

                                val ch = channelCount.coerceAtLeast(1)
                                val monoCount = rawShorts.size / ch
                                val mono = ShortArray(monoCount)
                                for (i in 0 until monoCount) {
                                    var acc = 0
                                    for (c in 0 until ch) {
                                        acc += rawShorts[i * ch + c].toInt()
                                    }
                                    val m = (acc / ch).toShort()
                                    mono[i] = m
                                    val norm = m.toDouble() / 32768.0
                                    sumSquares += norm * norm
                                    totalPcmSamples++
                                }

                                // Track 20ms frame speech activity
                                val frameLen = (sampleRate / 50).coerceAtLeast(160)
                                var pos = 0
                                while (pos + frameLen <= monoCount) {
                                    var frameEnergy = 0.0
                                    for (k in pos until (pos + frameLen)) {
                                        val sNorm = mono[k].toDouble() / 32768.0
                                        frameEnergy += sNorm * sNorm
                                    }
                                    val frameRms = sqrt(frameEnergy / frameLen)
                                    totalFrames++
                                    if (frameRms > 0.015) activeFrames++
                                    pos += frameLen
                                }

                                // Resample mono -> 16000 Hz 16-bit LE PCM
                                if (writtenSamples < maxSamplesOut && monoCount > 0) {
                                    val outCount = ((monoCount.toLong() * TARGET_SAMPLE_RATE) / sampleRate.coerceAtLeast(8000)).toInt().coerceAtLeast(1)
                                    outBuf.reset()
                                    for (j in 0 until outCount) {
                                        if (writtenSamples >= maxSamplesOut) break
                                        val srcPos = (j.toDouble() * sampleRate) / TARGET_SAMPLE_RATE
                                        val i0 = srcPos.toInt().coerceIn(0, monoCount - 1)
                                        val i1 = (i0 + 1).coerceIn(0, monoCount - 1)
                                        val frac = srcPos - i0
                                        val valDouble = mono[i0] * (1.0 - frac) + mono[i1] * frac
                                        val s = valDouble.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                        outBuf.write(s and 0xFF)
                                        outBuf.write((s shr 8) and 0xFF)
                                        writtenSamples++
                                    }
                                    fos.write(outBuf.toByteArray())
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }

            val durSec = (totalPcmSamples / sampleRate.coerceAtLeast(8000)).toInt().coerceAtLeast(1)
            val rms = if (totalPcmSamples > 0) sqrt(sumSquares / totalPcmSamples) else 0.0
            val rmsDb = if (rms > 1e-6) (20.0 * log10(rms)).toInt() else -60
            val ratio = if (totalFrames > 0) activeFrames.toDouble() / totalFrames else 0.0
            val validPcm = if (cacheOut.exists() && cacheOut.length() >= 1600) cacheOut else null
            if (validPcm == null) cacheOut.delete()
            DecodedPcmResult(validPcm, durSec, rmsDb, ratio)
        } catch (_: Exception) {
            try { cacheOut.delete() } catch (_: Exception) {}
            DecodedPcmResult(null, 0, -60, 0.0)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    fun isPackageInstalled(context: Context, pkg: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(pkg, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun findGoogleRecognitionServiceComponent(context: Context): ComponentName? {
        val pm = context.packageManager

        fun queryWithIntent(intent: Intent): List<android.content.pm.ResolveInfo> {
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentServices(intent, 0)
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        // 1. Direct query explicitly scoped to com.google.android.tts ("Speech Recognition & Synthesis from Google")
        val directGoogleServices = queryWithIntent(
            Intent("android.speech.RecognitionService").setPackage("com.google.android.tts")
        )
        directGoogleServices.firstOrNull()?.serviceInfo?.let { svc ->
            return ComponentName(svc.packageName, svc.name)
        }

        // 2. Fallback: known GoogleTTSRecognitionService component if package is installed
        if (isPackageInstalled(context, "com.google.android.tts")) {
            val knownComp = ComponentName(
                "com.google.android.tts",
                "com.google.android.apps.speech.tts.googletts.service.GoogleTTSRecognitionService"
            )
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getServiceInfo(knownComp, PackageManager.ComponentInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getServiceInfo(knownComp, 0)
                }
                return knownComp
            } catch (_: Exception) {
            }
        }

        // 3. General query across installed RecognitionServices in preferred order
        val allServices = queryWithIntent(Intent("android.speech.RecognitionService"))
        val preferredOrder = listOf(
            "com.google.android.tts",
            "com.google.android.as",
            "com.google.android.googlequicksearchbox"
        )
        for (pkg in preferredOrder) {
            val svc = allServices.firstOrNull { it.serviceInfo?.packageName == pkg }?.serviceInfo
            if (svc != null) return ComponentName(svc.packageName, svc.name)
        }
        val first = allServices.firstOrNull()?.serviceInfo
        return if (first != null) ComponentName(first.packageName, first.name) else null
    }

    fun inspectGoogleSpeechServices(
        context: Context,
        store: BotConfigStore? = null,
        onResult: (SpeechEngineStatus) -> Unit
    ) {
        val appCtx = context.applicationContext
        val googleTts = isPackageInstalled(appCtx, "com.google.android.tts")
        val sysIntel = isPackageInstalled(appCtx, "com.google.android.as")
        val boundComp = findGoogleRecognitionServiceComponent(appCtx)
        val boundLabel = boundComp?.flattenToShortString().orEmpty()
        val anySys = SpeechRecognizer.isRecognitionAvailable(appCtx)
        val onDeviceOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appCtx)
        } else {
            false
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val summary = buildString {
                append("Google Speech App: ${if (googleTts) "Installed ✅" else "Not Installed ⚠️"}")
                append(" · Bridge: ${boundLabel.ifBlank { "Default" }}")
                append(" · Android <13 uses Google Voice Input / Whisper URL for files.")
            }
            val st = SpeechEngineStatus(googleTts, sysIntel, false, anySys, boundLabel, emptyList(), emptyList(), false, false, summary)
            store?.saveSpeechConnectionStatus(boundComp?.packageName.orEmpty(), summary)
            Handler(Looper.getMainLooper()).post { onResult(st) }
            return
        }

        Handler(Looper.getMainLooper()).post {
            fun runSupportProbe(useDirectBound: Boolean, allowFallbackOnError: Boolean) {
                val activeRecognizer = try {
                    if (useDirectBound && boundComp != null) {
                        SpeechRecognizer.createSpeechRecognizer(appCtx, boundComp)
                    } else {
                        createFallbackSystemRecognizer(appCtx, onDeviceOk)
                    }
                } catch (e: Exception) {
                    if (allowFallbackOnError && onDeviceOk) {
                        runSupportProbe(useDirectBound = false, allowFallbackOnError = false)
                        return
                    }
                    val summary = "Speech bridge error: ${e.message}"
                    onResult(SpeechEngineStatus(googleTts, sysIntel, onDeviceOk, anySys, boundLabel, emptyList(), emptyList(), false, false, summary))
                    return
                }
                if (activeRecognizer == null) {
                    val summary = "Google Speech App: ${if (googleTts) "Installed" else "Not Installed"} · No RecognitionService found."
                    val st = SpeechEngineStatus(googleTts, sysIntel, onDeviceOk, anySys, boundLabel, emptyList(), emptyList(), false, false, summary)
                    store?.saveSpeechConnectionStatus("", summary)
                    onResult(st)
                    return
                }
                try {
                    val probeIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                    }
                    activeRecognizer.checkRecognitionSupport(
                        probeIntent,
                        speechExecutor,
                        object : RecognitionSupportCallback {
                            override fun onSupportResult(support: RecognitionSupport) {
                                val installed = support.installedOnDeviceLanguages
                                val pending = support.pendingOnDeviceLanguages
                                val supported = support.supportedOnDeviceLanguages
                                val bnReady = installed.any { it.startsWith("bn", ignoreCase = true) }
                                val bnPending = !bnReady && pending.any { it.startsWith("bn", ignoreCase = true) }
                                val bnOfflineOffered = supported.any { it.startsWith("bn", ignoreCase = true) }
                                val enReady = installed.any { it.startsWith("en", ignoreCase = true) }
                                val bnHybridReady = !bnReady && !bnOfflineOffered && (googleTts || sysIntel || anySys)
                                val bridgePkg = if (useDirectBound && boundComp != null) boundComp.packageName else "system-ondevice"
                                val bnStatusText = when {
                                    bnReady -> "Connected ✅"
                                    bnPending -> "Downloading ⏳"
                                    bnHybridReady -> "Hybrid Connected ✅ (Google Live)"
                                    else -> "Needs Download ⬇️"
                                }
                                val summary = buildString {
                                    append("Google Speech: ${if (googleTts) "Installed ✅" else if (sysIntel) "System AI ✅" else "Missing ⚠️"}")
                                    append(" · Bridge: ${if (bridgePkg == "com.google.android.tts") "Direct Google TTS ✅" else boundLabel.ifBlank { bridgePkg }}")
                                    append(" · Bangla(bn-BD): $bnStatusText")
                                    append(" · English(en-US): ${if (enReady) "Connected ✅" else "Needs Download ⬇️"}")
                                }
                                val st = SpeechEngineStatus(
                                    googleTtsInstalled = googleTts,
                                    sysIntelInstalled = sysIntel,
                                    onDeviceAvailable = onDeviceOk,
                                    anyRecognitionAvailable = anySys,
                                    boundServiceComponent = if (bridgePkg == "com.google.android.tts") boundLabel else "$boundLabel (fallback:$bridgePkg)",
                                    installedOfflineLanguages = installed,
                                    supportedOfflineLanguages = supported,
                                    banglaOfflineReady = bnReady,
                                    englishOfflineReady = enReady,
                                    summaryText = summary,
                                    banglaHybridReady = bnHybridReady
                                )
                                store?.saveSpeechConnectionStatus(boundComp?.packageName.orEmpty(), summary)
                                Handler(Looper.getMainLooper()).post {
                                    try { activeRecognizer.destroy() } catch (_: Exception) {}
                                    onResult(st)
                                }
                            }

                            override fun onError(error: Int) {
                                Handler(Looper.getMainLooper()).post {
                                    try { activeRecognizer.destroy() } catch (_: Exception) {}
                                    if (allowFallbackOnError && (onDeviceOk || anySys)) {
                                        runSupportProbe(useDirectBound = false, allowFallbackOnError = false)
                                        return@post
                                    }
                                    val summary = "Google Speech: ${if (googleTts) "Installed ✅" else "Missing ⚠️"} · Bridge: ${boundLabel.ifBlank { "Default" }} (Code $error — tap 'Google Speech App / Voice Input' to set default)"
                                    val st = SpeechEngineStatus(googleTts, sysIntel, onDeviceOk, anySys, boundLabel, emptyList(), emptyList(), false, false, summary, false)
                                    store?.saveSpeechConnectionStatus(boundComp?.packageName.orEmpty(), summary)
                                    onResult(st)
                                }
                            }
                        }
                    )
                } catch (e: Exception) {
                    try { activeRecognizer.destroy() } catch (_: Exception) {}
                    if (allowFallbackOnError && (onDeviceOk || anySys)) {
                        runSupportProbe(useDirectBound = false, allowFallbackOnError = false)
                        return
                    }
                    val summary = "Speech check error: ${e.message}"
                    onResult(SpeechEngineStatus(googleTts, sysIntel, onDeviceOk, anySys, boundLabel, emptyList(), emptyList(), false, false, summary, false))
                }
            }

            runSupportProbe(useDirectBound = boundComp != null, allowFallbackOnError = true)
        }
    }

    fun downloadOfflineSpeechPack(
        context: Context,
        localeTag: String,
        store: BotConfigStore? = null,
        onProgress: (Int, String) -> Unit,
        onDone: (Boolean, String) -> Unit
    ) {
        val progressCb = onProgress
        val doneCb = onDone
        val appCtx = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            doneCb(false, "In-app model download requires Android 13+. Opening Google Speech installer instead.")
            openOfflineSpeechPackSettings(appCtx)
            return
        }
        val boundComp = findGoogleRecognitionServiceComponent(appCtx)
        val googleTts = isPackageInstalled(appCtx, "com.google.android.tts")
        val onDeviceOk = SpeechRecognizer.isOnDeviceRecognitionAvailable(appCtx)
        val anySys = SpeechRecognizer.isRecognitionAvailable(appCtx)
        if (!googleTts && !onDeviceOk && !anySys && boundComp == null) {
            doneCb(false, "Speech Recognition & Synthesis from Google (com.google.android.tts) is not installed.")
            return
        }

        val langPrefix = localeTag.substringBefore('-').lowercase(Locale.US)
        Handler(Looper.getMainLooper()).post {
            val dlIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }

            fun completeWithHybridMode(reasonNote: String) {
                inspectGoogleSpeechServices(appCtx, store) { st ->
                    progressCb(100, "$localeTag Google Speech connected ($reasonNote)!")
                    val okMsg = "✅ Google Speech ($localeTag) কানেক্টেড!\n" +
                        "• Android-এ Google $localeTag-এর জন্য আলাদা অফলাইন STT প্যাক দেয় না, তাই বট স্বয়ংক্রিয়ভাবে Google Live Bangla ($localeTag · 0 Gemini Token) + API মোডে Gemini Audio ব্যবহার করবে।\n" +
                        st.summaryText
                    doneCb(true, okMsg)
                }
            }

            fun startDownloadPass(useDirectBound: Boolean, allowFallbackOnError: Boolean) {
                val recognizer = try {
                    if (useDirectBound && boundComp != null) {
                        SpeechRecognizer.createSpeechRecognizer(appCtx, boundComp)
                    } else {
                        createFallbackSystemRecognizer(appCtx, onDeviceOk)
                    }
                } catch (_: Exception) {
                    null
                }
                if (recognizer == null) {
                    if (allowFallbackOnError && (onDeviceOk || anySys)) {
                        startDownloadPass(useDirectBound = false, allowFallbackOnError = false)
                        return
                    }
                    doneCb(false, "No RecognitionService available on this device.")
                    return
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    progressCb(10, "Connecting directly to Google Speech (${boundComp?.packageName ?: "system"}) for $localeTag...")
                    try {
                        recognizer.triggerModelDownload(
                            dlIntent,
                            speechExecutor,
                            object : ModelDownloadListener {
                                override fun onProgress(completedPercent: Int) {
                                    Handler(Looper.getMainLooper()).post {
                                        progressCb(completedPercent.coerceIn(5, 99), "Downloading $localeTag offline pack ($completedPercent%)...")
                                    }
                                }

                                override fun onSuccess() {
                                    Handler(Looper.getMainLooper()).post {
                                        try { recognizer.destroy() } catch (_: Exception) {}
                                        inspectGoogleSpeechServices(appCtx, store) { st ->
                                            progressCb(100, "$localeTag pack downloaded & connected to Google Speech!")
                                            doneCb(true, "✅ $localeTag offline speech pack downloaded and connected!\n${st.summaryText}")
                                        }
                                    }
                                }

                                override fun onScheduled() {
                                    Handler(Looper.getMainLooper()).post {
                                        try { recognizer.destroy() } catch (_: Exception) {}
                                        progressCb(60, "$localeTag download scheduled by Google Speech Services...")
                                        doneCb(true, "⏳ Google Speech scheduled $localeTag pack download (keep internet ON, then tap Check & Connect).")
                                    }
                                }

                                override fun onError(error: Int) {
                                    Handler(Looper.getMainLooper()).post {
                                        try { recognizer.destroy() } catch (_: Exception) {}
                                        if (allowFallbackOnError && (onDeviceOk || anySys)) {
                                            progressCb(15, "Retrying $localeTag check via system recognizer...")
                                            startDownloadPass(useDirectBound = false, allowFallbackOnError = false)
                                            return@post
                                        }
                                        if ((error == 12 || error == 13) && langPrefix == "bn" && (googleTts || anySys)) {
                                            completeWithHybridMode("Hybrid Online Google Speech")
                                            return@post
                                        }
                                        doneCb(false, "Download error ($error) for $localeTag. Tap 'Google Speech App / Voice Input' to select Google Speech & Synthesis, or 'Open Google Speech Bangla Pack Installer'.")
                                    }
                                }
                            }
                        )
                    } catch (e: Exception) {
                        try { recognizer.destroy() } catch (_: Exception) {}
                        if (allowFallbackOnError && (onDeviceOk || anySys)) {
                            startDownloadPass(useDirectBound = false, allowFallbackOnError = false)
                            return
                        }
                        doneCb(false, "Download error: ${e.message}")
                    }
                } else {
                    try {
                        recognizer.triggerModelDownload(dlIntent)
                        try { recognizer.destroy() } catch (_: Exception) {}
                        progressCb(80, "Triggered Google Speech download for $localeTag...")
                        doneCb(true, "✅ Triggered Google Speech download for $localeTag. Wait a few seconds and tap Check & Connect.")
                    } catch (e: Exception) {
                        try { recognizer.destroy() } catch (_: Exception) {}
                        if (allowFallbackOnError && (onDeviceOk || anySys)) {
                            startDownloadPass(useDirectBound = false, allowFallbackOnError = false)
                            return
                        }
                        doneCb(false, "Trigger failed: ${e.message}")
                    }
                }
            }

            // Probe checkRecognitionSupport first so unsupported offline packs (like bn-BD on Error 12) connect cleanly in Hybrid Mode
            progressCb(8, "Checking Google Speech support for $localeTag...")
            val probeRec = try {
                if (boundComp != null) SpeechRecognizer.createSpeechRecognizer(appCtx, boundComp)
                else createFallbackSystemRecognizer(appCtx, onDeviceOk)
            } catch (_: Exception) {
                null
            }
            if (probeRec == null) {
                startDownloadPass(useDirectBound = false, allowFallbackOnError = false)
                return@post
            }
            try {
                probeRec.checkRecognitionSupport(
                    dlIntent,
                    speechExecutor,
                    object : RecognitionSupportCallback {
                        override fun onSupportResult(support: RecognitionSupport) {
                            Handler(Looper.getMainLooper()).post {
                                try { probeRec.destroy() } catch (_: Exception) {}
                                val installed = support.installedOnDeviceLanguages
                                val supported = support.supportedOnDeviceLanguages
                                if (installed.any { it.startsWith(langPrefix, ignoreCase = true) }) {
                                    inspectGoogleSpeechServices(appCtx, store) { st ->
                                        progressCb(100, "$localeTag already installed & connected!")
                                        doneCb(true, "✅ $localeTag pack already installed & connected!\n${st.summaryText}")
                                    }
                                    return@post
                                }
                                val offlineOffered = supported.any { it.startsWith(langPrefix, ignoreCase = true) }
                                if (!offlineOffered && langPrefix == "bn") {
                                    completeWithHybridMode("Hybrid Live Bangla")
                                    return@post
                                }
                                startDownloadPass(useDirectBound = boundComp != null, allowFallbackOnError = true)
                            }
                        }

                        override fun onError(error: Int) {
                            Handler(Looper.getMainLooper()).post {
                                try { probeRec.destroy() } catch (_: Exception) {}
                                startDownloadPass(useDirectBound = boundComp != null, allowFallbackOnError = true)
                            }
                        }
                    }
                )
            } catch (_: Exception) {
                try { probeRec.destroy() } catch (_: Exception) {}
                startDownloadPass(useDirectBound = boundComp != null, allowFallbackOnError = true)
            }
        }
    }

    fun openGoogleSpeechPlayStoreOrSettings(context: Context): String {
        val installed = isPackageInstalled(context, "com.google.android.tts")
        val intents = if (installed) {
            listOf(
                Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
                Intent("com.android.settings.TTS_SETTINGS"),
                Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage("com.google.android.tts"),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:com.google.android.tts"))
            )
        } else {
            listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.tts")),
                Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.tts")),
                Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
            )
        }
        for (i in intents) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
                return if (installed) {
                    "Select 'Speech Recognition & Synthesis from Google' in Voice Input / TTS Settings."
                } else {
                    "Opened Play Store for Speech Recognition & Synthesis from Google."
                }
            } catch (_: Exception) {
            }
        }
        return "Could not open Google Speech settings or Play Store on this ROM."
    }

    fun openOfflineSpeechPackSettings(context: Context): String {
        val candidates = listOf(
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage("com.google.android.tts"),
            Intent().setClassName("com.google.android.tts", "com.google.android.tts.local.voicepack.ui.VoiceDataInstallActivity"),
            Intent().setClassName("com.google.android.tts", "com.google.android.apps.speech.tts.googletts.settings.OfflineSpeechRecognitionSettingsActivity"),
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:com.google.android.tts")),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (i in candidates) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (i.resolveActivity(context.packageManager) != null) {
                    context.startActivity(i)
                    return "Opened Speech Recognition & Synthesis from Google language downloader."
                }
            } catch (_: Exception) {
            }
        }
        for (i in candidates) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
                return "Opened Google Speech Pack Settings."
            } catch (_: Exception) {
            }
        }
        return "Could not open Google Speech pack settings."
    }

    private fun createFallbackSystemRecognizer(
        appCtx: Context,
        onDeviceOk: Boolean
    ): SpeechRecognizer? {
        if (onDeviceOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return SpeechRecognizer.createOnDeviceSpeechRecognizer(appCtx)
            } catch (_: Exception) {
            }
        }
        return try {
            if (SpeechRecognizer.isRecognitionAvailable(appCtx)) SpeechRecognizer.createSpeechRecognizer(appCtx) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun findSecondaryRecognizerComponents(context: Context, primary: ComponentName?): List<ComponentName> {
        val pm = context.packageManager
        val list = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentServices(Intent("android.speech.RecognitionService"), PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentServices(Intent("android.speech.RecognitionService"), 0)
            }
        } catch (_: Exception) {
            emptyList()
        }
        return list.mapNotNull { ri ->
            val si = ri.serviceInfo ?: return@mapNotNull null
            ComponentName(si.packageName, si.name)
        }.filter { it != primary }
    }

    private fun transcribeWithAndroidSpeechRecognizer(
        context: Context,
        pcmFile: File,
        preferOffline: Boolean
    ): Pair<String, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "" to "api_lt_33"
        val appCtx = context.applicationContext
        val onDeviceOk = SpeechRecognizer.isOnDeviceRecognitionAvailable(appCtx)
        val boundComp = findGoogleRecognitionServiceComponent(appCtx)
        val secondaryComps = findSecondaryRecognizerComponents(appCtx, boundComp)
        val sysOk = SpeechRecognizer.isRecognitionAvailable(appCtx)
        if (!onDeviceOk && !sysOk && boundComp == null) return "" to "no_stt_service"

        val errors = mutableListOf<String>()
        val candidates = mutableListOf<Triple<ComponentName?, Boolean, Boolean>>()
        // Prioritize online/hybrid bn-BD on GoogleTTS + secondary Google App + system default, plus offline en-US
        if (boundComp != null) {
            if (preferOffline) candidates.add(Triple(boundComp, false, true))
            candidates.add(Triple(boundComp, false, false))
        }
        for (sec in secondaryComps.take(2)) {
            candidates.add(Triple(sec, false, false))
        }
        if (sysOk) {
            candidates.add(Triple(null, false, false))
        }
        if (onDeviceOk) {
            candidates.add(Triple(null, true, true))
        }

        val languages = listOf("bn-BD", "en-US")
        for ((comp, useOnDev, offlineFlag) in candidates) {
            for (lang in languages) {
                // Skip offline-strict bn-BD pass unless needed since en-US is usually the offline model
                if (offlineFlag && lang == "bn-BD" && comp == boundComp) continue
                val (out, errCode) = runSingleRecognizerPass(appCtx, pcmFile, lang, useOnDev, comp, offlineFlag)
                if (out.isNotBlank()) return out to ""
                if (errCode > 0) errors.add("${comp?.packageName?.substringAfterLast('.') ?: "sys"}($lang)=err$errCode")
            }
        }
        return "" to errors.distinct().take(4).joinToString(",")
    }

    private fun runSingleRecognizerPass(
        appCtx: Context,
        pcmFile: File,
        localeTag: String,
        useOnDevice: Boolean,
        boundComp: ComponentName?,
        preferOffline: Boolean
    ): Pair<String, Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "" to 0
        val latch = CountDownLatch(1)
        val resultRef = AtomicReference("")
        val errorRef = AtomicReference(0)
        val mainHandler = Handler(Looper.getMainLooper())
        val recognizerRef = AtomicReference<SpeechRecognizer?>(null)
        val pfdRef = AtomicReference<ParcelFileDescriptor?>(null)

        mainHandler.post {
            try {
                val activePfd = ParcelFileDescriptor.open(pcmFile, ParcelFileDescriptor.MODE_READ_ONLY)
                pfdRef.set(activePfd)
                val activeRecognizer = if (boundComp != null) {
                    SpeechRecognizer.createSpeechRecognizer(appCtx, boundComp)
                } else {
                    createFallbackSystemRecognizer(appCtx, useOnDevice)
                }
                if (activeRecognizer == null) {
                    latch.countDown()
                    return@post
                }
                recognizerRef.set(activeRecognizer)
                activeRecognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        errorRef.set(error)
                        latch.countDown()
                    }
                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        resultRef.set(list?.firstOrNull()?.trim().orEmpty())
                        latch.countDown()
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        if (resultRef.get().isBlank()) {
                            val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val candidate = list?.firstOrNull()?.trim().orEmpty()
                            if (candidate.isNotBlank()) resultRef.set(candidate)
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, activePfd)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, TARGET_SAMPLE_RATE)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                activeRecognizer.startListening(intent)
            } catch (_: Exception) {
                latch.countDown()
            }
        }

        try {
            latch.await(11, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
        } finally {
            mainHandler.post {
                val rec = recognizerRef.getAndSet(null)
                val fd = pfdRef.getAndSet(null)
                try { rec?.stopListening() } catch (_: Exception) {}
                try { rec?.destroy() } catch (_: Exception) {}
                try { fd?.close() } catch (_: Exception) {}
            }
        }
        return resultRef.get().trim() to errorRef.get()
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

    fun hasRecordAudioPermission(context: Context): Boolean {
        return try {
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
    }

    fun stopSpeaking() {
        ttsPendingCallbackRef.set(null)
        try {
            previewTts?.stop()
        } catch (_: Exception) {
        }
    }

    fun speakLocalPreview(context: Context, text: String) {
        speakAsync(context, text, null)
    }

    fun speakAsync(context: Context, rawText: String, onDone: (() -> Unit)? = null) {
        val clean = sanitizeForSpeech(rawText)
        if (clean.isEmpty()) {
            onDone?.let { mainUiHandler.post(it) }
            return
        }
        val appCtx = context.applicationContext
        val googleTtsInstalled = isPackageInstalled(appCtx, "com.google.android.tts")
        ttsPendingCallbackRef.set(onDone)
        val uttId = "wanexus_tts_${System.currentTimeMillis()}"

        fun dispatchSpeak(tts: TextToSpeech) {
            try {
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        val cb = ttsPendingCallbackRef.getAndSet(null) ?: return
                        mainUiHandler.post(cb)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        val cb = ttsPendingCallbackRef.getAndSet(null) ?: return
                        mainUiHandler.post(cb)
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        val cb = ttsPendingCallbackRef.getAndSet(null) ?: return
                        mainUiHandler.post(cb)
                    }
                })
                tts.language = Locale("bn", "BD")
                tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, uttId)
            } catch (_: Exception) {
                val cb = ttsPendingCallbackRef.getAndSet(null)
                if (cb != null) mainUiHandler.post(cb)
            }
        }

        try {
            val existing = previewTts
            if (existing != null && ttsReady) {
                dispatchSpeak(existing)
                return
            }
            val listener = TextToSpeech.OnInitListener { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    previewTts?.let { dispatchSpeak(it) }
                } else {
                    ttsReady = false
                    val cb = ttsPendingCallbackRef.getAndSet(null)
                    if (cb != null) mainUiHandler.post(cb)
                }
            }
            previewTts = if (googleTtsInstalled) {
                TextToSpeech(appCtx, listener, "com.google.android.tts")
            } else {
                TextToSpeech(appCtx, listener)
            }
        } catch (_: Exception) {
            val cb = ttsPendingCallbackRef.getAndSet(null)
            if (cb != null) mainUiHandler.post(cb)
        }
    }

    private fun sanitizeForSpeech(raw: String): String {
        return raw
            .replace(Regex("""[*_`~#>•|]"""), " ")
            .replace(Regex("""https?://\S+"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .take(420)
    }

    fun cancelLiveVoiceCommand() {
        mainUiHandler.post {
            try {
                liveRecognizer?.stopListening()
            } catch (_: Exception) {
            }
            try {
                liveRecognizer?.destroy()
            } catch (_: Exception) {
            }
            liveRecognizer = null
        }
    }

    fun listenLiveVoiceCommand(
        context: Context,
        localeTag: String = "bn-BD",
        onPartial: (String) -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!hasRecordAudioPermission(context)) {
            onError("মাইক্রোফোন (RECORD_AUDIO) পারমিশন দিন।")
            return
        }
        mainUiHandler.post {
            try {
                liveRecognizer?.destroy()
            } catch (_: Exception) {
            }
            liveRecognizer = null

            val appCtx = context.applicationContext
            if (!SpeechRecognizer.isRecognitionAvailable(appCtx)) {
                onError("এই ফোনে Speech Recognition সার্ভিস পাওয়া যায়নি।")
                return@post
            }

            try {
                val recognizer = SpeechRecognizer.createSpeechRecognizer(appCtx)
                liveRecognizer = recognizer
                var delivered = false
                var latestPartial = ""
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(partialResults: Bundle?) {
                        val txt = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim().orEmpty()
                        if (txt.isNotBlank()) {
                            latestPartial = txt
                            onPartial(txt)
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        if (delivered) return
                        delivered = true
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim().orEmpty().ifBlank { latestPartial }
                        try { recognizer.destroy() } catch (_: Exception) {}
                        if (liveRecognizer === recognizer) liveRecognizer = null
                        if (spoken.isNotBlank()) {
                            onResult(spoken)
                        } else {
                            onError("কোনো কথা শোনা যায়নি—আবার চেষ্টা করুন।")
                        }
                    }
                    override fun onError(error: Int) {
                        if (delivered) return
                        delivered = true
                        if (latestPartial.isNotBlank() && error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            try { recognizer.destroy() } catch (_: Exception) {}
                            if (liveRecognizer === recognizer) liveRecognizer = null
                            onResult(latestPartial)
                            return
                        }
                        val errMsg = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> "মাইক্রোফোন অডিও এরর।"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "মাইক্রোফোন পারমিশন নেই।"
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "স্পিচ নেটওয়ার্ক সমস্যা (অফলাইন বাংলা প্যাক ডাউনলোড করুন)।"
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "স্পষ্ট কথা বোঝা যায়নি—আবার বলুন।"
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "স্পিচ ইঞ্জিন ব্যস্ত—এক সেকেন্ড পর চেষ্টা করুন।"
                            else -> "ভয়েস এরর কোড: $error"
                        }
                        try { recognizer.destroy() } catch (_: Exception) {}
                        if (liveRecognizer === recognizer) liveRecognizer = null
                        onError(errMsg)
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                }
                recognizer.startListening(intent)
            } catch (e: Exception) {
                onError("ভয়েস লিসেনার চালু করা যায়নি: ${e.message}")
            }
        }
    }

    fun parseSpokenConfirmationDecision(rawText: String, maxOptions: Int): SpokenDecision {
        val clean = SelfChatCopilot.banglaDigitsToAscii(rawText.trim().lowercase())
            .replace(Regex("""[।,.!?]"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        if (clean.isEmpty()) return SpokenDecision("none")

        if (Regex("""^(?:না|থাক|বাদ|বাদ দাও|বাতিল|বাতিল করো|ক্যান্সেল|ক্যানসেল|বন্ধ|বন্ধ করো|স্টপ|no|nope|cancel|abort|stop|don'?t)$""").matches(clean) ||
            Regex("""(?:বাদ\s*দাও|বাতিল\s*কর|ক্যান্সেল\s*কর|পাঠাবা\s*না|কল\s*দিও\s*না|cancel\s*it)""").containsMatchIn(clean)
        ) {
            return SpokenDecision("cancel")
        }

        if (maxOptions > 0) {
            val numMatch = Regex("""^(?:নম্বর\s*|নাম্বার\s*|অপশন\s*|option\s*|number\s*|#)?(\d{1,2})(?:\s*(?:নম্বর|নাম্বার|টা|টি|no|number))?$""").find(clean)
            if (numMatch != null) {
                val n = numMatch.groupValues[1].toIntOrNull() ?: -1
                if (n in 1..maxOptions) {
                    return SpokenDecision("select", n - 1)
                }
            }
            val wordPairs = listOf(
                0 to Regex("""^(?:এক|১ম|প্রথম|প্রথমটা|একেরটা|first|one)(?:\s*(?:নম্বর|নাম্বার|টা|টি))?$"""),
                1 to Regex("""^(?:দুই|২য়|দ্বিতীয়|দ্বিতীয়|দুইয়েরটা|দুইটা|second|two)(?:\s*(?:নম্বর|নাম্বার|টা|টি))?$"""),
                2 to Regex("""^(?:তিন|৩য়|তৃতীয়|তৃতীয়|তিনটা|third|three)(?:\s*(?:নম্বর|নাম্বার|টা|টি))?$"""),
                3 to Regex("""^(?:চার|৪র্থ|চতুর্থ|চারটা|fourth|four)(?:\s*(?:নম্বর|নাম্বার|টা|টি))?$"""),
                4 to Regex("""^(?:পাঁচ|পাচ|৫ম|পঞ্চম|পাঁচটা|fifth|five)(?:\s*(?:নম্বর|নাম্বার|টা|টি))?$"""),
                5 to Regex("""^(?:ছয়|ছয়|৬ষ্ঠ|ষষ্ঠ|ছয়টা|sixth|six)(?:\s*(?:নম্বর|নাম্বার|টা|টি))?$"""),
                6 to Regex("""^(?:সাত|৭ম|সপ্তম|সাতটা|seventh|seven)(?:\s*(?:নম্বর|নাম্বার|টা|টি))?$"""),
                7 to Regex("""^(?:আট|৮ম|অষ্টম|আটটা|eighth|eight)(?:\s*(?:নম্বর|নাম্বার|টা|টি))?$""")
            )
            for ((idx, pat) in wordPairs) {
                if (idx < maxOptions && pat.matches(clean)) {
                    return SpokenDecision("select", idx)
                }
            }
        }

        if (Regex("""^(?:হ্যাঁ|হ্যা|হাঁ|জি|জ্বি|ঠিক আছে|ওকে|দাও|করো|কর|পাঠাও|পাঠিয়ে দাও|পাঠিয়ে দাও|কল দাও|ডিলিট করো|কনফার্ম|নিশ্চিত|yes|yeah|yep|ok|okay|confirm|proceed|do it|send|call)$""").matches(clean)) {
            return SpokenDecision("confirm")
        }
        return SpokenDecision("none")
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
