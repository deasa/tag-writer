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
  // Largest photo on the page, in pixels. Phones without the Docs app show photos at exactly this
  // size and cut off whatever doesn't fit, so keep the width at 340 or less.
  PHOTO_WIDTH: 340,
  PHOTO_HEIGHT: 460,
  // Photos bigger than this, or not JPEG/PNG/GIF (e.g. iPhone HEIC), go in as Drive's preview
  // instead of the original. Downloading big originals risks the 6-minute script time limit.
  MAX_DIRECT_PHOTO_BYTES: 3 * 1024 * 1024,
};

/** The look of new pages. Points, except where it says pixels. Only used when setup() makes the template. */
const LOOK = {
  VERSION: '2',
  PAGE_WIDTH: 300, // a tall, phone-shaped card
  PAGE_HEIGHT: 800,
  MARGIN: 22,
  PAPER: '#FCF6F8',
  INK: '#2A2230',
  SOFT: '#7A6B7E',
  CRANBERRY: '#9E1238',
  TITLE_FONT: 'Fraunces',
  TEXT_FONT: 'Inter',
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

/** The form's questions as setup() creates them, so answers can be matched by question id. */
const QUESTIONS = {
  name: 'What is it?',
  when: 'When is it from?',
  story: 'The story',
  link: 'Link',
};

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

  const templateNote = retireOldTemplate_(props);
  reuseOrCreate_(props, 'TEMPLATE_ID', (id) => DocumentApp.openById(id), () => {
    const made = createTemplate_(folder);
    props.setProperty('TEMPLATE_VERSION', LOOK.VERSION);
    return made;
  });

  const form = reuseOrCreate_(props, 'FORM_ID', (id) => FormApp.openById(id), () => createForm_(folder, ss));

  // A reused form may still send its responses to a sheet that was trashed and recreated.
  try {
    if (form.getDestinationId() !== ss.getId()) form.setDestination(FormApp.DestinationType.SPREADSHEET, ss.getId());
  } catch (e) {
    form.setDestination(FormApp.DestinationType.SPREADSHEET, ss.getId());
  }
  // Google Forms now has a Publish step. Make sure the form takes responses.
  if (typeof form.setPublished === 'function') {
    try {
      form.setPublished(true);
    } catch (e) {
      // Older forms are published already and don't need this.
    }
  }
  rememberQuestions_(props, form);
  props.setProperty('FORM_URL', form.getPublishedUrl());

  // One submit trigger, never duplicates.
  ScriptApp.getProjectTriggers()
    .filter((t) => t.getHandlerFunction() === 'onItemSubmitted')
    .forEach((t) => ScriptApp.deleteTrigger(t));
  ScriptApp.newTrigger('onItemSubmitted').forForm(form).onFormSubmit().create();

  // Keep Items as the first tab (the form adds a "Form Responses" tab).
  SpreadsheetApp.flush();
  ss.setActiveSheet(ss.getSheetByName('Items'));
  ss.moveActiveSheet(1);

  const hasPhotos = form.getItems(FormApp.ItemType.FILE_UPLOAD).length > 0;
  Logger.log(
    [
      'Setup done. Copy these links into your browser to open them.',
      'Form (add items):  ' + form.getPublishedUrl(),
      'Edit the form:     ' + form.getEditUrl(),
      'Index sheet:       ' + ss.getUrl(),
      'Folder:            ' + folder.getUrl(),
      templateNote,
      hasPhotos
        ? 'Photos question:   found.'
        : 'NEXT: open "Edit the form" and add a File upload question titled "Photos" (see the setup guide).',
      'NEXT: Deploy > New deployment > Web app, and send the web app URL to Tag Writer.',
    ]
      .filter((line) => line)
      .join('\n')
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
  const presentNames = present.map(normHeader_);
  const missing = HEADERS.filter((h) => presentNames.indexOf(normHeader_(h)) < 0);
  if (missing.length) sheet.getRange(1, present.length + 1, 1, missing.length).setValues([missing]);

  const cols = headerMap_(sheet);
  sheet.getRange(1, 1, 1, sheet.getLastColumn()).setFontWeight('bold');
  sheet.setFrozenRows(1);
  // Checkboxes for rows typed by hand. New rows are placed by nextRow_, which ignores this column,
  // so a checkbox ticked and unticked far down the sheet doesn't push new items down to it.
  if (sheet.getMaxRows() > 1) {
    sheet
      .getRange(2, cols[COL.TAGGED] + 1, sheet.getMaxRows() - 1, 1)
      .setDataValidation(SpreadsheetApp.newDataValidation().requireCheckbox().build());
  }
  sheet.setColumnWidth(cols[COL.ITEM] + 1, 220);
  sheet.setColumnWidth(cols[COL.TAG_LINK] + 1, 260);
}

/** What earlier versions of setup() put in the template. */
const OLD_TEMPLATE_TEXT = '{{NAME}} {{WHEN}} {{STORY}} {{PHOTOS}} More photos and videos: {{LINK}}';

/**
 * A template from an earlier version that nobody has reworded is renamed and set aside (never
 * deleted), so setup() makes one with the new look. One that has been edited is kept.
 */
function retireOldTemplate_(props) {
  const id = props.getProperty('TEMPLATE_ID');
  if (!id || props.getProperty('TEMPLATE_VERSION') === LOOK.VERSION) return '';
  try {
    const text = DocumentApp.openById(id).getBody().getText().replace(/\s+/g, ' ').trim();
    if (text !== OLD_TEMPLATE_TEXT) {
      return 'Page template:     kept, because it has been edited. For the new look, delete it and run setup again.';
    }
    DriveApp.getFileById(id).setName('Old item page template (not used any more)');
  } catch (e) {
    return ''; // Deleted: reuseOrCreate_ makes a new one.
  }
  props.deleteProperty('TEMPLATE_ID');
  return 'Page template:     updated to the new look. The old one was renamed, and can be deleted.';
}

/** A phone-shaped card: photo, name, when, story, more photos, and a button for the link. */
function createTemplate_(folder) {
  const doc = DocumentApp.create(CONFIG.TEMPLATE_NAME);
  const body = doc.getBody();
  body.clear();
  body.setPageWidth(LOOK.PAGE_WIDTH).setPageHeight(LOOK.PAGE_HEIGHT);
  body.setMarginTop(LOOK.MARGIN).setMarginBottom(LOOK.MARGIN).setMarginLeft(LOOK.MARGIN).setMarginRight(LOOK.MARGIN);
  try {
    body.setAttributes({ [DocumentApp.Attribute.BACKGROUND_COLOR]: LOOK.PAPER });
  } catch (e) {
    // A white page is fine too.
  }

  // Paragraph.setText() returns nothing (unlike Text.setText()), so it can't be chained.
  const cover = body.getParagraphs()[0];
  cover.setText('{{COVER}}');
  styleParagraph_(cover, 'NORMAL', LOOK.TEXT_FONT, 11, LOOK.SOFT, false);
  styleParagraph_(body.appendParagraph('{{NAME}}'), 'TITLE', LOOK.TITLE_FONT, 27, LOOK.CRANBERRY, true)
    .setLineSpacing(1.05)
    .setSpacingBefore(8)
    .setSpacingAfter(2);
  styleParagraph_(body.appendParagraph('{{WHEN}}'), 'SUBTITLE', LOOK.TEXT_FONT, 12, LOOK.SOFT, false)
    .setSpacingBefore(0)
    .setSpacingAfter(12);
  styleParagraph_(body.appendParagraph('{{STORY}}'), 'NORMAL', LOOK.TEXT_FONT, 13, LOOK.INK, false)
    .setLineSpacing(1.5)
    .setSpacingAfter(12);
  styleParagraph_(body.appendParagraph('{{PHOTOS}}'), 'NORMAL', LOOK.TEXT_FONT, 11, LOOK.SOFT, false);

  const table = body.appendTable([['{{ALBUM}}']]);
  table.setBorderWidth(0);
  const cell = table.getCell(0, 0);
  cell.setBackgroundColor(LOOK.CRANBERRY);
  cell.setPaddingTop(12).setPaddingBottom(12).setPaddingLeft(12).setPaddingRight(12);
  styleParagraph_(cell.getChild(0).asParagraph(), 'NORMAL', LOOK.TEXT_FONT, 13, '#FFFFFF', true).setAlignment(
    DocumentApp.HorizontalAlignment.CENTER
  );
  body.appendParagraph('');
  doc.saveAndClose();
  DriveApp.getFileById(doc.getId()).moveTo(folder);
  return doc;
}

/** The heading goes first: setting it resets the font. Returns the paragraph. */
function styleParagraph_(paragraph, heading, font, size, color, bold) {
  paragraph.setHeading(DocumentApp.ParagraphHeading[heading]);
  paragraph.editAsText().setFontFamily(font).setFontSize(size).setForegroundColor(color).setBold(bold);
  return paragraph;
}

function createForm_(folder, ss) {
  const form = FormApp.create(CONFIG.FORM_TITLE);
  DriveApp.getFileById(form.getId()).moveTo(folder);
  form
    .setDescription(
      'One entry per keepsake. Each one gets its own page with the story and photos, ' +
        'and shows up in Tag Writer ready for a sticker.\n\n' +
        'Just want a sticker to open a link? Fill in the name and the link, and leave the rest blank.'
    )
    .setConfirmationMessage('Saved. It will show up in Tag Writer, ready for a sticker.')
    .setAllowResponseEdits(false);

  form.addTextItem().setTitle(QUESTIONS.name).setHelpText('For example: Cozumel shell, Iceland ornament').setRequired(true);
  form.addTextItem().setTitle(QUESTIONS.when).setHelpText('Whatever you remember: "April 2025", "Summer 1987"');
  form.addParagraphTextItem().setTitle(QUESTIONS.story).setHelpText('Where it came from, who was there, why you kept it.');
  form
    .addTextItem()
    .setTitle(QUESTIONS.link)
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

/**
 * Stores the ids of the form's own questions, so answers still land in the right place after
 * a question is reworded. Questions are recognised by their original titles.
 */
function rememberQuestions_(props, form) {
  const known = formQuestionIds_(props);
  form.getItems().forEach((item) => {
    const title = String(item.getTitle()).trim();
    Object.keys(QUESTIONS).forEach((field) => {
      if (!known[field] && title === QUESTIONS[field]) known[field] = String(item.getId());
    });
  });
  props.setProperty('FORM_ITEMS', JSON.stringify(known));
}

function formQuestionIds_(props) {
  try {
    return JSON.parse(props.getProperty('FORM_ITEMS') || '{}') || {};
  } catch (e) {
    return {};
  }
}

// ---- New items -----------------------------------------------------------------------------

/** Form submit trigger, installed by setup(). */
function onItemSubmitted(e) {
  addItem_(readAnswers_(e.response));
}

/** Keyword fallback, most specific first, so "Link to the story" is a link, not a story. */
const KEYWORDS = [
  ['link', ['link', 'url']],
  ['story', ['story']],
  ['when', ['when']],
  ['name', ['what is it', 'name']],
];

/**
 * Matches answers to the form's own questions by id first, then by keyword, so questions can be
 * reworded in the form. A field is never overwritten once set. A long answer to a question the
 * script doesn't recognise is added to the story, so nothing Mom typed is lost.
 */
function readAnswers_(response) {
  const a = { name: '', when: '', story: '', link: '', photoIds: [] };
  const ids = formQuestionIds_(PropertiesService.getScriptProperties());
  const fieldById = {};
  Object.keys(ids).forEach((field) => {
    fieldById[String(ids[field])] = field;
  });

  const answers = [];
  response.getItemResponses().forEach((r) => {
    const item = r.getItem();
    const value = r.getResponse();
    if (item.getType() === FormApp.ItemType.FILE_UPLOAD) {
      a.photoIds = a.photoIds.concat(value || []);
      return;
    }
    answers.push({
      id: String(item.getId()),
      title: String(item.getTitle()),
      type: item.getType(),
      text: String(value == null ? '' : value).trim(),
      field: null,
    });
  });

  const taken = {};
  answers.forEach((ans) => {
    const field = fieldById[ans.id];
    if (field && !taken[field]) {
      ans.field = field;
      taken[field] = true;
    }
  });
  answers.forEach((ans) => {
    if (ans.field) return;
    const title = ans.title.toLowerCase();
    const match = KEYWORDS.find(([field, words]) => !taken[field] && words.some((w) => title.indexOf(w) >= 0));
    if (match) {
      ans.field = match[0];
      taken[match[0]] = true;
    }
  });

  const extra = [];
  answers.forEach((ans) => {
    if (ans.field) a[ans.field] = ans.text;
    else if (ans.text && ans.type === FormApp.ItemType.PARAGRAPH_TEXT) extra.push(ans.title + ': ' + ans.text);
  });
  if (extra.length) a.story = [a.story].concat(extra).filter((s) => s).join('\n\n');
  if (!a.name) a.name = 'Untitled item';
  return a;
}

/**
 * Story or photos (or nothing but a name): make the item its own page, and the tag opens it.
 * Only a link: the tag opens that link directly, no page.
 * If the page can't be made, Tag link stays blank and Notes says why, so Tag Writer doesn't
 * offer a sticker for a broken item.
 */
function addItem_(a) {
  const row = { item: a.name, when: a.when, link: a.link, page: '', tagLink: '', notes: '' };
  const makePage = a.story || a.photoIds.length || !a.link;
  if (makePage) {
    try {
      row.page = makePage_(a, row);
    } catch (err) {
      addNote_(row, 'Could not make the page: ' + err.message);
      console.error(err.stack || err);
    }
  }
  row.tagLink = makePage ? row.page : a.link;
  if (privatePhotosLink_(a.link)) {
    addNote_(row, "This Google Photos link probably won't open for other people. In Google Photos, use Share > Create link.");
  }
  appendRow_(row);
}

/** A Google Photos address copied from the browser: it opens for its owner, but not for visitors. */
function privatePhotosLink_(link) {
  if (!/^https?:\/\/photos\.google\.com\//i.test(link)) return false;
  return !(/^https?:\/\/[^/]+(\/u\/\d+)?\/share\//i.test(link) && /[?&]key=[^&#]/i.test(link));
}

/** What the button on the page says. */
function linkLabel_(link) {
  if (/^https?:\/\/(photos\.app\.goo\.gl|photos\.google\.com)\//i.test(link)) return 'See more photos and videos';
  if (/^https?:\/\/((www|m)\.)?(youtube\.com|youtu\.be)\//i.test(link)) return 'Watch the video';
  return 'See more';
}

function addNote_(row, note) {
  row.notes = row.notes ? row.notes + ' ' + note : note;
}

function makePage_(a, row) {
  const props = PropertiesService.getScriptProperties();
  const root = DriveApp.getFolderById(props.getProperty('FOLDER_ID'));
  const folder = root.createFolder(a.name);
  const state = { photosMoved: false };
  try {
    const file = DriveApp.getFileById(props.getProperty('TEMPLATE_ID')).makeCopy(a.name, folder);
    const doc = DocumentApp.openById(file.getId());
    const body = doc.getBody();

    const values = {
      '{{NAME}}': a.name,
      '{{WHEN}}': a.when,
      '{{STORY}}': a.story,
      '{{LINK}}': a.link,
      '{{ALBUM}}': a.link ? { text: linkLabel_(a.link), url: a.link } : '',
    };
    [doc.getHeader(), doc.getFooter()].forEach((section) => {
      if (section) fillPlaceholders_(section, values);
    });
    const anchors = fillPlaceholders_(body, Object.assign({ '{{COVER}}': PHOTO_ANCHOR, '{{PHOTOS}}': PHOTO_ANCHOR }, values));
    const cover = anchors['{{COVER}}'];
    const photos = anchors['{{PHOTOS}}'];

    // The first photo goes at {{COVER}}, if the template has one.
    const waiting = a.photoIds.slice();
    if (cover) {
      const container = cover.paragraph.getParent();
      const index = container.getChildIndex(cover.paragraph) + (cover.keep ? 1 : 0);
      if (waiting.length) addPhoto_(container, index, waiting.shift(), folder, row, state);
      if (!cover.keep) removeParagraph_(cover.paragraph);
    }
    if (waiting.length) {
      // No {{PHOTOS}} in the template: put them at the end rather than leave them out.
      const container = photos ? photos.paragraph.getParent() : body;
      let index = photos
        ? container.getChildIndex(photos.paragraph) + (photos.keep ? 1 : 0)
        : Math.max(0, body.getNumChildren() - 1);
      waiting.forEach((id) => {
        if (addPhoto_(container, index, id, folder, row, state)) index++;
      });
    }
    if (photos && !photos.keep) removeParagraph_(photos.paragraph);

    doc.saveAndClose();
    file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.VIEW);
    if (CONFIG.PAGE_LINK === 'web') {
      try {
        return publishToWeb_(file.getId());
      } catch (err) {
        addNote_(row, 'Could not publish to the web, so the tag opens the Doc instead: ' + err.message);
      }
    }
    return 'https://docs.google.com/document/d/' + file.getId() + '/edit?usp=sharing';
  } catch (err) {
    // Don't leave a half-made folder behind, unless photos were already filed in it.
    if (!state.photosMoved) {
      try {
        folder.setTrashed(true);
      } catch (e) {
        // Leave it; the note on the row explains what happened.
      }
    }
    throw err;
  }
}

// ---- Placeholders --------------------------------------------------------------------------

/** Marks where photos go: fillPlaceholders_ returns its paragraph instead of filling it. */
const PHOTO_ANCHOR = {};

/**
 * Fills every occurrence of the placeholders in `values` (e.g. {'{{NAME}}': 'Shell'}) inside a
 * Body, HeaderSection, FooterSection or TableCell.
 *
 * All placeholders are found before any is filled, and filled from the end of the document
 * backwards, so offsets stay valid and text Mom typed that happens to contain "{{LINK}}" is never
 * filled in later. An empty value removes the placeholder, and its paragraph too if nothing
 * meaningful is left on it. {{LINK}} becomes a clickable link, and a { text, url } value becomes
 * linked text. A multi-paragraph story on a line of its own becomes real paragraphs.
 *
 * Returns { [token]: { paragraph, keep } } for each PHOTO_ANCHOR found: its first paragraph, with
 * the placeholder removed. keep is true when other text is left on it.
 */
function fillPlaceholders_(container, values) {
  // One search for any {{WORD}}, in document order. (findText's regular expressions don't fully
  // support groups, so the tokens are told apart here rather than in the pattern.)
  const pattern = '\\{\\{[A-Z]+\\}\\}';
  const found = [];
  for (let r = container.findText(pattern); r; r = container.findText(pattern, r)) {
    const at = placeholderAt_(r);
    if (at.token in values) found.push(at);
  }

  const anchors = {};
  const emptied = [];
  for (let i = found.length - 1; i >= 0; i--) {
    const at = found[i];
    const value = values[at.token];
    if (value === PHOTO_ANCHOR) {
      deletePlaceholder_(at);
      if (anchors[at.token]) emptied.push(anchors[at.token].paragraph); // only the first one gets photos
      anchors[at.token] = { paragraph: at.paragraph, keep: false };
    } else if (!value) {
      deletePlaceholder_(at);
      emptied.push(at.paragraph);
    } else {
      if (value.url) replacePlaceholder_(at, value.text, value.url);
      else replacePlaceholder_(at, String(value), at.token === '{{LINK}}' ? String(value) : '');
    }
  }

  emptied.forEach((p) => {
    if (p.getParent() && !meaningful_(p.getText())) removeParagraph_(p);
  });
  Object.keys(anchors).forEach((token) => {
    anchors[token].keep = meaningful_(anchors[token].paragraph.getText());
  });
  return anchors;
}

function placeholderAt_(range) {
  const element = range.getElement();
  const text = element.asText();
  // findText reports offsets only for a partial match. A placeholder that is a whole Text
  // element (alone on its line, as in the template) gives -1 for both offsets.
  const partial = range.isPartial();
  const start = partial ? range.getStartOffset() : 0;
  const end = partial ? range.getEndOffsetInclusive() : text.getText().length - 1;
  let paragraph = element;
  while (
    paragraph &&
    paragraph.getType() !== DocumentApp.ElementType.PARAGRAPH &&
    paragraph.getType() !== DocumentApp.ElementType.LIST_ITEM
  ) {
    paragraph = paragraph.getParent();
  }
  return { token: text.getText().slice(start, end + 1), text, partial, start, end, paragraph };
}

function replacePlaceholder_(at, value, url) {
  let lines = [value];
  // A story alone on its line: one Doc paragraph per paragraph Mom typed.
  if (
    at.token === '{{STORY}}' &&
    at.paragraph.getType() === DocumentApp.ElementType.PARAGRAPH &&
    String(at.paragraph.getText()).trim() === at.token
  ) {
    lines = value.split(/\r?\n/).filter((l, i) => i === 0 || l.trim() !== '');
  }
  const first = lines[0];
  let start = at.start;
  if (!at.partial) {
    at.text.setText(first);
    start = 0;
  } else {
    // Insert before deleting, so the Text element is never emptied and keeps its style.
    at.text.insertText(at.start, first);
    at.text.deleteText(at.start + first.length, at.end + first.length);
  }
  if (url && first.length) {
    const end = start + first.length - 1;
    // Docs turns links blue and underlined. On a button, keep the template's own colour.
    const color = url === first ? null : at.text.getForegroundColor(start);
    at.text.setLinkUrl(start, end, url);
    if (color) at.text.setForegroundColor(start, end, color).setUnderline(start, end, false);
  }

  if (lines.length > 1) {
    const parent = at.paragraph.getParent();
    let index = parent.getChildIndex(at.paragraph);
    const attributes = at.paragraph.getAttributes();
    lines.slice(1).forEach((line) => {
      parent.insertParagraph(++index, line).setAttributes(attributes);
    });
  }
}

function deletePlaceholder_(at) {
  if (!at.partial) {
    at.text.setText('');
    return;
  }
  let start = at.start;
  const after = at.text.getText().slice(at.end + 1);
  if (!after.trim()) {
    // Placeholder at the end of a line: also drop a separator left dangling before it ("Shell — ").
    const dangling = /[\s,·|—–-]+$/.exec(at.text.getText().slice(0, start));
    if (dangling) start = dangling.index;
  }
  at.text.deleteText(start, at.end);
}

/** Text worth keeping: not blank, not only punctuation, and not a label such as "More photos:". */
function meaningful_(text) {
  const t = String(text || '').replace(/\s+/g, ' ').trim();
  if (!t || /:$/.test(t)) return false;
  return /[\p{L}\p{N}]/u.test(t);
}

/** Removes a paragraph from a Body or a table cell. A container's last paragraph is only emptied. */
function removeParagraph_(paragraph) {
  const parent = paragraph.getParent();
  if (!parent) return;
  if (parent.getChildIndex(paragraph) === parent.getNumChildren() - 1) {
    // A button with no link: remove the whole one-cell table, not just its words.
    if (parent.getType() === DocumentApp.ElementType.TABLE_CELL && parent.getNumChildren() === 1) {
      const table = parent.asTableCell().getParentTable();
      if (table.getNumRows() === 1 && table.getRow(0).getNumCells() === 1) {
        table.removeFromParent();
        return;
      }
    }
    paragraph.clear();
    return;
  }
  try {
    paragraph.removeFromParent();
  } catch (e) {
    paragraph.clear(); // e.g. Docs refuses to remove the paragraph right before a table
  }
}

// ---- Photos --------------------------------------------------------------------------------

/**
 * Puts one uploaded photo on the page and files it in the item's folder. A photo that can't be
 * added never stops the page: it gets a note instead. Returns true if it added an element.
 */
function addPhoto_(container, index, fileId, folder, row, state) {
  let file;
  try {
    file = DriveApp.getFileById(fileId);
  } catch (err) {
    addNote_(row, 'A photo could not be found: ' + err.message);
    return false;
  }
  try {
    file.moveTo(folder);
    state.photosMoved = true;
  } catch (err) {
    // Not ours to move (e.g. another person's upload): it stays in the form's upload folder.
  }
  try {
    let image = null;
    if (canInsertDirectly_(file)) {
      try {
        image = container.insertImage(index, file.getBlob());
      } catch (err) {
        // Too many megapixels, or Docs can't show it: fall through to the preview.
      }
    }
    if (!image) {
      try {
        image = container.insertImage(index, previewBlob_(fileId));
      } catch (err) {
        image = null;
      }
    }
    if (!image) {
      container.insertParagraph(index, 'Photo: ' + file.getName()).setLinkUrl(file.getUrl());
      addNote_(row, 'A photo was linked instead of shown.');
      try {
        file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.VIEW);
      } catch (err) {
        addNote_(row, 'Its sharing could not be changed, so visitors may not be able to open it.');
      }
      return true;
    }
    const w = image.getWidth();
    const h = image.getHeight();
    const scale = Math.min(1, CONFIG.PHOTO_WIDTH / w, CONFIG.PHOTO_HEIGHT / h);
    if (scale < 1) image.setWidth(Math.max(1, Math.round(w * scale))).setHeight(Math.max(1, Math.round(h * scale)));
    image.getParent().asParagraph().setAlignment(DocumentApp.HorizontalAlignment.CENTER).setSpacingAfter(8);
    return true;
  } catch (err) {
    addNote_(row, 'A photo could not be added: ' + err.message);
    return false;
  }
}

function canInsertDirectly_(file) {
  const type = String(file.getMimeType()).toLowerCase();
  return ['image/jpeg', 'image/png', 'image/gif'].indexOf(type) >= 0 && file.getSize() <= CONFIG.MAX_DIRECT_PHOTO_BYTES;
}

/**
 * A 1600-pixel JPEG of any image Drive can preview. Drive makes previews a few seconds after an
 * upload (longer for HEIC), and the form trigger can run sooner, so wait for it a little.
 */
function previewBlob_(fileId) {
  let link = null;
  for (let attempt = 0; attempt < 4 && !link; attempt++) {
    if (attempt) Utilities.sleep(2000);
    link = Drive.Files.get(fileId, { fields: 'thumbnailLink' }).thumbnailLink;
  }
  if (!link) throw new Error('No preview yet');
  const url = link.replace(/=s\d+(?=[-?&#]|$)/, '=s1600');
  return UrlFetchApp.fetch(url, { headers: { Authorization: 'Bearer ' + ScriptApp.getOAuthToken() } }).getBlob();
}

/** Publishes a Doc to the web (and keeps it republishing on edits). Returns the published link. */
function publishToWeb_(fileId) {
  const list = Drive.Revisions.list(fileId, { fields: 'revisions(id)' });
  const revisions = (list && list.revisions) || [];
  if (!revisions.length) throw new Error('Drive has no revision to publish yet.');
  const head = revisions[revisions.length - 1].id;
  const options = { fields: 'published,publishedLink' };
  let res;
  try {
    res = Drive.Revisions.update({ published: true, publishAuto: true, publishedOutsideDomain: true }, fileId, head, options);
  } catch (err) {
    // publishedOutsideDomain is a Workspace setting; try again without it.
    res = Drive.Revisions.update({ published: true, publishAuto: true }, fileId, head, options);
  }
  if (!res || !res.published || !res.publishedLink) throw new Error('Drive did not publish it.');
  return res.publishedLink;
}

// ---- The Items tab -------------------------------------------------------------------------

function itemsSheet_() {
  const id = PropertiesService.getScriptProperties().getProperty('SHEET_ID');
  if (!id) throw new Error('Run setup() first.');
  const sheet = SpreadsheetApp.openById(id).getSheetByName('Items');
  if (!sheet) {
    throw new Error('The Memorabilia index sheet has no tab called "Items". Rename the tab back to Items.');
  }
  return sheet;
}

function normHeader_(h) {
  return String(h).replace(/\s+/g, ' ').trim().toLowerCase();
}

/**
 * Column index by header name. Headers are matched ignoring case and extra spaces, and the
 * standard ones are keyed by their names in COL (so "tag link" is found as COL.TAG_LINK).
 */
function headerMap_(sheet) {
  const lastColumn = sheet.getLastColumn();
  if (lastColumn < 1) return {};
  const headers = sheet.getRange(1, 1, 1, lastColumn).getValues()[0];
  const standard = {};
  HEADERS.forEach((h) => {
    standard[normHeader_(h)] = h;
  });
  const map = {};
  headers.forEach((h, i) => {
    const norm = normHeader_(h);
    if (!norm) return;
    const name = standard[norm] || String(h).trim();
    if (!(name in map)) map[name] = i;
  });
  return map;
}

function newId_() {
  return Utilities.getUuid().slice(0, 8);
}

/** Text a person typed, made safe for a cell: "=..." and friends would otherwise be formulas. */
function cellText_(v) {
  const s = String(v == null ? '' : v);
  return /^[=+\-@]/.test(s) ? "'" + s : s;
}

/**
 * The row after the last one with an Item or a Tag link. getLastRow() isn't used, because a
 * checkbox ticked and unticked further down counts as content and would leave a gap.
 */
function nextRow_(sheet, cols) {
  const last = sheet.getLastRow();
  if (last < 2) return 2;
  const keys = [COL.ITEM, COL.TAG_LINK].filter((name) => name in cols);
  if (!keys.length) return last + 1;
  const rows = sheet.getRange(2, 1, last - 1, sheet.getLastColumn()).getValues();
  for (let i = rows.length - 1; i >= 0; i--) {
    if (keys.some((name) => String(rows[i][cols[name]]).trim() !== '')) return i + 3;
  }
  return 2;
}

function appendRow_(row) {
  const lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    const sheet = itemsSheet_();
    const cols = headerMap_(sheet);
    const width = sheet.getLastColumn();
    const values = new Array(width).fill('');
    const put = (name, v) => {
      if (name in cols) values[cols[name]] = v;
    };
    put(COL.ITEM, cellText_(row.item));
    // A leading apostrophe keeps "April 2025" or "5/3" as typed instead of turning it into a date.
    put(COL.WHEN, row.when ? "'" + row.when : '');
    put(COL.TAG_LINK, cellText_(row.tagLink));
    put(COL.PAGE, cellText_(row.page));
    put(COL.LINK, cellText_(row.link));
    put(COL.TAGGED, false);
    put(COL.ADDED, new Date());
    put(COL.NOTES, cellText_(row.notes));
    put(COL.ID, newId_());
    const r = nextRow_(sheet, cols);
    if (r > sheet.getMaxRows()) sheet.insertRowsAfter(sheet.getMaxRows(), r - sheet.getMaxRows());
    sheet.getRange(r, 1, 1, width).setValues([values]);
    if (COL.TAGGED in cols) sheet.getRange(r, cols[COL.TAGGED] + 1).insertCheckboxes();
  } finally {
    lock.releaseLock();
  }
}

function isTicked_(v) {
  return v === true || /^(true|yes|y|x|✓|✔)$/i.test(String(v).trim());
}

/** "www.etsy.com/x" or "youtu.be/abc" typed without https:// becomes a link Tag Writer can write. */
function withScheme_(link) {
  if (!link || /^https?:\/\//i.test(link)) return link;
  if (/\s/.test(link)) return link;
  return /^[a-z0-9-]+(\.[a-z0-9-]+)*\.[a-z]{2,}(:\d+)?([/?#]|$)/i.test(link) ? 'https://' + link : link;
}

/** A date typed into When: the month and year, plus the day if one was given. */
function formatWhen_(when) {
  if (!(when instanceof Date)) return String(when).trim();
  const tz = Session.getScriptTimeZone();
  return Utilities.formatDate(when, tz, when.getDate() === 1 ? 'MMM yyyy' : 'd MMM yyyy');
}

/**
 * Every row with a tag link. Rows typed into the sheet by hand get an ID here, and so does a row
 * copied from another one (which copies its ID too), so each item has its own.
 */
function readItems_() {
  const lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    const sheet = itemsSheet_();
    const cols = headerMap_(sheet);
    const last = sheet.getLastRow();
    if (last < 2) return [];
    const rows = sheet.getRange(2, 1, last - 1, sheet.getLastColumn()).getValues();
    const get = (r, name) => (name in cols ? r[cols[name]] : '');
    const hasIds = COL.ID in cols;
    const idColumn = rows.map((r) => [get(r, COL.ID)]);
    let idsChanged = false;
    const seen = {};
    const items = [];
    rows.forEach((r, i) => {
      const link = withScheme_(String(get(r, COL.TAG_LINK)).trim());
      let id = String(get(r, COL.ID)).trim();
      if (link && hasIds && (!id || seen[id])) {
        id = newId_();
        idColumn[i][0] = id;
        idsChanged = true;
      }
      if (id) seen[id] = true;
      if (!link) return;
      items.push({
        id: id,
        name: String(get(r, COL.ITEM)).trim(),
        when: formatWhen_(get(r, COL.WHEN)),
        link: link,
        tagged: isTicked_(get(r, COL.TAGGED)),
      });
    });
    if (idsChanged) sheet.getRange(2, cols[COL.ID] + 1, rows.length, 1).setValues(idColumn);
    return items;
  } finally {
    lock.releaseLock();
  }
}

/**
 * Ticks Tagged for the item with this ID, and sets Tagged on the first time. If several rows
 * still share the ID (copied rows Tag Writer hasn't read yet), the one with this link wins.
 */
function markTagged_(id, link) {
  const lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    const sheet = itemsSheet_();
    const cols = headerMap_(sheet);
    if (!(COL.ID in cols) || sheet.getLastRow() < 2) return false;
    const rows = sheet.getRange(2, 1, sheet.getLastRow() - 1, sheet.getLastColumn()).getValues();
    const linkOf = (r) => (COL.TAG_LINK in cols ? withScheme_(String(r[cols[COL.TAG_LINK]]).trim()) : '');
    const matches = [];
    rows.forEach((r, i) => {
      if (String(r[cols[COL.ID]]).trim() === id) matches.push(i);
    });
    if (!matches.length) return false;
    const wanted = String(link || '').trim();
    let i = wanted ? matches.find((m) => linkOf(rows[m]) === wanted) : undefined;
    if (i === undefined) i = matches.find((m) => linkOf(rows[m]) !== '');
    if (i === undefined) i = matches[0];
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
// Both handlers always answer JSON, so Tag Writer can show the actual problem.

function doGet() {
  try {
    return json_({ ok: true, items: readItems_(), formUrl: formUrl_() });
  } catch (err) {
    console.error(err.stack || err);
    return json_({ ok: false, error: errorText_(err) });
  }
}

function doPost(e) {
  try {
    let req = null;
    try {
      req = JSON.parse(e.postData.contents);
    } catch (err) {
      return json_({ ok: false, error: 'Bad request' });
    }
    if (!req || typeof req !== 'object') return json_({ ok: false, error: 'Bad request' });
    if (req.action === 'markTagged' && req.id) {
      return json_({ ok: markTagged_(String(req.id), req.link ? String(req.link) : '') });
    }
    return json_({ ok: false, error: 'Unknown action' });
  } catch (err) {
    console.error(err.stack || err);
    return json_({ ok: false, error: errorText_(err) });
  }
}

/** The form's link, cached: opening the form on every request makes Tag Writer wait. */
function formUrl_() {
  const props = PropertiesService.getScriptProperties();
  const cached = props.getProperty('FORM_URL');
  if (cached) return cached;
  try {
    const url = FormApp.openById(props.getProperty('FORM_ID')).getPublishedUrl();
    props.setProperty('FORM_URL', url);
    return url;
  } catch (e) {
    return ''; // No form yet; Tag Writer just hides its "Add an item" button.
  }
}

function errorText_(err) {
  return String((err && err.message) || err || 'Something went wrong');
}

function json_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}
