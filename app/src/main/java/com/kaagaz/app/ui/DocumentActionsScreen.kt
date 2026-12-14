package com.kaagaz.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kaagaz.app.R
import com.kaagaz.app.ContactState
import com.kaagaz.app.ScanViewModel
import com.kaagaz.app.actions.ActionBlock
import com.kaagaz.app.actions.ActionHandoffs
import com.kaagaz.app.actions.ActionPolicy
import com.kaagaz.app.actions.ScanActions
import com.kaagaz.app.actions.normalizeTrustedPhone
import com.kaagaz.app.actions.safeContactName
import com.kaagaz.app.ai.ActionType
import com.kaagaz.app.data.DocumentType
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency

@Composable
internal fun DocumentActionsScreen(scan: ScanActions, viewModel: ScanViewModel, onBack: () -> Unit) {
    val options = ActionPolicy.options(scan, LocalDate.now())
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val scope = rememberCoroutineScope()
    val contactState by viewModel.trustedContact.collectAsStateWithLifecycle()
    val trusted = (contactState as? ContactState.Loaded)?.contact
    var index by rememberSaveable(scan.scanId) { mutableIntStateOf(0) }
    var pending by rememberSaveable(scan.scanId) { mutableStateOf<ActionType?>(null) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember(scan.scanId) { mutableStateOf<Int?>(null) }
    val selected = pending
    val date = scan.document.dueDate?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    val name = scan.document.sender ?: stringResource(scan.document.type.savedTitle())
    val copy = documentCopy(resources, locale, scan.document)
    val familyIntro = if (scan.document.risk.isRisky || scan.document.type == DocumentType.SUSPICIOUS) {
        stringResource(R.string.action_family_scam_message)
    } else {
        stringResource(R.string.action_family_message, stringResource(scan.document.type.savedTitle()))
    }
    val familyFacts = documentCopy(resources, locale, scan.rules)
    val familyAmount = familyFacts.amount?.takeIf { scan.rules.amountWasLabeled }?.let {
        stringResource(R.string.action_family_amount, it)
    }
    val familyDeadline = familyFacts.date?.let { stringResource(R.string.action_family_deadline, it) }
    val familyMessage = listOfNotNull(familyIntro, familyAmount, familyDeadline, stringResource(R.string.action_family_help_request))
        .joinToString(" ")

    BackHandler(enabled = selected != null || busy) {
        if (!busy) {
            pending = null
            feedback = null
        }
    }
    MessageScreen(R.string.actions_title, onBack, showBack = false) {
        feedback?.let { StatusText(it, isError = it != R.string.action_save_done) }
        if (selected == null) {
            val position = index.coerceIn(0, options.lastIndex.coerceAtLeast(0))
            val option = options.getOrNull(position)
            if (option == null) {
                StatusText(R.string.action_no_longer_available, isError = true)
                PrimaryButton(R.string.back, onBack)
            } else {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.action_position, position + 1, options.size),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(stringResource(option.type.label()), style = MaterialTheme.typography.headlineMedium)
                        Text(
                            text = stringResource(option.block?.label() ?: option.type.help()),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                PrimaryButton(
                    R.string.action_review,
                    onClick = {
                        feedback = null
                        pending = option.type
                    },
                    enabled = option.block == null,
                )
                if (options.size > 1) {
                    PrimaryButton(R.string.action_next, onClick = {
                        feedback = null
                        index = (position + 1) % options.size
                    })
                }
            }
        } else {
            var nameEdit by rememberSaveable(scan.scanId, selected) { mutableStateOf<String?>(null) }
            var phoneEdit by rememberSaveable(scan.scanId, selected) { mutableStateOf<String?>(null) }
            val contactName = nameEdit ?: trusted?.name.orEmpty()
            val phone = phoneEdit ?: trusted?.phone.orEmpty()
            val normalizedPhone = normalizeTrustedPhone(phone)
            Text(stringResource(selected.label()), style = MaterialTheme.typography.headlineMedium)
            when (selected) {
                ActionType.REMINDER -> {
                    val time = ActionHandoffs.reminderStart.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
                    Text(
                        stringResource(R.string.action_calendar_confirm, date.orEmpty(), time),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                ActionType.UPI_PAY -> ActionPolicy.payment(scan)?.let { payment ->
                    val currency = NumberFormat.getCurrencyInstance(locale).apply { this.currency = Currency.getInstance("INR") }
                    Text(payment.payee, style = MaterialTheme.typography.titleLarge)
                    Text(payment.id, style = MaterialTheme.typography.bodyLarge)
                    Text(currency.format(payment.amount), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.action_upi_confirm), style = MaterialTheme.typography.bodyLarge)
                }
                ActionType.SAVE -> Text(stringResource(R.string.action_save_confirm), style = MaterialTheme.typography.bodyLarge)
                ActionType.FAMILY_ALERT -> {
                    Text(stringResource(R.string.action_family_confirm), style = MaterialTheme.typography.bodyLarge)
                    ContactFields(
                        name = contactName,
                        phone = phone,
                        enabled = !busy,
                        onName = { nameEdit = it; feedback = null },
                        onPhone = { phoneEdit = it; feedback = null },
                    )
                    normalizedPhone?.let {
                        Text(stringResource(R.string.action_family_to, it), style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(familyMessage, style = MaterialTheme.typography.bodyLarge)
                }
            }
            val contactValid = safeContactName(contactName) != null && normalizedPhone != null
            val optionAvailable = options.any { it.type == selected && it.block == null }
            PrimaryButton(
                label = if (busy) R.string.action_working else selected.confirmLabel(),
                enabled = !busy && optionAvailable && (selected != ActionType.FAMILY_ALERT || contactValid),
                onClick = confirm@{
                    if (busy || pending != selected) return@confirm
                    val active = viewModel.confirmedScan(scan.scanId, selected)
                    if (active == null) {
                        feedback = R.string.action_no_longer_available
                        pending = null
                        return@confirm
                    }
                    busy = true
                    feedback = null
                    scope.launch {
                        try {
                            val done = when (selected) {
                                ActionType.REMINDER -> {
                                    val deadline = checkNotNull(active.document.dueDate)
                                    ActionHandoffs.openCalendar(context, deadline).also {
                                        if (!it) feedback = R.string.action_no_calendar
                                    }
                                }
                                ActionType.UPI_PAY -> {
                                    val payment = ActionPolicy.payment(active)
                                    (payment != null && ActionHandoffs.openUpi(context, payment)).also {
                                        if (!it) feedback = R.string.action_no_upi
                                    }
                                }
                                ActionType.SAVE -> viewModel.saveConfirmed(scan.scanId, name, copy.summary).also {
                                    feedback = if (it) R.string.action_save_done else R.string.action_save_failed
                                }
                                ActionType.FAMILY_ALERT -> {
                                    val contact = viewModel.rememberConfirmedContact(scan.scanId, contactName, phone)
                                    if (contact == null) {
                                        feedback = R.string.action_contact_failed
                                        false
                                    } else if (viewModel.confirmedScan(scan.scanId, selected) == null) {
                                        feedback = R.string.action_no_longer_available
                                        false
                                    } else {
                                        ActionHandoffs.openMessages(context, contact.phone, familyMessage).also {
                                            if (!it) feedback = R.string.action_no_messages
                                        }
                                    }
                                }
                            }
                            if (done) pending = null
                        } finally {
                            busy = false
                        }
                    }
                },
            )
            PrimaryButton(R.string.action_cancel, onClick = {
                pending = null
                feedback = null
            }, enabled = !busy)
        }
    }
}

internal fun DocumentType.savedTitle(): Int = when (this) {
    DocumentType.UTILITY_BILL -> R.string.result_type_bill
    DocumentType.BANK_OR_GOVT_NOTICE -> R.string.result_type_notice
    DocumentType.SUSPICIOUS -> R.string.result_type_suspicious
    DocumentType.OTHER -> R.string.result_type_other
}

private fun ActionType.label(): Int = when (this) {
    ActionType.REMINDER -> R.string.action_calendar
    ActionType.UPI_PAY -> R.string.action_upi
    ActionType.SAVE -> R.string.action_save
    ActionType.FAMILY_ALERT -> R.string.action_family
}

private fun ActionType.help(): Int = when (this) {
    ActionType.REMINDER -> R.string.action_calendar_help
    ActionType.UPI_PAY -> R.string.action_upi_help
    ActionType.SAVE -> R.string.action_save_help
    ActionType.FAMILY_ALERT -> R.string.action_family_help
}

private fun ActionType.confirmLabel(): Int = when (this) {
    ActionType.REMINDER -> R.string.action_confirm_calendar
    ActionType.UPI_PAY -> R.string.action_confirm_upi
    ActionType.SAVE -> R.string.action_confirm_save
    ActionType.FAMILY_ALERT -> R.string.action_confirm_family
}

private fun ActionBlock.label(): Int = when (this) {
    ActionBlock.RISK -> R.string.action_upi_risk_block
    ActionBlock.MISSING_PAYMENT_DETAILS -> R.string.action_upi_details_block
    ActionBlock.PAST_DEADLINE -> R.string.action_calendar_past
}
