package org.fxt.freexmltoolkit.app;

import java.io.File;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;

/**
 * Writes the launcher's splash images ({@code release/splash.png} and the HiDPI variants the Java
 * launcher looks for: {@code @125pct}, {@code @150pct}, {@code @175pct}, {@code @2x}) from
 * {@link SplashScreen#renderStill}. Run again after changing the splash's look:
 *
 * <pre>{@code
 * ./gradlew compileTestJava
 * xvfb-run -a java --enable-preview -Dprism.order=sw -Dprism.fontSizeLimit=1 -cp <test class path> \
 *     org.fxt.freexmltoolkit.app.NativeSplashImageGenerator release [variant]
 * }</pre>
 *
 * <p>{@code prism.fontSizeLimit=1} draws text as outlines: the software pipeline's glyph cache leaves
 * pixel debris in scaled snapshots.</p>
 */
public final class NativeSplashImageGenerator {

    /** File suffix → scale; the launcher picks the one of the screen's scale, else the plain image. */
    static final Map<String, Double> VARIANTS = Map.of(
            "", 1.0, "@125pct", 1.25, "@150pct", 1.5, "@175pct", 1.75, "@2x", 2.0);

    private NativeSplashImageGenerator() {
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "release");
        Platform.startup(() -> { });
        Platform.setImplicitExit(false); // each render shows and hides a stage
        String only = args.length > 1 ? args[1] : null; // one variant per JVM: see the class comment
        for (var variant : VARIANTS.entrySet()) {
            if (only != null && !only.equals(variant.getKey())) {
                continue;
            }
            CompletableFuture<java.awt.image.BufferedImage> image = new CompletableFuture<>();
            Platform.runLater(() -> {
                try {
                    image.complete(SwingFXUtils.fromFXImage(SplashScreen.renderStill(variant.getValue()), null));
                } catch (RuntimeException e) {
                    image.completeExceptionally(e);
                }
            });
            File out = new File(dir, "splash" + variant.getKey() + ".png");
            ImageIO.write(image.get(30, TimeUnit.SECONDS), "png", out);
            System.out.println("wrote " + out);
        }
        Platform.exit();
        System.exit(0);
    }
}
