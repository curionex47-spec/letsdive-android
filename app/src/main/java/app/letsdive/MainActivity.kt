package app.letsdive

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.SettingsRepository
import app.letsdive.data.TaskRepository
import app.letsdive.overlay.FloatingAssistantService
import app.letsdive.overlay.OverlayPermission
import app.letsdive.ui.AppShell
import app.letsdive.ui.designsystem.LetsdiveTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val settingsRepository by lazy { SettingsRepository(applicationContext) }
    private val taskRepository by lazy {
        TaskRepository(LetsdiveDatabase.get(applicationContext).taskDao())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Auto-resume: interrupted RUNNING tasks resume by themselves on
        // launch (also the force-stop recovery path). Owner pause/stop
        // never auto-resumes — see AutoResumePolicy.
        app.letsdive.agent.AutoResumeManager.scheduleWatchdog(applicationContext)
        app.letsdive.agent.AutoResumeManager.trigger(
            applicationContext,
            if (intent?.getBooleanExtra(
                    app.letsdive.agent.AutoResumeManager.EXTRA_AUTO_RESUME, false,
                ) == true
            ) app.letsdive.agent.AutoResumeManager.Trigger.NOTIFICATION_TAP
            else app.letsdive.agent.AutoResumeManager.Trigger.APP_LAUNCH,
        )
        // Restore the control pill after restart only if the owner left it
        // enabled AND Android still grants display-over-apps (live check).
        lifecycleScope.launch {
            val current = settingsRepository.settings.first()
            if (current.floatingEnabled && OverlayPermission.canDraw(applicationContext)) {
                FloatingAssistantService.start(applicationContext)
            }
        }
        setContent {
            // Null until DataStore first emits: never flash onboarding.
            val settings by settingsRepository.settings
                .collectAsStateWithLifecycle(initialValue = null)
            val tasks by taskRepository.observeTasks()
                .collectAsState(initial = null)

            LetsdiveTheme(
                themeChoice = settings?.themeChoice ?: app.letsdive.data.ThemeChoice.SYSTEM,
                reducedMotion = settings?.reducedMotion ?: false,
            ) {
                AppShell(
                    settings = settings,
                    tasks = tasks,
                    onFinishOnboarding = {
                        lifecycleScope.launch { settingsRepository.setOnboardingComplete(true) }
                    },
                    onCreateTask = { title, objective, attachments ->
                        lifecycleScope.launch {
                            taskRepository.createTask(title, objective, attachments)
                        }
                    },
                    onSetTaskStatus = { task, status ->
                        lifecycleScope.launch { taskRepository.setStatus(task, status) }
                    },
                    onDeleteTask = { task ->
                        lifecycleScope.launch { taskRepository.deleteTask(task.id) }
                    },
                    onThemeChoice = { lifecycleScope.launch { settingsRepository.setThemeChoice(it) } },
                    onZeroSpend = { lifecycleScope.launch { settingsRepository.setZeroSpend(it) } },
                    onSilentMode = { lifecycleScope.launch { settingsRepository.setSilentMode(it) } },
                    onReducedMotion = { lifecycleScope.launch { settingsRepository.setReducedMotion(it) } },
                    onFloatingEnabled = { lifecycleScope.launch { settingsRepository.setFloatingEnabled(it) } },
                    onFloatingPaused = { lifecycleScope.launch { settingsRepository.setFloatingPaused(it) } },
                    onIconSizeDp = { lifecycleScope.launch { settingsRepository.setIconSizeDp(it) } },
                    onIconOpacity = { lifecycleScope.launch { settingsRepository.setIconOpacity(it) } },
                    onCursorEnabled = { lifecycleScope.launch { settingsRepository.setCursorEnabled(it) } },
                    onRunAgent = { title, objective, attachments ->
                        // Create + run as one operation so the task record
                        // tracks the run (Phase 10 bug 11/12).
                        lifecycleScope.launch {
                            val id = taskRepository.createTask(title, objective, attachments)
                            if (app.letsdive.overlay.OverlayPermission
                                    .canDraw(applicationContext)
                            ) {
                                app.letsdive.overlay.FloatingAssistantService
                                    .start(applicationContext)
                            }
                            app.letsdive.agent.AgentRunner.start(
                                applicationContext, objective, id,
                            )
                        }
                    },
                    onRunExistingTask = { task ->
                        if (app.letsdive.overlay.OverlayPermission
                                .canDraw(applicationContext)
                        ) {
                            app.letsdive.overlay.FloatingAssistantService
                                .start(applicationContext)
                        }
                        app.letsdive.agent.AgentRunner.start(
                            applicationContext, task.objective, task.id,
                        )
                    },
                )
            }
        }
    }
}
