package app.forma.coach.ui.nav

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavBackStackEntry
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

private data class Tab(val route: String, val label: String)

private val tabs = listOf(
    Tab(Routes.TODAY, "Today"),
    Tab(Routes.MEALS, "Meals"),
    Tab(Routes.TRAIN, "Train"),
    Tab(Routes.COACH, "Coach"),
)

/** Four short words need no pictures. The one you are on sits on yolk. */
@Composable
private fun TabBar(current: String?, onOpen: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.background(scheme.background)) {
        HorizontalDivider(color = scheme.outlineVariant)
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(pageInsets())
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tabs.forEach { tab ->
                val selected = tab.route == current
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(if (selected) scheme.secondaryContainer else Color.Transparent)
                        .selectable(selected, role = Role.Tab) { onOpen(tab.route) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** The system bars and cutouts at a page's sides and bottom. */
@Composable
private fun pageInsets(): WindowInsets =
    WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)

/**
 * Keeps a screen clear of the system bars at its sides and bottom. The top is each screen's own
 * business, because some run their colour up behind the clock. With [bleed] the sides are too.
 */
@Composable
private fun Page(bleed: Boolean = false, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(if (bleed) pageInsets().only(WindowInsetsSides.Bottom) else pageInsets()),
    ) { content() }
}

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
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { if (showTabs) TabBar(route, nav::openTab) },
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
                Page(bleed = true) {
                    TodayScreen(
                        onOpenSettings = { nav.open(Routes.SETTINGS) },
                        onOpenMeals = { nav.openTab(Routes.MEALS) },
                        onAddMeal = { day -> nav.open(Routes.addMeal(day)) },
                        onOpenTrain = { nav.openTab(Routes.TRAIN) },
                        onOpenWorkout = { id -> nav.open(Routes.workout(id)) },
                        onOpenCoach = { nav.openTab(Routes.COACH) },
                    )
                }
            }
            composable(Routes.MEALS) {
                Page {
                    MealsScreen(
                        onAddMeal = { day -> nav.open(Routes.addMeal(day)) },
                        onOpenMeal = { id -> nav.open(Routes.meal(id)) },
                    )
                }
            }
            composable(
                Routes.ADD_MEAL,
                arguments = listOf(navArgument("day") { type = NavType.StringType; defaultValue = "" }),
            ) { entry ->
                Page {
                    AddMealScreen(
                        onBack = { nav.back(entry) },
                        // Called once the meal is stored, possibly after the app left the foreground.
                        onSaved = { nav.popBackStack(Routes.ADD_MEAL, inclusive = true) },
                        onOpenSettings = { nav.open(Routes.SETTINGS) },
                    )
                }
            }
            composable(Routes.MEAL, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                Page {
                    MealDetailScreen(onBack = { nav.popBackStack(Routes.MEAL, inclusive = true) })
                }
            }
            composable(Routes.TRAIN) {
                Page {
                    TrainScreen(
                        onOpenWorkout = { id -> nav.open(Routes.workout(id)) },
                        onEditEquipment = { nav.open(Routes.EQUIPMENT) },
                        onOpenSettings = { nav.open(Routes.SETTINGS) },
                    )
                }
            }
            composable(Routes.EQUIPMENT) { entry ->
                Page {
                    EquipmentScreen(onBack = { nav.back(entry) })
                }
            }
            composable(Routes.WORKOUT, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                val id = entry.arguments?.getLong("id") ?: 0L
                Page {
                    WorkoutScreen(
                        // Also runs after a delete, so it names the screen rather than relying on its state.
                        onBack = { nav.popBackStack(Routes.WORKOUT, inclusive = true) },
                        onStart = { nav.open(Routes.player(id)) },
                    )
                }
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
                Page(bleed = true) {
                    FinishScreen(
                        onBackToPlayer = { nav.popBackStack(Routes.FINISH, inclusive = true) },
                        onDone = { nav.popBackStack(Routes.FINISH, inclusive = true) },
                    )
                }
            }
            composable(Routes.COACH) {
                Page {
                    CoachScreen(onOpenSettings = { nav.open(Routes.SETTINGS) })
                }
            }
            composable(Routes.SETTINGS) { entry ->
                Page {
                    SettingsScreen(onBack = { nav.back(entry) })
                }
            }
        }
    }
}
