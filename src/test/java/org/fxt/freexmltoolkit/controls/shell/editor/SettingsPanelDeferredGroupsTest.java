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
}
