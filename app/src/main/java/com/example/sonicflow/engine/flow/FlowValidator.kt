package com.example.sonicflow.engine.flow

import com.example.sonicflow.model.BlockCategory
import com.example.sonicflow.model.BlockType
import com.example.sonicflow.model.BranchType
import com.example.sonicflow.model.ConditionOperator
import com.example.sonicflow.model.FlowBlock
import com.example.sonicflow.model.ValidationIssue
import com.example.sonicflow.model.ValidationSeverity
import com.example.sonicflow.model.WorkflowDefinition
import com.example.sonicflow.model.WorkflowValidationResult

class FlowValidator {

    fun validate(workflow: WorkflowDefinition): WorkflowValidationResult {
        val issues = mutableListOf<ValidationIssue>()
        val blocksById = workflow.blocks.associateBy { it.id }

        if (workflow.blocks.isEmpty()) {
            issues.add(ValidationIssue(null, ValidationSeverity.ERROR, "Workflow has no blocks."))
            return WorkflowValidationResult(false, issues)
        }

        val entryBlocks = workflow.blocks.filter {
            it.type == BlockType.START || it.type == BlockType.MANUAL_START || it.type.category == BlockCategory.TRIGGER
        }
        if (entryBlocks.isEmpty()) {
            issues.add(
                ValidationIssue(
                    null,
                    ValidationSeverity.ERROR,
                    "Add at least one Trigger block (such as Start or Manual Start)."
                )
            )
        }

        // Reachability check (detect disconnected blocks)
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        entryBlocks.forEach {
            visited.add(it.id)
            queue.add(it.id)
        }
        while (queue.isNotEmpty()) {
            val currentId = queue.removeFirst()
            workflow.connections
                .filter { it.fromBlockId == currentId }
                .forEach { conn ->
                    if (conn.toBlockId in blocksById && conn.toBlockId !in visited) {
                        visited.add(conn.toBlockId)
                        queue.add(conn.toBlockId)
                    }
                }
            val block = blocksById[currentId]
            if (block?.type == BlockType.GOTO && block.config.targetBlockId in blocksById) {
                if (block.config.targetBlockId !in visited) {
                    visited.add(block.config.targetBlockId)
                    queue.add(block.config.targetBlockId)
                }
            }
        }

        workflow.blocks.filter { it.id !in visited }.forEach { orphan ->
            issues.add(
                ValidationIssue(
                    orphan.id,
                    ValidationSeverity.WARNING,
                    "Disconnected block '${orphan.label}' is unreachable from any trigger."
                )
            )
        }

        // Cycle / potential infinite loop detection
        detectUnpacedCycles(workflow, blocksById, issues)

        // Per-block configuration checks
        workflow.blocks.forEach { block ->
            validateBlockConfig(block, blocksById, workflow, issues)
        }

        val hasErrors = issues.any { it.severity == ValidationSeverity.ERROR }
        return WorkflowValidationResult(isValid = !hasErrors, issues = issues)
    }

    private fun detectUnpacedCycles(
        workflow: WorkflowDefinition,
        blocksById: Map<String, FlowBlock>,
        issues: MutableList<ValidationIssue>
    ) {
        val adj = workflow.connections.groupBy { it.fromBlockId }
        val state = mutableMapOf<String, Int>() // 0=unvisited, 1=visiting, 2=done
        val stack = mutableListOf<String>()

        fun dfs(u: String) {
            state[u] = 1
            stack.add(u)
            val outgoing = adj[u].orEmpty().map { it.toBlockId } +
                listOfNotNull(blocksById[u]?.takeIf { it.type == BlockType.GOTO }?.config?.targetBlockId?.takeIf { it.isNotBlank() })

            for (v in outgoing) {
                if (v !in blocksById) continue
                when (state[v] ?: 0) {
                    1 -> {
                        val cycleStart = stack.indexOf(v)
                        val cycleNodes = stack.subList(cycleStart, stack.size).mapNotNull { blocksById[it] }
                        val hasPacing = cycleNodes.any {
                            it.type == BlockType.WAIT ||
                                it.type == BlockType.WAIT_UNTIL ||
                                it.type == BlockType.TIMER_TRIGGER ||
                                it.type == BlockType.READ_SCREEN_TEXT ||
                                (it.type == BlockType.CONTINUE && it.config.delayMs >= 50L) ||
                                (it.type == BlockType.LOOP && !it.config.unlimited)
                        }
                        if (!hasPacing) {
                            issues.add(
                                ValidationIssue(
                                    v,
                                    ValidationSeverity.ERROR,
                                    "Unpaced infinite loop detected at '${blocksById[v]?.label ?: v}'. Add a Wait block or finite Loop."
                                )
                            )
                        } else {
                            issues.add(
                                ValidationIssue(
                                    v,
                                    ValidationSeverity.WARNING,
                                    "Cycle detected at '${blocksById[v]?.label ?: v}' (paced with delay/finite loop)."
                                )
                            )
                        }
                    }
                    0 -> dfs(v)
                }
            }
            stack.removeAt(stack.lastIndex)
            state[u] = 2
        }

        workflow.blocks.forEach { b ->
            if ((state[b.id] ?: 0) == 0) dfs(b.id)
        }
    }

    private fun validateBlockConfig(
        block: FlowBlock,
        blocksById: Map<String, FlowBlock>,
        workflow: WorkflowDefinition,
        issues: MutableList<ValidationIssue>
    ) {
        val cfg = block.config
        when (block.type) {
            BlockType.CLICK_TEXT, BlockType.TYPE_TEXT, BlockType.TEXT_APPEARED -> {
                if (cfg.textQuery.isBlank()) {
                    issues.add(ValidationIssue(block.id, ValidationSeverity.ERROR, "'${block.label}' requires a target text value."))
                }
            }
            BlockType.CLICK_UI_BUTTON -> {
                if (cfg.textQuery.isBlank() && cfg.resourceIdQuery.isBlank()) {
                    issues.add(ValidationIssue(block.id, ValidationSeverity.ERROR, "'${block.label}' requires text or a resource ID."))
                }
            }
            BlockType.IF, BlockType.ELSE_IF, BlockType.NUMERIC_COMPARISON -> {
                val op = cfg.conditionOperator
                if ((op == ConditionOperator.TEXT_CONTAINS || op == ConditionOperator.TEXT_EQUALS || op == ConditionOperator.TEXT_NOT_CONTAINS) &&
                    cfg.textQuery.isBlank() && cfg.resourceIdQuery.isBlank()
                ) {
                    issues.add(ValidationIssue(block.id, ValidationSeverity.ERROR, "'${block.label}' requires comparison text."))
                }
                val out = workflow.connections.filter { it.fromBlockId == block.id }
                if (out.none { it.branch == BranchType.YES } && out.none { it.branch == BranchType.NEXT }) {
                    issues.add(ValidationIssue(block.id, ValidationSeverity.WARNING, "'${block.label}' has no YES branch connected."))
                }
            }
            BlockType.REGEX_MATCH -> {
                val pattern = cfg.regexPattern.ifBlank { cfg.textQuery }
                if (pattern.isBlank()) {
                    issues.add(ValidationIssue(block.id, ValidationSeverity.ERROR, "'${block.label}' requires a regex pattern."))
                } else if (runCatching { Regex(pattern) }.isFailure) {
                    issues.add(ValidationIssue(block.id, ValidationSeverity.ERROR, "'${block.label}' has invalid regex syntax."))
                }
            }
            BlockType.GOTO -> {
                if (cfg.targetBlockId.isBlank() || cfg.targetBlockId !in blocksById) {
                    issues.add(ValidationIssue(block.id, ValidationSeverity.ERROR, "'${block.label}' must target a valid block."))
                }
            }
            else -> Unit
        }
    }
}
