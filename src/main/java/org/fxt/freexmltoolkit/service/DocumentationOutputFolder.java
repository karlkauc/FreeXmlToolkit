package org.fxt.freexmltoolkit.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The output folder of the HTML schema documentation.
 *
 * <p>The generator never deletes a folder it did not create. Each run writes a manifest
 * ({@value #MANIFEST}) listing the files it wrote; the next run into the same folder deletes
 * exactly those files (pages of elements that no longer exist would stay behind otherwise) and
 * nothing else. A folder holding other files is {@link State#FOREIGN}: the caller asks the user
 * (shell) or refuses (CLI), and a run there only adds and replaces files.
 *
 * <p>Up to 3.6.0 the generator deleted the whole chosen folder first, which emptied a user's
 * desktop (GitHub issue #61).
 */
public final class DocumentationOutputFolder {

    private static final Logger logger = LogManager.getLogger(DocumentationOutputFolder.class);

    /** Lists the files a run wrote, relative to the folder, one per line after the header. */
    public static final String MANIFEST = ".fxt-documentation";

    private static final String HEADER = "# FreeXmlToolkit schema documentation - files written by the last run";

    /** How deep the generator writes ({@code details/x.html}, {@code assets/x.css}): files below are never ours. */
    private static final int MAX_DEPTH = 4;

    /** What a folder holds. */
    public enum State {
        /** Missing or empty: safe. */
        EMPTY,
        /** Written by the generator before (manifest, or an older version's {@code index.html} + assets). */
        DOCUMENTATION,
        /** Holds other files: ask before writing there. */
        FOREIGN
    }

    /** The folder holds other files and the caller did not allow writing there. */
    public static final class FolderNotEmptyException extends IOException {
        private final transient Path dir;

        public FolderNotEmptyException(Path dir) {
            super(org.fxt.freexmltoolkit.i18n.I18n.t("DocumentationOutputFolder.not-empty", dir));
            this.dir = dir;
        }

        public Path dir() {
            return dir;
        }
    }

    private DocumentationOutputFolder() {
    }

    /** @return what {@code dir} holds */
    public static State stateOf(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return State.EMPTY;
        }
        if (Files.isRegularFile(dir.resolve(MANIFEST))) {
            return State.DOCUMENTATION;
        }
        // documentation from a version before the manifest
        if (Files.isRegularFile(dir.resolve("index.html"))
                && Files.isRegularFile(dir.resolve("assets").resolve("freexmltoolkit-docs.css"))) {
            return State.DOCUMENTATION;
        }
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.findAny().isPresent() ? State.FOREIGN : State.EMPTY;
        } catch (IOException e) {
            return State.FOREIGN;
        }
    }

    /**
     * A folder next to {@code dir}'s contents for the documentation of {@code schemaName}: inside
     * {@code dir}, {@code <name>-documentation}, numbered when that name holds other files.
     */
    public static Path subfolderFor(Path dir, String schemaName) {
        String base = (schemaName == null || schemaName.isBlank() ? "schema" : schemaName.replaceFirst("\\.[^.]+$", ""))
                + "-documentation";
        Path candidate = dir.resolve(base);
        for (int i = 2; stateOf(candidate) == State.FOREIGN && i < 1000; i++) {
            candidate = dir.resolve(base + "-" + i);
        }
        return candidate;
    }

    /** What {@link #prepare} found, for {@link #finish}. */
    public record Run(Path dir, Map<Path, FileTime> before) {
    }

    /**
     * Gets {@code dir} ready for a run: creates it, deletes the files the previous run listed in
     * its manifest (only regular files inside the folder) and the folders that became empty, and
     * remembers which files are there now - they are not the run's own.
     */
    public static Run prepare(Path dir) throws IOException {
        Files.createDirectories(dir);
        Path root = dir.toAbsolutePath().normalize();
        Path manifest = root.resolve(MANIFEST);
        if (Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS)) {
            Set<Path> parents = new HashSet<>();
            for (String line : Files.readAllLines(manifest, StandardCharsets.UTF_8)) {
                Path file = ownFile(root, line);
                if (file != null && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    Files.delete(file);
                    for (Path p = file.getParent(); p != null && !p.equals(root); p = p.getParent()) {
                        parents.add(p);
                    }
                }
            }
            // deepest first; a folder that still holds anything stays
            parents.stream().sorted(Comparator.comparingInt(Path::getNameCount).reversed()).forEach(p -> {
                try (Stream<Path> rest = Files.list(p)) {
                    if (rest.findAny().isEmpty()) {
                        Files.delete(p);
                    }
                } catch (IOException e) {
                    logger.debug("Kept folder {}: {}", p, e.getMessage());
                }
            });
        }
        return new Run(root, files(root));
    }

    /** Writes the manifest: every file the run added to the folder or wrote again. */
    public static void finish(Run run) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        for (var entry : files(run.dir()).entrySet()) {
            Path file = entry.getKey();
            FileTime earlier = run.before().get(file);
            if ((earlier == null || !earlier.equals(entry.getValue())) && !file.getFileName().toString().equals(MANIFEST)) {
                lines.add(run.dir().relativize(file).toString().replace('\\', '/'));
            }
        }
        lines.subList(1, lines.size()).sort(null);
        Files.write(run.dir().resolve(MANIFEST), lines, StandardCharsets.UTF_8);
    }

    /** @return a manifest line as a file inside {@code root}, or null (comment, outside, the manifest) */
    static Path ownFile(Path root, String line) {
        String name = line.strip();
        if (name.isEmpty() || name.startsWith("#")) {
            return null;
        }
        try {
            Path file = root.resolve(name).normalize();
            return file.startsWith(root) && !file.equals(root) && !file.equals(root.resolve(MANIFEST)) ? file : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** @return the regular files down to {@link #MAX_DEPTH} with their modification times; unreadable folders are skipped */
    private static Map<Path, FileTime> files(Path root) throws IOException {
        Map<Path, FileTime> files = new java.util.HashMap<>();
        Files.walkFileTree(root, Set.of(), MAX_DEPTH, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile()) {
                    files.put(file, attrs.lastModifiedTime());
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                return FileVisitResult.CONTINUE;
            }
        });
        return files;
    }
}
