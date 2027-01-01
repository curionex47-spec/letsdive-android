package app.letsdive.ui.providers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.letsdive.core.provider.ChatResult
import app.letsdive.core.provider.IntegrationStatus
import app.letsdive.core.provider.ProviderCategory
import app.letsdive.core.provider.ProviderHealth
import app.letsdive.core.provider.ProviderProfile
import app.letsdive.core.provider.MasterSequence
import app.letsdive.core.provider.ProviderRegistry
import app.letsdive.core.provider.Verification
import app.letsdive.core.provider.VerificationState
import app.letsdive.core.ui.KeySaveOutcome
import app.letsdive.data.AppSettings
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.ProviderRepository
import app.letsdive.data.SecureKeyStore
import app.letsdive.data.SettingsRepository
import app.letsdive.provider.ProviderRoutingStore
import app.letsdive.provider.ProviderService
import app.letsdive.ui.designsystem.BackChip
import app.letsdive.ui.designsystem.DiveGradient
import app.letsdive.ui.designsystem.Entrance
import app.letsdive.ui.designsystem.ExternalLinkText
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GlassSectionTitle
import app.letsdive.ui.designsystem.GradientButton
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.diveAmber
import app.letsdive.ui.designsystem.diveGreen
import app.letsdive.ui.designsystem.diveGrey
import app.letsdive.ui.designsystem.diveIndigo
import app.letsdive.ui.designsystem.ScreenTitle
import app.letsdive.ui.designsystem.StatusChip
import app.letsdive.ui.designsystem.glassBorder
import app.letsdive.ui.designsystem.glassFill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Status hues resolve per theme at each call site via diveGreen /
// diveAmber / diveIndigo / diveGrey (bright on black, deep on white).

/**
 * Providers: simple words, minimal glass cards. Search + category
 * chips; connected/keyed providers first; everything else tidy and
 * collapsed by category. Saving a key is how the owner says "use
 * this" — details state cost plainly (free / free with limits /
 * trial / paid / not confirmed). Keys stay encrypted on this phone.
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
    val routingStore = remember { ProviderRoutingStore(context) }
    var routingVersion by remember { mutableStateOf(0) }
    val healthRows by providerRepository.observeHealth()
        .collectAsState(initial = emptyList())

    var keyVersion by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf<ProviderTab?>(null) }
    var expanded by remember { mutableStateOf(setOf<ProviderCategory>()) }

    val customStore = remember {
        app.letsdive.provider.CustomProviderStore(context)
    }
    var customVersion by remember { mutableStateOf(0) }
    var confirmRemoveCustom by remember { mutableStateOf<app.letsdive.core.provider.CustomProviderDef?>(null) }
    val customDefs = remember(customVersion) { customStore.all() }
    val keyedIds = remember(keyVersion, customVersion) {
        (ProviderRegistry.ALL.map { it.keyProviderId } +
            customDefs.map { it.providerId }).distinct()
            .filter { runCatching { keyStore.hasKey(it) }.getOrDefault(false) }
            .toSet()
    }
    fun isKeyed(p: ProviderProfile) = p.keyProviderId in keyedIds
    fun isReady(p: ProviderProfile) =
        p.integration == IntegrationStatus.LOCAL_WORKING || isKeyed(p)

    val now = remember { System.currentTimeMillis() }
    val todayRows by providerRepository
        .observeToday(settings.selectedProviderId, now)
        .collectAsState(initial = emptyList())
    val requestsToday = todayRows.count { it.outcome != "BLOCKED_LOCALLY" }

    val filtering = query.isNotBlank() || tab != null
    val visible = ProviderRegistry.ALL.filter { p ->
        (tab?.contains(p) != false) &&
            (query.isBlank() ||
                p.displayName.contains(query, ignoreCase = true) ||
                p.plainNote.contains(query, ignoreCase = true) ||
                p.models.any { it.displayName.contains(query, ignoreCase = true) })
    }

    @Composable
    fun card(provider: ProviderProfile, index: Int) {
        // No entrance animation per card: in a lazy list it would
        // replay on scroll and cost frames (v1.7.0 performance).
        run {
            ProviderCard(
                health = healthRows.firstOrNull {
                    it.providerId == provider.providerId
                },
                provider = provider,
                settings = settings,
                keyStore = keyStore,
                hasKey = isKeyed(provider),
                keyVersion = keyVersion,
                onKeyChanged = { keyVersion++ },
                onSelect = { modelId ->
                    scope.launch {
                        settingsRepository.setSelectedRoute(
                            provider.providerId, modelId,
                        )
                    }
                },
                onKeySaved = {
                    scope.launch { runCatching { service.autoAssignModelTeam() } }
                    // A fresh key clears any earlier auth-failure mark.
                    scope.launch(Dispatchers.IO) {
                        runCatching {
                            // Clear auth mark, keep learned limits.
                            val old = providerRepository
                                .health(provider.providerId)
                            providerRepository.saveHealth(
                                ProviderHealth(
                                    provider.providerId,
                                    learnedRpm = old.learnedRpm,
                                    learnedRpd = old.learnedRpd,
                                    limitResetAtMillis =
                                        old.limitResetAtMillis,
                                    remainingRequests =
                                        old.remainingRequests,
                                ),
                            )
                        }
                    }
                },
                routingStore = routingStore,
                routingVersion = routingVersion,
                onRoutingChanged = { routingVersion++ },
                onTest = { onResult ->
                    scope.launch {
                        val fresh = settings.copy(
                            selectedProviderId = provider.providerId,
                            selectedModelId = provider.defaultModel?.modelId
                                ?: settings.selectedModelId,
                        )
                        onResult(service.connectionTest(fresh))
                    }
                },
                onTestEntered = { enteredKey, onResult ->
                    scope.launch {
                        onResult(
                            service.testWithEnteredKey(
                                provider,
                                provider.defaultModel?.modelId ?: "",
                                enteredKey,
                                adapterOverride = customDefs
                                    .firstOrNull {
                                        it.providerId ==
                                            provider.providerId
                                    }
                                    ?.let {
                                        app.letsdive.provider
                                            .customAdapterFor(it)
                                    },
                            ),
                        )
                    }
                },
            )
        }
        Spacer(Modifier.height(12.dp))
    }

    Column(
        modifier = modifier.fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        // Sticky back button pinned top-left. (A 1.18x graphicsLayer
        // scale here drew over the title below: layout size was
        // unscaled, so the visual chip overlapped following content.)
        Box(
            Modifier.fillMaxWidth().padding(bottom = 4.dp),
        ) {
            BackChip(onBack = onBack)
        }
        // Lazy list (v1.7.0): only visible provider cards compose,
        // so scrolling/search stay smooth with the full catalogue.
        LazyColumn(Modifier.weight(1f)) {
        item(key = "header") {
        ScreenTitle(
            "Providers",
            "Add a key to connect an AI. Keys stay on this phone.",
        )
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = "Search providers"
            },
            placeholder = { Text("Search providers") },
            singleLine = true,
            shape = RoundedCornerShape(50),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    .copy(alpha = 0.55f),
            ),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CategoryChip("All", tab == null) { tab = null }
            ProviderTab.entries.forEach { t ->
                CategoryChip(t.label, tab == t) {
                    tab = if (tab == t) null else t
                }
            }
        }
        Spacer(Modifier.height(6.dp))

        if (!filtering) {
            // Real usage today for the selected AI, from the on-phone
            // ledger. Tokens are provider-reported, or labelled
            // estimated when the provider sent no usage. No cost is
            // shown — LETSDIVE never invents a price.
            GlassCard(Modifier.fillMaxWidth()) {
                Text(
                    "Used today",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                val inTokens = todayRows.sumOf { it.inputTokens }
                val outTokens = todayRows.sumOf { it.outputTokens }
                val estimated = todayRows.any { it.tokensEstimated }
                Text(
                    if (todayRows.isEmpty()) {
                        "Nothing yet today for the selected AI."
                    } else {
                        "$requestsToday requests · " +
                            "${inTokens + outTokens} tokens " +
                            "($inTokens in, $outTokens out)" +
                            if (estimated) " · some estimated" else ""
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            RoutingSummary(
                keyedIds = keyedIds,
                routingStore = routingStore,
                routingVersion = routingVersion,
                healthById = healthRows.associateBy { it.providerId },
                requestsToday = requestsToday,
                selectedProviderId = settings.selectedProviderId,
                hasCloudflareAccount = remember(keyVersion) {
                    runCatching {
                        keyStore.hasKey(
                            ProviderRoutingStore.CLOUDFLARE_ACCOUNT_KEY_ID,
                        )
                    }.getOrDefault(false)
                },
                onOrderChanged = { routingVersion++ },
            )
            Spacer(Modifier.height(6.dp))
            // v1.6 synced model team + Deepgram voice section.
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Your model team", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Main: " + settings.mainModelRoute.ifBlank { settings.selectedProviderId + " · " + settings.selectedModelId } +
                        "\nVision: " + settings.visionModelRoute.ifBlank { "auto — best seeing model" } +
                        "\nVoice: " + settings.voiceModelRoute.ifBlank { if ("deepgram" in keyedIds) "Deepgram" else "on this phone" } +
                        "\nThey work together on one task. If one stops, the next continues from the same step.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val quiet = settings.voiceMode != "VOICE"
                    TextButton(
                        onClick = { scope.launch { settingsRepository.setVoiceReplyMode(false) } },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(
                            if (quiet) "● Quiet" else "Quiet",
                            color = if (quiet) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (quiet) FontWeight.Bold
                            else FontWeight.Normal,
                        )
                    }
                    TextButton(
                        onClick = { scope.launch { settingsRepository.setVoiceReplyMode(true) } },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(
                            if (!quiet) "● Voice" else "Voice",
                            color = if (!quiet) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (!quiet) FontWeight.Bold
                            else FontWeight.Normal,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Deepgram voice", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    if ("deepgram" in keyedIds)
                        "Connected. Fast listening + natural spoken replies in Voice mode. " +
                            "Used so far: ${settings.deepgramSttSeconds / 60} min listening, " +
                            "${settings.deepgramTtsChars} spoken characters. " +
                            "If credit ends, voice falls back to this phone automatically."
                    else
                        "Add your Deepgram key below (Voice section) for fast streaming " +
                            "listening and natural spoken replies. Test first, then Save. " +
                            "Quiet mode spends nothing.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
        }
        }
        if (filtering) {
            if (visible.isEmpty()) {
              item(key = "no-match") {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(
                        "Nothing matches. Try a different search.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
              }
            }
            items(visible, key = { it.providerId }) { provider ->
                card(provider, 0)
            }
        } else {
            val ready = ProviderRegistry.ALL.filter { isReady(it) }
            val rest = ProviderRegistry.ALL.filter { !isReady(it) }
            if (ready.isNotEmpty()) {
                item(key = "connected-title") {
                    GlassSectionTitle("Connected")
                }
                items(ready, key = { "ready-" + it.providerId }) { provider ->
                    card(provider, 0)
                }
            }
            ProviderCategory.entries.forEach { c ->
                val inCategory = rest.filter { it.category == c }
                if (inCategory.isEmpty()) return@forEach
                val isOpen = c in expanded
              item(key = "cat-" + c.name) {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button) {
                            expanded = if (isOpen) expanded - c else expanded + c
                        }
                        .padding(vertical = 14.dp, horizontal = 4.dp)
                        .semantics {
                            contentDescription =
                                "${c.label}, ${inCategory.size} providers"
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        c.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${inCategory.size}  ${if (isOpen) "▾" else "▸"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
              }
                if (isOpen) {
                    items(
                        inCategory,
                        key = { "cat-" + c.name + "-" + it.providerId },
                    ) { provider ->
                        card(provider, 0)
                    }
                }
            }
        }

        // ---- Custom providers (Phase 13) ----
        item(key = "custom-title") {
            GlassSectionTitle("Your providers")
        }
        items(customDefs, key = { "custom-" + it.providerId }) { def ->
            card(def.toProfile(), 0)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Position ${def.chainPosition + 1} in the order · " +
                        def.shape.label +
                        if (def.visionCapable) " · can see screen" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { confirmRemoveCustom = def }) {
                    Text(
                        "Remove",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        item(key = "custom-form") {
        confirmRemoveCustom?.let { def ->
            AlertDialog(
                onDismissRequest = { confirmRemoveCustom = null },
                title = { Text("Remove this provider?") },
                text = {
                    Text(
                        "\"${def.displayName}\" and its saved API key will be " +
                            "deleted from this phone. This cannot be undone.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        customStore.remove(def.providerId)
                        scope.launch(Dispatchers.IO) {
                            runCatching { keyStore.deleteKey(def.providerId) }
                        }
                        customVersion++
                        keyVersion++
                        confirmRemoveCustom = null
                    }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmRemoveCustom = null }) {
                        Text("Cancel")
                    }
                },
            )
        }
        CustomProviderForm(
            existingIds = customDefs.map { it.providerId }.toSet(),
            service = service,
            onSaved = { def, enteredKey ->
                customStore.save(def)
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        keyStore.saveKey(def.providerId, enteredKey)
                    }
                    withContext(Dispatchers.Main) {
                        customVersion++
                        keyVersion++
                    }
                }
            },
        )

        Spacer(Modifier.height(24.dp))
        }
        }
    }
}

enum class ProviderTab(val label: String) {
    AI_REASONING("AI reasoning"),
    VOICE("Voice"),
    MEMORY("Memory"),
    VISION("Vision"),
    OCR("OCR"),
    LOCAL("Local"),
    EXPERIMENTAL("Experimental"),
    ;

    fun contains(p: ProviderProfile): Boolean = when (this) {
        AI_REASONING -> p.category == ProviderCategory.GENERAL_AI
        VOICE -> p.category == ProviderCategory.SPEECH ||
            p.providerId in setOf(
                "android-speech-recognizer", "android-tts", "piper",
                "sherpa-onnx", "vosk", "whisper-cpp", "silero-vad",
                "openwakeword",
            )
        MEMORY -> p.category == ProviderCategory.EMBEDDINGS_SEARCH ||
            p.providerId in setOf("local-embeddings", "sqlite-fts")
        VISION -> p.providerId in setOf(
            "gemini", "google-vision", "ml-kit", "on-device-ocr",
        )
        OCR -> p.category == ProviderCategory.OCR_DOCUMENTS ||
            p.providerId in setOf(
                "ml-kit", "on-device-ocr", "local-document-parsers",
            )
        LOCAL -> p.category == ProviderCategory.LOCAL_OFFLINE
        EXPERIMENTAL -> p.providerId in
            app.letsdive.core.provider.MasterSequence.RESEARCH_ONLY ||
            p.integration ==
            app.letsdive.core.provider.IntegrationStatus.NOT_BUNDLED
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val dark = LocalIsDark.current
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier.clip(shape)
            .background(
                if (selected) DiveGradient.signature
                else androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(glassFill(dark), glassFill(dark)),
                ),
                shape,
            )
            .border(1.dp, glassBorder(dark), shape)
            .clickable(role = Role.Button) { onClick() }
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { contentDescription = "Category $label" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White
            else MaterialTheme.colorScheme.onBackground,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun ProviderCard(
    provider: ProviderProfile,
    health: app.letsdive.data.ProviderHealthEntity? = null,
    settings: AppSettings,
    keyStore: SecureKeyStore,
    hasKey: Boolean,
    keyVersion: Int,
    onKeyChanged: () -> Unit,
    onSelect: (String) -> Unit,
    onKeySaved: () -> Unit,
    routingStore: ProviderRoutingStore,
    routingVersion: Int,
    onRoutingChanged: () -> Unit,
    onTest: ((ChatResult) -> Unit) -> Unit,
    onTestEntered: (String, (ChatResult) -> Unit) -> Unit =
        { _, _ -> },
) {
    val scope = rememberCoroutineScope()
    var keyInput by remember(provider.providerId) { mutableStateOf("") }
    var message by remember(provider.providerId) { mutableStateOf<String?>(null) }
    var connected by remember(provider.providerId) { mutableStateOf(false) }
    var testing by remember(provider.providerId) { mutableStateOf(false) }
    var saving by remember(provider.providerId) { mutableStateOf(false) }
    var showDetails by remember(provider.providerId) { mutableStateOf(false) }
    var confirmDelete by remember(provider.providerId) { mutableStateOf(false) }
    // Phase 13 test-before-save: Save unlocks only after the exact
    // entered key tested green. Editing the key locks it again.
    var testState by remember(provider.providerId) {
        mutableStateOf(
            app.letsdive.core.provider.TestBeforeSaveState(),
        )
    }
    val fingerprint = testState.fingerprint(
        provider.providerId,
        provider.endpoint ?: "",
        "",
        provider.defaultModel?.modelId ?: "",
        keyInput,
    )

    val hint = remember(keyVersion, provider.providerId) {
        runCatching { keyStore.hint(provider.keyProviderId) }.getOrNull()
    }
    val isSelected = settings.selectedProviderId == provider.providerId
    val usable = provider.integration == IntegrationStatus.CHAT_ADAPTER ||
        provider.integration == IntegrationStatus.REST_ADAPTER
    val local = provider.integration == IntegrationStatus.LOCAL_WORKING

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(10.dp).clip(CircleShape).background(
                    when {
                        connected || local || (hasKey && usable) ->
                            diveGreen(LocalIsDark.current)
                        hasKey -> diveIndigo(LocalIsDark.current)
                        usable -> diveAmber(LocalIsDark.current)
                        else -> diveGrey(LocalIsDark.current)
                    },
                ),
            )
            Text(
                provider.displayName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(start = 10.dp, end = 8.dp),
            )
            when {
                connected -> StatusChip("Connected", diveGreen(LocalIsDark.current))
                local -> StatusChip("On this phone", diveGreen(LocalIsDark.current))
                hasKey -> StatusChip("Key saved", diveIndigo(LocalIsDark.current))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            provider.plainNote,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val verification = Verification.of(provider)
        Spacer(Modifier.height(4.dp))
        Text(
            "Cost: " + when (verification) {
                VerificationState.TRIAL -> "free trial credit"
                VerificationState.RESEARCH_ONLY ->
                    "being checked — manual Test only"
                VerificationState.UNVERIFIED_QUOTA ->
                    "free, exact limit not confirmed — Test to enable auto-use"
                VerificationState.VERIFIED_FREE_EXACT -> "free"
                VerificationState.UNKNOWN -> "cost not confirmed yet"
                VerificationState.PAID -> "paid"
                VerificationState.OWNER_CUSTOM ->
                    "added by you — cost depends on your account"
            },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = when (verification) {
                VerificationState.VERIFIED_FREE_EXACT ->
                    diveGreen(LocalIsDark.current)
                VerificationState.TRIAL -> diveAmber(LocalIsDark.current)
                VerificationState.PAID ->
                    MaterialTheme.colorScheme.error
                else -> diveIndigo(LocalIsDark.current)
            },
        )
        app.letsdive.core.provider.WaitResumePolicy.learnedLine(
            health?.learnedRpm, health?.learnedRpd,
        )?.let { line ->
            Spacer(Modifier.height(4.dp))
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (verification == VerificationState.TRIAL && usable) {
            val trialOn = remember(routingVersion, provider.providerId) {
                provider.providerId in routingStore.trialEnabledIds()
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Use this trial automatically",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = trialOn,
                    onCheckedChange = { on ->
                        routingStore.setTrialEnabled(provider.providerId, on)
                        onRoutingChanged()
                    },
                    modifier = Modifier.semantics {
                        contentDescription =
                            "Enable ${provider.displayName} trial"
                    },
                )
            }
            Text(
                "Off by default. Turn on only if your trial balance " +
                    "and expiry are confirmed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (provider.providerId == "cloudflare-workers-ai") {
            var accountInput by remember(provider.providerId) {
                mutableStateOf("")
            }
            val hasAccount = remember(keyVersion) {
                runCatching {
                    keyStore.hasKey(
                        ProviderRoutingStore.CLOUDFLARE_ACCOUNT_KEY_ID,
                    )
                }.getOrDefault(false)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = accountInput,
                onValueChange = { accountInput = it },
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = "Cloudflare account ID"
                },
                placeholder = {
                    Text(
                        if (hasAccount) "Account ID saved — paste to replace"
                        else "Paste Cloudflare account ID",
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        .copy(alpha = 0.55f),
                ),
            )
            Spacer(Modifier.height(8.dp))
            GlassButton(
                text = "Save account ID",
                enabled = accountInput.isNotBlank(),
                onClick = {
                    val toSave = accountInput.trim()
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) {
                            runCatching {
                                keyStore.saveKey(
                                    ProviderRoutingStore
                                        .CLOUDFLARE_ACCOUNT_KEY_ID,
                                    toSave,
                                )
                            }.getOrNull()
                        }
                        if (outcome == KeySaveOutcome.Saved) {
                            accountInput = ""
                            message = "Account ID saved ✓"
                            onKeyChanged()
                        } else {
                            message = "That account ID looks too short."
                        }
                    }
                },
            )
        }
        provider.defaultModel?.let { model ->
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        model.displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        model.freeStatus.plainWords +
                            (model.publishedFreeRpd?.let {
                                " · $it requests/day"
                            } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (provider.isChatUsable) {
                    if (isSelected && settings.selectedModelId == model.modelId) {
                        Text(
                            "In use",
                            style = MaterialTheme.typography.labelLarge,
                            color = diveGreen(LocalIsDark.current),
                        )
                    } else {
                        GlassButton("Use", onClick = { onSelect(model.modelId) })
                    }
                }
            }
        }

        if (!usable) {
            // Phase 13.2: even registry-only/local providers link out.
            ExternalLinkText(
                label = "Get a key",
                url = provider.consoleUrl,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (provider.consoleUrl.isBlank()) {
                ExternalLinkText(
                    label = "Your endpoint",
                    url = provider.endpoint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        if (usable) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = keyInput,
                onValueChange = {
                    keyInput = it
                    message = null
                    connected = false
                    testState = testState.onEdited()
                },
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
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                ),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        .copy(alpha = 0.55f),
                ),
            )
            // Phase 13.2: every provider URL is tappable, opens Chrome.
            ExternalLinkText(
                label = "Get a key",
                url = provider.consoleUrl,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (provider.consoleUrl.isBlank()) {
                // Custom provider: its own endpoint is the link.
                ExternalLinkText(
                    label = "Your endpoint",
                    url = provider.endpoint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            // Test FIRST, Save second (Phase 13). Never save-then-test.
            Text(
                when {
                    provider.isChatUsable && testState.canSave(fingerprint) ->
                        "Connected ✓ — now Save."
                    provider.isChatUsable && keyInput.isNotBlank() ->
                        "Tap Test first. Save unlocks when it connects."
                    provider.isChatUsable && hasKey ->
                        "Key saved. Paste a new key to replace it — " +
                            "Test first, then Save."
                    provider.isChatUsable ->
                        "Paste your key, tap Test, then Save."
                    else ->
                        "This kind has no test here yet — Save stores " +
                            "the key on this phone."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (testState.canSave(fingerprint)) {
                    diveGreen(LocalIsDark.current)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.height(10.dp))
            androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (provider.isChatUsable) {
                    GradientButton(
                        text = if (testing) "Testing…" else "1 · Test",
                        enabled = !testing &&
                            (keyInput.isNotBlank() || hasKey),
                        onClick = {
                            testing = true
                            message = null
                            testState = testState.onTestStarted()
                            val entered = keyInput
                            val testedFingerprint = fingerprint
                            val handle: (ChatResult) -> Unit = { result ->
                                testing = false
                                if (keyInput != entered) {
                                    // Edited while testing: this result
                                    // is for a key no longer in the box.
                                    testState = testState.onEdited()
                                    message = "Key changed — tap Test again."
                                } else when (result) {
                                    is ChatResult.Success -> {
                                        connected = true
                                        testState = testState
                                            .onTestPassed(testedFingerprint)
                                        message = "Connected ✓  " +
                                            result.response.text.take(80)
                                    }
                                    is ChatResult.Failure -> {
                                        connected = false
                                        testState = testState.onTestFailed(
                                            result.failure.message,
                                        )
                                        message = "Not connected — " +
                                            result.failure.message
                                    }
                                }
                            }
                            if (entered.isNotBlank()) {
                                onTestEntered(entered, handle)
                            } else {
                                onTest(handle)
                            }
                        },
                    )
                }
                GradientButton(
                    text = if (saving) "Saving…" else "2 · Save key",
                    enabled = !saving && keyInput.isNotBlank() &&
                        (!provider.isChatUsable ||
                            testState.canSave(fingerprint)),
                    onClick = {
                        saving = true
                        val toSave = keyInput
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) {
                                runCatching {
                                    keyStore.saveKey(provider.keyProviderId, toSave)
                                }.getOrElse {
                                    KeySaveOutcome.Failed(
                                        "Couldn't save the key. Try again.",
                                    )
                                }
                            }
                            saving = false
                            when (outcome) {
                                KeySaveOutcome.Saved -> {
                                    keyInput = ""
                                    message = "Saved ✓ Connected and ready."
                                    onKeyChanged()
                                    onKeySaved()
                                    if (provider.isChatUsable) {
                                        provider.defaultModel?.let {
                                            onSelect(it.modelId)
                                        }
                                    }
                                }
                                is KeySaveOutcome.Rejected ->
                                    message = outcome.message
                                is KeySaveOutcome.Failed ->
                                    message = outcome.message
                            }
                        }
                    },
                )
                if (hasKey) {
                    app.letsdive.ui.designsystem.DangerButton(
                        "Delete",
                        onClick = { confirmDelete = true },
                    )
                }
            }
        } else if (!local) {
            Spacer(Modifier.height(8.dp))
            Text(
                provider.integration.plainWords,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        message?.let {
            Spacer(Modifier.height(10.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = if (connected) diveGreen(LocalIsDark.current)
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        TextButton(
            onClick = { showDetails = !showDetails },
            contentPadding = PaddingValues(horizontal = 0.dp),
        ) {
            Text(if (showDetails) "Hide details" else "Details")
        }
        AnimatedVisibility(
            visible = showDetails,
            enter = androidx.compose.animation.expandVertically(
                animationSpec = app.letsdive.ui.designsystem.DiveMotion
                    .spatial(app.letsdive.ui.designsystem.rememberReducedMotion()),
            ) + androidx.compose.animation.fadeIn(
                app.letsdive.ui.designsystem.DiveMotion.effects(
                    app.letsdive.ui.designsystem.rememberReducedMotion(),
                ),
            ),
            exit = androidx.compose.animation.shrinkVertically(
                animationSpec = app.letsdive.ui.designsystem.DiveMotion
                    .spatial(app.letsdive.ui.designsystem.rememberReducedMotion()),
            ) + androidx.compose.animation.fadeOut(
                app.letsdive.ui.designsystem.DiveMotion.effects(
                    app.letsdive.ui.designsystem.rememberReducedMotion(), 140,
                ),
            ),
        ) {
            Column {
                Text(
                    buildString {
                        append("Cost: ${provider.freeStatus.plainWords}. ")
                        append(provider.defaultModel?.note ?: "")
                        append("\n\n")
                        append(provider.privacySummary)
                        if (provider.apiHost.isNotBlank()) {
                            append(
                                "\n\nYour key stays encrypted on this phone " +
                                    "and is sent only to ${provider.apiHost}.",
                            )
                        }
                        if (provider.lastVerifiedDate.isNotBlank()) {
                            append("\n\nChecked ${provider.lastVerifiedDate}.")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Phase 13.2: docs/pricing/console/endpoint all tappable.
                ExternalLinkText("Docs", provider.docsUrl)
                ExternalLinkText("Pricing", provider.pricingUrl)
                ExternalLinkText("Get a key", provider.consoleUrl)
                if (provider.consoleUrl.isBlank()) {
                    ExternalLinkText("Your endpoint", provider.endpoint)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this key?") },
            text = {
                Text(
                    "Removed from this phone. Revoke it in the provider " +
                        "console too if you want it gone everywhere.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch(Dispatchers.IO) {
                        runCatching { keyStore.deleteKey(provider.keyProviderId) }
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
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Keep")
                }
            },
        )
    }
}

/**
 * Auto-routing summary in simple words: primary, next fallback, the
 * master sequence with health/mode per step, and up/down reorder
 * (persisted; default order preserved until the owner changes it).
 */
@Composable
private fun RoutingSummary(
    keyedIds: Set<String>,
    routingStore: ProviderRoutingStore,
    routingVersion: Int,
    healthById: Map<String, app.letsdive.data.ProviderHealthEntity>,
    requestsToday: Int,
    selectedProviderId: String,
    hasCloudflareAccount: Boolean,
    onOrderChanged: () -> Unit,
) {
    val testPassed = remember(routingVersion) { routingStore.testPassedIds() }
    val trialOn = remember(routingVersion) { routingStore.trialEnabledIds() }
    val manualOrder = remember(routingVersion) { routingStore.manualOrder() }
    val sequenceIds = if (manualOrder.isEmpty()) {
        MasterSequence.AUTO_ORDER
    } else {
        manualOrder + MasterSequence.AUTO_ORDER.filter { it !in manualOrder }
    }
    val providers = sequenceIds.mapNotNull { ProviderRegistry.provider(it) }
    fun ready(p: ProviderProfile): Boolean {
        if (p.keyProviderId !in keyedIds) return false
        if (p.providerId == "cloudflare-workers-ai" &&
            !hasCloudflareAccount
        ) {
            return false
        }
        return app.letsdive.core.provider.Verification.autoEligible(
            p,
            testPassed = p.providerId in testPassed,
            trialEnabled = p.providerId in trialOn,
        )
    }
    val readyList = providers.filter { ready(it) }
    var showOrder by remember { mutableStateOf(false) }

    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "Auto-routing",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                readyList.isEmpty() ->
                    "No AI is ready to auto-run yet. Add a key and tap " +
                        "Test on a provider below."
                readyList.size == 1 ->
                    "Primary: ${readyList[0].displayName} " +
                        "(${readyList[0].defaultModel?.displayName ?: ""}). " +
                        "No fallback ready yet."
                else ->
                    "Primary: ${readyList[0].displayName} " +
                        "(${readyList[0].defaultModel?.displayName ?: ""}). " +
                        "Next fallback: ${readyList[1].displayName}."
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Used today (selected AI): $requestsToday requests counted " +
                "on this phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        TextButton(
            onClick = { showOrder = !showOrder },
            contentPadding = PaddingValues(horizontal = 0.dp),
        ) {
            Text(if (showOrder) "Hide order" else "Show order")
        }
        AnimatedVisibility(
            visible = showOrder,
            enter = androidx.compose.animation.expandVertically(
                animationSpec = app.letsdive.ui.designsystem.DiveMotion
                    .spatial(app.letsdive.ui.designsystem.rememberReducedMotion()),
            ) + androidx.compose.animation.fadeIn(
                app.letsdive.ui.designsystem.DiveMotion.effects(
                    app.letsdive.ui.designsystem.rememberReducedMotion(),
                ),
            ),
            exit = androidx.compose.animation.shrinkVertically(
                animationSpec = app.letsdive.ui.designsystem.DiveMotion
                    .spatial(app.letsdive.ui.designsystem.rememberReducedMotion()),
            ) + androidx.compose.animation.fadeOut(
                app.letsdive.ui.designsystem.DiveMotion.effects(
                    app.letsdive.ui.designsystem.rememberReducedMotion(), 140,
                ),
            ),
        ) {
            Column {
                providers.forEachIndexed { index, p ->
                    val health = healthById[p.providerId]
                    val mode = Verification.of(p).plainWords
                    val status = when {
                        ready(p) -> "ready"
                        p.providerId == "cloudflare-workers-ai" &&
                            p.keyProviderId in keyedIds ->
                            "needs account ID setup"
                        p.keyProviderId !in keyedIds -> "no key yet"
                        Verification.of(p) == VerificationState.TRIAL &&
                            p.providerId !in trialOn -> "trial off"
                        else -> "needs a successful Test"
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(9.dp).clip(CircleShape).background(
                                if (ready(p)) diveGreen(LocalIsDark.current)
                            else diveAmber(LocalIsDark.current),
                            ),
                        )
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(
                                "${index + 1}. ${p.displayName}" +
                                    if (p.providerId == selectedProviderId) {
                                        " · selected"
                                    } else {
                                        ""
                                    },
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "${p.defaultModel?.displayName ?: ""} · " +
                                    "$mode · $status" +
                                    (health?.lastSuccessMillis?.let {
                                        " · last worked " +
                                            java.text.SimpleDateFormat(
                                                "d MMM HH:mm",
                                                java.util.Locale.getDefault(),
                                            ).format(java.util.Date(it))
                                    } ?: "") +
                                    (health?.lastErrorKind?.let {
                                        " · last problem: $it"
                                    } ?: "") +
                                    (app.letsdive.core.provider
                                        .WaitResumePolicy.learnedLine(
                                            health?.learnedRpm,
                                            health?.learnedRpd,
                                        )?.let { "\n$it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                if (index > 0) {
                                    val next = sequenceIds.toMutableList()
                                    val tmp = next[index - 1]
                                    next[index - 1] = next[index]
                                    next[index] = tmp
                                    routingStore.setManualOrder(next)
                                    onOrderChanged()
                                }
                            },
                            enabled = index > 0,
                            modifier = Modifier.semantics {
                                contentDescription =
                                    "Move ${p.displayName} earlier"
                            },
                        ) { Text("↑") }
                        TextButton(
                            onClick = {
                                if (index < sequenceIds.lastIndex) {
                                    val next = sequenceIds.toMutableList()
                                    val tmp = next[index + 1]
                                    next[index + 1] = next[index]
                                    next[index] = tmp
                                    routingStore.setManualOrder(next)
                                    onOrderChanged()
                                }
                            },
                            enabled = index < sequenceIds.lastIndex,
                            modifier = Modifier.semantics {
                                contentDescription =
                                    "Move ${p.displayName} later"
                            },
                        ) { Text("↓") }
                    }
                }
                if (manualOrder.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            routingStore.clearManualOrder()
                            onOrderChanged()
                        },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) { Text("Reset to default order") }
                }
                val cloudMic = remember(routingVersion) {
                    routingStore.cloudMicEnabled()
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Cloud microphone (speech to text online)",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = cloudMic,
                        onCheckedChange = {
                            routingStore.setCloudMicEnabled(it)
                            onOrderChanged()
                        },
                        modifier = Modifier.semantics {
                            contentDescription = "Cloud microphone"
                        },
                    )
                }
                val cloudOcr = remember(routingVersion) {
                    routingStore.cloudOcrEnabled()
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Cloud OCR for private documents",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = cloudOcr,
                        onCheckedChange = {
                            routingStore.setCloudOcrEnabled(it)
                            onOrderChanged()
                        },
                        modifier = Modifier.semantics {
                            contentDescription = "Cloud OCR private documents"
                        },
                    )
                }
                Text(
                    "Both off by default. Replies are always silent text " +
                        "in the bubble below the cursor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "If one AI hits its limit or fails, LETSDIVE quietly " +
                        "tries the next ready one with the same task.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/**
 * Add your own provider (Phase 13): name, base/endpoint URL, shape
 * (OpenAI-compatible or Anthropic-compatible), model ID, API key,
 * position in the fallback order, vision capability. Test FIRST with
 * the entered key; Save unlocks only on green Connected.
 */
@Composable
private fun CustomProviderForm(
    existingIds: Set<String>,
    service: ProviderService,
    onSaved: (
        app.letsdive.core.provider.CustomProviderDef, String,
    ) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var modelId by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    // Null = auto-detect from URL + probe + test (Phase 13 owner
    // add). Picking a kind manually overrides detection.
    var shapeChoice by remember {
        mutableStateOf<app.letsdive.core.provider.CustomApiShape?>(null)
    }
    var detectedShape by remember {
        mutableStateOf<app.letsdive.core.provider.CustomApiShape?>(null)
    }
    val shape = shapeChoice ?: detectedShape
        ?: app.letsdive.core.provider.CustomApiShape
            .OPENAI_COMPATIBLE
    var position by remember { mutableStateOf(0) }
    var vision by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    // Phase 13.1: fetched usable-only model list + selection.
    var fetchState by remember {
        mutableStateOf(app.letsdive.core.provider.ModelFetchState())
    }
    var modelSearch by remember { mutableStateOf("") }
    var testState by remember {
        mutableStateOf(
            app.letsdive.core.provider.TestBeforeSaveState(),
        )
    }
    val providerId = remember(name, existingIds) {
        app.letsdive.core.provider.CustomProviderRules
            .providerIdFor(name.ifBlank { "provider" }, existingIds)
    }
    val fingerprint = testState.fingerprint(
        providerId, baseUrl,
        shape.name,
        modelId, apiKey,
    )
    fun edited() {
        testState = testState.onEdited()
        message = null
    }
    // URL/key/kind edits invalidate the fetched list, the selected
    // model and any green test — re-fetch is required (Phase 13.1),
    // so a model from another endpoint can never be saved.
    fun connectionEdited() {
        testState = testState.onEdited()
        detectedShape = null
        fetchState = fetchState.onConnectionEdited()
        modelSearch = ""
        modelId = ""
        message = null
    }
    fun def() = app.letsdive.core.provider.CustomProviderDef(
        providerId = providerId,
        displayName = name.trim(),
        baseUrl = app.letsdive.core.provider.CustomProviderRules
            .normaliseBaseUrl(baseUrl),
        shape = shape,
        modelId = modelId.trim(),
        chainPosition = position,
        visionCapable = vision,
    )

    GlassCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Add your own provider",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Any base URL + key. I detect the kind, fetch " +
                        "its models, show only usable ones, test " +
                        "first — then you save.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GlassButton(
                if (open) "Close" else "Add",
                onClick = { open = !open },
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = androidx.compose.animation.expandVertically(
                animationSpec = app.letsdive.ui.designsystem.DiveMotion
                    .spatial(app.letsdive.ui.designsystem.rememberReducedMotion()),
            ) + androidx.compose.animation.fadeIn(
                app.letsdive.ui.designsystem.DiveMotion.effects(
                    app.letsdive.ui.designsystem.rememberReducedMotion(),
                ),
            ),
            exit = androidx.compose.animation.shrinkVertically(
                animationSpec = app.letsdive.ui.designsystem.DiveMotion
                    .spatial(app.letsdive.ui.designsystem.rememberReducedMotion()),
            ) + androidx.compose.animation.fadeOut(
                app.letsdive.ui.designsystem.DiveMotion.effects(
                    app.letsdive.ui.designsystem.rememberReducedMotion(), 140,
                ),
            ),
        ) {
            Column {
                Spacer(Modifier.height(12.dp))
                @Composable
                fun field(
                    value: String,
                    onChange: (String) -> Unit,
                    placeholder: String,
                    password: Boolean = false,
                    connection: Boolean = false,
                ) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = {
                            onChange(it)
                            if (connection) connectionEdited()
                            else edited()
                        },
                        modifier = Modifier.fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .semantics {
                                contentDescription = placeholder
                            },
                        placeholder = { Text(placeholder) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        visualTransformation = if (password) {
                            PasswordVisualTransformation()
                        } else {
                            androidx.compose.ui.text.input
                                .VisualTransformation.None
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (password) {
                                KeyboardType.Password
                            } else {
                                KeyboardType.Uri
                            },
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor =
                                MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor =
                                MaterialTheme.colorScheme.outline
                                    .copy(alpha = 0.55f),
                        ),
                    )
                }
                field(name, { name = it }, "Name, like My gateway")
                field(
                    baseUrl, { baseUrl = it },
                    "Base URL, like https://api.example.com/v1",
                    connection = true,
                )
                // Phase 13.2: typed base URL is tappable once valid.
                ExternalLinkText("Open base URL", baseUrl)
                field(
                    apiKey, { apiKey = it }, "API key",
                    password = true, connection = true,
                )
                // Phase 13.1: models are fetched, not typed. Manual
                // entry appears only when fetching failed.
                val fetched = fetchState.result
                when {
                    fetched != null && fetched.usable.isNotEmpty() -> {
                        Text(
                            fetched.summaryLine(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                        if (fetched.usable.size > 8) {
                            OutlinedTextField(
                                value = modelSearch,
                                onValueChange = { modelSearch = it },
                                modifier = Modifier.fillMaxWidth()
                                    .padding(bottom = 8.dp)
                                    .semantics {
                                        contentDescription =
                                            "Search usable models"
                                    },
                                placeholder = {
                                    Text("Search usable models")
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors =
                                    OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor =
                                            MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor =
                                            MaterialTheme.colorScheme.outline
                                                .copy(alpha = 0.55f),
                                    ),
                            )
                        }
                        val shown = fetched.usable.filter {
                            modelSearch.isBlank() ||
                                modelSearch.trim().lowercase() in
                                it.id.lowercase()
                        }.take(50)
                        Column(
                            Modifier.fillMaxWidth()
                                .height(
                                    (shown.size.coerceAtMost(6) * 56)
                                        .dp,
                                )
                                .verticalScroll(rememberScrollState()),
                        ) {
                            shown.forEach { usable ->
                                val selected =
                                    usable.id == modelId.trim()
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable(
                                            role = Role.RadioButton,
                                        ) {
                                            fetchState = fetchState
                                                .onSelect(usable.id)
                                            modelId = usable.id
                                            vision = usable.vision
                                            edited()
                                        }
                                        .padding(
                                            horizontal = 10.dp,
                                            vertical = 8.dp,
                                        )
                                        .semantics {
                                            contentDescription =
                                                "Use model ${usable.id}"
                                        },
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                ) {
                                    Text(
                                        if (selected) "●" else "○",
                                        color = if (selected) {
                                            diveGreen(LocalIsDark.current)
                                        } else {
                                            MaterialTheme.colorScheme
                                                .onSurfaceVariant
                                        },
                                        style = MaterialTheme.typography
                                            .titleMedium,
                                    )
                                    Spacer(Modifier.size(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            usable.id,
                                            style = MaterialTheme
                                                .typography.bodyMedium,
                                            fontWeight = if (selected) {
                                                FontWeight.SemiBold
                                            } else {
                                                FontWeight.Normal
                                            },
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text
                                                .style.TextOverflow.Ellipsis,
                                        )
                                        val badges = usable.badges()
                                        if (badges.isNotEmpty()) {
                                            Text(
                                                badges.joinToString(
                                                    " · ",
                                                ),
                                                style = MaterialTheme
                                                    .typography.bodySmall,
                                                color = MaterialTheme
                                                    .colorScheme
                                                    .onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui
                                                    .text.style
                                                    .TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (usable.id ==
                                        fetched.autoPick?.id
                                    ) {
                                        Text(
                                            "best here",
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color = diveGreen(
                                                LocalIsDark.current,
                                            ),
                                            maxLines = 1,
                                            modifier = Modifier
                                                .padding(start = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    fetchState.manualFallback -> {
                        Text(
                            fetchState.failureReason.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        field(
                            modelId, { modelId = it },
                            "Model ID, exactly as named there",
                        )
                    }
                    else -> {
                        Text(
                            "Then tap Detect & fetch models — I " +
                                "fetch its model list and show only " +
                                "models that can work here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }
                }
                Text(
                    "Kind" + (detectedShape?.let {
                        " — detected: ${it.label}"
                    } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (shapeChoice == null) {
                        GradientButton("Auto-detect", onClick = {
                            shapeChoice = null
                        })
                    } else {
                        GlassButton("Auto-detect", onClick = {
                            shapeChoice = null
                            connectionEdited()
                        })
                    }
                    app.letsdive.core.provider.CustomApiShape.entries
                        .forEach { option ->
                            if (option == shapeChoice) {
                                GradientButton(option.label, onClick = {
                                    shapeChoice = option
                                })
                            } else {
                                GlassButton(option.label, onClick = {
                                    shapeChoice = option
                                    connectionEdited()
                                })
                            }
                        }
                }
                Text(
                    "Auto-detect reads the URL and safely probes " +
                        "the address you entered. Pick a kind " +
                        "yourself only if detection is unsure.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Position in the order",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "1 = tried first when others fail. " +
                                "Now: ${position + 1}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                    GlassButton(
                        "−",
                        onClick = {
                            position = (position - 1).coerceAtLeast(0)
                        },
                        modifier = Modifier.semantics {
                            contentDescription = "Move earlier in the order"
                        },
                    )
                    Spacer(Modifier.size(8.dp))
                    GlassButton(
                        "+",
                        onClick = {
                            position = (position + 1).coerceAtMost(17)
                        },
                        modifier = Modifier.semantics {
                            contentDescription = "Move later in the order"
                        },
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "This model can see images",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Lets it find things to tap on video " +
                                "screens while you share your screen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = vision,
                        onCheckedChange = { vision = it; edited() },
                        modifier = Modifier.semantics {
                            contentDescription = "Model can see images"
                        },
                    )
                }
                message?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (testState.canSave(fingerprint)) {
                            diveGreen(LocalIsDark.current)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Spacer(Modifier.height(14.dp))
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GradientButton(
                        text = if (fetchState.fetching) {
                            "Fetching models…"
                        } else {
                            "1 · Detect & fetch models"
                        },
                        enabled = !fetchState.fetching && !testing,
                        onClick = {
                            val problem =
                                app.letsdive.core.provider
                                    .CustomProviderRules
                                    .fetchValidationProblem(
                                        baseUrl, apiKey,
                                    )
                            if (problem != null) {
                                message = problem
                                return@GradientButton
                            }
                            fetchState = fetchState.onFetchStarted()
                            testState = testState.onEdited()
                            message = null
                            val fetchUrl = baseUrl
                            val fetchKey = apiKey
                            val fetchShape = shapeChoice
                            scope.launch {
                                val result =
                                    service.detectAndFetchModels(
                                        fetchUrl, fetchKey,
                                        manualShape = fetchShape,
                                    )
                                if (baseUrl != fetchUrl ||
                                    apiKey != fetchKey ||
                                    shapeChoice != fetchShape
                                ) {
                                    fetchState = fetchState
                                        .onConnectionEdited()
                                    message = "Details changed — " +
                                        "fetch models again."
                                    return@launch
                                }
                                detectedShape = result.shape
                                fetchState = if (result.models != null) {
                                    fetchState.onFetchSucceeded(
                                        result.models,
                                    )
                                } else {
                                    fetchState.onFetchFailed(
                                        result.failureReason
                                            ?: result.message,
                                    )
                                }
                                val pick = fetchState.selected
                                modelId = pick?.id ?: ""
                                if (pick != null) {
                                    vision = pick.vision
                                }
                                message = result.message
                            }
                        },
                    )
                    GradientButton(
                        text = if (testing) {
                            "Testing…"
                        } else {
                            "2 · Test selected model"
                        },
                        enabled = !testing && !fetchState.fetching &&
                            modelId.isNotBlank(),
                        onClick = {
                            val problem =
                                app.letsdive.core.provider
                                    .CustomProviderRules
                                    .validationProblem(
                                        name, baseUrl, modelId, apiKey,
                                    )
                            if (problem != null) {
                                message = problem
                                return@GradientButton
                            }
                            testing = true
                            message = null
                            testState = testState.onTestStarted()
                            val definition = def()
                            val enteredKey = apiKey.trim()
                            val testedFingerprint = testState.fingerprint(
                                definition.providerId, definition.baseUrl,
                                definition.shape.name, definition.modelId,
                                enteredKey,
                            )
                            scope.launch {
                                val result =
                                    service.testWithEnteredKey(
                                        definition.toProfile(),
                                        definition.modelId,
                                        enteredKey,
                                        adapterOverride =
                                            app.letsdive.provider
                                                .customAdapterFor(
                                                    definition,
                                                ),
                                    )
                                testing = false
                                if (def() != definition ||
                                    apiKey.trim() != enteredKey
                                ) {
                                    testState = testState.onEdited()
                                    message = "Details changed — " +
                                        "tap Test again."
                                    return@launch
                                }
                                val connected =
                                    result is ChatResult.Success
                                message = if (connected) {
                                    "Connected ✓ ${definition.modelId} " +
                                        "(${definition.shape.label}) " +
                                        "— now Save."
                                } else {
                                    "Not connected — " +
                                        (result as ChatResult.Failure)
                                            .failure.message
                                }
                                testState = if (connected) {
                                    testState.onTestPassed(testedFingerprint)
                                } else {
                                    testState.onTestFailed(
                                        message ?: "Test failed.",
                                    )
                                }
                            }
                        },
                    )
                    GradientButton(
                        text = "3 · Save provider",
                        enabled = testState.canSave(fingerprint),
                        onClick = {
                            onSaved(def(), apiKey.trim())
                            message = "Saved ✓ ${name.trim()} is in " +
                                "the order at position " +
                                "${position + 1}."
                            name = ""
                            baseUrl = ""
                            modelId = ""
                            apiKey = ""
                            testState =
                                app.letsdive.core.provider
                                    .TestBeforeSaveState()
                            fetchState =
                                app.letsdive.core.provider
                                    .ModelFetchState()
                            modelSearch = ""
                            detectedShape = null
                            shapeChoice = null
                            open = false
                        },
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}
