# Clip & Solve for BOOX

Clip questions out of a PDF book and solve them on your own grid paper with the fast BOOX pen.

1. **Open book**: pick your book PDF.
2. **Drag a box** around a question (pen or finger). The solving page opens.
3. **Solve** with the pen on your background (your own grid PDF, picked with **Background**; it is only read, never changed). The eraser end of the pen removes strokes. Writing is scratch and isn't saved.
4. Pick **Couldn't solve**, **Look again** or **Solved** (or nothing), then **‹ Next question**.

The mark is drawn into the book PDF as an annotation: a box with a badge (✓ solved, ✗ couldn't solve, ↻ look again, with a dashed box). So you see it in NeoReader and any other PDF reader. Tap a marked box in the app to reopen the question or change its mark; choose nothing to remove it.

Before the first change to a book, an untouched copy is kept in `Android/data/com.clipsolve.boox/files/backups/`.

Page turns: the ‹ › buttons, a quick sideways finger swipe, or tap the page number to jump.

## Install

Each push to `main` builds the app on GitHub. Open the **Releases** page on your BOOX, download `ClipSolve.apk` from the newest build, open it and allow installing from this source. New builds install over the old one.

## Tech

Kotlin, plain Android views. Fast pen via the Onyx SDK (`onyxsdk-pen` `TouchHelper`). Pages are rendered with Android's `PdfRenderer`, and marks are written with PdfBox-Android as tagged `Square` annotations with their own appearance (incremental save, checked by re-reading before the book file is replaced).
