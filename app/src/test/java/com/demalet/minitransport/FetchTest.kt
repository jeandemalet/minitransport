package com.demalet.minitransport

import com.demalet.minitransport.core.Fetch
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/** Un serveur local qui coupe, se tait ou refuse : le telechargement doit arriver entier quand meme. */
class FetchTest {
    private class Server(val data: ByteArray, val fault: (Int) -> Int) : AutoCloseable {
        val socket = ServerSocket(0); val calls = AtomicInteger(); val sent = AtomicLong()
        val url get() = URL("http://127.0.0.1:${socket.localPort}/a.apk")
        init { Thread { try { while (true) { val c = socket.accept(); Thread { try { c.use { serve(it) } } catch (_: IOException) {} }.start() } } catch (_: IOException) {} }.apply { isDaemon = true }.start() }
        /** fault : octets avant la coupure ; -1 sans coupure, -2 silence, -3 erreur 503. */
        private fun serve(c: java.net.Socket) {
            val r = c.getInputStream().bufferedReader(); var range = ""
            while (true) { val l = r.readLine() ?: return; if (l.isEmpty()) break; if (l.startsWith("Range: bytes=")) range = l.substringAfter('=') }
            val (a, b) = range.split('-').map { it.toInt() }; val k = fault(calls.getAndIncrement()); val out = c.getOutputStream()
            if (k == -2) { Thread.sleep(3000); return }
            if (k == -3) { out.write("HTTP/1.1 503 Non\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return }
            out.write("HTTP/1.1 206 Partial Content\r\nContent-Length: ${b - a + 1}\r\nContent-Range: bytes $a-$b/${data.size}\r\nConnection: close\r\n\r\n".toByteArray())
            val n = if (k < 0) b - a + 1 else minOf(k, b - a + 1)
            out.write(data, a, n); out.flush(); sent.addAndGet(n.toLong())
        }
        override fun close() = socket.close()
    }
    private val data = Random(4).nextBytes(3_300_123)
    private val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private fun temp() = File.createTempFile("maj", ".apk").apply { deleteOnExit() }

    @Test fun brokenNetwork() = Server(data) { when (it % 5) { 0 -> 90_000; 1 -> -2; 2 -> -3; 3 -> 200_000; else -> -1 } }.use { s ->
        val f = temp(); var top = 0f
        Fetch(s.url, data.size.toLong(), sha, f, "essai", 700).get { synchronized(this) { top = maxOf(top, it) } }
        assertArrayEquals(data, f.readBytes()); assertEquals(1f, top, 1e-4f)
        assertTrue("rien n'est repris de zero : ${s.sent}", s.sent.get() < data.size * 1.3)
    }

    @Test fun resumesAfterFailure() {
        var dead = false
        Server(data) { if (dead || it >= 4) { dead = true; -3 } else 300_000 }.use { s ->
            val f = temp(); val get = Fetch(s.url, data.size.toLong(), sha, f, "essai", 700)
            try { get.get {}; fail("aurait du echouer") } catch (_: IOException) {}
        }
        Server(data) { if (it < 3) 250_000 else if (it < 40) -3 else -1 }.use { s ->
            val f = temp(); val get = Fetch(s.url, data.size.toLong(), sha, f, "essai", 700); var first = -1f
            try { get.get {}; fail("aurait du echouer") } catch (_: IOException) {}
            s.calls.set(40); val before = s.sent.get(); assertTrue(before > 0)
            get.get { synchronized(this) { if (first < 0) first = it } }
            assertArrayEquals(data, f.readBytes()); assertTrue(first > before.toFloat() / data.size)
            assertEquals(data.size.toLong(), s.sent.get())
        }
    }

    @Test fun rejectsWrongFile() = Server(data) { -1 }.use { s ->
        val f = temp()
        try { Fetch(s.url, data.size.toLong(), "0".repeat(64), f, "essai", 700).get {}; fail("empreinte fausse acceptee") } catch (_: IOException) {}
        assertFalse(f.exists())
    }
}
