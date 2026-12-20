package com.creatz.music

import android.content.Intent
import android.graphics.BitmapFactory
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import kotlin.math.abs
import kotlin.math.sin
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Executor
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

private val bg = Color(0xFF090A12)
private val card = Color(0x702C3040)
private val muted = Color(0xFFB0B2C0)
private val accent = Color(0xFFFF7FA8)
private val glassBorder = Color.White.copy(alpha = 0.19f)
private val glassFill = Brush.linearGradient(listOf(Color(0xAA343A4A), Color(0x77302B40), Color(0x66202735)))

private data class ReleaseUpdate(
    val tag: String, val title: String, val notes: String,
    val pageUrl: String, val apkUrl: String?, val isNewer: Boolean
)
private val updateExecutor = Executors.newSingleThreadExecutor()
private fun compareVersions(first: String, second: String): Int {
    fun parts(value: String) = value.trim().removePrefix("v").substringBefore("-")
        .split(".").map { it.toIntOrNull() ?: 0 }
    val a = parts(first); val b = parts(second)
    for (i in 0 until maxOf(a.size, b.size)) {
        val diff = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 })
        if (diff != 0) return diff
    }
    return 0
}
private fun checkForCreatzUpdate(currentVersion: String, onResult: (Result<ReleaseUpdate>) -> Unit) {
    updateExecutor.execute {
        val result = runCatching {
            val connection = (java.net.URL("https://api.github.com/repos/0Otakung0/CREATZ-NEXT/releases/latest")
                .openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"; connectTimeout = 9000; readTimeout = 9000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "CREATZ-NEXT-Android")
            }
            try {
                if (connection.responseCode !in 200..299) error("GitHub returned HTTP ${connection.responseCode}")
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val tag = json.optString("tag_name")
                if (tag.isBlank()) error("Release tag is missing")
                val assets = json.optJSONArray("assets") ?: JSONArray()
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    if (asset.optString("name").endsWith(".apk", true)) {
                        apkUrl = asset.optString("browser_download_url").takeIf { it.startsWith("https://") }
                        break
                    }
                }
                ReleaseUpdate(tag, json.optString("name").ifBlank { tag },
                    json.optString("body").take(1800), json.optString("html_url"),
                    apkUrl, compareVersions(tag, currentVersion) > 0)
            } finally { connection.disconnect() }
        }
        Handler(Looper.getMainLooper()).post { onResult(result) }
    }
}
private val releaseStages = listOf("Concept", "Writing", "Recording", "Mixing", "Mastering", "Completed")
private val trackStages = listOf("Idea", "Writing", "Recording", "Mixing", "Mastered")

data class DemoVersion(
    val name: String,
    val uri: String,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val favorite: Boolean = false,
    val backupPath: String = "",
    val id: String = ""
)
data class Song(
    val name: String,
    val demos: List<DemoVersion> = emptyList(),
    val genre: String = "",
    val bpm: String = "",
    val musicalKey: String = "",
    val lyrics: String = "",
    val lyricsFormat: String = "Plain Text",
    val lyricsFileName: String = "",
    val productionNotes: String = "",
    val status: String = "Idea",
    val id: String = ""
)
data class Project(
    val name: String,
    val genre: String,
    val concept: String,
    val songs: List<Song> = emptyList(),
    val coverUri: String = "",
    val moodboard: String = "",
    val kind: String = "Album",
    val stage: String = "Concept",
    val coverBackupPath: String = "",
    val id: String = ""
)

private fun parseProjects(json: String): List<Project> = runCatching {
    val normalized = RustAudioBridge.normalizeProjectJson(json) ?: json
    val arr = JSONArray(normalized)
    (0 until arr.length()).map { i ->
        val p = arr.getJSONObject(i)
        val songs = p.optJSONArray("songs") ?: p.optJSONArray("tracks") ?: JSONArray()
        Project(
            p.optString("name", p.optString("title")),
            p.optString("genre"),
            p.optString("concept"),
            (0 until songs.length()).map { j ->
                val s = songs.getJSONObject(j)
                val versions = s.optJSONArray("demos")
                val demos = if (versions != null) {
                    (0 until versions.length()).map { k ->
                        val d = versions.getJSONObject(k)
                        DemoVersion(
                            name = d.optString("name", d.optString("title", "Demo ${k + 1}")),
                            uri = d.optString("uri", d.optString("audioReference")),
                            note = d.optString("note"),
                            createdAt = d.optLong("createdAt", 0L),
                            favorite = d.optBoolean("favorite", false),
                            backupPath = d.optString("backupPath"),
                            id = d.optString("id")
                        )
                    }
                } else {
                    val legacy = s.optString("audio")
                    if (legacy.isNotBlank()) listOf(DemoVersion("Original demo", legacy)) else emptyList()
                }
                Song(
                    name = s.optString("name", s.optString("title")),
                    demos = demos,
                    genre = s.optString("genre"), bpm = s.optString("bpm"),
                    musicalKey = s.optString("musicalKey"), lyrics = s.optString("lyrics"),
                    lyricsFormat = s.optString("lyricsFormat", "Plain Text"),
                    lyricsFileName = s.optString("lyricsFileName"),
                    productionNotes = s.optString("productionNotes"),
                    status = s.optString("status", "Idea"),
                    id = s.optString("id")
                )
            },
            coverUri = p.optString("coverUri"),
            moodboard = p.optString("moodboard"),
            kind = p.optString("kind", "Album").ifBlank { "Album" },
            stage = p.optString("stage", "Concept").ifBlank { "Concept" },
            coverBackupPath = p.optString("coverBackupPath"),
            id = p.optString("id")
        )
    }
}.getOrDefault(emptyList())

private fun serializeProjects(source: List<Project>, backupPaths: Map<String, String>? = null): String {
    val arr = JSONArray()
    source.forEach { p ->
        val songs = JSONArray()
        p.songs.forEach { s ->
            val demos = JSONArray()
            s.demos.forEach { d ->
                val path = backupPaths?.get(d.uri)
                demos.put(JSONObject()
                    .put("id", d.id)
                    .put("name", d.name)
                    .put("uri", if (backupPaths == null) d.uri else (path ?: ""))
                    .put("backupPath", if (backupPaths == null) d.backupPath else (path ?: ""))
                    .put("note", d.note)
                    .put("createdAt", d.createdAt)
                    .put("favorite", d.favorite))
            }
            songs.put(JSONObject()
                .put("id", s.id)
                .put("name", s.name).put("demos", demos)
                .put("genre", s.genre).put("bpm", s.bpm)
                .put("musicalKey", s.musicalKey).put("lyrics", s.lyrics)
                .put("lyricsFormat", s.lyricsFormat).put("lyricsFileName", s.lyricsFileName)
                .put("productionNotes", s.productionNotes).put("status", s.status))
        }
        val coverPath = backupPaths?.get(p.coverUri)
        arr.put(JSONObject().put("id", p.id).put("name", p.name).put("genre", p.genre)
            .put("concept", p.concept).put("songs", songs)
            .put("coverUri", if (backupPaths == null) p.coverUri else (coverPath ?: ""))
            .put("coverBackupPath", if (backupPaths == null) p.coverBackupPath else (coverPath ?: ""))
            .put("moodboard", p.moodboard).put("kind", p.kind).put("stage", p.stage))
    }
    val json = arr.toString()
    return RustAudioBridge.normalizeProjectJson(json) ?: json
}

private object IncomingAudioIntent {
    var uri by mutableStateOf<String?>(null)

    fun accept(intent: Intent?) {
        if (intent == null) return
        @Suppress("DEPRECATION")
        val sharedUri = if (intent.action == Intent.ACTION_SEND) {
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        } else null
        val incoming = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> sharedUri
            else -> null
        }
        if (incoming != null) uri = incoming.toString()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        IncomingAudioIntent.accept(intent)
        setContent { CREATZ() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        IncomingAudioIntent.accept(intent)
    }
}

@Composable
fun CREATZ() {
    var showSplash by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(650)
        showSplash = false
    }
    if (showSplash) {
        CREATZLoadingScreen()
    } else {
        CREATZMainContent()
    }
}

@Composable
private fun CREATZLoadingScreen() {
    Box(
        modifier = Modifier.fillMaxSize().background(bg),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(92.dp)
                    .background(Color(0xFF241923), RoundedCornerShape(26.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "C",
                    color = accent,
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Black
                )
            }
            Spacer(Modifier.height(22.dp))
            Text(
                "CREATZ",
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 5.sp
            )
            Text(
                "MUSIC IDEA STUDIO",
                color = muted,
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 2.sp,
                modifier = Modifier.padding(top = 7.dp)
            )
            Spacer(Modifier.height(34.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                color = accent,
                strokeWidth = 2.5.dp
            )
            Text(
                "Preparing your studio…",
                color = muted,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 12.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CREATZMainContent() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("creatz", 0) }
    val rustProjectFile = remember(ctx) { File(ctx.filesDir, "creatz_next/projects.json") }

    fun readProjects(): List<Project> {
        val rustStoreIsAuthoritative = prefs.getBoolean("rust_project_store_authoritative", false)
        if (rustStoreIsAuthoritative) {
            RustAudioBridge.loadProjectFile(rustProjectFile.absolutePath)?.let { storedJson ->
                return parseProjects(storedJson)
            }
        }

        // One-time compatibility import from the previous SharedPreferences library.
        val legacyJson = prefs.getString("projects", "[]") ?: "[]"
        val normalizedJson = RustAudioBridge.normalizeProjectJson(legacyJson) ?: legacyJson
        val migrated = RustAudioBridge.saveProjectFile(rustProjectFile.absolutePath, normalizedJson)
        prefs.edit()
            .putString("projects", normalizedJson)
            .putBoolean("rust_project_store_authoritative", migrated)
            .apply()
        return parseProjects(normalizedJson)
    }

    var projects by remember { mutableStateOf(readProjects()) }
    var autoAnalyze by remember { mutableStateOf(prefs.getBoolean("setting_auto_analyze", true)) }
    var showConfidence by remember { mutableStateOf(prefs.getBoolean("setting_show_confidence", true)) }
    var autoOpenPlayer by remember { mutableStateOf(prefs.getBoolean("setting_auto_open_player", true)) }
    var page by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var favoritesOnly by remember { mutableStateOf(false) }
    var opened by remember { mutableIntStateOf(-1) }
    var selectedTrack by remember { mutableIntStateOf(-1) }
    BackHandler(enabled = page == 2 && (opened >= 0 || selectedTrack >= 0)) {
        if (selectedTrack >= 0) selectedTrack = -1 else opened = -1
    }
    var showDialog by remember { mutableStateOf(false) }
    var projectKind by remember { mutableStateOf("Album") }
    var projectFilter by remember { mutableStateOf("All") }
    var singleTrackName by remember { mutableStateOf("") }
    var albumName by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("Alternative R&B") }
    var concept by remember { mutableStateOf("") }
    var songName by remember { mutableStateOf("") }
    var player by remember { mutableStateOf<MediaController?>(null) }
    var playingUri by remember { mutableStateOf<String?>(null) }
    var playbackMessage by remember { mutableStateOf<String?>(null) }
    var editingDemoId by remember { mutableStateOf<String?>(null) }
    var editName by remember { mutableStateOf("") }
    var editNote by remember { mutableStateOf("") }
    var showDemoEditor by remember { mutableStateOf(false) }
    var pendingDeleteDemoId by remember { mutableStateOf<String?>(null) }
    var showDeleteDemoConfirm by remember { mutableStateOf(false) }
    var pendingDeleteTrackId by remember { mutableStateOf<String?>(null) }
    var showDeleteTrackConfirm by remember { mutableStateOf(false) }
    var pendingDeleteReleaseId by remember { mutableStateOf<String?>(null) }
    var showDeleteReleaseConfirm by remember { mutableStateOf(false) }
    var compareA by remember { mutableStateOf<String?>(null) }
    var compareB by remember { mutableStateOf<String?>(null) }
    var editingTrack by remember { mutableIntStateOf(-1) }
    var trackGenre by remember { mutableStateOf("") }
    var trackBpm by remember { mutableStateOf("") }
    var trackKey by remember { mutableStateOf("") }
    var trackLyrics by remember { mutableStateOf("") }
    var trackLyricsFormat by remember { mutableStateOf("Plain Text") }
    var trackLyricsFileName by remember { mutableStateOf("") }
    var lyricsImportBusy by remember { mutableStateOf(false) }
    var lyricsImportError by remember { mutableStateOf<String?>(null) }
    var trackProductionNotes by remember { mutableStateOf("") }
    var trackStatus by remember { mutableStateOf("Idea") }
    var showTrackEditor by remember { mutableStateOf(false) }
    var moodboardText by remember { mutableStateOf("") }
    var analyzingUri by remember { mutableStateOf<String?>(null) }
    var analysisBusy by remember { mutableStateOf(false) }
    var analysisResult by remember { mutableStateOf<AudioAnalysisResult?>(null) }
    var analysisError by remember { mutableStateOf<String?>(null) }
    var showMetadataEditor by remember { mutableStateOf(false) }
    var metadataEditingUri by remember { mutableStateOf<String?>(null) }
    var metadataEditingDemoId by remember { mutableStateOf<String?>(null) }
    var metadataBusy by remember { mutableStateOf(false) }
    var metadataError by remember { mutableStateOf<String?>(null) }
    var metadataTitle by remember { mutableStateOf("") }
    var metadataArtist by remember { mutableStateOf("") }
    var metadataAlbum by remember { mutableStateOf("") }
    var metadataGenre by remember { mutableStateOf("") }
    var metadataYear by remember { mutableStateOf("") }
    var metadataTrack by remember { mutableStateOf("") }
    var pendingMetadataFile by remember { mutableStateOf<File?>(null) }
    var pendingMetadataUri by remember { mutableStateOf<String?>(null) }
    var pendingMetadataDemoId by remember { mutableStateOf<String?>(null) }
    val analysisResults = remember { mutableStateMapOf<String, AudioAnalysisResult>() }
    val analysisStates = remember { mutableStateMapOf<String, String>() }
    var selectedPlayerUri by remember { mutableStateOf<String?>(null) }
    var activeDemoUri by remember { mutableStateOf<String?>(null) }
    var playerPosition by remember { mutableIntStateOf(0) }
    var playerDuration by remember { mutableIntStateOf(0) }
    var audioLevels by remember { mutableStateOf(List(32) { 0f }) }

    val incomingAudioUri = IncomingAudioIntent.uri

    // Read the PCM analysis feed only while the player screen is visible.
    LaunchedEffect(playingUri, selectedPlayerUri) {
        if (playingUri != null && selectedPlayerUri != null) {
            while (true) {
                audioLevels = AudioLevelStore.snapshot().toList()
                delay(33)
            }
        } else {
            audioLevels = List(32) { 0f }
        }
    }

    val backupExecutor = remember { Executors.newSingleThreadExecutor() }
    val projectStorageExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val controllerFuture = remember(ctx) {
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        MediaController.Builder(ctx, token).buildAsync()
    }

    DisposableEffect(controllerFuture) {
        controllerFuture.addListener({
            runCatching { controllerFuture.get() }
                .onSuccess { controller ->
                    player = controller
                    val restoredUri = controller.currentMediaItem?.localConfiguration?.uri?.toString()
                    activeDemoUri = restoredUri
                    playingUri = if (controller.isPlaying) restoredUri else null
                    playerPosition = controller.currentPosition.toInt().coerceAtLeast(0)
                    playerDuration = controller.duration.coerceAtLeast(0L)
                        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                }
                .onFailure { playbackMessage = "The audio service could not be connected." }
        }, Executor { command -> mainHandler.post(command) })
        onDispose {
            MediaController.releaseFuture(controllerFuture)
        }
    }

    fun stopPlayback() {
        runCatching {
            player?.stop()
            player?.clearMediaItems()
        }
        playingUri = null
        activeDemoUri = null
        playerPosition = 0
        playerDuration = 0
    }

    fun playDemo(uri: String) {
        val controller = player
        if (controller == null) {
            playbackMessage = "The audio player is still connecting. Please try again."
            return
        }

        playbackMessage = null
        if (autoOpenPlayer) selectedPlayerUri = uri
        if (activeDemoUri == uri && controller.currentMediaItem != null) {
            if (controller.isPlaying) {
                controller.pause()
                playingUri = null
            } else {
                controller.play()
                playingUri = uri
            }
            return
        }

        val details = projects.asSequence().flatMap { project ->
            project.songs.asSequence().flatMap { song ->
                song.demos.asSequence().map { demo -> Triple(project, song, demo) }
            }
        }.firstOrNull { it.third.uri == uri }

        val metadata = MediaMetadata.Builder()
            .setTitle(details?.third?.name ?: "CREATZ Demo")
            .setArtist("Unknown")
            .setAlbumTitle(details?.first?.name ?: "CREATZ")
            .build()
        val item = MediaItem.Builder()
            .setUri(Uri.parse(uri))
            .setMediaMetadata(metadata)
            .build()

        runCatching {
            controller.setMediaItem(item)
            controller.prepare()
            controller.play()
        }.onSuccess {
            activeDemoUri = uri
            playingUri = uri
            playerPosition = 0
            playerDuration = 0
        }.onFailure {
            playbackMessage = "This audio file could not be opened."
            stopPlayback()
        }
    }

    LaunchedEffect(player, incomingAudioUri) {
        val uri = incomingAudioUri
        if (player != null && !uri.isNullOrBlank()) {
            playDemo(uri)
            IncomingAudioIntent.uri = null
        }
    }

    DisposableEffect(player) {
        val controller = player
        if (controller == null) {
            onDispose { }
        } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    val uri = controller.currentMediaItem?.localConfiguration?.uri?.toString()
                    playingUri = if (isPlaying) uri else null
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    activeDemoUri = mediaItem?.localConfiguration?.uri?.toString()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) {
                        controller.seekTo(0)
                        playingUri = null
                        playerPosition = 0
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    playingUri = null
                    activeDemoUri = null
                    playerPosition = 0
                    playerDuration = 0
                    playbackMessage = when (error.errorCode) {
                        androidx.media3.common.PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                            "Audio file not found. Re-import the demo and try again."
                        androidx.media3.common.PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
                            "CREATZ cannot access this audio file. Re-import it and grant file access."
                        androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                        androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
                            "This audio format is not supported."
                        else -> "Playback failed (" + error.errorCodeName + "). Check the file and try again."
                    }
                }
            }
            controller.addListener(listener)
            onDispose { controller.removeListener(listener) }
        }
    }

    fun save() {
        val serialized = serializeProjects(projects)

        // Validation is diagnostic only: never discard a draft or block a user's save.
        // Rust remains the source of domain validation when the native library is available.
        RustAudioBridge.validateProjectJson(serialized)?.takeIf { it.isNotEmpty() }?.let { errors ->
            android.util.Log.w("CREATZ", "Project validation warnings: ${errors.joinToString("; ")}")
        }

        // File sync/atomic rename runs off the UI thread to avoid stalling playback or Compose.
        projectStorageExecutor.execute {
            // Commit the recovery mirror first. If this fails, do not advance Rust storage.
            val mirrorReady = prefs.edit()
                .putString("projects", serialized)
                .putBoolean("rust_project_store_authoritative", false)
                .commit()
            if (!mirrorReady) {
                android.util.Log.e("CREATZ", "Project recovery mirror could not be committed.")
                return@execute
            }

            val rustSaved = RustAudioBridge.saveProjectFile(rustProjectFile.absolutePath, serialized)
            if (rustSaved) {
                if (!prefs.edit().putBoolean("rust_project_store_authoritative", true).commit()) {
                    android.util.Log.w("CREATZ", "Rust storage succeeded; authority marker will be recovered from the compatibility mirror.")
                }
            } else {
                android.util.Log.e("CREATZ", "Rust project storage failed; the compatibility library remains the recovery source.")
            }
        }

        // Keep generated Rust IDs in Compose state as well as the persisted library.
        // Otherwise each save of an unsaved in-memory model could regenerate IDs.
        val normalized = parseProjects(serialized)
        if (normalized.size == projects.size) {
            projects = normalized
        }
    }

    /**
     * Prefer Rust for Track/Demo mutations. The Kotlin fallback remains for devices
     * where the native library cannot be loaded, preserving the existing save path.
     */
    fun applyRustLibraryMutation(
        operation: String,
        releaseId: String,
        trackId: String = "",
        entityId: String = "",
        entityJson: String = "null"
    ): Boolean {
        val normalizedInput = serializeProjects(projects)
        val normalizedState = parseProjects(normalizedInput)
        if (normalizedState.size != projects.size) return false
        projects = normalizedState
        val updatedJson = RustAudioBridge.applyTrackDemoMutation(
            projectJson = normalizedInput,
            operation = operation,
            releaseId = releaseId,
            trackId = trackId,
            entityId = entityId,
            entityJson = entityJson
        ) ?: return false
        val updatedProjects = parseProjects(updatedJson)
        val expectedProjectCount = when (operation) {
            "add_release" -> projects.size + 1
            "remove_release" -> projects.size - 1
            else -> projects.size
        }
        if (expectedProjectCount < 0 || updatedProjects.size != expectedProjectCount) return false

        // Check the affected parent and collection sizes before accepting a native result.
        // A valid JSON response alone is not proof that the requested mutation happened.
        val beforeRelease = projects.firstOrNull { it.id == releaseId }
        val afterRelease = updatedProjects.firstOrNull { it.id == releaseId }
        val entityStableId = runCatching { JSONObject(entityJson).optString("id") }
            .getOrDefault("")
        when (operation) {
            "add_release" -> if (entityStableId.isBlank() || updatedProjects.none { it.id == entityStableId }) return false
            "update_release" -> if (afterRelease == null || afterRelease.id != entityStableId) return false
            "remove_release" -> if (updatedProjects.any { it.id == releaseId }) return false
            "add_track", "update_track", "remove_track" -> {
                val expectedTrackCount = when (operation) {
                    "add_track" -> (beforeRelease?.songs?.size ?: return false) + 1
                    "remove_track" -> (beforeRelease?.songs?.size ?: return false) - 1
                    else -> beforeRelease?.songs?.size ?: return false
                }
                if (afterRelease == null || afterRelease.songs.size != expectedTrackCount) return false
                val trackExists = afterRelease.songs.any { it.id == if (operation == "remove_track") trackId else entityStableId }
                if (operation == "remove_track" && trackExists) return false
                if (operation != "remove_track" && (entityStableId.isBlank() || !trackExists)) return false
            }
            "add_demo", "update_demo", "remove_demo" -> {
                val beforeTrack = beforeRelease?.songs?.firstOrNull { it.id == trackId } ?: return false
                val afterTrack = afterRelease?.songs?.firstOrNull { it.id == trackId } ?: return false
                val expectedDemoCount = when (operation) {
                    "add_demo" -> beforeTrack.demos.size + 1
                    "remove_demo" -> beforeTrack.demos.size - 1
                    else -> beforeTrack.demos.size
                }
                if (afterTrack.demos.size != expectedDemoCount) return false
                val targetDemoId = if (operation == "remove_demo") entityId else entityStableId
                val demoExists = afterTrack.demos.any { it.id == targetDemoId }
                if (operation == "remove_demo" && demoExists) return false
                if (operation != "remove_demo" && (targetDemoId.isBlank() || !demoExists)) return false
            }
        }
        projects = updatedProjects
        save()
        return true
    }

    fun cleanupUnusedMediaReferences(candidateUris: Set<String>) {
        val unusedUris = candidateUris.filter { uri ->
            projects.none { release ->
                release.coverUri == uri ||
                    release.songs.any { track -> track.demos.any { demo -> demo.uri == uri } }
            }
        }
        unusedUris.forEach { uri ->
            if (activeDemoUri == uri) stopPlayback()
            if (selectedPlayerUri == uri) selectedPlayerUri = null
            if (compareA == uri) compareA = null
            if (compareB == uri) compareB = null
            analysisResults.remove(uri)
            analysisStates.remove(uri)

            // Only delete files created by CREATZ Restore. External content:// URIs
            // and arbitrary file:// URIs selected by the user are never touched.
            val parsed = runCatching { Uri.parse(uri) }.getOrNull()
            if (parsed?.scheme == "file") {
                val candidate = parsed.path?.let(::File)
                if (candidate != null) {
                    backupExecutor.execute {
                        val file = runCatching { candidate.canonicalFile }.getOrNull() ?: return@execute
                        val managedRoot = ctx.filesDir.listFiles()?.firstOrNull { root ->
                            root.isDirectory && root.name.startsWith("creatz_restore_") &&
                                runCatching {
                                    file.path.startsWith(root.canonicalPath + File.separator)
                                }.getOrDefault(false)
                        } ?: return@execute

                        if (file.isFile) file.delete()
                        fun pruneEmptyDirectories(directory: File) {
                            directory.listFiles()?.filter { it.isDirectory }?.forEach(::pruneEmptyDirectories)
                            if (directory != managedRoot && directory.isDirectory &&
                                directory.listFiles()?.isEmpty() == true) {
                                directory.delete()
                            }
                        }
                        pruneEmptyDirectories(managedRoot)
                        if (managedRoot.isDirectory && managedRoot.listFiles()?.isEmpty() == true) {
                            managedRoot.delete()
                        }
                    }
                }
            }
        }
    }

    fun updateDemo(demoId: String, transform: (DemoVersion) -> DemoVersion) {
        if (demoId.isBlank()) return
        val matches = projects.flatMap { project ->
            project.songs.flatMap { song ->
                song.demos.filter { it.id == demoId }.map { demo -> Triple(project, song, demo) }
            }
        }
        if (matches.size != 1) {
            android.util.Log.w("CREATZ", "Skipped demo mutation: expected one stable ID match, found ${matches.size}.")
            return
        }
        val (project, song, demo) = matches.single()
        val updated = transform(demo).copy(id = demo.id)
        val demoJson = JSONObject()
            .put("id", updated.id).put("name", updated.name).put("uri", updated.uri)
            .put("note", updated.note).put("createdAt", updated.createdAt)
            .put("favorite", updated.favorite).put("backupPath", updated.backupPath).toString()
        val applied = applyRustLibraryMutation(
            operation = "update_demo",
            releaseId = project.id,
            trackId = song.id,
            entityJson = demoJson
        )
        if (applied) {
            cleanupUnusedMediaReferences(setOf(demo.uri))
            return
        }
        projects = projects.map { release ->
            release.copy(songs = release.songs.map { track ->
                track.copy(demos = track.demos.map { item -> if (item.id == demoId) updated else item })
            })
        }
        save()
        cleanupUnusedMediaReferences(setOf(demo.uri))
    }

    fun deleteDemo(demoId: String): Boolean {
        if (demoId.isBlank()) return false
        val matches = projects.flatMap { release ->
            release.songs.flatMap { track ->
                track.demos.filter { it.id == demoId }.map { demo -> Triple(release, track, demo) }
            }
        }
        if (matches.size != 1) {
            android.util.Log.w("CREATZ", "Skipped demo deletion: expected one stable ID match, found ${matches.size}.")
            return false
        }
        val (release, track, demo) = matches.single()
        val removedByRust = applyRustLibraryMutation(
            operation = "remove_demo",
            releaseId = release.id,
            trackId = track.id,
            entityId = demo.id
        )
        if (!removedByRust) {
            projects = projects.map { item ->
                item.copy(songs = item.songs.map { song ->
                    song.copy(demos = song.demos.filterNot { it.id == demoId })
                })
            }
            save()
        }
        cleanupUnusedMediaReferences(setOf(demo.uri))
        return true
    }

    fun deleteTrack(trackId: String): Boolean {
        if (trackId.isBlank() || opened !in projects.indices) return false
        val release = projects[opened]
        // A Single must retain its one track; delete the release to remove the whole project.
        if (release.kind == "Single" && release.songs.size <= 1) return false
        val matches = release.songs.filter { it.id == trackId }
        if (matches.size != 1) {
            android.util.Log.w("CREATZ", "Skipped track deletion: expected one stable ID match, found ${matches.size}.")
            return false
        }
        val track = matches.single()
        val removedTrackIndex = release.songs.indexOfFirst { it.id == trackId }
        val removedByRust = applyRustLibraryMutation(
            operation = "remove_track",
            releaseId = release.id,
            trackId = track.id
        )
        if (!removedByRust) {
            projects = projects.toMutableList().also { list ->
                val releaseIndex = list.indexOfFirst { it.id == release.id }
                if (releaseIndex >= 0) {
                    val current = list[releaseIndex]
                    list[releaseIndex] = current.copy(songs = current.songs.filterNot { it.id == trackId })
                }
            }
            save()
        }
        cleanupUnusedMediaReferences(track.demos.map { it.uri }.toSet())
        if (selectedTrack >= 0) {
            selectedTrack = when {
                selectedTrack == removedTrackIndex -> -1
                removedTrackIndex in 0 until selectedTrack -> selectedTrack - 1
                else -> selectedTrack
            }
        }
        return true
    }

    fun deleteRelease(releaseId: String): Boolean {
        if (releaseId.isBlank()) return false
        val matches = projects.filter { it.id == releaseId }
        if (matches.size != 1) {
            android.util.Log.w("CREATZ", "Skipped release deletion: expected one stable ID match, found ${matches.size}.")
            return false
        }
        val release = matches.single()
        val wasOpen = projects.getOrNull(opened)?.id == releaseId
        val removedUris = (release.songs.flatMap { it.demos }.map { it.uri } + release.coverUri).toSet()
        val removedByRust = applyRustLibraryMutation(
            operation = "remove_release",
            releaseId = release.id
        )
        if (!removedByRust) {
            projects = projects.filterNot { it.id == releaseId }
            save()
        }
        cleanupUnusedMediaReferences(removedUris)
        if (wasOpen) {
            opened = -1
            selectedTrack = -1
        }
        return true
    }

    fun startAnalysis(uri: String, showDialog: Boolean = true) {
        if (analysisStates[uri] == "Analyzing…") return
        if (showDialog) {
            analyzingUri = uri
            analysisBusy = true
            analysisResult = null
            analysisError = null
        }
        analysisStates[uri] = "Analyzing…"
        analysisResults.remove(uri)
        backupExecutor.execute {
            val result = runCatching { AudioAnalyzer.analyze(ctx, Uri.parse(uri)) }
            mainHandler.post {
                result.onSuccess {
                    analysisResults[uri] = it
                    analysisStates[uri] = "Ready"
                    if (showDialog && analyzingUri == uri) analysisResult = it
                }.onFailure {
                    val message = it.message ?: "Could not analyze this audio file."
                    analysisStates[uri] = message
                    if (showDialog && analyzingUri == uri) analysisError = message
                }
                if (showDialog && analyzingUri == uri) analysisBusy = false
            }
        }
    }

    fun startMetadataEdit(demoId: String, uri: String) {
        metadataEditingDemoId = demoId
        metadataEditingUri = uri
        showMetadataEditor = true
        metadataBusy = true
        metadataError = null
        backupExecutor.execute {
            val result = runCatching { Mp3MetadataEditor.read(ctx, Uri.parse(uri)) }
            mainHandler.post {
                metadataBusy = false
                result.onSuccess {
                    metadataTitle = it.title
                    metadataArtist = it.artist
                    metadataAlbum = it.album
                    metadataGenre = it.genre
                    metadataYear = it.year
                    metadataTrack = it.track
                }.onFailure {
                    metadataError = it.message ?: "Could not read MP3 metadata."
                }
            }
        }
    }

    LaunchedEffect(activeDemoUri, player) {
        while (activeDemoUri != null) {
            val controller = player
            playerPosition = runCatching { controller?.currentPosition?.toInt() ?: 0 }.getOrDefault(0)
            playerDuration = runCatching { (controller?.duration ?: 0L).coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }.getOrDefault(0)
            val isCurrentlyPlaying = controller?.isPlaying == true
            playingUri = if (isCurrentlyPlaying) activeDemoUri else null
            // Keep beat phase smooth while playing, but reduce updates when paused.
            delay(if (isCurrentlyPlaying) 50 else 400)
        }
    }

    var backupBusy by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf("Check whether a new version is available.") }
    var latestUpdate by remember { mutableStateOf<ReleaseUpdate?>(null) }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    var showEditz by remember { mutableStateOf(false) }
    var editReleaseName by remember { mutableStateOf("") }
    var editReleaseGenre by remember { mutableStateOf("") }
    var editReleaseDescription by remember { mutableStateOf("") }
    var editReleaseCoverUri by remember { mutableStateOf("") }
    var editReleaseStage by remember { mutableStateOf("Concept") }

    DisposableEffect(backupExecutor) {
        onDispose { backupExecutor.shutdown() }
    }

    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { destination: Uri? ->
        if (destination != null) {
            val snapshot = projects
            backupBusy = true
            backupMessage = "Creating backup…"
            backupExecutor.execute {
                try {
                    val paths = linkedMapOf<String, String>()
                    var skippedAudio = 0
                    var skippedImages = 0
                    ctx.contentResolver.openOutputStream(destination)?.use { output ->
                        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
                            var index = 0
                            snapshot.forEach { project ->
                                if (project.coverUri.isNotBlank() && !paths.containsKey(project.coverUri)) {
                                    val coverUri = Uri.parse(project.coverUri)
                                    val coverInput = runCatching { ctx.contentResolver.openInputStream(coverUri) }.getOrNull()
                                    if (coverInput != null) {
                                        val coverPath = "images/${++index}_cover.jpg"
                                        zip.putNextEntry(ZipEntry(coverPath))
                                        coverInput.use { it.copyTo(zip, 16 * 1024) }
                                        zip.closeEntry()
                                        paths[project.coverUri] = coverPath
                                    } else skippedImages++
                                }
                                project.songs.forEach { song ->
                                    song.demos.forEach { demo ->
                                        if (!paths.containsKey(demo.uri)) {
                                            val sourceUri = Uri.parse(demo.uri)
                                            val input = runCatching { ctx.contentResolver.openInputStream(sourceUri) }.getOrNull()
                                            if (input != null) {
                                                val displayName = runCatching {
                                                    ctx.contentResolver.query(sourceUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                                                        if (cursor.moveToFirst()) cursor.getString(0) else null
                                                    }
                                                }.getOrNull()
                                                val safeName = (displayName ?: "audio").substringAfterLast('/')
                                                    .replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "audio" }
                                                val entryPath = "audio/${++index}_$safeName"
                                                zip.putNextEntry(ZipEntry(entryPath))
                                                input.use { it.copyTo(zip, 16 * 1024) }
                                                zip.closeEntry()
                                                paths[demo.uri] = entryPath
                                            } else {
                                                skippedAudio++
                                            }
                                        }
                                    }
                                }
                            }
                            val metadata = JSONObject()
                                .put("format", "CREATZ_BACKUP")
                                .put("version", 1)
                                .put("createdAt", System.currentTimeMillis())
                                .put("projects", JSONArray(serializeProjects(snapshot, paths)))
                            zip.putNextEntry(ZipEntry("backup.json"))
                            zip.write(metadata.toString().toByteArray(Charsets.UTF_8))
                            zip.closeEntry()
                        }
                    } ?: throw IllegalStateException("Could not create the backup file.")
                    mainHandler.post {
                        backupBusy = false
                        backupMessage = "Backup created. ${paths.values.count { it.startsWith("audio/") }} audio file(s), ${paths.values.count { it.startsWith("images/") }} cover image(s) included; ${skippedAudio} audio and ${skippedImages} image file(s) unavailable."
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        backupBusy = false
                        backupMessage = "Backup failed: ${error.message ?: "unknown error"}"
                    }
                }
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source: Uri? ->
        if (source != null) {
            backupBusy = true
            backupMessage = "Restoring backup…"
            backupExecutor.execute {
                var restoreDirectory: File? = null
                try {
                    val stagingDirectory = File(ctx.filesDir, ".creatz_restore_tmp_${UUID.randomUUID()}").apply {
                        if (!mkdirs()) throw IllegalStateException("Could not prepare restore storage.")
                    }
                    restoreDirectory = stagingDirectory
                    val audioDirectory = File(stagingDirectory, "audio").apply { mkdirs() }
                    val imageDirectory = File(stagingDirectory, "images").apply { mkdirs() }
                    val extracted = mutableMapOf<String, String>()
                    val seenEntries = mutableSetOf<String>()
                    var archiveEntryCount = 0
                    var metadataText: String? = null
                    var totalBytes = 0L
                    var missingAudioFiles = 0
                    var missingCoverImages = 0
                    ctx.contentResolver.openInputStream(source)?.use { input ->
                        ZipInputStream(BufferedInputStream(input)).use { zip ->
                            var entry = zip.nextEntry
                            while (entry != null) {
                                archiveEntryCount++
                                if (archiveEntryCount > 20000) {
                                    throw IllegalArgumentException("Backup contains too many entries.")
                                }
                                if (!entry.isDirectory && !seenEntries.add(entry.name)) {
                                    throw IllegalArgumentException("Backup contains duplicate entries.")
                                }
                                if (!entry.isDirectory && entry.name == "backup.json") {
                                    if (metadataText != null) throw IllegalArgumentException("Backup contains multiple metadata files.")
                                    val bytes = zip.readBytes()
                                    if (bytes.size > 20 * 1024 * 1024) throw IllegalArgumentException("Backup metadata is too large.")
                                    metadataText = String(bytes, Charsets.UTF_8)
                                } else if (!entry.isDirectory && (entry.name.startsWith("audio/") || entry.name.startsWith("images/"))) {
                                    val fileName = entry.name.substringAfterLast('/')
                                        .replace(Regex("[^A-Za-z0-9._-]"), "_")
                                    if (fileName.isNotBlank() && fileName != "." && fileName != "..") {
                                        val targetDirectory = if (entry.name.startsWith("images/")) imageDirectory else audioDirectory
                                        val target = File.createTempFile("creatz_", "_$fileName", targetDirectory)
                                        target.outputStream().buffered().use { out ->
                                            val buffer = ByteArray(16 * 1024)
                                            var count = zip.read(buffer)
                                            while (count >= 0) {
                                                if (count > 0) {
                                                    totalBytes += count
                                                    if (totalBytes > 2L * 1024 * 1024 * 1024) throw IllegalArgumentException("Backup audio exceeds the 2 GB safety limit.")
                                                    out.write(buffer, 0, count)
                                                }
                                                count = zip.read(buffer)
                                            }
                                        }
                                        extracted[entry.name] = target.absolutePath
                                    }
                                }
                                zip.closeEntry()
                                entry = zip.nextEntry
                            }
                        }
                    } ?: throw IllegalStateException("Could not open the selected backup.")
                    val metadata = JSONObject(metadataText ?: throw IllegalArgumentException("backup.json was not found."))
                    if (metadata.optString("format") != "CREATZ_BACKUP" || metadata.optInt("version") != 1) {
                        throw IllegalArgumentException("This backup format is not supported.")
                    }
                    val restoredProjects = metadata.getJSONArray("projects")
                    val finalDirectory = File(ctx.filesDir, "creatz_restore_${UUID.randomUUID()}")
                    if (!stagingDirectory.renameTo(finalDirectory)) {
                        throw IllegalStateException("Could not finalize restored media files.")
                    }
                    restoreDirectory = finalDirectory
                    extracted.toMap().forEach { (path, localFile) ->
                        extracted[path] = localFile.replace(stagingDirectory.absolutePath, finalDirectory.absolutePath)
                    }
                    for (i in 0 until restoredProjects.length()) {
                        val projectObject = restoredProjects.getJSONObject(i)
                        val coverPath = projectObject.optString("coverBackupPath")
                        val restoredCover = extracted[coverPath]
                        if (restoredCover != null) {
                            projectObject.put("coverUri", Uri.fromFile(File(restoredCover)).toString())
                        } else {
                            projectObject.put("coverUri", "")
                            if (coverPath.isNotBlank()) missingCoverImages++
                        }
                        projectObject.remove("coverBackupPath")
                        val songs = projectObject.optJSONArray("songs") ?: JSONArray()
                        for (j in 0 until songs.length()) {
                            val demos = songs.getJSONObject(j).optJSONArray("demos") ?: JSONArray()
                            val validDemos = JSONArray()
                            for (k in 0 until demos.length()) {
                                val demo = demos.getJSONObject(k)
                                val audioPath = demo.optString("backupPath")
                                val restoredFile = extracted[audioPath]
                                if (restoredFile != null) {
                                    demo.put("uri", Uri.fromFile(File(restoredFile)).toString())
                                } else {
                                    // Keep the version metadata as a recoverable draft instead of
                                    // silently deleting it when its source audio was unavailable.
                                    demo.put("uri", "")
                                    missingAudioFiles++
                                }
                                demo.remove("backupPath")
                                validDemos.put(demo)
                            }
                            songs.getJSONObject(j).put("demos", validDemos)
                        }
                    }
                    val restoredJson = RustAudioBridge.normalizeProjectJson(restoredProjects.toString())
                        ?: restoredProjects.toString()
                    val mirrorReady = prefs.edit()
                        .putString("projects", restoredJson)
                        .putBoolean("rust_project_store_authoritative", false)
                        .commit()
                    if (!mirrorReady) {
                        throw IllegalStateException("Could not save the project recovery mirror.")
                    }
                    val rustSaved = RustAudioBridge.saveProjectFile(rustProjectFile.absolutePath, restoredJson)
                    if (rustSaved && !prefs.edit().putBoolean("rust_project_store_authoritative", true).commit()) {
                        android.util.Log.w("CREATZ", "Restored projects were saved in Rust; authority marker will be recovered from the mirror.")
                    }
                    mainHandler.post {
                        projects = parseProjects(restoredJson)
                        opened = -1
                        page = 0
                        compareA = null
                        compareB = null
                        stopPlayback()
                        backupBusy = false
                        backupMessage = "Restore complete. ${projects.size} release(s) recovered. $missingAudioFiles demo(s) need audio and $missingCoverImages cover image(s) need to be re-selected."
                        // Stop the old player before removing media from the previous restore.
                        backupExecutor.execute {
                            ctx.filesDir.listFiles()?.filter {
                                it.isDirectory && it.name.startsWith("creatz_restore_") && it != restoreDirectory
                            }?.forEach { it.deleteRecursively() }
                        }
                    }
                } catch (error: Exception) {
                    restoreDirectory?.deleteRecursively()
                    mainHandler.post {
                        backupBusy = false
                        backupMessage = "Restore failed: ${error.message ?: "unknown error"}"
                    }
                }
            }
        }
    }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val albumIndex = opened
        if (uri != null && albumIndex in projects.indices) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            editReleaseCoverUri = uri.toString()
        }
    }

    val metadataSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/mpeg")
    ) { destination: Uri? ->
        val tempFile = pendingMetadataFile
        val sourceUri = pendingMetadataUri
        val sourceDemoId = pendingMetadataDemoId
        if (destination != null && tempFile != null && sourceUri != null && sourceDemoId != null) {
            metadataBusy = true
            backupExecutor.execute {
                val result = runCatching {
                    ctx.contentResolver.openOutputStream(destination, "w")?.use { output ->
                        tempFile.inputStream().buffered().use { input -> input.copyTo(output) }
                    } ?: throw IllegalStateException("Could not create the edited MP3 file.")
                }
                mainHandler.post {
                    metadataBusy = false
                    result.onSuccess {
                        runCatching {
                            ctx.contentResolver.takePersistableUriPermission(
                                destination, Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        updateDemo(sourceDemoId) { it.copy(uri = destination.toString()) }
                        showMetadataEditor = false
                        metadataError = null
                    }.onFailure {
                        metadataError = "Could not save the edited copy: ${it.message ?: "unknown error"}"
                    }
                    tempFile.delete()
                    pendingMetadataFile = null
                    pendingMetadataUri = null
                    pendingMetadataDemoId = null
                }
            }
        } else {
            tempFile?.delete()
            pendingMetadataFile = null
            pendingMetadataUri = null
            pendingMetadataDemoId = null
        }
    }

    val lyricsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val projectIndex = opened
        val trackIndex = editingTrack
        if (uri != null && projectIndex in projects.indices && trackIndex in projects[projectIndex].songs.indices) {
            lyricsImportBusy = true
            lyricsImportError = null
            backupExecutor.execute {
                val result = runCatching {
                    val displayName = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                        .orEmpty()
                    val content = ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IllegalStateException("Could not read this lyrics file.")
                    if (content.length > 1_048_576) throw IllegalStateException("Lyrics file is larger than 1 MB.")
                    val extension = displayName.substringAfterLast('.', "").lowercase()
                    val format = when {
                        extension == "lrc" || Regex("(?m)^\\s*\\[\\d{1,2}:\\d{2}").containsMatchIn(content) -> "LRC"
                        extension in listOf("ttml", "ttlm", "xml") || content.contains("<tt", ignoreCase = true) -> "TTML"
                        else -> "Plain Text"
                    }
                    Triple(content, format, displayName)
                }
                mainHandler.post {
                    lyricsImportBusy = false
                    result.onSuccess { (content, format, displayName) ->
                        val project = projects[projectIndex]
                        val song = project.songs[trackIndex]
                        projects = projects.toMutableList().also { list ->
                            list[projectIndex] = project.copy(songs = project.songs.toMutableList().also { songs ->
                                songs[trackIndex] = song.copy(lyrics = content, lyricsFormat = format, lyricsFileName = displayName)
                            })
                        }
                        trackLyrics = content
                        trackLyricsFormat = format
                        trackLyricsFileName = displayName
                        save()
                    }.onFailure {
                        lyricsImportError = it.message ?: "Could not import lyrics."
                    }
                }
            }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val albumIndex = opened
        val trackIndex = selectedTrack
        if (uri != null && albumIndex in projects.indices &&
            trackIndex in projects[albumIndex].songs.indices) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val project = projects[albumIndex]
            val song = project.songs[trackIndex]
            val nextNumber = song.demos.size + 1
            val demo = DemoVersion(
                name = if (nextNumber == 1) "Original demo" else "Demo $nextNumber",
                uri = uri.toString(),
                id = UUID.randomUUID().toString()
            )
            val demoJson = JSONObject()
                .put("id", demo.id).put("name", demo.name).put("uri", demo.uri)
                .put("note", demo.note).put("createdAt", demo.createdAt)
                .put("favorite", demo.favorite).put("backupPath", demo.backupPath).toString()
            val usedRust = applyRustLibraryMutation(
                operation = "add_demo",
                releaseId = project.id,
                trackId = song.id,
                entityJson = demoJson
            )
            if (!usedRust) {
                projects = projects.toMutableList().also { list ->
                    list[albumIndex] = project.copy(
                        songs = project.songs.toMutableList().also { songs ->
                            songs[trackIndex] = song.copy(demos = song.demos + demo)
                        }
                    )
                }
                save()
            }
            if (autoAnalyze) startAnalysis(uri.toString(), showDialog = false)
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = bg, surface = card, primary = accent,
            onBackground = Color.White, onSurface = Color.White, secondary = muted
        )
    ) {
        Scaffold(
            containerColor = bg,
            bottomBar = {
                Column {
                    val activeDemo = projects.asSequence().flatMap { project ->
                        project.songs.asSequence().flatMap { song ->
                            song.demos.asSequence().map { demo -> Triple(project, song, demo) }
                        }
                    }.firstOrNull { it.third.uri == activeDemoUri }
                    if (activeDemo != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
                                .border(1.dp, glassBorder, RoundedCornerShape(20.dp)),
                            color = Color(0xA8242938),
                            shape = RoundedCornerShape(20.dp),
                            tonalElevation = 5.dp,
                            shadowElevation = 5.dp
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable { selectedPlayerUri = activeDemo.third.uri }
                                        .padding(start = 11.dp, end = 8.dp, top = 10.dp, bottom = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.size(48.dp).background(Color(0xFF3A2933), RoundedCornerShape(12.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (activeDemo.first.coverUri.isNotBlank()) CoverArt(activeDemo.first.coverUri, Modifier.fillMaxSize())
                                        else Icon(Icons.Default.MusicNote, null, tint = accent, modifier = Modifier.size(24.dp))
                                    }
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(
                                            activeDemo.third.name,
                                            maxLines = 1,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White
                                        )
                                        Text(
                                            "Unknown  ·  ${activeDemo.first.name}",
                                            maxLines = 1,
                                            color = muted,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(top = 3.dp)
                                        )
                                    }
                                    IconButton(onClick = { playDemo(activeDemo.third.uri) }) {
                                        Icon(
                                            if (playingUri == activeDemo.third.uri) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = if (playingUri == activeDemo.third.uri) "Pause" else "Play",
                                            tint = Color.White,
                                            modifier = Modifier.size(27.dp)
                                        )
                                    }
                                    IconButton(onClick = { selectedPlayerUri = activeDemo.third.uri }) {
                                        Icon(Icons.Default.OpenInFull, contentDescription = "Open full player", tint = muted)
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { if (playerDuration > 0) (playerPosition.toFloat() / playerDuration).coerceIn(0f, 1f) else 0f },
                                    modifier = Modifier.fillMaxWidth().height(3.dp),
                                    color = accent,
                                    trackColor = Color(0x665C5364)
                                )
                            }
                        }
                    }
                    NavigationBar(containerColor = Color(0x8C202332), modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .padding(top = 9.dp, bottom = 22.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(28.dp))) {
                    listOf("Home", "CREATZ", "Library", "Settings").forEachIndexed { i, label ->
                        val targetPage = when (i) { 0 -> 0; 1 -> 1; 2 -> 2; else -> 4 }
                        val icon = when (i) {
                            0 -> Icons.Default.Home
                            1 -> Icons.Default.Album
                            2 -> Icons.Default.LibraryMusic
                            else -> Icons.Default.Settings
                        }
                        NavigationBarItem(
                            selected = page == targetPage,
                            onClick = { page = targetPage; opened = -1; selectedTrack = -1 },
                            icon = { Icon(icon, label) },
                            label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = accent, selectedTextColor = accent,
                                indicatorColor = Color(0x887D4966),
                                unselectedIconColor = muted, unselectedTextColor = muted
                            )
                        )
                    }
                    }
                }
            },
            floatingActionButton = {
                if (page == 1) {
                    FloatingActionButton(
                        onClick = { projectKind = "Album"; showDialog = true },
                        containerColor = accent
                    ) { Icon(Icons.Default.Add, "Create release") }
                }
            }
        ) { pad ->
            Column(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF171827), Color(0xFF090A12), Color(0xFF171321))
                    )
                ).padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)
            ) {
                Row(                    Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 25.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(42.dp)
                                .background(
                                    Brush.linearGradient(listOf(Color(0xFFFF9DBB), Color(0xFFB94F83), Color(0xFF573C78))),
                                    RoundedCornerShape(14.dp)
                                )
                                .border(1.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.GraphicEq, "CREATZ NEXT", tint = Color.White, modifier = Modifier.size(25.dp))
                        }
                        Column(Modifier.padding(start = 11.dp)) {
                            Text("CREATZ NEXT", color = Color.White, fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.1.sp, style = MaterialTheme.typography.titleMedium)
                            Text("MUSIC IDEA STUDIO", color = muted, style = MaterialTheme.typography.labelSmall,
                                letterSpacing = 1.35.sp)
                        }
                    }
                    Surface(
                        color = Color.White.copy(alpha = 0.07f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                    ) {
                        Text("NEXT", color = Color(0xFFFFB0C8), style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                }
                when (page) {
                    0 -> {
                        Box(
                            Modifier.fillMaxWidth().padding(bottom = 22.dp)
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF62435B).copy(alpha = 0.70f), Color(0xFF34334D).copy(alpha = 0.66f), Color(0xFF252D40).copy(alpha = 0.58f))
                                    ),
                                    RoundedCornerShape(28.dp)
                                )
                                .border(1.dp, Color.White.copy(alpha = 0.17f), RoundedCornerShape(28.dp))
                        ) {
                            Box(
                                Modifier.align(Alignment.TopEnd).size(190.dp)
                                    .background(
                                        Brush.radialGradient(listOf(Color(0xFFFF8FB5).copy(alpha = 0.22f), Color.Transparent)),
                                        RoundedCornerShape(100.dp)
                                    )
                            )
                            Column(Modifier.padding(horizontal = 21.dp, vertical = 23.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.width(22.dp).height(2.dp).background(accent, RoundedCornerShape(2.dp)))
                                    Text("  YOUR CREATIVE SPACE", color = Color(0xFFFFA8C3),
                                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.7.sp)
                                }
                                Text("Make something\nthat feels like you.", style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.ExtraBold, lineHeight = 39.sp, letterSpacing = (-0.6).sp)
                                Text("Ideas, demos and the journey behind every release.",
                                    color = Color(0xFFC5C1CF), style = MaterialTheme.typography.bodyMedium)
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(top = 5.dp)) {
                                    Icon(Icons.Default.AutoAwesome, null, tint = accent, modifier = Modifier.size(15.dp))
                                    Text("  YOUR NEXT GREAT IDEA STARTS HERE", color = Color.White.copy(alpha = 0.76f),
                                        style = MaterialTheme.typography.labelSmall, letterSpacing = 0.8.sp)
                                }
                            }
                        }
                        Surface(modifier = Modifier.fillMaxWidth(), color = Color(0xB52D2538),
                            shape = RoundedCornerShape(26.dp), border = BorderStroke(1.dp, glassBorder)) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("START A NEW RELEASE", color = accent, style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                        Text("What are we making?", color = Color.White, style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
                                    }
                                    Icon(Icons.Default.GraphicEq, null, tint = accent, modifier = Modifier.size(34.dp))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(onClick = { projectKind = "Album"; showDialog = true }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Album, null); Spacer(Modifier.width(6.dp)); Text("Album")
                                    }
                                    OutlinedButton(onClick = { projectKind = "Single"; showDialog = true }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.MusicNote, null); Spacer(Modifier.width(6.dp)); Text("Single")
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Heading("Your projects")
                            TextButton(onClick = { page = 2; opened = -1; selectedTrack = -1 }) { Text("See all", color = accent) }
                        }
                        val totalTracks = projects.sumOf { it.songs.size }
                        val totalDemos = projects.sumOf { release -> release.songs.sumOf { it.demos.size } }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("RELEASES" to projects.size.toString(), "TRACKS" to totalTracks.toString(),
                                "DEMOS" to totalDemos.toString()).forEach { item ->
                                Surface(Modifier.weight(1f), color = card, shape = RoundedCornerShape(17.dp)) {
                                    Column(Modifier.padding(vertical = 14.dp, horizontal = 12.dp)) {
                                        Text(item.first, color = muted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        Text(item.second, color = Color.White, style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                        Heading("Recently worked on")
                        if (projects.isEmpty()) {
                            Surface(Modifier.fillMaxWidth(), color = card, shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.LibraryMusic, null, tint = accent, modifier = Modifier.size(30.dp))
                                    Text("Your first idea belongs here", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                    Text("Create an Album or Single above. Your projects and demos will stay organized in Library.",
                                        color = muted, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        projects.take(3).forEachIndexed { i, p -> ProjectRow(p, i) { opened = i; selectedTrack = -1; page = 2 } }
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = { page = 2; opened = -1; selectedTrack = -1 }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.LibraryMusic, null); Spacer(Modifier.width(8.dp)); Text("Open Library")
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    1 -> {
                        Text("CREATE", color = accent, style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        Text("A new world\nbegins with one idea.", style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.ExtraBold, lineHeight = 38.sp, modifier = Modifier.padding(top = 8.dp))
                        Text("Choose the format. Shape the sound. Build your release.", color = muted,
                            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
                        Surface(Modifier.fillMaxWidth(), color = Color(0xFF251D29), shape = RoundedCornerShape(24.dp)) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("CHOOSE YOUR FORMAT", color = accent, style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Surface(Modifier.weight(1f).clickable { projectKind = "Album"; showDialog = true },
                                        color = card, shape = RoundedCornerShape(18.dp)) {
                                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Icon(Icons.Default.Album, null, tint = accent, modifier = Modifier.size(30.dp))
                                            Text("Album", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                                            Text("A collection of tracks, one bigger story.", color = muted, style = MaterialTheme.typography.bodySmall)
                                            Text("CREATE ALBUM  →", color = accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Surface(Modifier.weight(1f).clickable { projectKind = "Single"; showDialog = true },
                                        color = card, shape = RoundedCornerShape(18.dp)) {
                                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Icon(Icons.Default.MusicNote, null, tint = accent, modifier = Modifier.size(30.dp))
                                            Text("Single", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                                            Text("One track. One focused moment.", color = muted, style = MaterialTheme.typography.bodySmall)
                                            Text("CREATE SINGLE  →", color = accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(26.dp))
                        Heading("THE CREATION FLOW")
                        listOf(
                            "01" to ("Build your release" to "Name your project, choose its genre and define the concept."),
                            "02" to ("Shape each song" to "Set the track stage, BPM, key, lyrics and production notes."),
                            "03" to ("Collect every version" to "Add demos, compare A/B and keep the creative process together.")
                        ).forEach { step ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).background(glassFill, RoundedCornerShape(18.dp)).border(1.dp, glassBorder, RoundedCornerShape(18.dp)).padding(16.dp),
                                verticalAlignment = Alignment.Top) {
                                Text(step.first, color = accent, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
                                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                    Text(step.second.first, fontWeight = FontWeight.Bold)
                                    Text(step.second.second, color = muted, style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                        TextButton(onClick = { page = 2; opened = -1; selectedTrack = -1 }) {
                            Icon(Icons.Default.LibraryMusic, null); Spacer(Modifier.width(8.dp)); Text("Open Library")
                        }
                    }
                    2 -> {
                        if (opened !in projects.indices) {
                            Text("Library", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                            Text("All your projects, from first idea to final version.", color = muted,
                                modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
                            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("All", "Albums", "Singles").forEach { filter ->
                                    LiquidFilterPill(label = filter, selected = projectFilter == filter, onClick = { projectFilter = filter })
                                }
                            }
                            OutlinedTextField(
                                value = searchQuery, onValueChange = { searchQuery = it },
                                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                placeholder = { Text("Search projects, tracks or concepts") },
                                leadingIcon = { Icon(Icons.Default.Search, null) },
                                trailingIcon = { if (searchQuery.isNotEmpty()) IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Default.Close, "Clear search") } },
                                singleLine = true
                            )
                            val query = searchQuery.trim()
                            val filteredProjects = projects.withIndex().filter { (_, project) ->
                                (projectFilter == "All" || (projectFilter == "Albums" && project.kind == "Album") ||
                                    (projectFilter == "Singles" && project.kind == "Single")) &&
                                    (query.isBlank() ||
                                        listOf(project.name, project.genre, project.concept).any { it.contains(query, ignoreCase = true) } ||
                                        project.songs.any { song ->
                                            listOf(song.name, song.genre, song.status, song.musicalKey, song.lyrics, song.productionNotes)
                                                .any { it.contains(query, ignoreCase = true) }
                                        })
                            }
                            if (projects.isEmpty()) Placeholder("Your Library is empty", "Create an Album or Single in CREATZ. Every project will appear here automatically.")
                            else if (filteredProjects.isEmpty()) Placeholder("No matching projects", "Try another title, track name or concept.")
                            filteredProjects.forEach { (i, project) ->
                                ProjectRow(project, i) { opened = i; selectedTrack = -1; searchQuery = "" }
                            }
                        } else {
                            val project = projects[opened]
                            if (selectedTrack in project.songs.indices) {
                                val song = project.songs[selectedTrack]
                                TextButton(onClick = { selectedTrack = -1 }) {
                                    Icon(Icons.Default.ArrowBack, null); Spacer(Modifier.width(6.dp)); Text(project.name)
                                }
                                LaunchedEffect(opened, selectedTrack) {
                                    val currentSong = projects.getOrNull(opened)?.songs?.getOrNull(selectedTrack)
                                    if (currentSong != null) {
                                        trackGenre = currentSong.genre
                                        trackBpm = currentSong.bpm
                                        trackKey = currentSong.musicalKey
                                        trackLyrics = currentSong.lyrics
                                        trackLyricsFormat = currentSong.lyricsFormat
                                        trackLyricsFileName = currentSong.lyricsFileName
                                        trackProductionNotes = currentSong.productionNotes
                                        trackStatus = currentSong.status
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CoverArt(project.coverUri, Modifier.size(104.dp))
                                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                        Text("NOW WORKING ON", color = accent, style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                        Text(song.name, style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
                                        Text(project.name, color = muted, style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(top = 4.dp))
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    PlayerInfoTile(Modifier.weight(1f), "BPM", song.bpm.ifBlank { "—" })
                                    PlayerInfoTile(Modifier.weight(1f), "KEY", song.musicalKey.ifBlank { "—" })
                                    PlayerInfoTile(Modifier.weight(1f), "STAGE", song.status)
                                }
                                Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = {
                                        editingTrack = selectedTrack
                                        trackGenre = song.genre; trackBpm = song.bpm; trackKey = song.musicalKey
                                        trackLyrics = song.lyrics; trackLyricsFormat = song.lyricsFormat
                                        trackLyricsFileName = song.lyricsFileName; trackProductionNotes = song.productionNotes
                                        trackStatus = song.status; lyricsImportError = null; showTrackEditor = true
                                    }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Edit, null); Spacer(Modifier.width(6.dp)); Text("Song details")
                                    }
                                    Button(onClick = { audioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Add demo")
                                    }
                                }
                                Heading("Demo Versions")
                                if (song.demos.isEmpty()) Placeholder("No demos yet", "Add an audio file to start building versions of this song.")
                                song.demos.forEachIndexed { versionIndex, demo ->
                                    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)
                                        .background(glassFill, RoundedCornerShape(16.dp)).border(1.dp, glassBorder, RoundedCornerShape(16.dp)).padding(14.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.AudioFile, null, tint = accent, modifier = Modifier.size(22.dp))
                                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                                Text(demo.name, fontWeight = FontWeight.SemiBold)
                                                Text("Version ${versionIndex + 1}" + if (demo.note.isNotBlank()) " · ${demo.note}" else "",
                                                    color = muted, style = MaterialTheme.typography.bodySmall)
                                            }
                                            IconButton(onClick = { playDemo(demo.uri) }) {
                                                Icon(if (playingUri == demo.uri) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                    if (playingUri == demo.uri) "Pause demo" else "Play demo", tint = accent)
                                            }
                                            IconButton(onClick = { updateDemo(demo.id) { it.copy(favorite = !it.favorite) } }) {
                                                Icon(if (demo.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                                    "Toggle favorite", tint = if (demo.favorite) accent else muted)
                                            }
                                            IconButton(onClick = {
                                                editingDemoId = demo.id; editName = demo.name; editNote = demo.note; showDemoEditor = true
                                            }) { Icon(Icons.Default.MoreHoriz, "Edit demo", tint = muted) }
                                            IconButton(onClick = {
                                                pendingDeleteDemoId = demo.id
                                                showDeleteDemoConfirm = true
                                            }) { Icon(Icons.Default.DeleteOutline, "Delete demo", tint = muted) }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(onClick = { compareA = demo.uri }, modifier = Modifier.weight(1f)) {
                                                Text(if (compareA == demo.uri) "✓ Set A" else "Set A")
                                            }
                                            OutlinedButton(onClick = { compareB = demo.uri }, modifier = Modifier.weight(1f)) {
                                                Text(if (compareB == demo.uri) "✓ Set B" else "Set B")
                                            }
                                        }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(onClick = { startAnalysis(demo.uri) }, modifier = Modifier.weight(1f)) {
                                                Icon(Icons.Default.GraphicEq, null); Spacer(Modifier.width(5.dp)); Text("Key & BPM")
                                            }
                                            TextButton(onClick = { startMetadataEdit(demo.id, demo.uri) }, modifier = Modifier.weight(1f)) {
                                                Icon(Icons.Default.Edit, null); Spacer(Modifier.width(5.dp)); Text("Edit tags")
                                            }
                                        }
                                        when (analysisStates[demo.uri]) {
                                            "Analyzing…" -> Text("Analyzing key & BPM…", color = muted, style = MaterialTheme.typography.labelSmall)
                                            "Ready" -> analysisResults[demo.uri]?.let { result ->
                                                Text("${result.keyLabel}  •  ${result.bpm} BPM" +
                                                    if (showConfidence) "  •  Key ${result.keyConfidence}% / BPM ${result.bpmConfidence}%" else "",
                                                    color = accent, style = MaterialTheme.typography.labelMedium)
                                            }
                                            null -> Unit
                                            else -> Text("Analysis unavailable: ${analysisStates[demo.uri]}", color = muted, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                if (compareA != null || compareB != null) {
                                    Surface(color = card, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(14.dp)) {
                                            Text("A/B COMPARISON", color = accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                            Text("A: ${song.demos.firstOrNull { it.uri == compareA }?.name ?: "Choose a version"}", color = muted)
                                            Text("B: ${song.demos.firstOrNull { it.uri == compareB }?.name ?: "Choose another version"}", color = muted)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(onClick = { compareA?.let { playDemo(it) } }, enabled = song.demos.any { it.uri == compareA }, modifier = Modifier.weight(1f)) { Text("Play A") }
                                                OutlinedButton(onClick = { compareB?.let { playDemo(it) } }, enabled = song.demos.any { it.uri == compareB }, modifier = Modifier.weight(1f)) { Text("Play B") }
                                            }
                                        }
                                    }
                                }
                                if (playbackMessage != null) Text(playbackMessage!!, color = accent, style = MaterialTheme.typography.bodySmall)
                            } else {
                                TextButton(onClick = { opened = -1; selectedTrack = -1 }) {
                                    Icon(Icons.Default.ArrowBack, null); Spacer(Modifier.width(6.dp)); Text("All projects")
                                }
                                LaunchedEffect(opened) { moodboardText = projects.getOrNull(opened)?.moodboard.orEmpty() }
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CoverArt(project.coverUri, Modifier.size(148.dp))
                                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                            Text(project.kind.uppercase(), color = accent,
                                                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                                                letterSpacing = 1.sp)
                                            Text(project.name, style = MaterialTheme.typography.headlineSmall,
                                                fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                                            Text(project.genre.ifBlank { "Genre not set" }, color = muted,
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.padding(top = 5.dp))
                                            Text("${project.songs.size} ${if (project.kind == "Single") "track" else "tracks"}",
                                                color = muted, style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.padding(top = 3.dp))
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Surface(color = Color(0xA83A2B3B), shape = RoundedCornerShape(50)) {
                                            Text("Stage · ${project.stage}", color = accent,
                                                style = MaterialTheme.typography.labelMedium,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                                        }
                                        TextButton(onClick = {
                                            editReleaseName = project.name; editReleaseGenre = project.genre
                                            editReleaseDescription = project.concept; editReleaseCoverUri = project.coverUri
                                            editReleaseStage = project.stage; showEditz = true
                                        }) { Text("Edit project", color = accent, fontWeight = FontWeight.Bold) }
                                    }
                                }
                                Spacer(Modifier.height(24.dp))
                                Heading(if (project.kind == "Single") "Single Track" else "Track List")
                                if (project.kind == "Single" && project.songs.size == 1) {
                                    Text("A Single keeps at least one track. Delete the release to remove the entire project.",
                                        color = muted, style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
                                }
                                if (project.songs.isEmpty()) Placeholder("No tracks yet", "Add a track to start collecting demo versions.")
                                project.songs.forEachIndexed { index, track ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(bottom = 9.dp).background(card, RoundedCornerShape(16.dp)).border(1.dp, glassBorder, RoundedCornerShape(16.dp))
                                            .clickable { selectedTrack = index }.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("${index + 1}".padStart(2, '0'), color = accent, fontWeight = FontWeight.Bold)
                                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                            Text(track.name, fontWeight = FontWeight.SemiBold)
                                            Text("${track.demos.size} demo(s)  ·  ${track.status}", color = muted, style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (project.kind != "Single" || project.songs.size > 1) {
                                            IconButton(onClick = {
                                                pendingDeleteTrackId = track.id
                                                showDeleteTrackConfirm = true
                                            }) {
                                                Icon(Icons.Default.DeleteOutline, "Delete track", tint = muted)
                                            }
                                        }
                                        Icon(Icons.Default.ChevronRight, null, tint = muted)
                                    }
                                }
                                if (project.kind != "Single") {
                                    OutlinedTextField(songName, { songName = it }, modifier = Modifier.fillMaxWidth(),
                                        label = { Text("New track title") }, singleLine = true)
                                    Button(onClick = {
                                        if (songName.isNotBlank() && opened in projects.indices) {
                                            val current = projects[opened]
                                            val newTrack = Song(songName.trim(), id = UUID.randomUUID().toString())
                                            val trackJson = JSONObject()
                                                .put("id", newTrack.id).put("name", newTrack.name)
                                                .put("demos", JSONArray()).put("genre", newTrack.genre)
                                                .put("bpm", newTrack.bpm).put("musicalKey", newTrack.musicalKey)
                                                .put("lyrics", newTrack.lyrics).put("lyricsFormat", newTrack.lyricsFormat)
                                                .put("lyricsFileName", newTrack.lyricsFileName)
                                                .put("productionNotes", newTrack.productionNotes)
                                                .put("status", newTrack.status).toString()
                                            val usedRust = applyRustLibraryMutation(
                                                operation = "add_track",
                                                releaseId = current.id,
                                                entityJson = trackJson
                                            )
                                            if (!usedRust) {
                                                projects = projects.toMutableList().also {
                                                    it[opened] = current.copy(songs = current.songs + newTrack)
                                                }
                                                save()
                                            }
                                            songName = ""
                                        }
                                    }, modifier = Modifier.padding(top = 10.dp)) {
                                        Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Add track")
                                    }
                                }
                            }
                        }
                    }
                    4 -> {
                        Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("Make CREATZ work the way you create.", color = muted,
                            modifier = Modifier.padding(top = 6.dp, bottom = 24.dp))
                        Heading("Audio analysis")
                        SettingPreference("Auto Detect Key & BPM",
                            "Analyze each audio file as soon as it is added.", autoAnalyze) {
                            autoAnalyze = it
                            prefs.edit().putBoolean("setting_auto_analyze", it).apply()
                        }
                        SettingPreference("Show analysis confidence",
                            "Display estimated confidence with Key and BPM.", showConfidence) {
                            showConfidence = it
                            prefs.edit().putBoolean("setting_show_confidence", it).apply()
                        }
                        Spacer(Modifier.height(12.dp))
                        Heading("Playback")
                        SettingPreference("Open full player when playing a demo",
                            "Open Now Playing when you tap a demo's play button.", autoOpenPlayer) {
                            autoOpenPlayer = it
                            prefs.edit().putBoolean("setting_auto_open_player", it).apply()
                        }
                        Spacer(Modifier.height(12.dp))
                        Heading("Storage & backup")
                        Placeholder("Your files stay yours",
                            "Key & BPM analysis does not modify original audio. Metadata editing creates a separate edited MP3 copy.")
                        Button(
                            onClick = { backupLauncher.launch("CREATZ-Backup-${System.currentTimeMillis()}.zip") },
                            enabled = !backupBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Archive, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Create full backup")
                        }
                        OutlinedButton(
                            onClick = { showRestoreConfirm = true },
                            enabled = !backupBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Restore, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Restore from backup")
                        }
                        if (backupBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        backupMessage?.let { Text(it, color = accent, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp)) }
                        Spacer(Modifier.height(12.dp))
                        Spacer(Modifier.height(12.dp))
                        Heading("App updates")
                        Text(updateMessage, color = muted, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                        Button(onClick = {
                            updateChecking = true
                            updateMessage = "Checking GitHub Releases…"
                            val currentVersion = runCatching {
                                ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0.1.0"
                            }.getOrDefault("0.1.0")
                            checkForCreatzUpdate(currentVersion) { result ->
                                updateChecking = false
                                result.onSuccess { release ->
                                    latestUpdate = release
                                    updateMessage = when {
                                        !release.isNewer -> "You're up to date · $currentVersion"
                                        release.apkUrl == null -> "Version ${release.tag} is available, but its APK hasn't been attached yet."
                                        else -> "Update available · ${release.title}"
                                    }
                                }.onFailure {
                                    updateMessage = "Couldn't check for updates. Check your connection and try again."
                                }
                            }
                        }, enabled = !updateChecking, modifier = Modifier.fillMaxWidth()) {
                            if (updateChecking) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(Modifier.width(8.dp))
                            } else {
                                Icon(Icons.Default.SystemUpdate, null); Spacer(Modifier.width(8.dp))
                            }
                            Text(if (updateChecking) "Checking…" else "Check for updates")
                        }
                        latestUpdate?.takeIf { it.isNewer }?.let { release ->
                            if (release.notes.isNotBlank()) Text(release.notes, color = muted,
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                            OutlinedButton(onClick = {
                                val target = release.apkUrl ?: release.pageUrl
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target))) }
                            }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp))
                                Text(if (release.apkUrl != null) "Download update" else "Open release page")
                            }
                            Text("Android will ask you to confirm installation. Updates must use the same app-signing key as your installed copy.",
                                color = muted, style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                        Heading("About")
                        Column(Modifier.fillMaxWidth().background(card, RoundedCornerShape(16.dp)).border(1.dp, glassBorder, RoundedCornerShape(16.dp)).padding(16.dp)) {
                            Text("CREATZ", fontWeight = FontWeight.Bold, color = accent)
                            Text("Music Idea Studio • 0.1-demo", color = muted,
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                            Text("Offline-first • Local library", color = muted,
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
        if (showEditz && opened in projects.indices) {
            val release = projects[opened]
            AlertDialog(
                onDismissRequest = { showEditz = false },
                title = { Text("Edit release · Editz") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(editReleaseName, { editReleaseName = it }, label = { Text("${release.kind} title") }, singleLine = true)
                        OutlinedTextField(editReleaseGenre, { editReleaseGenre = it }, label = { Text("Genre") }, singleLine = true)
                        OutlinedTextField(editReleaseDescription, { editReleaseDescription = it }, label = { Text("Description") }, minLines = 3)
                        Text("RELEASE STAGE", color = accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            releaseStages.forEach { stage ->
                                LiquidFilterPill(label = stage, selected = editReleaseStage == stage, onClick = { editReleaseStage = stage })
                            }
                        }
                        OutlinedButton(
                            onClick = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Image, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (editReleaseCoverUri.isBlank()) "Add album artwork" else "Change album artwork")
                        }
                        Text("Choose an image from your device's photo library.", color = muted, style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (opened in projects.indices && editReleaseName.isNotBlank()) {
                            val current = projects[opened]
                            val updated = current.copy(
                                name = editReleaseName.trim(),
                                genre = editReleaseGenre.trim(),
                                concept = editReleaseDescription.trim(),
                                coverUri = editReleaseCoverUri,
                                stage = editReleaseStage
                            )
                            val releaseJson = JSONArray(serializeProjects(listOf(updated)))
                                .optJSONObject(0)?.toString() ?: "null"
                            val usedRust = applyRustLibraryMutation(
                                operation = "update_release",
                                releaseId = current.id,
                                entityJson = releaseJson
                            )
                            if (!usedRust) {
                                projects = projects.toMutableList().also { it[opened] = updated }
                                save()
                            }
                            cleanupUnusedMediaReferences(setOf(current.coverUri))
                        }
                        showEditz = false
                    }) { Text("Save") }
                },
                dismissButton = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                pendingDeleteReleaseId = release.id
                                showDeleteReleaseConfirm = true
                                showEditz = false
                            }
                        ) { Text("Delete release", color = accent) }
                        TextButton(onClick = { showEditz = false }) { Text("Cancel") }
                    }
                }
            )
        }
        if (showDeleteReleaseConfirm) {
            val targetRelease = pendingDeleteReleaseId?.let { id ->
                projects.firstOrNull { it.id == id }
            }
            AlertDialog(
                onDismissRequest = {
                    showDeleteReleaseConfirm = false
                    pendingDeleteReleaseId = null
                },
                title = { Text("Delete release?") },
                text = {
                    Text(
                        targetRelease?.let { release ->
                            "Delete \"${release.name}\" and all its tracks from CREATZ? The original audio and artwork files will remain on your device."
                        } ?: "This release is no longer available."
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = targetRelease != null,
                        onClick = {
                            pendingDeleteReleaseId?.let { deleteRelease(it) }
                            showDeleteReleaseConfirm = false
                            pendingDeleteReleaseId = null
                        }
                    ) { Text("Delete release", color = accent) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showDeleteReleaseConfirm = false
                        pendingDeleteReleaseId = null
                    }) { Text("Cancel") }
                }
            )
        }
        if (showRestoreConfirm) {
            AlertDialog(
                onDismissRequest = { showRestoreConfirm = false },
                title = { Text("Replace current library?") },
                text = {
                    Text("Restoring a backup replaces the albums and tracks currently stored in CREATZ. Create a backup first if you want to keep the current version.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        showRestoreConfirm = false
                        restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                    }) { Text("Choose backup") }
                },
                dismissButton = {
                    TextButton(onClick = { showRestoreConfirm = false }) { Text("Cancel") }
                }
            )
        }
        if (selectedPlayerUri != null) {
            val allDemos = projects.flatMap { project ->
                project.songs.flatMap { song ->
                    song.demos.map { demo -> Triple(project, song, demo) }
                }
            }
            val currentIndex = allDemos.indexOfFirst { it.third.uri == selectedPlayerUri }
            val current = allDemos.getOrNull(currentIndex)
            Dialog(
                onDismissRequest = { selectedPlayerUri = null },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(0.96f).padding(horizontal = 7.dp, vertical = 5.dp),
                    shape = RoundedCornerShape(30.dp),
                    color = Color(0xFF151319)
                ) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(horizontal = 25.dp, vertical = 17.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { selectedPlayerUri = null }) {
                                Icon(Icons.Default.KeyboardArrowDown, "Close player", tint = Color.White)
                            }
                            Spacer(Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("NOW PLAYING", color = accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Text("CREATZ PLAYER", color = muted, style = MaterialTheme.typography.labelSmall)
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { selectedPlayerUri = null }) {
                                Icon(Icons.Default.ExpandMore, "Minimize player", tint = muted)
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        if (current != null) {
                            AudioReactiveArtworkGlow(
                                audioLevels = audioLevels,
                                isPlaying = playingUri == current.third.uri,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                            ) {
                                if (current.first.coverUri.isNotBlank()) {
                                    CoverArt(current.first.coverUri, Modifier.fillMaxSize())
                                } else {
                                    Column(
                                        Modifier.fillMaxSize().background(Color(0xFF28222D), RoundedCornerShape(22.dp)),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Icon(Icons.Default.Album, null, tint = Color(0xFFE3B6C9), modifier = Modifier.size(100.dp))
                                        Text("CREATZ", color = Color(0xFFE3B6C9), fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                            Spacer(Modifier.height(22.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        current.third.name,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 2
                                    )
                                    Text(
                                        "Unknown",
                                        color = Color(0xFFE0B5C7),
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.padding(top = 5.dp),
                                        maxLines = 1
                                    )
                                    Text(
                                        current.first.name,
                                        color = muted,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(top = 2.dp),
                                        maxLines = 1
                                    )
                                }
                                Icon(Icons.Default.GraphicEq, "Audio playback", tint = accent, modifier = Modifier.size(27.dp))
                            }
                            Spacer(Modifier.height(24.dp))
                            Slider(
                                value = if (playerDuration > 0) playerPosition.coerceIn(0, playerDuration).toFloat() else 0f,
                                onValueChange = { value ->
                                    playerPosition = value.toInt()
                                    runCatching { player?.seekTo(value.toLong()) }
                                },
                                valueRange = 0f..playerDuration.coerceAtLeast(1).toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = accent,
                                    inactiveTrackColor = Color(0xFF403844)
                                )
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(formatPlayerTime(playerPosition), color = muted, style = MaterialTheme.typography.labelSmall)
                                Text(
                                    "-${formatPlayerTime((playerDuration - playerPosition).coerceAtLeast(0))}",
                                    color = muted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        allDemos.getOrNull(currentIndex - 1)?.let {
                                            selectedPlayerUri = it.third.uri
                                            playDemo(it.third.uri)
                                        }
                                    },
                                    enabled = currentIndex > 0,
                                    modifier = Modifier.size(54.dp)
                                ) {
                                    Icon(Icons.Default.SkipPrevious, "Previous demo", modifier = Modifier.size(35.dp),
                                        tint = if (currentIndex > 0) Color.White else muted)
                                }
                                FilledIconButton(
                                    onClick = { playDemo(current.third.uri) },
                                    modifier = Modifier.size(76.dp),
                                    shape = RoundedCornerShape(26.dp),
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = accent)
                                ) {
                                    Icon(
                                        if (playingUri == current.third.uri) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        "Play or pause",
                                        modifier = Modifier.size(42.dp),
                                        tint = Color.White
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        allDemos.getOrNull(currentIndex + 1)?.let {
                                            selectedPlayerUri = it.third.uri
                                            playDemo(it.third.uri)
                                        }
                                    },
                                    enabled = currentIndex >= 0 && currentIndex < allDemos.lastIndex,
                                    modifier = Modifier.size(54.dp)
                                ) {
                                    Icon(Icons.Default.SkipNext, "Next demo", modifier = Modifier.size(35.dp),
                                        tint = if (currentIndex >= 0 && currentIndex < allDemos.lastIndex) Color.White else muted)
                                }
                            }
                            Spacer(Modifier.height(27.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                val result = analysisResults[current.third.uri]
                                PlayerInfoTile(
                                    Modifier.weight(1f),
                                    "KEY",
                                    result?.keyLabel ?: if (analysisStates[current.third.uri] == "Analyzing…") "Scanning…" else "—"
                                )
                                PlayerInfoTile(Modifier.weight(1f), "BPM", result?.bpm?.toString() ?: "—")
                            }
                            val lyricLines = remember(current.second.lyrics, current.second.lyricsFormat) {
                                LyricsParser.parse(current.second.lyrics, current.second.lyricsFormat)
                            }
                            if (current.second.lyrics.isNotBlank()) {
                                val activeLyricIndex = lyricLines.indexOfLast { line ->
                                    line.startMs != null && line.startMs <= playerPosition.toLong()
                                }
                                Spacer(Modifier.height(24.dp))
                                Column(
                                    Modifier.fillMaxWidth().background(Color(0xFF211E26), RoundedCornerShape(20.dp)).padding(18.dp)
                                ) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("LYRICS", color = accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.weight(1f))
                                        Text(current.second.lyricsFormat, color = muted, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    if (lyricLines.isEmpty()) {
                                        Text("No readable lyric lines found.", color = muted)
                                    } else {
                                        lyricLines.forEachIndexed { index, line ->
                                            val isActive = line.startMs != null && index == activeLyricIndex
                                            Text(
                                                line.text.ifBlank { "♪" },
                                                color = if (isActive) Color.White else muted,
                                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                                style = if (isActive) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp)
                                            )
                                        }
                                    }
                                }
                            } else {
                                Spacer(Modifier.height(18.dp))
                                Placeholder("No lyrics yet", "Add lyrics from Track details to see them here while listening.")
                            }
                            if (current.third.note.isNotBlank()) {
                                Spacer(Modifier.height(16.dp))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = Color(0xFF211E26),
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Column(Modifier.padding(15.dp)) {
                                        Text("VERSION NOTES", color = accent, style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold)
                                        Text(current.third.note, color = muted, style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(top = 6.dp))
                                    }
                                }
                            }
                        } else {
                            Text("This demo is no longer available.", color = muted)
                        }
                        Spacer(Modifier.height(18.dp))
                    }
                }
            }
        }
        if (showTrackEditor) {
            AlertDialog(
                onDismissRequest = { showTrackEditor = false },
                title = { Text("Track details") },
                text = {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(trackGenre, { trackGenre = it }, label = { Text("Genre") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(trackBpm, { trackBpm = it.filter { ch -> ch.isDigit() }.take(3) }, label = { Text("BPM") }, modifier = Modifier.weight(1f), singleLine = true)
                            OutlinedTextField(trackKey, { trackKey = it }, label = { Text("Key") }, modifier = Modifier.weight(1f), singleLine = true)
                        }
                        Text("TRACK STAGE", color = accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            trackStages.forEach { stage ->
                                LiquidFilterPill(label = stage, selected = trackStatus == stage, onClick = { trackStatus = stage })
                            }
                        }
                        Text("LYRICS  •  ${trackLyricsFormat.uppercase()}", color = accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        if (trackLyricsFileName.isNotBlank()) Text(trackLyricsFileName, color = muted, style = MaterialTheme.typography.labelSmall)
                        OutlinedButton(onClick = { lyricsPicker.launch(arrayOf("*/*")) }, enabled = !lyricsImportBusy, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(8.dp)); Text(if (lyricsImportBusy) "Importing lyrics…" else "Import LRC / TTML / Text file")
                        }
                        if (lyricsImportBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        lyricsImportError?.let { Text(it, color = accent, style = MaterialTheme.typography.bodySmall) }
                        OutlinedTextField(trackLyrics, { trackLyrics = it; trackLyricsFormat = "Plain Text"; trackLyricsFileName = "" }, label = { Text("Lyrics text") }, minLines = 5)
                        Text("Imported timestamped files keep their timing until you edit the text manually.", color = muted, style = MaterialTheme.typography.labelSmall)
                        OutlinedTextField(trackProductionNotes, { trackProductionNotes = it }, label = { Text("Production notes") }, minLines = 3)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (opened in projects.indices && editingTrack in projects[opened].songs.indices) {
                            val project = projects[opened]
                            val updatedSong = project.songs[editingTrack].copy(
                                genre = trackGenre.trim(), bpm = trackBpm.trim(), musicalKey = trackKey.trim(),
                                lyrics = trackLyrics, lyricsFormat = trackLyricsFormat,
                                lyricsFileName = trackLyricsFileName, productionNotes = trackProductionNotes,
                                status = trackStatus.trim().ifBlank { "Idea" }
                            )
                            val trackJson = JSONObject()
                                .put("id", updatedSong.id).put("name", updatedSong.name)
                                .put("demos", JSONArray().also { array ->
                                    updatedSong.demos.forEach { demo ->
                                        array.put(JSONObject().put("id", demo.id).put("name", demo.name)
                                            .put("uri", demo.uri).put("note", demo.note)
                                            .put("createdAt", demo.createdAt).put("favorite", demo.favorite)
                                            .put("backupPath", demo.backupPath))
                                    }
                                })
                                .put("genre", updatedSong.genre).put("bpm", updatedSong.bpm)
                                .put("musicalKey", updatedSong.musicalKey).put("lyrics", updatedSong.lyrics)
                                .put("lyricsFormat", updatedSong.lyricsFormat)
                                .put("lyricsFileName", updatedSong.lyricsFileName)
                                .put("productionNotes", updatedSong.productionNotes)
                                .put("status", updatedSong.status).toString()
                            val usedRust = applyRustLibraryMutation(
                                operation = "update_track",
                                releaseId = project.id,
                                entityJson = trackJson
                            )
                            if (!usedRust) {
                                projects = projects.toMutableList().also { list ->
                                    list[opened] = project.copy(songs = project.songs.toMutableList().also { it[editingTrack] = updatedSong })
                                }
                                save()
                            }
                        }
                        showTrackEditor = false
                    }) { Text("Save details") }
                },
                dismissButton = { TextButton(onClick = { showTrackEditor = false }) { Text("Cancel") } }
            )
        }
        if (analyzingUri != null) {
            AlertDialog(
                onDismissRequest = { if (!analysisBusy) analyzingUri = null },
                title = { Text("Key & BPM Detector") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (analysisBusy) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("Decoding and analyzing audio on this device…", color = muted)
                        }
                        analysisError?.let { Text(it, color = accent) }
                        analysisResult?.let { result ->
                            Text(result.keyLabel, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                            Text("${result.bpm} BPM", style = MaterialTheme.typography.titleLarge, color = accent)
                            Text("Key estimate confidence: ${result.keyConfidence}%  •  Tempo estimate confidence: ${result.bpmConfidence}%", color = muted, style = MaterialTheme.typography.bodySmall)
                            Text("Estimates can vary with short intros, changing tempo, heavy percussion or ambiguous harmony.", color = muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { analyzingUri = null },
                        enabled = !analysisBusy
                    ) { Text("Close") }
                }
            )
        }
        if (showMetadataEditor) {
            AlertDialog(
                onDismissRequest = { if (!metadataBusy) showMetadataEditor = false },
                title = { Text("MP3 Metadata Editor") },
                text = {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Edit the embedded ID3 tags. CREATZ saves a new MP3 copy and keeps the original file unchanged.",
                            color = muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (metadataBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        metadataError?.let { Text(it, color = accent, style = MaterialTheme.typography.bodySmall) }
                        OutlinedTextField(metadataTitle, { metadataTitle = it }, label = { Text("Title") }, singleLine = true, enabled = !metadataBusy && metadataError == null)
                        OutlinedTextField(metadataArtist, { metadataArtist = it }, label = { Text("Artist") }, singleLine = true, enabled = !metadataBusy && metadataError == null)
                        OutlinedTextField(metadataAlbum, { metadataAlbum = it }, label = { Text("Album") }, singleLine = true, enabled = !metadataBusy && metadataError == null)
                        OutlinedTextField(metadataGenre, { metadataGenre = it }, label = { Text("Genre") }, singleLine = true, enabled = !metadataBusy && metadataError == null)
                        OutlinedTextField(metadataYear, { metadataYear = it }, label = { Text("Year") }, singleLine = true, enabled = !metadataBusy && metadataError == null)
                        OutlinedTextField(metadataTrack, { metadataTrack = it }, label = { Text("Track number") }, singleLine = true, enabled = !metadataBusy && metadataError == null)
                        Text("First release supports MP3 files with ID3 tags. Other audio formats are not modified.", color = muted, style = MaterialTheme.typography.labelSmall)
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !metadataBusy && metadataError == null && metadataEditingUri != null,
                        onClick = {
                            val source = metadataEditingUri
                            if (source != null && metadataEditingDemoId != null) {
                                metadataBusy = true
                                backupExecutor.execute {
                                    val output = File.createTempFile("creatz_edited_", ".mp3", ctx.cacheDir)
                                    val result = runCatching {
                                        Mp3MetadataEditor.writeCopy(
                                            ctx, Uri.parse(source), output,
                                            Mp3Metadata(metadataTitle, metadataArtist, metadataAlbum, metadataGenre, metadataYear, metadataTrack)
                                        )
                                    }
                                    mainHandler.post {
                                        result.onSuccess {
                                            pendingMetadataFile = output
                                            pendingMetadataUri = source
                                            pendingMetadataDemoId = metadataEditingDemoId
                                            metadataSaveLauncher.launch("CREATZ_edited.mp3")
                                        }.onFailure {
                                            metadataBusy = false
                                            output.delete()
                                            metadataError = "Metadata edit failed: ${it.message ?: "unknown error"}"
                                        }
                                    }
                                }
                            }
                        }
                    ) { Text("Save edited copy") }
                },
                dismissButton = {
                    TextButton(onClick = { if (!metadataBusy) showMetadataEditor = false }) { Text("Cancel") }
                }
            )
        }
        if (showDeleteDemoConfirm) {
            val targetDemo = pendingDeleteDemoId?.let { id ->
                projects.asSequence().flatMap { it.songs.asSequence() }
                    .flatMap { it.demos.asSequence() }.firstOrNull { it.id == id }
            }
            AlertDialog(
                onDismissRequest = {
                    showDeleteDemoConfirm = false
                    pendingDeleteDemoId = null
                },
                title = { Text("Delete demo version?") },
                text = {
                    Text(
                        targetDemo?.let { "Delete \"${it.name}\"? This only removes it from this release and does not delete the original audio file." }
                            ?: "This demo is no longer available."
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = targetDemo != null,
                        onClick = {
                            pendingDeleteDemoId?.let { deleteDemo(it) }
                            showDeleteDemoConfirm = false
                            pendingDeleteDemoId = null
                        }
                    ) { Text("Delete demo", color = accent) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showDeleteDemoConfirm = false
                        pendingDeleteDemoId = null
                    }) { Text("Cancel") }
                }
            )
        }
        if (showDeleteTrackConfirm) {
            val targetTrack = pendingDeleteTrackId?.let { id ->
                projects.getOrNull(opened)?.songs?.firstOrNull { it.id == id }
            }
            AlertDialog(
                onDismissRequest = {
                    showDeleteTrackConfirm = false
                    pendingDeleteTrackId = null
                },
                title = { Text("Delete track?") },
                text = {
                    Text(
                        targetTrack?.let { track ->
                            "Delete \"${track.name}\" and its demo references from this release? The original audio files will not be deleted."
                        } ?: "This track is no longer available."
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = targetTrack != null,
                        onClick = {
                            pendingDeleteTrackId?.let { deleteTrack(it) }
                            showDeleteTrackConfirm = false
                            pendingDeleteTrackId = null
                        }
                    ) { Text("Delete track", color = accent) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showDeleteTrackConfirm = false
                        pendingDeleteTrackId = null
                    }) { Text("Cancel") }
                }
            )
        }
        if (showDemoEditor) {
            AlertDialog(
                onDismissRequest = { showDemoEditor = false },
                title = { Text("Edit demo version") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(editName, { editName = it }, label = { Text("Version name") }, singleLine = true)
                        OutlinedTextField(editNote, { editNote = it }, label = { Text("Notes") }, minLines = 3)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val demoId = editingDemoId
                        if (demoId != null && editName.isNotBlank()) updateDemo(demoId) { it.copy(name = editName.trim(), note = editNote.trim()) }
                        showDemoEditor = false
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { showDemoEditor = false }) { Text("Cancel") } }
            )
        }
        if (showDialog) {
            AlertDialog(
                onDismissRequest = { showDialog = false },
                title = { Text("Create project") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Choose release type")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Album", "Single").forEach { type ->
                                LiquidFilterPill(label = type, selected = projectKind == type, onClick = { projectKind = type })
                            }
                        }
                        OutlinedTextField(albumName, { albumName = it }, label = { Text(if (projectKind == "Single") "Single release title" else "Album title") }, singleLine = true)
                        if (projectKind == "Single") {
                            OutlinedTextField(singleTrackName, { singleTrackName = it }, label = { Text("Track title") }, singleLine = true)
                            Text("A single starts with one track. You can add demo versions to it.", color = muted, style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedTextField(genre, { genre = it }, label = { Text("Genre") }, singleLine = true)
                        OutlinedTextField(concept, { concept = it }, label = { Text(if (projectKind == "Single") "Release notes (optional)" else "Album concept") }, minLines = 2)
                    }
                },
                confirmButton = {                    TextButton(onClick = {
                        if (albumName.isNotBlank()) {
                            val title = albumName.trim()
                            val created = if (projectKind == "Single") {
                                Project(title, genre.trim(), concept.trim(),
                                    songs = listOf(Song(singleTrackName.trim().ifBlank { title }, id = UUID.randomUUID().toString())),
                                    kind = "Single", id = UUID.randomUUID().toString())
                            } else {
                                Project(title, genre.trim(), concept.trim(), kind = "Album", id = UUID.randomUUID().toString())
                            }
                            val releaseJson = JSONArray(serializeProjects(listOf(created)))
                                .optJSONObject(0)?.toString() ?: "null"
                            val usedRust = applyRustLibraryMutation(
                                operation = "add_release",
                                releaseId = created.id,
                                entityJson = releaseJson
                            )
                            if (!usedRust) {
                                projects = projects + created
                                save()
                            }
                            albumName = ""
                            singleTrackName = ""
                            concept = ""
                            showDialog = false
                            page = 2
                            opened = -1
                            selectedTrack = -1
                        }
                    }) { Text("Create") }
                },
                dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancel") } }
            )
        }
    }
}

private fun formatPlayerTime(milliseconds: Int): String {
    val totalSeconds = (milliseconds / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}


@Composable
private fun LiquidFilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val fill by animateColorAsState(
        targetValue = if (selected) Color(0xB85B3D59) else Color(0x55323849),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "liquidPillFill"
    )
    val outline by animateColorAsState(
        targetValue = if (selected) Color(0xBFFFF0FA) else Color.White.copy(alpha = 0.13f),
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
        label = "liquidPillOutline"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.97f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 500f),
        label = "liquidPillScale"
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = fill,
        contentColor = if (selected) Color.White else muted,
        border = BorderStroke(if (selected) 1.2.dp else 0.8.dp, outline),
        modifier = Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (selected) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        }
    }
}

@Composable
private fun SettingPreference(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp)
            .background(card, RoundedCornerShape(16.dp)).border(1.dp, glassBorder, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(description, color = muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp))
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PlayerInfoTile(modifier: Modifier, label: String, value: String) {
    Column(
        modifier.background(card, RoundedCornerShape(16.dp)).border(1.dp, glassBorder, RoundedCornerShape(16.dp)).padding(16.dp)
    ) {
        Text(label, color = muted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Text(value, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 6.dp), maxLines = 1)
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 14.dp))
}

@Composable
private fun Placeholder(title: String, body: String) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 14.dp)
            .background(card, RoundedCornerShape(18.dp)).border(1.dp, glassBorder, RoundedCornerShape(18.dp)).padding(18.dp)
    ) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Text(body, color = muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun CoverArt(uri: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Album artwork can be several thousand pixels wide. Decode off the UI
    // thread and sample it down before allocating a bitmap to avoid jank/OOM.
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        key1 = uri,
        key2 = context
    ) {
        value = withContext(Dispatchers.IO) {
            if (uri.isBlank()) {
                null
            } else {
                runCatching {
                    val artworkUri = Uri.parse(uri)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(artworkUri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        null
                    } else {
                        var sampleSize = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 768) {
                            sampleSize *= 2
                        }
                        val options = BitmapFactory.Options().apply {
                            inSampleSize = sampleSize
                            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
                        }
                        context.contentResolver.openInputStream(artworkUri)?.use {
                            BitmapFactory.decodeStream(it, null, options)?.asImageBitmap()
                        }
                    }
                }.getOrNull()
            }
        }
    }
    Box(modifier.background(Color(0xFF443442), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap!!, contentDescription = "Album artwork", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Default.Album, null, tint = Color.White, modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun ProjectRow(p: Project, index: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 14.dp)
            .background(card, RoundedCornerShape(18.dp)).border(1.dp, glassBorder, RoundedCornerShape(18.dp)).clickable { onClick() }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(p.coverUri, Modifier.size(62.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(p.name, fontWeight = FontWeight.SemiBold)
            val totalDemos = p.songs.sumOf { it.demos.size }
            Text("${p.kind.uppercase()}  •  ${p.genre}  •  ${p.songs.size} ${if (p.kind == "Single") "track" else "tracks"}  •  $totalDemos demos", color = muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 5.dp))
            Text("Stage · ${p.stage}", color = accent, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun AudioReactiveArtworkGlow(
    audioLevels: List<Float>,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    // Animate each PCM band independently so the artwork glow follows the signal
    // without visibly stepping at the 30 Hz UI polling interval.
    val animatedLevels = audioLevels.map { level ->
        animateFloatAsState(
            targetValue = level.coerceIn(0f, 1f),
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 520f),
            label = "artwork-audio-level"
        ).value
    }
    val peak = (animatedLevels.maxOrNull() ?: 0f).coerceIn(0f, 1f)
    val energy = (animatedLevels.average().toFloat()).coerceIn(0f, 1f)
    val glowAlpha = if (isPlaying) 0.12f + peak * 0.76f else 0.08f
    val primary = Color(0xFFFF8FC2)
    val secondary = Color(0xFF70DFFF)

    Box(
        modifier = modifier.aspectRatio(1f),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = 5.dp.toPx()
            val corner = 28.dp.toPx()
            val frameSize = androidx.compose.ui.geometry.Size(
                size.width - inset * 2f,
                size.height - inset * 2f
            )
            val topLeft = Offset(inset, inset)
            val roundCorner = androidx.compose.ui.geometry.CornerRadius(corner)
            val sweep = Brush.sweepGradient(
                listOf(
                    secondary.copy(alpha = 0.22f + glowAlpha * 0.35f),
                    primary.copy(alpha = glowAlpha),
                    Color.White.copy(alpha = 0.28f + energy * 0.42f),
                    secondary.copy(alpha = 0.22f + glowAlpha * 0.35f)
                )
            )

            // The continuous bloom follows the measured signal energy.
            drawRoundRect(
                color = primary.copy(alpha = 0.035f + energy * 0.20f),
                topLeft = topLeft,
                size = frameSize,
                cornerRadius = roundCorner,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 13.dp.toPx() + peak * 8.dp.toPx()
                )
            )
            drawRoundRect(
                brush = sweep,
                topLeft = topLeft,
                size = frameSize,
                cornerRadius = roundCorner,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 1.5.dp.toPx() + peak * 2.4.dp.toPx()
                )
            )

            // Thirty-two live PCM energy bands travel around the artwork edge.
            val horizontalLength = (frameSize.width - corner * 2f).coerceAtLeast(1f)
            val verticalLength = (frameSize.height - corner * 2f).coerceAtLeast(1f)
            for (index in 0 until 32) {
                val level = (animatedLevels.getOrNull(index) ?: 0f).coerceIn(0f, 1f)
                val edgeIndex = index / 8
                val withinEdge = index % 8
                val fraction = (withinEdge + 0.5f) / 8f
                val halfSegment = when (edgeIndex) {
                    0, 2 -> horizontalLength / 8f * 0.31f
                    else -> verticalLength / 8f * 0.31f
                }
                val center = when (edgeIndex) {
                    0 -> Offset(inset + corner + horizontalLength * fraction, inset)
                    1 -> Offset(inset + frameSize.width, inset + corner + verticalLength * fraction)
                    2 -> Offset(inset + frameSize.width - corner - horizontalLength * fraction, inset + frameSize.height)
                    else -> Offset(inset, inset + frameSize.height - corner - verticalLength * fraction)
                }
                val start: Offset
                val end: Offset
                if (edgeIndex == 0 || edgeIndex == 2) {
                    start = Offset(center.x - halfSegment, center.y)
                    end = Offset(center.x + halfSegment, center.y)
                } else {
                    start = Offset(center.x, center.y - halfSegment)
                    end = Offset(center.x, center.y + halfSegment)
                }
                val bandColor = if (index % 3 == 0) secondary else primary
                if (level > 0.025f) {
                    drawLine(
                        color = bandColor.copy(alpha = 0.10f + level * 0.34f),
                        start = start,
                        end = end,
                        strokeWidth = 5.dp.toPx() + level * 7.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.18f + level * 0.76f),
                        start = start,
                        end = end,
                        strokeWidth = 0.8.dp.toPx() + level * 2.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            drawRoundRect(
                color = Color.White.copy(alpha = 0.10f + energy * 0.20f),
                topLeft = Offset(inset + 2.dp.toPx(), inset + 2.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(
                    frameSize.width - 4.dp.toPx(),
                    frameSize.height - 4.dp.toPx()
                ),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner - 2.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.8.dp.toPx())
            )
        }
        Box(
            Modifier.fillMaxSize().padding(13.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF28222D)),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}
