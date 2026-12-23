package com.ashton.tagwriter

/** Plain words for where a link goes, so screens don't have to show raw web addresses. */
object LinkKind {

    fun name(url: String): String {
        val host = LinkCheck.host(url).removePrefix("www.").removePrefix("m.")
        val path = "/" + url.substringAfter("://", "").substringAfter('/', "")
        return when {
            host == "docs.google.com" -> when {
                path.startsWith("/document/") -> "Google Doc"
                path.startsWith("/spreadsheets/") -> "Google Sheet"
                path.startsWith("/presentation/") -> "Google Slides"
                path.startsWith("/forms/") -> "Google Form"
                else -> "Google Docs"
            }
            host == "photos.app.goo.gl" || host == "photos.google.com" -> "Google Photos"
            host == "drive.google.com" -> "Google Drive"
            host == "youtu.be" || host == "youtube.com" -> "YouTube"
            host.isEmpty() -> "Not a web address"
            else -> host
        }
    }
}
