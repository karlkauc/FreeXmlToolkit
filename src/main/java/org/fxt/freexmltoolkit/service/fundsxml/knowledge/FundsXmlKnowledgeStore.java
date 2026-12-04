package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.service.fundsxml.GitHubReleaseClient;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The FundsXML knowledge packs on disk ({@code ~/.freeXmlToolkit/fundsxml/knowledge/}, next to the
 * {@code FundsXmlCache} folders): one
 * {@code fundsxml-knowledge-<schema version>.json.gz} per schema version, from the releases of
 * github.com/fundsxml/knowledge, with the {@code index.json} they came with.
 *
 * <p>{@link #update} downloads (FundsXML download and startup sync, never a tool call); {@link #load} reads and
 * keeps the most recently used packs in memory.
 */
public final class FundsXmlKnowledgeStore {

    private static final Logger logger = LogManager.getLogger(FundsXmlKnowledgeStore.class);

    /** Where the packs are published; {@code releases/latest/download/<file>} is stable across releases. */
    public static final String RELEASE_BASE = "https://github.com/fundsxml/knowledge/releases/latest/download/";
    static final String INDEX = "index.json";
    private static final Pattern PACK_FILE = Pattern.compile("fundsxml-knowledge-(.+)\\.json\\.gz");
    /** How often a startup looks for new packs when nothing is missing. */
    static final Duration REFRESH = Duration.ofDays(7);
    private static final int KEEP_LOADED = 2;

    private static FundsXmlKnowledgeStore instance;

    private final Path dir;
    private final Map<String, FundsXmlKnowledge> loaded = new LinkedHashMap<>(4, 0.75f, true);

    public FundsXmlKnowledgeStore(Path dir) {
        this.dir = dir;
    }

    public static synchronized FundsXmlKnowledgeStore getInstance() {
        if (instance == null) {
            // the folder of FundsXmlCache, without creating its folders (a tool list must not write)
            instance = new FundsXmlKnowledgeStore(Path.of(System.getProperty("user.home"), ".freeXmlToolkit",
                    "fundsxml", "knowledge"));
        }
        return instance;
    }

    public Path dir() {
        return dir;
    }

    /** @return installed schema versions → pack file, oldest version first */
    public Map<String, Path> installed() {
        Map<String, Path> out = new TreeMap<>(FundsXmlKnowledge::compareVersions);
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (Stream<Path> files = Files.list(dir)) {
            files.forEach(f -> {
                Matcher m = PACK_FILE.matcher(f.getFileName().toString());
                if (m.matches()) {
                    out.put(m.group(1), f);
                }
            });
        } catch (IOException e) {
            logger.warn("Cannot list the FundsXML knowledge packs in {}: {}", dir, e.getMessage());
        }
        return out;
    }

    /**
     * The version a tool answers for when none is asked: the active FundsXML schema version when its pack is
     * installed, else the newest released one, else the newest.
     */
    public Optional<String> defaultVersion(String activeSchemaVersion) {
        Map<String, Path> packs = installed();
        if (activeSchemaVersion != null && packs.containsKey(activeSchemaVersion)) {
            return Optional.of(activeSchemaVersion);
        }
        List<String> versions = new ArrayList<>(packs.keySet());
        for (int i = versions.size() - 1; i >= 0; i--) {
            if (!versions.get(i).endsWith("-unreleased")) {
                return Optional.of(versions.get(i));
            }
        }
        return versions.isEmpty() ? Optional.empty() : Optional.of(versions.get(versions.size() - 1));
    }

    /** Reads the pack of a version (kept in memory for the next call). */
    public synchronized FundsXmlKnowledge load(String version) throws IOException {
        FundsXmlKnowledge k = loaded.get(version);
        if (k != null) {
            return k;
        }
        Path file = installed().get(version);
        if (file == null) {
            throw new IOException("no FundsXML knowledge pack for schema version " + version);
        }
        k = FundsXmlKnowledge.load(file);
        loaded.put(version, k);
        while (loaded.size() > KEEP_LOADED) {
            loaded.remove(loaded.keySet().iterator().next());
        }
        return k;
    }

    /**
     * Whether a startup should run {@link #update}: a pack for an installed schema version is missing, or the
     * last look is older than {@link #REFRESH} and {@code refreshAllowed}.
     */
    public boolean updateDue(Collection<String> schemaVersions, boolean refreshAllowed) {
        Map<String, Path> packs = installed();
        if (packs.isEmpty() || schemaVersions.stream().anyMatch(v -> !packs.containsKey(v) && !knownMissing(v))) {
            return true;
        }
        if (!refreshAllowed) {
            return false;
        }
        try {
            return Files.getLastModifiedTime(dir.resolve(INDEX)).toInstant().isBefore(Instant.now().minus(REFRESH));
        } catch (IOException e) {
            return true;
        }
    }

    /** A version the last index did not offer (an old schema version): no reason to look again at each start. */
    private boolean knownMissing(String version) {
        try {
            JsonObject index = JsonParser.parseString(Files.readString(dir.resolve(INDEX))).getAsJsonObject();
            for (JsonElement p : index.getAsJsonArray("packs")) {
                if (version.equals(p.getAsJsonObject().get("schema_version").getAsString())) {
                    return false;
                }
            }
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Downloads the index and the packs that are new or changed: those of the given schema versions, of the
     * latest released version and of an unreleased one. Each file is checked against the sha256 of the index
     * before it replaces the old one.
     *
     * @return the versions downloaded
     */
    public synchronized List<String> update(GitHubReleaseClient client, Collection<String> schemaVersions)
            throws IOException {
        Files.createDirectories(dir);
        Path indexTmp = Files.createTempFile(dir, "index", ".tmp");
        List<String> downloaded = new ArrayList<>();
        try {
            client.downloadFile(URI.create(RELEASE_BASE + INDEX), indexTmp, null, "FundsXML knowledge index");
            JsonObject index = JsonParser.parseString(Files.readString(indexTmp, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            String latest = index.has("latest_released") && !index.get("latest_released").isJsonNull()
                    ? index.get("latest_released").getAsString() : null;
            for (JsonElement e : index.getAsJsonArray("packs")) {
                JsonObject entry = e.getAsJsonObject();
                String version = entry.get("schema_version").getAsString();
                boolean released = !entry.has("released") || entry.get("released").getAsBoolean();
                if (!schemaVersions.contains(version) && !version.equals(latest) && released) {
                    continue;
                }
                String file = entry.get("file").getAsString();
                if (!PACK_FILE.matcher(file).matches() || file.contains("/") || file.contains("\\")) {
                    logger.warn("Knowledge index names an unexpected file {}; skipped", file);
                    continue;
                }
                String sha = entry.get("sha256").getAsString();
                Path target = dir.resolve(file);
                if (Files.exists(target) && sha.equalsIgnoreCase(sha256(target))) {
                    continue;
                }
                Path tmp = Files.createTempFile(dir, "pack", ".tmp");
                try {
                    client.downloadFile(URI.create(RELEASE_BASE + file), tmp, null, "FundsXML knowledge " + version);
                    if (!sha.equalsIgnoreCase(sha256(tmp))) {
                        throw new IOException("checksum mismatch for " + file);
                    }
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    downloaded.add(version);
                } finally {
                    Files.deleteIfExists(tmp);
                }
            }
            // drop unreleased packs the index no longer has (the version was released meanwhile)
            for (Map.Entry<String, Path> p : installed().entrySet()) {
                if (p.getKey().endsWith("-unreleased") && index.getAsJsonArray("packs").asList().stream()
                        .noneMatch(x -> p.getKey().equals(x.getAsJsonObject().get("schema_version").getAsString()))) {
                    Files.deleteIfExists(p.getValue());
                }
            }
            Files.move(indexTmp, dir.resolve(INDEX), StandardCopyOption.REPLACE_EXISTING);
        } catch (RuntimeException e) {
            throw new IOException("unreadable FundsXML knowledge index: " + e.getMessage(), e);
        } finally {
            Files.deleteIfExists(indexTmp);
        }
        synchronized (this) {
            loaded.keySet().removeIf(downloaded::contains);
        }
        if (!downloaded.isEmpty()) {
            logger.info("FundsXML knowledge packs downloaded: {}", downloaded);
        }
        return downloaded;
    }

    static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) {
                md.update(buf, 0, n);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
