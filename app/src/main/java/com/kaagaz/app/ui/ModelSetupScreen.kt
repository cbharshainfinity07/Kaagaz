package com.kaagaz.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kaagaz.app.R
import com.kaagaz.app.ai.MODEL_FILENAME

@Composable
internal fun ModelSetupScreen(missingAfterCheck: Boolean, onCheck: () -> Unit, onContinue: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.llm_setup_title),
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.llm_setup_body), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.llm_setup_path, MODEL_FILENAME), style = MaterialTheme.typography.bodyLarge)
        if (missingAfterCheck) StatusText(R.string.llm_setup_missing, isError = true)

        PrimaryButton(R.string.llm_setup_check, onCheck)
        PrimaryButton(R.string.llm_setup_skip, onContinue)
    }
}
