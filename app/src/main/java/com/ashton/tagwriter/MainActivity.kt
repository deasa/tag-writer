package com.ashton.tagwriter

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.ashton.tagwriter.MemorabiliaList.Pending
import com.ashton.tagwriter.MemorabiliaList.PendingUrl
import com.ashton.tagwriter.MemorabiliaList.Ticks
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity(), NfcAdapter.ReaderCallback {

    private enum class Mode { IDLE, ARMED, DONE }

    /** Where a link came from: decides the wording of errors and which items a write ticks off. */
    private enum class Source { SHARE, CLIPBOARD, PASTE, LOG, ITEM }

    // Read from the NFC binder thread in onTagDiscovered, written on the UI thread.
    @Volatile private var mode = Mode.IDLE
    @Volatile private var url: String? = null
    private var resumed = false

    /** The list item tapped to get this link ready, if any: a write then ticks off only that item. */
    private var armedItemId: String? = null

    private var nfc: NfcAdapter? = null
    private lateinit var log: TagLog
    private val writing = AtomicBoolean(false)

    private lateinit var statusCard: LinearLayout
    private lateinit var statusTitle: TextView
    private lateinit var statusBody: TextView
    private lateinit var linkText: TextView
    private lateinit var labelInput: EditText
    private lateinit var primaryButton: Button
    private lateinit var secondaryButton: Button
    private lateinit var logList: LinearLayout
    private lateinit var logEmpty: TextView
    private lateinit var exportButton: Button

    /** What the idle screen says instead of its usual prompt (e.g. "Connected…" or an error), until the next action. */
    private data class Banner(val tone: Tone, val title: String, val body: String)
    private var idleBanner: Banner? = null

    private lateinit var clipStore: ClipboardGate.Store
    /** Set when opening the form, so the link Dad copied to paste into it isn't offered on return. */
    private var skipClipboardOnce = false

    // Mom's memorabilia index (apps-script/Code.gs). UI-thread only.
    private lateinit var listStore: MemorabiliaList.Store
    /** The list as the sheet last sent it. What's shown is this with [pending] ticks laid over it. */
    private var listSnapshot: MemorabiliaList.Snapshot? = null
    private var pending = Pending()
    private var listLoading = false
    private var refreshAgain = false
    private var listError: String? = null
    /** Counts writes, so a fetch that started before one isn't saved as the latest copy. */
    private var localChanges = 0
    /** Connected but the first load hasn't finished: the status card says "Connecting…". */
    private var connecting = false
    private var syncing = false
    private var syncAgain = false
    /** Pending ids the sheet accepted, waiting for a fetch to show them ticked. Not re-sent meanwhile. */
    private val sentOk = mutableSetOf<String>()
    private var syncFailed = false
    private var refreshAfterForm = false
    private lateinit var listSection: LinearLayout
    private lateinit var listStatus: TextView
    private lateinit var itemList: LinearLayout
    private lateinit var addItemButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemBarPadding(findViewById(R.id.root))

        nfc = NfcAdapter.getDefaultAdapter(this)
        log = TagLog(this)
        clipStore = ClipboardGate.Store(this)

        statusCard = findViewById(R.id.statusCard)
        statusTitle = findViewById(R.id.statusTitle)
        statusBody = findViewById(R.id.statusBody)
        linkText = findViewById(R.id.linkText)
        labelInput = findViewById(R.id.labelInput)
        primaryButton = findViewById(R.id.primaryButton)
        secondaryButton = findViewById(R.id.secondaryButton)
        logList = findViewById(R.id.logList)
        logEmpty = findViewById(R.id.logEmpty)
        exportButton = findViewById(R.id.exportButton)
        exportButton.setOnClickListener { exportLog() }

        listStore = MemorabiliaList.Store(this)
        listSnapshot = listStore.cached
        pending = listStore.pending
        listSection = findViewById(R.id.listSection)
        listStatus = findViewById(R.id.listStatus)
        itemList = findViewById(R.id.itemList)
        addItemButton = findViewById(R.id.addItemButton)
        addItemButton.setOnClickListener { openForm() }
        findViewById<Button>(R.id.refreshButton).setOnClickListener { refreshList() }
        findViewById<Button>(R.id.disconnectButton).setOnClickListener { confirmDisconnect() }

        if (savedInstanceState != null) {
            url = savedInstanceState.getString(STATE_URL)
            mode = runCatching { Mode.valueOf(savedInstanceState.getString(STATE_MODE, "")) }.getOrDefault(Mode.IDLE)
            armedItemId = savedInstanceState.getString(STATE_ITEM)
            render()
        } else {
            handleIntent(intent, fromNewIntent = false)
        }
        renderLog()
        renderList()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent, fromNewIntent = true)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        // The label EditText is restored by super, after onCreate; re-render so DONE shows it.
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_URL, url)
        outState.putString(STATE_MODE, mode.name)
        outState.putString(STATE_ITEM, armedItemId)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (nfc != null) registerNfcStateReceiver()
        updateReaderMode()
        // Belt and braces: a request made this early can be dropped while the window is still
        // coming up (seen on a Pixel 10 after a share), so ask again once things have settled.
        window.decorView.postDelayed({ if (resumed) updateReaderMode() }, 400)
        window.decorView.postDelayed({ if (resumed) updateReaderMode() }, 1200)
        // NFC may have been switched on in Settings while we were away.
        render()
        // Pick up items added through the form since we last looked.
        refreshList()
        if (refreshAfterForm) {
            // The form's trigger takes a few seconds to add the row, so look again shortly.
            refreshAfterForm = false
            window.decorView.postDelayed({ if (resumed) refreshList() }, 8000)
        }
    }

    /**
     * Enabling reader mode from onResume alone is unreliable: on a freshly created activity the
     * NFC service can still consider us "not in foreground" and silently drop the request, so the
     * system handles the tag (opening its existing link) instead of us writing it. Asking again
     * once we're the top resumed activity, and again on window focus, closes that gap.
     * enableReaderMode is idempotent, so the repeats are harmless.
     */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isTopResumedActivity) updateReaderMode()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        if (nfc != null) unregisterReceiver(nfcStateReceiver)
        nfc?.disableReaderMode(this)
    }

    override fun onStop() {
        super.onStop()
        // "Connected", "No link found" and the like are about what just happened; don't greet
        // Dad with them next time.
        idleBanner = null
    }

    /** NFC toggled from the quick-settings tile doesn't pause us, so listen for it directly. */
    private val nfcStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val state = intent.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, NfcAdapter.STATE_OFF)
            if (state == NfcAdapter.STATE_ON || state == NfcAdapter.STATE_OFF) {
                // Whatever the mode: reader mode must be on whenever NFC is, so idle taps never
                // open a tag's old link (R-8).
                updateReaderMode()
                render()
            }
        }
    }

    private fun registerNfcStateReceiver() {
        val filter = IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(nfcStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(nfcStateReceiver, filter)
        }
    }

    // ---- Incoming links -------------------------------------------------------------------

    private fun handleIntent(intent: Intent?, fromNewIntent: Boolean) {
        // Reopening from Recents can replay the share that started the task (Android 8-11 after
        // Back). That isn't a new share, so ignore it.
        val fromHistory = intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (intent?.action == Intent.ACTION_SEND && !fromHistory) {
            // Some apps send a CharSequence (e.g. Spanned); getStringExtra would return null.
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                ?: intent.getStringExtra(Intent.EXTRA_TITLE)
            labelInput.setText(if (LinkCheck.check(text) is LinkCheck.Result.Link) subject.orEmpty() else "")
            accept(text, Source.SHARE)
        } else if (!fromNewIntent) {
            mode = Mode.IDLE
            url = null
            render()
        }
        // Otherwise it's the launcher icon (or Recents) bringing us forward: keep the link that's
        // ready to write, or the ✓ Written screen.
    }

    private fun accept(text: String?, source: Source, item: MemorabiliaList.Item? = null) {
        idleBanner = null
        when (val r = LinkCheck.check(text)) {
            is LinkCheck.Result.Link -> when {
                MemorabiliaList.isListUrl(r.url) && source == Source.ITEM -> notWritable(
                    item,
                    "Its Tag link in Mom's Items sheet is the list's own web app link. Put the item's page " +
                        "or link in the sheet instead, then tap Refresh."
                )
                MemorabiliaList.isListUrl(r.url) -> connectList(r.url)
                else -> {
                    url = r.url
                    mode = Mode.ARMED
                    armedItemId = item?.id?.takeIf { it.isNotBlank() }
                    render()
                    prefillLabel(r.url, source)
                }
            }
            LinkCheck.Result.NoLink -> when (source) {
                Source.ITEM -> notWritable(
                    item,
                    "Its Tag link in Mom's Items sheet, “${item?.link.orEmpty()}”, isn't a web address. " +
                        "Fix it in the sheet (it should start with https://), then tap Refresh."
                )
                else -> {
                    clearLink()
                    idleBanner = Banner(
                        Tone.ERROR, "No link found",
                        if (source == Source.SHARE) "That text has no web link in it (one starting with https:// or www.)."
                        else "Copy or share a link first, then try again."
                    )
                    render()
                }
            }
        }
        updateReaderMode()
    }

    private fun notWritable(item: MemorabiliaList.Item?, body: String) {
        clearLink()
        idleBanner = Banner(Tone.ERROR, "Can't write “${item?.name?.ifBlank { null } ?: "this item"}”", body)
        render()
    }

    private fun clearLink() {
        url = null
        mode = Mode.IDLE
        armedItemId = null
        labelInput.setText("")
    }

    /**
     * Fills a blank label: with the item's name if the link is one of Mom's items, otherwise
     * with the page's title. Never overwrites what the user typed.
     */
    private fun prefillLabel(link: String, source: Source) {
        if (labelInput.text.isNotBlank()) return
        if (source != Source.ITEM) {
            val matches = MemorabiliaList.matching(shownSnapshot(), link)
            val name = matches.singleOrNull()?.name
            if (!name.isNullOrBlank()) {
                labelInput.setText(name)
                return
            }
        }
        lookUpTitle(link)
    }

    private fun lookUpTitle(link: String) {
        labelInput.hint = "Looking up a name…"
        Thread {
            val title = TitleLookup.fetch(link)
            runOnUiThread {
                labelInput.hint = getString(R.string.label_hint)
                if (title != null && url == link && labelInput.text.isBlank()) labelInput.setText(title)
            }
        }.start()
    }

    private fun clipboardText(): String? {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
    }

    /** The clipboard's current item, or null if it's empty (or unreadable without focus). */
    private fun currentClip(): ClipboardGate.Clip? {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val description = cm.primaryClipDescription
        val text = clipboardText()
        if (description == null && text == null) return null
        val link = (LinkCheck.check(text) as? LinkCheck.Result.Link)?.url.orEmpty()
        return ClipboardGate.Clip(description?.timestamp ?: 0L, link)
    }

    private fun pasteFromClipboard() {
        currentClip()?.let { clipStore.lastHandled = it }
        labelInput.setText("")
        accept(clipboardText(), Source.PASTE)
    }

    /**
     * Google Messages has no Share option for links (only "Copy URL"), so when the app comes to
     * the front idle with a newly copied link, get ready to write it. Each clip is acted on once
     * (see [ClipboardGate]). Android only allows clipboard reads once the window has focus.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Re-request reader mode now that we certainly own the screen; see onTopResumedActivityChanged.
        if (hasFocus) updateReaderMode()
        if (!hasFocus || mode != Mode.IDLE) return
        val clip = currentClip() ?: return
        val last = clipStore.lastHandled
        if (skipClipboardOnce) {
            skipClipboardOnce = false
            clipStore.lastHandled = clip
            return
        }
        val decision = ClipboardGate.decide(
            clip, last,
            isListUrl = clip.url.isNotEmpty() && MemorabiliaList.isListUrl(clip.url),
            connectedListUrl = listStore.url,
            dismissedListUrl = listStore.dismissedUrl,
            lastWrittenUrl = log.entries().firstOrNull()?.url,
        )
        if (ClipboardGate.isNew(clip, last)) clipStore.lastHandled = clip
        when (decision) {
            ClipboardGate.Decision.OFFER -> {
                labelInput.setText("")
                accept(clip.url, Source.CLIPBOARD)
            }
            ClipboardGate.Decision.CONNECT -> connectList(clip.url)
            ClipboardGate.Decision.SKIP -> Unit
        }
    }

    // ---- NFC ------------------------------------------------------------------------------

    private fun updateReaderMode() {
        val adapter = nfc ?: return
        // Reader mode whenever we're in the foreground (onPause disables it). While open, every
        // tag comes to us instead of opening the browser; onTagDiscovered ignores it unless armed.
        // Turning it off right after a write would let Android re-read the tag and open the link.
        if (resumed && adapter.isEnabled) {
            val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
            adapter.enableReaderMode(this, this, flags, null)
        } else {
            adapter.disableReaderMode(this)
        }
    }

    /** Called on a binder thread when a tag comes into range. */
    override fun onTagDiscovered(tag: Tag) {
        val target = url ?: return
        if (mode != Mode.ARMED || !writing.compareAndSet(false, true)) return
        // Capture the label and the tapped item as the tag touches. Both runnables go through the
        // main looper in order, so they're set before the result runnable reads them, even if the
        // user taps Cancel (which clears them) while the write is in flight.
        var label = ""
        var itemId: String? = null
        runOnUiThread {
            label = labelInput.text.toString().trim()
            itemId = armedItemId
            showStatus(Tone.NEUTRAL, "Writing…", "Keep holding the tag still.")
        }

        val outcome = try {
            TagWriter.write(tag, target)
        } catch (e: Exception) {
            // e.g. SecurityException for a stale Tag. Never leave `writing` stuck at true.
            TagWriter.Outcome.Failure("Something went wrong talking to the tag. Lift it away and try again.")
        }

        runOnUiThread {
            writing.set(false)
            when (outcome) {
                TagWriter.Outcome.Success -> {
                    log.add(TagLog.Entry(label, target, System.currentTimeMillis()))
                    recordTick(target, itemId)
                    // The tag really was written, even if Cancel was tapped mid-write.
                    url = target
                    mode = Mode.DONE
                    updateReaderMode()
                    render()
                    renderLog()
                    buzz(success = true)
                }
                is TagWriter.Outcome.Formatted -> {
                    // Not a failure: the blank tag is ready, it just needs a second touch.
                    if (mode == Mode.ARMED) showStatus(Tone.READY, "Blank tag set up: touch it again", outcome.message)
                }
                is TagWriter.Outcome.Failure -> {
                    showStatus(Tone.ERROR, "Didn't write. Try again", outcome.message)
                    buzz(success = false)
                }
            }
        }
    }

    // ---- Rendering ------------------------------------------------------------------------

    private enum class Tone { NEUTRAL, READY, SUCCESS, ERROR }

    private fun render() {
        val adapter = nfc
        linkText.visibility = if (url != null) View.VISIBLE else View.GONE
        linkText.text = url.orEmpty()
        labelInput.visibility = if (url != null) View.VISIBLE else View.GONE
        secondaryButton.visibility = View.GONE

        when {
            adapter == null -> {
                val banner = idleBanner.takeIf { mode == Mode.IDLE }
                if (banner != null) showStatus(banner.tone, banner.title, banner.body)
                else showStatus(Tone.ERROR, "No NFC on this phone", "This phone can't write NFC tags.")
                primaryButton.visibility = View.GONE
                if (url != null) setSecondary("Cancel") { reset() }
            }

            mode == Mode.ARMED && !adapter.isEnabled -> {
                showStatus(Tone.ERROR, "NFC is turned off", "Turn on NFC, then come back here.")
                setPrimary("Open NFC settings") { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                setSecondary("Cancel") { reset() }
            }

            mode == Mode.ARMED -> {
                val link = url.orEmpty()
                val ownerOnly = (LinkCheck.check(link) as? LinkCheck.Result.Link)?.ownerOnly == true
                val bytes = LinkCheck.ndefBytes(link)
                showStatus(
                    Tone.READY,
                    "Hold a tag to the back of the phone",
                    "It writes as soon as the tag touches." +
                        (if (ownerOnly) {
                            "\n\nHeads up: this looks like your own view of a Google Photos album, which " +
                                "others can't open. For a link anyone can use, open the album → Share → Create link."
                        } else "") +
                        (if (bytes > LinkCheck.NTAG215_BYTES) {
                            "\n\nThis link is $bytes bytes, more than an NTAG215 sticker holds (about " +
                                "${LinkCheck.NTAG215_BYTES}). Use an NTAG216, or a shorter share link."
                        } else "")
                )
                primaryButton.visibility = View.GONE
                setSecondary("Cancel") { reset() }
            }

            mode == Mode.DONE -> {
                val label = labelInput.text.toString().trim()
                showStatus(
                    Tone.SUCCESS,
                    "✓ Written" + if (label.isNotEmpty()) ": $label" else "",
                    "Checked by reading it back. Tap the tag with any phone to try it."
                )
                setPrimary("Write another with this link") {
                    mode = Mode.ARMED
                    updateReaderMode()
                    render()
                }
                setSecondary("Done") { reset() }
            }

            else -> {
                val banner = idleBanner
                if (banner != null) {
                    showStatus(banner.tone, banner.title, banner.body)
                } else {
                    showStatus(
                        Tone.NEUTRAL,
                        "Share a link to Tag Writer",
                        if (listStore.url != null) {
                            "Tap an item under Needs a tag.\nOr share or copy any link."
                        } else {
                            "In any app, tap Share → Tag Writer.\nOr copy a link and tap below."
                        }
                    )
                }
                setPrimary("Use copied link") { pasteFromClipboard() }
            }
        }
    }

    private fun reset() {
        idleBanner = null
        clearLink()
        updateReaderMode()
        render()
    }

    private fun setPrimary(text: String, onClick: () -> Unit) {
        primaryButton.visibility = View.VISIBLE
        primaryButton.text = text
        primaryButton.setOnClickListener { onClick() }
    }

    private fun setSecondary(text: String, onClick: () -> Unit) {
        secondaryButton.visibility = View.VISIBLE
        secondaryButton.text = text
        secondaryButton.setOnClickListener { onClick() }
    }

    private fun showStatus(tone: Tone, title: String, body: String) {
        val (bg, fg) = when (tone) {
            Tone.NEUTRAL -> 0xFFF1F3F4.toInt() to 0xFF202124.toInt()
            Tone.READY -> 0xFFE8F0FE.toInt() to 0xFF174EA6.toInt()
            Tone.SUCCESS -> 0xFFE6F4EA.toInt() to 0xFF137333.toInt()
            Tone.ERROR -> 0xFFFCE8E6.toInt() to 0xFFA50E0E.toInt()
        }
        statusCard.background = GradientDrawable().apply {
            cornerRadius = 24 * resources.displayMetrics.density
            setColor(bg)
        }
        statusTitle.setTextColor(fg)
        statusBody.setTextColor(fg)
        statusTitle.text = title
        statusBody.text = body
    }

    private fun renderLog() {
        val entries = log.entries()
        logList.removeAllViews()
        logEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        findViewById<View>(R.id.logHint).visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
        // Nothing to export yet.
        exportButton.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
        val fmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        val pad = (12 * resources.displayMetrics.density).toInt()
        entries.forEach { e ->
            val row = TextView(this).apply {
                val ripple = android.util.TypedValue()
                theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
                setBackgroundResource(ripple.resourceId)
                text = "${e.label.ifBlank { "(no label)" }}  ·  ${fmt.format(Date(e.writtenAt))}\n${e.url}"
                textSize = 14f
                setTextColor(Color.parseColor("#3C4043"))
                setPadding(0, pad, 0, pad)
                // Tap an old entry to write the same link onto another tag.
                setOnClickListener {
                    labelInput.setText(e.label)
                    accept(e.url, Source.LOG)
                    // Not plain findViewById: inside apply{} that would search this row, not the screen.
                    this@MainActivity.findViewById<View>(R.id.scroll).scrollTo(0, 0)
                }
            }
            logList.addView(row)
        }
    }

    // ---- Memorabilia list ------------------------------------------------------------------

    private fun connectList(listUrl: String) {
        if (listStore.url != listUrl) {
            listSnapshot = null
            sentOk.clear()
        }
        listStore.url = listUrl // a different list also forgets the old list's copy and ticks
        listStore.dismissedUrl = null
        pending = listStore.pending
        listError = null
        syncFailed = false
        clearLink()
        connecting = true
        idleBanner = Banner(Tone.NEUTRAL, "Connecting to the memorabilia list…", "Loading the items that need a tag.")
        render()
        refreshList()
    }

    private fun confirmDisconnect() {
        val unsent = pending.ids.size + pending.urls.size
        AlertDialog.Builder(this)
            .setTitle("Disconnect from the memorabilia list?")
            .setMessage(
                "To connect again, share the list link to Tag Writer, or copy it and tap Use copied link." +
                    if (unsent > 0) "\n\n$unsent written tag(s) haven't been ticked off in the sheet yet, and won't be." else ""
            )
            .setPositiveButton("Disconnect") { _, _ -> disconnectList() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun disconnectList() {
        listStore.disconnect() // remembers the link, so a copy on the clipboard can't reconnect it
        listSnapshot = null
        pending = Pending()
        sentOk.clear()
        listError = null
        connecting = false
        syncFailed = false
        if (mode == Mode.IDLE) {
            idleBanner = null
            render()
        }
        renderList()
    }

    /** The list as it should look: the sheet's last copy with ticks still on their way laid over it. */
    private fun shownSnapshot(): MemorabiliaList.Snapshot? = listSnapshot?.let { Ticks.overlay(it, pending) }

    private fun refreshList() {
        val listUrl = listStore.url ?: return renderList()
        if (listLoading) {
            // Run again once this one finishes: it may have read the sheet before a change.
            refreshAgain = true
            renderList()
            return
        }
        listLoading = true
        refreshAgain = false
        val changesAtStart = localChanges
        renderList()
        Thread {
            val result = runCatching { MemorabiliaList.fetch(listUrl) }
            runOnUiThread {
                listLoading = false
                if (isDestroyed) return@runOnUiThread
                if (listStore.url != listUrl) {
                    // Connected to another list (or disconnected) meanwhile: load that one instead.
                    refreshList()
                    return@runOnUiThread
                }
                result.onSuccess { (snapshot, json) ->
                    listSnapshot = snapshot
                    listError = null
                    // Never save a copy read before a write over that write's tick.
                    if (localChanges == changesAtStart) listStore.save(json) else refreshAgain = true
                    pending = Ticks.reconcile(snapshot, listStore.pending, System.currentTimeMillis())
                    listStore.pending = pending
                    sentOk.retainAll(pending.ids)
                    if (connecting) {
                        idleBanner = Banner(
                            Tone.SUCCESS, "Connected to the memorabilia list",
                            "Items that need a tag show up below. Tap one, then hold a tag to the phone."
                        )
                    }
                }.onFailure {
                    listError = MemorabiliaList.describe(it)
                    if (connecting) idleBanner = Banner(Tone.ERROR, "Couldn't connect to the memorabilia list", listError!!)
                }
                if (connecting) {
                    connecting = false
                    if (mode == Mode.IDLE) render()
                }
                renderList()
                if (result.isSuccess) syncPending()
                if (refreshAgain) refreshList()
            }
        }.start()
    }

    /**
     * After a write: queue its tick. A write started from a Needs a tag row ticks only that item.
     * A link from a share, the clipboard or the log ticks the untagged items with the same page,
     * now or once the list shows them (see [Ticks]).
     */
    private fun recordTick(writtenUrl: String, itemId: String?) {
        if (listStore.url == null) return
        localChanges++
        var p = listStore.pending
        var waitingForRow = false
        p = if (itemId != null) {
            p.copy(ids = p.ids + itemId)
        } else {
            val matched = MemorabiliaList.matching(listSnapshot, writtenUrl).filter { it.id.isNotBlank() }
            if (matched.isNotEmpty()) {
                p.copy(ids = p.ids + matched.map { it.id })
            } else {
                waitingForRow = true
                p.copy(urls = p.urls + PendingUrl(writtenUrl, System.currentTimeMillis()))
            }
        }
        listStore.pending = p
        pending = p
        renderList()
        syncPending()
        // Not in the copy we have (or no copy yet): the form may only just have added its row.
        if (listSnapshot == null || waitingForRow) refreshList()
    }

    /** Sends every pending tick to the sheet. Failures stay queued and are retried after the next load. */
    private fun syncPending() {
        val listUrl = listStore.url ?: return
        if (syncing) {
            syncAgain = true
            return
        }
        val ids = pending.ids - sentOk
        if (ids.isEmpty()) return
        syncing = true
        val links = ids.associateWith { id ->
            listSnapshot?.items?.firstOrNull { it.id == id }?.let { MemorabiliaList.writtenLink(it.link) }.orEmpty()
        }
        Thread {
            // Every id is tried, even after one fails.
            val ok = ids.filter { MemorabiliaList.markTagged(listUrl, it, links[it].orEmpty()) }.toSet()
            runOnUiThread {
                syncing = false
                if (isDestroyed || listStore.url != listUrl) return@runOnUiThread
                sentOk += ok
                syncFailed = ok.size < ids.size
                renderList()
                if (ok.isNotEmpty()) refreshList()
                if (syncAgain) {
                    syncAgain = false
                    syncPending()
                }
            }
        }.start()
    }

    private fun renderList() {
        val connected = listStore.url != null
        listSection.visibility = if (connected) View.VISIBLE else View.GONE
        if (!connected) return
        val snap = shownSnapshot()
        val todo = snap?.needsTag.orEmpty()
        val error = listError
        var status = when {
            snap == null && listLoading -> if (error != null) "Trying again…" else "Loading…"
            snap == null -> error ?: "Loading…"
            todo.isEmpty() -> "Every item has a tag. New items from the form show up here."
            else -> "${todo.size} to go. Tap one, then hold a tag to the phone."
        }
        if (snap != null) {
            if (listLoading) status += "  Refreshing…"
            else if (error != null) status += "\n$error"
        }
        val unsent = (pending.ids - sentOk).size
        if (syncFailed && unsent > 0) {
            status += "\nWritten, but not ticked off in the sheet yet ($unsent). Tag Writer tries again each " +
                "time the list loads, or tick it there by hand."
        }
        listStatus.text = status
        addItemButton.visibility = if (snap?.formUrl != null) View.VISIBLE else View.GONE

        itemList.removeAllViews()
        val pad = (12 * resources.displayMetrics.density).toInt()
        todo.forEach { item ->
            val row = TextView(this).apply {
                val ripple = android.util.TypedValue()
                theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
                setBackgroundResource(ripple.resourceId)
                val title = item.name.ifBlank { "(no name)" } + if (item.whenText.isNotBlank()) "  ·  ${item.whenText}" else ""
                text = "$title\n${item.link}"
                textSize = 16f
                setTextColor(Color.parseColor("#202124"))
                setPadding(0, pad, 0, pad)
                setOnClickListener {
                    labelInput.setText(item.name)
                    accept(item.link, Source.ITEM, item)
                    this@MainActivity.findViewById<View>(R.id.scroll).scrollTo(0, 0)
                }
            }
            itemList.addView(row)
        }
    }

    private fun openForm() {
        val form = shownSnapshot()?.formUrl ?: return
        try {
            skipClipboardOnce = true
            refreshAfterForm = true
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(form)))
        } catch (e: ActivityNotFoundException) {
            skipClipboardOnce = false
            refreshAfterForm = false
            if (mode == Mode.IDLE) {
                idleBanner = Banner(Tone.ERROR, "Couldn't open the form", "No browser found to open it.")
                render()
            }
        }
    }

    private fun exportLog() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Tag Writer log")
            putExtra(Intent.EXTRA_TEXT, log.asText())
        }
        val chooser = Intent.createChooser(send, "Save or send the log")
        // Sharing the log to Tag Writer itself would only throw away the link that's ready.
        chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, MainActivity::class.java)))
        startActivity(chooser)
    }

    // ---- Small helpers --------------------------------------------------------------------

    private fun buzz(success: Boolean) {
        val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        val effect = if (success) {
            VibrationEffect.createOneShot(150, VibrationEffect.DEFAULT_AMPLITUDE)
        } else {
            VibrationEffect.createWaveform(longArrayOf(0, 80, 80, 80), -1)
        }
        vibrator.vibrate(effect)
    }

    /** targetSdk 35 draws edge-to-edge; keep content clear of the status and nav bars. */
    private fun applySystemBarPadding(root: View) {
        val base = root.paddingTop
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(base + bars.left, base + bars.top, base + bars.right, base + bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    base + insets.systemWindowInsetLeft, base + insets.systemWindowInsetTop,
                    base + insets.systemWindowInsetRight, base + insets.systemWindowInsetBottom
                )
            }
            insets
        }
    }

    private companion object {
        const val STATE_URL = "url"
        const val STATE_MODE = "mode"
        const val STATE_ITEM = "item"
    }
}
