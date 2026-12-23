/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2026.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The installed taxonomies of the PK-Meldewesen: one folder per version under
 * {@code ~/.freeXmlToolkit/pk-meldewesen/} (or {@code -Dfxt.pk.dir}) holding the FMA's XSDs,
 * workbooks and documentation. The version shipped with the application is copied there on
 * first use; newer ones are imported from the FMA's download ZIP.
 *
 * <p>Every version folder also holds the rule stylesheet the checks run ({@link #RULES_FILE}). It is a copy of the
 * bundled one, kept up to date with the application as long as nobody changed it ({@link #RULES_MARKER} holds the
 * checksum of the bundled copy written last); a changed copy - or one brought along in an imported ZIP - is the
 * user's and is never overwritten.</p>
 */
public final class PkTaxonomy {

    private static final Logger logger = LogManager.getLogger(PkTaxonomy.class);

    /** The version folder of the bundled taxonomy. */
    public static final String BUNDLED_VERSION = "2.9.0-hotfix2";

    /** The bundled files (resource folder {@code /plugins/pkmeldewesen/taxonomy/<version>/}). */
    static final List<String> BUNDLED_FILES = List.of(
            "pk_meldung_pfq_2.9.0_Hotfix2.xsd", "pk_meldung_pfa_2.9.0_Hotfix2.xsd", "pk_meldung_pfe_2.9.0_Hotfix2.xsd",
            "PK-Meldewesen_Dokumentation 2.9.0_Hotfix2.pdf",
            "PK-Meldewesen_Business-Templates 2.9.0_Hotfix2.xlsx", "PK-Meldewesen_Dictionary 2.9.0_Hotfix2.xlsx",
            "PK-Meldewesen_Positionsbeschreibung 2.9.0_Hotfix2.xlsx", "PK-Meldewesen_Validierungen_2.9.0_Hotfix2.xlsx",
            "SOURCE.txt");

    /** The rule stylesheet of the quarterly report in a version folder. */
    public static final String RULES_FILE = "pk-pfq-rules.xslt";
    /** Next to {@link #RULES_FILE}: the SHA-256 of the bundled stylesheet last copied there. */
    static final String RULES_MARKER = ".pk-pfq-rules.bundled.sha256";

    private final Path baseDir;
    /** Version folders whose rule copy was checked in this session. */
    private final java.util.Set<String> rulesChecked = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** @param baseDir the folder holding one sub-folder per version */
    public PkTaxonomy(Path baseDir) {
        this.baseDir = baseDir;
    }

    /** @return the store in the user's folder ({@code -Dfxt.pk.dir} overrides it) */
    public static PkTaxonomy shared() {
        String override = System.getProperty("fxt.pk.dir");
        return new PkTaxonomy(override != null && !override.isBlank() ? Path.of(override)
                : Path.of(System.getProperty("user.home"), ".freeXmlToolkit", "pk-meldewesen"));
    }

    /** @return the folder holding the versions */
    public Path baseDir() {
        return baseDir;
    }

    /**
     * Copies the bundled taxonomy into the store unless it is there already (cheap when it is).
     *
     * @return the folder of the bundled version
     */
    public Path ensureBundled() {
        Path dir = baseDir.resolve(BUNDLED_VERSION);
        try {
            Files.createDirectories(dir);
            for (String name : BUNDLED_FILES) {
                Path target = dir.resolve(name);
                if (Files.isRegularFile(target)) {
                    continue;
                }
                try (InputStream in = PkTaxonomy.class.getResourceAsStream(
                        "/plugins/pkmeldewesen/taxonomy/" + BUNDLED_VERSION + "/" + name)) {
                    if (in == null) {
                        logger.warn("Bundled PK taxonomy file {} is missing", name);
                        continue;
                    }
                    Path temp = Files.createTempFile(dir, "pk", ".part");
                    Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                }
            }
        } catch (IOException e) {
            logger.warn("Could not install the bundled PK taxonomy: {}", e.getMessage());
        }
        ensureRules(BUNDLED_VERSION);
        return dir;
    }

    /**
     * @param version a version folder name
     * @return the rule stylesheet the checks of that version run (installed or updated first), or {@code null} when
     *         the version folder does not exist
     */
    public Path rules(String version) {
        ensureRules(version);
        Path file = dir(version).resolve(RULES_FILE);
        return Files.isRegularFile(file) ? file : null;
    }

    /** @return the rule stylesheet of the version in use, or {@code null} (then the bundled one runs) */
    public Path activeRules() {
        return rules(activeVersion());
    }

    /** @return whether the version's rule stylesheet differs from the bundled copy written there (changed by the user) */
    public boolean rulesCustomised(String version) {
        Path file = dir(version).resolve(RULES_FILE);
        if (!Files.isRegularFile(file)) {
            return false;
        }
        try {
            Path marker = dir(version).resolve(RULES_MARKER);
            return !Files.isRegularFile(marker) || !sha256(Files.readAllBytes(file)).equals(Files.readString(marker).strip());
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Copies the bundled rule stylesheet into a version folder: when there is none yet, or when the one there is an
     * unchanged earlier bundled copy and the application brings a different one. Checked once per session.
     */
    synchronized void ensureRules(String version) {
        Path dir = dir(version);
        if (!Files.isDirectory(dir) || rulesChecked.contains(version)) {
            return;
        }
        try (InputStream in = PkTaxonomy.class.getResourceAsStream(PkRuleCatalog.PFQ_RULES)) {
            if (in == null) {
                logger.warn("Bundled PK rule stylesheet is missing");
                return;
            }
            byte[] bundled = in.readAllBytes();
            String bundledHash = sha256(bundled);
            Path file = dir.resolve(RULES_FILE);
            Path marker = dir.resolve(RULES_MARKER);
            boolean write;
            if (!Files.isRegularFile(file)) {
                write = true;
            } else if (Files.isRegularFile(marker)) {
                String written = Files.readString(marker).strip();
                write = sha256(Files.readAllBytes(file)).equals(written) && !written.equals(bundledHash);
                if (!write && !sha256(Files.readAllBytes(file)).equals(written)) {
                    logger.info("PK rules of taxonomy {} were changed by the user and are kept: {}", version, file);
                }
            } else {
                write = false; // brought along (imported ZIP) or written by hand: the user's
            }
            if (write) {
                Path temp = Files.createTempFile(dir, "pk", ".part");
                Files.write(temp, bundled);
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                Files.writeString(marker, bundledHash);
            }
            rulesChecked.add(version);
        } catch (IOException e) {
            logger.warn("Could not install the PK rules into taxonomy {}", version, e);
        }
    }

    static String sha256(byte[] data) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** @return the installed versions, newest first */
    public List<String> versions() {
        List<String> versions = new ArrayList<>();
        if (Files.isDirectory(baseDir)) {
            try (Stream<Path> dirs = Files.list(baseDir)) {
                dirs.filter(d -> Files.isDirectory(d) && !d.getFileName().toString().startsWith("_")
                                && schemaIn(d, PkModule.PFQ) != null)
                        .map(d -> d.getFileName().toString()).forEach(versions::add);
            } catch (IOException e) {
                logger.debug("Could not list PK taxonomies: {}", e.getMessage());
            }
        }
        versions.sort(VERSION_ORDER.reversed());
        return versions;
    }

    /** @return the version in use: the chosen one when installed, else the newest, else the bundled one */
    public String activeVersion() {
        String chosen = PkSettings.get(PkSettings.TAXONOMY_VERSION, "");
        List<String> versions = versions();
        if (!chosen.isEmpty() && versions.contains(chosen)) {
            return chosen;
        }
        return versions.isEmpty() ? BUNDLED_VERSION : versions.getFirst();
    }

    /** @return the folder of a version */
    public Path dir(String version) {
        return baseDir.resolve(version);
    }

    /**
     * @param version a version folder name
     * @param module  a report kind
     * @return the module's XSD in that version, or {@code null}
     */
    public Path schema(String version, PkModule module) {
        return schemaIn(dir(version), module);
    }

    /** @return the documentation PDF of a version, or {@code null} */
    public Path documentation(String version) {
        return firstMatching(dir(version), name -> name.toLowerCase(Locale.ROOT).endsWith(".pdf"));
    }

    /**
     * @param version a version folder name
     * @param kind    a word in the workbook's name ({@code Positionsbeschreibung}, {@code Dictionary}, …)
     * @return the workbook of a version, or {@code null}
     */
    public Path workbook(String version, String kind) {
        String word = kind.toLowerCase(Locale.ROOT);
        return firstMatching(dir(version), name -> {
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.endsWith(".xlsx") && lower.contains(word);
        });
    }

    /** The folder of the stable copies of the active version's schemas (registered in the Schema Library). */
    static final String ACTIVE_DIR = "_active";
    /** The largest file taken from a taxonomy ZIP. */
    static final long MAX_ENTRY = 64L * 1024 * 1024;
    private static final java.util.regex.Pattern XSD_NAME =
            java.util.regex.Pattern.compile("pk_meldung_(pf[qae])_(.+)\\.xsd", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** Chooses the version in use (empty or {@code null}: the newest) and updates the active schemas. */
    public void setActiveVersion(String version) {
        PkSettings.set(PkSettings.TAXONOMY_VERSION, version == null ? "" : version);
        syncActive();
    }

    /**
     * The schema of a module as registered in the Schema Library: a copy of the active version's
     * schema at a path that does not change with the version, so choosing another version needs no
     * restart (open reports pick it up when they are opened again).
     *
     * @return the stable schema path, or {@code null} when the active version has no schema for the module
     */
    public Path activeSchema(PkModule module) {
        syncActive();
        Path stable = baseDir.resolve(ACTIVE_DIR).resolve("pk_meldung_" + module.code() + ".xsd");
        return Files.isRegularFile(stable) ? stable : null;
    }

    /** Copies the active version's schemas to {@link #ACTIVE_DIR} unless they are there already. */
    synchronized void syncActive() {
        String version = activeVersion();
        Path active = baseDir.resolve(ACTIVE_DIR);
        Path marker = active.resolve("VERSION");
        try {
            if (Files.isRegularFile(marker) && Files.readString(marker).strip().equals(version)) {
                return;
            }
            Files.createDirectories(active);
            for (PkModule module : PkModule.values()) {
                Path source = schema(version, module);
                Path target = active.resolve("pk_meldung_" + module.code() + ".xsd");
                if (source == null) {
                    Files.deleteIfExists(target);
                    continue;
                }
                Path temp = Files.createTempFile(active, "pk", ".part");
                Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            Files.writeString(marker, version);
        } catch (IOException e) {
            logger.warn("Could not update the active PK schemas: {}", e.getMessage());
        }
    }

    /**
     * @param xsdName a schema file name of the FMA ({@code pk_meldung_pfq_2.9.0_Hotfix2.xsd})
     * @return the version folder name ({@code 2.9.0-hotfix2}), or {@code null} for another file
     */
    static String versionOf(String xsdName) {
        java.util.regex.Matcher m = XSD_NAME.matcher(xsdName);
        if (!m.matches()) {
            return null;
        }
        String version = m.group(2).strip().toLowerCase(Locale.ROOT).replace('_', '-').replace(' ', '-');
        return version.matches("[0-9][0-9a-z]*(?:[.-]+[0-9a-z]+)*") ? version : null; // never "..": it names a folder
    }

    /**
     * Imports a taxonomy from the FMA's download ZIP: its schemas, workbooks and documentation go into
     * a version folder named after the schemas' version; a rule stylesheet named {@link #RULES_FILE} is taken as the
     * version's own rules (else the bundled ones are copied). Only the file names count (folders in the
     * ZIP are ignored, so nothing can be written outside the store); other files are skipped. An
     * existing version folder is replaced.
     *
     * @return the imported version
     * @throws IOException when the ZIP holds no FMA schema or cannot be read
     */
    public String importZip(Path zip) throws IOException {
        Path staging = Files.createTempDirectory(Files.createDirectories(baseDir), "_import");
        try {
            String version = null;
            try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(Files.newInputStream(zip))) {
                java.util.zip.ZipEntry entry;
                while ((entry = in.getNextEntry()) != null) {
                    if (entry.isDirectory()) {
                        continue;
                    }
                    String name = entry.getName().replace('\\', '/');
                    name = name.substring(name.lastIndexOf('/') + 1);
                    String lower = name.toLowerCase(Locale.ROOT);
                    if (name.isEmpty() || name.startsWith(".") || name.startsWith("~")
                            || !(lower.endsWith(".xsd") || lower.endsWith(".xlsx") || lower.endsWith(".pdf")
                            || lower.equals(RULES_FILE))) {
                        continue;
                    }
                    String xsdVersion = lower.endsWith(".xsd") ? versionOf(name) : null;
                    if (xsdVersion != null) {
                        if (version != null && !version.equals(xsdVersion)) {
                            throw new IOException("The ZIP holds schemas of two versions: " + version + ", " + xsdVersion);
                        }
                        version = xsdVersion;
                    }
                    copyLimited(in, staging.resolve(name));
                }
            }
            if (version == null) {
                throw new IOException("The ZIP holds no FMA schema (pk_meldung_pfq_<version>.xsd).");
            }
            Path target = baseDir.resolve(version);
            if (rulesCustomised(version) && !Files.isRegularFile(staging.resolve(RULES_FILE))) {
                // the user's own rules of this version survive a new import of the FMA files
                Files.copy(target.resolve(RULES_FILE), staging.resolve(RULES_FILE));
            }
            deleteTree(target);
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            rulesChecked.remove(version);
            ensureRules(version); // the bundled rules unless the ZIP brought its own
            if (version.equals(activeVersion())) {
                Files.deleteIfExists(baseDir.resolve(ACTIVE_DIR).resolve("VERSION"));
                syncActive();
            }
            return version;
        } finally {
            deleteTree(staging);
        }
    }

    private static void copyLimited(InputStream in, Path target) throws IOException {
        try (var out = Files.newOutputStream(target)) {
            byte[] buffer = new byte[65_536];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) > 0) {
                total += read;
                if (total > MAX_ENTRY) {
                    throw new IOException(target.getFileName() + " is larger than " + MAX_ENTRY / (1024 * 1024) + " MB.");
                }
                out.write(buffer, 0, read);
            }
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }

    private static Path schemaIn(Path dir, PkModule module) {
        String prefix = "pk_meldung_" + module.code() + "_";
        return firstMatching(dir, name -> name.toLowerCase(Locale.ROOT).startsWith(prefix) && name.endsWith(".xsd"));
    }

    private static Path firstMatching(Path dir, java.util.function.Predicate<String> nameTest) {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> nameTest.test(f.getFileName().toString())).sorted().findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /** Orders version folders like {@code 2.9.0-hotfix2} numerically, then by their suffix. */
    static final Comparator<String> VERSION_ORDER = (a, b) -> {
        String[] pa = a.split("[.-]");
        String[] pb = b.split("[.-]");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            String x = i < pa.length ? pa[i] : "";
            String y = i < pb.length ? pb[i] : "";
            int c = x.matches("\\d+") && y.matches("\\d+")
                    ? Integer.compare(Integer.parseInt(x), Integer.parseInt(y))
                    : naturalCompare(x, y);
            if (c != 0) {
                return c;
            }
        }
        return 0;
    };

    private static int naturalCompare(String x, String y) {
        String dx = x.replaceAll("\\D", "");
        String dy = y.replaceAll("\\D", "");
        String sx = x.replaceAll("\\d", "");
        String sy = y.replaceAll("\\d", "");
        int c = sx.compareToIgnoreCase(sy);
        if (c != 0 || dx.isEmpty() || dy.isEmpty()) {
            return c != 0 ? c : Integer.compare(dx.length(), dy.length());
        }
        return Long.compare(Long.parseLong(dx), Long.parseLong(dy));
    }
}
