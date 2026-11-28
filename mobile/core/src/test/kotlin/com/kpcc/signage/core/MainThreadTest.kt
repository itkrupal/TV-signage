package com.kpcc.signage.core

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import javax.net.SocketFactory
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Android throws NetworkOnMainThreadException when socket I/O happens on the main thread, and the app
 * calls the API from the main dispatcher (viewModelScope / Compose). This emulates that rule on the JVM:
 * any socket read on the thread named "fake-main" fails. Regression test for "sign-in failed" — the
 * login POST reached the server, but the response body was read on the main thread.
 */
class MainThreadTest {
    private class GuardedSocket : Socket() {
        override fun getInputStream(): InputStream {
            val s = super.getInputStream()
            return object : InputStream() {
                fun check() { if (Thread.currentThread().name.startsWith("fake-main")) throw IllegalStateException("network read on main thread") }
                override fun read(): Int { check(); return s.read() }
                override fun read(b: ByteArray, off: Int, len: Int): Int { check(); return s.read(b, off, len) }
                override fun available() = s.available()
                override fun close() = s.close()
            }
        }
    }
    private val factory = object : SocketFactory() {
        override fun createSocket() = GuardedSocket()
        override fun createSocket(h: String?, p: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: String?, p: Int, lh: InetAddress?, lp: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: InetAddress?, p: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: InetAddress?, p: Int, la: InetAddress?, lp: Int) = throw UnsupportedOperationException()
    }

    @Test fun responseIsReadOffTheCallingThread() {
        // tiny HTTP server that answers like /api/auth/login
        val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            while (true) {
                val c = server.accept()
                thread(isDaemon = true) {
                    c.use {
                        val r = it.getInputStream().bufferedReader()
                        var len = 0
                        while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break
                            if (l.lowercase().startsWith("content-length:")) len = l.substringAfter(':').trim().toInt() }
                        repeat(len) { _ -> r.read() }
                        val body = """{"user":{"username":"admin"}}"""
                        val out = it.getOutputStream()
                        // headers and body in separate packets, as on a real Wi-Fi link
                        out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\n" +
                            "Set-Cookie: kpcc_session=abc; Path=/; SameSite=Strict; HttpOnly\r\nConnection: close\r\n\r\n").toByteArray())
                        out.flush(); Thread.sleep(150)
                        out.write(body.toByteArray()); out.flush()
                    }
                }
            }
        }
        val main = Executors.newSingleThreadExecutor { Thread(it, "fake-main") }.asCoroutineDispatcher()
        val api = KpccApi("http://127.0.0.1:${server.localPort}", OkHttpClient.Builder().socketFactory(factory).build())
        val r = runBlocking { withContext(main) { Admin(api).login("admin", "x") } }
        assertEquals("admin", r.o("user").s("username"))
        assertEquals("kpcc_session=abc", api.cookieHeader())
        main.close(); server.close()
    }
}
