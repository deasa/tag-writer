# Testing Tag Writer and the memorabilia record

Automated checks run on any computer:

```sh
JAVA_HOME=$(/usr/libexec/java_home -v 17) ./gradlew testReleaseUnitTest lintRelease assembleRelease
node apps-script/test.js && node apps-script/qa-test.js
```

They cover link handling, list parsing and error messages, the queue of ticks waiting for the
sheet, clipboard decisions, title lookup, and the script's sheet, form and placeholder logic
against fake Google services. They can't cover NFC, real Google services or how a phone behaves.
That's what this page is for.

- Part 1 is a checklist for Dad's Pixel with real tags.
- Part 2 is the acceptance tests for the memorabilia record, end to end in Mom's account.

---

## Part 1: Real-Pixel checklist

**Prep:** install with `adb install -r app/build/outputs/apk/release/app-release.apk`, and tap
**Export log** first as a backup. Have blank NTAG215 stickers, one already-written sticker, an
NTAG213, and if possible a locked tag and an anti-metal tag. Have Mom's iPhone to read tags, and
the real web app `/exec` URL.

### Writing (US-10…21, R-5…R-9, R-28)
- [ ] Share a `photos.app.goo.gl` link from Google Photos → **Hold a tag to the back of the
      phone**. The label fills with the album title within a few seconds (R-10). Typing first
      stops it being overwritten.
- [ ] Hold a **blank** NTAG215 → blue **Blank tag set up: touch it again**, no error buzz → second
      touch → buzz plus **Written: <label>** with a tick (US-21, R-6).
- [ ] Tap the written tag with the iPhone (background read, lock screen on) and with another
      Android → the album opens for someone *not* signed in as the owner (US-1, US-2).
- [ ] Overwrite an already-written tag with a new link (US-14). Check with the iPhone that it now
      opens the new link.
- [ ] **Write another with this link** ×3 in a row (US-19). **Tags written** shows it once, with "3 tags", and **Export log** lists all 3.
- [ ] Share a `photos.google.com/album/...` URL → the heads-up text shows, and it still writes (US-13).
- [ ] Share a very long link (over ~490 characters) → the ready screen warns it's more than an
      NTAG215 holds (R-28). Hold an **NTAG213** with a long Docs URL → clear "too small (N bytes,
      needs M)" message, error buzz (R-7).
- [ ] Locked tag → "locked" message. Pull the tag away mid-write → "moved away" message. No ✓.
- [ ] While the app is open and idle, touch an already-written tag → the browser must **not**
      open (R-8). Same right after sharing from Sheets or Docs.
- [ ] Idle, NFC off: turn NFC on from Quick Settings without leaving the app, then touch a
      written tag → the browser must not open (R-8).
- [ ] Ready to write, turn NFC off from Quick Settings → **NFC is turned off** with **Open NFC
      settings**. Turn it on → back to **Hold a tag** without leaving the app.
- [ ] Tap **Cancel** while a write is in progress → the tag is still logged with its label.
- [ ] Anti-metal tag on the fridge: writes, and reads with both phones.

### Getting links in (R-1…R-4)
- [ ] Messages: Mom texts a link → **Copy URL** → open Tag Writer → ready to write automatically
      (US-11). **Cancel** → leave and come back → not offered again. Rotate, switch dark mode →
      still not offered (R-2). Copy it again → offered again.
- [ ] **Use copied link** with a link, and with plain text (→ "No link found").
- [ ] Share from Chrome, Docs, Sheets, Drive and Keep (each sends text differently).
- [ ] Share `https://en.wikipedia.org/wiki/Mercury_(planet)` → the link keeps its `)`. Write it and
      tap the tag: the Mercury (planet) page opens.
- [ ] Share text containing `www.example.com` → ready to write `https://www.example.com`.
- [ ] Ready to write → Home → **tap the app icon** → the link and label are still there. Same on
      the Written screen (R-8).

### Log (R-11…R-13)
- [ ] Newest first, with label, date and link. Tap an old entry → ready to write with its label
      (US-18). The screen scrolls to the top.
- [ ] **Export log** → Gmail/Keep/Drive get readable text with every entry. Tag Writer itself is
      not in the list. With an empty log (fresh install), **Export log** isn't shown.
- [ ] `adb install -r` of a newer build keeps the log. A build signed with a different key won't
      install over this one.

### Memorabilia list (R-16…R-19, R-27, R-29, R-30, US-36…41)
- [ ] Copy the real `/exec` URL → open the app → **Connecting to the memorabilia list…**, then
      **Connected**, and the list loads with name · when · link. It is not written to a tag.
- [ ] Add an item from Mom's iPhone through the form → in Tag Writer, Refresh (or leave and
      return) → it appears (R-18).
- [ ] Type a row straight into the Items sheet → appears after Refresh, and gets an ID (US-40).
      A row with `www.…` or `youtu.be/…` as its Tag link can be written. A row whose Tag link is
      plain words says to fix it in the sheet.
- [ ] Tap an item → ready with the item name as label → write → it leaves the list straight away.
      Within a few seconds the sheet shows Tagged ✓ and Tagged on (R-19, US-37).
- [ ] Write an item's link through Share instead of the list (for a Doc, share it from the Docs
      app, which adds `?usp=drivesdk`) → the item is still ticked off (R-19).
- [ ] Two items with the same link: tap one and write it → **only that one** is ticked off.
      Then share the link and write → the other is ticked off too.
- [ ] Open the app (it starts refreshing), immediately tap an item and write it → the item does
      not come back when the refresh finishes (R-29).
- [ ] Airplane mode → the list still shows the last copy (R-18) and says **No internet
      connection**. Write an item → it leaves the list, and the status says it's not ticked off in
      the sheet yet. Turn Airplane mode off and tap Refresh (or leave and return) → the sheet gets
      ticked without doing anything else (R-29).
- [ ] **Add an item** opens the form in the browser (R-27). Copy a URL, paste it into the form with
      a name, submit, and go back to Tag Writer → the copied URL is **not** offered for writing;
      the new item appears within about 10 seconds (R-2, R-18).
- [ ] **Disconnect** → it asks first → section gone. Leave and return with the URL still copied →
      it stays disconnected (R-16). Share the URL → connected again.
- [ ] In the script, set **Who has access** to *Anyone with a Google account* and deploy a new
      version → Refresh says the list asks for a Google sign-in. Set it back to **Anyone**.
- [ ] Make a **New deployment** (new URL) and archive the old one → the old connection says the
      list link no longer works (R-30). Connect the new URL.

### General
- [ ] Rotate, switch to dark mode, and set system font to Largest while ready to write → nothing
      lost, nothing clipped.
- [ ] TalkBack: every button and list row reachable and named. "Written" and errors are announced.
- [ ] Leave the app idle on screen with reader mode on for 10+ minutes → no battery or heat
      problems, tags still go to the app.

---

## Part 2: Acceptance tests for the memorabilia record (US-30…US-41)

**Prerequisites:**
- Mom's Google account signed in on a computer, and on Mom's iPhone (Safari).
- Dad's Google account signed in on Dad's Pixel (Chrome), with Tag Writer installed and NFC on.
- 5 writable NTAG215 stickers, including at least 1 brand-new blank one.
- Setup done per [memorabilia-setup.md](memorabilia-setup.md), steps 1–4, including **setup** run
  with the current `Code.gs`.

### AT-01: Connect Tag Writer and check "Add an item" (US-41, US-39, US-36)
- **Given** Tag Writer is freshly installed (or disconnected) and idle on Dad's Pixel, and Mom has
  deployed the web app and texted its URL to Dad.
- **When** Dad long-presses the URL in Messages, taps **Copy URL**, and opens **Tag Writer**.
- **Then**
  1. The status card says **Connecting to the memorabilia list…**, then turns green with
     **Connected to the memorabilia list** and **Items that need a tag show up below. Tap one,
     then hold a tag to the phone.**
  2. A **Needs a tag** section appears below the status card.
  3. Once loading finishes, the line under **Needs a tag** reads **Every item has a tag. New items
     from the form show up here.** (or "N to go…" if items exist).
  4. **Add an item** is below the list, and the refresh arrow is beside its title. **Refresh**,
     **Export log** and **Disconnect** are in the ⋮ menu.
- **When** Dad taps **Add an item**.
- **Then** Chrome opens the form **Add to the memorabilia collection**, signed in as Dad, with all
  5 questions including **Photos**, and accepts a response (not "no longer accepting responses").

### AT-02: Mom adds a full item: story, iPhone photo, album link (US-30…37, US-1…3)
- **Given** Mom has the form on her iPhone Home Screen, and Tag Writer is connected on Dad's Pixel.
- **When** Mom submits:
  - **What is it?:** `Cozumel shell`
  - **When is it from?:** `April 2025`
  - **The story:** two paragraphs, e.g. `Found on the beach on our anniversary walk.` then a blank
    line and `We kept it on the windowsill.`
  - **Photos:** 1 photo straight from her Camera Roll (a real HEIC photo, the iPhone default)
  - **Link:** a public Google Photos share link (`https://photos.app.goo.gl/...`)
- **Then**
  1. The iPhone shows **Saved. It will show up in Tag Writer, ready for a sticker.**
  2. Within about 15–20 seconds, in Mom's Drive:
     - Folder **Memorabilia/Cozumel shell/** holds a Google Doc **Cozumel shell** and the photo.
     - The Doc is a tall, phone-shaped page: the photo on top (Drive's preview of the HEIC), the title
       **Cozumel shell**, **April 2025**, the story as **two paragraphs**, and a cranberry **See more
       photos and videos** button that opens the album. No `{{...}}` placeholders remain.
     - On an iPhone without the Docs app, no photo is cut off at the side.
  3. The **Items** tab has a new row: **Item** `Cozumel shell` | **When** `April 2025` (as text,
     not a date) | **Tag link** the Doc's `…/edit?usp=sharing` URL | **Page** the same | **Link
     added** the album URL | **Tagged** unticked | **Tagged on** blank | **Added** now | **Notes**
     blank | **ID** an 8-character code.
- **When** Dad opens Tag Writer (or taps **Refresh**), taps **Cozumel shell · April 2025**, and
  holds a sticker to the phone.
- **Then**
  1. Before the sticker touches: the card is blue with **Hold a tag to the back of the phone**, the
     link is the Doc URL, and the label is **Cozumel shell**.
  2. On touch: one buzz, and the sticker in the picture turns into a tick, with **Written: Cozumel shell** and **Checked
     by reading it back. Stick it on, then tap it with any phone.**
  3. **Cozumel shell** leaves **Needs a tag** and appears at the top of **Tags written**.
  4. In the **Items** tab, **Tagged** is ticked and **Tagged on** has today's date and time.
- **When** Mom taps the sticker with her iPhone, and a visitor (or a Safari **Private** tab, signed
  out) opens the same URL.
- **Then** the Doc opens without signing in, with the story, photo and working album link.
- **When** Mom edits the Doc in the Docs app (adds a sentence) and taps the sticker again.
- **Then** the new sentence appears without rewriting the sticker.

### AT-03: Dad adds a random bare URL through the form (US-38, US-39, US-36, US-37)
- **Given** Tag Writer is connected, and Dad is signed into Google in Chrome.
- **When** Dad copies `https://www.youtube.com/watch?v=dQw4w9WgXcQ` (or any public URL), taps
  **Add an item** in Tag Writer, fills in only **What is it?:** `Iceland concert video` and
  **Link:** the copied URL, and submits.
- **Then**
  1. The form shows **Saved. It will show up in Tag Writer, ready for a sticker.**
  2. No `Iceland concert video` folder or Doc is made in **Memorabilia**.
  3. **Items** gets a row: **Item** `Iceland concert video` | **When** blank | **Tag link** the
     YouTube URL | **Page** blank | **Link added** the same URL | **Tagged** unticked | **Notes**
     blank | **ID** an 8-character code.
- **When** Dad switches back to Tag Writer.
- **Then** the copied YouTube URL is **not** offered for writing (the clipboard is skipped after
  the form). Within about 10 seconds **Iceland concert video** appears under **Needs a tag**
  (tap **Refresh** if not).
- **When** Dad taps it and holds a sticker to the phone.
- **Then**
  1. The card is blue with the YouTube link and the label **Iceland concert video**.
  2. After the buzz: **Written: Iceland concert video**, the item leaves **Needs a tag**, and
     **Tagged** is ticked in the sheet with **Tagged on** filled in.
  3. Tapping the sticker with Mom's iPhone opens the video **directly**, no Doc in between.

### AT-04: Mom adds a name-only placeholder item (US-30, US-31, US-32, US-34)
- **When** Mom enters **What is it?:** `Grandma's locket`, leaves everything else blank, and submits.
- **Then**
  1. Folder **Memorabilia/Grandma's locket/** and Doc **Grandma's locket** are made.
  2. The Doc contains only the title **Grandma's locket**: no `{{WHEN}}`, `{{STORY}}`,
     `{{PHOTOS}}` lines, and no empty button.
  3. **Items** has a row with **Tag link** and **Page** = the Doc URL, **Link added** blank,
     **Tagged** unticked.
  4. Tag Writer lists **Grandma's locket** under **Needs a tag** and writes and ticks it normally.

### AT-05: Hand-typed rows, copied rows, and replacing a lost sticker (US-40, US-36, US-37)
- **When** Mom or Dad types a row into **Items** with only **Item** `Hand-typed test`, **When**
  `Dec 2026` and **Tag link** `www.example.com`, then copies that row to the row below and changes
  the copy's **Item** to `Copied test` and its **Tag link** to `https://example.org`.
- **When** Dad taps **Refresh** in Tag Writer.
- **Then**
  1. **Hand-typed test · Dec 2026** appears with `https://www.example.com`, and **Copied test**
     with `https://example.org`.
  2. In **Items**, the two rows have **different** IDs (the copy got a new one).
- **When** Dad taps **Copied test** and writes a sticker.
- **Then** only **Copied test** is ticked, with today's date in **Tagged on** (call it D1).
  **Hand-typed test** stays unticked.
- **When** Mom unticks **Tagged** on **Copied test** and Dad taps **Refresh**.
- **Then** **Copied test** is back under **Needs a tag**. Writing a replacement sticker ticks it
  again, and **Tagged on** still shows D1.

### AT-06: Offline, retries, and writing from a share (US-36, US-37, R-18, R-19, R-29)
- **Given** Tag Writer is connected and shows at least 1 untagged item (**Item X**).
- **When** Dad turns on **Airplane mode**, closes and reopens Tag Writer.
- **Then**
  1. **Item X** shows straight away from the last copy, and **Add an item** is still there.
  2. After the refresh fails, the line under **Needs a tag** reads **No internet connection.
     Connect, then tap Refresh.** below the count, and **Item X** can still be tapped.
- **When**, still offline, Dad taps **Item X** and writes a sticker.
- **Then**
  1. The sticker writes and checks locally (**Written: Item X**), and **Item X** leaves the list.
  2. The status says it's written but not ticked off in the sheet yet, and that Tag Writer tries
     again each time the list loads.
- **When** Dad turns Airplane mode off and taps **Refresh** (or leaves the app and comes back).
- **Then** **Item X** is ticked in the sheet without any other action, and the notice goes away.
- **When**, online, Mom adds a new item through the form, and within a few seconds Dad shares that
  item's link to Tag Writer (for a Doc, from the Docs app) and writes a sticker, possibly before
  the new row has reached Tag Writer.
- **Then** the item is ticked off in **Items** as soon as Tag Writer sees the row (within a refresh
  or two), and it never shows under **Needs a tag** as untagged.

### AT-07: Disconnect and reconnect (US-41, R-16)
- **Given** Tag Writer is connected, and the web app URL is still on Dad's clipboard.
- **When** Dad taps **Disconnect**.
- **Then** it asks **Disconnect from the memorabilia list?**. After **Disconnect**, the **Needs a
  tag** section disappears and the idle card reads **In any app, tap Share → Tag Writer. Or copy a
  link and tap below.**
- **When** Dad leaves the app and comes back.
- **Then** it stays disconnected, even though the URL is still copied.
- **When** Dad shares the web app URL to Tag Writer (or taps **Use copied link**).
- **Then** **Connecting…**, then **Connected to the memorabilia list**, and the list reloads.

### AT-09: Template edits (US-31)
Run before AT-08.
- **When** Mom edits the **Item page template (edit me to change how new pages look)** Doc: puts
  `{{NAME}} — {{WHEN}}` on the title line (deleting the separate `{{WHEN}}` line), and adds a
  1×2 table with `{{STORY}}` in one cell and `{{PHOTOS}}` in the other. Then she submits an item
  with a name, a story and a photo, and no **When**.
- **Then** the new Doc's title line shows just the name (no dangling "—"), the table holds the
  story and the photo, and no placeholders remain. **Notes** is blank. Put the template back
  afterwards (or trash it and run **setup** to get a fresh one).

### AT-10: Clear error messages (R-30)
- With **Who has access** set to *Anyone with a Google account* (new version deployed), **Refresh**
  in Tag Writer says the list asks for a Google sign-in. Set it back to **Anyone**.
- Rename the **Items** tab to `Items2` → **Refresh** says the script reported a problem and names
  the missing **Items** tab. Rename it back.

### AT-08: Cleanup after acceptance testing
- Right-click each test row's number in **Items** and choose **Delete row**. Delete the test item
  folders from **Memorabilia**, and optionally the test entries in **Form Responses 1**.
