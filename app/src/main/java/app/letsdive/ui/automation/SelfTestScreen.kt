package app.letsdive.ui.automation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.letsdive.accessibility.AccessibilityActionExecutor
import app.letsdive.accessibility.AccessibilityBridge
import app.letsdive.core.automation.ActionOutcome
import app.letsdive.core.automation.ActionReport
import app.letsdive.core.automation.ActionRequest
import app.letsdive.core.automation.ActionVerb
import app.letsdive.core.automation.AutomationEngine
import app.letsdive.core.automation.Postcondition
import app.letsdive.core.automation.Selector
import app.letsdive.core.risk.ActionKind
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.RoomJournalStore
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.GlassSectionTitle as SectionTitle
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.StateRow
import app.letsdive.ui.designsystem.diveAmber
import app.letsdive.ui.designsystem.diveGreen
import app.letsdive.ui.designsystem.diveRed
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Controlled automation self-test (Prompt Phase 3 work item 8).
 *
 * Everything happens inside LETSDIVE's own UI: the engine taps the
 * "Increment counter" button and types into the field below through the
 * real Accessibility path, then verifies each postcondition on a
 * re-observed screen. A medium-risk demonstration step proves the
 * confirmation gate. No third-party app is automated, and success here
 * does not claim cross-app control is proven — that needs the owner's
 * device pass in ordinary apps.
 */
@Composable
fun SelfTestScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connected by AccessibilityBridge.connected.collectAsState()
    val enabledInSettings = remember(connected) {
        AccessibilityBridge.isEnabledInSettings(context)
    }

    var counter by remember { mutableIntStateOf(0) }
    var demoStatus by remember { mutableStateOf("Not sent") }
    var input by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var reports by remember { mutableStateOf<List<ActionReport>>(emptyList()) }
    var statusLine by remember { mutableStateOf<String?>(null) }
    var pendingConfirmation by remember {
        mutableStateOf<Pair<ActionRequest, (Boolean) -> Unit>?>(null)
    }

    val engine = remember {
        AutomationEngine(
            executor = AccessibilityActionExecutor(),
            journal = RoomJournalStore(
                LetsdiveDatabase.get(context).actionJournalDao(),
            ),
        )
    }

    fun runWorkflow() {
        if (running) return
        running = true
        reports = emptyList()
        statusLine = "Checking…"
        // Deterministic starting state, set directly (not by automation).
        counter = 0
        input = ""
        demoStatus = "Not sent"
        scope.launch {
            val runId = UUID.randomUUID().toString()
            val steps = listOf(
                ActionRequest(
                    verb = ActionVerb.TAP,
                    kind = ActionKind.NAVIGATE,
                    selector = Selector(text = "Increment counter"),
                    intendedResult = "Counter becomes 1",
                    postcondition = Postcondition.TextPresent("Counter: 1"),
                    idempotencyKey = "selftest-$runId-tap",
                    taskRef = "self-test",
                ),
                ActionRequest(
                    verb = ActionVerb.SET_TEXT,
                    kind = ActionKind.PREPARE_LOCAL_DRAFT,
                    selector = Selector(contentDescription = "Self-test input field"),
                    textPayload = "hello letsdive",
                    intendedResult = "Input field contains the typed text",
                    postcondition = Postcondition.TextPresent("hello letsdive"),
                    idempotencyKey = "selftest-$runId-type",
                    taskRef = "self-test",
                ),
                // Medium-risk gate proof: this step must ask first. The
                // "send" is only a local marker change in this screen.
                ActionRequest(
                    verb = ActionVerb.TAP,
                    kind = ActionKind.SEND_MESSAGE,
                    selector = Selector(text = "Mark as sent (demo)"),
                    intendedResult = "Demo marker shows Sent",
                    postcondition = Postcondition.TextPresent("Demo status: Sent"),
                    idempotencyKey = "selftest-$runId-medium",
                    taskRef = "self-test",
                ),
            )
            val results = mutableListOf<ActionReport>()
            for (step in steps) {
                val stepStarted = android.os.SystemClock.elapsedRealtime()
                val report = engine.run(step) { request, _ ->
                    // Suspend until the owner answers the dialog.
                    kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
                        pendingConfirmation = request to { approved ->
                            if (continuation.isActive) continuation.resumeWith(Result.success(approved))
                        }
                    }
                }
                // Real dispatch->verify latency for diagnostics (Phase 4).
                app.letsdive.data.ObservationRepository(
                    LetsdiveDatabase.get(context).observationDao(),
                ).record(
                    app.letsdive.core.observation.MetricNames.ACTION_DISPATCH_VERIFY,
                    android.os.SystemClock.elapsedRealtime() - stepStarted,
                )
                results += report
                reports = results.toList()
                if (report.outcome != ActionOutcome.COMPLETED) break
            }
            statusLine = when {
                results.all { it.outcome == ActionOutcome.COMPLETED } ->
                    "Check passed — every step was verified on screen. " +
                        "Cross-app automation is still NOT device-proven."
                results.any { it.outcome == ActionOutcome.SERVICE_UNAVAILABLE } ->
                    "Check blocked — controlling other apps is not turned on yet."
                else ->
                    "Check did not finish — see the steps below. " +
                        "Uncertain steps were not retried automatically."
            }
            running = false
        }
    }

    Column(modifier.fillMaxSize()) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        app.letsdive.ui.designsystem.BackChip(label = "Back", onBack = onBack)
        Text(
            "Check it works",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.weight(1f).padding(start = 14.dp),
        )
    }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = DiveSpacing.screenMargin, vertical = DiveSpacing.sm),
    ) {
        Text(
            "LETSDIVE automates only this screen: tap, type, and a medium-risk " +
                "step that must ask for confirmation first. Each result is " +
                "verified after re-observing the screen — a dispatched tap " +
                "alone never counts as success.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = DiveSpacing.sm),
        )
        StateRow(
            dotColor = if (connected) diveGreen(LocalIsDark.current)
            else diveAmber(LocalIsDark.current),
            label = when {
                connected -> "Accessibility service connected"
                enabledInSettings -> "Enabled in Android — waiting for connection"
                else -> "Accessibility service off"
            },
            detail = if (connected) {
                "Ready. The workflow below runs through the real automation engine."
            } else {
                "Enable LETSDIVE automation in Android Settings first " +
                    "(Settings → Advanced). The test will report " +
                    "BLOCKED honestly until then."
            },
        )

        // Compatibility self-check: live probes only, plain words,
        // nothing is granted or changed by looking.
        SectionTitle("Phone check")
        val overlayReady = app.letsdive.overlay.OverlayPermission.canDraw(context)
        val micReady = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.RECORD_AUDIO,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val batteryReady = (context.getSystemService(
            android.os.PowerManager::class.java,
        )?.isIgnoringBatteryOptimizations(context.packageName) == true)
        app.letsdive.ui.designsystem.GlassCard(Modifier.fillMaxWidth()) {
            StateRow(
                dotColor = if (overlayReady) diveGreen(LocalIsDark.current)
                else diveAmber(LocalIsDark.current),
                label = if (overlayReady) "Pill can show over apps — ready"
                else "Pill over apps — needs setup",
                detail = if (overlayReady) null
                else "Allow display over other apps in Settings.",
            )
            StateRow(
                dotColor = if (micReady) diveGreen(LocalIsDark.current)
                else diveAmber(LocalIsDark.current),
                label = if (micReady) "Microphone — ready"
                else "Microphone — needs setup",
                detail = if (micReady) null
                else "Tap Talk on Home to allow it. Typing works without it.",
            )
            StateRow(
                dotColor = if (batteryReady) diveGreen(LocalIsDark.current)
                else diveAmber(LocalIsDark.current),
                label = if (batteryReady) "Battery — LETSDIVE can keep working"
                else "Battery — Android may pause LETSDIVE",
                detail = if (batteryReady) null
                else "Set battery use to unrestricted for long jobs.",
            )
        }

        SectionTitle("Test targets (automation acts on these)")
        Text(
            "Counter: $counter",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { contentDescription = "Counter: $counter" },
        )
        Button(
            onClick = { counter += 1 },
            modifier = Modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm),
        ) { Text("Increment counter") }
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("Practice box") },
            modifier = Modifier.fillMaxWidth()
                .semantics { contentDescription = "Self-test input field" },
            singleLine = true,
        )
        Spacer(Modifier.height(DiveSpacing.sm))
        Text(
            "Demo status: $demoStatus",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics {
                contentDescription = "Demo status: $demoStatus"
            },
        )
        OutlinedButton(
            onClick = { demoStatus = "Sent" },
            modifier = Modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm),
        ) { Text("Mark as sent (demo)") }
        OutlinedButton(
            onClick = { counter = 0; input = ""; demoStatus = "Not sent" },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Reset targets manually") }

        SectionTitle("Run")
        Button(
            onClick = { runWorkflow() },
            enabled = !running,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (running) "Checking…" else "Run the check") }
        statusLine?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = DiveSpacing.md),
            )
        }
        reports.forEachIndexed { index, report ->
            StateRow(
                dotColor = when (report.outcome) {
                    ActionOutcome.COMPLETED -> diveGreen(LocalIsDark.current)
                    ActionOutcome.UNCERTAIN,
                    ActionOutcome.INSPECT_FIRST -> diveAmber(LocalIsDark.current)
                    else -> diveRed(LocalIsDark.current)
                },
                label = "Step ${index + 1}: ${report.outcome.name} (${report.risk.name} risk)",
                detail = "${report.detail}\nVerification: ${report.verification}",
            )
        }
        Text(
            "Everything I try is in Settings → Advanced → What I did " +
                "and survives restart. Password fields are never read or acted on.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = DiveSpacing.md),
        )
        Spacer(Modifier.height(DiveSpacing.xl))
    }

    pendingConfirmation?.let { (request, answer) ->
        AlertDialog(
            onDismissRequest = {
                pendingConfirmation = null
                answer(false)
            },
            title = { Text("Confirm medium-risk action?") },
            text = {
                Text(
                    "LETSDIVE wants to: ${request.intendedResult}. " +
                        "Medium-risk actions ask at the point of action by default. " +
                        "Declining stops this step; nothing is executed.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingConfirmation = null
                    answer(true)
                }) { Text("Approve this step") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingConfirmation = null
                    answer(false)
                }) { Text("Decline") }
            },
        )
    }
    }
}
