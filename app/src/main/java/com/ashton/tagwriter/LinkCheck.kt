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

    private val urlPattern = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Characters often stuck to the end of a link in a chat message. */
    private const val TRAILING_JUNK = ".,;:!?)]}>\"'"

    fun extractUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val match = urlPattern.find(text) ?: return null
        return match.value.trimEnd { it in TRAILING_JUNK }
    }

    fun check(sharedText: String?): Result {
        val url = extractUrl(sharedText) ?: return Result.NoLink
        val hostAndPath = url.lowercase().substringAfter("://")
        val host = hostAndPath.substringBefore('/').substringBefore('?')
        val path = hostAndPath.removePrefix(host)
        // photos.google.com/album/..., /photo/... are the owner's own view; /share/... is public.
        val ownerOnly = host == "photos.google.com" && !Regex("""^(/u/\d+)?/share/""").containsMatchIn(path)
        return Result.Link(url, ownerOnly)
    }
}
