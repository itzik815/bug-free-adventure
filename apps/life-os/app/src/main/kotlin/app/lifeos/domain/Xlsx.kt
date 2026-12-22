package app.lifeos.domain

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/** Minimal .xlsx reader: the first worksheet as rows of text. Enough for bank exports; no formulas or styles. */
object Xlsx {
    fun isXlsx(b: ByteArray) = b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
    /** The old binary Excel format (.xls from before 2007). */
    fun isLegacyXls(b: ByteArray) = b.size > 8 && (b[0].toInt() and 0xFF) == 0xD0 && (b[1].toInt() and 0xFF) == 0xCF && (b[2].toInt() and 0xFF) == 0x11 && (b[3].toInt() and 0xFF) == 0xE0

    /** Reads at most [max] bytes (InputStream.readNBytes needs Android 13). */
    fun readCapped(input: java.io.InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
        while (out.size() < max) {
            val n = input.read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun rows(bytes: ByteArray): List<List<String>> {
        val files = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == "xl/sharedStrings.xml" || e.name.startsWith("xl/worksheets/sheet")) {
                    // Statements are small; cap anything unusually large.
                    val data = readCapped(z, 20_000_000)
                    files[e.name] = data.toString(Charsets.UTF_8)
                }
            }
        }
        val strings = files["xl/sharedStrings.xml"]?.let { x ->
            Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(x).map { si ->
                Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(si.groupValues[1]).joinToString("") { Statement.unescape(it.groupValues[1]) }
            }.toList()
        }.orEmpty()
        val sheet = files.keys.filter { it.startsWith("xl/worksheets/sheet") }.minByOrNull { it.filter(Char::isDigit).toIntOrNull() ?: 99 }
            ?.let { files[it] } ?: return emptyList()
        val out = ArrayList<List<String>>()
        Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).forEach { row ->
            val cells = sortedMapOf<Int, String>()
            var next = 0
            Regex("""<c([^>]*?)(?:/>|>(.*?)</c>)""", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1]).forEach { c ->
                val attrs = c.groupValues[1]; val inner = c.groupValues[2]
                val ref = Regex("""r="([A-Z]+)\d+"""").find(attrs)?.groupValues?.get(1)
                val col = ref?.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) }?.minus(1) ?: next
                next = col + 1
                val type = Regex("""t="(\w+)"""").find(attrs)?.groupValues?.get(1)
                val v = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL).find(inner)?.groupValues?.get(1)
                val text = when (type) {
                    "s" -> v?.toIntOrNull()?.let { strings.getOrNull(it) }
                    "inlineStr" -> Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(inner).joinToString("") { Statement.unescape(it.groupValues[1]) }
                    else -> v?.let(Statement::unescape)
                }.orEmpty()
                cells[col] = text
            }
            if (cells.isNotEmpty()) out += (0..cells.lastKey()).map { cells[it].orEmpty() }
        }
        return out
    }
}
