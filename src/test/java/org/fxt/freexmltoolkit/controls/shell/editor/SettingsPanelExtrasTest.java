package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

@ExtendWith(ApplicationExtension.class)
class SettingsPanelExtrasTest {

    @Start
    void start(Stage stage) {
        ServiceRegistry.initialize();
    }

    @Test
    void userInfoRoundTripsThroughProperties() {
        SettingsPanel panel = WaitForAsyncUtils.waitForAsyncFx(3000, SettingsPanel::new);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            panel.setUserName("Ada Lovelace");
            panel.setUserEmail("ada@example.com");
            panel.setUserCompany("Analytical Engines");
            panel.saveSettings();
            return null;
        });
        PropertiesService props = ServiceRegistry.get(PropertiesService.class);
        assertEquals("Ada Lovelace", props.get("user.name"));
        assertEquals("ada@example.com", props.get("user.email"));
        assertEquals("Analytical Engines", props.get("user.company"));
    }

    @Test
    void cacheFolderPointsIntoTheUserConfigDirectory() {
        File cache = SettingsPanel.cacheFolder();
        assertEquals(new File(System.getProperty("user.home"),
                ".freeXmlToolkit" + File.separator + "cache"), cache);
    }

    @Test
    void deleteContentsRemovesFilesAndSubfoldersButKeepsTheFolder(@TempDir Path tmp) throws Exception {
        Files.writeString(tmp.resolve("a.xsd"), "<a/>");
        Path sub = Files.createDirectory(tmp.resolve("schemas"));
        Files.writeString(sub.resolve("b.xsd"), "<b/>");

        int deleted = SettingsPanel.deleteContents(tmp.toFile());

        assertEquals(2, deleted, "both cached files must be deleted");
        File[] remaining = tmp.toFile().listFiles();
        assertEquals(0, remaining == null ? -1 : remaining.length,
                "the cache folder itself stays, but must be empty");
        assertTrue(Files.exists(tmp), "the cache folder itself is kept");
    }

    @Test
    void clearingTheTempFolderDeletesOnlyTheAppsOwnEntries(@TempDir Path tmp) throws Exception {
        // the temp folder is shared with other programs: their files stay
        java.nio.file.Files.writeString(tmp.resolve("other-program.tmp"), "theirs");
        java.nio.file.Files.writeString(tmp.resolve("notes.txt"), "the user's");
        java.nio.file.Files.writeString(tmp.resolve("fxt-preview-1.html"), "ours");
        Path ownDir = java.nio.file.Files.createDirectories(tmp.resolve("xsd-word-images-42").resolve("inner"));
        java.nio.file.Files.writeString(ownDir.resolve("a.png"), "ours");
        // a link with our prefix to a folder elsewhere: the link goes, the folder's files stay
        Path elsewhere = java.nio.file.Files.createDirectories(tmp.resolve("elsewhere"));
        java.nio.file.Files.writeString(elsewhere.resolve("keep.txt"), "keep");
        boolean linked;
        try {
            java.nio.file.Files.createSymbolicLink(tmp.resolve("fxt-link"), elsewhere);
            linked = true;
        } catch (UnsupportedOperationException | java.io.IOException e) {
            linked = false; // no symbolic links on this file system
        }

        assertEquals(2, SettingsPanel.ownTempUsage(tmp.toFile()).files());
        int deleted = SettingsPanel.deleteOwnTempEntries(tmp.toFile());

        assertTrue(java.nio.file.Files.exists(tmp.resolve("other-program.tmp")));
        assertTrue(java.nio.file.Files.exists(tmp.resolve("notes.txt")));
        assertTrue(java.nio.file.Files.exists(elsewhere.resolve("keep.txt")), "a linked folder is not emptied");
        assertFalse(java.nio.file.Files.exists(tmp.resolve("fxt-preview-1.html")));
        assertFalse(java.nio.file.Files.exists(tmp.resolve("xsd-word-images-42")));
        if (linked) {
            assertFalse(java.nio.file.Files.exists(tmp.resolve("fxt-link"), java.nio.file.LinkOption.NOFOLLOW_LINKS));
        }
        assertTrue(deleted >= 2, "deleted " + deleted);
    }

    @Test
    void deleteContentsDeletesALinkNotTheFolderItPointsTo(@TempDir Path tmp) throws Exception {
        Path cache = java.nio.file.Files.createDirectories(tmp.resolve("cache"));
        Path elsewhere = java.nio.file.Files.createDirectories(tmp.resolve("elsewhere"));
        java.nio.file.Files.writeString(elsewhere.resolve("keep.txt"), "keep");
        try {
            java.nio.file.Files.createSymbolicLink(cache.resolve("link"), elsewhere);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            return; // no symbolic links on this file system
        }
        SettingsPanel.deleteContents(cache.toFile());
        assertTrue(java.nio.file.Files.exists(elsewhere.resolve("keep.txt")));
    }

    @Test
    void folderUsageCountsWhatTheClearButtonsDelete(@TempDir Path tmp) throws Exception {
        Files.write(tmp.resolve("a.tmp"), new byte[1500]);
        Path sub = Files.createDirectory(tmp.resolve("schemas"));
        Files.write(sub.resolve("b.xsd"), new byte[500]);

        SettingsPanel.FolderUsage direct = SettingsPanel.usageOf(tmp.toFile(), false);
        SettingsPanel.FolderUsage recursive = SettingsPanel.usageOf(tmp.toFile(), true);

        assertEquals(new SettingsPanel.FolderUsage(1, 1500), direct, "temp: files directly inside");
        assertEquals(new SettingsPanel.FolderUsage(2, 2000), recursive, "cache: everything below");
        assertEquals(SettingsPanel.FolderUsage.NONE, SettingsPanel.usageOf(tmp.resolve("missing").toFile(), true));
    }

    @Test
    void clearLabelsNameTheSpaceInUse() {
        assertEquals("Clear Cache Folder \u00b7 empty",
                SettingsPanel.clearLabel("Clear Cache Folder", SettingsPanel.FolderUsage.NONE));
        assertEquals("Clear Temp Folder \u00b7 1.5 MB (3 files)",
                SettingsPanel.clearLabel("Clear Temp Folder", new SettingsPanel.FolderUsage(3, 1572864)));
        assertEquals("Clear Temp Folder \u00b7 512 B (1 file)",
                SettingsPanel.clearLabel("Clear Temp Folder", new SettingsPanel.FolderUsage(1, 512)));
        assertEquals("2.0 GB", SettingsPanel.formatSize(2L * 1024 * 1024 * 1024));
    }
}
