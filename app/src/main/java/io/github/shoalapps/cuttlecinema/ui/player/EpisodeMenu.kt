@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.shoalapps.cuttlecinema.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import io.github.shoalapps.cuttlecinema.data.Episode
import io.github.shoalapps.cuttlecinema.data.SeenList
import io.github.shoalapps.cuttlecinema.player.PlayerModel
import io.github.shoalapps.cuttlecinema.ui.components.Picture

/** What can be done with an episode, shown when it's held. */
@Composable
internal fun EpisodeMenu(vm: PlayerModel, episode: Episode, watched: Set<String>, onStreams: () -> Unit, onDismiss: () -> Unit) {
    val seen = episode.key in watched
    val part = vm.placeIn(episode) != null
    val before = SeenList.before(episode, vm.episodes, vm.today).filter { it.key !in watched }
    val season = SeenList.out(vm.episodes.filter { it.season == episode.season }, vm.today)
    val seasonSeen = season.isNotEmpty() && season.all { it.key in watched }
    val seasonName = when (episode.season) { null -> "all of these"; 0 -> "all specials"; else -> "season ${episode.season}" }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.testTag("episode-menu").verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(listOf(episode.label, episode.title).filter(String::isNotBlank).joinToString(" · "), localise = false, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            @Composable fun option(icon: ImageVector, text: String, act: () -> Unit) = Option(icon, text) { onDismiss(); act() }
            option(Icons.Rounded.PlayArrow, if (part) "Carry on" else "Play") { vm.playEpisode(episode) }
            if (part) option(Icons.Rounded.Replay, "Play from the start") { vm.playEpisode(episode, fromStart = true) }
            option(Icons.Rounded.Tune, "Choose a stream", onStreams)
            option(if (seen) Icons.Rounded.RemoveDone else Icons.Rounded.Check, if (seen) "Mark as unwatched" else "Mark as watched") { vm.markWatched(listOf(episode), !seen) }
            if (before.isNotEmpty()) option(Icons.AutoMirrored.Rounded.PlaylistAddCheck, "Mark all before this as watched") { vm.markWatched(before, true) }
            if (season.size > 1) option(if (seasonSeen) Icons.Rounded.RemoveDone else Icons.Rounded.DoneAll, "Mark $seasonName as ${if (seasonSeen) "unwatched" else "watched"}") {
                vm.markWatched(if (seasonSeen) season else season.filter { it.key !in watched }, !seasonSeen)
            }
        }
    }
}

@Composable
private fun Option(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** An episode's picture, with a tick when it's been watched, or how far you got. */
@Composable
internal fun EpisodePicture(episode: Episode, watched: Boolean, place: Float?) {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))) {
        Picture(episode.thumbnail, episode.label, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        if (watched) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).testTag("watched"), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Check, "Watched", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
        }
        if (place != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.4f))) {
            Box(Modifier.fillMaxWidth(place).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        }
    }
}
