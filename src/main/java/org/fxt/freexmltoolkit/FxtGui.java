/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2024.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package org.fxt.freexmltoolkit;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import javafx.util.Duration;

import org.apache.commons.lang3.time.StopWatch;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.fxt.freexmltoolkit.app.SplashScreen;
import org.fxt.freexmltoolkit.app.SplashScreen.LoadingStep;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.PropertiesServiceImpl;
import org.fxt.freexmltoolkit.service.SystemProxyDetector;
import org.fxt.freexmltoolkit.service.ThreadPoolManager;
import org.fxt.freexmltoolkit.service.UsageTrackingService;
import org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;
import org.fxt.freexmltoolkit.service.telemetry.TelemetryService;
import org.fxt.freexmltoolkit.util.RenderingPipelineDetector;
import org.fxt.freexmltoolkit.util.StartupFileOpener;

import fr.brouillard.oss.cssfx.CSSFX;

/**
 * Main application class for FreeXMLToolkit - Universal Toolkit for XML.
 *
 * <p>This JavaFX application provides a comprehensive suite of XML tools including:
 * <ul>
 *   <li>XML editing with syntax highlighting and validation</li>
 *   <li>XSD schema visualization and documentation generation</li>
 *   <li>XSLT transformations with preview capabilities</li>
 *   <li>XML digital signature creation and validation</li>
 *   <li>PDF generation from XML/XSL-FO documents</li>
 * </ul>
 *
 * <p>The application features a modern tab-based interface built with JavaFX and the project's own CSS theme.
 * It includes advanced XML editing capabilities with IntelliSense, schema-based auto-completion,
 * and real-time validation feedback.
 *
 *
 * @author Karl Kauc
 * @version 1.0
 * @since 2024
 */
public class FxtGui extends Application {

    /**
     * Creates a new FxtGui application instance.
     */
    public FxtGui() {
        // Default constructor
    }

    // Must stay the first static initializer: it runs before Log4j's (the logger below). Marks where
    // the JVM handed over and times opening every class-path JAR, the step suspected behind starts of
    // up to 40 s at the first start of a new version on some Windows machines (app_start phase_* meta).
    static {
        org.fxt.freexmltoolkit.service.telemetry.StartupPhases.markClinit();
        org.fxt.freexmltoolkit.service.telemetry.StartupPhases.probeClasspath(FxtGui.class.getClassLoader());
    }

    private static final Logger logger = LogManager.getLogger(FxtGui.class);

    /** Primary-instance listener; {@code null} in development runs or when another instance owns it. */
    private static volatile org.fxt.freexmltoolkit.app.SingleInstance singleInstance;

    static {
        configureLogging();
    }

    private static final java.util.concurrent.atomic.AtomicInteger threadCounter = new java.util.concurrent.atomic.AtomicInteger(1);

    /**
     * Global executor service for background tasks.
     */
    public static final ExecutorService executorService = ErrorReportingThreadPoolExecutor.fixed(
            Runtime.getRuntime().availableProcessors(),
            runnable -> {
                Thread t = new Thread(runnable);
                t.setDaemon(true);
                t.setName("FxtGui-Worker-" + threadCounter.getAndIncrement());
                return t;
            },
            "executor"
    );

    static final String APP_ICON_PATH = "img/logo.png";
    /** The app icon on the macOS icon grid (rounded square with margin and shadow), for the Dock. */
    static final String MAC_DOCK_ICON_PATH = "img/logo-macos.png";
    /** Sizes of the window icons drawn by {@code scripts/make-app-icons.py} ({@code img/logo-N.png}). */
    static final int[] APP_ICON_SIZES = {16, 24, 32, 48, 64, 128, 256};

    /**
     * The window icon in every drawn size plus the large one, for stages of this application.
     * Missing files are skipped; never throws.
     */
    public static java.util.List<javafx.scene.image.Image> appIcons() {
        java.util.List<javafx.scene.image.Image> icons = new java.util.ArrayList<>();
        java.util.List<String> paths = new java.util.ArrayList<>();
        for (int size : APP_ICON_SIZES) {
            paths.add("/img/logo-" + size + ".png");
        }
        paths.add("/" + APP_ICON_PATH);
        for (String path : paths) {
            try (var in = FxtGui.class.getResourceAsStream(path)) {
                if (in != null) {
                    icons.add(new javafx.scene.image.Image(in));
                }
            } catch (Exception e) {
                // An icon that cannot be read is cosmetic only.
                logger.debug("Could not load icon {}", path, e);
            }
        }
        return icons;
    }

    // Lazy initialization - loaded on first access to improve startup time
    private PropertiesService propertiesService;

    private PropertiesService getPropertiesService() {
        if (propertiesService == null) {
            propertiesService = PropertiesServiceImpl.getInstance();
        }
        return propertiesService;
    }

    StopWatch startWatch = new StopWatch();

    /**
     * Initializes the service registry for dependency injection.
     *
     * <p>This method is called by JavaFX before {@link #start(Stage)}
     * and sets up the application-wide service registry.
     *
     * @throws Exception if initialization fails
     */
    @Override
    public void init() throws Exception {
        super.init();
        // macOS delivers "Open With" / Dock drops as Apple events to Glass, not to AWT. JavaFX versions
        // that call application:openFiles: reach MacOpenFilesHandler (Glass keeps the launch files only
        // until the application became active); JavaFX 25's application:openURLs: is taken over in main()
        // by MacGlassOpenUrls.
        Platform.runLater(org.fxt.freexmltoolkit.app.MacOpenFilesHandler::install);

        // Log (with stack trace) and anonymously report every uncaught exception. Installed
        // first so that failures during the remaining startup are captured too.
        installUncaughtExceptionHandler();
        // JavaFX catches errors of its render thread and only prints them: read them from stderr
        org.fxt.freexmltoolkit.app.RenderErrorMonitor.install(FxtGui::onRenderPipelineError);

        // Proxy setup MUST happen before anything that could trigger HTTP requests
        // (e.g., ServiceRegistry lazy-loading services that make network calls)
        setPropertyIfAbsent("java.net.useSystemProxies", "true");

        // Enable NTLM proxy authentication and install SOCKS→HTTP proxy conversion
        // IMPORTANT: This MUST be called BEFORE ServiceRegistry.initialize() because
        // lazy service creation via ServiceRegistry.get() could trigger HTTP requests
        logger.info("Enabling NTLM proxy authentication...");
        SystemProxyDetector.enableNtlmAuthentication();
        
        // Detect the system proxy for WebEngine in the background: on Windows it runs netsh/reg and may
        // trigger WPAD discovery, which delayed the window by seconds. Regular connections use
        // java.net.useSystemProxies (set above) meanwhile; WebViews are created later, on demand.
        Thread proxyDetection = new Thread(() -> {
            try {
                SystemProxyDetector.detectSystemProxy().ifPresent(config ->
                        SystemProxyDetector.configureProxyForWebEngine(config.host(), config.port()));
            } catch (RuntimeException e) {
                logger.warn("System proxy detection failed: {}", e.toString());
            }
        }, "ProxyDetection");
        proxyDetection.setDaemon(true);
        proxyDetection.start();
        
        logger.info("NTLM proxy authentication enabled");

        logger.info("Initializing service registry...");
        ServiceRegistry.initialize();
        // The interface language, before any view is built
        try {
            org.fxt.freexmltoolkit.i18n.I18n.initialize(ServiceRegistry.get(
                    org.fxt.freexmltoolkit.service.PropertiesService.class).get(org.fxt.freexmltoolkit.i18n.I18n.SETTING));
        } catch (RuntimeException e) {
            org.fxt.freexmltoolkit.i18n.I18n.initialize(null);
        }
        // Plugins register now, before the window that shows their activities is built
        org.fxt.freexmltoolkit.plugin.PluginManager.getInstance().loadAll();
        logger.info("Service registry initialization complete");
        // The proxy settings apply to every connection, including the ones libraries open themselves.
        try {
            org.fxt.freexmltoolkit.service.ConnectionServiceImpl.getInstance().applyGlobalSettings();
        } catch (RuntimeException e) {
            logger.warn("Could not apply the proxy settings: {}", e.toString());
        }

        // Anonymous opt-out telemetry (no-op in tests / dev builds, see docs/administer/privacy-telemetry.md)
        try {
            Telemetry.install(ServiceRegistry.get(TelemetryService.class));
        } catch (Throwable t) {
            logger.warn("Telemetry unavailable: {}", t.toString());
        }

        // Register custom XSD type icons
        logger.info("Registering XSD type icons...");
        org.fxt.freexmltoolkit.controls.v2.view.XsdTypeIconPaths.registerAll();
    }

    /** Set once the application has decided to quit (windows are being hidden). */
    private static volatile boolean shuttingDown;

    /**
     * Whether an uncaught exception is shutdown noise: on Linux, Glass/GTK reports a
     * NullPointerException without any stack trace while the windows are torn down at exit.
     * Such an exception carries nothing to act on, and the application ends anyway.
     */
    static boolean isShutdownNoise(Throwable throwable, boolean duringShutdown) {
        return duringShutdown && throwable instanceof NullPointerException
                && throwable.getStackTrace().length == 0;
    }

    /** Guards the uncaught-exception handler against re-entrance (e.g. a failing logger). */
    private static final ThreadLocal<Boolean> IN_UNCAUGHT_HANDLER = new ThreadLocal<>();

    /**
     * Installs the default uncaught-exception handler: logs the exception with its stack
     * trace and reports it anonymously ({@code where = "uncaught"}), then delegates to a
     * previously installed default handler, if any. Never throws.
     */
    private static final java.util.concurrent.atomic.AtomicBoolean UNCAUGHT_HANDLER_INSTALLED =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** Installs the handler once (from {@code main}, and again harmlessly from {@code init}). */
    static void installUncaughtExceptionHandler() {
        if (!UNCAUGHT_HANDLER_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            if (Boolean.TRUE.equals(IN_UNCAUGHT_HANDLER.get())) {
                return;
            }
            if (isShutdownNoise(throwable, shuttingDown)) {
                logger.debug("Ignoring {} without stack trace reported during shutdown", throwable);
                return;
            }
            IN_UNCAUGHT_HANDLER.set(Boolean.TRUE);
            try {
                // Reported before it is logged: the log bridge then skips the already-reported throwable.
                Telemetry.reportError(throwable, "uncaught");
                try {
                    logger.error("Uncaught exception in thread '{}'", thread.getName(), throwable);
                    if (throwable != null && throwable.getStackTrace().length == 0) {
                        // A JIT-preallocated or natively thrown exception carries no trace:
                        // log where it was reported from instead (e.g. the event dispatch).
                        logger.error("Exception without stack trace, reported from:",
                                new Throwable("uncaught-handler call site"));
                    }
                } catch (Throwable ignored) {
                    // logging must not break the handler
                }
                // tell the user (a notice, deduplicated) - until now an uncaught error was silent
                Telemetry.notifyUnexpected(throwable);
                if (previous != null) {
                    previous.uncaughtException(thread, throwable);
                }
            } catch (Throwable ignored) {
                // never propagate from the handler
            } finally {
                IN_UNCAUGHT_HANDLER.remove();
            }
        });
    }

    /**
     * Configures Log4j2 to use external log4j2.xml file if available in app directory.
     * 
     * <p>This method checks for a log4j2.xml file in the application directory and
     * reconfigures the LoggerContext to use it. This allows packaged applications
     * to use a custom logging configuration outside the JAR file.
     * 
     * <p>Search order:
     * <ol>
     *   <li>log4j2.xml in application jar directory (for jpackage apps)</li>
     *   <li>Falls back to embedded log4j2.xml in resources</li>
     * </ol>
     *
     * <p>Never the working directory: a logging configuration can write files, open connections and load classes,
     * and the application may be started in a folder with somebody else's files.
     */
    private static void configureLogging() {
        try {
            java.nio.file.Path jar = org.fxt.freexmltoolkit.util.CodeLocation.of(FxtGui.class);
            File externalConfigFile = jar == null || jar.getParent() == null ? null
                    : jar.getParent().resolve("log4j2.xml").toFile();

            if (externalConfigFile != null && externalConfigFile.exists()) {
                LoggerContext context = (LoggerContext) LogManager.getContext(false); // NOPMD - shared Log4j context, must not be closed here
                context.setConfigLocation(externalConfigFile.toURI());
                context.reconfigure();
                logger.info("Using external log4j2.xml configuration: {}", externalConfigFile.getAbsolutePath());
            } else {
                logger.info("External log4j2.xml not found, using embedded configuration");
            }
        } catch (Exception e) {
            logger.error("Failed to configure external logging: {}", e.getMessage(), e);
        }
    }

    /**
     * Starts the application with an animated splash screen.
     *
     * <p>The splash screen is shown immediately while the main UI loads
     * in the background. Progress updates are displayed during each
     * loading phase. Once ready, the splash fades out and the main
     * window fades in.
     *
     * @param primaryStage the primary stage for this application, onto which
     *                     the application scene can be set
     */
    @Override
    public void start(Stage primaryStage) {
        startWatch.start();

        // Names for screen readers: icon-only buttons after their tooltip, fields after their label
        org.fxt.freexmltoolkit.controls.shell.AccessibleNames.installGlobally();
        org.fxt.freexmltoolkit.controls.shell.DialogTheming.installGlobally();
        if (singleInstance != null) {
            // A later launch forwarded its files (opened via StartupFileOpener): show this window.
            singleInstance.setActivationHandler(() -> Platform.runLater(
                    () -> org.fxt.freexmltoolkit.app.WindowActivation.activate(primaryStage)));
        }

        SplashScreen splash = new SplashScreen();
        splash.show();
        org.fxt.freexmltoolkit.service.telemetry.StartupPhases.markSplash();
        splash.updateProgress(LoadingStep.INITIALIZING);

        loadFontsAsync();
        executorService.submit(() -> org.fxt.freexmltoolkit.controls.icons.IconifyIconService.getInstance()
                .preload("bi")); // before the UI's first icon needs it
        warmUpWebKitLibrary();
        splash.updateProgress(LoadingStep.LOADING_FONTS);

        // Yield to let the splash screen render, then load the main UI
        Platform.runLater(() -> {
            try {
                splash.updateProgress(LoadingStep.LOADING_UI);

                FXMLLoader loader = new FXMLLoader(getClass().getResource("/pages/tab_unified_shell.fxml"),
                        org.fxt.freexmltoolkit.i18n.I18n.bundle());
                Parent root = loader.load();
                org.fxt.freexmltoolkit.service.telemetry.StartupPhases.markFxml();
                org.fxt.freexmltoolkit.controller.UnifiedShellController shellController =
                        loader.getController();

                splash.updateProgress(LoadingStep.CONFIGURING);

                var scene = new Scene(root, 1024, 768);

                // The stored mode, not its resolution: "system" must stay "system"
                org.fxt.freexmltoolkit.controls.shell.ThemeManager.applyMode(scene,
                        org.fxt.freexmltoolkit.controls.shell.ThemeManager.currentMode());

                setupTaskbarIcons(primaryStage);

                // Live CSS reloading is a development aid: not in the packaged application
                if (System.getProperty("jpackage.app-path") == null || Boolean.getBoolean("fxt.dev")) {
                    CSSFX.start();
                }

                primaryStage.setScene(scene);
                primaryStage.setMaximized(true);
                // Every way out (window button, File → Exit, Ctrl/Cmd+Q, macOS Quit) arrives here:
                // unsaved documents are asked about first, Cancel keeps the application open.
                primaryStage.setOnCloseRequest(t -> {
                    if (shellController.getShellView().confirmExit()) {
                        // Hide while the toolkit is still fully alive, before it starts shutting down.
                        hideAllWindows();
                        Platform.exit();
                    } else {
                        t.consume();
                    }
                });

                // Show main window fully transparent, then fade in after splash dismissal
                primaryStage.setOpacity(0);
                primaryStage.show();

                // macOS: system menu bar with a proper application and Window menu
                org.fxt.freexmltoolkit.app.MacMenuIntegration.install(shellController.getShellView().getMenuBar());

                splash.updateProgress(LoadingStep.READY);

                // Brief pause to show "Ready" state, then dismiss splash and fade in main window
                PauseTransition readyPause = new PauseTransition(Duration.millis(500));
                readyPause.setOnFinished(e -> splash.dismiss(() -> {
                    FadeTransition fadeIn = new FadeTransition(Duration.millis(400), primaryStage.getScene().getRoot());
                    primaryStage.setOpacity(1);
                    fadeIn.setFromValue(0);
                    fadeIn.setToValue(1.0);
                    fadeIn.play();

                    // Shell is up — route queued open-file events (macOS Apple events)
                    // and command-line arguments (double-clicked files on Windows/Linux
                    // arrive as plain program args) into the editor.
                    StartupFileOpener.setConsumer(shellController.getShellView()::openFileFromSystem);
                    StartupFileOpener.enqueueRawArgs(getParameters().getRaw());
                    // The XSLT Workbench of the last session comes back with its two files
                    if (!Boolean.getBoolean("fxt.aot.training")) {
                        shellController.getShellView().restoreXsltWorkbench();
                    }

                    // One-time, non-blocking telemetry notice (nothing is sent before it was shown).
                    PauseTransition noticeDelay = new PauseTransition(Duration.seconds(2));
                    noticeDelay.setOnFinished(ev -> org.fxt.freexmltoolkit.controls.shell.TelemetryNotice
                            .showIfNeeded(primaryStage, () -> shellController.getShellView().openSettings()));
                    noticeDelay.play();
                }));
                readyPause.play();

                startUsageTracking();
                org.fxt.freexmltoolkit.service.telemetry.StartupPhases.markReady();
                Telemetry.get().trackAppStart(
                        org.fxt.freexmltoolkit.service.telemetry.LaunchContext.appStart(getPropertiesService()));
                org.fxt.freexmltoolkit.service.telemetry.FxStallWatchdog.startForCurrentFxThread();
                // A start without the startup cache: set the JAR times it needs, for the next start
                boolean aotCacheUsed = "on".equals(org.fxt.freexmltoolkit.service.telemetry.LaunchContext
                        .aotCache(System.getProperty("java.vm.info")));
                // one line per start in fxt.log: how long it took and whether the cache was mapped (support)
                LogManager.getLogger("org.fxt.freexmltoolkit.Startup").info("Started: {} (startup cache {})",
                        org.fxt.freexmltoolkit.service.telemetry.StartupPhases.summary(),
                        aotCacheUsed ? "used" : "not used");
                executorService.submit(() -> org.fxt.freexmltoolkit.service.telemetry.LaunchContext.rememberAotRepair(
                        getPropertiesService(),
                        org.fxt.freexmltoolkit.app.AotCacheStamps.repairForNextStart(aotCacheUsed)));
                if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux")) {
                    // a self-update up to 3.12.0 left jspawnhelper without its executable bit: no process starts
                    executorService.submit(() -> org.fxt.freexmltoolkit.service.update.PosixUpdate
                            .repairRuntimeExecutables(java.nio.file.Path.of(System.getProperty("java.home"))));
                }

                org.fxt.freexmltoolkit.controls.shell.ShellBootstrap.getInstance().scheduleStartupTasks();
                debugFailOn(System.getProperty("fxt.debug.failOn"));
                if (org.fxt.freexmltoolkit.app.AotTraining.isActive()) {
                    startAotTraining(shellController.getShellView());
                }
            } catch (Exception | LinkageError e) {
                // Without this the splash would stay up forever with no window behind it.
                logger.error("Failed to load main UI", e);
                Telemetry.reportError(e, "startup");
                splash.dismiss(null);
                org.fxt.freexmltoolkit.util.DialogHelper.showErrorAlert("FreeXmlToolkit",
                        org.fxt.freexmltoolkit.i18n.I18n.t("FxtGui.start-failed"),
                        org.fxt.freexmltoolkit.util.DialogHelper.explanationText(
                                org.fxt.freexmltoolkit.service.ErrorExplanations.explain(e))
                                + "\n\n" + org.fxt.freexmltoolkit.i18n.I18n.t("FxtGui.start-failed-log"));
                Platform.exit();
            }
        });
    }

    /** The build's training run for the startup cache ({@link org.fxt.freexmltoolkit.app.AotTraining}). */
    private static void startAotTraining(org.fxt.freexmltoolkit.controls.shell.UnifiedShellView shell) {
        org.fxt.freexmltoolkit.app.AotTraining.start(new org.fxt.freexmltoolkit.app.AotTraining.Host() {
            private javafx.scene.control.Alert dialog;

            @Override
            public void open(java.nio.file.Path file) {
                shell.openFileFromSystem(file);
            }

            @Override
            public void viewMode(org.fxt.freexmltoolkit.controls.shell.editor.ViewMode mode) {
                shell.getEditorHost().setActiveViewMode(mode);
            }

            @Override
            public void validate() {
                shell.getEditorHost().runValidation();
            }

            @Override
            public void edit() {
                // not well-formed at any place, so the validation that follows has a problem to list
                shell.getEditorHost().insertTextAtCaret("<");
            }

            @Override
            public void showDialog() {
                dialog = org.fxt.freexmltoolkit.util.DialogHelper.createStyledAlert(
                        javafx.scene.control.Alert.AlertType.CONFIRMATION,
                        org.fxt.freexmltoolkit.i18n.I18n.t("EditorFileSync.unsaved-changes"),
                        org.fxt.freexmltoolkit.i18n.I18n.t("EditorFileSync.save-changes-to-before-quitting", "order.xml"),
                        org.fxt.freexmltoolkit.i18n.I18n.t("EditorFileSync.your-changes-will-be-lost"));
                dialog.initOwner(shell.getScene().getWindow());
                dialog.show();
            }

            @Override
            public void closeDialog() {
                if (dialog != null) {
                    dialog.close();
                }
            }

            @Override
            public void exit() {
                Platform.exit();
            }
        });
    }

    /**
     * Developer aid ({@code -Dfxt.debug.failOn=npe|oom|so|task}): five seconds after the start, fails on purpose
     * so the notice for unexpected errors, the memory reserve and the telemetry can be checked by hand. Does
     * nothing without the property.
     */
    static void debugFailOn(String what) {
        if (what == null || what.isBlank()) {
            return;
        }
        javafx.animation.PauseTransition delay = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(5));
        delay.setOnFinished(e -> {
            logger.warn("fxt.debug.failOn={}: failing on purpose", what);
            switch (what.strip()) {
                case "oom" -> {
                    java.util.List<long[]> hog = new java.util.ArrayList<>();
                    while (true) {
                        hog.add(new long[16 * 1024 * 1024]);
                    }
                }
                case "so" -> debugRecurse(0);
                case "task" -> executorService.submit(() -> {
                    throw new IllegalStateException("fxt.debug.failOn=task");
                });
                default -> throw new NullPointerException("fxt.debug.failOn=" + what);
            }
        });
        delay.play();
    }

    private static int debugRecurse(int depth) {
        // never reaches the bound: the stack overflows first (on purpose)
        return depth == Integer.MAX_VALUE ? depth : debugRecurse(depth + 1) + 1;
    }

    /** Hides every showing window as the application quits; never throws. */
    private static void hideAllWindows() {
        shuttingDown = true;
        Telemetry.markShuttingDown();
        try {
            for (javafx.stage.Window window : new java.util.ArrayList<>(javafx.stage.Window.getWindows())) {
                window.hide();
            }
        } catch (Throwable t) {
            logger.debug("Hiding windows before shutdown failed: {}", t.toString());
        }
    }

    /**
     * Sets up platform-specific taskbar icons.
     *
     * @param primaryStage the stage to set icons on
     */
    private void setupTaskbarIcons(Stage primaryStage) {
        // macOS Dock icon (AWT): drawn on Apple's icon grid so it matches the other Dock icons;
        // guarded, a failing AWT toolkit must not abort the start
        org.fxt.freexmltoolkit.app.TaskbarIcon.apply(FxtGui.class.getClassLoader().getResource(MAC_DOCK_ICON_PATH));

        // Window and taskbar icon on Windows and Linux: one image per size, so the system takes
        // a drawn one instead of scaling the large icon down (title bar 16, taskbar 24-48 px)
        primaryStage.getIcons().addAll(appIcons());
    }

    /**
     * Starts the usage tracking session asynchronously.
     */
    private void startUsageTracking() {
        try {
            UsageTrackingService trackingService = ServiceRegistry.get(UsageTrackingService.class);
            if (trackingService != null) {
                trackingService.startSession();
            }
        } catch (Exception e) {
            logger.debug("Usage tracking not available: {}", e.getMessage());
        }
    }

    /**
     * Loads custom Roboto font family from embedded resources asynchronously.
     *
     * <p>Attempts to load all variants of the Roboto font including:
     * Regular, Bold, Italic, Light, Thin, Medium, Black, and their italic variants.
     * Font loading failures are logged as warnings but do not prevent application startup.
     *
     * <p>Fonts are loaded at 10pt size and become available system-wide within the application.
     * Loading happens in the background to improve startup time.
     */
    /**
     * Reads the WebKit native library once in the background, some seconds after startup, and on
     * macOS maps it too. The first WebView (HTML preview, transform output) loads it on the FX thread;
     * cold, and with the virus scanner inspecting tens of MB, that froze the UI for up to 11 s on
     * Windows. Afterwards the file is in the OS cache and already scanned. Reading is enough on
     * Windows; on macOS the cost is in dlopen (code-signature registration, Rosetta), so
     * {@link org.fxt.freexmltoolkit.app.WebKitPreload} maps the library on this thread.
     */
    private static void warmUpWebKitLibrary() {
        Thread warmUp = new Thread(() -> {
            try {
                Thread.sleep(8000); // after the window is up and the startup work is done
                java.nio.file.Path home = java.nio.file.Path.of(System.getProperty("java.home"));
                for (String name : new String[]{"bin/jfxwebkit.dll", "lib/libjfxwebkit.so", "lib/libjfxwebkit.dylib"}) {
                    java.nio.file.Path library = home.resolve(name);
                    if (java.nio.file.Files.isRegularFile(library)) {
                        try (var in = java.nio.file.Files.newInputStream(library)) {
                            in.transferTo(java.io.OutputStream.nullOutputStream()); // reading is the point
                        }
                        logger.debug("WebKit library warmed up: {}", library);
                    }
                }
                // macOS: reading fills the cache, the dlopen (signature registration, Rosetta) is the cost
                org.fxt.freexmltoolkit.app.WebKitPreload.preload();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                logger.debug("WebKit warm-up skipped: {}", e.toString());
            }
        }, "WebKitWarmUp");
        warmUp.setDaemon(true);
        warmUp.setPriority(Thread.MIN_PRIORITY);
        warmUp.start();
    }

    private void loadFontsAsync() {
        executorService.submit(() -> {
            String[] fonts = {
                    // Design-token UI font (Inter) — see DesignTokens.FONT_FAMILY_UI / design-tokens.css.
                    // (Roboto was removed: its TTFs were never bundled, so the old entries only
                    // produced startup warnings while CSS silently fell back to system fonts.)
                    "Inter-Regular", "Inter-Medium", "Inter-SemiBold", "Inter-Bold",
                    // Design-token code font (JetBrains Mono) — see DesignTokens.FONT_FAMILY_MONO
                    "JetBrainsMono-Regular", "JetBrainsMono-Medium", "JetBrainsMono-Bold",
                    "JetBrainsMono-Italic", "JetBrainsMono-BoldItalic"
            };
            for (String font : fonts) {
                try {
                    Font.loadFont(getClass().getResourceAsStream("/css/fonts/" + font + ".ttf"), 10);
                } catch (Exception e) {
                    logger.warn("Could not load font: {}.ttf", font, e);
                }
            }
            logger.debug("All fonts loaded in background");
            org.fxt.freexmltoolkit.controls.shared.EditorFont.warmUp();
        });
    }

    /**
     * Performs application shutdown and cleanup operations.
     *
     * <p>This method is called when the JavaFX application is being stopped.
     * It performs the following cleanup operations:
     * <ul>
     *   <li>Shuts down the global executor service</li>
     *   <li>Shuts down the shared executor and the ShellBootstrap scheduler</li>
     *   <li>Shuts down the update-check service and the XSLT/XPath engines and the thread-pool manager</li>
     *   <li>Records application runtime duration</li>
     *   <li>Saves runtime statistics to application properties</li>
     * </ul>
     *
     * <p>Executor services are given time to complete current tasks before forced shutdown.
     *
     * @see #shutdownExecutor(ExecutorService)
     */
    @Override
    public void stop() {
        logger.debug("stopping Application");
        if (singleInstance != null) {
            singleInstance.close();
        }
        // The shutdown below waits for the executor and telemetry (up to a few seconds) on the FX
        // thread: hide the windows first, so the user does not look at a frozen application meanwhile.
        // (Normally already done by the close request; this covers other ways out.)
        hideAllWindows();
        // From here on the session ends on purpose: the executor and service shutdowns below
        // can take seconds, and a process killed meanwhile (updater, OS logoff) is not a crash.
        try {
            Telemetry.get().markCleanShutdown();
        } catch (Throwable t) {
            logger.debug("Marking clean shutdown failed: {}", t.toString());
        }
        shutdownExecutor(executorService);

        // Shell startup scheduler
        try {
            org.fxt.freexmltoolkit.controls.shell.ShellBootstrap.getInstance().shutdown();
        } catch (Throwable t) {
            logger.warn("Error shutting down ShellBootstrap: {}", t.getMessage());
        }

        // Application services (previously shut down by MainController.shutdown())
        try {
            org.fxt.freexmltoolkit.service.UpdateCheckService svc =
                    ServiceRegistry.get(org.fxt.freexmltoolkit.service.UpdateCheckService.class);
            if (svc != null) {
                svc.shutdown();
            }
        } catch (Throwable t) {
            logger.warn("Error shutting down UpdateCheckService: {}", t.getMessage());
        }
        try {
            org.fxt.freexmltoolkit.service.XsltTransformationEngine.getInstance().shutdown();
        } catch (Throwable t) {
            logger.warn("Error shutting down XsltTransformationEngine: {}", t.getMessage());
        }
        try {
            org.fxt.freexmltoolkit.service.XPathExecutionEngine.getInstance().shutdown();
        } catch (Throwable t) {
            logger.warn("Error shutting down XPathExecutionEngine: {}", t.getMessage());
        }
        try {
            ThreadPoolManager.getInstance().shutdown();
        } catch (Throwable t) {
            logger.warn("Error shutting down ThreadPoolManager: {}", t.getMessage());
        }

        // End usage tracking session
        try {
            UsageTrackingService trackingService = ServiceRegistry.get(UsageTrackingService.class);
            if (trackingService != null) {
                trackingService.endSession();
            }
        } catch (Exception e) {
            logger.debug("Usage tracking end session failed: {}", e.getMessage());
        }

        startWatch.stop();
        var currentDuration = startWatch.getDuration(); // / 1000;

        // Telemetry: record the session end and flush the queue (bounded to 3 s).
        try {
            org.fxt.freexmltoolkit.service.telemetry.FxStallWatchdog.stopRunning();
            org.fxt.freexmltoolkit.service.telemetry.EditStats.flush();
            Telemetry.get().trackAppExit(currentDuration,
                    org.fxt.freexmltoolkit.service.telemetry.UsageEvents.sessionSummary());
            Telemetry.get().shutdown(java.time.Duration.ofSeconds(3));
        } catch (Throwable t) {
            logger.debug("Telemetry shutdown failed: {}", t.toString());
        }

        var prop = getPropertiesService().loadProperties();
        if (prop == null) {
            getPropertiesService().createDefaultProperties();
            prop = getPropertiesService().loadProperties();
        }

        // 1. Read the value safely. If "usageDuration" does not exist, the
        //    default value "0" is used. This prevents a 'null' result.
        String usageDurationStr = prop.getProperty("usageDuration", "0");

        // 2. The conversion to a number is now safe.
        var oldSeconds = Integer.parseInt(usageDurationStr);
        var newSeconds = oldSeconds + currentDuration.getSeconds();

        prop.setProperty("usageDuration", String.valueOf(newSeconds));
        getPropertiesService().saveProperties(prop);
        getPropertiesService().flush(); // saves are written in the background: write it before exiting
        logger.debug("Duration: {}", currentDuration);
        logger.debug("Duration overall: {}", newSeconds);

        // Force exit to ensure JVM terminates even if non-daemon threads remain
        // (e.g., from JavaFX WebView/WebKit or other third-party libraries)
        logger.info("Forcing JVM exit after successful cleanup");
        System.exit(0);
    }

    /**
     * Safely shuts down an ExecutorService with graceful timeout handling.
     *
     * <p>This method implements a two-phase shutdown process:
     * <ol>
     *   <li>Initiates an orderly shutdown allowing currently executing tasks to complete</li>
     *   <li>Waits up to 800 milliseconds for tasks to finish</li>
     *   <li>Forces immediate shutdown if tasks don't complete within the timeout</li>
     * </ol>
     *
     * <p>If the shutdown is interrupted, the method will immediately force shutdown
     * and restore the interrupted status of the current thread.
     *
     * @param executor the ExecutorService to shutdown, must not be null
     */
    private void shutdownExecutor(ExecutorService executor) {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(800, TimeUnit.MILLISECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            logger.info("Forcing executor shutdown");
            executor.shutdownNow();
        }
    }

    /**
     * Main entry point for the application.
     * Configures JavaFX hardware acceleration and performance settings before launch.
     *
     * @param args command line arguments
     */
    public static void main(String[] args) {
        // The administrator's settings come first: their fxt.* system properties (telemetry,
        // schema downloads, ...) must be in place before anything reads them.
        org.fxt.freexmltoolkit.service.AdminPolicy.install();
        if (org.fxt.freexmltoolkit.app.AotTraining.isActive()) {
            // the build's training run for the startup cache: no telemetry, no hand-over
            org.fxt.freexmltoolkit.app.AotTraining.prepareProcess();
        }
        // Every logged exception (WARN/ERROR with a throwable) reaches the error telemetry; reports
        // made before the service is installed are buffered. First, so startup failures count too.
        org.fxt.freexmltoolkit.service.telemetry.TelemetryLogAppender.install();
        // Uncaught exceptions are reported from here on (before: only from init(), after the single-instance check)
        installUncaughtExceptionHandler();
        // Memory held back for reporting and showing an OutOfMemoryError; the session notes it (crash reason)
        org.fxt.freexmltoolkit.app.MemoryReserve.install(() -> Telemetry.get()
                .noteSessionState(org.fxt.freexmltoolkit.service.telemetry.SessionMarker.STATE_OOM));
        org.fxt.freexmltoolkit.service.telemetry.StartupPhases.markMain();

        // Already running: hand the files to that instance instead of starting a second one.
        if (org.fxt.freexmltoolkit.app.SingleInstance.isEnabled()) {
            var startup = org.fxt.freexmltoolkit.app.SingleInstance.start(
                    java.nio.file.Path.of(System.getProperty("user.home"), ".freeXmlToolkit"),
                    java.util.List.of(args), StartupFileOpener::enqueue);
            if (startup.forwarded()) {
                System.exit(0);
                return;
            }
            singleInstance = startup.primary();
        }
        // macOS: files opened from Finder arrive as soon as the toolkit runs its event loop, before
        // init(); Glass (JavaFX 25) hands them only to AWT, so take them over before the toolkit starts.
        org.fxt.freexmltoolkit.app.MacGlassOpenUrls.install(StartupFileOpener::enqueue);
        // A maximum heap chosen in Settings > Memory takes a relaunch with that limit.
        if (applyMemoryLimit(args)) {
            System.exit(0);
            return;
        }
        // Linux: after an HTML preview, WebKit sometimes aborts the process while it ends
        org.fxt.freexmltoolkit.app.WebKitExitGuard.install();
        // Enable hardware acceleration for JavaFX rendering
        configureHardwareAcceleration();

        launch(args);
    }

    /**
     * Relaunches the packaged application when Settings &gt; Memory asks for a different
     * maximum heap than this JVM has (see {@link org.fxt.freexmltoolkit.app.MemoryLimit}).
     *
     * @return {@code true} if a relaunched process took over and this one must exit
     */
    private static boolean applyMemoryLimit(String[] args) {
        try {
            return org.fxt.freexmltoolkit.app.MemoryLimit.relaunchIfNeeded(args, singleInstance,
                    StartupFileOpener::takePending,
                    () -> PropertiesServiceImpl.getInstance().get(org.fxt.freexmltoolkit.app.MemoryLimit.PROPERTY),
                    value -> PropertiesServiceImpl.getInstance().set(org.fxt.freexmltoolkit.app.MemoryLimit.PROPERTY, value));
        } catch (Throwable t) {
            logger.warn("Could not apply the memory setting: {}", t.toString());
            return false;
        }
    }

    /**
     * Configures JavaFX Prism rendering pipeline for optimal hardware acceleration.
     *
     * <p>This method sets system properties to enable GPU-accelerated rendering:
     * <ul>
     *   <li>prism.order - Prefers Direct3D (Windows) or OpenGL ES2, with software fallback</li>
     *   <li>prism.forceGPU - Forces GPU usage when available</li>
     *   <li>prism.vsync - Enables vertical sync for smoother rendering</li>
     *   <li>prism.dirtyopts - Enables dirty region optimization</li>
     *   <li>javafx.animation.fullspeed - Enables full-speed animations in dev mode</li>
     * </ul>
     *
     * <p>Properties are only set if not already defined via command line (-D flags).
     */
    private static void configureHardwareAcceleration() {
        // Decide the Prism pipeline order. An explicit -Dprism.order=... (command line /
        // jpackage --java-options) always wins; otherwise the user's rendering-mode
        // preference (AUTO/HARDWARE/SOFTWARE) selects it, with AUTO using GPU auto-detection.
        if (System.getProperty("prism.order") == null) {
            System.setProperty("prism.order", resolvePrismOrder());
        } else {
            logger.info("Rendering: explicit -Dprism.order={} provided, skipping auto-detection",
                    System.getProperty("prism.order"));
        }

        // Do NOT force GPU - allow graceful fallback to software rendering if GPU/D3D fails
        // prism.forceGPU=true can cause JVM crashes (EXCEPTION_ACCESS_VIOLATION in glass.dll)
        // on certain GPU/driver combinations, especially in jpackage builds

        // Enable vertical sync for smoother rendering (reduces tearing)
        setPropertyIfAbsent("prism.vsync", "true");

        // Enable dirty region optimization for efficient repainting
        setPropertyIfAbsent("prism.dirtyopts", "true");

        // Enable texture caching for improved rendering performance
        setPropertyIfAbsent("prism.poolstats", "false");

        // Set maximum texture size for caching (4096x4096 is good for most GPUs)
        setPropertyIfAbsent("prism.maxTextureSize", "4096");

        // No prism.cacheshapes=true: caching a mask texture for every shape (thousands of rounded badges in a large
        // HTML report) filled the Direct3D texture pool until textures still in use were dropped
        // (NullPointerException in D3DTexture.getContext, the window stopped painting). JavaFX's default caches
        // complex shapes only.

        // Log which rendering pipeline is being used
        logger.info("JavaFX hardware acceleration configured: prism.order={}", System.getProperty("prism.order"));
    }

    /** Setting: why AUTO rendering fell back to software (set after a render-pipeline error). */
    static final String RENDERING_FALLBACK_KEY = org.fxt.freexmltoolkit.app.RenderingFallback.KEY;

    /**
     * A render-pipeline error (from {@link org.fxt.freexmltoolkit.app.RenderErrorMonitor}): reported anonymously; in
     * AUTO rendering mode the next start uses software rendering; the user is told once (as far as the window still
     * paints). Never throws.
     */
    static void onRenderPipelineError(org.fxt.freexmltoolkit.app.RenderErrorMonitor.RenderPipelineError error) {
        try {
            Telemetry.reportError(error, "render");
            String mode = PropertiesServiceImpl.getInstance().getRenderingMode();
            boolean auto = !"SOFTWARE".equals(mode) && !"HARDWARE".equals(mode);
            boolean permanent = false;
            if (auto && !RenderingPipelineDetector.ORDER_SOFTWARE.equals(System.getProperty("prism.order"))) {
                // software rendering from the next start on; tried again after a few starts (RenderingFallback)
                permanent = org.fxt.freexmltoolkit.app.RenderingFallback.fellBack(PropertiesServiceImpl.getInstance(),
                        error.getMessage());
            }
            String explanation = !auto ? "FxtGui.render-error.manual"
                    : permanent ? "FxtGui.render-error.auto-permanent" : "FxtGui.render-error.auto";
            javafx.application.Platform.runLater(() -> {
                try {
                    var alert = org.fxt.freexmltoolkit.util.DialogHelper.createStyledAlert(
                            javafx.scene.control.Alert.AlertType.WARNING,
                            org.fxt.freexmltoolkit.i18n.I18n.t("FxtGui.render-error.title"),
                            org.fxt.freexmltoolkit.i18n.I18n.t("FxtGui.render-error.header"),
                            org.fxt.freexmltoolkit.i18n.I18n.t(explanation));
                    alert.initModality(javafx.stage.Modality.NONE);
                    alert.show();
                } catch (Throwable ignored) {
                    // the window may no longer paint: the setting above still takes effect at the next start
                }
            });
        } catch (Throwable ignored) {
            // never break stderr
        }
    }

    /**
     * Resolves the {@code prism.order} value from the persisted rendering-mode preference.
     *
     * <ul>
     *   <li>{@code SOFTWARE} → {@code "sw"} (pure software rendering),</li>
     *   <li>{@code HARDWARE} → {@code "d3d,es2,sw"} (GPU preferred, software safety net),</li>
     *   <li>{@code AUTO} (default) → GPU auto-detection via {@link RenderingPipelineDetector},
     *       with the result cached so subsequent startups skip the OS query.</li>
     * </ul>
     *
     * @return the resolved {@code prism.order} string (never {@code null})
     */
    private static String resolvePrismOrder() {
        String mode;
        try {
            mode = PropertiesServiceImpl.getInstance().getRenderingMode();
        } catch (Throwable t) {
            // Properties unavailable this early should not block startup — default to AUTO.
            logger.warn("Could not read rendering mode, defaulting to AUTO: {}", t.toString());
            mode = "AUTO";
        }

        String order = switch (mode) {
            case "SOFTWARE" -> RenderingPipelineDetector.ORDER_SOFTWARE;
            case "HARDWARE" -> RenderingPipelineDetector.ORDER_HARDWARE;
            default -> resolveAutoOrder();
        };
        logger.info("Rendering mode '{}' resolved to prism.order={}", mode, order);
        return order;
    }

    /**
     * Resolves the AUTO rendering mode to a concrete {@code prism.order}. Uses a cached
     * detection result when the machine signature ({@code os.name|os.arch}) is unchanged,
     * otherwise runs {@link RenderingPipelineDetector#detectPrismOrder()} and caches it.
     *
     * @return {@code "d3d,es2,sw"} or {@code "sw"}
     */
    private static String resolveAutoOrder() {
        String machine = System.getProperty("os.name", "") + "|" + System.getProperty("os.arch", "");
        try {
            // after a render-pipeline error: software rendering for a few starts, then hardware again
            return org.fxt.freexmltoolkit.app.RenderingFallback.resolveAuto(PropertiesServiceImpl.getInstance(),
                    machine, RenderingPipelineDetector::detectPrismOrder);
        } catch (Throwable t) {
            // Never let caching/detection break startup.
            logger.warn("Rendering auto-detect/caching failed, detecting without cache: {}", t.toString());
            return RenderingPipelineDetector.detectPrismOrder();
        }
    }

    /**
     * Sets a system property only if it hasn't been set via command line.
     *
     * @param key the property key
     * @param value the default value to set
     */
    private static void setPropertyIfAbsent(String key, String value) {
        if (System.getProperty(key) == null) {
            System.setProperty(key, value);
        }
    }
}
