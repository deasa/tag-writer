package com.ashton.tagwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitleLookupTest {

    @Test
    fun prefersOgTitle() {
        val html = """<html><head><title>Other - Google Photos</title>
            <meta property="og:title" content="Cozumel Anniversary! · Apr 29 – May 3, 2025 📸"></head></html>"""
        assertEquals("Cozumel Anniversary! · Apr 29 – May 3, 2025 📸", TitleLookup.extractTitle(html))
    }

    @Test
    fun fallsBackToTitleTagAndStripsSuffix() {
        assertEquals("Iceland 2027", TitleLookup.extractTitle("<title>Iceland 2027 - Google Photos</title>"))
    }

    @Test
    fun decodesEntities() {
        val html = """<meta content="Mom &amp; Dad&#39;s trip &#x1F4F8;" property="og:title">"""
        assertEquals("Mom & Dad's trip 📸", TitleLookup.extractTitle(html))
    }

    @Test
    fun genericTitleIsIgnored() {
        assertNull(TitleLookup.extractTitle("<title>Google Photos</title>"))
        assertNull(TitleLookup.extractTitle("<html>no title</html>"))
    }
}
