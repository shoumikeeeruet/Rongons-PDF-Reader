package com.rongon.pdfreader.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.pdf.PrintedPdfDocument
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/** Special value in a page list meaning "print an empty sheet". */
const val BLANK_PAGE = -1

data class PrintOptions(
    val dpi: Int,
    val grayscale: Boolean,
    val fitToPage: Boolean,
    val autoRotate: Boolean,
)

/**
 * Prints an exact list of pages (0-based, BLANK_PAGE for an empty sheet) from a PDF.
 * Each page is rendered at the chosen DPI and placed on the paper picked in the system print screen.
 */
class PdfPrintAdapter(
    private val context: Context,
    private val uri: Uri,
    private val jobName: String,
    private val pages: List<Int>,
    private val options: PrintOptions,
) : PrintDocumentAdapter() {

    private var attributes: PrintAttributes? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        attributes = newAttributes
        val safeName = jobName.replace(Regex("[^A-Za-z0-9._ -]"), "_")
        val info = PrintDocumentInfo.Builder("$safeName.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(pages.size)
            .build()
        callback.onLayoutFinished(info, newAttributes != oldAttributes)
    }

    override fun onWrite(
        pageRanges: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        val attrs = attributes
        if (attrs == null) {
            callback.onWriteFailed("Print layout is missing")
            return
        }
        Thread {
            val document = PrintedPdfDocument(context, attrs)
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                val opened = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IOException("Cannot open the PDF")
                pfd = opened
                val r = PdfRenderer(opened)
                renderer = r
                val written = ArrayList<Int>()
                for (i in pages.indices) {
                    if (cancellationSignal?.isCanceled == true) {
                        main.post { callback.onWriteCancelled() }
                        return@Thread
                    }
                    if (!inRanges(i, pageRanges)) continue
                    val page = document.startPage(i)
                    val src = pages[i]
                    if (src >= 0 && src < r.pageCount) drawPdfPage(r, src, page)
                    document.finishPage(page)
                    written.add(i)
                }
                FileOutputStream(destination.fileDescriptor).use { document.writeTo(it) }
                val ranges = toRanges(written)
                main.post { callback.onWriteFinished(ranges) }
            } catch (e: Throwable) {
                main.post { callback.onWriteFailed(e.message ?: "Printing failed") }
            } finally {
                try { document.close() } catch (_: Exception) {}
                try { renderer?.close() } catch (_: Exception) {}
                try { pfd?.close() } catch (_: Exception) {}
            }
        }.start()
    }

    private fun inRanges(index: Int, ranges: Array<out PageRange>): Boolean =
        ranges.any { it == PageRange.ALL_PAGES || (index >= it.start && index <= it.end) }

    private fun toRanges(list: List<Int>): Array<PageRange> {
        if (list.isEmpty()) return arrayOf(PageRange.ALL_PAGES)
        val out = ArrayList<PageRange>()
        var start = list[0]
        var prev = list[0]
        for (k in 1 until list.size) {
            val v = list[k]
            if (v == prev + 1) {
                prev = v
            } else {
                out.add(PageRange(start, prev))
                start = v
                prev = v
            }
        }
        out.add(PageRange(start, prev))
        return out.toTypedArray()
    }

    private fun drawPdfPage(renderer: PdfRenderer, index: Int, page: PdfDocument.Page) {
        val content = page.info.contentRect
        val cw = content.width().toFloat()
        val ch = content.height().toFloat()
        val src = renderer.openPage(index)
        try {
            val pw = src.width.toFloat()
            val ph = src.height.toFloat()
            val rotate = options.autoRotate && ((pw > ph) != (cw > ch))
            val boxW = if (rotate) ph else pw
            val boxH = if (rotate) pw else ph
            val scale = if (options.fitToPage) min(cw / boxW, ch / boxH) else max(cw / boxW, ch / boxH)
            val drawW = pw * scale // size in points (1/72 inch), before rotation
            val drawH = ph * scale
            val bmpW = (drawW / 72f * options.dpi).toInt().coerceIn(1, 5000)
            val bmpH = (drawH / 72f * options.dpi).toInt().coerceIn(1, 5000)
            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            src.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (options.grayscale) {
                paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            }
            val canvas = page.canvas
            canvas.save()
            canvas.clipRect(content)
            canvas.translate(content.left + cw / 2f, content.top + ch / 2f)
            if (rotate) canvas.rotate(90f)
            canvas.drawBitmap(bmp, null, RectF(-drawW / 2f, -drawH / 2f, drawW / 2f, drawH / 2f), paint)
            canvas.restore()
            bmp.recycle()
        } finally {
            src.close()
        }
    }
}
