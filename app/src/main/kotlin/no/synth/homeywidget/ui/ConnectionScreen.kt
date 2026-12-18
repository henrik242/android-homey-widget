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
import androidx.compose.runtime.Composable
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
    test: ConnectionTest,
    onConnect: (url: String, apiKey: String) -> Unit,
    onBack: (() -> Unit)?,
) {
    var url by rememberSaveable { mutableStateOf(currentUrl.orEmpty()) }
    var key by rememberSaveable { mutableStateOf("") }
    Scaffold(topBar = { AppBar("Connect to Homey", onBack) }) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Create an API key in the Homey app under Settings > API Keys. Give it permission to " +
                    "view and control devices and to view and start flows.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Homey address") },
                placeholder = { Text("192.168.1.10") },
                supportingText = { Text("Local IP, or https://192-168-1-10.homey.homeylocal.com") },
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
