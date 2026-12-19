package app.letsdive.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import app.letsdive.data.AppSettings
import app.letsdive.data.ThemeChoice
import app.letsdive.domain.AttachmentRef
import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus
import app.letsdive.ui.designsystem.LocalMotionTokens
import app.letsdive.ui.home.HomeScreen
import app.letsdive.ui.memory.MemoryScreen
import app.letsdive.ui.automation.SelfTestScreen
import app.letsdive.ui.observation.ObservationScreen
import app.letsdive.ui.onboarding.OnboardingScreen
import app.letsdive.ui.projects.ProjectsScreen
import app.letsdive.ui.skills.SkillsScreen
import app.letsdive.ui.providers.ProviderCenterScreen
import app.letsdive.ui.settings.SettingsScreen
import app.letsdive.ui.tasks.TaskDetailScreen
import app.letsdive.ui.tasks.TasksScreen

private enum class Destination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    TASKS("Tasks", Icons.Filled.List),
    PROJECTS("Projects", Icons.Filled.Add),
    MEMORY("Memory", Icons.Filled.Star),
    SKILLS("Skills", Icons.Filled.Build),
    SETTINGS("Settings", Icons.Filled.Settings),
}

/**
 * App shell: onboarding gate, then Home / Tasks / Settings (spec §2.9).
 * Memory destination (Phase 6 LETSDIVE_HOME) joined the bar with real function.
 */
@Composable
fun AppShell(
    settings: AppSettings?,
    tasks: List<TaskItem>?,
    onFinishOnboarding: () -> Unit,
    onCreateTask: (String, String, List<AttachmentRef>) -> Unit,
    onSetTaskStatus: (TaskItem, TaskStatus) -> Unit,
    onDeleteTask: (TaskItem) -> Unit,
    onThemeChoice: (ThemeChoice) -> Unit,
    onZeroSpend: (Boolean) -> Unit,
    onSilentMode: (Boolean) -> Unit,
    onReducedMotion: (Boolean) -> Unit,
    onFloatingEnabled: (Boolean) -> Unit,
    onFloatingPaused: (Boolean) -> Unit,
    onIconSizeDp: (Int) -> Unit,
    onIconOpacity: (Float) -> Unit,
    onCursorEnabled: (Boolean) -> Unit,
    onRunAgent: (String) -> Unit = {},
) {
    when (app.letsdive.core.onboarding.OnboardingGate.destination(
        settingsLoaded = settings != null,
        onboardingComplete = settings?.onboardingComplete ?: false,
    )) {
        app.letsdive.core.onboarding.OnboardingGate.Destination.LOADING -> {
            app.letsdive.ui.designsystem.LoadingState(label = "Loading LETSDIVE…")
            return
        }
        app.letsdive.core.onboarding.OnboardingGate.Destination.ONBOARDING -> {
            OnboardingScreen(onFinish = onFinishOnboarding)
            return
        }
        app.letsdive.core.onboarding.OnboardingGate.Destination.HOME -> Unit
    }
    val settings = settings!!

    var destination by remember { mutableStateOf(Destination.HOME) }
    var openTaskId by remember { mutableStateOf<Long?>(null) }
    var showSelfTest by remember { mutableStateOf(false) }
    var showObservation by remember { mutableStateOf(false) }
    var showProviders by remember { mutableStateOf(false) }
    val motion = LocalMotionTokens.current

    Scaffold(
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { dest ->
                    NavigationBarItem(
                        selected = destination == dest && openTaskId == null,
                        onClick = { destination = dest; openTaskId = null; showSelfTest = false; showObservation = false; showProviders = false },
                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                        label = { Text(dest.label) },
                    )
                }
            }
        },
    ) { padding ->
        val contentModifier = Modifier.padding(padding)
        val taskId = openTaskId
        if (showProviders) {
            ProviderCenterScreen(
                settings = settings,
                onBack = { showProviders = false },
                modifier = contentModifier,
            )
        } else if (showObservation) {
            ObservationScreen(
                onBack = { showObservation = false },
                modifier = contentModifier,
            )
        } else if (showSelfTest) {
            SelfTestScreen(
                onBack = { showSelfTest = false },
                modifier = contentModifier,
            )
        } else if (taskId != null) {
            val task = tasks?.firstOrNull { it.id == taskId }
            TaskDetailScreen(
                task = task,
                loadFailed = tasks != null && task == null,
                onBack = { openTaskId = null },
                onSetStatus = onSetTaskStatus,
                onDelete = { deleted -> onDeleteTask(deleted); openTaskId = null },
                modifier = contentModifier,
            )
        } else {
            Crossfade(
                targetState = destination,
                animationSpec = tween(durationMillis = motion.standardMillis),
                label = "destination",
            ) { dest ->
                when (dest) {
                    Destination.HOME -> HomeScreen(
                        tasks = tasks.orEmpty(),
                        zeroSpendEnabled = settings.zeroSpendEnabled,
                        silentMode = settings.silentMode,
                        onCreateTask = { title, objective, attachments ->
                            onCreateTask(title, objective, attachments)
                            destination = Destination.TASKS
                        },
                        onOpenTask = { openTaskId = it },
                        onRunAgent = onRunAgent,
                        modifier = contentModifier,
                    )
                    Destination.PROJECTS -> ProjectsScreen(
                        modifier = contentModifier,
                    )
                    Destination.SKILLS -> SkillsScreen(
                        modifier = contentModifier,
                    )
                    Destination.MEMORY -> MemoryScreen(
                        tasks = tasks.orEmpty(),
                        modifier = contentModifier,
                    )
                    Destination.TASKS -> TasksScreen(
                        tasks = tasks,
                        onOpenTask = { openTaskId = it },
                        onGoHome = { destination = Destination.HOME },
                        modifier = contentModifier,
                    )
                    Destination.SETTINGS -> SettingsScreen(
                        settings = settings,
                        onThemeChoice = onThemeChoice,
                        onZeroSpend = onZeroSpend,
                        onSilentMode = onSilentMode,
                        onReducedMotion = onReducedMotion,
                        onFloatingEnabled = onFloatingEnabled,
                        onFloatingPaused = onFloatingPaused,
                        onIconSizeDp = onIconSizeDp,
                        onIconOpacity = onIconOpacity,
                        onCursorEnabled = onCursorEnabled,
                        onOpenSelfTest = { showSelfTest = true },
                        onOpenObservation = { showObservation = true },
                        onOpenProviders = { showProviders = true },
                        modifier = contentModifier,
                    )
                }
            }
        }
    }
}
