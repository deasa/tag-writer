// Checks Code.gs's form, sheet and web-app logic against fake Google services. Run: node apps-script/test.js
// (Page building with Docs/Drive is stubbed out; that part is checked by hand, see docs/memorabilia-setup.md.)
const fs = require('fs'), vm = require('vm'), assert = require('assert');
const src = fs.readFileSync(require('path').join(__dirname, 'Code.gs'), 'utf8');

// Fake sheet: a 2D array with 1-based ranges.
function makeSheet(headers) {
  const data = [headers.slice()];
  const sheet = {
    data,
    getLastRow: () => { let n = data.length; while (n > 0 && data[n-1].every(v => v === '' || v == null)) n--; return n; },
    getLastColumn: () => Math.max(...data.map(r => r.length)),
    getRange: (r, c, nr = 1, nc = 1) => ({
      getValues: () => Array.from({length: nr}, (_, i) => Array.from({length: nc}, (_, j) => (data[r-1+i] || [])[c-1+j] ?? '')),
      getValue: () => (data[r-1] || [])[c-1] ?? '',
      setValue: (v) => { while (data.length < r) data.push([]); data[r-1][c-1] = v; },
      setValues: (vals) => vals.forEach((row, i) => row.forEach((v, j) => { while (data.length < r + i) data.push([]); data[r-1+i][c-1+j] = v; })),
      insertCheckboxes: () => {},
    }),
    getMaxRows: () => 1000,
    insertRowsAfter: () => {},
  };
  return sheet;
}
const headers = ['Item','When','Tag link','Page','Link added','Tagged','Tagged on','Added','Notes','ID'];
const sheet = makeSheet(headers);
let uuid = 0;
const ctx = {
  console: { log: console.log, error() {} }, JSON, Math, Date, String, Array, Object, RegExp,
  PropertiesService: { getScriptProperties: () => ({ getProperty: k => ({SHEET_ID:'s', FOLDER_ID:'f', TEMPLATE_ID:'t', FORM_ID:'form'})[k], setProperty() {} }) },
  SpreadsheetApp: { openById: () => ({ getSheetByName: () => sheet }) },
  LockService: { getScriptLock: () => ({ waitLock(){}, releaseLock(){} }) },
  Utilities: { getUuid: () => ('id' + (++uuid)).padEnd(8, '_') + '-yyyy', formatDate: () => 'Apr 2025' },
  Session: { getScriptTimeZone: () => 'America/Denver' },
  FormApp: { ItemType: { FILE_UPLOAD: 'FILE_UPLOAD', TEXT: 'TEXT', PARAGRAPH_TEXT: 'PARAGRAPH_TEXT' }, openById: () => ({ getPublishedUrl: () => 'https://docs.google.com/forms/d/e/x/viewform' }) },
  ContentService: { MimeType: { JSON: 'json' }, createTextOutput: (t) => ({ text: t, setMimeType() { return this; } }) },
  DriveApp: {}, DocumentApp: {}, Logger: { log(){} },
};
vm.createContext(ctx);
vm.runInContext(src, ctx);

const resp = (pairs) => ({ getItemResponses: () => pairs.map(([title, value, type], i) => ({ getItem: () => ({ getId: () => 100 + i, getTitle: () => title, getType: () => type || 'TEXT' }), getResponse: () => value })) });

// 1. Dad's link-only entry: no page, tag link is the URL.
let pageCalls = 0;
ctx.makePage_ = () => { pageCalls++; return 'https://docs.google.com/document/d/DOC/edit?usp=sharing'; };
vm.runInContext('makePage_ = this.makePage_', ctx);
ctx.onItemSubmitted({ response: resp([['What is it?', 'Concert video'], ['When is it from?', ''], ['The story', ''], ['Link', 'https://youtu.be/abc']]) });
assert.strictEqual(pageCalls, 0);
assert.strictEqual(sheet.data[1][2], 'https://youtu.be/abc');
assert.strictEqual(sheet.data[1][3], '');
assert.strictEqual(sheet.data[1][9], 'id1_____');

// 2. Mom's entry with a story and photos: page made, tag link is the page, album link kept.
ctx.onItemSubmitted({ response: resp([['What is it?', ' Cozumel shell '], ['When is it from?', 'April 2025'], ['The story', 'Found on the beach'], ['Link', 'https://photos.app.goo.gl/x'], ['Photos', ['p1','p2'], 'FILE_UPLOAD']]) });
assert.strictEqual(pageCalls, 1);
assert.strictEqual(sheet.data[2][0], 'Cozumel shell');
assert.strictEqual(sheet.data[2][2], 'https://docs.google.com/document/d/DOC/edit?usp=sharing');
assert.strictEqual(sheet.data[2][4], 'https://photos.app.goo.gl/x');

// 3. Name only: still gets a page to fill in later.
ctx.onItemSubmitted({ response: resp([['What is it?', 'Ornament']]) });
assert.strictEqual(pageCalls, 2);

// 4. Page creation fails: row still added, with a note, no tag link.
vm.runInContext('makePage_ = () => { throw new Error("boom") }', ctx);
ctx.onItemSubmitted({ response: resp([['What is it?', 'Broken'], ['The story', 'x']]) });
assert.match(sheet.data[4][8], /boom/);
assert.strictEqual(sheet.data[4][2], '');

// 4b. Page creation fails on an entry that also has a link: Tag link still stays blank, so Tag
// Writer doesn't offer a sticker that would skip the story (setup guide: "a note and no tag link").
ctx.onItemSubmitted({ response: resp([['What is it?', 'Broken too'], ['The story', 'x'], ['Link', 'https://photos.app.goo.gl/y']]) });
assert.match(sheet.data[5][8], /boom/);
assert.strictEqual(sheet.data[5][2], '');
assert.strictEqual(sheet.data[5][4], 'https://photos.app.goo.gl/y');

// 5. A row typed by hand (no ID, ticked as "yes") and readItems_ / doGet.
sheet.data.push(['Hand typed', new Date(2020, 0, 1), 'https://example.com', '', '', 'yes', '', '', '', '']);
const out = JSON.parse(ctx.doGet().text);
assert.strictEqual(out.ok, true);
assert.strictEqual(out.items.length, 4); // "Broken" and "Broken too" have no tag link
const hand = out.items.find(i => i.name === 'Hand typed');
assert.ok(hand.id && hand.tagged && hand.when === 'Apr 2025');
assert.strictEqual(sheet.data[6][9], hand.id); // ID written back
assert.strictEqual(out.formUrl, 'https://docs.google.com/forms/d/e/x/viewform');

// 6. doPost marks tagged once, keeps the first date.
let r = JSON.parse(ctx.doPost({ postData: { contents: JSON.stringify({ action: 'markTagged', id: 'id1_____' }) } }).text);
assert.strictEqual(r.ok, true);
assert.strictEqual(sheet.data[1][5], true);
const first = sheet.data[1][6];
assert.ok(first instanceof Date);
ctx.doPost({ postData: { contents: JSON.stringify({ action: 'markTagged', id: 'id1_____' }) } });
assert.strictEqual(sheet.data[1][6], first);
r = JSON.parse(ctx.doPost({ postData: { contents: JSON.stringify({ action: 'markTagged', id: 'nope' }) } }).text);
assert.strictEqual(r.ok, false);
r = JSON.parse(ctx.doPost({ postData: { contents: 'not json' } }).text);
assert.strictEqual(r.ok, false);
assert.strictEqual(ctx.isTicked_('✓'), true);
assert.strictEqual(ctx.isTicked_(false), false);
console.log('all apps-script checks passed');
