package app.yokai.reader.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.yokai.reader.data.db.MediaItemEntity
import app.yokai.reader.data.model.DeviceRole
import app.yokai.reader.data.model.MediaFormat
import app.yokai.reader.ui.YokaiUiState
import app.yokai.reader.ui.components.MediaPosterCard
import app.yokai.reader.ui.components.StatusPill
import app.yokai.reader.ui.components.formatLabel
import app.yokai.reader.ui.components.resolveCoverDrawable
import app.yokai.reader.ui.theme.AstralCyan
import app.yokai.reader.ui.theme.JadeSuccess
import app.yokai.reader.ui.theme.LanternGold

@Composable
fun LibraryScreen(
    state: YokaiUiState,
    isExpanded: Boolean,
    onSelectFilter: (String?) -> Unit,
    onMediaClick: (MediaItemEntity) -> Unit,
    onOpenReader: (MediaItemEntity) -> Unit,
    onOpenTvLink: () -> Unit
) {
    val progressByMedia = remember(state.history) {
        state.history.associate { it.mediaId to it.progressPercent }
    }
    val filteredMedia = remember(state.allMedia, state.transient.formatFilter) {
        val f = state.transient.formatFilter
        if (f == null) state.allMedia else state.allMedia.filter { it.format == f }
    }
    val heroItem = state.favorites.firstOrNull() ?: state.allMedia.firstOrNull()
    val columns = if (isExpanded || state.deviceRole == DeviceRole.TV) 4 else 2
    val chunkedRows = remember(filteredMedia, columns) { filteredMedia.chunked(columns) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Header row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (state.deviceRole == DeviceRole.TV) "Yokai TV" else "Yokai",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = state.activeAccount?.let { "Signed in as ${it.displayName}" } ?: "Your personal library",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    onClick = onOpenTvLink,
                    color = if (state.linkedDevices.isNotEmpty()) JadeSuccess.copy(alpha = 0.16f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(
                        1.dp,
                        if (state.linkedDevices.isNotEmpty()) JadeSuccess.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier.testTag("header_tv_link_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (state.deviceRole == DeviceRole.TV) Icons.Rounded.Tv else Icons.Rounded.Cast,
                            contentDescription = "Link to TV",
                            tint = if (state.linkedDevices.isNotEmpty()) JadeSuccess else AstralCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (state.linkedDevices.isNotEmpty()) "${state.linkedDevices.size} Linked" else "Link TV",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }

        // Featured Hero Banner
        if (heroItem != null) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(216.dp)
                        .testTag("library_hero_card")
                        .clickable { onMediaClick(heroItem) }
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Image(
                            painter = painterResource(resolveCoverDrawable(heroItem.coverResName)),
                            contentDescription = heroItem.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        0.0f to Color.Black.copy(alpha = 0.88f),
                                        0.62f to Color.Black.copy(alpha = 0.62f),
                                        1.0f to Color.Black.copy(alpha = 0.16f)
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .fillMaxWidth(if (isExpanded) 0.6f else 0.84f)
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusPill(
                                    label = formatLabel(heroItem.format),
                                    color = LanternGold
                                )
                                if (heroItem.isRemoteFromPhone) {
                                    StatusPill(label = "Wi-Fi Stream", color = AstralCyan)
                                }
                            }
                            Text(
                                text = heroItem.title,
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = heroItem.latestUpdateTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Button(
                                onClick = { onOpenReader(heroItem) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier.testTag("hero_continue_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (heroItem.format == MediaFormat.ANIME.name) "Watch Now" else "Continue Reading"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Favorites Horizontal Shelf
        if (state.favorites.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Favorites",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.favorites, key = { "fav_${it.id}" }) { item ->
                            MediaPosterCard(
                                item = item,
                                progressPercent = progressByMedia[item.id],
                                onClick = { onMediaClick(item) },
                                modifier = Modifier.width(156.dp)
                            )
                        }
                    }
                }
            }
        }

        // Format Filter Chips
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = state.transient.formatFilter == null,
                        onClick = { onSelectFilter(null) },
                        label = { Text("All (${state.allMedia.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.testTag("filter_all")
                    )
                }
                items(MediaFormat.entries) { fmt ->
                    FilterChip(
                        selected = state.transient.formatFilter == fmt.name,
                        onClick = {
                            onSelectFilter(if (state.transient.formatFilter == fmt.name) null else fmt.name)
                        },
                        label = { Text(fmt.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.testTag("filter_${fmt.name.lowercase()}")
                    )
                }
            }
        }

        // Responsive Grid
        items(chunkedRows) { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowItems.forEach { item ->
                    MediaPosterCard(
                        item = item,
                        progressPercent = progressByMedia[item.id],
                        onClick = { onMediaClick(item) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}
