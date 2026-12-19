package app.letsdive.ui.providers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.letsdive.core.provider.ChatResult
import app.letsdive.core.provider.ProviderProfile
import app.letsdive.core.provider.ProviderRegistry
import app.letsdive.core.ui.KeySaveOutcome
import app.letsdive.core.ui.quotaLine
import app.letsdive.core.zerospend.PricingState
import app.letsdive.data.AppSettings
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.ProviderRepository
import app.letsdive.data.SecureKeyStore
import app.letsdive.data.SettingsRepository
import app.letsdive.provider.ProviderService
import app.letsdive.ui.designsystem.Entrance
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GradientButton
import app.letsdive.ui.designsystem.ScreenTitle
import app.letsdive.ui.designsystem.StatusChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Providers (Phase 10): one minimal glass card per provider — name,
 * model with availability dot, key box, Test -> green Connected, Save.
 * Details and quota controls tucked behind expandables. Key save is
 * bulletproof: IO thread, outcome UI, never crashes (rc1 bug 7).
 */
@Composable
fun ProviderCenterScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsRepository = remember { SettingsRepository(context) }
    val providerRepository = remember {
        ProviderRepository(LetsdiveDatabase.get(context).providerDao())
    }
    val keyStore = remember { SecureKeyStore(context) }
    val service = remember { ProviderService(context) }

    var keyVersion by remember { mutableStateOf(0) }
    val now = remember { System.currentTimeMillis() }
    val todayRows by providerRepository
        .observeToday(settings.selectedProviderId, now)
        .collectAsState(initial = emptyList())
    val requestsToday = todayRows.count { it.outcome != "BLOCKED_LOCALLY" }
    val selectedModel = ProviderRegistry.provider(settings.selectedProviderId)
        ?.models?.firstOrNull { it.modelId == settings.selectedModelId }
    val freePerDay = selectedModel?.publishedFreeRpd

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        TextButton(onClick = onBack) { Text("←  Back") }
        ScreenTitle("Providers", "Your free AI keys. Stored only on this phone.")
        Spacer(Modifier.height(10.dp))
        StatusChip(
            if (settings.zeroSpendEnabled) {
                "Zero-Spend on — never charged"
            } else {
                "Zero-Spend off"
            },
            if (settings.zeroSpendEnabled) Color(0xFF34D399) else Color(0xFFF59E0B),
        )
        Spacer(Modifier.height(18.dp))

        ProviderRegistry.ALL.forEachIndexed { index, provider ->
            Entrance(index) {
                ProviderCard(
                    provider = provider,
                    settings = settings,
                    keyStore = keyStore,
                    keyVersion = keyVersion,
                    onKeyChanged = { keyVersion++ },
                    onSelect = { modelId ->
                        scope.launch {
                            settingsRepository.setSelectedRoute(provider.providerId, modelId)
                        }
                    },
                    onTest = { onResult ->
                        scope.launch {
                            // Test the provider on its card: select its free
                            // model first so the service uses this route.
                            val model = provider.models.firstOrNull {
                                it.pricingState == PricingState.VERIFIED_FREE
                            }
                            if (model != null &&
                                settings.selectedProviderId != provider.providerId
                            ) {
                                settingsRepository.setSelectedRoute(
                                    provider.providerId, model.modelId,
                                )
                            }
                            val fresh = settings.copy(
                                selectedProviderId = provider.providerId,
                                selectedModelId = model?.modelId
                                    ?: settings.selectedModelId,
                            )
                            onResult(service.connectionTest(fresh))
                        }
                    },
                )
            }
            Spacer(Modifier.height(14.dp))
        }

        Entrance(3) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(
                    quotaLine(requestsToday, freePerDay),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = {
                        if (freePerDay != null && freePerDay > 0) {
                            (requestsToday.toFloat() / freePerDay).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(8.dp)
                        .clip(RoundedCornerShape(50)),
                    color = Color(0xFF818CF8),
                    trackColor = Color.White.copy(alpha = 0.12f),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Counted on this phone. Work pauses at the limit — never a bill.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                var showCap by remember { mutableStateOf(false) }
                TextButton(onClick = { showCap = !showCap }) {
                    Text(if (showCap) "Hide daily limit" else "Daily limit: ${settings.providerDailyCap}")
                }
                AnimatedVisibility(showCap) {
                    Column {
                        var dailyCap by remember(settings.providerDailyCap) {
                            mutableStateOf(settings.providerDailyCap.toFloat())
                        }
                        Slider(
                            value = dailyCap,
                            onValueChange = { dailyCap = it },
                            onValueChangeFinished = {
                                scope.launch {
                                    settingsRepository.setProviderDailyCap(dailyCap.toInt())
                                }
                            },
                            valueRange = 1f..50f,
                            steps = 48,
                            modifier = Modifier.semantics {
                                contentDescription = "Daily request limit"
                            },
                        )
                        Text(
                            "Stop after ${dailyCap.toInt()} requests a day, to stay safely free.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(110.dp))
    }
}

@Composable
private fun ProviderCard(
    provider: ProviderProfile,
    settings: AppSettings,
    keyStore: SecureKeyStore,
    keyVersion: Int,
    onKeyChanged: () -> Unit,
    onSelect: (String) -> Unit,
    onTest: ((ChatResult) -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var keyInput by remember(provider.providerId) { mutableStateOf("") }
    var message by remember(provider.providerId) { mutableStateOf<String?>(null) }
    var connected by remember(provider.providerId) { mutableStateOf(false) }
    var testing by remember(provider.providerId) { mutableStateOf(false) }
    var saving by remember(provider.providerId) { mutableStateOf(false) }
    var showDetails by remember(provider.providerId) { mutableStateOf(false) }
    var confirmDelete by remember(provider.providerId) { mutableStateOf(false) }

    val hasKey = remember(keyVersion, provider.providerId) {
        runCatching { keyStore.hasKey(provider.providerId) }.getOrDefault(false)
    }
    val hint = remember(keyVersion, provider.providerId) {
        runCatching { keyStore.hint(provider.providerId) }.getOrNull()
    }
    val isSelected = settings.selectedProviderId == provider.providerId

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                provider.displayName.removeSuffix(" (free routes)"),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (connected || (hasKey && isSelected)) {
                StatusChip("Connected", Color(0xFF34D399))
            } else if (hasKey) {
                StatusChip("Key saved", Color(0xFF818CF8))
            }
        }
        Spacer(Modifier.height(10.dp))

        provider.models.forEach { model ->
            val available = model.pricingState == PricingState.VERIFIED_FREE &&
                provider.adapterImplemented
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(10.dp).clip(CircleShape).background(
                        if (available) Color(0xFF34D399) else Color(0xFFF59E0B),
                    ),
                )
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(
                        model.displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        when {
                            available && model.publishedFreeRpd != null ->
                                "Free · ${model.publishedFreeRpd} requests/day"
                            available -> "Free"
                            else -> "Free quota not verified yet — kept off so you're never charged"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (available && !(isSelected && settings.selectedModelId == model.modelId)) {
                    GlassButton("Use", onClick = { onSelect(model.modelId) })
                } else if (available) {
                    Text(
                        "In use",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFF34D399),
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = keyInput,
            onValueChange = { keyInput = it; message = null },
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = "${provider.displayName} API key, masked"
            },
            placeholder = {
                Text(
                    if (hasKey) "Key saved ${hint ?: ""} — paste to replace"
                    else "Paste API key",
                )
            },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color(0xFF818CF8),
                unfocusedBorderColor = Color.White.copy(alpha = 0.18f),
            ),
        )
        Text(
            "Free key: ${provider.consoleUrl}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GradientButton(
                text = if (saving) "Saving…" else "Save key",
                enabled = keyInput.isNotBlank() && !saving,
                onClick = {
                    saving = true
                    val toSave = keyInput
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) {
                            runCatching { keyStore.saveKey(provider.providerId, toSave) }
                                .getOrElse {
                                    KeySaveOutcome.Failed(
                                        "Couldn't save the key. Try again.",
                                    )
                                }
                        }
                        saving = false
                        when (outcome) {
                            KeySaveOutcome.Saved -> {
                                keyInput = ""
                                connected = false
                                message = "Saved ✓  Now tap Test."
                                onKeyChanged()
                                provider.models.firstOrNull {
                                    it.pricingState == PricingState.VERIFIED_FREE
                                }?.let { onSelect(it.modelId) }
                            }
                            is KeySaveOutcome.Rejected -> message = outcome.message
                            is KeySaveOutcome.Failed -> message = outcome.message
                        }
                    }
                },
            )
            GlassButton(
                text = if (testing) "Testing…" else "Test",
                enabled = hasKey && !testing,
                onClick = {
                    testing = true
                    message = null
                    onTest { result ->
                        testing = false
                        when (result) {
                            is ChatResult.Success -> {
                                connected = true
                                message = "Connected ✓  ${result.response.text.take(80)}"
                            }
                            is ChatResult.Failure -> {
                                connected = false
                                message = "Not connected — ${result.failure.message}"
                            }
                        }
                    }
                },
            )
            Spacer(Modifier.weight(1f))
            if (hasKey) {
                TextButton(onClick = { confirmDelete = true }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        message?.let {
            Spacer(Modifier.height(10.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = if (connected) Color(0xFF34D399)
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        TextButton(onClick = { showDetails = !showDetails }) {
            Text(if (showDetails) "Hide details" else "Details")
        }
        AnimatedVisibility(showDetails) {
            Text(
                provider.privacySummary + "\n\nKey stays encrypted on this phone, " +
                    "never in chat, sent only to ${provider.apiHost}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this key?") },
            text = { Text("Removed from this phone. Revoke it in the provider console too if you want it gone everywhere.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch(Dispatchers.IO) {
                        runCatching { keyStore.deleteKey(provider.providerId) }
                        withContext(Dispatchers.Main) {
                            confirmDelete = false
                            connected = false
                            message = "Key deleted."
                            onKeyChanged()
                        }
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
            },
        )
    }
}
