package org.fxt.freexmltoolkit.service;

import java.util.LinkedHashMap;
import java.util.Map;

import org.fxt.freexmltoolkit.service.standards.SchematronBinding;

/**
 * How one Schematron run is set up beyond the schema file itself.
 *
 * @param phase   the phase to validate with: a {@code sch:phase/@id}, {@code #ALL}, or {@code null} /
 *                {@code #DEFAULT} for the schema's {@code @defaultPhase} (else {@code #ALL})
 * @param params  values for the schema's top-level {@code sch:param} (ISO Schematron 2025) by name; each value
 *                is passed as {@code xs:untypedAtomic}, so it is converted to the parameter's {@code @as} type.
 *                SchXslt2 also turns a top-level {@code sch:let} into a stylesheet parameter, so such a variable
 *                can be overridden the same way
 * @param binding the query binding for a schema without its own {@code @queryBinding}
 */
public record SchematronOptions(String phase, Map<String, String> params, SchematronBinding binding) {

    /** The schema's default phase, its own parameter values and the default binding. */
    public static final SchematronOptions DEFAULT = new SchematronOptions(null, Map.of(), SchematronBinding.DEFAULT);

    /** The phase value that means "the schema's default phase". */
    public static final String DEFAULT_PHASE = "#DEFAULT";
    /** The phase value that means "every pattern". */
    public static final String ALL_PHASES = "#ALL";
    /**
     * The phase value of ISO Schematron 2025 that means "the first phase whose {@code @when} holds" (dynamic
     * phase selection; SchXslt2 refuses it with its own message).
     */
    public static final String ANY_PHASE = "#ANY";

    public SchematronOptions {
        phase = phase == null || phase.isBlank() ? null : phase.strip();
        params = params == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(params));
        binding = binding == null ? SchematronBinding.DEFAULT : binding;
    }

    /** Only a binding, the rest as {@link #DEFAULT}. */
    public static SchematronOptions of(SchematronBinding binding) {
        return new SchematronOptions(null, Map.of(), binding);
    }

    /** A copy with another phase. */
    public SchematronOptions withPhase(String newPhase) {
        return new SchematronOptions(newPhase, params, binding);
    }

    /** A copy with these parameter values. */
    public SchematronOptions withParams(Map<String, String> newParams) {
        return new SchematronOptions(phase, newParams, binding);
    }

    /** A copy with another binding. */
    public SchematronOptions withBinding(SchematronBinding newBinding) {
        return new SchematronOptions(phase, params, newBinding);
    }

    /** True when an explicit phase other than the schema's default is asked for. */
    public boolean hasExplicitPhase() {
        return phase != null && !DEFAULT_PHASE.equals(phase);
    }

    /**
     * Parses {@code name=value} pairs (command line {@code --param}).
     *
     * @throws IllegalArgumentException for a pair without {@code =} or with an empty name
     */
    public static Map<String, String> parseParams(Iterable<String> pairs) {
        Map<String, String> result = new LinkedHashMap<>();
        if (pairs == null) {
            return result;
        }
        for (String pair : pairs) {
            int eq = pair == null ? -1 : pair.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("Expected name=value, got: " + pair);
            }
            result.put(pair.substring(0, eq).strip(), pair.substring(eq + 1));
        }
        return result;
    }
}
