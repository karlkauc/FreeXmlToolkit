package org.fxt.freexmltoolkit.service;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.domain.XmlParserType;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;

/**
 * Implementation of the PropertiesService interface.
 * This class handles loading, saving, and managing application properties.
 */
public class PropertiesServiceImpl implements PropertiesService {
    private static final Logger logger = LogManager.getLogger(PropertiesServiceImpl.class);
    private static final String FREE_XML_TOOLKIT_PROPERTIES = "FreeXmlToolkit.properties";
    private static final String LAST_OPEN_DIRECTORY_KEY = "last.open.directory";
    /** Per-user application folder below {@code user.home}. */
    static final String APP_DIR_NAME = ".freeXmlToolkit";
    /**
     * The backing file, {@code ~/.freeXmlToolkit/FreeXmlToolkit.properties} (see
     * {@link #resolvePropertiesFile}). The system property {@code fxt.properties.file}
     * overrides the location — the Gradle test tasks set it to a path under {@code build/}
     * so test runs can never rewrite the user's real configuration.
     */
    private static final File propertiesFile = resolvePropertiesFile(
            System.getProperty("fxt.properties.file"),
            Path.of(System.getProperty("user.home"), APP_DIR_NAME),
            legacyFolder(Path.of(System.getProperty("user.dir")),
                    org.fxt.freexmltoolkit.util.CodeLocation.of(PropertiesServiceImpl.class)));

    /**
     * The working directory counts as the old place of the settings only when it is the installation folder: started
     * in any other folder (a download, a repository) a settings file lying there is somebody else's, and settings
     * name programs to run and servers to trust.
     *
     * @param jar the application JAR, or {@code null} when unknown
     * @return the folder that may hold a legacy file, or {@code null}
     */
    static Path legacyFolder(Path workingDir, Path jar) {
        if (jar == null || !jar.toString().endsWith(".jar")) {
            return null;
        }
        Path installation = ApplicationLauncherLocator.applicationDirectory(jar.toAbsolutePath());
        return workingDir.toAbsolutePath().normalize().equals(installation.normalize()) ? workingDir : null;
    }

    /** A failing save is reported to telemetry once per session, not on every setting change. */
    private static final AtomicBoolean saveFailureReported = new AtomicBoolean();
    private static final PropertiesService instance = new PropertiesServiceImpl();
    /**
     * The user's settings with the administrator's policy laid over them ({@link AdminPolicy}):
     * locked keys read as the policy says and are never stored, missing keys fall back to the
     * administrator's defaults.
     */
    private Properties properties = newSettings();
    private final PasswordEncryptionService passwordEncryptionService =
            PasswordEncryptionServiceImpl.getInstance();

    /** Guards {@link #pendingSave}, {@link #writing} and the file stamp. */
    private final Object diskLock = new Object();
    /**
     * Writes the file in the background, coalesced: every setter used to rewrite the whole file (and
     * re-encrypt every password, 10,000 PBKDF2 rounds each) on the calling thread - usually the UI.
     */
    private final java.util.concurrent.ScheduledExecutorService writer =
            org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.scheduled(1, r -> {
                Thread t = new Thread(r, "PropertiesWriter");
                t.setDaemon(true);
                return t;
            }, "properties.writer");
    private java.util.concurrent.ScheduledFuture<?> pendingSave;
    private boolean writing;
    /** Last-modified time and size of the file as last read or written: unchanged means no re-read. */
    private long fileStampModified = -1;
    private long fileStampSize = -1;
    private static final String RECENT_FILES_LIMIT_KEY = "recentFiles.limit";
    private static final int DEFAULT_RECENT_FILES_LIMIT = 20;
    private static final int MAX_RECENT_FILES_LIMIT = 100;
    /** Whether recent files exist, as last checked (refreshed in the background). */
    private final java.util.Map<String, Boolean> recentFileExists = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile long recentCheckStarted;

    /**
     * Resolves the properties file. Earlier versions kept it relative to the working
     * directory, which is not writable for installed builds (Program Files, macOS app
     * bundles) and changes with every launch path (shortcut, file association) — settings
     * and the telemetry install id were silently lost. It now lives in the per-user app
     * folder; a legacy file in the installation folder is copied over once (never deleted,
     * so a downgrade still finds it).
     *
     * @param override   explicit file path ({@code fxt.properties.file}), wins when non-blank
     * @param appDir     the per-user application folder
     * @param workingDir the folder that may hold a legacy file ({@link #legacyFolder}), or {@code null}
     * @return the file to load from and save to
     */
    static File resolvePropertiesFile(String override, Path appDir, Path workingDir) {
        if (override != null && !override.isBlank()) {
            return new File(override);
        }
        Path target = appDir.resolve(FREE_XML_TOOLKIT_PROPERTIES);
        try {
            org.fxt.freexmltoolkit.util.PrivateFiles.createFolder(appDir);
            if (!Files.exists(target)) {
                Path legacy = workingDir == null ? null : workingDir.resolve(FREE_XML_TOOLKIT_PROPERTIES);
                if (legacy != null && Files.isRegularFile(legacy)) {
                    Files.copy(legacy, target);
                    logger.info("Migrated settings from {} to {}", legacy, target);
                }
            }
        } catch (IOException | RuntimeException e) {
            logger.warn("Could not prepare settings file {}: {}", target, e.toString());
        }
        return target.toFile();
    }

    /** Empty settings that read through the administrator's policy. */
    private static Properties newSettings() {
        return AdminPolicy.current().overlay();
    }

    /**
     * Returns the singleton instance of the PropertiesService.
     *
     * @return the singleton instance
     */
    public static PropertiesService getInstance() {
        return instance;
    }

    /**
     * Private constructor to initialize the properties service.
     * Creates a default properties file if it does not exist.
     * Migrates plain text passwords to encrypted format if needed.
     */
    private PropertiesServiceImpl() {
        // Saves are written in the background: write the last one even if the JVM exits right after
        Runtime.getRuntime().addShutdownHook(new Thread(this::flush, "PropertiesFlush"));
        if (!propertiesFile.exists()) {
            logger.debug("Creating properties file...");
            createDefaultProperties();
        } else {
            logger.debug("Properties file already exists!");
            loadProperties(); // reads the file into the user's settings
            migratePasswordsIfNeeded();
        }
    }

    /**
     * Loads properties from the properties file.
     * Automatically decrypts all encrypted password properties.
     *
     * @return the loaded properties
     */
    @Override
    public Properties loadProperties() {
        synchronized (diskLock) {
            // Read (and decrypt) the file only when it changed on disk; while a save is queued or
            // being written, memory is newer than the file anyway.
            if (pendingSave == null && !writing && fileChangedOnDisk()) {
                try (FileInputStream fis = new FileInputStream(propertiesFile)) {
                    properties.load(fis);
                    decryptPasswords();
                    rememberFileStamp();
                    // Never the values: they hold decrypted passwords (proxy) and private paths
                    logger.debug("Loaded {} properties from '{}'", properties.size(), propertiesFile.getAbsolutePath());
                } catch (IOException e) {
                    logger.warn("No properties found!");
                }
            }
        }
        // The effective values (administrator's defaults and locks applied) as a plain copy
        return AdminPolicy.current().effective(properties);
    }

    private boolean fileChangedOnDisk() {
        return propertiesFile.lastModified() != fileStampModified || propertiesFile.length() != fileStampSize;
    }

    private void rememberFileStamp() {
        fileStampModified = propertiesFile.lastModified();
        fileStampSize = propertiesFile.length();
    }

    /**
     * Saves the given properties to the properties file.
     * Automatically encrypts all password properties before saving.
     *
     * @param save the properties to save
     */
    @Override
    public void saveProperties(Properties save) {
        synchronized (diskLock) {
            // only the user's own values: locked keys and untouched defaults stay out of the file
            Properties updated = AdminPolicy.current().userValues(save, properties);
            this.properties = updated;
            // Coalesced: a burst of setter calls (the Settings page saves ~35 of them) writes once.
            if (pendingSave != null) {
                pendingSave.cancel(false);
            }
            pendingSave = writer.schedule(this::writeToDisk, 300, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void flush() {
        synchronized (diskLock) {
            if (pendingSave == null) {
                return;
            }
            pendingSave.cancel(false);
        }
        writeToDisk();
    }

    /** Writes the current settings (passwords encrypted) atomically: a reader never sees a half-written file. */
    private void writeToDisk() {
        Properties saveProps;
        synchronized (diskLock) {
            pendingSave = null;
            writing = true;
            saveProps = (Properties) properties.clone(); // clone() is synchronized: safe against setters
        }
        try {
            encryptPasswords(saveProps);
            Path target = propertiesFile.toPath();
            Path temp = target.resolveSibling(target.getFileName() + ".tmp");
            try (java.io.OutputStream out = org.fxt.freexmltoolkit.util.PrivateFiles.newOutputStream(temp)) {
                saveProps.store(out, null);
            }
            try {
                Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            if (saveFailureReported.compareAndSet(false, true)) {
                Telemetry.reportError(e, "properties.save");
            }
            logger.error("Could not save settings to {}: {}", propertiesFile.getAbsolutePath(), e.getMessage());
        } finally {
            synchronized (diskLock) {
                writing = false;
                rememberFileStamp();
            }
        }
    }

    /**
     * Creates a default properties file with predefined properties.
     */
    @Override
    public void createDefaultProperties() {
        properties = newSettings();
        properties.setProperty("customTempFolder", System.getProperty("java.io.tmpdir"));
        properties.setProperty("http.proxy.user", "");
        properties.setProperty("http.proxy.password", "");
        properties.setProperty("https.proxy.host", "");
        properties.setProperty("https.proxy.port", "");
        properties.setProperty("https.proxy.user", "");
        properties.setProperty("https.proxy.password", "");
        properties.setProperty(LAST_OPEN_DIRECTORY_KEY, System.getProperty("user.home"));
        properties.setProperty("language", "");
        properties.setProperty("usageDuration", "0");
        properties.setProperty("useSystemTempFolder", "true");
        // Note: xml.editor.use.v2 property removed - V2 is now the only editor
        properties.setProperty("ui.use.small.icons", "false"); // Feature flag for small toolbar icons
        properties.setProperty("toolbar.show.labels", "true"); // editor toolbar: icon + text label (Figma "future" layout)
        properties.setProperty("toolbar.icon.size", "small");   // editor toolbar: small icons by default
        properties.setProperty("rendering.mode", "AUTO");       // JavaFX Prism: auto-detect HW vs. SW rendering
        properties.setProperty("version", "20241209");
        properties.setProperty("manualProxy", "false");
        properties.setProperty("useSystemProxy", "true");
        properties.setProperty("ssl.trustAllCerts", "false");

        // User information (optional)
        properties.setProperty("user.name", "");
        properties.setProperty("user.email", "");
        properties.setProperty("user.company", "");

        // The administrator's defaults (defaults.properties) apply until the user changes them.
        for (String key : AdminPolicy.current().defaultKeys()) {
            properties.remove(key);
        }

        // Must write through propertiesFile (NOT the bare file name): the field honors
        // the fxt.properties.file override — a literal path here would write into the
        // working directory and bypass the test isolation.
        try (java.io.OutputStream out = org.fxt.freexmltoolkit.util.PrivateFiles.newOutputStream(propertiesFile.toPath())) {
            properties.store(out, null);
        } catch (IOException e) {
            logger.error(e.getMessage());
        }
    }

    /**
     * Retrieves the list of last opened files from the properties.
     *
     * @return the list of last opened files
     */
    @Override
    public List<File> getLastOpenFiles() {
        List<File> files = new LinkedList<>();
        List<File> listed = storedRecentFiles(loadProperties());
        for (File f : listed) {
            if (exists(f)) {
                files.add(f);
            }
        }
        refreshRecentFileExistence(listed); // all of them: a missing file may come back
        return files;
    }

    /** The stored recent files up to the limit, missing ones included; gaps in the numbering are skipped. */
    private List<File> storedRecentFiles(Properties p) {
        List<File> listed = new java.util.ArrayList<>();
        for (int i = 0; i < MAX_RECENT_FILES_LIMIT && listed.size() < getRecentFilesLimit(); i++) {
            String filePath = p.getProperty("LastOpenFile." + i);
            if (filePath != null && !filePath.isBlank()) {
                listed.add(new File(filePath));
            }
        }
        return listed;
    }

    /**
     * Whether a recent file exists: checked on the calling thread the first time, then answered from
     * the last background check. The list is read on every document open and menu build, and each
     * check could stall on an unreachable network path.
     */
    private boolean exists(File file) {
        return recentFileExists.computeIfAbsent(file.getAbsolutePath(), path -> file.exists());
    }

    private void refreshRecentFileExistence(List<File> files) {
        long now = System.currentTimeMillis();
        if (now - recentCheckStarted < 2000 || files.isEmpty()) {
            return;
        }
        recentCheckStarted = now;
        List<File> snapshot = List.copyOf(files);
        writer.execute(() -> snapshot.forEach(f -> recentFileExists.put(f.getAbsolutePath(), f.exists())));
    }

    /**
     * Adds a file to the list of recently opened files.
     * The list is capped at {@link #getRecentFilesLimit()} entries with the most recent file first.
     *
     * @param file the file to add
     */
    @Override
    public void addLastOpenFile(File file) {
        if (file == null) {
            return;
        }
        // From the stored paths, not getLastOpenFiles(): that drops files which are currently
        // unreachable (e.g. a disconnected network drive), and rewriting from it would lose them.
        List<File> recentFiles = new LinkedList<>(storedRecentFiles(properties));

        // Remove the file if it is already in the list, to avoid duplicates
        // and move it to the top.
        recentFiles.removeIf(f -> f.getAbsolutePath().equals(file.getAbsolutePath()));

        // Add the new file at the head of the list
        recentFiles.addFirst(file);

        // Trim the list to the configured maximum size
        int limit = getRecentFilesLimit();
        if (recentFiles.size() > limit) {
            recentFiles = new LinkedList<>(recentFiles.subList(0, limit));
        }

        // Remove all old "LastOpenFile" entries from the properties
        List<Object> keysToRemove = properties.keySet().stream()
                .filter(key -> ((String) key).startsWith("LastOpenFile."))
                .toList();
        keysToRemove.forEach(properties::remove);

        // Write the new, ordered list into the properties
        for (int i = 0; i < recentFiles.size(); i++) {
            properties.setProperty("LastOpenFile." + i, recentFiles.get(i).getAbsolutePath());
        }

        // Persist the updated properties
        saveProperties(properties);
        logger.debug("Updated last open files list: {}", recentFiles);
    }

    @Override
    public int getRecentFilesLimit() {
        try {
            return clampRecentFilesLimit(Integer.parseInt(properties.getProperty(
                    RECENT_FILES_LIMIT_KEY, String.valueOf(DEFAULT_RECENT_FILES_LIMIT)).trim()));
        } catch (NumberFormatException e) {
            return DEFAULT_RECENT_FILES_LIMIT;
        }
    }

    @Override
    public void setRecentFilesLimit(int limit) {
        properties.setProperty(RECENT_FILES_LIMIT_KEY, String.valueOf(clampRecentFilesLimit(limit)));
        saveProperties(properties);
    }

    private static int clampRecentFilesLimit(int limit) {
        return Math.clamp(limit, 1, MAX_RECENT_FILES_LIMIT);
    }

    @Override
    public void clearLastOpenFiles() {
        List<Object> keysToRemove = properties.keySet().stream()
                .filter(key -> ((String) key).startsWith("LastOpenFile."))
                .toList();
        keysToRemove.forEach(properties::remove);
        saveProperties(properties);
        logger.debug("Cleared last open files list");
    }

    @Override
    public String getLastOpenDirectory() {
        return properties.getProperty(LAST_OPEN_DIRECTORY_KEY, System.getProperty("user.home"));
    }

    @Override
    public void setLastOpenDirectory(String path) {
        if (path != null) {
            properties.setProperty(LAST_OPEN_DIRECTORY_KEY, path);
            saveProperties(properties);
        }
    }

    @Override
    public String get(String key) {
        return properties.getProperty(key);
    }

    @Override
    public void set(String key, String value) {
        if (key != null && value != null) {
            properties.setProperty(key, value);
            saveProperties(properties);
        }
    }

    @Override
    public int getXmlIndentSpaces() {
        String spaces = properties.getProperty("xml.indent.spaces", "4");
        try {
            int value = Integer.parseInt(spaces);
            return Math.max(1, Math.min(value, 8)); // Clamp between 1 and 8
        } catch (NumberFormatException e) {
            logger.warn("Invalid xml.indent.spaces value '{}', using default 4", spaces);
            return 4;
        }
    }

    @Override
    public void setXmlIndentSpaces(int spaces) {
        int clampedSpaces = Math.max(1, Math.min(spaces, 8)); // Clamp between 1 and 8
        properties.setProperty("xml.indent.spaces", String.valueOf(clampedSpaces));
        saveProperties(properties);
        logger.debug("Set XML indent spaces to: {}", clampedSpaces);
    }

    @Override
    public boolean isXmlAutoFormatAfterLoading() {
        String autoFormat = properties.getProperty("xml.autoformat.after.loading", "false");
        try {
            return Boolean.parseBoolean(autoFormat);
        } catch (Exception e) {
            logger.warn("Invalid autoformat setting, defaulting to false: {}", autoFormat);
            return false;
        }
    }

    @Override
    public void setXmlAutoFormatAfterLoading(boolean autoFormat) {
        properties.setProperty("xml.autoformat.after.loading", String.valueOf(autoFormat));
        saveProperties(properties);
        logger.debug("Set XML autoformat after loading to: {}", autoFormat);
    }

    // XSD-specific settings implementation

    @Override
    public boolean isXsdAutoSaveEnabled() {
        return Boolean.parseBoolean(properties.getProperty("xsd.autoSave.enabled", "false"));
    }

    @Override
    public void setXsdAutoSaveEnabled(boolean enabled) {
        properties.setProperty("xsd.autoSave.enabled", String.valueOf(enabled));
        saveProperties(properties);
    }

    // Schema Library settings implementation

    @Override
    public boolean isSchemaLibraryAutoBindEnabled() {
        return Boolean.parseBoolean(properties.getProperty("schemaLibrary.autoBind.enabled", "true"));
    }

    @Override
    public void setSchemaLibraryAutoBindEnabled(boolean enabled) {
        properties.setProperty("schemaLibrary.autoBind.enabled", String.valueOf(enabled));
        saveProperties(properties);
    }

    @Override
    public int getXsdAutoSaveInterval() {
        try {
            return Integer.parseInt(properties.getProperty("xsd.autoSave.interval", "5"));
        } catch (NumberFormatException e) {
            return 5;
        }
    }

    @Override
    public void setXsdAutoSaveInterval(int minutes) {
        properties.setProperty("xsd.autoSave.interval", String.valueOf(minutes));
        saveProperties(properties);
    }

    @Override
    public boolean isXsdBackupEnabled() {
        return Boolean.parseBoolean(properties.getProperty("xsd.backup.enabled", "true"));
    }

    @Override
    public void setXsdBackupEnabled(boolean enabled) {
        properties.setProperty("xsd.backup.enabled", String.valueOf(enabled));
        saveProperties(properties);
    }

    @Override
    public int getXsdBackupVersions() {
        try {
            return Integer.parseInt(properties.getProperty("xsd.backup.versions", "3"));
        } catch (NumberFormatException e) {
            return 3;
        }
    }

    @Override
    public void setXsdBackupVersions(int versions) {
        properties.setProperty("xsd.backup.versions", String.valueOf(versions));
        saveProperties(properties);
    }

    @Override
    public boolean isXsdPrettyPrintOnSave() {
        return Boolean.parseBoolean(properties.getProperty("xsd.prettyPrint.onSave", "true"));
    }

    @Override
    public void setXsdPrettyPrintOnSave(boolean enabled) {
        properties.setProperty("xsd.prettyPrint.onSave", String.valueOf(enabled));
        saveProperties(properties);
    }

    @Override
    public boolean isSchematronPrettyPrintOnLoad() {
        return Boolean.parseBoolean(properties.getProperty("schematron.prettyPrint.onLoad", "false"));
    }

    @Override
    public void setSchematronPrettyPrintOnLoad(boolean enabled) {
        properties.setProperty("schematron.prettyPrint.onLoad", String.valueOf(enabled));
        saveProperties(properties);
    }

    @Override
    public XmlParserType getXmlParserType() {
        String parserName = properties.getProperty("xml.parser.type", XmlParserType.XERCES.name());
        try {
            return XmlParserType.valueOf(parserName);
        } catch (IllegalArgumentException e) {
            logger.warn("Invalid parser type '{}', defaulting to XERCES", parserName);
            return XmlParserType.XERCES;
        }
    }

    @Override
    public void setXmlParserType(XmlParserType parserType) {
        if (parserType != null) {
            properties.setProperty("xml.parser.type", parserType.name());
            saveProperties(properties);
            logger.debug("Set XML parser type to: {}", parserType);
        }
    }

    // Update check settings implementation

    @Override
    public boolean isUpdateCheckEnabled() {
        return Boolean.parseBoolean(properties.getProperty("update.check.enabled", "true"));
    }

    @Override
    public void setUpdateCheckEnabled(boolean enabled) {
        properties.setProperty("update.check.enabled", String.valueOf(enabled));
        saveProperties(properties);
        logger.debug("Set update check enabled to: {}", enabled);
    }

    @Override
    public String getSkippedVersion() {
        String version = properties.getProperty("update.skipped.version", null);
        if (version != null && version.isBlank()) {
            return null;
        }
        return version;
    }

    @Override
    public void setSkippedVersion(String version) {
        if (version == null || version.isBlank()) {
            properties.remove("update.skipped.version");
        } else {
            properties.setProperty("update.skipped.version", version);
        }
        saveProperties(properties);
        logger.debug("Set skipped version to: {}", version);
    }

    // UI settings implementation

    @Override
    public boolean isUseSmallIcons() {
        return Boolean.parseBoolean(properties.getProperty("ui.use.small.icons", "false"));
    }

    @Override
    public void setUseSmallIcons(boolean useSmallIcons) {
        properties.setProperty("ui.use.small.icons", String.valueOf(useSmallIcons));
        saveProperties(properties);
        logger.debug("Set use small icons to: {}", useSmallIcons);
    }

    @Override
    public boolean isToolbarShowLabels() {
        return Boolean.parseBoolean(properties.getProperty("toolbar.show.labels", "true"));
    }

    @Override
    public void setToolbarShowLabels(boolean showLabels) {
        properties.setProperty("toolbar.show.labels", String.valueOf(showLabels));
        saveProperties(properties);
        logger.debug("Set toolbar show labels to: {}", showLabels);
    }

    @Override
    public boolean isActivityBarShowLabels() {
        return Boolean.parseBoolean(properties.getProperty("activitybar.show.labels", "true"));
    }

    @Override
    public void setActivityBarShowLabels(boolean showLabels) {
        properties.setProperty("activitybar.show.labels", String.valueOf(showLabels));
        saveProperties(properties);
        logger.debug("Set activity bar show labels to: {}", showLabels);
    }

    @Override
    public String getToolbarIconSize() {
        String raw = properties.getProperty("toolbar.icon.size", "small");
        return "large".equalsIgnoreCase(raw) ? "large" : "small";
    }

    @Override
    public void setToolbarIconSize(String size) {
        properties.setProperty("toolbar.icon.size", size == null ? "small" : size);
        saveProperties(properties);
        logger.debug("Set toolbar icon size to: {}", size);
    }

    // XSD Serialization settings implementation

    @Override
    public String getXsdSortOrder() {
        return properties.getProperty("xsd.sort.order", "PRESERVE");
    }

    @Override
    public void setXsdSortOrder(String sortOrder) {
        if (sortOrder != null && (sortOrder.equals("PRESERVE")
                || sortOrder.equals("TYPE_BEFORE_NAME") || sortOrder.equals("NAME_BEFORE_TYPE"))) {
            properties.setProperty("xsd.sort.order", sortOrder);
            saveProperties(properties);
            logger.debug("Set XSD sort order to: {}", sortOrder);
        } else {
            logger.warn("Invalid XSD sort order '{}', ignoring", sortOrder);
        }
    }

    // Backup directory settings implementation

    /**
     * Default backup directory path: ~/.freeXmlToolkit/backups
     */
    private static final String DEFAULT_BACKUP_DIR =
            System.getProperty("user.home") + File.separator +
                    ".freeXmlToolkit" + File.separator + "backups";

    @Override
    public boolean isBackupUseSeparateDirectory() {
        return Boolean.parseBoolean(properties.getProperty("backup.use.separate.directory", "false"));
    }

    @Override
    public void setBackupUseSeparateDirectory(boolean useSeparate) {
        properties.setProperty("backup.use.separate.directory", String.valueOf(useSeparate));
        saveProperties(properties);
        logger.debug("Set backup use separate directory to: {}", useSeparate);
    }

    @Override
    public String getBackupDirectory() {
        return properties.getProperty("backup.directory", DEFAULT_BACKUP_DIR);
    }

    @Override
    public void setBackupDirectory(String path) {
        if (path != null && !path.isBlank()) {
            properties.setProperty("backup.directory", path);
            saveProperties(properties);
            logger.debug("Set backup directory to: {}", path);
        }
    }

    // Note: isXmlEditorUseV2() and setXmlEditorUseV2() have been removed.
    // V2 is now the only editor - V1 has been deprecated and removed.

    // Temp folder settings implementation

    @Override
    public String getTempFolder() {
        if (isUseSystemTempFolder()) {
            return System.getProperty("java.io.tmpdir");
        }
        return getCustomTempFolder();
    }

    @Override
    public boolean isUseSystemTempFolder() {
        return Boolean.parseBoolean(properties.getProperty("useSystemTempFolder", "true"));
    }

    @Override
    public void setUseSystemTempFolder(boolean useSystem) {
        properties.setProperty("useSystemTempFolder", String.valueOf(useSystem));
        saveProperties(properties);
        logger.debug("Set use system temp folder to: {}", useSystem);
    }

    @Override
    public String getCustomTempFolder() {
        return properties.getProperty("customTempFolder", System.getProperty("java.io.tmpdir"));
    }

    @Override
    public void setCustomTempFolder(String path) {
        if (path != null && !path.isBlank()) {
            properties.setProperty("customTempFolder", path);
            saveProperties(properties);
            logger.debug("Set custom temp folder to: {}", path);
        }
    }

    @Override
    public String getTemplatesDirectory() {
        String dir = properties.getProperty("templates.directory");
        return (dir == null || dir.isBlank()) ? null : dir;
    }

    @Override
    public void setTemplatesDirectory(String path) {
        if (path != null) {
            properties.setProperty("templates.directory", path.trim());
            saveProperties(properties);
            logger.debug("Set templates directory to: {}", path);
        }
    }

    // Security settings implementation

    @Override
    public boolean isXsltExtensionsAllowed() {
        return Boolean.parseBoolean(properties.getProperty("security.xslt.allow.extensions", "false"));
    }

    @Override
    public void setXsltExtensionsAllowed(boolean allowed) {
        properties.setProperty("security.xslt.allow.extensions", String.valueOf(allowed));
        saveProperties(properties);
        if (allowed) {
            logger.warn("SECURITY: XSLT Java extensions have been ENABLED. " +
                       "This allows XSLT stylesheets to execute arbitrary Java code.");
        } else {
            logger.info("SECURITY: XSLT Java extensions are disabled (secure default).");
        }
    }

    // XSLT Developer recent files implementation

    private static final int MAX_RECENT_XSLT_FILES = 10;

    @Override
    public List<File> getRecentXsltFiles() {
        List<File> recentFiles = new java.util.ArrayList<>();
        for (int i = 0; i < MAX_RECENT_XSLT_FILES; i++) {
            String path = properties.getProperty("xslt.recent.file." + i);
            if (path != null && !path.isEmpty()) {
                File file = new File(path);
                if (file.exists()) {
                    recentFiles.add(file);
                }
            }
        }
        return recentFiles;
    }

    @Override
    public void addRecentXsltFile(File file) {
        if (file == null || !file.exists()) {
            return;
        }

        // Get current list and remove if already present
        List<File> recentFiles = new java.util.ArrayList<>(getRecentXsltFiles());
        recentFiles.removeIf(f -> f.getAbsolutePath().equals(file.getAbsolutePath()));

        // Add to front
        recentFiles.addFirst(file);

        // Limit to max
        while (recentFiles.size() > MAX_RECENT_XSLT_FILES) {
            recentFiles.removeLast();
        }

        // Save to properties
        for (int i = 0; i < MAX_RECENT_XSLT_FILES; i++) {
            if (i < recentFiles.size()) {
                properties.setProperty("xslt.recent.file." + i, recentFiles.get(i).getAbsolutePath());
            } else {
                properties.remove("xslt.recent.file." + i);
            }
        }
        saveProperties(properties);
        logger.debug("Added recent XSLT file: {}", file.getAbsolutePath());
    }

    @Override
    public void clearRecentXsltFiles() {
        for (int i = 0; i < MAX_RECENT_XSLT_FILES; i++) {
            properties.remove("xslt.recent.file." + i);
        }
        saveProperties(properties);
        logger.debug("Cleared all recent XSLT files");
    }

    // Schematron recent files implementation

    private static final int MAX_RECENT_SCHEMATRON_FILES = 10;

    @Override
    public List<File> getRecentSchematronFiles() {
        List<File> recentFiles = new java.util.ArrayList<>();
        for (int i = 0; i < MAX_RECENT_SCHEMATRON_FILES; i++) {
            String path = properties.getProperty("schematron.recent.file." + i);
            if (path != null && !path.isEmpty()) {
                File file = new File(path);
                if (file.exists()) {
                    recentFiles.add(file);
                }
            }
        }
        return recentFiles;
    }

    @Override
    public void addRecentSchematronFile(File file) {
        if (file == null || !file.exists()) {
            return;
        }

        // Get current list and remove if already present
        List<File> recentFiles = new java.util.ArrayList<>(getRecentSchematronFiles());
        recentFiles.removeIf(f -> f.getAbsolutePath().equals(file.getAbsolutePath()));

        // Add to front
        recentFiles.addFirst(file);

        // Limit to max
        while (recentFiles.size() > MAX_RECENT_SCHEMATRON_FILES) {
            recentFiles.removeLast();
        }

        // Save to properties
        for (int i = 0; i < MAX_RECENT_SCHEMATRON_FILES; i++) {
            if (i < recentFiles.size()) {
                properties.setProperty("schematron.recent.file." + i,
                        recentFiles.get(i).getAbsolutePath());
            } else {
                properties.remove("schematron.recent.file." + i);
            }
        }
        saveProperties(properties);
        logger.debug("Added recent Schematron file: {}", file.getAbsolutePath());
    }

    @Override
    public void clearRecentSchematronFiles() {
        for (int i = 0; i < MAX_RECENT_SCHEMATRON_FILES; i++) {
            properties.remove("schematron.recent.file." + i);
        }
        saveProperties(properties);
        logger.debug("Cleared all recent Schematron files");
    }

    // XSD recent files implementation

    private static final int MAX_RECENT_XSD_FILES = 10;
    private static final String RECENT_XSD_KEY = "xsd.recent.file.";

    @Override
    public List<File> getRecentXsdFiles() {
        List<File> recentFiles = new java.util.ArrayList<>();
        for (int i = 0; i < MAX_RECENT_XSD_FILES; i++) {
            String path = properties.getProperty(RECENT_XSD_KEY + i);
            if (path != null && !path.isEmpty()) {
                File file = new File(path);
                if (file.exists()) {
                    recentFiles.add(file);
                }
            }
        }
        return recentFiles;
    }

    @Override
    public void addRecentXsdFile(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        List<File> recentFiles = new java.util.ArrayList<>(getRecentXsdFiles());
        recentFiles.removeIf(f -> f.getAbsolutePath().equals(file.getAbsolutePath()));
        recentFiles.addFirst(file);
        while (recentFiles.size() > MAX_RECENT_XSD_FILES) {
            recentFiles.removeLast();
        }
        for (int i = 0; i < MAX_RECENT_XSD_FILES; i++) {
            if (i < recentFiles.size()) {
                properties.setProperty(RECENT_XSD_KEY + i, recentFiles.get(i).getAbsolutePath());
            } else {
                properties.remove(RECENT_XSD_KEY + i);
            }
        }
        saveProperties(properties);
        logger.debug("Added recent XSD file: {}", file.getAbsolutePath());
    }

    @Override
    public void clearRecentXsdFiles() {
        for (int i = 0; i < MAX_RECENT_XSD_FILES; i++) {
            properties.remove(RECENT_XSD_KEY + i);
        }
        saveProperties(properties);
        logger.debug("Cleared all recent XSD files");
    }

    // JSON Editor settings implementation

    private static final int MAX_RECENT_JSON_FILES = 10;

    @Override
    public List<File> getRecentJsonFiles() {
        List<File> recentFiles = new java.util.ArrayList<>();
        for (int i = 0; i < MAX_RECENT_JSON_FILES; i++) {
            String path = properties.getProperty("json.recent.file." + i);
            if (path != null && !path.isEmpty()) {
                File file = new File(path);
                if (file.exists()) {
                    recentFiles.add(file);
                }
            }
        }
        return recentFiles;
    }

    @Override
    public void addRecentJsonFile(File file) {
        if (file == null || !file.exists()) {
            return;
        }

        // Get current list and remove if already present
        List<File> recentFiles = new java.util.ArrayList<>(getRecentJsonFiles());
        recentFiles.removeIf(f -> f.getAbsolutePath().equals(file.getAbsolutePath()));

        // Add to front
        recentFiles.addFirst(file);

        // Limit to max
        while (recentFiles.size() > MAX_RECENT_JSON_FILES) {
            recentFiles.removeLast();
        }

        // Save to properties
        for (int i = 0; i < MAX_RECENT_JSON_FILES; i++) {
            if (i < recentFiles.size()) {
                properties.setProperty("json.recent.file." + i, recentFiles.get(i).getAbsolutePath());
            } else {
                properties.remove("json.recent.file." + i);
            }
        }
        saveProperties(properties);
        logger.debug("Added recent JSON file: {}", file.getAbsolutePath());
    }

    @Override
    public int getJsonIndentSpaces() {
        try {
            return Integer.parseInt(properties.getProperty("json.indent.spaces", "2"));
        } catch (NumberFormatException e) {
            return 2;
        }
    }

    @Override
    public void setJsonIndentSpaces(int spaces) {
        if (spaces >= 0 && spaces <= 8) {
            properties.setProperty("json.indent.spaces", String.valueOf(spaces));
            saveProperties(properties);
            logger.debug("Set JSON indent spaces to: {}", spaces);
        }
    }

    // Rendering settings implementation

    @Override
    public String getRenderingMode() {
        String raw = properties.getProperty("rendering.mode", "AUTO");
        return normalizeRenderingMode(raw);
    }

    @Override
    public void setRenderingMode(String mode) {
        properties.setProperty("rendering.mode", normalizeRenderingMode(mode));
        saveProperties(properties);
        logger.debug("Set rendering mode to: {}", normalizeRenderingMode(mode));
    }

    /**
     * Normalizes a rendering-mode string to one of {@code AUTO}/{@code HARDWARE}/{@code SOFTWARE},
     * defaulting to {@code AUTO} for {@code null} or unrecognized values.
     */
    private static String normalizeRenderingMode(String mode) {
        if (mode == null) {
            return "AUTO";
        }
        String upper = mode.trim().toUpperCase(java.util.Locale.ROOT);
        return switch (upper) {
            case "HARDWARE", "SOFTWARE", "AUTO" -> upper;
            default -> "AUTO";
        };
    }

    /**
     * Decrypts all encrypted password properties in-memory after loading from disk.
     * Plain text passwords are left unchanged.
     */
    private void decryptPasswords() {
        for (String key : properties.stringPropertyNames()) {
            if (passwordEncryptionService.isPasswordProperty(key)) {
                String value = properties.getProperty(key);
                if (passwordEncryptionService.isEncrypted(value)) {
                    String decrypted = passwordEncryptionService.decrypt(value);
                    properties.setProperty(key, decrypted);
                    logger.debug("Decrypted password property: {}", key);
                }
            }
        }
    }

    /**
     * Encrypts all password properties before saving to disk.
     * Plain text passwords are encrypted, already encrypted passwords are left unchanged.
     *
     * @param propsToSave the properties object to encrypt (modified in place)
     */
    private void encryptPasswords(Properties propsToSave) {
        for (String key : propsToSave.stringPropertyNames()) {
            if (passwordEncryptionService.isPasswordProperty(key)) {
                String value = propsToSave.getProperty(key);

                // Only encrypt if not already encrypted and not empty
                if (!passwordEncryptionService.isEncrypted(value) && !value.isEmpty()) {
                    try {
                        String encrypted = passwordEncryptionService.encrypt(value);
                        propsToSave.setProperty(key, encrypted);
                        logger.debug("Encrypted password property: {}", key);
                    } catch (EncryptionException e) {
                        logger.error("Failed to encrypt property '{}': {}", key, e.getMessage());
                    }
                }
            }
        }
    }

    /**
     * Migrates plain text passwords to encrypted format on first startup.
     * Automatically detects and encrypts any plain text passwords found.
     */
    private void migratePasswordsIfNeeded() {
        boolean foundPlainTextPassword = false;

        for (String key : properties.stringPropertyNames()) {
            if (passwordEncryptionService.isPasswordProperty(key)) {
                String value = properties.getProperty(key);
                // Plain text = not encrypted AND not empty
                if (!passwordEncryptionService.isEncrypted(value) && !value.isEmpty()) {
                    foundPlainTextPassword = true;
                    logger.info("Found plain text password property: {}", key);
                }
            }
        }

        if (foundPlainTextPassword) {
            logger.info("Migrating plain text passwords to encrypted format...");
            saveProperties(properties); // This encrypts passwords
            logger.info("Password migration completed successfully");
        }
    }
}
