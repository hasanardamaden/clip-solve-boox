# Clip & Solve for BOOX

Clip questions out of a PDF book and solve them on your own grid paper with the fast BOOX pen. Your PDFs are only read, never changed.

1. **Open book**: pick your book PDF.
2. **Drag a box** around a question (pen or finger). The solving page opens.
3. **Solve** with the pen on your background (your own grid PDF, picked with **Background**; it is only read, never changed). The eraser end of the pen removes strokes. Writing is scratch and isn't saved.
4. Pick **Couldn't solve**, **Look again** or **Solved** (or nothing), then **‹ Next question**.

**Your PDFs are never changed.** Both the book and the background are opened read-only; the app never writes or re-saves them. The marks (a box with ✓ solved, ✗ couldn't solve, or ↻ look again) live only inside the app. Tap a marked box to reopen the question or change its mark; choose nothing to remove it.

If the app ever closes unexpectedly, it shows the error on the next start with a **Copy** button. If that happened while writing, it switches to normal drawing ("Fast pen: off" on the solving page) so it keeps working.

Page turns: the ‹ › buttons, a quick sideways finger swipe, or tap the page number to jump.

## Install

Each push to `main` builds the app on GitHub. Open the **Releases** page on your BOOX, download `ClipSolve.apk` from the newest build, open it and allow installing from this source. New builds install over the old one.

## Tech

Kotlin, plain Android views. Fast pen via the Onyx SDK (`onyxsdk-pen` 1.5.9 `TouchHelper`, set up the same way as the Notable app). Pages are rendered read-only with Android's `PdfRenderer`.
