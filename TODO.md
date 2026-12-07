# JAScanner — master TODO (rechecked 2 Dec 2026)

Living checklist. `[x]` means the code is present **and** the JVM suite and debug build pass.
`[~]` means the code exists but nothing in the app can reach it yet. `[ ]` is still open.
Anything that needs a real phone is listed separately and stays unticked until it has run on one.

## 0. Where this stands

- The round-6 work that was cut off on 23 Nov (free-usage limit, mid-edit in `TextSnapTest.kt`)
  was finished here and rebased onto `origin/main` (1.0.4-rc1). The four follow-up workstreams
  (outline, scan review, visual crop, password-protected PDFs) are merged on `round6-wip`.
- The suite is **225 tests with 0 failures**, `:app:lintDebug` reports 0 errors and 25 warnings,
  and the debug APK builds as **1.0.5** (versionCode 7).
- The earlier recheck (25 Nov) had already repaired the broken `RedactMark` preview branch and the
  wrong `PdfPageNumbersTest` expectation, corrected `TODO.md`, and fast-forwarded local `main` to
  `origin/main` (`3e17a01`).
- Everything below is committed on `round6-wip`; `main` is still at upstream 1.0.4-rc1.
- The PDF-level helpers are now reachable from the UI; the device-only checks still cannot be done
  in Termux and stay unticked.

## 1. Round-6 P2 features (now implemented and wired)

- [x] **`RedactMark` + secure redaction tool** — `pdf/PdfEditor.kt` (new mark type, redaction before
      drawing, `RedactMark` excluded from normal drawing), `pdf/PdfRedact.kt` (render page, paint
      boxes black, replace the page as a picture; DPI is capped at `MAX_PIXELS` so A0 pages do not
      try to allocate a quarter-gigabyte bitmap), `pdf/RedactGeometry.kt`, and a **Redact** drag tool
      in `ui/editor/EditorScreen.kt`. Saved boxes are permanently removed, not merely covered.
- [x] **Recolour a placed mark** — the Select toolbar shows colour swatches for marks that have a
      colour; `EditorViewModel.recolourSelected()` calls `MarkStyle.recolour()`.
- [x] **Text-snapped highlight / underline / strikeout** — **Text highlight**, **Underline** and
      **Strikeout** toolbar tools tap a real word and use `TextSnap` geometry instead of the finger
      box. The word cache is invalidated after an in-place text edit.
- [x] **Page numbers, headers, footers and Bates numbering** — `ToolKind.PageNumbers` with a full
      tool screen (`ui/tools/ToolScreen.kt`) and execution (`ToolViewModel`), backed by
      `PdfPageNumbers`. Supports `{n}`/`{total}`, nine positions, start number, zero-padding for
      Bates sequences, font size, margin and a page subset.
- [x] **Per-page clear** — Select → **Clear page...** asks for one page number and removes every mark
      on it (with an explicit warning that it cannot be undone).
- [x] **Finger-anchored pinch zoom and double-tap zoom** — `ui/components/Pinch.kt` now reports the
      midpoint as well as the scale, and the editor/viewer keep that point under the fingers. A
      double tap toggles 1×/2× in the viewer and in the editor's Scroll tool.
- [x] **Accessibility semantics** — colour swatches announce their position and selected state; form
      radio rows announce the field name, option and selected state with a radio role.
- [x] **`MarkStyle`, `TextSnap`, `PdfPageNumbers`, `RedactGeometry` tests** — 19 new JVM tests in
      `MarkStyleTest`, `TextSnapTest`, `PdfPageNumbersTest` and `RedactGeometryTest`.
- [x] **Visual crop with handles** — `ui/editor/CropScreen.kt` draws the page with eight corner/edge
      handles and a dimmed outside area; `core/CropRect.kt` clamps to the page, refuses a crop under
      2% and maps the on-screen rectangle back through /Rotate. The percentage tool is still listed
      under Home → Tools.
- [x] **Table of contents view** — `pdf/PdfOutline.kt` parses the outline (nesting, named
      destinations, missing targets) and `ui/outline/OutlineScreen.kt` shows it indented; tapping a
      row opens that page.
- [x] **Password-protected PDFs** — `pdf/PdfPasswords.kt` detects encryption, asks for the password
      on open, import and outside shares, and writes a decrypted library copy without touching the
      original. Permissions-only PDFs (empty user password) are stripped silently.

- [x] **Viewer text selection, copy & comment on selection** — `pdf/TextSelection.kt`, `PdfNotes.addTextHighlight()`, `ViewerViewModel` word caching & selection range, and `ViewerScreen` **Select** mode (`Copy`, `Highlight`, `Comment`, `Clear`).
- [x] **ABI-split APK optimization** — `splits.abi` in `app/build.gradle.kts` (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, `universal`).

## 2. Residual fixes (previously ticked but not done) — all done

- [x] **Form save and load rethrow `CancellationException`** — `ui/form/FormViewModel.kt`.
- [x] **Unused `saving` flag removed from `SignatureDialog`** — `ui/editor/SignatureDialog.kt`.
- [x] **Card-scan gallery launch wrapped** — a failed launch resets the guard and reports it,
      instead of leaving every button disabled (`ui/cards/CardScanScreen.kt`).
- [x] **Failed card save clears dead side paths** — `CardScanViewModel.save()` clears the state's
      photo references after deleting the cached files, so a retry cannot use deleted paths.
- [x] **Home scan/import callbacks do not navigate from another screen** — `AppViewModel.pushIfCurrent`
      keeps Home in the back stack and only pushes the viewer when Home is still on top
      (`ui/home/HomeScreen.kt`).
- [x] **Disabling App lock requires authentication** — `ui/settings/SettingsScreen.kt` prompts for
      fingerprint/face/screen lock before turning it off, as well as before turning it on.
- [x] **App-wide document-write lock** — `AppContainer.contentMutex`; `ViewerViewModel` uses it
      instead of a per-viewer mutex, so two open viewers cannot overwrite each other's bookmark or
      comment changes.
- [x] **Word cache invalidated after an in-place text edit** — `EditorViewModel.confirmEdit()`.
- [x] **Editor-memory write failures reported** — `EditorViewModel.persist()` catches failures and
      reports once without affecting the marks.
- [x] **`AppContainer` owns the shared mutex** — present.

## 3. Audit issues (GitHub #1–#26)

- [~] **#2** compileSdk 37 — present. Close after a clean sync.
- [~] **#3** Gradle wrapper — tracked.
- [x] **#4** Desktop harness fails on compiler errors (closed).
- [x] **#5** Lock-screen bypass — `BiometricPrompt` gates unlock and now also gates disabling App
      lock.
- [x] **#6** DataStore failure fallback.
- [x] **#7** Bookmark/comment write race — app-wide `AppContainer.contentMutex`.
- [x] **#8** Rotated word boxes.
- [x] **#9** Scan double-tap guard.
- [x] **#10** Data layer transactions + `%PDF-` detection.
- [x] **#11** Card scan leaks/state — cache/cancellation handled and failed-save state cleared.
- [x] **#12** OCR restart race / picture text / language changes.
- [x] **#13** Editor races — cancellation rethrown; word cache invalidated.
- [x] **#14** Print adapter honours page ranges.
- [x] **#15** PDF robustness.
- [x] **#16** Viewer search/dialog/unreadable state.
- [x] **#17** Library selection/folder copy/search failure.
- [x] **#18** Tool validation, Move-to errors, form copy, orphan output.
- [x] **#19** External intents.
- [x] **#20** Settings failures + configurable lock grace.
- [x] **#21** Bulk share, guarded text share, scanner guards.
- [x] **#22** Accessibility semantics — editor swatches and form radios now announce state.
- [x] **#23** Unicode/numeric edge cases (closed).
- [x] **#24** Documentation drift (closed).
- [x] **#25** Test gaps (closed).
- [x] **#26** App-scoped save navigation — Home callbacks use `pushIfCurrent`.

## 4. Build and test evidence (6 Dec 2026)

| Check | Result |
|---|---|
| `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | **225 tests, 0 failures**; lint **0 errors, 25 warnings**; debug APK built |
| `./gradlew :app:assembleDebug` output | `app/build/outputs/apk/debug/app-debug.apk` (106 MB) |
| APK signature and alignment | Android debug certificate; 16 KiB ZIP alignment checked |
| APK version | **1.0.5 / versionCode 7** |

These prove the Kotlin compiles and the pure logic tests pass. They do **not** prove the Android/PDF
runtime behaviour on a device. In particular, redaction, page numbers and the new gestures have
never been run against a real document or phone.

## 5. Device verification (cannot be done in Termux)

- [ ] Install the debug APK and run the `PLAN.md` section 7 smoke plan.
- [ ] Scan → save → reopen; every editor tool once; form fill; app lock; share and print.
- [ ] Rotated-page word box tap test on a real rotated PDF.
- [ ] Redaction: confirm text under a redacted box cannot be selected or copied in another reader,
      and check memory on a very large page.
- [ ] Page numbers on A4, Letter and rotated pages, including a zero-padded Bates sequence.
- [ ] Pinch/double-tap zoom in Viewer and Editor, checking the point under the fingers stays put.
- [ ] TalkBack pass over Library, Viewer, Editor and Settings.
- [ ] Confirm the merged manifest still declares only Camera as JAScanner's own runtime permission.
- [ ] Outline: open a PDF with a nested outline, tap a child row and confirm it lands on the right page; try a broken destination.
- [ ] Scan review: capture three pages, rotate one and apply a filter, then save and confirm the order and appearance.
- [ ] Visual crop: drag a corner and an edge handle, check the crop cannot fall below 2%, rotate the page and repeat.
- [ ] Encrypted PDF: open, import and share a password-protected sample; check a wrong password keeps the prompt, a right one creates a readable copy, and the original stays encrypted.
