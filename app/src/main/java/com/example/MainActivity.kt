package com.example

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.SportsTennis
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ai.configureAppCheck
import com.example.data.SwingRepository
import com.example.data.TrainingDrill
import com.example.ui.AnalysisDetailViewModel
import com.example.ui.CoachViewModel
import com.example.ui.DrillsViewModel
import com.example.ui.HistoryViewModel
import com.example.ui.components.IdealFormTopic
import com.example.ui.components.resolveIdealFormSpecForDrill
import com.example.ui.screens.AnalysisDetailScreen
import com.example.ui.screens.CoachScreen
import com.example.ui.screens.DrillsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.LiveDrillCoachScreen
import com.example.ui.theme.AceFormTheme
import kotlinx.coroutines.launch

const val ROUTE_COACH = "coach"
const val ROUTE_HISTORY = "history"
const val ROUTE_DRILLS = "drills"
const val ROUTE_ANALYSIS_DETAIL = "analysis_detail/{analysisId}"
const val ROUTE_LIVE_COACH = "live_coach?drillId={drillId}&topic={topic}&title={title}"

private data class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TOP_DESTINATIONS = listOf(
    TopLevelDestination(
        route = ROUTE_COACH,
        labelRes = R.string.nav_coach,
        selectedIcon = Icons.Filled.SportsTennis,
        unselectedIcon = Icons.Outlined.SportsTennis,
        testTag = "nav_tab_coach"
    ),
    TopLevelDestination(
        route = ROUTE_HISTORY,
        labelRes = R.string.nav_history,
        selectedIcon = Icons.Filled.History,
        unselectedIcon = Icons.Outlined.History,
        testTag = "nav_tab_history"
    ),
    TopLevelDestination(
        route = ROUTE_DRILLS,
        labelRes = R.string.nav_drills,
        selectedIcon = Icons.Filled.FitnessCenter,
        unselectedIcon = Icons.Outlined.FitnessCenter,
        testTag = "nav_tab_drills"
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before rendering UI or creating ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            AceFormTheme {
                AceFormApp()
            }
        }
    }
}

@Composable
fun AceFormApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isTopLevelRoute = TOP_DESTINATIONS.any { dest ->
        currentDestination?.hierarchy?.any { it.route == dest.route } == true
    }

    val context = LocalContext.current
    val repository = remember(context.applicationContext) {
        SwingRepository(context.applicationContext)
    }
    val coroutineScope = rememberCoroutineScope()

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun launchLiveCoachForDrill(drill: TrainingDrill) {
        val spec = resolveIdealFormSpecForDrill(drill)
        val encodedTitle = Uri.encode(drill.title)
        navController.navigate("live_coach?drillId=${drill.id}&topic=${spec.topic.name}&title=$encodedTitle")
    }

    fun launchQuickStanceCoach() {
        val encodedTitle = Uri.encode("Athletic Stance & Balance")
        navController.navigate("live_coach?drillId=-1&topic=${IdealFormTopic.STANCE_BALANCE.name}&title=$encodedTitle")
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (isTopLevelRoute && !useNavRail) {
                    NavigationBar {
                        TOP_DESTINATIONS.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            val label = stringResource(dest.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag(dest.testTag)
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
                if (isTopLevelRoute && useNavRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        TOP_DESTINATIONS.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            val label = stringResource(dest.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_COACH
                    ) {
                        composable(ROUTE_COACH) {
                            val coachVm: CoachViewModel = viewModel(
                                factory = viewModelFactory {
                                    initializer { CoachViewModel(repository) }
                                }
                            )
                            CoachScreen(
                                viewModel = coachVm,
                                onOpenAnalysisDetail = { id ->
                                    navController.navigate("analysis_detail/$id")
                                },
                                onOpenHistory = { navigateToTab(ROUTE_HISTORY) }
                            )
                        }

                        composable(ROUTE_HISTORY) {
                            val historyVm: HistoryViewModel = viewModel(
                                factory = viewModelFactory {
                                    initializer { HistoryViewModel(repository) }
                                }
                            )
                            HistoryScreen(
                                viewModel = historyVm,
                                onOpenAnalysisDetail = { id ->
                                    navController.navigate("analysis_detail/$id")
                                },
                                onGoToCoach = { navigateToTab(ROUTE_COACH) }
                            )
                        }

                        composable(ROUTE_DRILLS) {
                            val drillsVm: DrillsViewModel = viewModel(
                                factory = viewModelFactory {
                                    initializer { DrillsViewModel(repository) }
                                }
                            )
                            DrillsScreen(
                                viewModel = drillsVm,
                                onGoToCoach = { navigateToTab(ROUTE_COACH) },
                                onPracticeLive = { drill -> launchLiveCoachForDrill(drill) },
                                onQuickPracticeStance = { launchQuickStanceCoach() }
                            )
                        }

                        composable(
                            route = ROUTE_ANALYSIS_DETAIL,
                            arguments = listOf(navArgument("analysisId") { type = NavType.LongType })
                        ) { entry ->
                            val analysisId = entry.arguments?.getLong("analysisId") ?: 0L
                            val detailVm: AnalysisDetailViewModel = viewModel(
                                key = "detail_$analysisId",
                                factory = viewModelFactory {
                                    initializer {
                                        val app = checkNotNull(this[APPLICATION_KEY])
                                        AnalysisDetailViewModel(SwingRepository(app), analysisId)
                                    }
                                }
                            )
                            AnalysisDetailScreen(
                                viewModel = detailVm,
                                onBack = { navController.popBackStack() },
                                onOpenDrillsTab = { navigateToTab(ROUTE_DRILLS) },
                                onStartLiveCoach = { drill -> launchLiveCoachForDrill(drill) }
                            )
                        }

                        composable(
                            route = ROUTE_LIVE_COACH,
                            arguments = listOf(
                                navArgument("drillId") {
                                    type = NavType.LongType
                                    defaultValue = -1L
                                },
                                navArgument("topic") {
                                    type = NavType.StringType
                                    defaultValue = IdealFormTopic.STANCE_BALANCE.name
                                },
                                navArgument("title") {
                                    type = NavType.StringType
                                    defaultValue = "Athletic Stance & Balance"
                                }
                            )
                        ) { entry ->
                            val drillId = entry.arguments?.getLong("drillId") ?: -1L
                            val topicName = entry.arguments?.getString("topic") ?: IdealFormTopic.STANCE_BALANCE.name
                            val topic = runCatching { IdealFormTopic.valueOf(topicName) }
                                .getOrDefault(IdealFormTopic.STANCE_BALANCE)
                            val title = entry.arguments?.getString("title") ?: "Athletic Stance & Balance"

                            LiveDrillCoachScreen(
                                drillTitle = title,
                                initialTopic = topic,
                                drillId = drillId,
                                loadDrill = { id -> repository.getDrillById(id) },
                                loadHandedness = { id -> repository.getDrillHandedness(id) },
                                canLogSet = drillId > 0L,
                                onFinishAndLogSet = { loggedSets ->
                                    coroutineScope.launch {
                                        repository.incrementDrillSessionById(drillId, count = loggedSets)
                                        navController.popBackStack()
                                    }
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
