package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Settings shows its first group at once and attaches the others one per frame: the first CSS and layout pass over
 * the whole page blocked slow machines for seconds (telemetry 3.6.0). Navigation, search and lookups never miss a
 * group that still waits.
 */
@ExtendWith(ApplicationExtension.class)
class SettingsPanelDeferredGroupsTest {

    private Stage stage;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        this.stage = stage;
        stage.setScene(new Scene(new StackPane(), 900, 600));
        stage.show();
    }

    @Test
    void laterGroupsAreAttachedAfterTheFirstFrames() throws Exception {
        SettingsPanel panel = WaitForAsyncUtils.waitForAsyncFx(10000, SettingsPanel::new);
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, panel::hasDeferredGroups), "only the first group at first");
        // the search keywords include the cards that wait
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> panel.sections().stream()
                .anyMatch(e -> e.key().equals("network") && !e.keywords().isBlank())));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> stage.getScene().setRoot(panel));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS,
                () -> !WaitForAsyncUtils.waitForAsyncFx(2000, panel::hasDeferredGroups));
    }

    @Test
    void navigationSearchAndLookupAttachWhatTheyNeed() {
        SettingsPanel panel = WaitForAsyncUtils.waitForAsyncFx(10000, SettingsPanel::new);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> panel.showSection("network"));
        // network and everything above it are attached, the groups below still wait
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> panel.groupAttached("network")));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> panel.groupAttached("files")));
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, () -> panel.groupAttached("extensions")));

        SettingsPanel searched = WaitForAsyncUtils.waitForAsyncFx(10000, SettingsPanel::new);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> searched.filter("proxy"));
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, searched::hasDeferredGroups));

        SettingsPanel looked = WaitForAsyncUtils.waitForAsyncFx(10000, SettingsPanel::new);
        assertNotNull(WaitForAsyncUtils.waitForAsyncFx(2000, () -> looked.lookup("#settings-proxy-host")));
    }

    @Test
    void theMemorySectionFocusesTheMemorySetting() throws Exception {
        SettingsPanel panel = WaitForAsyncUtils.waitForAsyncFx(10000, SettingsPanel::new);
        javafx.stage.Stage[] stage = new javafx.stage.Stage[1];
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            stage[0] = new javafx.stage.Stage();
            stage[0].setScene(new javafx.scene.Scene(panel, 900, 600));
            stage[0].show();
            panel.showSection(SettingsPanel.MEMORY_SECTION);
            return null;
        });
        try {
            WaitForAsyncUtils.waitFor(5, java.util.concurrent.TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> panel.getScene().getFocusOwner() != null
                            && "settings-max-memory".equals(panel.getScene().getFocusOwner().getId())));
            javafx.scene.Node combo = WaitForAsyncUtils.waitForAsyncFx(2000, () -> panel.lookup("#settings-max-memory"));
            javafx.geometry.Bounds b = WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> combo.localToScene(combo.getBoundsInLocal()));
            assertTrue(b.getMinY() >= 0 && b.getMaxY() <= 600, "the setting is in view: " + b);
        } finally {
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                stage[0].close();
                return null;
            });
        }
    }
}
