package no.synth.homeywidget.ui

import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import no.synth.homeywidget.R
import no.synth.homeywidget.data.DiscoveredHomey
import no.synth.homeywidget.homey.HomeyClient

/** The Homey web app, for creating an API key when the local address is not known yet. */
private const val HOMEY_WEB = "https://my.homey.app"

/**
 * The form that connects to a Homey: on first run, and from the settings to change it. A new
 * connection is saved only after it works, so a failed try keeps the current one.
 */
@Composable
fun ConnectionScreen(
    currentUrl: String?,
    currentKey: String?,
    test: ConnectionTest,
    discovery: DiscoveryState,
    hasLocalNetwork: Boolean,
    onSearch: () -> Unit,
    onConnect: (url: String, apiKey: String) -> Unit,
    /** Starts the demo; only on first run. */
    onDemo: (() -> Unit)?,
    /** Null on first run. */
    onBack: (() -> Unit)?,
) {
    var url by rememberSaveable { mutableStateOf(currentUrl.orEmpty()) }
    var key by rememberSaveable { mutableStateOf(currentKey.orEmpty()) }
    // Search at once only with the permission; otherwise explain first and let the user start it.
    LaunchedEffect(Unit) { if (hasLocalNetwork) onSearch() }
    // One Homey found and nothing typed yet: use it.
    LaunchedEffect(discovery.found) {
        discovery.found.singleOrNull()?.let { if (url.isBlank()) url = it.address }
    }
    val context = LocalContext.current
    val changing = onBack != null
    // Someone changing the Homey has made a key before; show the steps on request.
    var showSteps by rememberSaveable { mutableStateOf(!changing) }
    Scaffold(topBar = { AppBar(stringResource(if (changing) R.string.change_homey else R.string.connect_title), onBack) }) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DiscoveryPanel(discovery, hasLocalNetwork, selected = url, onPick = { url = it.address }, onSearch = onSearch)
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.homey_address)) },
                placeholder = { Text("192.168.1.10") },
                supportingText = { Text(stringResource(R.string.homey_address_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth().clickable(enabled = changing) { showSteps = !showSteps },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.get_api_key), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (changing) {
                    Icon(
                        painterResource(if (showSteps) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                        contentDescription = null,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
            }
            if (showSteps) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.connect_step_1), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.connect_step_2), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.connect_step_3), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (showSteps) OutlinedButton(
                onClick = {
                    val web = if (url.isBlank()) HOMEY_WEB else "${HomeyClient.normalizeBaseUrl(url)}/web"
                    context.startActivity(Intent(Intent.ACTION_VIEW, web.toUri()))
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.open_web), Modifier.padding(start = 8.dp))
            }
            OutlinedTextField(
                value = key,
                onValueChange = { key = it.trim() },
                label = { Text(stringResource(R.string.api_key)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconAction(R.drawable.ic_paste, stringResource(R.string.paste)) {
                        val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                        clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.let { key = it.toString().trim() }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (test is ConnectionTest.Failed) {
                val unchanged = if (changing) " " + stringResource(R.string.connection_unchanged) else ""
                Text(test.message + unchanged, color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = { onConnect(url, key) },
                enabled = url.isNotBlank() && key.isNotBlank() && test != ConnectionTest.Running,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(if (test == ConnectionTest.Running) R.string.connecting else R.string.connect))
            }
            if (onDemo != null) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(stringResource(R.string.demo_explanation), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onDemo, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.try_demo))
                }
            }
        }
    }
}

@Composable
private fun DiscoveryPanel(
    discovery: DiscoveryState,
    hasLocalNetwork: Boolean,
    selected: String,
    onPick: (DiscoveredHomey) -> Unit,
    onSearch: () -> Unit,
) {
    if (!hasLocalNetwork) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.local_network_rationale), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onSearch) { Text(stringResource(R.string.allow_and_search)) }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val status = when {
                discovery.searching -> stringResource(R.string.searching)
                discovery.error != null -> stringResource(R.string.search_failed, discovery.error)
                discovery.found.isEmpty() -> stringResource(R.string.none_found)
                else -> stringResource(R.string.found)
            }
            Text(status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (discovery.searching) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TextButton(onClick = onSearch) { Text(stringResource(R.string.search_again)) }
            }
        }
        discovery.found.forEach { homey ->
            FilterChip(
                selected = selected == homey.address,
                onClick = { onPick(homey) },
                label = { Text("${homey.name}  ${homey.address}") },
            )
        }
    }
}
