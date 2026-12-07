# JAScanner

<img src="docs/branding/jascanner-logo.svg" alt="JAScanner launcher logo" width="96">

All-in-one document scanner and PDF toolkit for Android. Original code, built from scratch in Kotlin with Jetpack Compose.

- **App name:** JAScanner
- **applicationId / namespace:** `aktarjabed.com.jaascanner`
- **minSdk:** 32 (Android 12L) · **compileSdk:** 37 · **targetSdk:** 36
- **Language:** Kotlin 2.4.0 (AGP 9.4.0 built-in Kotlin, Compose compiler plugin, KSP for Room)

## Download and update

| What you want | Where to start |
| --- | --- |
| Public signed APK | [JAScanner 1.0.3 pre-release](https://github.com/aktarjabed/JAScanner/releases/tag/v1.0.3) |
| Latest build from this checkout | [JAScanner 1.0.5 preview](https://github.com/aktarjabed/JAScanner/releases/tag/v1.0.5) (`1.0.5`, build 7, debug-signed). [Build from source](#build-from-source). |

JAScanner requires **Android 12L (API 32) or newer**. The public signed 1.0.3 APK uses a different signing key from the published 1.0.2 debug APK and cannot update it in place. This 1.0.5 preview is debug-signed, so it cannot update the signed 1.0.3 (or any RC1 built with the release key). Install the preview on a spare phone or a separate Android user profile, and use sample PDFs. **If Android does not offer Update, stop. Do not uninstall your existing build just to try another one.** Export important PDFs with **Save a copy** and verify they open outside JAScanner. An uninstall removes the app's private library and settings. Also, Android normally blocks installing a lower build number over a higher one.

JAScanner excludes its private library, OCR database, saved signatures and preferences from Android cloud backup and Android device transfer. Manually export the PDFs you need and verify the copies before switching or wiping phones.

## What's new

**Changes in 1.0.5**

- **Contents:** the viewer reads the PDF's own outline and shows it as an indented table of contents; tapping a row jumps to that page.
- **Scan review:** captured pages are shown before saving, with rotate and filter, and the built-in camera adds torch, grid and front/back switching.
- **Visual crop:** the editor draws the page with eight handles; drag them to choose the area and save a copy cropped to it.
- **Password-protected PDFs:** opening, importing or sharing an encrypted PDF asks for its password, then writes a readable copy. The encrypted original is left untouched; permissions-only files are stripped silently.
- **Viewer text selection & comments:** tap **Select** in the viewer to select, copy, highlight, or attach a comment directly to selected text (stored as a PDF Highlight markup annotation).
- **Smaller device APKs:** enabled ABI splits (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) plus `universal`, cutting ~29–33 MB of unused multi-ABI OCR native libraries per device APK.
- This preview is **not yet run on a phone** and is debug-signed, so treat the camera, crop gestures, text selection and password dialog as unverified. Use sample files only.

**Changes in 1.0.4 RC1**

- New launcher, splash and scan-shortcut mark, including a themed Android icon.
- Explicitly excludes app-private data from Android cloud backup and device-to-device transfer.
- Limits each incoming share to 16 PDFs. Imports run one at a time, with up to 32 pending or active requests, a 200 MiB per-file limit and a 400 MiB total read budget per import batch.
- Runs one automatic OCR job at a time and preserves newer manually indexed text.
- Aligns PDFBox Android's Bouncy Castle dependencies on 1.87; PDFBox Android remains on 2.0.27.0.
- Before a wider release, follow the [physical-phone checklist](docs/1.0.5-phone-checklist.md).

**Changes in 1.0.3**

- When privacy settings cannot be read, documents remain hidden, screenshots are blocked, and a Retry button is available.
- A failed built-in camera save retains its pictures for another attempt while the screen stays open. PDFs shared under identical names get independent copies.
- Library imports explain the 200 MiB size limit. Leaving Library clears the selection toolbar and prevents a delayed scanner launch from taking over another tab.
- Settings shows live storage totals and the effective default folder. Radio options have a 48 dp minimum height and sliders expose their labels. PDF print jobs run off the UI thread and check cancellation while copying.
- Page reordering and insertion preserve inherited PDF fonts, page boxes and rotation. Failed ID-card exports retain captured photos, and saved PDFs are kept when follow-up actions fail.
- Rendering and text extraction limit memory use; resource cleanup handles cancellation. JPEG, gallery and OCR text exports report write failures instead of success.

[Quality review of version 1.0.2](docs/reviews/JAScanner-1.0.2-quality-review.pdf) · [All GitHub releases](https://github.com/aktarjabed/JAScanner/releases)

## What it does

| Area | Features |
|---|---|
| Scan | Live edge detection, auto-crop, perspective fix, clean-up filters, multi-page capture up to 500 pages per scan (set in Settings), import from gallery (Google's on-device document scanner), saved as PDF. If Google's scanner is not installed or is out of date, **Scan with this phone's camera** (built-in CameraX fallback, up to 50 pages) takes over automatically. A review grid shows every captured page before saving, with rotate and filter; the built-in camera adds torch, grid and front/back switching |
| ID cards | **ID card scan**: capture front, back and any number of further sides (up to 20), each from the camera or the gallery, straightened by the scanner; save all sides on one A4 page at real card width, or one page per side |
| Library | Grid or list, folders and subfolders (a folder also shows its subfolders' documents), pin documents to the top, favourites, sort, multi-select, rename, delete, search by name **and by text inside scans**. Choose a default folder for new scans in Settings. |
| Read | Fast PDF viewer, finger-anchored pinch-to-zoom and double-tap zoom, zoom buttons, night mode, go-to-page, find-in-document (text layer), **Select** mode to select/copy text, highlight it, or attach a comment to a text selection, icon bottom bar (Pages, Marks, Edit, Text, Read), share icon in the top bar, save a copy, print / save as PDF, open PDFs from other apps ("Open with JAScanner" and "Share to JAScanner"). **Contents** lists the PDF's own outline, and tapping a row jumps to that page |
| Reading mode | Reflows a PDF's real text to fit the screen at a size you choose, with serif/plain and white/sepia/dark paper, and **read aloud** (on-device text-to-speech, pause/resume/stop, 0.8–1.5× speed, a Hindi voice for mostly-Devanagari text) |
| Organise pages | A page-thumbnail grid with drag reorder, move-to-position, rotate, delete and duplicate, saved as a new copy. Jump straight to a page from the viewer |
| Bookmarks and comments | Bookmarks, sticky-note comments, and highlighted text-selection comments stored **inside the PDF itself**, so any reader shows them — add, jump to, and remove from the viewer's Marks panel; comments can also be added directly from viewer text selection or as a drawing-tool mark in the editor |
| Forms | Fill in text boxes, check boxes, radio buttons and single-choice drop-downs of PDF forms, optionally flatten, saved as a new copy |
| Edit existing text | **Edit text** tool: tap a word on a real-text PDF; the app detects its font, size and colours. If the original font already has the new letters (a one-letter change nearly always does) the PDF's own text is changed, so it looks identical. Otherwise the word is covered and redrawn in a matching font, or in a handwriting-style font (Cursive, Casual) if you choose |
| Edit and sign | Pen with three widths, freehand highlighter, box highlight, line, arrow, rectangle, ellipse, white-out box, sticky note, typed text (colour, size, typeface incl. Cursive and Casual handwriting styles, today's date, recently typed text one tap away), drawn signature (kept for reuse), your own pictures (logo, stamp, photo), **Select** to move, resize or delete a single mark after placing it, undo and redo, pinch-to-zoom, and **Crop** with eight drag handles. Saved as a **new copy**; the original is never changed |
| Organise | Merge, extract pages, split into equal parts or into named page ranges, rotate pages, reorder pages (drag in the page grid, or type the new order), insert blank pages, insert pages from another document, trim margins, delete pages |
| Convert | Images to PDF: A0 to A6, US Letter or match each picture; reorder or remove single pictures; clean-up filters (Enhanced, Grayscale, Black and white that copes with shadows, Lighten, Magic colour, Strong contrast). PDF to JPEG images (share or save to gallery) |
| Shrink and protect | Compress, in two modes — **keep text** (re-compresses only the pictures inside the PDF; real text stays real, selectable text) or **smallest** (the original approach: every page becomes a picture) — add password (AES-128), remove password (when you know it), watermark in text or your own picture, stamped once or **repeated across the whole page**. Open a password-protected PDF by entering its password; JAScanner asks on open, import and share, stores a readable copy, and leaves the encrypted original alone |
| OCR | On-device text recognition (Latin and Devanagari scripts): copy, share, save `.txt`, make a scan searchable in the library, or **save a searchable PDF copy** with the recognised text hidden under each scanned page (selectable and searchable in any PDF reader; pages that already have real text are left alone) |
| QR and barcodes | Scan any code, create QR codes and share them as pictures |
| Security | Optional fingerprint / face / screen-lock gate with a configurable delay (immediately, 30 seconds, 1 or 5 minutes), hide app preview and block screenshots |
| Comfort | JAScanner's own branded colour scheme by default (light and dark), with an opt-in "Match my wallpaper" switch for Material You, light/dark/system theme, a splash screen, home-screen shortcut "Scan document" |

## Privacy

- JAScanner declares exactly one runtime permission: **Camera**. It is asked for only when you open the built-in camera fallback, never at launch and never in the background. The normal scan button uses Google's own scanner, which asks for camera access itself. There is **no storage permission** (the system photo/file picker is used instead) and JAScanner's own code opens **no internet connection** and uploads nothing. The merged manifest still contains `INTERNET`, declared by ML Kit's **datatransport** telemetry library that ships with Google's document scanner, and `ACCESS_NETWORK_STATE`, declared by that library and by AndroidX Media3 (used for CameraX video). `AndroidManifest.xml` explains each of these, and it explicitly removes the Advertising ID permission (`tools:node="remove"` on `com.google.android.gms.permission.AD_ID`) in case a Play-services library tries to merge it in, since JAScanner has no ads or analytics to attribute. The same explanation, in plain language, is in the app under Settings > Privacy & permissions.
- No ads, no accounts, no in-app purchases, and no analytics code of its own.
- **Google's ML Kit telemetry is real and is on by default.** ML Kit's `datatransport` uploader (CCT) ships with the document scanner, registers its backend in the merged manifest (``backend:com.google.android.datatransport.cct.CctBackendFactory``), starts ML Kit's component runtime at app start (`MlKitInitProvider`), and ML Kit's bundled logging options have firelog enabled; each logged event is queued as `Event.ofTelemetry` and uploaded to `firebaselogging.googleapis.com` by a JobScheduler job. Google's [ML Kit terms](https://developers.google.com/ml-kit/terms) and [data disclosure](https://developers.google.com/ml-kit/android-data-disclosure) describe the payload as device and app information, per-installation identifiers, performance metrics, event types and error codes; Google states that images, video and text inputs and their outputs stay on-device. Neither document offers an opt-out, and no opt-out flag was found in the bundled ML Kit classes. This comes from reading the merged manifest and the library bytecode; network traffic from the uploader has not been measured on a device or emulator.
- Files stay in the app's private storage until you share or save them. Nothing is uploaded by JAScanner.
- When App lock is on, Settings > Privacy & permissions has a "Lock after being away for" choice: immediately, 30 seconds, 1 minute or 5 minutes. A PDF shared to JAScanner while locked is queued; its import starts only after you unlock. App Lock controls access to the app UI; it does not encrypt the Library by itself.
- Scanning and the barcode scanner normally come from **Google Play services** (on-device modules that Play services may download on first use); text recognition uses ML Kit. Those Google components follow Google's own privacy practices, which this project cannot change. On a phone without Google Play services, document scanning falls back to JAScanner's built-in camera; that fallback takes an ordinary photo and applies the Enhanced filter, without Google's edge detection or perspective correction. OCR and barcode scanning still need the Google modules, while importing and editing PDFs work without them.

## Build from source

1. Install an Android Studio version that supports AGP 9.4.0 and Android SDK Platform 37. The RC1 command-line build was verified with JDK 21.
2. *File > Open* the `JAScanner` folder. Android Studio downloads Gradle 9.6.0 from `gradle/wrapper/gradle-wrapper.properties` and syncs; the Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar`) is included.
3. From the repository root, run `./gradlew :app:testDebugUnitTest :app:assembleDebug`. ABI splits write per-ABI APKs (such as `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`) alongside `app-universal-debug.apk`.
4. To install over USB on an Android 12L or newer device with debugging enabled, run `adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk` (matching your device ABI, or `app-universal-debug.apk`). Android requires matching signing keys for an in-place update.

### Free Termux build (no Android Studio)

On an aarch64 Android device with Termux, `dev-tools/setup-termux.sh` installs a free toolchain:
Termux's OpenJDK 21 and native aarch64 `aapt2`, the Android SDK command-line tools, platform 37
and build-tools 37. It writes `local.properties` and the user-level Gradle setting that replaces
AGP's x86-64 `aapt2` (which cannot run on an Android host). Everything is installed outside the
repository (`$PREFIX` and `~/android-sdk`) and the script can be run again safely.

```sh
bash dev-tools/setup-termux.sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

To install the APK on the same phone, copy it to **Downloads** and open it with the **Files** app.

## Validation

| Check | Result for 1.0.5 |
| --- | --- |
| Gradle JVM tests | 232 passed, 0 failed, 0 skipped. |
| Android lint | 0 errors, 25 warnings in `lintDebug`. |
| Android build | Debug APKs built with ABI splits (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, `universal`) for version 1.0.5, versionCode 7. |
| APK checks | Android debug signature verified; ABI-split reduction (`73 MB` `arm64-v8a` vs `102 MB` `universal`) and manifest/ELF posture checked via REA. |
| PDF checks | JVM tests cover password rules, decrypt round-trips, outline parsing, scan-review state, crop geometry, and viewer text selection + highlight/comment PDFBox markup annotations across page rotations. Encrypted files, text-selection gestures, and visual crop were not opened or dragged on a device. |
| Physical phone | Pending for 1.0.5; no Android device is available here. |

To reproduce the build checks from the repository root:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest
./gradlew :app:assembleRelease :app:lintVitalRelease
```

With an Android device connected, run the Android tests with `./gradlew :app:connectedDebugAndroidTest`. Use a separate test device or profile if the signed app is already installed; a different debug signature can prevent installation. The [physical-phone checklist](docs/1.0.5-phone-checklist.md) covers the APK upgrade, camera, App Lock, OCR, exports, outline, scan review, crop and encrypted files.

The [audit](AUDIT.md) records earlier PDF checks and reliability fixes. The [fix plan](FIX_PLAN.md) and [tracking issue](https://github.com/aktarjabed/JAScanner/issues/1) cover remaining work. See also the [feature comparison](COMPARISON.md).

## Known limits

- The custom branded colour scheme (`ui/theme/Color.kt`) was hand-authored following Material 3's tonal-role conventions, not generated by Material Color Utilities or checked with a contrast-auditing tool, so it has not been verified against WCAG contrast ratios in every role combination. The splash screen, the pill-shaped search bar, the centred home top bar and the grouped settings cards have not been verified on a physical device for RC1.
- Page counts: JAScanner asks the Google scanner for up to 500 pages; Google may enforce a lower limit on some devices (not verified). If so, scan in several sessions and use Merge. OCR indexing now covers up to 500 pages but stores at most 400,000 characters per document. Images to PDF accepts any number of pictures ("From files" has no cap; the gallery picker may cap each pick at about 100, repeat with Add more).
- The editor has no cap on marks, edits or pages, only the phone's memory. Very long sessions on a 500-page file are untested.
- Edit text: only words in real text (not scans), one word at a time, horizontal text. In-place editing needs a plain page content stream and letters the font already contains; the fallback is a flat-colour cover, which shows on photos or gradients and leaves the old text inside the file. Complex scripts are not shaped in fallback text. Handwriting styles come from the phone's own fonts (Android's cursive and casual families) and are drawn as pictures, not selectable text.
- The editor remembers colours, widths, typeface and recent text on this phone only; Settings has a button to forget it. Unsaved marks are not auto-saved.
- Select picks up marks placed in the current editor session, not annotations or form fields already inside the PDF. Moving and resizing happen before Save; undo and redo still step through whole marks (add/remove), so a move or resize is not separately undoable.
- Text recognition covers Latin and Devanagari scripts only.
- White-out only covers content; the text underneath stays inside the file, so it is not secure redaction. Use the **Redact** tool in the editor for permanent redaction (rasterizes the page and strips underlying text).
- Two-finger pinch-to-zoom anchors on the finger midpoint, and double-tap toggles 1×/2× zoom in the viewer and Scroll mode; drawing needs one finger (two fingers zoom).
- Form filling covers text boxes, check boxes, radio buttons and single-choice lists. Multi-select lists, push buttons and signature fields are shown but cannot be changed. Text in scripts other than Latin may not display in filled fields.
- Reorder: the page-organiser grid supports drag and drop (with basic edge auto-scroll; "Move to" is faster for long jumps) and the old typed-order tool is still there for quick cases.
- OCR can now embed an invisible, selectable text layer into the PDF ("Save a searchable PDF copy"), as well as just indexing the text for library search. It only adds the layer to pages that don't already have real text, and the line boxes are axis-aligned rectangles (no per-character shaping), so very skewed scans will have a text layer that is searchable but not pixel-perfectly aligned.
- Compress has two modes: "Keep text" re-compresses only the pictures and leaves real text as real text (a PDF with no pictures will not shrink this way); "Smallest" is the old behaviour — every page becomes a picture, so any existing text layer is dropped and OCR re-runs automatically if enabled.
- Bookmarks are rewritten as a flat list from what JAScanner reads back each time a bookmark is added or removed, so another reader's bookmark colours or expanded/collapsed state are not preserved (the title, page and nesting level are).
- Read aloud uses the phone's installed text-to-speech voices; a phone with none installed, or none for the detected language, shows a message rather than silently failing.
- Navigation state is not restored after the system kills the app in the background; the library always is.

## Originality

The feature list was drawn from the public Play Store descriptions of PDF-reader and document-scanner apps (Adobe Acrobat Reader and Document Scanner – PDF Creator). No code, assets, names or branding were copied, nothing was decompiled, and no third-party app was modified. The launcher icon is an original vector drawing.
