package app.almanac.journal.ui.navigation

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.almanac.journal.AppContainer
import app.almanac.journal.ui.editor.EditorScreen
import app.almanac.journal.ui.editor.EditorViewModel
import app.almanac.journal.ui.home.HomeScreen
import app.almanac.journal.ui.home.HomeViewModel
import app.almanac.journal.ui.reviews.ReviewsScreen
import app.almanac.journal.ui.reviews.ReviewsViewModel
import app.almanac.journal.ui.search.SearchScreen
import app.almanac.journal.ui.search.SearchViewModel
import app.almanac.journal.ui.settings.SettingsScreen
import app.almanac.journal.ui.settings.SettingsViewModel
import app.almanac.journal.ui.soul.SoulScreen
import app.almanac.journal.ui.soul.SoulViewModel
import app.almanac.journal.ui.theme.AppearancePrefs
import app.almanac.journal.ui.vault.VaultScreen
import app.almanac.journal.ui.vault.VaultViewModel
import java.time.LocalDate

private object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val REVIEWS = "reviews"
    const val SETTINGS = "settings"
    const val SOUL = "soul"
    const val VAULT = "vault"
    const val EDITOR = "editor?entryId={entryId}&date={date}"
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
fun AlmanacNav(
    container: AppContainer,
    darkPaper: Boolean,
    oledPaper: Boolean,
    lockEnabled: Boolean,
    onAppearanceChanged: (AppearancePrefs.Mode) -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showDockChrome = currentRoute in setOf(Routes.HOME, Routes.SEARCH, Routes.REVIEWS, Routes.SETTINGS, Routes.SOUL)

    var showMoreSheet by remember { mutableStateOf(false) }
    var reviewsInitialTab by remember { mutableIntStateOf(0) }
    var currentHomeDate by remember { mutableStateOf(LocalDate.now()) }

    val pendingProposals by container.repository.observePendingProposals()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val openLoops by container.repository.observeOpenLoops("open")
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val outboxCount by container.database.syncDao().observeOutboxCount()
        .collectAsStateWithLifecycle(initialValue = 0)
    val hubConfig by container.configStore.config.collectAsStateWithLifecycle()

    val hasLiveIndicator = pendingProposals.isNotEmpty() || outboxCount > 0
    val activeDockTab = when (currentRoute) {
        Routes.HOME -> DockTab.JOURNAL
        Routes.REVIEWS -> DockTab.REVIEWS
        else -> null
    }

    val navigateTopLevel: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(Routes.HOME) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val useRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (showDockChrome && useRail) {
                DetachedFloatingRail(
                    activeTab = activeDockTab,
                    isSoulActive = currentRoute == Routes.SOUL,
                    isMoreOpen = showMoreSheet,
                    hasLiveIndicator = hasLiveIndicator,
                    onSelectTab = { tab ->
                        showMoreSheet = false
                        when (tab) {
                            DockTab.JOURNAL -> navigateTopLevel(Routes.HOME)
                            DockTab.REVIEWS -> {
                                reviewsInitialTab = 0
                                navigateTopLevel(Routes.REVIEWS)
                            }
                        }
                    },
                    onSoulPressed = {
                        showMoreSheet = false
                        navigateTopLevel(Routes.SOUL)
                    },
                    onMorePressed = { showMoreSheet = true },
                    onComposePressed = { navController.navigate("editor?date=$currentHomeDate") },
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
            ) {
                NavHost(
                    navController = navController,
                    startDestination = Routes.HOME,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    composable(Routes.HOME) {
                        val vm: HomeViewModel = viewModel(
                            factory = singleVmFactory { container.createHomeViewModel() },
                        )
                        val homeState by vm.uiState.collectAsStateWithLifecycle()
                        currentHomeDate = homeState.selectedDate
                        HomeScreen(
                            viewModel = vm,
                            onOpenEntry = { id -> navController.navigate("editor?entryId=$id") },
                            onOpenSearch = { navigateTopLevel(Routes.SEARCH) },
                            onOpenInbox = {
                                reviewsInitialTab = 2
                                navigateTopLevel(Routes.REVIEWS)
                            },
                            onOpenLoops = {
                                reviewsInitialTab = 1
                                navigateTopLevel(Routes.REVIEWS)
                            },
                            onOpenSoul = { navigateTopLevel(Routes.SOUL) },
                            onOpenSettings = { navigateTopLevel(Routes.SETTINGS) },
                        )
                    }

                    composable(Routes.SEARCH) {
                        val vm: SearchViewModel = viewModel(
                            factory = singleVmFactory { container.createSearchViewModel() },
                        )
                        SearchScreen(
                            viewModel = vm,
                            onOpenEntry = { id -> navController.navigate("editor?entryId=$id") },
                        )
                    }

                    composable(Routes.REVIEWS) {
                        val vm: ReviewsViewModel = viewModel(
                            factory = singleVmFactory { container.createReviewsViewModel() },
                        )
                        ReviewsScreen(
                            viewModel = vm,
                            lockEnabled = lockEnabled,
                            requestedTab = reviewsInitialTab,
                        )
                    }

                    composable(Routes.SETTINGS) {
                        val vm: SettingsViewModel = viewModel(
                            factory = singleVmFactory {
                                container.createSettingsViewModel(onAppearanceChanged)
                            },
                        )
                        SettingsScreen(viewModel = vm)
                    }

                    composable(Routes.SOUL) {
                        val vm: SoulViewModel = viewModel(
                            factory = singleVmFactory { container.createSoulViewModel() },
                        )
                        SoulScreen(
                            viewModel = vm,
                            lockEnabled = lockEnabled,
                            onOpenVault = { navController.navigate(Routes.VAULT) },
                        )
                    }

                    composable(Routes.VAULT) {
                        val vm: VaultViewModel = viewModel(
                            factory = singleVmFactory { container.createVaultViewModel() },
                        )
                        VaultScreen(
                            viewModel = vm,
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = Routes.EDITOR,
                        arguments = listOf(
                            navArgument("entryId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("date") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { entry ->
                        val entryId = entry.arguments?.getString("entryId")
                        val date = entry.arguments?.getString("date") ?: LocalDate.now().toString()
                        val vm: EditorViewModel = viewModel(
                            factory = singleVmFactory {
                                container.createEditorViewModel(entryId = entryId, initialDate = date)
                            },
                        )
                        EditorScreen(
                            viewModel = vm,
                            transcriptionStateFlow = container.transcriptionController.state,
                            darkPaper = darkPaper,
                            oledPaper = oledPaper,
                            lockEnabled = lockEnabled,
                            onNavigateBack = { navController.popBackStack() },
                            onOpenEntry = { refId -> navController.navigate("editor?entryId=$refId") },
                        )
                    }
                }

                if (showDockChrome && !useRail) {
                    SculptedFloatingDock(
                        activeTab = activeDockTab,
                        isMoreOpen = showMoreSheet,
                        hasLiveIndicator = hasLiveIndicator,
                        onSelectTab = { tab ->
                            showMoreSheet = false
                            when (tab) {
                                DockTab.JOURNAL -> navigateTopLevel(Routes.HOME)
                                DockTab.REVIEWS -> {
                                    reviewsInitialTab = 0
                                    navigateTopLevel(Routes.REVIEWS)
                                }
                            }
                        },
                        onMorePressed = { showMoreSheet = true },
                        onComposePressed = { navController.navigate("editor?date=$currentHomeDate") },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }

    if (showMoreSheet) {
        val syncSummary = when {
            !hubConfig.isConfigured -> "Local-Only"
            outboxCount > 0 -> "$outboxCount queued"
            else -> "Sync Active"
        }
        MoreBentoHubSheet(
            lockEnabled = lockEnabled,
            openLoopsCount = openLoops.size,
            pendingProposalsCount = pendingProposals.size,
            syncSummary = syncSummary,
            onSelect = { dest ->
                showMoreSheet = false
                when (dest) {
                    MoreDestination.SOUL -> navigateTopLevel(Routes.SOUL)
                    MoreDestination.VAULT -> navController.navigate(Routes.VAULT)
                    MoreDestination.OPEN_LOOPS_INBOX -> {
                        reviewsInitialTab = if (pendingProposals.isNotEmpty()) 2 else 1
                        navigateTopLevel(Routes.REVIEWS)
                    }
                    MoreDestination.SEARCH -> navigateTopLevel(Routes.SEARCH)
                    MoreDestination.REVIEWS_MEMORIES -> {
                        reviewsInitialTab = 0
                        navigateTopLevel(Routes.REVIEWS)
                    }
                    MoreDestination.SETTINGS -> navigateTopLevel(Routes.SETTINGS)
                }
            },
            onDismiss = { showMoreSheet = false },
        )
    }
}

private inline fun <reified VM : ViewModel> singleVmFactory(
    crossinline create: () -> VM,
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
}
