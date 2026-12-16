package com.ashton.tagwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** QA: edge cases for LinkCheck. Failing tests here are real findings, kept on purpose. */
class LinkCheckQaTest {

    private fun link(text: String) = LinkCheck.check(text) as LinkCheck.Result.Link

    // ---- extractUrl ------------------------------------------------------------------------

    @Test
    fun wikipediaStyleParenthesesInPathAreKept() {
        // A balanced ")" is part of the URL; trimming it writes a broken link to the tag.
        assertEquals(
            "https://en.wikipedia.org/wiki/Mercury_(planet)",
            LinkCheck.extractUrl("https://en.wikipedia.org/wiki/Mercury_(planet)")
        )
    }

    @Test
    fun parenthesisedLinkStillTrimsTheOuterParen() {
        assertEquals("https://example.com/a", LinkCheck.extractUrl("see (https://example.com/a)"))
        assertEquals("https://example.com/a", LinkCheck.extractUrl("[album](https://example.com/a)"))
    }

    @Test
    fun schemeWithNothingAfterItIsNoLink() {
        assertTrue(LinkCheck.check("type https:// then paste") is LinkCheck.Result.NoLink)
        assertTrue(LinkCheck.check("ends with https://.") is LinkCheck.Result.NoLink)
    }

    @Test
    fun firstOfSeveralLinksIsUsed() {
        assertEquals("https://a.test/1", LinkCheck.extractUrl("https://a.test/1 and https://b.test/2"))
    }

    @Test
    fun linkGluedToTextAndNewlines() {
        assertEquals("https://a.test/x", LinkCheck.extractUrl("Album:\nhttps://a.test/x\nLove, Mom"))
        assertEquals("https://a.test/x", LinkCheck.extractUrl("\"https://a.test/x\""))
        assertEquals("https://a.test/x", LinkCheck.extractUrl("<https://a.test/x>"))
    }

    @Test
    fun queryAndFragmentAreKept() {
        assertEquals(
            "https://www.youtube.com/watch?v=abc&t=10s#x",
            LinkCheck.extractUrl("watch https://www.youtube.com/watch?v=abc&t=10s#x!")
        )
    }

    @Test
    fun unicodeInPathIsKept() {
        assertEquals("https://example.com/café/ø", LinkCheck.extractUrl("https://example.com/café/ø"))
    }

    @Test
    fun nonHttpSchemesAreNotLinks() {
        assertTrue(LinkCheck.check("ftp://example.com/x") is LinkCheck.Result.NoLink)
        assertTrue(LinkCheck.check("javascript:alert(1)") is LinkCheck.Result.NoLink)
        assertNull(LinkCheck.extractUrl("   \n\t "))
    }

    @Test
    fun bareWwwHostGetsHttps() {
        // Changed by the fixer: the decision is to accept bare www. addresses (smoke #9).
        assertEquals("https://www.example.com", link("www.example.com").url)
        assertEquals("https://www.example.com/a", link("see www.example.com/a.").url)
        assertTrue(LinkCheck.check("ftp://www.example.com") is LinkCheck.Result.NoLink)
    }

    @Test
    fun hugeTextDoesNotBlowUp() {
        val text = "x".repeat(500_000) + " https://a.test/end"
        assertEquals("https://a.test/end", LinkCheck.extractUrl(text))
    }

    // ---- ownerOnly -------------------------------------------------------------------------

    @Test
    fun ownerOnlyWithExplicitPort() {
        assertTrue(link("https://photos.google.com:443/album/AF1Qip").ownerOnly)
    }

    @Test
    fun ownerOnlyAlbumWithQueryOnly() {
        assertTrue(link("https://photos.google.com/album/AF1Qip?hl=en").ownerOnly)
    }

    @Test
    fun shareLinkWithQueryRightAfterHostIsNotFlaggedWrongly() {
        // host parsing stops at '?', path then starts with "?..."
        assertTrue(link("https://photos.google.com?foo=bar").ownerOnly)
    }

    @Test
    fun sharePathLookalikeIsStillOwnerOnly() {
        assertTrue(link("https://photos.google.com/album/share/AF1Qip").ownerOnly)
        assertFalse(link("https://photos.google.com/share/AF1Qip/photo/xyz?key=k").ownerOnly)
    }

    @Test
    fun userInfoTrickIsNotFlaggedAsPhotos() {
        assertFalse(link("https://photos.google.com@evil.test/album/x").ownerOnly)
    }

    @Test
    fun otherGoogleHostsAreNotOwnerOnly() {
        assertFalse(link("https://photos.app.goo.gl/abc").ownerOnly)
        assertFalse(link("https://goo.gl/photos/abc").ownerOnly)
        assertFalse(link("https://lh3.googleusercontent.com/pw/abc").ownerOnly)
    }
}
