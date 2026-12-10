package org.fxt.freexmltoolkit.service;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Service interface for Schematron validation operations.
 * Provides methods to validate XML documents against Schematron rules.
 */
public interface SchematronService {

    /**
     * Validates an XML string against a Schematron file.
     *
     * @param xmlContent     The XML content to validate
     * @param schematronFile The Schematron file containing validation rules
     * @return List of validation errors, empty if validation passes
     * @throws SchematronLoadException if the Schematron file cannot be loaded or compiled
     */
    List<SchematronValidationError> validateXml(String xmlContent, File schematronFile) throws SchematronLoadException;

    /**
     * Validates an XML file against a Schematron file.
     *
     * @param xmlFile        The XML file to validate
     * @param schematronFile The Schematron file containing validation rules
     * @return List of validation errors, empty if validation passes
     * @throws SchematronLoadException if the Schematron file cannot be loaded or compiled
     */
    List<SchematronValidationError> validateXmlFile(File xmlFile, File schematronFile) throws SchematronLoadException;

    /**
     * Validates an XML file against a Schematron file with comprehensive result.
     *
     * @param xmlFile        The XML file to validate
     * @param schematronFile The Schematron file containing validation rules
     * @return Comprehensive validation result
     * @throws SchematronLoadException if the Schematron file cannot be loaded or compiled
     */
    SchematronValidationResult validateXmlWithSchematron(File xmlFile, File schematronFile) throws SchematronLoadException;

    /**
     * Checks if a file is a valid Schematron file.
     *
     * @param file The file to check
     * @return true if the file is a valid Schematron file, false otherwise
     */
    boolean isValidSchematronFile(File file);

    /**
     * Comprehensive validation result containing errors and warnings.
     * This class collects validation issues found during Schematron validation
     * and provides methods to query the validation state.
     */
    class SchematronValidationResult {
        private final List<String> errors = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();

        /**
         * Creates a new empty validation result.
         * Initially, the result contains no errors or warnings.
         */
        public SchematronValidationResult() {
            // Default constructor - lists are already initialized
        }

        /**
         * Adds an error message to this validation result.
         *
         * @param error the error message to add
         */
        public void addError(String error) {
            errors.add(error);
        }

        /**
         * Adds a warning message to this validation result.
         *
         * @param warning the warning message to add
         */
        public void addWarning(String warning) {
            warnings.add(warning);
        }

        /**
         * Returns a copy of all error messages in this validation result.
         *
         * @return a new list containing all error messages
         */
        public List<String> getErrors() {
            return new ArrayList<>(errors);
        }

        /**
         * Returns a copy of all warning messages in this validation result.
         *
         * @return a new list containing all warning messages
         */
        public List<String> getWarnings() {
            return new ArrayList<>(warnings);
        }

        /**
         * Checks if this validation result contains any errors.
         *
         * @return true if there is at least one error, false otherwise
         */
        public boolean hasErrors() {
            return !errors.isEmpty();
        }

        /**
         * Checks if this validation result contains any warnings.
         *
         * @return true if there is at least one warning, false otherwise
         */
        public boolean hasWarnings() {
            return !warnings.isEmpty();
        }
    }

    /**
     * One finding of a Schematron run: a failed {@code sch:assert} or a successful {@code sch:report}.
     *
     * @param message      the message text (dynamic parts already filled in), trimmed
     * @param ruleId       the {@code @test} expression of the assert/report (kept under this name for callers
     *                     that correlate by test, such as the quick-fix correlator)
     * @param context      the SVRL location of the node the finding is about
     * @param lineNumber   the line number, or 0 when not resolved
     * @param columnNumber the column number, or 0 when not resolved
     * @param severity     info, warning, error or fatal (see {@code SchematronServiceImpl.severityOf}), or the
     *                     {@code @role} when it is not one of those
     * @param kind         whether a failed assert or a successful report produced it
     * @param assertionId  the assert's / report's {@code @id}, or null
     * @param role         its {@code @role}, or null
     * @param flag         its {@code @flag}, or null
     * @param patternId    the {@code @id} of the pattern or group it ran in, or null
     * @param firedRuleId  the {@code @id} of the rule that fired, or null
     * @param ruleContext  the {@code @context} of the rule that fired, or null
     * @param diagnostics  the texts of its {@code @diagnostics}, in the order listed
     * @param properties   the texts of its {@code @properties}, in the order listed
     */
    record SchematronValidationError(
            String message,
            String ruleId,
            String context,
            int lineNumber,
            int columnNumber,
            String severity,
            Kind kind,
            String assertionId,
            String role,
            String flag,
            String patternId,
            String firedRuleId,
            String ruleContext,
            List<Diagnostic> diagnostics,
            List<Property> properties
    ) {
        public SchematronValidationError {
            diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
            properties = properties == null ? List.of() : List.copyOf(properties);
        }

        /** A finding with only the basic facts (no ids, flag, diagnostics or properties). */
        public SchematronValidationError(String message, String ruleId, String context,
                                         int lineNumber, int columnNumber, String severity) {
            this(message, ruleId, context, lineNumber, columnNumber, severity,
                    null, null, null, null, null, null, null, List.of(), List.of());
        }
    }

    /** What produced a finding. */
    enum Kind {
        /** A failed {@code sch:assert}. */
        ASSERT,
        /** A successful {@code sch:report}. */
        REPORT
    }

    /**
     * A {@code sch:diagnostic} text referenced by a finding.
     *
     * @param id   the diagnostic's id
     * @param role its {@code @role}, or null
     * @param text its text, whitespace-normalised
     */
    record Diagnostic(String id, String role, String text) {
    }

    /**
     * A {@code sch:property} referenced by a finding.
     *
     * @param id     the property's id
     * @param role   its {@code @role}, or null
     * @param scheme its {@code @scheme}, or null
     * @param text   its text, whitespace-normalised
     */
    record Property(String id, String role, String scheme, String text) {
    }

    /**
     * The full outcome of one Schematron validation: the parsed findings plus the raw
     * SVRL report they were extracted from (useful for detailed reports/exports).
     *
     * @param errors the parsed failed assertions / successful reports
     * @param svrl   the raw SVRL XML produced by the validation, or {@code null} when
     *               the validation could not produce one
     */
    record SchematronReport(List<SchematronValidationError> errors, String svrl) {
    }

    /**
     * Validates like {@link #validateXml(String, File)} but also returns the raw SVRL
     * report. The default implementation returns the parsed errors without SVRL.
     *
     * @param xmlContent     the XML content to validate
     * @param schematronFile the Schematron rules file
     * @return the findings plus (when available) the raw SVRL report
     */
    default SchematronReport validateXmlWithSvrl(String xmlContent, File schematronFile)
            throws SchematronLoadException {
        return new SchematronReport(validateXml(xmlContent, schematronFile), null);
    }

    /**
     * As {@link #validateXmlWithSvrl(String, File)}; a Schematron without its own {@code @queryBinding} is
     * compiled with {@code binding}. The default implementation ignores the binding.
     */
    default SchematronReport validateXmlWithSvrl(String xmlContent, File schematronFile,
                                                 org.fxt.freexmltoolkit.service.standards.SchematronBinding binding)
            throws SchematronLoadException {
        return validateXmlWithSvrl(xmlContent, schematronFile);
    }

    /**
     * As {@link #validateXmlWithSvrl(String, File)} with a phase, values for the schema's parameters and a
     * binding. The default implementation only honours the binding.
     *
     * @throws SchematronLoadException also when {@code options} names a phase the schema does not declare
     */
    default SchematronReport validateXmlWithSvrl(String xmlContent, File schematronFile, SchematronOptions options)
            throws SchematronLoadException {
        return validateXmlWithSvrl(xmlContent, schematronFile,
                options == null ? SchematronOptions.DEFAULT.binding() : options.binding());
    }
}
