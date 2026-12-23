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

package org.fxt.freexmltoolkit.service;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.domain.UpdateInfo;
import org.fxt.freexmltoolkit.service.telemetry.UpdateFunnel;
import org.fxt.freexmltoolkit.service.update.InstallSource;
import org.fxt.freexmltoolkit.service.update.InstallSourceDetector;
import org.fxt.freexmltoolkit.service.update.MacBundleUpdater;

/**
 * Implementation of AutoUpdateService that downloads and applies updates from GitHub Releases.
 *
 * <p>This service downloads app-image ZIP files from GitHub Releases, extracts them,
 * and applies the update in a platform-specific way: on Windows it launches the
 * bundled native update helper (run from %TEMP%) which replaces the files after the
 * application exits; on macOS it swaps the whole signed .app bundle; on Linux it copies
 * the new files over the install directory in-process and starts the new launcher.
 *
 * @since 1.0
 */
public class AutoUpdateServiceImpl implements AutoUpdateService {

    private static final Logger logger = LogManager.getLogger(AutoUpdateServiceImpl.class);

    /**
     * GitHub repository owner
     */
    private static final String GITHUB_OWNER = "karlkauc";

    /**
     * GitHub repository name
     */
    private static final String GITHUB_REPO = "FreeXmlToolkit";

    /**
     * Buffer size for file operations
     */
    private static final int BUFFER_SIZE = 8192;

    /**
     * Connection timeout in milliseconds
     */
    private static final int CONNECT_TIMEOUT = 30000;

    /**
     * Read timeout in milliseconds
     */
    private static final int READ_TIMEOUT = 300000; // 5 minutes for large downloads

    private final ExecutorService executorService;
    private final AtomicBoolean updateInProgress = new AtomicBoolean(false);
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private volatile HttpURLConnection currentConnection;

    /**
     * Holder class for lazy singleton initialization.
     */
    private static class InstanceHolder {
        private static final AutoUpdateService INSTANCE = new AutoUpdateServiceImpl();
    }

    /**
     * Returns the singleton instance of AutoUpdateServiceImpl.
     *
     * @return the singleton instance
     */
    public static AutoUpdateService getInstance() {
        return InstanceHolder.INSTANCE;
    }

    /**
     * Private constructor for singleton pattern.
     */
    private AutoUpdateServiceImpl() {
        this.executorService = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
            Thread t = new Thread(r, "AutoUpdateService-Thread");
            t.setDaemon(true);
            return t;
        }, "worker.autoupdateserviceimpl");
    }

    @Override
    public CompletableFuture<UpdateResult> downloadAndApplyUpdate(
            UpdateInfo updateInfo,
            Consumer<UpdateProgress> progressCallback) {

        if (!AdminPolicy.current().updatesAllowed()) {
            return CompletableFuture.completedFuture(UpdateResult.failure(
                    "Updates are managed by your administrator."));
        }
        InstallSource installSource = InstallSourceDetector.current();
        if (installSource.isManaged()) {
            // Never overwrite an installation a package manager owns
            return CompletableFuture.completedFuture(UpdateResult.failure(
                    "This installation is managed by " + installSource.displayName()
                            + ". Update it with: " + installSource.upgradeCommand()));
        }

        if (!updateInProgress.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(
                    UpdateResult.failure("An update is already in progress"));
        }

        cancelRequested.set(false);

        String fromVersion = updateInfo.currentVersion() != null && !updateInfo.currentVersion().isBlank()
                ? updateInfo.currentVersion() : org.fxt.freexmltoolkit.util.VersionUtil.getVersion();
        String toVersion = updateInfo.latestVersion();

        return CompletableFuture.supplyAsync(() -> {
            Path tempDir;
            Path zipFile;
            // update_download is reported exactly once: success, failure or cancel
            boolean downloadReported = false;
            long downloadStart = System.nanoTime();

            // Write debug log to user's home directory (always accessible)
            Path debugLog = Path.of(System.getProperty("user.home"), "fxt-update-debug.log");
            writeDebugLog(debugLog, "=== UPDATE PROCESS STARTED ===");
            writeDebugLog(debugLog, "Timestamp: " + java.time.LocalDateTime.now());
            writeDebugLog(debugLog, "Java temp dir: " + System.getProperty("java.io.tmpdir"));
            writeDebugLog(debugLog, "User home: " + System.getProperty("user.home"));
            writeDebugLog(debugLog, "Working dir: " + System.getProperty("user.dir"));
            writeDebugLog(debugLog, "Update info: " + updateInfo);

            try {
                // Stage 1: Preparing
                reportProgress(progressCallback, UpdateStage.PREPARING, 0, -1,
                        "Determining download URL...");

                String downloadUrl = getDownloadUrl(updateInfo);
                writeDebugLog(debugLog, "Download URL: " + downloadUrl);
                if (downloadUrl == null || downloadUrl.isEmpty()) {
                    downloadReported = true;
                    UpdateFunnel.downloaded(fromVersion, toVersion, 0, -1, "no_asset", false);
                    return UpdateResult.failure("Could not determine download URL for this platform");
                }

                // Without write access the update cannot be installed: say so before downloading it
                // (telemetry: a standard macOS user downloaded the update on every start, then got only
                // "Failed to launch updater script").
                Path writeTarget = installWriteTarget(isWindows(), isMacOS(), getApplicationDirectory());
                if (writeTarget != null && !isAppDirectoryWritable(writeTarget)) {
                    writeDebugLog(debugLog, "No write access to " + writeTarget + ": update not downloaded");
                    downloadReported = true;
                    UpdateFunnel.notWritable(fromVersion, toVersion);
                    return UpdateResult.failure(org.fxt.freexmltoolkit.i18n.I18n.t("AutoUpdate.not-writable",
                            writeTarget.toString()));
                }

                logger.info("Download URL: {}", downloadUrl);

                // Create temp directory for update
                tempDir = Files.createTempDirectory("fxt-update-");
                zipFile = tempDir.resolve("update.zip");
                writeDebugLog(debugLog, "Temp directory created: " + tempDir);
                writeDebugLog(debugLog, "Zip file path: " + zipFile);

                // Stage 2: Downloading
                reportProgress(progressCallback, UpdateStage.DOWNLOADING, 0, -1,
                        "Starting download...");
                writeDebugLog(debugLog, "Starting download...");

                if (cancelRequested.get()) {
                    writeDebugLog(debugLog, "CANCELLED: User cancelled before download");
                    downloadReported = true;
                    UpdateFunnel.downloaded(fromVersion, toVersion, 0, -1, (String) null, true);
                    return UpdateResult.failure("Update cancelled by user");
                }

                downloadStart = System.nanoTime();
                downloadFile(downloadUrl, zipFile, progressCallback);
                writeDebugLog(debugLog, "Download completed. File size: " + Files.size(zipFile) + " bytes");

                if (cancelRequested.get()) {
                    writeDebugLog(debugLog, "CANCELLED: User cancelled after download");
                    downloadReported = true;
                    UpdateFunnel.downloaded(fromVersion, toVersion, downloadStart, Files.size(zipFile),
                            (String) null, true);
                    return UpdateResult.failure("Update cancelled by user");
                }

                // Stage 2b: Integrity verification
                // SECURITY: verify the downloaded artifact against the SHA-256 digest that GitHub
                // publishes for the release asset (fetched over TLS from the Releases API). This
                // prevents a tampered/MITM'd download from being extracted and executed.
                reportProgress(progressCallback, UpdateStage.DOWNLOADING, Files.size(zipFile),
                        Files.size(zipFile), "Verifying download integrity...");
                try {
                    verifyDownloadIntegrity(zipFile, downloadUrl, updateInfo, debugLog);
                } catch (SecurityException se) {
                    downloadReported = true;
                    UpdateFunnel.downloaded(fromVersion, toVersion, downloadStart, Files.size(zipFile), se, false);
                    writeDebugLog(debugLog, "SECURITY: integrity verification FAILED: " + se.getMessage());
                    logger.error("Update integrity verification failed: {}", se.getMessage());
                    Files.deleteIfExists(zipFile);
                    reportProgress(progressCallback, UpdateStage.FAILED, 0, -1,
                            "Integrity check failed: " + se.getMessage());
                    return UpdateResult.failure("Integrity verification failed: " + se.getMessage());
                }

                downloadReported = true;
                UpdateFunnel.downloaded(fromVersion, toVersion, downloadStart, Files.size(zipFile),
                        (Throwable) null, false);

                // Stage 3: Extracting
                reportProgress(progressCallback, UpdateStage.EXTRACTING, 0, -1,
                        "Extracting update...");
                writeDebugLog(debugLog, "Starting extraction...");

                Path extractedDir = tempDir.resolve("extracted");
                Files.createDirectories(extractedDir);
                if (isMacOS()) {
                    // ditto keeps the bundle's symlinks and signature intact
                    macBundleUpdater(debugLog).extract(zipFile, extractedDir);
                } else {
                    extractZip(zipFile, extractedDir);
                }
                writeDebugLog(debugLog, "Extraction completed to: " + extractedDir);
                // The startup cache of the new version needs its JARs at the trained time (AotCacheStamps);
                // the copy into the installation (helper / ditto) keeps the time.
                int stamped = org.fxt.freexmltoolkit.app.AotCacheStamps.stampAll(extractedDir);
                writeDebugLog(debugLog, "Startup cache: set the time of " + stamped + " JAR files");

                // List extracted contents
                try (var stream = Files.walk(extractedDir, 2)) {
                    writeDebugLog(debugLog, "Extracted contents:");
                    stream.forEach(p -> writeDebugLog(debugLog, "  " + p));
                }

                // Delete the zip file after extraction to save space
                Files.deleteIfExists(zipFile);

                if (cancelRequested.get()) {
                    writeDebugLog(debugLog, "CANCELLED: User cancelled after extraction");
                    return UpdateResult.failure("Update cancelled by user");
                }

                // Stage 4: Launching updater
                reportProgress(progressCallback, UpdateStage.LAUNCHING_UPDATER, 0, -1,
                        "Preparing to install update...");
                writeDebugLog(debugLog, "=== LAUNCHING UPDATER ===");

                // Persisted before the swap: the next start reports whether it worked (update_installed).
                // On Linux the new version may start before this process exits.
                PropertiesService pendingStore = pendingUpdateStore();
                UpdateFunnel.markPending(pendingStore, fromVersion, toVersion, java.time.Clock.systemUTC());
                boolean updaterLaunched = launchUpdater(extractedDir, debugLog);
                writeDebugLog(debugLog, "Updater launch result: " + updaterLaunched);
                UpdateFunnel.applied(fromVersion, toVersion, updaterLaunched);

                if (!updaterLaunched) {
                    UpdateFunnel.clearPending(pendingStore);
                    writeDebugLog(debugLog, "ERROR: Failed to launch updater script");
                    String why = launchFailure;
                    launchFailure = null;
                    return UpdateResult.failure(why != null ? why : "Failed to launch updater script");
                }

                // Stage 5: Completed
                reportProgress(progressCallback, UpdateStage.COMPLETED, 0, -1,
                        "Update ready. Application will restart...");
                writeDebugLog(debugLog, "=== UPDATE PROCESS COMPLETED SUCCESSFULLY ===");
                writeDebugLog(debugLog, "Application should exit now and updater script should take over.");

                return UpdateResult.success(extractedDir);

            } catch (IOException e) {
                if (!downloadReported) {
                    UpdateFunnel.downloaded(fromVersion, toVersion, downloadStart, -1, e, cancelRequested.get());
                } else {
                    UpdateFunnel.applyFailed(fromVersion, toVersion, e); // extraction / staging after the download
                }
                logger.error("Update failed", e);
                writeDebugLog(debugLog, "ERROR (IOException): " + e.getMessage());
                writeDebugLog(debugLog, "Stack trace: " + java.util.Arrays.toString(e.getStackTrace()));
                // a refused proxy sign-in or an untrusted certificate is explained, not shown as Java's bare message
                String why = NetworkErrors.describe(e);
                reportProgress(progressCallback, UpdateStage.FAILED, 0, -1,
                        org.fxt.freexmltoolkit.i18n.I18n.t("AutoUpdate.download-failed", why));
                return UpdateResult.failure(org.fxt.freexmltoolkit.i18n.I18n.t("AutoUpdate.download-failed", why));
            } catch (Exception e) {
                if (!downloadReported) {
                    UpdateFunnel.downloaded(fromVersion, toVersion, downloadStart, -1, e, cancelRequested.get());
                } else {
                    UpdateFunnel.applyFailed(fromVersion, toVersion, e);
                }
                logger.error("Unexpected error during update", e);
                writeDebugLog(debugLog, "ERROR (Exception): " + e.getMessage());
                writeDebugLog(debugLog, "Stack trace: " + java.util.Arrays.toString(e.getStackTrace()));
                String why = NetworkErrors.describe(e);
                reportProgress(progressCallback, UpdateStage.FAILED, 0, -1,
                        org.fxt.freexmltoolkit.i18n.I18n.t("AutoUpdate.update-failed", why));
                return UpdateResult.failure(org.fxt.freexmltoolkit.i18n.I18n.t("AutoUpdate.update-failed", why));
            } finally {
                updateInProgress.set(false);
                currentConnection = null;
            }
        }, executorService).whenComplete(org.fxt.freexmltoolkit.service.telemetry.Telemetry.whenComplete("update.apply"));
    }

    /** @return the settings that hold the pending update for {@code update_installed}, or null */
    private static PropertiesService pendingUpdateStore() {
        try {
            return ServiceRegistry.get(PropertiesService.class);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Writes a debug message to the log file.
     */
    private void writeDebugLog(Path logFile, String message) {
        try {
            String line = java.time.LocalDateTime.now().toString() + " | " + message + System.lineSeparator();
            Files.writeString(logFile, line,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            logger.warn("Failed to write debug log: {}", e.getMessage());
        }
    }

    /**
     * Downloads a file from the given URL with progress reporting.
     * Uses the application's proxy settings via ConnectionService.
     */
    private void downloadFile(String urlString, Path destination,
                              Consumer<UpdateProgress> progressCallback) throws IOException {

        HttpURLConnection connection = null;
        try {
            URI uri = URI.create(urlString);

            // Proxy, proxy authentication and certificate settings come from the one HTTP service.
            // Never with "Trust all certificates": the update's integrity rests on TLS
            connection = ServiceRegistry.get(ConnectionService.class).openVerifiedConnection(uri);
            currentConnection = connection;

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT);
            connection.setReadTimeout(READ_TIMEOUT);
            connection.setRequestProperty("Accept", "application/octet-stream");
            connection.setRequestProperty("User-Agent", "FreeXmlToolkit-AutoUpdater");
            connection.setInstanceFollowRedirects(true);

            int responseCode = connection.getResponseCode();

            // Handle redirects manually for GitHub releases
            if (responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
                    responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
                    responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
                    responseCode == 307 || responseCode == 308) {

                String newUrl = connection.getHeaderField("Location");
                logger.debug("Following redirect to: {}", newUrl);
                connection.disconnect();
                downloadFile(newUrl, destination, progressCallback);
                return;
            }

            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw NetworkException.httpStatus(responseCode, uri, null);
            }

            long totalBytes = connection.getContentLengthLong();
            logger.info("Downloading {} bytes", totalBytes > 0 ? totalBytes : "unknown");

            try (InputStream inputStream = new BufferedInputStream(connection.getInputStream());
                 OutputStream outputStream = new BufferedOutputStream(Files.newOutputStream(destination))) {

                byte[] buffer = new byte[BUFFER_SIZE];
                long bytesDownloaded = 0;
                int bytesRead;
                long lastReportTime = System.currentTimeMillis();

                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    if (cancelRequested.get()) {
                        throw new IOException("Download cancelled by user");
                    }

                    outputStream.write(buffer, 0, bytesRead);
                    bytesDownloaded += bytesRead;

                    // Report progress every 100ms to avoid flooding the UI
                    long now = System.currentTimeMillis();
                    if (now - lastReportTime > 100) {
                        String message = formatDownloadProgress(bytesDownloaded, totalBytes);
                        reportProgress(progressCallback, UpdateStage.DOWNLOADING,
                                bytesDownloaded, totalBytes, message);
                        lastReportTime = now;
                    }
                }

                // Final progress report
                reportProgress(progressCallback, UpdateStage.DOWNLOADING,
                        bytesDownloaded, totalBytes,
                        formatDownloadProgress(bytesDownloaded, totalBytes));
            }

        } catch (IOException e) {
            // a refused proxy sign-in, an untrusted certificate, … in words (the cause stays for the details)
            throw NetworkException.wrap(e, URI.create(urlString));
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Formats download progress as a human-readable string.
     */
    private String formatDownloadProgress(long bytesDownloaded, long totalBytes) {
        String downloaded = formatBytes(bytesDownloaded);
        if (totalBytes > 0) {
            String total = formatBytes(totalBytes);
            int percentage = (int) ((bytesDownloaded * 100) / totalBytes);
            return String.format("Downloaded %s of %s (%d%%)", downloaded, total, percentage);
        } else {
            return String.format("Downloaded %s", downloaded);
        }
    }

    /**
     * Formats bytes as a human-readable string.
     */
    private String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        } else if (bytes < 1024 * 1024) {
            return String.format("%.1f KB", bytes / 1024.0);
        } else {
            return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
        }
    }

    /**
     * Extracts a ZIP file to the given directory.
     */
    private void extractZip(Path zipFile, Path targetDir) throws IOException {
        logger.info("Extracting {} to {}", zipFile, targetDir);
        // The modes stored in the ZIP: the name heuristic alone missed lib/runtime/lib/jspawnhelper
        Set<String> executables = Set.of();
        if (!isWindows()) {
            try {
                executables = org.fxt.freexmltoolkit.service.update.PosixUpdate.executableEntries(zipFile);
            } catch (IOException | RuntimeException e) {
                logger.warn("Could not read file modes from {}", zipFile, e);
            }
        }

        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(
                Files.newInputStream(zipFile)))) {

            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (cancelRequested.get()) {
                    throw new IOException("Extraction cancelled by user");
                }

                Path entryPath = targetDir.resolve(entry.getName()).normalize();

                // Security check: prevent zip slip vulnerability
                if (!entryPath.startsWith(targetDir)) {
                    throw new IOException("Invalid zip entry: " + entry.getName());
                }

                if (entry.isDirectory()) {
                    Files.createDirectories(entryPath);
                } else {
                    // Create parent directories if needed
                    Files.createDirectories(entryPath.getParent());

                    // Extract file
                    try (OutputStream out = Files.newOutputStream(entryPath)) {
                        byte[] buffer = new byte[BUFFER_SIZE];
                        int bytesRead;
                        while ((bytesRead = zis.read(buffer)) != -1) {
                            out.write(buffer, 0, bytesRead);
                        }
                    }

                    // Preserve executable permission on Unix
                    if (!isWindows() && (executables.contains(entry.getName()) || isExecutable(entry.getName()))) {
                        setExecutable(entryPath);
                    }
                }
                zis.closeEntry();
            }
        }

        logger.info("Extraction completed");
    }

    /**
     * Checks if a file should be marked as executable based on its name.
     */
    private boolean isExecutable(String fileName) {
        String lower = fileName.toLowerCase();
        return lower.endsWith(".sh") ||
                lower.contains("/bin/") ||
                fileName.equals("FreeXmlToolkit") ||
                fileName.contains("/FreeXmlToolkit");
    }

    /**
     * Sets executable permission on a file (Unix only).
     */
    private void setExecutable(Path path) {
        try {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(path);
            perms.add(PosixFilePermission.OWNER_EXECUTE);
            perms.add(PosixFilePermission.GROUP_EXECUTE);
            Files.setPosixFilePermissions(path, perms);
        } catch (UnsupportedOperationException | IOException e) {
            logger.debug("Could not set executable permission on {}: {}", path, e.getMessage());
        }
    }

    /**
     * Launches the platform-specific update helper.
     *
     * @param extractedDir Directory containing the extracted update
     * @param debugLog Path to debug log file
     * @return true if the helper was launched successfully
     */
    private boolean launchUpdater(Path extractedDir, Path debugLog) {
        if (isWindows()) {
            return launchUpdaterWindowsRust(extractedDir, debugLog);
        } else if (isMacOS()) {
            return launchUpdaterMac(extractedDir, debugLog);
        } else {
            return launchUpdaterPosix(extractedDir, debugLog);
        }
    }

    /**
     * macOS updater path: swaps the whole signed {@code .app} bundle (see {@link MacBundleUpdater});
     * copying files into the bundle would break its code signature.
     */
    private boolean launchUpdaterMac(Path extractedDir, Path debugLog) {
        try {
            macBundleUpdater(debugLog).install(extractedDir, getApplicationDirectory());
            return true;
        } catch (IOException e) {
            launchFailure = e.getMessage(); // user-facing (MacBundleUpdater writes its messages for the user)
            writeDebugLog(debugLog, "ERROR in launchUpdaterMac: " + e.getMessage());
            logger.error("macOS updater failed", e);
            return false;
        }
    }

    private MacBundleUpdater macBundleUpdater(Path debugLog) {
        return new MacBundleUpdater(MacBundleUpdater.systemRunner(), MacBundleUpdater.systemLauncher(),
                msg -> writeDebugLog(debugLog, msg));
    }

    /**
     * New Windows updater path (since v1.9.0): copies the installed Rust helper
     * to %TEMP% and launches it from there with a TOML config file.
     *
     * @param extractedDir directory containing the extracted update payload
     * @param debugLog debug log file path
     * @return true if the helper was launched successfully
     */
    private boolean launchUpdaterWindowsRust(Path extractedDir, Path debugLog) {
        try {
            Path appDir = getApplicationDirectory();
            Path launcher = getApplicationLauncher();

            // 1. Find the helper. Prefer the freshly downloaded payload copy so
            // helper fixes take effect one release earlier; the payload is
            // SHA-256-verified at download time and is fully installed and
            // relaunched anyway, so this does not extend the trust surface.
            Path installedHelper = appDir.resolve("fxt-update-helper.exe");
            Path extractedHelper = extractedDir.resolve("FreeXmlToolkit").resolve("fxt-update-helper.exe");
            Path sourceHelper;
            if (Files.exists(extractedHelper)) {
                sourceHelper = extractedHelper;
                writeDebugLog(debugLog, "Helper source (extracted, preferred): " + sourceHelper);
            } else if (Files.exists(installedHelper)) {
                sourceHelper = installedHelper;
                writeDebugLog(debugLog, "Helper source (installed fallback): " + sourceHelper);
            } else {
                writeDebugLog(debugLog, "ERROR: No helper found in install or extracted location");
                return false;
            }

            // 2. Copy helper to %TEMP% so its install-dir copy is free for overwrite
            Path tempHelper = Files.createTempFile("fxt-helper-", ".exe");
            Files.copy(sourceHelper, tempHelper, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            writeDebugLog(debugLog, "Helper copied to temp: " + tempHelper);

            // 3. Write TOML config
            Path configFile = extractedDir.resolve("helper-config.toml");
            Path helperLog = org.fxt.freexmltoolkit.service.update.HelperResult.defaultLog();
            writeRustHelperConfig(configFile, extractedDir, appDir, launcher, helperLog);
            writeDebugLog(debugLog, "Helper config written: " + configFile);

            // 4. Launch (UAC if needed)
            boolean writable = isAppDirectoryWritable(appDir);
            writeDebugLog(debugLog, "App directory writable without elevation: " + writable);

            Process process;
            if (writable) {
                ProcessBuilder pb = new ProcessBuilder(tempHelper.toString(), configFile.toString());
                pb.redirectErrorStream(true);
                writeDebugLog(debugLog, "Launching Rust helper directly (no elevation)");
                try {
                    process = pb.start();
                } catch (IOException directLaunchFailure) {
                    if (!isElevationRequired(directLaunchFailure)) {
                        throw directLaunchFailure;
                    }
                    // Windows refused the unelevated launch (UAC installer detection /
                    // corporate policy) even though the app dir is writable.
                    writeDebugLog(debugLog, "Direct launch failed with ERROR_ELEVATION_REQUIRED (error=740): "
                        + directLaunchFailure.getMessage());
                    writeDebugLog(debugLog, "FALLBACK: retrying via PowerShell Start-Process -Verb RunAs");
                    logger.warn("Direct helper launch requires elevation (error 740); retrying elevated",
                        directLaunchFailure);
                    process = launchHelperElevated(tempHelper, configFile, debugLog);
                }
            } else {
                process = launchHelperElevated(tempHelper, configFile, debugLog);
            }
            writeDebugLog(debugLog, "Helper process started with PID: " + process.pid());
            return true;

        } catch (IOException e) {
            writeDebugLog(debugLog, "ERROR (IOException) in launchUpdaterWindowsRust: " + e.getMessage());
            logger.error("Failed to launch Rust update helper", e);
            return false;
        }
    }

    /**
     * Launches the temp-copied helper elevated via PowerShell {@code Start-Process -Verb RunAs}.
     * Used when the app directory is not writable, and as fallback when a direct launch
     * fails with ERROR_ELEVATION_REQUIRED (740).
     */
    private Process launchHelperElevated(Path tempHelper, Path configFile, Path debugLog) throws IOException {
        List<String> command = buildElevatedLaunchCommand(tempHelper, configFile);
        ProcessBuilder pb = org.fxt.freexmltoolkit.util.SystemTools.process(command);
        pb.redirectErrorStream(true);
        writeDebugLog(debugLog, "Launching Rust helper via PowerShell elevation: " + command.getLast());
        return pb.start();
    }

    /**
     * Builds the PowerShell command line that launches the helper elevated.
     *
     * <p>SECURITY/ROBUSTNESS: the PowerShell command is built with properly escaped
     * single-quoted literals. PowerShell single-quoted strings are literal (backticks
     * and $ are NOT interpreted), so the only required escaping is doubling embedded
     * single quotes. Without this, a path containing an apostrophe (e.g. a Windows
     * user "O'Brien") would break out of the quoting.
     */
    static List<String> buildElevatedLaunchCommand(Path tempHelper, Path configFile) {
        String psFilePath = escapePowerShellSingleQuoted(tempHelper.toString());
        String psArgument = escapePowerShellSingleQuoted(configFile.toString());
        String command = "Start-Process -FilePath '" + psFilePath +
            "' -ArgumentList '" + psArgument + "' -Verb RunAs";
        return List.of("powershell.exe", "-NoProfile", "-Command", command);
    }

    private static final Pattern ELEVATION_REQUIRED_PATTERN = Pattern.compile("\\berror=740\\b");

    /**
     * Detects Windows ERROR_ELEVATION_REQUIRED (740) from a ProcessBuilder launch failure.
     *
     * <p>Matches only the locale-independent {@code error=740} token emitted by
     * {@code java.lang.ProcessImpl} ("CreateProcess error=740, &lt;localized text&gt;");
     * the trailing message is localized and must not be relied upon. Walks the cause
     * chain (bounded) because ProcessBuilder wraps the original IOException.
     */
    static boolean isElevationRequired(IOException e) {
        Throwable t = e;
        for (int depth = 0; t != null && depth < 10; depth++) {
            String message = t.getMessage();
            if (message != null && ELEVATION_REQUIRED_PATTERN.matcher(message).find()) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }

    /**
     * Writes a TOML config file consumable by the Rust helper.
     * See spec section 4.4 for schema.
     */
    private void writeRustHelperConfig(Path configFile, Path extractedDir, Path appDir,
                                        Path launcher, Path helperLog) throws IOException {
        long parentPid = ProcessHandle.current().pid();
        long parentCreationTime = currentProcessFiletime();
        String oldVersion = currentVersionString();
        String newVersion = "unknown"; // populated below if available

        StringBuilder sb = new StringBuilder();
        sb.append("schema_version = 1\n");
        sb.append("parent_pid = ").append(parentPid).append("\n");
        sb.append("parent_creation_time = ").append(parentCreationTime).append("\n");
        sb.append("extracted_dir = '").append(extractedDir.toAbsolutePath()).append("'\n");
        sb.append("install_dir = '").append(appDir.toAbsolutePath()).append("'\n");
        sb.append("launcher_path = '").append(launcher.toAbsolutePath()).append("'\n");
        sb.append("log_path = '").append(helperLog.toAbsolutePath()).append("'\n");
        sb.append("old_version = \"").append(oldVersion).append("\"\n");
        sb.append("new_version = \"").append(newVersion).append("\"\n");

        Files.writeString(configFile, sb.toString());
    }

    /**
     * Returns the current process's creation time as a Win32 FILETIME (100-ns
     * intervals since 1601-01-01 UTC). On non-Windows, returns 0.
     */
    private long currentProcessFiletime() {
        java.time.Instant start = ProcessHandle.current().info().startInstant().orElse(null);
        if (start == null) {
            return 0L;
        }
        // Convert UNIX epoch instant to Win32 FILETIME:
        // FILETIME epoch = 1601-01-01, in 100-ns ticks.
        // Difference between 1601 and 1970 = 11644473600 seconds.
        long unixSeconds = start.getEpochSecond();
        long unixNanos = start.getNano();
        long ticksSince1601 = (unixSeconds + 11644473600L) * 10_000_000L
            + unixNanos / 100;
        return ticksSince1601;
    }

    private String currentVersionString() {
        try {
            Package pkg = AutoUpdateServiceImpl.class.getPackage();
            String v = pkg != null ? pkg.getImplementationVersion() : null;
            return v != null ? v : "unknown";
        } catch (Exception e) {
            return "unknown";
        }
    }

    /**
     * Linux updater path: copies extracted update directly over the install
     * directory and starts the new launcher. Works because POSIX inode-replace
     * allows overwriting files of running processes.
     */
    private boolean launchUpdaterPosix(Path extractedDir, Path debugLog) {
        try {
            Path appDir = getApplicationDirectory();
            Path launcher = getApplicationLauncher();

            // Locate the source dir (top-level "FreeXmlToolkit" inside extract).
            Path source = extractedDir.resolve("FreeXmlToolkit");
            if (!Files.exists(source)) {
                writeDebugLog(debugLog, "ERROR: extracted source not found: " + source);
                return false;
            }

            // The restart is started now and released after the copy: once the runtime on disk is the new one,
            // this JVM can no longer start processes (its jspawnhelper refuses another Java build).
            Path marker = extractedDir.resolve(".relaunch");
            // This instance is still running: tell the new one to wait for it instead of
            // forwarding to it as a single-instance secondary (and exiting).
            ProcessBuilder relaunch = new ProcessBuilder(
                    org.fxt.freexmltoolkit.service.update.PosixUpdate.relaunchCommand(marker, launcher))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
            relaunch.environment().put(org.fxt.freexmltoolkit.app.SingleInstance.RELAUNCH_ENV, "1");
            relaunch.start();
            writeDebugLog(debugLog, "Relaunch helper waiting for " + marker);

            writeDebugLog(debugLog, "POSIX in-process copy: " + source + " -> " + appDir);
            try {
                copyTreeReplaceExisting(source, appDir);
            } catch (IOException | RuntimeException e) {
                org.fxt.freexmltoolkit.service.update.PosixUpdate.signal(marker, "abort");
                throw e;
            }

            writeDebugLog(debugLog, "Launching new app: " + launcher);
            org.fxt.freexmltoolkit.service.update.PosixUpdate.signal(marker, "go");
            return true;

        } catch (IOException e) {
            writeDebugLog(debugLog, "ERROR in launchUpdaterPosix: " + e.getMessage());
            logger.error("POSIX updater failed", e);
            return false;
        }
    }

    private void copyTreeReplaceExisting(Path source, Path target) throws IOException {
        try (var stream = Files.walk(source)) {
            stream.forEach(path -> {
                try {
                    Path rel = source.relativize(path);
                    Path dest = target.resolve(rel);
                    if (Files.isDirectory(path)) {
                        Files.createDirectories(dest);
                    } else {
                        Files.createDirectories(dest.getParent());
                        Files.copy(path, dest,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
                    }
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
        } catch (RuntimeException e) {
            if (e.getCause() instanceof IOException ioCause) {
                throw ioCause; // NOPMD - intentionally unwrap and rethrow the original IOException (keeps its own trace)
            }
            throw e;
        }
    }

    /** Why the last platform updater could not be launched (shown to the user), or null. */
    private volatile String launchFailure;

    /**
     * Where installing an update writes, checked before the download: the folder holding the {@code .app} bundle on
     * macOS (the bundle is swapped), the application directory on Linux. {@code null} on Windows (the helper asks
     * for elevation) or when the directory is unknown.
     */
    static Path installWriteTarget(boolean windows, boolean mac, Path appDir) {
        if (windows || appDir == null) {
            return null;
        }
        return mac ? appDir.toAbsolutePath().getParent() : appDir;
    }

    /**
     * Checks whether the application directory is writable by the current user.
     *
     * <p>Uses a probe-file approach instead of {@link Files#isWritable(Path)} because
     * the latter is unreliable on Windows with UAC virtualisation enabled.
     *
     * @param appDir the application installation directory
     * @return true if the directory is writable without elevation
     */
    boolean isAppDirectoryWritable(Path appDir) {
        try {
            Path probe = appDir.resolve(".fxt-write-probe-" + ProcessHandle.current().pid());
            Files.createFile(probe);
            Files.deleteIfExists(probe);
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    /**
     * Gets the application installation directory.
     */
    private Path getApplicationDirectory() {
        return ApplicationLauncherLocator.getApplicationDirectory();
    }

    /**
     * Gets the path to the application launcher.
     */
    private Path getApplicationLauncher() {
        return ApplicationLauncherLocator.getApplicationLauncher();
    }

    @Override
    public void cancelUpdate() {
        logger.info("Update cancellation requested");
        cancelRequested.set(true);

        // Try to abort the current connection
        HttpURLConnection conn = currentConnection;
        if (conn != null) {
            try {
                conn.disconnect();
            } catch (Exception e) {
                logger.debug("Error disconnecting during cancel", e);
            }
        }
    }

    @Override
    public boolean isUpdateInProgress() {
        return updateInProgress.get();
    }

    @Override
    public String getPlatformIdentifier() {
        return platformIdentifier();
    }

    /** @return the platform part of the app-image asset name ({@code windows-x64}, {@code macos-arm64}, …) */
    public static String platformIdentifier() {
        String os = System.getProperty("os.name").toLowerCase();
        String arch = System.getProperty("os.arch");

        if (os.contains("win")) {
            return "windows-x64"; // Only x64 supported on Windows
        } else if (os.contains("mac")) {
            // Check for ARM64 (Apple Silicon)
            if (arch.equals("aarch64") || arch.contains("arm64")) {
                return "macos-arm64";
            }
            return "macos-x64";
        } else {
            return "linux-x64"; // Only x64 supported on Linux
        }
    }

    @Override
    public String getDownloadUrl(UpdateInfo updateInfo) {
        String platform = getPlatformIdentifier();
        String version = updateInfo.latestVersion();

        // Normalize version (remove 'v' prefix if present)
        if (version != null && version.startsWith("v")) {
            version = version.substring(1);
        }

        // Build the download URL for the app-image ZIP
        // Format: https://github.com/karlkauc/FreeXmlToolkit/releases/download/v{VERSION}/FreeXmlToolkit-{PLATFORM}-app-image-{VERSION}.zip
        return String.format("https://github.com/%s/%s/releases/download/v%s/%s",
                GITHUB_OWNER, GITHUB_REPO, version, appImageAssetName(platform, version));
    }

    /**
     * @param platform {@link #platformIdentifier()}
     * @param version the release version without {@code v}
     * @return the release asset an update downloads
     */
    public static String appImageAssetName(String platform, String version) {
        return "FreeXmlToolkit-" + platform + "-app-image-" + version + ".zip";
    }

    /**
     * Verifies the integrity of a downloaded release artifact against the SHA-256 digest that
     * GitHub publishes for the asset.
     *
     * <p>The expected digest is read from the GitHub Releases API (over TLS) for the release tag
     * matching the update version, and compared against the locally computed SHA-256 of the
     * downloaded file. A mismatch throws {@link SecurityException}, aborting the update.
     *
     * <p>GitHub only began populating the per-asset {@code digest} field in 2025, so it may be
     * absent for older releases. When no trustworthy digest is available the behaviour is governed
     * by the {@code update.requireChecksum} property (default {@code false}): when disabled, the
     * update proceeds with a prominent warning (preserving compatibility with pre-digest releases);
     * when enabled, the update is aborted.
     *
     * @param zipFile     the downloaded artifact
     * @param downloadUrl the URL the artifact was downloaded from (its last path segment is the asset name)
     * @param updateInfo  the update info (provides the release version/tag)
     * @param debugLog    the debug log file
     * @throws SecurityException if the digest does not match, or no digest is available and strict mode is on
     * @throws IOException       if the file cannot be read
     */
    private void verifyDownloadIntegrity(Path zipFile, String downloadUrl, UpdateInfo updateInfo,
                                         Path debugLog) throws IOException {
        String assetName = downloadUrl.substring(downloadUrl.lastIndexOf('/') + 1);
        String expectedSha256 = fetchExpectedSha256(updateInfo, assetName, debugLog);

        if (expectedSha256 == null || expectedSha256.isBlank()) {
            boolean strict = isChecksumRequired();
            String msg = "No published SHA-256 digest available for asset '" + assetName + "'";
            if (strict) {
                throw new SecurityException(msg + " and update.requireChecksum is enabled");
            }
            logger.warn("SECURITY: {} - proceeding without integrity verification "
                    + "(set update.requireChecksum=true to enforce)", msg);
            writeDebugLog(debugLog, "WARNING: " + msg + " - integrity NOT verified");
            return;
        }

        String actualSha256 = computeSha256(zipFile);
        writeDebugLog(debugLog, "Expected SHA-256: " + expectedSha256);
        writeDebugLog(debugLog, "Actual   SHA-256: " + actualSha256);

        if (!expectedSha256.equalsIgnoreCase(actualSha256)) {
            throw new SecurityException("SHA-256 mismatch for " + assetName
                    + " (expected " + expectedSha256 + ", got " + actualSha256 + ")");
        }
        logger.info("Update integrity verified: SHA-256 matches published digest for {}", assetName);
        writeDebugLog(debugLog, "Integrity verification PASSED for " + assetName);
    }

    /**
     * Fetches the expected SHA-256 digest for the named release asset from the GitHub Releases API.
     *
     * @param updateInfo the update info providing the release version/tag
     * @param assetName  the asset file name to look up
     * @param debugLog   the debug log file
     * @return the lower-case hex SHA-256 digest, or {@code null} if unavailable
     */
    private String fetchExpectedSha256(UpdateInfo updateInfo, String assetName, Path debugLog) {
        try {
            String version = updateInfo.latestVersion();
            if (version != null && version.startsWith("v")) {
                version = version.substring(1);
            }
            String apiUrl = String.format(
                    "https://api.github.com/repos/%s/%s/releases/tags/v%s",
                    GITHUB_OWNER, GITHUB_REPO, version);

            ConnectionService connectionService = ServiceRegistry.get(ConnectionService.class);
            var result = connectionService.executeVerifiedHttpRequest(URI.create(apiUrl));
            if (result == null || result.httpStatus() == null || result.httpStatus() != 200
                    || result.resultBody() == null || result.resultBody().isBlank()) {
                writeDebugLog(debugLog, "Could not fetch release metadata for digest lookup (status: "
                        + (result != null ? result.httpStatus() : "null") + "), trying SHA256SUMS.txt");
                // GitHub's anonymous API limit (60/h per IP) is quickly used up behind a shared
                // corporate address. Every release carries SHA256SUMS.txt (built from the same
                // GitHub digests); it is served like the update ZIP itself, without that limit.
                return digestFromSumsFile(connectionService, version, assetName, debugLog);
            }

            com.google.gson.JsonObject release =
                    com.google.gson.JsonParser.parseString(result.resultBody()).getAsJsonObject();
            if (!release.has("assets") || !release.get("assets").isJsonArray()) {
                return null;
            }
            for (var element : release.getAsJsonArray("assets")) {
                com.google.gson.JsonObject asset = element.getAsJsonObject();
                String name = asset.has("name") && !asset.get("name").isJsonNull()
                        ? asset.get("name").getAsString() : null;
                if (!assetName.equals(name)) {
                    continue;
                }
                if (asset.has("digest") && !asset.get("digest").isJsonNull()) {
                    String digest = asset.get("digest").getAsString();
                    // GitHub formats the digest as "sha256:<hex>"
                    if (digest.toLowerCase().startsWith("sha256:")) {
                        return digest.substring("sha256:".length()).trim().toLowerCase();
                    }
                    writeDebugLog(debugLog, "Asset digest present but not SHA-256: " + digest);
                }
                return null; // matched asset but no usable digest
            }
            writeDebugLog(debugLog, "Asset '" + assetName + "' not found in release metadata");
            return null;
        } catch (Exception e) {
            logger.warn("Failed to fetch expected SHA-256 digest: {}", e.getMessage());
            writeDebugLog(debugLog, "ERROR fetching digest: " + e.getMessage());
            return null;
        }
    }

    /**
     * Reads the expected digest from the release's {@code SHA256SUMS.txt} asset.
     *
     * @return the lower-case hex SHA-256 digest, or {@code null} if unavailable
     */
    private String digestFromSumsFile(ConnectionService connectionService, String version, String assetName,
                                      Path debugLog) {
        String sumsUrl = String.format("https://github.com/%s/%s/releases/download/v%s/%s",
                GITHUB_OWNER, GITHUB_REPO, version, SHA256SUMS_ASSET);
        var result = connectionService.executeVerifiedHttpRequest(URI.create(sumsUrl));
        if (result == null || result.httpStatus() == null || result.httpStatus() != 200) {
            writeDebugLog(debugLog, "Could not fetch " + SHA256SUMS_ASSET + " (status: "
                    + (result != null ? result.httpStatus() : "null") + ")");
            return null;
        }
        String digest = digestFromSums(result.resultBody(), assetName);
        if (digest == null) {
            writeDebugLog(debugLog, "Asset '" + assetName + "' not listed in " + SHA256SUMS_ASSET);
        } else {
            writeDebugLog(debugLog, "Digest taken from " + SHA256SUMS_ASSET);
        }
        return digest;
    }

    /** Name of the checksum asset every release carries (build-packages-on-new-release.yml). */
    static final String SHA256SUMS_ASSET = "SHA256SUMS.txt";

    private static final java.util.regex.Pattern SHA256_HEX = java.util.regex.Pattern.compile("[0-9a-fA-F]{64}");

    /**
     * Finds an asset's digest in {@code sha256sum} output ({@code <hex>  <name>}, or
     * {@code <hex> *<name>} in binary mode).
     *
     * @return the lower-case hex digest, or {@code null} when the asset is not listed
     */
    static String digestFromSums(String sums, String assetName) {
        if (sums == null || assetName == null) {
            return null;
        }
        for (String line : sums.split("\\R")) {
            String[] parts = line.trim().split("\\s+", 2);
            if (parts.length != 2 || !SHA256_HEX.matcher(parts[0]).matches()) {
                continue;
            }
            String name = parts[1].startsWith("*") ? parts[1].substring(1) : parts[1];
            if (name.equals(assetName)) {
                return parts[0].toLowerCase();
            }
        }
        return null;
    }

    /**
     * Computes the SHA-256 digest of a file as a lower-case hex string.
     *
     * @param file the file to hash
     * @return the lower-case hex SHA-256 digest
     * @throws IOException if the file cannot be read or SHA-256 is unavailable
     */
    private String computeSha256(Path file) throws IOException {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            byte[] hash = digest.digest();
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 algorithm not available", e);
        }
    }

    /**
     * Returns whether a published checksum is mandatory for updates to proceed.
     * Controlled by the {@code update.requireChecksum} property (default {@code false}).
     *
     * @return true if updates must be aborted when no published digest is available
     */
    private boolean isChecksumRequired() {
        try {
            PropertiesService propertiesService = ServiceRegistry.get(PropertiesService.class);
            return Boolean.parseBoolean(
                    propertiesService.loadProperties().getProperty("update.requireChecksum", "false"));
        } catch (Exception e) {
            logger.debug("Could not read update.requireChecksum, defaulting to false: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Escapes a value for safe inclusion inside a PowerShell single-quoted string literal.
     *
     * <p>PowerShell single-quoted strings are literal: backticks, {@code $} and other metacharacters
     * are not interpreted. The only character requiring escaping is the single quote itself, which
     * is escaped by doubling it.
     *
     * @param value the raw value (e.g. a file path)
     * @return the value safe to embed between single quotes in a PowerShell command
     */
    static String escapePowerShellSingleQuoted(String value) {
        return value == null ? "" : value.replace("'", "''");
    }

    /**
     * Reports progress to the callback.
     */
    private void reportProgress(Consumer<UpdateProgress> callback, UpdateStage stage,
                                long bytesDownloaded, long totalBytes, String message) {
        if (callback != null) {
            try {
                callback.accept(new UpdateProgress(stage, bytesDownloaded, totalBytes, message));
            } catch (Exception e) {
                logger.warn("Error in progress callback", e);
            }
        }
    }

    /**
     * Checks if the current platform is Windows.
     */
    private boolean isWindows() {
        return ApplicationLauncherLocator.isWindows();
    }

    private boolean isMacOS() {
        return ApplicationLauncherLocator.isMacOS();
    }

    @Override
    public void shutdown() {
        logger.info("Shutting down AutoUpdateService...");
        cancelUpdate();

        executorService.shutdownNow();
        try {
            if (!executorService.awaitTermination(5, TimeUnit.SECONDS)) {
                logger.warn("AutoUpdateService ExecutorService did not terminate within 5 seconds");
            }
        } catch (InterruptedException e) {
            logger.error("Interrupted while waiting for AutoUpdateService shutdown", e);
            Thread.currentThread().interrupt();
        }
        logger.info("AutoUpdateService shutdown completed");
    }
}
