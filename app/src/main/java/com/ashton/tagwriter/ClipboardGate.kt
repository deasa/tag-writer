package com.ashton.tagwriter

import android.content.Context

/**
 * Decides whether a link on the clipboard should be picked up when the app comes to the front.
 * Each clip is acted on once: the last one handled is saved (its ClipDescription timestamp and
 * link), so it isn't offered again after Cancel, a rotation, dark mode or the app being killed.
 * Pure logic apart from [Store], so it can be unit tested.
 */
object ClipboardGate {

    /** A clipboard item: when it was copied (0 if unknown) and the link in it ("" if none). */
    data class Clip(val timestamp: Long, val url: String)

    enum class Decision { OFFER, CONNECT, SKIP }

    /** Newer than the last clip handled. Falls back to comparing links when a timestamp is missing. */
    fun isNew(clip: Clip, lastHandled: Clip?): Boolean = when {
        lastHandled == null -> true
        clip.timestamp > 0 && lastHandled.timestamp > 0 -> clip.timestamp > lastHandled.timestamp
        else -> clip.url != lastHandled.url
    }

    fun decide(
        clip: Clip,
        lastHandled: Clip?,
        isListUrl: Boolean,
        connectedListUrl: String?,
        dismissedListUrl: String?,
        lastWrittenUrl: String?,
    ): Decision = when {
        clip.url.isEmpty() || !isNew(clip, lastHandled) -> Decision.SKIP
        isListUrl -> if (clip.url == connectedListUrl || clip.url == dismissedListUrl) Decision.SKIP else Decision.CONNECT
        clip.url == lastWrittenUrl -> Decision.SKIP
        else -> Decision.OFFER
    }

    class Store(context: Context) {
        private val prefs = context.getSharedPreferences("clipboard", Context.MODE_PRIVATE)

        var lastHandled: Clip?
            get() = prefs.getString("url", null)?.let { Clip(prefs.getLong("timestamp", 0), it) }
            set(v) {
                if (v == null) prefs.edit().clear().apply()
                else prefs.edit().putString("url", v.url).putLong("timestamp", v.timestamp).apply()
            }
    }
}
