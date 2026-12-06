package `in`.bipul.contacts.ui.edit

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.actions.CallingCodes
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.ui.components.Glyph
import java.text.Collator
import java.util.Locale

/** A country's name in the user's language: "India", "United Kingdom". */
private fun countryName(region: String, locale: Locale): String =
    Locale.Builder().setRegion(region).build().getDisplayCountry(locale).ifEmpty { region }

/**
 * The number as kept while editing: always "+code number", with the code typed in it ("+44 7700…")
 * or else the picked country's. A "+" that isn't a whole code yet ("+4") stays as typed.
 */
internal fun numberWithCode(region: String, typed: String): String {
    val own = CallingCodes.split(typed)
    return when {
        own != null -> "+${own.first} ${own.second}"
        typed.trimStart().startsWith("+") -> typed.trimStart()
        else -> CallingCodes.of(region)?.let { "+$it $typed" } ?: typed
    }
}

/**
 * A phone number with its country, as in Google Contacts: the flag and code (tap to pick another
 * country), then the number. Typing or pasting a number with its own "+code" switches the country.
 */
@Composable
internal fun PhoneNumberRow(number: String, defaultRegion: String, onNumber: (String) -> Unit, onRemove: () -> Unit) {
    val (found, rest) = remember(number, defaultRegion) { PhoneNumbers.parts(number, defaultRegion) }
    // Picking Canada or Kazakhstan gives +1 or +7, which the US and Russia dial with too: remember which.
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val region = picked?.takeIf { CallingCodes.of(it) == CallingCodes.of(found) } ?: found
    var choosing by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.Bottom) {
        CountryCodeButton(region) { choosing = true }
        Spacer(Modifier.width(8.dp))
        Field(
            rest,
            { onNumber(numberWithCode(region, it)) },
            stringResource(R.string.phone),
            modifier = Modifier.weight(1f),
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone),
            onRemove = onRemove,
        )
    }
    if (choosing) {
        CountryCodeDialog(
            selected = region,
            onPick = { r ->
                picked = r
                onNumber(numberWithCode(r, if (rest.trimStart().startsWith("+")) "" else rest))
            },
            onDismiss = { choosing = false },
        )
    }
}

@Composable
private fun CountryCodeButton(region: String, onClick: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val code = CallingCodes.of(region)
    val description = stringResource(R.string.cd_country_code, countryName(region, locale), "+$code")
    Row(
        Modifier
            .height(56.dp)
            .clip(RoundedCornerShape(4.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.country_code), onClick = onClick)
            .semantics { contentDescription = description }
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(CallingCodes.flag(region), fontSize = 20.sp)
        Spacer(Modifier.width(6.dp))
        Text("+$code", style = MaterialTheme.typography.bodyLarge)
        Glyph(R.drawable.ic_expand_more, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Every country with its flag and code, searchable by name, code ("44" or "+44") or ISO letters. */
@Composable
private fun CountryCodeDialog(selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    var query by rememberSaveable { mutableStateOf("") }
    val countries = remember(locale) {
        val collator = Collator.getInstance(locale)
        CallingCodes.regions.map { it to countryName(it, locale) }.sortedWith(compareBy(collator) { it.second })
    }
    val shown = remember(query, countries) {
        val q = query.trim().removePrefix("+")
        if (q.isEmpty()) {
            countries
        } else {
            countries.filter { (region, name) -> name.contains(q, ignoreCase = true) || region.equals(q, ignoreCase = true) || CallingCodes.of(region).toString() == q }
        }
    }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = countries.indexOfFirst { it.first == selected }.coerceAtLeast(0))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.country_code)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    leadingIcon = { Glyph(R.drawable.ic_search, null) },
                    placeholder = { Text(stringResource(R.string.search_countries)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 380.dp).padding(top = 8.dp), state = list) {
                    items(shown, key = { it.first }) { (region, name) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onPick(region)
                                    onDismiss()
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = region == selected, onClick = null, modifier = Modifier.size(40.dp))
                            Text(CallingCodes.flag(region), fontSize = 20.sp)
                            Spacer(Modifier.width(10.dp))
                            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(
                                "+${CallingCodes.of(region)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 8.dp, end = 4.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
