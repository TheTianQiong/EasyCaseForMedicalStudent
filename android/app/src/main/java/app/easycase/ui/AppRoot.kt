package app.easycase.ui

import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.easycase.core.AppearanceOptions
import kotlinx.coroutines.flow.distinctUntilChanged

data class TabItem(val screen: Screen, val label: String, val icon: ImageVector)

private val tabs = listOf(
    TabItem(Screen.HOME, "首页", Icons.Rounded.Home),
    TabItem(Screen.TEMPLATES, "模板", Icons.Rounded.Description),
    TabItem(Screen.SETTINGS, "设置", Icons.Rounded.Settings),
)

/**
 * Keeps system bar icon contrast and window backgrounds in sync with the in-app theme.
 * Also disables the automatic navigation-bar contrast scrim: on some phones the transparent
 * bar gets a dark scrim that lingers as a black strip after the soft keyboard closes.
 */
@Composable
private fun SystemBarsEffect(dark: Boolean, background: Color) {
    val view = LocalView.current
    val context = LocalContext.current
    val bgArgb = background.toArgb()
    DisposableEffect(dark, view, bgArgb) {
        val window = (context as? Activity)?.window
        if (window != null) {
            // Paint the decor view with the same theme background as the app so transparent system
            // bars (especially on Editor/Consult pages without a bottom tab bar) never show a black strip.
            // In glass mode bgArgb is fully transparent so the app backdrop shows through the nav inset seamlessly.
            window.decorView.setBackgroundColor(bgArgb)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
                window.isStatusBarContrastEnforced = false
            }
            @Suppress("DEPRECATION")
            run {
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = bgArgb
            }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
        onDispose { }
    }
}

@Composable
fun EasyCaseRoot(vm: AppViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarSeq) {
        val message = state.snackbar
        if (message.isNotEmpty()) {
            snackbar.showSnackbar(message)
            vm.consumeSnackbar()
        }
    }

    val pureBlackActive = AppearanceOptions.effectivePureBlack(state.pureBlackMode, state.oledDetected)
    EasyCaseTheme(
        themeMode = state.themeMode,
        colorId = state.themeColor,
        pureBlack = pureBlackActive,
        glassStyle = state.glassStyle,
        animationsEnabled = state.animationsEnabled,
    ) {
        val dark = LocalAppDarkTheme.current
        val background = MaterialTheme.colorScheme.background
        val glass = LocalGlassStyle.current != AppearanceOptions.GLASS_CLASSIC
        // In glass mode keep the system navigation area transparent so no light/dark strip appears behind the floating glass bar.
        val systemBarBackground = if (glass) Color.Transparent else background
        SystemBarsEffect(dark, systemBarBackground)

        if (state.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@EasyCaseTheme
        }
        if (state.fatalError.isNotEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(state.fatalError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            return@EasyCaseTheme
        }

        // First launch / new terms version: block usage until the user accepts the terms.
        if (state.termsDoc.version.isNotBlank() && !state.termsAccepted) {
            TermsGate(vm, state.termsDoc)
            return@EasyCaseTheme
        }

        BackHandler(enabled = state.screen != Screen.HOME) { vm.goBack() }

        val liquidMotion = remember { mutableFloatStateOf(0f) }
        CompositionLocalProvider(LocalLiquidMotion provides liquidMotion) {
        Box(
            Modifier
                .fillMaxSize()
                .background(background)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            for (change in event.changes) {
                                if (change.position != change.previousPosition) {
                                    val dx = change.position.x - change.previousPosition.x
                                    val dy = change.position.y - change.previousPosition.y
                                    var next = liquidMotion.floatValue + (dx + dy) / 520f
                                    if (next >= 1f || next <= -1f) next -= kotlin.math.floor(next)
                                    liquidMotion.floatValue = next
                                }
                            }
                        }
                    }
                }
        ) {
            val isMainTab = state.screen != Screen.EDITOR && state.screen != Screen.CONSULT
            var bottomBarVisible by remember { mutableStateOf(true) }
            var bottomBarActivity by remember { mutableIntStateOf(0) }
            var bottomBarInteracting by remember { mutableStateOf(false) }
            // Switching tabs shows the bar; pausing for a few seconds hides it again.
            LaunchedEffect(state.screen) {
                bottomBarVisible = true
                bottomBarActivity++
            }
            LaunchedEffect(isMainTab, bottomBarVisible, bottomBarActivity, bottomBarInteracting) {
                if (isMainTab && bottomBarVisible && !bottomBarInteracting) {
                    delay(3500)
                    bottomBarVisible = false
                }
            }
            val showBottomBar = isMainTab && bottomBarVisible
            Scaffold(
                containerColor = background,
                snackbarHost = {
                    SnackbarHost(
                        snackbar,
                        modifier = Modifier.padding(bottom = if (showBottomBar) 92.dp else 0.dp),
                    )
                },
            ) { padding ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .imePadding()
                ) {
                    if (state.screen == Screen.EDITOR || state.screen == Screen.CONSULT) {
                        AnimatedContent(
                            targetState = state.screen,
                            modifier = Modifier.fillMaxSize(),
                            transitionSpec = {
                                if (!state.animationsEnabled) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    val forward = targetState.ordinal >= initialState.ordinal
                                    val dir = if (forward) 1 else -1
                                    (slideInHorizontally(animationSpec = tween(260)) { width -> width * dir / 4 } + fadeIn(tween(220))) togetherWith
                                        (slideOutHorizontally(animationSpec = tween(200)) { width -> -width * dir / 6 } + fadeOut(tween(140)))
                                }
                            },
                            label = "screenTransition",
                        ) { screen ->
                            when (screen) {
                                Screen.EDITOR -> EditorScreen(vm, state)
                                Screen.CONSULT -> ConsultScreen(vm, state)
                                else -> Unit
                            }
                        }
                    } else {
                        MainTabPager(vm, state) { forward ->
                            if (forward) {
                                if (bottomBarVisible) bottomBarVisible = false
                            } else {
                                bottomBarVisible = true
                                bottomBarActivity++
                            }
                        }
                    }
                }
            }

            // Floating overlay bottom navigation: page content extends beneath the glass capsule,
            // so the capsule is truly transparent (shows page content behind) instead of sitting over a reserved band.
            AnimatedVisibility(
                visible = showBottomBar,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = if (state.animationsEnabled) slideInVertically(animationSpec = tween(220)) { it } + fadeIn(tween(180)) else EnterTransition.None,
                exit = if (state.animationsEnabled) slideOutVertically(animationSpec = tween(180)) { it } + fadeOut(tween(140)) else ExitTransition.None,
            ) {
                if (state.glassStyle == AppearanceOptions.GLASS_CLASSIC) {
                    NavigationBar(modifier = Modifier.fillMaxWidth()) {
                        tabs.forEach { tab ->
                            val selected = state.screen == tab.screen
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    vm.navigateTab(tab.screen)
                                    bottomBarVisible = true
                                    bottomBarActivity++
                                },
                                modifier = Modifier.pressScale(),
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                } else {
                    GlassBottomBar(
                        tabs = tabs,
                        selected = state.screen,
                        glassStyle = state.glassStyle,
                        animationsEnabled = state.animationsEnabled,
                        onSelect = {
                            vm.navigateTab(it.screen)
                            bottomBarVisible = true
                            bottomBarActivity++
                        },
                        onInteraction = { pressed ->
                            bottomBarInteracting = pressed
                            if (pressed) {
                                bottomBarVisible = true
                                bottomBarActivity++
                            }
                        },
                    )
                }
            }

            if (state.showUpdateDialog) UpdateSheet(vm, state)
        }
        }
    }
}


private val mainPages = listOf(Screen.HOME, Screen.TEMPLATES, Screen.SETTINGS)

/** Main tabs (首页 / 模板 / 设置) with horizontal swipe navigation; bottom navigation stays in sync. */
@Composable
private fun MainTabPager(vm: AppViewModel, state: AppState, onScrollDirection: (Boolean) -> Unit) {
    val currentOnScroll by rememberUpdatedState(onScrollDirection)
    val scrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -2f) currentOnScroll(true)
                else if (available.y > 2f) currentOnScroll(false)
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (available.y < -350f) currentOnScroll(true)
                else if (available.y > 350f) currentOnScroll(false)
                return Velocity.Zero
            }
        }
    }
    val initialPage = mainPages.indexOf(state.screen).coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = initialPage) { mainPages.size }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.distinctUntilChanged().collect { page ->
            val target = mainPages.getOrNull(page) ?: return@collect
            if (vm.state.value.screen != target) vm.navigateTab(target)
        }
    }
    LaunchedEffect(state.screen) {
        val target = mainPages.indexOf(state.screen)
        if (target >= 0 && pagerState.currentPage != target) {
            if (state.animationsEnabled) pagerState.animateScrollToPage(target) else pagerState.scrollToPage(target)
        }
    }
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize().nestedScroll(scrollConnection),
    ) { page ->
        when (mainPages[page]) {
            Screen.HOME -> HomeScreen(vm, state)
            Screen.TEMPLATES -> TemplatesScreen(vm, state)
            Screen.SETTINGS -> SettingsScreen(vm, state)
            else -> Unit
        }
    }
}
