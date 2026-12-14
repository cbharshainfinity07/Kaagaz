package com.kaagaz.app.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kaagaz.app.ContactState
import com.kaagaz.app.R
import com.kaagaz.app.ScanViewModel
import com.kaagaz.app.actions.normalizeTrustedPhone
import com.kaagaz.app.actions.safeContactName
import kotlinx.coroutines.launch

internal enum class AppLanguage(val tag: String, val label: Int) {
    ENGLISH("en-IN", R.string.settings_english),
    HINDI("hi-IN", R.string.settings_hindi),
}

internal fun selectedAppLanguage(): AppLanguage? {
    val locales = AppCompatDelegate.getApplicationLocales()
    if (locales.isEmpty) return null
    val current = locales[0]?.language
    return AppLanguage.entries.firstOrNull { it.tag.substringBefore('-') == current }
}

@Composable
internal fun SettingsScreen(onBack: () -> Unit, onLanguage: () -> Unit, onContact: () -> Unit) {
    MessageScreen(R.string.settings_title, onBack, showBack = false) {
        PrimaryButton(R.string.settings_language, onLanguage)
        PrimaryButton(R.string.settings_contact, onContact)
    }
}

@Composable
internal fun LanguageSettingsScreen(onBack: () -> Unit) {
    val configuration = LocalConfiguration.current
    var selected by remember(configuration) { mutableStateOf(selectedAppLanguage()) }
    MessageScreen(R.string.settings_language, onBack, showBack = false) {
        Text(
            selected?.let { stringResource(R.string.settings_selected_language, stringResource(it.label)) }
                ?: stringResource(R.string.settings_following_phone),
            style = MaterialTheme.typography.bodyLarge,
        )
        AppLanguage.entries.forEach { language ->
            PrimaryButton(
                label = language.label,
                onClick = {
                    selected = language
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
                },
                enabled = selected != language,
            )
        }
    }
}

@Composable
internal fun TrustedContactSettings(viewModel: ScanViewModel, onBack: () -> Unit) {
    val state by viewModel.trustedContact.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var nameEdit by rememberSaveable { mutableStateOf<String?>(null) }
    var phoneEdit by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var feedback by rememberSaveable { mutableStateOf<Int?>(null) }
    MessageScreen(R.string.settings_contact, onBack) {
        when (val loaded = state) {
            ContactState.Loading -> StatusText(R.string.settings_contact_loading, isError = false)
            ContactState.Unavailable -> StatusText(R.string.settings_contact_unavailable, isError = true)
            is ContactState.Loaded -> {
                val name = nameEdit ?: loaded.contact?.name.orEmpty()
                val phone = phoneEdit ?: loaded.contact?.phone.orEmpty()
                val remove = loaded.contact != null && name.isBlank() && phone.isBlank()
                val valid = safeContactName(name) != null && normalizeTrustedPhone(phone) != null
                Text(stringResource(R.string.settings_contact_hint), style = MaterialTheme.typography.bodyLarge)
                ContactFields(
                    name = name,
                    phone = phone,
                    enabled = !busy,
                    onName = { nameEdit = it; feedback = null },
                    onPhone = { phoneEdit = it; feedback = null },
                )
                PrimaryButton(
                    label = when {
                        busy -> R.string.action_working
                        remove -> R.string.settings_remove_contact
                        else -> R.string.settings_save_contact
                    },
                    enabled = !busy && (valid || remove),
                    onClick = save@{
                        if (busy) return@save
                        busy = true
                        feedback = null
                        scope.launch {
                            try {
                                feedback = if (remove) {
                                    if (viewModel.removeTrustedContact()) R.string.settings_removed_contact
                                    else R.string.settings_contact_write_failed
                                } else {
                                    val saved = viewModel.saveTrustedContact(name, phone)
                                    if (saved == null) R.string.settings_contact_write_failed
                                    else {
                                        nameEdit = saved.name
                                        phoneEdit = saved.phone
                                        R.string.settings_saved_contact
                                    }
                                }
                            } finally {
                                busy = false
                            }
                        }
                    },
                )
                feedback?.let { StatusText(it, isError = it == R.string.settings_contact_write_failed) }
            }
        }
    }
}

@Composable
internal fun ContactFields(
    name: String,
    phone: String,
    enabled: Boolean,
    onName: (String) -> Unit,
    onPhone: (String) -> Unit,
) {
    val invalidPhone = phone.isNotBlank() && normalizeTrustedPhone(phone) == null
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { onName(it.take(80)) },
            label = { Text(stringResource(R.string.action_contact_name)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
        )
        OutlinedTextField(
            value = phone,
            onValueChange = { onPhone(it.take(24)) },
            label = { Text(stringResource(R.string.action_contact_phone)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            textStyle = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            isError = invalidPhone,
            supportingText = if (invalidPhone) {
                { Text(stringResource(R.string.settings_invalid_phone), style = MaterialTheme.typography.bodyLarge) }
            } else null,
        )
    }
}
