package com.fernandogodinho.teclado.core

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import com.fernandogodinho.teclado.engine.NativeBridge
import java.io.File

/** Hardware facts used to tune inference and recommend models. */
object DeviceProfile {

    fun totalRamGb(context: Context): Double {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.totalMem / 1_073_741_824.0
    }

    fun freeStorageBytes(dir: File): Long = runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(0L)

    /**
     * One inference thread per fast *physical* core. Little cores hold the others back, and phones
     * such as the Kirin 9020 report two logical CPUs per core: two threads on the same core are
     * slower than one. Must be called off the main thread the first time (loads the native library).
     */
    fun fastCores(context: Context): Int {
        cached?.let { return it }
        NativeBridge.ensureInitialized(context)
        return NativeBridge.cpuPlan()[0].coerceIn(2, 6).also { cached = it }
    }

    /** All physical cores, the upper limit when the speed test looks for the best number of threads. */
    fun physicalCores(context: Context): Int {
        NativeBridge.ensureInitialized(context)
        return NativeBridge.cpuPlan()[1]
    }

    @Volatile
    private var cached: Int? = null
}
