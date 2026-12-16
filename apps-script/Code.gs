/**
 * Memorabilia record.
 *
 *   Google Form  ->  this script  ->  a Google Doc per item, in a Memorabilia folder
 *                                 ->  a row in the "Items" tab of the Memorabilia index sheet
 *   Tag Writer (Dad's Android app) reads the index through this script's web app and marks
 *   items as tagged once their sticker is written.
 *
 * Lives in Mom's Google account and runs as her. Setup steps: docs/memorabilia-setup.md.
 */

const CONFIG = {
  FOLDER_NAME: 'Memorabilia',
  SHEET_NAME: 'Memorabilia index',
  FORM_TITLE: 'Add to the memorabilia collection',
  TEMPLATE_NAME: 'Item page template (edit me to change how new pages look)',
  // What a tag opens when an item has its own page:
  //   'doc' - the Google Doc, viewable by anyone with the link.
  //   'web' - the Doc's published-to-web page: read-only, no Google sign-in prompts or app banners.
  PAGE_LINK: 'doc',
  // Photo width on the page, in points. A page is about 468 points wide between the margins.
  PHOTO_WIDTH: 450,
};

/** Columns of the Items tab, found by header name, so columns can be moved or added freely. */
const COL = {
  ITEM: 'Item',
  WHEN: 'When',
  TAG_LINK: 'Tag link',
  PAGE: 'Page',
  LINK: 'Link added',
  TAGGED: 'Tagged',
  TAGGED_ON: 'Tagged on',
  ADDED: 'Added',
  NOTES: 'Notes',
  ID: 'ID',
};
const HEADERS = Object.values(COL);

// ---- Setup ---------------------------------------------------------------------------------

/**
 * Run this once from the editor (select "setup", click Run). Safe to run again: it reuses
 * what already exists and only creates what's missing.
 */
function setup() {
  const props = PropertiesService.getScriptProperties();

  const folder = reuseOrCreate_(props, 'FOLDER_ID', (id) => DriveApp.getFolderById(id), () =>
    DriveApp.createFolder(CONFIG.FOLDER_NAME)
  );

  const ss = reuseOrCreate_(props, 'SHEET_ID', (id) => SpreadsheetApp.openById(id), () => {
    const created = SpreadsheetApp.create(CONFIG.SHEET_NAME);
    DriveApp.getFileById(created.getId()).moveTo(folder);
    return created;
  });
  setUpItemsTab_(ss);

  reuseOrCreate_(props, 'TEMPLATE_ID', (id) => DocumentApp.openById(id), () => createTemplate_(folder));

  const form = reuseOrCreate_(props, 'FORM_ID', (id) => FormApp.openById(id), () => createForm_(folder, ss));

  // One submit trigger, never duplicates.
  ScriptApp.getProjectTriggers()
    .filter((t) => t.getHandlerFunction() === 'onItemSubmitted')
    .forEach((t) => ScriptApp.deleteTrigger(t));
  ScriptApp.newTrigger('onItemSubmitted').forForm(form).onFormSubmit().create();

  // Keep Items as the first tab (the form adds a "Form Responses" tab).
  ss.setActiveSheet(ss.getSheetByName('Items'));
  ss.moveActiveSheet(1);

  const hasPhotos = form.getItems(FormApp.ItemType.FILE_UPLOAD).length > 0;
  Logger.log(
    [
      'Setup done.',
      'Form (add items):  ' + form.getPublishedUrl(),
      'Edit the form:     ' + form.getEditUrl(),
      'Index sheet:       ' + ss.getUrl(),
      'Folder:            ' + folder.getUrl(),
      hasPhotos
        ? 'Photos question:   found.'
        : 'NEXT: open "Edit the form" and add a File upload question titled "Photos" (see the setup guide).',
      'NEXT: Deploy > New deployment > Web app, and send the web app URL to Tag Writer.',
    ].join('\n')
  );
}

function reuseOrCreate_(props, key, open, create) {
  const id = props.getProperty(key);
  if (id) {
    try {
      const existing = open(id);
      if (!isTrashed_(id)) return existing;
    } catch (e) {
      // Deleted or no longer accessible: make a new one.
    }
  }
  const made = create();
  props.setProperty(key, made.getId());
  return made;
}

function isTrashed_(id) {
  try {
    return DriveApp.getFileById(id).isTrashed();
  } catch (e) {
    return DriveApp.getFolderById(id).isTrashed();
  }
}

function setUpItemsTab_(ss) {
  let sheet = ss.getSheetByName('Items');
  if (!sheet) {
    const blank = ss.getSheets().find((s) => s.getLastRow() === 0 && /^Sheet\d*$/.test(s.getName()));
    sheet = blank ? blank.setName('Items') : ss.insertSheet('Items', 0);
  }
  const present = sheet.getLastColumn() > 0 ? sheet.getRange(1, 1, 1, sheet.getLastColumn()).getValues()[0] : [];
  const missing = HEADERS.filter((h) => present.indexOf(h) < 0);
  if (missing.length) sheet.getRange(1, present.length + 1, 1, missing.length).setValues([missing]);

  const cols = headerMap_(sheet);
  sheet.getRange(1, 1, 1, sheet.getLastColumn()).setFontWeight('bold');
  sheet.setFrozenRows(1);
  // Checkbox rule on empty cells: they show as unticked but don't count as content for appendRow.
  sheet
    .getRange(2, cols[COL.TAGGED] + 1, sheet.getMaxRows() - 1, 1)
    .setDataValidation(SpreadsheetApp.newDataValidation().requireCheckbox().build());
  sheet.setColumnWidth(cols[COL.ITEM] + 1, 220);
  sheet.setColumnWidth(cols[COL.TAG_LINK] + 1, 260);
}

function createTemplate_(folder) {
  const doc = DocumentApp.create(CONFIG.TEMPLATE_NAME);
  const body = doc.getBody();
  body.clear();
  body.getParagraphs()[0].setText('{{NAME}}').setHeading(DocumentApp.ParagraphHeading.TITLE);
  body.appendParagraph('{{WHEN}}').setHeading(DocumentApp.ParagraphHeading.SUBTITLE);
  body.appendParagraph('{{STORY}}').setHeading(DocumentApp.ParagraphHeading.NORMAL).setLineSpacing(1.3);
  body.appendParagraph('{{PHOTOS}}').setHeading(DocumentApp.ParagraphHeading.NORMAL);
  body.appendParagraph('More photos and videos: {{LINK}}').setHeading(DocumentApp.ParagraphHeading.NORMAL);
  body.appendParagraph('');
  doc.saveAndClose();
  DriveApp.getFileById(doc.getId()).moveTo(folder);
  return doc;
}

function createForm_(folder, ss) {
  const form = FormApp.create(CONFIG.FORM_TITLE);
  DriveApp.getFileById(form.getId()).moveTo(folder);
  form
    .setDescription(
      'One entry per item. Each entry gets its own page with the story and photos, ' +
        'and shows up in Tag Writer ready for a sticker.\n\n' +
        'Just want a sticker to open a link? Fill in the name and the link, and leave the rest blank.'
    )
    .setConfirmationMessage('Saved. It will show up in Tag Writer, ready for a sticker.')
    .setAllowResponseEdits(false);

  form.addTextItem().setTitle('What is it?').setHelpText('For example: Cozumel shell, Iceland ornament').setRequired(true);
  form.addTextItem().setTitle('When is it from?').setHelpText('Whatever you remember: "April 2025", "Summer 1987"');
  form.addParagraphTextItem().setTitle('The story').setHelpText('Where it came from, who was there, why you kept it.');
  form
    .addTextItem()
    .setTitle('Link')
    .setHelpText(
      'Optional: a Google Photos album, a video, any web page. ' +
        'With no story or photos, the sticker opens this link directly. Otherwise the link goes on the page.'
    )
    .setValidation(
      FormApp.createTextValidation().requireTextIsUrl().setHelpText('Paste just the link, starting with https://').build()
    );
  // Apps Script can't create File upload questions; the setup guide adds "Photos" by hand.

  form.setDestination(FormApp.DestinationType.SPREADSHEET, ss.getId());
  return form;
}

// ---- New items -----------------------------------------------------------------------------

/** Form submit trigger, installed by setup(). */
function onItemSubmitted(e) {
  addItem_(readAnswers_(e.response));
}

/** Matches questions by keyword, so their wording can be edited in the form. */
function readAnswers_(response) {
  const a = { name: '', when: '', story: '', link: '', photoIds: [] };
  response.getItemResponses().forEach((r) => {
    const item = r.getItem();
    const value = r.getResponse();
    if (item.getType() === FormApp.ItemType.FILE_UPLOAD) {
      a.photoIds = a.photoIds.concat(value || []);
      return;
    }
    const text = String(value == null ? '' : value).trim();
    const title = item.getTitle().toLowerCase();
    if (title.indexOf('what is it') >= 0 || title.indexOf('name') >= 0) a.name = text;
    else if (title.indexOf('when') >= 0) a.when = text;
    else if (title.indexOf('story') >= 0) a.story = text;
    else if (title.indexOf('link') >= 0) a.link = text;
  });
  if (!a.name) a.name = 'Untitled item';
  return a;
}

/**
 * Story or photos (or nothing but a name): make the item its own page, and the tag opens it.
 * Only a link: the tag opens that link directly, no page.
 */
function addItem_(a) {
  const row = { item: a.name, when: a.when, link: a.link, page: '', tagLink: '', notes: '' };
  const makePage = a.story || a.photoIds.length || !a.link;
  if (makePage) {
    try {
      row.page = makePage_(a, row);
    } catch (err) {
      row.notes = 'Could not make the page: ' + err.message;
      console.error(err.stack || err);
    }
  }
  row.tagLink = row.page || a.link;
  appendRow_(row);
}

function makePage_(a, row) {
  const props = PropertiesService.getScriptProperties();
  const root = DriveApp.getFolderById(props.getProperty('FOLDER_ID'));
  const folder = root.createFolder(a.name);
  const file = DriveApp.getFileById(props.getProperty('TEMPLATE_ID')).makeCopy(a.name, folder);
  const doc = DocumentApp.openById(file.getId());
  const body = doc.getBody();

  fillPlaceholder_(body, '{{NAME}}', a.name);
  fillPlaceholder_(body, '{{WHEN}}', a.when);
  fillPlaceholder_(body, '{{STORY}}', a.story);
  const linkAt = fillPlaceholder_(body, '{{LINK}}', a.link);
  if (linkAt) linkAt.text.setLinkUrl(linkAt.start, linkAt.start + a.link.length - 1, a.link);

  const photosAt = findPlaceholder_(body, '{{PHOTOS}}');
  if (photosAt) {
    let index = body.getChildIndex(photosAt.paragraph);
    a.photoIds.forEach((id) => {
      if (addPhoto_(body, index, id, folder, row)) index++;
    });
    removeParagraph_(body, photosAt.paragraph);
  }

  doc.saveAndClose();
  file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.VIEW);
  if (CONFIG.PAGE_LINK === 'web') {
    try {
      return publishToWeb_(file.getId());
    } catch (err) {
      row.notes = 'Could not publish to the web, so the tag opens the Doc instead: ' + err.message;
    }
  }
  return 'https://docs.google.com/document/d/' + file.getId() + '/edit?usp=sharing';
}

function findPlaceholder_(body, token) {
  const found = body.findText(token.replace(/[{}]/g, '\\$&'));
  if (!found) return null;
  let paragraph = found.getElement();
  while (paragraph && paragraph.getType() !== DocumentApp.ElementType.PARAGRAPH &&
    paragraph.getType() !== DocumentApp.ElementType.LIST_ITEM) {
    paragraph = paragraph.getParent();
  }
  return { text: found.getElement().asText(), start: found.getStartOffset(), end: found.getEndOffsetInclusive(), paragraph };
}

/** Replaces a placeholder with literal text. An empty value removes the placeholder's paragraph. */
function fillPlaceholder_(body, token, value) {
  const at = findPlaceholder_(body, token);
  if (!at) return null;
  if (!value) {
    removeParagraph_(body, at.paragraph);
    return null;
  }
  at.text.deleteText(at.start, at.end);
  at.text.insertText(at.start, value);
  return at;
}

function removeParagraph_(body, paragraph) {
  // A document's last paragraph can't be removed, only emptied.
  if (body.getChildIndex(paragraph) === body.getNumChildren() - 1) paragraph.clear();
  else paragraph.removeFromParent();
}

/** Puts one uploaded photo on the page and files it in the item's folder. */
function addPhoto_(body, index, fileId, folder, row) {
  const file = DriveApp.getFileById(fileId);
  try {
    file.moveTo(folder);
  } catch (err) {
    // Not ours to move (e.g. another person's upload): it stays in the form's upload folder.
  }
  let image = null;
  try {
    image = body.insertImage(index, file.getBlob());
  } catch (err) {
    // Too big, too many megapixels, or a format Docs can't show (e.g. HEIC): use Drive's preview.
    try {
      image = body.insertImage(index, previewBlob_(fileId));
    } catch (err2) {
      file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.VIEW);
      body.insertParagraph(index, 'Photo: ' + file.getName()).setLinkUrl(file.getUrl());
      row.notes = (row.notes ? row.notes + ' ' : '') + 'A photo was linked instead of shown.';
      return true;
    }
  }
  const w = image.getWidth();
  const h = image.getHeight();
  if (w > CONFIG.PHOTO_WIDTH) {
    image.setWidth(CONFIG.PHOTO_WIDTH).setHeight(Math.round((h * CONFIG.PHOTO_WIDTH) / w));
  }
  image.getParent().asParagraph().setAlignment(DocumentApp.HorizontalAlignment.CENTER);
  return true;
}

/** A 1600-pixel JPEG of any image Drive can preview. */
function previewBlob_(fileId) {
  const link = Drive.Files.get(fileId, { fields: 'thumbnailLink' }).thumbnailLink;
  if (!link) throw new Error('No preview yet');
  const url = link.replace(/=s\d+$/, '=s1600');
  return UrlFetchApp.fetch(url, { headers: { Authorization: 'Bearer ' + ScriptApp.getOAuthToken() } }).getBlob();
}

/** Publishes a Doc to the web (and keeps it republishing on edits). */
function publishToWeb_(fileId) {
  const revisions = Drive.Revisions.list(fileId, { fields: 'revisions(id)' }).revisions;
  const head = revisions[revisions.length - 1].id;
  Drive.Revisions.update({ published: true, publishAuto: true, publishedOutsideDomain: true }, fileId, head);
  return 'https://docs.google.com/document/d/' + fileId + '/pub';
}

// ---- The Items tab -------------------------------------------------------------------------

function itemsSheet_() {
  const id = PropertiesService.getScriptProperties().getProperty('SHEET_ID');
  if (!id) throw new Error('Run setup() first.');
  return SpreadsheetApp.openById(id).getSheetByName('Items');
}

function headerMap_(sheet) {
  const headers = sheet.getRange(1, 1, 1, Math.max(1, sheet.getLastColumn())).getValues()[0];
  const map = {};
  headers.forEach((h, i) => {
    const name = String(h).trim();
    if (name && !(name in map)) map[name] = i;
  });
  return map;
}

function newId_() {
  return Utilities.getUuid().slice(0, 8);
}

function appendRow_(row) {
  const lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    const sheet = itemsSheet_();
    const cols = headerMap_(sheet);
    const values = new Array(sheet.getLastColumn()).fill('');
    const put = (name, v) => {
      if (name in cols) values[cols[name]] = v;
    };
    put(COL.ITEM, row.item);
    put(COL.WHEN, row.when);
    put(COL.TAG_LINK, row.tagLink);
    put(COL.PAGE, row.page);
    put(COL.LINK, row.link);
    put(COL.TAGGED, false);
    put(COL.ADDED, new Date());
    put(COL.NOTES, row.notes);
    put(COL.ID, newId_());
    sheet.appendRow(values);
    if (COL.TAGGED in cols) {
      sheet.getRange(sheet.getLastRow(), cols[COL.TAGGED] + 1).insertCheckboxes();
    }
  } finally {
    lock.releaseLock();
  }
}

function isTicked_(v) {
  return v === true || /^(true|yes|y|x|✓|✔)$/i.test(String(v).trim());
}

/** Every row with a tag link. Rows typed into the sheet by hand get an ID here. */
function readItems_() {
  const lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    const sheet = itemsSheet_();
    const cols = headerMap_(sheet);
    const last = sheet.getLastRow();
    if (last < 2) return [];
    const range = sheet.getRange(2, 1, last - 1, sheet.getLastColumn());
    const rows = range.getValues();
    const get = (r, name) => (name in cols ? r[cols[name]] : '');
    const items = [];
    rows.forEach((r, i) => {
      const link = String(get(r, COL.TAG_LINK)).trim();
      if (!link) return;
      let id = String(get(r, COL.ID)).trim();
      if (!id && COL.ID in cols) {
        id = newId_();
        sheet.getRange(i + 2, cols[COL.ID] + 1).setValue(id);
      }
      const when = get(r, COL.WHEN);
      items.push({
        id: id,
        name: String(get(r, COL.ITEM)).trim(),
        when: when instanceof Date ? Utilities.formatDate(when, Session.getScriptTimeZone(), 'MMM yyyy') : String(when).trim(),
        link: link,
        tagged: isTicked_(get(r, COL.TAGGED)),
      });
    });
    return items;
  } finally {
    lock.releaseLock();
  }
}

function markTagged_(id) {
  const lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    const sheet = itemsSheet_();
    const cols = headerMap_(sheet);
    if (!(COL.ID in cols) || sheet.getLastRow() < 2) return false;
    const ids = sheet.getRange(2, cols[COL.ID] + 1, sheet.getLastRow() - 1, 1).getValues();
    const i = ids.findIndex((r) => String(r[0]).trim() === id);
    if (i < 0) return false;
    const rowNumber = i + 2;
    if (COL.TAGGED in cols) sheet.getRange(rowNumber, cols[COL.TAGGED] + 1).setValue(true);
    if (COL.TAGGED_ON in cols) {
      const cell = sheet.getRange(rowNumber, cols[COL.TAGGED_ON] + 1);
      if (!cell.getValue()) cell.setValue(new Date());
    }
    return true;
  } finally {
    lock.releaseLock();
  }
}

// ---- Web app for Tag Writer ----------------------------------------------------------------
// Deployed as: execute as me, anyone can access. The deployment URL is long and unguessable;
// share it only with Tag Writer. It exposes item names and the (already public) tag links.

function doGet() {
  const props = PropertiesService.getScriptProperties();
  let formUrl = '';
  try {
    formUrl = FormApp.openById(props.getProperty('FORM_ID')).getPublishedUrl();
  } catch (e) {
    // No form yet; Tag Writer just hides its "Add an item" button.
  }
  return json_({ ok: true, items: readItems_(), formUrl: formUrl });
}

function doPost(e) {
  let req;
  try {
    req = JSON.parse(e.postData.contents);
  } catch (err) {
    return json_({ ok: false, error: 'Bad request' });
  }
  if (req.action === 'markTagged' && req.id) {
    return json_({ ok: markTagged_(String(req.id)) });
  }
  return json_({ ok: false, error: 'Unknown action' });
}

function json_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}
