package com.nekospeak.tts.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nekospeak.tts.data.PrefsManager
import com.nekospeak.tts.ui.navigation.Screen
import com.nekospeak.tts.ui.screens.HomeScreen
import com.nekospeak.tts.ui.screens.ModelManagerScreen
import com.nekospeak.tts.ui.screens.OnboardingScreen
import com.nekospeak.tts.ui.screens.SettingsScreen
import com.nekospeak.tts.ui.screens.VoiceRecorderScreen
import com.nekospeak.tts.ui.screens.VoicesScreen

@Composable
fun MainScreen() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val prefs = remember { PrefsManager.forApp(context) }
    val startDestination = remember {
        if (prefs.isOnboardingComplete) Screen.Home.route else Screen.Onboarding.route
    }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val hideBottomBarRoutes = listOf(
        Screen.Onboarding.route,
        Screen.VoiceRecorder.route,
        Screen.ModelManager.route
    )
    val showBottomBar = currentRoute != null && currentRoute !in hideBottomBarRoutes
    // Recorder returns an owned draft ID, never its disposable working path.
    var pendingCloneId by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf<String?>(null)
    }
    var pendingCloneName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

    // Content fills the whole screen and scrolls behind the floating capsule;
    // the capsule is translucent, so content shows through it (SeeLess-style).
    Box(Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.fillMaxSize()
        ) {
            composable(Screen.Onboarding.route) {
                OnboardingScreen(navController = navController)
            }
            composable(Screen.Home.route) {
                HomeScreen(navController = navController)
            }
            composable(Screen.Voices.route) {
                VoicesScreen(
                    navController = navController,
                    pendingVoiceCloneData = pendingCloneId?.let { it to pendingCloneName },
                    onVoiceCloneHandled = { pendingCloneId = null; pendingCloneName = "" }
                )
            }
            composable(Screen.Settings.route) {
                SettingsScreen(navController = navController)
            }
            composable(Screen.ReaderOverrides.route) {
                com.nekospeak.tts.ui.screens.ReaderOverridesScreen(onBack = { navController.popBackStack() }, onModels = { id -> navController.navigate(Screen.ModelManager.route + (id?.let { "?filter=${android.net.Uri.encode(it)}" } ?: "")) })
            }
            composable(Screen.Audio.route) {
                com.nekospeak.tts.ui.screens.AudioOutputScreen(navController = navController)
            }
            composable(Screen.VoiceRecorder.route) {
                VoiceRecorderScreen(
                    onBack = { navController.popBackStack() },
                    onVoiceRecorded = { draftId, name ->
                        pendingCloneName = name; pendingCloneId = draftId
                    }
                )
            }
            composable(Screen.ModelManager.route + "?filter={filter}", arguments = listOf(androidx.navigation.navArgument("filter") { type = androidx.navigation.NavType.StringType; defaultValue = "" })) { entry ->
                ModelManagerScreen(navController = navController, initialQuery = entry.arguments?.getString("filter").orEmpty())
            }
        }
        if (showBottomBar) {
            Box(Modifier.align(Alignment.BottomCenter)) {
                BottomNavBar(navController)
            }
        }
    }
}

@Composable
fun BottomNavBar(navController: NavHostController) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val items = listOf(
        Screen.Home to Icons.Default.Home,
        Screen.Voices to Icons.AutoMirrored.Filled.List,
        Screen.Settings to Icons.Default.Settings,
    )
    // Floating capsule bar (SeeLess-style): rounded pill, detached from screen
    // edges, translucent so scrolling content shows through behind it.
    Box(
        modifier = Modifier.fillMaxWidth().navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            modifier = Modifier.testTag("capsule-nav"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { (screen, icon) ->
                    val selected =
                        currentDestination?.hierarchy?.any { it.route == screen.route } == true
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected)
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                        else Color.Transparent,
                        modifier = Modifier.testTag("tab:${screen.route}")
                            .clip(RoundedCornerShape(50))
                            .clickable { navController.selectMainTab(screen) },
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(icon, contentDescription = null)
                            Text(screen.title, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

internal fun androidx.navigation.NavController.selectMainTab(screen: Screen) {
    navigate(screen.route) {
        // Home is the leftmost tab and the tab root for returning users.
        popUpTo(Screen.Home.route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
