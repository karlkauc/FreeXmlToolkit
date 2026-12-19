package org.fxt.freexmltoolkit.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Keeps the startup cache that the packages ship ({@value #CACHE_FILE}, a JDK 25 AOT cache, see
 * {@link AotTraining}) usable after an installation.
 *
 * <p>The JVM uses the cache only when every JAR on the class path has the size <b>and modification
 * time</b> it had when the cache was trained. jpackage gives every file it copies the current time
 * (also when it builds an installer from a prepared app image), so the build trains with all JARs set
 * to one fixed time, {@link #JAR_TIME}, and whatever installs the files sets them back to it: the app
 * image task itself, the Windows installer ({@code fxt-cli warm-up}), the Linux packages (postinst),
 * the updater after extracting an update, and otherwise the application at a start without the cache
 * (for the next start), where it may write. Touching the time changes no content, so code signatures
 * (macOS bundle) stay valid. {@code build.gradle.kts} mirrors the time ({@code AOT_JAR_MTIME_MS}).
 */
public final class AotCacheStamps {

    private static final Logger logger = LogManager.getLogger(AotCacheStamps.class);

    /** The cache file, next to the application's main JAR. */
    public static final String CACHE_FILE = "fxt.aot";

    /** The modification time of every class-path JAR when the cache is trained: 2000-01-01T00:00:00Z. */
    public static final FileTime JAR_TIME = FileTime.fromMillis(946_684_800_000L);

    /** {@link #repair}: the cache file is missing. */
    public static final String REPAIR_NO_CACHE_FILE = "no_cache_file";
    /** {@link #repair}: a JAR time could not be set. */
    public static final String REPAIR_READ_ONLY = "read_only";
    /** {@link #repair}: JAR times were set. */
    public static final String REPAIR_STAMPED = "stamped";
    /** {@link #repair}: every JAR already had the trained time. */
    public static final String REPAIR_UNCHANGED = "unchanged";

    /** How deep {@link #findAppDirs} looks below an installation folder. */
    static final int SEARCH_DEPTH = 5;

    private AotCacheStamps() {
    }

    /**
     * Sets the JARs of an application folder (its {@code *.jar} and {@code lib/*.jar}, the class path
     * jpackage builds) to {@link #JAR_TIME}, if the folder holds the cache.
     *
     * @param appDir the folder with the main JAR ({@code lib/app}, {@code app} or {@code Contents/app})
     * @return the number of JARs changed, 0 without a cache, -1 when a JAR could not be changed
     *         (read-only installation)
     */
    public static int stamp(Path appDir) {
        if (appDir == null || !Files.isRegularFile(appDir.resolve(CACHE_FILE))) {
            return 0;
        }
        int changed = 0;
        for (Path jar : jars(appDir)) {
            try {
                if (!JAR_TIME.equals(Files.getLastModifiedTime(jar))) {
                    Files.setLastModifiedTime(jar, JAR_TIME);
                    changed++;
                }
            } catch (IOException | SecurityException e) {
                logger.debug("Cannot set the time of {}: {}", jar, e.toString());
                return -1;
            }
        }
        return changed;
    }

    /**
     * Stamps every application folder below {@code root} (a folder that holds {@value #CACHE_FILE}).
     *
     * @return the number of JARs changed (-1 entries count as 0)
     */
    public static int stampAll(Path root) {
        int changed = 0;
        for (Path appDir : findAppDirs(root)) {
            changed += Math.max(0, stamp(appDir));
        }
        return changed;
    }

    /** @return the folders below {@code root} (inclusive) that hold {@value #CACHE_FILE} */
    static List<Path> findAppDirs(Path root) {
        if (root == null || !Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> files = Files.find(root, SEARCH_DEPTH,
                (path, attrs) -> attrs.isRegularFile() && path.getFileName().toString().equals(CACHE_FILE))) {
            return files.map(Path::getParent).toList();
        } catch (IOException | RuntimeException e) {
            logger.debug("Cannot search {} for the startup cache: {}", root, e.toString());
            return List.of();
        }
    }

    private static List<Path> jars(Path appDir) {
        List<Path> jars = new ArrayList<>();
        addJars(appDir, jars);
        addJars(appDir.resolve("lib"), jars);
        return jars;
    }

    private static void addJars(Path dir, List<Path> into) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(p -> p.getFileName().toString().endsWith(".jar") && Files.isRegularFile(p))
                    .sorted()
                    .forEach(into::add);
        } catch (IOException e) {
            logger.debug("Cannot list {}: {}", dir, e.toString());
        }
    }

    /**
     * The application folder of the running packaged application (the folder of the JAR that holds
     * this class), or {@code null} outside a package ({@code jpackage.app-path} unset, development).
     */
    public static Path packagedAppDir() {
        if (System.getProperty("jpackage.app-path") == null) {
            return null;
        }
        try {
            Path jar = org.fxt.freexmltoolkit.util.CodeLocation.of(AotCacheStamps.class);
            return jar != null && Files.isRegularFile(jar) ? jar.getParent() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * At a start of the packaged application that did not use the cache: sets the JAR times for the
     * next start, where the installation may be written (portable ZIP, macOS app, per-user install).
     * Call off the FX thread.
     *
     * @param cacheUsed whether this start used the cache ({@code aot_cache=on})
     * @return what was found ({@link #repair(Path)}), or {@code null} when the cache was used or this is
     *         no packaged application
     */
    public static String repairForNextStart(boolean cacheUsed) {
        if (cacheUsed) {
            return null;
        }
        Path appDir = packagedAppDir();
        if (appDir == null) {
            return null;
        }
        String result = repair(appDir);
        logger.info("Startup cache not used at this start: {}", result);
        return result;
    }

    /**
     * Stamps an application folder whose start did not use the cache and says why the cache may have
     * been refused (reported by the next {@code app_start} as {@code meta.aot_repair}).
     *
     * @param appDir the folder with the main JAR
     * @return {@link #REPAIR_NO_CACHE_FILE} ({@value #CACHE_FILE} missing, for example removed by a virus
     *         scanner), {@link #REPAIR_READ_ONLY} (a JAR time could not be set), {@link #REPAIR_STAMPED} (JAR
     *         times were wrong and are set now: the next start should use the cache) or
     *         {@link #REPAIR_UNCHANGED} (every JAR already had the trained time: the JVM refused the cache
     *         for another reason)
     */
    static String repair(Path appDir) {
        if (!Files.isRegularFile(appDir.resolve(CACHE_FILE))) {
            return REPAIR_NO_CACHE_FILE;
        }
        int changed = stamp(appDir);
        if (changed < 0) {
            return REPAIR_READ_ONLY;
        }
        return changed > 0 ? REPAIR_STAMPED : REPAIR_UNCHANGED;
    }
}
