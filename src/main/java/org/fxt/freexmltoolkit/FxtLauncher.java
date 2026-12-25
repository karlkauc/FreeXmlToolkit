package org.fxt.freexmltoolkit;

/**
 * Main class of the application on every platform (jpackage {@code --main-class}, the jar's {@code Main-Class},
 * {@code ./gradlew run}). It does not extend {@code javafx.application.Application} on purpose.
 *
 * <p>When the main class extends {@code Application}, the Java launcher ({@code LauncherHelper.FXHelper}) starts
 * the JavaFX toolkit <em>before</em> it calls {@code main}. Everything {@link FxtGui#main} has to do before the
 * toolkit runs would then come too late:
 * <ul>
 *   <li>{@code prism.order} (Settings → Rendering, the automatic detection and the switch to software rendering
 *       after a render-pipeline error): Prism has already chosen its pipeline, so on Windows and Linux the
 *       rendering setting had no effect (telemetry 3.9.0: a Linux machine failed twice in a row on ES2 although
 *       the first error had switched it to software rendering);</li>
 *   <li>macOS: the toolkit enters {@code [NSApp run]} and AppKit delivers the "open document" event of a Finder
 *       double-click at once, before {@code MacGlassOpenUrls} could take it over;</li>
 *   <li>the single-instance hand-over and the memory relaunch, which end the process, would start the toolkit
 *       for nothing.</li>
 * </ul>
 * With this class {@link FxtGui#main} runs first and starts the toolkit itself with {@code Application.launch}.
 */
public final class FxtLauncher {

    private FxtLauncher() {
    }

    /**
     * Starts the application.
     *
     * @param args command-line arguments, passed on unchanged
     */
    public static void main(String[] args) {
        // First: everything before it is the JVM, everything after it up to FxtGui is loading that class
        org.fxt.freexmltoolkit.service.telemetry.StartupPhases.markLauncher();
        FxtGui.main(args);
    }
}
