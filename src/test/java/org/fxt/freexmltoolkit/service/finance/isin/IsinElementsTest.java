package org.fxt.freexmltoolkit.service.finance.isin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.fxt.freexmltoolkit.service.finance.IdentifierCheckAccess;
import org.junit.jupiter.api.Test;

/** Values a document declares as ISINs, also invalid ones the form-based scanner cannot see. */
class IsinElementsTest {

    private static final String PK = """
            <Nationale_Meldung_pfq>
              <Datenpunkt>
                <Wert_C1010PK>AT000FXT1016</Wert_C1010PK>
                <Wert_C1020PK>ISIN</Wert_C1020PK>
              </Datenpunkt>
              <Datenpunkt>
                <Wert_C1010PK>A0XYZ1</Wert_C1010PK>
                <Wert_C1020PK>WKN</Wert_C1020PK>
              </Datenpunkt>
              <Datenpunkt>
                <Wert_C0010PK>AT0000A0Z9X1+EUR</Wert_C0010PK>
                <Wert_C0020PK>CAU/ISIN</Wert_C0020PK>
              </Datenpunkt>
              <Datenpunkt>
                <Wert_C1020PK>ISIN</Wert_C1020PK>
                <Wert_C1010PK>AT000FXT1015</Wert_C1010PK>
              </Datenpunkt>
            </Nationale_Meldung_pfq>
            """;

    @Test
    void typedPairsAndIsinElementsAreFound() {
        List<IsinElements.Found> found = IsinElements.scan(PK);
        assertEquals(List.of("AT000FXT1016", "AT0000A0Z9X1", "AT000FXT1015"),
                found.stream().map(IsinElements.Found::value).toList(), "the WKN is no ISIN; type before value too");
        assertEquals("Wert_C1020PK = ISIN", found.getFirst().declaredBy());
        assertEquals(3, found.getFirst().line());
        assertEquals(List.of("ISIN"), IsinElements.scan("<Fund><Identifiers><ISIN>XX123</ISIN></Identifiers></Fund>")
                .stream().map(IsinElements.Found::declaredBy).toList());
        assertEquals(List.of(), IsinElements.scan("not xml"));
    }

    @Test
    void onlyInvalidDeclaredValuesAreFindings() {
        var findings = IdentifierCheckAccess.invalidDeclaredIsins(PK);
        assertEquals(List.of("AT000FXT1016", "AT0000A0Z9X1"), findings.stream().map(f -> f.id()).toList(),
                "AT000FXT1015 is valid; the scanner and the lookup take it");
        assertTrue(findings.stream().allMatch(f -> "ISIN-INVALID".equals(f.rule()) && "ISIN".equals(f.source())));
        assertTrue(findings.getFirst().message().contains("check digit")
                && findings.getFirst().message().contains("Wert_C1020PK = ISIN"), findings.getFirst().message());
    }
}
