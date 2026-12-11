package org.fxt.freexmltoolkit.plugins.findatex;

import java.util.Arrays;
import java.util.List;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;

/**
 * The profiles the user chose per template ({@code plugin.findatex.profiles.TPT = SOLVENCY_II,SST}). A
 * template without a stored choice is checked against {@link FinDatExCheck#defaultProfiles}.
 */
public final class FinDatExSettings {

    static final String PROFILES = "plugin.findatex.profiles.";

    private FinDatExSettings() {
    }

    /** @return the chosen profile codes of a template (all versions share them), or {@code null} for the default */
    public static List<String> profiles(FinDatExTemplates.Template template) {
        String stored = get(PROFILES + template.template);
        if (stored == null) {
            return null;
        }
        return Arrays.stream(stored.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    /** Stores the chosen profile codes of a template ({@code TPT}); {@code null} goes back to the default. */
    public static void setProfiles(String template, List<String> codes) {
        try {
            ServiceRegistry.get(PropertiesService.class).set(PROFILES + template,
                    codes == null ? "" : codes.isEmpty() ? "-" : String.join(",", codes));
        } catch (Throwable t) {
            // no settings service (CLI, tests)
        }
    }

    private static String get(String key) {
        try {
            String value = ServiceRegistry.get(PropertiesService.class).loadProperties().getProperty(key);
            return value == null || value.isBlank() ? null : value.equals("-") ? "" : value;
        } catch (Throwable t) {
            return null;
        }
    }
}
