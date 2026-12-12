package `in`.bipul.contacts.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.theme.Depth
import `in`.bipul.contacts.ui.theme.LocalDarkTheme

/**
 * The switch that keeps a contact from other apps. On, it's only in this app; off, it's an open contact,
 * published to the phone's address book where WhatsApp and other apps see it ([published] false: once
 * the user allows contacts access).
 */
@Composable
fun HiddenSwitch(hidden: Boolean, published: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val accent = if (hidden) Depth.Hidden else MaterialTheme.colorScheme.primary
    val dark = LocalDarkTheme.current
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(24.dp),
        color = if (hidden) Depth.Hidden.copy(alpha = if (dark) 0.24f else 0.09f) else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier
                .toggleable(value = hidden, role = Role.Switch, onValueChange = onChange)
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Depth.gradient(accent)), contentAlignment = Alignment.Center) {
                Box(Modifier.matchParentSize().background(Depth.gloss))
                Glyph(if (hidden) R.drawable.ic_visibility_off else R.drawable.ic_visibility, null, Modifier.size(22.dp), tint = Color.White)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.hidden_switch_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(
                        when {
                            hidden -> R.string.hidden_switch_on
                            published -> R.string.hidden_switch_off
                            else -> R.string.hidden_switch_off_waiting
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = hidden, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = Depth.Hidden))
        }
    }
}
