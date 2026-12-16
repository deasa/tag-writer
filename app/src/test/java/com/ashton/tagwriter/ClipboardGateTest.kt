package com.ashton.tagwriter

import com.ashton.tagwriter.ClipboardGate.Clip
import com.ashton.tagwriter.ClipboardGate.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a copied link is picked up on return to the app (R-2). */
class ClipboardGateTest {

    private val list = "https://script.google.com/macros/s/AKfy/exec"

    private fun decide(
        clip: Clip,
        last: Clip? = null,
        connected: String? = null,
        dismissed: String? = null,
        lastWritten: String? = null,
    ) = ClipboardGate.decide(clip, last, MemorabiliaList.isListUrl(clip.url), connected, dismissed, lastWritten)

    @Test
    fun aNewLinkIsOffered() {
        assertEquals(Decision.OFFER, decide(Clip(100, "https://a.test")))
        assertEquals(Decision.OFFER, decide(Clip(200, "https://b.test"), last = Clip(100, "https://a.test")))
    }

    @Test
    fun theSameClipIsNeverOfferedTwice() {
        // smoke #3: after Cancel, a rotation, dark mode or process death the saved clip still counts.
        assertEquals(Decision.SKIP, decide(Clip(100, "https://a.test"), last = Clip(100, "https://a.test")))
        assertEquals(Decision.SKIP, decide(Clip(90, "https://a.test"), last = Clip(100, "https://a.test")))
    }

    @Test
    fun copyingTheSameLinkAgainIsANewClip() {
        assertEquals(Decision.OFFER, decide(Clip(300, "https://a.test"), last = Clip(100, "https://a.test")))
    }

    @Test
    fun withoutTimestampsTheLinkDecides() {
        assertFalse(ClipboardGate.isNew(Clip(0, "https://a.test"), Clip(0, "https://a.test")))
        assertTrue(ClipboardGate.isNew(Clip(0, "https://b.test"), Clip(0, "https://a.test")))
    }

    @Test
    fun theLinkJustWrittenIsSkipped() {
        assertEquals(Decision.SKIP, decide(Clip(100, "https://a.test"), lastWritten = "https://a.test"))
    }

    @Test
    fun listLinksConnectUnlessConnectedOrDismissed() {
        assertEquals(Decision.CONNECT, decide(Clip(100, list)))
        assertEquals(Decision.SKIP, decide(Clip(100, list), connected = list))
        // smoke #2 / review-app #5: Disconnect must stick even with the link still copied.
        assertEquals(Decision.SKIP, decide(Clip(500, list), dismissed = list))
        assertEquals(Decision.CONNECT, decide(Clip(500, "https://script.google.com/macros/s/OTHER/exec"), dismissed = list))
    }

    @Test
    fun aClipWithoutALinkIsSkipped() {
        assertEquals(Decision.SKIP, decide(Clip(100, "")))
    }
}
