package com.df4tech.frameai.core.composition

import com.df4tech.frameai.domain.*
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

object AestheticScoringEngine {
    val weights = linkedMapOf(
        "balance" to 0.20f, "placement" to 0.20f, "leadingLines" to 0.15f,
        "lighting" to 0.15f, "depth" to 0.15f, "negativeSpace" to 0.10f, "horizon" to 0.05f,
    )

    /** Weighted score 0..100; missing metrics redistribute weight, never count as perfect. */
    fun score(metrics: List<MetricScore>): Float {
        val valid = metrics.filter { it.value != null }
        if (valid.isEmpty()) return 0f
        val totalW = valid.sumOf { it.weight.toDouble() }.toFloat()
        if (totalW <= 0f) return 0f
        val s = valid.sumOf { ((it.value ?: 0f).coerceIn(0f, 1f) * it.weight).toDouble() }.toFloat() / totalW
        return (s * 100f).coerceIn(0f, 100f)
    }
}

/**
 * AI crop over an already-captured frame (v1.2 direction: the user never
 * moves the camera; the crop IS the composition). Pure geometry so it is
 * unit-testable: normalized coordinates, pixel aspect honoured via
 * [imageAspect] = imageWidth / imageHeight.
 */
object CropEngine {

    /** Largest crop of [aspect] that fits the frame, as (width, height) normalized. */
    fun maxCropSize(imageAspect: Float, aspect: AspectChoice): Pair<Float, Float> {
        val normRatio = aspect.ratio / imageAspect.coerceAtLeast(0.01f) // cropW/cropH in normalized space
        return if (normRatio >= 1f) 1f to (1f / normRatio) else normRatio to 1f
    }

    /** Crop size for a desired subject width share, clamped to frame + subject fit. */
    fun cropSize(
        subject: NormRect, imageAspect: Float, aspect: AspectChoice, subjectWidthShare: Float,
    ): Pair<Float, Float> {
        val normRatio = aspect.ratio / imageAspect.coerceAtLeast(0.01f)
        val (maxW, maxH) = maxCropSize(imageAspect, aspect)
        // Desired size from subject share, but never smaller than the subject
        // itself (with a small breathing margin) when the frame allows it.
        var w = subject.width / subjectWidthShare.coerceIn(0.1f, 0.95f)
        w = max(w, subject.width * 1.08f)
        w = max(w, subject.height * 1.08f * normRatio)
        w = w.coerceIn(min(0.2f, maxW), maxW)
        var h = w / normRatio
        if (h > maxH) { h = maxH; w = h * normRatio }
        return w to h
    }

    /** Place a crop of size (w,h) so the subject sits at (tx,ty) inside it, clamped to frame. */
    fun place(subject: NormRect, w: Float, h: Float, tx: Float, ty: Float): NormRect {
        var left = (subject.centerX - w * tx).coerceIn(0f, (1f - w).coerceAtLeast(0f))
        var top = (subject.centerY - h * ty).coerceIn(0f, (1f - h).coerceAtLeast(0f))
        // If the crop is big enough to contain the subject, shift it so it
        // actually does — target placement must never clip the subject edge.
        if (w >= subject.width) left = left.coerceIn(
            max(0f, subject.right - w), min(subject.left, (1f - w).coerceAtLeast(0f)))
        if (h >= subject.height) top = top.coerceIn(
            max(0f, subject.bottom - h), min(subject.top, (1f - h).coerceAtLeast(0f)))
        return NormRect(left, top, left + w, top + h).clamped()
    }

    private fun gauss(x: Float, target: Float, sigma: Float): Float {
        val d = (x - target) / sigma
        return exp(-0.5f * d * d)
    }

    /** Metrics of an actual crop: placement measured inside the crop, not the full frame. */
    fun metrics(
        subject: DetectedSubject?, crop: NormRect, f: SceneFeatures,
        style: CandidateStyle, targetTx: Float, targetTy: Float,
    ): List<MetricScore> {
        val w = AestheticScoringEngine.weights
        val balance = 1f - abs(f.leftMass - 0.5f) * 1.4f - abs(f.topMass - 0.5f) * 0.6f
        val placement = subject?.let {
            val sx = if (crop.width > 0f) (it.box.centerX - crop.left) / crop.width else 0.5f
            val sy = if (crop.height > 0f) (it.box.centerY - crop.top) / crop.height else 0.5f
            (gauss(sx, targetTx, 0.20f) + gauss(sy, targetTy, 0.20f)) / 2f
        }
        val leading = (f.edgeDensity * 1.6f).coerceIn(0f, 1f) * if (f.horizonY != null) 1f else 0.7f
        val lighting = gauss(f.brightness, 0.45f, 0.28f) * 0.6f + gauss(f.contrast, 0.35f, 0.25f) * 0.4f
        val depth = (f.foregroundRatio * 1.8f).coerceIn(0f, 1f) * 0.6f + (if (subject != null) 0.4f else 0f)
        val negSpace = subject?.let {
            val free = (1f - it.box.area / max(0.01f, crop.area)).coerceIn(0f, 1f)
            when (style) {
                CandidateStyle.MINIMALIST -> gauss(free, 0.80f, 0.18f)
                CandidateStyle.CINEMATIC -> gauss(free, 0.68f, 0.20f)
                CandidateStyle.BALANCED -> gauss(free, 0.55f, 0.22f)
            }
        }
        val horizon = f.horizonTiltDeg?.let { (1f - (abs(it) / 12f)).coerceIn(0f, 1f) }
        fun m(name: String, v: Float?, conf: Float) =
            MetricScore(name, v?.coerceIn(0f, 1f), w[name] ?: 0f, conf)
        return listOf(
            m("balance", balance, 0.8f),
            m("placement", placement, subject?.confidence ?: 0f),
            m("leadingLines", leading, 0.6f),
            m("lighting", lighting, 0.9f),
            m("depth", depth, 0.6f),
            m("negativeSpace", negSpace, if (subject != null) 0.8f else 0f),
            m("horizon", horizon, if (f.horizonY != null) 0.85f else 0f),
        )
    }

    /**
     * Three genuinely different crops. Without a detected subject we still
     * offer centre/mass-based crops but with honestly low confidence —
     * never presented as a confident AI recommendation.
     */
    fun generate(
        subject: DetectedSubject?, f: SceneFeatures, imageAspect: Float, aspect: AspectChoice,
    ): List<CompositionCandidate> {
        val fallback = subject == null
        val subj = subject ?: DetectedSubject(
            // Pseudo-subject at the measured visual-mass centroid, low confidence.
            NormRect(
                (f.leftMass - 0.15f).coerceIn(0f, 0.7f), (f.topMass - 0.15f).coerceIn(0f, 0.7f),
                (f.leftMass + 0.15f).coerceIn(0.3f, 1f), (f.topMass + 0.15f).coerceIn(0.3f, 1f),
            ), null, 0.25f,
        )
        val b = subj.box
        val cineX = if (f.leftMass > 0.5f) 0.667f else 0.333f
        data class Spec(
            val style: CandidateStyle, val tx: Float, val ty: Float,
            val share: Float, val why: String,
        )
        val specs = listOf(
            Spec(CandidateStyle.BALANCED, 0.5f,
                f.horizonY?.let { (it + 0.15f).coerceIn(0.38f, 0.58f) } ?: 0.45f, 0.52f,
                "Subjek di tengah crop, massa visual seimbang."),
            Spec(CandidateStyle.CINEMATIC, cineX, 0.40f, 0.38f,
                "Subjek di garis sepertiga, konteks dan kedalaman lebih luas."),
            Spec(CandidateStyle.MINIMALIST, 0.5f, 0.5f, 0.62f,
                "Crop rapat ke subjek, latar ramai dipotong habis."),
        )
        return specs.map { s ->
            val (cw, ch) = cropSize(b, imageAspect, aspect, s.share)
            val crop = place(b, cw, ch, s.tx, s.ty)
            val inside = crop.containsFully(b, 0.01f)
            val metrics = metrics(if (fallback) null else subj, crop, f, s.style, s.tx, s.ty)
            val baseConf = if (fallback) 0.25f
                else (subj.confidence * 0.75f + if (f.horizonY != null) 0.25f else 0.12f)
            CompositionCandidate(
                style = s.style, crop = crop, aspect = aspect,
                score = AestheticScoringEngine.score(metrics),
                metrics = metrics,
                explanation = s.why + when {
                    fallback -> " Subjek tidak terdeteksi jelas — kepercayaan rendah, geser frame manual atau ketuk subjek."
                    !inside -> " Perhatian: subjek terlalu besar untuk rasio ini, sebagian terpotong."
                    else -> ""
                },
                confidence = baseConf.coerceIn(0f, 1f) * if (inside) 1f else 0.7f,
                subjectFullyInside = inside,
            )
        }
    }

    /** Manual correction: drag the frame, clamped inside the image. */
    fun moveCrop(crop: NormRect, dx: Float, dy: Float): NormRect {
        val left = (crop.left + dx).coerceIn(0f, (1f - crop.width).coerceAtLeast(0f))
        val top = (crop.top + dy).coerceIn(0f, (1f - crop.height).coerceAtLeast(0f))
        return NormRect(left, top, left + crop.width, top + crop.height)
    }

    /** Manual correction: pinch scale around crop centre, aspect preserved. */
    fun scaleCrop(crop: NormRect, factor: Float, imageAspect: Float, aspect: AspectChoice): NormRect {
        val (maxW, maxH) = maxCropSize(imageAspect, aspect)
        val normRatio = aspect.ratio / imageAspect.coerceAtLeast(0.01f)
        var w = (crop.width * factor.coerceIn(0.5f, 2f)).coerceIn(min(0.15f, maxW), maxW)
        var h = w / normRatio
        if (h > maxH) { h = maxH; w = h * normRatio }
        val left = (crop.centerX - w / 2f).coerceIn(0f, (1f - w).coerceAtLeast(0f))
        val top = (crop.centerY - h / 2f).coerceIn(0f, (1f - h).coerceAtLeast(0f))
        return NormRect(left, top, left + w, top + h)
    }

    /** Pixel aspect error of a crop; 0 = exact. Used by tests + sanity checks. */
    fun aspectError(crop: NormRect, imageW: Int, imageH: Int, aspect: AspectChoice): Float {
        if (crop.height <= 0f || imageH <= 0) return 1f
        val px = (crop.width * imageW) / (crop.height * imageH)
        return abs(px - aspect.ratio) / aspect.ratio
    }
}
