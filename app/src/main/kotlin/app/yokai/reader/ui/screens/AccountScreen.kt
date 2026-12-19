package app.yokai.reader.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.yokai.reader.data.model.DeviceRole
import app.yokai.reader.ui.YokaiUiState
import app.yokai.reader.ui.components.AccountAvatar
import app.yokai.reader.ui.components.StatusPill
import app.yokai.reader.ui.theme.AstralCyan
import app.yokai.reader.ui.theme.JadeSuccess
import app.yokai.reader.ui.theme.LanternGold

@Composable
fun AccountScreen(
    state: YokaiUiState,
    onOpenTvLink: () -> Unit,
    onSwitchRole: (DeviceRole) -> Unit,
    onSignOut: () -> Unit
) {
    val account = state.activeAccount

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text("Account", style = MaterialTheme.typography.headlineMedium)
        }

        item {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    AccountAvatar(
                        displayName = account?.displayName ?: "Yokai",
                        avatarHue = account?.avatarHue ?: 14,
                        sizeDp = 64
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(account?.displayName ?: "Guest", style = MaterialTheme.typography.titleLarge)
                        Text(
                            account?.email ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StatusPill(
                            label = if (state.linkedDevices.isNotEmpty()) "Synced with ${state.linkedDevices.size} device(s)" else "Local Wi-Fi Profile",
                            color = if (state.linkedDevices.isNotEmpty()) JadeSuccess else AstralCyan
                        )
                    }
                }
            }
        }

        // Synced Stats Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(Icons.Rounded.Favorite, "Favorites", "${state.favorites.size}", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    StatTile(Icons.Rounded.History, "History", "${state.history.size}", AstralCyan, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(Icons.Rounded.Bookmark, "Bookmarks", "${state.bookmarks.size}", LanternGold, Modifier.weight(1f))
                    StatTile(Icons.Rounded.DownloadDone, "Local / UPnP", "${state.localStorage.size}", JadeSuccess, Modifier.weight(1f))
                }
            }
        }

        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Device Mode", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Switch between Phone Mode (controller, QR scanner, UPnP sender) and TV Mode (big-screen receiver, QR code display, Wi-Fi streamer).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { onSwitchRole(DeviceRole.PHONE) },
                            modifier = Modifier.weight(1f).testTag("account_role_phone")
                        ) {
                            Icon(Icons.Rounded.PhoneAndroid, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Phone")
                        }
                        OutlinedButton(
                            onClick = { onSwitchRole(DeviceRole.TV) },
                            modifier = Modifier.weight(1f).testTag("account_role_tv")
                        ) {
                            Icon(Icons.Rounded.Tv, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("TV")
                        }
                    }
                    Button(
                        onClick = onOpenTvLink,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("account_open_tv_link_button")
                    ) {
                        Icon(Icons.Rounded.CastConnected, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Connect to TV & UPnP Hub")
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onSignOut,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("sign_out_button"),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text("Sign Out", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun StatTile(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            Text(value, style = MaterialTheme.typography.headlineMedium)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
