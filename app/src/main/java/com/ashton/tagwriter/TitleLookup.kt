package com.ashton.tagwriter

import java.net.HttpURLConnection
import java.net.URL

/** Looks up an album's title from its share page, to pre-fill the log label. Best effort. */
object TitleLookup {

    // Google Photos puts its <title>/og:title about 1 MB into the page, so read until we see it.
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

    /** Blocking network call: run off the main thread. Returns null on any failure. */
    fun fetch(url: String): String? = try {
        var target = URL(url)
        var html: String? = null
        // Follow redirects by hand (photos.app.goo.gl -> photos.google.com/share/...), max 5 hops.
        for (hop in 0 until 5) {
            val conn = target.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", BROWSER_UA)
            conn.setRequestProperty("Accept-Language", "en")
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val next = conn.getHeaderField("Location") ?: break
                    target = URL(target, next)
                    continue
                }
                if (code != 200) break
                html = conn.inputStream.use { readUntilTitle(it) }
            } finally {
                conn.disconnect()
            }
            break
        }
        html?.let { extractTitle(it) }
    } catch (e: Exception) {
        null
    }

    /** Reads until the og:title tag has fully arrived (or MAX_BYTES / end of stream). */
    private fun readUntilTitle(input: java.io.InputStream): String {
        val bytes = java.io.ByteArrayOutputStream()
        // 1 char per byte, so ASCII markers can be found without decoding UTF-8 repeatedly.
        val latin1 = StringBuilder()
        val chunk = ByteArray(64 * 1024)
        var searchFrom = 0
        while (bytes.size() < MAX_BYTES) {
            val r = input.read(chunk)
            if (r < 0) break
            bytes.write(chunk, 0, r)
            latin1.append(String(chunk, 0, r, Charsets.ISO_8859_1))
            val og = latin1.indexOf("og:title", searchFrom)
            if (og >= 0 && latin1.indexOf(">", og) >= 0) break
            searchFrom = maxOf(0, latin1.length - 16)
        }
        return bytes.toString("UTF-8")
    }

    /** og:title if present, else <title>, with entities decoded and the " - Google Photos" suffix removed. */
    fun extractTitle(html: String): String? {
        val og = Regex("""<meta[^>]+property=["']og:title["'][^>]*>""", RegexOption.IGNORE_CASE).find(html)?.value
            ?.let { Regex("""content=["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
        val raw = og ?: Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.get(1)
        val title = decodeEntities(raw ?: return null)
            .replace(Regex("""\s+"""), " ")
            .removeSuffix(" - Google Photos")
            .trim()
        return title.takeUnless { it.isEmpty() || it.equals("Google Photos", ignoreCase = true) }
    }

    fun decodeEntities(s: String): String =
        Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos|#39|nbsp);""").replace(s) { m ->
            val e = m.groupValues[1]
            when {
                e == "amp" -> "&"
                e == "lt" -> "<"
                e == "gt" -> ">"
                e == "quot" -> "\""
                e == "apos" -> "'"
                e == "nbsp" -> " "
                e.startsWith("#x") -> e.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
                e.startsWith("#") -> e.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
                else -> m.value
            }
        }
}
