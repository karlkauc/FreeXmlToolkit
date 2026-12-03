package org.fxt.freexmltoolkit.service.finance.mic;

import java.time.Duration;

import org.fxt.freexmltoolkit.service.AdminPolicy;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.PropertiesServiceImpl;

/**
 * The application's access to the ISO 10383 MIC list: the shared {@link MicList}, the user's settings
 * ({@code mic.*}) and the administrator's switch {@code mic.allowed}. Only the public list is downloaded; the codes of
 * a document never leave the computer.
 */
public final class Mic {

    /** Settings: check the document's MICs with every validation (F8). Default off. */
    public static final String KEY_ON_VALIDATION = "mic.onValidation";
    /** Settings: days after which the downloaded list is refreshed. Default 7. */
    public static final String KEY_MAX_AGE_DAYS = "mic.maxAgeDays";
    public static final int DEFAULT_MAX_AGE_DAYS = 7;

    /** Set by the command line ({@code validate --mic}); the GUI reads the setting instead. */
    private static volatile Boolean validationOverride;

    private Mic() {
    }

    /** @return {@code false} when the administrator switched the MIC list off */
    public static boolean allowed() {
        try {
            return AdminPolicy.current().micAllowed();
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** @return the shared list */
    public static MicList list() {
        return MicList.shared();
    }

    /** @return whether a validation also checks the MICs */
    public static boolean onValidation() {
        if (!allowed()) {
            return false;
        }
        Boolean o = validationOverride;
        if (o != null) {
            return o;
        }
        try {
            return "true".equalsIgnoreCase(properties().get(KEY_ON_VALIDATION));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Command line: checks MICs with every validation of this process ({@code null} = follow the settings). */
    public static void setValidationOverride(Boolean on) {
        validationOverride = on;
    }

    /** @return the days after which the list is refreshed (1 to 90) */
    public static int maxAgeDays() {
        try {
            String v = properties().get(KEY_MAX_AGE_DAYS);
            int d = v == null || v.isBlank() ? DEFAULT_MAX_AGE_DAYS : Integer.parseInt(v.strip());
            return Math.max(1, Math.min(90, d));
        } catch (RuntimeException e) {
            return DEFAULT_MAX_AGE_DAYS;
        }
    }

    /** @return {@link #maxAgeDays()} as a duration */
    public static Duration maxAge() {
        return Duration.ofDays(maxAgeDays());
    }

    private static PropertiesService properties() {
        return PropertiesServiceImpl.getInstance();
    }
}
