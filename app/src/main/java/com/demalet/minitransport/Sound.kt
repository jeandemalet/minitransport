package com.demalet.minitransport

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import com.demalet.minitransport.core.Synth
import kotlin.concurrent.thread

/** Envoie le synthetiseur vers la sortie audio, sur son propre fil. */
class Sound(private val synth: Synth) {
    @Volatile private var running = false
    private var worker: Thread? = null
    val on get() = running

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
                val stamp = AudioTimestamp()
                var sent = 0L
                while (running) {
                    synth.render(block)
                    if (track.write(block, 0, block.size, AudioTrack.WRITE_BLOCKING) < 0) break
                    sent += 480
                    if (sent % 4800 == 0L && track.getTimestamp(stamp)) {
                        val heard = stamp.framePosition + (System.nanoTime() - stamp.nanoTime) * 48 / 1_000_000
                        val late = ((sent - heard) / 48000f).coerceIn(0f, .3f)
                        synth.latency += (late - synth.latency) * .3f
                    }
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
