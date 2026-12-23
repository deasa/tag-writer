package com.ashton.tagwriter

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Every tag written, newest first. This is the "which tag opens what" record. */
class TagLog(context: Context) {

    data class Entry(val label: String, val url: String, val writtenAt: Long)

    private val prefs = context.getSharedPreferences("tag_log", Context.MODE_PRIVATE)

    fun entries(): List<Entry> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        val arr = try { JSONArray(raw) } catch (e: Exception) { return emptyList() }
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Entry(o.optString("label"), o.optString("url"), o.optLong("writtenAt"))
        }
    }

    fun add(entry: Entry) {
        val all = listOf(entry) + entries()
        val arr = JSONArray()
        all.forEach {
            arr.put(JSONObject().put("label", it.label).put("url", it.url).put("writtenAt", it.writtenAt))
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    /** Plain-text export: paste it into a note or email as a backup. */
    fun asText(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return buildString {
            appendLine("Tag Writer log: which tag opens what")
            appendLine()
            entries().forEach {
                appendLine("${fmt.format(Date(it.writtenAt))}  ${it.label.ifBlank { "(no label)" }}")
                appendLine("    ${it.url}")
            }
        }
    }

    /** One link and every tag it's on. [latest] is the newest; [label] is the newest one that isn't blank. */
    data class Written(val label: String, val latest: Entry, val count: Int)

    companion object {
        private const val KEY = "entries"

        /** Entries for the same page together, in the order each was last written. */
        fun group(entries: List<Entry>): List<Written> =
            entries.groupBy { LinkCheck.normalise(it.url) }.values.map { same ->
                Written(same.firstOrNull { it.label.isNotBlank() }?.label.orEmpty(), same.first(), same.size)
            }
    }
}
