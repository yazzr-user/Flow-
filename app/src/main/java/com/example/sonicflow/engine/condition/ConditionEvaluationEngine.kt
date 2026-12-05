package com.example.sonicflow.engine.condition

import com.example.sonicflow.engine.accessibility.ScreenSnapshot
import com.example.sonicflow.engine.debug.ScreenRect
import com.example.sonicflow.model.BlockConfig
import com.example.sonicflow.model.BlockType
import com.example.sonicflow.model.ConditionDataType
import com.example.sonicflow.model.ConditionOperator
import com.example.sonicflow.model.FlowBlock
import com.example.sonicflow.model.NormalizedRegion
import com.example.sonicflow.model.SubConditionRule
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class MatchCandidate(
    val text: String,
    val viewId: String = "",
    val bounds: ScreenRect,
    val containerId: String?,
    val isClickable: Boolean,
    val isEditable: Boolean = false,
    val isScrollable: Boolean = false,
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

data class RuntimeEnvironmentValues(
    val counterValue: Int = 0,
    val batteryPercent: Int? = null,
    val currentTimeMillis: Long = System.currentTimeMillis()
)

object UniversalValueParser {
    private val currencyTokenRegex = Regex(
        """([₹$€£¥])\s*(-?\d[\d,]*(?:\.\d+)?)|(-?\d[\d,]*(?:\.\d+)?)\s*(INR|USD|EUR|GBP|Rs\.?)""",
        RegexOption.IGNORE_CASE
    )
    private val percentageRegex = Regex("""(-?\d+(?:\.\d+)?)\s*%""")
    private val plainNumberRegex = Regex("""-?\d[\d,]*(?:\.\d+)?""")
    private val timeRegex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
    private val dateRegex = Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""")

    data class ParsedCost(val symbol: String, val amount: Double, val formatted: String)

    fun extractCosts(text: String, preferredCurrency: String = ""): List<ParsedCost> {
        val out = mutableListOf<ParsedCost>()
        for (m in currencyTokenRegex.findAll(text)) {
            val prefixSym = m.groupValues[1]
            val prefixNum = m.groupValues[2]
            val suffixNum = m.groupValues[3]
            val suffixSym = m.groupValues[4]
            val sym = prefixSym.ifBlank { suffixSym }.trim()
            val numStr = prefixNum.ifBlank { suffixNum }.replace(",", "")
            val amount = numStr.toDoubleOrNull() ?: continue
            if (preferredCurrency.isNotBlank() && !sym.equals(preferredCurrency.trim(), ignoreCase = true)) {
                continue
            }
            out.add(ParsedCost(sym, amount, "$sym${formatAmount(amount)}"))
        }
        // If no explicit currency symbol is present, fallback to stripped decimal numbers only when no preferredCurrency filter is set
        if (out.isEmpty() && preferredCurrency.isBlank()) {
            extractPlainNumbers(text).forEach { n ->
                out.add(ParsedCost("", n, formatAmount(n)))
            }
        }
        return out
    }

    fun extractPercentages(text: String): List<Double> {
        val explicit = percentageRegex.findAll(text).mapNotNull { it.groupValues[1].toDoubleOrNull() }.toList()
        return explicit.ifEmpty { extractPlainNumbers(text) }
    }

    fun extractPlainNumbers(text: String): List<Double> {
        return plainNumberRegex.findAll(text)
            .mapNotNull { it.value.replace(",", "").toDoubleOrNull() }
            .toList()
    }

    fun parseTimeMinutes(text: String): Int? {
        val m = timeRegex.find(text.trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        return h * 60 + min
    }

    fun parseDateComparable(text: String): Long? {
        val m = dateRegex.find(text.trim()) ?: return null
        val compact = "${m.groupValues[1]}${m.groupValues[2]}${m.groupValues[3]}"
        return compact.toLongOrNull()
    }

    fun formatAmount(value: Double): String {
        return if (abs(value - value.toLong()) < 0.0001) {
            value.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", value)
        }
    }
}

class ConditionEvaluationEngine {

    fun evaluateBlock(
        block: FlowBlock,
        snapshot: ScreenSnapshot,
        scope: ConditionScopeContext,
        env: RuntimeEnvironmentValues = RuntimeEnvironmentValues()
    ): ConditionEvalResult {
        val cfg = block.config
        return when (block.type) {
            BlockType.ELSE -> ConditionEvalResult(
                matched = true,
                summary = "ELSE fallback branch entered",
                updatedScope = scope
            )

            BlockType.AND -> evaluateCompositeAnd(cfg, snapshot, scope, env)
            BlockType.OR -> evaluateCompositeOr(cfg, snapshot, scope, env)
            BlockType.NOT -> {
                val sub = cfg.subConditions.firstOrNull()
                    ?: SubConditionRule(cfg.dataType, cfg.conditionOperator, cfg.textQuery, cfg.secondaryText, cfg.currencySymbol, cfg.caseSensitive)
                val res = evaluateRule(sub, snapshot, cfg, scope, env)
                ConditionEvalResult(
                    matched = !res.matched,
                    summary = "NOT (${res.summary}) => ${!res.matched}",
                    updatedScope = if (!res.matched) scope else res.updatedScope
                )
            }

            BlockType.TEXT_CONTAINS -> evaluateOperator(ConditionOperator.TEXT_CONTAINS, cfg, snapshot, scope, env)
            BlockType.TEXT_EQUALS -> evaluateOperator(ConditionOperator.TEXT_EQUALS, cfg, snapshot, scope, env)
            BlockType.TEXT_NOT_CONTAINS -> evaluateOperator(ConditionOperator.TEXT_NOT_CONTAINS, cfg, snapshot, scope, env)
            BlockType.NUMBER_GREATER_THAN -> evaluateOperator(ConditionOperator.NUMBER_GREATER_THAN, cfg, snapshot, scope, env)
            BlockType.NUMBER_LESS_THAN -> evaluateOperator(ConditionOperator.NUMBER_LESS_THAN, cfg, snapshot, scope, env)
            BlockType.NUMBER_EQUALS -> evaluateOperator(ConditionOperator.NUMBER_EQUALS, cfg, snapshot, scope, env)
            BlockType.NUMBER_BETWEEN -> evaluateOperator(ConditionOperator.NUMBER_BETWEEN, cfg, snapshot, scope, env)
            BlockType.REGEX_MATCH -> evaluateOperator(ConditionOperator.REGEX_MATCH, cfg, snapshot, scope, env)
            BlockType.BUTTON_EXISTS -> evaluateOperator(ConditionOperator.BUTTON_EXISTS, cfg, snapshot, scope, env)
            BlockType.IMAGE_EXISTS,
            BlockType.SCREEN_REGION_MATCHES -> evaluateOperator(ConditionOperator.SCREEN_REGION_MATCHES, cfg, snapshot, scope, env)

            BlockType.NUMERIC_COMPARISON,
            BlockType.IF,
            BlockType.ELSE_IF -> evaluateOperator(cfg.conditionOperator, cfg, snapshot, scope, env)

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
        scope: ConditionScopeContext,
        env: RuntimeEnvironmentValues
    ): ConditionEvalResult {
        val rules = cfg.subConditions.ifEmpty {
            listOf(SubConditionRule(cfg.dataType, cfg.conditionOperator, cfg.textQuery, cfg.secondaryText, cfg.currencySymbol, cfg.caseSensitive))
        }
        var currentScope = scope
        var lastCandidate: MatchCandidate? = null
        val details = mutableListOf<String>()

        for (rule in rules) {
            val res = evaluateRule(rule, snapshot, cfg, currentScope, env)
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
        scope: ConditionScopeContext,
        env: RuntimeEnvironmentValues
    ): ConditionEvalResult {
        val rules = cfg.subConditions.ifEmpty {
            listOf(SubConditionRule(cfg.dataType, cfg.conditionOperator, cfg.textQuery, cfg.secondaryText, cfg.currencySymbol, cfg.caseSensitive))
        }
        for (rule in rules) {
            val res = evaluateRule(rule, snapshot, cfg, scope, env)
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
        scope: ConditionScopeContext,
        env: RuntimeEnvironmentValues
    ): ConditionEvalResult {
        val mergedConfig = parentConfig.copy(
            dataType = rule.dataType,
            conditionOperator = rule.operator,
            textQuery = rule.value,
            secondaryText = rule.secondaryValue,
            currencySymbol = rule.currencyFilter,
            regexPattern = if (rule.operator == ConditionOperator.REGEX_MATCH) rule.value else parentConfig.regexPattern,
            numberA = rule.value.toDoubleOrNull() ?: parentConfig.numberA,
            numberB = rule.secondaryValue.toDoubleOrNull() ?: parentConfig.numberB,
            caseSensitive = rule.caseSensitive
        )
        return evaluateOperator(rule.operator, mergedConfig, snapshot, scope, env)
    }

    private fun evaluateOperator(
        operator: ConditionOperator,
        cfg: BlockConfig,
        snapshot: ScreenSnapshot,
        scope: ConditionScopeContext,
        env: RuntimeEnvironmentValues
    ): ConditionEvalResult {
        // Time & Date & Counter & Battery Percentage can be evaluated without requiring screen text if system values apply
        when (cfg.dataType) {
            ConditionDataType.TIME -> return evaluateTimeCondition(operator, cfg, snapshot, scope, env)
            ConditionDataType.DATE -> return evaluateDateCondition(operator, cfg, snapshot, scope, env)
            ConditionDataType.COUNTER -> return evaluateCounterCondition(operator, cfg, scope, env)
            ConditionDataType.UI_ELEMENT_PROPERTY -> {
                if (operator != ConditionOperator.BUTTON_EXISTS &&
                    operator != ConditionOperator.SCREEN_REGION_MATCHES
                ) {
                    return evaluateUiPropertyCondition(operator, cfg, snapshot, scope)
                }
            }
            else -> Unit
        }

        val candidates = collectScopedCandidates(snapshot, cfg, scope)

        // Percentage fallback to device battery when battery percent is supplied and screen doesn't contain explicit %
        if (cfg.dataType == ConditionDataType.PERCENTAGE && isNumericOperator(operator)) {
            val screenPercentHit = evaluateNumericCandidates(candidates, operator, cfg, scope)
            if (screenPercentHit.matched) return screenPercentHit
            val batt = env.batteryPercent?.toDouble()
            if (batt != null) {
                val ok = compareNumbers(batt, operator, cfg.numberA, cfg.numberB)
                return ConditionEvalResult(
                    matched = ok,
                    summary = "Battery ${batt.toInt()}% ${operator.symbol} ${UniversalValueParser.formatAmount(cfg.numberA)} => $ok",
                    updatedScope = scope
                )
            }
            return ConditionEvalResult(false, "No percentage value matched", updatedScope = scope)
        }

        if (isNumericOperator(operator)) {
            return evaluateNumericCandidates(candidates, operator, cfg, scope)
        }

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
                val idQuery = cfg.resourceIdQuery.trim()
                val hit = candidates.firstOrNull { candidate ->
                    val interactiveOrOcr = candidate.isClickable || candidate.fromOcr
                    val textOk = query.isEmpty() || candidate.text.contains(query, ignoreCase = !cfg.caseSensitive)
                    val idOk = idQuery.isEmpty() || candidate.viewId.contains(idQuery, ignoreCase = true)
                    interactiveOrOcr && textOk && idOk
                }
                if (hit != null) {
                    ConditionEvalResult(
                        matched = true,
                        summary = "Button '${hit.text.ifBlank { idQuery.ifBlank { query } }}' exists",
                        matchedCandidate = hit,
                        updatedScope = nextScope(scope, hit, cfg.requireSameContainer)
                    )
                } else {
                    ConditionEvalResult(false, "Button '${query.ifBlank { idQuery }}' not found", updatedScope = scope)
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

            else -> ConditionEvalResult(false, "Unsupported operator $operator", updatedScope = scope)
        }
    }

    private fun evaluateNumericCandidates(
        candidates: List<MatchCandidate>,
        operator: ConditionOperator,
        cfg: BlockConfig,
        scope: ConditionScopeContext
    ): ConditionEvalResult {
        for (candidate in candidates) {
            val values: List<Pair<Double, String>> = when (cfg.dataType) {
                ConditionDataType.COST_FARE_PRICE -> {
                    UniversalValueParser.extractCosts(candidate.text, cfg.currencySymbol)
                        .map { it.amount to it.formatted }
                }
                ConditionDataType.PERCENTAGE -> {
                    UniversalValueParser.extractPercentages(candidate.text)
                        .map { it to "${UniversalValueParser.formatAmount(it)}%" }
                }
                ConditionDataType.OCR_NUMBER -> {
                    if (!candidate.fromOcr) emptyList()
                    else UniversalValueParser.extractPlainNumbers(candidate.text).map { it to UniversalValueParser.formatAmount(it) }
                }
                else -> {
                    UniversalValueParser.extractPlainNumbers(candidate.text)
                        .map { it to UniversalValueParser.formatAmount(it) }
                }
            }

            for ((num, displayVal) in values) {
                if (compareNumbers(num, operator, cfg.numberA, cfg.numberB)) {
                    val targetDesc = if (operator == ConditionOperator.NUMBER_BETWEEN || operator == ConditionOperator.NUMBER_OUTSIDE_RANGE) {
                        "[${UniversalValueParser.formatAmount(minOf(cfg.numberA, cfg.numberB))}..${UniversalValueParser.formatAmount(maxOf(cfg.numberA, cfg.numberB))}]"
                    } else {
                        UniversalValueParser.formatAmount(cfg.numberA)
                    }
                    return ConditionEvalResult(
                        matched = true,
                        summary = "${cfg.dataType.displayName} $displayVal ${operator.symbol} $targetDesc",
                        matchedCandidate = candidate,
                        updatedScope = nextScope(scope, candidate, cfg.requireSameContainer)
                    )
                }
            }
        }
        return ConditionEvalResult(
            matched = false,
            summary = "No ${cfg.dataType.displayName} satisfied ${operator.displayName}",
            updatedScope = scope
        )
    }

    private fun evaluateTimeCondition(
        operator: ConditionOperator,
        cfg: BlockConfig,
        snapshot: ScreenSnapshot,
        scope: ConditionScopeContext,
        env: RuntimeEnvironmentValues
    ): ConditionEvalResult {
        val currentFmt = SimpleDateFormat("HH:mm", Locale.US).format(Date(env.currentTimeMillis))
        val candidateText = if (cfg.textQuery.contains(":")) cfg.textQuery else currentFmt
        val currentMins = UniversalValueParser.parseTimeMinutes(currentFmt) ?: 0
        val targetA = UniversalValueParser.parseTimeMinutes(cfg.textQuery)
            ?: cfg.numberA.toInt()
        val targetB = UniversalValueParser.parseTimeMinutes(cfg.secondaryText)
            ?: cfg.numberB.toInt()

        // Also allow comparing a time found on screen if secondary/textQuery wasn't a range for current time
        val screenTimeMins = collectScopedCandidates(snapshot, cfg, scope)
            .firstNotNullOfOrNull { UniversalValueParser.parseTimeMinutes(it.text) }
        val lhs = if (cfg.dataType == ConditionDataType.TIME && cfg.secondaryText.isNotBlank()) currentMins
        else screenTimeMins ?: currentMins

        val ok = compareNumbers(lhs.toDouble(), operator, targetA.toDouble(), targetB.toDouble())
        return ConditionEvalResult(
            matched = ok,
            summary = "Time ${lhs / 60}:${(lhs % 60).toString().padStart(2, '0')} ${operator.symbol} ${cfg.textQuery.ifBlank { candidateText }} => $ok",
            updatedScope = scope
        )
    }

    private fun evaluateDateCondition(
        operator: ConditionOperator,
        cfg: BlockConfig,
        snapshot: ScreenSnapshot,
        scope: ConditionScopeContext,
        env: RuntimeEnvironmentValues
    ): ConditionEvalResult {
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(env.currentTimeMillis))
        val todayVal = UniversalValueParser.parseDateComparable(todayStr) ?: 0L
        val screenDateVal = collectScopedCandidates(snapshot, cfg, scope)
            .firstNotNullOfOrNull { UniversalValueParser.parseDateComparable(it.text) }
        val lhs = (screenDateVal ?: todayVal).toDouble()
        val a = (UniversalValueParser.parseDateComparable(cfg.textQuery) ?: todayVal).toDouble()
        val b = (UniversalValueParser.parseDateComparable(cfg.secondaryText) ?: todayVal).toDouble()
        val ok = compareNumbers(lhs, operator, a, b)
        return ConditionEvalResult(
            matched = ok,
            summary = "Date ${lhs.toLong()} ${operator.symbol} ${a.toLong()} => $ok",
            updatedScope = scope
        )
    }

    private fun evaluateCounterCondition(
        operator: ConditionOperator,
        cfg: BlockConfig,
        scope: ConditionScopeContext,
        env: RuntimeEnvironmentValues
    ): ConditionEvalResult {
        val ok = compareNumbers(env.counterValue.toDouble(), operator, cfg.numberA, cfg.numberB)
        return ConditionEvalResult(
            matched = ok,
            summary = "Counter ${env.counterValue} ${operator.symbol} ${UniversalValueParser.formatAmount(cfg.numberA)} => $ok",
            updatedScope = scope
        )
    }

    private fun evaluateUiPropertyCondition(
        operator: ConditionOperator,
        cfg: BlockConfig,
        snapshot: ScreenSnapshot,
        scope: ConditionScopeContext
    ): ConditionEvalResult {
        val candidates = collectScopedCandidates(snapshot, cfg, scope).filter { !it.fromOcr }
        val prop = cfg.uiPropertyName.lowercase()
        val hit = candidates.firstOrNull { c ->
            val propMatches = when (prop) {
                "clickable" -> c.isClickable
                "editable" -> c.isEditable
                "scrollable" -> c.isScrollable
                "viewid" -> c.viewId.contains(cfg.resourceIdQuery.ifBlank { cfg.textQuery }, ignoreCase = true)
                else -> c.text.contains(cfg.textQuery, ignoreCase = !cfg.caseSensitive)
            }
            val textMatches = cfg.textQuery.isBlank() || c.text.contains(cfg.textQuery, ignoreCase = !cfg.caseSensitive)
            propMatches && textMatches
        }
        val expectedTrue = operator != ConditionOperator.TEXT_NOT_CONTAINS && operator != ConditionOperator.NUMBER_NOT_EQUALS
        val matched = if (expectedTrue) hit != null else hit == null
        return ConditionEvalResult(
            matched = matched,
            summary = "UI Property '$prop' match => $matched",
            matchedCandidate = hit,
            updatedScope = if (hit != null) nextScope(scope, hit, cfg.requireSameContainer) else scope
        )
    }

    private fun isNumericOperator(op: ConditionOperator): Boolean = op in setOf(
        ConditionOperator.NUMBER_GREATER_THAN,
        ConditionOperator.NUMBER_GREATER_OR_EQUAL,
        ConditionOperator.NUMBER_LESS_THAN,
        ConditionOperator.NUMBER_LESS_OR_EQUAL,
        ConditionOperator.NUMBER_EQUALS,
        ConditionOperator.NUMBER_NOT_EQUALS,
        ConditionOperator.NUMBER_BETWEEN,
        ConditionOperator.NUMBER_OUTSIDE_RANGE
    )

    fun compareNumbers(value: Double, operator: ConditionOperator, a: Double, b: Double): Boolean {
        val low = minOf(a, b)
        val high = maxOf(a, b)
        val eps = 0.0001
        return when (operator) {
            ConditionOperator.NUMBER_GREATER_THAN -> value > a
            ConditionOperator.NUMBER_GREATER_OR_EQUAL -> value >= a - eps
            ConditionOperator.NUMBER_LESS_THAN -> value < a
            ConditionOperator.NUMBER_LESS_OR_EQUAL -> value <= a + eps
            ConditionOperator.NUMBER_EQUALS -> abs(value - a) <= eps
            ConditionOperator.NUMBER_NOT_EQUALS -> abs(value - a) > eps
            ConditionOperator.NUMBER_BETWEEN -> value in (low - eps)..(high + eps)
            ConditionOperator.NUMBER_OUTSIDE_RANGE -> value < low - eps || value > high + eps
            else -> false
        }
    }

    private fun collectScopedCandidates(
        snapshot: ScreenSnapshot,
        cfg: BlockConfig,
        scope: ConditionScopeContext
    ): List<MatchCandidate> {
        val raw = buildList {
            if (cfg.dataType != ConditionDataType.OCR_NUMBER) {
                snapshot.uiNodes.forEach { node ->
                    val txt = node.effectiveText
                    if (txt.isNotBlank() || node.viewIdResourceName.isNotBlank()) {
                        add(
                            MatchCandidate(
                                text = txt,
                                viewId = node.viewIdResourceName,
                                bounds = node.bounds,
                                containerId = node.containerId,
                                isClickable = node.isClickable,
                                isEditable = node.isEditable,
                                isScrollable = node.isScrollable,
                                fromOcr = false
                            )
                        )
                    }
                }
            }
            snapshot.ocrItems.forEach { ocr ->
                if (ocr.text.isNotBlank()) {
                    add(
                        MatchCandidate(
                            text = ocr.text,
                            viewId = "",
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
