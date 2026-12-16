# Memorabilia Tags: User Stories and Requirements

Last updated: 16 Dec 2026

## 1. Purpose

Mom keeps memorabilia: souvenirs, ornaments, keepsakes from trips and family events. Each one has a
story, notes and photos that currently live only in her memory or scattered across her phone.

The goal is an **electronic record of everything she has kept**, in Google Docs. Each physical
item carries a small NFC sticker. Tapping the sticker with any phone opens that item's page: its
story, notes and photos.

There are two pieces:

1. **Tag Writer** (this repo): an Android app Dad uses to write links onto NFC stickers. It is built
   and working.
2. **The memorabilia record**: the Docs, folders and index in Google Drive that the stickers point
   to, built by a Google Form and an Apps Script in Mom's account (`apps-script/`, section 6).

## 2. People

| Person | Phone | Comfort with tech | Role |
|---|---|---|---|
| **Mom** | iPhone (XS or later) | Less technical | Owns the memorabilia and the record. Writes the stories, adds photos, taps tags to look things up. |
| **Dad** | Android (Pixel) | Technical | Sticks tags on items and writes links to them with Tag Writer. |
| **Family and visitors** | Any phone | Varies | Tap a tag to see an item's story. May not have a Google account. |

## 3. Constraints and facts the design rests on

- **iPhones read NFC tags in the background** (iPhone XS and later): no app needed, the phone just
  shows a banner that opens the link. Android does the same when NFC is on.
- **The tag holds only a link.** All content lives online, so a story can be edited later without
  rewriting the tag.
- **No server.** Links point straight at Google, so nothing breaks if a server or domain lapses.
- **Google Photos links:**
  - `photos.app.goo.gl/...` share links, and `photos.google.com/share/...`, open for anyone.
  - `photos.google.com/album/...` and `/photo/...` are the owner's own view and open for nobody else.
- **The Google Photos API is mostly closed to apps** since 31 March 2025. Apps can't read a user's
  library, and can't create or share albums. Album share links have to be made by hand in the
  Photos app.
- **Google Drive access without Google's review** (the `drive.file` scope) only covers files the
  app created itself. Full Drive access needs a security review, which is not realistic here.
- **Tags:** NTAG215 stickers (504 bytes) hold any link. Use anti-metal NTAG215 tags on metal surfaces.
- **Signing key:** Tag Writer updates must be signed with the same key
  (`~/.android/debug.keystore`). Losing it means uninstalling, which wipes the tag log.

## 4. User stories

Status: **Done** is built and tested on Dad's Pixel.

### Reading tags

| ID | Story | Status |
|---|---|---|
| US-1 | As **Mom**, I tap a sticker on a souvenir with my iPhone and its page opens, so I can relive the memory without searching. | Done (works with any public link) |
| US-2 | As a **visitor**, I tap a sticker and see the item's story and photos without signing in to anything. | Done for public Docs and shared albums |
| US-3 | As **Mom**, I can edit an item's story or add photos later, and the existing sticker shows the update. | Done (tag holds a link, content lives in Google) |

### Writing tags (Tag Writer)

| ID | Story | Status |
|---|---|---|
| US-10 | As **Dad**, I share a link from any app to Tag Writer, hold a sticker to my phone, and it's written. | Done |
| US-11 | As **Dad**, when Mom texts me a link, I copy it in Messages, open Tag Writer, and it's ready to write without pasting. | Done (Messages has no Share option for links) |
| US-12 | As **Dad**, I can write any web link, not only Google Photos or Docs. | Done |
| US-13 | As **Dad**, I'm warned if a Google Photos link will only open for its owner, but I'm not blocked. | Done |
| US-14 | As **Dad**, I can overwrite a sticker that already has a link on it. | Done |
| US-15 | As **Dad**, I know the write worked because the app reads the tag back and buzzes. | Done |
| US-16 | As **Dad**, the label fills in with the album or page title, so I don't have to type one. | Done |
| US-17 | As **Dad**, I can see a log of which sticker opens what. | Done |
| US-18 | As **Dad**, I can tap an old log entry to write the same link onto a new sticker (lost, damaged or duplicate tags). | Done |
| US-19 | As **Dad**, I can write several stickers with the same link in a row. | Done |
| US-20 | As **Dad**, I can export the log as text, so it survives a reinstall. | Done |
| US-21 | As **Dad**, a brand-new blank sticker works on the first try. | Done (formats on first touch, then touch again) |

### Building the record (see section 6)

**Built** means the code is written and tested off-device, but not yet run in Mom's Google account
or on Dad's phone.

| ID | Story | Status |
|---|---|---|
| US-30 | As **Mom**, I add an item from my iPhone by filling in a short form: name, when, story, photos. | Built |
| US-31 | As **Mom**, each item I add becomes its own Google Doc with my story and photos, laid out the same way every time. | Built |
| US-32 | As **Mom**, all my items are organised in one Memorabilia folder in my Google Drive, one subfolder per item. | Built |
| US-33 | As **Mom**, I have one index of everything I've kept: item, when, link, and whether it has a tag yet. | Built |
| US-34 | As **Mom**, each item's page is automatically viewable by anyone with the link, so I never have to fiddle with sharing settings. | Built |
| US-35 | As **Mom**, I can paste a Google Photos album link into an item, for items with too many photos to put in a Doc. | Built |
| US-36 | As **Dad**, Tag Writer shows a "Needs a tag" list from Mom's index, so I can tap an item and write its sticker without her sending me links. | Built |
| US-37 | As **Dad**, once I write a sticker, the item is marked as tagged in Mom's index. | Built |
| US-38 | As **Dad**, I can add items through the same form, including just a name and a link, and the sticker opens that link directly. | Built |
| US-39 | As **Dad**, I can open the form from Tag Writer with an "Add an item" button. | Built |
| US-40 | As **Mom** or **Dad**, I can type a row straight into the index sheet and Tag Writer picks it up. | Built |
| US-41 | As **Dad**, I connect Tag Writer to the list once, by copying or sharing a single link. | Built |

## 5. Tag Writer requirements

### Getting a link in
- **R-1** Accept links shared from the Android share sheet (`text/plain`). Pull the first http(s)
  URL out of the shared text and trim trailing punctuation.
- **R-2** When the app comes to the front with nothing in progress and a new link on the clipboard,
  get ready to write it. Skip a link that was already offered or was just written.
- **R-3** "Use copied link" button as a fallback.
- **R-4** Accept any http(s) link. If it's an owner-only Google Photos URL, add a heads-up
  explaining how to make a share link, but still write it.

### Writing
- **R-5** Write a single NDEF URI record, then read it back and compare before reporting success.
- **R-6** Overwrite existing tags. Format blank tags on first touch.
- **R-7** Clear failure messages for a locked tag, a tag too small for the link, or a tag moved
  away too soon.
- **R-8** While the app is in the foreground, every tag comes to the app, so Android never opens a
  tag's old link instead of writing. Only one copy of the app ever runs (`singleTask`), so links
  shared from Sheets or Docs don't start a second copy that can't use NFC.
- **R-9** Vibrate on success and failure.

### Labels and log
- **R-10** Pre-fill a blank label with the page's title (og:title or `<title>`), following
  redirects. Never overwrite a label the user typed.
- **R-11** Keep a log, newest first, of label, link and date for every successful write.
- **R-12** Tapping a log entry gets ready to write that link again, with its label.
- **R-13** Export the log as plain text through the share sheet.

### Memorabilia list
- **R-16** A link to an Apps Script web app (`script.google.com/macros/s/…/exec`), shared or on the
  clipboard, connects Tag Writer to the list instead of being written to a tag. The connection is
  saved until **Disconnect**.
- **R-17** While connected, show a **Needs a tag** section listing untagged items (name, when, link).
  Tapping one gets ready to write its link, with the item name as the label.
- **R-18** Refresh the list each time the app comes to the front, and on **Refresh**. Show the last
  copy straight away, and offline.
- **R-19** After any successful write, from any source, mark every untagged item with that exact
  link as tagged: in the list straight away, and in the sheet through the web app. If the sheet
  can't be updated, say so.
- **R-27** **Add an item** opens the form in the browser.

### Platform
- **R-14** Android 8.0 (API 26) and later, requires NFC hardware, no third-party libraries.
- **R-15** Installed by sideloading. No Play Store, no Google sign-in, no server.

## 6. Automating the record

### Option A: Google sign-in inside Tag Writer (rejected)

Tag Writer signs in to Google and creates folders and Docs with the Drive and Docs APIs.

- **Works:** creating a folder per item, creating a Doc from a template, making it public, and
  writing its link to a tag in one flow.
- **Doesn't work:**
  - With the scope that avoids Google's review, the app only sees files it created. Anything Mom
    adds from her iPhone is invisible to it, so it can't keep a complete index.
  - It can't create or share Google Photos albums.
  - It runs on Dad's phone, so Mom's account would have to be added to it, or the record would live
    in Dad's Drive.
- **Cost:** a Google Cloud project, a sign-in client tied to the signing key, publishing the
  consent screen (testing mode cuts off access after 7 days), and a Google library dependency.
  Roughly 1–2 days.

### Option B: Google Form and Apps Script in Mom's account (built)

All the Google work happens in Mom's own account. Tag Writer stays free of sign-in.
Code: [`apps-script/`](../apps-script). Setup: [memorabilia-setup.md](memorabilia-setup.md).

```
Mom's or Dad's phone        Mom's Google account                          Dad's Tag Writer
────────────────────        ────────────────────                          ────────────────
Google Form ──submit──▶ Apps Script ──▶ Doc per item (public)
(name, when, story,           │         in Memorabilia/<item>/
 photos, link)                └──────▶ Items row ◀──── web app ────▶ "Needs a tag" list
                                                   (list, mark tagged)         │
                                                    sticker on item ◀──write───┘
```

**Requirements:**
- **R-20** A Google Form for adding an item: name (required), when, story, link (validated as a
  URL), and photo uploads (added by hand, since Apps Script can't create upload questions).
  Mom and Dad both use it.
- **R-21** On each submission with a story or photos, or with nothing but a name, the script
  creates a subfolder for the item, copies the Doc template into it, fills in the text, inserts the
  photos (scaled to the page width) and moves them into the subfolder. A link goes on the page under
  "More photos and videos".
- **R-21a** A submission with only a name and a link makes no page: the tag opens the link directly.
- **R-21b** Photos Docs can't show directly (too large, HEIC) go in as Drive's 1600-pixel preview.
  If even that fails, a link to the photo goes in instead and the row gets a note.
- **R-22** The script makes each Doc viewable by anyone with the link. With `PAGE_LINK: 'web'` it
  also publishes it to the web, and the tag opens the published page.
- **R-23** The script adds a row to the **Items** tab: Item, When, Tag link, Page, Link added,
  Tagged (checkbox), Tagged on, Added, Notes, ID. Columns are found by header name, so they can be
  rearranged or added to. If the page can't be made, the row is still added, with a note.
- **R-24** A web app (execute as Mom, anyone with the URL) returns every row with a tag link as
  JSON, plus the form's link. Rows typed by hand get an ID the first time they're read.
- **R-25** The web app marks an item as tagged by ID: ticks **Tagged** and sets **Tagged on** the
  first time.
- **R-26** Everything runs as Mom: no Cloud project, no Google review, no expiring access. Someone
  sets up the Form and approves the script's permissions once in her account.

**Trade-offs:**
- The form needs people to be signed in to Google, because of the photo upload. Mom and Dad will be.
- Anyone with the web app URL can see item names and tag links. The URL is long and unguessable,
  and the links are public anyway, since anyone can tap a sticker.
- Apps Script has daily quotas, far above this use.

## 7. Decisions

| ID | Decision | Chosen |
|---|---|---|
| D-1 | Whose account owns the record? | **Mom's.** Dad adds items through the form. |
| D-2 | What is an item's page? | **A Doc**, with an optional link (such as a Google Photos album) on it. |
| D-3 | What does the sticker open? | **The Doc, viewable by anyone with the link**, for now. Switch `PAGE_LINK` to `'web'` for the published-to-web page once it has been tried. |
| D-4 | How does an item get marked as tagged? | **The web app.** Tag Writer marks it after a successful write. Ticking the box by hand also works. |
| D-5 | Automate the record at all? | **Yes, Option B.** |

## 8. Out of scope

- An iPhone version of Tag Writer. Dad writes the tags; Mom only reads them.
- Publishing to the Play Store.
- Any server or custom domain.
- Creating or sharing Google Photos albums automatically (Google's API no longer allows it).
