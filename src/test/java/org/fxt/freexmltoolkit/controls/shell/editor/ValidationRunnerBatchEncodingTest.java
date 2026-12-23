package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Validating a folder reads each file in the encoding it declares, not always as UTF-8. */
class ValidationRunnerBatchEncodingTest {

    @BeforeAll
    static void services() {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
    }

    @Test
    void aLatin1FileWithUmlautsIsValid(@TempDir Path dir) throws Exception {
        Path xsd = Files.writeString(dir.resolve("r.xsd"), """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
                  <xs:element name="r"><xs:simpleType><xs:restriction base="xs:string">
                    <xs:enumeration value="M\u00fcller"/>
                  </xs:restriction></xs:simpleType></xs:element>
                </xs:schema>
                """);
        Path xml = Files.writeString(dir.resolve("a.xml"),
                "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><r>M\u00fcller</r>", StandardCharsets.ISO_8859_1);

        var result = ValidationRunner.batch(List.of(xml.toFile()), xsd.toFile(), null).getFirst();

        assertEquals(null, result.readError());
        assertEquals(List.of(), result.problems());
    }
}
