package com.example.sonicflow.engine.condition

import com.example.sonicflow.engine.accessibility.ScreenSnapshot
import com.example.sonicflow.engine.debug.ScreenRect
import com.example.sonicflow.engine.ocr.OcrTextExtractor
import com.example.sonicflow.model.BlockConfig
import com.example.sonicflow.model.BlockType
import com.example.sonicflow.model.ConditionOperator
import com.example.sonicflow.model.FlowBlock
import com.example.sonicflow.model.NormalizedRegion
import com.example.sonicflow.model.SubConditionRule

data class MatchCandidate(
    val text: String,
    val bounds: ScreenRect,
    val containerId: String?,
    val isClickable: Boolean,
    val fromOcr: Boolean
)

data class ConditionScopeContext(
    val anchoredContainerId: String? = null,
    val anchoredBounds: ScreenRect? = null
)

data class ConditionEvalResult(
    val matched: Boolean,
    val summary: String,
    val matchedCandidate: MatchCandidate? = null,
    val updatedScope: ConditionScopeContext = ConditionScopeContext()
)

class ConditionEvaluationEngine {

    fun evaluateBlock(
        block: FlowBlock,
        snapshot: ScreenSnapshot,
        scope: ConditionScopeContext
    ): ConditionEvalResult {
        val cfg = block.config
        return when (block.type) {
            BlockType.ELSE -> ConditionEvalResult(
                matched = true,
                summary = "ELSE fallback branch entered",
                updatedScope = scope
            )

            BlockType.AND -> evaluateCompositeAnd(cfg, snapshot, scope)
            BlockType.OR -> evaluateCompositeOr(cfg, snapshot, scope)
            BlockType.NOT -> {
                val sub = cfg.subConditions.firstOrNull()
                    ?: SubConditionRule(cfg.conditionOperator, cfg.textQuery, cfg.secondaryText, cfg.caseSensitive)
                val res = evaluateRule(sub, snapshot, cfg, scope)
                ConditionEvalResult(
                    matched = !res.matched,
                    summary = "NOT (${res.summary}) => ${!res.matched}",
                    updatedScope = if (!res.matched) scope else res.updatedScope
                )
            }

            BlockType.TEXT_CONTAINS -> evaluateOperator(ConditionOperator.TEXT_CONTAINS, cfg, snapshot, scope)
            BlockType.TEXT_EQUALS -> evaluateOperator(ConditionOperator.TEXT_EQUALS, cfg, snapshot, scope)
            BlockType.TEXT_NOT_CONTAINS -> evaluateOperator(ConditionOperator.TEXT_NOT_CONTAINS, cfg, snapshot, scope)
            BlockType.NUMBER_GREATER_THAN -> evaluateOperator(ConditionOperator.NUMBER_GREATER_THAN, cfg, snapshot, scope)
            BlockType.NUMBER_LESS_THAN -> evaluateOperator(ConditionOperator.NUMBER_LESS_THAN, cfg, snapshot, scope)
            BlockType.NUMBER_EQUALS -> evaluateOperator(ConditionOperator.NUMBER_EQUALS, cfg, snapshot, scope)
            BlockType.NUMBER_BETWEEN -> evaluateOperator(ConditionOperator.NUMBER_BETWEEN, cfg, snapshot, scope)
            BlockType.REGEX_MATCH -> evaluateOperator(ConditionOperator.REGEX_MATCH, cfg, snapshot, scope)
            BlockType.BUTTON_EXISTS -> evaluateOperator(ConditionOperator.BUTTON_EXISTS, cfg, snapshot, scope)
            BlockType.IMAGE_EXISTS,
            BlockType.SCREEN_REGION_MATCHES -> evaluateOperator(ConditionOperator.SCREEN_REGION_MATCHES, cfg, snapshot, scope)

            BlockType.IF, BlockType.ELSE_IF -> evaluateOperator(cfg.conditionOperator, cfg, snapshot, scope)
            else -> ConditionEvalResult(
                matched = false,
                summary = "Block ${block.type.displayName} is not a condition",
                updatedScope = scope
            )
        }
    }

    private fun evaluateCompositeAnd(
        cfg: BlockConfig,
        snapshot: ScreenSnapshot,
        scope: ConditionScopeContext
    ): ConditionEvalResult {
        val rules = cfg.subConditions.ifEmpty {
            listOf(SubConditionRule(cfg.conditionOperator, cfg.textQuery, cfg.secondaryText, cfg.caseSensitive))
        }
        var currentScope = scope
        var lastCandidate: MatchCandidate? = null
        val details = mutableListOf<String>()

        for (rule in rules) {
            val res = evaluateRule(rule, snapshot, cfg, currentScope)
            details.add(res.summary)
            if (!res.matched) {
                return ConditionEvalResult(
                    matched = false,
                    summary = "AND failed on: ${res.summary}",
                    updatedScope = scope
                )
            }
            currentScope = res.updatedScope
            if (res.matchedCandidate != null) lastCandidate = res.matchedCandidate
        }

        return ConditionEvalResult(
            matched = true,
            summary = "AND matched (${details.size} rules in scope)",
            matchedCandidate = lastCandidate,
            updatedScope = currentScope
        )
    }

    private fun evaluateCompositeOr(
        cfg: BlockConfig,
        snapshot: ScreenSnapshot,
        scope: ConditionScopeContext
    ): ConditionEvalResult {
        val rules = cfg.subConditions.ifEmpty {
            listOf(SubConditionRule(cfg.conditionOperator, cfg.textQuery, cfg.secondaryText, cfg.caseSensitive))
        }
        for (rule in rules) {
            val res = evaluateRule(rule, snapshot, cfg, scope)
            if (res.matched) {
                return ConditionEvalResult(
                    matched = true,
                    summary = "OR matched: ${res.summary}",
                    matchedCandidate = res.matchedCandidate,
                    updatedScope = res.updatedScope
                )
            }
        }
        return ConditionEvalResult(
            matched = false,
            summary = "OR failed (none of ${rules.size} rules matched)",
            updatedScope = scope
        )
    }

    private fun evaluateRule(
        rule: SubConditionRule,
        snapshot: ScreenSnapshot,
        parentConfig: BlockConfig,
        scope: ConditionScopeContext
    ): ConditionEvalResult {
        val mergedConfig = parentConfig.copy(
            conditionOperator = rule.operator,
            textQuery = rule.value,
            secondaryText = rule.secondaryValue,
            regexPattern = if (rule.operator == ConditionOperator.REGEX_MATCH) rule.value else parentConfig.regexPattern,
            numberA = rule.value.toDoubleOrNull() ?: parentConfig.numberA,
            numberB = rule.secondaryValue.toDoubleOrNull() ?: parentConfig.numberB,
            caseSensitive = rule.caseSensitive
        )
        return evaluateOperator(rule.operator, mergedConfig, snapshot, scope)
    }

    private fun evaluateOperator(
        operator: ConditionOperator,
        cfg: BlockConfig,
        snapshot: ScreenSnapshot,
        scope: ConditionScopeContext
    ): ConditionEvalResult {
        val candidates = collectScopedCandidates(snapshot, cfg, scope)
        return when (operator) {
            ConditionOperator.TEXT_CONTAINS -> {
                val query = cfg.textQuery.trim()
                if (query.isEmpty()) {
                    return ConditionEvalResult(false, "Empty text query", updatedScope = scope)
                }
                val hit = candidates.firstOrNull { it.text.contains(query, ignoreCase = !cfg.caseSensitive) }
                if (hit != null) {
                    ConditionEvalResult(
                        matched = true,
                        summary = "Found '$query' in '${hit.text.take(40)}'",
                        matchedCandidate = hit,
                        updatedScope = nextScope(scope, hit, cfg.requireSameContainer)
                    )
                } else {
                    ConditionEvalResult(false, "Text '$query' not found in active scope", updatedScope = scope)
                }
            }

            ConditionOperator.TEXT_EQUALS -> {
                val query = cfg.textQuery.trim()
                val hit = candidates.firstOrNull { it.text.equals(query, ignoreCase = !cfg.caseSensitive) }
                if (hit != null) {
                    ConditionEvalResult(
                        matched = true,
                        summary = "Exact match '$query'",
                        matchedCandidate = hit,
                        updatedScope = nextScope(scope, hit, cfg.requireSameContainer)
                    )
                } else {
                    ConditionEvalResult(false, "Exact text '$query' not matched", updatedScope = scope)
                }
            }

            ConditionOperator.TEXT_NOT_CONTAINS -> {
                val query = cfg.textQuery.trim()
                val hit = candidates.firstOrNull { it.text.contains(query, ignoreCase = !cfg.caseSensitive) }
                if (hit == null) {
                    ConditionEvalResult(true, "Verified '$query' is absent", updatedScope = scope)
                } else {
                    ConditionEvalResult(false, "Forbidden text '$query' is present", updatedScope = scope)
                }
            }

            ConditionOperator.NUMBER_GREATER_THAN -> evaluateNumeric(candidates, scope, cfg) { n -> n > cfg.numberA }
            ConditionOperator.NUMBER_LESS_THAN -> evaluateNumeric(candidates, scope, cfg) { n -> n < cfg.numberA }
            ConditionOperator.NUMBER_EQUALS -> evaluateNumeric(candidates, scope, cfg) { n -> kotlin.math.abs(n - cfg.numberA) < 0.0001 }
            ConditionOperator.NUMBER_BETWEEN -> {
                val low = minOf(cfg.numberA, cfg.numberB)
                val high = maxOf(cfg.numberA, cfg.numberB)
                evaluateNumeric(candidates, scope, cfg) { n -> n in low..high }
            }

            ConditionOperator.REGEX_MATCH -> {
                val pattern = cfg.regexPattern.ifBlank { cfg.textQuery }
                if (pattern.isBlank()) return ConditionEvalResult(false, "Empty regex pattern", updatedScope = scope)
                val regex = runCatching {
                    val opts = if (cfg.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                    Regex(pattern, opts)
                }.getOrNull() ?: return ConditionEvalResult(false, "Invalid regex: $pattern", updatedScope = scope)

                val hit = candidates.firstOrNull { regex.containsMatchIn(it.text) }
                if (hit != null) {
                    ConditionEvalResult(
                        matched = true,
                        summary = "Regex '$pattern' matched '${hit.text.take(32)}'",
                        matchedCandidate = hit,
                        updatedScope = nextScope(scope, hit, cfg.requireSameContainer)
                    )
                } else {
                    ConditionEvalResult(false, "Regex '$pattern' did not match", updatedScope = scope)
                }
            }

            ConditionOperator.BUTTON_EXISTS -> {
                val query = cfg.textQuery.trim()
                val hit = candidates.firstOrNull { candidate ->
                    (candidate.isClickable || candidate.fromOcr) &&
                        (query.isEmpty() || candidate.text.contains(query, ignoreCase = !cfg.caseSensitive))
                }
                if (hit != null) {
                    ConditionEvalResult(
                        matched = true,
                        summary = "Button '${hit.text.ifBlank { query }}' exists",
                        matchedCandidate = hit,
                        updatedScope = nextScope(scope, hit, cfg.requireSameContainer)
                    )
                } else {
                    ConditionEvalResult(false, "Button '$query' not found", updatedScope = scope)
                }
            }

            ConditionOperator.SCREEN_REGION_MATCHES -> {
                val query = cfg.textQuery.trim()
                val inRegion = candidates.filter { isInsideRegion(it.bounds, cfg.region, snapshot.screenWidthPx, snapshot.screenHeightPx) }
                val hit = if (query.isEmpty()) inRegion.firstOrNull()
                else inRegion.firstOrNull { it.text.contains(query, ignoreCase = !cfg.caseSensitive) }

                if (hit != null) {
                    ConditionEvalResult(
                        matched = true,
                        summary = "Region matched '${hit.text.take(32)}'",
                        matchedCandidate = hit,
                        updatedScope = nextScope(scope, hit, cfg.requireSameContainer)
                    )
                } else {
                    ConditionEvalResult(false, "No match inside selected screen region", updatedScope = scope)
                }
            }
        }
    }

    private fun evaluateNumeric(
        candidates: List<MatchCandidate>,
        scope: ConditionScopeContext,
        cfg: BlockConfig,
        predicate: (Double) -> Boolean
    ): ConditionEvalResult {
        for (candidate in candidates) {
            val nums = OcrTextExtractor.extractNumbers(candidate.text)
            val matchedNum = nums.firstOrNull(predicate)
            if (matchedNum != null) {
                return ConditionEvalResult(
                    matched = true,
                    summary = "Numeric value $matchedNum satisfied check in '${candidate.text.take(30)}'",
                    matchedCandidate = candidate,
                    updatedScope = nextScope(scope, candidate, cfg.requireSameContainer)
                )
            }
        }
        return ConditionEvalResult(false, "No numeric value satisfied threshold", updatedScope = scope)
    }

    private fun collectScopedCandidates(
        snapshot: ScreenSnapshot,
        cfg: BlockConfig,
        scope: ConditionScopeContext
    ): List<MatchCandidate> {
        val raw = buildList {
            snapshot.uiNodes.forEach { node ->
                val txt = node.effectiveText
                if (txt.isNotBlank()) {
                    add(
                        MatchCandidate(
                            text = txt,
                            bounds = node.bounds,
                            containerId = node.containerId,
                            isClickable = node.isClickable,
                            fromOcr = false
                        )
                    )
                }
            }
            snapshot.ocrItems.forEach { ocr ->
                if (ocr.text.isNotBlank()) {
                    add(
                        MatchCandidate(
                            text = ocr.text,
                            bounds = ocr.bounds,
                            containerId = null,
                            isClickable = false,
                            fromOcr = true
                        )
                    )
                }
            }
        }

        val regionFiltered = if (cfg.region.isFullScreen) {
            raw
        } else {
            raw.filter { isInsideRegion(it.bounds, cfg.region, snapshot.screenWidthPx, snapshot.screenHeightPx) }
        }

        if (!cfg.requireSameContainer || (scope.anchoredContainerId == null && scope.anchoredBounds == null)) {
            return regionFiltered
        }

        // Enforce same UI container or proximate screen region so separate cards never mix!
        return regionFiltered.filter { candidate ->
            val sameContainer = !scope.anchoredContainerId.isNullOrBlank() &&
                scope.anchoredContainerId != "root" &&
                candidate.containerId == scope.anchoredContainerId
            val nearBounds = scope.anchoredBounds != null &&
                candidate.bounds.overlapsOrNear(scope.anchoredBounds, cfg.containerProximityPx)
            sameContainer || nearBounds
        }
    }

    private fun nextScope(
        current: ConditionScopeContext,
        hit: MatchCandidate,
        requireSameContainer: Boolean
    ): ConditionScopeContext {
        if (!requireSameContainer) return current
        return ConditionScopeContext(
            anchoredContainerId = current.anchoredContainerId ?: hit.containerId,
            anchoredBounds = current.anchoredBounds ?: hit.bounds
        )
    }

    private fun isInsideRegion(
        bounds: ScreenRect,
        region: NormalizedRegion,
        screenW: Int,
        screenH: Int
    ): Boolean {
        if (region.isFullScreen) return true
        val w = screenW.coerceAtLeast(1).toFloat()
        val h = screenH.coerceAtLeast(1).toFloat()
        val normCx = bounds.centerX / w
        val normCy = bounds.centerY / h
        return normCx in region.left..region.right && normCy in region.top..region.bottom
    }
}
