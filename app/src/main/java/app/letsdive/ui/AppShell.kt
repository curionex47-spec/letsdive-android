package app.letsdive.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.letsdive.data.AppSettings
import app.letsdive.data.ThemeChoice
import app.letsdive.domain.AttachmentRef
import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus
import app.letsdive.ui.automation.SelfTestScreen
import app.letsdive.ui.designsystem.DiveMotion
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.LocalMotionTokens
import app.letsdive.ui.designsystem.glassSurface
import app.letsdive.ui.designsystem.pressScale
import app.letsdive.ui.designsystem.rememberReducedMotion
import app.letsdive.ui.home.HomeScreen
import app.letsdive.ui.local.LocalIntelligenceScreen
import app.letsdive.ui.memory.MemoryScreen
import app.letsdive.ui.observation.ObservationScreen
import app.letsdive.ui.onboarding.OnboardingScreen
import app.letsdive.ui.projects.ProjectsScreen
import app.letsdive.ui.providers.ProviderCenterScreen
import app.letsdive.ui.settings.SettingsScreen
import app.letsdive.ui.activity.ActivityScreen
import app.letsdive.ui.skills.SkillsScreen
import app.letsdive.ui.tasks.TaskDetailScreen
import app.letsdive.ui.tasks.TasksScreen

private enum class Destination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    TASKS("Tasks", Icons.AutoMirrored.Filled.List),
    MEMORY("Memory", Icons.Filled.Star),
    SETTINGS("Settings", Icons.Filled.Settings),
}

/**
 * App shell (Phase 10): onboarding gate, then four tabs over a floating
 * glass pill nav with gradient active indicator. Projects/Skills/
 * Providers open as full screens from Home/Settings.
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
    onReducedMotion: (Boolean) -> Unit,
    onFloatingEnabled: (Boolean) -> Unit,
    onFloatingPaused: (Boolean) -> Unit,
    onIconSizeDp: (Int) -> Unit,
    onIconOpacity: (Float) -> Unit,
    onCursorEnabled: (Boolean) -> Unit,
    onRunAgent: (String, String, List<AttachmentRef>) -> Unit = { _, _, _ -> },
    onRunExistingTask: (TaskItem) -> Unit = {},
) {
    when (app.letsdive.core.onboarding.OnboardingGate.destination(
        settingsLoaded = settings != null,
        onboardingComplete = settings?.onboardingComplete ?: false,
    )) {
        app.letsdive.core.onboarding.OnboardingGate.Destination.LOADING -> {
            Box(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                app.letsdive.ui.designsystem.LoadingState(
                    label = "Loading LETSDIVE…",
                )
            }
            return
        }
        app.letsdive.core.onboarding.OnboardingGate.Destination.ONBOARDING -> {
            Box(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                OnboardingScreen(onFinish = onFinishOnboarding)
            }
            return
        }
        app.letsdive.core.onboarding.OnboardingGate.Destination.HOME -> Unit
    }
    val settings = settings!!
    val context = LocalContext.current
    // Recomputed when returning from Providers (destination changes).
    var destination by remember { mutableStateOf(Destination.HOME) }
    var openTaskId by remember { mutableStateOf<Long?>(null) }
    var overlay by remember { mutableStateOf<String?>(null) } // providers/projects/skills/selftest/observation
    // Key check touches disk for every provider: keep it off the
    // composition/main thread so first launch and tab switches
    // never jank (v1.7.0 performance).
    var hasApiKey by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(
        destination, overlay, settings.selectedProviderId,
    ) {
        hasApiKey = kotlinx.coroutines.withContext(
            kotlinx.coroutines.Dispatchers.IO,
        ) {
            runCatching {
                app.letsdive.agent.AgentRunner.hasKey(context, settings)
            }.getOrDefault(false)
        }
    }
    val motion = LocalMotionTokens.current
    var lastHomeBackAt by remember { mutableStateOf<Long?>(null) }

    // Android back navigates INSIDE the app (Phase 11): close sub-screen,
    // else go Home, else double-back on Home exits with a toast.
    BackHandler {
        when (app.letsdive.core.ui.BackNav.decide(
            overlayOpen = overlay != null,
            taskOpen = openTaskId != null,
            onHomeTab = destination == Destination.HOME,
            lastHomeBackAtMillis = lastHomeBackAt,
            nowMillis = System.currentTimeMillis(),
        )) {
            app.letsdive.core.ui.BackAction.CLOSE_OVERLAY -> overlay = null
            app.letsdive.core.ui.BackAction.CLOSE_TASK -> openTaskId = null
            app.letsdive.core.ui.BackAction.GO_HOME ->
                destination = Destination.HOME
            app.letsdive.core.ui.BackAction.WARN_EXIT -> {
                lastHomeBackAt = System.currentTimeMillis()
                Toast.makeText(
                    context, "Press back again to exit", Toast.LENGTH_SHORT,
                ).show()
            }
            app.letsdive.core.ui.BackAction.EXIT ->
                (context as? Activity)?.finish()
        }
    }

    // Insets (Phase 13): header below status bar AND camera cutout;
    // content padded clear of the floating bottom nav so nothing
    // hides or fades underneath it.
    val navVisible = overlay == null && openTaskId == null
    Box(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.displayCutout)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
      Box(
        Modifier.fillMaxSize()
            .padding(bottom = if (navVisible) 96.dp else 0.dp),
      ) {
        val taskId = openTaskId
        // Every screen change moves the same way: a soft spring slide
        // + fade, direction-aware for tabs, rise for sub-screens.
        // Interruptible — tapping another tab mid-flight retargets
        // the spring instead of jumping. Instant under reduced motion.
        val route = overlay ?: taskId?.let { "task-$it" } ?: destination.name
        val reducedMotion = rememberReducedMotion()
        AnimatedContent(
            targetState = route,
            transitionSpec = {
                val tabOrder = Destination.entries.map { it.name }
                val fromTab = tabOrder.indexOf(initialState)
                val toTab = tabOrder.indexOf(targetState)
                if (fromTab >= 0 && toTab >= 0 && fromTab != toTab) {
                    val dir = if (toTab > fromTab) 1 else -1
                    (slideInHorizontally(
                        animationSpec = DiveMotion.spatial(reducedMotion),
                    ) { width -> dir * width / 6 } +
                        fadeIn(DiveMotion.effects(reducedMotion, 220)))
                        .togetherWith(
                            slideOutHorizontally(
                                animationSpec = DiveMotion.spatial(reducedMotion),
                            ) { width -> -dir * width / 6 } +
                                fadeOut(DiveMotion.effects(reducedMotion, 160)),
                        )
                } else {
                    (fadeIn(DiveMotion.effects(reducedMotion, 240)) +
                        scaleIn(
                            animationSpec = DiveMotion.spatial(reducedMotion),
                            initialScale = 0.985f,
                        )).togetherWith(
                        fadeOut(DiveMotion.effects(reducedMotion, 160)) +
                            scaleOut(
                                animationSpec = DiveMotion.spatial(reducedMotion),
                                targetScale = 0.99f,
                            ),
                    )
                }
            },
            label = "screen",
        ) { currentRoute ->
        when {
            currentRoute == "providers" -> ProviderCenterScreen(
                settings = settings,
                onBack = { overlay = null },
            )
            currentRoute == "projects" -> Column(Modifier.fillMaxSize()) {
                BackRow("Projects") { overlay = null }
                ProjectsScreen()
            }
            currentRoute == "skills" -> Column(Modifier.fillMaxSize()) {
                BackRow("Skills") { overlay = null }
                SkillsScreen()
            }
            currentRoute == "activity" -> Column(Modifier.fillMaxSize()) {
                BackRow("Activity") { overlay = null }
                ActivityScreen()
            }
            currentRoute == "local" -> LocalIntelligenceScreen(
                settings = settings,
                onBack = { overlay = null },
            )
            currentRoute == "observation" -> ObservationScreen(onBack = { overlay = null })
            currentRoute == "selftest" -> SelfTestScreen(onBack = { overlay = null })
            currentRoute.startsWith("task-") -> {
                val task = tasks?.firstOrNull { it.id == taskId }
                TaskDetailScreen(
                    task = task,
                    loadFailed = tasks != null && task == null,
                    hasApiKey = hasApiKey,
                    onBack = { openTaskId = null },
                    onSetStatus = onSetTaskStatus,
                    onDelete = { deleted -> onDeleteTask(deleted); openTaskId = null },
                    onRunTask = onRunExistingTask,
                    onOpenProviders = { overlay = "providers" },
                )
            }
            else -> when (destination) {
                    Destination.HOME -> HomeScreen(
                        tasks = tasks.orEmpty(),
                        hasApiKey = hasApiKey,
                        onCreateTask = onCreateTask,
                        onOpenTask = { openTaskId = it },
                        onRunAgent = onRunAgent,
                        onRunExistingTask = onRunExistingTask,
                        onDeleteTask = onDeleteTask,
                        onOpenProviders = { overlay = "providers" },
                        onOpenProjects = { overlay = "projects" },
                        onOpenSkills = { overlay = "skills" },
                        onOpenActivity = { overlay = "activity" },
                    )
                    Destination.TASKS -> TasksScreen(
                        tasks = tasks,
                        hasApiKey = hasApiKey,
                        onOpenTask = { openTaskId = it },
                        onGoHome = { destination = Destination.HOME },
                        onRunTask = onRunExistingTask,
                        onDeleteTask = onDeleteTask,
                        onOpenProviders = { overlay = "providers" },
                    )
                    Destination.MEMORY -> MemoryScreen(tasks = tasks.orEmpty())
                    Destination.SETTINGS -> SettingsScreen(
                        settings = settings,
                        onThemeChoice = onThemeChoice,
                        onReducedMotion = onReducedMotion,
                        onFloatingEnabled = onFloatingEnabled,
                        onFloatingPaused = onFloatingPaused,
                        onIconSizeDp = onIconSizeDp,
                        onIconOpacity = onIconOpacity,
                        onCursorEnabled = onCursorEnabled,
                        onOpenSelfTest = { overlay = "selftest" },
                        onOpenObservation = { overlay = "observation" },
                        onOpenProviders = { overlay = "providers" },
                        onOpenProjects = { overlay = "projects" },
                        onOpenSkills = { overlay = "skills" },
                        onOpenLocal = { overlay = "local" },
                    )
            }
        }
        }

      }
        AnimatedVisibility(
            visible = overlay == null && openTaskId == null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(DiveMotion.effects(rememberReducedMotion(), 220)) +
                scaleIn(
                    animationSpec = DiveMotion.spatial(rememberReducedMotion()),
                    initialScale = 0.92f,
                ),
            exit = fadeOut(DiveMotion.effects(rememberReducedMotion(), 150)) +
                scaleOut(
                    animationSpec = DiveMotion.spatial(rememberReducedMotion()),
                    targetScale = 0.94f,
                ),
        ) {
            GlassNavBar(
                destination = destination,
                onSelect = { destination = it },
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
            )
        }
    }
}

/** Sticky sub-screen header: big back control, never scrolls away. */
@Composable
private fun BackRow(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        app.letsdive.ui.designsystem.BackChip(label = "Back", onBack = onBack)
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 14.dp),
        )
    }
}

/** Floating frosted-glass pill navigation; spring indicator + press. */
@Composable
private fun GlassNavBar(
    destination: Destination,
    onSelect: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .glassSurface(shape, floating = true)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Destination.entries.forEach { dest ->
            val selected = destination == dest
            val reduced = rememberReducedMotion()
            val tint by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = DiveMotion.effects(reduced),
                label = "navTint",
            )
            // Indicator springs in/out; value read in layer phase only.
            val indicator = animateFloatAsState(
                targetValue = if (selected) 1f else 0f,
                animationSpec = DiveMotion.nav(reduced),
                label = "navIndicator",
            )
            val indicatorColor = if (LocalIsDark.current) {
                Color(0xFF1E3A34)
            } else {
                Color(0xFFD8DEE3)
            }
            val interaction = androidx.compose.runtime.remember {
                androidx.compose.foundation.interaction.MutableInteractionSource()
            }
            // Equal quarters: fixed side padding overflowed 360dp screens.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .pressScale(interaction, pressedScale = 0.94f)
                    .clip(RoundedCornerShape(50))
                    .drawBehind {
                        // Deferred read: indicator springs without
                        // recomposing the nav item.
                        val a = indicator.value.coerceIn(0f, 1f)
                        if (a > 0f) {
                            drawRoundRect(
                                color = indicatorColor
                                    .copy(alpha = 0.9f * a),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                                    size.height / 2f, size.height / 2f,
                                ),
                            )
                        }
                    }
                    .clickable(
                        interactionSource = interaction, indication = null,
                        role = Role.Tab,
                    ) { onSelect(dest) }
                    .padding(horizontal = 4.dp, vertical = 9.dp)
                    .semantics { contentDescription = dest.label },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    dest.icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(23.dp)
                        .graphicsLayer {
                            val s = 0.92f + 0.08f * indicator.value
                            scaleX = s
                            scaleY = s
                        },
                )
                Text(
                    dest.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = tint,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
