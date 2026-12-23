package org.fxt.freexmltoolkit.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.junit.jupiter.api.Test;

class AotTrainingTest {

    /** Records what the run does with the shell. */
    private static final class RecordingHost implements AotTraining.Host {
        final List<String> calls = new ArrayList<>();

        @Override
        public void open(Path file) {
            calls.add("open " + file.getFileName());
        }

        @Override
        public void viewMode(ViewMode mode) {
            calls.add("view " + mode);
        }

        @Override
        public void validate() {
            calls.add("validate");
        }

        @Override
        public void edit() {
            calls.add("edit");
        }

        @Override
        public void showDialog() {
            calls.add("show dialog");
        }

        @Override
        public void closeDialog() {
            calls.add("close dialog");
        }

        @Override
        public void exit() {
            calls.add("exit");
        }
    }

    @Test
    void runPlaysAFirstSessionAndExitsLast() {
        RecordingHost host = new RecordingHost();
        List<Long> delays = new ArrayList<>();
        AotTraining.run(AotTraining.steps(Path.of("ex")), host, (delay, action) -> {
            delays.add(delay);
            action.run();
        });
        assertEquals(List.of(
                "open order.xml", "view TREE", "view GRAPHIC", "view TEXT",
                "validate", "edit", "show dialog", "close dialog",
                "open order.xsd", "view GRAPHIC", "view OVERVIEW", "view TEXT",
                "open order-summary.xslt", "exit"), host.calls);
        assertTrue(delays.stream().allMatch(d -> d > 0), "every step waits for the previous one");
        long total = delays.stream().mapToLong(Long::longValue).sum();
        assertTrue(total < AotTraining.DEADLINE_MS, "the run ends before its deadline: " + total);
    }

    @Test
    void aFailingStepDoesNotStopTheRun() {
        RecordingHost host = new RecordingHost();
        AotTraining.Host failingOpen = new AotTraining.Host() {
            @Override
            public void open(Path file) {
                throw new IllegalStateException("cannot open");
            }

            @Override
            public void viewMode(ViewMode mode) {
                host.viewMode(mode);
            }

            @Override
            public void validate() {
                host.validate();
            }

            @Override
            public void edit() {
                host.edit();
            }

            @Override
            public void showDialog() {
                host.showDialog();
            }

            @Override
            public void closeDialog() {
                host.closeDialog();
            }

            @Override
            public void exit() {
                host.exit();
            }
        };
        AotTraining.run(AotTraining.steps(Path.of("ex")), failingOpen, (delay, action) -> action.run());
        assertEquals("exit", host.calls.getLast());
        assertEquals(6, host.calls.stream().filter(c -> c.startsWith("view ")).count());
    }

    @Test
    void prepareProcessTurnsOffTelemetryAndHandOver() {
        String telemetry = System.getProperty("fxt.telemetry.disabled");
        String multi = System.getProperty("fxt.multiInstance");
        try {
            AotTraining.prepareProcess();
            assertEquals("true", System.getProperty("fxt.telemetry.disabled"));
            assertEquals("true", System.getProperty("fxt.multiInstance"));
        } finally {
            restore("fxt.telemetry.disabled", telemetry);
            restore("fxt.multiInstance", multi);
        }
    }

    private static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }
}
