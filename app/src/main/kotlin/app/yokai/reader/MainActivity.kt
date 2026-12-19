package app.yokai.reader

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.yokai.reader.data.model.DeviceRole
import app.yokai.reader.ui.YokaiViewModel
import app.yokai.reader.ui.screens.AccountScreen
import app.yokai.reader.ui.screens.AuthScreen
import app.yokai.reader.ui.screens.LibraryScreen
import app.yokai.reader.ui.screens.LocalStorageScreen
import app.yokai.reader.ui.screens.MediaDetailSheet
import app.yokai.reader.ui.screens.ReaderAndPlayerOverlay
import app.yokai.reader.ui.screens.TvLinkScreen
import app.yokai.reader.ui.screens.UpdatesAndActivityScreen
import app.yokai.reader.ui.theme.YokaiTheme
import kotlinx.serialization.Serializable

@Serializable data object RouteLibrary
@Serializable data object RouteActivity
@Serializable data object RouteLocal
@Serializable data object RouteTvLink
@Serializable data object RouteAccount

private data class NavDestinationItem(
    val route: Any,
    val routeClassName: String,
    val label: String,
    val icon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    private val viewModel: YokaiViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDeepLink(intent)

        setContent {
            YokaiTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(state.transient.statusMessage, state.transient.errorMessage) {
                    val msg = state.transient.errorMessage ?: state.transient.statusMessage
                    if (!msg.isNullOrBlank()) {
                        snackbarHostState.showSnackbar(msg)
                        viewModel.clearMessages()
                    }
                }

                if (state.activeAccount == null) {
                    AuthScreen(
                        isBusy = state.transient.isBusy,
                        errorMessage = state.transient.errorMessage,
                        onSignIn = viewModel::signIn,
                        onRegister = viewModel::registerAccount,
                        onDemoSignIn = viewModel::signInWithDemoProfile,
                        onClearError = viewModel::clearMessages
                    )
                } else {
                    YokaiMainShell(
                        state = state,
                        snackbarHostState = snackbarHostState,
                        viewModel = viewModel
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "yokai" && data.host == "pair") {
            viewModel.handleQrPayload(data.toString())
        }
    }
}

@Composable
private fun YokaiMainShell(
    state: app.yokai.reader.ui.YokaiUiState,
    snackbarHostState: SnackbarHostState,
    viewModel: YokaiViewModel
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route.orEmpty()

    val destinations = remember {
        listOf(
            NavDestinationItem(RouteLibrary, RouteLibrary::class.qualifiedName.orEmpty(), "Library", Icons.Rounded.AutoStories, "nav_library"),
            NavDestinationItem(RouteActivity, RouteActivity::class.qualifiedName.orEmpty(), "Activity", Icons.Rounded.History, "nav_activity"),
            NavDestinationItem(RouteLocal, RouteLocal::class.qualifiedName.orEmpty(), "Local", Icons.Rounded.FolderZip, "nav_local"),
            NavDestinationItem(RouteTvLink, RouteTvLink::class.qualifiedName.orEmpty(), "TV Link", Icons.Rounded.CastConnected, "nav_tv_link"),
            NavDestinationItem(RouteAccount, RouteAccount::class.qualifiedName.orEmpty(), "Account", Icons.Rounded.Person, "nav_account")
        )
    }

    val navigateTo: (Any) -> Unit = { dest ->
        navController.navigate(dest) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 600.dp || state.deviceRole == DeviceRole.TV

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!isExpanded) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        destinations.forEach { item ->
                            val selected = currentRoute.contains(item.routeClassName.substringAfterLast("."))
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(item.route) },
                                icon = { Icon(item.icon, contentDescription = item.label) },
                                label = { Text(item.label, maxLines = 1) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpanded) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        destinations.forEach { item ->
                            val selected = currentRoute.contains(item.routeClassName.substringAfterLast("."))
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(item.route) },
                                icon = { Icon(item.icon, contentDescription = item.label) },
                                label = { Text(item.label, maxLines = 1) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(navController = navController, startDestination = RouteLibrary) {
                        composable<RouteLibrary> {
                            LibraryScreen(
                                state = state,
                                isExpanded = isExpanded,
                                onSelectFilter = viewModel::setFormatFilter,
                                onMediaClick = { viewModel.openMediaDetail(it.id) },
                                onOpenReader = viewModel::openReader,
                                onOpenTvLink = { navigateTo(RouteTvLink) }
                            )
                        }
                        composable<RouteActivity> {
                            UpdatesAndActivityScreen(
                                state = state,
                                onMediaClick = { viewModel.openMediaDetail(it.id) },
                                onDeleteBookmark = viewModel::deleteBookmark
                            )
                        }
                        composable<RouteLocal> {
                            LocalStorageScreen(
                                state = state,
                                onImportFile = viewModel::importLocalFile,
                                onOpenReader = viewModel::openReader,
                                onStartServer = viewModel::startUpnpServer,
                                onStopServer = viewModel::stopUpnpServer
                            )
                        }
                        composable<RouteTvLink> {
                            TvLinkScreen(
                                state = state,
                                onSwitchRole = viewModel::setDeviceRole,
                                onRegenerateCode = viewModel::regeneratePairingCode,
                                onLinkTv = viewModel::linkToTv,
                                onQrScanned = viewModel::handleQrPayload,
                                onDiscoverWifi = viewModel::discoverTvsOnWifi,
                                onSyncDevice = viewModel::syncLinkedDevice,
                                onUnlinkDevice = viewModel::unlinkDevice,
                                onStartServer = viewModel::startUpnpServer,
                                onStopServer = viewModel::stopUpnpServer
                            )
                        }
                        composable<RouteAccount> {
                            AccountScreen(
                                state = state,
                                onOpenTvLink = { navigateTo(RouteTvLink) },
                                onSwitchRole = viewModel::setDeviceRole,
                                onSignOut = viewModel::signOut
                            )
                        }
                    }
                }
            }
        }

        // Media Detail Sheet
        val detailItem = state.transient.selectedMediaId?.let { id ->
            state.allMedia.firstOrNull { it.id == id }
        }
        if (detailItem != null) {
            val prog = state.history.firstOrNull { it.mediaId == detailItem.id }?.progressPercent
            MediaDetailSheet(
                item = detailItem,
                progressPercent = prog,
                onDismiss = { viewModel.openMediaDetail(null) },
                onToggleFavorite = { viewModel.toggleFavorite(detailItem.id) },
                onToggleDownload = { viewModel.toggleDownload(detailItem.id) },
                onOpenReader = {
                    viewModel.openMediaDetail(null)
                    viewModel.openReader(detailItem)
                }
            )
        }

        // Fullscreen Reader / Media3 ExoPlayer Video Streamer
        val readingItem = state.transient.readingMediaId?.let { id ->
            state.allMedia.firstOrNull { it.id == id }
        }
        if (readingItem != null) {
            val initProg = state.history.firstOrNull { it.mediaId == readingItem.id }?.progressPercent ?: 0
            ReaderAndPlayerOverlay(
                item = readingItem,
                remotePreviewText = state.transient.remotePreviewText,
                isLoadingPreview = state.transient.isLoadingPreview,
                initialProgress = initProg,
                onClose = viewModel::closeReader,
                onSaveProgress = { pct -> viewModel.updateProgress(readingItem, pct) },
                onAddBookmark = { page, note -> viewModel.addBookmark(readingItem, page, note) }
            )
        }
    }
}
