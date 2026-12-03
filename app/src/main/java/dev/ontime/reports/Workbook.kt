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
    fun write(sheets: Map<String,List<List<Any>>>, output: OutputStream) {
        val ids = 1..sheets.size
        ZipOutputStream(output).use { zip ->
            fun put(name: String, body: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + body).toByteArray())
                zip.closeEntry()
            }
            put("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="$MIME.sheet.main+xml"/>""" +
                ids.joinToString("") { """<Override PartName="/xl/worksheets/sheet$it.xml" ContentType="$MIME.worksheet+xml"/>""" } + "</Types>")
            put("_rels/.rels","""<Relationships xmlns="$REL"><Relationship Id="rId1" Type="$DOC/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml","""<workbook xmlns="$SHEET" xmlns:r="$DOC"><sheets>""" +
                sheets.keys.mapIndexed { i,name -> """<sheet name="${xml(name)}" sheetId="${i+1}" r:id="rId${i+1}"/>""" }.joinToString("") + "</sheets></workbook>")
            put("xl/_rels/workbook.xml.rels","""<Relationships xmlns="$REL">""" +
                ids.joinToString("") { """<Relationship Id="rId$it" Type="$DOC/worksheet" Target="worksheets/sheet$it.xml"/>""" } + "</Relationships>")
            sheets.values.forEachIndexed { index, rows ->
                put("xl/worksheets/sheet${index+1}.xml", buildString {
                    append("""<worksheet xmlns="$SHEET"><sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews><cols>""")
                    for (col in rows[0].indices) {
                        val width = (rows.maxOf { it.getOrNull(col)?.toString()?.length ?: 0 } + 2).coerceIn(12,72)
                        append("""<col min="${col+1}" max="${col+1}" width="$width" customWidth="1"/>""")
                    }
                    append("</cols><sheetData>")
                    rows.forEachIndexed { r, row ->
                        append("""<row r="${r+1}">""")
                        row.forEachIndexed { c, value ->
                            val ref = "${'A'+c}${r+1}"
                            if (value is Number) append("""<c r="$ref"><v>$value</v></c>""")
                            else append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${xml(value.toString())}</t></is></c>""")
                        }
                        append("</row>")
                    }
                    append("</sheetData></worksheet>")
                })
            }
        }
    }
}
