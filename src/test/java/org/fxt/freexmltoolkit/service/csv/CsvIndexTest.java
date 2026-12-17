package org.fxt.freexmltoolkit.service.csv;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

/** {@link CsvIndex}, {@link CsvColumnProfile}, {@link CsvLint}. */
public class CsvIndexTest {

    public static final String CSV = """
            id;name;price;isin;date
            1;"Widget, large";12.50;AT0000A0E9W5;2024-01-31
            2;Gadget;7,99;DE0005557508;31.01.2024
            3;"Thing \"\"quoted\"\"\";;US0378331005;2024-03-01
            4;Extra;5;XX123;2024-02-30;surplus
            """;

    @Test
    void fieldsHeaderAndPositions() {
        CsvIndex csv = CsvIndex.of(CSV);
        assertEquals(';', csv.delimiter());
        assertTrue(csv.hasHeader());
        assertEquals(List.of("id", "name", "price", "isin", "date"), csv.columnNames());
        assertEquals(4, csv.records().size());
        CsvIndex.Field quoted = csv.rows().get(3).fields().get(1);
        assertEquals("Thing \"quoted\"", quoted.value());
        assertTrue(quoted.quoted());
        assertEquals("Widget, large", csv.rows().get(1).fields().get(1).value());
        var at = csv.at(CSV.indexOf("Gadget") + 2);
        assertEquals(2, at.row());
        assertEquals(1, at.field());
        assertEquals(6, csv.rows().get(4).fields().size());
        assertEquals("C", CsvIndex.columnLetter(2));
        assertEquals("AA", CsvIndex.columnLetter(26));
        assertEquals("\"a;b\"", CsvIndex.encode("a;b", ';'));
        assertEquals("\"say \"\"hi\"\"\"", CsvIndex.encode("say \"hi\"", ';'));
        assertEquals(',', CsvIndex.of("a,b,c\n1,2,3\n").delimiter());
        assertFalse(CsvIndex.of("1,2,3\n4,5,6\n").hasHeader());
    }

    @Test
    void profilesAndChecks() {
        CsvIndex csv = CsvIndex.of(CSV);
        CsvColumnProfile price = CsvColumnProfile.of(csv, 2);
        assertEquals(CsvValueType.DECIMAL_POINT, price.type());
        assertEquals(3, price.filled());
        assertEquals("5", price.min());
        assertEquals(CsvValueType.DATE_ISO, CsvColumnProfile.of(csv, 4).type());
        assertEquals(CsvValueType.ISIN, CsvColumnProfile.of(csv, 3).type());

        List<String> found = CsvLint.check(csv).stream().map(f -> f.code() + "@" + (f.cell() == null ? f.line() : f.cell())).toList();
        assertTrue(found.contains("width@5"), found.toString());
        assertTrue(found.contains("value@C3"), "7,99 in a point column: " + found);
        assertTrue(found.contains("value@E3"), "31.01.2024 among ISO dates: " + found);
        assertTrue(found.contains("value@E5"), "2024-02-30 does not exist: " + found);
        assertTrue(found.contains("value@D5"), "XX123 is no ISIN: " + found);
        assertFalse(found.contains("value@C5"), "an integer fits a decimal column: " + found);
        assertTrue(CsvLint.check(CsvIndex.of("a;b\n\"x;1\n")).stream().anyMatch(f -> f.code().equals("unclosed-quote")));
    }

    @Test
    void valueChecksCanBeLeftToAPlugin() {
        // an issuer code column of LEIs where one row has an internal code (its type column says so)
        CsvIndex csv = CsvIndex.of("lei;type\n5493001KJTIIGC8Y1R12;1\n529900T8BM49AURSDO55;1\n"
                + "969500TJ5KRTCJQSU990;1\nINT-0001;9\n;9\n");
        List<String> all = CsvLint.check(csv).stream().map(f -> f.code() + "@" + f.cell()).toList();
        assertTrue(all.contains("value@A5"), "the generic check guesses an LEI column: " + all);
        List<String> left = CsvLint.withoutValueChecks(CsvLint.check(csv)).stream().map(CsvLint.Finding::code).toList();
        assertFalse(left.contains("value"), left.toString());
        assertTrue(CsvLint.withoutValueChecks(CsvLint.check(CsvIndex.of(CSV))).stream().anyMatch(f -> f.code().equals("width")),
                "structural findings stay");
    }

    @Test
    void theChosenDelimiterAndHeaderWin() {
        java.nio.file.Path file = java.nio.file.Path.of("chosen.csv");
        assertEquals(';', CsvDocumentSettings.index("a;b,c\n1;2,3\n", file).delimiter());
        CsvDocumentSettings.setDelimiter(file, ',');
        CsvDocumentSettings.setHeader(file, false);
        CsvIndex csv = CsvDocumentSettings.index("a;b,c\n1;2,3\n", file);
        assertEquals(',', csv.delimiter());
        assertFalse(csv.hasHeader());
        assertEquals('\t', CsvDocumentSettings.delimiter(java.nio.file.Path.of("x.tsv")));
        assertTrue(CsvDocumentSettings.isCsv(java.nio.file.Path.of("X.CSV")));
    }
}
