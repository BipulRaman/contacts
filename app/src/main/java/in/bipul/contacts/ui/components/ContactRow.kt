package `in`.bipul.contacts.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.ui.theme.Depth

/**
 * A contact in a list: avatar, name and the number one-tap Call dials, then the one-tap Call and
 * WhatsApp buttons (long-press either to pick another number). [actions] null hides the buttons;
 * [hidden] badges the avatar, in lists of open and hidden contacts together.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactRow(
    contact: Contact,
    name: String,
    subtitle: String?,
    actions: ContactActions?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    hidden: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = onLongClickLabel)
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            BadgedAvatar(contact, name, 44.dp, hidden = hidden && !selected)
            if (selected) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) { Glyph(R.drawable.ic_check, null, tint = MaterialTheme.colorScheme.onPrimary) }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name.ifBlank { stringResource(R.string.no_name) },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (actions != null && contact.phones.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            QuickButton(
                R.drawable.ic_call,
                stringResource(R.string.cd_call, name),
                Depth.Call,
                onClick = { actions.call(contact) },
                onLongClick = { actions.pick(contact, PhoneAction.CALL) },
            )
            Spacer(Modifier.width(8.dp))
            QuickButton(
                R.drawable.ic_whatsapp,
                stringResource(R.string.cd_whatsapp, name),
                Depth.WhatsApp,
                onClick = { actions.whatsApp(contact) },
                onLongClick = { actions.pick(contact, PhoneAction.WHATSAPP) },
            )
        }
        trailing()
    }
}
