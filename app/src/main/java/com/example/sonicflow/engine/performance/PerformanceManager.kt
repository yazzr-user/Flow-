package com.example.sonicflow.engine.performance

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.example.sonicflow.data.preferences.PerformanceMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DevicePerformanceSnapshot(
    val mode: PerformanceMode = PerformanceMode.SMART_AUTO,
    val totalRamMb: Long = 4096L,
    val availableRamMb: Long = 2048L,
    val usedAppHeapMb: Long = 32L,
    val isLowMemoryDevice: Boolean = false,
    val isSystemLowMemory: Boolean = false,
    val cpuCores: Int = 8,
    val thermalStatusLabel: String = "Nominal",
    val isOverloaded: Boolean = false,
    val recommendedCaptureScale: Float = 0.75f,
    val batteryImpactEstimate: String = "Low (Idle)"
)

class PerformanceManager(private val context: Context) {
    private val _mode = MutableStateFlow(PerformanceMode.SMART_AUTO)
    val mode: StateFlow<PerformanceMode> = _mode.asStateFlow()

    private val _snapshot = MutableStateFlow(sampleDeviceState(ocrActive = false, clickActive = false))
    val snapshot: StateFlow<DevicePerformanceSnapshot> = _snapshot.asStateFlow()

    fun setMode(mode: PerformanceMode) {
        _mode.value = mode
        refresh(ocrActive = false, clickActive = false)
    }

    fun refresh(ocrActive: Boolean, clickActive: Boolean): DevicePerformanceSnapshot {
        val snap = sampleDeviceState(ocrActive, clickActive)
        _snapshot.value = snap
        return snap
    }

    fun recommendedCaptureScale(): Float {
        val snap = sampleDeviceState(ocrActive = true, clickActive = false)
        return snap.recommendedCaptureScale
    }

    fun effectiveOcrInterval(requestedMs: Long, lastProcessingMs: Long): Long {
        val clampedRequested = requestedMs.coerceIn(10L, 2000L)
        val snap = sampleDeviceState(ocrActive = true, clickActive = false)
        val modeFloor = when (_mode.value) {
            PerformanceMode.ECO -> 400L
            PerformanceMode.BALANCED -> 120L
            PerformanceMode.PERFORMANCE -> 10L
            PerformanceMode.SMART_AUTO -> when {
                snap.isSystemLowMemory || snap.isOverloaded -> 320L
                snap.totalRamMb <= 4300L -> 150L
                else -> 50L
            }
        }
        val processingFloor = if (lastProcessingMs > 0L) (lastProcessingMs + 16L) else 0L
        return maxOf(clampedRequested, modeFloor, processingFloor).coerceAtMost(2000L)
    }

    private fun sampleDeviceState(ocrActive: Boolean, clickActive: Boolean): DevicePerformanceSnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val totalMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1024L)
        val availMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(128L)
        val runtime = Runtime.getRuntime()
        val heapMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)).coerceAtLeast(1L)
        val isLowRam = am?.isLowRamDevice == true || totalMb <= 4300L

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
            when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Nominal"
                PowerManager.THERMAL_STATUS_LIGHT -> "Warm"
                PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
                PowerManager.THERMAL_STATUS_SEVERE,
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Throttled"
                else -> "Nominal"
            }
        } else {
            "Nominal"
        }

        val overloaded = memInfo.lowMemory || availMb < 450L || thermalStatus == "Throttled"
        val scale = when (_mode.value) {
            PerformanceMode.ECO -> 0.50f
            PerformanceMode.BALANCED -> if (isLowRam) 0.60f else 0.75f
            PerformanceMode.PERFORMANCE -> if (overloaded) 0.70f else 1.0f
            PerformanceMode.SMART_AUTO -> when {
                overloaded -> 0.50f
                isLowRam -> 0.60f
                else -> 0.80f
            }
        }

        val batteryEstimate = when {
            !ocrActive && !clickActive -> "Minimal (Idle)"
            ocrActive && _mode.value == PerformanceMode.PERFORMANCE -> "High (Continuous OCR + Display Capture)"
            ocrActive -> "Moderate (Adaptive OCR + Accessibility)"
            clickActive -> "Low-Moderate (Gesture Scheduler)"
            else -> "Low"
        }

        return DevicePerformanceSnapshot(
            mode = _mode.value,
            totalRamMb = totalMb,
            availableRamMb = availMb,
            usedAppHeapMb = heapMb,
            isLowMemoryDevice = isLowRam,
            isSystemLowMemory = memInfo.lowMemory,
            cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            thermalStatusLabel = thermalStatus,
            isOverloaded = overloaded,
            recommendedCaptureScale = scale,
            batteryImpactEstimate = batteryEstimate
        )
    }
}
