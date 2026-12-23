package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Tests for SchemaResourceCache service.
 * Tests cache statistics, SSRF protection, and CacheStats record.
 * Note: Actual download tests are not included to avoid network dependency.
 */
class SchemaResourceCacheTest {

    private SchemaResourceCache cache;

    @BeforeEach
    void setUp() {
        // a failure remembered by an earlier test would answer for the network
        UnreachableSchemas.clear();
        UnreachableSchemas.setClock(null);
        cache = new SchemaResourceCache();
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() {
        UnreachableSchemas.clear();
        UnreachableSchemas.setClock(null);
    }

    // =========================================================================
    // CacheStats Record Tests
    // =========================================================================

    @Nested
    @DisplayName("CacheStats Record")
    class CacheStatsRecordTests {

        @Test
        @DisplayName("CacheStats stores values correctly")
        void storesValues() {
            SchemaResourceCache.CacheStats stats = new SchemaResourceCache.CacheStats(10, 5, 2, 8, 1024 * 1024);
            assertEquals(10, stats.cacheHits());
            assertEquals(5, stats.cacheMisses());
            assertEquals(2, stats.downloadErrors());
            assertEquals(8, stats.totalFiles());
            assertEquals(1024 * 1024, stats.totalSizeBytes());
        }

        @Test
        @DisplayName("Hit ratio with no accesses returns 0")
        void hitRatioNoAccesses() {
            SchemaResourceCache.CacheStats stats = new SchemaResourceCache.CacheStats(0, 0, 0, 0, 0);
            assertEquals(0.0, stats.getHitRatio());
        }

        @Test
        @DisplayName("Hit ratio calculated correctly")
        void hitRatioCalculation() {
            SchemaResourceCache.CacheStats stats = new SchemaResourceCache.CacheStats(75, 25, 0, 0, 0);
            assertEquals(75.0, stats.getHitRatio(), 0.001);
        }

        @Test
        @DisplayName("Hit ratio 100% for all hits")
        void hitRatioAllHits() {
            SchemaResourceCache.CacheStats stats = new SchemaResourceCache.CacheStats(100, 0, 0, 0, 0);
            assertEquals(100.0, stats.getHitRatio(), 0.001);
        }

        @Test
        @DisplayName("Format size in bytes")
        void formatSizeBytes() {
            SchemaResourceCache.CacheStats stats = new SchemaResourceCache.CacheStats(0, 0, 0, 0, 512);
            assertEquals("512 B", stats.getTotalSizeFormatted());
        }

        @Test
        @DisplayName("Format size in KB")
        void formatSizeKB() {
            SchemaResourceCache.CacheStats stats = new SchemaResourceCache.CacheStats(0, 0, 0, 0, 2048);
            assertEquals("2.0 KB", stats.getTotalSizeFormatted());
        }

        @Test
        @DisplayName("Format size in MB")
        void formatSizeMB() {
            SchemaResourceCache.CacheStats stats = new SchemaResourceCache.CacheStats(0, 0, 0, 0, 3 * 1024 * 1024);
            assertEquals("3.0 MB", stats.getTotalSizeFormatted());
        }

        @Test
        @DisplayName("Format size 0 bytes")
        void formatSizeZero() {
            SchemaResourceCache.CacheStats stats = new SchemaResourceCache.CacheStats(0, 0, 0, 0, 0);
            assertEquals("0 B", stats.getTotalSizeFormatted());
        }

        @Test
        @DisplayName("Record equality")
        void recordEquality() {
            SchemaResourceCache.CacheStats s1 = new SchemaResourceCache.CacheStats(1, 2, 3, 4, 5);
            SchemaResourceCache.CacheStats s2 = new SchemaResourceCache.CacheStats(1, 2, 3, 4, 5);
            assertEquals(s1, s2);
            assertEquals(s1.hashCode(), s2.hashCode());
        }
    }

    // =========================================================================
    // Cache Instance Tests
    // =========================================================================

    @Nested
    @DisplayName("Cache Instance")
    class CacheInstanceTests {

        @Test
        @DisplayName("Cache directory is not null")
        void cacheDirectoryNotNull() {
            assertNotNull(cache.getCacheDirectory());
        }

        @Test
        @DisplayName("Cache directory path contains expected structure")
        void cacheDirectoryPath() {
            String path = cache.getCacheDirectory().toString();
            assertTrue(path.contains(".freeXmlToolkit"));
            assertTrue(path.contains("cache"));
            assertTrue(path.contains("schemas"));
        }

        @Test
        @DisplayName("Cache index is not null")
        void cacheIndexNotNull() {
            assertNotNull(cache.getCacheIndex());
        }

        @Test
        @DisplayName("Initial stats have zero errors")
        void initialStatsZeroErrors() {
            SchemaResourceCache.CacheStats stats = cache.getStats();
            assertNotNull(stats);
            assertEquals(0, stats.downloadErrors());
        }
    }

    // =========================================================================
    // SSRF Protection Tests
    // =========================================================================

    @Nested
    @DisplayName("SSRF Protection")
    class SSRFProtectionTests {

        @Test
        @DisplayName("Blocks localhost URLs")
        void blocksLocalhost() {
            assertThrows(IOException.class,
                    () -> cache.getOrDownload("http://localhost/schema.xsd"));
        }

        @Test
        @DisplayName("Blocks 127.0.0.1 URLs")
        void blocksLoopback() {
            assertThrows(IOException.class,
                    () -> cache.getOrDownload("http://127.0.0.1/schema.xsd"));
        }

        @Test
        @DisplayName("Blocks private network URLs (10.x.x.x)")
        void blocksPrivateNetwork10() {
            assertThrows(IOException.class,
                    () -> cache.getOrDownload("http://10.0.0.1/schema.xsd"));
        }

        @Test
        @DisplayName("Blocks private network URLs (192.168.x.x)")
        void blocksPrivateNetwork192() {
            assertThrows(IOException.class,
                    () -> cache.getOrDownload("http://192.168.1.1/schema.xsd"));
        }

        @Test
        @DisplayName("Blocks cloud metadata endpoint")
        void blocksMetadata() {
            assertThrows(IOException.class,
                    () -> cache.getOrDownload("http://169.254.169.254/latest/meta-data/"));
        }

        @Test
        @DisplayName("SSRF error message mentions security")
        void ssrfErrorMessage() {
            IOException ex = assertThrows(IOException.class,
                    () -> cache.getOrDownload("http://localhost/schema.xsd"));
            assertTrue(ex.getMessage().toLowerCase().contains("security") ||
                    ex.getMessage().toLowerCase().contains("internal"));
        }
    }

    // =========================================================================
    // isCached Tests
    // =========================================================================

    @Nested
    @DisplayName("isCached")
    class IsCachedTests {

        @Test
        @DisplayName("Returns false for uncached URL")
        void uncachedUrl() {
            assertFalse(cache.isCached("http://nonexistent.example.com/schema.xsd"));
        }
    }

    // =========================================================================
    // Cache Stats Tests
    // =========================================================================

    @Nested
    @DisplayName("Cache Statistics")
    class CacheStatisticsTests {

        @Test
        @DisplayName("getStats returns valid stats")
        void validStats() {
            SchemaResourceCache.CacheStats stats = cache.getStats();
            assertNotNull(stats);
            assertTrue(stats.totalFiles() >= 0);
            assertTrue(stats.totalSizeBytes() >= 0);
        }
    }

    // =========================================================================
    // Save Index Tests
    // =========================================================================

    @Nested
    @DisplayName("Save Index")
    class SaveIndexTests {

        @Test
        @DisplayName("Save index does not throw")
        void saveIndexDoesNotThrow() {
            assertDoesNotThrow(() -> cache.saveIndex());
        }
    }

    // =========================================================================
    // Entry Management Tests
    // =========================================================================

    @Nested
    @DisplayName("Entry management")
    class EntryManagement {

        @Test
        void listsAndRemovesEntries(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
            SchemaResourceCache c = new SchemaResourceCache(dir);
            java.nio.file.Path f = dir.resolve("abc.xsd");
            java.nio.file.Files.writeString(f, "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema' targetNamespace='urn:t'/>");
            c.getCacheIndex().addOrUpdateEntry(SchemaCacheEntry.builder()
                    .localFilename("abc.xsd").remoteUrl("https://example.org/abc.xsd")
                    .downloadTimestamp(java.time.Instant.now()).fileSizeBytes(10).build());
            c.saveIndex();

            assertEquals(1, c.listEntries().size());
            assertEquals(f, c.pathOf(c.listEntries().getFirst()));
            assertTrue(c.entryForUrl("https://example.org/abc.xsd").isPresent());

            assertTrue(c.removeEntry("abc.xsd"));
            assertFalse(java.nio.file.Files.exists(f));
            assertTrue(c.listEntries().isEmpty());
            assertFalse(c.removeEntry("abc.xsd"));
        }

        @Test
        void separateDirectoriesAreIsolated(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
            SchemaResourceCache c = new SchemaResourceCache(dir.resolve("sub"));
            assertEquals(dir.resolve("sub"), c.getCacheDirectory());
            assertTrue(c.listEntries().isEmpty());
        }

        @Test
        void downloadFailureMessageNamesTheRootCause(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
            var ex = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                    () -> new SchemaResourceCache(dir).getOrDownload("https://schema.invalid/x.xsd"));
            assertTrue(ex.getMessage().contains("schema.invalid"), ex.getMessage());
            // the cause in words (unknown server or refused connection), with where to check
            assertTrue(ex.getMessage().contains("could not be found") || ex.getMessage().contains("refused the connection"),
                    "cause must be visible in the message: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("Network & Security"), ex.getMessage());
        }

        @Test
        void refreshOfUnsafeUrlIsEmpty(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
            assertTrue(new SchemaResourceCache(dir).refresh("http://127.0.0.1/x.xsd").isEmpty());
        }

        /**
         * A failed refresh must be non-destructive: the previously cached file and its index
         * entry survive. {@code .invalid} is reserved (RFC 2606), so the download fails
         * immediately without real network access.
         */
        @Test
        void failedRefreshKeepsTheCachedCopy(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
            SchemaResourceCache c = new SchemaResourceCache(dir);
            String url = "https://schema.invalid/keep.xsd";
            java.security.MessageDigest md5 = java.security.MessageDigest.getInstance("MD5");
            String name = java.util.HexFormat.of().formatHex(
                    md5.digest(url.getBytes(java.nio.charset.StandardCharsets.UTF_8))) + ".xsd";
            java.nio.file.Path cached = c.getCacheDirectory().resolve(name);
            java.nio.file.Files.writeString(cached, "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'/>");
            c.getCacheIndex().addOrUpdateEntry(SchemaCacheEntry.builder()
                    .localFilename(name).remoteUrl(url)
                    .downloadTimestamp(java.time.Instant.now()).fileSizeBytes(50).build());
            c.saveIndex();
            assertTrue(c.isCached(url), "precondition: the URL is cached");

            assertTrue(c.refresh(url).isEmpty(), "refresh of an unreachable URL must fail");

            assertTrue(java.nio.file.Files.exists(cached), "the cached file must survive a failed refresh");
            assertTrue(c.entryForUrl(url).isPresent(), "the index entry must survive a failed refresh");
            assertTrue(c.isCached(url));
        }
    }

    // =========================================================================
    // Download via ConnectionService (proxy credentials, HTTP 407)
    // =========================================================================

    @Nested
    @DisplayName("Download via ConnectionService")
    class DownloadViaConnectionService {

        private static final String XSD_BODY =
                "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema' targetNamespace='urn:t'/>";

        /** Stub ConnectionService that returns a fixed BinaryResponse or throws a fixed IOException. */
        private static final class StubConnectionService implements ConnectionService {
            private final BinaryResponse response;
            private final IOException failure;

            StubConnectionService(BinaryResponse response) {
                this.response = response;
                this.failure = null;
            }

            StubConnectionService(IOException failure) {
                this.response = null;
                this.failure = failure;
            }

            /** Calls of {@link #fetchBinary} and the URI of the last one. */
            int fetches;
            URI lastUri;

            @Override
            public BinaryResponse fetchBinary(URI uri) throws IOException {
                fetches++;
                lastUri = uri;
                if (failure != null) {
                    throw failure;
                }
                return response;
            }

            @Override
            public java.net.Proxy resolveProxy() {
                return null;
            }

            @Override
            public org.fxt.freexmltoolkit.domain.ConnectionResult executeHttpRequest(URI url) {
                throw new UnsupportedOperationException("not used by this test");
            }

            @Override
            public String getTextContentFromURL(URI uri) {
                throw new UnsupportedOperationException("not used by this test");
            }

            @Override
            public org.fxt.freexmltoolkit.domain.ConnectionResult testHttpRequest(URI url, java.util.Properties testProperties) {
                throw new UnsupportedOperationException("not used by this test");
            }
        }

        @Test
        @DisplayName("200 response writes bytes unchanged and records schema/http metadata")
        void successfulDownloadWritesBytesAndMetadata(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
            byte[] body = XSD_BODY.getBytes(StandardCharsets.UTF_8);
            ConnectionService.BinaryResponse response = new ConnectionService.BinaryResponse(
                    URI.create("https://example.org/t.xsd"), 200,
                    Map.of("Content-Type", "application/xml"), body);
            StubConnectionService stub = new StubConnectionService(response);
            SchemaResourceCache cache = new SchemaResourceCache(dir, stub);

            java.nio.file.Path localPath = cache.getOrDownload("https://example.org/t.xsd");

            assertArrayEquals(body, java.nio.file.Files.readAllBytes(localPath), "cached bytes must match the response body unchanged");

            var entry = cache.entryForUrl("https://example.org/t.xsd");
            assertTrue(entry.isPresent(), "an index entry must be recorded");
            assertEquals("urn:t", entry.get().schema().targetNamespace());
            assertEquals("application/xml", entry.get().http().contentType());
        }

        @Test
        @DisplayName("HTTP 407 (proxy authentication required) surfaces in the thrown IOException")
        void proxyAuthenticationRequiredSurfacesInMessage(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
            ConnectionService.BinaryResponse response = new ConnectionService.BinaryResponse(
                    URI.create("https://example.org/t.xsd"), 407, Map.of(), new byte[0]);
            StubConnectionService stub = new StubConnectionService(response);
            SchemaResourceCache cache = new SchemaResourceCache(dir, stub);

            IOException ex = assertThrows(IOException.class, () -> cache.getOrDownload("https://example.org/t.xsd"));
            assertTrue(ex.getMessage().contains("HTTP 407"), ex.getMessage());
        }

        @Test
        @DisplayName("transport failure from the ConnectionService (describeCause path) surfaces in the message")
        void transportFailureSurfacesInMessage(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
            StubConnectionService stub = new StubConnectionService(new IOException("Proxy Authentication Required"));
            SchemaResourceCache cache = new SchemaResourceCache(dir, stub);

            IOException ex = assertThrows(IOException.class, () -> cache.getOrDownload("https://example.org/t.xsd"));
            assertTrue(ex.getMessage().contains("Proxy Authentication Required"), ex.getMessage());
        }

        /**
         * Validation recompiles the schema on every run: an unreachable import cost the connection
         * timeout every time (telemetry 3.7.0: 21 s per validation on Windows). A failure is asked
         * again only after {@link UnreachableSchemas#TTL}.
         */
        @Test
        void aFailedDownloadIsNotRepeatedWithinTheTtl(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
            java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong(0);
            UnreachableSchemas.setClock(now::get);
            StubConnectionService stub = new StubConnectionService(new java.net.ConnectException("Connection timed out"));
            SchemaResourceCache cache = new SchemaResourceCache(dir, stub);
            String url = "https://example.org/unreachable.xsd";

            assertThrows(IOException.class, () -> cache.getOrDownload(url));
            IOException again = assertThrows(IOException.class, () -> cache.getOrDownload(url));
            assertEquals(1, stub.fetches, "the second request must not wait for the network again");
            assertTrue(again.getMessage().contains("a moment ago"), again.getMessage());

            now.addAndGet(UnreachableSchemas.TTL.toNanos() + 1);
            assertThrows(IOException.class, () -> cache.getOrDownload(url));
            assertEquals(2, stub.fetches, "asked again after the TTL");
        }

        @Test
        void aSuccessfulDownloadIsServedAgainFromTheCache(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
                throws Exception {
            ConnectionService.BinaryResponse response = new ConnectionService.BinaryResponse(
                    URI.create("https://example.org/t.xsd"), 200, Map.of(), XSD_BODY.getBytes(StandardCharsets.UTF_8));
            StubConnectionService stub = new StubConnectionService(response);
            SchemaResourceCache cache = new SchemaResourceCache(dir, stub);
            cache.getOrDownload("https://example.org/t.xsd");
            cache.getOrDownload("https://example.org/t.xsd");
            assertEquals(1, stub.fetches);
        }

        /** "http://host/my schemas/a.xsd" is no URI; it is fetched escaped, as Xerces would. */
        @Test
        void aLocationWithASpaceIsFetchedEscaped(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
            ConnectionService.BinaryResponse response = new ConnectionService.BinaryResponse(
                    URI.create("https://example.org/my%20schemas/t.xsd"), 200, Map.of(),
                    XSD_BODY.getBytes(StandardCharsets.UTF_8));
            StubConnectionService stub = new StubConnectionService(response);
            SchemaResourceCache cache = new SchemaResourceCache(dir, stub);

            java.nio.file.Path local = cache.getOrDownload("https://example.org/my schemas/t.xsd");

            assertEquals(URI.create("https://example.org/my%20schemas/t.xsd"), stub.lastUri);
            assertTrue(java.nio.file.Files.exists(local));
            // both spellings are one cache entry
            cache.getOrDownload("https://example.org/my%20schemas/t.xsd");
            assertEquals(1, stub.fetches);
        }
    }

    /** Telemetry 3.8.0: an unreachable import held a validation up for the 30 s connect timeout. */
    @Test
    void schemaDownloadsWaitAtMostEightSecondsForTheConnection(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        java.util.List<java.time.Duration> timeouts = new java.util.ArrayList<>();
        ConnectionService fake = org.mockito.Mockito.mock(ConnectionService.class);
        org.mockito.Mockito.when(fake.fetchBinary(org.mockito.ArgumentMatchers.any(java.net.URI.class),
                org.mockito.ArgumentMatchers.any(java.time.Duration.class))).thenAnswer(inv -> {
                    timeouts.add(inv.getArgument(1));
                    return new ConnectionService.BinaryResponse(inv.getArgument(0), 200, java.util.Map.of(),
                            "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"/>".getBytes());
                });
        new SchemaResourceCache(dir, fake).getOrDownload("https://schemas.example.com/a.xsd");
        assertEquals(java.util.List.of(java.time.Duration.ofSeconds(8)), timeouts);
    }

    private static SchemaResourceCache cacheAnswering(java.nio.file.Path dir, String body) throws Exception {
        ConnectionService fake = org.mockito.Mockito.mock(ConnectionService.class);
        org.mockito.stubbing.Answer<ConnectionService.BinaryResponse> answer = inv -> new ConnectionService.BinaryResponse(
                inv.getArgument(0), 200, java.util.Map.of(), body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        org.mockito.Mockito.when(fake.fetchBinary(org.mockito.ArgumentMatchers.any(java.net.URI.class))).thenAnswer(answer);
        org.mockito.Mockito.when(fake.fetchBinary(org.mockito.ArgumentMatchers.any(java.net.URI.class),
                org.mockito.ArgumentMatchers.any(java.time.Duration.class))).thenAnswer(answer);
        return new SchemaResourceCache(dir, fake);
    }

    @Test
    void whatIsNoSchemaIsNotCached(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        for (String body : new String[] {"<!DOCTYPE html><html><body>Sign in</body></html>", "<root/>", "not XML"}) {
            SchemaResourceCache cache = cacheAnswering(dir, body);
            assertThrows(java.io.IOException.class, () -> cache.getOrDownload("https://93.184.215.14/a.xsd"), body);
            assertTrue(cache.listEntries().isEmpty(), body);
        }
        SchemaResourceCache dtd = cacheAnswering(dir, "<!ELEMENT r EMPTY>");
        org.junit.jupiter.api.Assertions.assertNotNull(dtd.getOrDownload("https://93.184.215.14/a.dtd"));
    }

    @Test
    void aSchemaDoesNotAnswerForTheNamespaceOfAnotherHost(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        String body = "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema' targetNamespace='%s'/>";
        SchemaResourceCache foreign = cacheAnswering(dir.resolve("a"), body.formatted("http://victim.example/ns"));
        foreign.getOrDownload("https://93.184.215.14/a.xsd");
        assertTrue(foreign.findCachedByTargetNamespace("http://victim.example/ns").isEmpty());
        SchemaResourceCache own = cacheAnswering(dir.resolve("b"), body.formatted("http://93.184.215.14/ns"));
        own.getOrDownload("https://93.184.215.14/a.xsd");
        assertTrue(own.findCachedByTargetNamespace("http://93.184.215.14/ns").isPresent());
    }
}
