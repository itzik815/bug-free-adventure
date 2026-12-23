package app.myvibe.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.myvibe.BuildConfig
import app.myvibe.data.MusicApp
import app.myvibe.domain.Place
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(model: VibeViewModel, screen: Screen, askLocation: () -> Unit, onClose: () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            LocationSettings(model, screen, askLocation)

            Title("איפה לפתוח שירים")
            MusicApp.entries.forEach { m ->
                val on = screen.state.music == m
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(on, role = Role.RadioButton) { model.music(m) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(on, null)
                    Text(m.title, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }

            Title("תמונת רקע משלך")
            val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) model.ownPhoto(uri) }
            val custom = screen.state.customPhoto != 0L
            Note(if (custom) "התמונה שלך מוצגת תמיד, והצבעים מסביבה ממשיכים להשתנות." else "במקום התמונות שמתחלפות לפי השעה ומזג האוויר. התמונה נשארת בטלפון.")
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                Quiet(if (custom) "להחליף תמונה" else "לבחור תמונה") { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
                if (custom) Quiet("להסיר") { model.removePhoto() }
            }

            Title("על האפליקציה")
            Note("מזג אוויר: Open-Meteo.com ו-MET Norway ‏(CC BY 4.0). תמונות: צלמי Unsplash. גופן: Heebo.")
            Note("אין חשבון, אין פרסומות ואין איסוף נתונים. לשירות מזג האוויר נשלח רק מיקום מעוגל, בדיוק של כקילומטר.")
            Note("גרסה ${BuildConfig.VERSION_NAME}")
        }
    }

@Composable
private fun LocationSettings(model: VibeViewModel, screen: Screen, askLocation: () -> Unit) {
    val state = screen.state
    var background by remember { mutableStateOf(model.hasBackgroundLocation) }
    val askBackground = rememberLauncherForActivityResult(RequestPermission()) { background = it }

    Title("מיקום")
    val name = state.place?.name?.ifBlank { "המיקום שלך" }
    Text(
        when {
            name == null -> "עוד לא נבחר מיקום"
            state.manualPlace -> "$name (נבחר ידנית)"
            else -> "$name (לפי הטלפון)"
        },
        style = MaterialTheme.typography.bodyLarge,
    )
    if (state.place == null || state.manualPlace) Row(Modifier.padding(top = 8.dp)) { Quiet("להשתמש במיקום הטלפון", onClick = askLocation) }
    else if (!background && model.hasLocation) {
        Note("המיקום מתעדכן כשפותחים את האפליקציה. כדי שיתעדכן גם כשהיא סגורה, צריך לבחור \"אישור כל הזמן\".")
        Row(Modifier.padding(top = 8.dp)) { Quiet("לעדכן גם ברקע") { askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) } }
    }

    var query by rememberSaveable { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<Pair<Place, String>>>(emptyList()) }
    var hint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        hits = emptyList()
        hint = null
        if (query.trim().length < 2) return@LaunchedEffect
        delay(400)
        val found = model.search(query)
        hits = found.orEmpty()
        hint = when { found == null -> "אין חיבור כרגע. אפשר לנסות שוב בעוד רגע"; found.isEmpty() -> "לא מצאנו עיר בשם הזה"; else -> null }
    }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text("חיפוש עיר") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
    hint?.let { Note(it) }
    hits.forEach { (place, region) ->
        Column(Modifier.fillMaxWidth().clickable { model.city(place); query = "" }.heightIn(min = 48.dp).padding(vertical = 6.dp)) {
            Text(place.name, style = MaterialTheme.typography.bodyLarge)
            if (region.isNotBlank()) Text(region, color = Soft, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, Modifier.padding(top = 22.dp, bottom = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(top = 4.dp), Soft, style = MaterialTheme.typography.bodyMedium)
