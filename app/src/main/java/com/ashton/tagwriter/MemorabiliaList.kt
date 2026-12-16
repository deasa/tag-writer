package com.ashton.tagwriter

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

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

    // Personal: /macros/s/<id>/exec (or /macros/u/1/s/...). Workspace: /a/macros/<domain>/s/<id>/exec,
    // and the older /a/<domain>/macros/s/<id>/exec.
    private val webAppPath = Regex("""^/(a/macros/[^/]+/|a/[^/]+/macros/|macros/(u/\d+/)?)s/[A-Za-z0-9_-]+/exec$""")

    /** An Apps Script web app URL, i.e. the link that connects Tag Writer to the list. */
    fun isListUrl(url: String): Boolean {
        val rest = url.substringAfter("://", "")
        val host = rest.substringBefore('/').substringBefore('?').lowercase()
        val path = rest.removePrefix(rest.substringBefore('/')).substringBefore('?').substringBefore('#')
        return url.startsWith("https://", ignoreCase = true) && host == "script.google.com" && webAppPath.matches(path)
    }

    // ---- Errors --------------------------------------------------------------------------------

    /** The web app answered with an HTTP error, e.g. 404 once the deployment is deleted. */
    class HttpStatus(val code: Int) : IOException("The list answered $code")

    /** A web page came back instead of JSON: usually Google's sign-in page. */
    class NotTheList(val signIn: Boolean) : IOException("The list sent a web page instead of the list")

    /** The script itself answered ok:false; the message is its own error text. */
    class ScriptError(message: String) : IOException(message)

    /** What to tell Dad for a failed load, so he knows whether it's his internet or Mom's script. */
    fun describe(e: Throwable): String = when (e) {
        is ScriptError -> "The list's script reported a problem: ${e.message}"
        is HttpStatus -> if (e.code == 404) {
            "The list link no longer works. The web app was probably deleted or replaced by a new " +
                "deployment. Ask Mom for the current web app link, then share it to Tag Writer."
        } else {
            "The list answered with an error (${e.code}). Tap Refresh to try again."
        }
        is NotTheList -> if (e.signIn) {
            "The list asks for a Google sign-in, so its access isn't set to Anyone. In the script: " +
                "Deploy → Manage deployments → edit → Who has access: Anyone."
        } else {
            "The list sent a web page instead of the list. Check that the web app's Who has access " +
                "is set to Anyone, then tap Refresh."
        }
        is UnknownHostException, is ConnectException, is NoRouteToHostException ->
            "No internet connection. Connect, then tap Refresh."
        is SocketTimeoutException -> "The list took too long to answer. Tap Refresh to try again."
        is JSONException -> "The list sent something Tag Writer couldn't read. Tap Refresh to try again."
        else -> "Couldn't load the list (${e.message ?: e.javaClass.simpleName}). Tap Refresh to try again."
    }

    private fun looksLikeSignIn(html: String): Boolean =
        html.contains("accounts.google.com", ignoreCase = true) || html.contains("ServiceLogin") ||
            html.contains("Sign in", ignoreCase = true)

    // ---- Parsing -------------------------------------------------------------------------------

    /** Text value, treating JSON null as blank (Android's optString would give "null"). */
    private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)

    /** Throws [NotTheList] for an HTML page, [ScriptError] for `ok: false`, JSONException for anything else malformed. */
    fun parse(json: String): Snapshot {
        if (json.trimStart().startsWith("<")) throw NotTheList(looksLikeSignIn(json))
        val o = JSONObject(json)
        if (!o.optBoolean("ok", false)) {
            throw ScriptError(o.text("error").ifBlank { "The list said no" })
        }
        val arr = o.optJSONArray("items")
        val items = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val it = arr!!.optJSONObject(i) ?: return@mapNotNull null
            val link = it.text("link").trim()
            if (link.isEmpty()) null
            else Item(
                id = it.text("id").trim(),
                name = it.text("name").trim(),
                whenText = it.text("when").trim(),
                link = link,
                tagged = it.optBoolean("tagged", false),
            )
        }
        return Snapshot(items, o.text("formUrl").takeIf { it.isNotBlank() })
    }

    /** Untagged items whose link is the same page as the one just written (see [LinkCheck.normalise]). */
    fun matching(snapshot: Snapshot?, writtenUrl: String): List<Item> =
        snapshot?.needsTag.orEmpty().filter { LinkCheck.sameLink(writtenLink(it.link), writtenUrl) }

    /** The link as Tag Writer would write it for this item. */
    fun writtenLink(link: String): String = LinkCheck.extractUrl(link) ?: link

    // ---- Ticks waiting for the sheet -------------------------------------------------------------

    /** A link written from a share, the clipboard or the log, waiting to be matched to an item. */
    data class PendingUrl(val url: String, val writtenAt: Long)

    /**
     * Items written but not yet confirmed as tagged by the sheet. [ids] are items known to need
     * ticking; [urls] are written links not yet matched to an item (the list may not have loaded,
     * or the form may not have added the row yet). Persisted, so a restart or a failed request
     * never loses a tick.
     */
    data class Pending(val ids: Set<String> = emptySet(), val urls: List<PendingUrl> = emptyList()) {
        val isEmpty: Boolean get() = ids.isEmpty() && urls.isEmpty()

        fun toJson(): String = JSONObject()
            .put("ids", JSONArray(ids.toList()))
            .put("urls", JSONArray(urls.map { JSONObject().put("url", it.url).put("at", it.writtenAt) }))
            .toString()

        companion object {
            fun fromJson(json: String?): Pending {
                if (json.isNullOrBlank()) return Pending()
                return try {
                    val o = JSONObject(json)
                    val ids = o.optJSONArray("ids")
                    val urls = o.optJSONArray("urls")
                    Pending(
                        ids = (0 until (ids?.length() ?: 0)).mapNotNull { ids!!.optString(it).takeIf { s -> s.isNotBlank() } }.toSet(),
                        urls = (0 until (urls?.length() ?: 0)).mapNotNull { i ->
                            urls!!.optJSONObject(i)?.let { u -> PendingUrl(u.optString("url"), u.optLong("at")) }
                                ?.takeIf { it.url.isNotBlank() }
                        },
                    )
                } catch (e: JSONException) {
                    Pending()
                }
            }
        }
    }

    object Ticks {
        /** A written link that matches no item is forgotten after this long. */
        const val URL_KEEP_MS = 7L * 24 * 60 * 60 * 1000

        /** The list as it should look: every pending tick shown as done. */
        fun overlay(snapshot: Snapshot, pending: Pending): Snapshot {
            if (pending.isEmpty) return snapshot
            return snapshot.copy(items = snapshot.items.map { item ->
                val done = !item.tagged && (item.id in pending.ids ||
                    pending.urls.any { LinkCheck.sameLink(writtenLink(item.link), it.url) })
                if (done) item.copy(tagged = true) else item
            })
        }

        /**
         * After a fresh copy of the list arrives:
         * - an id the sheet shows as tagged is confirmed, so it's dropped; so is one no longer in the list.
         * - a written link that matches untagged items becomes their ids, to be marked.
         * - a written link that only matches tagged items is already done, and one matching only
         *   items without an ID can't be marked; both are dropped. One that matches nothing is
         *   kept for [URL_KEEP_MS] in case the row turns up later.
         */
        fun reconcile(server: Snapshot, pending: Pending, now: Long): Pending {
            val byId = server.items.associateBy { it.id }
            val ids = pending.ids.filter { id -> byId[id]?.let { !it.tagged } == true }.toMutableSet()
            val urls = mutableListOf<PendingUrl>()
            for (p in pending.urls) {
                if (now - p.writtenAt > URL_KEEP_MS) continue
                val all = server.items.filter { LinkCheck.sameLink(writtenLink(it.link), p.url) }
                val untagged = all.filter { !it.tagged && it.id.isNotBlank() }
                when {
                    untagged.isNotEmpty() -> ids += untagged.map { it.id }
                    all.isEmpty() -> urls += p
                }
            }
            return Pending(ids, urls)
        }
    }

    // ---- Network (blocking: call off the main thread) ------------------------------------

    /** The list, plus its raw JSON for [Store.save]. */
    fun fetch(listUrl: String): Pair<Snapshot, String> {
        val json = request(listUrl, null)
        return parse(json) to json
    }

    /** Ticks one item in the sheet. [link] helps the script pick the right row if IDs were copied. */
    fun markTagged(listUrl: String, id: String, link: String = ""): Boolean = try {
        val body = JSONObject().put("action", "markTagged").put("id", id)
        if (link.isNotBlank()) body.put("link", link)
        JSONObject(request(listUrl, body.toString())).optBoolean("ok", false)
    } catch (e: Exception) {
        false
    }

    /**
     * Apps Script answers /exec with a redirect to script.googleusercontent.com, where the
     * response waits to be collected with a GET. So: send once, then follow redirects as GETs.
     */
    private fun request(url: String, postBody: String?): String {
        var target = URL(url)
        val secure = target.protocol == "https"
        var body = postBody
        repeat(5) { hop ->
            if (target.host.equals("accounts.google.com", ignoreCase = true)) throw NotTheList(signIn = true)
            val conn = target.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000
            // The script can take several seconds to wake up and may wait up to 30 s for its lock.
            conn.readTimeout = if (hop == 0) 40000 else 20000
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
                    if (secure && target.protocol != "https") throw IOException("The list redirected to an insecure address")
                    body = null
                    return@repeat
                }
                if (code != 200) throw HttpStatus(code)
                return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    // ---- Saved connection, last copy of the list, and pending ticks ---------------------------

    class Store(context: Context) {
        private val prefs = context.getSharedPreferences("memorabilia", Context.MODE_PRIVATE)

        /** The connected list. Setting a different one forgets the old list's copy and ticks. */
        var url: String?
            get() = prefs.getString(KEY_URL, null)
            set(v) {
                val edit = prefs.edit().putString(KEY_URL, v)
                if (v != url) edit.remove(KEY_JSON).remove(KEY_PENDING)
                edit.apply()
            }

        /** The last list fetched, so it shows straight away and offline. */
        val cached: Snapshot?
            get() = prefs.getString(KEY_JSON, null)?.let { runCatching { parse(it) }.getOrNull() }

        fun save(json: String) = prefs.edit().putString(KEY_JSON, json).apply()

        var pending: Pending
            get() = Pending.fromJson(prefs.getString(KEY_PENDING, null))
            set(v) = prefs.edit().putString(KEY_PENDING, v.toJson()).apply()

        /** The list link last disconnected, so a copy of it still on the clipboard can't reconnect it. */
        var dismissedUrl: String?
            get() = prefs.getString(KEY_DISMISSED, null)
            set(v) = prefs.edit().putString(KEY_DISMISSED, v).apply()

        fun disconnect() {
            val old = url
            prefs.edit().remove(KEY_URL).remove(KEY_JSON).remove(KEY_PENDING).putString(KEY_DISMISSED, old).apply()
        }

        private companion object {
            const val KEY_URL = "url"
            const val KEY_JSON = "json"
            const val KEY_PENDING = "pending"
            const val KEY_DISMISSED = "dismissed"
        }
    }
}
