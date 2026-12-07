package `in`.bipul.contacts.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.data.ContactsState
import `in`.bipul.contacts.data.Preferences
import `in`.bipul.contacts.ui.components.LocalPhotoCache
import `in`.bipul.contacts.ui.components.NumberPicker
import `in`.bipul.contacts.ui.components.PhotoCache
import `in`.bipul.contacts.ui.components.rememberContactActions
import `in`.bipul.contacts.ui.details.DetailsScreen
import `in`.bipul.contacts.ui.edit.EditScreen
import `in`.bipul.contacts.ui.home.HomeScreen
import `in`.bipul.contacts.ui.screens.BackupScreen
import `in`.bipul.contacts.ui.screens.LabelScreen
import `in`.bipul.contacts.ui.screens.MergeScreen
import `in`.bipul.contacts.ui.screens.SettingsScreen
import `in`.bipul.contacts.ui.screens.TrashScreen
import `in`.bipul.contacts.ui.theme.ContactsTheme
import `in`.bipul.contacts.ui.theme.LocalDarkTheme
import `in`.bipul.contacts.ui.transfer.TransferDialogs
import `in`.bipul.contacts.ui.transfer.rememberTransfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Something another app (or a Caller ID notification) asked the app to do. */
sealed interface Request {
    data class OpenContact(val uid: String) : Request
    data class Import(val uris: List<Uri>) : Request
    data class ImportText(val text: String) : Request
}

@Composable
fun ContactsApp(app: ContactsApplication, requests: SnapshotStateList<Request>, onDarkTheme: (Boolean) -> Unit) {
    val state by app.store.contacts.collectAsState()
    val prefs by app.settings.values.collectAsState()
    LaunchedEffect(Unit) {
        app.store.load()
        app.autoBackup.start()
    }
    ContactsTheme(prefs) {
        val dark = LocalDarkTheme.current
        LaunchedEffect(dark) { onDarkTheme(dark) }
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val say: (String) -> Unit = remember {
            { message ->
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(message)
                }
            }
        }
        val country: () -> String = remember { { app.country() } }
        val wholeNames: () -> Boolean = remember { { app.settings.current.wholeNames } }
        val actions = rememberContactActions(app.store, app.settings, country, say)
        val transfer = rememberTransfer(app.store, app.backup, country, wholeNames, say)
        val nav = rememberNavigator()
        val appState = remember { AppState(app, nav, actions, transfer, snackbar, scope) }
        val photos = remember { PhotoCache(app.store.photos) }
        BackHandler(enabled = nav.stack.size > 1) { nav.pop() }
        LifecycleResumeEffect(Unit) {
            // Android may have backed the app up (in a process of its own) while it was away, and the
            // user's other phone may have changed contacts.
            scope.launch(Dispatchers.IO) { app.backup.refresh() }
            app.autoBackup.syncSoon()
            onPauseOrDispose { }
        }

        CompositionLocalProvider(LocalPhotoCache provides photos, LocalAppState provides appState) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                AnimatedContent(
                    targetState = nav.current,
                    contentKey = { it.key },
                    transitionSpec = {
                        val forward = nav.forward
                        (fadeIn(tween(220, delayMillis = 40)) + slideInHorizontally(tween(280)) { if (forward) it / 6 else -it / 6 }) togetherWith
                            (fadeOut(tween(160)) + slideOutHorizontally(tween(280)) { if (forward) -it / 6 else it / 6 })
                    },
                    label = "screen",
                ) { screen ->
                    nav.holder.SaveableStateProvider(screen.key) { ScreenContent(screen, state, prefs) }
                }
            }
            NumberPicker(actions, remember(prefs.country) { app.country() })
            TransferDialogs(transfer)
        }

        val request = requests.firstOrNull()
        LaunchedEffect(request, state.loaded) {
            if (request == null || !state.loaded) return@LaunchedEffect
            requests.remove(request)
            when (request) {
                is Request.OpenContact -> app.store.current.findByUid(request.uid)?.takeIf { !it.inTrash }?.let {
                    nav.home()
                    nav.push(Screen.Details(it.id))
                }
                is Request.Import -> transfer.importUris(request.uris)
                is Request.ImportText -> transfer.importText(request.text)
            }
        }
    }
}

@Composable
private fun ScreenContent(screen: Screen, state: ContactsState, prefs: Preferences) {
    // Until the contacts are read (a moment), only the home screen can show; the others need their contact.
    if (!state.loaded && screen != Screen.Home) return
    when (screen) {
        Screen.Home -> HomeScreen(state, prefs)
        is Screen.Details -> DetailsScreen(state.find(screen.id), prefs)
        is Screen.Edit -> EditScreen(screen, state)
        is Screen.Label -> LabelScreen(screen.name, state, prefs)
        Screen.Trash -> TrashScreen(state, prefs)
        Screen.Settings -> SettingsScreen(prefs)
        Screen.Merge -> MergeScreen(state, prefs)
        Screen.Backup -> BackupScreen(state, prefs)
    }
}
