package no.synth.homeywidget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import android.content.Intent
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.core.net.toUri
import no.synth.homeywidget.R
import no.synth.homeywidget.homey.HomeyClient
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import no.synth.homeywidget.data.DiscoveredHomey
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun ConnectionScreen(
    currentUrl: String?,
    currentKey: String?,
    test: ConnectionTest,
    discovery: DiscoveryState,
    onSearch: () -> Unit,
    onConnect: (url: String, apiKey: String) -> Unit,
    onBack: (() -> Unit)?,
) {
    var url by rememberSaveable { mutableStateOf(currentUrl.orEmpty()) }
    var key by rememberSaveable { mutableStateOf(currentKey.orEmpty()) }
    LaunchedEffect(Unit) { onSearch() }
    // One Homey found and nothing typed yet: use it.
    LaunchedEffect(discovery.found) {
        discovery.found.singleOrNull()?.let { if (url.isBlank()) url = it.address }
    }
    Scaffold(topBar = { AppBar("Connect to Homey", onBack) }) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Create an API key in the Homey app or web interface under Settings > API Keys. Give it " +
                    "permission to view and control devices, to view zones, and to view and start flows.",
                style = MaterialTheme.typography.bodyMedium,
            )
            DiscoveryPanel(discovery, selected = url, onPick = { url = it.address }, onSearch = onSearch)
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Homey address") },
                placeholder = { Text("192.168.1.10") },
                supportingText = { Text("Local IP. The app uses https when your network allows it.") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = key,
                onValueChange = { key = it.trim() },
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            val context = LocalContext.current
            OutlinedButton(
                onClick = {
                    val web = "${HomeyClient.normalizeBaseUrl(url)}/web".toUri()
                    context.startActivity(Intent(Intent.ACTION_VIEW, web))
                },
                enabled = url.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Open Homey web interface", Modifier.padding(start = 8.dp))
            }
            if (test is ConnectionTest.Failed) {
                Text(test.message, color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = { onConnect(url, key) },
                enabled = url.isNotBlank() && key.isNotBlank() && test != ConnectionTest.Running,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (test == ConnectionTest.Running) "Connecting..." else "Test and save")
            }
        }
    }
}

@Composable
private fun DiscoveryPanel(
    discovery: DiscoveryState,
    selected: String,
    onPick: (DiscoveredHomey) -> Unit,
    onSearch: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val status = when {
                discovery.searching -> "Searching the network for Homey..."
                discovery.error != null -> "Search failed: ${discovery.error}"
                discovery.found.isEmpty() -> "No Homey found on this network. Enter the address below."
                else -> "Found on this network:"
            }
            Text(status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (discovery.searching) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TextButton(onClick = onSearch) { Text("Search again") }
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
