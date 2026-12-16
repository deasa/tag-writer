package com.ashton.tagwriter

import com.ashton.tagwriter.MemorabiliaList.Item
import com.ashton.tagwriter.MemorabiliaList.Pending
import com.ashton.tagwriter.MemorabiliaList.PendingUrl
import com.ashton.tagwriter.MemorabiliaList.Snapshot
import com.ashton.tagwriter.MemorabiliaList.Ticks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The queue of ticks waiting for the sheet: shown at once, retried, never lost to a stale fetch. */
class PendingTicksTest {

    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun item(id: String, link: String, tagged: Boolean = false) = Item(id, "Name $id", "", link, tagged)
    private fun snap(vararg items: Item) = Snapshot(items.toList(), null)

    @Test
    fun overlayShowsPendingIdsAndLinksAsTagged() {
        val s = snap(
            item("a", "https://a.test/1"),
            item("b", "https://docs.google.com/document/d/D/edit?usp=sharing"),
            item("c", "https://c.test"),
        )
        val p = Pending(ids = setOf("a"), urls = listOf(PendingUrl("https://docs.google.com/document/d/D/edit?usp=drivesdk", now)))
        assertEquals(listOf("c"), Ticks.overlay(s, p).needsTag.map { it.id })
    }

    @Test
    fun staleFetchCannotUndoATick() {
        // review-app #1: a fetch that read the sheet before the write still shows "a" untagged.
        val stale = snap(item("a", "https://a.test"), item("b", "https://b.test"))
        val p = Ticks.reconcile(stale, Pending(ids = setOf("a")), now)
        assertEquals(setOf("a"), p.ids) // still pending: it will be re-sent
        assertEquals(listOf("b"), Ticks.overlay(stale, p).needsTag.map { it.id })
    }

    @Test
    fun confirmedOrDeletedIdsAreDropped() {
        val server = snap(item("a", "https://a.test", tagged = true))
        assertTrue(Ticks.reconcile(server, Pending(ids = setOf("a", "gone")), now).isEmpty)
    }

    @Test
    fun writtenLinkWaitsForItsRowThenBecomesIds() {
        // review-app #2: written before the list loaded (or before the form added the row).
        val p0 = Pending(urls = listOf(PendingUrl("https://youtu.be/abc", now)))
        val before = Ticks.reconcile(snap(item("x", "https://x.test")), p0, now)
        assertEquals(p0, before)
        val after = Ticks.reconcile(snap(item("v1", "https://youtu.be/abc"), item("v2", "https://youtu.be/abc/")), before, now + day)
        assertEquals(setOf("v1", "v2"), after.ids)
        assertTrue(after.urls.isEmpty())
    }

    @Test
    fun writtenLinkMatchingOnlyTaggedItemsIsDone() {
        val p = Ticks.reconcile(snap(item("a", "https://a.test", tagged = true)), Pending(urls = listOf(PendingUrl("https://a.test", now))), now)
        assertTrue(p.isEmpty)
    }

    @Test
    fun unmatchedLinksExpireAfterSevenDays() {
        val p = Pending(urls = listOf(PendingUrl("https://old.test", now - 8 * day), PendingUrl("https://new.test", now - 6 * day)))
        assertEquals(listOf("https://new.test"), Ticks.reconcile(snap(), p, now).urls.map { it.url })
    }

    @Test
    fun itemsWithoutIdsCantBeMarkedSoTheyAreNotHidden() {
        // No ID column: the sheet can't be ticked, so the item honestly stays in Needs a tag.
        val s = snap(item("", "https://a.test"))
        val p = Ticks.reconcile(s, Pending(urls = listOf(PendingUrl("https://a.test", now))), now)
        assertTrue(p.isEmpty)
        assertEquals(1, Ticks.overlay(s, p).needsTag.size)
    }

    @Test
    fun pendingSurvivesARoundTripThroughJson() {
        val p = Pending(ids = setOf("a", "b"), urls = listOf(PendingUrl("https://a.test/\"q\"", now)))
        assertEquals(p, Pending.fromJson(p.toJson()))
        assertEquals(Pending(), Pending.fromJson(null))
        assertEquals(Pending(), Pending.fromJson("not json"))
    }
}
