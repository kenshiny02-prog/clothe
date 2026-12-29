package com.snkaero.team3uniform

import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object XlsxWriter {

    data class SheetData(
        val name: String,
        val headers: List<String>,
        val rows: List<List<String>>,
        val colWidths: List<Double>
    )

    fun writeFromJson(outputFile: File, payloadJson: String) {
        val sheetsJson = JSONArray(payloadJson)
        val sheets = mutableListOf<SheetData>()
        for (i in 0 until sheetsJson.length()) {
            val obj = sheetsJson.getJSONObject(i)
            val name = obj.optString("name", "Sheet${i + 1}")
            val hArr = obj.getJSONArray("headers")
            val headers = (0 until hArr.length()).map { hArr.getString(it) }
            val rArr = obj.getJSONArray("rows")
            val rows = (0 until rArr.length()).map { r ->
                val rowArr = rArr.getJSONArray(r)
                (0 until rowArr.length()).map { c -> rowArr.optString(c, "") }
            }
            val wArr = obj.optJSONArray("widths")
            val widths = if (wArr != null) {
                (0 until wArr.length()).map { wArr.optDouble(it, 12.0) }
            } else {
                headers.map { 13.0 }
            }
            sheets.add(SheetData(name, headers, rows, widths))
        }
        writeXlsx(outputFile, sheets)
    }

    private fun esc(s: String): String {
        return s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun colName(index0: Int): String {
        var n = index0 + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun buildSheetXml(sheet: SheetData): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")

        sb.append("<cols>")
        sheet.colWidths.forEachIndexed { idx, w ->
            val c = idx + 1
            sb.append("""<col min="$c" max="$c" width="$w" customWidth="1"/>""")
        }
        sb.append("</cols>")

        sb.append("<sheetData>")

        sb.append("""<row r="1" ht="24" customHeight="1">""")
        sheet.headers.forEachIndexed { cIdx, h ->
            val ref = "${colName(cIdx)}1"
            sb.append("""<c r="$ref" t="inlineStr" s="1"><is><t>${esc(h)}</t></is></c>""")
        }
        sb.append("</row>")

        sheet.rows.forEachIndexed { rIdx, row ->
            val rowNum = rIdx + 2
            sb.append("""<row r="$rowNum" ht="20" customHeight="1">""")
            row.forEachIndexed { cIdx, cellVal ->
                val ref = "${colName(cIdx)}$rowNum"
                sb.append("""<c r="$ref" t="inlineStr" s="2"><is><t>${esc(cellVal)}</t></is></c>""")
            }
            sb.append("</row>")
        }

        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun writeXlsx(outputFile: File, sheets: List<SheetData>) {
        ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
            fun put(path: String, content: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val sheetOverrides = sheets.indices.joinToString("") { i ->
                """<Override PartName="/xl/worksheets/sheet${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
  $sheetOverrides
</Types>"""
            )

            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )

            val sheetEntries = sheets.mapIndexed { i, s ->
                """<sheet name="${esc(s.name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>"""
            }.joinToString("")
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>$sheetEntries</sheets>
</workbook>"""
            )

            val sheetRels = sheets.indices.joinToString("") { i ->
                """<Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${i + 1}.xml"/>"""
            }
            val styleRelId = sheets.size + 1
            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $sheetRels
  <Relationship Id="rId$styleRelId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
            )

            put(
                "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="10"/><name val="맑은 고딕"/></font>
    <font><b/><sz val="10"/><name val="맑은 고딕"/></font>
  </fonts>
  <fills count="3">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFC6E0B4"/><bgColor indexed="64"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FF94A3B8"/></left>
      <right style="thin"><color rgb="FF94A3B8"/></right>
      <top style="thin"><color rgb="FF94A3B8"/></top>
      <bottom style="thin"><color rgb="FF94A3B8"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="3">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1">
      <alignment horizontal="center" vertical="center" wrapText="1"/>
    </xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1">
      <alignment horizontal="center" vertical="center"/>
    </xf>
  </cellXfs>
</styleSheet>"""
            )

            sheets.forEachIndexed { i, sheet ->
                put("xl/worksheets/sheet${i + 1}.xml", buildSheetXml(sheet))
            }
        }
    }
}
