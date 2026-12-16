package com.ashton.tagwriter

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Each way loading the list can fail gets its own message (review-app #3, smoke #5). */
class ListErrorTest {

    private fun message(e: Throwable) = MemorabiliaList.describe(e)

    @Test
    fun noInternet() {
        assertTrue(message(UnknownHostException("script.google.com")).startsWith("No internet"))
        assertTrue(message(ConnectException()).startsWith("No internet"))
        assertTrue(message(SocketTimeoutException()).contains("too long"))
    }

    @Test
    fun deletedDeployment() {
        assertTrue(message(MemorabiliaList.HttpStatus(404)).contains("no longer works"))
        assertTrue(message(MemorabiliaList.HttpStatus(500)).contains("(500)"))
    }

    @Test
    fun signInPageMeansAccessIsNotAnyone() {
        try {
            MemorabiliaList.parse("<!DOCTYPE html><html><a href=\"https://accounts.google.com/ServiceLogin\">Sign in</a></html>")
            fail()
        } catch (e: MemorabiliaList.NotTheList) {
            assertTrue(e.signIn)
            assertTrue(message(e).contains("Who has access: Anyone"))
        }
        assertTrue(message(MemorabiliaList.NotTheList(signIn = false)).contains("web page"))
    }

    @Test
    fun scriptErrorShowsTheScriptsOwnText() {
        try {
            MemorabiliaList.parse("""{"ok": false, "error": "The Memorabilia index sheet has no tab called \"Items\"."}""")
            fail()
        } catch (e: MemorabiliaList.ScriptError) {
            assertEquals("The list's script reported a problem: The Memorabilia index sheet has no tab called \"Items\".", message(e))
        }
    }

    @Test
    fun garbledJson() {
        assertTrue(message(JSONException("x")).contains("couldn't read"))
    }

    @Test
    fun jsonNullsAreBlankNotTheWordNull() {
        val s = MemorabiliaList.parse("""{"ok": true, "formUrl": null, "items": [{"id": null, "name": null, "link": null}, {"id": "a", "link": "https://a.test"}]}""")
        assertEquals(listOf("a"), s.items.map { it.id })
        assertEquals(null, s.formUrl)
    }
}
