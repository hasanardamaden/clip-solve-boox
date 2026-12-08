package com.clipsolve.boox

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Reads and writes the question marks as standard PDF annotations (a "Square" annotation with its
 * own drawn appearance), so any PDF reader, including NeoReader, shows them. Each one is tagged in
 * its /NM entry, so the app only ever touches its own annotations and never the book's content.
 */
object PdfMarks {
    private const val PREFIX = "clipsolve|"
    private val NM: COSName = COSName.getPDFName("NM")

    fun encode(m: Mark): String = String.format(
        Locale.US, "clipsolve|%s|%s|%d|%.5f|%.5f|%.5f|%.5f",
        m.id, m.status.code, m.page, m.l, m.t, m.r, m.b,
    )

    fun decode(s: String?, page: Int): Mark? {
        if (s == null || !s.startsWith(PREFIX)) return null
        val p = s.split("|")
        if (p.size < 8) return null
        val status = Status.of(p[2]) ?: return null
        val l = p[4].toFloatOrNull() ?: return null
        val t = p[5].toFloatOrNull() ?: return null
        val r = p[6].toFloatOrNull() ?: return null
        val b = p[7].toFloatOrNull() ?: return null
        return Mark(p[1], page, l, t, r, b, status)
    }

    private fun load(file: File): PDDocument = PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())

    fun read(file: File): List<Mark> = load(file).use { doc ->
        val out = mutableListOf<Mark>()
        for (i in 0 until doc.numberOfPages) {
            val arr = doc.getPage(i).cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: continue
            for (j in 0 until arr.size()) {
                val d = arr.getObject(j) as? COSDictionary ?: continue
                decode(d.getString(NM), i)?.let { out += it }
            }
        }
        out
    }

    /** What the file should contain afterwards, for checking the saved result. */
    fun expected(marks: List<Mark>, pages: Int): Set<String> =
        marks.filter { it.page in 0 until pages }.map { encode(it) }.toSet()

    fun encodedIn(file: File): Set<String> = read(file).map { encode(it) }.toSet()

    /**
     * Brings the app's annotations on every page in line with [marks]. Only pages whose marks
     * actually changed are touched. Returns true if anything changed.
     */
    fun apply(doc: PDDocument, marks: List<Mark>): Boolean {
        val byPage = marks.groupBy { it.page }
        var changed = false
        for (i in 0 until doc.numberOfPages) {
            val page = doc.getPage(i)
            val existingArr = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray
            val have = mutableSetOf<String>()
            if (existingArr != null) {
                for (j in 0 until existingArr.size()) {
                    val d = existingArr.getObject(j) as? COSDictionary ?: continue
                    val nm = d.getString(NM) ?: continue
                    if (nm.startsWith(PREFIX)) have += nm
                }
            }
            val want = byPage[i].orEmpty()
            if (have == want.map { encode(it) }.toSet()) continue

            val arr = existingArr ?: COSArray().also { page.cosObject.setItem(COSName.ANNOTS, it) }
            for (j in arr.size() - 1 downTo 0) {
                val d = arr.getObject(j) as? COSDictionary ?: continue
                if (d.getString(NM)?.startsWith(PREFIX) == true) arr.remove(j)
            }
            for (m in want) arr.add(build(doc, page, m))
            flagPath(doc, page, arr)
            changed = true
        }
        return changed
    }

    /** For an incremental save, everything from the catalog down to the changed page must be flagged. */
    private fun flagPath(doc: PDDocument, page: PDPage, arr: COSArray) {
        doc.documentCatalog.cosObject.setNeedToBeUpdated(true)
        var node: COSDictionary? = page.cosObject
        var guard = 0
        while (node != null && guard++ < 64) {
            node.setNeedToBeUpdated(true)
            node = node.getDictionaryObject(COSName.PARENT) as? COSDictionary
        }
        arr.setNeedToBeUpdated(true)
    }

    private fun f(v: Float) = String.format(Locale.US, "%.2f", v)

    private fun build(doc: PDDocument, page: PDPage, m: Mark): COSDictionary {
        val crop = page.cropBox
        val rot = ((page.rotation % 360) + 360) % 360
        val w = crop.width
        val h = crop.height
        // Size of the page as displayed (after rotation), in points.
        val wd = if (rot == 90 || rot == 270) h else w
        val hd = if (rot == 90 || rot == 270) w else h

        // Displayed point (from top-left, in points) -> PDF user space.
        fun map(xd: Float, yd: Float): FloatArray {
            val u = xd / wd
            val v = yd / hd
            val x: Float
            val y: Float
            when (rot) {
                90 -> { x = v * w; y = u * h }
                180 -> { x = (1 - u) * w; y = v * h }
                270 -> { x = (1 - v) * w; y = (1 - u) * h }
                else -> { x = u * w; y = (1 - v) * h }
            }
            return floatArrayOf(crop.lowerLeftX + x, crop.lowerLeftY + y)
        }

        val radius = wd * Badges.RATIO
        val x0 = m.l * wd
        val y0 = m.t * hd
        val x1 = m.r * wd
        val y1 = m.b * hd
        val corners = listOf(map(x0, y0), map(x1, y0), map(x1, y1), map(x0, y1))
        val c = map(x1, y0)
        val pad = 2f
        val llx = min(corners.minOf { it[0] }, c[0] - radius) - pad
        val lly = min(corners.minOf { it[1] }, c[1] - radius) - pad
        val urx = max(corners.maxOf { it[0] }, c[0] + radius) + pad
        val ury = max(corners.maxOf { it[1] }, c[1] + radius) + pad
        val bw = urx - llx
        val bh = ury - lly

        fun lx(p: FloatArray) = f(p[0] - llx)
        fun ly(p: FloatArray) = f(p[1] - lly)

        val sb = StringBuilder()
        sb.append("q 1 J 1 j 0 G 0 g ").append(f(max(1f, radius * 0.1f))).append(" w\n")
        if (m.status == Status.REVIEW) sb.append("[").append(f(radius * 0.5f)).append(" ").append(f(radius * 0.4f)).append("] 0 d\n")
        corners.forEachIndexed { i, p -> sb.append(lx(p)).append(' ').append(ly(p)).append(if (i == 0) " m\n" else " l\n") }
        sb.append("h S [] 0 d\n")

        // Badge circle (four Bezier curves).
        val cx = c[0] - llx
        val cy = c[1] - lly
        val k = 0.5523f * radius
        val circle = StringBuilder().apply {
            append(f(cx + radius)).append(' ').append(f(cy)).append(" m\n")
            append("${f(cx + radius)} ${f(cy + k)} ${f(cx + k)} ${f(cy + radius)} ${f(cx)} ${f(cy + radius)} c\n")
            append("${f(cx - k)} ${f(cy + radius)} ${f(cx - radius)} ${f(cy + k)} ${f(cx - radius)} ${f(cy)} c\n")
            append("${f(cx - radius)} ${f(cy - k)} ${f(cx - k)} ${f(cy - radius)} ${f(cx)} ${f(cy - radius)} c\n")
            append("${f(cx + k)} ${f(cy - radius)} ${f(cx + radius)} ${f(cy - k)} ${f(cx + radius)} ${f(cy)} c\n")
        }.toString()
        if (m.status == Status.REVIEW) {
            sb.append("1 g ").append(circle).append("f\n")
            sb.append("0 G ").append(f(max(1f, radius * 0.1f))).append(" w ").append(circle).append("S\n")
            sb.append("0 G ")
        } else {
            sb.append("0 g ").append(circle).append("f\n")
            sb.append("1 G ")
        }
        sb.append(f(max(1f, radius * 0.17f))).append(" w\n")
        for (stroke in Badges.symbol(m.status)) {
            stroke.forEachIndexed { i, (ux, uy) ->
                val p = map(x1 + ux * radius, y0 + uy * radius)
                sb.append(lx(p)).append(' ').append(ly(p)).append(if (i == 0) " m\n" else " l\n")
            }
            sb.append("S\n")
        }
        sb.append("Q\n")

        val ap = doc.document.createCOSStream()
        ap.setItem(COSName.TYPE, COSName.XOBJECT)
        ap.setItem(COSName.SUBTYPE, COSName.FORM)
        ap.setItem(COSName.BBOX, PDRectangle(0f, 0f, bw, bh).cosArray)
        ap.setItem(COSName.RESOURCES, COSDictionary())
        ap.createOutputStream().use { it.write(sb.toString().toByteArray(Charsets.US_ASCII)) }

        val apDict = COSDictionary()
        apDict.setItem(COSName.N, ap)

        val color = COSArray()
        color.add(COSInteger.ZERO)

        val d = COSDictionary()
        d.setItem(COSName.TYPE, COSName.ANNOT)
        d.setItem(COSName.SUBTYPE, COSName.getPDFName("Square"))
        d.setItem(COSName.RECT, PDRectangle(llx, lly, bw, bh).cosArray)
        d.setString(NM, encode(m))
        d.setString(COSName.CONTENTS, "Clip & Solve: " + m.status.label)
        d.setString(COSName.T, "Clip & Solve")
        d.setInt(COSName.F, 4) // print
        d.setItem(COSName.C, color)
        d.setItem(COSName.AP, apDict)
        d.setNeedToBeUpdated(true)
        return d
    }
}
