package com.creatz.music

import android.content.Context
import android.net.Uri
import com.mpatric.mp3agic.ID3v24Tag
import com.mpatric.mp3agic.Mp3File
import java.io.File

data class Mp3Metadata(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val genre: String = "",
    val year: String = "",
    val track: String = ""
)

/**
 * Edits ID3 tags in an MP3 copy. The selected source is never modified.
 * The caller chooses where to save the edited copy through the Storage Access Framework.
 */
object Mp3MetadataEditor {
    private fun copySource(context: Context, uri: Uri): File {
        val temp = File.createTempFile("creatz_metadata_source_", ".mp3", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().buffered().use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("Cannot read the selected audio file.")
            return temp
        } catch (error: Exception) {
            temp.delete()
            throw error
        }
    }

    fun read(context: Context, uri: Uri): Mp3Metadata {
        val source = copySource(context, uri)
        try {
            val mp3 = Mp3File(source.absolutePath)
            if (mp3.hasId3v2Tag()) {
                val tag = mp3.id3v2Tag
                return Mp3Metadata(
                    title = tag.title ?: "",
                    artist = tag.artist ?: "",
                    album = tag.album ?: "",
                    genre = tag.genreDescription ?: "",
                    year = tag.year ?: "",
                    track = tag.track ?: ""
                )
            }
            if (mp3.hasId3v1Tag()) {
                val tag = mp3.id3v1Tag
                return Mp3Metadata(
                    title = tag.title ?: "",
                    artist = tag.artist ?: "",
                    album = tag.album ?: "",
                    genre = tag.genreDescription ?: "",
                    year = tag.year ?: "",
                    track = ""
                )
            }
            return Mp3Metadata()
        } finally {
            source.delete()
        }
    }

    fun writeCopy(context: Context, uri: Uri, destination: File, metadata: Mp3Metadata) {
        val source = copySource(context, uri)
        try {
            val mp3 = Mp3File(source.absolutePath)
            val tag = if (mp3.hasId3v2Tag()) mp3.id3v2Tag else ID3v24Tag()
            tag.setTitle(metadata.title)
            tag.setArtist(metadata.artist)
            tag.setAlbum(metadata.album)
            tag.setGenreDescription(metadata.genre)
            tag.setYear(metadata.year)
            tag.setTrack(metadata.track)
            mp3.id3v2Tag = tag
            mp3.save(destination.absolutePath)
        } finally {
            source.delete()
        }
    }
}
