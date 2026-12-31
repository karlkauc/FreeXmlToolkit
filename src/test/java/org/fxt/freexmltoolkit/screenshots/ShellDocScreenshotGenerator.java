package org.fxt.freexmltoolkit.screenshots;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import javafx.embed.swing.SwingFXUtils;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.Activity;
import org.fxt.freexmltoolkit.controls.shell.UnifiedShellView;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Generates the <strong>Unified Shell</strong> documentation screenshots into
 * {@code docs/img/} (file names {@code unified-shell-*.png}).
 *
 * <p>Loads the Unified Shell FXML ({@code tab_unified_shell.fxml}) directly — the same root
 * {@code FxtGui} boots into — then drives the shell's activities and editor view modes and
 * writes a JavaFX {@code snapshot} of the shell node for each. This uses node snapshots so it
 * works with software rendering and captures the shell content cleanly.
 *
 * <p>Run via the dedicated {@code docScreenshots} Gradle task on a real display:
 * <pre>{@code
 * xvfb-run -a -s "-screen 0 1680x1050x24" ./gradlew docScreenshots
 * }</pre>
 */
@ExtendWith(ApplicationExtension.class)
class ShellDocScreenshotGenerator {

    private static final File EXAMPLES = DocFiles.examples();
    private static final File IMG_DIR = new File("docs/img");

    private Parent root;
    private UnifiedShellView shell;
    private final org.testfx.api.FxRobot robot = new org.testfx.api.FxRobot();

    @Start
    void start(Stage stage) throws Exception {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        // The one-time FundsXML hint would sit above the editor in every later image.
        org.fxt.freexmltoolkit.di.ServiceRegistry.get(org.fxt.freexmltoolkit.service.PropertiesService.class)
                .set(org.fxt.freexmltoolkit.controls.shell.editor.FundsXmlHint.SHOWN_KEY, "true");
        org.fxt.freexmltoolkit.controls.v2.view.XsdTypeIconPaths.registerAll();
        // The bundled fonts, as the application loads them (else the shots fall back to a system font).
        for (String font : new String[]{"Inter-Regular", "Inter-Medium", "Inter-SemiBold", "Inter-Bold",
                "JetBrainsMono-Regular", "JetBrainsMono-Medium", "JetBrainsMono-Bold"}) {
            javafx.scene.text.Font.loadFont(getClass().getResourceAsStream("/css/fonts/" + font + ".ttf"), 10);
        }
        // A schema cache of its own with one example entry (no local paths of the machine in the Cache tab).
        Path cacheDir = DocFiles.work("schema-cache");
        var cache = new org.fxt.freexmltoolkit.service.SchemaResourceCache(cacheDir.resolve("cache"));
        Path cached = cache.getCacheDirectory().resolve("abc123.xsd");
        Files.createDirectories(cached.getParent());
        Files.writeString(cached, """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:example:orders">
                  <xs:element name="order" type="xs:string"/>
                </xs:schema>
                """);
        cache.getCacheIndex().addOrUpdateEntry(org.fxt.freexmltoolkit.service.SchemaCacheEntry.builder()
                .localFilename("abc123.xsd").remoteUrl("https://example.org/orders.xsd")
                .downloadTimestamp(java.time.Instant.now()).fileSizeBytes(Files.size(cached)).build());
        cache.saveIndex();
        org.fxt.freexmltoolkit.di.ServiceRegistry.register(org.fxt.freexmltoolkit.service.SchemaResourceCache.class, cache);
        // A small offline SchemaStore catalog for the Schema Library's SchemaStore tab (nothing is downloaded).
        Path catalog = DocFiles.work("schemastore").resolve("catalog.json");
        Files.writeString(catalog, """
                {"schemas": [
                  {"name": "GitHub Workflow", "fileMatch": [".github/workflows/*.yml", ".github/workflows/*.yaml"],
                   "url": "https://www.schemastore.org/github-workflow.json"},
                  {"name": "Docker Compose", "fileMatch": ["docker-compose.yml", "compose.yaml"],
                   "url": "https://www.schemastore.org/compose-spec.json"},
                  {"name": "package.json", "fileMatch": ["package.json"],
                   "url": "https://www.schemastore.org/package.json"}
                ]}
                """);
        org.fxt.freexmltoolkit.service.schemastore.SchemaStoreCatalog.setShared(
                new org.fxt.freexmltoolkit.service.schemastore.SchemaStoreCatalog(catalog, uri -> {
                    throw new java.io.IOException("offline");
                }));
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/pages/tab_unified_shell.fxml"));
        root = loader.load();
        stage.setScene(new Scene(root, 1680, 1000));
        stage.setX(0);
        stage.setY(0);
        stage.show();
    }

    @Test
    void generateShellScreenshots() throws Exception {
        IMG_DIR.mkdirs();

        // The app boots into the shell.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> root.lookup(".fxt-shell") != null);
        shell = (UnifiedShellView) root.lookup(".fxt-shell");
        EditorHost host = shell.getEditorHost();
        settle();

        // --- Welcome on a first start: task list, "Open an Example", no empty counters ---
        shot("unified-shell-welcome");

        // --- The one-time FundsXML hint (extension off, FundsXML document opened) ---
        File fundsHintSample = new File(EXAMPLES, "xml/FundsXML4_Equity_Fund.xml");
        if (fundsHintSample.exists()) {
            var props = org.fxt.freexmltoolkit.di.ServiceRegistry.get(
                    org.fxt.freexmltoolkit.service.PropertiesService.class);
            props.set(org.fxt.freexmltoolkit.controls.shell.editor.FundsXmlHint.SHOWN_KEY, "false");
            onFx(() -> host.openFile(fundsHintSample.toPath()));
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> root.lookup("#fundsxml-hint") != null);
            settle();
            shot("unified-shell-fundsxml-hint");
            onFx(() -> ((javafx.scene.control.ButtonBase) root.lookup("#fundsxml-hint-dismiss")).fire());
            onFx(host::closeActiveTab);
            settle();
        }

        // --- Overview: an XML document open (Explorer + Text editor + inspector) ---
        File xml = new File(EXAMPLES, "xml/context-sensitive-demo.xml");
        if (xml.exists()) {
            onFx(() -> host.openFile(xml.toPath()));
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                    () -> host.getActiveText().map(t -> !t.isBlank()).orElse(false));
            settle();
            shot("unified-shell-overview");
            // Dark-theme counterpart (workflow colours + dark XML text view), same scene state.
            darkShot("unified-shell-overview-dark");
        }

        // --- Properties inspector (Figma 33:2): a schema-bound FundsXML leaf element, caret in Text ---
        File inspectorXml = DocFiles.copyOf("src/test/resources/FundsXML_306.xml");
        File inspectorXsd = DocFiles.copyOf("src/test/resources/FundsXML_306.xsd");
        if (inspectorXml.exists() && inspectorXsd.exists()) {
            onFx(() -> host.openFile(inspectorXml.toPath()));
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                    () -> host.getActiveText().map(t -> t.contains("TypeOfDataSupplier")).orElse(false));
            onFx(() -> host.setSchemaForActiveDocument(inspectorXsd));
            settle(4000);
            // Line 13: <TypeOfDataSupplier> — an enumeration, so the value check and chips show.
            onFx(() -> host.goToLine(13, 30));
            settle(1500);
            shot("unified-shell-inspector");
            darkShot("unified-shell-inspector-dark");
            onFx(host::closeActiveTab);
            settle();
        }

        // --- XSD in the Graphic view (Schema activity) ---
        File xsd = new File(EXAMPLES, "xsd/context-sensitive-demo.xsd");
        if (xsd.exists()) {
            onFx(() -> host.openFile(xsd.toPath()));
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                    () -> host.getActiveText().map(t -> t.contains("schema")).orElse(false));
            onFx(() -> shell.getSelectionModel().select(Activity.SCHEMA));
            settle();
            shot("unified-shell-type-library");
            onFx(() -> host.setActiveViewMode(ViewMode.TREE));
            settle();
            shot("unified-shell-schema-tree");
            onFx(() -> host.setActiveViewMode(ViewMode.TEXT));
            settle();
            shot("unified-shell-schema-text");

            // --- Flatten Schema options dialog over the open schema. The dialog is a
            // separate top-level window, so capture the real screen (like the
            // IntelliSense popup shot) instead of an FX node snapshot.
            var flattenDialog = new java.util.concurrent.atomic.AtomicReference<
                    org.fxt.freexmltoolkit.controls.shell.editor.FlattenOptionsDialog>();
            onFx(() -> {
                var dialog = new org.fxt.freexmltoolkit.controls.shell.editor.FlattenOptionsDialog(
                        host.getActiveDocument().map(
                                org.fxt.freexmltoolkit.controls.shell.editor.OpenDocument::getPath).orElse(null));
                dialog.initOwner(shell.getScene().getWindow());
                dialog.show();
                flattenDialog.set(dialog);
            });
            settle(700);
            try {
                shotScreen("unified-shell-flatten-options");
            } catch (Exception e) {
                System.out.println("[shell-screenshot] flatten dialog capture failed: " + e);
            }
            onFx(() -> flattenDialog.get().close());
            settle();

            // Schema Analysis (statistics, quality, constraints, XPath) opens as an
            // in-shell tool tab; drive the Schema panel's tool button directly.
            onFx(() -> {
                var panel = shell.lookup(".fxt-schema-panel");
                if (panel instanceof org.fxt.freexmltoolkit.controls.shell.editor.TypeLibraryPanel library) {
                    library.analyzeActive();
                }
            });
            settle(900);
            for (int i = 0; i < 40; i++) {
                var done = new java.util.concurrent.atomic.AtomicBoolean();
                onFx(() -> done.set(shell.lookup("#analysis-status") instanceof javafx.scene.control.Label l
                        && l.getText().startsWith("Analyzed")));
                if (done.get()) {
                    break;
                }
                settle(250);
            }
            settle(600);
            shot("unified-shell-schema-statistics");
            // Close the analysis tab so the activity shots below show a document, not the report.
            onFx(host::closeActiveTab);
            settle();
        }

        // The activity panels below work on the XML document: bring it to the front.
        if (xml.exists()) {
            onFx(() -> host.openFile(xml.toPath()));
            settle();
        }

        // --- Activity panels (selecting the activity shows its side panel) ---
        onFx(() -> shell.getSelectionModel().select(Activity.VALIDATION));
        settle();
        shot("unified-shell-validation");
        darkShot("unified-shell-validation-dark");

        onFx(() -> shell.getSelectionModel().select(Activity.TRANSFORM));
        settle();
        shot("unified-shell-transform");

        // --- Transform: browsing XSLT/XML favorites with ◀/▶ (auto-running each step) ---
        // Establish a stylesheet browse list (a folder of data-quality checks) and an input
        // browse list (FundsXML samples), select the first of each so the ◀/▶ controls and the
        // "i / n" position labels appear, then auto-run produces a result in the output dock.
        File checkXslt = new File(EXAMPLES, "xslt/Check_FundsXML_File.xslt");
        File fundsXml = new File(EXAMPLES, "xml/FundsXML_422_Bond_Fund.xml");
        if (checkXslt.exists() && fundsXml.exists()
                && shell.lookup(".fxt-transform-panel")
                        instanceof org.fxt.freexmltoolkit.controls.shell.editor.TransformPanel transformPanel) {
            var dqChecks = java.util.List.of(
                    checkXslt,
                    new File(EXAMPLES, "xslt/FundsXML_Structure_Check.xslt"),
                    new File(EXAMPLES, "xslt/Basic_Checks.xslt"));
            var inputs = java.util.List.of(
                    fundsXml,
                    new File(EXAMPLES, "xml/context-sensitive-demo.xml"));
            onFx(() -> {
                transformPanel.selectInput(inputs, inputs.getFirst());
                transformPanel.selectXslt(dqChecks, dqChecks.getFirst());
            });
            settle(2500); // let the auto-run transform complete and render its result
            shot("unified-shell-transform-favorites");
        }

        // The pages below fill the main area: close the OUTPUT dock the transform scenes left open.
        onFx(this::hideOutputDock);
        settle();
        if (checkXslt.exists() && fundsXml.exists()) {
            captureXsltBlocks(host, checkXslt, fundsXml);
        }
        onFx(() -> shell.getSelectionModel().select(Activity.SIGNATURE));
        settle();
        shot("unified-shell-signature");

        // --- Schema Library activity: Mappings, Catalogs, SchemaStore and Cache tabs ---
        try {
            onFx(() -> shell.getSelectionModel().select(Activity.SCHEMA_LIBRARY));
            settle();
            shot("unified-shell-schema-library-mappings");
            javafx.scene.control.TabPane libraryTabs =
                    (javafx.scene.control.TabPane) shell.lookup("#schema-library-tabs");
            if (libraryTabs != null) {
                onFx(() -> libraryTabs.getSelectionModel().select(1));
                settle();
                shot("unified-shell-schema-library-catalogs");
                // SchemaStore tab: switched on (catalog above), a file name tried
                onFx(() -> {
                    libraryTabs.getSelectionModel().select(2);
                    if (shell.lookup("#library-schemastore-enabled") instanceof javafx.scene.control.CheckBox enabled) {
                        enabled.setSelected(true);
                    }
                    if (shell.lookup("#library-schemastore-try") instanceof javafx.scene.control.TextField tryName) {
                        tryName.setText(".github/workflows/build.yml");
                    }
                });
                settle(600);
                shot("unified-shell-schema-library-schemastore");
                onFx(() -> {
                    if (shell.lookup("#library-schemastore-enabled") instanceof javafx.scene.control.CheckBox enabled) {
                        enabled.setSelected(false);
                    }
                });
                onFx(() -> libraryTabs.getSelectionModel().select(3));
                settle(600); // let the cache tab load
                shot("unified-shell-schema-library-cache");
            }
        } catch (Exception e) {
            System.out.println("[shell-screenshot] Schema Library scenes failed: " + e);
        }
        darkShot("unified-shell-schema-library-dark");

        // --- Settings page (grouped cards, section list with search, save bar) ---
        onFx(() -> shell.getSelectionModel().select(Activity.SETTINGS));
        settle(600);
        shot("unified-shell-settings");
        darkShot("unified-shell-settings-dark");

        // --- Signature page in the dark theme ---
        onFx(() -> shell.getSelectionModel().select(Activity.SIGNATURE));
        settle();
        darkShot("unified-shell-signature-dark");

        // --- Help menu under the header's ? button (a popup: capture the whole screen) ---
        onFx(() -> shell.getSelectionModel().select(Activity.EXPLORER));
        settle();
        onFx(shell::showHelpMenu);
        settle(400);
        shotScreen("unified-shell-help-menu");
        onFx(shell::showHelpMenu);
        settle();

        // --- JSON document in the Tree view ---
        Path json = DocFiles.work("json").resolve("sample.json");
        Files.writeString(json, """
                {
                  "fund": {
                    "id": "XAM",
                    "name": "Example Fund",
                    "active": true,
                    "nav": 123.45,
                    "manager": null,
                    "positions": [
                      {"isin": "DE0001234567", "name": "Bond A", "amount": 1000},
                      {"isin": "US0009876543", "name": "Share B", "amount": 250},
                      {"isin": "AT0005550005", "name": "Fund C", "amount": 75}
                    ],
                    "tags": ["equity", "bond"]
                  }
                }
                """);
        json.toFile().deleteOnExit();
        onFx(() -> host.openFile(json));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("fund")).orElse(false));
        onFx(() -> host.setActiveViewMode(ViewMode.TREE));
        settle();
        shot("unified-shell-json-tree");

        // --- The same JSON document in the Graphic (grid) view ---
        onFx(() -> host.setActiveViewMode(ViewMode.GRAPHIC));
        settle();
        onFx(() -> host.lookupAll("*").stream()
                .filter(n -> n instanceof org.fxt.freexmltoolkit.controls.shell.editor.JsonGridView)
                .map(n -> ((org.fxt.freexmltoolkit.controls.shell.editor.JsonGridView) n).getCanvasView())
                .filter(java.util.Objects::nonNull)
                .findFirst().ifPresent(canvas -> canvas.expandAll()));
        settle();
        shot("unified-shell-json-grid");

        // --- HTML document rendered in the read-only Preview view (the default for HTML) ---
        Path html = DocFiles.work("html").resolve("report.html");
        Files.writeString(html, """
                <!DOCTYPE html>
                <html>
                <head>
                <meta charset="UTF-8">
                <title>Fund Validation Report</title>
                <style>
                  body { font-family: sans-serif; margin: 2em; color: #212529; }
                  h1 { color: #1373d9; border-bottom: 2px solid #1373d9; padding-bottom: .3em; }
                  table { border-collapse: collapse; margin-top: 1em; }
                  th, td { border: 1px solid #dee2e6; padding: .45em .9em; text-align: left; }
                  th { background: #eef4fb; }
                  .ok { color: #28a745; font-weight: bold; }
                  .warn { color: #e8590c; font-weight: bold; }
                </style>
                </head>
                <body>
                <h1>Fund Validation Report</h1>
                <p>Generated by <em>Check_FundsXML_File.xslt</em> — 4 rules evaluated.</p>
                <table>
                  <tr><th>Rule</th><th>Scope</th><th>Result</th></tr>
                  <tr><td>NAV reconciliation</td><td>Fund XAM_FUND_1</td><td class="ok">PASS</td></tr>
                  <tr><td>Position totals</td><td>42 positions</td><td class="ok">PASS</td></tr>
                  <tr><td>Currency codes</td><td>ISO 4217</td><td class="ok">PASS</td></tr>
                  <tr><td>Missing ISINs</td><td>2 positions</td><td class="warn">WARNING</td></tr>
                </table>
                </body>
                </html>
                """);
        html.toFile().deleteOnExit();
        onFx(() -> {
            shell.getSelectionModel().select(Activity.EXPLORER);
            host.transformOutputPanel().hide(); // drop the transform scene's leftover result
            host.openFile(html); // HTML opens in the Preview view by default
        });
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("Validation Report")).orElse(false));
        settle(1500); // give the WebView time to render the loaded content
        shot("unified-shell-html-preview");

        // --- Query Console docked at the bottom (XPath/XQuery against the open document) ---
        // Captured via a real screen grab (java.awt.Robot) so the IntelliSense completion
        // popup — a separate top-level window that an FX node snapshot cannot include — is
        // visible in the screenshot.
        if (xml.exists()) {
            onFx(() -> shell.getSelectionModel().select(Activity.EXPLORER));
            onFx(() -> host.openFile(xml.toPath()));
            settle();
            onFx(() -> host.setActiveViewMode(ViewMode.TEXT));
            onFx(shell::toggleQueryConsole);
            settle(600);
            try {
                // Run a query first so the RESULTS pane shows syntax-highlighted XML
                // (the sample document uses a default namespace, hence the XPath 3.0
                // wildcard-namespace form). Escape closes the completion popup that
                // opens while typing, so Ctrl+Enter reaches the run filter.
                Node xpathInput = robot.lookup(".fxt-query-input").match(Node::isVisible).query();
                robot.clickOn(xpathInput);
                settle(200);
                robot.write("//*:menuItem");
                // Esc only while the popup shows: with no popup, Esc closes the console.
                if (robot.lookup(".intellisense-list").tryQuery().isPresent()) {
                    robot.push(javafx.scene.input.KeyCode.ESCAPE);
                }
                robot.push(javafx.scene.input.KeyCode.CONTROL, javafx.scene.input.KeyCode.ENTER);
                org.fxmisc.richtext.CodeArea results =
                        robot.lookup(".fxt-query-results").queryAs(org.fxmisc.richtext.CodeArea.class);
                WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                        () -> results.getText().contains("<menuItem"));
                settle(300);
                // Then type '/' (appending to the expression) to open the completion popup.
                robot.clickOn(xpathInput);
                settle(200);
                robot.write("/");
                // Wait until the popup has rendered as a real window.
                WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                        () -> robot.lookup(".intellisense-list").tryQuery().isPresent());
                settle(500);
                shotScreen("unified-shell-query-console");
                robot.push(javafx.scene.input.KeyCode.ESCAPE);
            } catch (Exception e) {
                System.out.println("[shell-screenshot] IntelliSense popup capture failed, "
                        + "falling back to a node snapshot: " + e);
                shot("unified-shell-query-console");
            }
            settle();
            onFx(shell::closeQueryConsole); // hide again so later shots are unaffected
            settle();
        }

        // --- A real-world schema in the Graphic view, one card selected so the
        // Properties inspector shows what it offers (FundsXML4: ControlData/DataSupplier) ---
        File fundsXsd = new File(EXAMPLES, "xsd/FundsXML4.xsd");
        if (fundsXsd.exists()) {
            onFx(() -> shell.getSelectionModel().select(Activity.SCHEMA));
            onFx(() -> host.openFile(fundsXsd.toPath()));
            WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS,
                    () -> host.getActiveText().map(t -> t.contains("FundsXML4")).orElse(false));
            onFx(() -> host.setActiveViewMode(ViewMode.GRAPHIC));
            WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> host.getActiveSchema().isPresent());
            settle(1500);
            var schema = host.getActiveSchema().orElseThrow();
            var root = namedElement(schema, "FundsXML4");
            var controlData = namedElement(root, "ControlData");
            var controlDataType = schema.getChildren().stream()
                    .filter(n -> n instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdComplexType
                            && "ControlDataType".equals(n.getName()))
                    .findFirst().orElseThrow();
            var dataSupplier = namedElement(controlDataType, "DataSupplier");
            onFx(() -> host.revealPathInActiveGraph(List.of(root, controlData, dataSupplier)));
            settle(1500);
            shot("unified-shell-schema-graphic");
            onFx(host::closeActiveTab);
            settle();
        }

        // --- A schema with a file that cannot be loaded: warning bar, placeholder and group cards ---
        var missingInclude = DocFiles.work("missing-include").resolve("order.xsd");
        java.nio.file.Files.writeString(missingInclude, """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
                  <xs:include schemaLocation="common-types.xsd"/>
                  <xs:element name="order">
                    <xs:complexType>
                      <xs:sequence>
                        <xs:group ref="OrderHeader"/>
                        <xs:element name="customer" type="Customer"/>
                        <xs:element name="note" type="xs:string" minOccurs="0"/>
                      </xs:sequence>
                      <xs:attributeGroup ref="AuditInfo"/>
                    </xs:complexType>
                  </xs:element>
                  <xs:group name="OrderHeader">
                    <xs:sequence>
                      <xs:element name="number" type="xs:string"/>
                      <xs:element name="date" type="xs:date"/>
                    </xs:sequence>
                  </xs:group>
                  <xs:attributeGroup name="AuditInfo">
                    <xs:attribute name="createdBy" type="xs:string"/>
                  </xs:attributeGroup>
                </xs:schema>
                """);
        onFx(() -> host.openFile(missingInclude));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("OrderHeader")).orElse(false));
        onFx(() -> host.setActiveViewMode(ViewMode.GRAPHIC));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> host.getActiveSchema().isPresent());
        settle(1500);
        shot("unified-shell-schema-missing-include");
        onFx(host::closeActiveTab);
        settle();

        // --- Named types in frames: the content of a named complex type (and the base of an
        // extension) is framed and read-only; a framed node is selected, so the Inspector
        // shows the lock note with "Edit type" ---
        var typeFrames = DocFiles.work("type-frames").resolve("office.xsd");
        java.nio.file.Files.writeString(typeFrames, """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
                  <xs:element name="Office">
                    <xs:complexType>
                      <xs:sequence>
                        <xs:element name="Name" type="xs:string"/>
                        <xs:element name="Address_EU" type="EU-Address"/>
                        <xs:element name="Branch" type="Branch-Address" minOccurs="0"/>
                        <xs:element name="Phone" type="xs:string"/>
                      </xs:sequence>
                    </xs:complexType>
                  </xs:element>
                  <xs:complexType name="EU-Address">
                    <xs:sequence>
                      <xs:element name="name" type="xs:string" minOccurs="0"/>
                      <xs:element name="street" type="xs:string"/>
                      <xs:element name="city" type="xs:string"/>
                    </xs:sequence>
                    <xs:attribute name="country" type="xs:string"/>
                  </xs:complexType>
                  <xs:complexType name="Branch-Address">
                    <xs:complexContent>
                      <xs:extension base="EU-Address">
                        <xs:sequence>
                          <xs:element name="postcode" type="xs:string"/>
                        </xs:sequence>
                      </xs:extension>
                    </xs:complexContent>
                  </xs:complexType>
                </xs:schema>
                """);
        onFx(() -> shell.getSelectionModel().select(Activity.SCHEMA));
        onFx(() -> host.openFile(typeFrames));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("EU-Address")).orElse(false));
        onFx(() -> host.setActiveViewMode(ViewMode.GRAPHIC));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> host.getActiveSchema().isPresent());
        settle(1500);
        {
            var schema = host.getActiveSchema().orElseThrow();
            var office = namedElement(schema, "Office");
            var addressEu = namedElement(office, "Address_EU");
            var euAddress = schema.getChildren().stream()
                    .filter(n -> n instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdComplexType
                            && "EU-Address".equals(n.getName()))
                    .findFirst().orElseThrow();
            var street = namedElement(euAddress, "street");
            onFx(() -> host.revealPathInActiveGraph(List.of(office, addressEu, street)));
        }
        settle(1500);
        shot("unified-shell-schema-type-frames");
        darkShot("unified-shell-schema-type-frames-dark");
        onFx(host::closeActiveTab);
        settle();

        // --- XML document in the Grid view ---
        if (xml.exists()) {
            onFx(() -> shell.getSelectionModel().select(Activity.EXPLORER));
            onFx(() -> host.openFile(xml.toPath())); // re-selects the already-open XML tab
            settle();
            onFx(() -> host.setActiveViewMode(ViewMode.GRAPHIC));
            settle();
            // Unfold everything so the embedded grids and wrapped values are visible. Other
            // (inactive) grid tabs carry the same button id, so fire every one of them.
            onFx(() -> host.lookupAll("#grid-expand-all").forEach(n -> {
                if (n instanceof javafx.scene.control.Button expandAll) {
                    expandAll.fire();
                }
            }));
            settle();
            shot("unified-shell-xml-grid");
        }

        // --- Query document with the Target dropdown open + a run result in OUTPUT ---
        // Captured as a real screen grab: the dropdown's popup is a separate window
        // that an FX node snapshot cannot include.
        File fundsSample = new File(EXAMPLES, "xml/FundsXML4_Equity_Fund.xml");
        File xquery = new File(EXAMPLES, "xquery/12-positions-csv-export.xq");
        if (fundsSample.exists() && xquery.exists()) {
            onFx(() -> shell.getSelectionModel().select(Activity.EXPLORER));
            onFx(() -> host.openFile(fundsSample.toPath()));
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                    () -> host.getActiveText().map(t -> t.contains("FundsXML4")).orElse(false));
            onFx(() -> host.openFile(xquery.toPath()));
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                    () -> host.getActiveText().map(t -> t.contains("xquery version")).orElse(false));
            settle();
            onFx(shell::onRunQuery); // Automatic target = the FundsXML document
            WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS,
                    () -> host.transformOutputPanel().getOutputText() != null
                            && host.transformOutputPanel().getOutputText().contains("FundISIN"));
            settle(500);
            try {
                Node targetButton = robot.lookup("#doc-query-target").match(Node::isVisible).query();
                robot.clickOn(targetButton);
                settle(600);
                shotScreen("unified-shell-query-target");
                robot.push(javafx.scene.input.KeyCode.ESCAPE);
            } catch (Exception e) {
                System.out.println("[shell-screenshot] Target dropdown capture failed, "
                        + "falling back to a node snapshot: " + e);
                shot("unified-shell-query-target");
            }
            settle();
        }

        // --- XProc pipeline with its CSV result in the OUTPUT panel ---
        File pipeline = new File(EXAMPLES, "xproc/03-positions-csv.xpl");
        if (fundsSample.exists() && pipeline.exists()) {
            onFx(() -> host.openFile(pipeline.toPath()));
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                    () -> host.getActiveText().map(t -> t.contains("declare-step")).orElse(false));
            settle();
            onFx(() -> host.transformOutputPanel().hide()); // drop the previous query result
            onFx(shell::onRunPipeline); // Automatic target = the FundsXML document
            WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS,
                    () -> host.transformOutputPanel().getOutputText() != null
                            && host.transformOutputPanel().getOutputText().contains("FundISIN"));
            settle(500);
            shot("unified-shell-xproc-pipeline");
        }

        // --- FundsXML activity panel + Welcome quick-access row (last: closes all tabs) ---
        captureFundsXmlScenes(host);
    }

    /**
     * Captures the FundsXML side panel and the Welcome page's FUNDSXML quick-access row.
     * Temporarily enables the feature flag and, when no real content cache exists, seeds a
     * minimal one from {@code release/examples}; both are restored/removed afterwards so the
     * generator leaves no trace in the developer's configuration.
     */
    private void captureFundsXmlScenes(EditorHost host) throws Exception {
        var props = org.fxt.freexmltoolkit.di.ServiceRegistry
                .get(org.fxt.freexmltoolkit.service.PropertiesService.class);
        String enabledKey = org.fxt.freexmltoolkit.service.fundsxml.FundsXmlPropertyKeys.ENABLED;
        String oldEnabled = props.get(enabledKey);
        var cache = org.fxt.freexmltoolkit.service.fundsxml.FundsXmlCache.getInstance();
        Path cacheBase = Path.of(System.getProperty("user.home"), ".freeXmlToolkit", "fundsxml");
        // Paths this method creates; removed afterwards so the developer's real cache
        // is left as found (the empty base dirs are (re)created by the app anyway).
        java.util.List<Path> seededPaths = new java.util.ArrayList<>();
        try {
            props.set(enabledKey, "true");
            // Seed a minimal content cache when nothing is installed (the base dirs may
            // exist but be empty — FundsXmlCache creates them eagerly).
            if (cache.listInstalledVersions().isEmpty()) {
                Path schemaDir = cacheBase.resolve("schema").resolve("4.2.11");
                Files.createDirectories(schemaDir);
                seededPaths.add(seedCopy(new File(EXAMPLES, "xsd/FundsXML4.xsd"),
                        schemaDir.resolve("FundsXML4.xsd")));
                seededPaths.add(schemaDir);
                seededPaths.add(seedCopy(new File(EXAMPLES, "xml/FundsXML_422_Bond_Fund.xml"),
                        cacheBase.resolve("examples").resolve("FundsXML_422_Bond_Fund.xml")));
                seededPaths.add(seedCopy(new File(EXAMPLES, "xquery/01-portfolio-nav-reconciliation.xq"),
                        cacheBase.resolve("queries").resolve("01-portfolio-nav-reconciliation.xq")));
                Path metadata = cacheBase.resolve("metadata.json");
                if (!Files.exists(metadata)) {
                    seededPaths.add(metadata);
                }
                var meta = cache.loadMetadata();
                meta.setActiveSchemaVersion("4.2.11");
                cache.saveMetadata(meta);
            }

            // Hide the transform OUTPUT dock left over from the transform scene, make the
            // conditional activity-bar button appear, then show the panel.
            onFx(() -> {
                host.transformOutputPanel().hide();
                if (shell.lookup(".fxt-activity-bar")
                        instanceof org.fxt.freexmltoolkit.controls.shell.ActivityBar bar) {
                    bar.refresh();
                }
                shell.getSelectionModel().select(Activity.fromId("fundsxml").orElseThrow());
            });
            settle(600);
            shot("unified-shell-fundsxml");

            // Welcome page: close every tab so the dashboard (with the FUNDSXML row) shows.
            onFx(() -> {
                if (shell.lookup(".fxt-editor-tabpane")
                        instanceof javafx.scene.control.TabPane tabs) {
                    tabs.getTabs().clear();
                }
            });
            settle(600);
            shot("unified-shell-welcome-fundsxml");
        } finally {
            props.set(enabledKey, oldEnabled == null ? "false" : oldEnabled);
            for (Path p : seededPaths.reversed()) {
                try {
                    if (p != null) {
                        Files.deleteIfExists(p);
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** Copies {@code source} to {@code target} (creating parents) and returns the target. */
    private static Path seedCopy(File source, Path target) throws Exception {
        Files.createDirectories(target.getParent());
        Files.copy(source.toPath(), target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    /** @return the first element named {@code name} in {@code from}'s subtree (depth-first, no type lookups). */
    private static org.fxt.freexmltoolkit.controls.v2.model.XsdNode namedElement(
            org.fxt.freexmltoolkit.controls.v2.model.XsdNode from, String name) {
        var stack = new java.util.ArrayDeque<org.fxt.freexmltoolkit.controls.v2.model.XsdNode>();
        stack.push(from);
        while (!stack.isEmpty()) {
            var n = stack.pop();
            if (n instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdElement && name.equals(n.getName())) {
                return n;
            }
            var children = n.getChildren();
            for (int i = children.size() - 1; i >= 0; i--) {
                stack.push(children.get(i));
            }
        }
        throw new IllegalStateException("no element " + name);
    }

    private void onFx(Runnable action) {
        ScreenshotFx.run("shell-screenshot", action);
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void settle() {
        settle(400);
    }

    private void settle(long millis) {
        WaitForAsyncUtils.sleep(millis, TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
    }

    /** Hides the transform/query OUTPUT dock if it is showing. */
    /** A stylesheet as blocks: the positions of a fund, with outline, input and example values. */
    private void captureXsltBlocks(EditorHost host, File xslt, File xml) throws Exception {
        onFx(() -> {
            shell.getSelectionModel().select(Activity.EXPLORER);
            host.openFile(xml.toPath());
            host.openFile(xslt.toPath());
        });
        settle(1500);
        onFx(() -> {
            String text = host.getActiveText().orElse("");
            host.moveActiveCaretTo(text.indexOf("<xsl:for-each select=\"Positions/Position\"") + 2);
            host.setActiveViewMode(ViewMode.GRAPHIC);
        });
        settle(9000); // a run of the example values takes up to 5 seconds
        shot("unified-shell-xslt-blocks");
        darkShot("unified-shell-xslt-blocks-dark");
    }

    private void hideOutputDock() {
        for (Node node : root.lookupAll("*")) {
            if (node instanceof org.fxt.freexmltoolkit.controls.shell.editor.TransformOutputPanel output
                    && output.isVisible()) {
                output.hide();
            }
        }
    }

    /** Switches the scene to the dark theme, captures {@code name}, and switches back to light. */
    private void darkShot(String name) throws Exception {
        onFx(() -> org.fxt.freexmltoolkit.controls.shell.ThemeManager.apply(root.getScene(), true));
        settle(600);
        shot(name);
        onFx(() -> org.fxt.freexmltoolkit.controls.shell.ThemeManager.apply(root.getScene(), false));
        settle(600);
    }

    private void shot(String name) throws Exception {
        var img = ScreenshotFx.call("shell-screenshot", () -> {
            Node target = shell != null ? shell : root;
            return target.snapshot(new SnapshotParameters(), null);
        });
        File out = new File(IMG_DIR, name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", out);
        System.out.println("[shell-screenshot] wrote " + out.getAbsolutePath()
                + " (" + (int) img.getWidth() + "x" + (int) img.getHeight() + ")");
    }

    /**
     * Captures the whole X screen with {@link java.awt.Robot} (not an FX node snapshot), so any
     * popup windows that are open — e.g. the IntelliSense completion list — appear in the image.
     * Run the {@code docScreenshots} task under an xvfb screen sized to the window (1680x1000)
     * so the captured screen is exactly the app.
     */
    private void shotScreen(String name) throws Exception {
        settle(300);
        java.awt.Dimension screen = java.awt.Toolkit.getDefaultToolkit().getScreenSize();
        java.awt.Robot awt = new java.awt.Robot();
        java.awt.image.BufferedImage img = awt.createScreenCapture(
                new java.awt.Rectangle(0, 0, screen.width, screen.height));
        File out = new File(IMG_DIR, name + ".png");
        ImageIO.write(img, "png", out);
        System.out.println("[shell-screenshot] (screen) wrote " + out.getAbsolutePath()
                + " (" + img.getWidth() + "x" + img.getHeight() + ")");
    }
}
