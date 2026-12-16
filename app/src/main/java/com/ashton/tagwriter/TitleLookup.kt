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

    /** Suffixes Google adds to page titles. */
    private val GOOGLE_SUFFIX = Regex(""" - Google (Photos|Docs|Sheets|Slides|Drive|Forms)$""")
    private val OG_TITLE = Regex("""<meta[^>]+property\s*=\s*["']og:title["'][^>]*>""", RegexOption.IGNORE_CASE)
    // Quote-aware (a ' inside "..." is text), and not data-content= or similar.
    private val CONTENT = Regex("""(?<![\w-])content\s*=\s*(["'])(.*?)\1""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TITLE = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** og:title if present and not blank, else <title>, with entities decoded and Google's suffix removed. */
    fun extractTitle(html: String): String? {
        val og = OG_TITLE.find(html)?.value?.let { CONTENT.find(it)?.groupValues?.get(2) }
            ?.takeIf { decodeEntities(it).isNotBlank() }
        val raw = og ?: TITLE.find(html)?.groupValues?.get(1)
        val title = decodeEntities(raw ?: return null)
            .replace(Regex("""\s+"""), " ")
            .trim()
            .replace(GOOGLE_SUFFIX, "")
            .trim()
        return title.takeUnless { it.isEmpty() || Regex("""Google (Photos|Docs|Sheets|Slides|Drive|Forms)""", RegexOption.IGNORE_CASE).matches(it) }
    }

    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "rsquo" to "\u2019", "lsquo" to "\u2018", "rdquo" to "\u201D", "ldquo" to "\u201C",
        "ndash" to "\u2013", "mdash" to "\u2014", "hellip" to "\u2026", "middot" to "\u00B7",
        "bull" to "\u2022", "laquo" to "\u00AB", "raquo" to "\u00BB", "copy" to "\u00A9",
        "reg" to "\u00AE", "trade" to "\u2122", "eacute" to "\u00E9", "egrave" to "\u00E8",
        "aacute" to "\u00E1", "uuml" to "\u00FC", "ouml" to "\u00F6", "auml" to "\u00E4",
    )
    private val ENTITY = Regex("""&(#[xX][0-9a-fA-F]+|#\d+|[a-zA-Z]+);""")

    fun decodeEntities(s: String): String = ENTITY.replace(s) { m ->
        val e = m.groupValues[1]
        val code = when {
            e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)
            e.startsWith("#") -> e.substring(1).toIntOrNull()
            else -> return@replace NAMED[e] ?: m.value
        }
        // Invalid code points (too big, surrogates, NUL) are left as they were, never thrown on.
        if (code == null || code == 0 || !Character.isValidCodePoint(code) || code in 0xD800..0xDFFF) m.value
        else String(Character.toChars(code))
    }
}
