package com.demalet.minitransport

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.demalet.minitransport.core.Synth
import kotlin.concurrent.thread

/** Envoie le synthetiseur vers la sortie audio, sur son propre fil. */
class Sound(private val synth: Synth) {
    @Volatile private var running = false
    private var worker: Thread? = null

    fun start() {
        if (running) return
        running = true
        worker = thread(name = "son", priority = Thread.MAX_PRIORITY) {
            val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(48000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            val min = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(format).setBufferSizeInBytes(maxOf(min, 480 * 8 * 4))
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
            }.getOrNull() ?: run { running = false; return@thread }
            try {
                track.play()
                val block = FloatArray(480 * 2)
                while (running) {
                    synth.render(block)
                    if (track.write(block, 0, block.size, AudioTrack.WRITE_BLOCKING) < 0) break
                }
                track.pause()
                track.flush()
            } finally {
                track.release()
                running = false
            }
        }
    }

    fun stop() {
        running = false
        worker?.join(300)
        worker = null
    }
}
