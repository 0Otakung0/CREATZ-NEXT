package com.creatz.next.domain

/**
 * Platform-independent domain models for the CREATZ Next line.
 *
 * These types intentionally live in a separate package from the Main app models.
 * They do not replace or migrate existing Main data.
 */

enum class NextReleaseKind {
    ALBUM,
    EP,
    SINGLE,
    MIXTAPE
}

enum class NextReleaseStage {
    CONCEPT,
    WRITING,
    RECORDING,
    MIXING,
    MASTERING,
    COMPLETED
}

enum class NextTrackStage {
    IDEA,
    WRITING,
    RECORDING,
    MIXING,
    MASTERED
}

data class NextDemoVersion(
    val id: String,
    val title: String,
    val audioReference: String,
    val note: String = "",
    val createdAtEpochMillis: Long,
    val isFavorite: Boolean = false
)

data class NextTrack(
    val id: String,
    val title: String,
    val demos: List<NextDemoVersion> = emptyList(),
    val bpm: Int? = null,
    val musicalKey: String? = null,
    val lyrics: String = "",
    val productionNotes: String = "",
    val stage: NextTrackStage = NextTrackStage.IDEA
)

data class NextArtwork(
    val contentReference: String,
    val isAnimated: Boolean = false,
    val mimeType: String? = null
)

data class NextRelease(
    val id: String,
    val title: String,
    val kind: NextReleaseKind = NextReleaseKind.ALBUM,
    val genre: String = "",
    val concept: String = "",
    val artwork: NextArtwork? = null,
    val tracks: List<NextTrack> = emptyList(),
    val stage: NextReleaseStage = NextReleaseStage.CONCEPT,
    val createdAtEpochMillis: Long
)

/**
 * Returns human-readable validation errors without depending on Android or UI.
 * An empty list means the release is structurally valid.
 */
object NextProjectValidator {
    fun validate(release: NextRelease): List<String> = buildList {
        if (release.id.isBlank()) add("Release ID must not be blank.")
        if (release.title.isBlank()) add("Release title must not be blank.")

        val trackIds = release.tracks.map { it.id }
        if (trackIds.any(String::isBlank)) add("Track IDs must not be blank.")
        if (trackIds.size != trackIds.toSet().size) add("Track IDs must be unique.")

        release.tracks.forEachIndexed { index, track ->
            val trackLabel = track.title.ifBlank { "Track ${index + 1}" }
            if (track.title.isBlank()) add("$trackLabel must have a title.")

            val demoIds = track.demos.map { it.id }
            if (demoIds.any(String::isBlank)) add("$trackLabel has a demo with a blank ID.")
            if (demoIds.size != demoIds.toSet().size) {
                add("$trackLabel has duplicate demo IDs.")
            }
            track.demos.forEach { demo ->
                if (demo.title.isBlank()) add("$trackLabel has a demo with a blank title.")
                if (demo.audioReference.isBlank()) {
                    add("$trackLabel / ${demo.title.ifBlank { "Untitled demo" }} has no audio reference.")
                }
            }
        }
    }
}
