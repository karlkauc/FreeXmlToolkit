package org.fxt.freexmltoolkit.service.text;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

/**
 * Finds the source file of a stack frame ({@code org.fxt.Service.run(Service.java:42)}) under some
 * folders: each folder is indexed once in the background (source files by name, at most
 * {@value #MAX_FILES} files, build and VCS folders skipped); a lookup prefers the file whose path
 * matches the frame's package. Until a folder is indexed a lookup finds nothing there and the
 * caller is told when it is done.
 */
public final class SourceFinder {

    /** Most files indexed per folder. */
    public static final int MAX_FILES = 100_000;

    private static final Set<String> SKIPPED = Set.of(".git", ".svn", ".hg", "node_modules", "build", "target", "out", ".gradle",
            ".idea", "bin", "dist", ".claude");
    private static final Set<String> SOURCE = Set.of(".java", ".kt", ".scala", ".groovy", ".py", ".js", ".ts", ".cs", ".go");

    private static final Map<Path, Map<String, List<Path>>> INDEX = new ConcurrentHashMap<>();
    private static final Set<Path> RUNNING = ConcurrentHashMap.newKeySet();
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "source-finder");
        t.setDaemon(true);
        return t;
    }, "worker.sourcefinder");

    private SourceFinder() {
    }

    /**
     * @param frame   the frame
     * @param roots   the folders to look in
     * @param indexed called (on the worker thread) when a folder that was not indexed yet is done
     * @return the source file, or empty (not found, or a folder still being indexed)
     */
    public static Optional<Path> find(LogFile.Frame frame, List<Path> roots, Runnable indexed) {
        if (frame.file() == null || frame.file().isBlank() || frame.file().equals("Unknown Source")
                || frame.file().equals("Native Method")) {
            return Optional.empty();
        }
        String packagePath = packagePath(frame.className());
        Path best = null;
        for (Path root : roots) {
            Path key = root.toAbsolutePath().normalize();
            Map<String, List<Path>> index = INDEX.get(key);
            if (index == null) {
                if (RUNNING.add(key)) {
                    WORKER.submit(() -> {
                        INDEX.put(key, build(key));
                        RUNNING.remove(key);
                        if (indexed != null) {
                            indexed.run();
                        }
                    });
                }
                continue;
            }
            for (Path candidate : index.getOrDefault(frame.file(), List.of())) {
                String parent = candidate.getParent() == null ? "" : candidate.getParent().toString().replace('\\', '/');
                if (best == null || !packagePath.isEmpty() && parent.endsWith(packagePath)) {
                    best = candidate;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /** @return whether a folder is indexed */
    public static boolean indexed(Path root) {
        return INDEX.containsKey(root.toAbsolutePath().normalize());
    }

    /** {@code org.fxt.Service$Inner} → {@code org/fxt} */
    static String packagePath(String className) {
        String outer = className.contains("$") ? className.substring(0, className.indexOf('$')) : className;
        int dot = outer.lastIndexOf('.');
        return dot < 0 ? "" : outer.substring(0, dot).replace('.', '/');
    }

    private static Map<String, List<Path>> build(Path root) {
        Map<String, List<Path>> index = new HashMap<>();
        int[] files = {0};
        try {
            Files.walkFileTree(root, Set.of(), 16, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    return !dir.equals(root) && SKIPPED.contains(dir.getFileName().toString()) ? FileVisitResult.SKIP_SUBTREE
                            : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    String name = file.getFileName().toString();
                    int dot = name.lastIndexOf('.');
                    if (dot > 0 && SOURCE.contains(name.substring(dot))) {
                        index.computeIfAbsent(name, k -> new ArrayList<>()).add(file);
                    }
                    return ++files[0] >= MAX_FILES ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException | RuntimeException e) {
            // what was found so far
        }
        return index;
    }
}
