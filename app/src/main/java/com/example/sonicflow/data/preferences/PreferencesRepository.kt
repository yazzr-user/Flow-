package com.example.sonicflow.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.sonicDataStore: DataStore<Preferences> by preferencesDataStore(name = "sonic_flow_prefs")

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class AccentTheme(val displayName: String) {
    SONIC_CYAN("Sonic Cyan"),
    EMERALD_PULSE("Emerald Pulse"),
    AMBER_VOLT("Amber Volt"),
    CRIMSON_OPS("Crimson Ops")
}

enum class ButtonCornerStyle(val displayName: String, val radiusDp: Int) {
    SHARP("Precision Sharp", 6),
    ROUNDED("Modern Rounded", 14),
    PILL("Sonic Pill", 28)
}

enum class PerformanceMode(val displayName: String, val summary: String) {
    ECO("ECO", "Minimal CPU & RAM, throttled OCR (350ms+ floor)"),
    BALANCED("BALANCED", "Smooth monitoring & adaptive resource balance"),
    PERFORMANCE("PERFORMANCE", "Fastest allowed scheduling & capture cadence"),
    SMART_AUTO("SMART AUTO", "Auto-scales based on live RAM & frame latency")
}

enum class FloatingShape(val displayName: String) {
    PILL("Pill"),
    ROUNDED_CARD("Rounded Card"),
    COMPACT_ORB("Compact Orb")
}

data class FloatingPanelConfig(
    val enabled: Boolean = false,
    val compactMode: Boolean = false,
    val scale: Float = 1.0f,
    val opacity: Float = 0.92f,
    val shape: FloatingShape = FloatingShape.ROUNDED_CARD,
    val accentColorIndex: Int = 0,
    val posX: Int = 24,
    val posY: Int = 280,
    val showStartPause: Boolean = true,
    val showStop: Boolean = true,
    val showEmergencyStop: Boolean = true,
    val showTelemetry: Boolean = true
)

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentTheme: AccentTheme = AccentTheme.SONIC_CYAN,
    val fontScale: Float = 1.0f,
    val buttonCornerStyle: ButtonCornerStyle = ButtonCornerStyle.ROUNDED,
    val performanceMode: PerformanceMode = PerformanceMode.SMART_AUTO,
    val testModeEnabled: Boolean = false,
    val masterAutomationEnabled: Boolean = false,
    val activeWorkflowId: String = "example_offer_50_pellamedu",
    val selectedTargetPackage: String = "",
    val selectedTargetAppName: String = "Any Active App",
    val floatingConfig: FloatingPanelConfig = FloatingPanelConfig()
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_THEME = stringPreferencesKey("accent_theme")
        val FONT_SCALE = floatPreferencesKey("font_scale")
        val BUTTON_STYLE = stringPreferencesKey("button_style")
        val PERFORMANCE_MODE = stringPreferencesKey("performance_mode")
        val TEST_MODE = booleanPreferencesKey("test_mode")
        val MASTER_ENABLED = booleanPreferencesKey("master_enabled")
        val ACTIVE_WORKFLOW_ID = stringPreferencesKey("active_workflow_id")
        val TARGET_PACKAGE = stringPreferencesKey("target_package")
        val TARGET_APP_NAME = stringPreferencesKey("target_app_name")

        val FLOAT_ENABLED = booleanPreferencesKey("float_enabled")
        val FLOAT_COMPACT = booleanPreferencesKey("float_compact")
        val FLOAT_SCALE = floatPreferencesKey("float_scale")
        val FLOAT_OPACITY = floatPreferencesKey("float_opacity")
        val FLOAT_SHAPE = stringPreferencesKey("float_shape")
        val FLOAT_COLOR_IDX = intPreferencesKey("float_color_idx")
        val FLOAT_POS_X = intPreferencesKey("float_pos_x")
        val FLOAT_POS_Y = intPreferencesKey("float_pos_y")
        val FLOAT_SHOW_START = booleanPreferencesKey("float_show_start")
        val FLOAT_SHOW_STOP = booleanPreferencesKey("float_show_stop")
        val FLOAT_SHOW_ESTOP = booleanPreferencesKey("float_show_estop")
        val FLOAT_SHOW_TELEM = booleanPreferencesKey("float_show_telem")
    }

    val preferences: Flow<AppPreferences> = context.sonicDataStore.data.map { prefs ->
        AppPreferences(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
            accentTheme = prefs[Keys.ACCENT_THEME]?.let { runCatching { AccentTheme.valueOf(it) }.getOrNull() } ?: AccentTheme.SONIC_CYAN,
            fontScale = (prefs[Keys.FONT_SCALE] ?: 1.0f).coerceIn(0.85f, 1.3f),
            buttonCornerStyle = prefs[Keys.BUTTON_STYLE]?.let { runCatching { ButtonCornerStyle.valueOf(it) }.getOrNull() } ?: ButtonCornerStyle.ROUNDED,
            performanceMode = prefs[Keys.PERFORMANCE_MODE]?.let { runCatching { PerformanceMode.valueOf(it) }.getOrNull() } ?: PerformanceMode.SMART_AUTO,
            testModeEnabled = prefs[Keys.TEST_MODE] ?: false,
            masterAutomationEnabled = prefs[Keys.MASTER_ENABLED] ?: false,
            activeWorkflowId = prefs[Keys.ACTIVE_WORKFLOW_ID] ?: "example_offer_50_pellamedu",
            selectedTargetPackage = prefs[Keys.TARGET_PACKAGE] ?: "",
            selectedTargetAppName = prefs[Keys.TARGET_APP_NAME] ?: "Any Active App",
            floatingConfig = FloatingPanelConfig(
                enabled = prefs[Keys.FLOAT_ENABLED] ?: false,
                compactMode = prefs[Keys.FLOAT_COMPACT] ?: false,
                scale = (prefs[Keys.FLOAT_SCALE] ?: 1.0f).coerceIn(0.75f, 1.35f),
                opacity = (prefs[Keys.FLOAT_OPACITY] ?: 0.92f).coerceIn(0.35f, 1.0f),
                shape = prefs[Keys.FLOAT_SHAPE]?.let { runCatching { FloatingShape.valueOf(it) }.getOrNull() } ?: FloatingShape.ROUNDED_CARD,
                accentColorIndex = prefs[Keys.FLOAT_COLOR_IDX] ?: 0,
                posX = prefs[Keys.FLOAT_POS_X] ?: 24,
                posY = prefs[Keys.FLOAT_POS_Y] ?: 280,
                showStartPause = prefs[Keys.FLOAT_SHOW_START] ?: true,
                showStop = prefs[Keys.FLOAT_SHOW_STOP] ?: true,
                showEmergencyStop = prefs[Keys.FLOAT_SHOW_ESTOP] ?: true,
                showTelemetry = prefs[Keys.FLOAT_SHOW_TELEM] ?: true
            )
        )
    }

    suspend fun updateThemeMode(mode: ThemeMode) = context.sonicDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    suspend fun updateAccentTheme(theme: AccentTheme) = context.sonicDataStore.edit { it[Keys.ACCENT_THEME] = theme.name }
    suspend fun updateFontScale(scale: Float) = context.sonicDataStore.edit { it[Keys.FONT_SCALE] = scale.coerceIn(0.85f, 1.3f) }
    suspend fun updateButtonStyle(style: ButtonCornerStyle) = context.sonicDataStore.edit { it[Keys.BUTTON_STYLE] = style.name }
    suspend fun updatePerformanceMode(mode: PerformanceMode) = context.sonicDataStore.edit { it[Keys.PERFORMANCE_MODE] = mode.name }
    suspend fun updateTestMode(enabled: Boolean) = context.sonicDataStore.edit { it[Keys.TEST_MODE] = enabled }
    suspend fun updateMasterEnabled(enabled: Boolean) = context.sonicDataStore.edit { it[Keys.MASTER_ENABLED] = enabled }
    suspend fun updateActiveWorkflow(id: String) = context.sonicDataStore.edit { it[Keys.ACTIVE_WORKFLOW_ID] = id }
    suspend fun updateTargetApp(packageName: String, appName: String) = context.sonicDataStore.edit {
        it[Keys.TARGET_PACKAGE] = packageName
        it[Keys.TARGET_APP_NAME] = appName
    }

    suspend fun updateFloatingConfig(transform: (FloatingPanelConfig) -> FloatingPanelConfig) {
        context.sonicDataStore.edit { prefs ->
            val current = FloatingPanelConfig(
                enabled = prefs[Keys.FLOAT_ENABLED] ?: false,
                compactMode = prefs[Keys.FLOAT_COMPACT] ?: false,
                scale = prefs[Keys.FLOAT_SCALE] ?: 1.0f,
                opacity = prefs[Keys.FLOAT_OPACITY] ?: 0.92f,
                shape = prefs[Keys.FLOAT_SHAPE]?.let { runCatching { FloatingShape.valueOf(it) }.getOrNull() } ?: FloatingShape.ROUNDED_CARD,
                accentColorIndex = prefs[Keys.FLOAT_COLOR_IDX] ?: 0,
                posX = prefs[Keys.FLOAT_POS_X] ?: 24,
                posY = prefs[Keys.FLOAT_POS_Y] ?: 280,
                showStartPause = prefs[Keys.FLOAT_SHOW_START] ?: true,
                showStop = prefs[Keys.FLOAT_SHOW_STOP] ?: true,
                showEmergencyStop = prefs[Keys.FLOAT_SHOW_ESTOP] ?: true,
                showTelemetry = prefs[Keys.FLOAT_SHOW_TELEM] ?: true
            )
            val next = transform(current)
            prefs[Keys.FLOAT_ENABLED] = next.enabled
            prefs[Keys.FLOAT_COMPACT] = next.compactMode
            prefs[Keys.FLOAT_SCALE] = next.scale
            prefs[Keys.FLOAT_OPACITY] = next.opacity
            prefs[Keys.FLOAT_SHAPE] = next.shape.name
            prefs[Keys.FLOAT_COLOR_IDX] = next.accentColorIndex
            prefs[Keys.FLOAT_POS_X] = next.posX
            prefs[Keys.FLOAT_POS_Y] = next.posY
            prefs[Keys.FLOAT_SHOW_START] = next.showStartPause
            prefs[Keys.FLOAT_SHOW_STOP] = next.showStop
            prefs[Keys.FLOAT_SHOW_ESTOP] = next.showEmergencyStop
            prefs[Keys.FLOAT_SHOW_TELEM] = next.showTelemetry
        }
    }
}
