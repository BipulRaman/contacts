package `in`.bipul.contacts.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.SwipeAction
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.theme.Depth
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** A button a swiped row shows: its icon and colour, what it does, and its name for screen readers ("Call Rahul"). */
class RowAction(
    @DrawableRes val icon: Int,
    val label: String,
    val color: Color,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null,
)

/** Which row of a list is swiped open: one at a time. */
@Stable
class SwipeRows {
    var open by mutableStateOf<Any?>(null)

    /** Closes the open row, if one is: true if it was (a tap on a row then only closes it). */
    fun close(): Boolean = (open != null).also { open = null }
}

@Composable
fun rememberSwipeRows(): SwipeRows = remember { SwipeRows() }

/**
 * A list row whose [actions] stay out of sight, leaving the row its whole width, until it's swiped
 * towards the start: then it slides aside and they show at its end. Tapping one does it and closes
 * the row; [rows] keeps one row open at a time. Screen readers offer the actions on the row itself.
 */
@Composable
fun SwipeRow(key: Any, rows: SwipeRows, actions: List<RowAction>, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val enabled = actions.isNotEmpty()
    val reveal = with(density) { if (enabled) (BUTTON * actions.size + GAP * (actions.size - 1) + START + END).toPx() else 0f }
    // 0 when closed, -reveal when open: the content moves towards the start.
    val offset = remember { Animatable(0f) }
    val open = enabled && rows.open == key
    LaunchedEffect(open, reveal) { offset.animateTo(if (open) -reveal else 0f) }
    Box(
        modifier
            .fillMaxWidth()
            .semantics {
                if (enabled) customActions = actions.map { a -> CustomAccessibilityAction(a.label) { a.onClick(); true } }
            },
    ) {
        val shown = with(density) { (-offset.value).coerceAtLeast(0f).toDp() }
        if (shown > 0.dp) {
            // Only the strip the row has moved away from: the buttons appear as it slides.
            Box(Modifier.align(Alignment.CenterEnd).width(shown).clipToBounds(), contentAlignment = Alignment.CenterEnd) {
                Row(
                    Modifier.wrapContentWidth(Alignment.End, unbounded = true).padding(start = START, end = END),
                    horizontalArrangement = Arrangement.spacedBy(GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (a in actions) {
                        QuickButton(
                            a.icon, a.label, a.color,
                            onClick = {
                                rows.open = null
                                a.onClick()
                            },
                            onLongClick = a.onLongClick?.let { long ->
                                {
                                    rows.open = null
                                    long()
                                }
                            },
                        )
                    }
                }
            }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .draggable(
                    state = rememberDraggableState { delta ->
                        scope.launch { offset.snapTo((offset.value + delta).coerceIn(-reveal, 0f)) }
                    },
                    orientation = Orientation.Horizontal,
                    enabled = enabled,
                    reverseDirection = rtl,
                    onDragStopped = { velocity ->
                        val opening = velocity < -FLING || (velocity <= FLING && offset.value < -reveal / 2)
                        if (opening) rows.open = key else if (rows.open == key) rows.open = null
                        offset.animateTo(if (opening) -reveal else 0f)
                    },
                ),
        ) { content() }
    }
}

/** The buttons a swiped contact shows: those picked in Settings, for a contact with a number. */
@Composable
fun swipeActions(contact: Contact, name: String, chosen: Set<SwipeAction>): List<RowAction> {
    if (contact.phones.isEmpty()) return emptyList()
    val actions = LocalAppState.current.actions
    return SwipeAction.entries.filter { it in chosen }.map { a ->
        when (a) {
            SwipeAction.CALL -> RowAction(
                R.drawable.ic_call, stringResource(R.string.cd_call, name), Depth.Call,
                onClick = { actions.call(contact) }, onLongClick = { actions.pick(contact, PhoneAction.CALL) },
            )
            SwipeAction.MESSAGE -> RowAction(
                R.drawable.ic_message, stringResource(R.string.cd_message, name), Depth.Message,
                onClick = { actions.message(contact) }, onLongClick = { actions.pick(contact, PhoneAction.MESSAGE) },
            )
            SwipeAction.WHATSAPP -> RowAction(
                R.drawable.ic_whatsapp, stringResource(R.string.cd_whatsapp, name), Depth.WhatsApp,
                onClick = { actions.whatsApp(contact) }, onLongClick = { actions.pick(contact, PhoneAction.WHATSAPP) },
            )
        }
    }
}

/** Taking a contact out of [label] from its swiped row (with Undo). */
@Composable
fun removeFromLabelAction(contact: Contact, name: String, label: String): RowAction {
    val app = LocalAppState.current
    return RowAction(
        R.drawable.ic_label_off, stringResource(R.string.cd_remove_from_label, name, label), MaterialTheme.colorScheme.error,
        onClick = {
            app.launch {
                app.store.setLabel(listOf(contact.id), label, member = false)
                app.undoable(app.app.getString(R.string.removed_from_label, label), app.app.getString(R.string.undo)) {
                    app.store.setLabel(listOf(contact.id), label, member = true)
                }
            }
        },
    )
}

private val BUTTON = 40.dp
private val GAP = 10.dp
private val START = 12.dp
private val END = 16.dp

/** px/s: a flick this fast opens or closes the row wherever it is. */
private const val FLING = 1200f
