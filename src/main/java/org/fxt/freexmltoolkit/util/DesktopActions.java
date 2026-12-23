package org.fxt.freexmltoolkit.util;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javafx.application.Platform;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.FxtGui;

/**
 * Opens files and URLs with the operating system, off the calling thread. {@link Desktop} initializes
 * AWT on first use and can block for a long time (or hang on some Linux desktops); called from a UI
 * handler that froze the whole window. Failures are reported back on the FX thread.
 */
public final class DesktopActions {

    private static final Logger logger = LogManager.getLogger(DesktopActions.class);

    private DesktopActions() {
    }

    /** Opens {@code file} (a document or a folder) with its system application. */
    public static void open(File file, Consumer<Exception> onFailure) {
        run(() -> {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                openWithSystemCommand(file.getAbsolutePath(), "No desktop application to open " + file);
                return;
            }
            Desktop.getDesktop().open(file);
        }, onFailure);
    }

    /**
     * Whether an address may be handed to the system: web and mail addresses only. A link in a document must not start
     * a program ({@code file:}, a protocol handler) or open a network share.
     */
    public static boolean isWebAddress(URI uri) {
        String scheme = uri == null || uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        return scheme.equals("http") || scheme.equals("https") || scheme.equals("mailto");
    }

    /** Opens a file the application itself wrote (a preview) in the system browser. */
    public static void browseFile(File file, Consumer<Exception> onFailure) {
        browseAny(file.toURI(), onFailure);
    }

    /** Opens a web or mail address ({@link #isWebAddress}) in the system browser. */
    public static void browse(URI uri, Consumer<Exception> onFailure) {
        if (!isWebAddress(uri)) {
            onFailure.accept(new IOException("Only web addresses are opened, not " + uri));
            return;
        }
        browseAny(uri, onFailure);
    }

    private static void browseAny(URI uri, Consumer<Exception> onFailure) {
        run(() -> {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                // Common on Linux (AWT finds no GNOME libraries, e.g. under KDE or Wayland).
                openWithSystemCommand(uri.toString(), "No desktop browser to open " + uri);
                return;
            }
            Desktop.getDesktop().browse(uri);
        }, onFailure);
    }

    /** Opens a new message to the {@code mailto:} address {@code uri} in the system mail program. */
    public static void mail(URI uri, Consumer<Exception> onFailure) {
        run(() -> {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.MAIL)) {
                openWithSystemCommand(uri.toString(), "No mail program to write to " + uri);
                return;
            }
            Desktop.getDesktop().mail(uri);
        }, onFailure);
    }

    /**
     * Shows {@code file} selected in the system file manager (Explorer, Finder, or a freedesktop
     * file manager over D-Bus). Where that fails, the containing folder is opened instead.
     */
    public static void reveal(File file, Consumer<Exception> onFailure) {
        run(() -> {
            List<String> command = revealCommand(System.getProperty("os.name", ""), file);
            if (command != null && runsSuccessfully(command)) {
                return;
            }
            File folder = file.getAbsoluteFile().getParentFile();
            if (folder == null) {
                throw new UnsupportedOperationException("No file manager to show " + file);
            }
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                openWithSystemCommand(folder.getAbsolutePath(), "No file manager to show " + file);
                return;
            }
            Desktop.getDesktop().open(folder);
        }, onFailure);
    }

    /**
     * @return the OS command that shows {@code file} selected in the file manager, or {@code null}
     *         if the OS has none
     */
    static List<String> revealCommand(String osName, File file) {
        String os = osName.toLowerCase(Locale.ROOT);
        String path = file.getAbsolutePath();
        if (os.contains("win")) {
            return List.of("explorer.exe", "/select," + path);
        }
        if (os.contains("mac")) {
            return List.of("open", "-R", path);
        }
        if (os.contains("linux") || os.contains("bsd")) {
            return List.of("dbus-send", "--session", "--print-reply", "--dest=org.freedesktop.FileManager1",
                    "--type=method_call", "/org/freedesktop/FileManager1",
                    "org.freedesktop.FileManager1.ShowItems",
                    "array:string:" + file.getAbsoluteFile().toURI(), "string:");
        }
        return null;
    }

    /**
     * @return the OS command that opens {@code target} (a path or URI) with its default application,
     *         used where {@link Desktop} does not support the action; {@code null} if the OS has none
     */
    static List<String> systemOpenCommand(String osName, String target) {
        String os = osName.toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return List.of("rundll32", "url.dll,FileProtocolHandler", target);
        }
        if (os.contains("mac")) {
            return List.of("open", target);
        }
        if (os.contains("linux") || os.contains("bsd")) {
            return List.of("xdg-open", target);
        }
        return null;
    }

    private static void openWithSystemCommand(String target, String failure) {
        List<String> command = systemOpenCommand(System.getProperty("os.name", ""), target);
        if (command == null || !launches(command)) {
            throw new UnsupportedOperationException(failure);
        }
    }

    /**
     * Starts {@code command} and waits briefly: a non-zero exit within that time means it failed, a
     * process still running (xdg-open waiting for the application) counts as launched.
     */
    private static boolean launches(List<String> command) {
        try {
            Process process = SystemTools.process(command).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                return true;
            }
            return process.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static boolean runsSuccessfully(List<String> command) {
        try {
            Process process = SystemTools.process(command).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroy();
                return false;
            }
            // explorer.exe /select reports exit code 1 even when it worked.
            return process.exitValue() == 0 || command.getFirst().equals("explorer.exe");
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @FunctionalInterface
    private interface DesktopCall {
        void run() throws Exception;
    }

    private static void run(DesktopCall call, Consumer<Exception> onFailure) {
        FxtGui.executorService.submit(() -> {
            try {
                call.run();
            } catch (Exception e) {
                logger.warn("Desktop action failed: {}", e.getMessage());
                if (onFailure != null) {
                    Platform.runLater(() -> onFailure.accept(e));
                }
            }
        });
    }
}
