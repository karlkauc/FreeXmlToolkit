package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.fxt.freexmltoolkit.service.fundsxml.DownloadProgressCallback;
import org.fxt.freexmltoolkit.service.fundsxml.GitHubReleaseClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FundsXmlKnowledgeStoreTest {

    @TempDir
    Path temp;

    /** Serves files from a map instead of GitHub and records what was asked. */
    private static final class FakeClient extends GitHubReleaseClient {
        final Map<String, byte[]> files = new HashMap<>();
        final List<String> requested = new ArrayList<>();

        FakeClient() {
            super(uri -> {
                throw new IOException("no network in tests");
            });
        }

        @Override
        public void downloadFile(URI uri, Path destination, DownloadProgressCallback callback, String stage)
                throws IOException {
            String name = uri.toString().substring(FundsXmlKnowledgeStore.RELEASE_BASE.length());
            requested.add(name);
            byte[] body = files.get(name);
            if (body == null) {
                throw new IOException("404 " + name);
            }
            Files.write(destination, body);
        }
    }

    private FakeClient release(String... versions) throws IOException {
        FakeClient client = new FakeClient();
        Path build = temp.resolve("release");
        StringBuilder packs = new StringBuilder();
        String latest = null;
        for (String v : versions) {
            Path f = KnowledgeTestPacks.write(build, v);
            client.files.put(f.getFileName().toString(), Files.readAllBytes(f));
            boolean released = !v.endsWith("-unreleased");
            latest = released ? v : latest;
            packs.append(packs.isEmpty() ? "" : ",").append("""
                    {"schema_version": "%s", "released": %s, "file": "%s", "sha256": "%s"}"""
                    .formatted(v, released, f.getFileName(), FundsXmlKnowledgeStore.sha256(f)));
        }
        client.files.put("index.json", """
                {"format": "fundsxml-knowledge-index", "latest_released": "%s", "packs": [%s]}"""
                .formatted(latest, packs).getBytes(StandardCharsets.UTF_8));
        return client;
    }

    @Test
    void downloadsInstalledLatestAndUnreleasedPacksOnce() throws Exception {
        FakeClient client = release("4.2.9", "4.2.10", "4.2.11", "4.2.12-unreleased");
        FundsXmlKnowledgeStore store = new FundsXmlKnowledgeStore(temp.resolve("knowledge"));

        assertEquals(List.of("4.2.10", "4.2.11", "4.2.12-unreleased"), store.update(client, List.of("4.2.10")));
        assertEquals(List.of("4.2.10", "4.2.11", "4.2.12-unreleased"), List.copyOf(store.installed().keySet()));
        assertEquals("4.2.11", store.load("4.2.11").version());

        assertEquals(List.of(), store.update(client, List.of("4.2.10")), "unchanged packs are not fetched again");
        assertFalse(store.updateDue(List.of("4.2.10"), true));
        assertFalse(store.updateDue(List.of("3.1.0"), true), "a version the index does not offer is not looked for");
        assertTrue(store.updateDue(List.of("4.2.9"), false), "an offered but missing pack is fetched");
    }

    @Test
    void aPackWithTheWrongChecksumIsNotInstalled() throws Exception {
        FakeClient client = release("4.2.11");
        client.files.put("fundsxml-knowledge-4.2.11.json.gz", "tampered".getBytes(StandardCharsets.UTF_8));
        FundsXmlKnowledgeStore store = new FundsXmlKnowledgeStore(temp.resolve("knowledge"));

        IOException e = assertThrows(IOException.class, () -> store.update(client, List.of()));
        assertTrue(e.getMessage().contains("checksum"));
        assertTrue(store.installed().isEmpty());
        try (var left = Files.list(temp.resolve("knowledge"))) {
            assertEquals(List.of(), left.toList(), "no temporary file is left behind");
        }
    }

    @Test
    void anUnreleasedPackGoesWhenItsVersionIsReleased() throws Exception {
        FundsXmlKnowledgeStore store = new FundsXmlKnowledgeStore(temp.resolve("knowledge"));
        store.update(release("4.2.11", "4.2.12-unreleased"), List.of());
        store.update(release("4.2.11", "4.2.12"), List.of());
        assertEquals(List.of("4.2.11", "4.2.12"), List.copyOf(store.installed().keySet()));
    }

    @Test
    void theDefaultIsTheActiveVersionElseTheNewestReleased() throws Exception {
        Path dir = temp.resolve("knowledge");
        FundsXmlKnowledgeStore store = new FundsXmlKnowledgeStore(dir);
        assertEquals(Optional.empty(), store.defaultVersion("4.2.11"));
        KnowledgeTestPacks.write(dir, "4.2.10");
        KnowledgeTestPacks.write(dir, "4.2.11");
        KnowledgeTestPacks.write(dir, "4.2.12-unreleased");
        assertEquals(Optional.of("4.2.10"), store.defaultVersion("4.2.10"));
        assertEquals(Optional.of("4.2.11"), store.defaultVersion(null));
        assertEquals(Optional.of("4.2.11"), store.defaultVersion("4.1.0"));
    }
}
