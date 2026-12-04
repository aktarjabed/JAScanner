# Next-feature plan — from the Adobe Acrobat and Document Scanner listings (4 Dec 2026)

Written after re-reading both public Play Store pages on 4 Dec 2026 and checking them against
JAScanner's own code and the round-6 work in `TODO.md`. This is a plan only: nothing below has been
implemented yet.

Sources (public listings only; no APK was downloaded, decompiled or copied):

- Acrobat Reader: PDF Converter — https://play.google.com/store/apps/details?id=com.adobe.reader
  ("Updated on Dec 1, 2026")
- Document Scanner – PDF Creator (com.cv.docscanner, Lufick) —
  https://play.google.com/store/apps/details?id=com.cv.docscanner ("Updated on Nov 23, 2026")
- JAScanner GitHub — https://github.com/aktarjabed/JAScanner (main at `541318e`, 1.0.4-rc1),
  releases https://github.com/aktarjabed/JAScanner/releases and issues
  https://github.com/aktarjabed/JAScanner/issues (22 open, tracker #1)
- JAScanner: `README.md`, `TODO.md`, `COMPARISON.md`, `NEXT_PLAN.md` and the code in this checkout.

## 0. GitHub state (checked 4 Dec 2026) — start here

The GitHub repository is **ahead of this checkout**, and this changes the order of work:

| | Local checkout | `origin/main` |
|---|---|---|
| Version | 1.0.1 / build 2 (`3e17a01`) + uncommitted round-6 work | **1.0.4-rc1 / build 6** (`541318e`, 2 Dec) |
| Releases | v1.0.1-debug | v1.0.2-debug, **v1.0.3 signed**, 1.0.4 RC1 built from source |
| Open issues | — | 22 open (tracker #1); #4, #23–#25 closed, PRs #27–#29 merged |
| Round-6 features (redaction, page numbers, text-snap, recolour, pinch focal zoom, per-page clear) | **uncommitted, not on `main`** | **absent** — no `PdfRedact.kt`, `PdfPageNumbers.kt`, `MarkStyle.kt`, `TextSnap.kt` upstream |
| New upstream work not here | — | signed 1.0.3 + 1.0.4 RC1: branding/launcher, backup exclusion, import policy + limits, one-at-a-time OCR, PDFBox/Bouncy Castle bump, page-fidelity and export-transaction work, share/limit hardening, `PdfPasswordDeviceTest` |

What that means:

1. **Do not start feature work on this tree as it stands.** Any branch cut here will collide with
   three releases of upstream changes in `AppContainer`, `PdfEditor`, `EditorScreen`, `HomeScreen`,
   `ViewerScreen`, `ToolScreen`, `DocumentRepository` and the version files.
2. **Preserve the uncommitted round-6 work first.** It is finished and green (135 tests) but is not
   upstream. Recommended: `git switch -c round6-wip`, commit it there, then `git fetch` and rebase
   that branch onto `origin/main` file by file. Do not commit it onto `main` (it would rewind
   versionCode to 2 and drop 1.0.2–1.0.4 fixes).
3. **Plan against `main` (1.0.4-rc1).** The gaps below were re-checked against the upstream files,
   not the stale local ones:
   - `PdfBookmarks.kt` already walks the PDF outline, but only to flatten bookmarks; there is still
     no TOC/contents screen.
   - Crop is still `Trim N% from each edge` in `ToolScreen.kt`; no drag-handle crop.
   - `CameraScanViewModel` saves immediately; no review/rotate/filter, no torch or grid.
   - The viewer shows "It may be password-protected or damaged", so encrypted PDFs still cannot be
     opened from the library; upstream has password add/remove tools and a device test, not an
     import/open prompt.
4. **Issue hygiene.** Most of #5–#22 are implemented per `TODO.md`/`AUDIT.md` but remain open, and
   #2/#3 are done. Before new work, post one status comment on #1 separating "implemented, awaiting
   device" from "open", and close #2/#3 — otherwise every new agent re-reads a misleading tracker.

## 1. What the listings ask for, and where JAScanner stands

| Capability the listings lead with | Adobe | Document Scanner | JAScanner today | Gap? |
|---|---|---|---|---|
| View, zoom, find, night mode | Yes + Liquid Mode | Basic | Yes (viewer, night mode, find, go-to-page) | No |
| **Table of contents / outline navigation** | Yes | No | Bookmarks only; **no TOC screen** (`TODO.md` §1) | **Yes** |
| Annotate: notes, comments, highlight | Yes | No | Sticky notes, comments, box + text-snapped highlight, drawing | Small: comment on a text selection |
| Fill & sign | Free | No | Forms + drawn signature + flatten | No |
| Edit text | Paid, incl. images | No | One word at a time | Known limit |
| OCR + searchable PDF | Paid | "Upcoming" | On-device, embedded text layer | JAScanner ahead |
| **Scan, auto/manual enhance (B/W, lighten, colour, dark), rotate, reorder** | Via Adobe Scan | **Yes, the core feature** | Google scanner handles its own capture; the built-in fallback saves immediately, no review, rotate, reorder or filter choice | **Yes** |
| **Smart crop / visual crop** | Via Adobe Scan | Yes | Editor Crop is percent-from-each-edge; **no drag handles** (`TODO.md` §1) | **Yes** |
| **Flashlight** | Via Adobe Scan | Yes | Built-in camera has no torch control | **Small yes** |
| **Import password-protected PDFs** | Yes | Yes ("What's new") | Import accepts any PDF, but opening an encrypted one fails; Unlock is a separate tool | **Yes** |
| Folders, subfolders, search, sort | Starred | Yes | Yes + search inside scans | No |
| Share/print/save copies | Yes | Yes | Yes | No |
| **Cloud upload / sync (Drive, Dropbox, Photos)** | Paid | Yes | None | **Partial substitute**: batch export to a user-chosen SAF folder (Drive's folder included) |
| QR / barcode scan + create | No | Yes | Yes | No |
| Page sizes (A1–A6, Letter, Postcard, Note) | Paid | Yes | A0–A6, Letter, fit | No |
| Compress, password add/remove, watermark | Paid | Yes | Yes (two compress modes) | No |
| Read aloud | Paid, better voices | No | Free, on-device TTS | Known limit |
| AI assistant, PDF Spaces, podcast audio, Adobe Express | Paid | No | None | **Out of scope** (needs cloud/accounts; breaks the offline promise) |
| Office (Word/Excel/PowerPoint) export, web-page to PDF | Paid | No | None | **Out of scope** this round |
| Fax | No | Yes | None | Out of scope |
| Ads / account / purchase | Ads, IAP | Ads, IAP | None | JAScanner ahead |

## 2. Ranked decisions

Ranked by (user-visible value from the listings) × (fits JAScanner's offline design) ÷ (risk of
shipping something unverifiable). Everything here is still unproven on a phone; that does not
change, but these four are the gaps the two listings make most obvious.

### This round — four workstreams, run in parallel

**W1. Table of contents (outline) view** — Adobe parity, already promised in `NEXT_PLAN.md` P2.
- Parse the PDF outline with PDFBox (`documentOutline`): title, depth, target page (explicit,
  named destination and missing-target cases), cycle/depth guard.
- New `pdf/PdfOutline.kt` (pure model + parse), `PdfOutlineTest` on generated PDFs.
- New `ui/outline/OutlineScreen.kt`: indented list, tap → open at page, empty state.
- Route `Screen.Outline(documentId)`; entry in the viewer ("Contents", disabled/hidden when the
  PDF has no outline) and forward from the Marks panel.
- Acceptance: tests for nesting, named destinations, unreadable target, empty outline; viewer
  compiles and still opens documents with no outline.

**W2. Scan review + camera controls** — the Document Scanner core experience.
- After capture, "Done" opens a review screen instead of saving at once: thumbnails, rotate 90°,
  move, delete, choose a clean-up filter per page (reuse the existing `ImageFilter` values) and
  "apply to all", then Save PDF.
- New `core/ScanReview.kt` (pure list/rotate/filter state, 50-page cap) + `ScanReviewTest`;
  save path extends `PdfTools.imagesToPdf` (or a new reviewed variant) with rotation.
- Camera screen: torch on/off (only when the device reports flash), 3×3 grid overlay, front/back
  switch; keep the existing permission flow untouched.
- Acceptance: rotate twice = identity; move/delete keep the remaining order; filter applies only
  where chosen; deleting all pages disables Save; torch hides when unsupported.

**W3. Visual crop with drag handles** — Document Scanner's smart crop, `TODO.md` §1.
- Crop screen over a rendered page: draggable corner/edge handles and a dimmed outside area, with
  a reset and an aspect-lock-free default; writes a real crop box (not percent fields).
- Pure geometry in `core/CropRect.kt` (clamp inside page, minimum size, handle hit-testing in page
  space incl. rotated pages) + tests; PDFBox writes via existing `PdfTools` crop path.
- Reached from the viewer's tools (existing Crop entry keeps the percent dialog as "Advanced").
- Acceptance: dragging past an edge clamps, a 1 mm crop is refused, rotated pages map correctly,
  cancel changes nothing.

**W4. Password-protected PDFs** — both listings support them; upstream still cannot open one
from the library (the viewer only says "It may be password-protected or damaged").
- Prompt for the password when opening an encrypted document and when importing one (with a
  "show" toggle and a clear wrong-password error); decrypt into a new library copy, never rewriting
  the original. Empty-password PDFs open without asking, and "Share to JAScanner" uses the same path.
- Build on upstream's existing password code (`PdfTools` protect/unlock and
  `PdfPasswordDeviceTest`), not the local 1.0.1 versions; new `pdf/PdfPasswords.kt` helpers and
  tests on a PDFBox fixture created with the existing `protect` code.
- Acceptance: right password imports and opens; wrong password reports once and leaves no file;
  cancel deletes the copy; unencrypted files behave exactly as today.

### Next round (after these are on a phone)

1. Comment attached to a text selection (Adobe's "annotate" pair to the existing highlight).
2. Batch export to a user-chosen SAF folder — the privacy-friendly answer to "cloud upload".
3. Recent documents row on Home (needs a `lastOpened` column and a Room migration).
4. First-run tour, TalkBack pass, scan quick-settings tile.
5. Revisit Liquid-Mode-grade reflow for images/tables only if a device test says reading comfort
   is the limiting factor.

### Explicitly out of scope

AI assistant, PDF Spaces, podcast/audio summaries, Adobe Express design tools, Office import and
export, web-page to PDF, fax, and any cloud account. Each needs either a server, a new heavy
library, or both, and would change the privacy story that `README.md` and Settings promise.

## 3. How the work is split (multiple agents)

| Workstream | Owns (new or heavily edited) | Must not touch | Verification |
|---|---|---|---|
| W1 Outline | `pdf/PdfOutline.kt`, `pdf/PdfOutlineTest.kt`, `ui/outline/`, `ui/nav/Screen.kt`, `ui/JAScannerRoot.kt`, small `ViewerScreen`/`ViewerViewModel` entry | Editor, camera, repository | JVM tests + compile |
| W2 Scan review | `core/ScanReview.kt`, `core/ScanReviewTest.kt`, `ui/camera/`, `pdf/PdfTools.kt` (additive), `ui/home/HomeScreen.kt` (fallback path only) | Outline, editor, repository | JVM tests + compile |
| W3 Visual crop | `core/CropRect.kt` + test, `ui/editor/` (crop screen and entry), `pdf/PdfTools.kt` (crop call only) | Outline, camera, repository | JVM tests + compile |
| W4 Passwords | `pdf/PdfPasswords.kt` + test, `data/DocumentRepository.kt`, import callbacks in `HomeScreen`/`AppViewModel`, new dialog in `ui/components/` | Outline, editor, camera | JVM tests + compile |

### Implementation notes taken from `origin/main` (1.0.4-rc1)

- **W1:** `PdfBookmarks.read(document)` already returns `Bookmark(title, page, level)` with
  cycle protection and destination resolution, and `suspend fun read(file)`. The new TOC screen
  should consume that instead of writing a second parser; add a display model only if search or
  "expand/collapse" needs one. Viewer already loads bookmarks in `loadPanel()`.
- **W2:** upstream `CameraScanViewModel` already uses `session.beginSave()/finishSave()` and
  `NonCancellable`; the local round-6 copy is older. Rebase to upstream, then add review state on
  top (do not resurrect the old `save()` body). `PdfTools.imagesToPdf` is used with
  `ImageFilter.Enhanced` and `PageSizeOption.Fit`; keep those defaults when a page has no explicit
  filter.
- **W3:** the percent crop lives in `ToolScreen.kt` (`state.cropPercent`, "Trim N% from each edge")
  and calls `ToolViewModel`. Keep that tool as "Advanced" and add the handle-based screen beside it.
- **W4:** `ViewerViewModel` opens through `PdfPageSource.open(file)`, which is platform
  `PdfRenderer` and cannot decrypt, so it returns null and the UI shows "It may be
  password-protected or damaged". The fix is: when open fails, ask `PdfPasswords.isEncrypted`,
  prompt, decrypt into a new library/temp copy, then open that; never feed PDFBox a passwordless
  load. Upstream already has password add/remove in `PdfTools` and `PdfPasswordDeviceTest`.

Rules for every agent:
- Match the existing style: small pure-Kotlin helpers in `core/` or `pdf/`, thin Compose screens,
  no new permissions, no new library, comments that explain *why*.
- Every pure rule gets a JVM test in the existing JUnit setup; no Android-only logic in the helper.
- Edit only the files listed for the workstream; if a shared file must change, keep the change to
  the smallest additive hunk so parallel work does not collide.
- **Do not run Gradle** while other agents are active (one daemon, one build at a time). The lead
  compiles, runs the whole suite and lint after the merge.
- Record the change in `README.md` (feature row) and `TODO.md` (tick + device-check line), plus the
  `PLAN.md` section 7 checklist entry.

## 4. Merge and release sequence

1. **Sync first.** `git switch -c round6-wip`, commit the finished round-6 work there, then
   `git fetch origin` and rebase it onto `origin/main` (1.0.4-rc1) file by file — upstream changed
   the same screens through three releases. Keep the round-6 features, keep upstream's version and
   fixes, run the suite on the merged tree. `main` stays at upstream until that is green.
2. Cut the four workstreams from the merged tree (or from `origin/main` if the round-6 rebase is
   deferred), one branch each, and land W1–W4 in order; after each, `:app:testDebugUnitTest` plus a
   compile.
3. Whole-suite + `:app:lintDebug` + `:app:assembleDebug` once at the end; fix only real findings.
4. Bump to 1.0.5 (or the next RC build), build the APK, and publish with the same install notes,
   signing-key warning and "never run on a phone" caveat as 1.0.3/1.0.4 RC1. Extend
   `docs/1.0.4-phone-checklist.md` (or its successor) with the four new device checks: outline tap,
   review rotate/filter, crop drag, encrypted-file password.
5. Close #2/#3 and comment on #1 with the round-6 + this round's status before the release.

## 5. Risks

- **No device run.** Crop handles, the review grid and the password dialog are gesture- and
  lifecycle-heavy; they can only be proven on a phone. Keep each screen's state in a ViewModel and
  add the device checks above.
- **PDFBox outlines are messy in the wild.** Guard depth/cycles, treat unresolved destinations as
  "no page" rather than crashing, and test with a generated file.
- **Reusing `imagesToPdf` for rotation** could change existing Images-to-PDF behaviour; keep the
  new parameter defaulted so current callers are untouched.
- **Decrypting on import** doubles peak I/O for big files; decrypt into the already-copied target
  and delete on failure, never into memory.
