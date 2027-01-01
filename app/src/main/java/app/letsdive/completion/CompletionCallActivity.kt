package app.letsdive.completion

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.letsdive.agent.AgentRunner
import app.letsdive.core.call.CallState
import app.letsdive.core.call.CompletionCallMachine
import app.letsdive.core.call.CompletionSummary
import app.letsdive.ui.designsystem.BrandMark
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GradientButton
import app.letsdive.ui.designsystem.LetsdiveTheme
import app.letsdive.voice.VoiceController
import app.letsdive.voice.VoiceSpeaker
import kotlinx.coroutines.launch

/**
 * Full-screen incoming-call style screen for a finished task.
 * Answer -> human conversation about what LETSDIVE did/didn't do,
 * grounded in the real task record: spoken greeting + replies via
 * Deepgram when connected, on-device voice fallback, barge-in by
 * speaking (listening stops speech), typing always works.
 * Decline / Snooze 5 min. Shown over the lock screen only when
 * Android's full-screen-intent permission allows it; otherwise
 * this opens from the banner tap.
 */
class CompletionCallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        val summary = CompletionCallNotifier.loadPending(this)
        setContent {
            LetsdiveTheme {
                if (summary == null) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            "No finished task to talk about.",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Spacer(Modifier.height(16.dp))
                        GradientButton(
                            text = "Close",
                            onClick = { finish() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    CallScreen(summary) { finish() }
                }
            }
        }
    }
}

@Composable
private fun CallScreen(summary: CompletionSummary, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(CallState.RINGING) }
    val transcript = remember { mutableStateListOf<Pair<String, String>>() }
    var typed by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val voice = remember { VoiceController(context.applicationContext) }

    fun ask(question: String) {
        val clean = question.trim()
        if (clean.isEmpty()) return
        transcript += "user" to clean
        scope.launch {
            val reply = AgentRunner.completionChat(
                context.applicationContext, summary,
                transcript.toList(), clean,
            )
            transcript += "assistant" to reply
            VoiceSpeaker.speakAlways(context.applicationContext, reply)
        }
    }

    fun startListening() {
        val problem = voice.startContinuous(
            onLiveText = { live ->
                // Barge-in: owner speaking stops LETSDIVE speaking.
                if (live.isNotBlank()) VoiceSpeaker.stop()
                note = live.ifBlank { "Listening… speak now" }
            },
            onCommand = { command ->
                VoiceSpeaker.stop()
                ask(command)
            },
            onProblem = { note = it },
            onStateChange = { listening = it },
        )
        if (problem != null) note = problem
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startListening()
        else note = "Microphone is off. Typing works fully."
    }

    DisposableEffect(Unit) {
        onDispose {
            voice.stopContinuous()
            VoiceSpeaker.stop()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandMark(Modifier.size(72.dp), routeColor = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(
            "LETSDIVE",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            when (state) {
                CallState.ANSWERED -> "On call — ask me about this task"
                else -> summary.headline
            },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text(
                summary.task,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (summary.summary.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    summary.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("What I did", fontWeight = FontWeight.SemiBold)
            summary.didLines().take(6).forEach {
                Text("• $it", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(8.dp))
            Text("What I didn't / left", fontWeight = FontWeight.SemiBold)
            summary.didNotLines().take(6).forEach {
                Text("• $it", style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(24.dp))

        if (state != CallState.ANSWERED) {
            GradientButton(
                text = "Answer — talk about this task",
                onClick = {
                    state = CompletionCallMachine.onAnswer(state)
                    CompletionCallNotifier.cancel(context)
                    val greeting = summary.spokenGreeting()
                    transcript += "assistant" to greeting
                    // Answering is consent to talk: speak even in
                    // Quiet mode. Deepgram first, phone fallback.
                    VoiceSpeaker.speakAlways(
                        context.applicationContext, greeting,
                    )
                    if (voice.hasMicPermission) startListening()
                    else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                modifier = Modifier.fillMaxWidth()
                    .semantics { contentDescription = "Answer call" },
            )
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassButton(
                    text = "Decline",
                    onClick = {
                        state = CompletionCallMachine.onDecline(state)
                        CompletionCallNotifier.cancel(context)
                        CompletionCallNotifier.clearPending(context)
                        onClose()
                    },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = "Snooze 5 min",
                    onClick = {
                        state = CompletionCallMachine.onSnooze(state)
                        CompletionCallNotifier.snooze(context)
                        onClose()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                "Answer to talk about what I did and didn't do. " +
                    "Nothing is recorded; typing works too.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
        } else {
            transcript.forEach { (role, line) ->
                GlassCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(
                        if (role == "user") "You" else "LETSDIVE",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(line, style = MaterialTheme.typography.bodyLarge)
                }
            }
            note?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it },
                modifier = Modifier.fillMaxWidth()
                    .semantics { contentDescription = "Type your question" },
                placeholder = { Text("Ask: what did you do? What failed?") },
                minLines = 1,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassButton(
                    text = if (listening) "● Listening — tap to stop"
                    else "Talk",
                    onClick = {
                        if (listening) voice.stopContinuous()
                        else if (voice.hasMicPermission) startListening()
                        else micLauncher.launch(
                            Manifest.permission.RECORD_AUDIO,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
                GradientButton(
                    text = "Ask",
                    onClick = {
                        val q = typed
                        typed = ""
                        ask(q)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            GlassButton(
                text = "End call",
                onClick = {
                    state = CompletionCallMachine.onEnd(state)
                    voice.stopContinuous()
                    VoiceSpeaker.stop()
                    CompletionCallNotifier.clearPending(context)
                    onClose()
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
