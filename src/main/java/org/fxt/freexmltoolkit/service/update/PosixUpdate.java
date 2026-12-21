package org.fxt.freexmltoolkit.service.update;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Pieces of the Linux self-update (in-process copy over the install, then a restart).
 *
 * <p>Every Linux self-update failed with {@code launch_failed} (telemetry: 3.2.0 and 3.7.0 → 3.12.0, three of
 * three). Two causes:
 * <ol>
 *   <li>The extraction set the executable bit only by a name heuristic ({@code /bin/}), so
 *       {@code lib/runtime/lib/jspawnhelper} came out without it, and the copy over the install
 *       ({@code COPY_ATTRIBUTES}) took that mode over the running runtime's helper. The JDK starts every process
 *       through {@code jspawnhelper}, so the restart, and every later process start of the updated install,
 *       failed. {@link #executableEntries} reads the real modes stored in the ZIP;
 *       {@link #repairRuntimeExecutables} mends installs updated that way.</li>
 *   <li>After the copy the runtime on disk is the new one, while this JVM is the old one; the JDK's
 *       {@code jspawnhelper} refuses a different Java build ("Incorrect Java version"), as on macOS. So the
 *       restart runs from a {@code /bin/sh} helper started <em>before</em> the copy ({@link #RELAUNCH_SCRIPT}),
 *       released by a marker file.</li>
 * </ol>
 */
public final class PosixUpdate {

    /** Programs of the bundled runtime the JDK executes; they need their executable bit. */
    static final List<String> RUNTIME_EXECUTABLES = List.of("jspawnhelper", "jexec");

    /**
     * The relaunch helper: {@code $1} marker base path, {@code $2} the launcher. It waits up to two minutes for
     * {@code $1.go} (copy done, then it starts the launcher) or {@code $1.abort}.
     */
    static final String RELAUNCH_SCRIPT = """
            i=0
            while [ "$i" -lt 1200 ]; do
              if [ -e "$1.go" ]; then exec "$2"; fi
              if [ -e "$1.abort" ]; then exit 0; fi
              sleep 0.1
              i=$((i+1))
            done
            """;

    private PosixUpdate() {
    }

    /**
     * The names of the ZIP entries stored with an executable bit (Unix mode in the central directory).
     *
     * @param zipFile the update ZIP
     * @return entry names (as in the ZIP, {@code /}-separated, no leading slash); empty when the ZIP holds no modes
     * @throws IOException when the ZIP cannot be read
     */
    public static Set<String> executableEntries(Path zipFile) throws IOException {
        Set<String> result = new HashSet<>();
        try (FileSystem zip = FileSystems.newFileSystem(zipFile, Map.of("enablePosixFileAttributes", "true"));
             Stream<Path> paths = Files.walk(zip.getPath("/"))) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                if (Files.isDirectory(path) || !(Files.readAttributes(path, "zip:permissions")
                        .get("permissions") instanceof Set<?> perms)) {
                    continue;
                }
                if (perms.contains(PosixFilePermission.OWNER_EXECUTE)
                        || perms.contains(PosixFilePermission.GROUP_EXECUTE)
                        || perms.contains(PosixFilePermission.OTHERS_EXECUTE)) {
                    String name = path.toString();
                    result.add(name.startsWith("/") ? name.substring(1) : name);
                }
            }
        }
        return result;
    }

    /**
     * Gives the runtime's own programs back their executable bit where an earlier self-update removed it.
     *
     * @param javaHome the running runtime ({@code java.home})
     * @return how many files were repaired
     */
    public static int repairRuntimeExecutables(Path javaHome) {
        int repaired = 0;
        for (String name : RUNTIME_EXECUTABLES) {
            Path file = javaHome.resolve("lib").resolve(name);
            try {
                if (!Files.isRegularFile(file) || Files.isExecutable(file)) {
                    continue;
                }
                Set<PosixFilePermission> perms = EnumSet.copyOf(Files.getPosixFilePermissions(file));
                perms.add(PosixFilePermission.OWNER_EXECUTE);
                perms.add(PosixFilePermission.GROUP_EXECUTE);
                perms.add(PosixFilePermission.OTHERS_EXECUTE);
                Files.setPosixFilePermissions(file, perms);
                repaired++;
            } catch (IOException | UnsupportedOperationException | SecurityException e) {
                // not ours to fix (read-only install, no POSIX file system)
            }
        }
        return repaired;
    }

    /**
     * The {@code /bin/sh} command of the relaunch helper.
     *
     * @param marker   base path of the marker files ({@code .go} / {@code .abort} are appended)
     * @param launcher the application launcher to start
     * @return the command
     */
    public static List<String> relaunchCommand(Path marker, Path launcher) {
        return List.of("/bin/sh", "-c", RELAUNCH_SCRIPT, "fxt-relaunch", marker.toString(), launcher.toString());
    }

    /**
     * Writes {@code <marker>.<what>} ({@code go} or {@code abort}).
     *
     * @param marker base path of the marker files
     * @param what   {@code go} or {@code abort}
     * @throws IOException when the file cannot be written
     */
    public static void signal(Path marker, String what) throws IOException {
        Files.writeString(marker.resolveSibling(marker.getFileName() + "." + what), what);
    }
}
