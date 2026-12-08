# Snap Note for BOOX

A floating bubble for Onyx BOOX: tap it, cut out part of the screen, and write under it with the fast BOOX pen.

1. **Quick tile "Snap bubble"** switches the bubble on/off.
2. **Tap the bubble**: screenshot → drag a box around what you need.
3. **Note page**: your cut-out on top, writing space below. Fast Onyx pen; eraser end erases; Undo / Clear.
4. **Template**: pick any PDF (lined, grid…) as the writing paper. It's copied into the app and remembered; multi-page PDFs let you choose the page.
5. **‹ Back** returns to the app you were in. The note stays (hold the bubble to reopen it) until your next snip replaces it.

## Setup on the BOOX

1. Install `SnapNote.apk` from the newest build on the **Releases** page.
2. Open Snap Note → **Open Accessibility settings** → turn on **Snap Note bubble**. It hosts the bubble and takes the screenshot. It reads nothing else from the screen.
   - Greyed out / "Restricted setting" (Android 13+): App info → ⋮ → **Allow restricted settings**, then retry.
3. Add the **Snap bubble** quick tile (the app's **Add quick tile** button on Android 13+, otherwise edit your quick settings). If your control center has no spot for it, the app's **Bubble: on/off** button does the same.
4. If the bubble vanishes on its own, turn off app freezing / allow background running for Snap Note in the BOOX app settings.

Android 11+ takes screenshots directly. Android 9–10 asks once to allow screen recording, and the bubble reuses that permission until you switch it off.

## Tech

Kotlin, plain Android views, minSdk 28. Accessibility overlay + `takeScreenshot` (MediaProjection on Android 9–10). Fast pen via the Onyx SDK (`onyxsdk-pen` 1.5.9 `TouchHelper`), with plain touch drawing as a fallback; if the fast pen ever crashes it switches itself off ("Fast pen: off" in the toolbar turns it back on). Templates are rendered with Android's `PdfRenderer`. Each push builds the APK on GitHub Actions and publishes it as a release.
