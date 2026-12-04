package com.example.sonicflow.engine.ocr

import com.example.sonicflow.engine.debug.OcrDetectedItem
import com.example.sonicflow.model.NormalizedRegion

data class OcrMonitorConfig(
    val targetIntervalMs: Long = 250L, // 10ms .. 2000ms
    val confidenceThreshold: Float = 0.55f,
    val caseSensitive: Boolean = false,
    val filterDuplicates: Boolean = true,
    val region: NormalizedRegion = NormalizedRegion(),
    val keywords: List<String> = emptyList(),
    val regexPattern: String = ""
)

data class OcrSnapshotResult(
    val timestampMs: Long,
    val fullText: String,
    val items: List<OcrDetectedItem>,
    val captureLatencyMs: Long,
    val recognitionLatencyMs: Long,
    val totalCycleMs: Long,
    val extractedNumbers: List<Double>,
    val extractedCurrencies: List<String>,
    val matchedKeywords: List<String>,
    val regexMatched: Boolean,
    val duplicateSkipped: Boolean = false
)

object OcrTextExtractor {
    private val currencyRegex = Regex("""([₹$€£¥]\s?\d+(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?\s?(?:INR|USD|EUR|Rs\.?))""", RegexOption.IGNORE_CASE)
    private val numberRegex = Regex("""-?\d+(?:[.,]\d+)?""")

    fun extractCurrencies(text: String): List<String> {
        return currencyRegex.findAll(text).map { it.value.trim() }.distinct().toList()
    }

    fun extractNumbers(text: String): List<Double> {
        return numberRegex.findAll(text)
            .mapNotNull { it.value.replace(",", "").toDoubleOrNull() }
            .toList()
    }

    fun matchesKeywords(
        text: String,
        keywords: List<String>,
        caseSensitive: Boolean
    ): List<String> {
        if (keywords.isEmpty()) return emptyList()
        return keywords.filter { kw ->
            kw.isNotBlank() && text.contains(kw, ignoreCase = !caseSensitive)
        }
    }

    fun matchesRegex(text: String, pattern: String, caseSensitive: Boolean): Boolean {
        if (pattern.isBlank()) return false
        return runCatching {
            val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex(pattern, options).containsMatchIn(text)
        }.getOrDefault(false)
    }
}
