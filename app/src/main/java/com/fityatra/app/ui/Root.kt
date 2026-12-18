package com.fityatra.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.fityatra.app.AppContainer
import com.fityatra.app.ui.assistant.AssistantScreen
import com.fityatra.app.ui.assistant.OrbButton
import com.fityatra.app.ui.screens.*

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("No container") }

@Composable
inline fun <reified VM : ViewModel> appViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val c = LocalContainer.current
    return viewModel(key = key, factory = viewModelFactory { initializer { create(c) } })
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Today", Icons.Filled.Home),
    Tab("plans", "Plans", Icons.AutoMirrored.Filled.List),
    Tab("form", "Form", Icons.Filled.Face),
    Tab("coach", "Coach", Icons.Filled.Star),
    Tab("progress", "Progress", Icons.Filled.DateRange)
)

object Routes {
    fun workout(id: Long) = "workout/$id"
    fun preview(day: Int) = "preview/$day"
    fun plan(id: Long) = "plan/$id"
    fun exercise(id: Long) = "exercise/$id"
    fun formCamera(movement: String, exerciseId: Long? = null) = "form/camera/$movement?exerciseId=${exerciseId ?: -1}"
    fun formResult(id: Long) = "form/result/$id"
}

@Composable
fun FitYatraRoot(container: AppContainer) {
    CompositionLocalProvider(LocalContainer provides container) {
        var start by remember { mutableStateOf<String?>(null) }
        val context = androidx.compose.ui.platform.LocalContext.current
        var greet by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            start = if (container.repository.getSettings().onboardingComplete) "home" else "onboarding"
            // The voice coach greets you as the app opens (once a day by default).
            val prefs = com.fityatra.app.assistant.AssistantPrefs(context)
            greet = start == "home" && prefs.shouldGreet()
            if (greet) prefs.markGreeted()
        }
        start?.let { AppNav(it, greet) }
    }
}

@Composable
private fun AppNav(startDestination: String, greetOnOpen: Boolean = false) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    var assistantOpen by rememberSaveable { mutableStateOf(greetOnOpen) }
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        floatingActionButton = {
            if (route == "home") OrbButton(onClick = { assistantOpen = true })
        },
        bottomBar = {
            if (tabs.any { it.route == route }) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo("home") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(nav, startDestination = startDestination, modifier = Modifier.padding(padding)) {
            composable("onboarding") {
                OnboardingScreen(onDone = { nav.navigate("home") { popUpTo("onboarding") { inclusive = true } } })
            }
            composable("home") { HomeScreen(nav) }
            composable("plans") { PlansScreen(nav) }
            composable("plan/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                PlanDetailScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("library") { ExerciseLibraryScreen(nav) }
            composable("exercise/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                ExerciseDetailScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("workout/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                WorkoutScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("preview/{day}", listOf(navArgument("day") { type = NavType.IntType })) {
                WorkoutPreviewScreen(nav, it.arguments!!.getInt("day"))
            }
            composable("coach") { CoachScreen(nav) }
            composable("coach/run/{type}") { CoachScreen(nav, it.arguments?.getString("type")) }
            composable("progress") { ProgressScreen(nav) }
            composable("calendar") { CalendarScreen(nav) }
            composable("settings") { SettingsScreen(nav) }
            composable("nutrition") { NutritionScreen(nav) }
            composable("form") { FormHubScreen(nav) }
            composable(
                "form/camera/{movement}?exerciseId={exerciseId}",
                listOf(navArgument("movement") { type = NavType.StringType }, navArgument("exerciseId") { type = NavType.LongType; defaultValue = -1L })
            ) {
                FormCameraScreen(nav, it.arguments!!.getString("movement")!!, it.arguments!!.getLong("exerciseId").takeIf { id -> id > 0 })
            }
            composable("form/result/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                FormResultScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("aesthetic") { AestheticHubScreen(nav) }
            composable("aesthetic/capture") { AestheticCaptureScreen(nav) }
            composable("aesthetic/result/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                AestheticResultScreen(nav, it.arguments!!.getLong("id"))
            }
        }
    }
    AnimatedVisibility(assistantOpen, enter = fadeIn() + scaleIn(initialScale = 0.96f), exit = fadeOut()) {
        AssistantScreen(
            container = LocalContainer.current,
            onStartWorkout = { id -> assistantOpen = false; nav.navigate(Routes.workout(id)) },
            onClose = { assistantOpen = false }
        )
    }
    }
}


/** Shared top bar with an optional back arrow. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(title: String, nav: NavHostController? = null, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            if (nav != null) IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        },
        actions = actions,
        windowInsets = WindowInsets(0)
    )
}
