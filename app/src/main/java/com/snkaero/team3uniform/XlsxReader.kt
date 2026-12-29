package com.snkaero.team3uniform

import android.util.Xml
import org.json.JSONArray
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

object XlsxReader {

    fun parseToRowsJson(inputStream: InputStream, isXlsx: Boolean): String {
        val rows = if (isXlsx) parseXlsx(inputStream) else parseCsv(inputStream)
        val outer = JSONArray()
        for (row in rows) {
            val arr = JSONArray()
            for (cell in row) arr.put(cell)
            outer.put(arr)
        }
        return outer.toString()
    }

    private fun parseCsv(inputStream: InputStream): List<List<String>> {
        val text = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            .removePrefix("\uFEFF")
        val result = mutableListOf<List<String>>()
        for (line in text.lines()) {
            if (line.isBlank()) continue
            val cols = mutableListOf<String>()
            val sb = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                if (ch == '"') {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                } else if (ch == ',' && !inQuotes) {
                    cols.add(sb.toString().trim())
                    sb.clear()
                } else {
                    sb.append(ch)
                }
                i++
            }
            cols.add(sb.toString().trim())
            result.add(cols)
        }
        return result
    }

    private fun parseXlsx(inputStream: InputStream): List<List<String>> {
        var sharedStringsBytes: ByteArray? = null
        var sheet1Bytes: ByteArray? = null

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when (entry.name) {
                    "xl/sharedStrings.xml" -> sharedStringsBytes = zis.readBytes()
                    "xl/worksheets/sheet1.xml" -> sheet1Bytes = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val ssBytes = sharedStringsBytes
        val sharedStrings = if (ssBytes != null) {
            parseSharedStrings(ssBytes)
        } else {
            emptyList()
        }

        val sheetBytes = sheet1Bytes ?: return emptyList()
        return parseSheetXml(sheetBytes, sharedStrings)
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val list = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var event = parser.eventType
        var inSi = false
        val sb = StringBuilder()
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "si") {
                        inSi = true
                        sb.clear()
                    } else if (inSi && parser.name == "t") {
                        sb.append(parser.nextText())
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "si") {
                        list.add(sb.toString())
                        inSi = false
                    }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun colRefToIndex(ref: String): Int {
        var col = 0
        for (ch in ref) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return if (col > 0) col - 1 else 0
    }

    private fun parseSheetXml(bytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var event = parser.eventType
        var currentRow: MutableMap<Int, String>? = null
        var currentColIdx = 0
        var currentCellType = ""

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> currentRow = mutableMapOf()
                        "c" -> {
                            val rAttr = parser.getAttributeValue(null, "r") ?: ""
                            currentColIdx = colRefToIndex(rAttr)
                            currentCellType = parser.getAttributeValue(null, "t") ?: ""
                        }
                        "v" -> {
                            val raw = parser.nextText()
                            val value = if (currentCellType == "s") {
                                val idx = raw.toIntOrNull() ?: -1
                                if (idx in sharedStrings.indices) sharedStrings[idx] else raw
                            } else {
                                raw
                            }
                            currentRow?.put(currentColIdx, value)
                        }
                        "t" -> {
                            if (currentCellType == "inlineStr") {
                                currentRow?.put(currentColIdx, parser.nextText())
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "c" -> currentCellType = ""
                        "row" -> {
                            val row = currentRow
                            if (row != null) {
                                val maxCol = row.keys.maxOrNull() ?: -1
                                if (maxCol >= 0) {
                                    val rowList = (0..maxCol).map { idx -> row[idx] ?: "" }
                                    rows.add(rowList)
                                }
                            }
                            currentRow = null
                        }
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }
}
