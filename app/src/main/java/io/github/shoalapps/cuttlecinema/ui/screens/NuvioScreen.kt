@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.cuttlecinema.ui.screens

import android.text.format.DateUtils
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
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import io.github.shoalapps.cuttlecinema.ui.components.LocalBottomPadding
import io.github.shoalapps.cuttlecinema.ui.components.openExternal
import io.github.shoalapps.common.expressive.SettingsToggle
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text

/** Signing in to Nuvio, choosing a profile, and what was brought over. */
@Composable
fun NuvioScreen(onBack: () -> Unit) {
    val account = AppGraph.nuvio
    val context = LocalContext.current
    LaunchedEffect(Unit) { account.loadProfiles() }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("Nuvio", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).imePadding().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = LocalBottomPadding.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "This brings over your add-ons, your library, your languages and where you got to. Where you get to here goes back to Nuvio. Nothing else there is changed or deleted.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when {
                !account.signedIn -> SignIn(account.busy, account::signIn) { openExternal(context, "https://nuvio.tv") }
                account.profiles.isNotEmpty() -> {
                    Text("Which profile is yours?", style = MaterialTheme.typography.titleMedium)
                    account.profiles.forEach { p ->
                        // Nuvio only opens these with a PIN, which its interface for other apps has no way to check.
                        OutlinedButton(onClick = { account.choose(p) }, enabled = !p.locked && !account.busy, modifier = Modifier.fillMaxWidth()) { Text(p.name, localise = false) }
                    }
                    if (account.profiles.any { it.locked }) Text("Profiles with a PIN can't be used here.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = account::signOut) { Text("Sign out") }
                }
                else -> {
                    Text(if (account.profileName.isEmpty()) "Signed in" else "Signed in as ${account.profileName}", style = MaterialTheme.typography.titleMedium)
                    account.result?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("nuvio-result")) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = account::sync, enabled = !account.busy) { Text("Sync now") }
                        OutlinedButton(onClick = account::signOut) { Text("Sign out") }
                    }
                    SettingsToggle(
                        "Sync by itself", "While the app is open, every few hours when it's closed, and as you watch", account.byItself,
                        ListItemDefaults.segmentedShapes(0, 1),
                    ) { account.syncByItself(it) }
                    if (account.syncedAt > 0) Text(
                        "Last synced: ${DateUtils.formatDateTime(context, account.syncedAt, if (DateUtils.isToday(account.syncedAt)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("nuvio-synced"),
                    )
                    Text("Pulling down on Home syncs too. Signing out keeps what was brought over.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (account.busy) LoadingIndicator()
            account.problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("nuvio-problem")) }
        }
    }
}

@Composable
private fun SignIn(busy: Boolean, onSignIn: (String, String) -> Unit, onSite: () -> Unit) {
    var email by remember { mutableStateOf("") }
    // Only ever held here, until Nuvio has it.
    var password by remember { mutableStateOf("") }
    val ready = !busy && '@' in email && password.isNotEmpty()
    val go = { if (ready) { onSignIn(email, password); password = "" } }
    Text("Sign in here, with your Nuvio email and password.", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
        email, { email = it }, Modifier.fillMaxWidth().testTag("nuvio-email").semantics { contentType = ContentType.EmailAddress },
        label = { Text("Email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
    )
    OutlinedTextField(
        password, { password = it }, Modifier.fillMaxWidth().testTag("nuvio-password").semantics { contentType = ContentType.Password },
        label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { go() }),
    )
    Text("Your password goes straight to Nuvio to sign in, and CuttleCinema doesn't keep it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = go, enabled = ready, modifier = Modifier.testTag("nuvio-sign-in")) { Text("Sign in") }
        TextButton(onClick = onSite) { Text("Open Nuvio's website") }
    }
}
