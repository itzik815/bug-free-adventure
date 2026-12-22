package app.lifeos.overlay

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * "Share → LIFE OS" from WhatsApp, SMS, email or any app that shares text.
 * Forwards the text to the quick assistant window, which turns it into a task, event, reminder or expense.
 */
class ShareReceiverActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = listOfNotNull(
            intent?.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() },
            intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
        ).joinToString("\n").trim()
        val stream = if (android.os.Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
            else @Suppress("DEPRECATION") intent?.getParcelableExtra(Intent.EXTRA_STREAM)
        if (intent?.action == Intent.ACTION_SEND && stream != null) {
            // A file (bank statement as PDF, Excel or screenshot): copy it while we hold the permission, then open the import screen.
            val ok = runCatching {
                val dir = java.io.File(cacheDir, "exports").apply { mkdirs() }
                val f = java.io.File(dir, app.lifeos.finance.SharedStatement.FILE_NAME)
                contentResolver.openInputStream(stream)!!.use { i -> f.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
                f.length() in 1..30L * 1024 * 1024
            }.getOrDefault(false)
            if (ok) startActivity(Intent(this, app.lifeos.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(app.lifeos.MainActivity.EXTRA_ROUTE, "statement")
                .putExtra(app.lifeos.finance.SharedStatement.EXTRA, true))
        } else if (intent?.action == Intent.ACTION_SEND && text.isNotEmpty()) {
            startActivity(Intent(this, QuickAssistantActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(QuickAssistantActivity.EXTRA_SHARED, text.take(4000)))
        }
        finish()
    }
}
