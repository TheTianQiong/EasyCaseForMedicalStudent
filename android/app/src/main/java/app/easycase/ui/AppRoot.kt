package app.easycase.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private data class TabItem(val screen: Screen, val label: String, val icon: ImageVector)

private val tabs = listOf(
    TabItem(Screen.HOME, "首页", Icons.Rounded.Home),
    TabItem(Screen.TEMPLATES, "模板", Icons.Rounded.Description),
    TabItem(Screen.SETTINGS, "设置", Icons.Rounded.Settings),
)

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

    EasyCaseTheme {
        BackHandler(enabled = state.screen != Screen.HOME) { vm.goBack() }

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

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (state.screen != Screen.EDITOR) {
                    NavigationBar {
                        tabs.forEach { tab ->
                            val selected = state.screen == tab.screen
                            NavigationBarItem(
                                selected = selected,
                                onClick = { vm.navigateTab(tab.screen) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
            ) {
                when (state.screen) {
                    Screen.HOME -> HomeScreen(vm, state)
                    Screen.TEMPLATES -> TemplatesScreen(vm, state)
                    Screen.SETTINGS -> SettingsScreen(vm, state)
                    Screen.EDITOR -> EditorScreen(vm, state)
                }
            }
        }

        if (state.showUpdateDialog) UpdateSheet(vm, state)
    }
}
