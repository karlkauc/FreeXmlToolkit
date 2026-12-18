package org.fxt.freexmltoolkit.app;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Animated splash screen shown during application startup.
 *
 * <p>Displays logo, app name, version, and a progress bar with
 * smooth animations. Enforces a minimum display time of 1.5 seconds
 * to prevent flashing on fast machines.
 */
public class SplashScreen {

    private static final Logger logger = LogManager.getLogger(SplashScreen.class);

    private static final double WIDTH = 550;
    private static final double HEIGHT = 350;
    /** How long the launcher's image stays under the shown JavaFX splash, so that no gap shows. */
    private static final long NATIVE_HAND_OVER_MS = 150;
    private static final long MIN_DISPLAY_MS = 1500;

    /**
     * Loading steps with display message and progress value.
     */
    public enum LoadingStep {
        INITIALIZING("Initializing...", 0.0),
        LOADING_FONTS("Loading fonts...", 0.15),
        PREPARING_SERVICES("Preparing services...", 0.30),
        LOADING_UI("Loading UI...", 0.55),
        CONFIGURING("Configuring...", 0.80),
        READY("Ready", 1.0);

        private final String message;
        private final double progress;

        LoadingStep(String message, double progress) {
            this.message = message;
            this.progress = progress;
        }

        public String getMessage() {
            return message;
        }

        public double getProgress() {
            return progress;
        }
    }

    private Stage stage;
    private VBox container;
    private ImageView logoView;
    private Label titleLabel;
    private Label versionLabel;
    private ProgressBar progressBar;
    private Label statusLabel;
    private Label footerLabel;
    private long showTimeMs;

    /**
     * Shows the splash screen with entrance animations.
     */
    public void show() {
        // ... (Stage setup unchanged)
        stage = new Stage(StageStyle.UNDECORATED);
        stage.setAlwaysOnTop(true);
        stage.setTitle("FreeXmlToolkit");

        stage.getIcons().addAll(org.fxt.freexmltoolkit.FxtGui.appIcons());

        container = new VBox(12);
        container.setAlignment(Pos.CENTER);
        container.setPadding(new Insets(40, 40, 20, 40));
        container.setPrefSize(WIDTH, HEIGHT);
        container.setMaxSize(WIDTH, HEIGHT);
        container.getStyleClass().add("splash-container");

        // Logo with glow effect container
        logoView = createLogo();
        var logoContainer = new StackPane(logoView);
        logoContainer.setPadding(new Insets(0, 0, 10, 0));

        // Title
        // The name as the wordmark draws it: "Xml" in the brand's light blue
        titleLabel = new Label();
        titleLabel.setAccessibleText("FreeXmlToolkit");
        var titleXml = new Label("Xml");
        titleXml.getStyleClass().addAll("splash-title", "splash-title-accent");
        var titleName = new javafx.scene.layout.HBox(
                new Label("Free"), titleXml, new Label("Toolkit"));
        titleName.getChildren().forEach(n -> n.getStyleClass().add("splash-title"));
        titleLabel.setGraphic(titleName);

        // Version
        versionLabel = new Label("v" + org.fxt.freexmltoolkit.util.VersionUtil.getVersion());
        versionLabel.getStyleClass().add("splash-version");

        // Progress bar
        progressBar = new ProgressBar(0);
        progressBar.getStyleClass().add("splash-progress-bar");
        progressBar.setPrefWidth(WIDTH - 120);
        progressBar.setMaxWidth(WIDTH - 120);

        // Status
        statusLabel = new Label("Initializing...");
        statusLabel.getStyleClass().add("splash-status");
        
        // Footer (Copyright)
        footerLabel = new Label("© 2024-2026 Karl Kauc. All rights reserved.");
        footerLabel.getStyleClass().add("splash-footer");

        // Spacers for visual balance
        var topSpacer = new javafx.scene.layout.Region();
        topSpacer.setPrefHeight(15);
        var midSpacer = new javafx.scene.layout.Region();
        midSpacer.setPrefHeight(8);
        var bottomSpacer = new javafx.scene.layout.Region();
        VBox.setVgrow(bottomSpacer, javafx.scene.layout.Priority.ALWAYS);

        container.getChildren().addAll(
                topSpacer,
                logoContainer,
                titleLabel,
                versionLabel,
                midSpacer,
                progressBar,
                statusLabel,
                bottomSpacer,
                footerLabel
        );

        // Set initial animation states
        container.setOpacity(0);
        logoView.setOpacity(0);
        logoView.setScaleX(0.7);
        logoView.setScaleY(0.7);
        titleLabel.setOpacity(0);
        titleLabel.setTranslateY(15);
        versionLabel.setOpacity(0);
        progressBar.setOpacity(0);
        statusLabel.setOpacity(0);
        footerLabel.setOpacity(0);

        StackPane root = new StackPane(container);
        boolean nativeSplash = NativeSplash.isShown();
        if (nativeSplash) {
            // the launcher's image was drawn in Inter; the background font loading would come too late
            loadSplashFonts();
        }

        Scene scene = new Scene(root, WIDTH, HEIGHT);
        // ... (CSS loading unchanged)

        // Load CSS
        try {
            var cssUrl = getClass().getResource("/css/splash-screen.css");
            if (cssUrl != null) {
                scene.getStylesheets().add(cssUrl.toExternalForm());
            }
        } catch (Exception e) {
            logger.debug("Could not load splash CSS", e);
        }

        stage.setScene(scene);
        if (nativeSplash) {
            // where the launcher drew its image (the middle of the primary screen), not 1/3 from the top
            var screen = javafx.stage.Screen.getPrimary().getBounds();
            stage.setX(screen.getMinX() + (screen.getWidth() - WIDTH) / 2);
            stage.setY(screen.getMinY() + (screen.getHeight() - HEIGHT) / 2);
        } else {
            stage.centerOnScreen();
        }
        stage.show();

        showTimeMs = System.currentTimeMillis();
        if (nativeSplash) {
            // the same picture is already on screen: no fade-in from empty, then the launcher's image goes
            showEntranceFinished();
            PauseTransition handOver = new PauseTransition(Duration.millis(NATIVE_HAND_OVER_MS));
            handOver.setOnFinished(e -> NativeSplash.close());
            handOver.play();
        } else {
            playEntranceAnimation();
        }
    }

    /** Loads the Inter cuts the splash's CSS uses (the native image was rendered with them). */
    static void loadSplashFonts() {
        for (String font : new String[] {"Inter-Regular", "Inter-Bold"}) {
            try (var in = SplashScreen.class.getResourceAsStream("/css/fonts/" + font + ".ttf")) {
                if (in != null) {
                    javafx.scene.text.Font.loadFont(in, 10);
                }
            } catch (java.io.IOException | RuntimeException e) {
                logger.debug("Could not load splash font {}", font, e);
            }
        }
    }

    /** Puts every part in its state after the entrance animation. */
    private void showEntranceFinished() {
        container.setOpacity(1);
        logoView.setOpacity(1);
        logoView.setScaleX(1);
        logoView.setScaleY(1);
        titleLabel.setOpacity(1);
        titleLabel.setTranslateY(0);
        versionLabel.setOpacity(1);
        progressBar.setOpacity(1);
        statusLabel.setOpacity(1);
        footerLabel.setOpacity(1);
        startPostEntranceAnimations();
    }

    /**
     * Renders the splash as the launcher's {@code -splash:} image ({@code release/splash.png} and its
     * HiDPI variants): its final look without version (the image is built once, not per release), with a
     * transparent outside. Run on the FX thread.
     *
     * @param scale output pixels per point (1, 1.25, 1.5, 1.75, 2)
     */
    public static javafx.scene.image.WritableImage renderStill(double scale) {
        loadSplashFonts();
        SplashScreen splash = new SplashScreen();
        splash.show();
        splash.stage.hide();
        splash.showEntranceFinished();
        splash.versionLabel.setText(" ");
        splash.statusLabel.setText(LoadingStep.INITIALIZING.getMessage());
        splash.container.setStyle("-fx-effect: null;");
        // the title's faint shadow (invisible on the navy) leaves pixel debris in a scaled software snapshot
        splash.container.lookupAll(".splash-title").forEach(n -> n.setStyle("-fx-effect: null;"));
        splash.container.applyCss();
        splash.container.layout();
        var params = new javafx.scene.SnapshotParameters();
        params.setFill(javafx.scene.paint.Color.TRANSPARENT);
        params.setTransform(javafx.scene.transform.Transform.scale(scale, scale));
        // the window's area: the content is a little taller than the window and centred in it
        params.setViewport(new javafx.geometry.Rectangle2D(0, 0, WIDTH * scale, HEIGHT * scale));
        javafx.scene.Parent root = splash.stage.getScene().getRoot();
        root.applyCss();
        root.layout();
        return root.snapshot(params, null);
    }

    /**
     * Updates the progress bar and status text.
     *
     * @param step the current loading step
     */
    public void updateProgress(LoadingStep step) {
        if (stage == null || !stage.isShowing()) {
            return;
        }

        statusLabel.setText(step.getMessage());

        Timeline timeline = new Timeline(
                new KeyFrame(Duration.millis(300),
                        new KeyValue(progressBar.progressProperty(), step.getProgress(),
                                Interpolator.EASE_BOTH)
                )
        );
        timeline.play();
    }

    /**
     * Dismisses the splash screen with a fade-out animation.
     * Enforces minimum display time before fading out.
     *
     * @param onComplete callback invoked after the splash is fully dismissed
     */
    public void dismiss(Runnable onComplete) {
        NativeSplash.close(); // also on the error path, before its dialog; a no-op when closed already
        if (stage == null) {
            if (onComplete != null) {
                onComplete.run();
            }
            return;
        }

        long elapsed = System.currentTimeMillis() - showTimeMs;
        long remaining = MIN_DISPLAY_MS - elapsed;

        Runnable fadeOutAndClose = () -> {
            FadeTransition fadeOut = new FadeTransition(Duration.millis(300), container);
            fadeOut.setFromValue(1.0);
            fadeOut.setToValue(0.0);
            fadeOut.setOnFinished(e -> {
                stage.close();
                stage = null;
                if (onComplete != null) {
                    onComplete.run();
                }
            });
            fadeOut.play();
        };

        if (remaining > 0) {
            PauseTransition wait = new PauseTransition(Duration.millis(remaining));
            wait.setOnFinished(e -> fadeOutAndClose.run());
            wait.play();
        } else {
            fadeOutAndClose.run();
        }
    }

    private ImageView createLogo() {
        ImageView iv = new ImageView();
        try {
            // The symbol alone: the splash itself is the navy ground of the app icon
            Image logo = new Image(getClass().getResourceAsStream("/img/logo-symbol.png"));
            iv.setImage(logo);
            iv.setFitWidth(80);
            iv.setFitHeight(80);
            iv.setPreserveRatio(true);
            iv.setSmooth(true);
        } catch (Exception e) {
            logger.debug("Could not load splash logo", e);
        }
        return iv;
    }

    private void playEntranceAnimation() {
        // 1. Container fades in (400ms)
        FadeTransition containerFade = new FadeTransition(Duration.millis(400), container);
        containerFade.setFromValue(0);
        containerFade.setToValue(1.0);

        // 2. Logo scales from 0.7→1.0 + fades in (500ms), starts at T+200ms
        PauseTransition logoPause = new PauseTransition(Duration.millis(200));

        ScaleTransition logoScale = new ScaleTransition(Duration.millis(500), logoView);
        logoScale.setFromX(0.7);
        logoScale.setFromY(0.7);
        logoScale.setToX(1.0);
        logoScale.setToY(1.0);
        logoScale.setInterpolator(Interpolator.EASE_OUT);

        FadeTransition logoFade = new FadeTransition(Duration.millis(500), logoView);
        logoFade.setFromValue(0);
        logoFade.setToValue(1.0);

        // 3. Title slides up + fades in (300ms), starts at T+400ms
        PauseTransition titlePause = new PauseTransition(Duration.millis(200));

        FadeTransition titleFade = new FadeTransition(Duration.millis(300), titleLabel);
        titleFade.setFromValue(0);
        titleFade.setToValue(1.0);

        Timeline titleSlide = new Timeline(
                new KeyFrame(Duration.millis(300),
                        new KeyValue(titleLabel.translateYProperty(), 0, Interpolator.EASE_OUT)
                )
        );

        // 4. Version fades in (250ms), starts at T+550ms
        PauseTransition versionPause = new PauseTransition(Duration.millis(150));

        FadeTransition versionFade = new FadeTransition(Duration.millis(250), versionLabel);
        versionFade.setFromValue(0);
        versionFade.setToValue(1.0);

        // 5. Progress bar + status appear (250ms), starts at T+700ms
        PauseTransition progressPause = new PauseTransition(Duration.millis(150));

        FadeTransition progressFade = new FadeTransition(Duration.millis(250), progressBar);
        progressFade.setFromValue(0);
        progressFade.setToValue(1.0);

        FadeTransition statusFade = new FadeTransition(Duration.millis(250), statusLabel);
        statusFade.setFromValue(0);
        statusFade.setToValue(1.0);
        
        // 6. Footer fades in (200ms), starts at T+850ms
        PauseTransition footerPause = new PauseTransition(Duration.millis(150));
        FadeTransition footerFade = new FadeTransition(Duration.millis(200), footerLabel);
        footerFade.setFromValue(0);
        footerFade.setToValue(1.0);

        // Build the sequence
        SequentialTransition sequence = new SequentialTransition(
                containerFade,
                logoPause,
                new javafx.animation.ParallelTransition(logoScale, logoFade),
                titlePause,
                new javafx.animation.ParallelTransition(titleFade, titleSlide),
                versionPause,
                versionFade,
                progressPause,
                new javafx.animation.ParallelTransition(progressFade, statusFade),
                footerPause,
                footerFade
        );

        sequence.setOnFinished(e -> startPostEntranceAnimations());
        sequence.play();
    }

    private void startPostEntranceAnimations() {
        // Logo pulse (subtle breath)
        ScaleTransition pulse = new ScaleTransition(Duration.millis(1500), logoView);
        pulse.setFromX(1.0);
        pulse.setFromY(1.0);
        pulse.setToX(1.05);
        pulse.setToY(1.05);
        pulse.setCycleCount(Timeline.INDEFINITE);
        pulse.setAutoReverse(true);
        pulse.setInterpolator(Interpolator.EASE_BOTH);
        pulse.play();

        // Status blink (subtle)
        Timeline blink = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(statusLabel.opacityProperty(), 0.6)),
                new KeyFrame(Duration.millis(1000), new KeyValue(statusLabel.opacityProperty(), 1.0)),
                new KeyFrame(Duration.millis(2000), new KeyValue(statusLabel.opacityProperty(), 0.6))
        );
        blink.setCycleCount(Timeline.INDEFINITE);
        blink.play();
    }

}
