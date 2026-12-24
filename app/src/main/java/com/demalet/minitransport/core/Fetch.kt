package com.demalet.minitransport.core

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Telechargement qui tient sur un mauvais reseau : le fichier est pris par morceaux, quatre a la fois,
 * et chaque morceau reprend ou il s'est arrete. Rappeler get() apres un echec continue le meme fichier.
 */
class Fetch(private val url: URL, private val size: Long, private val sha: String, private val file: File, private val agent: String, private val patience: Int = 10_000) {
    private val at = LongArray(((size + PART - 1) / PART).toInt()) { it * PART }

    fun get(tell: (Float) -> Unit) {
        if (file.length() == size && sum() == sha) return tell(1f)
        if (file.length() != size) { file.delete(); RandomAccessFile(file, "rw").use { it.setLength(size) }; for (i in at.indices) at[i] = i * PART }
        val got = AtomicLong(at.indices.sumOf { at[it] - it * PART }); val next = AtomicInteger(); val lost = AtomicReference<Throwable>()
        List(minOf(LANES, at.size)) {
            Thread {
                try { while (lost.get() == null) { val i = next.getAndIncrement(); if (i >= at.size) break; part(i, lost) { k -> tell(got.addAndGet(k.toLong()).toFloat() / size) } } }
                catch (e: Throwable) { lost.compareAndSet(null, e) }
            }.apply { start() }
        }.forEach { it.join() }
        lost.get()?.let { throw it }
        if (sum() != sha) { file.delete(); throw IOException("Fichier abime") }
    }

    private fun part(i: Int, lost: AtomicReference<Throwable>, more: (Int) -> Unit) {
        val end = minOf(size, (i + 1) * PART); val buf = ByteArray(1 shl 15); var fails = 0
        while (at[i] < end && lost.get() == null) {
            var c: HttpURLConnection? = null
            try {
                c = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = patience; readTimeout = patience
                    setRequestProperty("Range", "bytes=${at[i]}-${end - 1}"); setRequestProperty("Accept-Encoding", "identity"); setRequestProperty("User-Agent", agent)
                }
                if (c.responseCode != 206 || c.url.protocol != url.protocol) throw IOException("Reponse ${c.responseCode}")
                c.inputStream.use { from -> RandomAccessFile(file, "rw").use { to ->
                    to.seek(at[i])
                    while (at[i] < end) {
                        val k = from.read(buf, 0, minOf(buf.size.toLong(), end - at[i]).toInt())
                        if (k < 0) throw EOFException()
                        to.write(buf, 0, k); at[i] += k.toLong(); fails = 0; more(k)
                    }
                } }
            } catch (e: IOException) {
                if (++fails > TRIES) throw e
                Thread.sleep(400L * fails)
            } finally { c?.disconnect() }
        }
    }

    private fun sum(): String {
        val md = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(1 shl 16)
        file.inputStream().use { while (true) { val k = it.read(buf); if (k < 0) break; md.update(buf, 0, k) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object { const val PART = 1L shl 19; const val LANES = 4; const val TRIES = 6 }
}
