package com.ashton.tagwriter

/**
 * Pulls a URL out of shared text. Any http(s) link can go on a tag; we only flag the one
 * mistake that's easy to make and invisible to the writer: a Google Photos browser URL that
 * opens for its owner and nobody else.
 * Pure Kotlin (no Android types) so it can be unit tested on the JVM.
 */
object LinkCheck {

    sealed class Result {
        /** A link to write. [ownerOnly] means it will likely only open for the person who made it. */
        data class Link(val url: String, val ownerOnly: Boolean = false) : Result()

        /** No http(s) link found at all. */
        object NoLink : Result()
    }

    /** An http(s) link, or a bare "www." address (not glued to a word or another URL before it). */
    private val urlPattern = Regex("""https?://[^\s<>"']+|(?<![\w.@/-])www\.[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Characters often stuck to the end of a link in a chat message. */
    private const val TRAILING_JUNK = ".,;:!?)]}>\"'"
    private val OPENER = mapOf(')' to '(', ']' to '[', '}' to '{')

    fun extractUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        for (match in urlPattern.findAll(text)) {
            val url = trimTrailing(match.value)
            val full = if (url.startsWith("www.", ignoreCase = true)) "https://$url" else url
            if (host(full).any { it.isLetterOrDigit() }) return full
        }
        return null
    }

    /**
     * Trims punctuation stuck to the end, but keeps a closing bracket that belongs to the link,
     * like the one in en.wikipedia.org/wiki/Mercury_(planet).
     */
    private fun trimTrailing(url: String): String {
        var end = url.length
        while (end > 0) {
            val c = url[end - 1]
            if (c !in TRAILING_JUNK) break
            val opener = OPENER[c]
            if (opener != null) {
                val part = url.substring(0, end)
                if (part.count { it == c } <= part.count { it == opener }) break
            }
            end--
        }
        return url.substring(0, end)
    }

    /** Lower-case host without user info or port, e.g. "photos.google.com". */
    fun host(url: String): String =
        url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').lowercase()

    fun check(sharedText: String?): Result {
        val url = extractUrl(sharedText) ?: return Result.NoLink
        val host = host(url)
        val path = "/" + url.substringAfter("://").substringAfter('/', "").lowercase()
        // photos.google.com/album/..., /photo/... are the owner's own view. /share/... is public, but
        // only with its ?key=: copied from the address bar without it, others get "not found".
        val shared = Regex("""^(/u/\d+)?/share/""").containsMatchIn(path) && Regex("""[?&]key=[^&#]""").containsMatchIn(path)
        val ownerOnly = host == "photos.google.com" && !shared
        return Result.Link(url, ownerOnly)
    }

    // ---- Comparing links ---------------------------------------------------------------------

    private val docsId = Regex("""^/document/(?:u/\d+/)?d/([A-Za-z0-9_-]+)""")

    /**
     * A form of the link for comparing two links to the same page: lower-case scheme and host,
     * no trailing slash, no usp= or utm_* query parameters, and for a Google Doc just its id.
     * So the sheet's ".../edit?usp=sharing" matches the Docs app's ".../edit?usp=drivesdk".
     */
    fun normalise(url: String): String {
        val u = url.trim()
        val schemeEnd = u.indexOf("://")
        if (schemeEnd < 0) return u
        val scheme = u.substring(0, schemeEnd).lowercase()
        val rest = u.substring(schemeEnd + 3)
        val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, authorityEnd).lowercase()
        var tail = rest.substring(authorityEnd)
        val fragment = tail.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }
        tail = tail.substringBefore('#')
        var path = tail.substringBefore('?')
        val query = tail.substringAfter('?', "")

        if (authority.substringAfterLast('@').substringBefore(':') == "docs.google.com") {
            docsId.find(path)?.let { return "docs:document:${it.groupValues[1]}" }
        }
        path = path.trimEnd('/')
        val kept = query.split('&').filter { p ->
            val key = p.substringBefore('=').lowercase()
            p.isNotEmpty() && key != "usp" && !key.startsWith("utm_")
        }
        return "$scheme://$authority$path" + (if (kept.isEmpty()) "" else "?" + kept.joinToString("&")) + fragment
    }

    fun sameLink(a: String, b: String): Boolean = normalise(a) == normalise(b)

    // ---- Tag size ------------------------------------------------------------------------------

    /** Usable NDEF bytes on an NTAG215 sticker, as Android reports them (Ndef.getMaxSize). */
    const val NTAG215_BYTES = 496

    /**
     * Bytes the link takes on a tag as one NDEF URI record, the same size Android's
     * NdefMessage(NdefRecord.createUri(url)).toByteArray() gives (that can't run in JVM tests).
     */
    fun ndefBytes(url: String): Int {
        // createUri lower-cases the scheme, then abbreviates the first matching prefix to one byte.
        val schemeEnd = url.indexOf("://")
        val normalised = if (schemeEnd < 0) url else url.substring(0, schemeEnd).lowercase() + url.substring(schemeEnd)
        val prefixes = listOf("http://www.", "https://www.", "http://", "https://")
        val prefix = prefixes.firstOrNull { normalised.startsWith(it) }.orEmpty()
        val payload = 1 + normalised.removePrefix(prefix).toByteArray(Charsets.UTF_8).size
        // Header, type length, payload length (1 byte, or 4 for a long record), type "U".
        return payload + if (payload < 256) 4 else 7
    }
}
