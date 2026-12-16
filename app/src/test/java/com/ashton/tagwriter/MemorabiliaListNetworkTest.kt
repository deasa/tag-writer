package com.ashton.tagwriter

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * A local stand-in for Apps Script: /exec redirects to /echo, which hands back the answer on GET.
 * (Raw sockets: the JDK's HttpServer isn't on the Android unit-test classpath.)
 */
class MemorabiliaListNetworkTest {

    private lateinit var server: ServerSocket
    private val requests = mutableListOf<String>() // "METHOD /path"
    @Volatile private var lastPost: String? = null
    @Volatile private var answer = ""

    @Before
    fun start() {
        server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { s ->
                    val input = s.getInputStream().bufferedReader()
                    val (method, path) = input.readLine().split(" ").let { it[0] to it[1] }
                    var length = 0
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Content-Length:", ignoreCase = true)) length = line.substringAfter(':').trim().toInt()
                    }
                    val body = CharArray(length).also { var n = 0; while (n < length) n += input.read(it, n, length - n) }
                    synchronized(requests) { requests += "$method ${path.substringBefore('?')}" }
                    val out = s.getOutputStream()
                    if (path.startsWith("/exec")) {
                        if (method == "POST") { lastPost = String(body); answer = """{"ok": true}""" }
                        out.write("HTTP/1.1 302 Found\r\nLocation: /echo?k=abc\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    } else {
                        val bytes = answer.toByteArray()
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(bytes)
                    }
                    out.flush()
                }
            }
        }
    }

    @After
    fun stop() = server.close()

    private val base get() = "http://127.0.0.1:${server.localPort}/exec"

    @Test
    fun fetchFollowsTheRedirect() {
        answer = """{"ok": true, "items": [{"id": "a1", "name": "Shell", "link": "https://x.test/a", "tagged": false}]}"""
        val (snap, json) = MemorabiliaList.fetch(base)
        assertEquals("Shell", snap.items.single().name)
        assertEquals(answer, json)
        assertEquals(listOf("GET /exec", "GET /echo"), requests)
    }

    @Test
    fun markTaggedPostsOnceThenCollectsWithGet() {
        assertTrue(MemorabiliaList.markTagged(base, "a1"))
        assertTrue(lastPost!!.contains("\"action\":\"markTagged\"") && lastPost!!.contains("\"id\":\"a1\""))
        assertEquals(listOf("POST /exec", "GET /echo"), requests)
    }
}
