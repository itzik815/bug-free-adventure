package app.lifeos

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.data.AppSettings
import app.lifeos.jewish.Places
import app.lifeos.security.Biometric
import app.lifeos.ui.ChipChoice
import app.lifeos.ui.Field
import app.lifeos.ui.LifeTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    companion object { const val EXTRA_ROUTE = "route" }

    /** Route requested by a notification tap. */
    val pendingRoute = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingRoute.value = intent?.getStringExtra(EXTRA_ROUTE)
        if (intent?.getBooleanExtra(app.lifeos.finance.SharedStatement.EXTRA, false) == true) app.lifeos.finance.SharedStatement.pending.value = true
        val container = lifeApp.container
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val s = settings
            LifeTheme(s?.theme ?: app.lifeos.data.ThemeMode.SYSTEM) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    when {
                        s == null -> Box(Modifier.fillMaxSize())
                        !s.onboarded -> Onboarding(s)
                        else -> Locked(s) { LifeNavigation(this@MainActivity) }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_ROUTE)?.let { pendingRoute.value = it }
        if (intent.getBooleanExtra(app.lifeos.finance.SharedStatement.EXTRA, false)) app.lifeos.finance.SharedStatement.pending.value = true
    }
}

/** Shows [content] only after biometric / device-credential unlock when the lock is on. */
@Composable
private fun FragmentActivity.Locked(s: AppSettings, content: @Composable () -> Unit) {
    var unlocked by rememberSaveable { mutableStateOf(false) }
    if (!s.biometricLock || unlocked) { content(); return }
    val activity = this
    LaunchedEffect(Unit) { Biometric.prompt(activity) { unlocked = true } }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("LIFE OS נעולה", style = MaterialTheme.typography.headlineMedium)
        Text("פתחו עם טביעת אצבע, זיהוי פנים או קוד המכשיר.", style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
        Button(onClick = { Biometric.prompt(activity) { unlocked = true } }, modifier = Modifier.heightIn(min = 52.dp)) { Text("פתיחה") }
    }
}

@Composable
private fun Onboarding(s: AppSettings) {
    val container = androidx.compose.ui.platform.LocalContext.current.lifeApp.container
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(s.userName) }
    var placeId by remember { mutableStateOf(s.placeId) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scope.launch {
            container.settings.update { it.copy(userName = name.trim(), placeId = placeId, onboarded = true) }
            container.changed()
        }
    }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("LIFE OS", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
        Text("כל החיים במקום אחד: יומן, משימות, כספים, עסק, מטרות ולוח שנה עברי.", style = MaterialTheme.typography.titleMedium)
        Text("הכול נשמר על הטלפון. שום מידע לא יוצא ממנו בלי שתבחרו.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Field(name, { name = it }, "איך לקרוא לך?")
        Text("העיר שלך (לזמני היום ולהדלקת נרות)", style = MaterialTheme.typography.titleSmall)
        ChipChoice(Places.ISRAEL.take(12) + Places.ABROAD.take(3), Places.byId(placeId), { it.name }, { placeId = it.id })
        Text("אפשר לבחור עיר אחרת או מיקום נוכחי בהגדרות.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(
            onClick = {
                if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                else scope.launch {
                    container.settings.update { it.copy(userName = name.trim(), placeId = placeId, onboarded = true) }
                    container.changed()
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Text("מתחילים") }
    }
}
