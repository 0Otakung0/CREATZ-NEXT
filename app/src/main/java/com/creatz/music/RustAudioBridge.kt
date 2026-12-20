package com.creatz.music

/** Narrow JNI boundary for Rust DSP. Loaded lazily so Android UI can report a clear failure. */
object RustAudioBridge {
    @Volatile private var loadAttempted = false
    @Volatile private var loadSucceeded = false

    @Synchronized
    fun isAvailable(): Boolean {
        if (!loadAttempted) {
            loadAttempted = true
            loadSucceeded = runCatching { System.loadLibrary("creatz_audio") }.isSuccess
        }
        return loadSucceeded
    }

    /** Returns 32 time-domain RMS slices, or null if native code is unavailable or rejects the input. */
    fun analyzePcm(samples: FloatArray, channels: Int = 1): FloatArray? {
        if (!isAvailable() || samples.size > MAX_SAMPLES || channels !in 1..8) return null
        return runCatching { nativeAnalyzePcm(samples, channels) }
            .getOrNull()
            ?.takeIf { it.size == VISUALIZER_BANDS }
    }

    private external fun nativeAnalyzePcm(samples: FloatArray, channels: Int): FloatArray

    private const val MAX_SAMPLES = 262_144
    private const val VISUALIZER_BANDS = 32
}
