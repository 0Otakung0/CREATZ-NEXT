package com.creatz.music

import java.nio.ByteBuffer

data class RustProjectOperationResult(val projectsJson: String?, val errors: List<String>)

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

    /** Reads a direct PCM buffer without allocating a Java-side copy of its samples. */
    fun analyzePcmBuffer(buffer: ByteBuffer, bytesPerSample: Int, channels: Int): FloatArray? {
        if (!isAvailable() || !buffer.isDirect || buffer.remaining() > MAX_BUFFER_BYTES ||
            bytesPerSample !in listOf(2, 4) || channels !in 1..8) return null
        val view = buffer.slice()
        return runCatching { nativeAnalyzePcmBuffer(view, bytesPerSample, channels) }
            .getOrNull()
            ?.takeIf { it.size == VISUALIZER_BANDS }
    }

    /** Normalize project data in Rust; null keeps the Kotlin compatibility fallback active. */
    fun normalizeProjectJson(json: String): String? {
        if (!isAvailable() || json.toByteArray(Charsets.UTF_8).size > MAX_PROJECT_JSON_BYTES) return null
        return runCatching { nativeNormalizeProjectJson(json) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    /** Returns Rust domain validation messages, or null when native validation is unavailable. */
    fun validateProjectJson(json: String): List<String>? {
        if (!isAvailable() || json.toByteArray(Charsets.UTF_8).size > MAX_PROJECT_JSON_BYTES) return null
        val encoded = runCatching { nativeValidateProjectJson(json) }.getOrNull() ?: return null
        return runCatching {
            val array = org.json.JSONArray(encoded)
            List(array.length()) { index -> array.getString(index) }
        }.getOrNull()
    }

    /** Apply release CRUD in Rust. A null result means the native layer was unavailable or input invalid. */
    fun applyProjectOperation(
        projectsJson: String,
        operation: String,
        targetId: String = "",
        releaseJson: String = "{}"
    ): RustProjectOperationResult? {
        if (!isAvailable() || operation !in setOf("add", "update", "delete") ||
            projectsJson.toByteArray(Charsets.UTF_8).size > MAX_PROJECT_JSON_BYTES ||
            releaseJson.toByteArray(Charsets.UTF_8).size > MAX_PROJECT_JSON_BYTES) return null
        val encoded = runCatching {
            nativeApplyProjectOperation(projectsJson, operation, targetId, releaseJson)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val result = org.json.JSONObject(encoded)
            if (result.optBoolean("ok")) {
                RustProjectOperationResult(result.optJSONArray("projects")?.toString(), emptyList())
            } else {
                val errors = result.optJSONArray("errors") ?: org.json.JSONArray()
                RustProjectOperationResult(null, List(errors.length()) { errors.getString(it) })
            }
        }.getOrNull()
    }

    /** Float-array entry point retained for diagnostics and tests. */
    fun analyzePcm(samples: FloatArray, channels: Int = 1): FloatArray? {
        if (!isAvailable() || samples.size > MAX_SAMPLES || channels !in 1..8) return null
        return runCatching { nativeAnalyzePcm(samples, channels) }
            .getOrNull()
            ?.takeIf { it.size == VISUALIZER_BANDS }
    }

    private external fun nativeApplyProjectOperation(projectsJson: String, operation: String, targetId: String, releaseJson: String): String
    private external fun nativeNormalizeProjectJson(json: String): String
    private external fun nativeValidateProjectJson(json: String): String
    private external fun nativeAnalyzePcmBuffer(buffer: ByteBuffer, bytesPerSample: Int, channels: Int): FloatArray
    private external fun nativeAnalyzePcm(samples: FloatArray, channels: Int): FloatArray

    private const val MAX_PROJECT_JSON_BYTES = 4 * 1024 * 1024
    private const val MAX_BUFFER_BYTES = 1_048_576
    private const val MAX_SAMPLES = 262_144
    private const val VISUALIZER_BANDS = 32
}
