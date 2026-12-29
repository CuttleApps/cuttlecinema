@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.cuttlecinema.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.data.FoundServer
import io.github.shoalapps.cuttlecinema.data.MediaServers
import io.github.shoalapps.cuttlecinema.data.SavedServer
import io.github.shoalapps.cuttlecinema.data.SignInCode
import io.github.shoalapps.cuttlecinema.data.SourceException
import io.github.shoalapps.cuttlecinema.ui.components.LocalBottomPadding
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text

/** Finding a Silo, Jellyfin or Emby server and signing in to it. */
@Composable
fun ServerScreen(onBack: () -> Unit) {
    val servers = AppGraph.servers
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<FoundServer?>(null) }
    var name by remember { mutableStateOf("") }
    // Only ever held here, until the server has it.
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf<SignInCode?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun work(what: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch { try { what() } catch (e: SourceException) { problem = e.message } finally { busy = false } }
    }
    fun done(server: SavedServer) { AppGraph.store.saveServer(server); AppGraph.sync.refresh(); onBack() }
    fun find() = work { found = servers.find(address) }
    fun signIn() { val server = found ?: return; val secret = password; password = ""; work { done(servers.signIn(server, name, secret)) } }

    // Looks now and then whether the code has been approved.
    LaunchedEffect(code) {
        val server = found ?: return@LaunchedEffect
        val waiting = code ?: return@LaunchedEffect
        try {
            while (true) {
                delay(3_000)
                servers.checkCode(server, waiting)?.let { done(it); return@LaunchedEffect }
            }
        } catch (e: SourceException) { problem = e.message; code = null }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("Media server", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).imePadding().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = LocalBottomPadding.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val server = found
            val waiting = code
            when {
                server == null -> {
                    Small("Watch your own films and shows from Silo, Jellyfin or Emby.")
                    OutlinedTextField(
                        address, { address = it; problem = null }, Modifier.fillMaxWidth().testTag("server-address"),
                        label = { Text("Server address") }, placeholder = { Text("192.168.1.20:8096", localise = false) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onGo = { find() }),
                    )
                    Button(onClick = ::find, enabled = address.isNotBlank() && !busy, modifier = Modifier.testTag("server-find")) { Text("Next") }
                }
                waiting != null -> {
                    Text(waiting.code, localise = false, style = MaterialTheme.typography.displayMedium, modifier = Modifier.testTag("server-code"))
                    Small(if (server.silo) "Approve this code in a Silo app you're signed in to, or on Silo's web page at /activate." else "Approve this code in Jellyfin, where you're signed in: open your profile and choose Quick Connect.")
                    TextButton(onClick = { code = null }) { Text("Use a password instead") }
                }
                else -> {
                    Text(server.name, localise = false, style = MaterialTheme.typography.titleMedium)
                    if (server.plain && !MediaServers.isHome(server.host)) Small("This address isn't secure, so others on the way could read your password. An address that starts with https is safer.")
                    OutlinedTextField(
                        name, { name = it }, Modifier.fillMaxWidth().testTag("server-name").semantics { contentType = ContentType.Username },
                        label = { Text("Name") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    )
                    OutlinedTextField(
                        password, { password = it }, Modifier.fillMaxWidth().testTag("server-password").semantics { contentType = ContentType.Password },
                        label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) signIn() }),
                    )
                    if (server.silo) Small("For one of several Silo profiles, put its name after yours, like sam#Alex.")
                    Small("Your password goes straight to your server, and CuttleCinema doesn't keep it.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = ::signIn, enabled = name.isNotBlank() && !busy, modifier = Modifier.testTag("server-sign-in")) { Text("Sign in") }
                        if (server.codes) OutlinedButton(onClick = { work { code = servers.code(server) } }, enabled = !busy) { Text("Use a code") }
                    }
                    TextButton(onClick = { found = null; problem = null }) { Text("Another address") }
                }
            }
            if (busy) LoadingIndicator()
            problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("server-problem")) }
        }
    }
}

@Composable
private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
