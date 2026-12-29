package io.github.shoalapps.cuttlecinema.ui.player

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import io.github.shoalapps.common.ui.LocalisedText as Text
import io.github.shoalapps.cuttlecinema.player.PlayerModel

/** Shown once, before the first torrent: it isn't like playing from a site, and people should know how. */
@Composable
fun TorrentNotice(vm: PlayerModel) {
    if (vm.torrentAsk == null) return
    AlertDialog(
        onDismissRequest = { vm.answerTorrentNotice(false) },
        title = { Text("Before your first torrent") },
        text = { Text("A torrent comes from other people instead of a site. They can see your internet address, and your phone sends them parts of the video while you watch. It stops when you close the video.\n\nOnly play what you're allowed to share. Torrents use Wi-Fi only, unless you change that in Settings.") },
        confirmButton = { Button(onClick = { vm.answerTorrentNotice(true) }, modifier = Modifier.testTag("torrent-play")) { Text("Play") } },
        dismissButton = { TextButton(onClick = { vm.answerTorrentNotice(false) }) { Text("Cancel") } },
    )
}
