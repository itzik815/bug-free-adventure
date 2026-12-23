package app.myvibe.ui

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.myvibe.data.open
import app.myvibe.domain.Style
import app.myvibe.widget.VibeWidget
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(model: VibeViewModel) {
    val screen by model.screen.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    var settings by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val askLocation = rememberLocationRequest(model)

    LaunchedEffect(Unit) { while (true) { delay(60_000); model.tick() } }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val backdrop by produceState<ImageBitmap?>(null, screen.vibe.photo, screen.state.customPhoto) { value = model.backdrop(screen)?.asImageBitmap() }
        Crossfade(backdrop, label = "backdrop") { b ->
            if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x99080B16), Color(0xB3080B16), Color(0xE6080B16)))))

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("MY VIBE", style = MaterialTheme.typography.titleLarge, color = Color.White)
                    Spacer(Modifier.weight(1f))
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp).semantics { contentDescription = "מעדכן" }, Color.White, 1.5.dp)
                    TextButton({ settings = true }) { Text("הגדרות", color = Color.White) }
                }

                Preview(model, screen, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).aspectRatio(1.95f))

                message?.let { Text(it, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), Soft, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium) }

                if (screen.state.place == null) Panel {
                    Text("מה מזג האוויר אצלך?", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text("מספיק מיקום משוער. אפשר גם לבחור עיר בלי לאשר מיקום.", color = Soft, style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                        Solid("להשתמש במיקום", askLocation)
                        Quiet("לבחור עיר") { settings = true }
                    }
                }

                Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Crossfade(screen.vibe.quote, label = "quote") { q ->
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(q.text, style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center)
                            q.source?.let { Text(it, Modifier.padding(top = 4.dp), Soft, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                        Quiet("משפט אחר") { model.nextQuote() }
                        val custom = screen.state.customPhoto != 0L
                        Quiet(if (custom) "לתמונות המתחלפות" else "רקע אחר", enabled = screen.state.choices.style != Style.SKY) { model.nextPhoto() }
                    }
                }

                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("השיר לרגע הזה", color = Soft, style = MaterialTheme.typography.bodySmall)
                            Text(screen.vibe.song.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(screen.vibe.song.artist, color = Soft, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Quiet("שיר אחר") { model.nextSong() }
                        Spacer(Modifier.width(8.dp))
                        Solid("לנגן") { context.start(screen.state.music.open(screen.vibe.song), "לא נמצאה אפליקציה שפותחת את השיר") }
                    }
                }

                Text("עיצוב", Modifier.padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 4.dp), Color.White, style = MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(4.dp)) {
                    Style.entries.forEach { s -> StyleChoice(model, screen, s) }
                }

                Column(Modifier.fillMaxWidth().padding(24.dp)) {
                    Solid("הוספה למסך הבית", { pin(context) }, Modifier.fillMaxWidth().heightIn(min = 52.dp))
                }
            }
        }
    }
    if (settings) SettingsSheet(model, screen, askLocation) { settings = false }
}

internal val Soft = Color(0xFFD5D9E6)

/** The same picture the home screen shows, drawn by the same code. */
@Composable
private fun Preview(model: VibeViewModel, screen: Screen, modifier: Modifier) = BoxWithConstraints(modifier) {
    val density = LocalDensity.current.density
    val (w, h) = maxWidth.value to maxHeight.value
    val image by produceState<ImageBitmap?>(null, screen, w, h) { value = model.draw(screen, w, h, density, screen.state.choices.style).asImageBitmap() }
    Crossfade(image, label = "widget") { i -> if (i != null) Image(i, screen.vibe.spoken, Modifier.fillMaxSize()) }
}

@Composable
private fun StyleChoice(model: VibeViewModel, screen: Screen, style: Style) {
    val selected = screen.state.choices.style == style
    val density = LocalDensity.current.density
    Column(
        Modifier.width(188.dp).clip(RoundedCornerShape(26.dp))
            .selectable(selected, role = Role.RadioButton) { model.style(style) }
            .then(if (selected) Modifier.background(Color.White.copy(alpha = .13f)).border(1.dp, Color.White.copy(alpha = .55f), RoundedCornerShape(26.dp)) else Modifier)
            .padding(8.dp),
    ) {
        // Drawn at full size and shown small, so each thumbnail is a true miniature.
        val image by produceState<ImageBitmap?>(null, screen.vibe, screen.state.customPhoto) { value = model.draw(screen, 330f, 172f, density * .56f, style).asImageBitmap() }
        Box(Modifier.fillMaxWidth().aspectRatio(330f / 172f)) { image?.let { Image(it, null, Modifier.fillMaxSize()) } }
        Text(style.title, Modifier.padding(horizontal = 8.dp), Color.White, style = MaterialTheme.typography.labelLarge)
        Text(style.about, Modifier.padding(horizontal = 8.dp), Soft, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
        .background(Color.White.copy(alpha = .1f), RoundedCornerShape(24.dp))
        .border(BorderStroke(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .28f), Color.White.copy(alpha = .06f)))), RoundedCornerShape(24.dp))
        .padding(16.dp),
) { content() }

@Composable
internal fun Solid(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    Button(onClick, modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 18.dp)) { Text(text, maxLines = 1) }

@Composable
internal fun Solid(text: String, onClick: () -> Unit) = Solid(text, onClick, Modifier)

@Composable
internal fun Quiet(text: String, enabled: Boolean = true, onClick: () -> Unit) = Button(
    onClick, Modifier.heightIn(min = 44.dp), enabled,
    colors = ButtonDefaults.buttonColors(Color.White.copy(alpha = .14f), Color.White, Color.White.copy(alpha = .06f), Color.White.copy(alpha = .4f)),
    contentPadding = PaddingValues(horizontal = 16.dp),
) { Text(text, maxLines = 1) }

/** Asks for the location; when Android will no longer show the question, opens the app's settings instead. */
@Composable
private fun rememberLocationRequest(model: VibeViewModel): () -> Unit {
    val context = LocalContext.current
    var asked by remember { mutableStateOf(0L) }
    val launcher = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        if (ok) model.phoneLocation()
        else if (System.currentTimeMillis() - asked < 400 && (context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) == false) context.openAppSettings()
    }
    return {
        if (model.hasLocation) model.phoneLocation()
        else { asked = System.currentTimeMillis(); launcher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
    }
}

internal fun Context.openAppSettings() =
    start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)), "לא הצלחנו לפתוח את ההגדרות")

private fun Context.start(intent: Intent, failure: String) = try {
    startActivity(intent)
} catch (_: ActivityNotFoundException) {
    Toast.makeText(this, failure, Toast.LENGTH_LONG).show()
}

private fun pin(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    val asked = manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(ComponentName(context, VibeWidget::class.java), null, null)
    if (!asked) Toast.makeText(context, "לחיצה ארוכה על מסך הבית, ואז ווידג'טים ו-MY VIBE", Toast.LENGTH_LONG).show()
}
