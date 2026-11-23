package page.kelp.ui

import androidx.compose.runtime.compositionLocalOf
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpStrings
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Snapshot of the active UI density & viewport calculation for diagnostics and Settings display.
 */
data class UiScaleDiagnostics(
    val physicalWidthPx: Int,
    val physicalHeightPx: Int,
    val systemDensity: Float,
    val detectedOsHiDpiFactor: Float,
    val appliedDensityFactor: Float,
    val effectiveDensity: Float,
    val effectiveFontScale: Float,
    val logicalWidthDp: Int,
    val logicalHeightDp: Int,
    val isAutoMode: Boolean
) {
    val effectivePercent: Int
        get() = (appliedDensityFactor * 100f).roundToInt()

    fun summaryLabel(strings: KelpStrings = KelpI18n.current): String =
        strings.uiScaleDiagnosticsSummary(
            physW = physicalWidthPx,
            physH = physicalHeightPx,
            effectivePct = effectivePercent,
            logW = logicalWidthDp,
            logH = logicalHeightDp
        )

    val summaryLabel: String
        get() = summaryLabel(KelpI18n.current)
}

val LocalUiScaleDiagnostics = compositionLocalOf<UiScaleDiagnostics?> { null }

/**
 * Pure, deterministic UI scaling calculator shared across Desktop (Linux HiDPI / 4K / QHD / FHD)
 * and Android TV (canonical 960×540 dp normalization + user override).
 *
 * Designed to be evaluated in an outer `BoxWithConstraints` BEFORE overriding `LocalDensity`
 * so layout measurement never forms a feedback loop.
 */
object UiScaleCalculator {

    private const val DESKTOP_REF_WIDTH_DP = 1920f
    private const val DESKTOP_REF_HEIGHT_DP = 1080f

    private const val TV_REF_WIDTH_DP = 960f
    private const val TV_REF_HEIGHT_DP = 540f

    fun computeDesktopScale(
        viewportWidthDp: Float,
        viewportHeightDp: Float,
        systemDensity: Float,
        systemFontScale: Float,
        detectedLinuxHiDpiFactor: Float = 1f,
        autoUiScale: Boolean = true,
        uiScalePercent: Int = 100,
        fontScalePercent: Int = 100
    ): UiScaleDiagnostics {
        val safeSysDensity = systemDensity.coerceIn(0.5f, 6f)
        val safeSysFontScale = systemFontScale.coerceIn(0.5f, 3f)
        val safeVpW = viewportWidthDp.coerceAtLeast(320f)
        val safeVpH = viewportHeightDp.coerceAtLeast(240f)

        val physW = (safeVpW * safeSysDensity).roundToInt().coerceAtLeast(1)
        val physH = (safeVpH * safeSysDensity).roundToInt().coerceAtLeast(1)

        // Never double-scale when the OS / AWT runtime is already applying HiDPI scaling (> 1.05x)
        val effectiveOsHint = if (safeSysDensity <= 1.05f) {
            detectedLinuxHiDpiFactor.coerceIn(1f, 3f)
        } else {
            1f
        }

        val appliedFactor = if (autoUiScale) {
            val viewportAutoFactor = if (safeVpW > 1960f || safeVpH > 1120f) {
                min(safeVpW / DESKTOP_REF_WIDTH_DP, safeVpH / DESKTOP_REF_HEIGHT_DP)
                    .coerceIn(1f, 2.75f)
            } else {
                1f
            }
            max(effectiveOsHint, viewportAutoFactor).coerceIn(0.85f, 2.75f)
        } else {
            (uiScalePercent / 100f).coerceIn(0.70f, 2.75f)
        }

        val effectiveDensity = (safeSysDensity * appliedFactor).coerceIn(0.5f, 6f)
        val fontMultiplier = (fontScalePercent / 100f).coerceIn(0.75f, 1.50f)
        val effectiveFontScale = (safeSysFontScale * fontMultiplier).coerceIn(0.6f, 2.5f)

        val logicalW = (physW / effectiveDensity).roundToInt().coerceAtLeast(1)
        val logicalH = (physH / effectiveDensity).roundToInt().coerceAtLeast(1)

        return UiScaleDiagnostics(
            physicalWidthPx = physW,
            physicalHeightPx = physH,
            systemDensity = safeSysDensity,
            detectedOsHiDpiFactor = effectiveOsHint,
            appliedDensityFactor = appliedFactor,
            effectiveDensity = effectiveDensity,
            effectiveFontScale = effectiveFontScale,
            logicalWidthDp = logicalW,
            logicalHeightDp = logicalH,
            isAutoMode = autoUiScale
        )
    }

    fun computeAndroidTvScale(
        viewportWidthDp: Float,
        viewportHeightDp: Float,
        systemDensity: Float,
        systemFontScale: Float,
        autoUiScale: Boolean = true,
        uiScalePercent: Int = 100,
        fontScalePercent: Int = 100
    ): UiScaleDiagnostics {
        val safeSysDensity = systemDensity.coerceIn(0.5f, 6f)
        val safeSysFontScale = systemFontScale.coerceIn(0.5f, 3f)
        val safeVpW = viewportWidthDp.coerceAtLeast(320f)
        val safeVpH = viewportHeightDp.coerceAtLeast(240f)

        val physW = (safeVpW * safeSysDensity).roundToInt().coerceAtLeast(1)
        val physH = (safeVpH * safeSysDensity).roundToInt().coerceAtLeast(1)

        val appliedFactor = if (autoUiScale) {
            when {
                // Uncertified Android TV box / tablet reporting non-TV density (e.g. 1920x1080 dp at 1.0x)
                safeVpW > 1060f && safeVpH > 600f -> {
                    min(safeVpW / TV_REF_WIDTH_DP, safeVpH / TV_REF_HEIGHT_DP).coerceIn(1f, 2.5f)
                }
                // Abnormally zoomed-in display
                safeVpW < 820f && safeVpH < 460f -> {
                    max(safeVpW / TV_REF_WIDTH_DP, safeVpH / TV_REF_HEIGHT_DP).coerceIn(0.75f, 1f)
                }
                // Standard certified Android TV (720p / 1080p / 4K normalized to 960x540 dp by OS)
                else -> 1f
            }
        } else {
            (uiScalePercent / 100f).coerceIn(0.75f, 1.60f)
        }

        val effectiveDensity = (safeSysDensity * appliedFactor).coerceIn(0.5f, 6f)
        val fontMultiplier = (fontScalePercent / 100f).coerceIn(0.80f, 1.40f)
        val effectiveFontScale = (safeSysFontScale * fontMultiplier).coerceIn(0.6f, 2.5f)

        val logicalW = (physW / effectiveDensity).roundToInt().coerceAtLeast(1)
        val logicalH = (physH / effectiveDensity).roundToInt().coerceAtLeast(1)

        return UiScaleDiagnostics(
            physicalWidthPx = physW,
            physicalHeightPx = physH,
            systemDensity = safeSysDensity,
            detectedOsHiDpiFactor = 1f,
            appliedDensityFactor = appliedFactor,
            effectiveDensity = effectiveDensity,
            effectiveFontScale = effectiveFontScale,
            logicalWidthDp = logicalW,
            logicalHeightDp = logicalH,
            isAutoMode = autoUiScale
        )
    }
}
