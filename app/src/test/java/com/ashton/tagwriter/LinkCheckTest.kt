package com.ashton.tagwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkCheckTest {

    @Test
    fun shareLinkIsGood() {
        val r = LinkCheck.check("https://photos.app.goo.gl/AbC123xyz")
        assertTrue(r is LinkCheck.Result.Good)
        assertEquals("https://photos.app.goo.gl/AbC123xyz", (r as LinkCheck.Result.Good).url)
    }

    @Test
    fun linkInsideMessageTextIsExtracted() {
        val r = LinkCheck.check("Here's the Iceland album! https://photos.app.goo.gl/Qq9 love, Mom")
        assertEquals("https://photos.app.goo.gl/Qq9", (r as LinkCheck.Result.Good).url)
    }

    @Test
    fun trailingPunctuationIsTrimmed() {
        assertEquals(
            "https://photos.app.goo.gl/Qq9",
            LinkCheck.extractUrl("Album: https://photos.app.goo.gl/Qq9.")
        )
        assertEquals(
            "https://photos.app.goo.gl/Qq9",
            LinkCheck.extractUrl("(https://photos.app.goo.gl/Qq9)")
        )
    }

    @Test
    fun sharedAlbumUrlIsGood() {
        assertTrue(LinkCheck.check("https://photos.google.com/share/AF1Qip?key=abc") is LinkCheck.Result.Good)
        assertTrue(LinkCheck.check("https://photos.google.com/u/1/share/AF1Qip?key=abc") is LinkCheck.Result.Good)
    }

    @Test
    fun ownerOnlyPhotosUrlsArePrivate() {
        assertTrue(LinkCheck.check("https://photos.google.com/album/AF1Qip") is LinkCheck.Result.Private)
        assertTrue(LinkCheck.check("https://photos.google.com/u/0/album/AF1Qip") is LinkCheck.Result.Private)
        assertTrue(LinkCheck.check("https://photos.google.com/photo/AF1Qip") is LinkCheck.Result.Private)
    }

    @Test
    fun hostMatchingIsCaseInsensitive() {
        assertTrue(LinkCheck.check("HTTPS://Photos.App.Goo.Gl/AbC") is LinkCheck.Result.Good)
    }

    @Test
    fun lookalikeHostIsNotTrusted() {
        assertTrue(LinkCheck.check("https://photos.app.goo.gl.evil.com/x") is LinkCheck.Result.Unknown)
    }

    @Test
    fun docsLinkIsGood() {
        assertTrue(LinkCheck.check("https://docs.google.com/document/d/abc/edit") is LinkCheck.Result.Good)
    }

    @Test
    fun otherLinkIsUnknown() {
        assertTrue(LinkCheck.check("https://example.com/page") is LinkCheck.Result.Unknown)
    }

    @Test
    fun noLink() {
        assertTrue(LinkCheck.check("just some text") is LinkCheck.Result.NoLink)
        assertTrue(LinkCheck.check(null) is LinkCheck.Result.NoLink)
        assertNull(LinkCheck.extractUrl(""))
    }
}
