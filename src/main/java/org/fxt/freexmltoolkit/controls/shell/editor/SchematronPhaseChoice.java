package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.SchematronDeclarations;
import org.fxt.freexmltoolkit.service.SchematronOptions;

/**
 * The Schematron phase chosen in the Validation panel, remembered per Schematron file (setting
 * {@code schematron.phase.<hash of the path>}). Every validation in the application - the panel, F8, live
 * validation and batch runs - validates with it; the command line has its own {@code --phase}.
 */
public final class SchematronPhaseChoice {

    static final String KEY_PREFIX = "schematron.phase.";

    private SchematronPhaseChoice() {
    }

    /** @return the phase chosen for {@code schematron} ({@code #ALL} or a phase id), or null for its default */
    public static String get(File schematron) {
        PropertiesService service = properties();
        if (schematron == null || service == null) {
            return null;
        }
        String value = service.get(key(schematron));
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** Remembers {@code phase} for {@code schematron}; null or blank goes back to the schema's default phase. */
    public static void set(File schematron, String phase) {
        PropertiesService service = properties();
        if (schematron == null || service == null) {
            return;
        }
        try {
            service.set(key(schematron), phase == null ? "" : phase.strip());
        } catch (RuntimeException ignored) {
            // not remembering the choice is not worth an error
        }
    }

    /**
     * The options a validation with {@code schematron} uses: the chosen phase while the schema still declares it
     * (a phase removed from the file falls back to the default instead of failing every run).
     */
    public static SchematronOptions optionsFor(File schematron) {
        String phase = get(schematron);
        if (phase == null) {
            return SchematronOptions.DEFAULT;
        }
        if (SchematronOptions.ALL_PHASES.equals(phase)
                || SchematronDeclarations.of(schematron).phases().contains(phase)) {
            return SchematronOptions.DEFAULT.withPhase(phase);
        }
        return SchematronOptions.DEFAULT;
    }

    static String key(File schematron) {
        String path = schematron.getAbsoluteFile().toPath().normalize().toString();
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(path.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(KEY_PREFIX);
            for (int i = 0; i < 12; i++) {
                hex.append(String.format("%02x", hash[i]));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            return KEY_PREFIX + Integer.toHexString(path.hashCode());
        }
    }

    private static PropertiesService properties() {
        try {
            return ServiceRegistry.get(PropertiesService.class);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
