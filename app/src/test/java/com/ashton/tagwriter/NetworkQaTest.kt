package com.ashton.tagwriter

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * QA: MemorabiliaList.fetch / markTagged and TitleLookup.fetch against a local raw-socket
 * HTTP server whose answers each test scripts (the JDK HttpServer isn't on the classpath).
 */
class NetworkQaTest {

    class Req(val method: String, val path: String, val headers: Map<String, String>, val body: String)

    private lateinit var server: ServerSocket
    private val requests = mutableListOf<String>()
    @Volatile private var handler: (Req, OutputStream) -> Unit = { _, out -> respond(out, 500, "") }

    @Before
    fun start() {
        server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    socket.use { s ->
                        val req = readRequest(s.getInputStream()) ?: return@use
                        synchronized(requests) { requests += "${req.method} ${req.path.substringBefore('?')}" }
                        runCatching { handler(req, s.getOutputStream()); s.getOutputStream().flush() }
                    }
                }
            }
        }
    }

    @After
    fun stop() = server.close()

    private fun readLine(input: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0) return if (b.size() == 0) null else b.toString("UTF-8")
            if (c == '\n'.code) return b.toString("UTF-8").trimEnd('\r')
            b.write(c)
        }
    }

    private fun readRequest(input: InputStream): Req? {
        val first = readLine(input) ?: return null
        val (method, path) = first.split(" ").let { it[0] to it[1] }
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':').trim()
        }
        val length = headers["content-length"]?.toInt() ?: 0
        val body = ByteArray(length)
        var n = 0
        while (n < length) { val r = input.read(body, n, length - n); if (r < 0) break; n += r }
        return Req(method, path, headers, String(body, Charsets.UTF_8))
    }

    private fun respond(out: OutputStream, code: Int, body: String, extra: String = "", type: String = "application/json") {
        val bytes = body.toByteArray(Charsets.UTF_8)
        out.write("HTTP/1.1 $code X\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n$extra\r\n".toByteArray())
        out.write(bytes)
    }

    private fun redirect(out: OutputStream, location: String, code: Int = 302) =
        respond(out, code, "", "Location: $location\r\n", "text/html")

    private val base get() = "http://127.0.0.1:${server.localPort}"
    private val exec get() = "$base/exec"

    /** Apps Script-like: /exec redirects to /echo, which answers [answer]. */
    private fun appsScript(answer: () -> String) {
        handler = { req, out ->
            if (req.path.startsWith("/exec")) redirect(out, "/echo?k=1") else respond(out, 200, answer())
        }
    }

    // ---- MemorabiliaList.fetch -------------------------------------------------------------

    @Test
    fun fetchNon200IsIOExceptionWithCode() {
        handler = { _, out -> respond(out, 500, "<html>Error</html>", type = "text/html") }
        try { MemorabiliaList.fetch(exec); fail() } catch (e: IOException) { assertEquals("The list answered 500", e.message) }
        handler = { req, out -> if (req.path.startsWith("/exec")) redirect(out, "/echo") else respond(out, 404, "") }
        try { MemorabiliaList.fetch(exec); fail() } catch (e: IOException) { assertTrue(e.message!!.contains("404")) }
    }

    @Test
    fun fetchHtmlSignInPageThrows() {
        // e.g. the web app was deployed "Only myself": Google answers 200 with a sign-in page.
        appsScript { "<!DOCTYPE html><html><title>Sign in</title></html>" }
        try { MemorabiliaList.fetch(exec); fail() } catch (e: Exception) { /* caller's runCatching handles it */ }
    }

    @Test
    fun fetchMalformedJsonThrows() {
        appsScript { """{"ok": true, "items": [{"id": "a", """ }
        try { MemorabiliaList.fetch(exec); fail() } catch (e: Exception) { }
    }

    @Test
    fun redirectLoopGivesUp() {
        handler = { _, out -> redirect(out, "/exec") }
        try { MemorabiliaList.fetch(exec); fail() } catch (e: IOException) { assertEquals("Too many redirects", e.message) }
        assertEquals(5, requests.size)
    }

    @Test
    fun fourRedirectsThenAnswerIsFine() {
        handler = { req, out ->
            val hop = req.path.substringAfter("/hop", "").substringBefore('?').toIntOrNull()
            when {
                req.path.startsWith("/exec") -> redirect(out, "/hop1")
                hop != null && hop < 4 -> redirect(out, "/hop${hop + 1}")
                else -> respond(out, 200, """{"ok": true, "items": []}""")
            }
        }
        assertTrue(MemorabiliaList.fetch(exec).first.items.isEmpty())
    }

    @Test
    fun redirectWithoutLocation() {
        handler = { _, out -> respond(out, 302, "") }
        try { MemorabiliaList.fetch(exec); fail() } catch (e: IOException) { assertEquals("Redirect without a location", e.message) }
    }

    @Test
    fun absoluteLocationAnd307AreFollowedAsGet() {
        handler = { req, out ->
            if (req.path.startsWith("/exec")) redirect(out, "$base/echo?user_content_key=abc", 307)
            else respond(out, 200, """{"ok": true}""")
        }
        assertTrue(MemorabiliaList.markTagged(exec, "a1"))
        assertEquals(listOf("POST /exec", "GET /echo"), requests)
    }

    @Test
    fun unicodeBodyWithoutCharsetIsUtf8() {
        appsScript { """{"ok": true, "items": [{"id": "a", "name": "Brötchen 🥨 – Ü", "link": "https://a.test/é"}]}""" }
        val item = MemorabiliaList.fetch(exec).first.items.single()
        assertEquals("Brötchen 🥨 – Ü", item.name)
        assertEquals("https://a.test/é", item.link)
    }

    @Test
    fun hugeListOverTheWire() {
        val arr = JSONArray()
        repeat(30_000) { arr.put(JSONObject().put("id", "id$it").put("name", "Item number $it with a longer name").put("link", "https://docs.google.com/document/d/$it/edit?usp=sharing")) }
        val json = JSONObject().put("ok", true).put("items", arr).toString()
        appsScript { json }
        val (snap, raw) = MemorabiliaList.fetch(exec)
        assertEquals(30_000, snap.items.size)
        assertEquals(json, raw)
    }

    @Test
    fun slowButWithinTimeoutResponseWorks() {
        handler = { req, out ->
            if (req.path.startsWith("/exec")) { Thread.sleep(1500); redirect(out, "/echo") }
            else {
                val body = """{"ok": true, "items": []}""".toByteArray()
                out.write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(body, 0, 5); out.flush(); Thread.sleep(1500); out.write(body, 5, body.size - 5)
            }
        }
        assertTrue(MemorabiliaList.fetch(exec).first.items.isEmpty())
    }

    @Test
    fun connectionDroppedWithoutAnswer() {
        handler = { _, _ -> /* close socket with nothing written */ }
        try { MemorabiliaList.fetch(exec); fail() } catch (e: IOException) { }
        assertFalse(MemorabiliaList.markTagged(exec, "a1"))
    }

    @Test
    fun chunkedResponseWithoutContentLength() {
        handler = { req, out ->
            if (req.path.startsWith("/exec")) redirect(out, "/echo") else {
                out.write("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n".toByteArray())
                val p1 = """{"ok": true, """.toByteArray(); val p2 = """"items": []}""".toByteArray()
                out.write("${Integer.toHexString(p1.size)}\r\n".toByteArray()); out.write(p1); out.write("\r\n".toByteArray())
                out.write("${Integer.toHexString(p2.size)}\r\n".toByteArray()); out.write(p2); out.write("\r\n0\r\n\r\n".toByteArray())
            }
        }
        assertTrue(MemorabiliaList.fetch(exec).first.items.isEmpty())
    }

    // ---- MemorabiliaList.markTagged --------------------------------------------------------

    @Test
    fun markTaggedOkFalseIsFalse() {
        appsScript { """{"ok": false}""" }
        assertFalse(MemorabiliaList.markTagged(exec, "a1"))
    }

    @Test
    fun markTaggedHtmlErrorPageIsFalse() {
        appsScript { "<html><body>TypeError: Cannot read properties of null</body></html>" }
        assertFalse(MemorabiliaList.markTagged(exec, "a1"))
    }

    @Test
    fun markTaggedServerErrorIsFalse() {
        handler = { _, out -> respond(out, 500, "") }
        assertFalse(MemorabiliaList.markTagged(exec, "a1"))
    }

    @Test
    fun markTaggedNothingListeningIsFalse() {
        val port = server.localPort
        server.close()
        assertFalse(MemorabiliaList.markTagged("http://127.0.0.1:$port/exec", "a1"))
    }

    @Test
    fun markTaggedSendsJsonBodyWithUnicodeAndQuotes() {
        var posted: Req? = null
        handler = { req, out ->
            if (req.method == "POST") { posted = req; redirect(out, "/echo") } else respond(out, 200, """{"ok": true}""")
        }
        assertTrue(MemorabiliaList.markTagged(exec, "a\"1é"))
        val p = posted!!
        assertEquals("application/json", p.headers["content-type"])
        val o = JSONObject(p.body)
        assertEquals("markTagged", o.getString("action"))
        assertEquals("a\"1é", o.getString("id"))
    }

    @Test
    fun markTaggedDirect200WithoutRedirect() {
        handler = { _, out -> respond(out, 200, """{"ok": true}""") }
        assertTrue(MemorabiliaList.markTagged(exec, "a1"))
        assertEquals(listOf("POST /exec"), requests)
    }

    // ---- TitleLookup.fetch -----------------------------------------------------------------

    @Test
    fun titleFollowsRedirectsAndSendsBrowserHeaders() {
        var ua: String? = null
        handler = { req, out ->
            if (req.path == "/short") redirect(out, "/share/abc?key=k")
            else { ua = req.headers["user-agent"]; respond(out, 200, """<html><meta property="og:title" content="Iceland 2027 · Jun"></html>""", type = "text/html") }
        }
        assertEquals("Iceland 2027 · Jun", TitleLookup.fetch("$base/short"))
        assertTrue(ua!!.contains("Mozilla"))
    }

    @Test
    fun titleSplitAcrossSlowChunksAfterPadding() {
        handler = { _, out ->
            val pad = "<!-- " + "x".repeat(1_200_000) + " -->"
            val page = "<html><head>$pad<meta property=\"og:title\" content=\"Cozumel ☀️\"></head><body>${"y".repeat(100_000)}</body></html>"
            val bytes = page.toByteArray()
            out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            val cut = page.indexOf("og:ti") + 3 // split the marker itself across reads
            out.write(bytes, 0, cut); out.flush(); Thread.sleep(300)
            out.write(bytes, cut, bytes.size - cut)
        }
        assertEquals("Cozumel ☀️", TitleLookup.fetch("$base/p"))
    }

    @Test
    fun titleOnNon200IsNull() {
        handler = { _, out -> respond(out, 404, "<title>Not found</title>", type = "text/html") }
        assertNull(TitleLookup.fetch("$base/p"))
    }

    @Test
    fun titleRedirectLoopIsNull() {
        handler = { _, out -> redirect(out, "/p") }
        assertNull(TitleLookup.fetch("$base/p"))
    }

    @Test
    fun titleRedirectToOddSchemeIsNull() {
        handler = { _, out -> redirect(out, "intent://x#Intent;end") }
        assertNull(TitleLookup.fetch("$base/p"))
    }

    @Test
    fun titleDroppedConnectionIsNull() {
        handler = { _, _ -> }
        assertNull(TitleLookup.fetch("$base/p"))
    }

    @Test
    fun titleOnlyInTitleTagOfOrdinaryPage() {
        handler = { _, out -> respond(out, 200, "<html><head><title>Concert &amp; dinner</title></head><body>${"z".repeat(300_000)}</body></html>", type = "text/html") }
        assertEquals("Concert & dinner", TitleLookup.fetch("$base/p"))
    }

    @Test
    fun titleWithBadEntityStillComesBack() {
        handler = { _, out -> respond(out, 200, """<meta property="og:title" content="Trip &#x110000; 2025">""", type = "text/html") }
        assertEquals("Trip &#x110000; 2025", TitleLookup.fetch("$base/p"))
    }
}
