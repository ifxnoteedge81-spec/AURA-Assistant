package com.personal.utility

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build

class KeepAliveAudioEngine(private val context: Context) {

    private val lock = Any()

    @Volatile
    private var running = false
    private var mediaSession: MediaSession? = null
    private var audioTrack: AudioTrack? = null
    private var feederThread: Thread? = null

    fun isRunning(): Boolean = running && feederThread?.isAlive == true

    fun start() {
        synchronized(lock) {
            if (running && feederThread?.isAlive == true) return
            stopLocked()
            running = true

            try {
                val session = MediaSession(context.applicationContext, "WaNexusKeepAliveSession").apply {
                    setCallback(object : MediaSession.Callback() {})
                    setPlaybackState(
                        PlaybackState.Builder()
                            .setState(PlaybackState.STATE_PLAYING, 0L, 1.0f)
                            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE)
                            .build()
                    )
                    isActive = true
                }
                mediaSession = session
            } catch (_: Exception) {
            }

            feederThread = Thread {
                val silenceChunk = ByteArray(1600)
                var currentTrack: AudioTrack? = null
                try {
                    while (running && !Thread.currentThread().isInterrupted) {
                        if (currentTrack == null) {
                            currentTrack = buildSilentTrack()
                            synchronized(lock) {
                                audioTrack = currentTrack
                            }
                            if (currentTrack == null) {
                                Thread.sleep(1500L)
                                continue
                            }
                        }
                        try {
                            val written = currentTrack.write(silenceChunk, 0, silenceChunk.size)
                            if (written < 0) {
                                releaseTrackSafely(currentTrack)
                                currentTrack = null
                                synchronized(lock) {
                                    audioTrack = null
                                }
                                Thread.sleep(500L)
                            }
                        } catch (_: InterruptedException) {
                            break
                        } catch (_: Throwable) {
                            releaseTrackSafely(currentTrack)
                            currentTrack = null
                            synchronized(lock) {
                                audioTrack = null
                            }
                            Thread.sleep(500L)
                        }
                    }
                } catch (_: InterruptedException) {
                } finally {
                    releaseTrackSafely(currentTrack)
                    synchronized(lock) {
                        if (audioTrack === currentTrack) {
                            audioTrack = null
                        }
                        running = false
                    }
                }
            }.apply {
                name = "WaNexus-AudioKeepAlive"
                isDaemon = true
                start()
            }
        }
    }

    private fun buildSilentTrack(): AudioTrack? {
        return try {
            val sampleRate = 8000
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(1600)
            val bufSize = (minBuf * 2).coerceAtLeast(3200)

            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            val builder = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_POWER_SAVING)
            }

            builder.build().apply {
                setVolume(0.0f)
                play()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun releaseTrackSafely(track: AudioTrack?) {
        if (track == null) return
        try {
            track.pause()
        } catch (_: Exception) {
        }
        try {
            track.flush()
        } catch (_: Exception) {
        }
        try {
            track.stop()
        } catch (_: Exception) {
        }
        try {
            track.release()
        } catch (_: Exception) {
        }
    }

    fun stop() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        running = false
        try {
            feederThread?.interrupt()
        } catch (_: Exception) {
        }
        feederThread = null

        releaseTrackSafely(audioTrack)
        audioTrack = null

        try {
            mediaSession?.apply {
                setPlaybackState(
                    PlaybackState.Builder()
                        .setState(PlaybackState.STATE_STOPPED, 0L, 1.0f)
                        .build()
                )
                isActive = false
                release()
            }
        } catch (_: Exception) {
        }
        mediaSession = null
    }
}
