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
        if (intent?.action == Intent.ACTION_SEND && text.isNotEmpty()) {
            startActivity(Intent(this, QuickAssistantActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(QuickAssistantActivity.EXTRA_SHARED, text.take(4000)))
        }
        finish()
    }
}
