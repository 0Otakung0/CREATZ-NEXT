package com.creatz.next.data

import android.content.Context
import android.content.SharedPreferences
import com.creatz.next.domain.NextDemoVersion
import com.creatz.next.domain.NextProjectValidator
import com.creatz.next.domain.NextRelease
import com.creatz.next.domain.NextReleaseKind
import com.creatz.next.domain.NextArtwork
import com.creatz.next.domain.NextReleaseStage
import com.creatz.next.domain.NextTrack
import com.creatz.next.domain.NextTrackStage
import org.json.JSONArray
import org.json.JSONObject

/**
 * Offline-first persistence for CREATZ Next releases.
 *
 * This store deliberately uses a dedicated preference file and key. It never reads,
 * migrates, or writes the legacy CREATZ Main "creatz/projects" preference.
 *
 * Call load/save from an IO dispatcher because SharedPreferences.commit() is synchronous.
 */
class NextProjectStore(context: Context) {
    private val preferences: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_FILE, Context.MODE_PRIVATE)

    /**
     * Returns a failure when stored data is malformed instead of silently replacing it
     * with an empty library. The caller can then surface a recovery message.
     */
    fun load(): Result<List<NextRelease>> = runCatching {
        val raw = preferences.getString(PROJECTS_KEY, null) ?: return@runCatching emptyList()
        val root = JSONObject(raw)
        val version = root.optInt("schemaVersion", 1)
        require(version == SCHEMA_VERSION) { "Unsupported CREATZ Next project schema: $version" }
        val releases = root.optJSONArray("releases") ?: JSONArray()
        (0 until releases.length()).map { index ->
            decodeRelease(releases.getJSONObject(index))
        }
    }

    /** Validates the complete library before committing it as one preference value. */
    fun save(releases: List<NextRelease>): Result<Unit> = runCatching {
        val errors = releases.flatMap { release -> NextProjectValidator.validate(release) }
        require(errors.isEmpty()) { errors.joinToString(separator = "\n") }
        val root = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("releases", JSONArray().apply {
                releases.forEach { put(encodeRelease(it)) }
            })
        check(preferences.edit().putString(PROJECTS_KEY, root.toString()).commit()) {
            "Android could not commit the CREATZ Next project library."
        }
    }

    fun clear(): Result<Unit> = runCatching {
        check(preferences.edit().remove(PROJECTS_KEY).commit()) {
            "Android could not clear the CREATZ Next project library."
        }
    }

    private fun encodeRelease(release: NextRelease) = JSONObject()
        .put("id", release.id)
        .put("title", release.title)
        .put("kind", release.kind.name)
        .put("genre", release.genre)
        .put("concept", release.concept)
        .put("stage", release.stage.name)
        .put("createdAtEpochMillis", release.createdAtEpochMillis)
        .put("artwork", release.artwork?.let { artwork ->
            JSONObject()
                .put("contentReference", artwork.contentReference)
                .put("isAnimated", artwork.isAnimated)
                .put("mimeType", artwork.mimeType)
        } ?: JSONObject.NULL)
        .put("tracks", JSONArray().apply {
            release.tracks.forEach { track ->
                put(JSONObject()
                    .put("id", track.id)
                    .put("title", track.title)
                    .put("bpm", track.bpm ?: JSONObject.NULL)
                    .put("musicalKey", track.musicalKey ?: JSONObject.NULL)
                    .put("lyrics", track.lyrics)
                    .put("productionNotes", track.productionNotes)
                    .put("stage", track.stage.name)
                    .put("demos", JSONArray().apply {
                        track.demos.forEach { demo ->
                            put(JSONObject()
                                .put("id", demo.id)
                                .put("title", demo.title)
                                .put("audioReference", demo.audioReference)
                                .put("note", demo.note)
                                .put("createdAtEpochMillis", demo.createdAtEpochMillis)
                                .put("isFavorite", demo.isFavorite))
                        }
                    }))
            }
        })

    private fun decodeRelease(json: JSONObject): NextRelease {
        val artworkJson = json.optJSONObject("artwork")
        val artwork = artworkJson?.let {
            NextArtwork(
                contentReference = it.getString("contentReference"),
                isAnimated = it.optBoolean("isAnimated", false),
                mimeType = it.nullableString("mimeType")
            )
        }
        val tracksJson = json.optJSONArray("tracks") ?: JSONArray()
        val tracks = (0 until tracksJson.length()).map { index ->
            val trackJson = tracksJson.getJSONObject(index)
            val demosJson = trackJson.optJSONArray("demos") ?: JSONArray()
            val demos = (0 until demosJson.length()).map { demoIndex ->
                val demoJson = demosJson.getJSONObject(demoIndex)
                NextDemoVersion(
                    id = demoJson.getString("id"),
                    title = demoJson.getString("title"),
                    audioReference = demoJson.getString("audioReference"),
                    note = demoJson.optString("note", ""),
                    createdAtEpochMillis = demoJson.optLong("createdAtEpochMillis", 0L),
                    isFavorite = demoJson.optBoolean("isFavorite", false)
                )
            }
            NextTrack(
                id = trackJson.getString("id"),
                title = trackJson.getString("title"),
                demos = demos,
                bpm = if (trackJson.isNull("bpm")) null else trackJson.optInt("bpm"),
                musicalKey = trackJson.nullableString("musicalKey"),
                lyrics = trackJson.optString("lyrics", ""),
                productionNotes = trackJson.optString("productionNotes", ""),
                stage = enumValueOrDefault(trackJson.optString("stage"), NextTrackStage.IDEA)
            )
        }
        return NextRelease(
            id = json.getString("id"),
            title = json.getString("title"),
            kind = enumValueOrDefault(json.optString("kind"), NextReleaseKind.ALBUM),
            genre = json.optString("genre", ""),
            concept = json.optString("concept", ""),
            artwork = artwork,
            tracks = tracks,
            stage = enumValueOrDefault(json.optString("stage"), NextReleaseStage.CONCEPT),
            createdAtEpochMillis = json.optLong("createdAtEpochMillis", 0L)
        )
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(
        value: String,
        fallback: T
    ): T = enumValues<T>().firstOrNull { it.name == value } ?: fallback

    private fun JSONObject.nullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf(String::isNotBlank)

    private companion object {
        const val PREFERENCES_FILE = "creatz_next_projects_v1"
        const val PROJECTS_KEY = "release_library"
        const val SCHEMA_VERSION = 1
    }
}
