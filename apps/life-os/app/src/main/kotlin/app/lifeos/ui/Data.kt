package app.lifeos.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.AppContainer
import app.lifeos.data.AppSettings
import app.lifeos.lifeApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** The app's dependency container, from any composable. */
@Composable
fun container(): AppContainer = LocalContext.current.lifeApp.container

/** Collects a flow created once per composition (and again when [keys] change). */
@Composable
fun <T> collect(vararg keys: Any?, initial: T, flow: AppContainer.() -> Flow<T>): State<T> {
    val c = container()
    val f = remember(*keys) { c.flow() }
    return f.collectAsStateWithLifecycle(initial)
}

@Composable
fun appSettings(): AppSettings? = collect(initial = null as AppSettings?) { settings.settings }.value

/** Runs a database write off the main thread, then refreshes scheduled notifications. */
fun AppContainer.write(block: suspend AppContainer.() -> Unit) {
    scope.launch { block(); changed() }
}
