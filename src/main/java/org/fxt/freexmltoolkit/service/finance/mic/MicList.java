package org.fxt.freexmltoolkit.service.finance.mic;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The ISO 10383 list of Market Identifier Codes, downloaded once as CSV into a local file and refreshed when it is
 * older than the configured age. Unlike LEIs and ISINs no code of a document is sent anywhere: the whole public list
 * comes down, and the codes are checked against it on this computer. UI-free.
 */
public final class MicList {

    private static final Logger logger = LogManager.getLogger(MicList.class);

    /** The official list (ISO 20022 registration authority). */
    public static final String DEFAULT_URL = "https://www.iso20022.org/sites/default/files/ISO10383_MIC/ISO10383_MIC.csv";

    /** Downloads the list. */
    @FunctionalInterface
    public interface Fetcher {
        /**
         * @param uri the list's address
         * @return its bytes
         * @throws IOException when it cannot be read
         */
        byte[] fetch(URI uri) throws IOException;
    }

    private final Path file;
    private final Fetcher fetcher;
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private Map<String, MicRecord> records;
    private FileTime loadedStamp;

    /**
     * @param file    where the downloaded list is kept
     * @param fetcher how it is downloaded
     */
    public MicList(Path file, Fetcher fetcher) {
        this.file = file;
        this.fetcher = fetcher;
    }

    private static final class Holder {
        static final MicList INSTANCE = new MicList(
                Path.of(System.getProperty("user.home"), ".freeXmlToolkit", "mic", "ISO10383_MIC.csv"),
                MicList::fetchWithConnectionService);
    }

    private static volatile MicList override;

    /** @return the application's list ({@code ~/.freeXmlToolkit/mic}) */
    public static MicList shared() {
        MicList o = override;
        return o != null ? o : Holder.INSTANCE;
    }

    /** Test hook: replaces {@link #shared()} ({@code null} = the application's). */
    public static void setShared(MicList list) {
        override = list;
    }

    private static byte[] fetchWithConnectionService(URI uri) throws IOException {
        var connection = org.fxt.freexmltoolkit.di.ServiceRegistry.get(org.fxt.freexmltoolkit.service.ConnectionService.class);
        var response = connection.fetchBinary(uri);
        if (response.status() != 200) {
            throw org.fxt.freexmltoolkit.service.NetworkException.httpStatus(response.status(), uri, null);
        }
        return response.body();
    }

    // ---- reading ------------------------------------------------------------------------------

    /**
     * Reads the list.
     *
     * @param csv the text of {@code ISO10383_MIC.csv}
     * @return its entries by MIC
     * @throws IOException when the text is not that list (no {@code MIC} / {@code STATUS} column)
     */
    public static Map<String, MicRecord> parse(String csv) throws IOException {
        List<List<String>> rows = Csv.rows(csv);
        if (rows.isEmpty()) {
            throw new IOException("The MIC list is empty.");
        }
        Map<String, Integer> column = new HashMap<>();
        List<String> header = rows.getFirst();
        for (int i = 0; i < header.size(); i++) {
            column.put(header.get(i).strip().toUpperCase(Locale.ROOT), i);
        }
        if (!column.containsKey("MIC") || !column.containsKey("STATUS")) {
            throw new IOException("This is not the ISO 10383 MIC list (no MIC / STATUS column).");
        }
        Map<String, MicRecord> out = new LinkedHashMap<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String mic = cell(row, column, "MIC");
            if (mic.length() != 4) {
                continue;
            }
            out.put(mic, new MicRecord(mic, cell(row, column, "OPERATING MIC"),
                    "SGMT".equalsIgnoreCase(cell(row, column, "OPRT/SGMT")),
                    cell(row, column, "MARKET NAME-INSTITUTION DESCRIPTION"), cell(row, column, "LEGAL ENTITY NAME"),
                    cell(row, column, "LEI"), cell(row, column, "MARKET CATEGORY CODE"),
                    cell(row, column, "ISO COUNTRY CODE (ISO 3166)"), cell(row, column, "CITY"),
                    cell(row, column, "WEBSITE"), cell(row, column, "STATUS").toUpperCase(Locale.ROOT),
                    cell(row, column, "EXPIRY DATE")));
        }
        if (out.isEmpty()) {
            throw new IOException("The MIC list has no entries.");
        }
        return Map.copyOf(out);
    }

    private static String cell(List<String> row, Map<String, Integer> column, String name) {
        Integer i = column.get(name);
        return i == null || i >= row.size() ? "" : row.get(i).strip();
    }

    /** @return the downloaded list by MIC, empty while there is none */
    public synchronized Map<String, MicRecord> records() {
        try {
            if (!Files.isRegularFile(file)) {
                records = null;
                return Map.of();
            }
            FileTime stamp = Files.getLastModifiedTime(file);
            if (records == null || !stamp.equals(loadedStamp)) {
                records = parse(Files.readString(file, StandardCharsets.UTF_8));
                loadedStamp = stamp;
            }
            return records;
        } catch (IOException e) {
            logger.warn("MIC list {} cannot be read: {}", file, e.getMessage());
            records = Map.of();
            return records;
        }
    }

    /** @return when the list was downloaded, empty when there is none */
    public Optional<Instant> lastUpdated() {
        try {
            return Files.isRegularFile(file) ? Optional.of(Files.getLastModifiedTime(file).toInstant()) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** @return whether there is no list or it is older than {@code maxAge} */
    public boolean isStale(Duration maxAge) {
        return lastUpdated().map(t -> t.plus(maxAge).isBefore(Instant.now())).orElse(true);
    }

    /** @return where the list is kept */
    public Path file() {
        return file;
    }

    // ---- downloading --------------------------------------------------------------------------

    /**
     * Downloads the list and keeps it (the old one stays when the answer is not the list).
     *
     * @return the number of codes in it
     * @throws IOException when it cannot be downloaded or read
     */
    public int refresh() throws IOException {
        URI uri = URI.create(DEFAULT_URL);
        String text = new String(fetcher.fetch(uri), StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == '﻿') {
            text = text.substring(1);
        }
        Map<String, MicRecord> parsed = parse(text);
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        synchronized (this) {
            records = parsed;
            loadedStamp = Files.getLastModifiedTime(file);
        }
        logger.info("MIC list updated: {} codes", parsed.size());
        return parsed.size();
    }

    /**
     * The entries for {@code mics}: downloads the list first when there is none (a failure then throws), and
     * refreshes an older list in the background (this call answers from the one on disk).
     *
     * @param mics   the codes to look up
     * @param maxAge how old the list may be before it is refreshed
     * @return the entries found, by MIC (a code missing from the map is not in the list)
     * @throws IOException when there is no list and it cannot be downloaded
     */
    public Map<String, MicRecord> lookup(Set<String> mics, Duration maxAge) throws IOException {
        if (lastUpdated().isEmpty()) {
            refresh();
        } else if (isStale(maxAge) && refreshing.compareAndSet(false, true)) {
            Thread.ofVirtual().name("mic-list-refresh").start(() -> {
                try {
                    refresh();
                } catch (IOException | RuntimeException e) {
                    logger.info("MIC list not refreshed, the downloaded one is used: {}", e.getMessage());
                } finally {
                    refreshing.set(false);
                }
            });
        }
        Map<String, MicRecord> all = records();
        Map<String, MicRecord> found = new LinkedHashMap<>();
        for (String mic : mics) {
            MicRecord r = all.get(mic);
            if (r != null) {
                found.put(mic, r);
            }
        }
        return found;
    }

    /** RFC 4180 rows: quoted fields with doubled quotes, commas and line breaks inside. */
    static final class Csv {
        private Csv() {
        }

        static List<List<String>> rows(String text) {
            List<List<String>> rows = new ArrayList<>();
            List<String> row = new ArrayList<>();
            StringBuilder field = new StringBuilder();
            boolean quoted = false;
            boolean any = false;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (quoted) {
                    if (c == '"') {
                        if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                            field.append('"');
                            i++;
                        } else {
                            quoted = false;
                        }
                    } else {
                        field.append(c);
                    }
                    continue;
                }
                switch (c) {
                    case '"' -> {
                        quoted = true;
                        any = true;
                    }
                    case ',' -> {
                        row.add(field.toString());
                        field.setLength(0);
                        any = true;
                    }
                    case '\r' -> {
                        // the \n that follows ends the row
                    }
                    case '\n' -> {
                        if (any || field.length() > 0) {
                            row.add(field.toString());
                            rows.add(row);
                        }
                        row = new ArrayList<>();
                        field.setLength(0);
                        any = false;
                    }
                    default -> {
                        field.append(c);
                        any = true;
                    }
                }
            }
            if (any || field.length() > 0) {
                row.add(field.toString());
                rows.add(row);
            }
            return rows;
        }
    }
}
