package com.df4tech.frameai.domain

import kotlin.math.abs

/** Normalized rect, coordinates 0..1 in upright image space. */
data class NormRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = (right - left).coerceAtLeast(0f)
    val height get() = (bottom - top).coerceAtLeast(0f)
    val centerX get() = (left + right) / 2f
    val centerY get() = (top + bottom) / 2f
    val area get() = width * height
    fun clamped() = NormRect(left.coerceIn(0f, 1f), top.coerceIn(0f, 1f), right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f))
    fun containsFully(o: NormRect, margin: Float = 0f) =
        o.left >= left - margin && o.top >= top - margin && o.right <= right + margin && o.bottom <= bottom + margin
}

data class DetectedSubject(
    val box: NormRect,
    val label: String?,
    val confidence: Float,
    val trackingId: Int? = null,
) {
    fun prominence(): Float {
        val sizeScore = (box.area * 4f).coerceIn(0f, 1f)
        val centrality = 1f - ((abs(box.centerX - 0.5f) + abs(box.centerY - 0.5f)))
        return (confidence * 0.45f + sizeScore * 0.35f + centrality.coerceIn(0f, 1f) * 0.20f)
    }
}

/** Measurable visual features. Null = not reliably measurable. */
data class SceneFeatures(
    val brightness: Float,
    val contrast: Float,
    val edgeDensity: Float,
    val sharpness: Float,
    val colorfulness: Float,
    val horizonY: Float?,
    val horizonTiltDeg: Float?,
    val leftMass: Float,
    val topMass: Float,
    val foregroundRatio: Float,
    val source: String,
    val redMean: Float = 0.45f,
    val greenMean: Float = 0.45f,
    val blueMean: Float = 0.45f,
)

enum class CandidateStyle(val labelId: String) {
    BALANCED("Seimbang"), CINEMATIC("Sinematik"), MINIMALIST("Minimalis")
}

enum class AspectChoice(val label: String, val ratio: Float) {
    RATIO_4_5("4:5", 4f / 5f),
    RATIO_1_1("1:1", 1f),
    RATIO_3_4("3:4", 3f / 4f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f),
}

data class MetricScore(val name: String, val value: Float?, val weight: Float, val confidence: Float)

/** One AI crop recommendation over the captured frame; no camera movement needed. */
data class CompositionCandidate(
    val style: CandidateStyle,
    val crop: NormRect,
    val aspect: AspectChoice,
    val score: Float,
    val metrics: List<MetricScore>,
    val explanation: String,
    val confidence: Float,
    val subjectFullyInside: Boolean,
)

/** Classical enhancement parameters from measured statistics, scaled by intensity. */
data class EnhanceParams(
    val exposureGain: Float,
    val contrastGain: Float,
    val claheClip: Float,
    val saturationGain: Float,
    val redGain: Float,
    val greenGain: Float,
    val blueGain: Float,
    val sharpenAmount: Float,
    val denoiseStrength: Float,
    val straightenDeg: Float,
    val summary: String,
    val vignetteAmount: Float = 0f,
    // v1.3.2 color grade (see ColorGrade): selective vibrance, S-curve
    // amount, teal/orange split tone. 0 = off; scaled by intensity.
    val vibranceAmount: Float = 0f,
    val curveAmount: Float = 0f,
    val splitToneAmount: Float = 0f,
    // v1.5.6 detail adaptif 0..1 (slider Detail di Warna); mengangkat
    // tekstur halus bergerbang noise, bukan unsharp lebar berhalo.
    val detailAmount: Float = 0.55f,
)
