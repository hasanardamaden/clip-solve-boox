# Snap Note for BOOX

A floating bubble for Onyx BOOX: tap it, cut out part of the screen, and write under it with the fast BOOX pen.

1. **Quick tile "Snap bubble"** switches the bubble on/off (no screen opens). The **Snap bubble** app icon does the same, for control centers that only take apps.
2. **Tap the bubble**: screenshot → drag a box around what you need.
3. **Note**: your cut-out on top, writing pages below. Swipe with a finger to scroll; reaching the end adds a new page. Fast Onyx pen; eraser end erases; Undo / Clear.
4. **Template**: pick any PDF (lined, grid…) as the writing paper; every page uses it. It's copied into the app and remembered; multi-page PDFs let you choose the page.
5. **Ask AI** sends two kinds of pictures to Float AI: the original cut-out, and your whole note (cut-out, paper and writing; one picture per screen of note). Float AI pastes them into the AI chosen in its Settings (Gemini, Claude or ChatGPT with an updated Float AI) with the prompt chosen in its Settings → *Pictures shared to Float AI*, and sends it if that prompt sends automatically. Without Float AI you can pick any app to share to.
   **Quick AI** does the same in the background: Float AI's window stays closed (its bubble starts if it isn't running), the prompt is always sent, and the AI bubble shows ✓ with a preview when the answer is ready.
6. **‹ Back** returns to the app you were in. Every note is saved; a new snip starts a new note. Hold the bubble to reopen the last one.
7. Opening Snap Note goes straight to your latest note. The note's toolbar uses symbols (hold one to see its name): ← back to your app, ‹ / › older / newer note (with its position, e.g. 4 / 12), notes list, Ask AI (speech bubble "AI"), Quick AI (speech bubble with a bolt), undo, clear (eraser), template (lined page), fast pen (black when on), delete this note (bin, asks first; then the newer or older note opens), settings (gear).
8. **Notes** (note toolbar, or *Saved notes* on the setup screen) lists all saved notes, newest first. Tap one to continue it. To delete: **Select** (or hold a note), tick them (or **Select all**), **Delete**.

With Float AI running, Snap Note's fast pen leaves Float AI's bubble and answer note alone (pen taps reach them) and pauses while Float AI's window or crop screen is open.

## BOOX improvements

This branch keeps the same toolbar and gestures. Writing, erasing, undo and clear schedule a save after 1.5 seconds. Leaving a note queues any remaining edits immediately. Saves keep the original ink format. Scrolling and erasing skip unrelated strokes. Each AI share uses a separate set of images, so one question cannot overwrite the previous share while it is being read.

For this branch, open **GitHub Actions → Build APK → Artifacts** to get the test build. The public release stays unchanged.

## Setup on the BOOX

1. Install `SnapNote-build-N.apk` from the newest build on the **Releases** page (installs over older versions). The app's main screen shows which build is installed.
2. Open Snap Note → **Allow display over other apps** → switch it on for Snap Note.
3. Add the **Snap bubble** quick tile (the app's **Add quick tile** button on Android 13+, otherwise edit your quick settings). If your control center has no spot for it, the app's **Bubble: on/off** button does the same.
4. First tap on the bubble: Android asks to start screen capture → **Start now**. Only the part you cut out is kept.
   - **Recommended: install [Capture Core](https://github.com/hasanardamaden/core-app).** It holds one screen capture for Snap Note and Float AI, so neither stops the other's and "Start now?" is asked once (again only if Capture Core was closed). Without it, Snap Note uses its own capture as before.
5. If the bubble vanishes on its own, turn off app freezing / allow background running for Snap Note in the BOOX app settings.

No Accessibility permission is needed.

## Tech

Kotlin, plain Android views, minSdk 28, targetSdk 33 (so Android 14+ doesn't ask for screen capture before every snip). The bubble is a `TYPE_APPLICATION_OVERLAY` window owned by a foreground service; screenshots come from Capture Core when it's installed (bound `Messenger` service, frames in `SharedMemory`), otherwise from Snap Note's own `MediaProjection` screen mirror that keeps only its newest frame. Fast pen via the Onyx SDK (`onyxsdk-pen` 1.5.9 `TouchHelper`), with plain touch drawing as a fallback; if the fast pen ever crashes it switches itself off ("Fast pen: off" in the toolbar turns it back on). Templates are rendered with Android's `PdfRenderer`. Each push builds the APK on GitHub Actions and publishes it as a release.
