package com.ashton.tagwriter

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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

    private enum class Mode { IDLE, WARN_UNKNOWN, ARMED, DONE }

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

        if (savedInstanceState != null) {
            url = savedInstanceState.getString(STATE_URL)
            mode = Mode.valueOf(savedInstanceState.getString(STATE_MODE, Mode.IDLE.name))
            render()
        } else {
            handleIntent(intent)
        }
        renderLog()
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
            is LinkCheck.Result.Good -> {
                url = r.url
                mode = Mode.ARMED
                render()
                lookUpTitle(r.url)
            }
            is LinkCheck.Result.Unknown -> {
                url = r.url
                mode = Mode.WARN_UNKNOWN
                render()
            }
            is LinkCheck.Result.Private -> {
                url = null
                mode = Mode.IDLE
                render()
                showStatus(
                    Tone.ERROR,
                    "This link only works for you",
                    "That's a private Google Photos link, so nobody else could open it from the tag.\n\n" +
                        "In Google Photos, open the album → Share → Create link, then share that link here."
                )
            }
            LinkCheck.Result.NoLink -> {
                url = null
                mode = Mode.IDLE
                render()
                showStatus(Tone.ERROR, "No link found", "Copy or share a Google Photos link first, then try again.")
            }
        }
        updateReaderMode()
    }

    /** Pre-fill an empty label with the album's title. Never overwrites what the user typed. */
    private fun lookUpTitle(link: String) {
        if (labelInput.text.isNotBlank()) return
        labelInput.hint = "Looking up album name…"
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
     * the front idle with a fresh Google Photos link on the clipboard, get ready to write it.
     * Android only allows clipboard reads once the window has focus, hence this hook.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Re-request reader mode now that we certainly own the screen; see onTopResumedActivityChanged.
        if (hasFocus) updateReaderMode()
        if (!hasFocus || mode != Mode.IDLE) return
        val text = clipboardText()
        val r = LinkCheck.check(text) as? LinkCheck.Result.Good ?: return
        if (r.url == autoOfferedUrl || r.url == log.entries().firstOrNull()?.url) return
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
                showStatus(Tone.READY, "Hold a tag to the back of the phone", "It writes as soon as the tag touches.")
                primaryButton.visibility = View.GONE
                setSecondary("Cancel") { reset() }
            }

            mode == Mode.WARN_UNKNOWN -> {
                showStatus(
                    Tone.NEUTRAL,
                    "This isn't a Google Photos link",
                    "Make sure it opens for other people, not just you."
                )
                setPrimary("Write it anyway") {
                    mode = Mode.ARMED
                    updateReaderMode()
                    render()
                }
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
                    "In Messages or Google Photos, tap Share → Tag Writer.\nOr copy a link and tap below."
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
        val fmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        val pad = (12 * resources.displayMetrics.density).toInt()
        entries.forEach { e ->
            val row = TextView(this).apply {
                text = "${e.label.ifBlank { "(no label)" }}  ·  ${fmt.format(Date(e.writtenAt))}\n${e.url}"
                textSize = 14f
                setTextColor(Color.parseColor("#3C4043"))
                setPadding(0, pad, 0, pad)
                // Tap an old entry to write a replacement tag with the same link.
                setOnClickListener {
                    labelInput.setText(e.label)
                    accept(e.url)
                    findViewById<View>(R.id.scroll).scrollTo(0, 0)
                }
            }
            logList.addView(row)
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
