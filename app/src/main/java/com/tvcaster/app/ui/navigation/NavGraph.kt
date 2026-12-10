package com.tvcaster.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tvcaster.app.di.AppContainer
import com.tvcaster.app.ui.screens.browser.BrowserScreen
import com.tvcaster.app.ui.screens.browser.BrowserViewModel
import com.tvcaster.app.ui.screens.debug.DebugScreen
import com.tvcaster.app.ui.screens.library.LibraryScreen
import com.tvcaster.app.ui.screens.onboarding.OnboardingScreen
import com.tvcaster.app.ui.screens.player.PlayerScreen
import com.tvcaster.app.ui.screens.settings.AboutScreen
import com.tvcaster.app.ui.screens.settings.SettingsScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun TVCasterNavGraph(
    container: AppContainer,
    initialExternalUrl: String? = null,
    onConsumeExternalUrl: () -> Unit = {},
    onExitApp: () -> Unit
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val browserViewModel: BrowserViewModel = viewModel(
        factory = BrowserViewModel.Factory(container)
    )

    LaunchedEffect(Unit) {
        if (!container.settingsStore.onboardingCompleted.first()) {
            navController.navigate(Routes.ONBOARDING)
        }
    }

    LaunchedEffect(initialExternalUrl) {
        if (!initialExternalUrl.isNullOrBlank()) {
            browserViewModel.openUrlInNewTab(initialExternalUrl)
            onConsumeExternalUrl()
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.BROWSER
    ) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onFinished = {
                    scope.launch { container.settingsStore.setOnboardingCompleted(true) }
                    navController.popBackStack()
                }
            )
        }

        composable(Routes.BROWSER) {
            BrowserScreen(
                viewModel = browserViewModel,
                onNavigateLibrary = { section ->
                    navController.navigate(Routes.libraryRoute(section))
                },
                onNavigatePlayer = { source ->
                    browserViewModel.openInPhonePlayer(source)
                    navController.navigate(Routes.PLAYER)
                },
                onNavigateSettings = {
                    navController.navigate(Routes.SETTINGS)
                },
                onNavigateAbout = {
                    navController.navigate(Routes.ABOUT)
                },
                onNavigateDebug = {
                    navController.navigate(Routes.DEBUG)
                },
                onExitApp = onExitApp
            )
        }

        composable(Routes.LIBRARY) {
            LibraryScreen(
                section = "library",
                container = container,
                onOpenUrlInBrowser = { url ->
                    browserViewModel.openUrlInNewTab(url)
                    navController.popBackStack(Routes.BROWSER, inclusive = false)
                },
                onPlayOnPhone = { source ->
                    browserViewModel.openInPhonePlayer(source)
                    navController.navigate(Routes.PLAYER)
                },
                onCastSource = { source ->
                    browserViewModel.castSourceOnCurrentDevice(source)
                    navController.popBackStack(Routes.BROWSER, inclusive = false)
                },
                onCastPlaylistItems = { items ->
                    browserViewModel.castPlaylistItems(items)
                    navController.popBackStack(Routes.BROWSER, inclusive = false)
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.LIBRARY_WITH_SECTION,
            arguments = listOf(navArgument("section") { type = NavType.StringType })
        ) { backStackEntry ->
            val section = backStackEntry.arguments?.getString("section") ?: "library"
            LibraryScreen(
                section = section,
                container = container,
                onOpenUrlInBrowser = { url ->
                    browserViewModel.openUrlInNewTab(url)
                    navController.popBackStack(Routes.BROWSER, inclusive = false)
                },
                onPlayOnPhone = { source ->
                    browserViewModel.openInPhonePlayer(source)
                    navController.navigate(Routes.PLAYER)
                },
                onCastSource = { source ->
                    browserViewModel.castSourceOnCurrentDevice(source)
                    navController.popBackStack(Routes.BROWSER, inclusive = false)
                },
                onCastPlaylistItems = { items ->
                    browserViewModel.castPlaylistItems(items)
                    navController.popBackStack(Routes.BROWSER, inclusive = false)
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                container = container,
                onOpenAbout = { navController.navigate(Routes.ABOUT) },
                onEraseEverythingAndExit = {
                    browserViewModel.eraseEverythingAndExit(onExitApp)
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.ABOUT) {
            AboutScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.PLAYER) {
            PlayerScreen(
                container = container,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.DEBUG) {
            DebugScreen(
                detectionRepository = container.detectionRepository,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
