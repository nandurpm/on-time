package dev.ontime.reports

import android.graphics.*
import android.graphics.pdf.PdfDocument
import java.io.OutputStream
import java.util.Locale

internal fun writePdf(report: PeriodReport, output: OutputStream) {
    val pdf = PdfDocument()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var page: PdfDocument.Page? = null
    var number = 0
    var y = 0f
    val ink = Color.rgb(22, 43, 67)
    val navy = Color.rgb(19, 49, 79)
    val muted = Color.rgb(65, 87, 107)
    val pale = Color.rgb(234, 243, 249)
    val stripe = Color.rgb(245, 249, 252)
    val rule = Color.rgb(207, 219, 230)
    val white = Color.WHITE
    val left = 28f
    val right = 814f
    val bottom = 550f

    fun text(value: String, x: Float, baseline: Float, size: Float, bold: Boolean = false, color: Int = ink) {
        paint.color = color
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        paint.textSize = size
        page!!.canvas.drawText(value, x, baseline, paint)
    }

    fun rectangle(x1: Float, y1: Float, x2: Float, y2: Float, color: Int) {
        paint.color = color
        page!!.canvas.drawRect(x1, y1, x2, y2, paint)
    }

    fun line(y: Float) {
        paint.color = rule
        page!!.canvas.drawLine(left, y, right, y, paint)
    }

    fun begin(section: String) {
        page?.let(pdf::finishPage)
        page = pdf.startPage(PdfDocument.PageInfo.Builder(842, 595, ++number).create())
        rectangle(0f, 0f, 842f, 6f, navy)
        text("ON TIME  /  ATTENDANCE REPORT", left, 35f, 17f, true)
        text(report.exportPeriod, left, 56f, 12f, true)
        text("Attendance through ${report.exportAsOf}   ·   ${report.ledger.zone.id}", left, 73f, 9f, color = muted)
        text(section, left, 94f, 12f, true)
        line(564f)
        text("Personal attendance reference", left, 579f, 9f, color = muted)
        text("Page $number", right - 47f, 579f, 9f, color = muted)
        y = 104f
        if (number == 1 && section == REPORT_SUMMARY) {
            val cards = listOf(
                "Attendance" to (report.percentage?.let { String.format(Locale.ROOT, "%.1f%%", it) } ?: "Not available"),
                "Credited / scheduled" to "${report.creditedDays} / ${report.scheduled.size} days",
                "Work time" to exportDuration(report.worked),
                "Overtime" to exportDuration(report.overtime),
            )
            cards.forEachIndexed { i, (label, value) ->
                val x = left + i * 197f
                rectangle(x, y, x + 188f, y + 45f, pale)
                text(label, x + 10f, y + 16f, 9f, color = muted)
                text(value, x + 10f, y + 33f, 13f, true)
            }
            y += 55f
        }
    }

    fun wrap(s: String, width: Float, bold: Boolean = false): List<String> {
        paint.textSize = 9f
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        return s.lineSequence().flatMap { line ->
            val pieces = mutableListOf<String>()
            var rest = line
            while (rest.isNotEmpty()) {
                var fit = paint.breakText(rest, true, width, null).coerceAtLeast(1).coerceAtMost(rest.length)
                if (fit < rest.length) {
                    if (Character.isHighSurrogate(rest[fit - 1]) && Character.isLowSurrogate(rest[fit])) {
                        fit = if (fit == 1) 2 else fit - 1
                    }
                    val space = rest.take(fit).lastIndexOf(' ')
                    if (space > fit / 2) fit = space + 1
                }
                pieces.add(rest.take(fit).trimEnd())
                rest = rest.drop(fit).trimStart()
            }
            pieces.ifEmpty { listOf("") }.asSequence()
        }.toList().ifEmpty { listOf("") }
    }

    try {
        for ((section, table) in report.sheets()) {
            val widths = when (section) {
                REPORT_SUMMARY -> listOf(230f, 556f)
                REPORT_DAILY -> listOf(77f, 91f, 85f, 90f, 77f, 220f, 45f, 101f)
                REPORT_LEAVE -> listOf(118f, 315f, 147f, 206f)
                REPORT_EXTRA -> listOf(100f, 186f, 135f, 183f, 182f)
                else -> listOf(78f, 132f, 100f, 102f, 100f, 103f, 171f)
            }
            val labels = table.first().map(Any::toString).toMutableList()
            if (section == REPORT_DAILY) labels[4] = "Work time"
            if (section == REPORT_EXTRA) labels[2] = "Overtime"
            if (section == REPORT_LEAVE) labels[3] = "Permission"

            fun header() {
                begin(section)
                val cells = labels.mapIndexed { index, label -> wrap(label, widths[index] - 12f, true) }
                val height = cells.maxOf { it.size } * 12f + 9f
                rectangle(left, y, right, y + height, navy)
                var x = left
                cells.forEachIndexed { index, pieces ->
                    pieces.forEachIndexed { i, label -> text(label, x + 6f, y + 13f + i * 12f, 9f, true, white) }
                    x += widths[index]
                }
                y += height
            }

            header()
            if (table.size == 1) {
                text("No records for this section in the selected period.", left + 6f, y + 20f, 10f, color = muted)
            }
            table.drop(1).forEachIndexed { index, row ->
                val rendered = row.mapIndexed { col, value ->
                    val isDuration = ((section == REPORT_DAILY && col == 4) ||
                        (section == REPORT_EXTRA && col == 2) ||
                        (section == REPORT_LEAVE && col == 3) ||
                        (section == REPORT_SUMMARY && col == 1 && row.first().toString().endsWith("(minutes)")))
                    if (isDuration && value is Number) {
                        exportDuration(value.toInt()) + if (section == REPORT_SUMMARY) " (${value.toInt()} min)" else ""
                    } else value.toString()
                }.toMutableList()
                if (section == REPORT_SUMMARY) rendered[0] = rendered[0].removeSuffix(" (minutes)")
                val cells = rendered.mapIndexed { col, value ->
                    wrap(value, widths[col] - 12f, section == REPORT_SUMMARY && col == 0)
                }
                val totalLines = cells.maxOf { it.size }
                val fullRoom = ((bottom - 126f - 8f) / 12f).toInt()
                if (totalLines <= fullRoom && y + totalLines * 12f + 8f > bottom) header()
                var offset = 0
                while (offset < totalLines) {
                    if (y + 20f > bottom) header()
                    val capacity = ((bottom - y - 8f) / 12f).toInt().coerceAtLeast(1)
                    val count = minOf(totalLines - offset, capacity)
                    val height = count * 12f + 8f
                    if (index % 2 == 0) rectangle(left, y, right, y + height, stripe)
                    var x = left
                    cells.forEachIndexed { col, pieces ->
                        for (i in 0 until count) {
                            val cell = pieces.getOrNull(offset + i) ?: continue
                            text(cell, x + 6f, y + 13f + i * 12f, 9f, section == REPORT_SUMMARY && col == 0)
                        }
                        x += widths[col]
                    }
                    y += height
                    line(y)
                    offset += count
                }
            }
        }
        page?.let(pdf::finishPage)
        page = null
        pdf.writeTo(output)
    } finally {
        page?.let(pdf::finishPage)
        pdf.close()
    }
}
