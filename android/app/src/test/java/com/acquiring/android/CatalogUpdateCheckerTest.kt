package com.acquiring.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class CatalogUpdateCheckerTest {

    private val snapshot = "a".repeat(64)

    private fun manifestJson(
        snapshotId: String = snapshot,
        songCount: Int = 41_000,
        downloadUrl: String = "https://github.com/o/r/releases/download/catalog-x/catalog.db.gz",
        schemaVersion: Int = 3,
        compressedChecksum: String = "b".repeat(64),
    ) = """
        {"schemaVersion":$schemaVersion,"snapshotId":"$snapshotId","generatedAt":"2026-12-18T00:00:00Z",
         "releaseTag":"catalog-x","songCount":$songCount,"browseRows":$songCount,"downloadUrl":"$downloadUrl",
         "files":[{"name":"catalog.db","byteSize":110000000,"checksum":"$snapshotId",
                   "compressedByteSize":76000000,"compressedChecksum":"$compressedChecksum"}],
         "futureField":true}
    """.trimIndent()

    @Test
    fun parsesTheReleaseManifestAndIgnoresUnknownFields() {
        val manifest = CatalogUpdateChecker.parse(manifestJson())
        assertEquals(snapshot, manifest.snapshotId)
        assertEquals(41_000, manifest.songCount)
        assertEquals(76_000_000L, manifest.archive.compressedByteSize)
    }

    @Test
    fun rejectsManifestsClientsCannotTrust() {
        listOf(
            manifestJson(schemaVersion = 4) to "schema",
            manifestJson(snapshotId = "XYZ") to "snapshot",
            manifestJson(songCount = 0) to "song count",
            manifestJson(downloadUrl = "http://insecure/catalog.db.gz") to "URL",
            manifestJson(compressedChecksum = "nope") to "checksum",
        ).forEach { (text, expected) ->
            val error = runCatching { CatalogUpdateChecker.parse(text) }.exceptionOrNull()
            assertTrue("expected failure mentioning $expected, got $error", error?.message?.contains(expected, ignoreCase = true) == true)
        }
    }

    @Test
    fun comparesSnapshotsNotTimestamps() {
        val manifest = CatalogUpdateChecker.parse(manifestJson(songCount = 41_050))
        assertEquals(CatalogUpdateChecker.Status.UpToDate, CatalogUpdateChecker.compare(manifest, snapshot, 41_050))
        assertEquals(
            CatalogUpdateChecker.Status.Available(manifest, newSongs = 50),
            CatalogUpdateChecker.compare(manifest, "c".repeat(64), 41_000)
        )
        // A catalog installed before snapshots were tracked is offered the update.
        assertTrue(CatalogUpdateChecker.compare(manifest, null, 41_050) is CatalogUpdateChecker.Status.Available)
        // A smaller catalog never shows a negative song delta.
        assertEquals(0, (CatalogUpdateChecker.compare(manifest, null, 42_000) as CatalogUpdateChecker.Status.Available).newSongs)
    }

    @Test
    fun checksAtMostDailyUnlessForced() {
        val day = CatalogUpdateChecker.CHECK_INTERVAL_MS
        assertTrue(CatalogUpdateChecker.shouldCheck(lastCheckMs = 0L, nowMs = 5L, force = false))
        assertFalse(CatalogUpdateChecker.shouldCheck(lastCheckMs = 1_000L, nowMs = 1_000L + day - 1, force = false))
        assertTrue(CatalogUpdateChecker.shouldCheck(lastCheckMs = 1_000L, nowMs = 1_000L + day, force = false))
        assertTrue(CatalogUpdateChecker.shouldCheck(lastCheckMs = 1_000L, nowMs = 1_001L, force = true))
        assertTrue("clock moved backwards", CatalogUpdateChecker.shouldCheck(lastCheckMs = 5_000L, nowMs = 1_000L, force = false))
    }

    @Test
    fun availabilityLabelShowsNewSongsAndSize() {
        val manifest = CatalogUpdateChecker.parse(manifestJson())
        assertEquals(
            "Update available · +1,234 songs · 72.5 MB",
            CatalogUpdateChecker.availabilityLabel(CatalogUpdateChecker.Status.Available(manifest, 1_234))
        )
        assertEquals("Update available · 72.5 MB", CatalogUpdateChecker.availabilityLabel(CatalogUpdateChecker.Status.Available(manifest, 0)))
        assertEquals("Catalog is up to date", CatalogUpdateChecker.availabilityLabel(CatalogUpdateChecker.Status.UpToDate))
        assertNull(CatalogUpdateChecker.availabilityLabel(CatalogUpdateChecker.Status.Unknown("offline")))
        assertNull(CatalogUpdateChecker.availabilityLabel(null))
    }

    @Test
    fun installedSnapshotIsRememberedAndClearedWithRefresh() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        CatalogAutoInstall.markRefreshed(context, snapshot, atMs = 10L)
        assertEquals(snapshot, CatalogAutoInstall.installedSnapshot(context))
        CatalogAutoInstall.markRefreshed(context, null, atMs = 20L)
        assertNull(CatalogAutoInstall.installedSnapshot(context))
    }

    @Test
    fun downloadThatDoesNotMatchTheManifestIsRejectedBeforeInstall() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val payload = ByteArrayOutputStream().also { bytes ->
            GZIPOutputStream(bytes).use { it.write("SQLite format 3\u0000 not really a catalog".toByteArray()) }
        }.toByteArray()
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val serving = thread(isDaemon = true) {
            runCatching {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (reader.readLine()?.isNotEmpty() == true) Unit
                    val out = socket.getOutputStream()
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\n" +
                            "Content-Type: application/gzip\r\nConnection: close\r\n\r\n").toByteArray()
                    )
                    out.write(payload)
                    out.flush()
                }
            }
        }
        try {
            val live = context.getDatabasePath(AppDatabase.DB_NAME)
            live.parentFile?.mkdirs()
            live.writeText("existing catalog")
            val manifest = CatalogUpdateChecker.parse(manifestJson())
            val result = DatabaseDownloader.downloadAndInstallCatalog(
                context = context,
                manifest = manifest,
                url = "http://127.0.0.1:${server.localPort}/catalog.db.gz"
            )
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("published checksum"))
            assertEquals("existing catalog", live.readText())
        } finally {
            server.close()
            serving.join(5_000)
        }
    }
}
