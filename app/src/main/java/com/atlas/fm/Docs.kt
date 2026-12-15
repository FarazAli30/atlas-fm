package com.atlas.fm
import java.io.File
import java.util.zip.ZipFile

object Docs {
    val EXT = setOf("docx", "xlsx", "pptx", "odt", "ods", "odp", "epub", "rtf")
    private fun un(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&nbsp;", " ")
        .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.let { c -> String(Character.toChars(c)) } ?: "" }
        .replace(Regex("&#x([0-9a-fA-F]+);")) { it.groupValues[1].toIntOrNull(16)?.let { c -> String(Character.toChars(c)) } ?: "" }.replace("&amp;", "&")
    private fun strip(x: String, brk: Regex) = un(x.replace(Regex("<w:tab/>|<text:tab/>"), "\t").replace(Regex("<w:br/>|<text:line-break/>|<br\\s*/?>"), "\n").replace(brk, "\n").replace(Regex("<[^>]+>"), ""))
    private fun ZipFile.rd(n: String) = getEntry(n)?.let { getInputStream(it).readBytes().decodeToString() }
    fun text(f: File, max: Int = 400_000): String = runCatching {
        ZipFile(f).use { z ->
            when (f.extension.lowercase()) {
                "docx" -> strip(z.rd("word/document.xml") ?: "", Regex("</w:p>"))
                "odt", "ods", "odp" -> strip(z.rd("content.xml") ?: "", Regex("</text:p>|</text:h>|</table:table-row>"))
                "pptx" -> z.entries().asSequence().map { it.name }.filter { Regex("ppt/slides/slide\\d+\\.xml").matches(it) }.sortedBy { it.filter(Char::isDigit).toInt() }
                    .joinToString("\n\n") { "— Slide ${it.filter(Char::isDigit)} —\n" + strip(z.rd(it) ?: "", Regex("</a:p>")) }
                "xlsx" -> xlsx(z)
                "epub" -> z.entries().asSequence().filter { it.name.endsWith(".xhtml") || it.name.endsWith(".html") || it.name.endsWith(".htm") }.sortedBy { it.name }
                    .joinToString("\n\n") { strip(z.getInputStream(it).readBytes().decodeToString().substringAfter("<body", ""), Regex("</p>|</h\\d>|</div>")).substringAfter('>') }
                else -> ""
            }
        }.ifEmpty { "(no text)" }.take(max)
    }.getOrElse { if (f.extension.equals("rtf", true)) rtf(f.readText().take(max)) else "Cannot read document" }
    private fun rtf(s: String) = s.replace(Regex("\\\\par[d]?"), "\n").replace(Regex("\\\\'([0-9a-f]{2})")) { it.groupValues[1].toInt(16).toChar().toString() }.replace(Regex("\\\\[a-zA-Z]+-?\\d* ?"), "").replace(Regex("[{}]"), "").trim()
    private fun xlsx(z: ZipFile): String {
        val sh = z.rd("xl/sharedStrings.xml")?.let { x -> Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(x).map { m -> un(Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(m.groupValues[1]).joinToString("") { it.groupValues[1] }) }.toList() } ?: emptyList()
        return z.entries().asSequence().map { it.name }.filter { Regex("xl/worksheets/sheet\\d+\\.xml").matches(it) }.sortedBy { it.filter(Char::isDigit).toInt() }.joinToString("\n\n") { n ->
            "— Sheet ${n.filter(Char::isDigit)} —\n" + Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(z.rd(n) ?: "").joinToString("\n") { r ->
                Regex("<c ([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL).findAll(r.groupValues[1]).joinToString("\t") { c ->
                    val v = Regex("<v>(.*?)</v>").find(c.groupValues[2])?.groupValues?.get(1) ?: ""
                    if (c.groupValues[1].contains("t=\"s\"")) sh.getOrElse(v.toIntOrNull() ?: -1) { "" }
                    else if (c.groupValues[1].contains("inlineStr")) un(Regex("<t[^>]*>(.*?)</t>").find(c.groupValues[2])?.groupValues?.get(1) ?: "") else un(v)
                }
            }
        }
    }
}
