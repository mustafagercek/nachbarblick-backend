package de.nicetoapp.nachbarblickbackend.pipelines.shared

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** Reads the cells of an Excel file (.xlsx) as text. Dates can be numbers, that is how Excel saves them */
class Xlsx(private val file: Path) {

    /** One map for each row, from the letter of the column to its text. Without empty cells. [sheet]: counted from 1 */
    fun rows(sheet: Int): List<Map<String, String>> = ZipFile(file.toFile()).use { zip ->
        fun read(name: String) = zip.getEntry(name)?.let { entry -> zip.getInputStream(entry).use(::parse) }
        val texts = read("xl/sharedStrings.xml")?.all("si")?.map(::text).orEmpty()
        val root = read("xl/worksheets/sheet$sheet.xml") ?: throw IOException("No sheet $sheet in $file")
        root.all("row").map { row ->
            row.all("c").associate { cell ->
                val value = cell.all("v").firstOrNull()?.textContent.orEmpty()
                val shown = when (cell.getAttribute("t")) {
                    "s" -> texts[value.toInt()]
                    "inlineStr" -> text(cell)
                    else -> value
                }
                cell.getAttribute("r").trimEnd { it.isDigit() } to shown.trim()
            }.filterValues { it.isNotEmpty() }
        }
    }

    private fun parse(input: InputStream): Element = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) // the file comes from the web
    }.newDocumentBuilder().parse(input).documentElement

    /** A text can be in several parts, each with its own font */
    private fun text(element: Element) = element.all("t").joinToString("") { it.textContent }

    private fun Element.all(name: String): List<Element> = getElementsByTagNameNS("*", name).let { found ->
        // By index this would be slow for many rows
        List(found.length) { found.item(it) }.filter { it.nodeType == Node.ELEMENT_NODE }.map { it as Element }
    }
}
