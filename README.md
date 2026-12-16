# Tag Writer

A small personal Android app for writing any web link onto an NFC sticker (usually a Google Photos
share link). Anyone who taps the sticker with a phone then opens the link.

You share a link to Tag Writer from the Android share sheet and hold a sticker to the back of the phone.
The app writes the link, reads it back to check it, and adds it to a log of which tag opens what.

No AndroidX and no other dependencies: just the plain framework, `minSdk 26`, `targetSdk 35`.

## Using it

1. In Google Photos, open the album and tap **Share → Create link**. Then share that link to **Tag Writer**.
   You can also copy a link and tap **Use copied link** in the app.
2. Optionally type a label, e.g. "Iceland ornament".
3. When the screen says **Hold a tag to the back of the phone**, hold the sticker still against the phone near the
   NFC antenna, usually around the camera or the middle of the back.
4. You get a buzz and **✓ Written** once the tag has been written and read back.
   Tap **Write another with this link** to write duplicates.
5. Tap an old entry under **Tags written** to write the same link onto another tag.
   **Export log** sends the log as plain text to email, Keep, Drive, etc.

### The memorabilia list

Tag Writer can connect to Mom's memorabilia index (a Google Form, Sheet and Apps Script in her
account: see [docs/memorabilia-setup.md](docs/memorabilia-setup.md)). Copy or share the index's web
app link (`https://script.google.com/macros/s/…/exec`) to Tag Writer once. After that:

- **Needs a tag** lists every item without a sticker. Tap one and hold a tag to the phone.
- Writing a tag ticks the item off in the sheet, whichever way the link got into the app.
- **Add an item** opens the form. Fill in just a name and a link to put any URL on the list.

What the app checks:
- Any http(s) link can be written.
- Private `photos.google.com/album/...` URLs only open for the owner, so the app shows a heads-up,
  but it still writes them.
- A brand-new blank (unformatted) tag gets set up on the first touch. Lift it away and touch again to finish and check it.

## Recommended tags

- **NTAG215** stickers (504 bytes): plenty for any share link. NTAG213 (144 bytes) is enough for short
  `photos.app.goo.gl` links but tight for long album URLs. NTAG216 also works.
- For fridges and other metal surfaces, use **anti-metal (on-metal) NTAG215** tags. Ordinary stickers won't read on metal.

## Building

Requires JDK 17 and the Android SDK (path in `local.properties`).

```sh
./gradlew assembleRelease          # -> app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest lintDebug
```

The release build is signed with the **debug key** (`~/.android/debug.keystore` on this Mac), so there's no keystore setup.

## Installing on the phone

**Over USB:** on the phone, enable Developer options (tap *Build number* 7 times) and turn on **USB debugging**.
Then connect it and run:

```sh
adb install -r app/build/outputs/apk/release/app-release.apk
```

**Without a computer:** copy the APK to the phone (Drive, email, USB) and open it. Allow
**Install unknown apps** for whichever app you opened it from. Play Protect may warn once about an unknown
developer. Choose *Install anyway*.

## Updates and the signing key

Android only installs an update over an existing app if it is signed with the **same key**.
This app is signed with `~/.android/debug.keystore` on this Mac, so:

- **Back up `~/.android/debug.keystore`.** If it's lost, or you build on a different machine, the next APK
  won't install over the old one. You'd have to uninstall first, and **uninstalling wipes the tag log**.
- Before any uninstall, use **Export log** to save a copy.
- `adb install -r` keeps the log as long as the key matches.

## Docs

- [`docs/requirements.md`](docs/requirements.md): user stories, requirements and decisions.
- [`docs/memorabilia-setup.md`](docs/memorabilia-setup.md): setting up the form, sheet and script in Mom's Google account.

## Code layout

- `LinkCheck.kt`: pulls the URL out of shared text and flags owner-only Google Photos links (pure Kotlin, unit tested).
- `TagWriter.kt`: writes one NDEF URI record and reads it back.
- `TagLog.kt`: the "which tag opens what" log, in SharedPreferences.
- `MemorabiliaList.kt`: reads the memorabilia index from the Apps Script web app and marks items tagged.
- `apps-script/`: the Google Apps Script (`Code.gs`, `appsscript.json`) that builds the record. `node apps-script/test.js` checks its logic.
- `MainActivity.kt`: UI, share intent, NFC reader mode (on whenever the app is in the foreground, so tags never open their old link).
