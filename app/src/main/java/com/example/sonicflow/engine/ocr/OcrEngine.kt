package com.example.sonicflow.engine.ocr

import android.graphics.Bitmap
import android.os.SystemClock
import com.example.sonicflow.engine.debug.DebugTelemetryStore
import com.example.sonicflow.engine.debug.OcrDetectedItem
import com.example.sonicflow.engine.debug.ScreenRect
import com.example.sonicflow.model.NormalizedRegion
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

class OcrEngine(
    private val telemetryStore: DebugTelemetryStore
) {
    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val isProcessing = AtomicBoolean(false)
    private val latestPendingFrame = AtomicReference<Bitmap?>(null)
    private var lastNormalizedHash: Int = 0

    private val _config = MutableStateFlow(OcrMonitorConfig())
    val config: StateFlow<OcrMonitorConfig> = _config.asStateFlow()

    private val _history = MutableStateFlow<List<OcrSnapshotResult>>(emptyList())
    val history: StateFlow<List<OcrSnapshotResult>> = _history.asStateFlow()

    private val _latestResult = MutableStateFlow<OcrSnapshotResult?>(null)
    val latestResult: StateFlow<OcrSnapshotResult?> = _latestResult.asStateFlow()

    fun updateConfig(transform: (OcrMonitorConfig) -> OcrMonitorConfig) {
        _config.update { current ->
            val next = transform(current)
            next.copy(
                targetIntervalMs = next.targetIntervalMs.coerceIn(10L, 2000L),
                confidenceThreshold = next.confidenceThreshold.coerceIn(0f, 1f)
            )
        }
        telemetryStore.update { it.copy(requestedOcrIntervalMs = _config.value.targetIntervalMs) }
    }

    /**
     * Latest-frame submission: replaces any unconsumed older bitmap immediately and recycles it
     * to prevent memory growth on 4GB RAM devices like Realme 8 5G.
     */
    fun submitLatestFrame(bitmap: Bitmap) {
        val previous = latestPendingFrame.getAndSet(bitmap)
        if (previous != null && previous !== bitmap && !previous.isRecycled) {
            previous.recycle()
        }
    }

    /**
     * Drains only the most recent pending frame and runs non-overlapping ML Kit OCR.
     * Never queues frames or overlaps recognitions.
     */
    suspend fun processLatestPendingFrame(captureLatencyMs: Long): OcrSnapshotResult? {
        if (!isProcessing.compareAndSet(false, true)) {
            return null
        }
        val frame = latestPendingFrame.getAndSet(null)
        if (frame == null || frame.isRecycled) {
            isProcessing.set(false)
            return null
        }

        val currentConfig = _config.value
        var croppedBitmap: Bitmap? = null
        return try {
            val startNs = SystemClock.elapsedRealtimeNanos()
            val targetBitmap = cropToRegionIfNeeded(frame, currentConfig.region).also {
                if (it !== frame) croppedBitmap = it
            }
            val offsetX = if (currentConfig.region.isFullScreen) 0f else currentConfig.region.left * frame.width
            val offsetY = if (currentConfig.region.isFullScreen) 0f else currentConfig.region.top * frame.height

            val visionText = recognizeBitmap(targetBitmap)
            val recognitionMs = ((SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val result = buildResult(
                visionText = visionText,
                offsetX = offsetX,
                offsetY = offsetY,
                captureLatencyMs = captureLatencyMs,
                recognitionLatencyMs = recognitionMs,
                config = currentConfig
            )

            if (!result.duplicateSkipped) {
                _latestResult.value = result
                _history.update { prev -> (listOf(result) + prev).take(30) }
                telemetryStore.update {
                    it.copy(
                        ocrDetectedText = result.fullText,
                        ocrItems = result.items,
                        ocrCaptureLatencyMs = captureLatencyMs,
                        ocrRecognitionLatencyMs = recognitionMs,
                        actualOcrIntervalMs = result.totalCycleMs
                    )
                }
            } else {
                telemetryStore.update {
                    it.copy(
                        ocrCaptureLatencyMs = captureLatencyMs,
                        ocrRecognitionLatencyMs = recognitionMs,
                        actualOcrIntervalMs = result.totalCycleMs
                    )
                }
            }
            result
        } catch (t: Throwable) {
            telemetryStore.log("ERROR", "OcrEngine", "OCR failed: ${t.message}")
            null
        } finally {
            if (croppedBitmap != null && croppedBitmap !== frame && !croppedBitmap!!.isRecycled) {
                croppedBitmap!!.recycle()
            }
            if (!frame.isRecycled) {
                frame.recycle()
            }
            isProcessing.set(false)
        }
    }

    suspend fun recognizeSingleBitmap(
        bitmap: Bitmap,
        captureLatencyMs: Long = 0L
    ): OcrSnapshotResult {
        val currentConfig = _config.value
        val startNs = SystemClock.elapsedRealtimeNanos()
        val visionText = recognizeBitmap(bitmap)
        val recognitionMs = ((SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000L).coerceAtLeast(1L)
        val result = buildResult(
            visionText = visionText,
            offsetX = 0f,
            offsetY = 0f,
            captureLatencyMs = captureLatencyMs,
            recognitionLatencyMs = recognitionMs,
            config = currentConfig.copy(filterDuplicates = false)
        )
        _latestResult.value = result
        _history.update { prev -> (listOf(result) + prev).take(30) }
        telemetryStore.update {
            it.copy(
                ocrDetectedText = result.fullText,
                ocrItems = result.items,
                ocrCaptureLatencyMs = captureLatencyMs,
                ocrRecognitionLatencyMs = recognitionMs,
                actualOcrIntervalMs = result.totalCycleMs
            )
        }
        return result
    }

    private fun cropToRegionIfNeeded(source: Bitmap, region: NormalizedRegion): Bitmap {
        if (region.isFullScreen) return source
        val left = (region.left.coerceIn(0f, 0.95f) * source.width).roundToInt()
        val top = (region.top.coerceIn(0f, 0.95f) * source.height).roundToInt()
        val right = (region.right.coerceIn(region.left + 0.05f, 1f) * source.width).roundToInt()
        val bottom = (region.bottom.coerceIn(region.top + 0.05f, 1f) * source.height).roundToInt()
        val w = (right - left).coerceAtLeast(16)
        val h = (bottom - top).coerceAtLeast(16)
        return Bitmap.createBitmap(source, left, top, w, h)
    }

    private suspend fun recognizeBitmap(bitmap: Bitmap): Text = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            .addOnFailureListener { e ->
                if (cont.isActive) cont.resumeWithException(e)
            }
    }

    private fun buildResult(
        visionText: Text,
        offsetX: Float,
        offsetY: Float,
        captureLatencyMs: Long,
        recognitionLatencyMs: Long,
        config: OcrMonitorConfig
    ): OcrSnapshotResult {
        val items = mutableListOf<OcrDetectedItem>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val conf = line.confidence.takeIf { it > 0f } ?: 0.9f
                if (conf < config.confidenceThreshold) continue
                val box = line.boundingBox ?: block.boundingBox
                val rect = if (box != null) {
                    ScreenRect(
                        left = box.left.toFloat() + offsetX,
                        top = box.top.toFloat() + offsetY,
                        right = box.right.toFloat() + offsetX,
                        bottom = box.bottom.toFloat() + offsetY
                    )
                } else {
                    ScreenRect(offsetX, offsetY, offsetX + 100f, offsetY + 40f)
                }
                val textStr = line.text.trim()
                if (textStr.isNotEmpty()) {
                    items.add(
                        OcrDetectedItem(
                            text = textStr,
                            bounds = rect,
                            confidence = conf,
                            extractedNumbers = OcrTextExtractor.extractNumbers(textStr),
                            extractedCurrencies = OcrTextExtractor.extractCurrencies(textStr)
                        )
                    )
                }
            }
        }

        val fullText = items.joinToString("\n") { it.text }
        val normalizedHash = fullText.trim().lowercase().hashCode()
        val duplicateSkipped = config.filterDuplicates &&
            fullText.isNotBlank() &&
            normalizedHash == lastNormalizedHash
        if (!duplicateSkipped) {
            lastNormalizedHash = normalizedHash
        }

        return OcrSnapshotResult(
            timestampMs = System.currentTimeMillis(),
            fullText = fullText,
            items = items,
            captureLatencyMs = captureLatencyMs,
            recognitionLatencyMs = recognitionLatencyMs,
            totalCycleMs = captureLatencyMs + recognitionLatencyMs,
            extractedNumbers = OcrTextExtractor.extractNumbers(fullText),
            extractedCurrencies = OcrTextExtractor.extractCurrencies(fullText),
            matchedKeywords = OcrTextExtractor.matchesKeywords(fullText, config.keywords, config.caseSensitive),
            regexMatched = OcrTextExtractor.matchesRegex(fullText, config.regexPattern, config.caseSensitive),
            duplicateSkipped = duplicateSkipped
        )
    }

    fun clearPendingFrame() {
        latestPendingFrame.getAndSet(null)?.let {
            if (!it.isRecycled) it.recycle()
        }
        lastNormalizedHash = 0
    }

    fun clearHistory() {
        _history.value = emptyList()
        _latestResult.value = null
        lastNormalizedHash = 0
    }
}
