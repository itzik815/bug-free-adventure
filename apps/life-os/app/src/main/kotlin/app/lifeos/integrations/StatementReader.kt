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
            val bmps = files.mapNotNull { decode(it.first) }
            if (claudeKey != null) { progress("Claude קורא ${bmps.size} תמונות…"); return@withContext claude(claudeKey, bmps.map(::jpeg), null) }
            val texts = bmps.mapIndexed { i, bmp -> progress("קורא תמונה ${i + 1} מתוך ${bmps.size}…"); ocr(context, listOf(bmp)) }
            return@withContext Statement.fromText(texts.joinToString("\n"), "${bmps.size} צילומים") ?: throw notFound()
        }
        val parts = files.mapIndexed { i, (b, m) -> progress("קורא קובץ ${i + 1} מתוך ${files.size}…"); fromBytes(context, b, m, claudeKey) {} }
        val seen = HashSet<Triple<java.time.LocalDate?, Long, Boolean>>()
        StatementResult(parts.flatMap { it.lines }.filter { seen.add(Triple(it.date, it.agorot, it.income)) }, source = "${files.size} קבצים")
    }

    suspend fun fromBitmap(context: Context, bmp: Bitmap, claudeKey: String?, progress: (String) -> Unit = {}): StatementResult = withContext(Dispatchers.IO) {
        if (claudeKey != null) { progress("Claude קורא את התמונה…"); return@withContext claude(claudeKey, listOf(jpeg(bmp)), null) }
        progress("קורא את התמונה בטלפון…")
        Statement.fromText(ocr(context, listOf(bmp)), "צילום") ?: throw notFound()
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
        val pages = renderPdf(context, b)
        if (pages.isEmpty()) throw StatementError("לא הצלחתי לפתוח את ה־PDF (אולי הוא מוגן בסיסמה)")
        progress("קורא ${pages.size} עמודים בטלפון…")
        return Statement.fromText(ocr(context, pages), "PDF") ?: throw notFound()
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

    private fun renderPdf(context: Context, b: ByteArray): List<Bitmap> {
        val f = File(context.cacheDir, "statement.pdf").apply { writeBytes(b) }
        return try {
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    (0 until minOf(r.pageCount, MAX_PAGES)).map { i ->
                        r.openPage(i).use { p ->
                            val scale = 2200f / maxOf(p.width, p.height).coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap((p.width * scale).toInt(), (p.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            bmp
                        }
                    }
                }
            }
        } catch (e: Exception) { emptyList() } finally { f.delete() }
    }

    /**
     * Ready for OCR: each pixel takes its darkest colour channel, so red and green digits turn as dark as black
     * text, and small screenshots are enlarged (Tesseract reads digits poorly below ~30px line height).
     */
    private fun prepare(src: Bitmap): Bitmap {
        val scale = if (maxOf(src.width, src.height) < 2600) 2f else 1f
        val w = (src.width * scale).toInt(); val h = (src.height * scale).toInt()
        val scaled = if (scale != 1f) Bitmap.createScaledBitmap(src, w, h, true) else src
        val px = IntArray(w * h); scaled.getPixels(px, 0, w, 0, 0, w, h)
        for (k in px.indices) {
            val c = px[k]; val m = minOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
            px[k] = (0xFF shl 24) or (m shl 16) or (m shl 8) or m
        }
        if (scaled !== src) scaled.recycle()
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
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

    @Synchronized
    private fun ocr(context: Context, pages: List<Bitmap>): String {
        val dir = tessDir(context).absolutePath
        val eng = TessBaseAPI(); val heb = TessBaseAPI()
        try {
            if (!eng.init(dir, "eng") || !heb.init(dir, "heb")) throw StatementError("מנוע זיהוי הטקסט לא נטען")
            for (api in listOf(eng, heb)) {
                // One block of text, so each table row stays on one line (date, description and amounts together).
                api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
                api.setVariable("preserve_interword_spaces", "1")
            }
            return pages.joinToString("\n") { p ->
                val img = prepare(p)
                try {
                    // Numbers from the English pass, Hebrew descriptions from the Hebrew pass (see OcrLayout).
                    val merged = OcrLayout.merge(words(eng, img), words(heb, img))
                    merged.ifBlank { heb.setImage(img); heb.getUTF8Text().orEmpty() }
                } finally { img.recycle() }
            }
        } finally {
            eng.recycle(); heb.recycle()
        }
    }

    private fun words(api: TessBaseAPI, img: Bitmap): List<OcrWord> {
        api.setImage(img)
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
        } finally { it.delete() }
        return out
    }
}
