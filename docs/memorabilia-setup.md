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
| **Item page template** (Doc) | Edit it to change how new item pages look. |

What happens when someone fills in the form:

| They fill in | The sticker opens |
|---|---|
| A story or photos (with or without a link) | A new Doc for the item, with the story, the photos, and the link under "More photos and videos". |
| Only a name and a link | That link, directly. No Doc is made. This is the one for Dad's random URLs. |
| Only a name | A new Doc with just the name, for Mom to fill in later in the Docs app. |

## 1. Create the script

1. Go to [script.google.com](https://script.google.com) signed in as Mom, and click **New project**.
2. Click **Untitled project** at the top and rename it **Memorabilia**.
3. Replace everything in `Code.gs` with the contents of [`apps-script/Code.gs`](../apps-script/Code.gs).
4. Click the gear icon (**Project Settings**) and tick **Show "appsscript.json" manifest file in editor**.
5. Back in the editor, open `appsscript.json` and replace its contents with
   [`apps-script/appsscript.json`](../apps-script/appsscript.json).
   If Mom isn't in the Mountain time zone, change `timeZone` (e.g. `America/New_York`).
6. Click **Save** (the disk icon).

## 2. Run setup

1. In the function menu at the top of the editor, pick **setup** and click **Run**.
2. Google asks for permission. Click **Review permissions** and pick Mom's account.
3. You'll see **Google hasn't verified this app**. That's expected: it's Mom's own script, not a
   published app. Click **Advanced**, then **Go to Memorabilia (unsafe)**, then **Allow**.
4. When it finishes, the **Execution log** shows links to the form, the sheet and the folder.
   Keep it open for the next step.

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
   It says **Connected to the memorabilia list**, and a **Needs a tag** list appears.
   Sharing the link to Tag Writer works too.

**Disconnect** in Tag Writer forgets the list. Share the link again to reconnect.

## 6. Put the form on both phones

Copy the **Form (add items)** link from the log and text it to Mom and Dad.

- **Mom (iPhone):** open the link in Safari, tap **Share → Add to Home Screen**. The form is then one
  tap away.
- **Dad:** the **Add an item** button in Tag Writer opens the form.

## 7. Try it

1. Fill in the form with a test item: a name, a line of story, and a photo.
2. Within a few seconds the **Items** tab has a new row, and the item's folder has a Doc with the photo.
3. On Dad's phone, open Tag Writer (or tap **Refresh**). The item is under **Needs a tag**.
4. Tap it, hold a sticker to the phone, and it's written. The item disappears from the list, and
   **Tagged** is ticked in the sheet.
5. Tap the sticker with Mom's iPhone. The page opens.

Then delete the test row, and the test item's folder.

## Day to day

- **Adding an item:** fill in the form. Mom does this for keepsakes; Dad can do it for anything,
  including a bare link.
- **Editing a story or adding photos later:** open the item's Doc (in the Docs app or Drive) and
  edit it. The sticker keeps working; it shows the latest version.
- **Changing how new pages look:** edit the **Item page template** Doc. Keep the `{{NAME}}`,
  `{{WHEN}}`, `{{STORY}}`, `{{PHOTOS}}` and `{{LINK}}` placeholders where you want those things.
  Existing pages don't change.
- **Adding a row by hand:** type it into the **Items** tab with at least **Item** and **Tag link**.
  Tag Writer picks it up.
- **A sticker needs replacing:** untick **Tagged** and the item comes back in Tag Writer's list. Or
  tap the item in Tag Writer's log.
- **Something went wrong:** check the **Notes** column. A row with a note and no tag link means
  the page couldn't be made. Tap **Executions** in the script editor for the details.

## Options

At the top of `Code.gs`:

- `PAGE_LINK: 'web'` makes stickers open the Doc's **published-to-web** page instead: a clean,
  read-only page with no Google sign-in prompts or "open in app" banners. It applies to items added
  after the change. Try it with one test item first.
- `PHOTO_WIDTH` sets how wide photos appear on pages.

## Updating the script

When `Code.gs` changes in this repo:

1. Paste the new code into the editor and save.
2. Click **Deploy → Manage deployments**, then the pencil icon, set **Version** to **New version**,
   and click **Deploy**.

The web app URL stays the same, so Tag Writer doesn't need reconnecting. Without step 2, Tag
Writer keeps talking to the old version. The form trigger always uses the latest saved code.
