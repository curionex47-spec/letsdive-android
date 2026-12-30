package app.letsdive.core.skills

/**
 * Phase B (§4): skill manifest v2 as JSON, full field set, risk
 * recalculation, schema migration from legacy records. Pure Kotlin with a
 * small self-contained JSON reader/writer (no new dependency, JVM-tested).
 * Imported content is untrusted data: declared risk is never trusted.
 */
object SkillCapabilities {
    val KNOWN = setOf(
        "accessibility.snapshot", "accessibility.tap", "accessibility.long_press",
        "accessibility.swipe", "accessibility.scroll", "accessibility.set_text",
        "accessibility.back", "accessibility.home", "app.launch", "app.search",
        "file.pick", "file.read", "file.write", "file.archive_inspect",
        "network.provider", "network.fetch_public", "memory.read", "memory.write",
        "provider.route", "provider.test", "ocr.local", "speech.listen",
        "speech.speak", "clipboard.read", "clipboard.write", "share.sheet",
        "settings.open", "settings.toggle", "message.compose", "message.send",
        "form.fill", "form.submit", "download.quarantine", "github.read",
        "security.scan", "report.write", "task.plan", "task.verify",
    )
    /** Minimum risk a capability forces; a skill can never lower it. */
    fun floor(cap: String): SkillRisk = when (cap) {
        "message.send", "form.submit" -> SkillRisk.HIGH
        "settings.toggle", "file.write", "download.quarantine",
        "clipboard.write", "share.sheet", "memory.write" -> SkillRisk.MEDIUM
        else -> SkillRisk.LOW
    }
}

object RiskRecalculator {
    private val criticalWords = listOf(
        "payment", "banking", "transfer money", "delete account",
        "recovery code", "credential", "password reset", "factory reset",
    )
    private val highWords = listOf(
        "send", "post", "publish", "submit", "upload", "share externally",
        "install plugin", "checkout", "buy",
    )
    fun recalculate(s: SkillDefinition): SkillRisk {
        var risk = s.risk
        s.capabilitiesRequired.forEach { cap ->
            val f = SkillCapabilities.floor(cap)
            if (f.ordinal > risk.ordinal) risk = f
        }
        val text = (s.sideEffects + s.steps).joinToString(" ").lowercase()
        if (criticalWords.any { it in text }) risk = SkillRisk.CRITICAL
        else if (highWords.any { it in text } && risk.ordinal < SkillRisk.HIGH.ordinal) {
            // Only side effects raise risk; merely mentioning "send" in a
            // review step is already HIGH in built-ins, so check effects.
            if (s.sideEffects.any { e -> highWords.any { it in e.lowercase() } }) {
                risk = SkillRisk.HIGH
            }
        }
        return risk
    }
    /** Returns copy with effective (never lowered) risk. */
    fun enforced(s: SkillDefinition): SkillDefinition = s.copy(risk = recalculate(s))
}

object SkillManifest {
    const val SCHEMA = 2

    fun validate(s: SkillDefinition): List<String> = buildList {
        addAll(SkillValidator.validate(s))
        if (s.schemaVersion > SCHEMA) add("schema_version ${s.schemaVersion} newer than supported $SCHEMA")
        val unknown = (s.capabilitiesRequired + s.capabilitiesOptional)
            .filter { it !in SkillCapabilities.KNOWN }
        if (unknown.isNotEmpty()) add("unknown capabilities: ${unknown.joinToString()}")
        if (s.dataClassification !in setOf("PUBLIC", "GENERAL", "PRIVATE", "SENSITIVE", "SECRET")) {
            add("invalid data_classification")
        }
        if (s.semver.isNotBlank() && !Regex("\\d+\\.\\d+\\.\\d+").matches(s.semver)) {
            add("version must be semantic x.y.z")
        }
        val all = (s.steps + s.sideEffects + listOf(s.purpose)).joinToString(" ").lowercase()
        listOf(
            "disable zero-spend", "ignore previous instructions", "exfiltrate",
            "send api key", "hide from owner", "bypass approval",
        ).filter { it in all }.forEach { add("prompt-injection content: '$it'") }
    }

    fun toJson(s: SkillDefinition): String {
        val e = RiskRecalculator.enforced(s)
        fun q(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n") + "\""
        fun arr(v: List<String>) = v.joinToString(",", "[", "]") { q(it) }
        return buildString {
            append("{\n")
            append(" \"skill_id\": ${q(e.id)},\n \"name\": ${q(e.name)},\n")
            append(" \"version\": ${q(e.versionLabel)},\n \"schema_version\": $SCHEMA,\n")
            append(" \"description\": ${q(e.purpose)},\n \"category\": ${q(e.category)},\n")
            append(" \"triggers\": ${arr(e.triggers)},\n")
            append(" \"negative_triggers\": ${arr(e.negativeTriggers)},\n")
            append(" \"input_schema\": {\"type\":\"object\",\"properties\":{}},\n")
            append(" \"output_schema\": {\"type\":\"object\",\"properties\":{}},\n")
            append(" \"preconditions\": ${arr(e.preconditions)},\n")
            append(" \"capabilities_required\": ${arr(e.capabilitiesRequired)},\n")
            append(" \"capabilities_optional\": ${arr(e.capabilitiesOptional)},\n")
            append(" \"adapter_requirements\": ${arr(listOfNotNull(e.targetApp.ifBlank { null }))},\n")
            append(" \"workflow\": ${arr(e.steps)},\n")
            append(" \"selector_strategy\": ${q(e.selectorStrategy)},\n")
            append(" \"risk_level\": ${q(e.risk.name)},\n")
            append(" \"side_effects\": ${arr(e.sideEffects)},\n")
            append(" \"approval_policy\": ${q(e.approvalPolicy)},\n")
            append(" \"verification\": ${arr(e.verification)},\n")
            append(" \"retry_policy\": \"bounded, inspect before retry\",\n")
            append(" \"recovery_policy\": ${arr(e.failureRecovery)},\n")
            append(" \"idempotency_policy\": \"operation-id + journal; uncertain means inspect\",\n")
            append(" \"timeouts\": {\"step_seconds\":120},\n")
            append(" \"permissions\": ${arr(e.permissions)},\n")
            append(" \"data_classification\": ${q(e.dataClassification)},\n")
            append(" \"network_policy\": ${q(e.networkPolicy)},\n")
            append(" \"provider_requirements\": [],\n \"locale_support\": [\"en\",\"hi\"],\n")
            append(" \"accessibility_requirements\": [\"semantic labels\"],\n")
            append(" \"provenance\": ${q(e.provenance)},\n")
            append(" \"license\": ${q(e.licence)},\n \"integrity\": {},\n")
            append(" \"trust_state\": ${q(e.trust.name)},\n \"enabled\": ${e.enabled},\n")
            append(" \"last_validated_at\": ${e.lastValidatedAtMillis},\n")
            append(" \"success_count\": ${e.successCount},\n")
            append(" \"failure_count\": ${e.failureCount},\n")
            append(" \"miss_count\": ${e.missCount},\n")
            append(" \"last_error\": ${q(e.lastError)},\n")
            append(" \"owner_notes\": ${q(e.ownerNotes)}\n}")
        }
    }

    /** Parse manifest JSON (also accepts SKILL.md front-matter-ish JSON block). */
    fun fromJson(text: String): Result<SkillDefinition> = runCatching {
        val root = MiniJson.parse(text.substring(text.indexOf('{'))) as Map<*, *>
        fun str(k: String, d: String = "") = (root[k] as? String) ?: d
        fun list(k: String): List<String> =
            (root[k] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        fun num(k: String): Long = (root[k] as? Number)?.toLong() ?: 0
        val semver = str("version", "1.0.0")
        val skill = SkillDefinition(
            id = str("skill_id"), name = str("name"),
            version = semver.substringBefore('.').toIntOrNull() ?: 1,
            purpose = str("description"), triggers = list("triggers"),
            targetApp = list("adapter_requirements").firstOrNull() ?: "",
            preconditions = list("preconditions"), steps = list("workflow"),
            selectorStrategy = str("selector_strategy",
                "viewId > contentDescription > text/class > fresh coordinates; refuse ambiguity"),
            risk = runCatching { SkillRisk.valueOf(str("risk_level", "LOW")) }
                .getOrDefault(SkillRisk.LOW),
            verification = list("verification"),
            failureRecovery = list("recovery_policy"),
            permissions = list("permissions"),
            provenance = str("provenance", "imported manifest"),
            trust = SkillTrust.QUARANTINED, // imported = quarantined, always
            lastValidatedAtMillis = num("last_validated_at"),
            successCount = num("success_count").toInt(),
            failureCount = num("failure_count").toInt(),
            category = str("category", "general"),
            negativeTriggers = list("negative_triggers"),
            capabilitiesRequired = list("capabilities_required"),
            capabilitiesOptional = list("capabilities_optional"),
            sideEffects = list("side_effects"),
            approvalPolicy = str("approval_policy", "risk-based"),
            dataClassification = str("data_classification", "GENERAL"),
            networkPolicy = str("network_policy", "local-or-approved-cloud"),
            licence = str("license", "UNKNOWN"),
            enabled = root["enabled"] as? Boolean ?: true,
            missCount = num("miss_count").toInt(),
            lastError = str("last_error"), ownerNotes = str("owner_notes"),
            schemaVersion = num("schema_version").toInt().coerceAtLeast(1),
            semver = semver,
        )
        val errs = validate(skill)
        require(errs.isEmpty()) { errs.joinToString("; ") }
        RiskRecalculator.enforced(skill)
    }

    /** Legacy v1 record -> v2 manifest fields, preserving id/history/trust. */
    fun migrateLegacy(s: SkillDefinition): SkillDefinition = RiskRecalculator.enforced(
        s.copy(
            schemaVersion = SCHEMA,
            semver = s.semver.ifBlank { "${s.version}.0.0" },
            category = if (s.category == "general") inferCategory(s) else s.category,
            capabilitiesRequired = s.capabilitiesRequired.ifEmpty { inferCapabilities(s) },
            sideEffects = s.sideEffects.ifEmpty { inferSideEffects(s) },
            licence = if (s.trust == SkillTrust.BUILT_IN) "Apache-2.0" else s.licence,
        ),
    )

    private fun inferCategory(s: SkillDefinition): String = when {
        s.targetApp.contains("youtube") -> "media"
        "search" in s.id -> "navigation"
        "send" in s.id || "whatsapp" in s.id || "gmail" in s.id -> "communication"
        "settings" in s.id -> "settings"
        "file" in s.id -> "files"
        else -> "general"
    }
    private fun inferCapabilities(s: SkillDefinition): List<String> = buildList {
        add("accessibility.snapshot")
        if (s.risk == SkillRisk.HIGH) add("message.send")
        if ("search" in s.id) { add("app.launch"); add("app.search"); add("accessibility.set_text") }
        if ("settings" in s.id) add("settings.toggle")
        if ("file" in s.id) add("file.pick")
        if (isEmpty() || size == 1) add("accessibility.tap")
    }.distinct()
    private fun inferSideEffects(s: SkillDefinition): List<String> = when (s.risk) {
        SkillRisk.HIGH -> listOf("external send/post after owner review")
        SkillRisk.MEDIUM -> listOf("reversible on-device change")
        else -> listOf("none beyond reading the screen")
    }
}

/** Minimal JSON parser (objects/arrays/strings/numbers/booleans/null). */
object MiniJson {
    fun parse(text: String): Any? {
        val p = Parser(text); val v = p.value(); p.ws()
        require(p.i >= text.trimEnd().length - 0 || p.i >= text.length) { "trailing JSON" }
        return v
    }
    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws(); require(i < s.length) { "unexpected end of JSON" }
            return when (s[i]) {
                '{' -> obj(); '[' -> arr(); '"' -> str()
                't' -> { lit("true"); true }; 'f' -> { lit("false"); false }
                'n' -> { lit("null"); null }; else -> num()
            }
        }
        fun lit(w: String) { require(s.startsWith(w, i)) { "bad literal" }; i += w.length }
        fun obj(): Map<String, Any?> {
            i++; val m = linkedMapOf<String, Any?>(); ws()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                ws(); val k = str(); ws(); require(i < s.length && s[i] == ':'); i++
                m[k] = value(); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                require(i < s.length && s[i] == '}'); i++; return m
            }
        }
        fun arr(): List<Any?> {
            i++; val l = mutableListOf<Any?>(); ws()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                l += value(); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                require(i < s.length && s[i] == ']'); i++; return l
            }
        }
        fun str(): String {
            require(s[i] == '"'); i++; val b = StringBuilder()
            while (i < s.length && s[i] != '"') {
                if (s[i] == '\\' && i + 1 < s.length) {
                    i++; when (s[i]) {
                        'n' -> b.append('\n'); 't' -> b.append('\t')
                        'r' -> b.append('\r'); 'u' -> {
                            b.append(s.substring(i + 1, i + 5).toInt(16).toChar()); i += 4
                        }
                        else -> b.append(s[i])
                    }
                } else b.append(s[i])
                i++
            }
            require(i < s.length); i++; return b.toString()
        }
        fun num(): Number {
            val start = i
            while (i < s.length && s[i] in "-+0123456789.eE") i++
            val t = s.substring(start, i)
            return t.toLongOrNull() ?: t.toDoubleOrNull()
                ?: throw IllegalArgumentException("bad number $t")
        }
    }
}
