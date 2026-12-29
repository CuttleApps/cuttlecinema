@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.shoalapps.cuttlecinema.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.shoalapps.cuttlecinema.player.Languages
import io.github.shoalapps.cuttlecinema.player.Tracks
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text

const val AS_THE_FILE_HAS_IT = "As the file has it"

/** Picks a language for [title]. A blank code leaves the choice to the file. */
@Composable
fun LanguagePicker(title: String, picked: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val choices = remember { listOf("") + Languages.choices() }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        LazyColumn(Modifier.testTag("languages"), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(choices) { code ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(code); onDismiss() }.heightIn(min = 52.dp).padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // A language's name already comes in the phone's own language.
                    if (code.isEmpty()) Text(AS_THE_FILE_HAS_IT, modifier = Modifier.weight(1f)) else Text(Tracks.languageName(code), localise = false, modifier = Modifier.weight(1f))
                    if (code == picked) Icon(Icons.Rounded.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
