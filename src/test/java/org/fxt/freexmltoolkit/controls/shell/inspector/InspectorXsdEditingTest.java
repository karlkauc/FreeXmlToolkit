package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane for XSD nodes: definition first and path / view settings last, the
 * regrouped DEFAULT &amp; FIXED / DERIVATION sections, drop-downs and checkboxes instead of free
 * text, DEFINITION rows for restrictions, lists, keys and notations, the node's problems, the
 * ancestor path and a header that names the relevant type.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorXsdEditingTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:notation name="gif" public="image/gif"/>
              <xs:element name="root">
                <xs:complexType>
                  <xs:sequence>
                    <xs:element name="item" maxOccurs="unbounded" block="extension">
                      <xs:complexType>
                        <xs:attribute name="id" type="xs:ID"/>
                      </xs:complexType>
                    </xs:element>
                    <xs:element ref="other"/>
                  </xs:sequence>
                </xs:complexType>
                <xs:key name="itemKey">
                  <xs:selector xpath="item"/>
                  <xs:field xpath="@id"/>
                </xs:key>
              </xs:element>
              <xs:element name="other" type="xs:string"/>
              <xs:simpleType name="Code">
                <xs:restriction base="xs:string">
                  <xs:maxLength value="3"/>
                </xs:restriction>
              </xs:simpleType>
              <xs:simpleType name="Codes">
                <xs:list itemType="Code"/>
              </xs:simpleType>
            </xs:schema>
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
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xsd));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("Codes")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setActiveViewMode(ViewMode.TEXT);
            return null;
        });
    }

    /** Text view: the caret on {@code marker} selects the node; waits for {@code kind}. */
    private void select(String marker, String kind) throws Exception {
        int caret = host.getActiveText().orElseThrow().indexOf(marker) + 2;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        // DOCUMENTATION shows for every model node, not for the read-only caret view of an unparsed text
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> kind.equals(inspector.getKindText())
                && inspector.getHeaderSubtitleText().startsWith(kind)
                && inspector.getVisibleSectionIds().contains("inspector-doc-section"));
        WaitForAsyncUtils.waitForFxEvents();
    }

    private String text() {
        return host.getActiveText().orElse("");
    }

    @Test
    void anElementShowsDefinitionFirstAndItsPathLast(@TempDir Path dir) throws Exception {
        open(dir);
        select("<xs:element name=\"item\"", "Element");
        List<String> ids = inspector.getVisibleSectionIds();
        int type = ids.indexOf("inspector-type-facets-section");
        int card = ids.indexOf("inspector-card-use-section");
        int derivation = ids.indexOf("inspector-derivation-section");
        int node = ids.indexOf("inspector-node-section");
        assertTrue(type >= 0 && card > type && derivation > card && node > derivation, ids.toString());
        assertEquals("inspector-display-settings", ids.get(ids.size() - 1), "view settings come last");
        assertEquals(List.of("schema", "root", "complexType", "sequence"), inspector.getAncestorTexts());

        // block is checkboxes: extension is set; ticking restriction writes both
        CheckBox extension = (CheckBox) inspector.sectionNodeForTest("inspector-block-extension");
        CheckBox restriction = (CheckBox) inspector.sectionNodeForTest("inspector-block-restriction");
        assertTrue(extension.isSelected());
        assertFalse(restriction.isSelected());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> restriction.setSelected(true));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("block=\"extension restriction\""));
        assertStaysOn("item", "Element");
        // only the changed attribute went into the text: layout, attribute order, no declaration added
        assertEquals(XSD.replace("block=\"extension\"", "block=\"extension restriction\""), text());
    }

    /** After an edit (the text is written back) the pane still shows the edited node. */
    private void assertStaysOn(String name, String kind) throws Exception {
        WaitForAsyncUtils.waitForFxEvents();
        Thread.sleep(400); // the caret mapping is debounced
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(name, inspector.getNodeNameText());
        assertEquals(kind, inspector.getKindText());
    }

    @Test
    void aReferenceIsPickedFromTheGlobalElements(@TempDir Path dir) throws Exception {
        open(dir);
        select("<xs:element ref=\"other\"", "Element");
        assertEquals("Element · ref other", inspector.getHeaderSubtitleText());
        @SuppressWarnings("unchecked")
        ComboBox<String> ref = (ComboBox<String>) inspector.sectionNodeForTest("inspector-ref");
        assertTrue(ref.getItems().containsAll(List.of("other", "root")), ref.getItems().toString());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            ref.getEditor().setText("root");
            ref.fireEvent(new javafx.event.ActionEvent());
        });
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("<xs:element ref=\"root\""));
    }

    @Test
    void definitionRowsEditRestrictionsListsKeysAndNotations(@TempDir Path dir) throws Exception {
        open(dir);
        select("<xs:restriction", "Restriction");
        assertEquals("Restriction · xs:string", inspector.getHeaderSubtitleText());
        assertEquals(List.of("Base"), inspector.getDefinitionLabels());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.editDefinitionForTest("Base", "xs:token"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("<xs:restriction base=\"xs:token\""));
        assertStaysOn("restriction", "Restriction");

        select("<xs:list", "List");
        assertEquals(List.of("Item type"), inspector.getDefinitionLabels());

        select("<xs:key", "Key");
        assertEquals(List.of("Selector", "Fields (one per line)"), inspector.getDefinitionLabels());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.editDefinitionForTest("Selector", "./item"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("<xs:selector xpath=\"./item\""));

        select("<xs:notation", "Notation");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.editDefinitionForTest("Public ID", "image/png"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("public=\"image/png\""));
        // one undo step brings it back
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.undoActive());
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("public=\"image/gif\""));
    }

    @Test
    void aSimpleTypeIsMadeFinalAndProblemsShowAtTheNode(@TempDir Path dir) throws Exception {
        open(dir);
        select("<xs:simpleType name=\"Code\"", "Simple type");
        CheckBox all = (CheckBox) inspector.sectionNodeForTest("inspector-final-all");
        assertTrue(all.isVisible());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> all.setSelected(true));
        try {
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("final=\"#all\""));
        } catch (java.util.concurrent.TimeoutException e) {
            fail("no final in:\n" + text());
        }

        // the edit rewrote the text (2-space indentation becomes the serializer's): the pane stays on the type
        WaitForAsyncUtils.waitForFxEvents();
        Thread.sleep(400); // the caret mapping is debounced
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals("Code", inspector.getNodeNameText());
        assertEquals("Simple type", inspector.getKindText());
        int line = text().lines().toList().indexOf(text().lines().filter(l -> l.contains("name=\"Code\"")).findFirst().orElseThrow()) + 1;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setActiveProblems(List.of(
                new ValidationProblem("XSD", "error", line, "something about Code"),
                new ValidationProblem("XSD", "error", 1, "elsewhere"))));
        try {
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                    () -> inspector.getProblemTexts().equals(List.of("something about Code")));
        } catch (java.util.concurrent.TimeoutException e) {
            fail("line=" + line + " kind=" + inspector.getKindText() + " name=" + inspector.getNodeNameText()
                    + " problems=" + inspector.getProblemTexts() + "\n" + text());
        }
    }
}
