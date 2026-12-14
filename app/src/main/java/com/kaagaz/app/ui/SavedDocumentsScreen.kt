package com.kaagaz.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kaagaz.app.R
import com.kaagaz.app.SavedDetailState
import com.kaagaz.app.data.SavedDocumentRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun SavedDocumentCard(row: SavedDocumentRow, onClick: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val date = Instant.ofEpochMilli(row.savedAt).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(row.title, style = MaterialTheme.typography.titleLarge)
            Text(date, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
internal fun SavedDetailScreen(state: SavedDetailState, onBack: () -> Unit) {
    MessageScreen(R.string.saved_detail_title, onBack) {
        when (state) {
            SavedDetailState.Loading -> StatusText(R.string.saved_loading, isError = false)
            SavedDetailState.Unavailable -> StatusText(R.string.saved_unavailable, isError = true)
            is SavedDetailState.Loaded -> {
                Text(state.document.title, style = MaterialTheme.typography.headlineMedium)
                if (state.document.risky) StatusText(R.string.result_status_risk, isError = true)
                Text(state.document.summary, style = MaterialTheme.typography.bodyLarge)
                DocumentPhoto(state.photo)
                Text(stringResource(R.string.ocr_heading), style = MaterialTheme.typography.titleLarge)
                SelectionContainer {
                    Text(state.document.ocrText, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
