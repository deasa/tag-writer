package com.ashton.tagwriter

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** QA: pure-logic edge cases for MemorabiliaList (parse, isListUrl, matching). */
class MemorabiliaListQaTest {

    // ---- isListUrl -------------------------------------------------------------------------

    @Test
    fun listUrlWithFragmentOrUpperCaseHost() {
        assertTrue(MemorabiliaList.isListUrl("https://script.google.com/macros/s/AKfy/exec#top"))
        assertTrue(MemorabiliaList.isListUrl("HTTPS://SCRIPT.GOOGLE.COM/macros/s/AKfy/exec"))
    }

    @Test
    fun lookalikesAreRejected() {
        assertFalse(MemorabiliaList.isListUrl("https://script.google.com@evil.test/macros/s/AKfy/exec"))
        assertFalse(MemorabiliaList.isListUrl("https://evil.test/script.google.com/macros/s/AKfy/exec"))
        assertFalse(MemorabiliaList.isListUrl("https://script.googleusercontent.com/macros/echo?user_content_key=x"))
        assertFalse(MemorabiliaList.isListUrl("https://script.google.com/macros/s//exec"))
        assertFalse(MemorabiliaList.isListUrl("https://script.google.com/macros/s/AK fy/exec"))
        assertFalse(MemorabiliaList.isListUrl(""))
        assertFalse(MemorabiliaList.isListUrl("script.google.com/macros/s/AKfy/exec"))
    }

    // ---- parse -----------------------------------------------------------------------------

    @Test
    fun htmlInsteadOfJsonThrows() {
        try {
            MemorabiliaList.parse("<!DOCTYPE html><html><body>Sign in</body></html>")
            fail("should throw")
        } catch (e: Exception) {
            // Any exception is fine for the caller (runCatching), but note it is JSONException, not IOException.
        }
    }

    @Test(expected = IOException::class)
    fun okFalseWithoutErrorText() {
        MemorabiliaList.parse("""{"ok": false}""")
    }

    @Test(expected = IOException::class)
    fun missingOkIsAnError() {
        MemorabiliaList.parse("""{"items": []}""")
    }

    @Test
    fun okFalseCarriesTheScriptsMessage() {
        try {
            MemorabiliaList.parse("""{"ok": false, "error": "Run setup() first."}""")
            fail()
        } catch (e: IOException) {
            assertEquals("Run setup() first.", e.message)
        }
    }

    @Test
    fun missingItemsIsAnEmptyList() {
        val s = MemorabiliaList.parse("""{"ok": true}""")
        assertTrue(s.items.isEmpty())
        assertTrue(s.needsTag.isEmpty())
    }

    @Test
    fun itemsWithoutIdsOrNamesAreKeptWithBlanks() {
        val s = MemorabiliaList.parse("""{"ok": true, "items": [{"link": "https://a.test/1"}]}""")
        val it = s.items.single()
        assertEquals("", it.id)
        assertEquals("", it.name)
        assertEquals("", it.whenText)
        assertFalse(it.tagged)
    }

    @Test
    fun whitespaceOnlyLinkIsSkippedAndLinksAreTrimmed() {
        val s = MemorabiliaList.parse(
            """{"ok": true, "items": [{"id":"a","link":"   "},{"id":"b","link":"  https://a.test/b \n"}]}"""
        )
        assertEquals(listOf("b"), s.items.map { it.id })
        assertEquals("https://a.test/b", s.items[0].link)
    }

    @Test
    fun taggedAsStringIsUnderstood() {
        val s = MemorabiliaList.parse(
            """{"ok": true, "items": [{"id":"a","link":"https://a.test","tagged":"true"},{"id":"b","link":"https://b.test","tagged":"false"}]}"""
        )
        assertEquals(listOf("b"), s.needsTag.map { it.id })
    }

    @Test
    fun numericIdIsKeptAsText() {
        val s = MemorabiliaList.parse("""{"ok": true, "items": [{"id": 12345678, "link": "https://a.test"}]}""")
        assertEquals("12345678", s.items.single().id)
    }

    @Test
    fun unicodeNamesSurvive() {
        val s = MemorabiliaList.parse(
            """{"ok": true, "items": [{"id":"a","name":"Oma's Brötchen 🥨 é","when":"Été 1987","link":"https://a.test"}]}"""
        )
        assertEquals("Oma's Brötchen 🥨 é", s.items.single().name)
        assertEquals("Été 1987", s.items.single().whenText)
    }

    @Test
    fun aNonObjectItemDoesNotLoseTheWholeList() {
        // One odd entry (e.g. null from a future script change) shouldn't blank the whole list.
        val s = MemorabiliaList.parse(
            """{"ok": true, "items": [null, {"id":"a","link":"https://a.test"}]}"""
        )
        assertEquals(listOf("a"), s.items.map { it.id })
    }

    @Test
    fun blankFormUrlIsNull() {
        assertNull(MemorabiliaList.parse("""{"ok": true, "items": [], "formUrl": "  "}""").formUrl)
    }

    @Test
    fun hugeListParses() {
        val arr = JSONArray()
        repeat(20_000) { arr.put(JSONObject().put("id", "id$it").put("name", "Item $it").put("link", "https://a.test/$it").put("tagged", it % 2 == 0)) }
        val s = MemorabiliaList.parse(JSONObject().put("ok", true).put("items", arr).toString())
        assertEquals(20_000, s.items.size)
        assertEquals(10_000, s.needsTag.size)
    }

    // ---- matching --------------------------------------------------------------------------

    private fun snap(vararg items: MemorabiliaList.Item) = MemorabiliaList.Snapshot(items.toList(), null)
    private fun item(id: String, link: String, tagged: Boolean = false) = MemorabiliaList.Item(id, id, "", link, tagged)

    @Test
    fun matchingFindsEveryUntaggedItemWithTheSameLink() {
        val s = snap(item("a", "https://a.test/x"), item("b", "https://a.test/x"), item("c", "https://a.test/x", tagged = true))
        assertEquals(listOf("a", "b"), MemorabiliaList.matching(s, "https://a.test/x").map { it.id })
    }

    @Test
    fun matchingUsesTheSameTrimmingAsTheWriter() {
        // What gets written is LinkCheck.check(item.link).url, so matching must normalise the same way.
        val raw = "https://en.wikipedia.org/wiki/Mercury_(planet)"
        val written = (LinkCheck.check(raw) as LinkCheck.Result.Link).url
        assertEquals(listOf("w"), MemorabiliaList.matching(snap(item("w", raw)), written).map { it.id })
    }

    @Test
    fun itemLinkWithBareWwwMatchesWhatIsWritten() {
        // Changed by the fixer: bare www. links are accepted now (written with https://), so a
        // hand-typed "www.example.com" row is writable and matches.
        val s = snap(item("a", "www.example.com"))
        assertEquals(listOf("a"), MemorabiliaList.matching(s, "https://www.example.com").map { it.id })
        val s2 = snap(item("b", "just some words"))
        assertTrue(MemorabiliaList.matching(s2, "https://www.example.com").isEmpty())
    }

    @Test
    fun matchingIgnoresHostCaseAndTrailingSlash() {
        // Changed by the fixer: R-19 now matches the same page after normalisation, not the exact text.
        val s = snap(item("a", "https://a.test/x/"))
        assertEquals(listOf("a"), MemorabiliaList.matching(s, "https://A.TEST/x").map { it.id })
        assertTrue(MemorabiliaList.matching(s, "https://a.test/X").isEmpty()) // paths stay case-sensitive
    }
}
