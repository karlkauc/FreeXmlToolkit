package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.collections.ListChangeListener;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.stage.FileChooser;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.util.DialogHelper;
import org.reactfx.Subscription;

/**
 * The XSLT Workbench: three zones side by side — the input XML, the stylesheet and the live
 * result (the OUTPUT panel, moved out of the bottom dock). Typing in either editor re-runs the
 * transform after a short pause (the Transform panel's live preview on Saxon HE).
 * <p>
 * Opening arranges the editor area into two groups (XML left, XSLT middle) plus the OUTPUT zone,
 * sets the Transform panel's stylesheet and input to the two documents and switches live preview
 * on. Closing gives everything back: the previous layout, OUTPUT in the bottom dock, live preview
 * as it was. Closing one of the two documents closes the workbench.
 */
public final class XsltWorkbench {

    private static final Logger logger = LogManager.getLogger(XsltWorkbench.class);

    /** Properties keys: the last workbench, reopened at the next start when both files still exist. */
    static final String OPEN_KEY = "xslt.workbench.open";
    static final String INPUT_KEY = "xslt.workbench.input";
    static final String STYLESHEET_KEY = "xslt.workbench.stylesheet";

    private final EditorHost host;
    private Supplier<TransformPanel> transformPanel;
    private final ReadOnlyBooleanWrapper open = new ReadOnlyBooleanWrapper(this, "open", false);

    private OpenDocument input;
    private OpenDocument stylesheet;
    private EditorLayout previousLayout;
    private boolean previousLive;
    private final List<Subscription> textWatches = new ArrayList<>();
    private final ListChangeListener<OpenDocument> closeWatch = c -> closeWhenADocumentClosed();
    private final Label namesLabel = new Label();
    private final ToggleButton liveToggle = new ToggleButton(I18n.t("XsltWorkbench.live"));

    XsltWorkbench(EditorHost host) {
        this.host = host;
        namesLabel.getStyleClass().addAll("fxt-text-xs", "fxt-workbench-names");
        namesLabel.setId("xslt-workbench-names");
        IconifyIcon bolt = new IconifyIcon("bi-lightning-charge");
        bolt.setIconSize(14);
        liveToggle.setGraphic(bolt);
        liveToggle.setId("xslt-workbench-live");
        liveToggle.getStyleClass().add("fxt-seg");
        liveToggle.setTooltip(new Tooltip(I18n.t("XsltWorkbench.live.tooltip")));
    }

    /** Sets where the Transform panel comes from (the shell creates it on demand). */
    void setTransformPanel(Supplier<TransformPanel> transformPanel) {
        this.transformPanel = transformPanel;
    }

    /** @return {@code true} while the workbench is arranged */
    public boolean isOpen() {
        return open.get();
    }

    public ReadOnlyBooleanProperty openProperty() {
        return open.getReadOnlyProperty();
    }

    /** @return the input document while open, else {@code null} */
    public OpenDocument getInput() {
        return open.get() ? input : null;
    }

    /** @return the stylesheet document while open, else {@code null} */
    public OpenDocument getStylesheet() {
        return open.get() ? stylesheet : null;
    }

    /** @return whether {@code document} can start the workbench (a stylesheet, or an XML input) */
    static boolean canStartWith(OpenDocument document) {
        return document != null && (document.getFileType() == EditorFileType.XSLT || isInputCandidate(document));
    }

    private static boolean isInputCandidate(OpenDocument document) {
        EditorFileType type = document.getFileType();
        return type.isXmlFamily() && type != EditorFileType.XSLT;
    }

    /**
     * Opens the workbench from one document: the other one is the Transform panel's current choice,
     * else the only open candidate, else the user picks one (open tabs or a file).
     */
    public void openWith(OpenDocument document) {
        if (document == null) {
            Optional<OpenDocument> active = host.getActiveDocument();
            if (active.isPresent() && canStartWith(active.get())) {
                document = active.get();
            }
        }
        OpenDocument xslt = document != null && document.getFileType() == EditorFileType.XSLT ? document : null;
        OpenDocument xml = document != null && isInputCandidate(document) ? document : null;
        TransformPanel panel = panel();
        if (xslt == null) {
            xslt = panel != null ? panel.stylesheetDocument() : null;
            if (xslt == null) {
                xslt = pick(EditorFileType.XSLT, I18n.t("XsltWorkbench.pick.stylesheet"));
            }
        }
        if (xslt == null) {
            return;
        }
        if (xml == null) {
            xml = panel != null ? panel.inputDocument().filter(XsltWorkbench::isInputCandidate).orElse(null) : null;
            if (xml == null) {
                xml = pick(EditorFileType.XML, I18n.t("XsltWorkbench.pick.input"));
            }
        }
        if (xml != null) {
            open(xml, xslt);
        }
    }

    /**
     * Arranges the workbench for {@code xml} and {@code xslt} (both open documents).
     *
     * @return {@code true} if it opened
     */
    public boolean open(OpenDocument xml, OpenDocument xslt) {
        Tab xmlTab = host.editorTabOf(xml);
        Tab xsltTab = host.editorTabOf(xslt);
        TransformPanel panel = panel();
        if (xmlTab == null || xsltTab == null || xml == xslt || panel == null) {
            return false;
        }
        if (open.get()) {
            close();
        }
        EditorGroups groups = host.editorGroups();
        previousLayout = groups.getLayout();
        previousLive = panel.isLivePreview();
        input = xml;
        stylesheet = xslt;

        groups.setKeepEmptyGroups(true);
        groups.setLayout(EditorLayout.TWO_COLUMNS);
        groups.moveTab(xmlTab, 0);
        groups.moveTab(xsltTab, 1);
        groups.select(xmlTab);
        groups.select(xsltTab);

        // OUTPUT becomes the third zone; its header gets the workbench controls
        host.transformOutputPanel();
        EditorBottomDock dock = host.bottomDock();
        dock.moveToEditorArea(TransformOutputPanel.DOCK_KEY);
        EditorPanelZone zone = groups.panelZone(TransformOutputPanel.DOCK_KEY);
        if (zone != null) {
            Button closeButton = new Button(I18n.t("XsltWorkbench.close"));
            IconifyIcon x = new IconifyIcon("bi-x-lg");
            x.setIconSize(14);
            closeButton.setGraphic(x);
            closeButton.setId("xslt-workbench-close");
            closeButton.getStyleClass().add("fxt-tool-button");
            closeButton.setOnAction(e -> close());
            zone.setExtras(namesLabel, liveToggle, closeButton);
            zone.setOnRestore(null);
            zone.getStyleClass().add("fxt-xslt-workbench-zone");
        }
        updateNames();

        panel.setLivePreview(true);
        liveToggle.selectedProperty().bindBidirectional(panel.livePreviewProperty());
        boundLive = panel;
        open.set(true);
        watchText(xml);
        watchText(xslt);
        host.getOpenDocuments().addListener(closeWatch);
        panel.useDocuments(xslt, xml);
        remember(true);
        return true;
    }

    /** Gives the editor area back: previous layout, OUTPUT in the bottom dock, live preview as before. */
    public void close() {
        if (!open.get()) {
            return;
        }
        open.set(false);
        host.getOpenDocuments().removeListener(closeWatch);
        textWatches.forEach(Subscription::unsubscribe);
        textWatches.clear();
        if (input != null) {
            input.displayNameProperty().removeListener(nameWatch);
        }
        if (stylesheet != null) {
            stylesheet.displayNameProperty().removeListener(nameWatch);
        }
        if (boundLive != null) {
            liveToggle.selectedProperty().unbindBidirectional(boundLive.livePreviewProperty());
            boundLive = null;
        }
        EditorGroups groups = host.editorGroups();
        EditorPanelZone zone = groups.panelZone(TransformOutputPanel.DOCK_KEY);
        if (zone != null) {
            zone.setExtras();
            zone.getStyleClass().remove("fxt-xslt-workbench-zone");
        }
        host.bottomDock().moveToDock(TransformOutputPanel.DOCK_KEY);
        groups.setKeepEmptyGroups(false);
        groups.setLayout(previousLayout != null ? previousLayout : EditorLayout.SINGLE);
        TransformPanel panel = panel();
        if (panel != null) {
            panel.setLivePreview(previousLive);
        }
        remember(false);
        input = null;
        stylesheet = null;
    }

    /**
     * Reopens the workbench of the last session when both files still exist (called once at start).
     *
     * @return {@code true} if the files were opened and the workbench arranged
     */
    public boolean restoreLastSession() {
        String wasOpen = preference(OPEN_KEY);
        String inputPath = preference(INPUT_KEY);
        String stylesheetPath = preference(STYLESHEET_KEY);
        if (!"true".equals(wasOpen) || inputPath == null || stylesheetPath == null) {
            return false;
        }
        Path xmlPath = Path.of(inputPath);
        Path xsltPath = Path.of(stylesheetPath);
        if (!Files.isRegularFile(xmlPath) || !Files.isRegularFile(xsltPath)) {
            return false;
        }
        host.openFile(xmlPath);
        host.openFile(xsltPath);
        OpenDocument xml = documentAt(xmlPath);
        OpenDocument xslt = documentAt(xsltPath);
        return xml != null && xslt != null && open(xml, xslt);
    }

    // ----- internals -------------------------------------------------------------

    /** @return the Transform panel, made when it is first needed; {@code null} without a shell */
    TransformPanel panel() {
        try {
            return transformPanel != null ? transformPanel.get() : null;
        } catch (RuntimeException e) {
            logger.warn("Transform panel not available for the XSLT Workbench", e);
            return null;
        }
    }

    private void closeWhenADocumentClosed() {
        if (open.get() && (!host.getOpenDocuments().contains(input) || !host.getOpenDocuments().contains(stylesheet))) {
            close();
        }
    }

    /** Re-runs the live transform when the document's text changes, also while its zone is not focused. */
    private void watchText(OpenDocument document) {
        EditorTab tab = host.editorTabOf(document);
        if (tab != null) {
            textWatches.add(tab.view.getCodeArea().plainTextChanges().subscribe(change -> {
                TransformPanel panel = panel();
                if (open.get() && panel != null) {
                    panel.requestLivePreview();
                }
            }));
        }
        document.displayNameProperty().addListener(nameWatch);
    }

    private final javafx.beans.value.ChangeListener<String> nameWatch = (obs, o, n) -> updateNames();
    /** The Transform panel whose live preview the toggle is bound to while open. */
    private TransformPanel boundLive;

    private void updateNames() {
        if (input != null && stylesheet != null) {
            namesLabel.setText(I18n.t("XsltWorkbench.names", input.getDisplayName(), stylesheet.getDisplayName()));
        }
    }

    /**
     * Lets the user choose an open document of the wanted kind or a file.
     *
     * @return the chosen (now open) document, or {@code null}
     */
    /** Lets the user choose the input of the Transform panel among the open documents and the files. */
    void chooseInput() {
        TransformPanel panel = panel();
        OpenDocument before = host.getActiveDocument().orElse(null);
        OpenDocument chosen = panel == null ? null : pick(EditorFileType.XML, I18n.t("XsltWorkbench.pick.input"));
        if (chosen != null) {
            panel.useInputDocument(chosen);
            if (before != null && host.editorTabOf(before) != null) {
                host.selectTab(host.editorTabOf(before));
            }
        }
    }

    private OpenDocument pick(EditorFileType type, String header) {
        List<OpenDocument> candidates = host.getOpenDocuments().stream()
                .filter(d -> type == EditorFileType.XSLT ? d.getFileType() == EditorFileType.XSLT : isInputCandidate(d))
                .toList();
        if (candidates.size() == 1) {
            return candidates.getFirst();
        }
        record Choice(OpenDocument document, String label) {
            @Override
            public String toString() {
                return label;
            }
        }
        List<Choice> choices = new ArrayList<>();
        candidates.forEach(d -> choices.add(new Choice(d, d.getDisplayName())));
        Choice browse = new Choice(null, I18n.t("XsltWorkbench.pick.browse"));
        choices.add(browse);
        Optional<Choice> chosen = choices.size() == 1 ? Optional.of(browse)
                : DialogHelper.choose(I18n.t("XsltWorkbench.title"), header, I18n.t("XsltWorkbench.pick.label"),
                        choices.getFirst(), choices);
        if (chosen.isEmpty()) {
            return null;
        }
        if (chosen.get().document() != null) {
            return chosen.get().document();
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(header);
        chooser.getExtensionFilters().add(type == EditorFileType.XSLT
                ? new FileChooser.ExtensionFilter(I18n.t("XsltWorkbench.filter.xslt"), "*.xsl", "*.xslt")
                : new FileChooser.ExtensionFilter(I18n.t("XsltWorkbench.filter.xml"), "*.xml", "*.*"));
        File file = chooser.showOpenDialog(host.getScene() != null ? host.getScene().getWindow() : null);
        if (file == null) {
            return null;
        }
        host.openFile(file.toPath());
        return documentAt(file.toPath());
    }

    private OpenDocument documentAt(Path path) {
        Path wanted = path.toAbsolutePath().normalize();
        return host.getOpenDocuments().stream()
                .filter(d -> d.getPath() != null && d.getPath().toAbsolutePath().normalize().equals(wanted))
                .findFirst().orElse(null);
    }

    private void remember(boolean isOpen) {
        PropertiesService properties = properties();
        if (properties == null) {
            return;
        }
        properties.set(OPEN_KEY, String.valueOf(isOpen));
        if (isOpen && input.getPath() != null && stylesheet.getPath() != null) {
            properties.set(INPUT_KEY, input.getPath().toAbsolutePath().toString());
            properties.set(STYLESHEET_KEY, stylesheet.getPath().toAbsolutePath().toString());
        }
    }

    private static String preference(String key) {
        PropertiesService properties = properties();
        return properties != null ? properties.get(key) : null;
    }

    private static PropertiesService properties() {
        try {
            return ServiceRegistry.get(PropertiesService.class);
        } catch (Throwable e) {
            return null; // tests of the host alone
        }
    }
}
