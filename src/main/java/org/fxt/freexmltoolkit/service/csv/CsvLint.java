package org.fxt.freexmltoolkit.service.csv;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * The checks of a CSV text: quotes that are never closed or stand inside an unquoted field, rows
 * with another number of fields than the header, empty or repeated column names, values that do not
 * fit their column (another number or date format, a date that does not exist, a wrong check digit)
 * and white space at the ends of a field. At most {@value #PER_COLUMN} value findings per column.
 */
public final class CsvLint {

    /** Most value findings listed per column. */
    public static final int PER_COLUMN = 20;

    /**
     * A finding.
     *
     * @param cell the cell it concerns ({@code C3}), or {@code null} for a row / the file
     */
    public record Finding(int line, int column, String severity, String message, String code, String cell) {
    }

    private CsvLint() {
    }

    public static List<Finding> check(CsvIndex csv) {
        List<Finding> findings = new ArrayList<>();
        for (CsvIndex.Problem p : csv.problems()) {
            findings.add(new Finding(p.line(), p.column(), p.code().equals("unclosed-quote") ? "error" : "warning",
                    I18n.t("CsvLint." + p.code()), p.code(), null));
        }
        List<CsvIndex.Row> rows = csv.rows();
        if (rows.isEmpty()) {
            return findings;
        }
        int width = csv.columnCount();
        if (csv.hasHeader()) {
            Set<String> seen = new HashSet<>();
            List<CsvIndex.Field> names = rows.get(0).fields();
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i).value().strip();
                CsvIndex.Field f = names.get(i);
                if (name.isEmpty()) {
                    findings.add(new Finding(f.line(), f.column(), "warning", I18n.t("CsvLint.empty-name", CsvIndex.columnLetter(i)),
                            "empty-name", cell(i, 0)));
                } else if (!seen.add(name)) {
                    findings.add(new Finding(f.line(), f.column(), "warning", I18n.t("CsvLint.duplicate-name", name), "duplicate-name",
                            cell(i, 0)));
                }
            }
        }
        for (int r = csv.hasHeader() ? 1 : 0; r < rows.size(); r++) {
            CsvIndex.Row row = rows.get(r);
            if (row.fields().size() != width) {
                findings.add(new Finding(row.line(), 1, "warning",
                        I18n.t("CsvLint.width", row.fields().size(), width), "width", null));
            }
        }
        List<CsvColumnProfile> profiles = CsvColumnProfile.all(csv);
        for (CsvColumnProfile profile : profiles) {
            int listed = 0;
            for (int r = csv.hasHeader() ? 1 : 0; r < rows.size() && listed <= PER_COLUMN; r++) {
                CsvIndex.Row row = rows.get(r);
                if (profile.index() >= row.fields().size()) {
                    continue;
                }
                CsvIndex.Field field = row.fields().get(profile.index());
                String problem = profile.problem(field.value());
                if (problem != null) {
                    listed++;
                    findings.add(listed > PER_COLUMN
                            ? new Finding(field.line(), field.column(), "info", I18n.t("CsvLint.more", profile.name().isEmpty()
                                    ? CsvIndex.columnLetter(profile.index()) : profile.name()), "more", null)
                            : new Finding(field.line(), field.column(), "warning", problem, "value", cell(profile.index(), r)));
                } else if (!field.quoted() && !field.value().isEmpty() && !field.value().strip().equals(field.value())) {
                    findings.add(new Finding(field.line(), field.column(), "info", I18n.t("CsvLint.spaces"), "spaces",
                            cell(profile.index(), r)));
                }
            }
        }
        return findings;
    }

    /**
     * @return the findings without those about values that do not fit the kind guessed for their column: for a
     *         file whose format a plugin knows (a FinDatEx template, where an identifier column holds an LEI or,
     *         by the type column beside it, an internal code), the plugin checks the values
     */
    public static List<Finding> withoutValueChecks(List<Finding> findings) {
        return findings.stream().filter(f -> !"value".equals(f.code()) && !"more".equals(f.code())).toList();
    }

    /** @return the spreadsheet reference of a cell ({@code C3}: column C, the third row of the file) */
    public static String cell(int column, int rowIndex) {
        return CsvIndex.columnLetter(column) + (rowIndex + 1);
    }
}
