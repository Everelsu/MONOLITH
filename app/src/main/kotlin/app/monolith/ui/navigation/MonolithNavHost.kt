package app.monolith.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.DialogNavigator
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import app.monolith.feature.folders.FoldersScreen
import app.monolith.feature.generator.GeneratorScreen
import app.monolith.feature.health.HealthScreen
import app.monolith.feature.item.detail.ItemDetailScreen
import app.monolith.feature.item.editor.ItemEditorScreen
import app.monolith.feature.lock.LockScreen
import app.monolith.feature.onboarding.OnboardingScreen
import app.monolith.feature.settings.SettingsScreen
import app.monolith.feature.trash.TrashScreen
import app.monolith.feature.vault.VaultScreen
import app.monolith.ui.MessageHost
import app.monolith.ui.components.BottomBarItem
import app.monolith.ui.components.MonoBottomBar
import app.monolith.ui.components.PixelReveal
import app.monolith.ui.theme.MonoColors

/**
 * Каркас и граф навигации.
 *
 * Каркас держит только нижнюю навигацию и сообщения. Шапку рисует каждый
 * экран сам: действия в ней свои у каждого экрана.
 *
 * ## Клавиатура
 *
 * Каркас отдаёт экрану отступ под нижнюю навигацию и **помечает его
 * потреблённым** (`consumeWindowInsets`). Экран с полями ставит `imePadding()`
 * и получает ровно высоту клавиатуры за вычетом уже занятого. Раньше отступ
 * не помечался, и над клавиатурой оставалась пустая полоса высотой
 * с навигацию. Пока клавиатура открыта, навигация прячется — места
 * на экране и так мало.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonolithNavHost(
    onScanQr: () -> Unit,
    scannedOtpAuth: String?,
    onScanConsumed: () -> Unit,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberUnsavedNavController(),
    viewModel: AppViewModel = hiltViewModel(),
) {
    val isUnlocked by viewModel.isUnlocked.collectAsStateWithLifecycle()
    val healthAlert by viewModel.healthNeedsAttention.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val snackbarState = remember { SnackbarHostState() }

    // Стартовый экран вычисляется один раз. Если пересчитывать его на каждое
    // изменение сессии, NavHost пересоздаёт граф и сбрасывает стек.
    val startDestination = remember {
        when {
            !viewModel.hasAccounts() -> Routes.ONBOARDING
            !viewModel.isUnlocked.value -> Routes.LOCK
            else -> Routes.VAULT
        }
    }

    // Блокировка в любой момент возвращает на экран пароля: после
    // автоблокировки на экране не должно остаться ни одной записи.
    LaunchedEffect(isUnlocked) {
        if (!isUnlocked && currentRoute != null && currentRoute != Routes.LOCK && currentRoute != Routes.ONBOARDING) {
            navController.navigate(if (viewModel.hasAccounts()) Routes.LOCK else Routes.ONBOARDING) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    val topLevel = TopLevelDestination.fromRoute(currentRoute)
    val showBottomBar = isUnlocked && topLevel != null && !WindowInsets.isImeVisible

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MonoColors.Background,
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                MonoBottomBar(
                    items = TopLevelDestination.entries.map {
                        BottomBarItem(it, it.label, it.icon, badge = it == TopLevelDestination.HEALTH && healthAlert)
                    },
                    selected = topLevel ?: TopLevelDestination.VAULT,
                    onSelect = { destination -> navController.navigateToTopLevel(destination) },
                )
            }
        },
        snackbarHost = { MessageHost(viewModel.messages, snackbarState, Modifier.imePadding()) },
    ) { padding ->
        // Переход между экранами — «прогрузка по квадратам»: новый экран
        // закрыт сеткой клеток, и они гаснут волной. Встроенные переходы
        // NavHost выключены, чтобы не спорить с этим эффектом. Ключ — запись
        // стека, а не маршрут: карточка одной записи сменяется карточкой другой
        // тоже с переходом. Нижняя навигация в клетки не попадает.
        PixelReveal(
            key = backStackEntry?.id,
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
        ) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            composable(Routes.LOCK, enterTransition = { EnterTransition.None }, exitTransition = { ExitTransition.None }) {
                LockScreen(
                    onUnlocked = {
                        navController.navigate(Routes.VAULT) { popUpTo(0) { inclusive = true } }
                    },
                    onAddAccount = { navController.navigate(Routes.ONBOARDING) },
                )
            }

            composable(Routes.ONBOARDING) {
                OnboardingScreen(
                    onFinished = {
                        navController.navigate(Routes.VAULT) { popUpTo(0) { inclusive = true } }
                    },
                    // Назад с первого шага — на экран входа, если есть куда.
                    onExit = if (viewModel.hasAccounts()) {
                        {
                            if (!navController.popBackStack()) {
                                navController.navigate(Routes.LOCK) { popUpTo(0) { inclusive = true } }
                            }
                        }
                    } else {
                        null
                    },
                )
            }

            composable(Routes.VAULT) {
                VaultScreen(
                    onOpenItem = { navController.navigate(Routes.item(it)) },
                    onCreateItem = { navController.navigate(Routes.editor()) },
                )
            }

            composable(Routes.GENERATOR) { GeneratorScreen() }

            composable(Routes.HEALTH) {
                HealthScreen(
                    onFixItem = { itemId -> navController.navigate(Routes.editor(itemId, fix = true)) },
                    onOpenItem = { itemId -> navController.navigate(Routes.item(itemId)) },
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onOpenTrash = { navController.navigate(Routes.TRASH) },
                    onOpenFolders = { navController.navigate(Routes.FOLDERS) },
                    onAccountRemoved = {
                        navController.navigate(if (viewModel.hasAccounts()) Routes.LOCK else Routes.ONBOARDING) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }

            composable(Routes.TRASH) { entry -> TrashScreen(onBack = { navController.popFrom(entry) }) }

            composable(Routes.FOLDERS) { entry -> FoldersScreen(onBack = { navController.popFrom(entry) }) }

            composable(
                route = Routes.ITEM,
                arguments = listOf(navArgument(Routes.ARG_ITEM_ID) { type = NavType.StringType }),
            ) { entry ->
                ItemDetailScreen(
                    onBack = { navController.popFrom(entry) },
                    onEdit = { itemId -> navController.navigate(Routes.editor(itemId)) },
                )
            }

            composable(
                route = Routes.EDITOR,
                arguments = listOf(
                    navArgument(Routes.ARG_ITEM_ID) { type = NavType.StringType },
                    navArgument(Routes.ARG_FIX) {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) { entry ->
                ItemEditorScreen(
                    onClose = { navController.popFrom(entry) },
                    onScanQr = onScanQr,
                    scannedOtpAuth = scannedOtpAuth,
                    onScanConsumed = onScanConsumed,
                )
            }
        }
        }
    }
}

/**
 * Контроллер навигации, стек которого не пишется в сохранённое состояние.
 *
 * `rememberNavController` сохраняет стек в Bundle, и после того как система
 * выгрузила процесс, восстанавливал, скажем, редактор записи. Но ключей
 * к тому моменту уже нет — процесс умер вместе с ними, — и редактор падал,
 * обращаясь к закрытой базе. После перезапуска процесса хранилище всегда
 * заперто, так что восстанавливать нечего: старт идёт с экрана входа.
 * Заодно на диск не попадают идентификаторы открытых записей.
 */
@Composable
private fun rememberUnsavedNavController(): NavHostController {
    val context = LocalContext.current
    return remember {
        NavHostController(context).apply {
            navigatorProvider.addNavigator(ComposeNavigator())
            navigatorProvider.addNavigator(DialogNavigator())
        }
    }
}

/**
 * «Назад» с конкретного экрана.
 *
 * Срабатывает, только если этот экран всё ещё наверху. Двойное нажатие
 * на стрелку или «закрыть» сразу после «сохранить» иначе снимали со стека
 * два экрана, и вместе с редактором уходил список.
 */
private fun NavHostController.popFrom(entry: NavBackStackEntry) {
    if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) popBackStack()
}

/**
 * Переход между разделами нижней навигации.
 *
 * Стек каждого раздела сохраняется: вернувшись на «Хранилище», пользователь
 * видит тот же поиск и ту же прокрутку, а «назад» из любого раздела ведёт
 * в «Хранилище», а не по истории нажатий на вкладки.
 */
private fun NavHostController.navigateToTopLevel(destination: TopLevelDestination) {
    navigate(destination.route) {
        // Корень стека после входа — всегда «Хранилище»: экран блокировки
        // к этому моменту уже снят со стека.
        popUpTo(Routes.VAULT) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
