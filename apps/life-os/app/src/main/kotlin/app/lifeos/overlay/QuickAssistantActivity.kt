package app.lifeos.overlay

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.MainActivity
import app.lifeos.Routes
import app.lifeos.ai.QuickAssistant
import app.lifeos.lifeApp
import app.lifeos.security.Biometric
import app.lifeos.ui.LifeTheme

/** Transparent window over any app: the quick assistant sheet, opened from the floating bubble. */
class QuickAssistantActivity : FragmentActivity() {
    companion object { const val EXTRA_VOICE = "voice"; const val EXTRA_SHARED = "shared_text" }

    private var voice by mutableStateOf(false)
    private var voiceRequest by mutableStateOf(0)
    private var shared by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        voice = intent?.getBooleanExtra(EXTRA_VOICE, false) == true
        shared = intent?.getStringExtra(EXTRA_SHARED)
        val container = lifeApp.container
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val s = settings ?: return@setContent
            var unlocked by rememberSaveable { mutableStateOf(false) }
            if (s.biometricLock && !unlocked) {
                LaunchedEffect(Unit) { Biometric.prompt(this@QuickAssistantActivity, onFail = { finish() }) { unlocked = true } }
                return@setContent
            }
            LifeTheme(s.theme) {
                // Keyed on voiceRequest so a long-press while the sheet is open starts listening again.
                androidx.compose.runtime.key(voiceRequest) {
                    QuickAssistant(
                        startVoice = voice,
                        sharedText = shared,
                        onDismiss = { finish() },
                        onOpenFull = {
                            startActivity(Intent(this, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                .putExtra(MainActivity.EXTRA_ROUTE, Routes.ASSISTANT))
                            finish()
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_VOICE, false)) { voice = true; voiceRequest++ }
        intent.getStringExtra(EXTRA_SHARED)?.let { shared = it; voice = false; voiceRequest++ }
    }
}
