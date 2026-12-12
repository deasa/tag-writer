package com.ashton.tagwriter

/**
 * Pulls a URL out of shared text and decides whether it is safe to put on a tag.
 * Pure Kotlin (no Android types) so it can be unit tested on the JVM.
 */
object LinkCheck {

    sealed class Result {
        /** A link anyone can open, e.g. a Google Photos share link. */
        data class Good(val url: String, val kind: String) : Result()

        /** A real link, but not one we recognise. Writable after a warning. */
        data class Unknown(val url: String) : Result()

        /** A Google Photos link that only the owner can open. Never write it. */
        data class Private(val url: String) : Result()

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
        val lower = url.lowercase()
        val hostAndPath = lower.substringAfter("://")
        val host = hostAndPath.substringBefore('/').substringBefore('?')
        val path = hostAndPath.removePrefix(host)

        return when {
            host == "photos.app.goo.gl" ->
                Result.Good(url, "Google Photos share link")

            host == "photos.google.com" && Regex("""^(/u/\d+)?/share/""").containsMatchIn(path) ->
                Result.Good(url, "Google Photos shared album")

            host == "photos.google.com" ->
                // /album/..., /photo/..., /u/0/album/... are owner-only browser URLs.
                Result.Private(url)

            host == "docs.google.com" || host == "drive.google.com" ->
                Result.Good(url, "Google Docs / Drive link")

            else -> Result.Unknown(url)
        }
    }
}
