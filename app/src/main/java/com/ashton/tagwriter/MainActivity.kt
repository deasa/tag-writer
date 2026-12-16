package com.ashton.tagwriter

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.ActivityNotFoundException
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity(), NfcAdapter.ReaderCallback {

    private enum class Mode { IDLE, ARMED, DONE }

    // Read from the NFC binder thread in onTagDiscovered, written on the UI thread.
    @Volatile private var mode = Mode.IDLE
    @Volatile private var url: String? = null
    private var resumed = false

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

    // Mom's memorabilia index (apps-script/Code.gs). UI-thread only.
    private lateinit var listStore: MemorabiliaList.Store
    private var listSnapshot: MemorabiliaList.Snapshot? = null
    private var listLoading = false
    private var listError: String? = null
    /** Kept until the next manual Refresh, unlike listError which any successful load clears. */
    private var listNotice: String? = null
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

        statusCard = findViewById(R.id.statusCard)
        statusTitle = findViewById(R.id.statusTitle)
        statusBody = findViewById(R.id.statusBody)
        linkText = findViewById(R.id.linkText)
        labelInput = findViewById(R.id.labelInput)
        primaryButton = findViewById(R.id.primaryButton)
        secondaryButton = findViewById(R.id.secondaryButton)
        logList = findViewById(R.id.logList)
        logEmpty = findViewById(R.id.logEmpty)
        findViewById<Button>(R.id.exportButton).setOnClickListener { exportLog() }

        listStore = MemorabiliaList.Store(this)
        listSnapshot = listStore.cached
        listSection = findViewById(R.id.listSection)
        listStatus = findViewById(R.id.listStatus)
        itemList = findViewById(R.id.itemList)
        addItemButton = findViewById(R.id.addItemButton)
        addItemButton.setOnClickListener { openForm() }
        findViewById<Button>(R.id.refreshButton).setOnClickListener { listNotice = null; refreshList() }
        findViewById<Button>(R.id.disconnectButton).setOnClickListener { disconnectList() }

        if (savedInstanceState != null) {
            url = savedInstanceState.getString(STATE_URL)
            mode = runCatching { Mode.valueOf(savedInstanceState.getString(STATE_MODE, "")) }.getOrDefault(Mode.IDLE)
            render()
        } else {
            handleIntent(intent)
        }
        renderLog()
        renderList()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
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
        if (mode == Mode.ARMED) render()
        // Pick up items added through the form since we last looked.
        refreshList()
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

    /** NFC toggled from the quick-settings tile doesn't pause us, so listen for it directly. */
    private val nfcStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val state = intent.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, NfcAdapter.STATE_OFF)
            if ((state == NfcAdapter.STATE_ON || state == NfcAdapter.STATE_OFF) && mode == Mode.ARMED) {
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

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            // Some apps send a CharSequence (e.g. Spanned); getStringExtra would return null.
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                ?: intent.getStringExtra(Intent.EXTRA_TITLE)
            labelInput.setText(subject.orEmpty())
            accept(text)
        } else {
            mode = Mode.IDLE
            url = null
            render()
        }
    }

    private fun accept(text: String?) {
        when (val r = LinkCheck.check(text)) {
            is LinkCheck.Result.Link -> if (MemorabiliaList.isListUrl(r.url)) {
                connectList(r.url)
            } else {
                url = r.url
                mode = Mode.ARMED
                render()
                lookUpTitle(r.url)
            }
            LinkCheck.Result.NoLink -> {
                url = null
                mode = Mode.IDLE
                render()
                showStatus(Tone.ERROR, "No link found", "Copy or share a link first, then try again.")
            }
        }
        updateReaderMode()
    }

    /** Pre-fill an empty label with the page's title. Never overwrites what the user typed. */
    private fun lookUpTitle(link: String) {
        if (labelInput.text.isNotBlank()) return
        labelInput.hint = "Looking up the page's name…"
        Thread {
            val title = TitleLookup.fetch(link)
            runOnUiThread {
                labelInput.hint = "Label for your log, e.g. Iceland ornament"
                if (title != null && url == link && labelInput.text.isBlank()) labelInput.setText(title)
            }
        }.start()
    }

    private fun clipboardText(): String? {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
    }

    private fun pasteFromClipboard() = accept(clipboardText())

    /** Clipboard link we already offered automatically, so Cancel doesn't bring it straight back. */
    private var autoOfferedUrl: String? = null

    /**
     * Google Messages has no Share option for links (only "Copy URL"), so when the app comes to
     * the front idle with a fresh link on the clipboard, get ready to write it.
     * Android only allows clipboard reads once the window has focus, hence this hook.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Re-request reader mode now that we certainly own the screen; see onTopResumedActivityChanged.
        if (hasFocus) updateReaderMode()
        if (!hasFocus || mode != Mode.IDLE) return
        val text = clipboardText()
        val r = LinkCheck.check(text) as? LinkCheck.Result.Link ?: return
        if (r.url == autoOfferedUrl || r.url == log.entries().firstOrNull()?.url) return
        if (r.url == listStore.url) return // the list link we're already connected to
        autoOfferedUrl = r.url
        labelInput.setText("")
        accept(text)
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
        // Capture the label as the tag touches. Both runnables go through the main looper in
        // order, so `label` is set before the result runnable reads it, even if the user taps
        // Cancel (which clears the field) while the write is in flight.
        var label = ""
        runOnUiThread {
            label = labelInput.text.toString().trim()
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
                    markListItemsTagged(target)
                    // The tag really was written, even if Cancel was tapped mid-write.
                    url = target
                    mode = Mode.DONE
                    updateReaderMode()
                    render()
                    renderLog()
                    buzz(success = true)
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
                showStatus(Tone.ERROR, "No NFC on this phone", "This phone can't write NFC tags.")
                primaryButton.visibility = View.GONE
            }

            mode == Mode.ARMED && !adapter.isEnabled -> {
                showStatus(Tone.ERROR, "NFC is turned off", "Turn on NFC, then come back here.")
                setPrimary("Open NFC settings") { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                setSecondary("Cancel") { reset() }
            }

            mode == Mode.ARMED -> {
                val ownerOnly = (LinkCheck.check(url) as? LinkCheck.Result.Link)?.ownerOnly == true
                showStatus(
                    Tone.READY,
                    "Hold a tag to the back of the phone",
                    "It writes as soon as the tag touches." + if (ownerOnly) {
                        "\n\nHeads up: this looks like your own view of a Google Photos album, which " +
                            "others can't open. For a link anyone can use, open the album → Share → Create link."
                    } else ""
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
                showStatus(
                    Tone.NEUTRAL,
                    "Share a link to Tag Writer",
                    if (listStore.url != null) {
                        "Tap an item under Needs a tag.\nOr share or copy any link."
                    } else {
                        "In any app, tap Share → Tag Writer.\nOr copy a link and tap below."
                    }
                )
                setPrimary("Use copied link") { pasteFromClipboard() }
            }
        }
    }

    private fun reset() {
        mode = Mode.IDLE
        url = null
        labelInput.setText("")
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
                    accept(e.url)
                    // Not plain findViewById: inside apply{} that would search this row, not the screen.
                    this@MainActivity.findViewById<View>(R.id.scroll).scrollTo(0, 0)
                }
            }
            logList.addView(row)
        }
    }

    // ---- Memorabilia list ------------------------------------------------------------------

    private fun connectList(listUrl: String) {
        listStore.url = listUrl
        listSnapshot = null
        listError = null
        listNotice = null
        url = null
        labelInput.setText("")
        mode = Mode.IDLE
        render()
        showStatus(
            Tone.SUCCESS,
            "Connected to the memorabilia list",
            "Items that need a tag show up below. Tap one, then hold a tag to the phone."
        )
        refreshList()
    }

    private fun disconnectList() {
        listStore.clear()
        listSnapshot = null
        listError = null
        renderList()
        if (mode == Mode.IDLE) render()
    }

    private fun refreshList() {
        val listUrl = listStore.url ?: return renderList()
        if (listLoading) return
        listLoading = true
        renderList()
        Thread {
            val result = runCatching { MemorabiliaList.fetch(listUrl) }
            runOnUiThread {
                listLoading = false
                if (isDestroyed || listStore.url != listUrl) return@runOnUiThread
                result.onSuccess { (snapshot, json) ->
                    listSnapshot = snapshot
                    listError = null
                    listStore.save(json)
                }.onFailure {
                    listError = "Couldn't load the list. Check the internet connection and tap Refresh."
                }
                renderList()
            }
        }.start()
    }

    /** After a write, tick off any item in the list with that link, here and in Mom's sheet. */
    private fun markListItemsTagged(writtenUrl: String) {
        val listUrl = listStore.url ?: return
        val done = MemorabiliaList.matching(listSnapshot, writtenUrl).filter { it.id.isNotBlank() }
        if (done.isEmpty()) return
        val ids = done.map { it.id }.toSet()
        listSnapshot = listSnapshot?.let { snap ->
            snap.copy(items = snap.items.map { if (it.id in ids) it.copy(tagged = true) else it })
        }
        renderList()
        Thread {
            val allSaved = done.all { MemorabiliaList.markTagged(listUrl, it.id) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                listNotice = if (allSaved) null else "Written, but couldn't tick it off in the sheet. Tick it there by hand."
                refreshList()
            }
        }.start()
    }

    private fun renderList() {
        val connected = listStore.url != null
        listSection.visibility = if (connected) View.VISIBLE else View.GONE
        if (!connected) return
        val snap = listSnapshot
        val todo = snap?.needsTag.orEmpty()
        listStatus.text = when {
            listNotice != null -> listNotice
            listError != null -> listError
            snap == null -> "Loading…"
            todo.isEmpty() -> "Every item has a tag. New items from the form show up here."
            else -> "${todo.size} to go. Tap one, then hold a tag to the phone." +
                if (listLoading) "  Refreshing…" else ""
        }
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
                    accept(item.link)
                    this@MainActivity.findViewById<View>(R.id.scroll).scrollTo(0, 0)
                }
            }
            itemList.addView(row)
        }
    }

    private fun openForm() {
        val form = listSnapshot?.formUrl ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(form)))
        } catch (e: ActivityNotFoundException) {
            showStatus(Tone.ERROR, "Couldn't open the form", "No browser found to open it.")
        }
    }

    private fun exportLog() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Tag Writer log")
            putExtra(Intent.EXTRA_TEXT, log.asText())
        }
        startActivity(Intent.createChooser(send, "Save or send the log"))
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
    }
}
