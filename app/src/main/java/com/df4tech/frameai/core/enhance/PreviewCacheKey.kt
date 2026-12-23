package com.df4tech.frameai.core.enhance

/**
 * Kunci cache bitmap pratinjau editor (hasil Crop/Warna).
 *
 * v1.5.9: sesi dan URI sumber WAJIB masuk kunci. Sebelumnya kunci hanya
 * crop+preset+bucket parameter+lebar pratinjau, sehingga foto baru yang
 * kebetulan punya crop/preset sama mengambil bitmap hasil foto
 * sebelumnya dari cache ViewModel yang hidup lintas sesi — tool Warna
 * menampilkan gambar sesi lama. Dalam satu sesi kunci tetap stabil
 * sehingga pindah tool tidak menghitung ulang.
 */
object PreviewCacheKey {
    fun build(
        sessionId: Int,
        sourceUri: String?,
        cropLeft: Float, cropTop: Float, cropWidth: Float, cropHeight: Float,
        presetName: String,
        colorModeAi: Boolean,
        intensityBucket: Int,
        aiExposureBucket: Int, aiColorBucket: Int, aiContrastBucket: Int,
        detailBucket: Int,
        previewWidth: Int,
    ): String = listOf(
        "sesi=$sessionId",
        "uri=${sourceUri ?: "-"}",
        cropLeft, cropTop, cropWidth, cropHeight,
        presetName, colorModeAi,
        intensityBucket,
        aiExposureBucket, aiColorBucket, aiContrastBucket,
        detailBucket,
        previewWidth,
    ).joinToString("|")
}
