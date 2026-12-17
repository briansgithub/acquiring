package com.acquiring.android

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request

/**
 * Reads the release channel's catalog-manifest.json (contracts/catalog/README.md)
 * and decides whether a newer song catalog is available than the installed one.
 * Conditional requests (ETag) keep repeated checks to a 304.
 */
object CatalogUpdateChecker {

    const val MANIFEST_URL =
        "https://github.com/briansgithub/acquiring/releases/download/v1.0.0-data/catalog-manifest.json"

    private const val PREFS = "catalog_update_check"
    private const val KEY_ETAG = "etag"
    private const val KEY_MANIFEST = "manifest_json"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    internal const val CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    private const val SUPPORTED_SCHEMA = 3

    private val json = Json { ignoreUnknownKeys = true }
    private val sha256 = Regex("[a-f0-9]{64}")

    @Serializable
    data class Manifest(
        val schemaVersion: Int,
        val snapshotId: String,
        val releaseTag: String? = null,
        val songCount: Int,
        val browseRows: Int = 0,
        val downloadUrl: String,
        val files: List<ManifestFile>,
    ) {
        val archive: ManifestFile get() = files.first { it.name == "catalog.db" }
    }

    @Serializable
    data class ManifestFile(
        val name: String,
        val byteSize: Long,
        val checksum: String,
        val compressedByteSize: Long,
        val compressedChecksum: String,
    )

    sealed interface Status {
        data object UpToDate : Status
        data class Available(val manifest: Manifest, val newSongs: Int) : Status
        data class Unknown(val reason: String) : Status
    }

    /** Parse and validate; throws IllegalArgumentException with the failing field. */
    fun parse(text: String): Manifest {
        val manifest = json.decodeFromString<Manifest>(text)
        require(manifest.schemaVersion == SUPPORTED_SCHEMA) { "Unsupported catalog schema ${manifest.schemaVersion}" }
        require(manifest.snapshotId.matches(sha256)) { "Invalid catalog snapshot id" }
        require(manifest.songCount > 0) { "Invalid song count" }
        require(manifest.downloadUrl.startsWith("https://")) { "Invalid catalog download URL" }
        val archive = manifest.files.firstOrNull { it.name == "catalog.db" }
        requireNotNull(archive) { "Manifest has no catalog.db entry" }
        require(archive.checksum.matches(sha256) && archive.compressedChecksum.matches(sha256)) { "Invalid catalog checksum" }
        require(archive.byteSize > 0 && archive.compressedByteSize > 0) { "Invalid catalog size" }
        return manifest
    }

    /** Pure decision used by the UI. An unknown installed snapshot offers the update. */
    fun compare(manifest: Manifest, installedSnapshotId: String?, installedSongCount: Int): Status =
        if (installedSnapshotId == manifest.snapshotId) {
            Status.UpToDate
        } else {
            Status.Available(manifest, newSongs = (manifest.songCount - installedSongCount).coerceAtLeast(0))
        }

    fun shouldCheck(lastCheckMs: Long, nowMs: Long, force: Boolean): Boolean =
        force || lastCheckMs <= 0L || nowMs < lastCheckMs || nowMs - lastCheckMs >= CHECK_INTERVAL_MS

    /**
     * The channel manifest, or null when it is not published yet (404). With
     * force=false a manifest fetched in the last 24 h is reused without a request.
     */
    suspend fun fetch(context: Context, force: Boolean, nowMs: Long = System.currentTimeMillis()): Result<Manifest?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val cached = prefs.getString(KEY_MANIFEST, null)
                if (cached != null && !shouldCheck(prefs.getLong(KEY_LAST_CHECK_MS, 0L), nowMs, force)) {
                    return@runCatching parse(cached)
                }
                val request = Request.Builder().url(MANIFEST_URL)
                if (cached != null) prefs.getString(KEY_ETAG, null)?.let { request.header("If-None-Match", it) }
                AppHttpClient.client.newCall(request.build()).execute().use { response ->
                    when {
                        response.code == 304 && cached != null -> {
                            prefs.edit().putLong(KEY_LAST_CHECK_MS, nowMs).apply()
                            parse(cached)
                        }
                        response.code == 404 -> {
                            prefs.edit().putLong(KEY_LAST_CHECK_MS, nowMs).remove(KEY_MANIFEST).remove(KEY_ETAG).apply()
                            null
                        }
                        response.isSuccessful -> {
                            val body = requireNotNull(response.body).string()
                            val manifest = parse(body)
                            prefs.edit()
                                .putString(KEY_MANIFEST, body)
                                .putString(KEY_ETAG, response.header("ETag"))
                                .putLong(KEY_LAST_CHECK_MS, nowMs)
                                .apply()
                            manifest
                        }
                        else -> error("Catalog check failed: HTTP ${response.code}")
                    }
                }
            }
        }

    suspend fun check(context: Context, installedSongCount: Int, force: Boolean = false): Status {
        val manifest = fetch(context, force).getOrElse { return Status.Unknown(it.message ?: "Catalog check failed") }
            ?: return Status.Unknown("No catalog manifest published yet")
        return compare(manifest, CatalogAutoInstall.installedSnapshot(context), installedSongCount)
    }

    fun availabilityLabel(status: Status?): String? = when (status) {
        is Status.Available -> buildString {
            append("Update available")
            if (status.newSongs > 0) append(" · +${"%,d".format(status.newSongs)} songs")
            append(" · ${formatMb(status.manifest.archive.compressedByteSize)}")
        }
        Status.UpToDate -> "Catalog is up to date"
        else -> null
    }

    fun formatMb(bytes: Long): String = "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
