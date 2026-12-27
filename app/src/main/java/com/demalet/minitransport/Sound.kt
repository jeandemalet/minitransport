package com.demalet.minitransport

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import com.demalet.minitransport.core.Synth
import kotlin.concurrent.thread

/** Envoie le synthetiseur vers la sortie audio, sur son propre fil. */
class Sound(private val synth: Synth) {
    /** Chaque ouverture a son numero : un fil dont le numero est passe s'efface de lui-meme. */
    @Volatile private var turn = 0
    @Volatile private var running = false
    private var worker: Thread? = null
    val on get() = running
    init { synth.live = false }

    fun start() {
        if (running) return
        running = true; val mine = ++turn; val old = worker
        synth.live = true
        worker = thread(name = "son", priority = Thread.MAX_PRIORITY) {
            old?.join(500)
            // Une sortie qui se perd (casque retire, enceinte eteinte) se rouvre : la partie ne finit pas muette.
            var tries = 0
            while (turn == mine && tries < 5) { val from = System.nanoTime(); runCatching { pour(mine) }; if (System.nanoTime() - from > 5_000_000_000) tries = 0; if (turn == mine) { tries++; Thread.sleep(300) } }
            if (turn == mine) { synth.live = false; running = false }
        }
    }

    private fun pour(mine: Int) {
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(48000)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
        val min = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(format).setBufferSizeInBytes(maxOf(min, 480 * 8 * 4))
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
        try {
            synth.reset()
            track.play()
            val block = FloatArray(480 * 2)
            val stamp = AudioTimestamp()
            var sent = 0L
            while (turn == mine) {
                // Plus rien ne sonne : la sortie se repose, et le premier son la reveille.
                if (synth.idle) { track.pause(); while (turn == mine && synth.idle) { synth.hush(); Thread.sleep(6) }; if (turn != mine) return; track.play() }
                synth.render(block)
                if (track.write(block, 0, block.size, AudioTrack.WRITE_BLOCKING) < 0) return
                sent += 480
                if (sent % 4800 == 0L && track.getTimestamp(stamp)) {
                    val heard = stamp.framePosition + (System.nanoTime() - stamp.nanoTime) * 48 / 1_000_000
                    val late = (sent - heard) / 48000f
                    // Au reveil, l'horloge de la sortie date d'avant la pause : cette mesure-la ne vaut rien.
                    if (late in 0f..1f) synth.latency += (late.coerceAtMost(.3f) - synth.latency) * .3f
                }
            }
            // On ne coupe pas une nappe au couteau : elle descend en cinquante millisecondes, et finit de sortir.
            for (k in 0 until 5) { synth.render(block); for (i in block.indices) block[i] *= 1f - (k + i / 960f) / 5f; if (track.write(block, 0, block.size, AudioTrack.WRITE_BLOCKING) < 0) return }
            track.stop(); Thread.sleep(80)
        } finally { track.release() }
    }

    fun stop() { turn++; running = false; synth.live = false }
}
