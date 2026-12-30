package app.letsdive.core.skills

/**
 * Phase C (§5-§7, §19): structured intent, automatic selection with
 * confidence + explainability, multi-skill DAG composition, seamless
 * recorded switching. Pure Kotlin, JVM-tested. Owner never picks a skill.
 */
enum class InteractionKind { CONVERSATION, ASSISTED, AUTONOMOUS }

data class TaskInterpretation(
    val kind: InteractionKind,
    val goal: String,
    val entities: Map<String, String> = emptyMap(),
    val constraints: List<String> = emptyList(),
    val targetAppHint: String = "",
    val acceptanceCriteria: List<String> = emptyList(),
    val clarificationNeeded: String? = null,
    val assumptions: List<String> = emptyList(),
)

object IntentClassifier {
    private val smalltalk = listOf(
        "hi", "hello", "hey", "thanks", "thank you", "how are you",
        "good morning", "good night", "bye", "ok", "okay", "nice", "cool",
    )
    private val questionStarts = listOf(
        "what", "why", "how", "when", "who", "where is the meaning",
        "explain", "tell me about", "meaning of",
    )
    private val autonomousWords = listOf(
        "research", "compare", "report", "plan", "build", "create a",
        "find the best", "analyse", "analyze", "write a", "prepare",
        "download", "install", "test it", "and then", "after that",
        "step by step", "complete", "finish",
    )
    private val actionWords = listOf(
        "open", "search", "play", "send", "message", "turn on", "turn off",
        "set", "call", "navigate", "attach", "upload", "remind", "schedule",
        "translate", "summarize", "summarise", "check", "find",
    )

    fun classify(message: String, hasAttachments: Boolean = false): TaskInterpretation {
        val t = message.trim(); val low = t.lowercase()
        val words = low.split(Regex("\\W+")).filter { it.isNotBlank() }
        val isSmalltalk = words.size <= 4 && smalltalk.any { low.startsWith(it) }
        val isQuestion = questionStarts.any { low.startsWith(it) } &&
            autonomousWords.none { it in low } && actionWords.none { low.startsWith(it) }
        val kind = when {
            isSmalltalk || (isQuestion && !hasAttachments) -> InteractionKind.CONVERSATION
            autonomousWords.any { it in low } || hasAttachments || t.length > 220 ->
                InteractionKind.AUTONOMOUS
            actionWords.any { it in low } -> InteractionKind.ASSISTED
            isQuestion -> InteractionKind.CONVERSATION
            else -> InteractionKind.ASSISTED
        }
        val entities = buildMap {
            Regex("(?i)search (?:for )?(.+?)(?: on | in |$)").find(t)
                ?.let { put("query", it.groupValues[1].trim()) }
            Regex("(?i)open ([A-Za-z][A-Za-z ]{1,30})").find(t)
                ?.let { put("app", it.groupValues[1].trim()) }
            Regex("(?i)(?:message|send to|tell) ([A-Za-z][A-Za-z ]{1,30})").find(t)
                ?.let { put("recipient", it.groupValues[1].trim()) }
        }
        val constraints = listOf("free", "offline", "hindi", "english", "today", "urgent")
            .filter { it in low }
        val criteria = when (kind) {
            InteractionKind.CONVERSATION -> listOf("natural reply, no task created")
            else -> listOf(
                "goal achieved and verified on screen or by artifact",
                "no duplicate external action",
                "blockers reported plainly if any",
            )
        }
        val clarification = when {
            kind != InteractionKind.CONVERSATION &&
                ("send" in low || "message" in low) && entities["recipient"].isNullOrBlank() &&
                "whatsapp" !in low && "gmail" !in low ->
                "Who should I send it to?"
            else -> null
        }
        return TaskInterpretation(
            kind = kind, goal = t, entities = entities, constraints = constraints,
            targetAppHint = entities["app"] ?: "", acceptanceCriteria = criteria,
            clarificationNeeded = clarification,
            assumptions = if (kind == InteractionKind.ASSISTED) {
                listOf("reversible steps may proceed; external send needs review")
            } else emptyList(),
        )
    }
}

data class ScoredSkill(
    val skill: SkillDefinition,
    val score: Double,
    val confidence: Double,
    val reasons: List<String>,
)

object SkillSelector {
    const val CONFIDENCE_FLOOR = 0.25

    fun rank(
        task: String,
        skills: List<SkillDefinition>,
        packageName: String? = null,
        screenLabels: List<String> = emptyList(),
        pinnedId: String? = null,
        disabledIds: Set<String> = emptySet(),
    ): List<ScoredSkill> {
        val t = " " + task.lowercase() + " "
        val labels = screenLabels.joinToString(" ").lowercase()
        return skills.filter {
            it.usable && it.id !in disabledIds && SkillManifest.validate(it).isEmpty()
        }.mapNotNull { s ->
            if (s.negativeTriggers.any { it.lowercase() in t }) return@mapNotNull null
            val reasons = mutableListOf<String>()
            var score = 0.0
            val hits = s.triggers.count { it.lowercase() in t }
            if (hits > 0) { score += hits * 2.0; reasons += "$hits trigger match" }
            if (packageName != null && s.targetApp == packageName) {
                score += 5.0; reasons += "current app matches"
            }
            if (s.targetApp.isNotBlank() &&
                s.targetApp.substringAfterLast('.') in t
            ) { score += 3.0; reasons += "app named in task" }
            if (labels.isNotBlank() &&
                s.triggers.any { it.length > 4 && it.lowercase() in labels }
            ) { score += 1.0; reasons += "screen label match" }
            // History: success lifts, failures/misses lower, stale never here.
            val total = s.successCount + s.failureCount + s.missCount
            if (total > 0) {
                val rate = s.successCount.toDouble() / total
                score += rate - 0.5; reasons += "past success ${(rate * 100).toInt()}%"
            }
            if (s.id == pinnedId) { score += 100.0; reasons += "pinned by owner" }
            if (score <= 0) null
            else ScoredSkill(s, score, (score / (score + 4.0)).coerceIn(0.0, 1.0), reasons)
        }.sortedWith(
            compareByDescending<ScoredSkill> { it.score }
                .thenByDescending { it.skill.successCount },
        )
    }

    /** Complementary chain: top skill + non-conflicting helpers above floor. */
    fun selectChain(
        task: String, skills: List<SkillDefinition>,
        packageName: String? = null, screenLabels: List<String> = emptyList(),
        maxSkills: Int = 6,
    ): List<ScoredSkill> {
        val ranked = rank(task, skills, packageName, screenLabels)
        if (ranked.isEmpty()) return emptyList()
        val chosen = mutableListOf(ranked.first())
        for (candidate in ranked.drop(1)) {
            if (chosen.size >= maxSkills) break
            if (candidate.confidence < CONFIDENCE_FLOOR) continue
            if (conflicts(candidate.skill, chosen.map { it.skill })) continue
            // Complementary = different category or different target app.
            val complementary = chosen.none {
                it.skill.category == candidate.skill.category &&
                    it.skill.targetApp == candidate.skill.targetApp &&
                    candidate.skill.targetApp.isNotBlank()
            }
            if (complementary) chosen += candidate
        }
        return chosen
    }

    fun conflicts(a: SkillDefinition, others: List<SkillDefinition>): Boolean =
        others.any { b ->
            a.id != b.id && a.targetApp.isNotBlank() && a.targetApp == b.targetApp &&
                a.category == b.category &&
                a.triggers.intersect(b.triggers.toSet()).isNotEmpty() &&
                a.risk != b.risk
        }

    fun explanation(chain: List<ScoredSkill>): String =
        if (chain.isEmpty()) "No skill needed — handling directly."
        else "Using " + chain.joinToString(" → ") { it.skill.name } + "."
}

/** Multi-skill DAG (§6). */
data class SkillNode(
    val invocationId: String,
    val skillId: String,
    val skillVersion: String,
    val dependsOn: List<String> = emptyList(),
    val resourceLocks: List<String> = emptyList(),
    val state: NodeState = NodeState.PENDING,
    val retryCount: Int = 0,
    val idempotencyKey: String = "",
    val evidence: String = "",
    val error: String = "",
)
enum class NodeState { PENDING, READY, RUNNING, COMPLETED, BLOCKED, SKIPPED, FAILED }

data class SkillPlan(
    val taskId: String,
    val nodes: List<SkillNode>,
    val explanation: String,
) {
    fun readyNodes(completed: Set<String>): List<SkillNode> =
        nodes.filter {
            it.state == NodeState.PENDING || it.state == NodeState.READY
        }.filter { n -> n.dependsOn.all { it in completed } }

    /** Parallel-safe = ready and no shared resource lock with another ready node. */
    fun parallelBatches(completed: Set<String>): List<List<SkillNode>> {
        val ready = readyNodes(completed)
        val batches = mutableListOf<MutableList<SkillNode>>()
        for (node in ready) {
            val batch = batches.firstOrNull { b ->
                b.none { it.resourceLocks.intersect(node.resourceLocks.toSet()).isNotEmpty() }
            }
            if (batch == null) batches += mutableListOf(node) else batch += node
        }
        return batches
    }

    fun isAcyclic(): Boolean {
        val ids = nodes.map { it.invocationId }.toSet()
        if (nodes.any { n -> n.dependsOn.any { it !in ids } }) return false
        val done = mutableSetOf<String>(); var progressed = true
        while (progressed) {
            progressed = false
            for (n in nodes) {
                if (n.invocationId !in done && n.dependsOn.all { it in done }) {
                    done += n.invocationId; progressed = true
                }
            }
        }
        return done.size == nodes.size
    }
}

object WorkflowPlanner {
    fun plan(taskId: String, chain: List<ScoredSkill>): SkillPlan {
        // Research-ish categories run before action/report categories;
        // same-category nodes chain sequentially, others may parallelise
        // unless they share an app lock.
        val order = mapOf(
            "planning" to 0, "research" to 1, "navigation" to 2,
            "media" to 2, "communication" to 3, "files" to 3,
            "settings" to 3, "security" to 1, "provider" to 1,
            "project" to 2, "coding" to 2, "general" to 2, "report" to 4,
        )
        val sorted = chain.sortedBy { order[it.skill.category] ?: 2 }
        val nodes = sorted.mapIndexed { i, scored ->
            val prev = sorted.getOrNull(i - 1)
            val depends = if (prev != null &&
                (order[prev.skill.category] ?: 2) < (order[scored.skill.category] ?: 2)
            ) listOf("inv-${i - 1}") else emptyList()
            SkillNode(
                invocationId = "inv-$i",
                skillId = scored.skill.id,
                skillVersion = scored.skill.versionLabel,
                dependsOn = depends,
                resourceLocks = listOfNotNull(
                    scored.skill.targetApp.ifBlank { null }?.let { "app:$it" },
                    if (scored.skill.risk.ordinal >= SkillRisk.HIGH.ordinal) "external-send" else null,
                ),
                idempotencyKey = "$taskId:${scored.skill.id}:$i",
            )
        }
        return SkillPlan(taskId, nodes, SkillSelector.explanation(chain))
    }
}

/** Recorded skill switch handoff (§7): zero-loss context transfer. */
data class SkillHandoff(
    val taskId: String,
    val fromSkillId: String,
    val toSkillId: String,
    val reason: String,
    val todoSnapshot: List<String>,
    val completedSteps: List<String>,
    val nextAction: String,
    val evidenceRefs: List<String> = emptyList(),
    val atMillis: Long,
) {
    fun summary(): String =
        "Switched $fromSkillId → $toSkillId: $reason. " +
            "${completedSteps.size} step(s) kept, next: $nextAction"
}

object SkillSwitcher {
    fun switch(
        taskId: String, current: SkillDefinition, task: String,
        skills: List<SkillDefinition>, reason: String,
        todo: List<String>, completed: List<String>, nextAction: String,
        nowMillis: Long,
    ): Pair<SkillDefinition?, SkillHandoff> {
        val alternatives = SkillSelector.rank(task, skills)
            .map { it.skill }.filter { it.id != current.id }
        val next = alternatives.firstOrNull()
        return next to SkillHandoff(
            taskId = taskId, fromSkillId = current.id,
            toSkillId = next?.id ?: "generic-planner", reason = reason,
            todoSnapshot = todo, completedSteps = completed,
            nextAction = nextAction, atMillis = nowMillis,
        )
    }
}
