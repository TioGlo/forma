package app.forma.coach.ui.nav

import androidx.navigation.NavBackStackEntry
import androidx.lifecycle.Lifecycle
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.forma.coach.AppContainer
import app.forma.coach.FormaApp
import app.forma.coach.ui.coach.CoachScreen
import app.forma.coach.ui.meals.AddMealScreen
import app.forma.coach.ui.meals.MealDetailScreen
import app.forma.coach.ui.meals.MealsScreen
import app.forma.coach.ui.onboarding.OnboardingScreen
import app.forma.coach.ui.settings.SettingsScreen
import app.forma.coach.ui.today.TodayScreen
import app.forma.coach.ui.train.EquipmentScreen
import app.forma.coach.ui.train.FinishScreen
import app.forma.coach.ui.train.PlayerScreen
import app.forma.coach.ui.train.TrainScreen
import app.forma.coach.ui.train.WorkoutScreen

object Routes {
    const val ONBOARDING = "onboarding"
    const val TODAY = "today"
    const val MEALS = "meals"
    const val ADD_MEAL = "meal/new?day={day}"
    const val MEAL = "meal/{id}"
    const val TRAIN = "train"
    const val EQUIPMENT = "equipment"
    const val WORKOUT = "workout/{id}"
    const val PLAYER = "workout/{id}/play"
    const val FINISH = "workout/{id}/finish"
    const val COACH = "coach"
    const val SETTINGS = "settings"

    fun addMeal(day: String) = "meal/new?day=$day"
    fun meal(id: Long) = "meal/$id"
    fun workout(id: Long) = "workout/$id"
    fun player(id: Long) = "workout/$id/play"
    fun finish(id: Long) = "workout/$id/finish"
}

@Composable
fun appContainer(): AppContainer {
    val context = LocalContext.current.applicationContext
    return remember(context) { (context as FormaApp).container }
}

/** Creates a screen's ViewModel with the app container and its navigation arguments. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(crossinline create: (AppContainer, SavedStateHandle) -> VM): VM {
    val container = appContainer()
    return viewModel(factory = viewModelFactory { initializer { create(container, createSavedStateHandle()) } })
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.TODAY, "Today", Icons.Rounded.WbSunny),
    Tab(Routes.MEALS, "Meals", Icons.Rounded.Restaurant),
    Tab(Routes.TRAIN, "Train", Icons.Rounded.FitnessCenter),
    Tab(Routes.COACH, "Coach", Icons.Rounded.Forum),
)

private fun NavHostController.openTab(route: String) {
    navigate(route) {
        // Today is always the root once onboarding is done. (The graph's start destination can be
        // the onboarding screen, which is gone from the back stack by then.)
        popUpTo(Routes.TODAY) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Opens a screen once, however many times the button is tapped while it animates in. */
private fun NavHostController.open(route: String) = navigate(route) { launchSingleTop = true }

/**
 * Goes back in response to a tap. A screen that is already on its way out ignores further taps,
 * so a double tap cannot pop two screens.
 */
private fun NavHostController.back(from: NavBackStackEntry) {
    if (from.lifecycle.currentState == Lifecycle.State.RESUMED) popBackStack()
}

@Composable
fun FormaRoot() {
    val container = appContainer()
    val onboarded by container.settings.onboarded.collectAsStateWithLifecycle(initialValue = null)
    val ready = onboarded ?: run {
        Box(Modifier.fillMaxSize())
        return
    }

    // Decided once: finishing onboarding navigates explicitly, and must not rebuild the graph.
    val startDestination = remember { if (ready) Routes.TODAY else Routes.ONBOARDING }
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showTabs = tabs.any { it.route == route }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showTabs) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = { nav.openTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = startDestination,
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
            enterTransition = { fadeIn() },
            exitTransition = { fadeOut() },
        ) {
            composable(Routes.ONBOARDING) {
                OnboardingScreen(
                    onDone = {
                        nav.navigate(Routes.TODAY) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(Routes.TODAY) {
                TodayScreen(
                    onOpenSettings = { nav.open(Routes.SETTINGS) },
                    onOpenMeals = { nav.openTab(Routes.MEALS) },
                    onAddMeal = { day -> nav.open(Routes.addMeal(day)) },
                    onOpenTrain = { nav.openTab(Routes.TRAIN) },
                    onOpenWorkout = { id -> nav.open(Routes.workout(id)) },
                    onOpenCoach = { nav.openTab(Routes.COACH) },
                )
            }
            composable(Routes.MEALS) {
                MealsScreen(
                    onAddMeal = { day -> nav.open(Routes.addMeal(day)) },
                    onOpenMeal = { id -> nav.open(Routes.meal(id)) },
                )
            }
            composable(
                Routes.ADD_MEAL,
                arguments = listOf(navArgument("day") { type = NavType.StringType; defaultValue = "" }),
            ) { entry ->
                AddMealScreen(
                    onBack = { nav.back(entry) },
                    // Called once the meal is stored, possibly after the app left the foreground.
                    onSaved = { nav.popBackStack(Routes.ADD_MEAL, inclusive = true) },
                    onOpenSettings = { nav.open(Routes.SETTINGS) },
                )
            }
            composable(Routes.MEAL, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                MealDetailScreen(onBack = { nav.popBackStack(Routes.MEAL, inclusive = true) })
            }
            composable(Routes.TRAIN) {
                TrainScreen(
                    onOpenWorkout = { id -> nav.open(Routes.workout(id)) },
                    onEditEquipment = { nav.open(Routes.EQUIPMENT) },
                    onOpenSettings = { nav.open(Routes.SETTINGS) },
                )
            }
            composable(Routes.EQUIPMENT) { entry ->
                EquipmentScreen(onBack = { nav.back(entry) })
            }
            composable(Routes.WORKOUT, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                val id = entry.arguments?.getLong("id") ?: 0L
                WorkoutScreen(
                    // Also runs after a delete, so it names the screen rather than relying on its state.
                    onBack = { nav.popBackStack(Routes.WORKOUT, inclusive = true) },
                    onStart = { nav.open(Routes.player(id)) },
                )
            }
            composable(Routes.PLAYER, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                val id = entry.arguments?.getLong("id") ?: 0L
                PlayerScreen(
                    onExit = { nav.popBackStack(Routes.PLAYER, inclusive = true) },
                    onFinished = {
                        nav.navigate(Routes.finish(id)) {
                            popUpTo(Routes.PLAYER) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(Routes.FINISH, arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                FinishScreen(
                    onBackToPlayer = { nav.popBackStack(Routes.FINISH, inclusive = true) },
                    onDone = { nav.popBackStack(Routes.FINISH, inclusive = true) },
                )
            }
            composable(Routes.COACH) {
                CoachScreen(onOpenSettings = { nav.open(Routes.SETTINGS) })
            }
            composable(Routes.SETTINGS) { entry ->
                SettingsScreen(onBack = { nav.back(entry) })
            }
        }
    }
}
