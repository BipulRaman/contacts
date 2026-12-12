package `in`.bipul.contacts.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.ui.LocalAppState

/**
 * Asks which name merging contacts keeps, of [names] (one contact for each different name, the first
 * picked to start with). Merging several groups one after another, [step] says which ("2 of 3") and
 * [onSkip] leaves this one as it is.
 */
@Composable
fun MergeNameDialog(
    names: List<Contact>,
    lastNameFirst: Boolean,
    onMerge: (Contact) -> Unit,
    onDismiss: () -> Unit,
    step: String? = null,
    onSkip: (() -> Unit)? = null,
) {
    val app = LocalAppState.current
    val country = remember { app.country() }
    var picked by rememberSaveable(names.map { it.id }) { mutableLongStateOf(names.first().id) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.merge_name_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (step != null) {
                    Text(step, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                }
                Text(stringResource(R.string.merge_name_text), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.selectableGroup()) {
                    for (c in names) {
                        // Which contact it is: their first number or email, as the names can look alike.
                        val detail = c.phones.firstOrNull()?.let { PhoneNumbers.format(it.number, country) } ?: c.emails.firstOrNull()?.address
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = c.id == picked, onClick = { picked = c.id }, role = Role.RadioButton)
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = c.id == picked, onClick = null)
                            Spacer(Modifier.width(16.dp))
                            Column {
                                Text(c.displayName(lastNameFirst), style = MaterialTheme.typography.bodyLarge)
                                if (detail != null) {
                                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onMerge(names.firstOrNull { it.id == picked } ?: names.first()) }) { Text(stringResource(R.string.merge)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                if (onSkip != null) TextButton(onClick = onSkip) { Text(stringResource(R.string.skip)) }
            }
        },
    )
}
