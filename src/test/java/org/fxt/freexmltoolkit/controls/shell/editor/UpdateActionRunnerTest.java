package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import org.fxt.freexmltoolkit.domain.UpdateInfo;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link UpdateActionRunner#describe} (no UI / no network): turns an
 * {@link UpdateInfo} into a user-facing message.
 */
class UpdateActionRunnerTest {

    @Test
    void describesAnAvailableUpdate() {
        UpdateInfo info = new UpdateInfo("1.2.0", "1.3.0", "Release 1.3.0", "notes",
                "https://example/dl", "2026-05-31", true);
        String msg = UpdateActionRunner.describe(info);
        assertTrue(msg.toLowerCase().contains("available"), msg);
        assertTrue(msg.contains("1.3.0"), msg);
    }

    @Test
    void describesUpToDate() {
        UpdateInfo info = UpdateInfo.noUpdateAvailable("1.3.0");
        String msg = UpdateActionRunner.describe(info);
        assertTrue(msg.toLowerCase().contains("up to date") || msg.toLowerCase().contains("latest"), msg);
        assertTrue(msg.contains("1.3.0"), msg);
    }

    @Test
    void aFailedCheckIsNotReportedAsUpToDate() {
        UpdateInfo failed = UpdateInfo.errorDuringCheck("1.3.0", "network",
                "the proxy refused the sign-in (NTLM / Kerberos).");
        assertTrue(failed.checkFailed());
        String msg = UpdateActionRunner.describe(failed);
        assertTrue(msg.contains("refused the sign-in"), msg);
        assertTrue(!msg.toLowerCase().contains("up to date"), msg);

        String withoutReason = UpdateActionRunner.describe(UpdateInfo.errorDuringCheck("1.3.0", "parse"));
        assertTrue(withoutReason.toLowerCase().contains("failed"), withoutReason);
        assertTrue(!UpdateInfo.noUpdateAvailable("1.3.0").checkFailed());
    }

    @Test
    void classifiesUsageResult() {
        UpdateInfo available = new UpdateInfo("1.2.0", "1.3.0", "Release 1.3.0", "notes",
                "https://example/dl", "2026-05-31", true);
        assertEquals("update_available", UpdateActionRunner.usageResult(available, null));
        assertEquals("up_to_date", UpdateActionRunner.usageResult(UpdateInfo.noUpdateAvailable("1.3.0"), null));
        assertEquals("error", UpdateActionRunner.usageResult(UpdateInfo.errorDuringCheck("1.3.0"), null));
        assertEquals("error", UpdateActionRunner.usageResult(null, null));
        assertEquals("error", UpdateActionRunner.usageResult(available, new RuntimeException("offline")));
    }

    @Test
    void aSkippedVersionIsNotReportedAsUpToDate() {
        // the service turns a skipped release into "no update available"
        UpdateInfo skipped = new UpdateInfo("3.6.0", "3.7.0", "Release 3.7.0", "notes",
                "https://example/dl", "2026-12-01", false);
        assertEquals("skipped", UpdateActionRunner.usageResult(skipped, null, "3.7.0"));
        // a skipped version that is not the latest any more, or nothing skipped
        assertEquals("up_to_date", UpdateActionRunner.usageResult(skipped, null, "3.6.5"));
        assertEquals("up_to_date", UpdateActionRunner.usageResult(skipped, null, null));
        // installed the skipped version anyway: up to date
        assertEquals("up_to_date",
                UpdateActionRunner.usageResult(UpdateInfo.noUpdateAvailable("3.7.0"), null, "3.7.0"));
        // an offered update and a failed check stay what they are
        UpdateInfo available = new UpdateInfo("3.6.0", "3.8.0", "Release 3.8.0", "notes",
                "https://example/dl", "2026-12-10", true);
        assertEquals("update_available", UpdateActionRunner.usageResult(available, null, "3.7.0"));
        assertEquals("error", UpdateActionRunner.usageResult(skipped, new RuntimeException("offline"), "3.7.0"));
    }

    @Test
    void namesWhyACheckFailed() {
        UpdateInfo available = new UpdateInfo("1.2.0", "1.3.0", "Release 1.3.0", "notes",
                "https://example/dl", "2026-05-31", true);
        assertEquals(null, UpdateActionRunner.failureReason(available, null));
        assertEquals("http_403", UpdateActionRunner.failureReason(UpdateInfo.errorDuringCheck("1.3.0", "http_403"), null));
        assertEquals("no_version", UpdateActionRunner.failureReason(UpdateInfo.errorDuringCheck("1.3.0"), null));
        assertEquals("no_result", UpdateActionRunner.failureReason(null, null));
        assertEquals("exception", UpdateActionRunner.failureReason(available, new RuntimeException("offline")));
    }
}
