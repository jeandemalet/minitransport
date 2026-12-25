package com.demalet.minitransport

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import androidx.compose.runtime.withFrameNanos
import com.demalet.minitransport.core.*
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Le rejeu en film, au format d'une story, avec sa musique. Image et son avancent du meme pas, hors du temps reel :
 * un telephone lent met plus longtemps, le film reste le meme.
 */
class Reel(context: Context, store: Store, private val end: GameState, dark: Boolean) {
    private class Bit(val data: ByteArray, val at: Long, val flags: Int)

    private val synth = Synth()
    private val conductor = Conductor(synth).apply { tune(end.city) }
    private val view = GameView(context, store, synth, demo = true).also { it.dark = dark; it.tempo = 1f / FPS }
    private val poster = Poster(view, end) { 34f * W / 400 }.also { p ->
        view.poster = p; view.start(p.replay.sim); view.layout(0, 0, W, H)
        p.onDay = conductor::day
        p.onEvent = { e -> if (e !is Event.Spawn && e !is Event.Pin && e !is Event.Alarm) conductor.on(e) }
    }
    private val tape = ArrayList<FloatArray>()
    @Volatile private var coded = 0

    /** Tourne le film ; part : de 0 a 1. A lancer sur le fil de l'affichage, qui reste libre entre deux images. */
    suspend fun shoot(to: File, part: (Float) -> Unit) {
        val hand = HandlerThread("film").apply { start() }; val codec = MediaCodec.createEncoderByType(AVC)
        val bits = ArrayList<Bit>(); var form: MediaFormat? = null; val over = CompletableDeferred<Unit>(); coded = 0
        try {
            val desk = Handler(hand.looper); val ear = object : MediaCodec.Callback() {
                override fun onInputBufferAvailable(c: MediaCodec, i: Int) {}
                override fun onOutputFormatChanged(c: MediaCodec, f: MediaFormat) { form = f }
                override fun onError(c: MediaCodec, e: MediaCodec.CodecException) { over.completeExceptionally(e) }
                override fun onOutputBufferAvailable(c: MediaCodec, i: Int, x: MediaCodec.BufferInfo) {
                    if (x.size > 0 && x.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { bits += Bit(read(c.getOutputBuffer(i)!!, x), x.presentationTimeUs, x.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME); coded++ }
                    c.releaseOutputBuffer(i, false)
                    if (x.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) over.complete(Unit)
                }
            }
            // Un encodeur qui refuse les details se contente de l'essentiel.
            for (full in listOf(true, false)) try { codec.setCallback(ear, desk); codec.configure(MediaFormat.createVideoFormat(AVC, W, H).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 16_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, FPS); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (full) { setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0); setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709); setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED); setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO) }
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); break } catch (e: Exception) { if (!full) throw e; codec.reset() }
            val screen = codec.createInputSurface(); codec.start()
            val drawn = ArrayList<Long>(); var hold = FPS; var since = System.nanoTime(); var seen = 0
            try {
                while (hold > 0) {
                    // Quelques images par rafraichissement, jamais plus que l'encodeur n'en avale.
                    withFrameNanos { }
                    val t0 = System.nanoTime()
                    do {
                        if (coded != seen) { seen = coded; since = System.nanoTime() }
                        if (over.isCompleted) over.await()
                        if (drawn.size - coded > 6 && System.nanoTime() - since < 400_000_000L) break
                        val c = screen.lockHardwareCanvas()
                        try { view.draw(c); poster.sign(c, W.toFloat(), H.toFloat()) } finally { drawn += System.nanoTime(); screen.unlockCanvasAndPost(c) }
                        hear(); if (poster.done) hold--
                    } while (hold > 0 && System.nanoTime() - t0 < 7_000_000L)
                    part(poster.gone * .94f)
                }
                codec.signalEndOfInputStream(); withTimeoutOrNull(8_000) { over.await() } ?: error("l'encodeur ne rend pas la fin")
            } finally { runCatching { codec.stop() }; screen.release() }
            withContext(Dispatchers.Default) {
                // L'heure d'une image est son rang ; s'il en manque, on la retrouve par l'instant ou elle fut posee.
                val whole = bits.size == drawn.size
                val shots = bits.mapIndexed { n, b -> val k = if (whole) n else drawn.indexOfLast { it / 1000 <= b.at }.coerceAtLeast(0); Bit(b.data, k * 1_000_000L / FPS, b.flags) }
                val (sound, voice) = voice(); mux(to, checkNotNull(form), shots, sound, voice)
            }
            part(1f)
        } finally { runCatching { codec.release() }; hand.quitSafely() }
    }

    /** Le son d'une image : la ville se peuple, la nappe s'epaissit. */
    private fun hear() {
        val s = poster.replay.sim.state; conductor.tick(1f / FPS, if (s.road) s.shops.size else s.network.size, true)
        tape += FloatArray(RATE / FPS * 2).also { synth.render(it) }
    }

    /** Bande son en AAC, remontee au niveau d'une video et eteinte en douceur. */
    private fun voice(): Pair<MediaFormat, List<Bit>> {
        val pcm = FloatArray(tape.sumOf { it.size }); var at = 0; for (b in tape) { b.copyInto(pcm, at); at += b.size }
        val gain = min(4f, .8f / max(.01f, pcm.maxOf { abs(it) })); val fade = RATE * 2 * 4 / 5
        val raw = ByteBuffer.allocate(pcm.size * 2).order(java.nio.ByteOrder.nativeOrder())
        for (i in pcm.indices) raw.putShort((pcm[i] * gain * min(1f, (pcm.size - i) / fade.toFloat()) * 32767).toInt().coerceIn(-32768, 32767).toShort())
        raw.flip()
        val codec = MediaCodec.createEncoderByType(AAC); val out = ArrayList<Bit>(); lateinit var form: MediaFormat
        try {
            codec.configure(MediaFormat.createAudioFormat(AAC, RATE, 2).apply { setInteger(MediaFormat.KEY_BIT_RATE, 192_000); setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start(); val x = MediaCodec.BufferInfo(); var fed = false
            while (true) {
                if (!fed) codec.dequeueInputBuffer(2_000).let { i -> if (i >= 0) {
                    val b = codec.getInputBuffer(i)!!; val time = raw.position() / 4 * 1_000_000L / RATE; val n = min(b.remaining() / 4 * 4, raw.remaining())
                    b.put(raw.duplicate().apply { limit(raw.position() + n) }); raw.position(raw.position() + n); fed = !raw.hasRemaining()
                    codec.queueInputBuffer(i, 0, n, time, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0) } }
                val i = codec.dequeueOutputBuffer(x, 2_000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) form = codec.outputFormat
                if (i < 0) continue
                if (x.size > 0 && x.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) out += Bit(read(codec.getOutputBuffer(i)!!, x), x.presentationTimeUs, 0)
                codec.releaseOutputBuffer(i, false)
                if (x.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            codec.stop()
        } finally { codec.release() }
        return form to out
    }

    private fun mux(to: File, sight: MediaFormat, shots: List<Bit>, sound: MediaFormat, voice: List<Bit>) {
        val m = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val v = m.addTrack(sight); val a = m.addTrack(sound); m.start(); val x = MediaCodec.BufferInfo(); var j = 0
            fun put(k: Int, b: Bit) { x.set(0, b.data.size, b.at, b.flags); m.writeSampleData(k, ByteBuffer.wrap(b.data), x) }
            for (s in shots) { while (j < voice.size && voice[j].at <= s.at) put(a, voice[j++]); put(v, s) }
            while (j < voice.size) put(a, voice[j++])
            m.stop()
        } finally { m.release() }
    }

    private fun read(b: ByteBuffer, x: MediaCodec.BufferInfo) = ByteArray(x.size).also { b.position(x.offset); b.limit(x.offset + x.size); b.get(it) }

    companion object {
        const val W = 1080; const val H = 1920; const val FPS = 30; private const val RATE = 48000
        private const val AVC = MediaFormat.MIMETYPE_VIDEO_AVC; private const val AAC = MediaFormat.MIMETYPE_AUDIO_AAC
    }
}
