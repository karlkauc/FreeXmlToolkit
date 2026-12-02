package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.concurrent.CompletableFuture;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.domain.UpdateInfo;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.UpdateCheckService;
import org.fxt.freexmltoolkit.service.telemetry.UsageEvents;

/**
 * UI-free application-update helper for the shell, reusing
 * {@link UpdateCheckService}. The check itself is asynchronous and network-bound;
 * {@link #describe(UpdateInfo)} turns its result into a user-facing message.
 */
public final class UpdateActionRunner {

    private UpdateActionRunner() {
    }

    /** Starts an asynchronous check for application updates. */
    public static CompletableFuture<UpdateInfo> check() {
        return ServiceRegistry.get(UpdateCheckService.class).checkForUpdates();
    }

    /**
     * Classifies a finished check for usage statistics.
     *
     * @return {@code UsageEvents.UPDATE_ERROR} for a failed check (exception, no result, or no
     *         latest version), {@code UPDATE_SKIPPED} when the newer version is the one the user
     *         chose to skip, else {@code UPDATE_AVAILABLE} / {@code UPDATE_UP_TO_DATE}
     */
    public static String usageResult(UpdateInfo info, Throwable error) {
        return usageResult(info, error, skippedVersion());
    }

    /**
     * Classifies a finished check for usage statistics against a known skipped version.
     *
     * <p>The service reports a skipped version as "no update available"; counted as
     * {@code up_to_date} it would hide everyone who never receives a release (telemetry:
     * a crash fixed in 3.7.0 kept recurring on a 3.6.0 that had skipped it).
     *
     * @param skippedVersion the version the user chose to skip (nullable)
     */
    static String usageResult(UpdateInfo info, Throwable error, String skippedVersion) {
        if (error != null || info == null || info.latestVersion() == null) {
            return UsageEvents.UPDATE_ERROR;
        }
        if (info.updateAvailable()) {
            return UsageEvents.UPDATE_AVAILABLE;
        }
        boolean skipped = skippedVersion != null && skippedVersion.equals(info.latestVersion())
                && !skippedVersion.equals(info.currentVersion());
        return skipped ? UsageEvents.UPDATE_SKIPPED : UsageEvents.UPDATE_UP_TO_DATE;
    }

    /** @return the version the user chose to skip, or null when unknown (no service, e.g. in tests) */
    private static String skippedVersion() {
        try {
            UpdateCheckService service = ServiceRegistry.get(UpdateCheckService.class);
            return service != null ? service.getSkippedVersion() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Why a check failed, for usage statistics: the service's fixed reason, {@code exception}
     * for a failed future, {@code no_version} for a result without a version.
     *
     * @return the reason, or null when the check did not fail
     */
    public static String failureReason(UpdateInfo info, Throwable error) {
        if (error != null) {
            return "exception";
        }
        if (info == null) {
            return "no_result";
        }
        if (info.failureReason() != null) {
            return info.failureReason();
        }
        return info.latestVersion() == null ? "no_version" : null;
    }

    /** @return a human-readable message describing the update status. */
    public static String describe(UpdateInfo info) {
        if (info == null) {
            return I18n.t("UpdateActionRunner.check-failed");
        }
        if (org.fxt.freexmltoolkit.service.UpdateCheckServiceImpl.FAILURE_DISABLED_BY_POLICY
                .equals(info.failureReason())) {
            return I18n.t("UpdateActionRunner.managed");
        }
        if (info.updateAvailable()) {
            return I18n.t("UpdateActionRunner.available", info.latestVersion(), info.currentVersion());
        }
        if (info.checkFailed()) {
            // a failed check is no "up to date": say why it failed
            return info.failureMessage() != null ? info.failureMessage() : I18n.t("UpdateActionRunner.check-failed");
        }
        return I18n.t("UpdateActionRunner.up-to-date", info.currentVersion());
    }
}
