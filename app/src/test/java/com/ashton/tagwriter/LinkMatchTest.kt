package com.ashton.tagwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Link normalisation for R-19 matching, bracket trimming, and the NDEF size check. */
class LinkMatchTest {

    @Test
    fun docsLinksFromDifferentAppsAreTheSameDocument() {
        val sheet = "https://docs.google.com/document/d/1AbC_d-9/edit?usp=sharing"
        assertTrue(LinkCheck.sameLink(sheet, "https://docs.google.com/document/d/1AbC_d-9/edit?usp=drivesdk"))
        assertTrue(LinkCheck.sameLink(sheet, "https://docs.google.com/document/d/1AbC_d-9/edit?usp=share_link"))
        assertTrue(LinkCheck.sameLink(sheet, "https://docs.google.com/document/u/0/d/1AbC_d-9/"))
        assertTrue(LinkCheck.sameLink(sheet, "https://DOCS.google.com/document/d/1AbC_d-9/preview"))
        assertFalse(LinkCheck.sameLink(sheet, "https://docs.google.com/document/d/OTHER/edit"))
    }

    @Test
    fun schemeAndHostCaseAndTrailingSlashAreIgnored() {
        assertEquals("https://example.com/a", LinkCheck.normalise("HTTPS://Example.COM/a/"))
        assertEquals("https://example.com", LinkCheck.normalise("https://example.com/"))
        assertTrue(LinkCheck.sameLink("https://example.com/a?x=1", "https://EXAMPLE.com/a/?x=1"))
    }

    @Test
    fun uspAndUtmParamsAreDroppedOthersKept() {
        assertEquals(
            "https://youtube.com/watch?v=abc&t=10",
            LinkCheck.normalise("https://youtube.com/watch?utm_source=x&v=abc&usp=sharing&t=10&UTM_Medium=y")
        )
        assertFalse(LinkCheck.sameLink("https://youtube.com/watch?v=abc", "https://youtube.com/watch?v=xyz"))
    }

    @Test
    fun pathCaseAndFragmentStillCount() {
        assertFalse(LinkCheck.sameLink("https://a.test/X", "https://a.test/x"))
        assertFalse(LinkCheck.sameLink("https://a.test/x#one", "https://a.test/x#two"))
    }

    @Test
    fun balancedBracketsStayUnbalancedOnesGo() {
        assertEquals("https://a.test/f_(x)", LinkCheck.extractUrl("https://a.test/f_(x)"))
        assertEquals("https://a.test/f_(x)", LinkCheck.extractUrl("(see https://a.test/f_(x))"))
        assertEquals("https://a.test/[1]", LinkCheck.extractUrl("https://a.test/[1]."))
        assertEquals("https://a.test/x", LinkCheck.extractUrl("{https://a.test/x}"))
    }

    @Test
    fun hostIsNeededAndPortsDontHideIt() {
        assertNull(LinkCheck.extractUrl("https://"))
        assertNull(LinkCheck.extractUrl("https://..."))
        assertEquals("photos.google.com", LinkCheck.host("https://me@Photos.Google.com:443/album/x"))
    }

    @Test
    fun ndefSizeMatchesAndroidsUriRecord() {
        // "https://" is abbreviated to one byte; header, type length, payload length and "U" add 4.
        assertEquals(4 + 1 + "photos.app.goo.gl/AbC".length, LinkCheck.ndefBytes("https://photos.app.goo.gl/AbC"))
        assertEquals(4 + 1 + "example.com".length, LinkCheck.ndefBytes("https://www.example.com"))
        assertEquals(4 + 1 + "example.com".length, LinkCheck.ndefBytes("HTTP://www.example.com"))
        // A payload of 256 bytes or more needs a long record (4-byte length).
        val long = "https://a.test/" + "x".repeat(300)
        assertEquals(7 + 1 + long.length - "https://".length, LinkCheck.ndefBytes(long))
    }

    @Test
    fun ntag215LimitIsAbout496Bytes() {
        assertTrue(LinkCheck.ndefBytes("https://a.test/" + "x".repeat(470)) <= LinkCheck.NTAG215_BYTES)
        assertTrue(LinkCheck.ndefBytes("https://a.test/" + "x".repeat(1500)) > LinkCheck.NTAG215_BYTES)
    }
}
