package com.atlas.fm
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Offline document conversion (md / html / txt / docx / odt). */
object Pandoc {
    fun targets(e: String): List<String> = when (e) {
        "md", "markdown" -> listOf("html", "docx", "txt")
        "html", "htm" -> listOf("md", "docx", "txt")
        "txt" -> listOf("md", "html", "docx")
        "docx", "odt" -> listOf("md", "html")
        else -> emptyList()
    }
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun inl(s: String) = esc(s).replace(Regex("\\*\\*(.+?)\\*\\*"), "<b>$1</b>").replace(Regex("\\*(.+?)\\*"), "<i>$1</i>").replace(Regex("`(.+?)`"), "<code>$1</code>").replace(Regex("\\[(.+?)]\\((.+?)\\)"), "<a href=\"$2\">$1</a>")
    fun md2html(md: String): String {
        val o = StringBuilder(); var code = false; var list = ""; val para = mutableListOf<String>()
        fun fp() { if (para.isNotEmpty()) { o.append("<p>").append(inl(para.joinToString(" "))).append("</p>\n"); para.clear() } }
        fun fl() { if (list.isNotEmpty()) { o.append("</$list>\n"); list = "" } }
        for (l in md.lines()) {
            if (l.trimStart().startsWith("```")) { fp(); fl(); o.append(if (code) "</pre>\n" else "<pre>"); code = !code; continue }
            if (code) { o.append(esc(l)).append('\n'); continue }
            val h = Regex("^(#{1,6})\\s+(.*)").find(l); val ul = Regex("^\\s*[-*+]\\s+(.*)").find(l); val ol = Regex("^\\s*\\d+[.)]\\s+(.*)").find(l)
            when {
                l.isBlank() -> { fp(); fl() }
                h != null -> { fp(); fl(); o.append("<h${h.groupValues[1].length}>${inl(h.groupValues[2])}</h${h.groupValues[1].length}>\n") }
                ul != null || ol != null -> { fp(); val t = if (ul != null) "ul" else "ol"; if (list != t) { fl(); list = t; o.append("<$t>\n") }; o.append("<li>${inl((ul ?: ol)!!.groupValues[1])}</li>\n") }
                l.startsWith(">") -> { fp(); fl(); o.append("<blockquote>${inl(l.removePrefix(">").trim())}</blockquote>\n") }
                Regex("^(-{3,}|\\*{3,})$").matches(l.trim()) -> { fp(); fl(); o.append("<hr/>\n") }
                else -> para.add(l.trim())
            }
        }
        fp(); fl()
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>body{font-family:sans-serif;max-width:760px;margin:2em auto;padding:0 1em;line-height:1.55}pre,code{background:#f3f3f3;padding:2px 4px}pre{padding:10px;overflow:auto}blockquote{border-left:3px solid #ccc;margin-left:0;padding-left:12px;color:#555}</style></head><body>\n$o</body></html>"
    }
    private fun un(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&nbsp;", " ").replace("&amp;", "&")
    fun html2md(h: String): String {
        var s = h.substringAfter("<body", h).substringAfter('>', h).replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "")
        for (n in 1..6) s = s.replace(Regex("(?is)<h$n[^>]*>(.*?)</h$n>")) { "\n\n" + "#".repeat(n) + " " + it.groupValues[1].trim() + "\n\n" }
        s = s.replace(Regex("(?is)<(strong|b)>(.*?)</\\1>"), "**$2**").replace(Regex("(?is)<(em|i)>(.*?)</\\1>"), "*$2*").replace(Regex("(?is)<code>(.*?)</code>"), "`$1`")
            .replace(Regex("(?is)<a [^>]*href=\"([^\"]*)\"[^>]*>(.*?)</a>"), "[$2]($1)").replace(Regex("(?i)<li[^>]*>"), "\n- ").replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("(?i)</p>|</div>|</ul>|</ol>|</pre>|</blockquote>"), "\n\n").replace(Regex("<[^>]+>"), "")
        return un(s).replace(Regex("\n{3,}"), "\n\n").trim() + "\n"
    }
    private fun plain(md: String) = md.lines().joinToString("\n") { it.replace(Regex("^#{1,6}\\s+"), "").replace(Regex("^\\s*[-*+]\\s+"), "• ").replace("**", "").replace(Regex("(?<!\\*)\\*(?!\\*)"), "").replace("`", "").replace(Regex("\\[(.+?)]\\(.+?\\)"), "$1") }
    private fun rn(t: String, b: Boolean, i: Boolean, sz: Int?) = "<w:r><w:rPr>${if (b) "<w:b/>" else ""}${if (i) "<w:i/>" else ""}${if (sz != null) "<w:sz w:val=\"$sz\"/>" else ""}</w:rPr><w:t xml:space=\"preserve\">${esc(t)}</w:t></w:r>"
    private fun docx(md: String, out: File) {
        val body = StringBuilder()
        for (l in md.lines()) {
            val h = Regex("^(#{1,6})\\s+(.*)").find(l)
            val (txt, sz) = if (h != null) h.groupValues[2] to (44 - h.groupValues[1].length * 4) else l.replace(Regex("^\\s*[-*+]\\s+"), "• ") to null
            val rs = Regex("\\*\\*(.+?)\\*\\*|\\*(.+?)\\*|([^*]+)").findAll(txt).joinToString("") { m -> rn(m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }, h != null || m.groupValues[1].isNotEmpty(), m.groupValues[2].isNotEmpty(), sz) }
            body.append("<w:p>$rs</w:p>")
        }
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            fun e(n: String, c: String) { z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() }
            e("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>")
            e("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>")
            e("word/document.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$body</w:body></w:document>")
        }
    }
    fun convert(src: File, to: String, out: File): Boolean {
        val e = src.extension.lowercase()
        val md = when (e) {
            "md", "markdown", "txt" -> src.readText()
            "html", "htm" -> html2md(src.readText())
            "docx", "odt" -> Docs.text(src, 2_000_000).replace(Regex("\n(?!\n)"), "\n\n")
            else -> return false
        }
        when (to) {
            "md" -> out.writeText(md)
            "txt" -> out.writeText(if (e == "html" || e == "htm") plain(md) else if (e == "txt") md else plain(md))
            "html" -> out.writeText(md2html(md))
            "docx" -> docx(md, out)
            else -> return false
        }
        return true
    }
}
