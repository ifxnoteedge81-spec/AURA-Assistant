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

    fun start() {
        synchronized(lock) {
            if (running) return
            running = true

            try {
                val session = MediaSession(context.applicationContext, "WaNexusKeepAliveSession").apply {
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

            try {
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

                val track = builder.build()
                track.setVolume(0.0f)
                track.play()
                audioTrack = track

                val silenceChunk = ByteArray(1600)
                feederThread = Thread {
                    while (running) {
                        try {
                            val written = track.write(silenceChunk, 0, silenceChunk.size)
                            if (written < 0) break
                        } catch (_: Throwable) {
                            break
                        }
                    }
                }.apply {
                    name = "WaNexus-AudioKeepAlive"
                    isDaemon = true
                    start()
                }
            } catch (_: Throwable) {
                stopLocked()
            }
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

        try {
            audioTrack?.apply {
                pause()
                flush()
                stop()
                release()
            }
        } catch (_: Exception) {
        }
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
