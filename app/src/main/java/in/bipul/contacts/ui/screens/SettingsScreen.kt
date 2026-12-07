package `in`.bipul.contacts.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import `in`.bipul.contacts.BuildConfig
import `in`.bipul.contacts.R
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.callerid.CallerId
import `in`.bipul.contacts.data.Preferences
import `in`.bipul.contacts.data.ThemeMode
import `in`.bipul.contacts.data.WhatsAppApp
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.components.ChoiceDialog
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.components.InfoCard
import `in`.bipul.contacts.ui.components.SectionHeader
import java.util.Locale

private fun countryName(code: String): String = Locale.Builder().setRegion(code).build().displayCountry.ifEmpty { code }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(prefs: Preferences) {
    val app = LocalAppState.current
    val context = LocalContext.current
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var roleHeld by remember { mutableStateOf(CallerId.isRoleHeld(context)) }
    var canNotify by remember { mutableStateOf(CallerId.canNotify(context)) }
    LifecycleResumeEffect(Unit) {
        // Back from the system's settings: the role or notification permission may have changed.
        roleHeld = CallerId.isRoleHeld(context)
        canNotify = CallerId.canNotify(context)
        onPauseOrDispose { }
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canNotify = CallerId.canNotify(context) }
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !CallerId.canNotify(context)) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        roleHeld = CallerId.isRoleHeld(context)
        if (roleHeld) askNotifications()
    }
    fun requestRole() {
        CallerId.roleRequest(context)?.let(role::launch)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { IconButton(onClick = { app.nav.pop() }) { Glyph(R.drawable.ic_arrow_back, stringResource(R.string.cd_back)) } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            item { SectionHeader(stringResource(R.string.settings_display)) }
            item {
                Setting(R.drawable.ic_sort, stringResource(R.string.sort_by), stringResource(if (prefs.sortByLastName) R.string.sort_last_name else R.string.sort_first_name)) {
                    dialog = "sort"
                }
            }
            item {
                Setting(R.drawable.ic_person_outline, stringResource(R.string.name_format), stringResource(if (prefs.lastNameFirst) R.string.name_last_first else R.string.name_first_first)) {
                    dialog = "name"
                }
            }
            item {
                Toggle(R.drawable.ic_edit, stringResource(R.string.whole_names), stringResource(R.string.whole_names_detail), prefs.wholeNames) { on ->
                    app.settings.update { it.copy(wholeNames = on) }
                }
            }
            item {
                val theme = when (prefs.theme) {
                    ThemeMode.SYSTEM -> R.string.theme_system
                    ThemeMode.LIGHT -> R.string.theme_light
                    ThemeMode.DARK -> R.string.theme_dark
                }
                Setting(R.drawable.ic_palette, stringResource(R.string.theme), stringResource(theme)) { dialog = "theme" }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                item {
                    Toggle(R.drawable.ic_sparkle, stringResource(R.string.dynamic_colour), stringResource(R.string.dynamic_colour_detail), prefs.dynamicColor) { on ->
                        app.settings.update { it.copy(dynamicColor = on) }
                    }
                }
            }

            item { SectionHeader(stringResource(R.string.settings_calling)) }
            item {
                Toggle(R.drawable.ic_call, stringResource(R.string.direct_call), stringResource(R.string.direct_call_detail), prefs.directCall) { on ->
                    app.settings.update { it.copy(directCall = on) }
                }
            }
            item {
                val value = if (prefs.country.isEmpty()) {
                    stringResource(R.string.country_automatic, countryName(PhoneNumbers.detectedCountry(context)))
                } else {
                    countryName(prefs.country)
                }
                Setting(R.drawable.ic_public, stringResource(R.string.default_country), value) { dialog = "country" }
            }
            item {
                val value = when (prefs.whatsApp) {
                    WhatsAppApp.AUTO -> R.string.whatsapp_automatic
                    WhatsAppApp.WHATSAPP -> R.string.whatsapp_messenger
                    WhatsAppApp.BUSINESS -> R.string.whatsapp_business
                }
                Setting(R.drawable.ic_whatsapp, stringResource(R.string.whatsapp_opens), stringResource(value)) { dialog = "whatsapp" }
            }

            item { SectionHeader(stringResource(R.string.caller_id)) }
            item {
                val status = when {
                    !CallerId.isSupported -> R.string.caller_id_unsupported
                    !prefs.callerId -> R.string.caller_id_detail
                    !roleHeld -> R.string.caller_id_needs_role
                    !canNotify -> R.string.caller_id_needs_notifications
                    else -> R.string.caller_id_on
                }
                Toggle(
                    R.drawable.ic_phone_in_talk, stringResource(R.string.caller_id), stringResource(status),
                    checked = prefs.callerId && CallerId.isSupported, enabled = CallerId.isSupported,
                    onDetailClick = when {
                        prefs.callerId && !roleHeld -> ::requestRole
                        prefs.callerId && !canNotify -> ::askNotifications
                        else -> null
                    },
                ) { on ->
                    app.settings.update { it.copy(callerId = on) }
                    if (on) {
                        if (!roleHeld) requestRole() else askNotifications()
                    }
                }
            }
            if (roleHeld) {
                item {
                    Setting(R.drawable.ic_tune, stringResource(R.string.caller_id_release), null) {
                        app.actions.open(Intent(AndroidSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.caller_id_role_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 72.dp, end = 24.dp, top = 4.dp, bottom = 8.dp),
                )
            }

            item { SectionHeader(stringResource(R.string.settings_privacy)) }
            item { InfoCard(R.drawable.ic_shield, stringResource(R.string.privacy_text)) }
            item {
                val backup by app.app.backup.values.collectAsState()
                Setting(R.drawable.ic_backup, stringResource(R.string.backup), backupSummary(backup, rememberNeedsScreenLock())) {
                    app.nav.push(Screen.Backup)
                }
            }

            item { SectionHeader(stringResource(R.string.settings_about)) }
            item { Setting(R.drawable.ic_info, stringResource(R.string.app_name), stringResource(R.string.version, BuildConfig.VERSION_NAME), onClick = null) }
        }
    }

    when (dialog) {
        "sort" -> ChoiceDialog(
            stringResource(R.string.sort_by),
            listOf(false to stringResource(R.string.sort_first_name), true to stringResource(R.string.sort_last_name)),
            prefs.sortByLastName, { v -> app.settings.update { it.copy(sortByLastName = v) } },
        ) { dialog = null }
        "name" -> ChoiceDialog(
            stringResource(R.string.name_format),
            listOf(false to stringResource(R.string.name_first_first), true to stringResource(R.string.name_last_first)),
            prefs.lastNameFirst, { v -> app.settings.update { it.copy(lastNameFirst = v) } },
        ) { dialog = null }
        "theme" -> ChoiceDialog(
            stringResource(R.string.theme),
            listOf(
                ThemeMode.SYSTEM to stringResource(R.string.theme_system),
                ThemeMode.LIGHT to stringResource(R.string.theme_light),
                ThemeMode.DARK to stringResource(R.string.theme_dark),
            ),
            prefs.theme, { v -> app.settings.update { it.copy(theme = v) } },
        ) { dialog = null }
        "whatsapp" -> ChoiceDialog(
            stringResource(R.string.whatsapp_opens),
            listOf(
                WhatsAppApp.AUTO to stringResource(R.string.whatsapp_automatic),
                WhatsAppApp.WHATSAPP to stringResource(R.string.whatsapp_messenger),
                WhatsAppApp.BUSINESS to stringResource(R.string.whatsapp_business),
            ),
            prefs.whatsApp, { v -> app.settings.update { it.copy(whatsApp = v) } },
        ) { dialog = null }
        "country" -> CountryDialog(prefs.country, onPick = { code -> app.settings.update { it.copy(country = code) } }) { dialog = null }
    }
}

@Composable
private fun Setting(icon: Int, title: String, value: String?, onClick: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Toggle(
    icon: Int,
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean = true,
    onDetailClick: (() -> Unit)? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onDetailClick?.invoke() ?: onChange(!checked) }
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = if (onDetailClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** Every country by name, searchable, plus Automatic (from the SIM, the network or the language). */
@Composable
private fun CountryDialog(current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val countries = remember {
        Locale.getISOCountries().map { it to countryName(it) }.sortedBy { it.second.lowercase(Locale.getDefault()) }
    }
    val automatic = stringResource(R.string.country_automatic, countryName(PhoneNumbers.detectedCountry(context)))
    val shown = remember(query) { countries.filter { it.second.contains(query.trim(), ignoreCase = true) || it.first.equals(query.trim(), ignoreCase = true) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.default_country)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    leadingIcon = { Glyph(R.drawable.ic_search, null) },
                    modifier = Modifier.fillMaxWidth(),
                )
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 380.dp).padding(top = 8.dp)) {
                    if (query.isBlank()) item { CountryRow(automatic, current.isEmpty()) { onPick(""); onDismiss() } }
                    items(shown, key = { it.first }) { (code, name) ->
                        CountryRow(name, current == code) {
                            onPick(code)
                            onDismiss()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun CountryRow(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.size(40.dp))
        Text(name, style = MaterialTheme.typography.bodyLarge)
    }
}
