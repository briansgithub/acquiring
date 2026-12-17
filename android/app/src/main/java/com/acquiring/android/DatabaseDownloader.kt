package com.acquiring.android

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

object DatabaseDownloader {

    /** The installed catalog: SHA-256 of the file as downloaded, and its song count. */
    data class InstalledCatalog(val snapshotId: String, val songCount: Long)

    private const val EXPECTED_BROWSE_SONGS = 40_609L

    private const val DEFAULT_CATALOG_URL =
        "https://github.com/briansgithub/acquiring/releases/download/v1.0.0-data/catalog.db.gz"

    /**
     * @param userDb ledger home. Manually harvested songs are adopted from the
     *   outgoing catalog before it is replaced; the caller replays them once it
     *   has reopened Room (see HarvestLedger).
     * @param manifest the channel's catalog-manifest.json, when published. The
     *   download then comes from its fixed-path URL and must hash to its
     *   snapshotId; without one the channel catalog.db.gz is used.
     */
    suspend fun downloadAndInstallCatalog(
        context: Context,
        currentDb: AppDatabase? = null,
        userDb: UserDataDatabase? = null,
        manifest: CatalogUpdateChecker.Manifest? = null,
        url: String = manifest?.downloadUrl ?: DEFAULT_CATALOG_URL,
        onProgress: (String) -> Unit = {}
    ): Result<InstalledCatalog> = withContext(Dispatchers.IO) {

        try {
            onProgress("Connecting to catalog download...")
            val request = Request.Builder().url(url).build()

            AppHttpClient.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Download failed: HTTP ${response.code}"))
                }

                val body = response.body ?: return@withContext Result.failure(Exception("Empty response body"))
                val contentLength = body.contentLength()

                val targetDbFile = context.getDatabasePath(AppDatabase.DB_NAME)
                val stagedDbFile = File(targetDbFile.parentFile, "${targetDbFile.name}.installing")

                // Ensure parent database directory exists
                targetDbFile.parentFile?.mkdirs()
                deleteDatabaseFiles(stagedDbFile)

                try {
                    val downloadBytes = manifest?.archive?.compressedByteSize ?: contentLength
                    onProgress(
                        if (downloadBytes > 0) {
                            "Downloading full library & chords (${CatalogUpdateChecker.formatMb(downloadBytes)})..."
                        } else {
                            "Downloading full library & chords..."
                        }
                    )
                    val rawDigest = MessageDigest.getInstance("SHA-256")

                    var lastPercent = -1
                    val countingStream = object : FilterInputStream(body.byteStream()) {
                        private var totalRead = 0L
                        private fun record(count: Int) {
                            if (count <= 0 || contentLength <= 0) return
                            totalRead += count
                            val percent = ((totalRead * 100) / contentLength).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress("Downloading catalog: $percent%")
                            }
                        }

                        override fun read(): Int = super.read().also { if (it >= 0) record(1) }
                        override fun read(b: ByteArray, off: Int, len: Int): Int =
                            super.read(b, off, len).also { record(it) }
                    }

                    // Stream-decompress directly to stagedDbFile to halve peak flash writes.
                    countingStream.use { rawStream ->
                        GZIPInputStream(rawStream, 16_384).use { gzStream ->
                            DigestOutputStream(FileOutputStream(stagedDbFile), rawDigest).use { outDbStream ->
                                val buffer = ByteArray(16_384)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val count = gzStream.read(buffer)
                                    if (count < 0) break
                                    outDbStream.write(buffer, 0, count)
                                }
                            }
                        }
                    }

                    // Hash of the file exactly as published, before any local schema touch-up.
                    val snapshotId = rawDigest.digest().joinToString("") { "%02x".format(it) }
                    if (manifest != null && snapshotId != manifest.snapshotId) {
                        throw IOException("Downloaded catalog does not match the published checksum")
                    }

                    onProgress("Preparing catalog update...")
                    ensureBrowseSchema(stagedDbFile)
                    val songCount = validateCatalog(context, stagedDbFile)

                    // Before the swap, while the outgoing catalog still exists:
                    // it is the only record of songs harvested before the ledger
                    // shipped. Never fatal — a catalog the user asked for must
                    // not fail over bookkeeping.
                    if (currentDb != null && userDb != null) {
                        runCatching { HarvestLedger.adopt(currentDb, stagedDbFile, userDb) }
                    }

                    onProgress("Installing catalog...")
                    currentDb?.close()
                    deleteDatabaseSidecars(targetDbFile)
                    replaceDatabaseAtomically(stagedDbFile, targetDbFile)

                    onProgress("Full library installed! (${"%,d".format(songCount)} songs ready with chords)")

                    Result.success(InstalledCatalog(snapshotId, songCount))
                } finally {
                    runCatching { deleteDatabaseFiles(stagedDbFile) }
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Keeps older catalog downloads openable by schema v3. New exports already
     * contain populated complexity/mode metadata; older exports receive a safe
     * alphabetical-only backfill without ever reading a dataBlob into memory.
     */
    private fun ensureBrowseSchema(databaseFile: File) {
        SQLiteDatabase.openDatabase(
            databaseFile.path,
            null,
            SQLiteDatabase.OPEN_READWRITE
        ).use { catalog ->
            catalog.beginTransaction()
            try {
                SongBrowseSchema.createStatements.forEach(catalog::execSQL)
                catalog.execSQL(SongBrowseSchema.BACKFILL_ENTRIES)
                catalog.execSQL(SongBrowseSchema.NORMALIZE_ALPHA_GROUPS)
                // Let Room validate the downloaded file and write its current
                // identity hash, even if an older export carried a v1 hash.
                catalog.execSQL("DROP TABLE IF EXISTS room_master_table")
                catalog.version = AppDatabase.SCHEMA_VERSION
                catalog.setTransactionSuccessful()
            } finally {
                catalog.endTransaction()
            }
        }
    }

    /** Validates the staged catalog and returns its song count. */
    private fun validateCatalog(context: Context, databaseFile: File): Long {
        val roomDatabase = Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            databaseFile.name
        )
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
        try {
            // Force Room's exact table/column/index validation before the live
            // database is closed or replaced.
            roomDatabase.openHelper.writableDatabase
        } finally {
            roomDatabase.close()
        }

        val songCount = SQLiteDatabase.openDatabase(
            databaseFile.path,
            null,
            SQLiteDatabase.OPEN_READONLY
        ).use { catalog ->
            catalog.rawQuery("PRAGMA quick_check", null).use { cursor ->
                if (!cursor.moveToFirst() || cursor.getString(0) != "ok") {
                    throw IOException("Downloaded catalog failed its integrity check")
                }
            }
            val songs = catalog.queryLong("SELECT COUNT(*) FROM songs")
            val browseEntries = catalog.queryLong("SELECT COUNT(*) FROM song_browse_entries")
            val browseEntriesWithChords = catalog.queryLong(
                """
                SELECT COUNT(*)
                FROM song_browse_entries AS entries
                INNER JOIN songs ON songs.slug = entries.slug
                WHERE songs.dataBlob IS NOT NULL
                """.trimIndent()
            )
            // Floors, not exact-equality: the catalog is expected to grow (new
            // discovery/harvest passes add songs), and an exact match would
            // make every future, larger download fail this check.
            if (
                songs < EXPECTED_BROWSE_SONGS ||
                browseEntries < EXPECTED_BROWSE_SONGS ||
                browseEntriesWithChords != browseEntries
            ) {
                throw IOException(
                    "Downloaded catalog is incomplete: " +
                        "$browseEntries browse rows, $browseEntriesWithChords with chords"
                )
            }
            songs
        }
        deleteDatabaseSidecars(databaseFile)
        return songCount
    }

    private fun SQLiteDatabase.queryLong(sql: String): Long =
        rawQuery(sql, null).use { cursor ->
            if (!cursor.moveToFirst()) 0L else cursor.getLong(0)
        }

    private fun replaceDatabaseAtomically(stagedDbFile: File, targetDbFile: File) {
        try {
            Files.move(
                stagedDbFile.toPath(),
                targetDbFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            return
        } catch (_: AtomicMoveNotSupportedException) {
            // Same-directory moves are normally atomic. Keep a recoverable
            // backup for filesystems that do not advertise atomic replacement.
        }

        val backupDbFile = File(targetDbFile.parentFile, "${targetDbFile.name}.backup")
        deleteDatabaseFiles(backupDbFile)
        var hasBackup = false
        try {
            if (targetDbFile.exists()) {
                Files.move(
                    targetDbFile.toPath(),
                    backupDbFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
                hasBackup = true
            }
            Files.move(
                stagedDbFile.toPath(),
                targetDbFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
            deleteDatabaseFiles(backupDbFile)
        } catch (installError: Exception) {
            if (hasBackup) {
                try {
                    Files.deleteIfExists(targetDbFile.toPath())
                    Files.move(
                        backupDbFile.toPath(),
                        targetDbFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (restoreError: Exception) {
                    installError.addSuppressed(restoreError)
                }
            }
            throw installError
        }
    }

    private fun deleteDatabaseFiles(databaseFile: File) {
        Files.deleteIfExists(databaseFile.toPath())
        deleteDatabaseSidecars(databaseFile)
    }

    private fun deleteDatabaseSidecars(databaseFile: File) {
        listOf("-wal", "-shm", "-journal").forEach { suffix ->
            Files.deleteIfExists(File(databaseFile.path + suffix).toPath())
        }
    }
}
