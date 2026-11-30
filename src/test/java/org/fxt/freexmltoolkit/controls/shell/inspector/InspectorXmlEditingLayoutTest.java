package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane of an XML element is laid out for editing the document: PROBLEMS, VALUE,
 * ATTRIBUTES and CHILDREN &amp; SIBLINGS come first, the node path and the schema declaration last;
 * a value from a fixed set is picked from a drop-down, the check follows the typing, and the
 * expanded state of a section is remembered.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorXmlEditingLayoutTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="root">
                <xs:complexType>
                  <xs:sequence>
                    <xs:element name="item" maxOccurs="unbounded">
                      <xs:complexType>
                        <xs:sequence>
                          <xs:element name="size">
                            <xs:simpleType>
                              <xs:restriction base="xs:string">
                                <xs:enumeration value="S"/>
                                <xs:enumeration value="M"/>
                                <xs:enumeration value="L"/>
                              </xs:restriction>
                            </xs:simpleType>
                          </xs:element>
                          <xs:element name="active" type="xs:boolean"/>
                          <xs:element name="code">
                            <xs:simpleType>
                              <xs:restriction base="xs:string">
                                <xs:maxLength value="3"/>
                              </xs:restriction>
                            </xs:simpleType>
                          </xs:element>
                        </xs:sequence>
                        <xs:attribute name="id" type="xs:string"/>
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
              <item id="a">
                <size>M</size>
                <active>true</active>
                <code>AB</code>
              </item>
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
        Path xsd = dir.resolve("e.xsd");
        Files.writeString(xsd, XSD);
        Path xml = dir.resolve("e.xml");
        Files.writeString(xml, XML);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("<code>")).orElse(false));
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
    void editingSectionsComeBeforeTheSchemaDeclaration(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(3, 5, "item");

        List<String> ids = inspector.getVisibleSectionIds();
        int attributes = ids.indexOf("inspector-attributes-section");
        int structure = ids.indexOf("inspector-structure-section");
        int node = ids.indexOf("inspector-node-section");
        int type = ids.indexOf("inspector-type-facets-section");
        assertTrue(attributes >= 0 && structure > attributes && node > structure && type > node, ids.toString());
        // an element with child elements: no Value field, but a note why
        assertTrue(inspector.getChildContentHintText().contains("3"), inspector.getChildContentHintText());
        assertTrue(ids.contains("inspector-value-section"), ids.toString());
        assertFalse(inspector.isXmlTextVisible());
    }

    @Test
    void enumerationAndBooleanValuesArePicked(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(4, 8, "size");
        assertTrue(inspector.isValueChoiceShown());
        assertEquals(List.of("S", "M", "L"), inspector.getValueChoices());
        assertEquals(0, inspector.getExampleValueCount(), "the drop-down offers the enumeration, no chips repeat it");
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-value-section") < ids.indexOf("inspector-node-section"), ids.toString());

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.pickValueForTest("L"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("<size>L</size>")).orElse(false));

        caretTo(5, 8, "active");
        assertTrue(inspector.isValueChoiceShown());
        assertEquals(List.of("true", "false"), inspector.getValueChoices());
    }

    @Test
    void theValueCheckFollowsTheTyping(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(6, 8, "code");
        assertFalse(inspector.isValueChoiceShown());
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, inspector::isValueCheckOk);

        // typed, not yet committed: the check already warns
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.setJsonValueTextForTest("ABCDE"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> !inspector.isValueCheckOk());
        assertTrue(host.getActiveText().orElse("").contains("<code>AB</code>"), "nothing committed yet");
    }

    @Test
    void problemsOfTheElementAreShownFirst(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(6, 8, "code");
        assertFalse(inspector.getVisibleSectionIds().contains("inspector-problems-section"));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setActiveProblems(List.of(
                new ValidationProblem("XSD", "error", 6, "cvc-maxLength-valid: too long"),
                new ValidationProblem("XSD", "error", 4, "elsewhere"))));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> inspector.getVisibleSectionIds().contains("inspector-problems-section"));
        assertEquals(List.of("cvc-maxLength-valid: too long"), inspector.getProblemTexts());
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-problems-section") < ids.indexOf("inspector-value-section"), ids.toString());

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setActiveProblems(List.of()));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> !inspector.getVisibleSectionIds().contains("inspector-problems-section"));
    }

    @Test
    void theExpandedStateOfASectionIsRemembered() throws Exception {
        PropertiesService properties = ServiceRegistry.get(PropertiesService.class);
        String key = "inspector.section.inspector-attributes-section.expanded";
        try {
            TitledPane attributes = (TitledPane) inspector.lookup("#inspector-attributes-section");
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> attributes.setExpanded(false));
            assertEquals("false", properties.get(key));

            InspectorPanel second = WaitForAsyncUtils.waitForAsyncFx(2000, () -> new InspectorPanel(host));
            assertFalse(second.isSectionExpanded("inspector-attributes-section"));
        } finally {
            properties.set(key, "true");
        }
    }
}
