# Rollout plan: rehearse with proxies, then hand over

Written 22 Dec 2026.

The code is built and passes its automated tests. What's left is proving it with real Google
accounts, phones and stickers, then setting it up for Mom and Dad. **No new features are planned.**

Hilarie and Brendan run everything first as stand-ins:

| Real person | Proxy | Google account | Phone |
|---|---|---|---|
| Mom | **Hilarie** | Hilarie's (owns the rehearsal record) | iPhone XS or later |
| Dad | **Brendan** | Brendan's (fills in the form as himself) | Android with NFC, running Tag Writer |

"Claude" below means the coding session on Brendan's Mac.

## Order of work

```
1 Get ready ──▶ 2 Set up as Mom ──▶ 3 Core rehearsal ──▶ 4 Edge cases ──▶ 5 Fix ──▶ 6 Hand over
                                          │                                  ▲
                                          └────────── any failure ───────────┘
```

Suggested timing, if this is to be ready for Christmas:

| When | Phases |
|---|---|
| Tue 22 Dec | 1 and 2 |
| Wed 23 Dec | 3, and as much of 4 as fits |
| Thu 24 Dec | 5, and retest |
| Fri 25 Dec or after | 6, with Mom and Dad |

If time runs short, phase 3 is the part that must pass. Phase 4 can finish after Christmas.

## Phase 1: Get ready

- [ ] **1.1 Check the phones** (Brendan, Hilarie). Hilarie's iPhone is an XS or later. Brendan's
      Android has NFC and is on Android 8 or later. *If either isn't, borrow one that is.*
- [ ] **1.2 Check the stickers** (Brendan). At least 5 writable NTAG215 for the rehearsal, one of
      them brand new, plus enough for the real keepsakes. Anti-metal ones for metal items.
- [ ] **1.3 Rebuild and rerun the automated tests** (Claude). Everything passes on `main`.
- [ ] **1.4 Install Tag Writer** (Brendan plugs in the phone, Claude installs). If it's already on
      there, **Export log** first. *Done when the app opens and shows **Share a link to Tag Writer**.*
- [ ] **1.5 Back up the signing key** (Brendan). Copy `~/.android/debug.keystore` somewhere safe and
      private, never into this repo. Without it, updates can't install over the app on Dad's phone.

## Phase 2: Set up the record as Mom

Follow [memorabilia-setup.md](memorabilia-setup.md) on a computer signed in as **Hilarie**. Note
every step that's unclear: this is also the rehearsal for setting up Mom's account.

- [ ] **2.1 Create the script and run setup** (Hilarie, with Brendan). Guide steps 1 and 2.
      *Done when the Memorabilia folder has the form, the index sheet and the page template.*
- [ ] **2.2 Add the Photos question** (Hilarie). Guide step 3.
- [ ] **2.3 Deploy the web app** and text its link to Brendan (Hilarie). Guide step 4.
- [ ] **2.4 Put the form on her Home Screen** (Hilarie). Guide step 6.
- [ ] **2.5 Correct the guide** (Claude) wherever it didn't match what Google showed.

## Phase 3: Core rehearsal (must pass)

The workflows from the walkthrough. Exact steps and expected results are in
[testing.md, part 2](testing.md#part-2-acceptance-tests-for-the-memorabilia-record-us-30us-41).

- [ ] **3.1 Connect Tag Writer** (Brendan). AT-01.
- [ ] **3.2 Full item, from form to sticker to tap** (both). AT-02. Use a real iPhone photo: this is
      the riskiest step, because HEIC photos have only been tested against fake Google services.
- [ ] **3.3 Visitor check** (both). Open the page signed out, in a private tab or on someone else's
      phone. *Done when it opens with no sign-in.*
- [ ] **3.4 Edit a story, tap again** (Hilarie). Last part of AT-02.
- [ ] **3.5 Bare link through the form** (Brendan). AT-03.
- [ ] **3.6 Shared link and copied link** (both). Hilarie texts a link and Brendan copies it, then
      Brendan shares one from another app. Both write correctly.
- [ ] **3.7 Replace a sticker** (Brendan). Tap an entry under **Tags written** and write a new one.
- [ ] **3.8 Unaided run** (Hilarie). She adds one real keepsake with no help. *Done when she
      finishes without asking a question. Write down anywhere she hesitates.*

## Phase 4: Edge cases

- [ ] **4.1 Name-only item** (Hilarie). AT-04.
- [ ] **4.2 Rows typed into the sheet** (both). AT-05.
- [ ] **4.3 Offline writes and retries** (Brendan). AT-06.
- [ ] **4.4 Disconnect and reconnect** (Brendan). AT-07.
- [ ] **4.5 Template edits** (Hilarie). AT-09.
- [ ] **4.6 Error messages** (both). AT-10.
- [ ] **4.7 Phone checklist** (Brendan). [testing.md, part 1](testing.md#part-1-real-pixel-checklist).
      Skip the locked-tag, NTAG213 or anti-metal checks if there isn't one to hand, and say so.

## Phase 5: Fix and decide

- [ ] **5.1 Log each failure** (whoever hits it) in the table below, with a screenshot if possible.
- [ ] **5.2 Fix and retest** (Claude fixes, the proxy reruns the failed test). Script fixes also
      need pasting in and a **new version** deployed.
- [ ] **5.3 Go or no-go** (Brendan). Go when all of phase 3 passes and nothing open could lose
      data or leave a sticker opening the wrong page.

| # | Test | What happened | Severity | Status |
|---|---|---|---|---|
| | | | | |

## Phase 6: Hand over to Mom and Dad

The rehearsal record stays in Hilarie's account and can't become Mom's, so Mom's is set up fresh.
It needs Mom signed in to approve permissions, so it can't be finished as a surprise.

- [ ] **6.1 Clean up the rehearsal** (Hilarie, Brendan). AT-08. **Disconnect** Tag Writer on
      Brendan's phone, and set the used stickers aside to overwrite: they open Hilarie's Docs.
- [ ] **6.2 Set up Mom's account** (Mom, with Brendan). The whole guide again, about 15 minutes.
- [ ] **6.3 Install Tag Writer on Dad's phone** and connect it to **Mom's** link (Dad, with Brendan).
- [ ] **6.4 Put the form on Mom's Home Screen** (Mom).
- [ ] **6.5 First real keepsake** (Mom and Dad). Mom adds it, Dad writes the sticker, Mom taps it.
      *Done when they've done it themselves.*
- [ ] **6.6 Leave them the walkthrough** (Brendan). Share the page with both of them.
- [ ] **6.7 Check in after a week** (Brendan). Look at the sheet's **Notes** column for problems.

## Risks to watch

| Risk | Where it shows up | If it happens |
|---|---|---|
| iPhone photos don't make it onto the page | 3.2 | Check **Notes** and **Executions**. Until it's fixed, use an album link. |
| Google's setup screens differ from the guide | Phase 2 | Correct the guide in 2.5, before Mom's setup. |
| A work or child-supervised account blocks sharing or the web app | 2.3, 6.2 | Use a personal Google account. |
| Stickers from the rehearsal end up on real keepsakes | 6.1 | Overwrite them from Mom's list. |
| Not everything is fixed by Christmas | Phase 5 | Give the stickers and walkthrough on the day, and do phase 6 later. |
