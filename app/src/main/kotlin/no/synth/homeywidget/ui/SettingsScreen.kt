package no.synth.homeywidget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import no.synth.homeywidget.BuildConfig
import no.synth.homeywidget.R

/** What the Homey section of the settings shows. */
enum class HomeyStatus { CONNECTED, DEMO, KEY_UNREADABLE }

@Composable
fun SettingsScreen(
    status: HomeyStatus,
    /** The saved address, without the scheme. */
    host: String,
    onChangeHomey: () -> Unit,
    onBack: () -> Unit,
    snackbarHost: SnackbarHostState,
) {
    Scaffold(
        topBar = { AppBar(stringResource(R.string.settings), onBack) },
        snackbarHost = { SnackbarHost(snackbarHost) },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader(stringResource(R.string.section_homey))
            when (status) {
                HomeyStatus.CONNECTED -> ListItem(
                    headlineContent = { Text(host) },
                    supportingContent = { Text(stringResource(R.string.homey_status_connected)) },
                    trailingContent = { TextButton(onClick = onChangeHomey) { Text(stringResource(R.string.change)) } },
                )
                HomeyStatus.DEMO -> ListItem(
                    headlineContent = { Text(stringResource(R.string.demo_mode)) },
                    supportingContent = { Text(stringResource(R.string.demo_made_up)) },
                    trailingContent = { Button(onClick = onChangeHomey) { Text(stringResource(R.string.connect_your_homey)) } },
                )
                HomeyStatus.KEY_UNREADABLE -> ListItem(
                    headlineContent = { Text(stringResource(R.string.reconnect_needed), color = MaterialTheme.colorScheme.error) },
                    supportingContent = { Text(host) },
                    trailingContent = { Button(onClick = onChangeHomey) { Text(stringResource(R.string.connect)) } },
                )
            }
            SectionHeader(stringResource(R.string.language))
            LanguageChoice(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            SectionHeader(stringResource(R.string.about))
            ListItem(
                headlineContent = { Text(stringResource(R.string.version, BuildConfig.VERSION_NAME)) },
            )
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageChoice(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val current = remember { AppLanguage.current(context) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            AppLanguage.entries.forEachIndexed { i, language ->
                SegmentedButton(
                    selected = language == current,
                    onClick = { if (language != current) AppLanguage.set(context, language) },
                    shape = SegmentedButtonDefaults.itemShape(i, AppLanguage.entries.size),
                ) { Text(stringResource(language.label)) }
            }
        }
    }
}
