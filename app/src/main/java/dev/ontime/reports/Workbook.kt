package dev.ontime.reports

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Inline strings keep user-entered text literal, including leading formula characters. */
internal object Workbook {
    private const val SHEET = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val DOC = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val REL = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml"
    private fun xml(value: String) = buildString {
        value.codePoints().forEach { c ->
            when(c) {
                38 -> append("&amp;")
                60 -> append("&lt;")
                62 -> append("&gt;")
                34 -> append("&quot;")
                9, 10, 13, in 32..0xD7FF, in 0xE000..0xFFFD, in 0x10000..0x10FFFF -> appendCodePoint(c)
            }
        }
    }
    private const val HEADER = 1
    private const val BODY = 2
    private const val BODY_STRIPE = 3
    private const val NUMBER = 4
    private const val NUMBER_STRIPE = 5
    private const val KEY = 6
    private const val KEY_STRIPE = 7

    private fun columns(index: Int): String {
        var value = index + 1
        val name = StringBuilder()
        while (value > 0) {
            value--
            name.append('A' + value % 26)
            value /= 26
        }
        return name.reverse().toString()
    }

    private fun widths(sheet: String, columnCount: Int): List<Int> = when (sheet) {
        REPORT_SUMMARY -> listOf(38, 72)
        REPORT_DAILY -> listOf(14, 18, 14, 21, 13, 46, 10, 17)
        REPORT_LEAVE -> listOf(14, 28, 16, 22)
        REPORT_EXTRA -> listOf(14, 28, 20, 24, 23)
        REPORT_CORRECTIONS -> listOf(14, 26, 15, 21, 15, 21, 49)
        else -> List(columnCount) { 24 }
    }

    private fun styles() = buildString {
        append("""<styleSheet xmlns="$SHEET"><fonts count="3">""")
        append("""<font><sz val="11"/><color rgb="FF162B43"/><name val="Calibri"/></font>""")
        append("""<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>""")
        append("""<font><b/><sz val="11"/><color rgb="FF162B43"/><name val="Calibri"/></font>""")
        append("""</fonts><fills count="4"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill>""")
        append("""<fill><patternFill patternType="solid"><fgColor rgb="FF13314F"/><bgColor indexed="64"/></patternFill></fill>""")
        append("""<fill><patternFill patternType="solid"><fgColor rgb="FFF0F6FB"/><bgColor indexed="64"/></patternFill></fill></fills>""")
        append("""<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""")
        append("""<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="8">""")
        append("""<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>""")
        fun style(font: Int, fill: Int, right: Boolean = false) {
            val horizontal = if (right) "right" else "left"
            append("""<xf numFmtId="0" fontId="$font" fillId="$fill" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="$horizontal" vertical="center" wrapText="1"/></xf>""")
        }
        style(1, 2)
        style(0, 0)
        style(0, 3)
        style(0, 0, true)
        style(0, 3, true)
        style(2, 0)
        style(2, 3)
        append("""</cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>""")
    }

    fun write(sheets: Map<String, List<List<Any>>>, output: OutputStream) {
        val ids = 1..sheets.size
        ZipOutputStream(output).use { zip ->
            fun put(name: String, body: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + body).toByteArray())
                zip.closeEntry()
            }
            put("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="$MIME.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="$MIME.styles+xml"/>""" +
                ids.joinToString("") { """<Override PartName="/xl/worksheets/sheet$it.xml" ContentType="$MIME.worksheet+xml"/>""" } + "</Types>")
            put("_rels/.rels", """<Relationships xmlns="$REL"><Relationship Id="rId1" Type="$DOC/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<workbook xmlns="$SHEET" xmlns:r="$DOC"><bookViews><workbookView/></bookViews><sheets>""" +
                sheets.keys.mapIndexed { i, name -> """<sheet name="${xml(name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") + "</sheets></workbook>")
            put("xl/_rels/workbook.xml.rels", """<Relationships xmlns="$REL">""" +
                ids.joinToString("") { """<Relationship Id="rId$it" Type="$DOC/worksheet" Target="worksheets/sheet$it.xml"/>""" } +
                """<Relationship Id="rId${sheets.size + 1}" Type="$DOC/styles" Target="styles.xml"/></Relationships>""")
            put("xl/styles.xml", styles())
            sheets.entries.forEachIndexed { index, (name, rows) ->
                val header = rows.first()
                val widths = widths(name, header.size)
                put("xl/worksheets/sheet${index + 1}.xml", buildString {
                    append("""<worksheet xmlns="$SHEET"><sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/><selection pane="bottomLeft" activeCell="A2" sqref="A2"/></sheetView></sheetViews><cols>""")
                    widths.forEachIndexed { i, width ->
                        append("""<col min="${i + 1}" max="${i + 1}" width="$width" customWidth="1"/>""")
                    }
                    append("</cols><sheetData>")
                    rows.forEachIndexed { r, row ->
                        // Excel caps row height at 409 points. Cells still retain the full original text.
                        val lines = row.withIndex().maxOfOrNull { (i, value) ->
                            val available = (widths[i] - if (r == 0 && name != REPORT_SUMMARY) 4 else 2).coerceAtLeast(1)
                            value.toString().lineSequence().sumOf { ((it.length + available - 1) / available).coerceAtLeast(1) }
                        } ?: 1
                        val height = (8 + lines * 16).coerceIn(23, 404)
                        append("""<row r="${r + 1}" ht="$height" customHeight="1">""")
                        row.forEachIndexed { c, value ->
                            val ref = "${columns(c)}${r + 1}"
                            val striping = r % 2 == 0
                            val style = when {
                                r == 0 -> HEADER
                                value is Number -> if (striping) NUMBER_STRIPE else NUMBER
                                name == REPORT_SUMMARY && c == 0 -> if (striping) KEY_STRIPE else KEY
                                else -> if (striping) BODY_STRIPE else BODY
                            }
                            if (value is Number && value.toDouble().isFinite()) {
                                append("""<c r="$ref" s="$style"><v>$value</v></c>""")
                            } else {
                                append("""<c r="$ref" s="$style" t="inlineStr"><is><t xml:space="preserve">${xml(value.toString())}</t></is></c>""")
                            }
                        }
                        append("</row>")
                    }
                    append("</sheetData>")
                    if (name != REPORT_SUMMARY && rows.size > 1) {
                        append("""<autoFilter ref="A1:${columns(header.lastIndex)}${rows.size}"/>""")
                    }
                    append("</worksheet>")
                })
            }
        }
    }
}
