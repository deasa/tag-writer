package com.ashton.tagwriter

import android.content.Context
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Mom's memorabilia index, read through the Apps Script web app in apps-script/Code.gs.
 * Items come from the Google Form (Mom or Dad can add them); Tag Writer shows the ones without
 * a sticker yet and marks them tagged once written.
 */
object MemorabiliaList {

    data class Item(val id: String, val name: String, val whenText: String, val link: String, val tagged: Boolean)

    data class Snapshot(val items: List<Item>, val formUrl: String?) {
        val needsTag: List<Item> get() = items.filter { !it.tagged }
    }

    private val webAppPath = Regex("""^/(a/[^/]+/)?macros/(u/\d+/)?s/[A-Za-z0-9_-]+/exec$""")

    /** An Apps Script web app URL, i.e. the link that connects Tag Writer to the list. */
    fun isListUrl(url: String): Boolean {
        val rest = url.substringAfter("://", "")
        val host = rest.substringBefore('/').substringBefore('?').lowercase()
        val path = rest.removePrefix(rest.substringBefore('/')).substringBefore('?').substringBefore('#')
        return url.startsWith("https://", ignoreCase = true) && host == "script.google.com" && webAppPath.matches(path)
    }

    /** Throws on malformed JSON or `ok: false`. */
    fun parse(json: String): Snapshot {
        val o = JSONObject(json)
        if (!o.optBoolean("ok", false)) throw IOException(o.optString("error", "The list said no"))
        val arr = o.optJSONArray("items")
        val items = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val it = arr!!.getJSONObject(i)
            val link = it.optString("link").trim()
            if (link.isEmpty()) null
            else Item(
                id = it.optString("id"),
                name = it.optString("name").trim(),
                whenText = it.optString("when").trim(),
                link = link,
                tagged = it.optBoolean("tagged", false),
            )
        }
        return Snapshot(items, o.optString("formUrl").takeIf { it.isNotBlank() })
    }

    /** Untagged items whose link is the one just written. */
    fun matching(snapshot: Snapshot?, writtenUrl: String): List<Item> =
        snapshot?.needsTag.orEmpty().filter { (LinkCheck.extractUrl(it.link) ?: it.link) == writtenUrl }

    // ---- Network (blocking: call off the main thread) ------------------------------------

    /** The list, plus its raw JSON for [Store.save]. */
    fun fetch(listUrl: String): Pair<Snapshot, String> {
        val json = request(listUrl, null)
        return parse(json) to json
    }

    fun markTagged(listUrl: String, id: String): Boolean = try {
        JSONObject(request(listUrl, JSONObject().put("action", "markTagged").put("id", id).toString()))
            .optBoolean("ok", false)
    } catch (e: Exception) {
        false
    }

    /**
     * Apps Script answers /exec with a redirect to script.googleusercontent.com, where the
     * response waits to be collected with a GET. So: send once, then follow redirects as GETs.
     */
    private fun request(url: String, postBody: String?): String {
        var target = URL(url)
        var body = postBody
        repeat(5) {
            val conn = target.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000
            conn.readTimeout = 30000 // the script can take a few seconds to wake up
            try {
                if (body != null) {
                    conn.requestMethod = "POST"
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body!!.toByteArray()) }
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    target = URL(target, conn.getHeaderField("Location") ?: throw IOException("Redirect without a location"))
                    body = null
                    return@repeat
                }
                if (code != 200) throw IOException("The list answered $code")
                return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    // ---- Saved connection and last copy of the list ---------------------------------------

    class Store(context: Context) {
        private val prefs = context.getSharedPreferences("memorabilia", Context.MODE_PRIVATE)

        var url: String?
            get() = prefs.getString("url", null)
            set(v) = prefs.edit().putString("url", v).remove("json").apply()

        /** The last list fetched, so it shows straight away and offline. */
        val cached: Snapshot?
            get() = prefs.getString("json", null)?.let { runCatching { parse(it) }.getOrNull() }

        fun save(json: String) = prefs.edit().putString("json", json).apply()

        fun clear() = prefs.edit().clear().apply()
    }
}
