package `in`.bipul.contacts.ui

import android.net.Uri
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.R
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.ui.components.ContactActions
import `in`.bipul.contacts.ui.phone.PhoneAccess
import `in`.bipul.contacts.ui.transfer.Transfer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The app's screens; each has a key, so the back stack survives the process being killed. */
sealed interface Screen {
    val key: String

    data object Home : Screen {
        override val key = "home"
    }

    data class Details(val id: Long) : Screen {
        override val key get() = "details/$id"
    }

    /**
     * [id] 0 creates a contact, optionally with a [label] or a number/name ([prefill]) filled in, and
     * [hidden] from other apps from the start.
     */
    data class Edit(val id: Long, val label: String? = null, val prefill: String? = null, val hidden: Boolean = false) : Screen {
        override val key get() = "edit/$id/${Uri.encode(label.orEmpty())}/${Uri.encode(prefill.orEmpty())}/${if (hidden) "hidden" else ""}"
    }

    data class Label(val name: String) : Screen {
        override val key get() = "label/$name"
    }

    /** The contacts in no label. */
    data object Untagged : Screen {
        override val key = "untagged"
    }

    data object Trash : Screen {
        override val key = "trash"
    }

    data object Merge : Screen {
        override val key = "merge"
    }

    data object Backup : Screen {
        override val key = "backup"
    }

    /** The backup file needs the user: changes from another phone to review, damage, a newer app's file. */
    data object SyncReview : Screen {
        override val key = "sync-review"
    }

    companion object {
        fun parse(key: String): Screen? = when {
            key == Home.key -> Home
            key == Trash.key -> Trash
            key == Merge.key -> Merge
            key == Backup.key -> Backup
            key == SyncReview.key -> SyncReview
            key.startsWith("details/") -> key.removePrefix("details/").toLongOrNull()?.let(::Details)
            key.startsWith("label/") -> Label(key.removePrefix("label/"))
            key.startsWith("edit/") -> {
                val parts = key.removePrefix("edit/").split('/')
                Edit(
                    id = parts.getOrNull(0)?.toLongOrNull() ?: 0,
                    label = parts.getOrNull(1)?.let(Uri::decode)?.ifEmpty { null },
                    prefill = parts.getOrNull(2)?.let(Uri::decode)?.ifEmpty { null },
                    hidden = parts.getOrNull(3) == "hidden",
                )
            }
            else -> null
        }
    }
}

@Stable
class Navigator internal constructor(initial: List<Screen>) {
    val stack = mutableStateListOf<Screen>().apply { addAll(initial) }

    /** Whether the last move went deeper (slide in from the end) or back (slide out). */
    var forward by mutableStateOf(true)
        private set

    internal lateinit var holder: SaveableStateHolder

    val current: Screen get() = stack.last()

    fun push(screen: Screen) {
        forward = true
        stack.add(screen)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        forward = false
        forget(stack.removeAt(stack.lastIndex))
        return true
    }

    /** Swaps the current screen (a new contact's editor becomes its page once saved). */
    fun replace(screen: Screen) {
        forward = true
        val gone = stack.removeAt(stack.lastIndex)
        stack.add(screen)
        forget(gone)
    }

    fun home() {
        while (stack.size > 1) pop()
    }

    private fun forget(screen: Screen) {
        if (screen !in stack) holder.removeState(screen.key)
    }
}

@Composable
fun rememberNavigator(): Navigator {
    val holder = rememberSaveableStateHolder()
    val navigator = rememberSaveable(
        saver = listSaver(
            save = { nav -> nav.stack.map { it.key } },
            restore = { keys -> Navigator(keys.mapNotNull(Screen::parse).ifEmpty { listOf(Screen.Home) }) },
        ),
    ) { Navigator(listOf(Screen.Home)) }
    navigator.holder = holder
    return navigator
}

/** What every screen needs: the store and settings, navigation, the one-tap actions, import/export, the phone's contacts and messages. */
@Stable
class AppState(
    val app: ContactsApplication,
    val nav: Navigator,
    val actions: ContactActions,
    val transfer: Transfer,
    val phone: PhoneAccess,
    val snackbar: SnackbarHostState,
    private val scope: CoroutineScope,
) {
    val store get() = app.store
    val settings get() = app.settings

    fun country() = app.country()

    /** A contact's page. */
    fun open(contact: Contact) {
        nav.push(Screen.Details(contact.id))
    }

    /** Hides contacts from other apps (or opens them to other apps again), with Undo for those that changed. */
    fun setHidden(ids: List<Long>, hidden: Boolean) {
        val changing = ids.filter { store.current.find(it)?.let { c -> c.hidden != hidden } == true }
        if (changing.isEmpty()) return
        launch {
            val n = store.setHidden(changing, hidden)
            if (n == 0) return@launch
            val res = app.resources
            undoable(
                res.getQuantityString(if (hidden) R.plurals.hidden_done else R.plurals.unhidden_done, n, n),
                res.getString(R.string.undo),
            ) { store.setHidden(changing, !hidden) }
        }
    }

    fun launch(block: suspend CoroutineScope.() -> Unit) {
        scope.launch(block = block)
    }

    fun say(message: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message)
        }
    }

    /** A message with Undo (moving to Trash, removing from a label…). */
    fun undoable(message: String, undoLabel: String, undo: suspend () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, actionLabel = undoLabel, withDismissAction = true, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
}

val LocalAppState = staticCompositionLocalOf<AppState> { error("No AppState") }
