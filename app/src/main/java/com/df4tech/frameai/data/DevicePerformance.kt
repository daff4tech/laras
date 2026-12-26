package com.df4tech.frameai.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import com.df4tech.frameai.core.perf.AbiLogic
import com.df4tech.frameai.core.perf.PerformanceLogic
import com.df4tech.frameai.core.perf.PerformanceProfile

/** Deteksi kelas perangkat sekali saat startup (murah, sinkron). */
object DevicePerformance {
    fun detect(context: Context): PerformanceProfile {
        var totalRam = 0L
        var lowRam = false
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE)
                as? ActivityManager
            val info = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            totalRam = info.totalMem
            lowRam = am?.isLowRamDevice == true
        } catch (_: Throwable) {}
        val soc = buildString {
            if (Build.VERSION.SDK_INT >= 31) {
                append(Build.SOC_MANUFACTURER).append(' ')
                append(Build.SOC_MODEL).append(' ')
            }
            append(Build.HARDWARE).append(' ').append(Build.BOARD)
                .append(' ').append(Build.DEVICE).append(' ')
                .append(Build.MODEL)
        }
        return PerformanceLogic.detect(
            totalRam, Runtime.getRuntime().availableProcessors(), lowRam, soc)
    }

    /** Label arsitektur proses saat ini, mis. "armeabi-v7a · 32-bit".
     *  Diagnostik saja — tidak memengaruhi profil adaptif di atas. */
    fun abiLabel(): String = try {
        AbiLogic.label(Build.SUPPORTED_ABIS?.toList() ?: emptyList(),
            Process.is64Bit())
    } catch (_: Throwable) { "tidak diketahui" }
}
