package org.fxt.freexmltoolkit.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AotCacheStampsTest {

    private static final FileTime OTHER = FileTime.fromMillis(1_765_000_000_000L);

    @TempDir
    Path temp;

    /** An app folder as jpackage lays it out: main JAR, lib/ JARs, other files. */
    private Path appDir(Path root, boolean withCache) throws IOException {
        Path app = Files.createDirectories(root.resolve("lib/app"));
        Files.createDirectories(app.resolve("lib"));
        for (Path file : List.of(app.resolve("FreeXmlToolkit.jar"), app.resolve("lib/a.jar"),
                app.resolve("lib/b.jar"), app.resolve("FreeXmlToolkit.cfg"))) {
            Files.writeString(file, "x");
            Files.setLastModifiedTime(file, OTHER);
        }
        if (withCache) {
            Files.writeString(app.resolve(AotCacheStamps.CACHE_FILE), "cache");
        }
        return app;
    }

    @Test
    void stampSetsEveryClassPathJarAndNothingElse() throws IOException {
        Path app = appDir(temp, true);
        assertEquals(3, AotCacheStamps.stamp(app));
        assertEquals(AotCacheStamps.JAR_TIME, Files.getLastModifiedTime(app.resolve("FreeXmlToolkit.jar")));
        assertEquals(AotCacheStamps.JAR_TIME, Files.getLastModifiedTime(app.resolve("lib/a.jar")));
        assertEquals(AotCacheStamps.JAR_TIME, Files.getLastModifiedTime(app.resolve("lib/b.jar")));
        assertEquals(OTHER, Files.getLastModifiedTime(app.resolve("FreeXmlToolkit.cfg")));
        assertEquals(0, AotCacheStamps.stamp(app), "a second run changes nothing");
    }

    @Test
    void withoutTheCacheNothingIsTouched() throws IOException {
        Path app = appDir(temp, false);
        assertEquals(0, AotCacheStamps.stamp(app));
        assertEquals(OTHER, Files.getLastModifiedTime(app.resolve("lib/a.jar")));
        assertEquals(0, AotCacheStamps.stamp(null));
    }

    @Test
    void stampAllFindsTheAppFolderBelowAnInstallation() throws IOException {
        Path app = appDir(temp.resolve("FreeXmlToolkit"), true);
        appDir(temp.resolve("Other"), false);
        assertEquals(List.of(app), AotCacheStamps.findAppDirs(temp));
        assertEquals(3, AotCacheStamps.stampAll(temp));
        assertTrue(AotCacheStamps.findAppDirs(temp.resolve("missing")).isEmpty());
    }

    @Test
    void repairSaysWhyTheCacheWasNotUsed() throws IOException {
        Path app = appDir(temp.resolve("a"), true);
        assertEquals(AotCacheStamps.REPAIR_STAMPED, AotCacheStamps.repair(app));
        assertEquals(AotCacheStamps.REPAIR_UNCHANGED, AotCacheStamps.repair(app), "times already right");
        assertEquals(AotCacheStamps.REPAIR_NO_CACHE_FILE, AotCacheStamps.repair(appDir(temp.resolve("b"), false)));
        assertEquals(null, AotCacheStamps.repairForNextStart(true), "nothing to do when the cache was used");
        assertEquals(null, AotCacheStamps.repairForNextStart(false), "nothing outside a package");
    }

    @Test
    void outsideAPackageThereIsNoAppFolder() {
        // tests run without jpackage.app-path
        assertEquals(null, AotCacheStamps.packagedAppDir());
    }

    @Test
    void theBuildTrainsWithTheSameTime() throws IOException {
        String build = Files.readString(Path.of("build.gradle.kts"));
        String millis = String.format(java.util.Locale.ROOT, "%,d", AotCacheStamps.JAR_TIME.toMillis()).replace(',', '_');
        assertTrue(build.contains("AOT_JAR_MTIME_MS = " + millis + "L"),
                "build.gradle.kts must declare AOT_JAR_MTIME_MS = " + millis + "L");
    }
}
