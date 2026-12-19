package org.fxt.freexmltoolkit.service.telemetry;

import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import org.fxt.freexmltoolkit.service.ApplicationLauncherLocator;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.ai.AiPolicy;
import org.fxt.freexmltoolkit.service.ai.AiSettings;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderStore;
import org.fxt.freexmltoolkit.service.update.InstallSource;
import org.fxt.freexmltoolkit.service.update.InstallSourceDetector;

/**
 * Builds the launch context of the {@code app_start} event: startup time, how the app was
 * installed (kind of installation and distribution channel) and a snapshot of a few UI settings (to see whether the defaults fit).
 *
 * <p>Privacy: only fixed enum values and booleans — never the install path, proxy
 * settings, user info or any other free text.
 */
public final class LaunchContext {

    /** {@code meta.package}: installed by an installer (Program Files, /Applications, /opt). */
    public static final String PACKAGE_INSTALLER = "installer";
    /** {@code meta.package}: native app image unpacked somewhere else (zip / tar.gz / copied .app). */
    public static final String PACKAGE_PORTABLE = "portable";
    /** {@code meta.package}: no native launcher (IDE, {@code gradlew run}, plain jar). */
    public static final String PACKAGE_NONE = "none";

    /**
     * Settings key holding the last full {@link InstallSource} detection. The winget rule
     * starts a process, so {@code app_start} (sent on the FX thread) cannot run it; the
     * startup task stores the result here and the next {@code app_start} reports it.
     */
    public static final String PROP_LAST_INSTALL_SOURCE = "telemetry.install.source";

    /**
     * Settings key holding what the previous start without the startup cache found
     * ({@code AotCacheStamps.repairForNextStart}); the next {@code app_start} reports it as
     * {@code meta.aot_repair}. Empty after a start that used the cache.
     */
    static final String PROP_AOT_REPAIR = "telemetry.aot.repair";

    private LaunchContext() {
    }

    /**
     * Customizer for the {@code app_start} event of this process: startup time, package kind,
     * install source, settings snapshot and the startup phases ({@link StartupPhases}).
     *
     * @param props the settings (nullable: no snapshot then)
     */
    public static Consumer<TelemetryEvent.Builder> appStart(PropertiesService props) {
        long startupMs = startupMillis();
        String pkg = currentPackageKind();
        String source = currentInstallSource(props);
        Consumer<TelemetryEvent.Builder> phases = StartupPhases.meta();
        String pipeline = org.fxt.freexmltoolkit.util.RenderingStatus.activePipelineId();
        String aot = aotCache(System.getProperty("java.vm.info"));
        long heapMaxMb = Runtime.getRuntime().maxMemory() / (1024 * 1024);
        boolean memoryRelaunch = memoryRelaunch(System.getenv(MEMORY_RELAUNCH_ENV));
        String aotRepair = previousAotRepair(props);
        return b -> {
            if (startupMs > 0) {
                b.durationMs(startupMs);
            }
            b.meta("package", pkg);
            b.meta("install_source", source);
            if (pipeline != null) {
                b.meta("pipeline", pipeline); // the Prism pipeline really in use (d3d, es2, mtl, sw, …)
            }
            b.meta("aot_cache", aot);
            // the heap this JVM got, and whether Settings > Memory relaunched it with its own limit
            // (from 32 GB the JVM drops compressed oops and with them the startup cache)
            b.meta("heap_max_mb", heapMaxMb);
            b.meta("memory_relaunch", memoryRelaunch);
            if (aotRepair != null) {
                b.meta("aot_repair", aotRepair); // why the previous start may have gone without the cache
            }
            settingsSnapshot(props).forEach(b::meta);
            // phase_*_ms (see StartupPhases): main from JVM start, the rest from main entry
            phases.accept(b);
        };
    }

    /**
     * Whether the class data of this start came from the AOT cache that the packages ship
     * ({@code -XX:AOTCache=$APPDIR/fxt.aot}, trained in the build): the JVM reports
     * {@code sharing} in {@code java.vm.info} only when an archive is mapped, and the bundled runtime
     * has no default CDS archive of its own, so a cache that was rejected (a JAR with another
     * modification time, other JVM options) shows as {@code off}.
     *
     * @param vmInfo the {@code java.vm.info} system property (nullable)
     * @return {@code on} or {@code off}
     */
    public static String aotCache(String vmInfo) {
        return vmInfo != null && vmInfo.contains("sharing") ? "on" : "off";
    }

    /**
     * Stores what this start's cache repair found, for the next {@code app_start}. Call off the FX thread.
     *
     * @param props  the settings (nullable: nothing is stored)
     * @param result {@code AotCacheStamps.repairForNextStart}'s result; {@code null} (cache used) clears it
     */
    public static void rememberAotRepair(PropertiesService props, String result) {
        if (props == null) {
            return;
        }
        try {
            String value = result == null ? "" : result;
            if (!value.equals(nullToEmpty(props.get(PROP_AOT_REPAIR)))) {
                props.set(PROP_AOT_REPAIR, value);
            }
        } catch (RuntimeException e) {
            // diagnostics only
        }
    }

    /** @return the stored repair result of the previous start, or {@code null} */
    static String previousAotRepair(PropertiesService props) {
        if (props == null) {
            return null;
        }
        try {
            String value = props.get(PROP_AOT_REPAIR);
            return value == null || value.isBlank() ? null : value.strip();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    /** Set by {@code MemoryLimit} on a process it relaunched with the heap chosen in Settings &gt; Memory. */
    static final String MEMORY_RELAUNCH_ENV = "FXT_HEAP_MB";

    /**
     * @param marker the {@value #MEMORY_RELAUNCH_ENV} value of this process (nullable)
     * @return whether this process was relaunched with a heap limit of its own ({@code 0} = automatic)
     */
    static boolean memoryRelaunch(String marker) {
        if (marker == null || marker.isBlank()) {
            return false;
        }
        try {
            return Long.parseLong(marker.strip()) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** @return milliseconds since the JVM started, or -1 when unknown */
    static long startupMillis() {
        try {
            long jvmStart = ManagementFactory.getRuntimeMXBean().getStartTime();
            return jvmStart > 0 ? Math.max(0, System.currentTimeMillis() - jvmStart) : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String currentInstallSource(PropertiesService props) {
        try {
            String lastFull = null;
            if (props != null) {
                lastFull = props.get(PROP_LAST_INSTALL_SOURCE);
            }
            return installSource(InstallSourceDetector.peek(), lastFull);
        } catch (Throwable t) {
            return InstallSource.STANDALONE.id();
        }
    }

    /**
     * Distribution channel for {@code meta.install_source}.
     *
     * @param quick    detection without the winget process ({@link InstallSourceDetector#peek()})
     * @param lastFull id stored by the previous full detection (nullable)
     * @return an {@link InstallSource#id()}
     */
    static String installSource(InstallSource quick, String lastFull) {
        // Only winget needs the stored value; every other source is known right away and wins
        if (quick == InstallSource.STANDALONE && InstallSource.WINGET.id().equals(lastFull)) {
            return InstallSource.WINGET.id();
        }
        return quick.id();
    }

    /**
     * Runs the full install-source detection (may start {@code winget}, call off the FX thread)
     * and stores its result for the next {@code app_start}.
     *
     * @param props the settings (nullable: nothing stored then)
     */
    public static void recordInstallSource(PropertiesService props) {
        try {
            String id = InstallSourceDetector.current().id();
            if (props != null && !id.equals(props.get(PROP_LAST_INSTALL_SOURCE))) {
                props.set(PROP_LAST_INSTALL_SOURCE, id);
            }
        } catch (Throwable t) {
            // telemetry context is best effort
        }
    }

    private static String currentPackageKind() {
        try {
            return packageKind(ApplicationLauncherLocator.isInstalled(), System.getProperty("os.name"),
                    ApplicationLauncherLocator.getApplicationDirectory(), System.getenv());
        } catch (Throwable t) {
            return PACKAGE_NONE;
        }
    }

    /**
     * Classifies the installation from the application folder.
     *
     * @param installed whether a native launcher exists
     * @param osName    {@code os.name}
     * @param appDir    the application folder
     * @param env       environment variables ({@code ProgramFiles}, {@code LOCALAPPDATA}, …)
     * @return one of the {@code PACKAGE_*} constants
     */
    static String packageKind(boolean installed, String osName, Path appDir, Map<String, String> env) {
        if (!installed || appDir == null) {
            return PACKAGE_NONE;
        }
        String dir = normalize(appDir.toString());
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            for (String var : new String[]{"ProgramFiles", "ProgramFiles(x86)", "ProgramW6432"}) {
                if (startsWith(dir, env.get(var))) {
                    return PACKAGE_INSTALLER;
                }
            }
            String local = env.get("LOCALAPPDATA");
            // Per-user installs of jpackage installers land in %LOCALAPPDATA%\Programs
            if (local != null && startsWith(dir, local + "/Programs")) {
                return PACKAGE_INSTALLER;
            }
            return PACKAGE_PORTABLE;
        }
        if (os.contains("mac")) {
            return dir.startsWith("/applications/") ? PACKAGE_INSTALLER : PACKAGE_PORTABLE;
        }
        return dir.startsWith("/opt/") || dir.startsWith("/usr/") ? PACKAGE_INSTALLER : PACKAGE_PORTABLE;
    }

    /**
     * A few UI settings as flat enum/boolean meta values ({@code set_*} keys).
     *
     * @param props the settings (nullable)
     */
    static Map<String, Object> settingsSnapshot(PropertiesService props) {
        if (props == null) {
            return Map.of();
        }
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        put(m, "set_theme", () -> "dark".equals(props.get("ui.theme")) ? "dark" : "light");
        put(m, "set_toolbar_labels", props::isToolbarShowLabels);
        put(m, "set_toolbar_icons", () -> enumValue(props.getToolbarIconSize()));
        put(m, "set_activity_labels", props::isActivityBarShowLabels);
        put(m, "set_rendering", () -> enumValue(props.getRenderingMode()));
        put(m, "set_update_check", props::isUpdateCheckEnabled);
        put(m, "set_xml_autoformat", props::isXmlAutoFormatAfterLoading);
        put(m, "set_xsd_autosave", props::isXsdAutoSaveEnabled);
        put(m, "set_schema_autobind", props::isSchemaLibraryAutoBindEnabled);
        putAi(m, props::get);
        return m;
    }

    /**
     * {@code set_ai}: whether the AI assistant is on (and allowed by the policy); {@code set_ai_provider}, only when it
     * is on: the kind of the default provider ({@code local | openai_compatible | anthropic}, {@code none} without
     * one) — never its name, host or model.
     *
     * @param m      the snapshot to fill
     * @param getter reads one setting
     */
    static void putAi(Map<String, Object> m, java.util.function.Function<String, String> getter) {
        put(m, "set_ai", () -> new AiSettings(getter).enabled());
        if (!Boolean.TRUE.equals(m.get("set_ai"))) {
            return;
        }
        put(m, "set_ai_provider", () -> {
            AiSettings settings = new AiSettings(getter);
            ProviderStore store = new ProviderStore(getter, (key, value) -> { }, AiPolicy::remoteAllowed,
                    key -> false, settings::localHosts);
            return store.defaultProvider()
                    .map(p -> UsageEvents.aiProviderKind(p, p.isLocal(settings.localHosts())))
                    .orElse("none");
        });
    }

    private static void put(Map<String, Object> m, String key, java.util.function.Supplier<Object> value) {
        try {
            Object v = value.get();
            if (v != null) {
                m.put(key, v);
            }
        } catch (Throwable ignored) {
            // a broken setting must not drop the whole snapshot
        }
    }

    /** Keeps only short identifier-like values (enum names), never free text. */
    private static String enumValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.strip().toLowerCase(Locale.ROOT);
        return v.length() <= 20 && v.matches("[a-z0-9_-]+") ? v : "other";
    }

    private static boolean startsWith(String normalizedDir, String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return false;
        }
        String p = normalize(prefix);
        return normalizedDir.equals(p) || normalizedDir.startsWith(p.endsWith("/") ? p : p + "/");
    }

    private static String normalize(String path) {
        return path.replace('\\', '/').toLowerCase(Locale.ROOT);
    }
}
