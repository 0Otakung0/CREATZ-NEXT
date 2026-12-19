package com.creatz.next.domain

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class NextProjectValidatorTest {
    @Test
    fun validReleaseHasNoIssues() {
        val release = NextRelease(
            id = "release-1",
            title = "First Light",
            tracks = listOf(
                NextTrack(
                    id = "track-1",
                    title = "Intro",
                    demos = listOf(
                        NextDemoVersion(
                            id = "demo-1",
                            title = "Rough mix",
                            audioReference = "content://audio/1",
                            createdAtEpochMillis = 1L
                        )
                    )
                )
            ),
            createdAtEpochMillis = 1L
        )

        assertTrue(NextProjectValidator.validate(release).isEmpty())
    }

    @Test
    fun duplicateTrackIdsAreRejected() {
        val release = NextRelease(
            id = "release-1",
            title = "Test",
            tracks = listOf(
                NextTrack(id = "same", title = "One"),
                NextTrack(id = "same", title = "Two")
            ),
            createdAtEpochMillis = 1L
        )

        assertTrue(
            NextProjectValidator.validate(release)
                .contains("Track IDs must be unique.")
        )
    }

    @Test
    fun missingDemoAudioReferenceIsRejected() {
        val release = NextRelease(
            id = "release-1",
            title = "Test",
            tracks = listOf(
                NextTrack(
                    id = "track-1",
                    title = "Song",
                    demos = listOf(
                        NextDemoVersion(
                            id = "demo-1",
                            title = "Draft",
                            audioReference = "",
                            createdAtEpochMillis = 1L
                        )
                    )
                )
            ),
            createdAtEpochMillis = 1L
        )

        val issues = NextProjectValidator.validate(release)
        assertEquals(1, issues.size)
        assertTrue(issues.single().contains("has no audio reference"))
    }
    @Test
    fun blankReleaseTitleIsRejected() {
        val release = NextRelease(
            id = "release-1",
            title = " ",
            createdAtEpochMillis = 1L
        )

        assertTrue(
            NextProjectValidator.validate(release)
                .contains("Release title must not be blank.")
        )
    }

}
