package com.ashton.tagwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class MemorabiliaListTest {

    @Test
    fun recognisesAppsScriptWebAppLinks() {
        assertTrue(MemorabiliaList.isListUrl("https://script.google.com/macros/s/AKfycbx_Ab-12/exec"))
        assertTrue(MemorabiliaList.isListUrl("https://script.google.com/macros/u/1/s/AKfycbx/exec"))
        assertTrue(MemorabiliaList.isListUrl("https://script.google.com/a/example.com/macros/s/AKfycbx/exec"))
        // The form Workspace accounts use today (review-app #11, acceptance F-6).
        assertTrue(MemorabiliaList.isListUrl("https://script.google.com/a/macros/example.com/s/AKfycbx/exec"))
        assertTrue(MemorabiliaList.isListUrl("https://script.google.com/macros/s/AKfycbx/exec?x=1"))
    }

    @Test
    fun otherLinksAreNotListLinks() {
        assertFalse(MemorabiliaList.isListUrl("https://script.google.com/macros/s/AKfycbx/dev"))
        assertFalse(MemorabiliaList.isListUrl("https://script.google.com/home/projects/abc/edit"))
        assertFalse(MemorabiliaList.isListUrl("http://script.google.com/macros/s/AKfycbx/exec"))
        assertFalse(MemorabiliaList.isListUrl("https://script.google.com.evil.com/macros/s/AKfycbx/exec"))
        assertFalse(MemorabiliaList.isListUrl("https://photos.app.goo.gl/abc"))
    }

    private val sample = """
        {"ok": true, "formUrl": "https://docs.google.com/forms/d/e/x/viewform", "items": [
          {"id": "a1", "name": "Cozumel shell", "when": "April 2025", "link": "https://docs.google.com/document/d/D/edit?usp=sharing", "tagged": false},
          {"id": "b2", "name": "Concert video", "when": "", "link": "https://youtu.be/abc", "tagged": true},
          {"id": "c3", "name": "No link yet", "when": "", "link": "", "tagged": false}
        ]}
    """.trimIndent()

    @Test
    fun parsesItemsAndSkipsOnesWithoutLinks() {
        val snap = MemorabiliaList.parse(sample)
        assertEquals(2, snap.items.size)
        assertEquals(listOf("a1"), snap.needsTag.map { it.id })
        assertEquals("April 2025", snap.items[0].whenText)
        assertEquals("https://docs.google.com/forms/d/e/x/viewform", snap.formUrl)
    }

    @Test
    fun missingFormUrlIsNull() {
        assertNull(MemorabiliaList.parse("""{"ok": true, "items": []}""").formUrl)
    }

    @Test(expected = IOException::class)
    fun notOkIsAnError() {
        MemorabiliaList.parse("""{"ok": false, "error": "Run setup() first."}""")
    }

    @Test
    fun matchingFindsOnlyUntaggedItemsWithThatLink() {
        val snap = MemorabiliaList.parse(sample)
        assertEquals(listOf("a1"), MemorabiliaList.matching(snap, "https://docs.google.com/document/d/D/edit?usp=sharing").map { it.id })
        assertTrue(MemorabiliaList.matching(snap, "https://youtu.be/abc").isEmpty()) // already tagged
        assertTrue(MemorabiliaList.matching(null, "https://youtu.be/abc").isEmpty())
    }
}
