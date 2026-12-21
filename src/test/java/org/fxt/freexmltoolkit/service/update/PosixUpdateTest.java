package org.fxt.freexmltoolkit.service.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** The Linux self-update pieces: file modes from the ZIP, runtime repair, relaunch helper. */
class PosixUpdateTest {

    @TempDir
    Path tmp;

    @Test
    void readsTheExecutableEntriesFromTheZipModes() throws Exception {
        // A ZIP with Unix modes, written by the JDK's zip file system like Gradle's Zip task stores them
        Path zip = tmp.resolve("update.zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("FreeXmlToolkit/"));
            out.closeEntry();
        }
        try (var fs = java.nio.file.FileSystems.newFileSystem(zip,
                java.util.Map.of("enablePosixFileAttributes", "true"))) {
            Path lib = Files.createDirectories(fs.getPath("/FreeXmlToolkit/lib/runtime/lib"));
            Path helper = Files.writeString(lib.resolve("jspawnhelper"), "elf");
            Files.setPosixFilePermissions(helper, PosixFilePermissions.fromString("rwxr-xr-x"));
            Path library = Files.writeString(lib.resolve("libjli.so"), "elf");
            Files.setPosixFilePermissions(library, PosixFilePermissions.fromString("rw-r--r--"));
            Files.writeString(fs.getPath("/FreeXmlToolkit/plain.txt"), "no mode set");
        }

        Set<String> executables = PosixUpdate.executableEntries(zip);

        assertTrue(executables.contains("FreeXmlToolkit/lib/runtime/lib/jspawnhelper"), executables.toString());
        assertFalse(executables.contains("FreeXmlToolkit/lib/runtime/lib/libjli.so"));
        assertFalse(executables.contains("FreeXmlToolkit/plain.txt"));
    }

    @Test
    void aZipWithoutModesHasNoExecutableEntries() throws Exception {
        Path zip = tmp.resolve("plain.zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("FreeXmlToolkit/bin/FreeXmlToolkit"));
            out.write(1);
            out.closeEntry();
        }
        assertEquals(Set.of(), PosixUpdate.executableEntries(zip));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void repairsTheRuntimeHelpersThatLostTheirExecutableBit() throws Exception {
        Path lib = Files.createDirectories(tmp.resolve("runtime/lib"));
        Path helper = Files.writeString(lib.resolve("jspawnhelper"), "elf");
        Files.setPosixFilePermissions(helper, PosixFilePermissions.fromString("rw-r--r--"));
        Path jexec = Files.writeString(lib.resolve("jexec"), "elf");
        Files.setPosixFilePermissions(jexec, PosixFilePermissions.fromString("rwxr-xr-x"));

        assertEquals(1, PosixUpdate.repairRuntimeExecutables(tmp.resolve("runtime")));
        assertEquals("rwxr-xr-x", PosixFilePermissions.toString(Files.getPosixFilePermissions(helper)));
        assertEquals(0, PosixUpdate.repairRuntimeExecutables(tmp.resolve("runtime")), "nothing left to repair");
        assertEquals(0, PosixUpdate.repairRuntimeExecutables(tmp.resolve("missing")));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void theRelaunchHelperStartsTheLauncherOnlyAfterGo() throws Exception {
        Path started = tmp.resolve("started.txt");
        Path launcher = tmp.resolve("FreeXmlToolkit");
        Files.writeString(launcher, "#!/bin/sh\nprintf '%s' \"$FXT_TEST_ENV\" > '" + started + "'\n");
        assertTrue(launcher.toFile().setExecutable(true));
        Path marker = tmp.resolve(".relaunch");

        ProcessBuilder pb = new ProcessBuilder(PosixUpdate.relaunchCommand(marker, launcher));
        pb.environment().put("FXT_TEST_ENV", "inherited");
        Process p = pb.start();
        Thread.sleep(300);
        assertTrue(p.isAlive(), "the helper waits for the copy");
        assertFalse(Files.exists(started));

        PosixUpdate.signal(marker, "go");
        assertTrue(p.waitFor(10, TimeUnit.SECONDS));
        assertEquals("inherited", Files.readString(started), "the launcher gets the helper's environment");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void theRelaunchHelperEndsOnAbortWithoutStarting() throws Exception {
        Path started = tmp.resolve("started.txt");
        Path launcher = tmp.resolve("FreeXmlToolkit");
        Files.writeString(launcher, "#!/bin/sh\ntouch '" + started + "'\n");
        assertTrue(launcher.toFile().setExecutable(true));
        Path marker = tmp.resolve(".relaunch");
        PosixUpdate.signal(marker, "abort");

        Process p = new ProcessBuilder(PosixUpdate.relaunchCommand(marker, launcher)).start();
        assertTrue(p.waitFor(10, TimeUnit.SECONDS));
        assertEquals(0, p.exitValue());
        assertFalse(Files.exists(started));
    }
}
