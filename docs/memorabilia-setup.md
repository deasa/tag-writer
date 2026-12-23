# Setting up the memorabilia record

This sets up Mom's memorabilia record: a Google Form for adding items, a Google Doc per item,
an index sheet, and the link that connects Tag Writer to it. It takes about 15 minutes, on a computer.

Everything lives in **Mom's Google account**, so do all of this signed in as her.

## What you end up with

In a **Memorabilia** folder in Mom's Google Drive:

| Thing | What it's for |
|---|---|
| **Add to the memorabilia collection** (Form) | Mom or Dad adds an item from any phone. |
| **Memorabilia index** (Sheet) | One row per item. The **Items** tab is the list Tag Writer reads. |
| One folder per item | Holds the item's Doc and its photos. |
| **Item page template (edit me to change how new pages look)** (Doc) | Edit it to change how new item pages look. |

Once the Photos question is added, Google Forms also makes a folder for uploads next to the form
(named after the form, ending in "(File responses)"). Leave it there.

What happens when someone fills in the form:

| They fill in | The sticker opens |
|---|---|
| A story or photos (with or without a link) | A new Doc for the item, with the first photo on top, then the name, date and story, any other photos, and a button for the link. |
| A name and a link, and nothing else except maybe **When** | That link, directly. No Doc is made. This is the one for Dad's random URLs. |
| Only a name | A new Doc with just the name, for Mom to fill in later in the Docs app. |

## 1. Create the script

1. Go to [script.google.com](https://script.google.com) signed in as Mom, and click **New project**.
2. Click **Untitled project** at the top and rename it **Memorabilia**.
3. Replace everything in `Code.gs` with the contents of [`apps-script/Code.gs`](../apps-script/Code.gs).
4. Click the gear icon (**Project Settings**) in the left sidebar and tick
   **Show "appsscript.json" manifest file in editor**.
5. Click the **Editor** icon (`<>`) in the left sidebar to go back to the files. Click
   `appsscript.json` in the **Files** list and replace its contents with
   [`apps-script/appsscript.json`](../apps-script/appsscript.json).
   If Mom isn't in the Mountain time zone, change `timeZone` (e.g. `America/New_York`).
6. Click **Save** (the disk icon).

## 2. Run setup

1. Click `Code.gs` in the **Files** list. (The function menu and **Run** only appear while a `.gs`
   file is open.) In the function menu at the top of the editor, pick **setup** and click **Run**.
2. Google asks for permission. Click **Review permissions** and pick Mom's account.
3. You'll see **Google hasn't verified this app**. That's expected: it's Mom's own script, not a
   published app. Click **Advanced**, then **Go to Memorabilia (unsafe)**.
4. Google may list each permission with a checkbox (Drive, Docs, Forms, Sheets, connecting to
   external services). Tick **Select all**, then click **Continue** (or **Allow**). If any box is
   left unticked, setup or new items fail with an authorization error; run **setup** again and
   tick them all.
5. When it finishes, the **Execution log** shows links to the form, the sheet and the folder.
   They're plain text: select one, copy it, and paste it into a new browser tab to open it.
   Keep the log open for the next steps. If you close it, run **setup** again to see the links:
   it's safe.

Running `setup` again later is safe: it reuses what already exists and only recreates what's missing.

## 3. Add the Photos question (by hand)

Apps Script can't create photo-upload questions, so add this one yourself:

1. Open the **Edit the form** link from the log.
2. Click **The story**, then the **+** (Add question) button so the new question lands right after it.
3. Title it **Photos** and change the type to **File upload**. Click **Continue** when Forms says
   files will be uploaded to Drive.
4. Turn on **Allow only specific file types** and tick **Image**. Set **Maximum number of files** to
   **10** and **Maximum file size** to **10 MB**.
5. Leave **Required** off.
6. Under the question, Forms says *This form can accept a maximum of 1 GB of files*. Click
   **Change** and pick **10 GB**, or the form stops taking photos after a few hundred.
7. Check the form takes responses: at the top right it should say **Published** (if there's a
   **Publish** button, click it), and on the **Responses** tab **Accepting responses** should be on.

Forms with a file upload need people to be signed in to Google to fill them in. Mom and Dad
always will be.

## 4. Turn on the link for Tag Writer

1. In the script editor, click **Deploy → New deployment**.
2. Click the gear next to **Select type** and choose **Web app**.
3. Set **Execute as** to **Me** and **Who has access** to **Anyone**. Click **Deploy**.
4. Copy the **Web app URL**. It looks like `https://script.google.com/macros/s/AKfy…/exec`.

**Anyone** means anyone who has this long, unguessable URL can see item names and their links.
Those links are already public, since anyone can tap a sticker. Only send the URL to Dad.

## 5. Connect Tag Writer (Dad's phone)

1. Text the web app URL to Dad.
2. On his phone, long-press the link and tap **Copy URL**, then open **Tag Writer**.
   It says **Connecting to the memorabilia list…**, then **Connected to the memorabilia list**
   once the list has loaded, and a **Needs a tag** list appears. Sharing the link to Tag Writer
   works too.

If it says **Couldn't connect** instead, the message says why:
- *No internet connection*: Dad's phone is offline.
- *asks for a Google sign-in*: **Who has access** isn't **Anyone**. Fix it in step 4
  (**Deploy → Manage deployments**, the pencil, **Who has access: Anyone**, **Deploy**).
- *The list link no longer works*: that deployment was deleted. Copy the current web app URL from
  **Deploy → Manage deployments** and send it again.
- *The list's script reported a problem*: followed by the script's own message, e.g. the **Items**
  tab was renamed.

**Disconnect** in Tag Writer forgets the list (it asks first). To reconnect, share the link to
Tag Writer again, or copy it and tap **Use copied link**. A link still sitting on the clipboard
doesn't reconnect it by itself.

## 6. Put the form on Mom's phone

Copy the **Form (add items)** link from the log (run **setup** again if you closed it) and text
it to **Mom**. Open it in Safari on her iPhone and tap **Share → Add to Home Screen**. The form is
then one tap away.

Dad doesn't need the link: the **Add an item** button in Tag Writer opens the form.

## 7. Try it

1. Fill in the form with a test item: a name, a line of story, and a photo.
2. Within a few seconds the **Items** tab has a new row, and the item's folder has a Doc with the photo.
3. On Dad's phone, open Tag Writer (or tap **Refresh**). The item is under **Needs a tag**.
4. Tap it, hold a sticker to the phone, and it's written. The item disappears from the list, and
   **Tagged** is ticked in the sheet.
5. Tap the sticker with Mom's iPhone. The page opens.
6. Also try a bare link: in Tag Writer tap **Add an item**, fill in only a name and a link, and
   submit. It shows up under **Needs a tag** with that link, and its sticker opens the link directly.

Then delete the test rows: right-click the row number and choose **Delete row** (clearing the
cells leaves an empty checkbox row behind). Delete the test item's folder too.

## Day to day

- **Adding an item:** fill in the form. Mom does this for keepsakes; Dad can do it for anything,
  including a bare link.
- **Editing a story or adding photos later:** open the item's Doc (in the Docs app or Drive) and
  edit it. The sticker keeps working; it shows the latest version.
- **Changing how new pages look:** edit the **Item page template (edit me to change how new pages
  look)** Doc. Keep the placeholders where you want those things:
  `{{COVER}}` (the first photo), `{{NAME}}`, `{{WHEN}}`, `{{STORY}}`, `{{PHOTOS}}` (the other photos,
  or all of them if there's no `{{COVER}}`) and `{{ALBUM}}` (the button for the link; `{{LINK}}` shows
  the address itself). It's best to keep each placeholder on its own line:
  when a field is left blank, its placeholder is removed, and so is its line if nothing else is
  left on it. Placeholders can go in a table, or be used more than once. Existing pages don't change.
- **Adding a row by hand:** type it into the **Items** tab with at least **Item** and **Tag link**.
  The Tag link must be a web address: `https://…`, or one Tag Writer can complete, like
  `www.etsy.com/…` or `youtu.be/…`. Tag Writer picks it up on its next refresh and gives it an ID.
  Copying an existing row to start a new one is fine; the copy gets its own ID.
- **A sticker needs replacing:** untick **Tagged** and the item comes back in Tag Writer's list. Or
  tap the item in Tag Writer's log.
- **Something went wrong:** check the **Notes** column. A row with a note and no tag link means
  the page couldn't be made, so Tag Writer doesn't list it. Tap **Executions** in the script editor
  for the details. To retry, submit the item through the form again and delete the broken row.

## Options

At the top of `Code.gs`. After changing one, click **Save**. No new deployment is needed: the form
trigger always uses the latest saved code. Changes apply to items added afterwards.

- `PAGE_LINK: 'web'` makes stickers open the Doc's **published-to-web** page instead: a clean,
  read-only page with no Google sign-in prompts or "open in app" banners. If publishing fails, the
  sticker opens the Doc and the row gets a note. Try it with one test item first.
- `PHOTO_WIDTH` and `PHOTO_HEIGHT` set the largest size photos appear at, in pixels. Keep the width at
  340 or less: phones without the Docs app cut off anything wider.
- `LOOK` sets the fonts, colours and page size setup uses when it makes the template.

## Updating the script

When `Code.gs` changes in this repo:

1. Paste the new code into the editor and save.
2. Click **Deploy → Manage deployments**, then the pencil icon, set **Version** to **New version**,
   and click **Deploy**.
3. Run **setup** once more. It's safe, and it picks up anything new the script needs (for example,
   it remembers the form's questions so they can be reworded later). If the page template has a new
   look and nobody has reworded the old one, setup sets the old one aside and makes the new one.
   Pages already made don't change.

The web app URL stays the same, so Tag Writer doesn't need reconnecting. Without step 2, Tag
Writer keeps talking to the old version. Don't use **New deployment** for an update: that makes a
new URL, and Tag Writer would say the old link no longer works.
