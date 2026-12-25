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
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.html.HtmlIndexTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane for an HTML page: the element as the browser reads it, attributes and text
 * edited in the text, the connections, the page overview, the check while typing and a click in
 * the Preview.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorHtmlTest {

    private static final String PAGE = HtmlIndexTest.PAGE;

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
        Path file = dir.resolve("page.html");
        Files.writeString(file, PAGE);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("Orders")).orElse(false));
    }

    private void caret(String marker, String name) throws Exception {
        int caret = host.getActiveText().orElseThrow().indexOf(marker) + 2;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText()));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void anElementIsShownAndEditedInTheText(@TempDir Path dir) throws Exception {
        open(dir);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setActiveViewMode(ViewMode.TEXT));
        caret("<img", "img");
        assertEquals("/html/body/p/img", inspector.getXPathText());
        assertTrue(inspector.getMissingAttributeChips().contains("+ alt *"), inspector.getMissingAttributeChips().toString());
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS,
                // read on the FX thread: the check while typing rebuilds the list there
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, inspector::getProblemTexts).stream().anyMatch(t -> t.contains("alt")));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.clickMissingAttributeForTest("+ alt *"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("<img src=\"logo.png\" alt=\"\">"));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.commitAttributeForTest("alt", "Logo"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("<img src=\"logo.png\" alt=\"Logo\">"));

        caret("Orders", "h1");
        List<String> texts = inspector.getXsltTexts();
        assertTrue(texts.contains("Referenced by (1)"), texts.toString());
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-attributes-section") < ids.indexOf("inspector-xslt-section")
                && ids.indexOf("inspector-xslt-section") < ids.indexOf("inspector-value-section"), ids.toString());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.setJsonValueTextForTest("Orders & more"));
        WaitForAsyncUtils.waitForAsyncFx(2000, inspector::commitValueTextForTest);
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains(">Orders &amp; more</h1>"));
        assertTrue(host.getActiveText().orElse("").contains("<p>Total:&nbsp;12<br>"), "the rest stays as written");

        caret("<html", "html");
        assertTrue(inspector.getXsltTexts().contains("Report"), inspector.getXsltTexts().toString());
    }

    @Test
    void aClickInThePreviewSelectsTheElement(@TempDir Path dir) throws Exception {
        open(dir);
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.clickActivePreviewElement("q")));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> "input".equals(inspector.getNodeNameText()));
    }
}
