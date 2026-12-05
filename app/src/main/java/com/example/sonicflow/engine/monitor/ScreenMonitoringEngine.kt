package com.example.sonicflow.engine.monitor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import com.example.sonicflow.engine.accessibility.AccessibilityGateway
import com.example.sonicflow.engine.accessibility.DetectionSource
import com.example.sonicflow.engine.accessibility.ScreenSnapshot
import com.example.sonicflow.engine.debug.DebugTelemetryStore
import com.example.sonicflow.engine.debug.OcrMonitorStatus
import com.example.sonicflow.engine.ocr.OcrEngine
import com.example.sonicflow.engine.performance.PerformanceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

interface ScreenSnapshotSource {
    suspend fun captureHybridSnapshot(
        forceOcrRefresh: Boolean = false,
        targetPackageHint: String = ""
    ): ScreenSnapshot
    fun startContinuousOcrMonitoring()
    fun stopContinuousOcrMonitoring()
}

class ScreenMonitoringEngine(
    private val context: Context,
    private val accessibilityGateway: AccessibilityGateway,
    private val ocrEngine: OcrEngine,
    private val performanceManager: PerformanceManager,
    private val telemetryStore: DebugTelemetryStore
) : ScreenSnapshotSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var monitorJob: Job? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private val _isMonitoring = MutableStateFlow(false)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    private val _hasProjection = MutableStateFlow(false)
    val hasProjection: StateFlow<Boolean> = _hasProjection.asStateFlow()

    private val _latestSnapshot = MutableStateFlow(ScreenSnapshot())
    val latestSnapshot: StateFlow<ScreenSnapshot> = _latestSnapshot.asStateFlow()

    @Volatile
    private var lastCaptureLatencyMs: Long = 0L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            telemetryStore.log("WARN", "ScreenMonitor", "MediaProjection stopped by OS or user")
            releaseMediaProjection()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width > 64 && height > 64 && mediaProjection != null) {
                recreateVirtualDisplay(width, height)
            }
        }
    }

    fun attachMediaProjection(projection: MediaProjection) {
        releaseMediaProjection()
        mediaProjection = projection
        val thread = HandlerThread("SonicCaptureThread").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler

        projection.registerCallback(projectionCallback, handler)
        val (w, h, density) = computeScaledMetrics()
        setupVirtualDisplay(projection, w, h, density, handler)
        _hasProjection.value = true
        telemetryStore.update {
            it.copy(
                mediaProjectionActive = true,
                ocrStatus = OcrMonitorStatus.ACTIVE
            )
        }
        telemetryStore.log("INFO", "ScreenMonitor", "MediaProjection attached (${w}x${h})")
    }

    private fun setupVirtualDisplay(
        projection: MediaProjection,
        width: Int,
        height: Int,
        density: Int,
        handler: Handler
    ) {
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r ->
            val startNs = SystemClock.elapsedRealtimeNanos()
            val image = try {
                r.acquireLatestImage()
            } catch (_: Throwable) {
                null
            } ?: return@setOnImageAvailableListener

            try {
                val planes = image.planes
                if (planes.isNotEmpty()) {
                    val buffer = planes[0].buffer
                    val pixelStride = planes[0].pixelStride
                    val rowStride = planes[0].rowStride
                    val rowPadding = rowStride - pixelStride * width
                    val bmpWidth = width + rowPadding / pixelStride
                    val fullBitmap = Bitmap.createBitmap(bmpWidth, height, Bitmap.Config.ARGB_8888)
                    fullBitmap.copyPixelsFromBuffer(buffer)
                    val trimmed = if (bmpWidth != width) {
                        Bitmap.createBitmap(fullBitmap, 0, 0, width, height).also {
                            fullBitmap.recycle()
                        }
                    } else {
                        fullBitmap
                    }
                    lastCaptureLatencyMs = ((SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    ocrEngine.submitLatestFrame(trimmed)
                }
            } catch (t: Throwable) {
                telemetryStore.log("ERROR", "ScreenMonitor", "Frame conversion error: ${t.message}")
            } finally {
                image.close()
            }
        }, handler)

        imageReader = reader
        virtualDisplay = projection.createVirtualDisplay(
            "SonicFlowScreenCapture",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
    }

    private fun recreateVirtualDisplay(rawW: Int, rawH: Int) {
        val proj = mediaProjection ?: return
        val handler = captureHandler ?: return
        val scale = performanceManager.recommendedCaptureScale()
        val w = (rawW * scale).toInt().coerceAtLeast(320)
        val h = (rawH * scale).toInt().coerceAtLeast(320)
        val density = context.resources.displayMetrics.densityDpi
        virtualDisplay?.release()
        imageReader?.close()
        setupVirtualDisplay(proj, w, h, density, handler)
    }

    override fun startContinuousOcrMonitoring() {
        if (_isMonitoring.value) return
        _isMonitoring.value = true
        if (!_hasProjection.value) {
            telemetryStore.update { it.copy(ocrStatus = OcrMonitorStatus.AWAITING_CONSENT) }
        } else {
            telemetryStore.update { it.copy(ocrStatus = OcrMonitorStatus.ACTIVE) }
        }

        monitorJob = scope.launch {
            while (isActive && _isMonitoring.value) {
                val requestedInterval = ocrEngine.config.value.targetIntervalMs
                val effectiveInterval = performanceManager.effectiveOcrInterval(
                    requestedMs = requestedInterval,
                    lastProcessingMs = telemetryStore.state.value.ocrRecognitionLatencyMs
                )
                val throttled = effectiveInterval > requestedInterval
                if (_hasProjection.value) {
                    telemetryStore.update {
                        it.copy(
                            ocrStatus = if (throttled) OcrMonitorStatus.THROTTLED else OcrMonitorStatus.ACTIVE
                        )
                    }
                    ocrEngine.processLatestPendingFrame(lastCaptureLatencyMs)
                }
                delay(effectiveInterval)
            }
        }
    }

    override fun stopContinuousOcrMonitoring() {
        _isMonitoring.value = false
        monitorJob?.cancel()
        monitorJob = null
        ocrEngine.clearPendingFrame()
        telemetryStore.update {
            it.copy(
                ocrStatus = if (_hasProjection.value) OcrMonitorStatus.IDLE else OcrMonitorStatus.IDLE
            )
        }
    }

    fun onDisplayConfigurationChanged() {
        val proj = mediaProjection ?: return
        val handler = captureHandler ?: return
        val (w, h, density) = computeScaledMetrics()
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        setupVirtualDisplay(proj, w, h, density, handler)
        telemetryStore.log("INFO", "ScreenMonitor", "Resized VirtualDisplay after rotation/config change (${w}x${h})")
    }

    /**
     * Hybrid screen capture: reads external Accessibility UI tree first (zero overhead).
     * Combines latest ML Kit OCR items when projection is active or Accessibility yields little text.
     */
    override suspend fun captureHybridSnapshot(
        forceOcrRefresh: Boolean,
        targetPackageHint: String
    ): ScreenSnapshot {
        val accSnapshot = accessibilityGateway.captureUiSnapshot(targetPackageHint)
        if (forceOcrRefresh && _hasProjection.value) {
            ocrEngine.processLatestPendingFrame(lastCaptureLatencyMs)
        }
        val ocrItems = ocrEngine.latestResult.value?.items.orEmpty()
        val source = when {
            accSnapshot.uiNodes.isNotEmpty() && ocrItems.isNotEmpty() -> DetectionSource.HYBRID
            ocrItems.isNotEmpty() -> DetectionSource.OCR
            else -> DetectionSource.ACCESSIBILITY
        }
        val merged = accSnapshot.copy(
            ocrItems = ocrItems,
            source = source
        )
        _latestSnapshot.value = merged
        return merged
    }

    fun releaseMediaProjection() {
        stopContinuousOcrMonitoring()
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        }
        mediaProjection = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        _hasProjection.value = false
        telemetryStore.update {
            it.copy(
                mediaProjectionActive = false,
                ocrStatus = OcrMonitorStatus.IDLE
            )
        }
    }

    private fun computeScaledMetrics(): Triple<Int, Int, Int> {
        val scale = performanceManager.recommendedCaptureScale()
        val wm = context.getSystemService(WindowManager::class.java)
        val (rawW, rawH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
        val w = (rawW * scale).toInt().coerceAtLeast(360)
        val h = (rawH * scale).toInt().coerceAtLeast(640)
        val density = context.resources.displayMetrics.densityDpi
        return Triple(w, h, density)
    }
}
