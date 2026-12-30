package org.fxt.freexmltoolkit.plugins.findatex;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.Comment;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Drawing;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Kind;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;
import org.fxt.freexmltoolkit.plugins.regreport.RegReportHtml;
import org.fxt.freexmltoolkit.service.ExportMetadataService;
import org.fxt.freexmltoolkit.service.excel.FxtExcelTheme;
import org.fxt.freexmltoolkit.service.excel.FxtExcelTheme.Accent;
import org.fxt.freexmltoolkit.service.excel.FxtExcelTheme.Role;
import org.fxt.freexmltoolkit.service.excel.StreamingWorkbooks;

/**
 * The report of a FinDatEx check: an Excel workbook (Summary, Scores, Per Portfolio, Findings, By Rule, Field
 * Coverage and the checked data itself with every finding marked on its cell) and an HTML page for the preview.
 * UI-free; the workbook follows the house style ({@link FxtExcelTheme}).
 */
public final class FinDatExReport {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** Data rows per sheet (Excel's limit is 1,048,576 rows, one is the header). */
    static final int MAX_ROWS = 1_048_575;
    /** Cells of the Source sheet that get a comment; further findings only colour their cell. */
    static final int MAX_COMMENTS = 5_000;
    /** Findings listed per rule in the HTML report. */
    static final int HTML_ROWS_PER_RULE = 25;
    private static final int ROW_WINDOW = 200;

    private static final Map<Kind, String> KINDS = new EnumMap<>(Map.of(
            Kind.STRUCTURE, "Columns", Kind.FORMAT, "Format", Kind.CODE_LIST, "Code list",
            Kind.IDENTIFIER, "Identifier", Kind.PRESENCE, "Mandatory field", Kind.CONDITIONAL, "Conditional field",
            Kind.NOT_APPLICABLE, "Not applicable", Kind.CROSS_FIELD, "Cross-field rule", Kind.ONLINE, "Online lookup"));

    /** A line of the score table. */
    private record ScoreLine(String name, double score, String weight, String meaning) {
    }

    private FinDatExReport() {
    }

    /** @return what kind of rule a finding comes from, as the report names it */
    public static String kindName(Kind kind) {
        return KINDS.getOrDefault(kind, kind.name());
    }

    // ------------------------------------------------------------------ Excel

    /**
     * Writes the report workbook.
     *
     * @param result     the check's result (with the online findings, when they were asked for)
     * @param sourceName the checked file's name
     * @param output     the {@code .xlsx} file to write
     */
    public static void writeXlsx(FinDatExCheck.Result result, String sourceName, Path output) throws IOException {
        FinDatExScore score = FinDatExScore.of(result);
        try (SXSSFWorkbook workbook = StreamingWorkbooks.create(ROW_WINDOW)) {
            ExportMetadataService metadata = ServiceRegistry.get(ExportMetadataService.class);
            if (metadata != null) {
                metadata.setExcelMetadata(workbook.getXSSFWorkbook(), "FinDatEx Check — " + sourceName);
            }
            FxtExcelTheme theme = new FxtExcelTheme(workbook);
            writeSummary(workbook.createSheet("Summary"), theme, result, score, sourceName, metadata);
            writeScores(workbook.createSheet("Scores"), theme, result, score);
            if (!score.funds().isEmpty()) {
                writeFunds(workbook.createSheet("Per Portfolio"), theme, score);
            }
            writeFindings(workbook.createSheet("Findings"), theme, result);
            writeByRule(workbook.createSheet("By Rule"), theme, result);
            writeCoverage(workbook.createSheet("Field Coverage"), theme, result);
            writeSource(workbook.createSheet("Source"), theme, workbook.getCreationHelper(), result);
            try (OutputStream out = Files.newOutputStream(output)) {
                workbook.write(out);
            }
        }
    }

    private static void writeSummary(Sheet sheet, FxtExcelTheme theme, FinDatExCheck.Result result, FinDatExScore score,
                                     String sourceName, ExportMetadataService metadata) {
        FxtExcelTheme.infoSheet(sheet);
        FinDatExFile file = result.file();
        FinDatExTemplates.Template template = file.template();
        long errors = result.count(Severity.ERROR);
        long warnings = result.count(Severity.WARNING);
        long hints = result.count(Severity.INFO);
        int row = theme.writeTitle(sheet, 0, "FinDatEx Check — " + FxtExcelTheme.safe(sourceName));
        row++;
        row = theme.writeSection(sheet, row, "File", 1);
        row = theme.writeLabelValue(sheet, row, "Source File", FxtExcelTheme.safe(sourceName));
        row = theme.writeLabelValue(sheet, row, "Template", template.title());
        row = theme.writeLabelValue(sheet, row, "Profiles", profileNames(template, result.profiles()));
        row = theme.writeLabelValue(sheet, row, "Instruments", String.valueOf(file.records().size()));
        row = theme.writeLabelValue(sheet, row, "Fields with a Column", columns(file) + " of " + template.fields.size());
        row = theme.writeLabelValue(sheet, row, "Checked", TIMESTAMP.format(LocalDateTime.now()));
        row = theme.writeLabelValue(sheet, row, "Generated by", "FreeXmlToolkit");
        if (metadata != null) {
            row = theme.writeLabelValue(sheet, row, "Application Version", metadata.getAppVersion());
        }
        row++;
        row = theme.writeSection(sheet, row, "Result", 1);
        row = theme.writeLabelValue(sheet, row, "Quality Score", FinDatExScore.percent(score.overall()) + " %",
                theme.value(accent(score.overall())));
        row = theme.writeLabelValue(sheet, row, "Errors", String.valueOf(errors),
                errors > 0 ? theme.value(Accent.ERROR) : theme.value());
        row = theme.writeLabelValue(sheet, row, "Warnings", String.valueOf(warnings),
                warnings > 0 ? theme.value(Accent.WARNING) : theme.value());
        row = theme.writeLabelValue(sheet, row, "Hints", String.valueOf(hints),
                hints > 0 ? theme.value(Accent.INFO) : theme.value());
        Map<Kind, Long> byKind = new EnumMap<>(Kind.class);
        result.findings().forEach(f -> byKind.merge(f.kind(), 1L, Long::sum));
        if (!byKind.isEmpty()) {
            row++;
            row = theme.writeSection(sheet, row, "Findings per Kind", 1);
            for (Map.Entry<Kind, Long> e : byKind.entrySet()) {
                row = theme.writeLabelValue(sheet, row, kindName(e.getKey()), String.valueOf(e.getValue()));
            }
        }
    }

    private static List<ScoreLine> scoreLines(FinDatExCheck.Result result, FinDatExScore score) {
        List<ScoreLine> lines = new ArrayList<>();
        lines.add(new ScoreLine("Overall", score.overall(), "100 %", "The weighted sum of the five parts below"));
        lines.add(new ScoreLine("Mandatory fields", score.mandatory(), "40 %",
                "Mandatory fields that are filled, of those the profiles ask for"));
        lines.add(new ScoreLine("Format", score.format(), "20 %",
                "Filled values in the right form: dates, numbers, currencies, countries, CIC, ISIN and LEI check digits"));
        lines.add(new ScoreLine("Code lists", score.codeList(), "15 %",
                "Values inside their code list, of the filled fields that have one"));
        lines.add(new ScoreLine("Cross-field rules", score.crossField(), "15 %",
                "Cross-field rules kept, per rule and instrument"));
        lines.add(new ScoreLine("Profile completeness", score.profile(), "10 %",
                "The average of the profiles: mandatory fields 70 %, conditional fields 30 %"));
        FinDatExTemplates.Template template = result.file().template();
        score.profiles().forEach((code, s) -> {
            String name = profileNames(template, List.of(code));
            lines.add(new ScoreLine(name + " — mandatory", s.mandatory(), "", "Mandatory fields of this profile that are filled"));
            lines.add(new ScoreLine(name + " — completeness", s.completeness(), "",
                    "Mandatory (70 %) and conditional (30 %) fields of this profile"));
        });
        return lines;
    }

    private static void writeScores(Sheet sheet, FxtExcelTheme theme, FinDatExCheck.Result result, FinDatExScore score) {
        FxtExcelTheme.tableSheet(sheet);
        String[] headers = {"Category", "Score (%)", "Weight", "What It Measures"};
        int rowNum = theme.writeHeaderRow(sheet, 0, headers, i -> i == 1 || i == 2);
        for (ScoreLine line : scoreLines(result, score)) {
            boolean stripe = rowNum % 2 == 0;
            Row row = sheet.createRow(rowNum++);
            FxtExcelTheme.cell(row, 0, line.name(), theme.body(Role.NAME, stripe));
            FxtExcelTheme.cell(row, 1, FinDatExScore.percent(line.score()), theme.accentText(accent(line.score()), stripe));
            FxtExcelTheme.cell(row, 2, line.weight(), theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 3, line.meaning(), theme.body(Role.WRAP, stripe));
        }
        widths(sheet, 9000, 3000, 2600, 22000);
        FxtExcelTheme.finishTable(sheet, 0, Math.max(rowNum - 1, 1), headers.length - 1);
    }

    private static void writeFunds(Sheet sheet, FxtExcelTheme theme, FinDatExScore score) {
        FxtExcelTheme.tableSheet(sheet);
        String[] headers = {"Portfolio", "First Instrument", "Instruments", "Overall (%)", "Mandatory (%)", "Format (%)",
                "Code Lists (%)", "Cross-Field (%)", "Errors", "Warnings"};
        int rowNum = theme.writeHeaderRow(sheet, 0, headers, i -> i > 0);
        for (FinDatExScore.FundScore fund : score.funds()) {
            boolean stripe = rowNum % 2 == 0;
            Row row = sheet.createRow(rowNum++);
            FxtExcelTheme.cell(row, 0, FxtExcelTheme.safe(fund.id()), theme.body(Role.MONO, stripe));
            FxtExcelTheme.cell(row, 1, fund.first(), theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 2, fund.instruments(), theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 3, FinDatExScore.percent(fund.overall()), theme.accentText(accent(fund.overall()), stripe));
            FxtExcelTheme.cell(row, 4, FinDatExScore.percent(fund.mandatory()), theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 5, FinDatExScore.percent(fund.format()), theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 6, FinDatExScore.percent(fund.codeList()), theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 7, FinDatExScore.percent(fund.crossField()), theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 8, fund.errors(), theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 9, fund.warnings(), theme.body(Role.CENTER, stripe));
        }
        widths(sheet, 7000, 3800, 3200, 3200, 3600, 3000, 3600, 3800, 2600, 2800);
        FxtExcelTheme.finishTable(sheet, 0, Math.max(rowNum - 1, 1), headers.length - 1);
    }

    static final String[] FINDING_HEADERS = {"#", "Severity", "Rule", "Kind", "Profiles", "Field No.", "Field", "Instrument",
            "Line", "Instrument Code", "Portfolio", "Value", "Message", "Instruments Affected"};

    private static void writeFindings(Sheet sheet, FxtExcelTheme theme, FinDatExCheck.Result result) {
        FxtExcelTheme.tableSheet(sheet);
        int rowNum = theme.writeHeaderRow(sheet, 0, FINDING_HEADERS, i -> i == 0 || i == 1 || i == 5 || i == 7 || i == 8 || i == 13);
        rowNum = findingRows(sheet, theme, result, null, rowNum, 0);
        widths(sheet, 2000, 3000, 7500, 4600, 7000, 2800, 13000, 3200, 2400, 5200, 5200, 7000, 22000, 3800);
        FxtExcelTheme.finishTable(sheet, 0, Math.max(rowNum - 1, 1), FINDING_HEADERS.length - 1);
    }

    /**
     * Writes a result's findings from {@code rowNum} on; with {@code fileName} a column naming the file comes
     * second (the batch report).
     *
     * @param offset the number of findings written before (the running number goes on)
     * @return the next free row
     */
    private static int findingRows(Sheet sheet, FxtExcelTheme theme, FinDatExCheck.Result result, String fileName,
                                   int rowNum, int offset) {
        FinDatExTemplates.Template template = result.file().template();
        int shift = fileName == null ? 0 : 1;
        int number = offset;
        for (FinDatExFinding finding : result.findings()) {
            if (rowNum > MAX_ROWS) {
                break;
            }
            boolean stripe = rowNum % 2 == 0;
            Row row = sheet.createRow(rowNum++);
            FxtExcelTheme.cell(row, 0, ++number, theme.body(Role.CENTER, stripe));
            if (fileName != null) {
                FxtExcelTheme.cell(row, 1, FxtExcelTheme.safe(fileName), theme.body(Role.NAME, stripe));
            }
            FxtExcelTheme.cell(row, 1 + shift, severityName(finding.severity()), theme.accentText(accent(finding.severity()), stripe));
            FxtExcelTheme.cell(row, 2 + shift, FxtExcelTheme.safe(finding.rule()), theme.body(Role.MONO, stripe));
            FxtExcelTheme.cell(row, 3 + shift, kindName(finding.kind()), theme.body(Role.TEXT, stripe));
            FxtExcelTheme.cell(row, 4 + shift, profileNames(template, finding.profiles()), theme.body(Role.MUTED, stripe));
            FxtExcelTheme.cell(row, 5 + shift, finding.field() == null ? "" : finding.field().num, theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 6 + shift, finding.field() == null ? "" : FxtExcelTheme.safe(finding.field().code),
                    theme.body(Role.NAME, stripe));
            number(row, 7 + shift, finding.record(), theme, stripe);
            number(row, 8 + shift, finding.line(), theme, stripe);
            FxtExcelTheme.cell(row, 9 + shift, FxtExcelTheme.safe(finding.instrument()), theme.body(Role.MONO, stripe));
            FxtExcelTheme.cell(row, 10 + shift, FxtExcelTheme.safe(finding.fund()), theme.body(Role.MONO, stripe));
            FxtExcelTheme.cell(row, 11 + shift, FxtExcelTheme.clip(FxtExcelTheme.safe(finding.value())), theme.body(Role.TEXT, stripe));
            FxtExcelTheme.cell(row, 12 + shift, FxtExcelTheme.clip(FxtExcelTheme.safe(finding.message())), theme.body(Role.WRAP, stripe));
            FxtExcelTheme.cell(row, 13 + shift, Math.max(1, finding.occurrences()), theme.body(Role.CENTER, stripe));
        }
        return rowNum;
    }

    private static void writeByRule(Sheet sheet, FxtExcelTheme theme, FinDatExCheck.Result result) {
        FxtExcelTheme.tableSheet(sheet);
        String[] headers = {"Rule", "Severity", "Kind", "Field", "Findings", "Instruments Affected", "Example"};
        int rowNum = theme.writeHeaderRow(sheet, 0, headers, i -> i == 1 || i == 4 || i == 5);
        for (List<FinDatExFinding> rule : byRule(result.findings()).values()) {
            FinDatExFinding first = rule.getFirst();
            boolean stripe = rowNum % 2 == 0;
            Row row = sheet.createRow(rowNum++);
            FxtExcelTheme.cell(row, 0, FxtExcelTheme.safe(first.rule()), theme.body(Role.MONO, stripe));
            FxtExcelTheme.cell(row, 1, severityName(first.severity()), theme.accentText(accent(first.severity()), stripe));
            FxtExcelTheme.cell(row, 2, kindName(first.kind()), theme.body(Role.TEXT, stripe));
            FxtExcelTheme.cell(row, 3, first.field() == null ? "" : FxtExcelTheme.safe(first.field().code),
                    theme.body(Role.NAME, stripe));
            FxtExcelTheme.cell(row, 4, rule.size(), theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 5, rule.stream().mapToInt(f -> Math.max(1, f.occurrences())).sum(),
                    theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, 6, FxtExcelTheme.clip(FxtExcelTheme.safe(first.message())), theme.body(Role.WRAP, stripe));
        }
        widths(sheet, 8000, 3000, 4600, 13000, 2800, 4200, 24000);
        FxtExcelTheme.finishTable(sheet, 0, Math.max(rowNum - 1, 1), headers.length - 1);
    }

    private static void writeCoverage(Sheet sheet, FxtExcelTheme theme, FinDatExCheck.Result result) {
        FxtExcelTheme.tableSheet(sheet);
        FinDatExFile file = result.file();
        FinDatExTemplates.Template template = file.template();
        List<String> profiles = result.profiles();
        List<String> headers = new ArrayList<>(List.of("Field No.", "Field", "Type"));
        profiles.forEach(p -> headers.add(profileNames(template, List.of(p))));
        headers.addAll(List.of("Column", "Filled", "Empty", "Invalid"));
        int rowNum = theme.writeHeaderRow(sheet, 0, headers.toArray(String[]::new), i -> i != 1);
        Map<String, Integer> invalid = new HashMap<>();
        for (FinDatExFinding f : result.findings()) {
            if (f.field() != null && (f.kind() == Kind.FORMAT || f.kind() == Kind.CODE_LIST || f.kind() == Kind.IDENTIFIER)) {
                invalid.merge(f.field().code, 1, Integer::sum);
            }
        }
        for (FinDatExTemplates.Field field : template.fields) {
            boolean stripe = rowNum % 2 == 0;
            Row row = sheet.createRow(rowNum++);
            boolean column = file.hasColumn(field);
            int filled = 0;
            if (column) {
                for (FinDatExFile.Record record : file.records()) {
                    filled += file.cell(record, field.code).value().isBlank() ? 0 : 1;
                }
            }
            int col = 0;
            FxtExcelTheme.cell(row, col++, field.num == null ? "" : field.num, theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, col++, FxtExcelTheme.safe(field.code), theme.body(Role.NAME, stripe));
            FxtExcelTheme.cell(row, col++, field.type == null ? "" : field.type, theme.body(Role.MUTED, stripe));
            for (String profile : profiles) {
                FxtExcelTheme.cell(row, col++, field.flagFor(profile), theme.body(Role.CENTER, stripe));
            }
            FxtExcelTheme.cell(row, col++, column ? "yes" : "no",
                    column ? theme.body(Role.CENTER, stripe) : theme.body(Role.FAINT, stripe));
            FxtExcelTheme.cell(row, col++, filled, theme.body(Role.CENTER, stripe));
            FxtExcelTheme.cell(row, col++, file.records().size() - filled, theme.body(Role.CENTER, stripe));
            int wrong = invalid.getOrDefault(field.code, 0);
            FxtExcelTheme.cell(row, col, wrong, wrong > 0 ? theme.accentText(Accent.ERROR, stripe) : theme.body(Role.CENTER, stripe));
        }
        sheet.setColumnWidth(0, 2800);
        sheet.setColumnWidth(1, 15000);
        sheet.setColumnWidth(2, 3600);
        for (int i = 3; i < headers.size(); i++) {
            sheet.setColumnWidth(i, i < 3 + profiles.size() ? 4600 : 2800);
        }
        FxtExcelTheme.finishTable(sheet, 0, Math.max(rowNum - 1, 1), headers.size() - 1);
    }

    /**
     * The checked data, one row per instrument, with every finding marked on its cell: the cell takes the colour
     * of its worst finding and a comment listing the rules that failed there. A finding on a field without a
     * column is marked on the instrument's number.
     */
    private static void writeSource(Sheet sheet, FxtExcelTheme theme, CreationHelper helper, FinDatExCheck.Result result) {
        FxtExcelTheme.tableSheet(sheet);
        FinDatExFile file = result.file();
        List<String> headings = file.headings();
        List<String> codes = file.codes();
        String[] headers = new String[headings.size() + 1];
        headers[0] = "Instrument";
        for (int i = 0; i < headings.size(); i++) {
            headers[i + 1] = FxtExcelTheme.safe(headings.get(i));
        }
        int rowNum = theme.writeHeaderRow(sheet, 0, headers, i -> i == 0);
        Map<String, Integer> columnOf = new HashMap<>();
        for (int i = 0; i < codes.size(); i++) {
            columnOf.putIfAbsent(codes.get(i), i + 1);
        }
        // instrument number → column → the findings on that cell
        Map<Integer, Map<Integer, List<FinDatExFinding>>> marks = new HashMap<>();
        for (FinDatExFinding f : result.findings()) {
            if (f.record() > 0) {
                int column = f.field() == null ? 0 : columnOf.getOrDefault(f.field().code, 0);
                marks.computeIfAbsent(f.record(), k -> new HashMap<>()).computeIfAbsent(column, k -> new ArrayList<>()).add(f);
            }
        }
        Drawing<?> drawing = sheet.createDrawingPatriarch();
        int comments = 0;
        for (FinDatExFile.Record record : file.records()) {
            if (rowNum > MAX_ROWS) {
                break;
            }
            boolean stripe = rowNum % 2 == 0;
            Row row = sheet.createRow(rowNum++);
            Map<Integer, List<FinDatExFinding>> marked = marks.getOrDefault(record.number(), Map.of());
            for (int c = 0; c <= headings.size(); c++) {
                String value = c == 0 ? null : c - 1 < record.cells().size() ? record.cells().get(c - 1).value() : "";
                List<FinDatExFinding> here = marked.get(c);
                Cell cell;
                if (c == 0) {
                    cell = FxtExcelTheme.cell(row, 0, record.number(),
                            here == null ? theme.body(Role.CENTER, stripe) : theme.accentRow(accent(worst(here))));
                } else {
                    cell = FxtExcelTheme.cell(row, c, FxtExcelTheme.clip(FxtExcelTheme.safe(value)),
                            here == null ? theme.body(Role.TEXT, stripe) : theme.accentRow(accent(worst(here))));
                }
                if (here != null && comments < MAX_COMMENTS) {
                    comments++;
                    ClientAnchor anchor = helper.createClientAnchor();
                    anchor.setCol1(c + 1);
                    anchor.setCol2(c + 5);
                    anchor.setRow1(row.getRowNum());
                    anchor.setRow2(row.getRowNum() + Math.min(12, 2 + here.size() * 2));
                    Comment comment = drawing.createCellComment(anchor);
                    comment.setString(helper.createRichTextString(commentText(here)));
                    comment.setAuthor("FreeXmlToolkit");
                    // the anchor places the box beside the cell; a streamed cell does not move the comment to itself
                    comment.setAddress(row.getRowNum(), c);
                    cell.setCellComment(comment);
                }
            }
        }
        sheet.setColumnWidth(0, 3000);
        for (int i = 1; i < headers.length; i++) {
            sheet.setColumnWidth(i, 4800);
        }
        FxtExcelTheme.finishTable(sheet, 0, Math.max(rowNum - 1, 1), headers.length - 1);
    }

    private static String commentText(List<FinDatExFinding> findings) {
        StringBuilder text = new StringBuilder();
        for (FinDatExFinding f : findings) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(severityName(f.severity())).append(' ').append(f.rule());
            if (f.field() != null) {
                text.append(" (").append(f.field().code).append(')');
            }
            text.append(": ").append(f.message());
            if (text.length() > 1500) {
                text.append("\n…");
                break;
            }
        }
        return text.toString();
    }

    private static Severity worst(List<FinDatExFinding> findings) {
        return findings.stream().map(FinDatExFinding::severity).min(Comparator.naturalOrder()).orElse(Severity.INFO);
    }

    private static void number(Row row, int column, int value, FxtExcelTheme theme, boolean stripe) {
        if (value > 0) {
            FxtExcelTheme.cell(row, column, value, theme.body(Role.CENTER, stripe));
        } else {
            FxtExcelTheme.cell(row, column, "", theme.body(Role.CENTER, stripe));
        }
    }

    private static void widths(Sheet sheet, int... widths) {
        for (int i = 0; i < widths.length; i++) {
            sheet.setColumnWidth(i, widths[i]);
        }
    }

    private static Accent accent(Severity severity) {
        return switch (severity) {
            case ERROR -> Accent.ERROR;
            case WARNING -> Accent.WARNING;
            case INFO -> Accent.INFO;
        };
    }

    private static Accent accent(double score) {
        return score >= 0.9 ? Accent.OK : score >= 0.7 ? Accent.WARNING : Accent.ERROR;
    }

    private static String severityName(Severity severity) {
        return switch (severity) {
            case ERROR -> "Error";
            case WARNING -> "Warning";
            case INFO -> "Hint";
        };
    }

    private static int columns(FinDatExFile file) {
        return (int) file.template().fields.stream().filter(file::hasColumn).count();
    }

    /** @return the display names of profile codes, comma-separated */
    static String profileNames(FinDatExTemplates.Template template, List<String> codes) {
        List<String> names = new ArrayList<>();
        for (String code : codes) {
            names.add(template.profile(code).map(p -> p.display == null ? code : p.display).orElse(code));
        }
        return String.join(", ", names);
    }

    /** @return the findings per rule id; errors first, then by how many findings a rule has */
    private static Map<String, List<FinDatExFinding>> byRule(List<FinDatExFinding> findings) {
        Map<String, List<FinDatExFinding>> byRule = new LinkedHashMap<>();
        findings.forEach(f -> byRule.computeIfAbsent(f.rule(), k -> new ArrayList<>()).add(f));
        List<Map.Entry<String, List<FinDatExFinding>>> sorted = new ArrayList<>(byRule.entrySet());
        sorted.sort(Comparator.<Map.Entry<String, List<FinDatExFinding>>, Severity>comparing(e -> worst(e.getValue()))
                .thenComparing(e -> -e.getValue().size()).thenComparing(Map.Entry::getKey));
        Map<String, List<FinDatExFinding>> out = new LinkedHashMap<>();
        sorted.forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    // ------------------------------------------------------------------ batch

    /**
     * Writes the report of a folder check: a summary, one line per file with its score, every finding of every
     * file, and the files that were not checked.
     *
     * @param results the outcome of each file, in the order checked
     * @param source  what was checked (the folder), for the summary
     * @param output  the {@code .xlsx} file to write
     */
    public static void writeBatchXlsx(List<FinDatExRunner.FileResult> results, String source, Path output)
            throws IOException {
        try (SXSSFWorkbook workbook = StreamingWorkbooks.create(ROW_WINDOW)) {
            ExportMetadataService metadata = ServiceRegistry.get(ExportMetadataService.class);
            if (metadata != null) {
                metadata.setExcelMetadata(workbook.getXSSFWorkbook(), "FinDatEx Check — " + source);
            }
            FxtExcelTheme theme = new FxtExcelTheme(workbook);
            List<FinDatExRunner.FileResult> checked = results.stream()
                    .filter(r -> r.status() == FinDatExRunner.Status.CHECKED).toList();
            List<FinDatExRunner.FileResult> others = results.stream()
                    .filter(r -> r.status() != FinDatExRunner.Status.CHECKED).toList();

            Sheet summary = workbook.createSheet("Summary");
            FxtExcelTheme.infoSheet(summary);
            int row = theme.writeTitle(summary, 0, "FinDatEx Check — " + FxtExcelTheme.safe(source));
            row++;
            row = theme.writeSection(summary, row, "Files", 1);
            row = theme.writeLabelValue(summary, row, "Checked", String.valueOf(checked.size()));
            long skipped = others.stream().filter(r -> r.status() == FinDatExRunner.Status.SKIPPED).count();
            row = theme.writeLabelValue(summary, row, "No Template File", String.valueOf(skipped));
            long failed = others.size() - skipped;
            row = theme.writeLabelValue(summary, row, "Not Readable", String.valueOf(failed),
                    failed > 0 ? theme.value(Accent.ERROR) : theme.value());
            row = theme.writeLabelValue(summary, row, "Checked at", TIMESTAMP.format(LocalDateTime.now()));
            row = theme.writeLabelValue(summary, row, "Generated by", "FreeXmlToolkit");
            if (metadata != null) {
                row = theme.writeLabelValue(summary, row, "Application Version", metadata.getAppVersion());
            }
            row++;
            row = theme.writeSection(summary, row, "Result", 1);
            double average = checked.stream().mapToDouble(r -> r.score().overall()).average().orElse(1.0);
            long errors = checked.stream().mapToLong(r -> r.count(Severity.ERROR)).sum();
            long warnings = checked.stream().mapToLong(r -> r.count(Severity.WARNING)).sum();
            row = theme.writeLabelValue(summary, row, "Average Quality Score",
                    checked.isEmpty() ? "–" : FinDatExScore.percent(average) + " %",
                    checked.isEmpty() ? theme.value() : theme.value(accent(average)));
            row = theme.writeLabelValue(summary, row, "Files without Errors",
                    String.valueOf(checked.stream().filter(r -> r.count(Severity.ERROR) == 0).count()));
            row = theme.writeLabelValue(summary, row, "Errors", String.valueOf(errors),
                    errors > 0 ? theme.value(Accent.ERROR) : theme.value());
            theme.writeLabelValue(summary, row, "Warnings", String.valueOf(warnings),
                    warnings > 0 ? theme.value(Accent.WARNING) : theme.value());

            Sheet files = workbook.createSheet("Files");
            FxtExcelTheme.tableSheet(files);
            String[] headers = {"File", "Template", "Profiles", "Instruments", "Score (%)", "Mandatory (%)", "Format (%)",
                    "Code Lists (%)", "Cross-Field (%)", "Errors", "Warnings", "Hints", "Note"};
            int rowNum = theme.writeHeaderRow(files, 0, headers, i -> i >= 3 && i <= 11);
            for (FinDatExRunner.FileResult r : checked) {
                boolean stripe = rowNum % 2 == 0;
                Row line = files.createRow(rowNum++);
                FinDatExTemplates.Template template = r.result().file().template();
                FxtExcelTheme.cell(line, 0, FxtExcelTheme.safe(r.name()), theme.body(Role.NAME, stripe));
                FxtExcelTheme.cell(line, 1, template.title(), theme.body(Role.TEXT, stripe));
                FxtExcelTheme.cell(line, 2, profileNames(template, r.result().profiles()), theme.body(Role.MUTED, stripe));
                FxtExcelTheme.cell(line, 3, r.result().file().records().size(), theme.body(Role.CENTER, stripe));
                FxtExcelTheme.cell(line, 4, FinDatExScore.percent(r.score().overall()),
                        theme.accentText(accent(r.score().overall()), stripe));
                FxtExcelTheme.cell(line, 5, FinDatExScore.percent(r.score().mandatory()), theme.body(Role.CENTER, stripe));
                FxtExcelTheme.cell(line, 6, FinDatExScore.percent(r.score().format()), theme.body(Role.CENTER, stripe));
                FxtExcelTheme.cell(line, 7, FinDatExScore.percent(r.score().codeList()), theme.body(Role.CENTER, stripe));
                FxtExcelTheme.cell(line, 8, FinDatExScore.percent(r.score().crossField()), theme.body(Role.CENTER, stripe));
                FxtExcelTheme.cell(line, 9, r.count(Severity.ERROR), theme.body(Role.CENTER, stripe));
                FxtExcelTheme.cell(line, 10, r.count(Severity.WARNING), theme.body(Role.CENTER, stripe));
                FxtExcelTheme.cell(line, 11, r.count(Severity.INFO), theme.body(Role.CENTER, stripe));
                FxtExcelTheme.cell(line, 12, FxtExcelTheme.clip(FxtExcelTheme.safe(r.message())), theme.body(Role.WRAP, stripe));
            }
            widths(files, 11000, 3600, 8000, 3200, 3000, 3600, 3000, 3600, 3800, 2600, 2800, 2400, 14000);
            FxtExcelTheme.finishTable(files, 0, Math.max(rowNum - 1, 1), headers.length - 1);

            Sheet findings = workbook.createSheet("All Findings");
            FxtExcelTheme.tableSheet(findings);
            String[] findingHeaders = new String[FINDING_HEADERS.length + 1];
            findingHeaders[0] = FINDING_HEADERS[0];
            findingHeaders[1] = "File";
            System.arraycopy(FINDING_HEADERS, 1, findingHeaders, 2, FINDING_HEADERS.length - 1);
            rowNum = theme.writeHeaderRow(findings, 0, findingHeaders, i -> i == 0 || i == 2 || i == 6 || i == 8 || i == 9 || i == 14);
            for (FinDatExRunner.FileResult r : checked) {
                rowNum = findingRows(findings, theme, r.result(), r.name(), rowNum, rowNum - 1);
            }
            widths(findings, 2000, 9000, 3000, 7500, 4600, 7000, 2800, 13000, 3200, 2400, 5200, 5200, 7000, 22000, 3800);
            FxtExcelTheme.finishTable(findings, 0, Math.max(rowNum - 1, 1), findingHeaders.length - 1);

            if (!others.isEmpty()) {
                Sheet skippedSheet = workbook.createSheet("Not Checked");
                FxtExcelTheme.tableSheet(skippedSheet);
                String[] skippedHeaders = {"File", "Why", "Detail"};
                rowNum = theme.writeHeaderRow(skippedSheet, 0, skippedHeaders, i -> false);
                for (FinDatExRunner.FileResult r : others) {
                    boolean stripe = rowNum % 2 == 0;
                    Row line = skippedSheet.createRow(rowNum++);
                    boolean unreadable = r.status() == FinDatExRunner.Status.FAILED;
                    FxtExcelTheme.cell(line, 0, FxtExcelTheme.safe(r.name()), theme.body(Role.NAME, stripe));
                    FxtExcelTheme.cell(line, 1, unreadable ? "Not readable" : "No template file",
                            unreadable ? theme.accentText(Accent.ERROR, stripe) : theme.body(Role.TEXT, stripe));
                    FxtExcelTheme.cell(line, 2, FxtExcelTheme.clip(FxtExcelTheme.safe(r.message())), theme.body(Role.WRAP, stripe));
                }
                widths(skippedSheet, 11000, 4600, 24000);
                FxtExcelTheme.finishTable(skippedSheet, 0, Math.max(rowNum - 1, 1), skippedHeaders.length - 1);
            }
            try (OutputStream out = Files.newOutputStream(output)) {
                workbook.write(out);
            }
        }
    }

    // ------------------------------------------------------------------ HTML

    /** @return the report as a self-contained HTML page (light and dark colours) */
    public static String html(FinDatExCheck.Result result, String sourceName) {
        FinDatExScore score = FinDatExScore.of(result);
        FinDatExFile file = result.file();
        FinDatExTemplates.Template template = file.template();
        long errors = result.count(Severity.ERROR);
        long warnings = result.count(Severity.WARNING);
        long hints = result.count(Severity.INFO);
        StringBuilder html = new StringBuilder(16_384);
        String title = "FinDatEx " + template.title();
        html.append("<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"UTF-8\"><title>").append(esc(title))
                .append(" – check report</title>\n<style>").append(RegReportHtml.css()).append(CSS)
                .append("</style></head><body>\n<h1>").append(esc(title)).append("</h1>\n<p class=\"meta\">")
                .append(esc(sourceName)).append(" · ").append(file.records().size()).append(" instruments · ")
                .append(columns(file)).append(" of ").append(template.fields.size()).append(" fields · profiles: ")
                .append(esc(result.profiles().isEmpty() ? "none" : profileNames(template, result.profiles())))
                .append(" · checked ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
                .append("</p>\n<div class=\"tiles\">");
        tile(html, level(score.overall()), FinDatExScore.percent(score.overall()) + " %", "quality score");
        tile(html, errors > 0 ? "error" : "muted", String.valueOf(errors), errors == 1 ? "error" : "errors");
        tile(html, warnings > 0 ? "warning" : "muted", String.valueOf(warnings), warnings == 1 ? "warning" : "warnings");
        tile(html, "muted", String.valueOf(hints), hints == 1 ? "hint" : "hints");
        html.append("</div>\n<h2>Scores</h2>\n<table><thead><tr><th>Category</th><th class=\"num\">Score</th><th></th>"
                + "<th class=\"num\">Weight</th><th>What it measures</th></tr></thead><tbody>\n");
        for (ScoreLine line : scoreLines(result, score)) {
            int percent = FinDatExScore.percent(line.score());
            html.append("<tr><td>").append(esc(line.name())).append("</td><td class=\"num\">").append(percent)
                    .append(" %</td><td><div class=\"bar\"><i class=\"").append(level(line.score())).append("\" style=\"width:")
                    .append(percent).append("%\"></i></div></td><td class=\"num\">").append(esc(line.weight()))
                    .append("</td><td>").append(esc(line.meaning())).append("</td></tr>\n");
        }
        html.append("</tbody></table>\n");
        if (!score.funds().isEmpty()) {
            html.append("<h2>Portfolios</h2>\n<table><thead><tr><th>Portfolio</th><th class=\"num\">Instruments</th>"
                    + "<th class=\"num\">Score</th><th class=\"num\">Mandatory</th><th class=\"num\">Format</th>"
                    + "<th class=\"num\">Code lists</th><th class=\"num\">Cross-field</th><th class=\"num\">Errors</th>"
                    + "<th class=\"num\">Warnings</th></tr></thead><tbody>\n");
            for (FinDatExScore.FundScore fund : score.funds()) {
                html.append("<tr><td class=\"rule\">").append(esc(fund.id())).append("</td><td class=\"num\">")
                        .append(fund.instruments()).append("</td><td class=\"num\"><span class=\"badge ")
                        .append(level(fund.overall())).append("\">").append(FinDatExScore.percent(fund.overall()))
                        .append(" %</span></td>");
                for (double part : new double[] {fund.mandatory(), fund.format(), fund.codeList(), fund.crossField()}) {
                    html.append("<td class=\"num\">").append(FinDatExScore.percent(part)).append(" %</td>");
                }
                html.append("<td class=\"num\">").append(fund.errors()).append("</td><td class=\"num\">")
                        .append(fund.warnings()).append("</td></tr>\n");
            }
            html.append("</tbody></table>\n");
        }
        if (!result.findings().isEmpty()) {
            html.append("<h2>Findings by rule</h2>\n<table><thead><tr><th>Rule</th><th>Severity</th><th>Field</th>"
                    + "<th class=\"num\">Instrument</th><th>Code</th><th>Value</th><th>Message</th></tr></thead><tbody>\n");
            for (Map.Entry<String, List<FinDatExFinding>> rule : byRule(result.findings()).entrySet()) {
                List<FinDatExFinding> all = rule.getValue();
                int shown = Math.min(all.size(), HTML_ROWS_PER_RULE);
                int rows = shown + (all.size() > shown ? 1 : 0);
                for (int i = 0; i < shown; i++) {
                    FinDatExFinding f = all.get(i);
                    html.append("<tr>");
                    if (i == 0) {
                        String sev = level(f.severity());
                        html.append("<td rowspan=\"").append(rows).append("\" class=\"rule\">").append(esc(rule.getKey()))
                                .append("<br><span class=\"count\">").append(all.size()).append(all.size() == 1 ? " finding" : " findings")
                                .append("</span></td><td rowspan=\"").append(rows).append("\"><span class=\"badge ").append(sev)
                                .append("\">").append(sev).append("</span></td>");
                    }
                    html.append("<td>").append(esc(f.field() == null ? "" : f.field().code)).append("</td><td class=\"num\">")
                            .append(f.record() > 0 ? String.valueOf(f.record()) : "").append("</td><td class=\"rule\">")
                            .append(esc(f.instrument())).append("</td><td>").append(esc(f.value())).append("</td><td>")
                            .append(esc(f.message()));
                    if (f.occurrences() > 1) {
                        html.append(" (").append(f.occurrences()).append(" instruments)");
                    }
                    html.append("</td></tr>\n");
                }
                if (all.size() > shown) {
                    html.append("<tr><td colspan=\"5\" class=\"count\">… and ").append(all.size() - shown)
                            .append(" more; the Excel report lists every finding.</td></tr>\n");
                }
            }
            html.append("</tbody></table>\n");
        }
        html.append("<p class=\"foot\">Created with FreeXmlToolkit. Rules and score weights follow the findatex-validator "
                + "project; the Excel report (Export Excel Report) adds the field coverage and the data with every "
                + "finding marked on its cell.</p>\n</body></html>\n");
        return html.toString();
    }

    private static void tile(StringBuilder html, String kind, String value, String label) {
        html.append("<div class=\"tile ").append(kind).append("\"><b>").append(esc(value)).append("</b><span>")
                .append(esc(label)).append("</span></div>");
    }

    private static String level(double score) {
        return score >= 0.9 ? "ok" : score >= 0.7 ? "warning" : "error";
    }

    private static String level(Severity severity) {
        return severity == Severity.ERROR ? "error" : severity == Severity.WARNING ? "warning" : "info";
    }

    private static String esc(String text) {
        return RegReportHtml.esc(text);
    }

    private static final String CSS = """
            .bar{background:var(--head);border-radius:4px;height:8px;width:160px;overflow:hidden;margin-top:6px}
            .bar i{display:block;height:8px}.bar i.ok{background:var(--ok)}.bar i.warning{background:var(--warn)}
            .bar i.error{background:var(--err)}.count{color:var(--muted);font-size:12px;font-family:inherit}
            .badge.info{background:var(--head);color:var(--muted)}
            """;
}
