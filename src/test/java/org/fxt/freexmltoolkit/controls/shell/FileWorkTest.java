package org.fxt.freexmltoolkit.controls.shell;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.control.Button;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.util.WaitForAsyncUtils;

/** File work runs on a worker, its outcome comes back on the FX thread. */
@ExtendWith(ApplicationExtension.class)
class FileWorkTest {

    @Test
    void worksOffTheFxThreadAndLocksTheButtonMeanwhile() throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        List<Boolean> onFx = new CopyOnWriteArrayList<>();
        Button button = new Button("Save");
        CompletableFuture<Boolean> done = WaitForAsyncUtils.waitForAsyncFx(2000, () -> FileWork.run(button, () -> {
            onFx.add(Platform.isFxApplicationThread());
            go.await(5, TimeUnit.SECONDS);
            return "text";
        }, text -> {
            assertEquals("text", text);
            onFx.add(Platform.isFxApplicationThread());
        }, e -> fail(e)));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, button::isDisable), "locked while it works");
        go.countDown();
        assertTrue(done.get(5, TimeUnit.SECONDS));
        assertEquals(List.of(false, true), onFx);
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, button::isDisable));
    }

    @Test
    void aFailureIsReportedAndUnlocksTheButton() throws Exception {
        Button button = new Button("Save");
        List<Exception> failures = new CopyOnWriteArrayList<>();
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, () -> FileWork.run(button, () -> {
            throw new IOException("denied");
        }, x -> fail("not done"), failures::add)).get(5, TimeUnit.SECONDS));
        // an Error too: the button must not stay locked
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, () -> FileWork.run(button, () -> {
            throw new StackOverflowError();
        }, x -> fail("not done"), failures::add)).get(5, TimeUnit.SECONDS));
        assertEquals(2, failures.size());
        assertEquals("denied", failures.get(0).getMessage());
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, button::isDisable));
    }

    @Test
    void savesOfTheSameFileLandInOrder(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("a.txt");
        CountDownLatch go = new CountDownLatch(1);
        CompletableFuture<Boolean> second = WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            FileWork.write(null, file, p -> {
                go.await(5, TimeUnit.SECONDS);
                Files.writeString(p, "first");
            }, () -> { }, e -> fail(e));
            return FileWork.write(null, file, p -> Files.writeString(p, "second"), () -> { }, e -> fail(e));
        });
        Thread.sleep(200);
        assertFalse(second.isDone(), "waits for the first save");
        go.countDown();
        assertTrue(second.get(5, TimeUnit.SECONDS));
        assertEquals("second", Files.readString(file));
    }
}
