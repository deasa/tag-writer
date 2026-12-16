package com.ashton.tagwriter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** QA: edge cases for TitleLookup.extractTitle / decodeEntities (pure logic). */
class TitleLookupQaTest {

    @Test
    fun apostropheInsideDoubleQuotedOgTitle() {
        // Any link can be written now; plenty of sites put a raw ' inside a "..." attribute.
        val html = """<meta property="og:title" content="Dad's 60th birthday">"""
        assertEquals("Dad's 60th birthday", TitleLookup.extractTitle(html))
    }

    @Test
    fun doubleQuoteInsideSingleQuotedOgTitle() {
        val html = """<meta property='og:title' content='The "big" trip'>"""
        assertEquals("The \"big\" trip", TitleLookup.extractTitle(html))
    }

    @Test
    fun emptyOgTitleFallsBackToTitleTag() {
        val html = """<head><meta property="og:title" content=""><title>Real title</title></head>"""
        assertEquals("Real title", TitleLookup.extractTitle(html))
    }

    @Test
    fun dataContentAttributeBeforeContentIsIgnored() {
        val html = """<meta data-content="wrong" property="og:title" content="Right">"""
        assertEquals("Right", TitleLookup.extractTitle(html))
    }

    @Test
    fun contentBeforeProperty() {
        assertEquals("Iceland", TitleLookup.extractTitle("""<meta content="Iceland" property="og:title" />"""))
    }

    @Test
    fun titleTagSpanningLinesIsCollapsed() {
        assertEquals("Line one line two", TitleLookup.extractTitle("<title>\n  Line one\n  line two\n</title>"))
    }

    @Test
    fun titleWithAttributes() {
        assertEquals("Hi", TitleLookup.extractTitle("""<title data-rh="true">Hi</title>"""))
    }

    @Test
    fun onlySuffixIsRemovedNotMiddleText() {
        assertEquals("My Google Photos tips", TitleLookup.extractTitle("<title>My Google Photos tips</title>"))
        assertEquals("Trip", TitleLookup.extractTitle("<title>Trip - Google Photos</title>"))
    }

    @Test
    fun whitespaceOnlyTitleIsNull() {
        assertNull(TitleLookup.extractTitle("<title>   </title>"))
        assertNull(TitleLookup.extractTitle("<title>&nbsp;</title>"))
    }

    @Test
    fun youtubeStyleSuffixIsLeftAlone() {
        assertEquals("Concert - YouTube", TitleLookup.extractTitle("<title>Concert - YouTube</title>"))
    }

    // ---- decodeEntities --------------------------------------------------------------------

    @Test
    fun doubleEncodedIsDecodedOnce() {
        assertEquals("&lt;", TitleLookup.decodeEntities("&amp;lt;"))
    }

    @Test
    fun outOfRangeCodePointDoesNotThrow() {
        // Character.toChars throws IllegalArgumentException above U+10FFFF.
        assertEquals("a&#x110000;b", TitleLookup.decodeEntities("a&#x110000;b"))
        assertEquals("a&#1114112;b", TitleLookup.decodeEntities("a&#1114112;b"))
    }

    @Test
    fun outOfRangeCodePointInPageStillGivesATitle() {
        assertEquals("Trip &#x110000;", TitleLookup.extractTitle("<title>Trip &#x110000;</title>"))
    }

    @Test
    fun hugeNumericEntityIsLeftAlone() {
        assertEquals("&#99999999999999;", TitleLookup.decodeEntities("&#99999999999999;"))
    }

    @Test
    fun commonNamedPunctuationEntitiesAreDecoded() {
        // Common in real page titles (WordPress, news sites): curly quotes and dashes.
        assertEquals("Mom’s trip – 2025…", TitleLookup.decodeEntities("Mom&rsquo;s trip &ndash; 2025&hellip;"))
    }

    @Test
    fun unknownEntityIsLeftAlone() {
        assertEquals("a &bogus; b", TitleLookup.decodeEntities("a &bogus; b"))
    }
}
