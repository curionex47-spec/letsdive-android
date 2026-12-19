package app.letsdive.ui.providers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.letsdive.core.provider.ChatResult
import app.letsdive.core.provider.ProviderRegistry
import app.letsdive.core.provider.QuotaMath
import app.letsdive.core.zerospend.PricingState
import app.letsdive.data.AppSettings
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.ProviderRepository
import app.letsdive.data.SecureKeyStore
import app.letsdive.data.SettingsRepository
import app.letsdive.provider.ProviderService
import app.letsdive.ui.designsystem.DiveColors
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.SectionTitle
import app.letsdive.ui.designsystem.StateRow
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

/**
 * Provider Center (spec §2.9I, Phase 5). Truthful state only: pricing state
 * from the verified registry, quota from the local ledger labelled as a
 * local estimate (never a fake percentage), health from real checks.
 * The API key is entered here only, masked, stored Keystore-encrypted,
 * and never displayed again.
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
    var keyInput by remember { mutableStateOf("") }
    var confirmDeleteKey by remember { mutableStateOf(false) }
    var testRunning by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var promptInput by remember { mutableStateOf("") }
    var chatResult by remember { mutableStateOf<String?>(null) }

    val healthRows by providerRepository.observeHealth()
        .collectAsState(initial = emptyList())
    val now = remember { System.currentTimeMillis() }
    val todayRows by providerRepository
        .observeToday(settings.selectedProviderId, now)
        .collectAsState(initial = emptyList())

    val selectedProvider = ProviderRegistry.provider(settings.selectedProviderId)
    val hasKey = remember(keyVersion, settings.selectedProviderId) {
        keyStore.hasKey(settings.selectedProviderId)
    }
    val keyHint = remember(keyVersion, settings.selectedProviderId) {
        keyStore.hint(settings.selectedProviderId)
    }
    val requestsToday = todayRows.count { it.outcome != "BLOCKED_LOCALLY" }
    val tokensToday = todayRows.sumOf { it.inputTokens + it.outputTokens }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = DiveSpacing.screenMargin, vertical = DiveSpacing.lg),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Provider Center", style = MaterialTheme.typography.headlineSmall)
        }
        StateRow(
            if (settings.zeroSpendEnabled) DiveColors.Green else DiveColors.Amber,
            if (settings.zeroSpendEnabled) {
                "Zero-Spend ON — paid and unknown-price routes are blocked"
            } else {
                "Zero-Spend OFF — unknown-price routes stay blocked"
            },
            detail = "Free quota exhausted means work pauses. There is no paid " +
                "fallback, auto-top-up or silent upgrade anywhere in LETSDIVE.",
        )

        SectionTitle("Providers (verified ${ProviderRegistry.VERIFIED_DATE})")
        ProviderRegistry.ALL.forEach { provider ->
            val health = healthRows.firstOrNull { it.providerId == provider.providerId }
            StateRow(
                when {
                    provider.models.any { it.pricingState == PricingState.VERIFIED_FREE } ->
                        DiveColors.Green
                    else -> DiveColors.Amber
                },
                provider.displayName,
                detail = buildString {
                    append(provider.models.joinToString { m ->
                        "${m.modelId} · ${m.pricingState}" +
                            (m.publishedFreeRpd?.let { " · published free $it req/day" }
                                ?: " · free quota not reliably published")
                    })
                    append("\nCapabilities: ")
                    append(provider.models.flatMap { it.capabilities }.toSet()
                        .joinToString { it.name.lowercase() })
                    append("\nPrivacy: ${provider.privacySummary}")
                    append("\nCard for free route: ")
                    append(when (provider.cardRequiredForFree) {
                        false -> "not required (official source)"
                        true -> "required"
                        null -> "not verified"
                    })
                    append("\nAdapter in this build: ")
                    append(if (provider.adapterImplemented) "yes" else "not yet")
                    append("\nLast check: ")
                    append(health?.lastCheckMillis?.let {
                        DateFormat.getDateTimeInstance().format(Date(it)) +
                            (health.lastLatencyMs?.let { ms -> " · ${ms} ms" } ?: "") +
                            (health.lastErrorKind?.let { e -> " · last error $e" } ?: "")
                    } ?: "never — no live call has been made")
                    if (health != null && health.cooldownUntilMillis > now) {
                        append("\nCooling down after a rate limit until ")
                        append(DateFormat.getTimeInstance()
                            .format(Date(health.cooldownUntilMillis)))
                    }
                },
            )
            provider.models.forEach { model ->
                val selectable = model.pricingState == PricingState.VERIFIED_FREE &&
                    provider.adapterImplemented
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .selectable(
                            selected = settings.selectedProviderId == provider.providerId &&
                                settings.selectedModelId == model.modelId,
                            enabled = selectable,
                            onClick = {
                                scope.launch {
                                    settingsRepository.setSelectedRoute(
                                        provider.providerId, model.modelId,
                                    )
                                }
                            },
                            role = Role.RadioButton,
                        )
                        .padding(vertical = DiveSpacing.xs)
                        .semantics {
                            contentDescription = "Select ${provider.displayName} " +
                                "${model.modelId}" +
                                if (selectable) "" else ", disabled: not verified free"
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = settings.selectedProviderId == provider.providerId &&
                            settings.selectedModelId == model.modelId,
                        onClick = null,
                        enabled = selectable,
                    )
                    Text(
                        model.displayName + if (selectable) "" else
                            " — disabled until free quota is verified",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (selectable) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(start = DiveSpacing.md),
                    )
                }
            }
        }

        SectionTitle("Your free API key (${selectedProvider?.displayName ?: "—"})")
        StateRow(
            if (hasKey) DiveColors.Green else DiveColors.Amber,
            if (hasKey) "Key saved on this device ${keyHint ?: ""}" else "No key saved",
            detail = "Get a free key from the provider's official console " +
                "(${selectedProvider?.consoleUrl ?: ""}), then paste it here only. " +
                "Never paste it into chat. It is encrypted with an Android " +
                "Keystore key, excluded from backup, never logged, and sent " +
                "only to ${selectedProvider?.apiHost ?: "the provider"} over HTTPS.",
        )
        OutlinedTextField(
            value = keyInput,
            onValueChange = { keyInput = it },
            label = { Text("API key (masked)") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
                .semantics { contentDescription = "API key input, masked" },
        )
        Row(modifier = Modifier.padding(top = DiveSpacing.sm)) {
            Button(
                onClick = {
                    if (keyInput.isNotBlank()) {
                        keyStore.saveKey(settings.selectedProviderId, keyInput)
                        keyInput = ""
                        keyVersion++
                        testResult = "Key saved (encrypted). Run the connection test."
                    }
                },
                enabled = keyInput.isNotBlank(),
            ) { Text("Save key") }
            if (hasKey) {
                OutlinedButton(
                    onClick = { confirmDeleteKey = true },
                    modifier = Modifier.padding(start = DiveSpacing.md),
                ) { Text("Delete key") }
            }
        }

        SectionTitle("Local quota (estimate)")
        StateRow(
            DiveColors.Teal,
            "$requestsToday requests recorded today (UTC day ${QuotaMath.epochDay(now)})",
            detail = "Local ledger estimate — the provider's own counter may " +
                "differ. Tokens recorded today: $tokensToday (provider-reported " +
                "when available, otherwise estimated). Local daily cap: " +
                "${settings.providerDailyCap}, reserve: " +
                "${settings.providerReserveRequests}. Published free cap for " +
                "the selected model: " +
                (selectedProvider?.models?.firstOrNull()
                    ?.publishedFreeRpd?.let { "$it requests/day" } ?: "not published") +
                ".",
        )
        Text(
            "Local daily cap: ${settings.providerDailyCap} requests",
            style = MaterialTheme.typography.bodyMedium,
        )
        var dailyCap by remember(settings.providerDailyCap) {
            mutableStateOf(settings.providerDailyCap.toFloat())
        }
        Slider(
            value = dailyCap,
            onValueChange = { dailyCap = it },
            onValueChangeFinished = {
                scope.launch { settingsRepository.setProviderDailyCap(dailyCap.toInt()) }
            },
            valueRange = 1f..50f,
            steps = 48,
            modifier = Modifier.semantics {
                contentDescription = "Local daily request cap slider"
            },
        )
        Text(
            "Reserve for essential work: ${settings.providerReserveRequests} requests",
            style = MaterialTheme.typography.bodyMedium,
        )
        var reserve by remember(settings.providerReserveRequests) {
            mutableStateOf(settings.providerReserveRequests.toFloat())
        }
        Slider(
            value = reserve,
            onValueChange = { reserve = it },
            onValueChangeFinished = {
                scope.launch { settingsRepository.setProviderReserve(reserve.toInt()) }
            },
            valueRange = 0f..20f,
            steps = 19,
            modifier = Modifier.semantics {
                contentDescription = "Reserve requests slider"
            },
        )

        SectionTitle("Connection test & one-shot prompt")
        Text(
            "The test sends one tiny real request through the full Zero-Spend " +
                "pipeline. Without a key or network it fails honestly and " +
                "records why. Prompt text is sent to the provider; do not " +
                "include passwords, OTPs or sensitive personal data.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {
                testRunning = true
                testResult = null
                scope.launch {
                    val result = service.connectionTest(settings)
                    testRunning = false
                    testResult = describe(result)
                }
            },
            enabled = !testRunning,
            modifier = Modifier.fillMaxWidth().padding(top = DiveSpacing.sm),
        ) { Text(if (testRunning) "Testing…" else "Run connection test") }
        testResult?.let {
            StateRow(DiveColors.Teal, "Connection test result", detail = it)
        }

        OutlinedTextField(
            value = promptInput,
            onValueChange = { promptInput = it },
            label = { Text("One-shot prompt (non-sensitive)") },
            modifier = Modifier.fillMaxWidth().padding(top = DiveSpacing.md),
        )
        Button(
            onClick = {
                val prompt = promptInput.trim()
                if (prompt.isNotEmpty()) {
                    chatResult = "Sending…"
                    scope.launch {
                        chatResult = describe(service.chat(settings, prompt))
                    }
                }
            },
            enabled = promptInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth().padding(top = DiveSpacing.sm),
        ) { Text("Send via verified-free route") }
        chatResult?.let {
            StateRow(DiveColors.Teal, "Response", detail = it)
        }
        Spacer(Modifier.height(DiveSpacing.xl))
    }

    if (confirmDeleteKey) {
        AlertDialog(
            onDismissRequest = { confirmDeleteKey = false },
            title = { Text("Delete saved API key?") },
            text = {
                Text(
                    "The encrypted key on this device will be removed. To fully " +
                        "revoke access, also delete the key in the provider's " +
                        "official console.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    keyStore.deleteKey(settings.selectedProviderId)
                    confirmDeleteKey = false
                    keyVersion++
                    testResult = "Key deleted from this device."
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteKey = false }) { Text("Keep key") }
            },
        )
    }
}

private fun describe(result: ChatResult): String = when (result) {
    is ChatResult.Success -> {
        val r = result.response
        "Success in ${r.latencyMs} ms" +
            (r.actualModelId?.let { " · model $it" } ?: "") +
            (r.usage.totalTokens?.let {
                " · $it tokens" + if (r.usage.fromProvider) " (provider-reported)"
                else " (local estimate)"
            } ?: "") +
            "\n\n${r.text}"
    }
    is ChatResult.Failure -> "Failed (${result.failure.kind}): ${result.failure.message}"
}
