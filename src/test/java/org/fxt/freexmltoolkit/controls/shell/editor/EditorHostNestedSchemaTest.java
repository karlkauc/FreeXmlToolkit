package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * A schema whose components contain each other (UBL, SIRI, DocBook) offers its elements in the editor: the full
 * element tree does not fit into memory, so such a schema ran out of it (telemetry 3.6.0) or was bound without
 * IntelliSense.
 */
@ExtendWith(ApplicationExtension.class)
class EditorHostNestedSchemaTest {

    private EditorHost host;

    @Start
    void start(Stage stage) {
        ServiceRegistry.initialize();
        host = new EditorHost();
        stage.setScene(new Scene(host, 900, 600));
        stage.show();
    }

    @AfterEach
    void resetServices() {
        ServiceRegistry.reset();
    }

    @Test
    void typesThatContainEachOtherOfferTheirElements(@TempDir Path tmp) throws Exception {
        StringBuilder schema = new StringBuilder("<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
                + "<xs:element name=\"root\" type=\"T0\"/>");
        for (int type = 0; type < 14; type++) {
            schema.append("<xs:complexType name=\"T").append(type).append("\"><xs:sequence>");
            for (int child = 0; child < 14; child++) {
                schema.append("<xs:element name=\"e").append(child).append("\" type=\"T").append(child)
                        .append("\" minOccurs=\"0\"/>");
            }
            schema.append("</xs:sequence></xs:complexType>");
        }
        Path xsd = Files.writeString(tmp.resolve("nested.xsd"), schema.append("</xs:schema>"));
        Path xml = Files.writeString(tmp.resolve("doc.xml"), "<root><e3><e5/></e3></root>\n");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.openFile(xml.toFile()));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> host.getActiveDocument().isPresent());

        assertTrue(WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.setSchemaForActiveDocument(xsd.toFile()))
                .get(30, TimeUnit.SECONDS));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(5000,
                () -> host.resolveValidChildren("/root/e3/e5").size() == 14));

        EditorTab tab = WaitForAsyncUtils.waitForAsyncFx(5000, () -> (EditorTab) host.selectedTab());
        assertEquals("T5", ((XmlEditorView) tab.view).loadedSchemaData(xsd.toFile())
                .declarationsNamed("e5").getFirst().getElementType());
    }
}
