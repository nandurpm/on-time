package dev.ontime.reports

import android.graphics.*
import android.graphics.pdf.PdfDocument
import java.io.OutputStream

internal fun writePdf(report: PeriodReport, output: OutputStream) {
    val pdf = PdfDocument()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var page: PdfDocument.Page? = null
    var number = 0
    var y = 0f
    val pale = Color.rgb(232,241,250)
    val ink = Color.rgb(28,49,71)
    fun text(value: String,x: Float,baseline: Float,size: Float,bold: Boolean = false) {
        paint.color = ink
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        paint.textSize = size
        page!!.canvas.drawText(value,x,baseline,paint)
    }
    fun begin(section: String) {
        page?.let(pdf::finishPage)
        page = pdf.startPage(PdfDocument.PageInfo.Builder(842,595,++number).create())
        text("ON TIME",28f,40f,19f,true)
        text("${report.label}   /   $section",28f,65f,13f)
        text("Personal attendance reference   ·   Page $number",28f,575f,9f)
        y = 82f
    }
    fun wrap(s:String,width:Float):List<String> {
        val result = mutableListOf<String>()
        paint.textSize = 9f
        paint.typeface = Typeface.DEFAULT
        s.lineSequence().forEach { line ->
            var rest = line
            while(rest.isNotEmpty()) {
                val next = paint.breakText(rest,true,width,null).coerceAtLeast(1)
                result.add(rest.take(next))
                rest = rest.drop(next)
            }
        }
        return result.ifEmpty { listOf("") }
    }
    try {
        for ((section, table) in report.sheets()) {
            val columns = table.first().size
            val widths = when(section) {
                "Monthly Summary" -> listOf(216f,570f)
                "Daily Attendance" -> listOf(80f,99f,58f,58f,70f,258f,65f,98f)
                "Corrections History" -> listOf(78f,146f,68f,78f,68f,78f,270f)
                else -> List(columns) { 786f/columns }
            }
            fun header() {
                begin(section)
                paint.color = pale
                page!!.canvas.drawRect(28f,y,814f,y+21f,paint)
                var x = 28f
                table.first().forEachIndexed { col, label ->
                    text(label.toString(),x+4f,y+14f,9f,true)
                    x += widths[col]
                }
                y += 24f
            }
            header()
            table.drop(1).forEach { row ->
                val cells = row.mapIndexed { i, v -> wrap(v.toString(),widths[i]-10f) }
                val lines = cells.maxOf { it.size }
                if (y + minOf(lines,30)*12f + 7f > 551f) header()
                for (i in 0 until lines) {
                    if(y+17f>551f) header()
                    var x=28f
                    cells.forEachIndexed { j,c ->
                        c.getOrNull(i)?.let { text(it,x+4f,y+11f,9f) }
                        x+=widths[j]
                    }
                    y+=12f
                }
                y+=5f
                paint.color=pale
                page!!.canvas.drawLine(28f,y,814f,y,paint)
            }
        }
        page?.let(pdf::finishPage)
        page=null
        pdf.writeTo(output)
    } finally {
        page?.let(pdf::finishPage)
        pdf.close()
    }
}
