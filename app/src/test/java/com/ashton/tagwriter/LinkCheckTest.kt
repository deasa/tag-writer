package com.ashton.tagwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkCheckTest {

    private fun link(text: String) = LinkCheck.check(text) as LinkCheck.Result.Link

    @Test
    fun shareLinkIsAccepted() {
        val r = link("https://photos.app.goo.gl/AbC123xyz")
        assertEquals("https://photos.app.goo.gl/AbC123xyz", r.url)
        assertFalse(r.ownerOnly)
    }

    @Test
    fun linkInsideMessageTextIsExtracted() {
        assertEquals(
            "https://photos.app.goo.gl/Qq9",
            link("Here's the Iceland album! https://photos.app.goo.gl/Qq9 love, Mom").url
        )
    }

    @Test
    fun trailingPunctuationIsTrimmed() {
        assertEquals("https://photos.app.goo.gl/Qq9", LinkCheck.extractUrl("Album: https://photos.app.goo.gl/Qq9."))
        assertEquals("https://photos.app.goo.gl/Qq9", LinkCheck.extractUrl("(https://photos.app.goo.gl/Qq9)"))
    }

    @Test
    fun anyLinkIsAccepted() {
        assertFalse(link("https://example.com/page").ownerOnly)
        assertFalse(link("https://docs.google.com/document/d/abc/edit").ownerOnly)
        assertFalse(link("https://www.youtube.com/watch?v=abc").ownerOnly)
        assertFalse(link("http://plain-http.example.org").ownerOnly)
    }

    @Test
    fun sharedAlbumUrlIsNotOwnerOnly() {
        assertFalse(link("https://photos.google.com/share/AF1Qip?key=abc").ownerOnly)
        assertFalse(link("https://photos.google.com/u/1/share/AF1Qip?key=abc").ownerOnly)
    }

    @Test
    fun ownerOnlyPhotosUrlsAreFlagged() {
        assertTrue(link("https://photos.google.com/album/AF1Qip").ownerOnly)
        assertTrue(link("https://photos.google.com/u/0/album/AF1Qip").ownerOnly)
        assertTrue(link("HTTPS://Photos.Google.com/photo/AF1Qip").ownerOnly)
    }

    @Test
    fun lookalikeHostIsNotFlagged() {
        assertFalse(link("https://photos.google.com.example.com/album/x").ownerOnly)
    }

    @Test
    fun noLink() {
        assertTrue(LinkCheck.check("just some text") is LinkCheck.Result.NoLink)
        assertTrue(LinkCheck.check(null) is LinkCheck.Result.NoLink)
        assertNull(LinkCheck.extractUrl(""))
    }
}
