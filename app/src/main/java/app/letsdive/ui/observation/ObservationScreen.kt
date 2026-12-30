package app.letsdive.ui.observation

import android.app.Activity
import android.media.projection.MediaProjectionManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.letsdive.accessibility.AccessibilityBridge
import app.letsdive.capture.ScreenCaptureController
import app.letsdive.capture.ScreenCaptureService
import app.letsdive.core.automation.Selector
import app.letsdive.core.automation.SelectorMatcher
import app.letsdive.core.observation.MetricNames
import app.letsdive.core.observation.ObservationUncertainty
import app.letsdive.core.observation.ScreenPattern
import app.letsdive.core.observation.ScreenSignature
import app.letsdive.core.observation.UnavailableOcr
import app.letsdive.core.observation.VisionFallbackPolicy
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.ObservationRepository
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.GlassSectionTitle as SectionTitle
import app.letsdive.ui.designsystem.GradientButton
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.StateRow
import app.letsdive.ui.designsystem.diveAmber
import app.letsdive.ui.designsystem.diveGreen
import kotlinx.coroutines.launch

/**
 * Phase 4 screen observation + diagnostics (§4.4, §5, §14.3).
 * Education comes before Android's consent dialog, every session.
 * Metrics shown are real local measurements only; empty means none yet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ObservationScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember {
        ObservationRepository(LetsdiveDatabase.get(context).observationDao())
    }
    val state by ScreenCaptureController.state.collectAsState()
    val reason by ScreenCaptureController.reason.collectAsState()
    val frame by ScreenCaptureController.latestFrame.collectAsState()
    val frameInfo by ScreenCaptureController.frameInfo.collectAsState()
    val dropped by ScreenCaptureController.droppedFrames.collectAsState()
    val savedPath by ScreenCaptureController.savedFramePath.collectAsState()
    val snapshot by AccessibilityBridge.latestSnapshot.collectAsState()
    val patterns by repository.observePatterns().collectAsState(initial = emptyList())

    var showEducation by remember { mutableStateOf(false) }
    var samplingEnabled by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var observationNote by remember { mutableStateOf<String?>(null) }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ScreenCaptureService.start(context, result.resultCode, data)
            message = "Consent granted. Session starting — capture is visible in the notification."
        } else {
            ScreenCaptureController.machine.consentDenied()
            ScreenCaptureController.publishState()
            message = "Consent declined. Nothing was captured."
        }
    }

    // Package/window change invalidates cached patterns (§5.3).
    LaunchedEffect(snapshot?.packageName, snapshot?.windowTitle) {
        repository.onContextChanged(snapshot?.packageName, snapshot?.windowTitle)
    }

    val decision = remember(snapshot) {
        val selector = snapshot?.nodes?.firstOrNull {
            it.visible && it.enabled && (it.clickable || it.editable) &&
                (!it.viewId.isNullOrBlank() || !it.contentDescription.isNullOrBlank())
        }?.let { Selector(viewId = it.viewId, contentDescription = it.contentDescription) }
        val resolved = if (snapshot != null && selector != null) {
            SelectorMatcher.resolve(snapshot!!, selector, System.currentTimeMillis())
        } else null
        VisionFallbackPolicy.decide(snapshot, resolved)
    }

    Column(modifier.fillMaxSize()) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        app.letsdive.ui.designsystem.BackChip(label = "Back", onBack = onBack)
        Text(
            "Screen watching",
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
            "I read screen labels first. Screen sharing happens only " +
                "inside a session you allow in Android's dialog. When " +
                "a screen has no readable controls (like video), one " +
                "picture may go to your vision AI to find what to " +
                "tap — never on password screens, never saved.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionTitle("Session")
        StateRow(
            if (ScreenCaptureController.machine.isActive) {
                diveGreen(LocalIsDark.current)
            } else {
                diveAmber(LocalIsDark.current)
            },
            "Capture state: $state",
            detail = reason,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
        ) {
            if (!ScreenCaptureController.machine.isActive) {
                GradientButton("Start capture session", onClick = {
                    val t0 = SystemClock.elapsedRealtime()
                    showEducation = true
                    scope.launch {
                        repository.record(
                            MetricNames.TIME_TO_FIRST_LOCAL_FEEDBACK,
                            SystemClock.elapsedRealtime() - t0,
                        )
                    }
                })
            } else {
                GradientButton(
                    "Stop session",
                    onClick = { ScreenCaptureController.stop(context) },
                )
                GlassButton("Capture one frame", onClick = {
                    ScreenCaptureController.requestOneFrame(context)
                })
            }
        }
        message?.let {
            Spacer(Modifier.height(DiveSpacing.sm))
            Text(it, style = MaterialTheme.typography.bodySmall)
        }

        SectionTitle("Adaptive sampling")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Live sampling", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Off by default; idle rate is zero. When on, rate adapts to uncertainty " +
                        "and is halved when accessibility semantics are sufficient. " +
                        "Current target: ${ScreenCaptureController.sampling.targetFps} fps. " +
                        "Dropped (idle/over-rate) frames: $dropped.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = samplingEnabled,
                onCheckedChange = { enabled ->
                    samplingEnabled = enabled
                    ScreenCaptureController.setSampling(
                        context, enabled,
                        uncertainty = if (decision.route.name == "VISION_FALLBACK") {
                            ObservationUncertainty.UNCERTAIN
                        } else ObservationUncertainty.CHANGING,
                        semanticSufficient = decision.route.name == "SEMANTIC",
                    )
                },
                modifier = Modifier.semantics { contentDescription = "Live sampling" },
            )
        }
        StateRow(
            MaterialTheme.colorScheme.primary,
            "Observation route: ${decision.route}",
            detail = decision.reason,
        )

        SectionTitle("Latest frame (memory only)")
        val currentFrame = frame
        if (currentFrame == null) {
            Text(
                "No frame captured in this session. Frames are downscaled, held in a bounded " +
                    "in-memory queue, and discarded when the session stops.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Image(
                bitmap = currentFrame.asImageBitmap(),
                contentDescription = "Latest captured frame preview",
                modifier = Modifier.fillMaxWidth().height(DiveSpacing.xl * 6)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            frameInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
            ) {
                GlassButton("Save this frame", onClick = {
                    val (ok, why) = ScreenCaptureController.saveLatestFrame(context, snapshot)
                    message = why
                    if (!ok) message = "Refused: $why"
                })
                if (savedPath != null) {
                    GlassButton("Delete saved frame", onClick = {
                        message = ScreenCaptureController.deleteSavedFrame().second
                    })
                }
            }
            Text(
                "Saving is refused automatically when a password field is on screen.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionTitle("Semantic observation")
        GlassButton("Measure semantic observation", onClick = {
            val t0 = SystemClock.elapsedRealtime()
            val fresh = AccessibilityBridge.snapshotNow()
            val elapsed = SystemClock.elapsedRealtime() - t0
            scope.launch { repository.record(MetricNames.OBSERVATION_LATENCY, elapsed) }
            observationNote = if (fresh == null) {
                "Accessibility service not connected; semantic observation unavailable (honest BLOCKED)."
            } else {
                "Snapshot of ${fresh.packageName ?: "unknown package"}: ${fresh.nodes.size} nodes, " +
                    "capability ${fresh.capability}, measured in $elapsed ms."
            }
        })
        observationNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        SectionTitle("Validated screen patterns")
        Text(
            "Cached patterns: ${patterns.size}. A pattern is reused only while package, " +
                "window and signature still match; context changes invalidate the rest.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GlassButton(
            "Cache current screen pattern",
            enabled = snapshot?.packageName != null,
            onClick = {
                val snap = snapshot ?: return@GlassButton
                val node = snap.nodes.firstOrNull {
                    it.visible && it.enabled && !it.password &&
                        (!it.viewId.isNullOrBlank() || !it.contentDescription.isNullOrBlank())
                }
                if (node == null || snap.packageName == null) {
                    message = "No labelled control to validate as a pattern on this screen."
                    return@GlassButton
                }
                val selectorKey = node.viewId ?: "desc:${node.contentDescription}"
                val signature = ScreenSignature.of(
                    snap.packageName, snap.windowTitle,
                    snap.nodes.mapNotNull { it.viewId ?: it.contentDescription },
                )
                scope.launch {
                    repository.savePattern(
                        ScreenPattern(
                            signature, snap.packageName, snap.windowTitle, selectorKey,
                            node.bounds.left, node.bounds.top, node.bounds.right, node.bounds.bottom,
                            System.currentTimeMillis(),
                        ),
                    )
                }
                message = "Validated pattern cached for ${snap.packageName} ($selectorKey)."
            },
        )

        SectionTitle("Diagnostics (real measurements only)")
        MetricNames.ALL.forEach { metric ->
            val aggregate by repository.observeAggregate(metric).collectAsState(initial = null)
            val agg = aggregate
            StateRow(
                if (agg == null) diveAmber(LocalIsDark.current)
                else diveGreen(LocalIsDark.current),
                metric,
                detail = if (agg == null) {
                    "No measurements yet — nothing invented."
                } else {
                    "n=${agg.count}, last ${agg.lastMs} ms, mean ${"%.1f".format(agg.meanMs)} ms, " +
                        "P50 ${agg.p50Ms} ms, P95 ${agg.p95Ms} ms, min ${agg.minMs}, max ${agg.maxMs}."
                },
            )
        }
        GlassButton(
            "Clear diagnostics",
            onClick = { scope.launch { repository.clearMetrics() } },
        )
        StateRow(
            diveAmber(LocalIsDark.current), "On-device OCR",
            detail = UnavailableOcr.unavailableReason ?: "Unavailable.",
        )
        Spacer(Modifier.height(DiveSpacing.xl))
    }

    if (showEducation) {
        AlertDialog(
            onDismissRequest = { showEducation = false },
            title = { Text("Before Android asks") },
            text = {
                Text(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    text = "Android will ask whether LETSDIVE may capture the screen. " +
                        "You choose what to share in that system dialog.\n\n" +
                        "• Captured: downscaled frames of the shared screen/app, only while the session runs.\n" +
                        "• Where frames go: kept in this device's memory. A frame is sent to your chosen vision AI provider, with your own API key, only when the screen cannot be read from its labels. Password screens are refused.\n" +
                        "• Saved only if you tap \"Save this frame\" (app-private storage, deletable; refused if a password field is present).\n" +
                        "• Visible: an ongoing notification with Stop, plus Android's own capture indicators.\n" +
                        "• Ending: Stop here or in the notification. Android may also end it; then new consent is required. Consent is per session.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showEducation = false
                    if (ScreenCaptureController.machine.requestConsent()) {
                        ScreenCaptureController.publishState()
                        val manager = context.getSystemService(MediaProjectionManager::class.java)
                        consentLauncher.launch(manager.createScreenCaptureIntent())
                    }
                }) { Text("Continue to Android consent") }
            },
            dismissButton = {
                TextButton(onClick = { showEducation = false }) { Text("Not now") }
            },
        )
    }
    }
}
