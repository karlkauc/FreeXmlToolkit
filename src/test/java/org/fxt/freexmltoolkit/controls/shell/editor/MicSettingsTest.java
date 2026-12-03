package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.finance.OnlineFakes;
import org.fxt.freexmltoolkit.service.finance.mic.Mic;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** Settings → MIC list: options saved at once, the list's state and "Update now". */
@ExtendWith(ApplicationExtension.class)
class MicSettingsTest {

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        stage.setScene(new Scene(new StackPane(), 300, 200));
        stage.show();
    }

    @AfterEach
    void reset() {
        OnlineFakes.reset();
    }

    @Test
    void savesTheOptionAndDownloadsTheListOnRequest() throws Exception {
        OnlineFakes.install(); // an empty temp folder: no list yet
        Map<String, String> stored = new HashMap<>();
        PropertiesService properties = (PropertiesService) java.lang.reflect.Proxy.newProxyInstance(
                PropertiesService.class.getClassLoader(), new Class<?>[] {PropertiesService.class}, (proxy, method, args) -> {
                    if (method.getName().equals("set") && args.length == 2) {
                        stored.put((String) args[0], (String) args[1]);
                    }
                    return null;
                });
        MicSettings settings = WaitForAsyncUtils.waitForAsyncFx(5000, () -> new MicSettings(properties));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, settings::statusForTesting).contains("Not downloaded"));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            CheckBox validation = (CheckBox) settings.lookup("#settings-mic-validation");
            validation.setSelected(true);
            settings.onValidationChanged();
            settings.onUpdate();
            return null;
        });
        assertEquals("true", stored.get(Mic.KEY_ON_VALIDATION));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, settings::statusForTesting).contains("15 codes"));
    }
}
