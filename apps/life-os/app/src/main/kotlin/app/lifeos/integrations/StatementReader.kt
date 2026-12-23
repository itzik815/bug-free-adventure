package app.lifeos.integrations

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.lifeos.ai.ClaudeDirect
import app.lifeos.domain.OcrLayout
import app.lifeos.domain.OcrWord
import app.lifeos.domain.Statement
import app.lifeos.domain.StatementResult
import app.lifeos.domain.Xlsx
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Raised with a Hebrew message the UI shows as is. */
class StatementError(message: String) : Exception(message)

/**
 * Turns whatever the user picked (Excel / CSV export, PDF, photo or screenshot) into income and expenses.
 * Free path: everything on the phone (Tesseract OCR for images and PDFs). With a Claude key, images and PDFs
 * can instead be read by Claude, which is far better with photos.
 */
object StatementReader {
    private const val MAX_BYTES = 30 * 1024 * 1024
    private const val MAX_PAGES = 8
    /** ~6 megapixels per page sent to OCR: plenty for a statement, and safe for the phone's memory. */
    private const val MAX_OCR_PIXELS = 6_000_000.0
    private const val OCR_MARKER = "ocr-running"

    suspend fun read(context: Context, uri: Uri, claudeKey: String?, progress: (String) -> Unit = {}): StatementResult = withContext(Dispatchers.IO) {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val bytes = context.contentResolver.openInputStream(uri)?.use { Xlsx.readCapped(it, MAX_BYTES + 1) } ?: throw StatementError("לא הצלחתי לפתוח את הקובץ")
        if (bytes.size > MAX_BYTES) throw StatementError("הקובץ גדול מדי (מעל 30MB)")
        fromBytes(context, bytes, mime, claudeKey, progress)
    }

    /**
     * Several files at once (e.g. six screenshots of one statement). Images are read together so rows repeated
     * where screenshots overlap are counted once; other files are read one by one and their rows joined.
     */
    suspend fun readAll(context: Context, uris: List<Uri>, claudeKey: String?, progress: (String) -> Unit = {}): StatementResult = withContext(Dispatchers.IO) {
        if (uris.size == 1) return@withContext read(context, uris[0], claudeKey, progress)
        val files = uris.map { u ->
            val b = context.contentResolver.openInputStream(u)?.use { Xlsx.readCapped(it, MAX_BYTES + 1) } ?: throw StatementError("לא הצלחתי לפתוח את אחד הקבצים")
            if (b.size > MAX_BYTES) throw StatementError("אחד הקבצים גדול מדי (מעל 30MB)")
            b to context.contentResolver.getType(u).orEmpty()
        }
        if (files.size > 12) throw StatementError("אפשר עד 12 קבצים בפעם אחת")
        if (files.all { (b, m) -> m.startsWith("image/") || isImage(b) }) {
            // One image in memory at a time.
            if (claudeKey != null) {
                progress("Claude קורא ${files.size} תמונות…")
                return@withContext claude(claudeKey, files.mapNotNull { (b, _) -> decode(b)?.let { bmp -> jpeg(bmp).also { bmp.recycle() } } }, null)
            }
            val text = ocrPages(context, files.size) { i ->
                progress("קורא תמונה ${i + 1} מתוך ${files.size}…"); decode(files[i].first)
            }
            return@withContext Statement.fromText(text, "${files.size} צילומים") ?: throw notFound()
        }
        val parts = files.mapIndexed { i, (b, m) -> progress("קורא קובץ ${i + 1} מתוך ${files.size}…"); fromBytes(context, b, m, claudeKey) {} }
        val seen = HashSet<Triple<java.time.LocalDate?, Long, Boolean>>()
        StatementResult(parts.flatMap { it.lines }.filter { seen.add(Triple(it.date, it.agorot, it.income)) }, source = "${files.size} קבצים")
    }

    suspend fun fromBitmap(context: Context, bmp: Bitmap, claudeKey: String?, progress: (String) -> Unit = {}): StatementResult = withContext(Dispatchers.IO) {
        if (claudeKey != null) { progress("Claude קורא את התמונה…"); return@withContext claude(claudeKey, listOf(jpeg(bmp)), null) }
        progress("קורא את התמונה בטלפון…")
        Statement.fromText(ocrPages(context, 1) { bmp }, "צילום") ?: throw notFound()
    }

    private fun notFound() = StatementError("לא מצאתי תנועות במסמך. כדאי לנסות קובץ אקסל מאתר הבנק, או צילום ישר וחד יותר.")

    private suspend fun fromBytes(context: Context, b: ByteArray, mime: String, claudeKey: String?, progress: (String) -> Unit): StatementResult {
        val head = String(b, 0, minOf(b.size, 2048), Charsets.ISO_8859_1).trimStart('\uFEFF', ' ', '\n', '\r', '\t', 'ï', '»', '¿')
        return when {
            Xlsx.isXlsx(b) -> {
                progress("קורא את קובץ האקסל…")
                Statement.fromTable(Xlsx.rows(b), "אקסל") ?: throw StatementError("לא מצאתי בקובץ טבלת תנועות עם תאריך וסכום.")
            }
            Xlsx.isLegacyXls(b) -> throw StatementError("זה קובץ אקסל בפורמט ישן (xls). פתחו אותו ושמרו כ־xlsx או CSV, או הורידו מהבנק בפורמט אחר.")
            head.startsWith("%PDF") -> pdf(context, b, claudeKey, progress)
            mime.startsWith("image/") || isImage(b) -> {
                val bmp = decode(b) ?: throw StatementError("לא הצלחתי לפתוח את התמונה")
                fromBitmap(context, bmp, claudeKey, progress)
            }
            head.contains("<table", ignoreCase = true) || head.contains("<html", ignoreCase = true) -> {
                progress("קורא את הטבלה…")
                Statement.fromTable(Statement.htmlTable(text(b)), "אקסל") ?: throw notFound()
            }
            else -> {
                progress("קורא את הקובץ…")
                val t = text(b)
                Statement.fromTable(Statement.csv(t), "CSV") ?: Statement.fromText(t, "טקסט") ?: throw notFound()
            }
        }
    }

    private fun isImage(b: ByteArray) = b.size > 4 && ((b[0].toInt() and 0xFF) == 0xFF && (b[1].toInt() and 0xFF) == 0xD8 ||
        (b[0].toInt() and 0xFF) == 0x89 && b[1] == 'P'.code.toByte() || b[0] == 'R'.code.toByte() && b[1] == 'I'.code.toByte())

    /** UTF-8, else the Hebrew Windows code page that older bank exports use. */
    internal fun text(b: ByteArray): String = runCatching {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
    }.getOrElse { String(b, Charset.forName("windows-1255")) }

    private suspend fun pdf(context: Context, b: ByteArray, claudeKey: String?, progress: (String) -> Unit): StatementResult {
        if (claudeKey != null && b.size < 25 * 1024 * 1024) {
            progress("Claude קורא את ה־PDF…")
            return claude(claudeKey, emptyList(), b)
        }
        val f = File(context.cacheDir, "statement.pdf").apply { writeBytes(b) }
        try {
            val fd = runCatching { ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
                ?: throw StatementError("לא הצלחתי לפתוח את ה־PDF")
            val renderer = runCatching { PdfRenderer(fd) }.getOrElse { fd.close(); throw StatementError("לא הצלחתי לפתוח את ה־PDF (אולי הוא מוגן בסיסמה)") }
            return renderer.use { r ->
                val n = minOf(r.pageCount, MAX_PAGES)
                if (n == 0) throw StatementError("ה־PDF ריק")
                // Rendered and read one page at a time: a few pages at full size do not fit in a phone's memory together.
                val text = ocrPages(context, n) { i -> progress("קורא עמוד ${i + 1} מתוך $n…"); r.openPage(i).use(::renderPage) }
                Statement.fromText(text, "PDF") ?: throw notFound()
            }
        } finally { f.delete() }
    }

    private suspend fun claude(key: String, jpegs: List<ByteArray>, pdf: ByteArray?): StatementResult =
        ClaudeDirect.readStatement(key, jpegs, pdf) ?: throw notFound()

    // ---------- images ----------

    private fun decode(b: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 2400) sample *= 2
        return BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun jpeg(bmp: Bitmap): ByteArray {
        val scale = minOf(1f, 1800f / maxOf(bmp.width, bmp.height))
        val s = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        return ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }

    private fun renderPage(p: PdfRenderer.Page): Bitmap {
        val scale = 2000f / maxOf(p.width, p.height).coerceAtLeast(1)
        val bmp = Bitmap.createBitmap((p.width * scale).toInt(), (p.height * scale).toInt(), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
        return bmp
    }

    /** An 8-bit grayscale page for Tesseract: a quarter of the memory of a colour bitmap. */
    private class Gray(val bytes: ByteArray, val w: Int, val h: Int)

    /**
     * Ready for OCR: each pixel takes its darkest colour channel, so red and green digits turn as dark as black
     * text, and small screenshots are enlarged to 1.5× (enough for every digit; more only costs memory).
     * Built row by row so no full-size copy is held besides the result.
     */
    private fun prepare(src: Bitmap): Gray {
        val pixels = src.width.toLong() * src.height
        val scale = minOf(1.5, Math.sqrt(MAX_OCR_PIXELS / pixels.toDouble())).coerceAtLeast(0.3)
        val w = (src.width * scale).toInt().coerceAtLeast(1); val h = (src.height * scale).toInt().coerceAtLeast(1)
        val out = ByteArray(w * h); val row = IntArray(src.width)
        for (y in 0 until h) {
            src.getPixels(row, 0, src.width, 0, minOf(src.height - 1, (y / scale).toInt()), src.width, 1)
            val base = y * w
            for (x in 0 until w) {
                val c = row[minOf(src.width - 1, (x / scale).toInt())]
                out[base + x] = minOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF).toByte()
            }
        }
        return Gray(out, w, h)
    }

    // ---------- OCR ----------

    private fun tessDir(context: Context): File {
        val root = File(context.filesDir, "ocr"); val dir = File(root, "tessdata").apply { mkdirs() }
        for (lang in listOf("heb", "eng")) {
            val f = File(dir, "$lang.traineddata")
            if (!f.exists() || f.length() == 0L) context.assets.open("tessdata/$lang.traineddata").use { i -> f.outputStream().use { i.copyTo(it) } }
        }
        return root
    }

    /**
     * Reads [count] pages; [page] supplies each one only when its turn comes, and it is freed right after.
     * A marker file stays behind if the phone kills the app mid-way, so the next visit can say what happened.
     */
    @Synchronized
    private fun ocrPages(context: Context, count: Int, page: (Int) -> Bitmap?): String {
        val dir = tessDir(context).absolutePath
        val marker = File(context.filesDir, OCR_MARKER).apply { writeText("$count") }
        val eng = TessBaseAPI(); val heb = TessBaseAPI()
        try {
            if (!eng.init(dir, "eng") || !heb.init(dir, "heb")) throw StatementError("מנוע זיהוי הטקסט לא נטען")
            for (api in listOf(eng, heb)) {
                // One block of text, so each table row stays on one line (date, description and amounts together).
                api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
                api.setVariable("preserve_interword_spaces", "1")
            }
            val sb = StringBuilder()
            for (i in 0 until count) {
                val bmp = page(i) ?: continue
                val img = try { prepare(bmp) } finally { bmp.recycle() }
                // Numbers from the English pass, Hebrew descriptions from the Hebrew pass (see OcrLayout).
                val merged = OcrLayout.merge(words(eng, img), words(heb, img))
                sb.append(merged.ifBlank { heb.setImage(img.bytes, img.w, img.h, 1, img.w); heb.getUTF8Text().orEmpty().also { heb.clear() } }).append('\n')
            }
            marker.delete()
            return sb.toString()
        } finally {
            eng.recycle(); heb.recycle()
            marker.delete()
        }
    }

    /** True once if the previous reading never finished (the phone closed the app). */
    fun interruptedLastTime(context: Context): Boolean {
        val f = File(context.filesDir, OCR_MARKER)
        return f.exists().also { if (it) f.delete() }
    }

    private fun words(api: TessBaseAPI, img: Gray): List<OcrWord> {
        api.setImage(img.bytes, img.w, img.h, 1, img.w)
        api.getUTF8Text() // runs recognition
        val out = ArrayList<OcrWord>()
        val it = api.resultIterator ?: return out
        try {
            it.begin()
            do {
                val t = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD) ?: continue
                val r = it.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                out += OcrWord(t, r.left, r.top, r.right, r.bottom, it.isAtBeginningOf(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE))
            } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
        } finally { it.delete(); api.clear() }
        return out
    }
}
