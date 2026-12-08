package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.firebase.configureAppCheck
import com.example.model.AppLanguage
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.AgentConsoleScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.BgCanvas
import com.example.ui.theme.GodotMcpTheme
import com.example.viewmodel.AgentViewModel

private enum class AppDestination {
    CONSOLE,
    SETTINGS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check before any UI, ViewModels, or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setContent {
            GodotMcpTheme {
                val agentViewModel: AgentViewModel = viewModel()
                val uiState by agentViewModel.uiState.collectAsStateWithLifecycle()
                var destination by rememberSaveable { mutableStateOf(AppDestination.CONSOLE) }

                val language = uiState.settings.language
                val strings = stringsFor(language)
                val layoutDirection = if (language == AppLanguage.ARABIC) {
                    LayoutDirection.Rtl
                } else {
                    LayoutDirection.Ltr
                }

                CompositionLocalProvider(
                    LocalAppStrings provides strings,
                    LocalLayoutDirection provides layoutDirection
                ) {
                    Surface(
                        color = BgCanvas,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        AnimatedContent(
                            targetState = destination,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "AppDestinationTransition"
                        ) { current ->
                            when (current) {
                                AppDestination.CONSOLE -> AgentConsoleScreen(
                                    state = uiState,
                                    onRunPrompt = agentViewModel::runAgent,
                                    onStopAgent = agentViewModel::stopAgent,
                                    onClearConsole = agentViewModel::clearConsole,
                                    onRefreshTools = agentViewModel::refreshTools,
                                    onToggleDeepPlan = agentViewModel::toggleDeepThinkingPlan,
                                    onOpenSettings = { destination = AppDestination.SETTINGS }
                                )

                                AppDestination.SETTINGS -> SettingsScreen(
                                    state = uiState,
                                    onSaveSettings = agentViewModel::saveSettings,
                                    onResetDefaults = agentViewModel::resetSettings,
                                    onTestConnection = agentViewModel::testConnections,
                                    onVerifyKey = agentViewModel::verifyKeyAndDiscoverModels,
                                    onSelectLanguage = agentViewModel::setLanguage,
                                    onBack = { destination = AppDestination.CONSOLE }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
