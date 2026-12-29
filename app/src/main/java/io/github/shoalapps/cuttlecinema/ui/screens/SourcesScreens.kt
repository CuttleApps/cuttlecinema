@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.cuttlecinema.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.shoalapps.common.expressive.SettingsLink
import io.github.shoalapps.common.expressive.SettingsSection
import io.github.shoalapps.common.expressive.SettingsToggle
import io.github.shoalapps.common.expressive.settingsGroup
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.data.AddonLink
import io.github.shoalapps.cuttlecinema.data.AddonSource
import io.github.shoalapps.cuttlecinema.data.ServerSource
import io.github.shoalapps.cuttlecinema.data.Source
import io.github.shoalapps.cuttlecinema.data.SourceException
import io.github.shoalapps.cuttlecinema.data.typeName
import io.github.shoalapps.cuttlecinema.ui.components.DragHandle
import io.github.shoalapps.cuttlecinema.ui.components.EmptyState
import io.github.shoalapps.cuttlecinema.ui.components.LocalBottomPadding
import io.github.shoalapps.cuttlecinema.ui.components.Picture
import io.github.shoalapps.cuttlecinema.ui.components.listPadding
import io.github.shoalapps.cuttlecinema.ui.components.openExternal
import io.github.shoalapps.cuttlecinema.ui.components.rememberDragOrder
import io.github.shoalapps.cuttlecinema.ui.components.toast
import kotlinx.coroutines.launch
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text

/** Sources: paste an add-on's link to add one, and drag them into the order Home should use. */
@Composable
fun SourcesScreen(link: String?, onLinkTaken: () -> Unit, onSource: (Source) -> Unit, onServer: () -> Unit) {
    val store = AppGraph.store
    val sources by store.sources.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val focus = LocalFocusManager.current
    var typed by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<Pair<AddonSource, String>?>(null) }

    fun check(text: String) {
        if (checking) return
        // Otherwise the keyboard comes back once the dialog has gone.
        focus.clearFocus()
        problem = null
        val base = AddonLink.base(text)
        if (base == null) { problem = "That isn't a link. It should look like https://example.com/manifest.json"; return }
        checking = true
        scope.launch {
            try { found = AddonSource.fetch(base, AppGraph.client, AppGraph.log) }
            catch (e: SourceException) { problem = e.message }
            finally { checking = false }
        }
    }

    // An Install button on a web page. It fills the box and looks the add-on up, but adding it is up to you.
    LaunchedEffect(link) {
        if (link != null) { typed = link; onLinkTaken(); check(link) }
    }

    val list = rememberLazyListState()
    val order = rememberDragOrder(list, sources, { it.source.key }, store::reorderSources)
    Scaffold(contentWindowInsets = WindowInsets(0), topBar = { TopAppBar(title = { Text("Sources", fontWeight = FontWeight.Bold) }) }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).testTag("sources"), state = list, contentPadding = listPadding(LocalBottomPadding.current)) {
            item(key = "add") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    OutlinedTextField(
                        typed, { typed = it; problem = null },
                        label = { Text("Stremio or Nuvio add-on link") },
                        singleLine = true,
                        isError = problem != null,
                        supportingText = { Text(problem ?: "Links can hold your own keys, so be careful who you share them with.") },
                        shape = MaterialTheme.shapes.large,
                        trailingIcon = {
                            IconButton(onClick = {
                                scope.launch {
                                    clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.let { typed = it.toString().trim(); problem = null }
                                }
                            }) { Icon(Icons.Rounded.ContentPaste, "Paste") }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onGo = { check(typed) }),
                        modifier = Modifier.fillMaxWidth().testTag("addon-link"),
                    )
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { check(typed) }, enabled = typed.isNotBlank() && !checking, modifier = Modifier.testTag("addon-check")) {
                            if (checking) LoadingIndicator(Modifier.size(24.dp)) else Text("Add")
                        }
                        OutlinedButton(onClick = onServer, modifier = Modifier.testTag("add-server")) { Text("Silo, Jellyfin or Emby") }
                    }
                }
            }
            if (sources.isEmpty()) item(key = "none") {
                EmptyState(Icons.Rounded.Extension, "No sources yet", "Copy an add-on's link from its page and paste it above. Install buttons made for Stremio open here too.")
            } else item(key = "heading") { SettingsSection("Your sources, in Home's order") }
            items(order.items, key = { it.source.key }) { entry ->
                val source = entry.source
                val held = order.dragged == source.key
                Surface(
                    onClick = { onSource(source) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (held) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = if (held) 6.dp else 0.dp,
                    modifier = (if (held) Modifier.zIndex(1f).graphicsLayer { translationY = order.offset } else Modifier.animateItem())
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .testTag("source-row")
                        // Screen readers can't drag, so they get the same moves as actions.
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction("Move up") { store.moveSource(source.key, -1) },
                                CustomAccessibilityAction("Move down") { store.moveSource(source.key, 1) },
                            )
                        },
                ) {
                    Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        DragHandle(order, source.key)
                        Picture(source.logo, source.name.take(1), Modifier.size(44.dp), 14.dp)
                        Column(Modifier.padding(horizontal = 14.dp).weight(1f)) {
                            Text(source.name, localise = false, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val hidden = source.categories.size - entry.shown.size
                            Text(
                                if (source.categories.isEmpty()) "Nothing to browse" else "${entry.shown.size} on Home" + if (hidden > 0) ", $hidden hidden" else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.padding(end = 12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    found?.let { (addon, manifest) ->
        val known = sources.any { it.source.key == addon.key }
        AlertDialog(
            onDismissRequest = { found = null },
            icon = { Icon(Icons.Rounded.Extension, null) },
            title = { Text(addon.name, localise = false) },
            text = {
                Column {
                    if (addon.manifest.description.isNotEmpty()) Text(addon.manifest.description, localise = false, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    Text(addon.summary, modifier = Modifier.padding(top = 12.dp))
                    Text(
                        if (addon.manifest.needsSetup) "This one has to be set up on its own page first. That gives you a new link to paste here."
                        else "It's run by ${addon.place}, which can see what you look up and play with it.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            },
            confirmButton = {
                if (addon.manifest.needsSetup) Button(onClick = { found = null; openExternal(context, AddonLink.at(addon.key, "configure")) }) { Text("Set up") }
                else Button(onClick = { store.saveAddon(addon.key, manifest); found = null; typed = "" }, modifier = Modifier.testTag("addon-confirm")) { Text(if (known) "Update" else "Add") }
            },
            dismissButton = { TextButton(onClick = { found = null }) { Text("Cancel") } },
        )
    }
}

/** One source: which of its categories are on Home, and keeping or removing it. */
@Composable
fun SourceScreen(key: String, onBack: () -> Unit) {
    val store = AppGraph.store
    val sources by store.sources.collectAsState()
    val entry = sources.firstOrNull { it.source.key == key }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf(false) }
    if (entry == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val source = entry.source
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(source.name, localise = false, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = { Text(source.place, localise = false) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).testTag("source"), contentPadding = listPadding(LocalBottomPadding.current)) {
            item(key = "summary") {
                Text(source.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp))
            }
            settingsGroup("Categories on Home") {
                source.categories.forEach { c ->
                    row { SettingsToggle(c.name, typeName(c.type), c.key !in entry.hidden, it) { on -> store.hideCategory(key, c.key, hidden = !on) } }
                }
            }
            settingsGroup("This source") {
                if (source is AddonSource) {
                    row {
                        SettingsLink("Check for changes", source.manifest.version.ifEmpty { null }?.let { v -> "Version $v" }, it, trailingArrow = false) {
                            scope.launch {
                                try {
                                    store.saveAddon(key, AddonSource.fetch(key, AppGraph.client, AppGraph.log).second)
                                    toast(context, "${source.name} is up to date")
                                } catch (e: SourceException) { toast(context, e.message.orEmpty()) }
                            }
                        }
                    }
                    if (source.manifest.configurable) row { SettingsLink("Set up", "Opens its own page in your browser", it) { openExternal(context, AddonLink.at(key, "configure")) } }
                }
                if (source is ServerSource) row {
                    SettingsLink("Check for changes", "Looks for new libraries", it, trailingArrow = false) {
                        scope.launch {
                            try {
                                store.saveServer(source.server.copy(libraries = source.libraries()))
                                toast(context, "${source.name} is up to date")
                            } catch (e: SourceException) { toast(context, e.message.orEmpty()) }
                        }
                    }
                }
                row { SettingsLink("Remove", null, it, trailingArrow = false) { removing = true } }
            }
        }
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove ${source.name}?") },
        text = { Text(if (source is ServerSource) "Its films and shows leave the app, and nothing on the server changes. You'd sign in to add it again." else "Its films and shows leave the app. You'd need its link to add it again.") },
        confirmButton = { Button(onClick = { removing = false; store.removeSource(key) }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
    )
}
