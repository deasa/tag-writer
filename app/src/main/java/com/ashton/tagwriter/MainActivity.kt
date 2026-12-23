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
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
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
    private lateinit var home: View
    private lateinit var focus: View
    private lateinit var art: TagArtView
    private lateinit var focusTitle: TextView
    private lateinit var focusBody: TextView
    private lateinit var focusNote: TextView
    private lateinit var heroTitle: TextView
    private lateinit var heroBody: TextView
    private lateinit var heroProgress: ProgressBar
    private lateinit var pasteButton: Button
    private lateinit var showAllButton: Button
    private var showAllTags = false
    private var antennaNearCamera = false
    private var showAddress = false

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
        home = findViewById(R.id.scroll)
        focus = findViewById(R.id.focus)
        art = findViewById(R.id.art)
        focusTitle = findViewById(R.id.focusTitle)
        focusBody = findViewById(R.id.focusBody)
        focusNote = findViewById(R.id.focusNote)
        heroTitle = findViewById(R.id.heroTitle)
        heroBody = findViewById(R.id.heroBody)
        heroProgress = findViewById(R.id.heroProgress)
        pasteButton = findViewById(R.id.pasteButton)
        showAllButton = findViewById(R.id.showAllButton)
        findViewById<View>(R.id.hero).background = HeroDrawable(this)
        pasteButton.setOnClickListener { pasteFromClipboard() }
        showAllButton.setOnClickListener {
            showAllTags = true
            renderLog()
        }
        findViewById<View>(R.id.closeButton).setOnClickListener { reset() }
        findViewById<View>(R.id.moreButton).setOnClickListener { showMenu(it) }
        linkText.setOnClickListener {
            showAddress = !showAddress
            renderAddress()
        }
        placeAntenna()

        listStore = MemorabiliaList.Store(this)
        listSnapshot = listStore.cached
        pending = listStore.pending
        listSection = findViewById(R.id.listSection)
        listStatus = findViewById(R.id.listStatus)
        itemList = findViewById(R.id.itemList)
        addItemButton = findViewById(R.id.addItemButton)
        addItemButton.setOnClickListener { openForm() }
        findViewById<View>(R.id.refreshButton).setOnClickListener {
            it.animate().rotationBy(360f).setDuration(600).start()
            refreshList()
        }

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

    /** The writing screen looks like its own page, so Back leaves it rather than the app. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (url != null) reset() else super.onBackPressed()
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
            showStatus(Tone.NEUTRAL, "Writing…", "Keep holding the tag still.", TagArtView.State.WORKING)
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
        val link = url
        val entering = link != null && focus.visibility != View.VISIBLE
        focus.visibility = if (link != null) View.VISIBLE else View.GONE
        home.visibility = if (link == null) View.VISIBLE else View.GONE
        if (entering) {
            focus.scrollTo(0, 0)
            focus.alpha = 0f
            focus.animate().alpha(1f).setDuration(180).start()
        }
        if (link == null) {
            focus.windowToken?.let {
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it, 0)
            }
            renderHome()
            return
        }

        if (entering) showAddress = false
        renderAddress()
        focusNote.visibility = View.GONE
        secondaryButton.visibility = View.GONE
        when {
            adapter == null -> {
                showStatus(Tone.ERROR, "No NFC on this phone", "This phone can't write NFC tags.")
                primaryButton.visibility = View.GONE
                setSecondary("Cancel") { reset() }
            }

            mode == Mode.DONE -> {
                val label = labelInput.text.toString().trim()
                showStatus(
                    Tone.SUCCESS,
                    "Written" + if (label.isNotEmpty()) ": $label" else "",
                    "Checked by reading it back. Stick it on, then tap it with any phone."
                )
                setPrimary("Done") { reset() }
                setSecondary("Write another with this link") {
                    mode = Mode.ARMED
                    updateReaderMode()
                    render()
                }
            }

            !adapter.isEnabled -> {
                showStatus(Tone.ERROR, "NFC is turned off", "Turn on NFC, then come back here.")
                setPrimary("Open NFC settings") { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                setSecondary("Cancel") { reset() }
            }

            else -> {
                showStatus(
                    Tone.READY,
                    "Hold a tag to the back of the phone",
                    (if (antennaNearCamera) "Just below the camera works best. " else "") +
                        "It writes as soon as the tag touches."
                )
                val ownerOnly = (LinkCheck.check(link) as? LinkCheck.Result.Link)?.ownerOnly == true
                val bytes = LinkCheck.ndefBytes(link)
                val notes = listOfNotNull(
                    if (ownerOnly) {
                        "Heads up: this Google Photos link probably won't open for other people. For one " +
                            "that will, open the album → Share → Create link."
                    } else null,
                    if (bytes > LinkCheck.NTAG215_BYTES) {
                        "This link is $bytes bytes, more than an NTAG215 sticker holds (about " +
                            "${LinkCheck.NTAG215_BYTES}). Use an NTAG216, or a shorter share link."
                    } else null,
                )
                if (notes.isNotEmpty()) {
                    focusNote.visibility = View.VISIBLE
                    focusNote.text = notes.joinToString("\n\n")
                    focusNote.setTextColor(getColor(R.color.err_fg))
                    focusNote.background = panel(R.color.err_bg)
                }
                primaryButton.visibility = View.GONE
                setSecondary("Cancel") { reset() }
            }
        }
    }

    /** Where the tag will go in plain words; tapping it shows the full address. */
    private fun renderAddress() {
        val link = url ?: return
        linkText.text = "Opens: ${LinkKind.name(link)}  ·  " + if (showAddress) "Hide address\n$link" else "Show address"
    }

    private fun renderHome() {
        val adapter = nfc
        val banner = idleBanner
        when {
            banner != null -> showStatus(banner.tone, banner.title, banner.body)
            adapter == null -> showStatus(Tone.ERROR, "No NFC on this phone", "This phone can't write NFC tags.")
            !adapter.isEnabled -> showStatus(Tone.ERROR, "NFC is turned off", "Turn it on in Settings before writing a tag.")
            else -> statusCard.visibility = View.GONE
        }
        renderHero()
    }

    /** The panel at the top: how far along the collection is, or how to start. */
    private fun renderHero() {
        val connected = listStore.url != null
        val snap = shownSnapshot()
        heroProgress.visibility = View.GONE
        pasteButton.setBackgroundResource(if (connected) R.drawable.btn_text else R.drawable.btn_filled)
        pasteButton.setTextColor(getColor(if (connected) R.color.brand_text else R.color.on_brand))
        if (!connected) {
            heroTitle.text = "Put a link on a sticker"
            heroBody.text = "In any app, tap Share → Tag Writer.\nOr copy a link and tap below."
            return
        }
        if (snap == null) {
            heroTitle.text = if (listError != null && !listLoading) "Can't reach the collection" else "Opening the collection…"
            heroBody.text = "You can still share or copy any link."
            return
        }
        val total = snap.items.size
        val todo = snap.needsTag.size
        when {
            total == 0 -> {
                heroTitle.text = "The collection starts here"
                heroBody.text = "Add the first keepsake and it shows up below."
            }
            todo == 0 -> {
                heroTitle.text = "Every keepsake has its tag"
                heroBody.text = "$total of $total done"
            }
            else -> {
                heroTitle.text = if (todo == 1) "1 keepsake needs a tag" else "$todo keepsakes need a tag"
                heroBody.text = "${total - todo} of $total done"
            }
        }
        if (total > 0) {
            heroProgress.visibility = View.VISIBLE
            heroProgress.max = total * 100
            heroProgress.setProgress((total - todo) * 100, true)
        }
    }

    private fun showMenu(anchor: View) {
        PopupMenu(this, anchor, Gravity.END).apply {
            val entries = log.entries()
            if (listStore.url != null) menu.add("Refresh").setOnMenuItemClickListener { refreshList(); true }
            // Nothing to export yet.
            if (entries.isNotEmpty()) menu.add("Export log").setOnMenuItemClickListener { exportLog(); true }
            if (listStore.url != null) menu.add("Disconnect").setOnMenuItemClickListener { confirmDisconnect(); true }
            menu.add("Version ${packageManager.getPackageInfo(packageName, 0).versionName}").isEnabled = false
            show()
        }
    }

    /** Android 14+ says where the antenna is, so the picture can show the right spot for this phone. */
    private fun placeAntenna() {
        if (Build.VERSION.SDK_INT < 34) return
        val info = runCatching { nfc?.nfcAntennaInfo }.getOrNull() ?: return
        val antenna = info.availableNfcAntennas.firstOrNull() ?: return
        if (info.deviceWidth <= 0 || info.deviceHeight <= 0) return
        // Measured from the top left facing the screen; the picture shows the back, so x is mirrored.
        art.antennaX = 1f - antenna.locationX.toFloat() / info.deviceWidth
        art.antennaY = antenna.locationY.toFloat() / info.deviceHeight
        antennaNearCamera = art.antennaY < 0.3f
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

    private fun panel(color: Int) = GradientDrawable().apply {
        cornerRadius = 20 * resources.displayMetrics.density
        setColor(getColor(color))
    }

    /** Says what's going on: on the writing screen if it's open, otherwise in a card on the home screen. */
    private fun showStatus(tone: Tone, title: String, body: String, picture: TagArtView.State? = null) {
        if (url != null) {
            focusTitle.text = title
            focusBody.text = body
            focusTitle.setTextColor(getColor(if (tone == Tone.ERROR) R.color.err_fg else R.color.text_primary))
            art.state = picture ?: when (tone) {
                Tone.SUCCESS -> TagArtView.State.SUCCESS
                Tone.ERROR -> TagArtView.State.ERROR
                else -> TagArtView.State.READY
            }
            return
        }
        val (bg, fg) = when (tone) {
            Tone.NEUTRAL, Tone.READY -> R.color.note_bg to R.color.note_fg
            Tone.SUCCESS -> R.color.ok_bg to R.color.ok_fg
            Tone.ERROR -> R.color.err_bg to R.color.err_fg
        }
        statusCard.visibility = View.VISIBLE
        statusCard.background = panel(bg)
        statusTitle.setTextColor(getColor(fg))
        statusBody.setTextColor(getColor(fg))
        statusTitle.text = title
        statusBody.text = body
    }

    private fun addRow(parent: ViewGroup, title: String, detail: String, filled: Boolean, icon: Int, onClick: () -> Unit) {
        val row = layoutInflater.inflate(R.layout.row, parent, false)
        row.findViewById<StickerView>(R.id.rowSticker).filled = filled
        row.findViewById<TextView>(R.id.rowTitle).text = title
        row.findViewById<TextView>(R.id.rowDetail).text = detail
        row.findViewById<ImageView>(R.id.rowIcon).setImageResource(icon)
        row.setOnClickListener { onClick() }
        parent.addView(row)
    }

    private fun renderLog() {
        val written = TagLog.group(log.entries())
        findViewById<TextView>(R.id.logHint).text =
            if (written.isEmpty()) "No tags written yet." else "Tap one to write it onto another tag."
        val shown = if (showAllTags) written else written.take(LOG_PREVIEW)
        showAllButton.visibility = if (shown.size < written.size) View.VISIBLE else View.GONE
        showAllButton.text = "Show all ${written.size}"
        val fmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        logList.removeAllViews()
        shown.forEach { w ->
            val kind = LinkKind.name(w.latest.url)
            val detail = listOfNotNull(
                kind.takeIf { w.label.isNotBlank() },
                fmt.format(Date(w.latest.writtenAt)),
                "${w.count} tags".takeIf { w.count > 1 },
            ).joinToString("  ·  ")
            // Tap an old entry to write the same link onto another tag.
            addRow(logList, w.label.ifBlank { kind }, detail, filled = true, icon = R.drawable.ic_again) {
                labelInput.setText(w.label)
                accept(w.latest.url, Source.LOG)
            }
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
        renderHero()
        if (!connected) return
        val snap = shownSnapshot()
        val todo = snap?.needsTag.orEmpty()
        val error = listError
        var status = when {
            snap == null && listLoading -> if (error != null) "Trying again…" else "Loading…"
            snap == null -> error ?: "Loading…"
            todo.isEmpty() -> "New items from the form show up here."
            else -> "Tap one, then hold a tag to the phone."
        }
        if (snap != null) {
            if (error != null) status += "\n$error"
        }
        val unsent = (pending.ids - sentOk).size
        if (syncFailed && unsent > 0) {
            status += "\nWritten, but not ticked off in the sheet yet ($unsent). Tag Writer tries again each " +
                "time the list loads, or tick it there by hand."
        }
        listStatus.text = status
        addItemButton.visibility = if (snap?.formUrl != null) View.VISIBLE else View.GONE

        itemList.removeAllViews()
        todo.forEach { item ->
            val detail = listOf(item.whenText, LinkKind.name(item.link)).filter { it.isNotBlank() }.joinToString("  ·  ")
            addRow(itemList, item.name.ifBlank { "(no name)" }, detail, filled = false, icon = R.drawable.ic_chevron) {
                labelInput.setText(item.name)
                accept(item.link, Source.ITEM, item)
            }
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
        const val LOG_PREVIEW = 4
        const val STATE_URL = "url"
        const val STATE_MODE = "mode"
        const val STATE_ITEM = "item"
    }
}
