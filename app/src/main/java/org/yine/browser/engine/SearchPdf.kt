package org.yine.browser.engine

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.withTranslation
import org.yine.browser.data.Address
import org.yine.browser.data.SearchCard
import org.yine.browser.data.SearchPage
import java.io.ByteArrayOutputStream

/** An explicit export of the visible result data. Never ask the hidden document to print. */
internal object SearchPdf {
    private const val WIDTH = 595
    private const val HEIGHT = 842
    private const val MARGIN = 40
    private const val CONTENT = WIDTH - 2 * MARGIN
    private const val BLUE = 0xff2855c7.toInt()
    private const val INK = 0xff15203b.toInt()
    private const val GRAY = 0xff495b79.toInt()

    private fun block(text: String, size: Float, color: Int, lines: Int, bold: Boolean = false): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, CONTENT)
            .setIncludePad(false).setLineSpacing(2f, 1f)
            .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build()
    }

    private fun Canvas.drawAt(layout: StaticLayout, y: Int) {
        withTranslation(MARGIN.toFloat(), y.toFloat()) { layout.draw(this) }
    }

    fun render(search: SearchPage, rows: List<SearchCard>): ByteArray {
        require(rows.isNotEmpty())
        val pdf = PdfDocument()
        return try {
            writePages(pdf, search, rows)
            ByteArrayOutputStream().also(pdf::writeTo).toByteArray()
        } finally {
            pdf.close()
        }
    }

    private fun writePages(pdf: PdfDocument, search: SearchPage, rows: List<SearchCard>) {
        val rule = Paint().apply { color = 0xffdce4f6.toInt() }
        val title = block(search.query, 21f, INK, 1, true)
        val label = block("伊涅   /   原生搜索      ·      " + search.engine.label, 11f, BLUE, 1, true)
        var pageNumber = 0
        var index = 0
        while (index < rows.size) {
            val sheet = pdf.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, ++pageNumber).create())
            try {
                with(sheet.canvas) {
                    drawAt(label, 32)
                    drawAt(title, 57)
                    var y = 104
                    while (index < rows.size) {
                        val row = rows[index]
                        val source = block(Address.originLabel(row.link.url), 10f, BLUE, 1)
                        val heading = block(row.link.title, 14f, INK, 3, true)
                        val snippet = row.snippet.takeIf { it.isNotBlank() }?.let { block(it, 11f, GRAY, 6) }
                        val height = source.height + heading.height + (snippet?.height ?: 0) + 37
                        if (y + height > HEIGHT - 44 && y > 104) break
                        drawRect(MARGIN.toFloat(), y.toFloat(), (WIDTH - MARGIN).toFloat(), y + 0.8f, rule)
                        drawAt(source, y + 12)
                        drawAt(heading, y + 17 + source.height)
                        if (snippet != null) drawAt(snippet, y + 23 + source.height + heading.height)
                        y += height
                        index++
                    }
                    drawAt(block("第 $pageNumber 页", 10f, GRAY, 1), HEIGHT - 32)
                }
            } finally {
                pdf.finishPage(sheet)
            }
        }
    }
}
