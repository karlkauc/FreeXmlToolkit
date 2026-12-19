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
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.fxt.freexmltoolkit.controls.shell.editor.XmlGridView;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.EntryHelperModel;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.TableEditOps;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** The grid's entry helpers (Siblings / Children / Values) in the Properties pane. */
@ExtendWith(ApplicationExtension.class)
class InspectorEntryHelpersTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="root">
                <xs:complexType>
                  <xs:sequence>
                    <xs:element name="alpha" type="xs:string"/>
                    <xs:element name="beta" type="xs:string" minOccurs="0" maxOccurs="unbounded"/>
                  </xs:sequence>
                </xs:complexType>
              </xs:element>
            </xs:schema>
            """;

    private EditorHost host;
    private InspectorPanel inspector;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        inspector = new InspectorPanel(host);
        stage.setScene(new Scene(new HBox(host, inspector), 1100, 700));
        stage.show();
    }

    @Test
    void siblingsAreListedWithStateAndInsertNextToTheSelection(@TempDir Path tmp) throws Exception {
        Path xsd = tmp.resolve("schema.xsd");
        Files.writeString(xsd, XSD);
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<root><alpha>a</alpha></root>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("alpha")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setSchemaForActiveDocument(xsd.toFile()))
                .get(30, TimeUnit.SECONDS);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setActiveViewMode(ViewMode.GRAPHIC);
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        XmlGridView grid = WaitForAsyncUtils.waitForAsyncFx(2000, () -> (XmlGridView) host.lookupAll("*").stream()
                .filter(n -> n instanceof XmlGridView).findFirst().orElseThrow());
        WaitForAsyncUtils.waitFor(12, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, host::hasActiveXmlEntryHelpers));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            grid.getContext().getSelectionModel().setSelectedNode(alpha(grid));
            return null;
        });

        WaitForAsyncUtils.waitFor(4, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.getSiblingChipTexts().size() == 2));
        // Same lists as the grid's Entry Helpers pane
        List<EntryHelperModel.Entry> siblings = WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.activeXmlEntryHelpers(EditorHost.EntryHelperList.SIBLINGS));
        assertEquals(List.of("alpha", "beta"), siblings.stream()
                .filter(e -> e.kind() == EntryHelperModel.Kind.ELEMENT).map(EntryHelperModel.Entry::name).toList());
        assertEquals(List.of("alpha *", "beta"), inspector.getSiblingChipTexts(), "required alpha is marked");
        assertEquals(List.of("alpha *"), inspector.getDisabledSiblingChipTexts(), "alpha (maxOccurs 1) is taken");

        EntryHelperModel.Entry beta = siblings.stream().filter(e -> "beta".equals(e.name())).findFirst().orElseThrow();
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.insertActiveXmlSibling(beta, TableEditOps.Placement.AFTER)));
        WaitForAsyncUtils.waitFor(4, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("<beta")).orElse(false));
        String text = host.getActiveText().orElseThrow();
        assertTrue(text.indexOf("<alpha") < text.indexOf("<beta"), "beta goes after alpha: " + text);
    }

    private static XmlElement alpha(XmlGridView grid) {
        return grid.getContext().getDocument().getRootElement().getChildElements().stream()
                .filter(e -> "alpha".equals(e.getName())).findFirst().orElseThrow();
    }
}
