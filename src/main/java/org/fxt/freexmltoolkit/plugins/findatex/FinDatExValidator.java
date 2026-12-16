package org.fxt.freexmltoolkit.plugins.findatex;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugin.DocumentValidator;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Kind;
import org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers;

/**
 * Checks FinDatEx template files (EMT, EET, EPT, TPT as CSV) with {@link FinDatExCheck} against the profiles
 * chosen for the template ({@link FinDatExSettings}) and turns the findings into problems: each with its rule
 * id, and with the instrument it is about so the PROBLEMS panel can group by it.
 */
public final class FinDatExValidator implements DocumentValidator {

    /** At most this many problems about values are listed per file; the check itself looks at all of them. */
    static final int LIMIT = 500;

    private final Function<FinDatExTemplates.Template, List<String>> profiles;

    public FinDatExValidator() {
        this(FinDatExSettings::profiles);
    }

    /** @param profiles the profile codes to hold a template's files against ({@code null}: the template's default) */
    FinDatExValidator(Function<FinDatExTemplates.Template, List<String>> profiles) {
        this.profiles = profiles;
    }

    @Override
    public String name() {
        return "FinDatEx";
    }

    @Override
    public boolean accepts(String content, String documentName) {
        return FinDatExFile.parse(content).isPresent();
    }

    @Override
    public List<Problem> validate(String content, String documentName) {
        FinDatExCheck.Result result = check(content);
        if (result == null) {
            return List.of(new Problem("error", 0, I18n.t("FinDatEx.file.unknown")));
        }
        return problems(result);
    }

    /** @return the profile codes a template's files are held against, or {@code null} for the template's default */
    List<String> profilesFor(FinDatExTemplates.Template template) {
        return profiles.apply(template);
    }

    /** @return the check of a template file's text with the chosen profiles, or {@code null} when it is none */
    public FinDatExCheck.Result check(String content) {
        FinDatExFile file = FinDatExFile.parse(content).orElse(null);
        return file == null ? null : FinDatExCheck.run(file, profiles.apply(file.template()));
    }

    /** @return the findings as problems, at most {@value #LIMIT} of those about values */
    static List<Problem> problems(FinDatExCheck.Result result) {
        List<Problem> problems = new ArrayList<>();
        int listed = 0;
        for (FinDatExFinding finding : result.findings()) {
            if (finding.kind() != Kind.STRUCTURE && ++listed > LIMIT) {
                problems.add(new Problem("warning", 0, I18n.t("FinDatEx.limit", LIMIT)));
                break;
            }
            problems.add(problem(result.file(), finding));
        }
        return problems;
    }

    static Problem problem(FinDatExFile file, FinDatExFinding finding) {
        Problem problem = new Problem(finding.severity().key(), finding.line(), text(file, finding))
                .withRule(finding.rule()).withCategory("PLUGIN_RULE");
        if (finding.record() == 0) {
            return problem;
        }
        problem = problem.withColumn(columnOf(file, finding));
        String instrument = finding.instrument();
        if (!instrument.isEmpty() && FinancialIdentifiers.checkIsin(instrument) == null) {
            return problem.withSubject("ISIN", instrument, null);
        }
        String row = I18n.t(file.transposed() ? "FinDatEx.where.instrument" : "FinDatEx.where.row", finding.record());
        return problem.withSubject("RECORD", instrument.isEmpty() ? row : instrument, instrument.isEmpty() ? null : row);
    }

    /**
     * @return the character column of the finding's cell in its line, so that the CSV grid marks that cell; 0 when
     *         the field has no column or the finding is on another line than the cell (the row is marked then)
     */
    static int columnOf(FinDatExFile file, FinDatExFinding finding) {
        if (finding.field() == null || finding.record() < 1 || finding.record() > file.records().size()
                || !file.hasColumn(finding.field())) {
            return 0;
        }
        FinDatExFile.Cell cell = file.cell(file.records().get(finding.record() - 1), finding.field().code);
        return cell.line() == finding.line() ? cell.column() : 0;
    }

    /** @return {@code Row 3 (DE0001102580): 12_CIC… "XX31": expected …} */
    static String text(FinDatExFile file, FinDatExFinding finding) {
        StringBuilder text = new StringBuilder();
        if (finding.record() > 0) {
            text.append(I18n.t(file.transposed() ? "FinDatEx.where.instrument" : "FinDatEx.where.row", finding.record()));
            if (!finding.instrument().isEmpty()) {
                text.append(" (").append(finding.instrument()).append(')');
            }
            text.append(": ");
        }
        if (finding.field() != null && finding.kind() != Kind.STRUCTURE) {
            text.append(finding.field().code);
            if (!finding.value().isEmpty()) {
                text.append(" \"").append(finding.value()).append('"');
            }
            text.append(": ");
        }
        String message = finding.message();
        return text.append(message).append(message.endsWith(".") ? "" : ".").toString();
    }
}
