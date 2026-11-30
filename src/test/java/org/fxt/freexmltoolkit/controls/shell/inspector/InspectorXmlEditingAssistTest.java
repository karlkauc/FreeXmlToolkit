package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Editing help in the Properties pane of a schema-bound XML element: attribute values that do not
 * fit the schema are flagged, missing required children stand out, a nillable element gets an
 * xsi:nil switch, an empty element with a default offers it, and the header path selects ancestors.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorXmlEditingAssistTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="root">
                <xs:complexType>
                  <xs:sequence>
                    <xs:element name="order" maxOccurs="unbounded">
                      <xs:complexType>
                        <xs:sequence>
                          <xs:element name="id" type="xs:string"/>
                          <xs:element name="amount" type="xs:decimal" nillable="true"/>
                          <xs:element name="currency" type="xs:string" default="EUR"/>
                        </xs:sequence>
                        <xs:attribute name="count" type="xs:int"/>
                      </xs:complexType>
                    </xs:element>
                  </xs:sequence>
                </xs:complexType>
              </xs:element>
            </xs:schema>
            """;

    private static final String XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <root>
              <order count="many">
                <amount>12.5</amount>
                <currency></currency>
              </order>
            </root>
            """;

    private EditorHost host;
    private InspectorPanel inspector;

    @Start
    void start(Stage stage) {
        ServiceRegistry.initialize();
        host = new EditorHost();
        inspector = new InspectorPanel(host);
        stage.setScene(new Scene(new HBox(host, inspector), 1300, 900));
        stage.show();
    }

    private void open(Path dir) throws Exception {
        Path xsd = dir.resolve("o.xsd");
        Files.writeString(xsd, XSD);
        Path xml = dir.resolve("o.xml");
        Files.writeString(xml, XML);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("<currency>")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.setSchemaForActiveDocument(xsd.toFile()))
                .get(30, TimeUnit.SECONDS);
    }

    private void caretTo(int line, int column, String name) throws Exception {
        WaitForAsyncUtils.asyncFx(() -> host.goToLine(line, column));
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText())
                && inspector.getVisibleSectionIds().contains("inspector-type-facets-section"));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void badAttributeValuesAndMissingChildrenStandOut(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(3, 5, "order");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> inspector.getAttributeWarningCount() == 1);
        assertEquals(List.of("id *"), inspector.getMissingChildChipTexts(), "id is required and missing");
        assertEquals(List.of("root"), inspector.getAncestorTexts());

        // a fitting value clears the warning
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setActiveXmlAttribute("count", "3"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> inspector.getAttributeWarningCount() == 0);
    }

    @Test
    void nillableElementGetsTheNilSwitch(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(4, 8, "amount");
        assertEquals(Boolean.FALSE, inspector.getNilState());
        assertEquals(List.of("root", "order"), inspector.getAncestorTexts());

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.setNilForTest(true));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText()
                .map(t -> t.contains("xsi:nil=\"true\"") && !t.contains("12.5")
                        && t.contains("xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""))
                .orElse(false));
        // one undo step brings value and attributes back
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.undoXml());
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText()
                .map(t -> t.contains("<amount>12.5</amount>") && !t.contains("xsi:nil")).orElse(false));
    }

    @Test
    void anEmptyElementOffersItsDefault(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(5, 8, "currency");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> inspector.getSchemaValueButtonText().contains("EUR"));
        assertNull(inspector.getNilState(), "currency is not nillable");
        WaitForAsyncUtils.waitForAsyncFx(2000, inspector::onUseSchemaValue);
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText()
                .map(t -> t.contains("<currency>EUR</currency>")).orElse(false));
    }

    @Test
    void theHeaderPathSelectsAnAncestor(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(4, 8, "amount");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.clickAncestorForTest("order"));
        // the caret moves first (a moment of the caret-only view), then the element is resolved
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> "order".equals(inspector.getNodeNameText())
                && List.of("root").equals(inspector.getAncestorTexts()));
    }
}
