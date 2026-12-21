package org.fxt.freexmltoolkit.app;

import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.stage.Modality;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;

/** A later launch raises the open modal dialog, not the main window it disables (telemetry ea17264c). */
@ExtendWith(ApplicationExtension.class)
class WindowActivationTest {

    @Test
    void withoutModalDialogTheMainWindowIsRaised() throws Exception {
        onFx(() -> {
            Stage primary = stage(Modality.NONE);
            Stage tool = stage(Modality.NONE);
            tool.show();
            try {
                assertSame(primary, WindowActivation.target(primary, List.of(primary, tool)));
            } finally {
                tool.hide();
            }
        });
    }

    @Test
    void anOpenModalDialogIsRaisedInsteadOfTheMainWindow() throws Exception {
        onFx(() -> {
            Stage primary = stage(Modality.NONE);
            Stage first = stage(Modality.APPLICATION_MODAL);
            Stage second = stage(Modality.WINDOW_MODAL);
            Stage closed = stage(Modality.APPLICATION_MODAL);
            first.show();
            second.show();
            try {
                assertSame(second, WindowActivation.target(primary, List.of(primary, first, second, closed)));
                second.hide();
                assertSame(first, WindowActivation.target(primary, List.of(primary, first, second, closed)));
            } finally {
                first.hide();
                second.hide();
            }
        });
    }

    private static Stage stage(Modality modality) {
        Stage stage = new Stage();
        if (modality != Modality.NONE) {
            stage.initModality(modality);
        }
        stage.setScene(new Scene(new Pane(), 50, 50));
        return stage;
    }

    private static void onFx(Runnable action) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                action.run();
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        done.get(10, TimeUnit.SECONDS);
    }
}
