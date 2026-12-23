// QA edge-case checks for Code.gs against fake Google services. Run: node apps-script/qa-test.js
// Each check runs in a fresh copy of the script. Failing checks are real findings, kept on purpose.
const fs = require('fs'), vm = require('vm'), assert = require('assert'), path = require('path');
const src = fs.readFileSync(path.join(__dirname, 'Code.gs'), 'utf8');

// ---- Fakes ---------------------------------------------------------------------------------

function makeSheet(rows) {
  const data = rows.map((r) => r.slice());
  const sheet = {
    data,
    getLastRow: () => { let n = data.length; while (n > 0 && data[n - 1].every((v) => v === '' || v == null)) n--; return n; },
    getLastColumn: () => Math.max(0, ...data.map((r) => r.length)),
    getRange: (r, c, nr = 1, nc = 1) => ({
      getValues: () => Array.from({ length: nr }, (_, i) => Array.from({ length: nc }, (_, j) => (data[r - 1 + i] || [])[c - 1 + j] ?? '')),
      getValue: () => (data[r - 1] || [])[c - 1] ?? '',
      setValue: (v) => { while (data.length < r) data.push([]); data[r - 1][c - 1] = v; },
      setValues: (vals) => {
        sheet.writes++;
        vals.forEach((row, i) => row.forEach((v, j) => { while (data.length < r + i) data.push([]); data[r - 1 + i][c - 1 + j] = v; }));
      },
      insertCheckboxes: () => {},
    }),
    getMaxRows: () => 1000,
    insertRowsAfter: () => {},
    writes: 0,
  };
  return sheet;
}

const HEADERS = ['Item', 'When', 'Tag link', 'Page', 'Link added', 'Tagged', 'Tagged on', 'Added', 'Notes', 'ID'];

function load({ sheet = makeSheet([HEADERS]), props = { SHEET_ID: 's', FOLDER_ID: 'f', TEMPLATE_ID: 't', FORM_ID: 'form' }, sheetName = 'Items' } = {}) {
  let uuid = 0;
  const ctx = {
    console: { log() {}, error() {} }, JSON, Math, Date, String, Array, Object, RegExp, Error,
    PropertiesService: { getScriptProperties: () => ({ getProperty: (k) => props[k] ?? null, setProperty: (k, v) => { props[k] = v; } }) },
    SpreadsheetApp: { openById: () => ({ getSheetByName: (n) => (n === sheetName ? sheet : null) }) },
    LockService: { getScriptLock: () => ({ waitLock() {}, releaseLock() {} }) },
    Utilities: { getUuid: () => ('id' + ++uuid).padEnd(8, '_') + '-yyyy', formatDate: (d) => 'FMT:' + d.getFullYear() + '-' + (d.getMonth() + 1) },
    Session: { getScriptTimeZone: () => 'America/Denver' },
    FormApp: {
      ItemType: { FILE_UPLOAD: 'FILE_UPLOAD', TEXT: 'TEXT', PARAGRAPH_TEXT: 'PARAGRAPH_TEXT' },
      openById: (id) => { if (!id) throw new Error('No item with the given ID'); return { getPublishedUrl: () => 'https://docs.google.com/forms/d/e/x/viewform' }; },
    },
    ContentService: { MimeType: { JSON: 'json' }, createTextOutput: (t) => ({ text: t, setMimeType() { return this; } }) },
    DriveApp: {}, Logger: { log() {} },
    DocumentApp: { ElementType: { PARAGRAPH: 'PARAGRAPH', LIST_ITEM: 'LIST_ITEM', TEXT: 'TEXT', TABLE_CELL: 'TABLE_CELL', BODY: 'BODY' } },
  };
  vm.createContext(ctx);
  vm.runInContext(src, ctx);
  ctx.sheet = sheet;
  ctx.pages = [];
  vm.runInContext('makePage_ = (a, row) => { this.pages.push(a); return "https://docs.google.com/document/d/DOC" + this.pages.length + "/edit?usp=sharing"; }', ctx);
  return ctx;
}

const resp = (pairs) => ({
  getItemResponses: () => pairs.map(([title, value, type, id]) => ({
    getItem: () => ({ getId: () => id ?? title, getTitle: () => title, getType: () => type || 'TEXT' }),
    getResponse: () => value,
  })),
});
const post = (ctx, contents) => JSON.parse(ctx.doPost(contents === undefined ? {} : { postData: { contents } }).text);

// Fake Docs body: an ordered list of paragraphs, each holding one Text element.
// Mirrors the real API's rules (developers.google.com/apps-script/reference/document):
// - findText(pattern[, from]) returns the next match after `from`, as a RangeElement.
// - RangeElement.getStartOffset/getEndOffsetInclusive are -1 unless isPartial() is true, and a
//   match covering a whole Text element is not partial (the blocker found in review-script #1).
// - getChildIndex throws for an element that isn't a direct child; removing a container's last
//   paragraph throws; a removed element has no parent.
function makeBody(texts, { nestedIndex = -1, buttonIndex = -1 } = {}) {
  const body = { type: 'BODY', children: [], getType: () => 'BODY' };
  const container = (c) => Object.assign(c, {
    getChildIndex: (el) => { const i = c.children.indexOf(el); if (i < 0) throw new Error('Element does not contain the specified child element.'); return i; },
    getNumChildren: () => c.children.length,
    insertParagraph: (i, t) => { const p = mkPara(t, c); c.children.splice(i, 0, p); return p; },
    insertImage: (i, blob) => {
      const p = mkPara('', c);
      const image = {
        w: blob.w, h: blob.h, id: blob.id, getWidth: () => image.w, getHeight: () => image.h,
        setWidth: (v) => { image.w = v; return image; }, setHeight: (v) => { image.h = v; return image; },
        getParent: () => p,
      };
      Object.assign(p, { image, asParagraph: () => p, setAlignment: () => p, setSpacingAfter: () => p });
      c.children.splice(i, 0, p);
      return image;
    },
  });
  const mkPara = (t, parent) => {
    const p = { type: 'PARAGRAPH', parent, attrs: { heading: 'NORMAL' } };
    const text = {
      type: 'TEXT', s: t, links: [],
      getType: () => 'TEXT', getParent: () => p, asText: () => text,
      getText: () => text.s,
      setText: (v) => { text.s = v; text.links = []; return text; },
      deleteText: (a, b) => {
        if (a < 0 || b < a || b >= text.s.length) throw new Error('Invalid offsets ' + a + '..' + b);
        text.s = text.s.slice(0, a) + text.s.slice(b + 1); return text;
      },
      insertText: (a, v) => {
        if (a < 0 || a > text.s.length) throw new Error('Invalid offset ' + a);
        text.s = text.s.slice(0, a) + v + text.s.slice(a); return text;
      },
      setLinkUrl: (a, b, url) => { text.links.push([a, b, url]); text.color = 'BLUE'; text.underline = true; return text; },
      color: 'TEMPLATE', underline: false,
      getForegroundColor: () => text.color,
      setForegroundColor: (a, b, v) => { text.color = v; return text; },
      setUnderline: (a, b, v) => { text.underline = v; return text; },
    };
    Object.assign(p, {
      text, getType: () => 'PARAGRAPH', getParent: () => p.parent, getText: () => text.s,
      getAttributes: () => Object.assign({}, p.attrs), setAttributes: (a) => { p.attrs = Object.assign({}, a); return p; },
      clear: () => { text.s = ''; return p; },
      removeFromParent: () => {
        const sib = p.parent.children;
        if (sib.indexOf(p) === sib.length - 1) throw new Error("Can't remove the last paragraph in a document section.");
        sib.splice(sib.indexOf(p), 1);
        p.parent = null;
      },
    });
    return p;
  };
  container(body);
  texts.forEach((t, i) => {
    if (i === buttonIndex) {
      // The template's button: a table with one cell holding just this paragraph.
      const table = {
        type: 'TABLE', parent: body, children: [], getType: () => 'TABLE', getParent: () => body,
        getNumRows: () => 1, getRow: () => ({ getNumCells: () => 1 }),
        removeFromParent: () => { body.children.splice(body.children.indexOf(table), 1); },
      };
      const cell = container({ type: 'TABLE_CELL', parent: table, children: [], getType: () => 'TABLE_CELL', getParent: () => table, asTableCell: () => cell, getParentTable: () => table });
      cell.children.push(mkPara(t, cell));
      table.children.push(cell);
      body.children.push(table);
    } else if (i === nestedIndex) {
      // A table holding one cell holding this paragraph and an empty one after it.
      const table = { type: 'TABLE', parent: body, children: [], getType: () => 'TABLE', getParent: () => body };
      const cell = container({ type: 'TABLE_CELL', parent: table, children: [], getType: () => 'TABLE_CELL', getParent: () => table });
      cell.children.push(mkPara(t, cell), mkPara('', cell));
      table.children.push(cell);
      body.children.push(table);
    } else body.children.push(mkPara(t, body));
  });
  const allParas = () => body.children.flatMap((c) => (c.type === 'TABLE' ? c.children[0].children : [c]));
  Object.assign(body, {
    findText: (pattern, from) => {
      const paras = allParas();
      let pi = 0, pos = 0;
      if (from) { pi = paras.indexOf(from._para); pos = from._end + 1; }
      for (; pi < paras.length; pi++, pos = 0) {
        const p = paras[pi];
        const re = new RegExp(pattern, 'g');
        re.lastIndex = pos;
        const m = re.exec(p.text.s);
        if (m) {
          const end = m.index + m[0].length - 1;
          const partial = !(m.index === 0 && m[0].length === p.text.s.length);
          return {
            _para: p, _end: end,
            getElement: () => p.text, isPartial: () => partial,
            getStartOffset: () => (partial ? m.index : -1), getEndOffsetInclusive: () => (partial ? end : -1),
          };
        }
      }
      return null;
    },
    texts: () => allParas().map((p) => p.text.s),
    paras: allParas,
  });
  return body;
}

// ---- Runner --------------------------------------------------------------------------------

const results = [];
function check(name, fn) {
  try { fn(); results.push([name, null]); } catch (e) { results.push([name, e]); }
}

// ---- readAnswers_ --------------------------------------------------------------------------

check('readAnswers_: null file upload (no photos) gives no photo ids', () => {
  const ctx = load();
  const a = ctx.readAnswers_(resp([['What is it?', 'Shell'], ['Photos', null, 'FILE_UPLOAD']]));
  assert.deepStrictEqual(Array.from(a.photoIds), []);
});

check('readAnswers_: two upload questions are combined', () => {
  const ctx = load();
  const a = ctx.readAnswers_(resp([['Photos', ['p1'], 'FILE_UPLOAD'], ['More photos', ['p2', 'p3'], 'FILE_UPLOAD']]));
  assert.deepStrictEqual(Array.from(a.photoIds), ['p1', 'p2', 'p3']);
});

check('readAnswers_: empty / whitespace name becomes "Untitled item"', () => {
  const ctx = load();
  assert.strictEqual(ctx.readAnswers_(resp([['What is it?', '   ']])).name, 'Untitled item');
  assert.strictEqual(ctx.readAnswers_(resp([])).name, 'Untitled item');
  assert.strictEqual(ctx.readAnswers_(resp([['What is it?', null]])).name, 'Untitled item');
});

check('readAnswers_: reworded questions still match by keyword (case-insensitive)', () => {
  const ctx = load();
  const a = ctx.readAnswers_(resp([['Item NAME', 'Coin'], ['WHEN did you get it', '1987'], ['Tell the STORY', 'Grandpa'], ['A LINK (optional)', ' https://a.test ']]));
  assert.strictEqual(a.name, 'Coin'); assert.strictEqual(a.when, '1987'); assert.strictEqual(a.story, 'Grandpa'); assert.strictEqual(a.link, 'https://a.test');
});

check('readAnswers_: "The story behind its name" goes to story, not name', () => {
  // "name" is checked before "story", so a story question mentioning "name" overwrites the name.
  const ctx = load();
  const a = ctx.readAnswers_(resp([['What is it?', 'Coin'], ['The story behind its name', 'Grandpa called it Lucky']]));
  assert.strictEqual(a.name, 'Coin');
  assert.strictEqual(a.story, 'Grandpa called it Lucky');
});

check('readAnswers_: "Link to the story" goes to link, not story', () => {
  // "story" is checked before "link".
  const ctx = load();
  const a = ctx.readAnswers_(resp([['What is it?', 'Coin'], ['Link to a news story or video', 'https://a.test/news']]));
  assert.strictEqual(a.link, 'https://a.test/news');
  assert.strictEqual(a.story, '');
});

check('readAnswers_: an unrecognised question is silently dropped (documents current behaviour)', () => {
  const ctx = load();
  const a = ctx.readAnswers_(resp([['What is it?', 'Coin'], ['Where did it come from?', 'A market in Oaxaca']]));
  assert.strictEqual(JSON.stringify([a.when, a.story, a.link]), JSON.stringify(['', '', '']));
});

check('readAnswers_: checkbox (array) answers become text', () => {
  const ctx = load();
  const a = ctx.readAnswers_(resp([['What is it?', ['Shell', 'Rock'], 'CHECKBOX']]));
  assert.strictEqual(a.name, 'Shell,Rock');
});

// ---- addItem_ routing ----------------------------------------------------------------------

check('addItem_: link only -> no page, tag link is the link', () => {
  const ctx = load();
  ctx.addItem_({ name: 'Video', when: '', story: '', link: 'https://youtu.be/x', photoIds: [] });
  assert.strictEqual(ctx.pages.length, 0);
  assert.strictEqual(ctx.sheet.data[1][2], 'https://youtu.be/x');
});

check('addItem_: link + photos -> page, link kept in Link added', () => {
  const ctx = load();
  ctx.addItem_({ name: 'Trip', when: '', story: '', link: 'https://a.test', photoIds: ['p'] });
  assert.strictEqual(ctx.pages.length, 1);
  assert.match(ctx.sheet.data[1][2], /DOC1/);
  assert.strictEqual(ctx.sheet.data[1][4], 'https://a.test');
});

check('addItem_: page fails but a link was given -> Tag link stays blank, with a note', () => {
  // Changed by the fixer: the setup guide promises "a note and no tag link" when the page fails,
  // so Tag Writer doesn't offer a sticker that skips the story. The link is kept in Link added.
  const ctx = load();
  vm.runInContext('makePage_ = () => { throw new Error("quota") }', ctx);
  ctx.addItem_({ name: 'Trip', when: '', story: 'x', link: 'https://a.test', photoIds: [] });
  assert.strictEqual(ctx.sheet.data[1][2], '');
  assert.strictEqual(ctx.sheet.data[1][4], 'https://a.test');
  assert.match(ctx.sheet.data[1][8], /quota/);
  assert.strictEqual(JSON.parse(ctx.doGet().text).items.length, 0);
});

check('addItem_: new rows get unticked Tagged, an Added date and an 8-char ID', () => {
  const ctx = load();
  ctx.addItem_({ name: 'A', when: '', story: '', link: 'https://a.test', photoIds: [] });
  const r = ctx.sheet.data[1];
  assert.strictEqual(r[5], false);
  assert.ok(r[7] instanceof Date);
  assert.strictEqual(r[9].length, 8);
});

check('addItem_: a name starting with "=" is not stored as a formula', () => {
  // appendRow interprets strings like typed input: "=..." becomes a formula in Mom's sheet.
  // The fake can't evaluate formulas, so this checks that the script escapes such values.
  const ctx = load();
  ctx.addItem_({ name: '=HYPERLINK("https://evil.test","click")', when: '', story: '', link: 'https://a.test', photoIds: [] });
  assert.ok(!String(ctx.sheet.data[1][0]).startsWith('='), 'stored as ' + ctx.sheet.data[1][0]);
});

// ---- headerMap_ / appendRow_ with odd columns ----------------------------------------------

check('headerMap_: reordered, extra, padded and duplicate headers', () => {
  const ctx = load({ sheet: makeSheet([['Notes', ' ID ', 'Extra', 'Tag link', 'Item', 'Tag link', '']]) });
  const m = ctx.headerMap_(ctx.sheet);
  assert.strictEqual(m['ID'], 1);
  assert.strictEqual(m['Tag link'], 3); // first wins
  assert.strictEqual(m['Item'], 4);
  assert.ok(!('' in m));
});

check('headerMap_: empty sheet gives an empty map', () => {
  const ctx = load({ sheet: makeSheet([[]]) });
  assert.deepStrictEqual(Object.keys(ctx.headerMap_(ctx.sheet)), []);
});

check('appendRow_: reordered columns land under the right headers, extra columns stay blank', () => {
  const ctx = load({ sheet: makeSheet([['ID', 'Extra', 'Tag link', 'Item', 'Tagged', 'When']]) });
  ctx.addItem_({ name: 'Coin', when: '1987', story: '', link: 'https://a.test', photoIds: [] });
  const r = ctx.sheet.data[1];
  assert.strictEqual(r[0], 'id1_____'); assert.strictEqual(r[1], ''); assert.strictEqual(r[2], 'https://a.test');
  // When is written with Sheets' invisible "keep as text" apostrophe, so 1987 stays text.
  assert.strictEqual(r[3], 'Coin'); assert.strictEqual(r[4], false); assert.strictEqual(r[5], "'1987");
});

check('appendRow_: lower-case header "tag link" is still recognised', () => {
  // Someone retyping a header in lower case makes every item vanish from Tag Writer.
  const ctx = load({ sheet: makeSheet([['Item', 'tag link', 'ID']]) });
  ctx.addItem_({ name: 'Coin', when: '', story: '', link: 'https://a.test', photoIds: [] });
  assert.strictEqual(JSON.parse(ctx.doGet().text).items.length, 1);
});

check('appendRow_ + readItems_: missing ID column -> items have no id (cannot be ticked off)', () => {
  const ctx = load({ sheet: makeSheet([['Item', 'Tag link', 'Tagged']]) });
  ctx.addItem_({ name: 'Coin', when: '', story: '', link: 'https://a.test', photoIds: [] });
  const items = JSON.parse(ctx.doGet().text).items;
  assert.strictEqual(items.length, 1);
  assert.strictEqual(items[0].id, '');
  assert.strictEqual(post(ctx, JSON.stringify({ action: 'markTagged', id: 'x' })).ok, false);
});

// ---- readItems_ ----------------------------------------------------------------------------

check('readItems_: blank rows in the middle are skipped, rows after them still read', () => {
  const s = makeSheet([HEADERS,
    ['A', '', 'https://a.test', '', '', false, '', '', '', 'aaaa1111'],
    ['', '', '', '', '', '', '', '', '', ''],
    ['', '', '   ', '', '', '', '', '', '', ''],
    ['B', '', 'https://b.test', '', '', '', '', '', '', 'bbbb2222']]);
  const ctx = load({ sheet: s });
  assert.deepStrictEqual(JSON.parse(ctx.doGet().text).items.map((i) => i.id), ['aaaa1111', 'bbbb2222']);
});

check('readItems_: Date, number and text in When', () => {
  const s = makeSheet([HEADERS,
    ['A', new Date(2025, 3, 1), 'https://a.test', '', '', '', '', '', '', 'a'],
    ['B', 1987, 'https://b.test', '', '', '', '', '', '', 'b'],
    ['C', ' Summer 1987 ', 'https://c.test', '', '', '', '', '', '', 'c']]);
  const ctx = load({ sheet: s });
  const items = JSON.parse(ctx.doGet().text).items;
  assert.deepStrictEqual(items.map((i) => i.when), ['FMT:2025-4', '1987', 'Summer 1987']);
});

check('readItems_: Tagged values: TRUE/"x"/"✔"/"Yes" ticked; FALSE/"no"/""/0 not', () => {
  const vals = [true, 'x', '✔', 'Yes', ' TRUE ', false, 'no', '', 0, 'FALSE'];
  const s = makeSheet([HEADERS, ...vals.map((v, i) => ['n' + i, '', 'https://a.test/' + i, '', '', v, '', '', '', 'id' + i])]);
  const ctx = load({ sheet: s });
  const t = JSON.parse(ctx.doGet().text).items.map((i) => i.tagged);
  assert.deepStrictEqual(t, [true, true, true, true, true, false, false, false, false, false]);
});

check('readItems_: manual rows get unique IDs written back', () => {
  const s = makeSheet([HEADERS, ['A', '', 'https://a.test', '', '', '', '', '', '', ''], ['B', '', 'https://b.test', '', '', '', '', '', '', '']]);
  const ctx = load({ sheet: s });
  const ids = JSON.parse(ctx.doGet().text).items.map((i) => i.id);
  assert.notStrictEqual(ids[0], ids[1]);
  assert.strictEqual(s.data[1][9], ids[0]); assert.strictEqual(s.data[2][9], ids[1]);
  // Second read doesn't change them.
  assert.deepStrictEqual(JSON.parse(ctx.doGet().text).items.map((i) => i.id), ids);
});

check('readItems_: a row copied by hand (duplicate ID) still gets its own ID', () => {
  // Copying a row down in Sheets copies its ID. Tag Writer then ticks off the wrong row.
  const s = makeSheet([HEADERS,
    ['Shell', '', 'https://a.test', '', '', false, '', '', '', 'dup12345'],
    ['Rock', '', 'https://b.test', '', '', false, '', '', '', 'dup12345']]);
  const ctx = load({ sheet: s });
  const ids = JSON.parse(ctx.doGet().text).items.map((i) => i.id);
  assert.notStrictEqual(ids[0], ids[1], 'both items have id ' + ids[0]);
});

check('markTagged_: duplicate ID ticks the row Tag Writer meant (consequence of the above)', () => {
  // Changed by the fixer: Tag Writer always reads the list (doGet) before it can tap an item, and
  // that read gives the copied row its own ID. Tag Writer then sends Rock's new ID and link.
  const s = makeSheet([HEADERS,
    ['Shell', '', 'https://a.test', '', '', false, '', '', '', 'dup12345'],
    ['Rock', '', 'https://b.test', '', '', false, '', '', '', 'dup12345']]);
  const ctx = load({ sheet: s });
  const rock = JSON.parse(ctx.doGet().text).items.find((i) => i.name === 'Rock');
  post(ctx, JSON.stringify({ action: 'markTagged', id: rock.id, link: rock.link }));
  assert.strictEqual(s.data[2][5], true, 'Rock should be ticked; instead Shell=' + s.data[1][5] + ' Rock=' + s.data[2][5]);
  assert.strictEqual(s.data[1][5], false);
});

check('markTagged_: rows still sharing an ID (not read yet) -> the one with the sent link is ticked', () => {
  const s = makeSheet([HEADERS,
    ['Shell', '', 'https://a.test', '', '', false, '', '', '', 'dup12345'],
    ['Rock', '', 'https://b.test', '', '', false, '', '', '', 'dup12345']]);
  const ctx = load({ sheet: s });
  assert.strictEqual(post(ctx, JSON.stringify({ action: 'markTagged', id: 'dup12345', link: 'https://b.test' })).ok, true);
  assert.deepStrictEqual([s.data[1][5], s.data[2][5]], [false, true]);
});

check('readItems_: numeric ID typed by hand round-trips through markTagged', () => {
  const s = makeSheet([HEADERS, ['A', '', 'https://a.test', '', '', '', '', '', '', 12345678]]);
  const ctx = load({ sheet: s });
  const id = JSON.parse(ctx.doGet().text).items[0].id;
  assert.strictEqual(id, '12345678');
  assert.strictEqual(post(ctx, JSON.stringify({ action: 'markTagged', id })).ok, true);
});

check('readItems_: no data rows -> empty list', () => {
  const ctx = load();
  assert.deepStrictEqual(JSON.parse(ctx.doGet().text).items, []);
});

// ---- markTagged_ ---------------------------------------------------------------------------

check('markTagged_: keeps an existing Tagged on date, fills a missing one', () => {
  const old = new Date(2020, 0, 1);
  const s = makeSheet([HEADERS, ['A', '', 'https://a.test', '', '', false, old, '', '', 'a'], ['B', '', 'https://b.test', '', '', false, '', '', '', 'b']]);
  const ctx = load({ sheet: s });
  assert.strictEqual(ctx.markTagged_('a'), true); assert.strictEqual(s.data[1][6], old);
  assert.strictEqual(ctx.markTagged_('b'), true); assert.ok(s.data[2][6] instanceof Date);
});

check('markTagged_: ID cell with spaces still matches; no rows -> false', () => {
  const s = makeSheet([HEADERS, ['A', '', 'https://a.test', '', '', false, '', '', '', ' a1 ']]);
  assert.strictEqual(load({ sheet: s }).markTagged_('a1'), true);
  assert.strictEqual(load().markTagged_('a1'), false);
});

check('markTagged_: works without Tagged on column', () => {
  const s = makeSheet([['Item', 'Tag link', 'Tagged', 'ID'], ['A', 'https://a.test', false, 'a']]);
  const ctx = load({ sheet: s });
  assert.strictEqual(ctx.markTagged_('a'), true);
  assert.strictEqual(s.data[1][2], true);
});

// ---- doPost / doGet ------------------------------------------------------------------------

check('doPost: missing postData -> JSON error', () => {
  const ctx = load();
  assert.strictEqual(post(ctx, undefined).ok, false);
});

check('doPost: body "null" -> JSON error, not a crash', () => {
  const ctx = load();
  assert.strictEqual(post(ctx, 'null').ok, false);
});

check('doPost: body is a JSON string/number -> JSON error', () => {
  const ctx = load();
  assert.strictEqual(post(ctx, '"markTagged"').ok, false);
  assert.strictEqual(post(ctx, '42').ok, false);
});

check('doPost: missing / empty id, unknown action', () => {
  const ctx = load();
  assert.strictEqual(post(ctx, JSON.stringify({ action: 'markTagged' })).error, 'Unknown action');
  assert.strictEqual(post(ctx, JSON.stringify({ action: 'markTagged', id: '' })).ok, false);
  assert.strictEqual(post(ctx, JSON.stringify({ action: 'delete', id: 'a' })).error, 'Unknown action');
});

check('doGet: before setup() (no SHEET_ID) answers {ok:false, error} JSON', () => {
  // Tag Writer shows the script's error text when ok is false; an exception gives an HTML page instead.
  const ctx = load({ props: {} });
  let out;
  try { out = JSON.parse(ctx.doGet().text); } catch (e) { assert.fail('doGet threw: ' + e.message); }
  assert.strictEqual(out.ok, false);
});

check('doGet: "Items" tab renamed -> {ok:false, error} JSON', () => {
  const ctx = load({ sheetName: 'Stuff' });
  let out;
  try { out = JSON.parse(ctx.doGet().text); } catch (e) { assert.fail('doGet threw: ' + e.message); }
  assert.strictEqual(out.ok, false);
});

check('doGet: no form yet -> formUrl empty, items still listed', () => {
  const s = makeSheet([HEADERS, ['A', '', 'https://a.test', '', '', '', '', '', '', 'a']]);
  const ctx = load({ sheet: s, props: { SHEET_ID: 's' } });
  const out = JSON.parse(ctx.doGet().text);
  assert.strictEqual(out.formUrl, ''); assert.strictEqual(out.items.length, 1);
});

// ---- fillPlaceholders_ / removeParagraph_ with a fake Body -----------------------------------
// Changed by the fixer: fillPlaceholder_(body, token, value) became fillPlaceholders_(body, values),
// which finds every placeholder before filling any (the decision for autotest F6). The checks
// below cover the same cases through the new function.

const TEMPLATE = ['{{NAME}}', '{{WHEN}}', '{{STORY}}', '{{PHOTOS}}', 'More photos and videos: {{LINK}}', ''];
const fill = (ctx, body, values) => ctx.fillPlaceholders_(body, values);

check('fillPlaceholders_: placeholders alone on their line (findText not partial, offsets -1) are filled', () => {
  // The default template: every placeholder but LINK is a whole Text element.
  const ctx = load();
  const body = makeBody(TEMPLATE);
  fill(ctx, body, { '{{NAME}}': 'Cozumel shell', '{{WHEN}}': 'April 2025', '{{STORY}}': 'Found it.', '{{LINK}}': 'https://a.test' });
  assert.deepStrictEqual(body.texts(), ['Cozumel shell', 'April 2025', 'Found it.', '{{PHOTOS}}', 'More photos and videos: https://a.test', '']);
});

check('fillPlaceholders_: {{LINK}} inside a sentence is linked at the right offsets', () => {
  const ctx = load();
  const body = makeBody(['{{NAME}}', 'More photos and videos: {{LINK}}', '']);
  fill(ctx, body, { '{{LINK}}': 'https://a.test' });
  assert.strictEqual(body.texts()[1], 'More photos and videos: https://a.test');
  assert.deepStrictEqual(body.paras()[1].text.links, [[24, 37, 'https://a.test']]);
});

check('fillPlaceholders_: {{LINK}} alone on its line is linked too', () => {
  const ctx = load();
  const body = makeBody(['{{LINK}}', '']);
  fill(ctx, body, { '{{LINK}}': 'https://a.test' });
  assert.deepStrictEqual(body.paras()[0].text.links, [[0, 13, 'https://a.test']]);
});

check('fillPlaceholders_: value with $& and regex characters is inserted literally', () => {
  const ctx = load();
  const body = makeBody(['{{STORY}}', '']);
  fill(ctx, body, { '{{STORY}}': 'Cost $5 & $& (a+b)*' });
  assert.strictEqual(body.texts()[0], 'Cost $5 & $& (a+b)*');
});

check('fillPlaceholders_: empty value removes the paragraph', () => {
  const ctx = load();
  const body = makeBody(['{{NAME}}', '{{WHEN}}', '{{STORY}}', '']);
  fill(ctx, body, { '{{WHEN}}': '' });
  assert.deepStrictEqual(body.texts(), ['{{NAME}}', '{{STORY}}', '']);
});

check('fillPlaceholders_: empty link removes the "More photos and videos:" line', () => {
  const ctx = load();
  const body = makeBody(['{{NAME}}', 'More photos and videos: {{LINK}}', '']);
  fill(ctx, body, { '{{LINK}}': '' });
  assert.deepStrictEqual(body.texts(), ['{{NAME}}', '']);
});

check('fillPlaceholders_: empty value on the last paragraph empties it instead', () => {
  const ctx = load();
  const body = makeBody(['{{NAME}}', 'More: {{LINK}}']);
  fill(ctx, body, { '{{LINK}}': '' });
  assert.deepStrictEqual(body.texts(), ['{{NAME}}', '']);
});

check('fillPlaceholders_: a blank field keeps the rest of a shared line', () => {
  // acceptance F-10: "{{NAME}} — {{WHEN}}" with no date used to delete the name too.
  const ctx = load();
  const body = makeBody(['{{NAME}} — {{WHEN}}', '']);
  fill(ctx, body, { '{{NAME}}': 'Cozumel shell', '{{WHEN}}': '' });
  assert.deepStrictEqual(body.texts(), ['Cozumel shell', '']);
});

check('fillPlaceholders_: missing token is a no-op', () => {
  const ctx = load();
  const body = makeBody(['Just text', '']);
  fill(ctx, body, { '{{WHEN}}': 'x' });
  assert.deepStrictEqual(body.texts(), ['Just text', '']);
});

check('fillPlaceholders_: a token used twice in the template is filled everywhere', () => {
  const ctx = load();
  const body = makeBody(['{{NAME}}', 'This is {{NAME}}, from {{WHEN}}.', '']);
  fill(ctx, body, { '{{NAME}}': 'Cozumel shell', '{{WHEN}}': '1987' });
  assert.deepStrictEqual(body.texts(), ['Cozumel shell', 'This is Cozumel shell, from 1987.', '']);
});

check('fillPlaceholders_: a user value containing another token does not get filled later', () => {
  const ctx = load();
  const body = makeBody(['{{STORY}}', 'More: {{LINK}}', '']);
  fill(ctx, body, { '{{STORY}}': 'I typed {{LINK}} by accident', '{{LINK}}': 'https://a.test' });
  assert.deepStrictEqual(body.texts(), ['I typed {{LINK}} by accident', 'More: https://a.test', '']);
});

check('fillPlaceholders_: a multi-paragraph story becomes separate paragraphs with the same style', () => {
  const ctx = load();
  const body = makeBody(['{{STORY}}', 'after', '']);
  body.paras()[0].attrs = { heading: 'NORMAL', spacing: 1.3 };
  fill(ctx, body, { '{{STORY}}': 'First.\n\nSecond.\r\nThird.' });
  assert.deepStrictEqual(body.texts(), ['First.', 'Second.', 'Third.', 'after', '']);
  assert.deepStrictEqual(body.paras()[2].attrs, { heading: 'NORMAL', spacing: 1.3 });
});

check('fillPlaceholders_: placeholder inside a table cell (empty value) does not throw', () => {
  const ctx = load();
  const body = makeBody(['{{NAME}}', '{{WHEN}}', '{{STORY}}', ''], { nestedIndex: 1 });
  fill(ctx, body, { '{{WHEN}}': '' });
  assert.deepStrictEqual(body.texts(), ['{{NAME}}', '', '{{STORY}}', '']);
});

check('fillPlaceholders_: placeholder inside a table cell with a value is filled', () => {
  const ctx = load();
  const body = makeBody(['{{NAME}}', '{{WHEN}}', ''], { nestedIndex: 1 });
  fill(ctx, body, { '{{WHEN}}': 'April 2025' });
  assert.strictEqual(body.texts()[1], 'April 2025');
});

check('fillPlaceholders_: {{PHOTOS}} paragraph is returned for photos, emptied', () => {
  const ctx = load();
  const body = makeBody(TEMPLATE);
  const res = fill(ctx, body, { '{{PHOTOS}}': vm.runInContext('PHOTO_ANCHOR', ctx), '{{NAME}}': 'Shell' });
  assert.strictEqual(res['{{PHOTOS}}'].paragraph, body.paras()[3]);
  assert.strictEqual(res['{{PHOTOS}}'].keep, false);
  assert.strictEqual(body.texts()[3], '');
});

check('fillPlaceholders_: {{PHOTOS}} inside a caption keeps the caption', () => {
  const ctx = load();
  const body = makeBody(['Pictures of it: {{PHOTOS}} (tap to zoom)', '']);
  const res = fill(ctx, body, { '{{PHOTOS}}': vm.runInContext('PHOTO_ANCHOR', ctx) });
  assert.strictEqual(res['{{PHOTOS}}'].keep, true);
});

check('removeParagraph_: middle paragraph removed, last one cleared, inside a table cell too', () => {
  const ctx = load();
  const body = makeBody(['a', 'b', 'c']);
  ctx.removeParagraph_(body.children[1]);
  assert.deepStrictEqual(body.texts(), ['a', 'c']);
  ctx.removeParagraph_(body.children[1]);
  assert.deepStrictEqual(body.texts(), ['a', '']);
  const t = makeBody(['x', 'in cell', ''], { nestedIndex: 1 });
  ctx.removeParagraph_(t.paras()[1]);
  assert.deepStrictEqual(t.texts(), ['x', '', '']);
});

// ---- Fixer: more checks for the fixes ------------------------------------------------------

check('readAnswers_: question ids from setup() win over keywords, so a renamed question still works', () => {
  const ctx = load({ props: { SHEET_ID: 's', FORM_ITEMS: JSON.stringify({ name: 'q1', when: 'q2', story: 'q3', link: 'q4' }) } });
  const a = ctx.readAnswers_(resp([
    ['Keepsake', 'Coin', 'TEXT', 'q1'],
    ['Who gave it to you? (name)', 'Grandpa', 'TEXT', 'q9'],
    ['Tell us everything', 'A long story', 'PARAGRAPH_TEXT', 'q3'],
  ]));
  assert.strictEqual(a.name, 'Coin');
  assert.strictEqual(a.story, 'A long story');
});

check('readAnswers_: an unmatched long answer is added to the story, not dropped', () => {
  const ctx = load();
  const a = ctx.readAnswers_(resp([['What is it?', 'Coin'], ['The story', 'Grandpa had it.', 'PARAGRAPH_TEXT'], ['Where did it come from?', 'A market in Oaxaca', 'PARAGRAPH_TEXT']]));
  assert.strictEqual(a.story, 'Grandpa had it.\n\nWhere did it come from?: A market in Oaxaca');
});

check('readItems_: a hand-typed Tag link without https:// that looks like a web address gets it', () => {
  const s = makeSheet([HEADERS,
    ['A', '', 'www.etsy.com/listing/123', '', '', '', '', '', '', 'a'],
    ['B', '', 'youtu.be/abc', '', '', '', '', '', '', 'b'],
    ['C', '', 'ask Mom', '', '', '', '', '', '', 'c']]);
  const items = JSON.parse(load({ sheet: s }).doGet().text).items;
  assert.deepStrictEqual(items.map((i) => i.link), ['https://www.etsy.com/listing/123', 'https://youtu.be/abc', 'ask Mom']);
});

check('readItems_: new IDs are written in one batch', () => {
  const rows = [HEADERS];
  for (let i = 0; i < 20; i++) rows.push(['n' + i, '', 'https://a.test/' + i, '', '', '', '', '', '', '']);
  const s = makeSheet(rows);
  JSON.parse(load({ sheet: s }).doGet().text);
  assert.strictEqual(s.writes, 1);
  assert.ok(s.data.slice(1).every((r) => r[9]));
});

check('appendRow_: a stray FALSE checkbox further down does not leave a gap', () => {
  const s = makeSheet([HEADERS, ['A', '', 'https://a.test', '', '', false, '', '', '', 'a']]);
  for (let i = 0; i < 10; i++) s.data.push(['', '', '', '', '', '', '', '', '', '']);
  s.data.push(['', '', '', '', '', false, '', '', '', '']); // row 13: ticked and unticked by accident
  const ctx = load({ sheet: s });
  ctx.addItem_({ name: 'B', when: '', story: '', link: 'https://b.test', photoIds: [] });
  assert.strictEqual(s.data[2][0], 'B');
});

check('appendRow_: text starting with + - @ is escaped, When is kept as text', () => {
  const ctx = load();
  ctx.addItem_({ name: '+1 for Grandma', when: '5/3', story: '', link: 'https://a.test', photoIds: [] });
  assert.strictEqual(ctx.sheet.data[1][0], "'+1 for Grandma");
  assert.strictEqual(ctx.sheet.data[1][1], "'5/3");
});

check('doGet: missing Items tab says so in the error', () => {
  const out = JSON.parse(load({ sheetName: 'Stuff' }).doGet().text);
  assert.match(out.error, /Items/);
});

check('doGet: the form link is cached after the first lookup', () => {
  const props = { SHEET_ID: 's', FORM_ID: 'form' };
  const ctx = load({ props });
  ctx.doGet();
  assert.strictEqual(props.FORM_URL, 'https://docs.google.com/forms/d/e/x/viewform');
});

check('formatWhen_: a date typed with a day keeps the day', () => {
  const ctx = load();
  const patterns = [];
  ctx.Utilities.formatDate = (d, tz, p) => { patterns.push(p); return p; };
  ctx.formatWhen_(new Date(2025, 3, 15));
  ctx.formatWhen_(new Date(2025, 3, 1));
  assert.deepStrictEqual(patterns, ['d MMM yyyy', 'MMM yyyy']);
});

check('createTemplate_: works when Paragraph.setText() returns nothing, as in real Docs', () => {
  const ctx = load();
  const chain = (o, names) => { names.forEach((n) => { o[n] = () => o; }); return o; };
  const para = (text) => {
    const p = chain({ text, heading: null }, ['setLineSpacing', 'setSpacingBefore', 'setSpacingAfter', 'setAlignment', 'asParagraph']);
    p.setText = (v) => { p.text = v; }; // void, unlike Text.setText()
    p.setHeading = (h) => { p.heading = h; return p; };
    p.editAsText = () => chain({}, ['setFontFamily', 'setFontSize', 'setForegroundColor', 'setBold']);
    return p;
  };
  const paras = [];
  let button = null;
  const body = chain({}, ['setPageWidth', 'setPageHeight', 'setMarginTop', 'setMarginBottom', 'setMarginLeft', 'setMarginRight', 'setAttributes']);
  Object.assign(body, {
    clear: () => { paras.splice(0, paras.length, para('')); return body; },
    getParagraphs: () => paras,
    appendParagraph: (v) => { const p = para(v); paras.push(p); return p; },
    appendTable: (cells) => {
      button = para(cells[0][0]);
      const cell = chain({ getChild: () => button }, ['setBackgroundColor', 'setPaddingTop', 'setPaddingBottom', 'setPaddingLeft', 'setPaddingRight']);
      return { setBorderWidth() {}, getCell: () => cell };
    },
  });
  let saved = false, movedTo = null;
  ctx.DocumentApp.ParagraphHeading = { TITLE: 'TITLE', SUBTITLE: 'SUBTITLE', NORMAL: 'NORMAL' };
  ctx.DocumentApp.HorizontalAlignment = { CENTER: 'CENTER' };
  ctx.DocumentApp.Attribute = { BACKGROUND_COLOR: 'BACKGROUND_COLOR' };
  ctx.DocumentApp.create = () => ({ getBody: () => body, getId: () => 'T', saveAndClose: () => { saved = true; } });
  ctx.DriveApp.getFileById = () => ({ moveTo: (f) => { movedTo = f; } });
  ctx.createTemplate_('FOLDER');
  assert.deepStrictEqual(paras.map((p) => p.text), ['{{COVER}}', '{{NAME}}', '{{WHEN}}', '{{STORY}}', '{{PHOTOS}}', '']);
  assert.strictEqual(button.text, '{{ALBUM}}');
  assert.strictEqual(paras[1].heading, 'TITLE');
  assert.ok(saved);
  assert.strictEqual(movedTo, 'FOLDER');
});

// ---- makePage_ with the new template -------------------------------------------------------

const CARD = ['{{COVER}}', '{{NAME}}', '{{WHEN}}', '{{STORY}}', '{{PHOTOS}}', '{{ALBUM}}', ''];

function buildPage(item, texts = CARD, buttonIndex = 5) {
  const ctx = load();
  const body = makeBody(texts, { buttonIndex });
  const folder = { setTrashed() { folder.trashed = true; } };
  const sizes = { tall: [3000, 4000], wide: [4000, 3000], small: [200, 100] };
  ctx.DocumentApp.HorizontalAlignment = { CENTER: 'CENTER' };
  ctx.DocumentApp.openById = () => ({ getBody: () => body, getHeader: () => null, getFooter: () => null, saveAndClose() {} });
  ctx.DriveApp = {
    Access: {}, Permission: {},
    getFolderById: () => ({ createFolder: () => folder }),
    getFileById: (id) => ({
      makeCopy: () => ({ getId: () => 'DOC', setSharing() {} }),
      moveTo() {}, getMimeType: () => 'image/jpeg', getSize: () => 1000,
      getBlob: () => ({ id, w: sizes[id][0], h: sizes[id][1] }),
    }),
  };
  vm.runInContext(src.slice(src.indexOf('function makePage_('), src.indexOf('// ---- Placeholders ---')), ctx);
  const row = { notes: '' };
  const url = ctx.makePage_(Object.assign({ name: 'Shell', when: '2026', story: 'Found it', link: '', photoIds: [] }, item), row);
  assert.ok(!folder.trashed);
  return { body, row, url, outline: body.paras().map((p) => (p.image ? '[' + p.image.id + ']' : p.text.s)) };
}

check('makePage_: first photo on top, the rest after the story, then the button', () => {
  const { outline, row, body } = buildPage({ photoIds: ['tall', 'wide', 'small'], link: 'https://photos.app.goo.gl/x' });
  assert.deepStrictEqual(outline, ['[tall]', 'Shell', '2026', 'Found it', '[wide]', '[small]', 'See more photos and videos', '']);
  assert.strictEqual(row.notes, '');
  const button = body.paras()[6].text;
  assert.deepStrictEqual(button.links, [[0, 25, 'https://photos.app.goo.gl/x']]);
  assert.strictEqual(button.color, 'TEMPLATE'); // white on the button, not link blue
  assert.strictEqual(button.underline, false);
});

check('makePage_: every photo fits a phone screen, and keeps its shape', () => {
  const { body } = buildPage({ photoIds: ['tall', 'wide', 'small'] });
  const size = body.paras().filter((p) => p.image).map((p) => [p.image.w, p.image.h]);
  assert.deepStrictEqual(size, [[340, 453], [340, 255], [200, 100]]);
});

check('makePage_: no photos and no link leaves no gaps and no empty button', () => {
  assert.deepStrictEqual(buildPage({}).outline, ['Shell', '2026', 'Found it', '']);
  assert.deepStrictEqual(buildPage({ when: '', story: '' }).outline, ['Shell', '']);
});

check('makePage_: a template without {{COVER}} keeps every photo at {{PHOTOS}}', () => {
  const old = ['{{NAME}}', '{{WHEN}}', '{{STORY}}', '{{PHOTOS}}', 'More photos and videos: {{LINK}}', ''];
  const { outline } = buildPage({ photoIds: ['tall', 'wide'], link: 'https://a.test' }, old, -1);
  assert.deepStrictEqual(outline, ['Shell', '2026', 'Found it', '[tall]', '[wide]', 'More photos and videos: https://a.test', '']);
});

check('linkLabel_: the button says what the link is', () => {
  const ctx = load();
  assert.strictEqual(ctx.linkLabel_('https://youtu.be/x'), 'Watch the video');
  assert.strictEqual(ctx.linkLabel_('https://www.youtube.com/watch?v=x'), 'Watch the video');
  assert.strictEqual(ctx.linkLabel_('https://photos.google.com/share/x?key=y'), 'See more photos and videos');
  assert.strictEqual(ctx.linkLabel_('https://a.test'), 'See more');
});

check('addItem_: a Google Photos link without its key gets a note', () => {
  const ctx = load();
  const add = (link) => { ctx.addItem_({ name: 'A', when: '', story: 'x', link, photoIds: [] }); return ctx.sheet.data[ctx.sheet.data.length - 1][8]; };
  assert.match(add('https://photos.google.com/share/AF1Qip'), /Create link/);
  assert.match(add('https://photos.google.com/album/AF1Qip'), /Create link/);
  assert.strictEqual(add('https://photos.google.com/share/AF1Qip?key=abc'), '');
  assert.strictEqual(add('https://photos.app.goo.gl/abc'), '');
});

check('retireOldTemplate_: an untouched old template is set aside, an edited or current one is kept', () => {
  const run = (text, version) => {
    const props = { TEMPLATE_ID: 'T', TEMPLATE_VERSION: version };
    const ctx = load({ props });
    let renamed = null;
    ctx.DocumentApp.openById = () => ({ getBody: () => ({ getText: () => text }) });
    ctx.DriveApp.getFileById = () => ({ setName: (n) => { renamed = n; } });
    const store = { getProperty: (k) => props[k] ?? null, deleteProperty: (k) => { delete props[k]; } };
    ctx.retireOldTemplate_(store);
    return [props.TEMPLATE_ID, renamed && renamed.slice(0, 3)];
  };
  const original = '{{NAME}}\n{{WHEN}}\n{{STORY}}\n{{PHOTOS}}\nMore photos and videos: {{LINK}}\n';
  assert.deepStrictEqual(run(original), [undefined, 'Old']);
  assert.deepStrictEqual(run('My own words {{NAME}}'), ['T', null]);
  assert.deepStrictEqual(run(original, '2'), ['T', null]);
});

// ---- Report --------------------------------------------------------------------------------

let failed = 0;
for (const [name, err] of results) {
  if (err) { failed++; console.log('FAIL  ' + name + '\n      ' + String(err.message).split('\n')[0]); }
  else console.log('ok    ' + name);
}
console.log(`\n${results.length - failed} passed, ${failed} failed, ${results.length} total`);
process.exitCode = failed ? 1 : 0;
