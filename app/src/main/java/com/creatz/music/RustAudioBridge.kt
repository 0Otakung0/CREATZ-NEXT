package com.creatz.music

import java.nio.ByteBuffer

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
    fun analyzePcmBuffer(buffer: ByteBuffer, bytesPerSample: Int, channels: Int, sampleRate: Int): FloatArray? {
        if (!isAvailable() || !buffer.isDirect || buffer.remaining() > MAX_BUFFER_BYTES ||
            bytesPerSample !in listOf(2, 4) || channels !in 1..8 || sampleRate !in 8_000..192_000) return null
        val view = buffer.slice()
        return runCatching { nativeAnalyzePcmBuffer(view, bytesPerSample, channels, sampleRate) }
            .getOrNull()
            ?.takeIf { it.size == VISUALIZER_BANDS }
    }

    /** Load the Rust-owned app-private project file. Null means missing, corrupt, or unavailable. */
    fun loadProjectFile(path: String): String? {
        if (!isAvailable() || path.toByteArray(Charsets.UTF_8).size > MAX_PATH_BYTES) return null
        return runCatching { nativeLoadProjectFile(path) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    /** Persist project JSON atomically in Rust. False keeps the legacy preference fallback active. */
    fun saveProjectFile(path: String, json: String): Boolean {
        if (!isAvailable() ||
            path.toByteArray(Charsets.UTF_8).size > MAX_PATH_BYTES ||
            json.toByteArray(Charsets.UTF_8).size > MAX_PROJECT_JSON_BYTES
        ) return false
        return runCatching { nativeSaveProjectFile(path, json) }.getOrDefault(false)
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


    /** Parse LRC lines in Rust; null keeps the Kotlin compatibility parser available. */
    fun parseLrcLyrics(content: String): List<Pair<Long, String>>? {
        if (!isAvailable() || content.toByteArray(Charsets.UTF_8).size > MAX_LYRICS_BYTES) return null
        val encoded = runCatching { nativeParseLrcLyrics(content) }.getOrNull() ?: return null
        return runCatching {
            val array = org.json.JSONArray(encoded)
            List(array.length()) { index ->
                val line = array.getJSONObject(index)
                line.getLong("startMs") to line.getString("text")
            }
        }.getOrNull()
    }

    /** Execute an atomic Track/Demo mutation in Rust. Null means the native path rejected the request. */
    fun applyTrackDemoMutation(
        projectJson: String,
        operation: String,
        releaseId: String,
        trackId: String = "",
        entityId: String = "",
        entityJson: String = "null"
    ): String? {
        if (!isAvailable() ||
            projectJson.toByteArray(Charsets.UTF_8).size > MAX_PROJECT_JSON_BYTES ||
            entityJson.toByteArray(Charsets.UTF_8).size > MAX_PROJECT_JSON_BYTES ||
            operation !in LIBRARY_MUTATION_OPERATIONS
        ) return null
        return runCatching {
            nativeApplyTrackDemoMutation(projectJson, operation, releaseId, trackId, entityId, entityJson)
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** Float-array entry point retained for diagnostics and tests. */
    fun analyzePcm(samples: FloatArray, channels: Int = 1): FloatArray? {
        if (!isAvailable() || samples.size > MAX_SAMPLES || channels !in 1..8) return null
        return runCatching { nativeAnalyzePcm(samples, channels) }
            .getOrNull()
            ?.takeIf { it.size == VISUALIZER_BANDS }
    }

    private external fun nativeLoadProjectFile(path: String): String?
    private external fun nativeSaveProjectFile(path: String, json: String): Boolean
    private external fun nativeParseLrcLyrics(content: String): String
    private external fun nativeNormalizeProjectJson(json: String): String
    private external fun nativeApplyTrackDemoMutation(projectJson: String, operation: String, releaseId: String, trackId: String, entityId: String, entityJson: String): String
    private external fun nativeValidateProjectJson(json: String): String
    private external fun nativeAnalyzePcmBuffer(buffer: ByteBuffer, bytesPerSample: Int, channels: Int, sampleRate: Int): FloatArray
    private external fun nativeAnalyzePcm(samples: FloatArray, channels: Int): FloatArray

    private const val MAX_PROJECT_JSON_BYTES = 4 * 1024 * 1024
    private const val MAX_PATH_BYTES = 4096
    private const val MAX_LYRICS_BYTES = 1_048_576
    private val LIBRARY_MUTATION_OPERATIONS = setOf("add_release", "update_release", "remove_release", "add_track", "update_track", "remove_track", "add_demo", "update_demo", "remove_demo")
    private const val MAX_BUFFER_BYTES = 1_048_576
    private const val MAX_SAMPLES = 262_144
    private const val VISUALIZER_BANDS = 32
}
