package com.ashton.tagwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the screens say about links and written tags. */
class ScreenTextTest {

    @Test fun linkKinds() {
        mapOf(
            "https://docs.google.com/document/d/abc/edit?usp=sharing" to "Google Doc",
            "https://docs.google.com/spreadsheets/d/abc" to "Google Sheet",
            "https://photos.app.goo.gl/x" to "Google Photos",
            "https://photos.google.com/share/x?key=y" to "Google Photos",
            "https://youtu.be/abc" to "YouTube",
            "https://m.youtube.com/watch?v=abc" to "YouTube",
            "https://www.etsy.com/listing/1" to "etsy.com",
            "https://example.org" to "example.org",
            "plain words" to "Not a web address",
        ).forEach { (url, name) -> assertEquals(url, name, LinkKind.name(url)) }
    }

    @Test fun tagsForTheSamePageAreGrouped() {
        val doc = "https://docs.google.com/document/d/abc/edit"
        val groups = TagLog.group(
            listOf(
                TagLog.Entry("", "$doc?usp=drivesdk", 5),
                TagLog.Entry("Video", "https://youtu.be/x", 4),
                TagLog.Entry("Shell", "$doc?usp=sharing", 3),
                TagLog.Entry("Old shell name", doc, 2),
            )
        )
        assertEquals(listOf("Shell", "Video"), groups.map { it.label })
        assertEquals(listOf(3, 1), groups.map { it.count })
        assertEquals(5L, groups[0].latest.writtenAt)
    }

    @Test fun photosShareLinkNeedsItsKey() {
        fun ownerOnly(u: String) = (LinkCheck.check(u) as LinkCheck.Result.Link).ownerOnly
        assertTrue(ownerOnly("https://photos.google.com/share/AF1Qip"))
        assertTrue(ownerOnly("https://photos.google.com/share/AF1Qip?key="))
        assertFalse(ownerOnly("https://photos.google.com/share/AF1Qip?pli=1&key=abc"))
    }
}
