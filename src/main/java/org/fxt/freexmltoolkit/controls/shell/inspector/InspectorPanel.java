package org.fxt.freexmltoolkit.controls.shell.inspector;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javafx.animation.PauseTransition;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorFileType;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.schema.SchemaConstraints;
import org.fxt.freexmltoolkit.controls.shell.schema.SchemaDerivation;
import org.fxt.freexmltoolkit.controls.shell.schema.SchemaFacets;
import org.fxt.freexmltoolkit.controls.shell.schema.TypeChoices;
import org.fxt.freexmltoolkit.controls.shell.schema.TypePickerField;
import org.fxt.freexmltoolkit.controls.shell.schema.XmlNodeIcons;
import org.fxt.freexmltoolkit.controls.shell.schema.XsdNodeLabels;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.AddIdentityConstraintCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.AddSchemaReferenceCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeSchemaPropertyCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.context.XPathCalculator;
import org.fxt.freexmltoolkit.controls.v2.model.XsdAny;
import org.fxt.freexmltoolkit.controls.v2.model.XsdAnyAttribute;
import org.fxt.freexmltoolkit.controls.v2.model.XsdAttribute;
import org.fxt.freexmltoolkit.controls.v2.model.XsdComplexType;
import org.fxt.freexmltoolkit.controls.v2.model.XsdElement;
import org.fxt.freexmltoolkit.controls.v2.model.XsdFacet;
import org.fxt.freexmltoolkit.controls.v2.model.XsdImport;
import org.fxt.freexmltoolkit.controls.v2.model.XsdInclude;
import org.fxt.freexmltoolkit.controls.v2.model.XsdNode;
import org.fxt.freexmltoolkit.controls.v2.model.XsdSchema;
import org.fxt.freexmltoolkit.controls.v2.view.XsdDiagramOptions;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNodeXPath;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.EntryHelperModel;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.TableEditOps;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.util.MarkdownSupport;

/**
 * The Unified shell inspector — the editable properties pane. It keeps the Figma flat
 * sections (Node&amp;XPath / Type&amp;Facets / Cardinality&amp;Use / Documentation&amp;Refs) but the
 * fields are editable in place for the selected XSD node and commit through the
 * {@link EditorHost} command stack (undo/redo + round-trip to text). An {@code updating}
 * guard prevents edits from re-firing while the panel repopulates from the model.
 */
public class InspectorPanel extends VBox {

    private static final String PLACEHOLDER = "—";
    private static final String NO_SCHEMA_DOC = I18n.t("InspectorPanel.no-documentation-in-the-schema");
    private static final String STANDALONE_OMIT = I18n.t("InspectorPanel.standalone-omit");

    private final EditorHost editorHost;
    private final XPathCalculator xpathCalculator = new XPathCalculator();
    private final PauseTransition debounce = new PauseTransition(Duration.millis(150));

    /** True while repopulating controls from the model — suppresses edit commits. */
    private boolean updating;
    /** Bumped on every refresh so a late "Used in" result for a previous node is dropped. */
    private int usedInRequest;
    private XsdNode currentXsdNode;
    /**
     * Set while an XML element with a bound, editable XSD declaration is shown: the XSD rows then
     * show that declaration and their edits go into the schema (see {@link #routeEdit}).
     */
    private XmlDeclEdit xmlDeclEdit;
    /** Shared schema components the user already agreed to change (asked once per component). */
    private final java.util.Set<XsdNode> confirmedShared =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private XmlNode currentXmlNode;
    private org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode currentJsonNode;

    // DISPLAY section (top): view settings of XSD diagrams
    @FXML private TitledPane displaySettingsSection;
    @FXML private CheckBox showConstraintsCheck;
    @FXML private CheckBox showConstraintTargetsCheck;

    // Top bar + node header
    @FXML private javafx.scene.control.Button favoriteButton;
    @FXML private IconifyIcon favoriteIcon;
    @FXML private javafx.scene.control.Tooltip favoriteTooltip;
    @FXML private javafx.scene.control.MenuButton moreButton;
    @FXML private javafx.scene.control.MenuItem copyXPathMenuItem;
    @FXML private javafx.scene.control.MenuItem copyNodeMenuItem;
    @FXML private IconifyIcon nodeIcon;
    @FXML private Label nodeHeaderName;
    @FXML private Label emptyHint;
    @FXML private VBox typeLockBox;
    @FXML private Label typeLockInfo;
    @FXML private Button editLockedTypeButton;
    /** The type frame the shown XSD node lies in (Graphic view), or null when it is editable here. */
    private org.fxt.freexmltoolkit.controls.v2.view.TypeFrame typeLock;
    @FXML private HBox subtitleBox;
    @FXML private Label nodeHeaderKind;
    @FXML private Label subtitleDot;
    @FXML private Label nodeHeaderType;
    @FXML private Label validationBadge;
    @FXML private HBox nodeHeader;
    @FXML private javafx.scene.layout.VBox nodeTitleBox;

    // Read-only values
    @FXML private Label kindValue;
    @FXML private HBox depthRow;
    @FXML private Label depthValue;
    @FXML private Label xpathValue;
    @FXML private Label xpathLabel;
    @FXML private HBox xpathBox;
    @FXML private HBox cssRow;
    @FXML private Label cssValue;
    @FXML private Label cssKey;
    @FXML private CheckBox jsonRequiredCheck;
    @FXML private HBox attrAddRow;
    @FXML private Label jsonKeywordsLabel;
    @FXML private javafx.scene.layout.FlowPane jsonKeywordChips;
    @FXML private Label jsonSampleLabel;
    @FXML private Label jsonSampleValue;
    @FXML private HBox namespaceRow;
    @FXML private Label namespaceValue;
    @FXML private HBox positionRow;
    @FXML private Label positionValue;
    @FXML private HBox schemaTypeRow;
    @FXML private HBox baseTypeRow;
    @FXML private Label baseTypeValue;
    @FXML private HBox derivationRow;
    @FXML private Label derivationValue;
    @FXML private HBox orderRow;
    @FXML private Label orderValue;
    // Read-only cardinality of a schema-bound XML instance element
    @FXML private HBox xmlMinRow;
    @FXML private HBox xmlMaxRow;
    @FXML private HBox xmlUseRow;
    @FXML private Label xmlMinValue;
    @FXML private Label xmlMaxValue;
    @FXML private Label xmlUseValue;
    @FXML private HBox xmlNillableRow;
    @FXML private Label xmlNillableValue;
    @FXML private HBox xmlDefaultRow;
    @FXML private Label xmlDefaultValue;
    @FXML private HBox xmlFixedRow;
    @FXML private Label xmlFixedValue;
    // Editable controls
    @FXML private TextField nameField;
    @FXML private TypePickerField typePicker;
    @FXML private Spinner<Integer> minSpinner;
    @FXML private Spinner<Integer> maxSpinner;
    @FXML private CheckBox unboundedCheck;
    @FXML private ComboBox<String> useCombo;
    @FXML private ComboBox<String> formCombo;
    @FXML private CheckBox nillableCheck;
    @FXML private CheckBox abstractCheck;
    @FXML private TextField fixedField;
    @FXML private ComboBox<String> substCombo;
    // Advanced XSD properties (default/ref/block/final/mixed + wildcard) — section toggled by node type.
    @FXML private TextField defaultField;
    @FXML private ComboBox<String> refCombo;
    @FXML private CheckBox blockExtensionCheck;
    @FXML private CheckBox blockRestrictionCheck;
    @FXML private CheckBox blockSubstitutionCheck;
    @FXML private CheckBox finalExtensionCheck;
    @FXML private CheckBox finalRestrictionCheck;
    @FXML private CheckBox finalAllCheck;
    @FXML private CheckBox mixedCheck;
    @FXML private ComboBox<String> wildcardNsCombo;
    @FXML private ComboBox<String> wildcardProcessCombo;
    // Schema-level (xs:schema root) attributes.
    @FXML private TextField schemaTargetNsField;
    @FXML private TextField schemaVersionField;
    @FXML private ComboBox<String> schemaElementFormCombo;
    @FXML private ComboBox<String> schemaAttributeFormCombo;
    // Schema imports/includes management.
    @FXML private javafx.scene.control.ListView<XsdNode> schemaRefList;
    @FXML private ComboBox<String> schemaRefKindCombo;
    @FXML private TextField schemaRefNsField;
    @FXML private TextField schemaRefLocationField;
    @FXML private DocLanguagesEditor docEditor;
    private AppInfoFieldsEditor appInfoFieldsEditor;
    @FXML private TextArea appinfoArea;
    @FXML private InspectorKeyValueList<XsdFacet> facetList;
    @FXML private VBox facetBox;
    @FXML private HBox facetAddRow;
    @FXML private VBox declarationBox;
    @FXML private Label declarationInfo;
    @FXML private javafx.scene.control.Button openInSchemaButton;
    @FXML private Label facetHint;
    /** Facets currently shown that are inherited via a named-type reference (read-only). */
    private final java.util.Set<XsdFacet> inheritedFacets = new java.util.HashSet<>();
    @FXML private ComboBox<org.fxt.freexmltoolkit.controls.v2.model.XsdFacetType> facetTypeCombo;
    @FXML private TextField facetValueField;
    // XML-instance value/attributes
    @FXML private TextArea xmlTextArea;
    @FXML private InspectorKeyValueList<String> xmlAttrList;
    @FXML private Label xmlTextLabel;
    @FXML private VBox xmlTextBox;
    @FXML private VBox xmlAttrBox;
    @FXML private VBox missingAttrBox;
    @FXML private javafx.scene.layout.FlowPane missingAttrPane;
    @FXML private TextField attrNameField;
    @FXML private TextField attrValueField;
    // XML element namespace (prefix + URI)
    @FXML private TextField nsPrefixField;
    @FXML private TextField nsUriField;
    @FXML private TitledPane namespaceSection;
    @FXML private TitledPane jsonSchemaSection;
    @FXML private InspectorKeyValueList<String> jsonSchemaList;
    // Non-element XML nodes: comment / CDATA / text content, and processing instructions
    @FXML private TextArea contentArea;
    @FXML private Label contentLabel;
    @FXML private TitledPane contentSection;
    @FXML private TextField piTargetField;
    @FXML private TextField piDataField;
    @FXML private TitledPane piSection;
    // XML declaration (document node)
    @FXML private TextField declVersionField;
    @FXML private TextField declEncodingField;
    @FXML private ComboBox<String> declStandaloneCombo;
    @FXML private TitledPane declarationSection;
    // XSD-derived, read-only info shown for an XML element when a schema is bound
    @FXML private Label xmlSchemaTypeValue;
    @FXML private Label xmlSchemaDocValue;
    @FXML private Label xmlDocTagsValue;
    @FXML private VBox xmlAppInfoBox;
    @FXML private Label xmlAppInfoValue;
    @FXML private HBox valueCheckBox;
    @FXML private IconifyIcon valueCheckIcon;
    @FXML private Label valueCheckText;
    @FXML private VBox examplesBox;
    @FXML private javafx.scene.layout.FlowPane exampleValuesPane;
    @FXML private VBox validChildrenBox;
    @FXML private javafx.scene.layout.FlowPane validChildrenPane;
    @FXML private VBox siblingsBox;
    @FXML private Label validChildrenTitle;
    @FXML private javafx.scene.layout.FlowPane siblingsPane;
    @FXML private VBox usedInBox;
    @FXML private VBox usedInList;
    @FXML private TitledPane typeFacetsSection;
    @FXML private TitledPane cardUseSection;
    @FXML private TitledPane docSection;
    @FXML private TitledPane valueSection;
    @FXML private TitledPane attributesSection;
    @FXML private TitledPane structureSection;
    @FXML private TitledPane nodeSection;
    @FXML private VBox sectionsBox;
    @FXML private Label childContentHint;
    @FXML private TitledPane problemsSection;
    @FXML private VBox problemsList;
    @FXML private ComboBox<String> valueChoiceCombo;
    @FXML private HBox valueExtrasRow;
    @FXML private CheckBox nilCheck;
    @FXML private Button schemaValueButton;
    @FXML private HBox ancestorPath;
    @FXML private HBox jsonTypeRow;
    @FXML private ComboBox<org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType> jsonTypeCombo;
    @FXML private Label jsonSchemaDoc;
    /** What the bound JSON Schema says about the selected JSON value, or {@code null} (no schema / no scalar). */
    private org.fxt.freexmltoolkit.service.jsonschema.SchemaView jsonValueView;
    /** The selected JSON scalar's value is checked while typing. */
    private boolean jsonValueCheck;
    /** The JSON drop-down's allowed values by their text ({@code null} for true/false of a boolean). */
    private final java.util.Map<String, EntryHelperModel.Entry> jsonChoices = new java.util.HashMap<>();
    /** The value {@link #schemaValueButton} sets (the schema's default or fixed value). */
    private String schemaValue;
    /** XPath of the leaf element whose value is checked while typing, or {@code null} for none. */
    private String valueCheckXPath;
    private final PauseTransition liveCheck = new PauseTransition(Duration.millis(300));
    /** The value / attribute / entry-helper sections may be shown (an XML element or JSON value is selected). */
    private boolean valueSectionsAllowed;
    /** The value text when the Value field got the focus: Esc restores it. */
    private String valueBeforeEdit;
    /** The sections in FXML order: the order for XSD nodes and the caret view. */
    private List<Node> schemaOrder = List.of();
    /** Order for XML / JSON nodes: what the user edits first, the schema declaration last. */
    private List<Node> instanceOrder = List.of();
    @FXML private TitledPane constraintsSection;
    // Read-only identity constraints / assertions of the selected node.
    @FXML private TableView<SchemaConstraints.ConstraintInfo> constraintsTable;
    // Add identity constraint (key/keyref/unique) — element-only.
    @FXML private ComboBox<String> constraintKindCombo;
    @FXML private TextField constraintNameField;
    @FXML private TextField constraintSelectorField;
    @FXML private TextField constraintFieldField;
    @FXML private TextField constraintReferField;
    @FXML private VBox constraintAddBox;

    // Rows toggled by node type
    @FXML private HBox typeRow;
    @FXML private HBox minRow;
    @FXML private HBox maxRow;
    @FXML private HBox useRow;
    @FXML private HBox formRow;
    @FXML private HBox nillableRow;
    @FXML private HBox abstractRow;
    @FXML private HBox fixedRow;
    @FXML private HBox substRow;
    @FXML private HBox defaultRow;
    @FXML private HBox refRow;
    @FXML private HBox blockRow;
    @FXML private HBox finalRow;
    @FXML private HBox mixedRow;
    @FXML private HBox wildcardNsRow;
    @FXML private HBox wildcardProcessRow;
    @FXML private TitledPane advancedSection;
    @FXML private TitledPane definitionSection;
    @FXML private VBox definitionBox;
    @FXML private TitledPane xsdValueSection;
    @FXML private TitledPane derivationSection;
    @FXML private TitledPane usedInSection;
    @FXML private TitledPane xsltSection;
    @FXML private VBox xsltBox;
    @FXML private TitledPane debugSection;
    @FXML private TitledPane exampleValuesSection;
    @FXML private Label exampleValuesHint;
    @FXML private ListView<String> exampleValuesList;
    private boolean fillingExamples;
    @FXML private VBox debugBox;
    /** Order for the elements of an XSLT document: its attributes and connections first. */
    private List<Node> xsltOrder = List.of();
    /** Section order for an XQuery / XPath document. */
    private List<Node> queryOrder = List.of();
    /** Whether the pane shows a construct of an XQuery / XPath document. */
    private boolean queryMode;
    /** Whether the pane shows a place of a plain text document. */
    private boolean textMode;
    /** The line of the key-value entry shown (found again for an edit), or -1. */
    private int textEntryLine = -1;
    /** Whether the pane shows a log entry (or the log's overview). */
    private boolean logMode;
    /** Section order for a log. */
    private List<Node> logOrder = List.of();
    /** Section order for a plain text document. */
    private List<Node> textOrder = List.of();
    /** Whether the pane shows an element (or the overview) of a Markdown document. */
    private boolean markdownMode;
    /** Kind and start offset of the Markdown element shown (found again for an edit). */
    private String markdownKind;
    private int markdownStart = -1;
    /** Section order for a Markdown document. */
    private List<Node> markdownOrder = List.of();
    /** Whether the pane shows a cell (or the file) of a CSV document. */
    private boolean csvMode;
    /** Start offset of the CSV field shown (found again in the current text for an edit), or -1. */
    private int csvFieldStart = -1;
    /** Row index (in the file) of the CSV field shown. */
    private int csvRowIndex = -1;
    /** Section order for a CSV document. */
    private List<Node> csvOrder = List.of();
    /** Whether the pane shows a value (or the overview) of a YAML document. */
    private boolean yamlMode;
    /** Section order for a YAML document. */
    private List<Node> yamlOrder = List.of();
    /** Test hook: picks the JSON Schema a YAML document is bound to (null = the file chooser). */
    static java.util.function.Function<javafx.stage.Window, java.io.File> yamlSchemaChooser = InspectorPanel::chooseYamlSchemaFile;
    /** Whether the pane shows a value of a JSON Schema document. */
    private boolean jsonSchemaMode;
    /** The path of the schema whose keywords the SCHEMA section shows (edits), or {@code null}. */
    private List<Object> jsonSchemaPath;
    /** Section order for a JSON Schema document. */
    private List<Node> jsonSchemaOrder = List.of();
    /** Whether the pane shows an element of an HTML document (edits go to its text). */
    private boolean htmlMode;
    /** Start offset of the HTML element shown (found again in the current text for an edit), or -1. */
    private int htmlElementStart = -1;
    /** Linked style sheets read for the CSS rules: path → {modified, text}. */
    private final java.util.Map<java.nio.file.Path, StyleSheet> styleSheetCache = new java.util.HashMap<>();
    private final java.util.Set<java.nio.file.Path> styleSheetsLoading = new java.util.HashSet<>();
    /** A link that is plain text: no action and no warning. */
    private static final Runnable PLAIN = () -> { };
    /** Guards the background stylesheet scan against a newer selection. */
    private int xsltRequest;
    /** The selected element is a Schematron assertion / report / diagnostic: VALUE edits its message. */
    private boolean messageMode;
    /** DEFAULT &amp; FIXED, DERIVATION, WILDCARD and DEFINITION may show (an XSD node or an editable declaration). */
    private boolean xsdRowSectionsAllowed;
    /** Key of the value an editable combo showed when it was filled (a commit compares against it). */
    private static final String COMBO_ORIGINAL = "fxt.inspector.original";
    /** Key of a DEFINITION type picker's commit handler (test hook). */
    private static final String TYPE_COMMIT = "fxt.inspector.typeCommit";
    @FXML private TitledPane schemaSection;
    @FXML private VBox docBox;
    // Nodes that only need wiring: copy button, table columns, the bound Delete button.
    @FXML private javafx.scene.control.Button copyXPathButton;
    @FXML private javafx.scene.control.Button copyNodeButton;
    @FXML private TableColumn<SchemaConstraints.ConstraintInfo, String> constraintKindCol;
    @FXML private TableColumn<SchemaConstraints.ConstraintInfo, String> constraintNameCol;
    @FXML private TableColumn<SchemaConstraints.ConstraintInfo, String> constraintDetailCol;
    @FXML private javafx.scene.control.Button deleteConstraintButton;

    /** Loads the layout from {@code /pages/inspector/InspectorPanel.fxml} and wires editing and refresh. */
    public InspectorPanel(EditorHost editorHost) {
        this.editorHost = editorHost;
        // Width is owned by the shell's horizontal work SplitPane (user-draggable divider,
        // persisted per user; shell default 288 px). No fixed width here — the inspector
        // tables use CONSTRAINED_RESIZE_POLICY, so they follow whatever width the pane gets.
        FxmlViews.load(this, "/pages/inspector/InspectorPanel.fxml");

        editorHost.validationStatusProperty().addListener((obs, oldV, newV) -> updateValidationBadge(newV));
        updateValidationBadge(editorHost.validationStatusProperty().get());

        initHeader();
        initXPathRow();
        initTypeFacets();
        initValueAttr();
        initXmlNodeSections();
        initSchemaSections();
        initConstraints();
        initDoc();
        initDisplaySettings();
        wireEditing();
        initSectionOrder();
        initExampleValues();

        debounce.setOnFinished(e -> refresh());
        editorHost.activeCaretProperty().addListener((obs, oldV, newV) -> debounce.playFromStart());
        editorHost.activeTabProperty().addListener((obs, oldV, newV) -> {
            // The schema (and its cached XPath index for {@link} autocomplete) changes with the tab.
            appInfoFieldsEditor.invalidateSchema();
            updateFavoriteStar();
            debounce.playFromStart();
        });
        editorHost.activeViewModeProperty().addListener((obs, oldV, newV) -> debounce.playFromStart());
        editorHost.activeSelectedNodeProperty().addListener((obs, oldV, newV) -> debounce.playFromStart());
        // Remote imports downloaded in the background add types to the type list.
        editorHost.schemaImportsRevisionProperty().addListener((obs, oldV, newV) -> debounce.playFromStart());
        // The Text view's XSD model is parsed in the background: refresh once it has landed.
        editorHost.activeModelRevisionProperty().addListener((obs, oldV, newV) -> debounce.playFromStart());
        // A bound XSD loads off-thread: show its facts once it is there, without a caret move.
        editorHost.xmlSchemaProviderRevisionProperty().addListener((obs, oldV, newV) -> debounce.playFromStart());
        editorHost.activeXmlNodeProperty().addListener((obs, oldV, newV) -> debounce.playFromStart());
        editorHost.activeJsonNodeProperty().addListener((obs, oldV, newV) -> debounce.playFromStart());
        // A new validation result changes the PROBLEMS section of the selected element.
        editorHost.getActiveProblems().addListener(
                (javafx.collections.ListChangeListener<org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem>)
                        c -> debounce.playFromStart());
        refresh();
        // after the first refresh: it decides which sections the empty state shows
        deferHiddenSectionContent();
    }

    /** EXAMPLE VALUES: what the selected block of a stylesheet gave in each pass; a click looks at that pass. */
    private void initExampleValues() {
        exampleValuesList.getSelectionModel().selectedIndexProperty().addListener((obs, before, now) -> {
            var shown = editorHost.activeXsltExamplesProperty().get();
            if (!fillingExamples && shown != null && now.intValue() >= 0) {
                javafx.application.Platform.runLater(() -> shown.choose().accept(now.intValue()));
            }
        });
        editorHost.activeXsltExamplesProperty().addListener((obs, before, now) -> showExampleValues(now));
        showExampleValues(editorHost.activeXsltExamplesProperty().get());
    }

    private void showExampleValues(org.fxt.freexmltoolkit.controls.shell.editor.XsltExampleList examples) {
        show(exampleValuesSection, examples != null);
        if (examples == null) {
            return;
        }
        fillingExamples = true;
        try {
            if (!exampleValuesList.getItems().equals(examples.values())) {
                exampleValuesList.getSelectionModel().clearSelection();
                exampleValuesList.getItems().setAll(examples.values());
                exampleValuesList.setPrefHeight(Math.min(8, examples.values().size()) * 24d + 2);
            }
            exampleValuesList.getSelectionModel().select(examples.current());
            exampleValuesList.scrollTo(Math.max(0, examples.current() - 3));
        } finally {
            fillingExamples = false;
        }
        boolean cut = examples.passes() > examples.values().size();
        exampleValuesHint.setText(cut
                ? I18n.t("InspectorPanel.exampleValues.first", examples.values().size(), examples.passes()) : "");
        show(exampleValuesHint, cut);
    }

    // ----- wiring of the FXML-defined sections ------------------------------

    /**
     * The top bar's favourite star follows the active file (and favourites changed elsewhere).
     */
    private void initHeader() {
        // An HBox shrinks all children alike; the name should keep the width it needs (as far as
        // the header can spare it) and the validation badge give way first.
        nodeTitleBox.minWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                this::titleMinWidth, nodeHeader.widthProperty(), validationBadge.managedProperty(),
                nameField.textProperty(), nameField.visibleProperty(), nodeHeaderName.textProperty(),
                nodeHeaderKind.textProperty(), nodeHeaderType.textProperty()));
        org.fxt.freexmltoolkit.service.FavoritesService.getInstance().addChangeListener(() -> {
            if (javafx.application.Platform.isFxApplicationThread()) {
                updateFavoriteStar();
            } else {
                javafx.application.Platform.runLater(this::updateFavoriteStar);
            }
        });
        updateFavoriteStar();
        // Long namespace URIs keep their distinctive end visible; the tooltip has the full URI.
        namespaceValue.setTextOverrun(javafx.scene.control.OverrunStyle.LEADING_ELLIPSIS);
        javafx.scene.control.Tooltip nsTip = new javafx.scene.control.Tooltip();
        nsTip.textProperty().bind(namespaceValue.textProperty());
        namespaceValue.setTooltip(nsTip);
    }

    /** @return the width the node name and subtitle need, capped at what the header leaves them. */
    private double titleMinWidth() {
        Label shown = nodeHeaderName;
        String name = nameField.isVisible() ? nameField.getText() : nodeHeaderName.getText();
        javafx.scene.text.Font font = nameField.isVisible() ? nameField.getFont() : shown.getFont();
        javafx.scene.text.Text probe = new javafx.scene.text.Text(name == null ? "" : name);
        probe.setFont(font);
        double nameWidth = probe.getLayoutBounds().getWidth() + (nameField.isVisible() ? 20 : 4);
        double needed = Math.max(nameWidth, subtitleBox.prefWidth(-1));
        double others = 0;
        int gaps = 0;
        for (javafx.scene.Node child : nodeHeader.getChildren()) {
            if (child != nodeTitleBox && child.isManaged()) {
                others += child == validationBadge ? validationBadge.getMinWidth() : child.prefWidth(-1);
                gaps++;
            }
        }
        double room = nodeHeader.getWidth() - nodeHeader.snappedLeftInset() - nodeHeader.snappedRightInset()
                - others - gaps * nodeHeader.getSpacing();
        return Math.max(0, Math.min(needed, room));
    }

    /** @return the active document's file, or {@code null} for none / an unsaved buffer */
    private java.nio.file.Path activeFile() {
        return editorHost.getActiveDocument().map(d -> d.getPath()).orElse(null);
    }

    private void updateFavoriteStar() {
        java.nio.file.Path file = activeFile();
        boolean active = file != null && org.fxt.freexmltoolkit.service.FavoritesService.getInstance()
                .isFavorite(file.toFile().getAbsolutePath());
        favoriteButton.setDisable(file == null);
        favoriteIcon.setIconLiteral(active ? "bi-star-fill" : "bi-star");
        favoriteButton.getStyleClass().remove("fxt-inspector-star-active");
        if (active) {
            favoriteButton.getStyleClass().add("fxt-inspector-star-active");
        }
        favoriteTooltip.setText(file == null ? I18n.t("InspectorPanel.save-the-file-to-add-it-to-favorites")
                : active ? I18n.t("InspectorPanel.remove-this-file-from-favorites") : I18n.t("InspectorPanel.favoriteTooltip.text"));
    }

    /** The star: adds the active file to Favorites, or removes it when it already is one. */
    @FXML
    public void onToggleFavorite() {
        java.nio.file.Path file = activeFile();
        if (file == null) {
            return;
        }
        var favorites = org.fxt.freexmltoolkit.service.FavoritesService.getInstance();
        String path = file.toFile().getAbsolutePath();
        if (favorites.isFavorite(path)) {
            favorites.removeFavoriteByPath(path);
        } else {
            favorites.addFavorite(file.toFile());
        }
        updateFavoriteStar();
    }

    /** ⋮ menu: expands every visible section. */
    @FXML
    public void onExpandAllSections() {
        setSectionsExpanded(true);
    }

    /** ⋮ menu: collapses every visible section. */
    @FXML
    public void onCollapseAllSections() {
        setSectionsExpanded(false);
    }

    private void setSectionsExpanded(boolean expanded) {
        // Sections and nested sub-panes ("Raw appinfo") alike.
        for (Node n : lookupAll(".titled-pane")) {
            if (n instanceof TitledPane pane) {
                pane.setExpanded(expanded);
            }
        }
        // also inside the content of sections not shown yet (outside the scene graph)
        for (Node n : sectionsBox.getChildren()) {
            if (n instanceof TitledPane section && section.getContent() == null && sectionContent(section) != null) {
                for (Node inner : sectionContent(section).lookupAll(".titled-pane")) {
                    if (inner instanceof TitledPane pane) {
                        pane.setExpanded(expanded);
                    }
                }
            }
        }
    }

    /**
     * The "XPath" block: the copy button, the ⋮ menu's "Copy XPath" / "Copy Node (XML)" and the
     * value itself (one click copies the XPath) act on the selected model node when one is present
     * (grid/graphic mode), otherwise on the element enclosing the editor caret (text mode), and are
     * inert while no node/XPath is shown.
     */
    private void initXPathRow() {
        var disabled = javafx.beans.binding.Bindings.createBooleanBinding(
                () -> {
                    String t = xpathValue.getText();
                    return t == null || t.isBlank() || PLACEHOLDER.equals(t);
                },
                xpathValue.textProperty());
        copyXPathButton.disableProperty().bind(disabled);
        copyNodeButton.disableProperty().bind(disabled);
        copyXPathMenuItem.disableProperty().bind(disabled);
        copyNodeMenuItem.disableProperty().bind(disabled);
        xpathValue.cursorProperty().bind(javafx.beans.binding.Bindings.when(disabled)
                .then(javafx.scene.Cursor.DEFAULT).otherwise(javafx.scene.Cursor.HAND));
    }

    private void initTypeFacets() {
        // Editable facet values (inline facets); inherited facets are read-only rows.
        facetList.setPlaceholderText(I18n.t("InspectorPanel.no-facets"));
        facetList.setOnValueCommit((entry, value) -> {
            if (!updating && !inheritedFacets.contains(entry.item())) {
                routeEdit(() -> editorHost.editActiveFacet(entry.item(), value),
                        t -> t.editFacet(facetsOnNamedType(), entry.item(), value), true);
            }
        });
        facetList.setOnDelete(entry -> {
            if (!inheritedFacets.contains(entry.item())) {
                routeEdit(() -> editorHost.deleteActiveFacet(entry.item()),
                        t -> t.deleteFacet(facetsOnNamedType(), entry.item()), true);
            }
        });

        facetTypeCombo.getItems().setAll(
                org.fxt.freexmltoolkit.controls.v2.model.XsdFacetType.values());
        facetTypeCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(org.fxt.freexmltoolkit.controls.v2.model.XsdFacetType t) {
                return t == null ? "" : t.getXmlName();
            }

            @Override
            public org.fxt.freexmltoolkit.controls.v2.model.XsdFacetType fromString(String s) {
                return null;
            }
        });
    }

    /** Adds a facet (type + value) to the selected node. */
    @FXML
    public void onAddFacet() {
        var type = facetTypeCombo.getValue();
        String value = facetValueField.getText();
        if (type != null && value != null && !value.isBlank()) {
            String v = value.trim();
            routeEdit(() -> editorHost.addActiveFacet(type, v), t -> t.addFacet(facetsOnNamedType(), type, v), true);
            facetValueField.clear();
        }
    }

    private void initValueAttr() {
        xmlTextArea.focusedProperty().addListener((o, was, isNow) -> {
            if (isNow) {
                valueBeforeEdit = xmlTextArea.getText();
            } else {
                commit(this::commitValueText);
            }
        });
        // Ctrl+Enter commits (Enter is a line break in the value), Esc restores the value shown before.
        xmlTextArea.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER && e.isShortcutDown()) {
                commit(this::commitValueText);
                valueBeforeEdit = xmlTextArea.getText();
                e.consume();
            } else if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE && valueBeforeEdit != null) {
                xmlTextArea.setText(valueBeforeEdit);
                xmlTextArea.positionCaret(valueBeforeEdit.length());
                e.consume();
            }
        });

        // A pick from the fixed values (enumeration, boolean) is set at once.
        valueChoiceCombo.valueProperty().addListener((o, was, isNow) -> {
            if (!updating && isNow != null && valueChoiceCombo.isVisible() && currentJsonNode != null) {
                EntryHelperModel.Entry entry = jsonChoices.get(isNow);
                commit(() -> {
                    if (entry != null) {
                        editorHost.setActiveJsonHelperValue(entry);
                    } else {
                        editorHost.setActiveJsonValue(isNow);
                    }
                });
                return;
            }
            if (!updating && isNow != null && valueChoiceCombo.isVisible() && !isNow.equals(xmlTextArea.getText())) {
                xmlTextArea.setText(isNow);
                commit(this::commitValueText);
            }
        });
        nilCheck.selectedProperty().addListener((o, was, isNow) -> {
            if (!updating && currentXmlNode instanceof XmlElement) {
                editorHost.setActiveXmlNil(isNow);
            }
        });
        jsonTypeCombo.getItems().setAll(java.util.Arrays.stream(
                org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType.values())
                .filter(t -> t != org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType.DOCUMENT).toList());
        jsonTypeCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType type) {
                return type == null ? "" : jsonKindLabel(type);
            }

            @Override
            public org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType fromString(String text) {
                return null;
            }
        });
        jsonTypeCombo.valueProperty().addListener((o, was, isNow) -> {
            if (!updating && isNow != null && currentJsonNode != null && isNow != currentJsonNode.getNodeType()) {
                commit(() -> editorHost.changeActiveJsonType(isNow));
            }
        });
        // The schema check of the value follows the typing (not only the committed value).
        liveCheck.setOnFinished(e -> checkValueNow());
        xmlTextArea.textProperty().addListener((o, was, isNow) -> {
            if (!updating && (valueCheckXPath != null || jsonValueCheck || messageMode)) {
                liveCheck.playFromStart();
            }
        });

        xmlAttrList.setPlaceholderText(I18n.t("InspectorPanel.no-attributes"));
        xmlAttrList.setOnNameCommit((entry, name) -> {
            // the keys of a Markdown element or a text entry are fixed: nothing to rename
            if (!updating && !name.isBlank() && !markdownMode && !textMode) {
                if (csvMode) {
                    renameCsvColumn(Integer.parseInt(entry.item()), name.trim());
                } else if (htmlMode) {
                    htmlEdit(el -> org.fxt.freexmltoolkit.service.html.HtmlEdits.renameAttribute(el, entry.item(), name.trim()));
                } else {
                    editorHost.renameActiveXmlAttribute(entry.item(), name.trim());
                }
            }
        });
        xmlAttrList.setOnValueCommit((entry, value) -> {
            if (!updating) {
                setAttribute(entry.item(), value);
            }
        });
        xmlAttrList.setOnDelete(entry -> {
            if (textMode) {
                textEntryEdit(entry.item(), "");
            } else if (markdownMode) {
                markdownEdit(entry.item(), "");
            } else if (csvMode) {
                setCsvCell(csvRowIndex, Integer.parseInt(entry.item()), "");
            } else if (htmlMode) {
                htmlEdit(el -> org.fxt.freexmltoolkit.service.html.HtmlEdits.removeAttribute(htmlText(), el, entry.item()));
            } else {
                editorHost.removeActiveXmlAttribute(entry.item());
            }
        });
    }

    /** Adds (or overwrites) the attribute named in the add row on the selected XML element. */
    @FXML
    public void onAddXmlAttribute() {
        String name = attrNameField.getText();
        if (name != null && !name.isBlank()) {
            setAttribute(name.trim(), attrValueField.getText() == null ? "" : attrValueField.getText());
            attrNameField.clear();
            attrValueField.clear();
        }
    }

    /** Sets an attribute of the element shown: in the XML model, or in the text of an HTML element. */
    private void setAttribute(String name, String value) {
        if (textMode) {
            textEntryEdit(name, value);
        } else if (markdownMode) {
            markdownEdit(name, value);
        } else if (csvMode) {
            setCsvCell(csvRowIndex, Integer.parseInt(name), value);
        } else if (htmlMode) {
            htmlEdit(el -> org.fxt.freexmltoolkit.service.html.HtmlEdits.setAttribute(htmlText(), el, name, value));
        } else {
            editorHost.setActiveXmlAttribute(name, value);
        }
    }

    private String htmlText() {
        return editorHost.getActiveViewText().orElse("");
    }

    /**
     * Applies an edit to the HTML element shown: the current text is read again, the element found at
     * its start, and the edit (one undo step) replaces part of the text.
     */
    private void htmlEdit(java.util.function.Function<org.jsoup.nodes.Element, org.fxt.freexmltoolkit.service.xmledit.TextEdit> edit) {
        if (htmlElementStart < 0) {
            return;
        }
        var index = org.fxt.freexmltoolkit.service.html.HtmlIndex.of(htmlText());
        var el = index.elementAt(htmlElementStart);
        if (el == null || el.sourceRange().startPos() != htmlElementStart) {
            return;
        }
        var change = edit.apply(el);
        if (change != null && editorHost.replaceActiveTextRegion(change.start(), change.end(), change.replacement())) {
            debounce.playFromStart();
        }
    }

    /** Namespace, comment/CDATA/text content, processing instruction and XML declaration. */
    private void initXmlNodeSections() {
        commitOnEnterAndBlur(nsPrefixField, this::commitNamespace);
        commitOnEnterAndBlur(nsUriField, this::commitNamespace);

        contentArea.focusedProperty().addListener((o, was, isNow) -> {
            if (!isNow) {
                commitContent();
            }
        });

        commitOnEnterAndBlur(piTargetField, this::commitPi);
        commitOnEnterAndBlur(piDataField, this::commitPi);

        declStandaloneCombo.getItems().setAll(STANDALONE_OMIT, "yes", "no");
        commitOnEnterAndBlur(declVersionField, this::commitDeclaration);
        commitOnEnterAndBlur(declEncodingField, this::commitDeclaration);
        declStandaloneCombo.valueProperty().addListener((o, was, isNow) -> commitDeclaration());
    }

    /** Choices of the ADVANCED and SCHEMA sections and the xs:import/xs:include list. */
    private void initSchemaSections() {
        wildcardProcessCombo.getItems().setAll("strict", "lax", "skip");
        schemaElementFormCombo.getItems().setAll("", "qualified", "unqualified");
        schemaAttributeFormCombo.getItems().setAll("", "qualified", "unqualified");

        schemaRefList.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(XsdNode item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : describeSchemaRef(item));
            }
        });
        schemaRefKindCombo.getItems().setAll("import", "include");
        schemaRefKindCombo.setValue("import");
        // namespace applies to import only.
        schemaRefKindCombo.valueProperty().addListener((o, ov, nv) ->
                schemaRefNsField.setDisable(!"import".equals(nv)));
    }

    @FXML
    public void onAddSchemaRef() {
        commitAddSchemaRef();
    }

    /** Removes the xs:import/xs:include selected in the list. */
    @FXML
    public void onDeleteSchemaRef() {
        XsdNode sel = schemaRefList.getSelectionModel().getSelectedItem();
        if (sel != null) {
            commit(() -> editorHost.removeActiveSchemaReference(sel));
        }
    }

    private void initConstraints() {
        constraintKindCol.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().kind()));
        constraintNameCol.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().name()));
        constraintDetailCol.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().detail()));
        deleteConstraintButton.disableProperty().bind(
                constraintsTable.getSelectionModel().selectedItemProperty().isNull());

        constraintKindCombo.getItems().setAll("key", "unique", "keyref");
        constraintKindCombo.setValue("key");
        // refer applies to keyref only.
        constraintKindCombo.valueProperty().addListener((o, ov, nv) ->
                constraintReferField.setDisable(!"keyref".equals(nv)));
    }

    /** Identity constraints (key/keyref/unique) and assertions are deleted via the command stack. */
    @FXML
    public void onDeleteConstraint() {
        var sel = constraintsTable.getSelectionModel().getSelectedItem();
        if (sel != null && sel.node() != null) {
            commit(() -> editorHost.deleteConstraintNode(sel.node()));
        }
    }

    @FXML
    public void onAddConstraint() {
        commitAddConstraint();
    }

    private void initDoc() {
        docEditor.setOnChange(docs -> commit(() -> routeEdit(() -> editorHost.changeActiveDocumentations(docs),
                t -> t.changeDocumentations(docs), false)));

        // Structured @since/@version/@author/@see/@deprecated editor with {@link} autocomplete.
        // It commits an XsdAppInfo object (preserving complex/raw appinfo entries) through the
        // command stack; the raw display string stays available below for power users.
        appInfoFieldsEditor = new AppInfoFieldsEditor(
                () -> editorHost.getActiveSchema().orElse(null),
                appinfo -> commit(() -> routeEdit(() -> editorHost.changeActiveAppinfo(appinfo),
                        t -> t.changeAppinfo(appinfo), false)));
        // Between the "App info (@tags)" label and the "Raw appinfo" sub-pane.
        docBox.getChildren().add(2, appInfoFieldsEditor);
    }

    private static String describeSchemaRef(XsdNode node) {
        if (node instanceof XsdImport imp) {
            String ns = imp.getNamespace();
            return "import  " + nz(imp.getSchemaLocation()) + (ns == null || ns.isBlank() ? "" : "  (" + ns + ")");
        }
        if (node instanceof XsdInclude inc) {
            return "include  " + nz(inc.getSchemaLocation());
        }
        return String.valueOf(node);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private void commitAddSchemaRef() {
        AddSchemaReferenceCommand.Kind kind = "include".equals(schemaRefKindCombo.getValue())
                ? AddSchemaReferenceCommand.Kind.INCLUDE
                : AddSchemaReferenceCommand.Kind.IMPORT;
        boolean added = editorHost.addActiveSchemaReference(kind,
                schemaRefNsField.getText(), schemaRefLocationField.getText());
        if (added) {
            schemaRefNsField.clear();
            schemaRefLocationField.clear();
        }
    }

    private void commitContent() {
        if (updating) {
            return;
        }
        String text = contentArea.getText();
        if (currentXsdNode instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdComment) {
            editorHost.changeActiveComment(text);
            return;
        }
        if (currentXmlNode instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlComment) {
            editorHost.setActiveCommentText(text);
        } else if (currentXmlNode instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlCData) {
            editorHost.setActiveCDataText(text);
        } else if (currentXmlNode instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlText) {
            editorHost.setActiveTextContent(text);
        }
    }

    private void commitPi() {
        commit(() -> editorHost.setActiveProcessingInstruction(piTargetField.getText(), piDataField.getText()));
    }

    private void commitDeclaration() {
        if (updating || currentXmlNode == null) {
            return;
        }
        Boolean standalone = switch (declStandaloneCombo.getValue() == null ? "" : declStandaloneCombo.getValue()) {
            case "yes" -> Boolean.TRUE;
            case "no" -> Boolean.FALSE;
            default -> null;
        };
        editorHost.setActiveXmlDeclaration(declVersionField.getText(), declEncodingField.getText(), standalone);
    }

    private void commitNamespace() {
        commit(() -> editorHost.setActiveElementNamespace(nsPrefixField.getText(), nsUriField.getText()));
    }

    private void wireEditing() {
        useCombo.getItems().setAll("optional", "required", "prohibited");
        formCombo.getItems().setAll("", "qualified", "unqualified");
        minSpinner.setEditable(true);
        maxSpinner.setEditable(true);

        commitOnEnterAndBlur(nameField, this::commitName);
        typePicker.getEditor().getStyleClass().addAll("fxt-inspector-edit", "fxt-inspector-mono");
        // A change the structural rules refuse (or the user cancels when it would replace an
        // inline type) leaves the model as it was: show the unchanged value again.
        typePicker.setOnCommit(type -> commit(() -> routeEdit(() -> {
            if (!editorHost.changeActiveType(type)) {
                debounce.playFromStart();
            }
        }, t -> t.changeType(type), false)));
        minSpinner.valueProperty().addListener((o, ov, nv) -> commit(this::commitCardinality));
        maxSpinner.valueProperty().addListener((o, ov, nv) -> commit(this::commitCardinality));
        unboundedCheck.selectedProperty().addListener((o, ov, nv) -> {
            maxSpinner.setDisable(nv);
            commit(this::commitCardinality);
        });
        useCombo.valueProperty().addListener((o, ov, nv) -> commit(() ->
                routeEdit(() -> editorHost.changeActiveUse(nv), t -> t.changeUse(nv), false)));
        formCombo.valueProperty().addListener((o, ov, nv) -> commit(() -> {
            String form = nv == null ? "" : nv;
            routeEdit(() -> editorHost.changeActiveForm(form), t -> t.changeForm(form), false);
        }));
        nillableCheck.selectedProperty().addListener((o, ov, nv) -> commit(this::commitConstraints));
        abstractCheck.selectedProperty().addListener((o, ov, nv) -> commit(this::commitConstraints));
        commitOnEnterAndBlur(fixedField, this::commitConstraints);
        commitComboOnEnterAndBlur(substCombo, group ->
                routeEdit(() -> editorHost.changeActiveSubstitutionGroup(group), t -> t.changeSubstitutionGroup(group), false));
        commitOnEnterAndBlur(defaultField, () -> {
            String value = defaultField.getText();
            routeEdit(() -> editorHost.changeActiveDefaultValue(value), t -> t.changeDefaultValue(value), false);
        });
        commitComboOnEnterAndBlur(refCombo, editorHost::changeActiveRef);
        for (CheckBox check : new CheckBox[]{blockExtensionCheck, blockRestrictionCheck, blockSubstitutionCheck}) {
            check.selectedProperty().addListener((o, ov, nv) -> commit(this::commitBlock));
        }
        for (CheckBox check : new CheckBox[]{finalExtensionCheck, finalRestrictionCheck, finalAllCheck}) {
            check.selectedProperty().addListener((o, ov, nv) -> commit(this::commitFinal));
        }
        mixedCheck.selectedProperty().addListener((o, ov, nv) -> commit(() -> editorHost.changeActiveMixed(nv)));
        wildcardNsCombo.getItems().setAll("##any", "##other", "##targetNamespace", "##local");
        commitComboOnEnterAndBlur(wildcardNsCombo, ns -> commitWildcard());
        wildcardProcessCombo.valueProperty().addListener((o, ov, nv) -> commit(this::commitWildcard));
        commitOnEnterAndBlur(schemaTargetNsField, () -> editorHost.changeActiveSchemaProperty(
                ChangeSchemaPropertyCommand.Property.TARGET_NAMESPACE, schemaTargetNsField.getText()));
        commitOnEnterAndBlur(schemaVersionField, () -> editorHost.changeActiveSchemaProperty(
                ChangeSchemaPropertyCommand.Property.VERSION, schemaVersionField.getText()));
        schemaElementFormCombo.valueProperty().addListener((o, ov, nv) -> commit(() ->
                editorHost.changeActiveSchemaProperty(
                        ChangeSchemaPropertyCommand.Property.ELEMENT_FORM_DEFAULT, nv == null ? "" : nv)));
        schemaAttributeFormCombo.valueProperty().addListener((o, ov, nv) -> commit(() ->
                editorHost.changeActiveSchemaProperty(
                        ChangeSchemaPropertyCommand.Property.ATTRIBUTE_FORM_DEFAULT, nv == null ? "" : nv)));
        appinfoArea.focusedProperty().addListener((o, was, isNow) -> {
            if (!isNow) {
                commit(() -> routeEdit(() -> editorHost.changeActiveAppinfo(appinfoArea.getText()),
                        t -> t.changeAppinfo(appinfoArea.getText()), false));
            }
        });
    }

    private void commitCardinality() {
        int min = minSpinner.getValue();
        int max = unboundedCheck.isSelected() ? XsdNode.UNBOUNDED : maxSpinner.getValue();
        routeEdit(() -> editorHost.changeActiveCardinality(min, max), t -> t.changeCardinality(min, max), false);
    }

    private void commitConstraints() {
        String fixed = fixedField.getText() == null || fixedField.getText().isBlank() ? null : fixedField.getText();
        boolean nillable = nillableCheck.isSelected();
        boolean abstractFlag = abstractCheck.isSelected();
        routeEdit(() -> editorHost.changeActiveConstraints(nillable, abstractFlag, fixed),
                t -> t.changeConstraints(nillable, abstractFlag, fixed), false);
    }

    // ----- edits of the bound-XSD declaration behind an XML element ---------

    /** The XML element (or attribute) whose bound-XSD declaration is shown and edited. */
    private record XmlDeclEdit(String xpath, String attributeName, EditorHost.XmlSchemaDeclaration decl,
                               boolean facetsOnNamedType) {
    }

    /** @return whether the facet list shows (and edits) the declaration's named simple type */
    private boolean facetsOnNamedType() {
        return xmlDeclEdit != null && xmlDeclEdit.facetsOnNamedType();
    }

    /**
     * Sends an XSD property edit to its target: the XSD node selected in the active schema
     * ({@code activeEdit}), or — for an XML element — its declaration in the bound schema
     * ({@code declEdit}, applied in the schema's tab). A component used in several places is
     * changed only after the user agreed once.
     */
    private void routeEdit(Runnable activeEdit, EditorHost.SchemaEdit declEdit, boolean touchesFacets) {
        if (xmlDeclEdit == null) {
            activeEdit.run();
            return;
        }
        XsdNode shared = sharedComponent(touchesFacets);
        if (shared != null && !confirmedShared.contains(shared)) {
            if (!confirmSharedChange(shared)) {
                debounce.playFromStart(); // show the unchanged values again
                return;
            }
            confirmedShared.add(shared);
        }
        editorHost.editActiveXmlSchemaDeclaration(xmlDeclEdit.xpath(), xmlDeclEdit.attributeName(), declEdit,
                ok -> {
                    if (!ok) {
                        debounce.playFromStart();
                    }
                });
    }

    /**
     * @return the schema component an edit changes for every place that uses it — the named
     * simple type for facet edits on it, else a global declaration — when it is used more than once
     */
    private XsdNode sharedComponent(boolean touchesFacets) {
        var located = xmlDeclEdit.decl().located();
        XsdNode component = touchesFacets && xmlDeclEdit.facetsOnNamedType() ? located.namedType()
                : located.global() ? located.declaration() : null;
        return component != null && usageCount(component) > 1 ? component : null;
    }

    private int usageCount(XsdNode component) {
        var key = org.fxt.freexmltoolkit.controls.v2.editor.usage.SchemaReferenceGraph.keyOf(component);
        if (key == null) {
            return 0;
        }
        return org.fxt.freexmltoolkit.controls.v2.editor.usage.SchemaReferenceGraph
                .build(xmlDeclEdit.decl().schema()).referencesTo(key).size();
    }

    /** Asks before changing a component that other declarations use too. */
    private boolean confirmSharedChange(XsdNode component) {
        String kind = XsdNodeLabels.kindLabel(component.getNodeType());
        int uses = usageCount(component);
        javafx.scene.control.Alert alert = org.fxt.freexmltoolkit.util.DialogHelper.createAlert(
                javafx.scene.control.Alert.AlertType.CONFIRMATION);
        alert.setTitle(I18n.t("InspectorPanel.change-a-shared-schema-component"));
        alert.setHeaderText(I18n.t("InspectorPanel.component-is-used-in-places", kind, component.getName(), uses));
        alert.setContentText(I18n.t("InspectorPanel.the-change-is-made-in", xmlDeclEdit.decl().schemaFileName()));
        javafx.scene.control.ButtonType change = new javafx.scene.control.ButtonType(
                I18n.t("InspectorPanel.change-component", component.getName()), javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        alert.getButtonTypes().setAll(change, javafx.scene.control.ButtonType.CANCEL);
        if (getScene() != null && getScene().getWindow() != null) {
            alert.initOwner(getScene().getWindow());
        }
        return alert.showAndWait().filter(change::equals).isPresent();
    }

    /** "Open in schema": opens the bound XSD and selects the declaration shown. */
    @FXML
    public void onOpenInSchema() {
        if (currentXmlNode instanceof XmlElement el) {
            editorHost.revealActiveXmlSchemaDeclaration(xmlXPath(el), null);
        }
    }

    /** block: the checked derivations ({@code extension restriction substitution}), empty = none. */
    private void commitBlock() {
        List<String> parts = new ArrayList<>();
        if (blockExtensionCheck.isSelected()) {
            parts.add("extension");
        }
        if (blockRestrictionCheck.isSelected()) {
            parts.add("restriction");
        }
        if (blockSubstitutionCheck.isSelected() && blockSubstitutionCheck.isVisible()) {
            parts.add("substitution");
        }
        String block = String.join(" ", parts);
        routeEdit(() -> editorHost.changeActiveBlock(block), t -> t.changeBlock(block), false);
    }

    /** final: a complex type's checked derivations, or a simple type's {@code #all}. */
    private void commitFinal() {
        if (currentXsdNode instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSimpleType) {
            boolean all = finalAllCheck.isSelected();
            editorHost.executeActiveXsd((ctx, node) -> node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSimpleType st
                    ? new org.fxt.freexmltoolkit.controls.v2.editor.commands.SetNodePropertyCommand<>(ctx, st, "final",
                            st::isFinal, st::setFinal, all) : null);
            return;
        }
        List<String> parts = new ArrayList<>();
        if (finalExtensionCheck.isSelected()) {
            parts.add("extension");
        }
        if (finalRestrictionCheck.isSelected()) {
            parts.add("restriction");
        }
        editorHost.changeActiveFinal(String.join(" ", parts));
    }

    /**
     * An editable drop-down commits its text on Enter, on a pick and when it loses the focus - only
     * when the text differs from what it was filled with.
     */
    private void commitComboOnEnterAndBlur(ComboBox<String> combo, java.util.function.Consumer<String> edit) {
        Runnable run = () -> {
            if (updating) {
                return;
            }
            String text = comboText(combo);
            Object original = combo.getProperties().get(COMBO_ORIGINAL);
            if (text.equals(original == null ? "" : original)) {
                return;
            }
            combo.getProperties().put(COMBO_ORIGINAL, text);
            commit(() -> edit.accept(text));
        };
        combo.setOnAction(e -> run.run());
        combo.focusedProperty().addListener((o, was, isNow) -> {
            if (!isNow) {
                run.run();
            }
        });
    }

    private static String comboText(ComboBox<String> combo) {
        String text = combo.isEditable() && combo.getEditor() != null ? combo.getEditor().getText() : combo.getValue();
        return text == null ? "" : text.trim();
    }

    /** Fills an editable drop-down without committing (call while {@code updating}). */
    private static void setComboValue(ComboBox<String> combo, String value) {
        String v = value == null ? "" : value;
        combo.setValue(v);
        if (combo.getEditor() != null) {
            combo.getEditor().setText(v);
        }
        combo.getProperties().put(COMBO_ORIGINAL, v);
    }

    /** Checks the boxes of a {@code block} / {@code final} value ({@code #all} checks every one). */
    private static void setDerivationChecks(String value, CheckBox extension, CheckBox restriction, CheckBox substitution) {
        java.util.Set<String> parts = value == null ? java.util.Set.of()
                : java.util.Set.of(value.trim().split("\\s+"));
        boolean all = parts.contains("#all");
        extension.setSelected(all || parts.contains("extension"));
        restriction.setSelected(all || parts.contains("restriction"));
        if (substitution != null) {
            substitution.setSelected(all || parts.contains("substitution"));
        }
    }

    private void commitWildcard() {
        editorHost.changeActiveWildcard(comboText(wildcardNsCombo),
                XsdAny.ProcessContents.fromString(wildcardProcessCombo.getValue()));
    }

    /** Runs an edit only if it is a genuine user change (not a programmatic repopulate) on a node. */
    private void commit(Runnable edit) {
        if (!updating && (currentXsdNode != null || currentXmlNode != null || currentJsonNode != null
                || htmlMode && htmlElementStart >= 0 || csvMode && csvFieldStart >= 0
                || markdownMode && markdownStart >= 0 || textMode && textEntryLine >= 0)) {
            edit.run();
        }
    }

    private void commitName() {
        String name = nameField.getText() == null ? "" : nameField.getText().trim();
        if (currentXsdNode != null) {
            if (nameEditable(currentXsdNode)) {
                editorHost.renameActiveNode(name);
            }
        } else if (currentXmlNode != null) {
            // the field shows the qualified name; the prefix is changed in NAMESPACE
            String prefix = currentXmlNode instanceof XmlElement el ? el.getNamespacePrefix() : null;
            int colon = name.indexOf(':');
            if (colon > 0 && (prefix == null || name.substring(0, colon).equals(prefix))) {
                name = name.substring(colon + 1);
            }
            editorHost.renameActiveXmlNode(name);
        } else if (currentJsonNode != null && nameField.isEditable()) {
            editorHost.renameActiveJsonKey(name);
        }
    }

    /** Commits the Value text area: the XML element text, or the JSON primitive's value (type kept). */
    private void commitValueText() {
        if (!xmlTextArea.isEditable() && currentXmlNode != null) {
            return; // a read-only preview (a message with markup) is never written back
        }
        if (messageMode && currentXmlNode instanceof XmlElement el) {
            commitMessage(el);
            return;
        }
        if (markdownMode) {
            if (xmlTextArea.isEditable()) {
                markdownEdit("content", xmlTextArea.getText() == null ? "" : xmlTextArea.getText());
            }
            return;
        }
        if (csvMode) {
            var csv = csvIndex();
            var at = csv.at(csvFieldStart);
            if (at != null) {
                setCsvCell(at.row(), at.field(), xmlTextArea.getText() == null ? "" : xmlTextArea.getText());
            }
            return;
        }
        if (htmlMode) {
            String value = xmlTextArea.getText() == null ? "" : xmlTextArea.getText();
            htmlEdit(el -> el.wholeText().equals(value) ? null : org.fxt.freexmltoolkit.service.html.HtmlEdits.setText(el, value));
            return;
        }
        if (currentJsonNode != null) {
            if (xmlTextArea.isEditable()) {
                String refused = jsonParseProblem(xmlTextArea.getText());
                if (refused != null) {
                    // Not taken over: say why instead of leaving the typed text looking saved.
                    showValueCheck(false, refused);
                    updateValueSections();
                    return;
                }
                editorHost.setActiveJsonValue(xmlTextArea.getText());
            }
        } else {
            editorHost.setActiveXmlElementText(xmlTextArea.getText());
        }
    }

    /** Test seam: types into the Value text area. */
    /** Rebuilds the pane now, as the debounced caret listener does. */
    void refreshForTest() {
        refresh();
    }

    void setJsonValueTextForTest(String text) {
        xmlTextArea.setText(text);
    }

    /** Test seam: types into the Name field. */
    void setNodeNameTextForTest(String text) {
        nameField.setText(text);
    }

    /** Test seam: commits the Value text area as if it lost focus. */
    void commitValueTextForTest() {
        commit(this::commitValueText);
    }

    /** Test seam: commits an attribute value as the ATTRIBUTES list does. */
    void commitAttributeForTest(String name, String value) {
        commit(() -> setAttribute(name, value));
    }

    /** Test seam: clicks a chip of DECLARED, NOT SET ("+ alt *"). */
    void clickMissingAttributeForTest(String chip) {
        missingAttrPane.getChildren().stream().filter(n -> n instanceof Button b && b.getText().equals(chip))
                .findFirst().ifPresent(n -> ((Button) n).fire());
    }

    /** Test seam: clicks the link of the connections section with that text. */
    void clickXsltLinkForTest(String text) {
        java.util.ArrayDeque<Node> todo = new java.util.ArrayDeque<>(xsltBox.getChildren());
        while (!todo.isEmpty()) {
            Node n = todo.pop();
            if (n instanceof HBox row && row.getChildren().stream().anyMatch(c -> c instanceof Label l && l.getText().equals(text))
                    && row.getOnMouseClicked() != null) {
                row.getOnMouseClicked().handle(null);
                return;
            }
            if (n instanceof javafx.scene.Parent p) {
                todo.addAll(p.getChildrenUnmodifiable());
            }
        }
    }

    /** Test seam: the SCHEMA rows of a JSON Schema document as "keyword=value". */
    List<String> getSchemaKeywordsForTest() {
        return jsonSchemaList.getItems().stream().map(e -> e.name() + "=" + e.value()).toList();
    }

    /** Test seam: the keyword chips of a JSON Schema document ("+ minLength"). */
    List<String> getSchemaKeywordChipsForTest() {
        return jsonKeywordChips.getChildren().stream().map(n -> ((Button) n).getText()).toList();
    }

    /** Test seam: clicks a keyword chip. */
    void clickSchemaKeywordChipForTest(String chip) {
        jsonKeywordChips.getChildren().stream().filter(n -> ((Button) n).getText().equals(chip)).findFirst()
                .ifPresent(n -> ((Button) n).fire());
    }

    /** Test seam: commits a keyword value as the SCHEMA list does. */
    void commitSchemaKeywordForTest(String keyword, String value) {
        setSchemaKeyword(keyword, value);
    }

    /** Test seam: the required switch of a property schema, or {@code null} when it is not shown. */
    Boolean getSchemaRequiredForTest() {
        return jsonRequiredCheck.isVisible() ? jsonRequiredCheck.isSelected() : null;
    }

    /** Test seam: ticks / unticks the required switch as the user would. */
    void toggleSchemaRequiredForTest() {
        jsonRequiredCheck.setSelected(!jsonRequiredCheck.isSelected());
        onJsonRequiredToggled();
    }

    /** Test seam: the sample instance shown, or {@code null}. */
    String getSchemaSampleForTest() {
        return jsonSampleValue.isVisible() ? jsonSampleValue.getText() : null;
    }

    /** Test seam: commits the Name field as if Enter was pressed. */
    void commitNameForTest() {
        commit(this::commitName);
    }

    /**
     * Name-bearing nodes whose name may be edited: elements, attributes, and named types/groups.
     * The schema root and structural compositors (sequence/choice/restriction/content models …)
     * have no name attribute — a rename there is meaningless and could corrupt the document.
     */
    private static boolean nameEditable(XsdNode node) {
        return switch (node.getNodeType()) {
            case ELEMENT, ATTRIBUTE -> true;
            case COMPLEX_TYPE, SIMPLE_TYPE, GROUP, ATTRIBUTE_GROUP ->
                    node.getName() != null && !node.getName().isBlank();
            default -> false;
        };
    }

    // ----- refresh / populate ---------------------------------------------

    private void refresh() {
        showEmptyHint(null);
        updateDisplaySettings();
        XsdNode selected = editorHost.activeSelectedNodeProperty().get();
        XmlNode xmlSelected = editorHost.activeXmlNodeProperty().get();
        var jsonSelected = editorHost.activeJsonNodeProperty().get();
        currentXsdNode = selected;
        currentXmlNode = selected == null ? xmlSelected : null;
        currentJsonNode = (selected == null && xmlSelected == null) ? jsonSelected : null;
        XmlDeclEdit previousDecl = xmlDeclEdit;
        xmlDeclEdit = null;
        updateFacets(selected, editorHost.getActiveSchemaRoot().orElse(null));
        updating = true;
        try {
            resetXmlNodeSections();
            resetFigmaRows();
            show(jsonSchemaSection, false);
            queryMode = false;
            htmlMode = false;
            htmlElementStart = -1;
            jsonSchemaMode = false;
            jsonSchemaPath = null;
            yamlMode = false;
            csvMode = false;
            csvFieldStart = -1;
            markdownMode = false;
            markdownKind = null;
            markdownStart = -1;
            textMode = false;
            logMode = false;
            textEntryLine = -1;
            docSection.setText(I18n.t("InspectorPanel.docSection.text"));
            csvRowIndex = -1;
            show(attrAddRow, true);
            attributesSection.setText(I18n.t("InspectorPanel.attributesSection.text"));
            jsonKeywordsLabel.setText(I18n.t("InspectorPanel.jsonKeywordsLabel.text"));
            for (Node part : new Node[]{jsonRequiredCheck, jsonKeywordsLabel, jsonKeywordChips, jsonSampleLabel, jsonSampleValue}) {
                show(part, false);
            }
            jsonSchemaList.setOnValueCommit(null);
            jsonSchemaList.setOnDelete(null);
            jsonSchemaSection.setText(I18n.t("InspectorPanel.jsonSchemaSection.text"));
            cssKey.setText(I18n.t("InspectorPanel.cssSelector.text"));
            nodeSection.setText(I18n.t("InspectorPanel.node-xpath.text"));
            show(xpathLabel, true);
            show(xpathBox, true);
            if (selected != null) {
                populateXsdNode(selected);
            } else if (currentXmlNode instanceof XmlElement el) {
                populateXmlNode(el);
            } else if (currentXmlNode != null) {
                populateXmlOtherNode(currentXmlNode);
            } else if (currentJsonNode != null) {
                populateJsonNode(currentJsonNode);
            } else if (queryDocument()) {
                populateQuery();
            } else if (htmlDocument()) {
                populateHtml();
            } else if (csvDocument()) {
                populateCsv();
            } else if (markdownDocument()) {
                populateMarkdown();
            } else if (logDocument()) {
                populateLog();
            } else if (textDocument()) {
                populateText();
            } else {
                populateCaret();
            }
            applyTypeLock(selected != null ? editorHost.activeSelectionTypeFrame().orElse(null) : null);
            updateNameDisplay();
            updatePosition();
            orderSections(currentXmlNode != null || currentJsonNode != null);
            updateValueSections();
            updateRowSections();
            if (xmlDeclEdit == null || previousDecl == null
                    || !xmlDeclEdit.xpath().equals(previousDecl.xpath())) {
                confirmedShared.clear(); // agreement to change a shared component is per element
            }
        } finally {
            updating = false;
        }
    }

    /**
     * Shows a node of a named type's frame (Graphic view) read-only: a note names the type and
     * "Edit type" opens it; the editing sections are disabled. Edits would be refused anyway
     * ({@code EditorHost} checks the selection), this makes it visible.
     *
     * @param frame the frame the node lies in, or null to make the inspector editable again
     */
    private void applyTypeLock(org.fxt.freexmltoolkit.controls.v2.view.TypeFrame frame) {
        typeLock = frame;
        boolean locked = frame != null;
        if (locked) {
            typeLockInfo.setText(I18n.t("InspectorPanel.part-of-type-it-is", frame.typeName()));
            nameField.setEditable(false);
        }
        show(typeLockBox, locked);
        editLockedTypeButton.setDisable(!locked || frame.type() == null || frame.type().getName() == null);
        for (TitledPane section : new TitledPane[]{namespaceSection, typeFacetsSection, cardUseSection,
                contentSection, constraintsSection, advancedSection, schemaSection, definitionSection,
                xsdValueSection, derivationSection}) {
            Node content = sectionContent(section);
            if (content != null) {
                content.setDisable(locked);
            }
        }
        docBox.setDisable(locked);
    }

    /** @return the type frame that keeps the shown node read-only, or null (tests) */
    org.fxt.freexmltoolkit.controls.v2.view.TypeFrame typeLock() {
        return typeLock;
    }

    @FXML
    public void onEditLockedType() {
        if (typeLock != null && typeLock.type() != null && typeLock.type().getName() != null) {
            editorHost.openTypeEditorTab(typeLock.type().getName());
        }
    }

    /**
     * DISPLAY: view settings that change the diagrams on the fly. Bound both ways to the shared
     * {@link XsdDiagramOptions}, so the View menu and every open diagram follow.
     */
    private void initDisplaySettings() {
        showConstraintsCheck.selectedProperty().bindBidirectional(XsdDiagramOptions.showConstraintsProperty());
        showConstraintTargetsCheck.selectedProperty().bindBidirectional(XsdDiagramOptions.showConstraintTargetsProperty());
        showConstraintTargetsCheck.disableProperty().bind(XsdDiagramOptions.showConstraintsProperty().not());
    }

    /** The DISPLAY section only holds XSD diagram settings so far: shown for XSD documents. */
    private void updateDisplaySettings() {
        boolean xsd = editorHost.getActiveDocument()
                .map(doc -> doc.getFileType() == EditorFileType.XSD).orElse(false);
        displaySettingsSection.setVisible(xsd);
        displaySettingsSection.setManaged(xsd);
    }

    /** Hides the optional read-only rows and boxes; each populate path re-shows what applies. */
    private void resetFigmaRows() {
        usedInRequest++;
        for (HBox row : new HBox[]{depthRow, cssRow, namespaceRow, schemaTypeRow, baseTypeRow, derivationRow, orderRow,
                xmlMinRow, xmlMaxRow, xmlUseRow, xmlNillableRow, xmlDefaultRow, xmlFixedRow}) {
            showRow(row, false);
        }
        show(valueCheckBox, false);
        show(examplesBox, false);
        show(validChildrenBox, false);
        show(siblingsBox, false);
        show(usedInBox, false);
        show(xmlSchemaDocValue, false);
        show(xmlDocTagsValue, false);
        show(xmlAppInfoBox, false);
        show(missingAttrBox, false);
        missingAttrPane.getChildren().clear();
        show(deleteConstraintButton, true);
        show(facetAddRow, true);
        show(facetHint, false);
        show(declarationBox, false);
        usedInList.getChildren().clear();
        exampleValuesPane.getChildren().clear();
        validChildrenPane.getChildren().clear();
        siblingsPane.getChildren().clear();
    }

    /**
     * The header shows the editable name field for nameable nodes (also when the name is still
     * blank, e.g. a {@code ref=} declaration or an empty JSON key), otherwise a plain title.
     */
    private void updateNameDisplay() {
        boolean editable = nameField.isEditable();
        nameField.setPromptText(editable ? I18n.t("InspectorPanel.unnamed") : "");
        show(nameField, editable);
        show(nodeHeaderName, !editable);
    }

    /** The Depth row: nesting level below the document/schema root, hidden while unknown. */
    private void showDepth(int depth) {
        showValue(depthRow, depthValue, depth < 0 ? null : Integer.toString(depth));
    }

    /** "Ln x · Col y" of the caret — only meaningful (and shown) in the Text view. */
    private void updatePosition() {
        boolean text = editorHost.getActiveDocument().isPresent()
                && editorHost.activeViewModeProperty().get() == org.fxt.freexmltoolkit.controls.shell.editor.ViewMode.TEXT;
        if (text) {
            int[] lc = editorHost.getActiveCaretLineColumn();
            positionValue.setText(I18n.t("InspectorPanel.ln-col", lc[0], lc[1]));
        }
        showRow(positionRow, text);
    }

    /** Shows a read-only value row, or hides it for a blank value. */
    private void showValue(HBox row, Label label, String value) {
        boolean shown = value != null && !value.isBlank() && !PLACEHOLDER.equals(value);
        label.setText(shown ? value : PLACEHOLDER);
        showRow(row, shown);
    }

    /**
     * Remembers the FXML order (used for XSD nodes) and builds the order for XML / JSON nodes:
     * value, attributes and entry helpers first, then documentation, the node's path, and the
     * schema declaration last. Also restores and saves each section's expanded state.
     */
    private void initSectionOrder() {
        List<Node> fxmlOrder = List.copyOf(sectionsBox.getChildren());
        // XSD: what defines the node first, its path and the view settings last
        List<Node> xsdFirst = List.of(problemsSection, schemaSection, definitionSection, typeFacetsSection, cardUseSection,
                xsdValueSection, derivationSection, constraintsSection, usedInSection, docSection, advancedSection);
        List<Node> xsdLast = List.of(nodeSection, namespaceSection, displaySettingsSection);
        List<Node> xsd = new ArrayList<>(xsdFirst);
        fxmlOrder.stream().filter(n -> !xsd.contains(n) && !xsdLast.contains(n)).forEach(xsd::add);
        xsd.addAll(xsdLast);
        schemaOrder = List.copyOf(xsd);
        List<Node> first = List.of(displaySettingsSection, problemsSection, valueSection, jsonSchemaSection,
                attributesSection, structureSection, contentSection, piSection, declarationSection, docSection, nodeSection,
                namespaceSection, typeFacetsSection, cardUseSection, advancedSection, constraintsSection);
        List<Node> order = new ArrayList<>(first);
        int afterCardinality = order.indexOf(cardUseSection) + 1;
        order.add(afterCardinality, xsdValueSection);
        schemaOrder.stream().filter(n -> !order.contains(n)).forEach(order::add);
        instanceOrder = List.copyOf(order);
        // XSLT: an instruction is edited in its attributes; what it is connected to and the debugger follow
        List<Node> xslt = new ArrayList<>(List.of(displaySettingsSection, problemsSection, attributesSection,
                exampleValuesSection, xsltSection, debugSection, valueSection, docSection));
        instanceOrder.stream().filter(n -> !xslt.contains(n)).forEach(xslt::add);
        xsltOrder = List.copyOf(xslt);
        // XQuery: what the construct is connected to, then what it is, then the debugger
        List<Node> query = new ArrayList<>(List.of(displaySettingsSection, problemsSection, xsltSection, docSection,
                debugSection));
        instanceOrder.stream().filter(n -> !query.contains(n)).forEach(query::add);
        queryOrder = List.copyOf(query);
        // JSON Schema: the schema's keywords, its references, then the value
        List<Node> schemaDoc = new ArrayList<>(List.of(displaySettingsSection, problemsSection, jsonSchemaSection,
                xsltSection, valueSection, docSection));
        instanceOrder.stream().filter(n -> !schemaDoc.contains(n)).forEach(schemaDoc::add);
        jsonSchemaOrder = List.copyOf(schemaDoc);
        // YAML: the value and its schema, then what YAML says about it (anchors, merges, style)
        List<Node> yaml = new ArrayList<>(List.of(displaySettingsSection, problemsSection, valueSection, jsonSchemaSection,
                xsltSection, structureSection, docSection));
        instanceOrder.stream().filter(n -> !yaml.contains(n)).forEach(yaml::add);
        yamlOrder = List.copyOf(yaml);
        // CSV: the cell, its row and column, then the file
        List<Node> csv = new ArrayList<>(List.of(displaySettingsSection, problemsSection, valueSection, attributesSection,
                xsltSection, jsonSchemaSection, docSection));
        instanceOrder.stream().filter(n -> !csv.contains(n)).forEach(csv::add);
        csvOrder = List.copyOf(csv);
        // Markdown: the element's properties, where it points, then its content
        List<Node> md = new ArrayList<>(List.of(displaySettingsSection, problemsSection, attributesSection, xsltSection,
                valueSection, docSection));
        instanceOrder.stream().filter(n -> !md.contains(n)).forEach(md::add);
        markdownOrder = List.copyOf(md);
        // plain text: the character and value, the entry (key / log), the file
        List<Node> txt = new ArrayList<>(List.of(displaySettingsSection, problemsSection, xsltSection, attributesSection,
                jsonSchemaSection, docSection));
        instanceOrder.stream().filter(n -> !txt.contains(n)).forEach(txt::add);
        textOrder = List.copyOf(txt);
        // log: the entry, its exception, what is related, then the log
        List<Node> lg = new ArrayList<>(List.of(displaySettingsSection, problemsSection, attributesSection, docSection, xsltSection,
                jsonSchemaSection));
        instanceOrder.stream().filter(n -> !lg.contains(n)).forEach(lg::add);
        logOrder = List.copyOf(lg);
        for (Node n : fxmlOrder) {
            if (n instanceof TitledPane pane && pane.getId() != null) {
                SectionState.restore(pane);
            }
        }
    }

    /** Puts the sections in the order for instance (XML/JSON) nodes or schema nodes; no-op when unchanged. */
    private void orderSections(boolean instance) {
        boolean xslt = instance && currentXmlNode != null && (xsltDocument() || schematronDocument() || xprocDocument());
        List<Node> wanted = queryMode ? queryOrder : jsonSchemaMode ? jsonSchemaOrder : yamlMode ? yamlOrder : csvMode ? csvOrder
                : markdownMode ? markdownOrder : logMode ? logOrder : textMode ? textOrder
                : xslt || htmlMode ? xsltOrder : instance ? instanceOrder : schemaOrder;
        if (!wanted.isEmpty() && !sectionsBox.getChildren().equals(wanted)) {
            sectionsBox.getChildren().setAll(wanted);
        }
    }

    /** Allows or hides VALUE, ATTRIBUTES and CHILDREN &amp; SIBLINGS (see {@link #updateValueSections}). */
    private void showValueSections(boolean allowed) {
        valueSectionsAllowed = allowed;
        updateValueSections();
    }

    /** Each of VALUE, ATTRIBUTES and CHILDREN &amp; SIBLINGS shows only while one of its parts does. */
    private void updateValueSections() {
        show(valueSection, valueSectionsAllowed
                && anyVisible(xmlTextBox, childContentHint, jsonTypeRow, valueExtrasRow, valueCheckBox, examplesBox));
        show(attributesSection, valueSectionsAllowed && xmlAttrBox.isVisible());
        show(structureSection, valueSectionsAllowed && anyVisible(validChildrenBox, siblingsBox));
    }

    private static boolean anyVisible(Node... parts) {
        for (Node part : parts) {
            if (part.isVisible()) {
                return true;
            }
        }
        return false;
    }

    /** Hides all XML-node-specific sections; each populate path re-shows what it needs. */
    private void resetXmlNodeSections() {
        xsdRowSectionsAllowed = false;
        xsltRequest++;
        messageMode = false;
        xsltBox.getChildren().clear();
        debugBox.getChildren().clear();
        show(xsltSection, false);
        show(debugSection, false);
        definitionBox.getChildren().clear();
        showValueSections(false);
        show(childContentHint, false);
        show(problemsSection, false);
        problemsList.getChildren().clear();
        show(valueChoiceCombo, false);
        show(xmlTextArea, true);
        valueCheckXPath = null;
        show(valueExtrasRow, false);
        ancestorPath.getChildren().clear();
        show(ancestorPath, false);
        show(jsonTypeRow, false);
        show(jsonSchemaDoc, false);
        jsonValueView = null;
        jsonValueCheck = false;
        jsonChoices.clear();
        show(namespaceSection, false);
        showValueSections(false);
        show(contentSection, false);
        show(piSection, false);
        show(declarationSection, false);
    }

    /** Non-element XML nodes: comment / CDATA / text content, or a processing instruction. */
    private void populateXmlOtherNode(XmlNode node) {
        nameField.setEditable(false);
        nameField.setText("");
        xpathValue.setText(PLACEHOLDER);
        showXsdSections(false);

        if (node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlComment comment) {
            populateContent(I18n.t("InspectorPanel.comment"), I18n.t("InspectorPanel.comment"), comment.getText());
        } else if (node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlCData cdata) {
            populateContent("CDATA", "CDATA", cdata.getText());
        } else if (node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlText text) {
            populateContent(I18n.t("InspectorPanel.text-node"), I18n.t("InspectorPanel.text-node"), text.getText());
        } else if (node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlProcessingInstruction pi) {
            setHeader(pi.getTarget(), I18n.t("InspectorPanel.processing-instruction"));
            kindValue.setText(I18n.t("InspectorPanel.processing-instruction"));
            piTargetField.setText(pi.getTarget() == null ? "" : pi.getTarget());
            piDataField.setText(pi.getData() == null ? "" : pi.getData());
            show(piSection, true);
        } else if (node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument doc) {
            setHeader(I18n.t("InspectorPanel.xml-document"), I18n.t("InspectorPanel.document"));
            kindValue.setText(I18n.t("InspectorPanel.document"));
            declVersionField.setText(doc.getVersion() == null ? "" : doc.getVersion());
            declEncodingField.setText(doc.getEncoding() == null ? "" : doc.getEncoding());
            declStandaloneCombo.setValue(doc.getStandalone() == null ? STANDALONE_OMIT
                    : (doc.getStandalone() ? "yes" : "no"));
            show(declarationSection, true);
        } else {
            setHeader(PLACEHOLDER, I18n.t("InspectorPanel.node"));
            kindValue.setText(I18n.t("InspectorPanel.node"));
        }
        nodeIcon.setIconLiteral(XmlNodeIcons.icon(node));
        showDepth(node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument ? -1 : xmlDepth(node));
    }

    private void populateContent(String kind, String label, String text) {
        setHeader(kind, kind);
        kindValue.setText(kind);
        contentLabel.setText(label.toUpperCase(java.util.Locale.ROOT));
        contentArea.setText(text == null ? "" : text);
        show(contentSection, true);
    }

    /** An XSD comment node: only its editable content is shown (reusing the CONTENT section). */
    private void populateXsdComment(org.fxt.freexmltoolkit.controls.v2.model.XsdComment comment) {
        SelectedNodeInfo info = SelectedNodeInfo.of(comment);
        xpathValue.setText(info.xpath());
        nameField.setEditable(false);
        nameField.setText("");
        contentArea.setEditable(true);
        populateContent(I18n.t("InspectorPanel.comment"), I18n.t("InspectorPanel.comment"), comment.getContent());
        nodeIcon.setIconLiteral("bi-chat-left-text");
        showDepth(info.depth());
        show(typeFacetsSection, false);
        show(cardUseSection, false);
        show(advancedSection, false);
        show(schemaSection, false);
        show(docSection, false);
        show(constraintsSection, false);
        show(namespaceSection, false);
        showValueSections(false);
    }

    private void populateXsdNode(XsdNode node) {
        if (node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdComment comment) {
            populateXsdComment(comment);
            return;
        }
        SelectedNodeInfo info = SelectedNodeInfo.of(node);
        setHeader(blankToPlaceholder(info.name()), info.kind(), headerType(node),
                XsdNodeLabels.icon(node.getNodeType()));
        xsdRowSectionsAllowed = true;
        showProblems(editorHost.activeXsdNodeProblems());
        showXsdAncestors(node);
        populateDefinition(node);
        kindValue.setText(info.kind());
        xpathValue.setText(info.xpath());
        showDepth(info.depth());
        showValue(namespaceRow, namespaceValue, xsdNamespace(node, editorHost.getActiveSchema().orElse(null)));

        boolean isElement = node instanceof XsdElement;
        boolean isAttribute = node instanceof XsdAttribute;
        XsdNode schemaRoot = editorHost.getActiveSchemaRoot().orElse(null);
        var derivation = SchemaDerivation.of(node, schemaRoot);
        showValue(baseTypeRow, baseTypeValue, derivation.map(SchemaDerivation.Derivation::base).orElse(null));
        showValue(derivationRow, derivationValue, derivation.map(SchemaDerivation.Derivation::method).orElse(null));
        showValue(orderRow, orderValue, SchemaDerivation.order(node).orElse(null));
        loadUsedIn(node);

        nameField.setEditable(nameEditable(node));
        nameField.setText(blankToPlaceholder(info.name()).equals(PLACEHOLDER) ? "" : info.name());

        // Type: the picker lists the schema's named types (own, included, imported with prefix) and
        // every built-in type with an explanation; choices are built when the dropdown opens.
        typePicker.setChoices(() -> editorHost.getActiveSchema()
                .map(TypeChoices::of)
                .orElseGet(() -> TypeChoices.of(editorHost.getActiveSchemaRoot().orElse(null),
                        editorHost.getActiveNamedTypes())));
        typePicker.setValue(PLACEHOLDER.equals(info.type()) ? "" : info.type());
        // A reference takes its type from the referenced declaration (XsdEditRules.changeType)
        boolean typeFromRef = (isElement || isAttribute)
                && org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.changeType(node, "xs:string").isBlocked();
        typePicker.setPromptText(typeFromRef ? I18n.t("InspectorPanel.from-the-referenced-declaration")
                : PLACEHOLDER.equals(info.type()) ? I18n.t("InspectorPanel.anonymous-type") : "");
        typePicker.setDisable(typeFromRef);
        showRow(typeRow, isElement || isAttribute);

        // Cardinality (elements only)
        int min = node.getMinOccurs();
        int max = node.getMaxOccurs();
        minSpinner.getValueFactory().setValue(Math.max(0, min));
        boolean unbounded = max == XsdNode.UNBOUNDED || max >= Integer.MAX_VALUE;
        unboundedCheck.setSelected(unbounded);
        maxSpinner.setDisable(unbounded);
        maxSpinner.getValueFactory().setValue(unbounded ? Math.max(1, min) : Math.max(0, max));
        // Elements and particles (sequence/choice/all, group refs, xs:any) carry min/maxOccurs.
        boolean hasOccurs = isElement || isParticle(node);
        showRow(minRow, hasOccurs);
        showRow(maxRow, hasOccurs);

        // Use (attributes only)
        if (isAttribute) {
            String use = ((XsdAttribute) node).getUse();
            useCombo.setValue(use == null || use.isBlank() ? "optional" : use);
        }
        showRow(useRow, isAttribute);

        // Form (elements + attributes)
        String form = isElement ? ((XsdElement) node).getForm() : isAttribute ? ((XsdAttribute) node).getForm() : null;
        formCombo.setValue(form == null ? "" : form);
        showRow(formRow, isElement || isAttribute);

        // Element-only constraints
        if (isElement) {
            XsdElement el = (XsdElement) node;
            nillableCheck.setSelected(el.isNillable());
            abstractCheck.setSelected(el.isAbstract());
            fixedField.setText(el.getFixed() == null ? "" : el.getFixed());
            substCombo.getItems().setAll(globalNames(org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.ELEMENT).stream()
                    .filter(n -> !localName(n).equals(el.getName())).toList());
            setComboValue(substCombo, el.getSubstitutionGroup());
        } else if (isAttribute) {
            fixedField.setText(((XsdAttribute) node).getFixed() == null ? "" : ((XsdAttribute) node).getFixed());
        }
        showRow(nillableRow, isElement);
        showRow(abstractRow, isElement);
        showRow(fixedRow, isElement || isAttribute);
        showRow(substRow, isElement);

        // Advanced attributes (default/ref/block/final/mixed + wildcard), toggled per node type.
        populateAdvanced(node, isElement, isAttribute);

        // Schema-level attributes (only for the xs:schema root).
        boolean isSchema = node instanceof XsdSchema;
        if (isSchema) {
            XsdSchema sc = (XsdSchema) node;
            schemaTargetNsField.setText(sc.getTargetNamespace() == null ? "" : sc.getTargetNamespace());
            schemaVersionField.setText(sc.getVersion() == null ? "" : sc.getVersion());
            schemaElementFormCombo.setValue(sc.getElementFormDefault() == null ? "" : sc.getElementFormDefault());
            schemaAttributeFormCombo.setValue(sc.getAttributeFormDefault() == null ? "" : sc.getAttributeFormDefault());
            java.util.List<XsdNode> refs = new ArrayList<>();
            for (XsdNode child : sc.getChildren()) {
                if (child instanceof XsdImport || child instanceof XsdInclude) {
                    refs.add(child);
                }
            }
            schemaRefList.getItems().setAll(refs);
        }
        show(schemaSection, isSchema);

        // Documentation (all nodes). The parser stores annotation text in the multi-language
        // `documentations` list (the legacy single `documentation` String is only set after an
        // inline edit), so read the list first and fall back to the legacy field.
        docEditor.setEntries(resolveXsdDocEntries(node));
        appInfoFieldsEditor.setAppinfo(node.getAppinfo());
        appinfoArea.setEditable(true);
        appinfoArea.setText(node.getAppinfoAsString() == null ? "" : node.getAppinfoAsString());
        show(docBox, true);

        // Section visibility: TYPE & FACETS only when a type field or facets apply;
        // CARDINALITY & USE only for elements/attributes; DOCUMENTATION for all nodes.
        boolean facets = facetsApplicable(node, schemaRoot);
        show(facetBox, facets);
        updateFacetAddRow(node, info.type());
        show(typeFacetsSection, isElement || isAttribute || facets || derivation.isPresent());
        show(cardUseSection, isElement || isAttribute || isParticle(node));
        // Identity constraints / assertions (read-only) — shown only when the node has any.
        java.util.List<SchemaConstraints.ConstraintInfo> constraints = SchemaConstraints.collect(node);
        constraintsTable.getItems().setAll(constraints);
        // Identity constraints can only be added to elements; the read-only table shows any node's.
        show(constraintAddBox, isElement);
        show(constraintsSection, isElement || !constraints.isEmpty());
        show(docSection, true);
        show(namespaceSection, false);
        showValueSections(false);
        updateRowSections();
    }

    // ----- DEFINITION: what defines a node that is no element / attribute / type ------------

    /**
     * DEFINITION: the properties of the node kinds the other sections do not cover - the base of a
     * restriction / extension, a list's item type, a union's member types, an identity
     * constraint's selector / fields / refer, an assertion's test, an alternative's test / type,
     * an import / include, a notation, an open content's mode, the ref of a group reference. Each
     * change is one command (one undo step); a change the schema rules refuse is reported.
     */
    private void populateDefinition(XsdNode node) {
        definitionBox.getChildren().clear();
        XsdSchema schema = editorHost.getActiveSchemaModel().orElse(null);
        switch (node) {
            case org.fxt.freexmltoolkit.controls.v2.model.XsdRestriction r -> definitionBox.getChildren().add(
                    typeRow("InspectorPanel.def-base", r.getBase(), schema, base -> runXsd((ctx, n) -> property(ctx, n, "base",
                            r::getBase, r::setBase, blankToNull(base)))));
            case org.fxt.freexmltoolkit.controls.v2.model.XsdExtension x -> definitionBox.getChildren().add(
                    typeRow("InspectorPanel.def-base", x.getBase(), schema, base -> runXsd((ctx, n) -> property(ctx, n, "base",
                            x::getBase, x::setBase, blankToNull(base)))));
            case org.fxt.freexmltoolkit.controls.v2.model.XsdList l -> definitionBox.getChildren().add(
                    typeRow("InspectorPanel.def-item-type", l.getItemType(), schema, type -> runXsd((ctx, n) -> property(ctx, n,
                            "itemType", l::getItemType, l::setItemType, blankToNull(type)))));
            case org.fxt.freexmltoolkit.controls.v2.model.XsdUnion u -> definitionBox.getChildren().add(
                    textRow("InspectorPanel.def-member-types", u.getMemberTypes() == null ? "" : String.join(" ", u.getMemberTypes()),
                            text -> runXsd((ctx, n) -> property(ctx, n, "memberTypes", () -> List.copyOf(u.getMemberTypes()),
                                    u::setMemberTypes, splitList(text)))));
            case org.fxt.freexmltoolkit.controls.v2.model.XsdIdentityConstraint ic -> populateIdentityConstraint(ic, schema);
            case org.fxt.freexmltoolkit.controls.v2.model.XsdAssert a -> {
                TextArea test = new TextArea(a.getTest() == null ? "" : a.getTest());
                TextField ns = new TextField(a.getXpathDefaultNamespace() == null ? "" : a.getXpathDefaultNamespace());
                Runnable save = () -> {
                    if (java.util.Objects.equals(nz(a.getTest()), test.getText())
                            && java.util.Objects.equals(a.getXpathDefaultNamespace(), blankToNull(ns.getText()))) {
                        return;
                    }
                    runChecked(org.fxt.freexmltoolkit.controls.v2.editor.commands.AssertCommands.checkTest(test.getText()),
                            () -> runXsd((ctx, n) -> new org.fxt.freexmltoolkit.controls.v2.editor.commands.AssertCommands.Edit(a,
                                    test.getText(), blankToNull(ns.getText()))));
                };
                definitionBox.getChildren().addAll(areaBlock("InspectorPanel.def-test", test, save),
                        fieldRow("InspectorPanel.def-xpath-default-namespace", ns, save));
            }
            case org.fxt.freexmltoolkit.controls.v2.model.XsdAlternative alt -> definitionBox.getChildren().addAll(
                    textRow("InspectorPanel.def-test", alt.getTest(), text -> runXsd((ctx, n) -> property(ctx, n, "test",
                            alt::getTest, alt::setTest, blankToNull(text)))),
                    typeRow("InspectorPanel.def-type", alt.getType(), schema, type -> runXsd((ctx, n) -> property(ctx, n, "type",
                            alt::getType, alt::setType, blankToNull(type)))));
            case org.fxt.freexmltoolkit.controls.v2.model.XsdSchemaReference ref -> {
                boolean isImport = ref instanceof XsdImport;
                TextField ns = new TextField(isImport ? nz(((XsdImport) ref).getNamespace()) : "");
                TextField location = new TextField(nz(ref.getSchemaLocation()));
                Runnable save = () -> {
                    var command = new org.fxt.freexmltoolkit.controls.v2.editor.commands.EditSchemaReferenceCommand(ref,
                            isImport ? blankToNull(ns.getText()) : null, blankToNull(location.getText()));
                    if (command.changesSomething()) {
                        runChecked(command.check(), () -> runXsd((ctx, n) -> command));
                    }
                };
                if (isImport) {
                    definitionBox.getChildren().add(fieldRow("InspectorPanel.def-namespace", ns, save));
                }
                definitionBox.getChildren().add(fieldRow("InspectorPanel.def-schema-location", location, save));
            }
            case org.fxt.freexmltoolkit.controls.v2.model.XsdNotation notation -> {
                TextField pub = new TextField(nz(notation.getPublicId()));
                TextField sys = new TextField(nz(notation.getSystemId()));
                Runnable save = () -> {
                    if (java.util.Objects.equals(notation.getPublicId(), blankToNull(pub.getText()))
                            && java.util.Objects.equals(notation.getSystemId(), blankToNull(sys.getText()))) {
                        return;
                    }
                    var command = new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeNotationCommand(notation,
                            blankToNull(pub.getText()), blankToNull(sys.getText()));
                    runChecked(command.check(), () -> runXsd((ctx, n) -> command));
                };
                definitionBox.getChildren().addAll(fieldRow("InspectorPanel.def-public", pub, save),
                        fieldRow("InspectorPanel.def-system", sys, save));
            }
            case org.fxt.freexmltoolkit.controls.v2.model.XsdOpenContent oc -> {
                ComboBox<org.fxt.freexmltoolkit.controls.v2.model.XsdOpenContent.Mode> mode = new ComboBox<>();
                mode.getItems().setAll(org.fxt.freexmltoolkit.controls.v2.model.XsdOpenContent.Mode.values());
                mode.setValue(oc.getMode());
                mode.valueProperty().addListener((o, was, isNow) -> {
                    if (isNow != null && isNow != oc.getMode()) {
                        runXsd((ctx, n) -> property(ctx, n, "mode", oc::getMode, oc::setMode, isNow));
                    }
                });
                definitionBox.getChildren().add(row("InspectorPanel.def-mode", mode));
            }
            case org.fxt.freexmltoolkit.controls.v2.model.XsdGroup g when g.getRef() != null && !g.getRef().isBlank() ->
                    definitionBox.getChildren().add(refRow(g.getRef(), org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.GROUP,
                            text -> runXsd((ctx, n) -> property(ctx, n, "ref", g::getRef, g::setRef, blankToNull(text)))));
            case org.fxt.freexmltoolkit.controls.v2.model.XsdAttributeGroup ag when ag.getRef() != null && !ag.getRef().isBlank() ->
                    definitionBox.getChildren().add(refRow(ag.getRef(), org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.ATTRIBUTE_GROUP,
                            text -> runXsd((ctx, n) -> property(ctx, n, "ref", ag::getRef, ag::setRef, blankToNull(text)))));
            default -> {
                // the other sections cover this node
            }
        }
    }

    /** key / unique / keyref: selector, fields (one per line) and - for a keyref - the key it refers to. */
    private void populateIdentityConstraint(org.fxt.freexmltoolkit.controls.v2.model.XsdIdentityConstraint ic, XsdSchema schema) {
        boolean keyref = ic instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdKeyRef;
        TextField selector = new TextField(ic.getSelector() == null ? "" : nz(ic.getSelector().getXpath()));
        TextArea fields = new TextArea(String.join("\n", ic.getFields().stream().map(f -> nz(f.getXpath())).toList()));
        ComboBox<String> refer = new ComboBox<>();
        refer.setEditable(true);
        if (keyref) {
            refer.getItems().setAll(identityConstraintNames(schema, ic));
            setComboValue(refer, ((org.fxt.freexmltoolkit.controls.v2.model.XsdKeyRef) ic).getRefer());
        }
        Runnable save = () -> {
            List<String> fieldList = java.util.Arrays.stream(fields.getText().split("\\R")).map(String::trim)
                    .filter(f -> !f.isEmpty()).toList();
            String oldSelector = ic.getSelector() == null ? "" : nz(ic.getSelector().getXpath());
            List<String> oldFields = ic.getFields().stream().map(f -> nz(f.getXpath())).toList();
            String oldRefer = keyref ? nz(((org.fxt.freexmltoolkit.controls.v2.model.XsdKeyRef) ic).getRefer()) : "";
            if (oldSelector.equals(selector.getText().trim()) && oldFields.equals(fieldList)
                    && (!keyref || oldRefer.equals(comboText(refer)))) {
                return;
            }
            var command = new org.fxt.freexmltoolkit.controls.v2.editor.commands.EditIdentityConstraintCommand(ic,
                    ic.getName(), selector.getText(), fieldList, keyref ? comboText(refer) : null);
            runChecked(command.check(), () -> runXsd((ctx, n) -> command));
        };
        definitionBox.getChildren().addAll(fieldRow("InspectorPanel.def-selector", selector, save),
                areaBlock("InspectorPanel.def-fields", fields, save));
        if (keyref) {
            commitComboOnEnterAndBlur(refer, text -> save.run());
            definitionBox.getChildren().add(row("InspectorPanel.def-refer", refer));
        }
    }

    /** @return the names of the schema's key / unique constraints (what a keyref may refer to) */
    private static List<String> identityConstraintNames(XsdSchema schema, XsdNode except) {
        java.util.TreeSet<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        java.util.ArrayDeque<XsdNode> todo = new java.util.ArrayDeque<>();
        if (schema != null) {
            todo.add(schema);
        }
        java.util.Set<XsdNode> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        while (!todo.isEmpty()) {
            XsdNode n = todo.pop();
            if (!seen.add(n)) {
                continue; // the model is a tree; this only guards against a cycle
            }
            if (n != except && (n.getNodeType() == org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.KEY
                    || n.getNodeType() == org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.UNIQUE)
                    && n.getName() != null && !n.getName().isBlank()) {
                names.add(n.getName());
            }
            todo.addAll(n.getChildren());
        }
        return List.copyOf(names);
    }

    private <T> org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdCommand property(
            org.fxt.freexmltoolkit.controls.v2.editor.XsdEditorContext ctx, XsdNode node, String name,
            java.util.function.Supplier<T> getter, java.util.function.Consumer<T> setter, T value) {
        var command = new org.fxt.freexmltoolkit.controls.v2.editor.commands.SetNodePropertyCommand<>(ctx, node, name,
                getter, setter, value);
        return command.changesSomething() ? command : null;
    }

    /** A DEFINITION edit as one command on the selected node (only a genuine user change). */
    private void runXsd(java.util.function.BiFunction<org.fxt.freexmltoolkit.controls.v2.editor.XsdEditorContext, XsdNode,
            org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdCommand> factory) {
        commit(() -> editorHost.executeActiveXsd(factory));
    }

    /** Runs {@code edit} unless {@code check} refuses it - then says why. */
    private void runChecked(org.fxt.freexmltoolkit.controls.v2.editor.commands.EditCheck check, Runnable edit) {
        if (updating) {
            return;
        }
        if (check != null && check.isBlocked()) {
            org.fxt.freexmltoolkit.controls.shell.schema.EditRuleDialogs.showBlocked(
                    getScene() == null ? null : getScene().getWindow(), I18n.t("InspectorPanel.definitionSection.text"), check);
            debounce.playFromStart(); // show the unchanged values again
            return;
        }
        edit.run();
    }

    private HBox row(String labelKey, Node editor) {
        Label label = new Label(I18n.t(labelKey));
        label.getStyleClass().add("fxt-inspector-key");
        label.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        if (editor instanceof javafx.scene.layout.Region region) {
            region.setMaxWidth(Double.MAX_VALUE);
        }
        editor.getStyleClass().add("fxt-inspector-edit");
        HBox.setHgrow(editor, javafx.scene.layout.Priority.ALWAYS);
        HBox row = new HBox(label, editor);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        row.getStyleClass().add("fxt-inspector-row");
        return row;
    }

    private HBox fieldRow(String labelKey, TextField field, Runnable save) {
        field.getStyleClass().add("fxt-inspector-mono");
        commitOnEnterAndBlur(field, save);
        return row(labelKey, field);
    }

    private HBox textRow(String labelKey, String value, java.util.function.Consumer<String> save) {
        TextField field = new TextField(value == null ? "" : value);
        String original = field.getText();
        return fieldRow(labelKey, field, () -> {
            if (!field.getText().equals(original)) {
                save.accept(field.getText());
            }
        });
    }

    /** A multi-line value under its label; saved when the field loses the focus or on Ctrl+Enter. */
    private VBox areaBlock(String labelKey, TextArea area, Runnable save) {
        Label label = new Label(I18n.t(labelKey));
        label.getStyleClass().add("fxt-inspector-sublabel");
        area.setWrapText(true);
        area.setPrefRowCount(2);
        area.getStyleClass().addAll("fxt-inspector-edit", "fxt-inspector-edit-boxed", "fxt-inspector-mono");
        String[] original = {area.getText()};
        Runnable saveIfChanged = () -> {
            if (!area.getText().equals(original[0])) {
                original[0] = area.getText();
                save.run();
            }
        };
        area.focusedProperty().addListener((o, was, isNow) -> {
            if (!isNow) {
                saveIfChanged.run();
            }
        });
        area.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER && e.isShortcutDown()) {
                saveIfChanged.run();
                e.consume();
            }
        });
        return new VBox(6, label, area);
    }

    /** A type reference row: the same type picker as the element's Type. */
    private HBox typeRow(String labelKey, String value, XsdSchema schema, java.util.function.Consumer<String> save) {
        TypePickerField picker = new TypePickerField();
        picker.setChoices(() -> TypeChoices.of(schema));
        picker.setValue(value == null ? "" : value);
        picker.getEditor().getStyleClass().add("fxt-inspector-mono");
        String original = value == null ? "" : value;
        java.util.function.Consumer<String> commitType = type -> {
            if (!nz(type).trim().equals(original)) {
                save.accept(nz(type).trim());
            }
        };
        picker.setOnCommit(commitType);
        picker.getProperties().put(TYPE_COMMIT, commitType); // test hook: the popup is not driven in tests
        return row(labelKey, picker);
    }

    /** A ref row of a group / attribute group reference: the schema's global ones to pick from. */
    private HBox refRow(String value, org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType kind,
            java.util.function.Consumer<String> save) {
        ComboBox<String> combo = new ComboBox<>();
        combo.setEditable(true);
        combo.getItems().setAll(globalNames(kind));
        setComboValue(combo, value);
        commitComboOnEnterAndBlur(combo, save);
        combo.getStyleClass().add("fxt-inspector-mono");
        return row("InspectorPanel.def-ref", combo);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static List<String> splitList(String text) {
        return text == null || text.isBlank() ? List.of() : List.of(text.trim().split("\\s+"));
    }

    /**
     * @return the control with the given CSS id inside the sections, also while a section is
     * collapsed or not yet skinned (tests)
     */
    Node sectionNodeForTest(String id) {
        java.util.ArrayDeque<Node> todo = new java.util.ArrayDeque<>(sectionsBox.getChildren());
        while (!todo.isEmpty()) {
            Node n = todo.pop();
            if (id.equals(n.getId())) {
                return n;
            }
            if (n instanceof TitledPane pane && sectionContent(pane) != null) {
                todo.add(sectionContent(pane));
            } else if (n instanceof javafx.scene.Parent parent) {
                todo.addAll(parent.getChildrenUnmodifiable());
            }
        }
        return null;
    }

    /** Node property holding the content of a section that has not been shown yet. */
    private static final String DEFERRED_CONTENT = "fxt.inspector.deferredContent";

    /**
     * Keeps the content of every section that is hidden now out of the scene graph until the
     * section is shown for the first time. Most sections serve one kind of document (XSD, XSLT,
     * JSON Schema, CSV, logs …); in the scene graph each costs CSS and layout passes although it
     * is hidden - on a slow computer several seconds when the inspector first appears. The
     * controls themselves exist from the start and are filled as usual while they wait.
     */
    private void deferHiddenSectionContent() {
        for (Node n : sectionsBox.getChildren()) {
            if (!(n instanceof TitledPane pane) || pane.isVisible() || pane.getContent() == null) {
                continue;
            }
            pane.getProperties().put(DEFERRED_CONTENT, pane.getContent());
            pane.setContent(null);
            pane.visibleProperty().addListener(new javafx.beans.value.ChangeListener<>() {
                @Override
                public void changed(javafx.beans.value.ObservableValue<? extends Boolean> obs, Boolean was, Boolean now) {
                    if (now) {
                        pane.visibleProperty().removeListener(this);
                        pane.setContent((Node) pane.getProperties().remove(DEFERRED_CONTENT));
                    }
                }
            });
        }
    }

    /** @return the content of a section, also while it waits for its first showing */
    private static Node sectionContent(TitledPane pane) {
        Object deferred = pane.getProperties().get(DEFERRED_CONTENT);
        return deferred instanceof Node node ? node : pane.getContent();
    }

    /** @return the number of nodes the inspector has in the scene graph (tests) */
    int sceneGraphNodeCount() {
        java.util.ArrayDeque<Node> todo = new java.util.ArrayDeque<>(List.of(this));
        int count = 0;
        while (!todo.isEmpty()) {
            Node n = todo.pop();
            count++;
            if (n instanceof javafx.scene.Parent parent) {
                todo.addAll(parent.getChildrenUnmodifiable());
            }
        }
        return count;
    }

    /** @return the labels of the DEFINITION rows (tests) */
    public List<String> getDefinitionLabels() {
        List<String> labels = new ArrayList<>();
        for (Node n : definitionBox.getChildren()) {
            Node first = n instanceof HBox h ? h.getChildren().get(0) : n instanceof VBox v ? v.getChildren().get(0) : null;
            if (first instanceof Label l) {
                labels.add(l.getText());
            }
        }
        return labels;
    }

    /** Sets the text of a DEFINITION field and commits it as the user would (tests). */
    void editDefinitionForTest(String label, String text) {
        for (Node n : definitionBox.getChildren()) {
            Node first = n instanceof HBox h ? h.getChildren().get(0) : n instanceof VBox v ? v.getChildren().get(0) : null;
            if (!(first instanceof Label l) || !label.equals(l.getText())) {
                continue;
            }
            Node editor = n instanceof HBox h ? h.getChildren().get(1) : ((VBox) n).getChildren().get(1);
            switch (editor) {
                case TypePickerField picker -> {
                    @SuppressWarnings("unchecked")
                    var commitType = (java.util.function.Consumer<String>) picker.getProperties().get(TYPE_COMMIT);
                    commitType.accept(text);
                }
                case ComboBox<?> combo -> {
                    combo.getEditor().setText(text);
                    combo.fireEvent(new javafx.event.ActionEvent());
                }
                case TextField field -> {
                    field.setText(text);
                    field.fireEvent(new javafx.event.ActionEvent());
                }
                case TextArea area -> {
                    area.setText(text);
                    area.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "",
                            javafx.scene.input.KeyCode.ENTER, false, true, false, true));
                }
                default -> {
                }
            }
            return;
        }
        throw new IllegalArgumentException("No DEFINITION row " + label);
    }

    /**
     * The type the header names after the kind: an element's / attribute's type (or the
     * declaration it refers to), a restriction's / extension's base, a list's item type, …
     */
    private String headerType(XsdNode node) {
        String ref = node instanceof XsdElement el ? el.getRef() : node instanceof XsdAttribute at ? at.getRef()
                : node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdGroup g ? g.getRef()
                : node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdAttributeGroup ag ? ag.getRef() : null;
        if (ref != null && !ref.isBlank()) {
            return I18n.t("InspectorPanel.header-ref", ref);
        }
        String type = switch (node) {
            case XsdElement el -> el.getType();
            case XsdAttribute at -> at.getType();
            case org.fxt.freexmltoolkit.controls.v2.model.XsdRestriction r -> r.getBase();
            case org.fxt.freexmltoolkit.controls.v2.model.XsdExtension x -> x.getBase();
            case org.fxt.freexmltoolkit.controls.v2.model.XsdList l -> l.getItemType();
            case org.fxt.freexmltoolkit.controls.v2.model.XsdUnion u -> u.getMemberTypes() == null ? null
                    : String.join(" ", u.getMemberTypes());
            case org.fxt.freexmltoolkit.controls.v2.model.XsdKeyRef kr -> kr.getRefer();
            case org.fxt.freexmltoolkit.controls.v2.model.XsdAlternative a -> a.getType();
            case XsdImport imp -> imp.getNamespace();
            case org.fxt.freexmltoolkit.controls.v2.model.XsdSchemaReference sr -> sr.getSchemaLocation();
            default -> SchemaDerivation.of(node, editorHost.getActiveSchemaRoot().orElse(null))
                    .map(SchemaDerivation.Derivation::base).orElse(null);
        };
        return type == null || type.isBlank() ? null : type;
    }

    /** Header path of an XSD node: its ancestors from the schema, each a link that selects it. */
    private void showXsdAncestors(XsdNode node) {
        java.util.LinkedList<Ancestor> chain = new java.util.LinkedList<>();
        for (XsdNode p = node.getParent(); p != null; p = p.getParent()) {
            XsdNode target = p;
            String name = p.getName() != null && !p.getName().isBlank() && !(p instanceof XsdSchema)
                    ? p.getName() : XsdNodeLabels.kindLabel(p.getNodeType());
            chain.addFirst(new Ancestor(name, () -> editorHost.selectActiveXsdNode(target)));
        }
        fillAncestors(chain);
    }

    /** Compositors, group references and element wildcards inside a content model carry occurrences. */
    private static boolean isParticle(XsdNode node) {
        return switch (node.getNodeType()) {
            case SEQUENCE, CHOICE, ALL, ANY -> true;
            case GROUP -> node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdGroup g
                    && g.getRef() != null && !g.getRef().isBlank();
            default -> false;
        };
    }

    /**
     * The namespace an XSD node's instances live in: the target namespace for global components and
     * qualified local declarations, "(no namespace)" for unqualified local elements/attributes (form,
     * else the schema's elementFormDefault/attributeFormDefault).
     */
    static String xsdNamespace(XsdNode node, XsdSchema schema) {
        String target = schema == null || schema.getTargetNamespace() == null || schema.getTargetNamespace().isBlank()
                ? null : schema.getTargetNamespace();
        boolean local = !(node.getParent() instanceof XsdSchema);
        String form = null;
        String formDefault = null;
        if (node instanceof XsdElement el && el.getRef() == null) {
            form = el.getForm();
            formDefault = schema == null ? null : schema.getElementFormDefault();
        } else if (node instanceof XsdAttribute at && at.getRef() == null) {
            form = at.getForm();
            formDefault = schema == null ? null : schema.getAttributeFormDefault();
        } else {
            return target;
        }
        if (!local) {
            return target == null ? I18n.t("InspectorPanel.no-namespace") : target;
        }
        String effective = form != null && !form.isBlank() ? form : formDefault;
        return target != null && "qualified".equals(effective) ? target : I18n.t("InspectorPanel.no-namespace");
    }

    /**
     * An element/attribute whose facets all come from a referenced named type has no restriction of
     * its own: adding a facet there would silently create an inline one. Instead of the add row it
     * gets a hint that links to the type, where the facets are edited.
     */
    private void updateFacetAddRow(XsdNode node, String typeName) {
        boolean inheritedOnly = (node instanceof XsdElement || node instanceof XsdAttribute)
                && SchemaFacets.findRestriction(node) == null && !inheritedFacets.isEmpty();
        show(facetAddRow, !inheritedOnly);
        show(facetHint, inheritedOnly);
        if (!inheritedOnly) {
            return;
        }
        String type = typeName == null || PLACEHOLDER.equals(typeName) ? I18n.t("InspectorPanel.the-referenced-type") : typeName;
        XsdNode typeNode = findNamedType(typeName);
        facetHint.setText(I18n.t("InspectorPanel.facets-come-from", type, (typeNode != null ? " – click to edit them there." : ".")));
        facetHint.getStyleClass().remove("fxt-inspector-hint-link");
        facetHint.setOnMouseClicked(null);
        if (typeNode != null) {
            facetHint.getStyleClass().add("fxt-inspector-hint-link");
            facetHint.setOnMouseClicked(e -> editorHost.selectNodeInActiveTree(typeNode));
        }
    }

    /** @return the active schema's named type called {@code qname} (prefix ignored), or {@code null} */
    private XsdNode findNamedType(String qname) {
        if (qname == null || qname.isBlank() || PLACEHOLDER.equals(qname)) {
            return null;
        }
        String local = qname.substring(qname.indexOf(':') + 1);
        for (XsdNode t : editorHost.getActiveNamedTypes()) {
            if (local.equals(t.getName())) {
                return t;
            }
        }
        return null;
    }

    /**
     * Fills USED IN for an XSD node off the FX thread (building the reference graph walks the whole
     * schema); a result that arrives after the selection moved on is dropped.
     */
    private void loadUsedIn(XsdNode node) {
        XsdSchema schema = editorHost.getActiveSchema().orElse(null);
        if (schema == null) {
            return;
        }
        int request = usedInRequest;
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            List<EditorHost.SchemaUsage> usages;
            try {
                usages = editorHost.resolveSchemaUsages(schema, node);
            } catch (RuntimeException e) {
                usages = List.of();
            }
            List<EditorHost.SchemaUsage> result = usages;
            javafx.application.Platform.runLater(() -> {
                if (request == usedInRequest && node == currentXsdNode) {
                    showUsedIn(result.stream().map(u -> new UsedInEntry(u.name(), u.detail(),
                            XsdNodeLabels.icon(u.node().getNodeType()), () -> editorHost.selectNodeInActiveTree(u.node())))
                            .toList());
                }
            });
        });
    }

    /** One USED IN row: icon, name (a link when it can navigate) and a muted detail. */
    private record UsedInEntry(String name, String detail, String icon, Runnable onOpen) {
    }

    private void showUsedIn(List<UsedInEntry> entries) {
        usedInList.getChildren().clear();
        for (UsedInEntry entry : entries) {
            IconifyIcon icon = new IconifyIcon(entry.icon());
            icon.setIconSize(13);
            icon.getStyleClass().add("fxt-inspector-usage-icon");
            Label name = new Label(entry.name());
            name.getStyleClass().add("fxt-inspector-usage-name");
            name.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            Label detail = new Label(entry.detail() == null || entry.detail().isBlank() ? "" : "· " + entry.detail());
            detail.getStyleClass().add("fxt-inspector-usage-detail");
            detail.setMinWidth(0);
            HBox row = new HBox(8, icon, name, detail);
            row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            row.getStyleClass().add("fxt-inspector-usage-row");
            if (entry.onOpen() != null) {
                row.getStyleClass().add("fxt-inspector-usage-link");
                row.setOnMouseClicked(e -> entry.onOpen().run());
            }
            usedInList.getChildren().add(row);
        }
        show(usedInBox, !entries.isEmpty());
        updateDocSectionVisibility();
        updateRowSections();
    }

    /**
     * Populates the ADVANCED section (default/ref/block/final/mixed/wildcard) for the selected
     * node and toggles each row + the section visibility by node type.
     */
    private void populateAdvanced(XsdNode node, boolean isElement, boolean isAttribute) {
        boolean isComplexType = node instanceof XsdComplexType;
        boolean isWildcard = node instanceof XsdAny || node instanceof XsdAnyAttribute;

        // default + ref (element / attribute); ref only on a local declaration (a global one cannot refer)
        if (isElement) {
            XsdElement el = (XsdElement) node;
            defaultField.setText(el.getDefaultValue() == null ? "" : el.getDefaultValue());
            setComboValue(refCombo, el.getRef());
        } else if (isAttribute) {
            XsdAttribute at = (XsdAttribute) node;
            defaultField.setText(at.getDefaultValue() == null ? "" : at.getDefaultValue());
            setComboValue(refCombo, at.getRef());
        }
        boolean local = !(node.getParent() instanceof XsdSchema);
        if (isElement || isAttribute) {
            refCombo.getItems().setAll(globalNames(isElement ? org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.ELEMENT
                    : org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.ATTRIBUTE));
        }
        showRow(defaultRow, isElement || isAttribute);
        // ref and name/type exclude each other: the row is for a declaration that refers
        String ref = isElement ? ((XsdElement) node).getRef() : isAttribute ? ((XsdAttribute) node).getRef() : null;
        showRow(refRow, (isElement || isAttribute) && local && ref != null && !ref.isBlank());

        // block (element: extension restriction substitution; complex type: extension restriction)
        if (isElement) {
            setDerivationChecks(((XsdElement) node).getBlock(), blockExtensionCheck, blockRestrictionCheck, blockSubstitutionCheck);
        } else if (isComplexType) {
            setDerivationChecks(((XsdComplexType) node).getBlock(), blockExtensionCheck, blockRestrictionCheck, null);
        }
        show(blockSubstitutionCheck, isElement);
        showRow(blockRow, isElement || isComplexType);

        // final (complex type: extension restriction; simple type: #all) + mixed (complex type)
        boolean isSimpleType = node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSimpleType;
        if (isComplexType) {
            XsdComplexType ct = (XsdComplexType) node;
            setDerivationChecks(ct.getFinal(), finalExtensionCheck, finalRestrictionCheck, null);
            mixedCheck.setSelected(ct.isMixed());
        } else if (isSimpleType) {
            finalAllCheck.setSelected(((org.fxt.freexmltoolkit.controls.v2.model.XsdSimpleType) node).isFinal());
        }
        show(finalExtensionCheck, isComplexType);
        show(finalRestrictionCheck, isComplexType);
        show(finalAllCheck, isSimpleType);
        showRow(finalRow, isComplexType || isSimpleType);
        showRow(mixedRow, isComplexType);

        // wildcard namespace + processContents (xs:any / xs:anyAttribute)
        if (isWildcard) {
            String ns;
            XsdAny.ProcessContents pc;
            if (node instanceof XsdAny any) {
                ns = any.getNamespace();
                pc = any.getProcessContents();
            } else {
                XsdAnyAttribute anyAttr = (XsdAnyAttribute) node;
                ns = anyAttr.getNamespace();
                pc = anyAttr.getProcessContents();
            }
            setComboValue(wildcardNsCombo, ns);
            wildcardProcessCombo.setValue(pc == null ? "strict" : pc.getValue());
        }
        showRow(wildcardNsRow, isWildcard);
        showRow(wildcardProcessRow, isWildcard);
    }

    /** @return the names the active schema can refer to its global components of a kind by */
    private List<String> globalNames(org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType kind) {
        XsdSchema schema = editorHost.getActiveSchemaModel().orElse(null);
        if (schema == null) {
            return List.of();
        }
        return TypeChoices.qualifiedNames(schema,
                org.fxt.freexmltoolkit.controls.shell.schema.TypeLibrary.collectGlobal(schema, kind));
    }

    /**
     * DEFAULT &amp; FIXED, DERIVATION and WILDCARD show while one of their rows does, DEFINITION while
     * it has rows, USED IN while it has entries.
     */
    private void updateRowSections() {
        show(xsdValueSection, xsdRowSectionsAllowed && anyVisible(defaultRow, fixedRow, nillableRow));
        show(derivationSection, xsdRowSectionsAllowed && anyVisible(abstractRow, substRow, blockRow, finalRow, mixedRow));
        show(advancedSection, xsdRowSectionsAllowed && anyVisible(wildcardNsRow, wildcardProcessRow));
        show(definitionSection, xsdRowSectionsAllowed && !definitionBox.getChildren().isEmpty());
        show(usedInSection, usedInBox.isVisible());
    }

    /**
     * XML-instance element: editable name, namespace, text and attributes. With a bound schema the
     * read-only schema facts follow (type, base/derivation, facets, cardinality, order,
     * documentation, a value check, example values, valid children and the containing element).
     */
    private void populateXmlNode(XmlElement el) {
        String xpath = xmlXPath(el);
        boolean xsltDoc = xsltDocument();
        boolean xsl = isXsl(el);
        boolean schDoc = schematronDocument();
        boolean sch = isSchematron(el);
        boolean xplDoc = xprocDocument();
        boolean xpl = xplDoc && isXProc(el);
        // An XSLT instruction / a Schematron element is described by its catalog, not by a schema bound to the file
        var info = xsl || sch || xplDoc ? java.util.Optional.<org.fxt.freexmltoolkit.controls.v2.xmleditor.schema.XmlSchemaProvider.ElementTypeInfo>empty()
                : editorHost.resolveActiveXmlElementInfo(xpath);
        setHeader(el.getQualifiedName(), I18n.t("InspectorPanel.element"), info.map(i -> i.typeName()).orElse(null), XmlNodeIcons.icon(el));
        kindValue.setText(I18n.t("InspectorPanel.element"));
        nameField.setEditable(true);
        nameField.setText(el.getQualifiedName());
        xpathValue.setText(qualifiedXPath(el));
        showDepth(xmlDepth(el));

        // Namespace: a summary row, plus the editable NAMESPACE section (prefix + URI).
        String prefix = el.getNamespacePrefix();
        String uri = el.getNamespaceURI();
        showValue(namespaceRow, namespaceValue, namespaceSummary(prefix, uri));
        nsPrefixField.setText(prefix == null ? "" : prefix);
        nsUriField.setText(uri == null ? "" : uri);
        show(namespaceSection, true);

        // Text content is only editable for leaf elements (no child elements → no mixed content).
        boolean leaf = !el.hasElementChildren();
        xmlTextLabel.setText(I18n.t("InspectorPanel.text"));
        show(xmlTextLabel, true);
        xmlTextArea.setEditable(true);
        String text = leaf && el.getTextContent() != null ? el.getTextContent() : "";
        xmlTextArea.setText(text);
        show(xmlTextBox, leaf);
        if (!leaf) {
            long children = el.getChildren().stream().filter(XmlElement.class::isInstance).count();
            childContentHint.setText(I18n.t("InspectorPanel.has-child-elements", children));
        }
        show(childContentHint, !leaf);
        if (xsltDoc) {
            // in a stylesheet the content is markup: a text field only where there is text (xsl:text, literal text)
            show(xmlTextBox, leaf && (!text.isBlank() || (xsl && "text".equals(el.getName()))));
            show(childContentHint, false);
        }
        if (schDoc || xplDoc) {
            show(childContentHint, false);
            show(xmlTextBox, leaf && !text.isBlank());
            if (SchematronMessage.carriesMessage(el)) {
                showMessage(el);
            }
        }

        List<InspectorKeyValueList.Entry<String>> entries = new ArrayList<>();
        el.getAttributes().forEach((k, v) -> entries.add(xsl ? xsltAttributeEntry(el, k, v)
                : sch ? schematronAttributeEntry(el, k, v)
                : xpl ? xprocAttributeEntry(el, k, v)
                : xsltDoc || xplDoc ? literalAttributeEntry(k, v) : attributeEntry(xpath, k, v, info.isPresent())));
        xmlAttrList.setItems(entries);
        show(xmlAttrBox, true);
        if (xsl) {
            fillXsltMissingAttributes(el);
        } else if (sch) {
            fillSchematronMissingAttributes(el);
        } else if (xpl) {
            fillXProcMissingAttributes(el);
        } else if (info.isPresent()) {
            fillMissingAttributes(el, xpath);
        }

        showXsdSections(false);
        showValueSections(true);
        showElementProblems(el);
        showAncestors(el);
        if (info.isPresent()) {
            populateXmlSchemaFacts(el, xpath, info.get(), leaf, text);
        }
        if (xsl) {
            showXsltDescription(el);
        }
        if (sch) {
            showDescription(org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.SchematronCatalog
                    .element(el.getNamespaceURI(), el.getName()).map(e -> e.description())
                    .orElse(I18n.t("InspectorPanel.schematron-unknown-element")));
        }
        if (xpl) {
            showDescription(xprocDescription(el));
        }
        xsltSection.setText(I18n.t(schDoc ? "InspectorPanel.schematronSection.text"
                : xplDoc ? "InspectorPanel.xprocSection.text" : "InspectorPanel.xsltSection.text"));
        if (xsltDoc) {
            loadXsltConnections(el);
            populateDebug();
        } else if (schDoc) {
            showSchematronConnections(el);
            populateDebug();
        } else if (xplDoc) {
            showXProcConnections(el);
        }
    }

    // ----- XQuery / XPath documents ---------------------------------------------------------------

    private boolean queryDocument() {
        return editorHost.getActiveDocument().map(d -> d.getFileType() == EditorFileType.XQUERY
                || d.getFileType() == EditorFileType.XPATH).orElse(false);
    }

    /**
     * An XQuery / XPath document: what the construct at the caret is ({@link QueryInspection}) -
     * header, DOCUMENTATION, the problems of its lines, the XQUERY section with its connections (or
     * the module overview), DEBUG for the line - and NODE with only the position.
     */
    private void populateQuery() {
        var doc = editorHost.getActiveDocument().orElseThrow();
        boolean xquery = doc.getFileType() == EditorFileType.XQUERY;
        queryMode = true;
        nameField.setEditable(false);
        for (HBox r : new HBox[]{typeRow, minRow, maxRow, useRow, formRow, nillableRow, abstractRow, fixedRow, substRow}) {
            showRow(r, false);
        }
        show(docBox, false);
        showXsdSections(false);
        show(namespaceSection, false);
        showValueSections(false);
        show(xpathLabel, false);
        show(xpathBox, false);
        nodeSection.setText(I18n.t("InspectorPanel.query-node-section"));
        String text = editorHost.getActiveViewText().orElse("");
        if (text.length() > 2 * 1024 * 1024) {
            setHeader(PLACEHOLDER, doc.getFileType().label(), null, "bi-code-square");
            kindValue.setText(doc.getFileType().label());
            return;
        }
        var standards = org.fxt.freexmltoolkit.service.standards.StandardsSettings.current()
                .forTool(org.fxt.freexmltoolkit.service.standards.StandardsSettings.TOOL_QUERY_CONSOLE, null);
        var runXPath = xquery ? standards.xquery().xpathVersion() : standards.xpath();
        var result = QueryInspection.inspect(text, editorHost.activeCaretProperty().get(), xquery, doc.getPath(), runXPath);
        setHeader(result.name(), result.kind(), result.type(), result.icon());
        kindValue.setText(result.kind());
        nameField.setText(result.name());
        xpathValue.setText(PLACEHOLDER);
        if (result.overview()) {
            showEmptyHint(I18n.t("InspectorPanel.hint.query"));
        }
        if (result.description() != null && !result.description().isBlank()) {
            showDescription(result.description());
        }
        int first = result.firstLine();
        int last = result.lastLine();
        showProblems(editorHost.getActiveProblems().stream().filter(p -> p.line() >= first && p.line() <= last).toList());
        xsltSection.setText(xquery ? "XQUERY" : "XPATH");
        showItems(result.items());
        show(xsltSection, !xsltBox.getChildren().isEmpty());
        if (xquery) {
            populateDebug(result.debugLine(), result.debugLine());
        }
    }

    private Link queryLink(QueryInspection.Link link) {
        if (link.file() != null) {
            java.nio.file.Path target = link.file();
            int line = Math.max(1, link.line());
            return new Link(link.text(), () -> editorHost.openFileAtLine(target, line));
        }
        if (link.url() != null) {
            String url = link.url();
            return new Link(link.text(), () -> {
                try {
                    org.fxt.freexmltoolkit.util.DesktopActions.browse(java.net.URI.create(url), e -> { });
                } catch (IllegalArgumentException e) {
                    // not a URI
                }
            });
        }
        if (link.line() > 0) {
            return localLink(link.line(), link.text());
        }
        return new Link(link.text(), link.line() < 0 ? PLAIN : null);
    }

    /** Renders the connections of an inspection into the connections section. */
    private void showItems(List<QueryInspection.Item> items) {
        for (QueryInspection.Item item : items) {
            switch (item) {
                case QueryInspection.Row row -> xsltRow(row.label(), row.value());
                case QueryInspection.Links links -> xsltLinks(links.label(), links.links().stream().map(this::queryLink).toList(),
                        links.warn());
            }
        }
    }

    // ----- log documents ---------------------------------------------------------------------------

    private boolean logDocument() {
        return editorHost.getActiveDocument().map(d -> d.getFileType() == EditorFileType.OTHER
                && org.fxt.freexmltoolkit.service.text.LogFile.isLog(d.getPath())).orElse(false);
    }

    /** Library frames, shown as a count. */
    private static final List<String> LIBRARY_FRAMES = List.of("java.", "javax.", "jdk.", "sun.", "com.sun.", "kotlin.", "scala.",
            "org.junit.", "org.springframework.", "org.apache.", "io.netty.", "reactor.", "org.hibernate.", "javafx.");

    /** A slower duration than this (ms) is marked. */
    private static final long SLOW_MS = 1000;

    /**
     * A log: the entry the caret's line belongs to - time, level, thread, logger, message, fields - its
     * exception with causes and frames (opening the source when it is in the project or next to the
     * log), the entries with the same id or thread, the time since the entry before and since the start,
     * the next / previous error and warning; and the LOG overview with period, levels, the most frequent
     * errors, loggers and threads and the longest pause.
     */
    private void populateLog() {
        logMode = true;
        nameField.setEditable(false);
        for (HBox r : new HBox[]{typeRow, minRow, maxRow, useRow, formRow, nillableRow, abstractRow, fixedRow, substRow}) {
            showRow(r, false);
        }
        show(docBox, false);
        showXsdSections(false);
        show(namespaceSection, false);
        show(xpathLabel, false);
        show(xpathBox, false);
        show(attrAddRow, false);
        show(xmlTextBox, false);
        show(childContentHint, false);
        show(jsonTypeRow, false);
        nodeSection.setText(I18n.t("InspectorPanel.query-node-section"));
        String text = editorHost.getActiveViewText().orElse("");
        var doc = editorHost.getActiveDocument().orElseThrow();
        java.nio.file.Path path = doc.getPath();
        if (text.length() > 5 * 1024 * 1024) {
            setHeader(path == null ? "Log" : path.getFileName().toString(), "Log", null, "bi-journal-text");
            kindValue.setText("Log");
            showValueSections(false);
            return;
        }
        if (!text.equals(logCacheText)) { // read once per text: every caret move re-read 1 MB (0.7 s)
            logCache = org.fxt.freexmltoolkit.service.text.LogFile.of(text);
            logLinesCache = org.fxt.freexmltoolkit.service.text.TextIndex.of(text);
            logCacheText = text;
        }
        var log = logCache;
        var lines = logLinesCache;
        int caret = Math.min(editorHost.activeCaretProperty().get(), text.length());
        int line = lines.lineOf(caret);
        String position = I18n.t("InspectorPanel.text-position", line, lines.lines(), lines.columnOf(caret));
        var entry = log.entryAt(line);
        showLogOverview(log, line, path);
        if (entry == null) {
            setHeader(path == null ? "Log" : path.getFileName().toString(), position, null, "bi-journal-text");
            kindValue.setText(position);
            nameField.setText("Log");
            showEmptyHint(I18n.t("InspectorPanel.hint.log"));
            showValueSections(false);
            return;
        }
        String title = entry.title().isBlank() ? I18n.t("InspectorPanel.log-entry") : entry.title();
        setHeader(title, position, entry.timestamp(), "ERROR".equals(entry.level()) || "FATAL".equals(entry.level())
                ? "bi-x-octagon" : "WARN".equals(entry.level()) ? "bi-exclamation-triangle" : "bi-journal-text");
        kindValue.setText(position);
        nameField.setText(title);
        // ENTRY
        attributesSection.setText(I18n.t("InspectorPanel.text-log-section"));
        List<InspectorKeyValueList.Entry<String>> rows = new ArrayList<>();
        java.util.function.BiConsumer<String, String> row = (key, value) -> {
            if (value != null && !value.isBlank()) {
                rows.add(new InspectorKeyValueList.Entry<>(key, I18n.or("InspectorPanel.log-field-" + key, key), value, true, null));
            }
        };
        row.accept("time", entry.timestamp());
        row.accept("level", entry.level());
        row.accept("thread", entry.thread());
        row.accept("logger", entry.logger());
        row.accept("message", entry.message());
        entry.fields().forEach(row);
        if (entry.endLine() > entry.line()) {
            row.accept("lines", I18n.t("InspectorPanel.log-lines", entry.line(), entry.endLine()));
        }
        xmlAttrList.setItems(rows);
        show(xmlAttrBox, true);
        show(missingAttrBox, false);
        // EXCEPTION: the chain as text, the root cause last
        if (!entry.failures().isEmpty()) {
            docSection.setText(I18n.t("InspectorPanel.log-exception-section"));
            StringBuilder chain = new StringBuilder();
            for (int i = 0; i < entry.failures().size(); i++) {
                var failure = entry.failures().get(i);
                chain.append(i == 0 ? "" : "\n" + I18n.t("InspectorPanel.log-caused-by") + " ").append(failure.type())
                        .append(failure.message() == null || failure.message().isBlank() ? "" : ": " + failure.message());
            }
            if (entry.failures().size() > 1) {
                var root = entry.failures().get(entry.failures().size() - 1);
                chain.append("\n\n").append(I18n.t("InspectorPanel.log-root-cause", root.type()));
            }
            showDescription(chain.toString());
        }
        // RELATED: frames, same id / thread, neighbours, times
        xsltSection.setText(I18n.t("InspectorPanel.log-related-section"));
        showLogFrames(entry, path);
        for (String id : entry.ids()) {
            var same = log.withId(id).stream().filter(e -> e != entry).toList();
            xsltLinks(I18n.t("InspectorPanel.log-same-id", id), same.stream().limit(30)
                    .map(e -> localLink(e.line(), logLabel(e))).toList(), false);
        }
        if (entry.thread() != null && log.withThread(entry.thread()).size() > 1) {
            var thread = log.withThread(entry.thread());
            int at = thread.indexOf(entry);
            List<Link> links = new ArrayList<>();
            if (at > 0) {
                links.add(localLink(thread.get(at - 1).line(), I18n.t("InspectorPanel.log-before") + " " + logLabel(thread.get(at - 1))));
            }
            if (at >= 0 && at + 1 < thread.size()) {
                links.add(localLink(thread.get(at + 1).line(), I18n.t("InspectorPanel.log-after") + " " + logLabel(thread.get(at + 1))));
            }
            xsltLinks(I18n.t("InspectorPanel.log-same-thread", entry.thread(), thread.size()), links, false);
        }
        var since = log.sincePrevious(entry);
        if (since != null) {
            xsltRow("InspectorPanel.log-since-previous", org.fxt.freexmltoolkit.service.text.LogFile.format(since));
        }
        var fromStart = log.sinceStart(entry);
        if (fromStart != null) {
            xsltRow("InspectorPanel.log-since-start", org.fxt.freexmltoolkit.service.text.LogFile.format(fromStart));
        }
        if (entry.durationMs() >= 0) {
            xsltRow("InspectorPanel.log-duration", org.fxt.freexmltoolkit.service.text.LogFile.format(java.time.Duration.ofMillis(entry.durationMs()))
                    + (entry.durationMs() >= SLOW_MS ? " · " + I18n.t("InspectorPanel.log-slow") : ""));
        }
        show(xsltSection, !xsltBox.getChildren().isEmpty());
        showValueSections(true);
        int first = entry.line();
        int last = entry.endLine();
        showProblems(editorHost.getActiveProblems().stream().filter(p -> "Log".equals(p.source())
                && p.line() >= first && p.line() <= last).toList());
    }

    private static String logLabel(org.fxt.freexmltoolkit.service.text.LogFile.Entry e) {
        String message = e.message() == null ? "" : e.message();
        if (message.length() > 60) {
            message = message.substring(0, 59) + "…";
        }
        return (e.level() == null ? "" : e.level() + " ") + message;
    }

    /** The frames of the entry's exceptions: own frames as links (to the source when found), library frames counted. */
    private void showLogFrames(org.fxt.freexmltoolkit.service.text.LogFile.Entry entry, java.nio.file.Path path) {
        if (entry.failures().isEmpty()) {
            return;
        }
        List<java.nio.file.Path> roots = new ArrayList<>();
        try {
            org.fxt.freexmltoolkit.service.project.ProjectService.getInstance().current()
                    .ifPresent(project -> roots.addAll(project.folders()));
        } catch (RuntimeException e) {
            // no project
        }
        if (path != null && path.toAbsolutePath().getParent() != null) {
            java.nio.file.Path dir = path.toAbsolutePath().getParent();
            roots.add(dir.getParent() != null ? dir.getParent() : dir);
        }
        List<Link> own = new ArrayList<>();
        int library = 0;
        for (var failure : entry.failures()) {
            for (var frame : failure.frames()) {
                boolean lib = LIBRARY_FRAMES.stream().anyMatch(frame.method()::startsWith);
                if (lib) {
                    library++;
                    continue;
                }
                if (own.size() >= 15) {
                    continue;
                }
                String label = frame.method() + (frame.line() > 0 ? " · " + frame.file() + ":" + frame.line() : "");
                var source = org.fxt.freexmltoolkit.service.text.SourceFinder.find(frame, roots,
                        () -> javafx.application.Platform.runLater(debounce::playFromStart));
                own.add(source.isPresent() ? new Link(label, () -> editorHost.openFileAtLine(source.get(), Math.max(1, frame.line())))
                        : localLink(frame.logLine(), label));
            }
        }
        xsltLinks("InspectorPanel.log-frames", own, false);
        if (library > 0) {
            xsltRow("InspectorPanel.log-library-frames", Integer.toString(library));
        }
    }

    /** LOG: period, entries per level, unread lines, the longest pause; chips to errors, warnings, frequent errors. */
    private void showLogOverview(org.fxt.freexmltoolkit.service.text.LogFile log, int line, java.nio.file.Path path) {
        jsonSchemaSection.setText(I18n.t("InspectorPanel.log-overview-section"));
        jsonSchemaDoc.setText("");
        show(jsonSchemaDoc, false);
        List<InspectorKeyValueList.Entry<String>> rows = new ArrayList<>();
        var entries = log.entries();
        rows.add(new InspectorKeyValueList.Entry<>("entries", I18n.t("InspectorPanel.log-entries"), Integer.toString(entries.size()),
                true, null));
        if (!log.counts().isEmpty()) {
            rows.add(new InspectorKeyValueList.Entry<>("levels", I18n.t("InspectorPanel.text-levels"),
                    String.join(" · ", log.counts().entrySet().stream().map(e -> e.getKey() + " " + e.getValue()).toList()), true, null));
        }
        var timed = entries.stream().filter(e -> e.time() != null).toList();
        if (timed.size() >= 2) {
            var first = timed.get(0);
            var last = timed.get(timed.size() - 1);
            rows.add(new InspectorKeyValueList.Entry<>("period", I18n.t("InspectorPanel.text-period"),
                    first.timestamp() + " … " + last.timestamp() + " (" + org.fxt.freexmltoolkit.service.text.LogFile.format(
                            java.time.Duration.between(first.time(), last.time())) + ")", true, null));
        }
        var pause = log.longestPause();
        if (pause != null) {
            rows.add(new InspectorKeyValueList.Entry<>("pause", I18n.t("InspectorPanel.log-longest-pause"),
                    I18n.t("InspectorPanel.log-pause-value", org.fxt.freexmltoolkit.service.text.LogFile.format(
                            java.time.Duration.between(pause[0].time(), pause[1].time())), pause[1].line()), true, null));
        }
        var loggers = log.top(org.fxt.freexmltoolkit.service.text.LogFile.Entry::logger, 3);
        if (!loggers.isEmpty()) {
            rows.add(new InspectorKeyValueList.Entry<>("loggers", I18n.t("InspectorPanel.log-top-loggers"),
                    String.join(" · ", loggers.stream().map(e -> e.getKey() + " " + e.getValue()).toList()), true, null));
        }
        var threads = log.top(org.fxt.freexmltoolkit.service.text.LogFile.Entry::thread, 3);
        if (!threads.isEmpty()) {
            rows.add(new InspectorKeyValueList.Entry<>("threads", I18n.t("InspectorPanel.log-top-threads"),
                    String.join(" · ", threads.stream().map(e -> e.getKey() + " " + e.getValue()).toList()), true, null));
        }
        if (log.unparsed() > 0) {
            rows.add(new InspectorKeyValueList.Entry<>("unparsed", I18n.t("InspectorPanel.log-unparsed"), Integer.toString(log.unparsed()),
                    true, null));
        }
        jsonSchemaList.setItems(rows);
        jsonSchemaList.setOnValueCommit(null);
        jsonSchemaList.setOnDelete(null);
        jsonKeywordChips.getChildren().clear();
        logChip(I18n.t("InspectorPanel.log-previous-error"), log.previous("ERROR", line));
        logChip(I18n.t("InspectorPanel.log-next-error"), log.next("ERROR", line));
        logChip(I18n.t("InspectorPanel.log-next-warning"), log.next("WARN", line));
        for (var group : log.errorGroups(5)) {
            String label = group.getValue().size() + "× " + group.getKey();
            logChip(label.length() > 70 ? label.substring(0, 69) + "…" : label, group.getValue().get(0));
        }
        jsonKeywordsLabel.setText(I18n.t("InspectorPanel.log-navigate"));
        boolean chips = !jsonKeywordChips.getChildren().isEmpty();
        show(jsonKeywordsLabel, chips);
        show(jsonKeywordChips, chips);
        show(jsonSchemaSection, true);
    }

    private void logChip(String label, org.fxt.freexmltoolkit.service.text.LogFile.Entry target) {
        if (target == null) {
            return;
        }
        Button chip = new Button(label);
        chip.getStyleClass().add("fxt-inspector-chip");
        chip.setTooltip(new javafx.scene.control.Tooltip(I18n.t("InspectorPanel.xslt-line", target.line())));
        chip.setOnAction(e -> editorHost.goToLine(target.line(), 0));
        jsonKeywordChips.getChildren().add(chip);
    }

    // ----- plain text documents ------------------------------------------------------------------

    /** Whether the active document is plain text (not CSV, not Markdown). */
    private boolean textDocument() {
        return editorHost.getActiveDocument().map(d -> d.getFileType() == EditorFileType.OTHER
                && !d.isCsv()
                && !org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.isMarkdown(d.getPath())).orElse(false);
    }

    /**
     * A plain text: the place at the caret - line and column, the character with its Unicode name, the
     * word, a selection's numbers, a value recognised there (URL, path, e-mail, identifier, date …) with
     * an action; in a properties / ini / env file the entry (key and value editable, duplicates), in a
     * log the entry's time and level - and FILE with encoding, line endings, indentation, numbers, the
     * cleanups and "open as" for content that looks like XML, JSON or YAML.
     */
    private void populateText() {
        textMode = true;
        nameField.setEditable(false);
        for (HBox r : new HBox[]{typeRow, minRow, maxRow, useRow, formRow, nillableRow, abstractRow, fixedRow, substRow}) {
            showRow(r, false);
        }
        show(docBox, false);
        showXsdSections(false);
        show(namespaceSection, false);
        show(xpathLabel, false);
        show(xpathBox, false);
        show(attrAddRow, false);
        show(xmlTextBox, false);
        show(childContentHint, false);
        show(jsonTypeRow, false);
        nodeSection.setText(I18n.t("InspectorPanel.query-node-section"));
        String text = editorHost.getActiveViewText().orElse("");
        var doc = editorHost.getActiveDocument().orElseThrow();
        java.nio.file.Path path = doc.getPath();
        java.nio.file.Path dir = path == null ? null : path.toAbsolutePath().getParent();
        if (text.length() > 5 * 1024 * 1024) {
            setHeader(path == null ? "Text" : path.getFileName().toString(), "Text", null, "bi-file-earmark-text");
            kindValue.setText("Text");
            showValueSections(false);
            return;
        }
        var index = org.fxt.freexmltoolkit.service.text.TextIndex.of(text);
        int caret = Math.min(editorHost.activeCaretProperty().get(), text.length());
        int line = index.lineOf(caret);
        int column = index.columnOf(caret);
        String position = I18n.t("InspectorPanel.text-position", line, index.lines(), column);
        int[] word = index.wordAt(caret);
        String name = word != null ? text.substring(word[0], word[1]) : path == null ? "Text" : path.getFileName().toString();
        setHeader(name, position, null, "bi-file-earmark-text");
        kindValue.setText(position);
        nameField.setText(name);
        // CHARACTER: the character, the value recognised here, the selection
        xsltSection.setText(I18n.t("InspectorPanel.text-character-section"));
        int cp = index.codePointAt(caret);
        if (cp >= 0) {
            String shown = cp == '\n' || cp == '\r' ? "↵" : cp == '\t' ? "→" : Character.isWhitespace(cp)
                    || org.fxt.freexmltoolkit.service.text.TextIndex.invisible(cp) ? "·" : new String(Character.toChars(cp));
            String unicode = org.fxt.freexmltoolkit.service.text.TextIndex.nameOf(cp);
            xsltRow("InspectorPanel.text-character", shown + "  " + org.fxt.freexmltoolkit.service.text.TextIndex.codeOf(cp));
            if (unicode != null) {
                xsltRow("InspectorPanel.text-unicode-name", unicode);
            }
            xsltRow("InspectorPanel.text-category", I18n.t("InspectorPanel.text-cat-" + org.fxt.freexmltoolkit.service.text.TextIndex.categoryOf(cp))
                    + (org.fxt.freexmltoolkit.service.text.TextIndex.invisible(cp) ? " · " + I18n.t("InspectorPanel.text-invisible") : ""));
        }
        var value = org.fxt.freexmltoolkit.service.text.TextValues.at(text, caret);
        if (value != null) {
            xsltRow("InspectorPanel.text-value", I18n.t("InspectorPanel.text-kind-" + value.kind()) + ": " + value.text());
            List<Link> actions = new ArrayList<>(textValueActions(value, dir));
            if (!actions.isEmpty()) {
                xsltLinks("InspectorPanel.text-actions", actions, actions.stream().anyMatch(l -> l.open() == null));
            }
        }
        editorHost.getActiveSelectedText().ifPresent(selected -> xsltRow("InspectorPanel.text-selection",
                I18n.t("InspectorPanel.text-selection-value", selected.codePointCount(0, selected.length()),
                        org.fxt.freexmltoolkit.service.text.TextIndex.words(selected), selected.split("\r\n|\r|\n", -1).length)));
        show(xsltSection, !xsltBox.getChildren().isEmpty());
        // KEY / LOG ENTRY
        var kind = org.fxt.freexmltoolkit.service.text.KeyValueFile.kindOf(path);
        if (kind != null) {
            showKeyValueEntry(org.fxt.freexmltoolkit.service.text.KeyValueFile.of(text, kind), line);
        }
        showTextFile(index, doc, text, kind, line);
        showValueSections(true);
        showProblems(editorHost.getActiveProblems().stream().filter(p -> "Text".equals(p.source()) && p.line() == line).toList());
    }

    /** What can be done with a recognised value: open it, check it online, see that it is not valid. */
    private List<Link> textValueActions(org.fxt.freexmltoolkit.service.text.TextValues.Value value, java.nio.file.Path dir) {
        List<Link> actions = new ArrayList<>();
        if (value.problem() != null) {
            actions.add(new Link(value.problem(), null));
        }
        switch (value.kind()) {
            case "url" -> actions.add(new Link(I18n.t("InspectorPanel.text-open-browser"), () -> browse(value.text())));
            case "email" -> actions.add(new Link(I18n.t("InspectorPanel.text-open-mail"), () -> browse("mailto:" + value.text())));
            case "path" -> {
                java.nio.file.Path file = org.fxt.freexmltoolkit.service.text.TextValues.file(value.text(), dir);
                if (file != null && java.nio.file.Files.isRegularFile(file)) {
                    actions.add(new Link(I18n.t("InspectorPanel.text-open-file"), () -> editorHost.openFileAtLine(file, 1)));
                } else if (file != null && java.nio.file.Files.isDirectory(file)) {
                    actions.add(new Link(I18n.t("InspectorPanel.text-open-folder"),
                            () -> {
                                if (file.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".app")) {
                                    // a macOS application is a folder: opening it would start it
                                    org.fxt.freexmltoolkit.util.DesktopActions.reveal(file.toFile(), e -> { });
                                } else {
                                    org.fxt.freexmltoolkit.util.DesktopActions.open(file.toFile(), e -> { });
                                }
                            }));
                } else {
                    actions.add(new Link(I18n.t("InspectorPanel.text-no-file"), null));
                }
            }
            case "isin" -> {
                if (value.problem() == null) {
                    actions.add(new Link(I18n.t("InspectorPanel.text-look-up"), () -> browse(
                            "https://registers.esma.europa.eu/publication/searchRegister?core=esma_registers_firds&searchTerm="
                                    + value.text())));
                }
            }
            case "lei" -> {
                if (value.problem() == null) {
                    actions.add(new Link(I18n.t("InspectorPanel.text-look-up"),
                            () -> browse("https://search.gleif.org/#/record/" + value.text())));
                }
            }
            case "color" -> {
                // a swatch row: the colour as the row's icon
                javafx.scene.shape.Rectangle swatch = new javafx.scene.shape.Rectangle(14, 14);
                try {
                    swatch.setFill(javafx.scene.paint.Color.web(value.text()));
                    Label label = new Label(value.text(), swatch);
                    label.getStyleClass().add("fxt-inspector-value");
                    xsltBox.getChildren().add(label);
                } catch (IllegalArgumentException e) {
                    // not a colour
                }
            }
            default -> {
                // shown above
            }
        }
        return actions;
    }

    private void browse(String uri) {
        try {
            org.fxt.freexmltoolkit.util.DesktopActions.browse(java.net.URI.create(uri), e -> { });
        } catch (IllegalArgumentException e) {
            // not a URI
        }
    }

    /** KEY: the entry of the caret's line - key and value editable, section, the other entries of the key. */
    private void showKeyValueEntry(org.fxt.freexmltoolkit.service.text.KeyValueFile file, int line) {
        var entry = file.entryAt(line);
        attributesSection.setText(I18n.t("InspectorPanel.text-key-section"));
        if (entry == null) {
            show(xmlAttrBox, false);
            return;
        }
        textEntryLine = line;
        List<InspectorKeyValueList.Entry<String>> rows = new ArrayList<>();
        rows.add(new InspectorKeyValueList.Entry<>("key", I18n.t("InspectorPanel.text-key"), entry.key(), false, null));
        String warning = file.sameKey(entry).isEmpty() ? null
                : I18n.t("TextLint.duplicate-key", entry.key(), file.sameKey(entry).get(0).line());
        rows.add(new InspectorKeyValueList.Entry<>("value", I18n.t("InspectorPanel.text-value-of-key"), entry.value(), false,
                entry.raw().equals(entry.value()) ? null : I18n.t("InspectorPanel.text-written-as", entry.raw()), null, List.of(),
                warning));
        if (!entry.section().isEmpty()) {
            rows.add(new InspectorKeyValueList.Entry<>("section", I18n.t("InspectorPanel.text-section"), entry.section(), true, null));
        }
        xmlAttrList.setItems(rows);
        show(xmlAttrBox, true);
        show(missingAttrBox, false);
        var others = file.sameKey(entry);
        if (!others.isEmpty()) {
            xsltLinks("InspectorPanel.text-same-key", others.stream().map(e -> localLink(e.line(), e.key() + " = " + e.value())).toList(),
                    true);
            show(xsltSection, true);
        }
    }

    /** FILE: encoding, line endings, indentation, numbers; the cleanups; "open as"; the sections of a key-value file. */
    private void showTextFile(org.fxt.freexmltoolkit.service.text.TextIndex index,
            org.fxt.freexmltoolkit.controls.shell.editor.OpenDocument doc, String text,
            org.fxt.freexmltoolkit.service.text.KeyValueFile.Kind kind, int line) {
        jsonSchemaSection.setText(I18n.t("InspectorPanel.csv-file-section"));
        jsonSchemaDoc.setText("");
        show(jsonSchemaDoc, false);
        var encoding = doc.getEncoding();
        String yes = I18n.t("InspectorPanel.csv-yes");
        String no = I18n.t("InspectorPanel.csv-no");
        List<InspectorKeyValueList.Entry<String>> rows = new ArrayList<>();
        rows.add(new InspectorKeyValueList.Entry<>("encoding", I18n.t("InspectorPanel.text-encoding"),
                encoding.charset().name() + (encoding.bom() ? " + BOM" : ""), true, null));
        int[] counts = index.lineEndingCounts();
        String endings = index.lineEndings();
        rows.add(new InspectorKeyValueList.Entry<>("eol", I18n.t("InspectorPanel.csv-line-endings"), endings, true,
                "mixed".equals(endings) ? I18n.t("InspectorPanel.text-eol-counts", counts[0], counts[1], counts[2]) : null, null,
                List.of(), "mixed".equals(endings) ? I18n.t("InspectorPanel.text-mixed") : null));
        rows.add(new InspectorKeyValueList.Entry<>("indent", I18n.t("InspectorPanel.text-indentation"),
                I18n.t("InspectorPanel.text-indent-" + index.indentation()), true, null, null, List.of(),
                "mixed".equals(index.indentation()) ? I18n.t("InspectorPanel.text-mixed") : null));
        rows.add(new InspectorKeyValueList.Entry<>("lines", I18n.t("InspectorPanel.text-lines"),
                I18n.t("InspectorPanel.text-lines-value", index.lines(), index.words(), text.codePointCount(0, text.length())), true, null));
        rows.add(new InspectorKeyValueList.Entry<>("longest", I18n.t("InspectorPanel.text-longest"),
                I18n.t("InspectorPanel.text-longest-value", index.longestLine(), index.longestLineNumber()), true, null));
        rows.add(new InspectorKeyValueList.Entry<>("final", I18n.t("InspectorPanel.text-final-break"),
                index.finalLineBreak() ? yes : no, true, null));
        if (!index.invisibles().isEmpty() || index.trailingSpaceLines() > 0) {
            rows.add(new InspectorKeyValueList.Entry<>("invisible", I18n.t("InspectorPanel.text-invisibles"),
                    I18n.t("InspectorPanel.text-invisibles-value", index.invisibles().size(), index.trailingSpaceLines()), true, null));
        }
        jsonSchemaList.setItems(rows);
        jsonSchemaList.setOnValueCommit(null);
        jsonSchemaList.setOnDelete(null);
        jsonKeywordChips.getChildren().clear();
        if ("mixed".equals(endings) || "CR".equals(endings)) {
            textChip(I18n.t("InspectorPanel.text-fix-lf"), current -> org.fxt.freexmltoolkit.service.text.TextCleanup.lineEndings(current, "\n"));
            textChip(I18n.t("InspectorPanel.text-fix-crlf"), current -> org.fxt.freexmltoolkit.service.text.TextCleanup.lineEndings(current, "\r\n"));
        }
        if (index.trailingSpaceLines() > 0) {
            textChip(I18n.t("InspectorPanel.text-fix-trailing"), current -> org.fxt.freexmltoolkit.service.text.TextCleanup.trimTrailing(current));
        }
        if (!index.invisibles().isEmpty()) {
            textChip(I18n.t("InspectorPanel.text-fix-invisibles"), current -> org.fxt.freexmltoolkit.service.text.TextCleanup.invisibles(current));
        }
        if (index.tabIndentedLines() > 0) {
            textChip(I18n.t("InspectorPanel.text-fix-tabs"), current -> org.fxt.freexmltoolkit.service.text.TextCleanup.tabsToSpaces(current, 4));
        }
        if ("mixed".equals(index.indentation()) || index.spaceIndentedLines() > 0 && index.tabIndentedLines() == 0) {
            textChip(I18n.t("InspectorPanel.text-fix-spaces"), current -> org.fxt.freexmltoolkit.service.text.TextCleanup.spacesToTabs(current, 4));
        }
        if (!index.finalLineBreak() && !text.isEmpty()) {
            textChip(I18n.t("InspectorPanel.text-fix-final"), current -> org.fxt.freexmltoolkit.service.text.TextCleanup.finalLineBreak(current, current.contains("\r\n") ? "\r\n" : "\n"));
        }
        // the content looks like another format: open it as that
        String head = text.substring(0, Math.min(text.length(), 4096));
        EditorFileType looks = EditorFileType.sniff(head);
        if (looks == EditorFileType.OTHER && kind == null && looksLikeYaml(text)) {
            looks = EditorFileType.YAML;
        }
        if (looks != EditorFileType.OTHER) {
            EditorFileType target = looks;
            Button open = new Button(I18n.t("InspectorPanel.text-open-as", looks.label()));
            open.getStyleClass().addAll("fxt-inspector-chip", "fxt-inspector-chip-required");
            open.setOnAction(e -> editorHost.reopenActiveAs(target));
            jsonKeywordChips.getChildren().add(open);
        }
        // the sections of a key-value file
        if (kind != null) {
            for (var section : org.fxt.freexmltoolkit.service.text.KeyValueFile.of(text, kind).sections()) {
                Button button = new Button("[" + section.name() + "]");
                button.getStyleClass().add("fxt-inspector-chip");
                button.setOnAction(e -> editorHost.goToLine(section.line(), 0));
                jsonKeywordChips.getChildren().add(button);
            }
        }
        jsonKeywordsLabel.setText(I18n.t("InspectorPanel.text-actions-label"));
        boolean chips = !jsonKeywordChips.getChildren().isEmpty();
        show(jsonKeywordsLabel, chips);
        show(jsonKeywordChips, chips);
        show(jsonSchemaSection, true);
    }

    /**
     * A cleanup chip: replaces the whole text with the cleaned one (one undo step). The cleanup gets the
     * text as it is when the chip is clicked - the pane may not have been rebuilt since the last edit.
     */
    private void textChip(String label, java.util.function.UnaryOperator<String> cleaned) {
        Button chip = new Button(label);
        chip.getStyleClass().add("fxt-inspector-chip");
        chip.setOnAction(e -> {
            String text = editorHost.getActiveViewText().orElse("");
            String result = cleaned.apply(text);
            if (!result.equals(text) && editorHost.replaceActiveTextRegion(0, text.length(), result)) {
                debounce.playFromStart();
            }
        });
        jsonKeywordChips.getChildren().add(chip);
    }

    /** Several "key: value" lines that read as a YAML mapping. */
    private static boolean looksLikeYaml(String text) {
        long keyLines = text.lines().limit(50).filter(l -> l.matches("^\\s*[\\w.-]+:( .*)?$")).count();
        if (keyLines < 2) {
            return false;
        }
        var yaml = org.fxt.freexmltoolkit.service.yaml.YamlDocument.parse(text);
        return yaml.isValid() && yaml.json() != null && yaml.json().isJsonObject();
    }

    /** Edits the key or value of the key-value entry shown. */
    private void textEntryEdit(String item, String value) {
        var path = editorHost.getActiveDocument().map(d -> d.getPath()).orElse(null);
        var kind = org.fxt.freexmltoolkit.service.text.KeyValueFile.kindOf(path);
        if (kind == null || textEntryLine < 0) {
            return;
        }
        String text = editorHost.getActiveViewText().orElse("");
        var file = org.fxt.freexmltoolkit.service.text.KeyValueFile.of(text, kind);
        var entry = file.entryAt(textEntryLine);
        if (entry == null) {
            return;
        }
        boolean done = switch (item) {
            case "key" -> !value.isBlank() && editorHost.replaceActiveTextRegion(entry.keyStart(), entry.keyEnd(), value.strip());
            case "value" -> editorHost.replaceActiveTextRegion(entry.valueStart(), entry.valueEnd(), file.encode(value));
            default -> false;
        };
        if (done) {
            debounce.playFromStart();
        }
    }

    // ----- Markdown documents --------------------------------------------------------------------

    private boolean markdownDocument() {
        return editorHost.getActiveDocument().map(d -> d.getFileType() == EditorFileType.OTHER
                && org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.isMarkdown(d.getPath())).orElse(false);
    }

    private static final List<String> CODE_LANGUAGES = List.of("java", "xml", "json", "yaml", "xquery", "xslt", "bash",
            "shell", "python", "javascript", "typescript", "sql", "html", "css", "kotlin", "text");

    /**
     * A Markdown document (Text and Preview): the element at the caret - a heading, a link or image, a
     * reference definition, a code block, a table cell, a task, the front matter - with its properties
     * to edit (in the text, one undo step each), where it points or who points to it, a code block's
     * content in VALUE, the section path; elsewhere the outline of the document and its numbers.
     */
    private void populateMarkdown() {
        markdownMode = true;
        nameField.setEditable(false);
        for (HBox r : new HBox[]{typeRow, minRow, maxRow, useRow, formRow, nillableRow, abstractRow, fixedRow, substRow}) {
            showRow(r, false);
        }
        show(docBox, false);
        showXsdSections(false);
        show(namespaceSection, false);
        show(xpathLabel, false);
        show(xpathBox, false);
        show(attrAddRow, false);
        show(xmlTextBox, false);
        show(childContentHint, false);
        show(jsonTypeRow, false);
        nodeSection.setText(I18n.t("InspectorPanel.query-node-section"));
        String text = editorHost.getActiveViewText().orElse("");
        if (text.length() > 4 * 1024 * 1024) {
            setHeader(PLACEHOLDER, "Markdown", null, "bi-markdown");
            kindValue.setText("Markdown");
            showValueSections(false);
            return;
        }
        var index = org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.of(text);
        int caret = editorHost.activeCaretProperty().get();
        var element = index.at(caret);
        // the section path: the headings above, as links
        var path = index.sectionPath(caret);
        java.util.LinkedList<Ancestor> chain = new java.util.LinkedList<>();
        for (var heading : path) {
            boolean self = element != null && element.item() instanceof org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.Heading h && h.start() == heading.start();
            if (!self) {
                chain.add(new Ancestor(heading.text(), () -> editorHost.moveActiveCaretTo(heading.start() + 1)));
            }
        }
        fillAncestors(chain);
        showValue(cssRow, cssValue, path.isEmpty() ? null : "#" + path.get(path.size() - 1).id());
        cssKey.setText(I18n.t("InspectorPanel.md-section"));
        xsltSection.setText(I18n.t("InspectorPanel.md-links-section"));
        attributesSection.setText(I18n.t("InspectorPanel.md-element-section"));
        if (element == null) {
            markdownOverview(index);
            return;
        }
        markdownKind = element.kind();
        markdownStart = element.start();
        List<InspectorKeyValueList.Entry<String>> entries = new ArrayList<>();
        String name;
        String kind;
        String type = null;
        String icon = "bi-markdown";
        switch (element.item()) {
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.Heading h -> {
                name = h.text();
                kind = I18n.t("InspectorPanel.md-heading", h.level());
                type = "#" + h.id();
                icon = h.level() == 1 ? "bi-type-h1" : h.level() == 2 ? "bi-type-h2" : "bi-type-h3";
                entries.add(entry("level", I18n.t("InspectorPanel.md-level"), Integer.toString(h.level()), !h.atx(),
                        List.of("1", "2", "3", "4", "5", "6")));
                entries.add(entry("text", I18n.t("InspectorPanel.md-text"), h.text(), false, List.of()));
                entries.add(entry("id", I18n.t("InspectorPanel.md-anchor"), h.id(), false, List.of()));
                List<Link> from = index.links().stream().filter(l -> ("#" + h.id()).equals(index.urlOf(l)))
                        .map(l -> localLink(l.line(), l.text())).toList();
                xsltLinks("InspectorPanel.md-linked-from", from, false);
            }
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.LinkInfo l -> {
                name = l.text().isBlank() ? PLACEHOLDER : l.text();
                kind = I18n.t(l.image() ? (l.reference() != null ? "InspectorPanel.md-image-ref" : "InspectorPanel.md-image")
                        : l.reference() != null ? "InspectorPanel.md-link-ref" : "InspectorPanel.md-link");
                String url = index.urlOf(l);
                type = url;
                icon = l.image() ? "bi-image" : "bi-link-45deg";
                entries.add(entry("text", I18n.t(l.image() ? "InspectorPanel.md-alt" : "InspectorPanel.md-text"), l.text(), false,
                        List.of()));
                entries.add(entry("url", I18n.t(l.image() ? "InspectorPanel.md-source" : "InspectorPanel.md-target"),
                        url == null ? "" : url, l.reference() != null && index.reference(l.reference()) == null, List.of()));
                if (l.reference() == null) {
                    entries.add(entry("title", I18n.t("InspectorPanel.md-title"), l.title() == null ? "" : l.title(), false,
                            List.of()));
                } else {
                    entries.add(entry("reference", I18n.t("InspectorPanel.md-reference"), l.reference(), true, List.of()));
                    var definition = index.reference(l.reference());
                    xsltLinks("InspectorPanel.md-definition", List.of(definition == null
                            ? new Link(I18n.t("MarkdownLint.undefined-reference", l.reference()), null)
                            : localLink(definition.line(), "[" + definition.label() + "]: " + definition.url())), definition == null);
                }
                if (url != null && !url.isBlank()) {
                    xsltLinks("InspectorPanel.md-points-to", List.of(markdownTarget(index, url)), false);
                }
            }
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.ReferenceInfo r -> {
                name = "[" + r.label() + "]";
                kind = I18n.t("InspectorPanel.md-definition-kind");
                type = r.url();
                entries.add(entry("label", I18n.t("InspectorPanel.md-reference"), r.label(), true, List.of()));
                entries.add(entry("url", I18n.t("InspectorPanel.md-target"), r.url(), false, List.of()));
                xsltLinks("InspectorPanel.md-used-by", index.usesOf(r).stream().map(u -> localLink(u.line(), u.text())).toList(),
                        false);
                xsltLinks("InspectorPanel.md-points-to", List.of(markdownTarget(index, r.url())), false);
            }
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.CodeBlock c -> {
                name = c.language() == null ? I18n.t("InspectorPanel.md-code") : c.language();
                kind = I18n.t("InspectorPanel.md-code");
                icon = "bi-code-square";
                if (c.fenced()) {
                    List<String> languages = new ArrayList<>(CODE_LANGUAGES);
                    if (c.language() != null && !languages.contains(c.language())) {
                        languages.add(0, c.language());
                    }
                    entries.add(entry("language", I18n.t("InspectorPanel.md-language"), c.language() == null ? "" : c.language(),
                            false, languages));
                }
                xmlTextArea.setEditable(c.contentSpan().present());
                xmlTextArea.setText(c.content().endsWith("\n") ? c.content().substring(0, c.content().length() - 1) : c.content());
                xmlTextLabel.setText(I18n.t("InspectorPanel.md-code"));
                show(xmlTextLabel, true);
                show(xmlTextBox, true);
            }
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.Cell c -> {
                name = c.value().isEmpty() ? PLACEHOLDER : c.value();
                kind = I18n.t("InspectorPanel.md-cell", c.row() == 0 ? I18n.t("InspectorPanel.md-header-row")
                        : Integer.toString(c.row()), c.column() + 1);
                icon = "bi-table";
                entries.add(entry("value", I18n.t("InspectorPanel.md-value"), c.value(), !c.contentSpan().present(), List.of()));
                entries.add(entry("align", I18n.t("InspectorPanel.md-align"), c.alignment(), false,
                        List.of("left", "center", "right", "none")));
            }
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.Task t -> {
                name = t.text().replaceFirst("^\\[[ xX]\\]\\s*", "");
                kind = I18n.t(t.done() ? "InspectorPanel.md-task-done" : "InspectorPanel.md-task-open");
                icon = t.done() ? "bi-check-square" : "bi-square";
                entries.add(entry("done", I18n.t("InspectorPanel.md-done"), Boolean.toString(t.done()), t.markOffset() < 0,
                        List.of("true", "false")));
            }
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.FrontMatter f -> {
                name = I18n.t("InspectorPanel.md-front-matter");
                kind = "YAML";
                f.data().forEach((key, values) -> entries.add(entry("fm:" + key, key, String.join(", ", values),
                        values.size() != 1, List.of())));
            }
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.Table t -> {
                name = I18n.t("InspectorPanel.md-table");
                kind = I18n.t("InspectorPanel.md-table-size", t.columns(), Math.max(0, t.rows().size() - 1));
                icon = "bi-table";
            }
            default -> {
                name = I18n.t("InspectorPanel.md-kind-" + element.kind());
                kind = "Markdown";
                if (element.item() instanceof String content && !content.isBlank()) {
                    xmlTextArea.setEditable(false);
                    xmlTextArea.setText(content.length() > 2000 ? content.substring(0, 2000) + "…" : content);
                    xmlTextLabel.setText(I18n.t("InspectorPanel.md-content"));
                    show(xmlTextLabel, true);
                    show(xmlTextBox, true);
                }
            }
        }
        setHeader(name, kind, type, icon);
        kindValue.setText(kind);
        nameField.setText(name);
        xmlAttrList.setItems(entries);
        show(xmlAttrBox, !entries.isEmpty());
        show(missingAttrBox, false);
        showValueSections(true);
        show(xsltSection, !xsltBox.getChildren().isEmpty());
        int first = index.lineOf(element.start());
        int last = index.lineOf(Math.max(element.start(), element.end() - 1));
        int startColumn = index.columnOf(element.start());
        int endColumn = index.columnOf(Math.max(element.start(), element.end() - 1));
        boolean oneLine = first == last;
        // a finding with a column belongs to the element only where it starts inside it (two links on a line)
        showProblems(editorHost.getActiveProblems().stream().filter(p -> "Markdown".equals(p.source())
                && p.line() >= first && p.line() <= last
                && (p.column() <= 0 || !oneLine || p.column() >= startColumn && p.column() <= endColumn)).toList());
    }

    private static InspectorKeyValueList.Entry<String> entry(String item, String name, String value, boolean readOnly,
            List<String> choices) {
        return new InspectorKeyValueList.Entry<>(item, name, value, readOnly, null, null, choices);
    }

    /** Where a URL of the document points: a heading here, a file (at its heading), a web address, or nothing. */
    private Link markdownTarget(org.fxt.freexmltoolkit.service.markdown.MarkdownIndex index, String url) {
        var doc = editorHost.getActiveDocument().orElse(null);
        java.nio.file.Path dir = doc == null || doc.getPath() == null ? null : doc.getPath().toAbsolutePath().getParent();
        String problem = org.fxt.freexmltoolkit.service.markdown.MarkdownLint.targetProblem(index, url, dir, org.fxt.freexmltoolkit.service.markdown.MarkdownLint::readSmall);
        if (problem != null) {
            return new Link(problem, null);
        }
        String target = url.trim();
        if (target.matches("(?i)[a-z][a-z0-9+.-]*:.*")) {
            return new Link(target, () -> {
                try {
                    org.fxt.freexmltoolkit.util.DesktopActions.browse(java.net.URI.create(target), e -> { });
                } catch (IllegalArgumentException e) {
                    // not a URI
                }
            });
        }
        int hash = target.indexOf('#');
        String file = hash < 0 ? target : target.substring(0, hash);
        String anchor = hash < 0 ? null : target.substring(hash + 1);
        if (file.isEmpty() && anchor != null) {
            var heading = index.heading(anchor);
            return heading == null ? new Link(target, PLAIN) : localLink(heading.line(), heading.text());
        }
        if (dir == null) {
            return new Link(target, PLAIN);
        }
        java.nio.file.Path path = dir.resolve(file).normalize();
        int line = 1;
        if (anchor != null && org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.isMarkdown(path)) {
            String other = org.fxt.freexmltoolkit.service.markdown.MarkdownLint.readSmall(path);
            var heading = other == null ? null : org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.of(other).heading(anchor);
            line = heading == null ? 1 : heading.line();
        }
        int at = line;
        return new Link(target, () -> editorHost.openFileAtLine(path, at));
    }

    /** The outline (headings as links), the front matter, and the document's numbers. */
    private void markdownOverview(org.fxt.freexmltoolkit.service.markdown.MarkdownIndex index) {
        var doc = editorHost.getActiveDocument().orElse(null);
        String fileName = doc == null || doc.getPath() == null ? "Markdown" : doc.getPath().getFileName().toString();
        setHeader(fileName, "Markdown", null, "bi-markdown");
        nameField.setText(fileName);
        kindValue.setText("Markdown");
        showEmptyHint(I18n.t("InspectorPanel.hint.markdown"));
        xsltSection.setText(I18n.t("InspectorPanel.md-outline-section"));
        xsltLinks("InspectorPanel.md-outline", index.headings().stream()
                .map(h -> localLink(h.line(), "  ".repeat(h.level() - 1) + h.text())).toList(), false);
        if (index.frontMatter() != null) {
            index.frontMatter().data().forEach((key, values) -> xsltRow(key, String.join(", ", values)));
        }
        long images = index.links().stream().filter(l -> l.image()).count();
        xsltRow("InspectorPanel.md-words", I18n.t("InspectorPanel.md-words-value", index.words(),
                Math.max(1, Math.round(index.words() / 200.0))));
        xsltRow("InspectorPanel.md-counts", I18n.t("InspectorPanel.md-counts-value", index.links().size() - images, images,
                index.tables().size(), index.codeBlocks().size()));
        show(xsltSection, true);
        showValueSections(false);
    }

    /**
     * Applies an edit of a property of the Markdown element shown: the text is read again, the element
     * found at its start, and the part replaced (one undo step).
     */
    private void markdownEdit(String key, String value) {
        if (markdownStart < 0 || markdownKind == null) {
            return;
        }
        String text = editorHost.getActiveViewText().orElse("");
        var index = org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.of(text);
        var element = index.at(markdownStart + 1);
        if (element == null || !element.kind().equals(markdownKind) || element.start() != markdownStart) {
            return;
        }
        org.fxt.freexmltoolkit.service.xmledit.TextEdit edit = switch (element.item()) {
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.Heading h -> switch (key) {
                case "level" -> h.atx() && value.matches("[1-6]") ? new org.fxt.freexmltoolkit.service.xmledit.TextEdit(
                        h.start(), h.start() + h.level(), "#".repeat(Integer.parseInt(value))) : null;
                case "text" -> span(h.textSpan(), value);
                case "id" -> h.idSpan().present() ? span(h.idSpan(), value)
                        : value.isBlank() || !h.textSpan().present() ? null
                        : new org.fxt.freexmltoolkit.service.xmledit.TextEdit(h.textSpan().end(), h.textSpan().end(),
                        " {#" + value + "}");
                default -> null;
            };
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.LinkInfo l -> switch (key) {
                case "text" -> span(l.textSpan(), value);
                case "url" -> {
                    if (l.reference() != null) {
                        var definition = index.reference(l.reference());
                        yield definition == null ? null : span(definition.urlSpan(), value);
                    }
                    yield span(l.urlSpan(), value);
                }
                case "title" -> l.titleSpan().present() ? span(l.titleSpan(), value)
                        : value.isBlank() ? null : new org.fxt.freexmltoolkit.service.xmledit.TextEdit(l.end() - 1, l.end() - 1,
                        " \"" + value.replace("\"", "\\\"") + "\"");
                default -> null;
            };
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.ReferenceInfo r -> "url".equals(key) ? span(r.urlSpan(), value) : null;
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.CodeBlock c -> switch (key) {
                case "language" -> c.infoSpan().present() && c.infoSpan().end() > c.infoSpan().start() ? span(c.infoSpan(), value)
                        : c.fenceEnd() >= 0 ? new org.fxt.freexmltoolkit.service.xmledit.TextEdit(c.fenceEnd(), c.fenceEnd(), value)
                        : null;
                case "content" -> c.contentSpan().present() ? new org.fxt.freexmltoolkit.service.xmledit.TextEdit(
                        c.contentSpan().start(), c.contentSpan().end(), value.endsWith("\n") ? value : value + "\n") : null;
                default -> null;
            };
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.Task t -> "done".equals(key) && t.markOffset() >= 0
                    ? new org.fxt.freexmltoolkit.service.xmledit.TextEdit(t.markOffset(), t.markOffset() + 1,
                    "true".equals(value) ? "x" : " ") : null;
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.Cell c -> switch (key) {
                case "value" -> span(c.contentSpan(), value.replace("|", "\\|"));
                case "align" -> {
                    var table = index.tables().stream().filter(t -> t.start() <= c.start() && c.end() <= t.end()).findFirst()
                            .orElse(null);
                    if (table == null || c.column() >= table.separators().size()) {
                        yield null;
                    }
                    var separator = table.separators().get(c.column());
                    String dashes = "-".repeat(Math.max(1, separator.end() - separator.start() - 2));
                    String marker = switch (value) {
                        case "left" -> ":" + dashes + "-";
                        case "right" -> "-" + dashes + ":";
                        case "center" -> ":" + dashes + ":";
                        default -> "-" + dashes + "-";
                    };
                    yield span(separator, marker);
                }
                default -> null;
            };
            case org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.FrontMatter f -> {
                if (!key.startsWith("fm:")) {
                    yield null;
                }
                var line = java.util.regex.Pattern.compile("(?m)^" + java.util.regex.Pattern.quote(key.substring(3))
                        + ":[ \\t]*(.*)$").matcher(text).region(f.start(), f.end());
                yield line.find() ? new org.fxt.freexmltoolkit.service.xmledit.TextEdit(line.start(1), line.end(1), value) : null;
            }
            default -> null;
        };
        if (edit != null && editorHost.replaceActiveTextRegion(edit.start(), edit.end(), edit.replacement())) {
            debounce.playFromStart();
        }
    }

    private static org.fxt.freexmltoolkit.service.xmledit.TextEdit span(org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.Span span, String value) {
        return span.present() ? new org.fxt.freexmltoolkit.service.xmledit.TextEdit(span.start(), span.end(), value) : null;
    }


    // ----- CSV documents -------------------------------------------------------------------------

    private boolean csvDocument() {
        return editorHost.getActiveDocument().map(d -> d.isCsv()).orElse(false);
    }

    /** The log last read and the text it was read from (the text is the same object while it is unchanged). */
    private String logCacheText;
    private org.fxt.freexmltoolkit.service.text.LogFile logCache;
    private org.fxt.freexmltoolkit.service.text.TextIndex logLinesCache;
    /** The column profiles last computed, for this text, delimiter and header choice. */
    private String csvProfilesText;
    private String csvProfilesKey;
    private java.util.List<org.fxt.freexmltoolkit.service.csv.CsvColumnProfile> csvProfiles;

    private java.nio.file.Path activePath() {
        return editorHost.getActiveDocument().map(d -> d.getPath()).orElse(null);
    }

    private org.fxt.freexmltoolkit.service.csv.CsvIndex csvIndex() {
        return org.fxt.freexmltoolkit.service.csv.CsvDocumentSettings.index(editorHost.getActiveViewText().orElse(""), activePath());
    }

    /**
     * A CSV document: the cell at the caret - its value (edited and written back quoted as needed), the
     * row as a list of column name and value (each editable; a header row renames columns), the column's
     * profile (kind of values, fill rate, distinct values, range, examples), the problems of the cell and
     * row - and the FILE section with delimiter and header (changeable), encoding, line endings, size, the
     * columns and the conversion; NODE names the cell ({@code C3}).
     */
    private void populateCsv() {
        csvMode = true;
        nameField.setEditable(false);
        for (HBox r : new HBox[]{typeRow, minRow, maxRow, useRow, formRow, nillableRow, abstractRow, fixedRow, substRow}) {
            showRow(r, false);
        }
        show(docBox, false);
        showXsdSections(false);
        show(namespaceSection, false);
        show(xpathLabel, false);
        show(xpathBox, false);
        nodeSection.setText(I18n.t("InspectorPanel.query-node-section"));
        String text = editorHost.getActiveViewText().orElse("");
        if (text.length() > 5 * 1024 * 1024) {
            setHeader(PLACEHOLDER, "CSV", null, "bi-filetype-csv");
            kindValue.setText("CSV");
            showValueSections(false);
            return;
        }
        var csv = csvIndex();
        String profileKey = csv.delimiter() + "|" + csv.hasHeader();
        if (!profileKey.equals(csvProfilesKey) || !csv.text().equals(csvProfilesText)) {
            // profiled once per text: every caret move profiled each column again
            csvProfiles = org.fxt.freexmltoolkit.service.csv.CsvColumnProfile.all(csv);
            csvProfilesText = csv.text();
            csvProfilesKey = profileKey;
        }
        var profiles = csvProfiles;
        showCsvFile(csv, profiles);
        var at = csv.at(editorHost.activeCaretProperty().get());
        if (at == null) {
            var path = activePath();
            setHeader(path == null ? "CSV" : path.getFileName().toString(), "CSV", null, "bi-filetype-csv");
            kindValue.setText("CSV");
            showEmptyHint(I18n.t("InspectorPanel.hint.csv"));
            showValueSections(false);
            return;
        }
        var row = csv.rows().get(at.row());
        var field = row.fields().get(at.field());
        csvFieldStart = field.start();
        csvRowIndex = at.row();
        boolean headerRow = csv.hasHeader() && at.row() == 0;
        List<String> names = csv.columnNames();
        String letter = org.fxt.freexmltoolkit.service.csv.CsvIndex.columnLetter(at.field());
        String name = at.field() < names.size() && !names.get(at.field()).isEmpty() ? names.get(at.field())
                : I18n.t("InspectorPanel.csv-column", letter);
        var profile = at.field() < profiles.size() ? profiles.get(at.field()) : null;
        int record = row.number() - (csv.hasHeader() ? 1 : 0);
        String kind = headerRow ? I18n.t("InspectorPanel.csv-kind-name", letter)
                : I18n.t("InspectorPanel.csv-kind-cell", letter, record);
        String type = profile == null ? null : I18n.t("CsvValueType." + profile.type().name());
        setHeader(name, kind, headerRow ? null : type, "bi-table");
        kindValue.setText(kind);
        nameField.setText(name);
        String cell = org.fxt.freexmltoolkit.service.csv.CsvLint.cell(at.field(), at.row());
        showValue(cssRow, cssValue, cell);
        cssKey.setText(I18n.t("InspectorPanel.csv-cell"));
        // VALUE: the cell's value as it reads (quotes removed)
        xmlTextLabel.setText(I18n.t("InspectorPanel.value"));
        show(xmlTextLabel, false);
        xmlTextArea.setEditable(true);
        xmlTextArea.setText(field.value());
        show(xmlTextBox, true);
        // ROW: every column of the row
        attributesSection.setText(I18n.t(headerRow ? "InspectorPanel.csv-columns-section" : "InspectorPanel.csv-row-section"));
        List<InspectorKeyValueList.Entry<String>> entries = new ArrayList<>();
        int width = Math.max(names.size(), row.fields().size());
        for (int i = 0; i < width; i++) {
            String key = org.fxt.freexmltoolkit.service.csv.CsvIndex.columnLetter(i) + (i < names.size() && !names.get(i).isEmpty() && !headerRow ? " · " + names.get(i) : "");
            boolean present = i < row.fields().size();
            String warning = !present ? I18n.t("InspectorPanel.csv-missing-field")
                    : i >= csv.columnCount() ? I18n.t("InspectorPanel.csv-extra-field") : null;
            if (present && warning == null && !headerRow && i < profiles.size()) {
                warning = profiles.get(i).problem(row.fields().get(i).value());
            }
            entries.add(new InspectorKeyValueList.Entry<>(Integer.toString(i), key, present ? row.fields().get(i).value() : "",
                    false, i < profiles.size() && !headerRow ? I18n.t("CsvValueType." + profiles.get(i).type().name()) : null,
                    null, List.of(), warning));
        }
        xmlAttrList.setItems(entries);
        show(xmlAttrBox, true);
        show(missingAttrBox, false);
        show(attrAddRow, false);
        showValueSections(true);
        // COLUMN: the column's profile
        xsltSection.setText(I18n.t("InspectorPanel.csv-column-section"));
        if (profile != null) {
            xsltRow("InspectorPanel.csv-type", I18n.t("CsvValueType." + profile.type().name()));
            xsltRow("InspectorPanel.csv-filled", I18n.t("InspectorPanel.csv-filled-value", profile.filled(), profile.total(),
                    profile.total() == 0 ? 0 : Math.round(profile.filled() * 100.0 / profile.total())));
            xsltRow("InspectorPanel.csv-distinct", Integer.toString(profile.distinct()));
            if (profile.min() != null) {
                xsltRow("InspectorPanel.csv-range", profile.min() + " … " + profile.max());
            }
            if (!profile.examples().isEmpty()) {
                xsltRow("InspectorPanel.csv-examples", String.join(" · ", profile.examples()));
            }
            if (csv.hasHeader() && !headerRow) {
                var nameField0 = csv.rows().get(0).fields();
                if (at.field() < nameField0.size()) {
                    int offset = nameField0.get(at.field()).start();
                    xsltLinks("InspectorPanel.csv-name-cell", List.of(localLinkAt(offset, letter + "1")), false);
                }
            }
        }
        show(xsltSection, !xsltBox.getChildren().isEmpty());
        // PROBLEMS: the cell's and the row's
        showProblems(editorHost.getActiveProblems().stream().filter(p -> "CSV".equals(p.source())
                && (cell.equals(p.context()) || p.context() == null && p.line() == row.line())).toList());
    }

    /** A link that moves the caret to an offset of the active text. */
    private Link localLinkAt(int offset, String what) {
        return new Link(what, () -> editorHost.moveActiveCaretTo(offset + 1));
    }

    /** FILE: delimiter and header (changeable), quote, BOM, line endings, size, the columns as chips, the conversion. */
    private void showCsvFile(org.fxt.freexmltoolkit.service.csv.CsvIndex csv, List<org.fxt.freexmltoolkit.service.csv.CsvColumnProfile> profiles) {
        jsonSchemaSection.setText(I18n.t("InspectorPanel.csv-file-section"));
        jsonSchemaDoc.setText("");
        show(jsonSchemaDoc, false);
        String yes = I18n.t("InspectorPanel.csv-yes");
        String no = I18n.t("InspectorPanel.csv-no");
        List<InspectorKeyValueList.Entry<String>> rows = new ArrayList<>();
        rows.add(new InspectorKeyValueList.Entry<>("delimiter", I18n.t("InspectorPanel.csv-delimiter"),
                org.fxt.freexmltoolkit.service.csv.CsvIndex.delimiterName(csv.delimiter()), false, I18n.t("InspectorPanel.csv-delimiter-tip"), null,
                List.of(";", ",", "Tab", "|")));
        rows.add(new InspectorKeyValueList.Entry<>("header", I18n.t("InspectorPanel.csv-header"), csv.hasHeader() ? yes : no,
                false, I18n.t("InspectorPanel.csv-header-tip"), null, List.of(yes, no)));
        rows.add(new InspectorKeyValueList.Entry<>("quote", I18n.t("InspectorPanel.csv-quote"), "\"", true, null));
        rows.add(new InspectorKeyValueList.Entry<>("bom", "BOM", csv.bom() ? yes : no, true, I18n.t("InspectorPanel.csv-bom-tip")));
        rows.add(new InspectorKeyValueList.Entry<>("eol", I18n.t("InspectorPanel.csv-line-endings"), csv.lineEnding(), true, null));
        rows.add(new InspectorKeyValueList.Entry<>("records", I18n.t("InspectorPanel.csv-records"),
                Integer.toString(csv.records().size()), true, null));
        rows.add(new InspectorKeyValueList.Entry<>("columns", I18n.t("InspectorPanel.csv-columns"),
                Integer.toString(csv.columnCount()), true, null));
        jsonSchemaList.setItems(rows);
        jsonSchemaList.setOnDelete(null);
        jsonSchemaList.setOnValueCommit((entry, value) -> {
            var path = activePath();
            if ("delimiter".equals(entry.item())) {
                org.fxt.freexmltoolkit.service.csv.CsvDocumentSettings.setDelimiter(path, "Tab".equals(value) ? '\t' : value.isEmpty() ? ';' : value.charAt(0));
            } else if ("header".equals(entry.item())) {
                org.fxt.freexmltoolkit.service.csv.CsvDocumentSettings.setHeader(path, yes.equals(value));
            } else {
                return;
            }
            editorHost.recheckActiveCsv();
            debounce.playFromStart();
        });
        jsonKeywordChips.getChildren().clear();
        var csvRows = csv.rows();
        for (var profile : profiles) {
            String label = org.fxt.freexmltoolkit.service.csv.CsvIndex.columnLetter(profile.index()) + (profile.name().isEmpty() ? "" : " " + profile.name()) + " · "
                    + I18n.t("CsvValueType." + profile.type().name()) + " · "
                    + (profile.total() == 0 ? 0 : Math.round(profile.filled() * 100.0 / profile.total())) + " %";
            Button chip = new Button(label);
            chip.getStyleClass().add("fxt-inspector-chip");
            int column = profile.index();
            chip.setOnAction(e -> {
                for (var row : csvRows) {
                    if (column < row.fields().size()) {
                        editorHost.moveActiveCaretTo(row.fields().get(column).start() + 1);
                        return;
                    }
                }
            });
            jsonKeywordChips.getChildren().add(chip);
        }
        Button convert = new Button(I18n.t("InspectorPanel.csv-convert"));
        convert.getStyleClass().add("fxt-inspector-chip");
        convert.setOnAction(e -> editorHost.openSpreadsheetConverter());
        jsonKeywordChips.getChildren().add(convert);
        jsonKeywordsLabel.setText(I18n.t("InspectorPanel.csv-columns-label"));
        show(jsonKeywordsLabel, true);
        show(jsonKeywordChips, true);
        show(jsonSchemaSection, true);
    }

    /**
     * Writes a cell of the active CSV text: the field encoded (quoted when needed) in place; a row
     * missing the field gets the delimiters up to it.
     */
    private void setCsvCell(int rowIndex, int column, String value) {
        var csv = csvIndex();
        if (rowIndex < 0 || rowIndex >= csv.rows().size()) {
            return;
        }
        var row = csv.rows().get(rowIndex);
        String encoded = org.fxt.freexmltoolkit.service.csv.CsvIndex.encode(value, csv.delimiter());
        boolean done;
        if (column < row.fields().size()) {
            var field = row.fields().get(column);
            if (field.value().equals(value)) {
                return;
            }
            done = editorHost.replaceActiveTextRegion(field.start(), field.end(), encoded);
        } else {
            String pad = String.valueOf(csv.delimiter()).repeat(column - row.fields().size() + 1);
            done = editorHost.replaceActiveTextRegion(row.end(), row.end(), pad + encoded);
        }
        if (done) {
            editorHost.recheckActiveCsv();
            debounce.playFromStart();
        }
    }

    /** Renames a column: the header row's field. */
    private void renameCsvColumn(int column, String name) {
        if (csvIndex().hasHeader()) {
            setCsvCell(0, column, name);
        }
    }

    // ----- HTML documents ------------------------------------------------------------------------

    private boolean htmlDocument() {
        return editorHost.getActiveDocument().map(d -> d.getFileType() == EditorFileType.HTML).orElse(false);
    }

    /**
     * An HTML document (Text and Preview): the element at the caret as the browser reads it - header,
     * ATTRIBUTES (edited in the text), its text in VALUE, the problems of its start tag, the HTML section
     * with what it points to and what points to it, the catalog's description, and in NODE its CSS
     * selector and XPath; on html / head or outside any element the page overview.
     */
    private void populateHtml() {
        var doc = editorHost.getActiveDocument().orElseThrow();
        htmlMode = true;
        nameField.setEditable(false);
        for (HBox r : new HBox[]{typeRow, minRow, maxRow, useRow, formRow, nillableRow, abstractRow, fixedRow, substRow}) {
            showRow(r, false);
        }
        show(docBox, false);
        showXsdSections(false);
        show(namespaceSection, false);
        String text = htmlText();
        if (text.length() > org.fxt.freexmltoolkit.service.html.HtmlIndex.MAX_CHARS) {
            setHeader(PLACEHOLDER, "HTML", null, "bi-filetype-html");
            kindValue.setText("HTML");
            showValueSections(false);
            return;
        }
        var index = org.fxt.freexmltoolkit.service.html.HtmlIndex.of(text);
        var el = index.elementAt(editorHost.activeCaretProperty().get());
        var result = HtmlInspection.inspect(index, el, doc.getPath(), this::readStyleSheet);
        setHeader(result.name(), result.kind(), result.type(), result.icon());
        kindValue.setText(result.kind() == null || result.kind().isBlank() ? "HTML" : result.kind());
        nameField.setText(result.name());
        if (result.overview()) {
            showEmptyHint(I18n.t("InspectorPanel.hint.html"));
        }
        if (result.description() != null && !result.description().isBlank()) {
            showDescription(result.description());
        }
        int first = result.firstLine();
        int last = result.lastLine();
        showProblems(first <= 0 ? List.of()
                : editorHost.getActiveProblems().stream().filter(p -> p.line() >= first && p.line() <= last).toList());
        xsltSection.setText("HTML");
        showItems(result.items());
        show(xsltSection, !xsltBox.getChildren().isEmpty());
        if (el == null) {
            xpathValue.setText(PLACEHOLDER);
            showValueSections(false);
            return;
        }
        htmlElementStart = el.sourceRange().startPos();
        xpathValue.setText(org.fxt.freexmltoolkit.service.html.HtmlIndex.xpath(el));
        showValue(namespaceRow, namespaceValue, null);
        showDepth(el.parents().size() - 1);
        showValue(cssRow, cssValue, el.cssSelector());
        // ATTRIBUTES: catalog descriptions and values, edited in the text
        List<InspectorKeyValueList.Entry<String>> entries = new ArrayList<>();
        el.attributes().forEach(a -> entries.add(htmlAttributeEntry(el.tagName(), a.getKey(), a.getValue())));
        xmlAttrList.setItems(entries);
        show(xmlAttrBox, true);
        fillHtmlMissingAttributes(el);
        // VALUE: the text of an element that holds only text
        int[] content = org.fxt.freexmltoolkit.service.html.HtmlIndex.textContent(el);
        boolean voidElement = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.HtmlCatalog.VOID.contains(el.tagName());
        xmlTextLabel.setText(I18n.t("InspectorPanel.text"));
        show(xmlTextLabel, true);
        xmlTextArea.setEditable(content != null);
        xmlTextArea.setText(content != null ? el.wholeText() : "");
        show(xmlTextBox, !voidElement && content != null);
        if (content == null && !voidElement && !el.children().isEmpty()) {
            childContentHint.setText(I18n.t("InspectorPanel.has-child-elements", el.childrenSize()));
            show(childContentHint, true);
        }
        showValueSections(true);
        java.util.LinkedList<Ancestor> chain = new java.util.LinkedList<>();
        for (var p = el.parent(); p != null && !(p instanceof org.jsoup.nodes.Document); p = p.parent()) {
            var ancestor = p;
            chain.addFirst(new Ancestor(p.tagName(), org.fxt.freexmltoolkit.service.html.HtmlIndex.written(ancestor)
                    ? () -> editorHost.moveActiveCaretTo(ancestor.sourceRange().startPos() + 1) : null));
        }
        fillAncestors(chain);
    }

    /** An HTML attribute: catalog description as tooltip, keyword values as drop-down, obsolete ones flagged. */
    private InspectorKeyValueList.Entry<String> htmlAttributeEntry(String tag, String name, String value) {
        var attribute = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.HtmlCatalog.attribute(tag, name).orElse(null);
        String warning = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.HtmlCatalog.OBSOLETE_ATTRIBUTES.contains(name)
                ? I18n.t("HtmlLint.obsolete-attribute", name, tag) : null;
        if (attribute == null) {
            return new InspectorKeyValueList.Entry<>(name, name, value, false, I18n.t("InspectorPanel.html-unknown-attribute", tag),
                    null, List.of(), warning);
        }
        List<String> choices = attribute.bool() ? List.of("", name) : attribute.values();
        return new InspectorKeyValueList.Entry<>(name, name, value, false, attribute.description(), null, choices, warning);
    }

    /** DECLARED, NOT SET for an HTML element: the attributes it should have first, then its own, then id / class. */
    private void fillHtmlMissingAttributes(org.jsoup.nodes.Element el) {
        missingAttrPane.getChildren().clear();
        var catalog = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.HtmlCatalog.element(el.tagName());
        java.util.LinkedHashMap<String, Boolean> names = new java.util.LinkedHashMap<>(); // name → recommended
        catalog.ifPresent(c -> {
            c.recommended().forEach(n -> names.put(n, true));
            c.attributes().forEach(a -> names.putIfAbsent(a.name(), false));
        });
        names.putIfAbsent("id", false);
        names.putIfAbsent("class", false);
        names.forEach((name, recommended) -> {
            if (el.hasAttr(name)) {
                return;
            }
            var attribute = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.HtmlCatalog.attribute(el.tagName(), name);
            Button chip = new Button("+ " + name + (recommended ? " *" : ""));
            chip.getStyleClass().add("fxt-inspector-chip");
            if (recommended) {
                chip.getStyleClass().add("fxt-inspector-chip-required");
            }
            attribute.ifPresent(a -> chip.setTooltip(new javafx.scene.control.Tooltip(a.description())));
            String initial = attribute.map(a -> a.bool() ? "" : a.values().isEmpty() ? "" : a.values().get(0)).orElse("");
            boolean bool = attribute.map(org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.HtmlCatalog.Attribute::bool)
                    .orElse(false);
            chip.setOnAction(e -> htmlEdit(target -> bool
                    ? org.fxt.freexmltoolkit.service.html.HtmlEdits.setAttribute(htmlText(), target, name, "")
                    : org.fxt.freexmltoolkit.service.html.HtmlEdits.setAttribute(htmlText(), target, name, initial)));
            missingAttrPane.getChildren().add(chip);
        });
        show(missingAttrBox, !missingAttrPane.getChildren().isEmpty());
    }

    /** A linked style sheet as last read: its time stamp (-1 = unreadable), text and when that was checked. */
    private record StyleSheet(long modified, String css, long checkedNanos) {
    }

    /** How long a style sheet counts as current before its time stamp is looked at again. */
    private static final long STYLE_SHEET_CHECK_NANOS = 2_000_000_000L;

    /**
     * A linked style sheet's text (≤ 512 KB) as last read; {@code null} when unreadable or not read yet. It is read
     * and checked for changes on a worker thread, a new text refreshes the panel.
     */
    private String readStyleSheet(java.nio.file.Path path) {
        StyleSheet cached = styleSheetCache.get(path);
        if ((cached == null || System.nanoTime() - cached.checkedNanos() > STYLE_SHEET_CHECK_NANOS)
                && styleSheetsLoading.add(path)) {
            org.fxt.freexmltoolkit.controls.shell.FileWork.run(null, () -> loadStyleSheet(path, cached), read -> {
                styleSheetsLoading.remove(path);
                styleSheetCache.put(path, read);
                if (htmlMode && !java.util.Objects.equals(read.css(), cached == null ? null : cached.css())) {
                    refresh();
                }
            }, e -> {
                styleSheetsLoading.remove(path);
                styleSheetCache.put(path, new StyleSheet(-1, null, System.nanoTime()));
            });
        }
        return cached == null ? null : cached.css();
    }

    /** Worker thread: reads the style sheet, or keeps {@code cached} when the file has not changed. */
    private static StyleSheet loadStyleSheet(java.nio.file.Path path, StyleSheet cached) throws java.io.IOException {
        if (!java.nio.file.Files.isRegularFile(path) || java.nio.file.Files.size(path) > 512 * 1024) {
            return new StyleSheet(-1, null, System.nanoTime());
        }
        long modified = java.nio.file.Files.getLastModifiedTime(path).toMillis();
        String css = cached != null && cached.modified() == modified ? cached.css() : java.nio.file.Files.readString(path);
        return new StyleSheet(modified, css, System.nanoTime());
    }

    // ----- XProc ------------------------------------------------------------------------------

    private boolean xprocDocument() {
        return editorHost.getActiveDocument().map(d -> d.getFileType() == EditorFileType.XPROC).orElse(false);
    }

    private static boolean isXProc(XmlElement el) {
        return org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.NAMESPACE.equals(el.getNamespaceURI());
    }

    /**
     * An attribute of an XProc element: its description from the catalog (an option of a step,
     * or an attribute of a core element), {@code *} for a required one, values as a drop-down, and a
     * warning when an expression or value template does not compile.
     */
    private InspectorKeyValueList.Entry<String> xprocAttributeEntry(XmlElement el, String name, String value) {
        if (name.equals("xmlns") || name.startsWith("xmlns:")) {
            return new InspectorKeyValueList.Entry<>(name, name, value);
        }
        String warning = xprocExpressionProblem(name, value);
        var element = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.element(el.getName()).orElse(null);
        if (element == null || name.contains(":")) {
            return new InspectorKeyValueList.Entry<>(name, name, value, false, null, null, List.of(), warning);
        }
        var option = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.option(element, name).orElse(null);
        if (option == null && element.step() && org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.COMMON_STEP_ATTRIBUTES.contains(name)) {
            return new InspectorKeyValueList.Entry<>(name, name, value, false, I18n.t("InspectorPanel.xproc-common-attribute"),
                    null, List.of(), warning);
        }
        if (option == null) {
            return new InspectorKeyValueList.Entry<>(name, name, value, false,
                    I18n.t("InspectorPanel.xproc-unknown-attribute", el.getQualifiedName()), I18n.t("InspectorPanel.undeclared"),
                    List.of(), warning);
        }
        return new InspectorKeyValueList.Entry<>(name, name, value, false, option.description()
                + (option.required() ? " · " + I18n.t("InspectorPanel.note-required") : ""),
                option.required() ? "*" : null, option.values(), warning);
    }

    /** @return why an XPath attribute or a value template does not compile, or {@code null} */
    static String xprocExpressionProblem(String attribute, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.EXPRESSION_ATTRIBUTES.contains(attribute)) {
            return org.fxt.freexmltoolkit.debugger.ExpressionCheck.checkXPath(value);
        }
        if (!"match".equals(attribute) && value.indexOf('{') >= 0) {
            return org.fxt.freexmltoolkit.debugger.ExpressionCheck.checkLogMessage(value); // a value template
        }
        return null;
    }

    /** DECLARED, NOT SET for an XProc element: its options / attributes from the catalog, required ones first. */
    private void fillXProcMissingAttributes(XmlElement el) {
        missingAttrPane.getChildren().clear();
        var element = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.element(el.getName());
        if (element.isPresent()) {
            var missing = new ArrayList<>(element.get().options().stream()
                    .filter(o -> !el.getAttributes().containsKey(o.name())).toList());
            missing.sort(java.util.Comparator.comparing(o -> !o.required()));
            for (var option : missing) {
                Button chip = new Button("+ " + option.name() + (option.required() ? " *" : ""));
                chip.getStyleClass().add("fxt-inspector-chip");
                if (option.required()) {
                    chip.getStyleClass().add("fxt-inspector-chip-required");
                }
                chip.setTooltip(new javafx.scene.control.Tooltip(option.description()));
                String initial = option.values().isEmpty() ? "" : option.values().get(0);
                chip.setOnAction(e -> editorHost.setActiveXmlAttribute(option.name(), initial));
                missingAttrPane.getChildren().add(chip);
            }
        }
        show(missingAttrBox, !missingAttrPane.getChildren().isEmpty());
    }

    /** What an XProc element is: the catalog text, a step's ports, and whether it can run here. */
    private String xprocDescription(XmlElement el) {
        var element = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.element(el.getName()).orElse(null);
        if (element == null) {
            return I18n.t("InspectorPanel.xproc-unknown-element");
        }
        StringBuilder text = new StringBuilder(element.description());
        if (element.step() && !(element.inputs().isEmpty() && element.outputs().isEmpty())) {
            text.append("\n\n").append(I18n.t("InspectorPanel.xproc-ports", ports(element.inputs()), ports(element.outputs())));
        }
        if (org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.UNAVAILABLE_STEPS.contains(el.getName())) {
            text.append("\n\n").append(I18n.t("XProcRunner.step-not-available", el.getQualifiedName()));
        } else if (org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.RESTRICTED_STEPS.contains(el.getName())
                && !org.fxt.freexmltoolkit.controls.shell.editor.XProcSecurity.unrestricted()) {
            text.append("\n\n").append(I18n.t("InspectorPanel.xproc-restricted", el.getQualifiedName()));
        }
        return text.toString();
    }

    private static String ports(List<org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.Port> ports) {
        if (ports.isEmpty()) {
            return "—";
        }
        return String.join(", ", ports.stream().map(p -> p.name() + (p.primary() ? " (primary" + (p.sequence() ? ", sequence)" : ")")
                : p.sequence() ? " (sequence)" : "")).toList());
    }

    /**
     * XPROC section: how the selected step is connected - where each input comes from (explicitly
     * or the default readable port), who reads each output - the uses of an option or variable, the
     * files an import or href names, and for a pipeline or compound step its steps in order.
     */
    private void showXProcConnections(XmlElement el) {
        xsltBox.getChildren().clear();
        String text = editorHost.getActiveViewText().orElse(null);
        int[] lines = editorHost.activeXmlElementStartTagLines();
        if (text == null || text.length() > 4 * 1024 * 1024 || lines == null) {
            show(xsltSection, false);
            return;
        }
        var index = org.fxt.freexmltoolkit.service.XProcIndex.of(text);
        var step = index.stepAt(lines[1]);
        var attrs = el.getAttributes();
        if (step != null) {
            showStepPorts(index, step);
            var inside = index.stepsIn(step.id());
            if (!inside.isEmpty()) {
                xsltLinks("InspectorPanel.xproc-steps", inside.stream()
                        .map(s -> localLink(s.line(), (s.order() + 1) + ". " + s.label()
                                + (s.name() != null ? " (" + (s.xproc() ? "p:" : "") + s.type() + ")" : ""))).toList(), false);
            }
        } else if (isXProc(el)) {
            switch (el.getName()) {
                case "pipe" -> {
                    String from = attrs.get("step");
                    var target = from == null ? null : index.named(from);
                    xsltLinks("InspectorPanel.xproc-reads", target == null ? List.of(new Link(from == null
                            ? I18n.t("InspectorPanel.xproc-default-readable") : I18n.t("InspectorPanel.schematron-missing", from), null))
                            : List.of(localLink(target.line(), target.label() + "." + nz(attrs.get("port")))), false);
                }
                case "option", "variable" -> {
                    String name = attrs.get("name");
                    if (name != null) {
                        xsltLinks("InspectorPanel.xslt-used-by", index.uses(name).stream()
                                .filter(u -> u.line() >= lines[0])
                                .map(u -> localLink(u.line(), "$" + name)).toList(), false);
                    }
                }
                default -> {
                    // hrefs below
                }
            }
        }
        String href = attrs.get("href");
        var doc = editorHost.getActiveDocument().orElse(null);
        if (href != null && !href.contains("{") && doc != null && doc.getPath() != null && !href.matches("(?i)[a-z][a-z0-9+.-]*:.*")) {
            java.nio.file.Path target = doc.getPath().resolveSibling(href).normalize();
            boolean exists = java.nio.file.Files.isRegularFile(target);
            xsltBox.getChildren().add(linkRow(I18n.t(exists ? "InspectorPanel.xslt-open-module"
                    : "InspectorPanel.xslt-missing-module", target.getFileName()), exists
                    ? () -> editorHost.openFileAtLine(target, 1) : null));
        }
        show(xsltSection, !xsltBox.getChildren().isEmpty());
    }

    /** Where the inputs of a step come from and who reads its outputs. */
    private void showStepPorts(org.fxt.freexmltoolkit.service.XProcIndex index, org.fxt.freexmltoolkit.service.XProcIndex.Step step) {
        if (step.type().equals("declare-step") && step.xproc()) {
            var declared = index.declarations().stream().filter(d -> d.container() == step.id()).toList();
            String ins = String.join(", ", declared.stream().filter(d -> d.kind().equals("input"))
                    .map(d -> d.name() + (d.primary() ? " *" : "")).toList());
            String outs = String.join(", ", declared.stream().filter(d -> d.kind().equals("output"))
                    .map(d -> d.name() + (d.primary() ? " *" : "")).toList());
            xsltRow("InspectorPanel.xproc-inputs", ins.isEmpty() ? "—" : ins);
            xsltRow("InspectorPanel.xproc-outputs", outs.isEmpty() ? "—" : outs);
            return;
        }
        var element = step.xproc() ? org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.element(step.type()).orElse(null) : null;
        if (element == null || (element.inputs().isEmpty() && element.outputs().isEmpty())) {
            if (!step.xproc()) {
                xsltRow("InspectorPanel.xproc-inputs", I18n.t("InspectorPanel.xproc-ports-unknown"));
            }
            return;
        }
        var siblings = index.stepsIn(step.container());
        for (var port : element.inputs()) {
            var explicit = index.bindings().stream().filter(b -> b.step() == step.id() && !b.output()
                    && (port.name().equals(b.port()) || (b.port() == null && port.primary()))).toList();
            List<Link> links = new ArrayList<>();
            for (var b : explicit) {
                links.add(bindingLink(index, b, siblings, step));
            }
            if (explicit.isEmpty()) {
                links.add(port.primary() ? defaultReadable(index, step, siblings)
                        : new Link(I18n.t("InspectorPanel.xproc-not-connected"), null));
            }
            xsltLinks(I18n.t("InspectorPanel.xproc-input", port.name()), links, explicit.isEmpty() && !port.primary());
        }
        for (var port : element.outputs()) {
            List<Link> readers = new ArrayList<>();
            if (step.name() != null) {
                for (var b : index.bindings()) {
                    if ("pipe".equals(b.kind()) && step.name().equals(b.fromStep())
                            && (port.name().equals(b.fromPort()) || (b.fromPort() == null && port.primary()))) {
                        var reader = index.step(b.step());
                        readers.add(reader == null ? new Link("?", null)
                                : localLink(b.line(), b.output() ? I18n.t("InspectorPanel.xproc-pipeline-output", nz(b.port()))
                                : reader.label() + (b.port() == null ? "" : "." + b.port())));
                    }
                }
            }
            if (port.primary() && step.order() >= 0) {
                if (step.order() + 1 < siblings.size()) {
                    var next = siblings.get(step.order() + 1);
                    if (readsDefault(index, next)) {
                        readers.add(localLink(next.line(), next.label() + " " + I18n.t("InspectorPanel.xproc-implicit")));
                    }
                } else {
                    var container = index.step(step.container());
                    if (container != null && container.type().equals("declare-step")) {
                        index.declarations().stream().filter(d -> d.container() == container.id() && d.kind().equals("output")
                                && index.bindings().stream().noneMatch(b -> b.output() && b.step() == container.id()
                                        && java.util.Objects.equals(b.port(), d.name())))
                                .findFirst().ifPresent(d -> readers.add(localLink(d.line(),
                                        I18n.t("InspectorPanel.xproc-pipeline-output", d.name()) + " " + I18n.t("InspectorPanel.xproc-implicit"))));
                    }
                }
            }
            xsltLinks(I18n.t("InspectorPanel.xproc-output", port.name()), readers, false);
        }
    }

    /** Whether a step's primary input is left to the default readable port (no explicit binding). */
    private static boolean readsDefault(org.fxt.freexmltoolkit.service.XProcIndex index,
            org.fxt.freexmltoolkit.service.XProcIndex.Step step) {
        var element = step.xproc() ? org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XProcCatalog.element(step.type()).orElse(null) : null;
        if (element == null || element.primaryInput() == null) {
            return false;
        }
        String primary = element.primaryInput().name();
        return index.bindings().stream().noneMatch(b -> b.step() == step.id() && !b.output()
                && (b.port() == null || primary.equals(b.port())));
    }

    private Link bindingLink(org.fxt.freexmltoolkit.service.XProcIndex index, org.fxt.freexmltoolkit.service.XProcIndex.Binding b,
            List<org.fxt.freexmltoolkit.service.XProcIndex.Step> siblings, org.fxt.freexmltoolkit.service.XProcIndex.Step step) {
        return switch (b.kind()) {
            case "pipe" -> {
                if (b.fromStep() == null) {
                    Link def = defaultReadable(index, step, siblings);
                    yield new Link(def.text() + (b.fromPort() == null ? "" : " ." + b.fromPort()), def.open());
                }
                var from = index.named(b.fromStep());
                yield from == null ? new Link(I18n.t("InspectorPanel.schematron-missing", b.fromStep()), null)
                        : localLink(from.line(), from.label() + "." + (b.fromPort() == null ? "(primary)" : b.fromPort()));
            }
            case "href", "document" -> fileLink(b.href());
            case "inline" -> new Link(I18n.t("InspectorPanel.xproc-inline"), null);
            default -> new Link(I18n.t("InspectorPanel.xproc-empty"), null);
        };
    }

    /** A file an input reads: a link that opens it when it exists next to the pipeline, else the bare URI. */
    private Link fileLink(String href) {
        var doc = editorHost.getActiveDocument().orElse(null);
        if (href == null || href.contains("{") || doc == null || doc.getPath() == null || href.matches("(?i)[a-z][a-z0-9+.-]*:.*")) {
            return new Link(nz(href), null);
        }
        java.nio.file.Path target = doc.getPath().resolveSibling(href).normalize();
        return java.nio.file.Files.isRegularFile(target) ? new Link(href, () -> editorHost.openFileAtLine(target, 1))
                : new Link(I18n.t("InspectorPanel.xslt-missing-module", href), null);
    }

    /** The default readable port: the previous step's primary output, or what the container provides. */
    private Link defaultReadable(org.fxt.freexmltoolkit.service.XProcIndex index,
            org.fxt.freexmltoolkit.service.XProcIndex.Step step, List<org.fxt.freexmltoolkit.service.XProcIndex.Step> siblings) {
        if (step.order() > 0) {
            var previous = siblings.get(step.order() - 1);
            return localLink(previous.line(), previous.label() + " " + I18n.t("InspectorPanel.xproc-implicit"));
        }
        var container = index.step(step.container());
        if (container == null) {
            return new Link(I18n.t("InspectorPanel.xproc-default-readable"), null);
        }
        return switch (container.type()) {
            case "declare-step" -> index.declarations().stream()
                    .filter(d -> d.container() == container.id() && d.kind().equals("input") && d.primary())
                    .findFirst().or(() -> index.declarations().stream()
                            .filter(d -> d.container() == container.id() && d.kind().equals("input")).findFirst())
                    .map(d -> localLink(d.line(), I18n.t("InspectorPanel.xproc-pipeline-input", d.name())))
                    .orElse(new Link(I18n.t("InspectorPanel.xproc-no-input"), null));
            case "for-each" -> new Link(I18n.t("InspectorPanel.xproc-current-document"), null);
            case "viewport" -> new Link(I18n.t("InspectorPanel.xproc-current-part"), null);
            default -> new Link(I18n.t("InspectorPanel.xproc-container-input"), null);
        };
    }

    // ----- Schematron -------------------------------------------------------------------------

    private boolean schematronDocument() {
        return editorHost.getActiveDocument().map(d -> d.getFileType() == EditorFileType.SCHEMATRON).orElse(false);
    }

    private static boolean isSchematron(XmlElement el) {
        return org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.SchematronCatalog
                .isSchematronNamespace(el.getNamespaceURI());
    }

    /**
     * An attribute of a Schematron element: its description from the catalog as tooltip, {@code *}
     * for a required one, fixed values as a drop-down, and a warning when an expression does not
     * compile.
     */
    private InspectorKeyValueList.Entry<String> schematronAttributeEntry(XmlElement el, String name, String value) {
        if (name.equals("xmlns") || name.startsWith("xmlns:")) {
            return new InspectorKeyValueList.Entry<>(name, name, value);
        }
        var element = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.SchematronCatalog
                .element(el.getNamespaceURI(), el.getName()).orElse(null);
        // SQF attributes on Schematron elements are written with their prefix; the catalog names them sqf:…
        String catalogName = name.contains(":") && !name.startsWith("sqf:") ? "sqf:" + name.substring(name.indexOf(':') + 1) : name;
        var attr = element == null ? null
                : org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.SchematronCatalog.attribute(element, catalogName)
                        .orElse(null);
        String warning = schematronExpressionProblem(name, value);
        if (attr == null) {
            return new InspectorKeyValueList.Entry<>(name, name, value, false,
                    element == null ? null : I18n.t("InspectorPanel.schematron-unknown-attribute", el.getQualifiedName()),
                    element == null ? null : I18n.t("InspectorPanel.undeclared"), List.of(), warning);
        }
        return new InspectorKeyValueList.Entry<>(name, name, value, false, attr.description()
                + (attr.required() ? " · " + I18n.t("InspectorPanel.note-required") : ""),
                attr.required() ? "*" : null, attr.values(), warning);
    }

    /**
     * @return why an expression attribute does not compile, or {@code null}. A rule's context is an
     * XSLT pattern: forms that are no expressions (type patterns, {@code document-node(…)}) are not judged.
     */
    static String schematronExpressionProblem(String attribute, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        boolean context = "context".equals(attribute);
        if (!context && !org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.SchematronCatalog
                .EXPRESSION_ATTRIBUTES.contains(attribute) && !"path".equals(attribute) && !"subject".equals(attribute)) {
            return null;
        }
        if (context && (value.contains("document-node") || value.strip().startsWith("~") || value.contains(" ~"))) {
            return null;
        }
        return org.fxt.freexmltoolkit.debugger.ExpressionCheck.checkXPath(value);
    }

    /** DECLARED, NOT SET for a Schematron element: its attributes from the catalog, required ones first. */
    private void fillSchematronMissingAttributes(XmlElement el) {
        missingAttrPane.getChildren().clear();
        var element = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.SchematronCatalog
                .element(el.getNamespaceURI(), el.getName());
        if (element.isPresent()) {
            java.util.Set<String> present = new java.util.HashSet<>();
            el.getAttributes().keySet().forEach(k -> present.add(k.contains(":") && !k.startsWith("xmlns")
                    ? "sqf:" + k.substring(k.indexOf(':') + 1) : k));
            var missing = new ArrayList<>(element.get().attributes().stream().filter(a -> !present.contains(a.name())).toList());
            missing.sort(java.util.Comparator.comparing(a -> !a.required()));
            for (var attr : missing) {
                if (attr.name().startsWith("sqf:")) {
                    continue; // the SQF prefix may not be declared: added in the text
                }
                Button chip = new Button("+ " + attr.name() + (attr.required() ? " *" : ""));
                chip.getStyleClass().add("fxt-inspector-chip");
                if (attr.required()) {
                    chip.getStyleClass().add("fxt-inspector-chip-required");
                }
                chip.setTooltip(new javafx.scene.control.Tooltip(attr.description()));
                String initial = attr.values().isEmpty() ? "" : attr.values().get(0);
                chip.setOnAction(e -> editorHost.setActiveXmlAttribute(attr.name(), initial));
                missingAttrPane.getChildren().add(chip);
            }
        }
        show(missingAttrBox, !missingAttrPane.getChildren().isEmpty());
    }

    /** DOCUMENTATION: a description from a catalog. */
    private void showDescription(String description) {
        xmlSchemaDocValue.getStyleClass().remove("fxt-inspector-doc-empty");
        xmlSchemaDocValue.setText(description);
        show(xmlSchemaDocValue, true);
        show(docBox, false);
        updateDocSectionVisibility();
    }

    /**
     * VALUE of an assertion / report / diagnostic: its message as text with {@code {xpath}} for
     * {@code sch:value-of} and {@code {name()}} for {@code sch:name}; read-only (with a note) when
     * it has other markup.
     */
    private void showMessage(XmlElement el) {
        var message = SchematronMessage.of(el);
        messageMode = message.editable();
        xmlTextLabel.setText(I18n.t("InspectorPanel.schematron-message"));
        show(xmlTextLabel, true);
        xmlTextArea.setText(message.text());
        xmlTextArea.setEditable(message.editable());
        show(xmlTextBox, true);
        if (!message.editable()) {
            childContentHint.setText(I18n.t("InspectorPanel.schematron-message-markup"));
            show(childContentHint, true);
        }
        checkMessageNow();
    }

    /** The {@code {…}} parts of the message must compile. */
    private void checkMessageNow() {
        if (!messageMode) {
            return;
        }
        String problem = null;
        try {
            SchematronMessage.nodes(xmlTextArea.getText(), "sch",
                    org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.SchematronCatalog.ISO_NAMESPACE);
            for (String expression : SchematronMessage.expressions(xmlTextArea.getText())) {
                problem = org.fxt.freexmltoolkit.debugger.ExpressionCheck.checkXPath(expression);
                if (problem != null) {
                    break;
                }
            }
        } catch (IllegalArgumentException e) {
            problem = e.getMessage();
        }
        if (problem != null) {
            showValueCheck(false, problem);
        } else {
            show(valueCheckBox, false);
        }
        updateValueSections();
    }

    /** Saves the edited message as the element's content (one undo step). */
    private void commitMessage(XmlElement el) {
        String text = xmlTextArea.getText();
        if (text.equals(SchematronMessage.of(el).text())) {
            return;
        }
        try {
            editorHost.replaceActiveXmlChildren(SchematronMessage.nodes(text, el.getNamespacePrefix(), el.getNamespaceURI()));
        } catch (IllegalArgumentException e) {
            showValueCheck(false, e.getMessage());
            updateValueSections();
        }
    }

    /** SCHEMATRON section: what the element is connected to in the schema, each a link to its line. */
    private void showSchematronConnections(XmlElement el) {
        xsltBox.getChildren().clear();
        String text = editorHost.getActiveViewText().orElse(null);
        if (text == null || text.length() > 4 * 1024 * 1024 || !isSchematron(el)) {
            show(xsltSection, false);
            return;
        }
        var index = org.fxt.freexmltoolkit.service.SchematronIndex.of(text);
        int[] lines = editorHost.activeXmlElementStartTagLines();
        int line = lines == null ? -1 : lines[1];
        var attrs = el.getAttributes();
        String id = attrs.get("id");
        boolean sqf = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.SchematronCatalog.SQF_NAMESPACE
                .equals(el.getNamespaceURI());
        String key = sqf ? "sqf:" + el.getName() : el.getName();
        switch (key) {
            case "rule" -> {
                var self = index.rules().stream().filter(r -> r.line() == line).findFirst().orElse(null);
                if (self != null) {
                    xsltRow("InspectorPanel.schematron-pattern", self.pattern() == null ? I18n.t("InspectorPanel.schematron-unnamed") : self.pattern());
                    var same = index.rules().stream().filter(r -> r.patternLine() == self.patternLine()
                            && r.context().equals(self.context()) && r.line() != line).toList();
                    // in a group (ISO Schematron 2025) every rule fires: the same context is no shadowing
                    if (!same.isEmpty() && !self.inGroup()) {
                        xsltLinks("InspectorPanel.schematron-same-context", same.stream()
                                .map(r -> localLink(r.line(), "context=\"" + r.context() + "\"")).toList(), true);
                        Label note = new Label(I18n.t("InspectorPanel.schematron-same-context-note"));
                        note.getStyleClass().add("fxt-inspector-hint");
                        note.setWrapText(true);
                        xsltBox.getChildren().add(note);
                    }
                    if (self.pattern() != null) {
                        phases(index, self.pattern());
                    }
                }
                fixesAndDiagnostics(index, attrs);
            }
            case "assert", "report" -> fixesAndDiagnostics(index, attrs);
            case "pattern", "group" -> {
                xsltRow("InspectorPanel.schematron-rules", Long.toString(index.rules().stream()
                        .filter(r -> r.patternLine() == line).count()));
                String isA = attrs.get("is-a");
                if (isA != null) {
                    xsltLinks("InspectorPanel.schematron-abstract-pattern", index.declarations("pattern", isA.trim()).stream()
                            .map(d -> localLink(d.line(), "pattern id=\"" + d.name() + "\"")).toList(), false);
                }
                if (id != null && "true".equals(attrs.get("abstract"))) {
                    xsltLinks("InspectorPanel.xslt-used-by", index.references("is-a", id).stream()
                            .map(r -> localLink(r.line(), "is-a=\"" + id + "\"")).toList(), false);
                }
                if (id != null) {
                    phases(index, id);
                }
            }
            case "phase" -> {
                if (id != null) {
                    if (id.equals(index.defaultPhase())) {
                        xsltRow("InspectorPanel.schematron-default-phase", I18n.t("InspectorPanel.json-yes"));
                    }
                    xsltLinks("InspectorPanel.schematron-active-patterns", index.declarations("pattern").stream()
                            .filter(d -> index.references("active", d.name()).stream().anyMatch(r -> id.equals(r.owner())))
                            .map(d -> localLink(d.line(), "pattern id=\"" + d.name() + "\"")).toList(), false);
                }
            }
            case "active" -> {
                String pattern = attrs.get("pattern");
                if (pattern != null) {
                    xsltLinks("InspectorPanel.schematron-pattern", index.declarations("pattern", pattern.trim()).stream()
                            .map(d -> localLink(d.line(), "pattern id=\"" + d.name() + "\"")).toList(), false);
                }
            }
            case "let" -> {
                String name = attrs.get("name");
                if (name != null) {
                    boolean global = el.getParent() instanceof XmlElement parent && isSchematron(parent)
                            && java.util.Set.of("schema", "phase").contains(parent.getName());
                    int[] scope = global ? null : editorHost.activeXmlElementScopeLines();
                    xsltLinks("InspectorPanel.xslt-used-by", index.references("variable", name).stream()
                            .filter(r -> global || (scope != null && r.line() >= line && r.line() <= scope[1]))
                            .map(r -> localLink(r.line(), "$" + name)).toList(), false);
                }
            }
            case "ns" -> {
                String prefix = attrs.get("prefix");
                if (prefix != null) {
                    var uses = index.references("prefix", prefix);
                    xsltLinks("InspectorPanel.xslt-used-by", uses.stream().limit(12)
                            .map(r -> localLink(r.line(), prefix + ":")).toList(), false);
                }
            }
            case "diagnostic" -> {
                if (id != null) {
                    xsltLinks("InspectorPanel.xslt-used-by", index.references("diagnostic", id).stream()
                            .map(r -> localLink(r.line(), "diagnostics=\"" + id + "\"")).toList(), false);
                }
            }
            case "sqf:fix" -> {
                if (id != null) {
                    xsltLinks("InspectorPanel.xslt-used-by", index.references("fix", id).stream()
                            .map(r -> localLink(r.line(), "sqf:fix=\"" + id + "\"")).toList(), false);
                }
            }
            case "schema" -> {
                String phase = index.defaultPhase();
                if (phase != null && !"#ALL".equals(phase)) {
                    xsltLinks("InspectorPanel.schematron-default-phase", index.declarations("phase", phase).stream()
                            .map(d -> localLink(d.line(), "phase id=\"" + phase + "\"")).toList(), false);
                }
                xsltRow("InspectorPanel.schematron-rules", Integer.toString(index.rules().size()));
            }
            case "include", "extends" -> {
                String href = attrs.get("href");
                var doc = editorHost.getActiveDocument().orElse(null);
                if (href != null && doc != null && doc.getPath() != null) {
                    java.nio.file.Path target = doc.getPath().resolveSibling(href).normalize();
                    boolean exists = java.nio.file.Files.isRegularFile(target);
                    xsltBox.getChildren().add(linkRow(I18n.t(exists ? "InspectorPanel.xslt-open-module"
                            : "InspectorPanel.xslt-missing-module", target.getFileName()), exists
                            ? () -> editorHost.openFileAtLine(target, 1) : null));
                }
            }
            default -> {
                // nothing connected
            }
        }
        show(xsltSection, !xsltBox.getChildren().isEmpty());
    }

    /** The Quick Fixes ({@code sqf:fix}) and diagnostics an assertion, report or rule names. */
    private void fixesAndDiagnostics(org.fxt.freexmltoolkit.service.SchematronIndex index, Map<String, String> attrs) {
        for (var entry : attrs.entrySet()) {
            boolean fix = entry.getKey().endsWith(":fix");
            boolean diagnostics = entry.getKey().equals("diagnostics");
            if (!fix && !diagnostics) {
                continue;
            }
            List<Link> links = new ArrayList<>();
            for (String ref : entry.getValue().trim().split("\\s+")) {
                if (ref.isEmpty()) {
                    continue;
                }
                var found = index.declarations(fix ? "fix" : "diagnostic", ref);
                links.add(found.isEmpty() ? new Link(I18n.t("InspectorPanel.schematron-missing", ref), null)
                        : localLink(found.get(0).line(), (fix ? "sqf:fix id=\"" : "diagnostic id=\"") + ref + "\""));
            }
            xsltLinks(fix ? "InspectorPanel.schematron-fixes" : "InspectorPanel.schematron-diagnostics", links, false);
        }
    }

    /** The phases a pattern is active in (every phase lists it, or none names it). */
    private void phases(org.fxt.freexmltoolkit.service.SchematronIndex index, String pattern) {
        if (index.declarations("phase").isEmpty()) {
            return;
        }
        var in = index.references("active", pattern);
        if (in.isEmpty()) {
            xsltRow("InspectorPanel.schematron-phases", I18n.t("InspectorPanel.schematron-no-phase"));
            return;
        }
        xsltLinks("InspectorPanel.schematron-phases", in.stream().map(r -> localLink(r.line(), "phase " + r.owner())).toList(), false);
    }

    /** A link to a line of the active document. */
    private Link localLink(int line, String what) {
        return new Link(what + " · " + I18n.t("InspectorPanel.xslt-line", line), () -> editorHost.goToLine(line, 0));
    }

    // ----- XSLT ------------------------------------------------------------------------------

    private boolean xsltDocument() {
        return editorHost.getActiveDocument().map(d -> d.getFileType() == EditorFileType.XSLT).orElse(false);
    }

    private static boolean isXsl(XmlElement el) {
        return org.fxt.freexmltoolkit.service.xslt.StylesheetIndex.XSLT_NAMESPACE.equals(el.getNamespaceURI());
    }

    /** Attributes whose value is an XPath expression. */
    private static final java.util.Set<String> XPATH_ATTRIBUTES = java.util.Set.of("select", "test", "group-by",
            "group-adjacent", "use", "value", "xpath", "context-item", "initial-value", "with-params");

    /** Attributes of XSLT instructions that are attribute value templates. */
    private static final Map<String, java.util.Set<String>> AVT_ATTRIBUTES = Map.of(
            "element", java.util.Set.of("name", "namespace"),
            "attribute", java.util.Set.of("name", "namespace", "separator"),
            "processing-instruction", java.util.Set.of("name"),
            "namespace", java.util.Set.of("name"),
            "result-document", java.util.Set.of("href", "format", "method"),
            "sort", java.util.Set.of("order", "lang", "data-type", "case-order", "collation", "stable"),
            "number", java.util.Set.of("format", "lang", "letter-value", "ordinal", "grouping-separator", "grouping-size"),
            "message", java.util.Set.of("terminate", "error-code"),
            "assert", java.util.Set.of("error-code"));

    /**
     * An attribute of an XSLT instruction: its description from the XSLT 3.0 catalog as tooltip,
     * {@code *} for a required one, fixed values as a drop-down, and a warning when an XPath
     * expression or value template does not compile.
     */
    private InspectorKeyValueList.Entry<String> xsltAttributeEntry(XmlElement el, String name, String value) {
        if (name.contains(":") || name.equals("xmlns")) {
            return new InspectorKeyValueList.Entry<>(name, name, value);
        }
        var attr = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XsltElementCatalog
                .attribute(el.getName(), name).orElse(null);
        String warning = expressionProblem(el.getName(), name, value);
        if (attr == null) {
            return new InspectorKeyValueList.Entry<>(name, name, value, false,
                    I18n.t("InspectorPanel.xslt-unknown-attribute", el.getQualifiedName()), I18n.t("InspectorPanel.undeclared"),
                    List.of(), warning);
        }
        return new InspectorKeyValueList.Entry<>(name, name, value, false, attr.description()
                + (attr.required() ? " · " + I18n.t("InspectorPanel.note-required") : ""),
                attr.required() ? "*" : null, attr.values(), warning);
    }

    /** An attribute of a literal result element: a value template whose {@code {…}} parts must compile. */
    private InspectorKeyValueList.Entry<String> literalAttributeEntry(String name, String value) {
        if (name.equals("xmlns") || name.startsWith("xmlns:")) {
            return new InspectorKeyValueList.Entry<>(name, name, value);
        }
        String warning = value != null && value.indexOf('{') >= 0
                ? org.fxt.freexmltoolkit.debugger.ExpressionCheck.checkLogMessage(value) : null;
        return new InspectorKeyValueList.Entry<>(name, name, value, false, null, null, List.of(), warning);
    }

    /** @return why an XPath attribute or value template of an XSLT instruction does not compile, or {@code null} */
    static String expressionProblem(String instruction, String attribute, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (XPATH_ATTRIBUTES.contains(attribute)) {
            return org.fxt.freexmltoolkit.debugger.ExpressionCheck.checkXPath(value);
        }
        if (AVT_ATTRIBUTES.getOrDefault(instruction, java.util.Set.of()).contains(attribute) && value.indexOf('{') >= 0) {
            return org.fxt.freexmltoolkit.debugger.ExpressionCheck.checkLogMessage(value);
        }
        return null;
    }

    /** DECLARED, NOT SET for an XSLT instruction: its own attributes from the catalog, required ones first. */
    private void fillXsltMissingAttributes(XmlElement el) {
        missingAttrPane.getChildren().clear();
        var element = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XsltElementCatalog.element(el.getName());
        if (element.isPresent()) {
            java.util.Set<String> present = el.getAttributes().keySet();
            List<org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XsltElementCatalog.XsltAttribute> missing =
                    new ArrayList<>(element.get().attributes().stream().filter(a -> !present.contains(a.name())).toList());
            missing.sort(java.util.Comparator.comparing(a -> !a.required()));
            for (var attr : missing) {
                Button chip = new Button("+ " + attr.name() + (attr.required() ? " *" : ""));
                chip.getStyleClass().add("fxt-inspector-chip");
                if (attr.required()) {
                    chip.getStyleClass().add("fxt-inspector-chip-required");
                }
                chip.setTooltip(new javafx.scene.control.Tooltip(attr.description()));
                String initial = attr.values().isEmpty() ? "" : attr.values().get(0);
                chip.setOnAction(e -> editorHost.setActiveXmlAttribute(attr.name(), initial));
                missingAttrPane.getChildren().add(chip);
            }
        }
        show(missingAttrBox, !missingAttrPane.getChildren().isEmpty());
    }

    /** DOCUMENTATION of an XSLT instruction: what it does, from the XSLT 3.0 catalog. */
    private void showXsltDescription(XmlElement el) {
        var element = org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XsltElementCatalog.element(el.getName());
        xmlSchemaDocValue.getStyleClass().remove("fxt-inspector-doc-empty");
        xmlSchemaDocValue.setText(element.map(e -> e.description()).orElse(I18n.t("InspectorPanel.xslt-unknown-instruction")));
        show(xmlSchemaDocValue, true);
        show(docBox, false);
        updateDocSectionVisibility();
    }

    /**
     * XSLT section: scans the stylesheet and its modules off the FX thread and shows what the
     * selected instruction is connected to.
     */
    private void loadXsltConnections(XmlElement el) {
        var doc = editorHost.getActiveDocument().orElse(null);
        String text = editorHost.getActiveViewText().orElse(null);
        if (doc == null || text == null || text.length() > 4 * 1024 * 1024) {
            return;
        }
        java.nio.file.Path file = doc.getPath();
        String mainPath = file == null ? "(unsaved)" : org.fxt.freexmltoolkit.debugger.SourceLocations.normalize(file.toString());
        int request = ++xsltRequest;
        int[] lines = editorHost.activeXmlElementStartTagLines();
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            Map<String, String> modules = new java.util.LinkedHashMap<>();
            modules.put(mainPath, text);
            if (file != null) {
                for (String module : org.fxt.freexmltoolkit.debugger.StylesheetModules.resolve(file)) {
                    try {
                        modules.put(module, java.nio.file.Files.readString(java.nio.file.Path.of(module)));
                    } catch (Exception e) {
                        // an unreadable module contributes nothing
                    }
                }
            }
            var index = org.fxt.freexmltoolkit.service.xslt.StylesheetIndex.of(modules);
            javafx.application.Platform.runLater(() -> {
                if (request == xsltRequest && el == currentXmlNode) {
                    showXsltConnections(el, index, mainPath, file, lines);
                }
            });
        });
    }

    private void showXsltConnections(XmlElement el, org.fxt.freexmltoolkit.service.xslt.StylesheetIndex index,
            String mainPath, java.nio.file.Path file, int[] lines) {
        xsltBox.getChildren().clear();
        var attrs = el.getAttributes();
        String name = attrs.get("name");
        if (isXsl(el)) {
            switch (el.getName()) {
                case "template" -> {
                    String match = attrs.get("match");
                    String mode = attrs.get("mode");
                    if (match != null) {
                        xsltRow("InspectorPanel.xslt-mode", mode == null || mode.isBlank() ? "#default" : mode);
                        String priority = attrs.get("priority");
                        xsltRow("InspectorPanel.xslt-priority", priority != null && !priority.isBlank() ? priority
                                : I18n.t("InspectorPanel.xslt-default-priority", defaultPriorities(match)));
                        List<String> modes = mode == null || mode.isBlank() ? List.of("#default") : List.of(mode.trim().split("\\s+"));
                        var same = index.templates().stream().filter(t -> match.equals(t.match())
                                        && t.modes().stream().anyMatch(modes::contains) && !isAt(t.at(), mainPath, lines))
                                .toList();
                        if (!same.isEmpty()) {
                            xsltLinks("InspectorPanel.xslt-same-match", same.stream()
                                    .map(t -> link(t.at(), "match=\"" + t.match() + "\"", file, mainPath)).toList(), true);
                        }
                        int inMode = modes.stream().mapToInt(m -> index.rulesInMode(m).size()).sum();
                        xsltRow("InspectorPanel.xslt-rules-in-mode", Integer.toString(inMode));
                    }
                    if (name != null) {
                        xsltLinks("InspectorPanel.xslt-called-by", index.references("call-template", name).stream()
                                .map(r -> link(r.at(), "call-template", file, mainPath)).toList(), false);
                    }
                }
                case "call-template" -> {
                    if (name != null) {
                        xsltLinks("InspectorPanel.xslt-target", index.namedTemplates(name).stream()
                                .map(t -> link(t.at(), "template name=\"" + name + "\"", file, mainPath)).toList(), false);
                    }
                }
                case "apply-templates" -> {
                    String mode = attrs.get("mode");
                    String m = mode == null || mode.isBlank() ? "#default" : mode.trim();
                    xsltRow("InspectorPanel.xslt-mode", m);
                    var rules = index.rulesInMode(m);
                    xsltLinks("InspectorPanel.xslt-rules", rules.stream().limit(12)
                            .map(t -> link(t.at(), "match=\"" + t.match() + "\"", file, mainPath)).toList(), false);
                }
                case "function" -> {
                    if (name != null) {
                        xsltLinks("InspectorPanel.xslt-called-by", index.references("function", name).stream()
                                .map(r -> link(r.at(), name + "(…)", file, mainPath)).toList(), false);
                    }
                }
                case "key" -> {
                    if (name != null) {
                        xsltLinks("InspectorPanel.xslt-used-by", index.references("key", name).stream()
                                .map(r -> link(r.at(), "key('" + name + "', …)", file, mainPath)).toList(), false);
                    }
                }
                case "mode" -> {
                    if (name != null) {
                        xsltRow("InspectorPanel.xslt-rules-in-mode", Integer.toString(index.rulesInMode(name).size()));
                    }
                }
                case "variable", "param" -> {
                    if (name != null) {
                        boolean global = el.getParent() instanceof XmlElement parent && isXsl(parent)
                                && java.util.Set.of("stylesheet", "transform", "package").contains(parent.getName());
                        int[] scope = global ? null : editorHost.activeXmlElementScopeLines();
                        var uses = index.references("variable", name).stream()
                                .filter(r -> global || (mainPath.equals(r.at().path()) && scope != null
                                        && r.at().line() >= (lines == null ? scope[0] : lines[0]) && r.at().line() <= scope[1]))
                                .toList();
                        xsltLinks("InspectorPanel.xslt-used-by", uses.stream()
                                .map(r -> link(r.at(), "$" + name, file, mainPath)).toList(), false);
                    }
                }
                case "include", "import" -> {
                    String href = attrs.get("href");
                    if (href != null && file != null) {
                        java.nio.file.Path target = file.resolveSibling(href).normalize();
                        boolean exists = java.nio.file.Files.isRegularFile(target);
                        xsltBox.getChildren().add(linkRow(I18n.t(exists ? "InspectorPanel.xslt-open-module"
                                : "InspectorPanel.xslt-missing-module", target.getFileName()), exists
                                ? () -> editorHost.openFileAtLine(target, 1) : null));
                    }
                }
                default -> {
                    // no connections to show
                }
            }
        }
        show(xsltSection, !xsltBox.getChildren().isEmpty());
    }

    /** "0.5" or, for a union, the priority of each alternative ("0 | 0.5"). */
    private static String defaultPriorities(String match) {
        return String.join(" | ", org.fxt.freexmltoolkit.debugger.TemplateRules.alternatives(match).stream()
                .map(a -> {
                    double p = org.fxt.freexmltoolkit.debugger.TemplateRules.defaultPriority(a);
                    return p == Math.rint(p) ? Long.toString((long) p) : Double.toString(p);
                }).toList());
    }

    private static boolean isAt(org.fxt.freexmltoolkit.service.xslt.StylesheetIndex.Location at, String mainPath, int[] lines) {
        return lines != null && mainPath.equals(at.path()) && at.line() >= lines[0] && at.line() <= lines[1];
    }

    private record Link(String text, Runnable open) {
    }

    /** A link to a place: "line 12" in this file, "other.xsl:12" in a module. */
    private Link link(org.fxt.freexmltoolkit.service.xslt.StylesheetIndex.Location at, String what,
            java.nio.file.Path file, String mainPath) {
        boolean here = mainPath.equals(at.path());
        String where = here ? I18n.t("InspectorPanel.xslt-line", at.line())
                : java.nio.file.Path.of(at.path()).getFileName() + ":" + at.line();
        Runnable open = here ? () -> editorHost.goToLine(at.line(), 0)
                : () -> editorHost.openFileAtLine(java.nio.file.Path.of(at.path()), at.line());
        return new Link(what + " · " + where, open);
    }

    private void xsltRow(String labelKey, String value) {
        Label key = new Label(labelKey.startsWith("InspectorPanel.") ? I18n.t(labelKey) : labelKey);
        key.getStyleClass().add("fxt-inspector-key");
        key.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        Label val = new Label(value);
        val.getStyleClass().addAll("fxt-inspector-value", "fxt-inspector-mono");
        val.setMaxWidth(Double.MAX_VALUE);
        val.setWrapText(true);
        val.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        HBox.setHgrow(val, javafx.scene.layout.Priority.ALWAYS);
        HBox row = new HBox(key, val);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        row.getStyleClass().add("fxt-inspector-row");
        xsltBox.getChildren().add(row);
    }

    /** A sublabel with a count and the links below it; {@code warn} marks a list that signals a conflict. */
    private void xsltLinks(String labelKey, List<Link> links, boolean warn) {
        String label = labelKey.startsWith("InspectorPanel.") ? I18n.t(labelKey) : labelKey;
        Label title = new Label(label + " (" + links.size() + ")");
        title.getStyleClass().add("fxt-inspector-sublabel");
        xsltBox.getChildren().add(title);
        if (links.isEmpty()) {
            Label none = new Label(I18n.t("InspectorPanel.none"));
            none.getStyleClass().add("fxt-inspector-chip-none");
            xsltBox.getChildren().add(none);
            return;
        }
        addLinkRows(links, 0, LINK_ROWS_SHOWN, warn, xsltBox.getChildren().size());
    }

    /** Links shown at first per list; a document with thousands of declarations would stall the UI. */
    static final int LINK_ROWS_SHOWN = 50;
    /** Links added by each click on "show more". */
    static final int LINK_ROWS_MORE = 200;

    /**
     * Adds the rows of {@code links} from {@code from} on (at most {@code count}) at {@code at} in the
     * connections box, then a "show more" row for the rest.
     */
    private void addLinkRows(List<Link> links, int from, int count, boolean warn, int at) {
        int to = Math.min(links.size(), from + count);
        List<Node> rows = new java.util.ArrayList<>(to - from + 1);
        for (Link link : links.subList(from, to)) {
            HBox row = linkRow(link.text(), link.open());
            if (warn) {
                row.getStyleClass().add("fxt-inspector-xslt-conflict");
            }
            rows.add(row);
        }
        if (to < links.size()) {
            Label more = new Label(I18n.t("InspectorPanel.show-more-links", links.size() - to));
            more.getStyleClass().addAll("fxt-inspector-usage-row", "fxt-inspector-usage-link", "fxt-inspector-show-more");
            more.setOnMouseClicked(e -> {
                int index = xsltBox.getChildren().indexOf(more);
                if (index >= 0) {
                    xsltBox.getChildren().remove(index);
                    addLinkRows(links, to, LINK_ROWS_MORE, warn, index);
                }
            });
            rows.add(more);
        }
        xsltBox.getChildren().addAll(Math.min(at, xsltBox.getChildren().size()), rows);
    }

    private HBox linkRow(String text, Runnable open) {
        IconifyIcon icon = new IconifyIcon(open == null ? "bi-exclamation-triangle" : open == PLAIN ? "bi-link-45deg"
                : "bi-box-arrow-up-right");
        icon.setIconSize(12);
        icon.getStyleClass().add("fxt-inspector-usage-icon");
        Label label = new Label(text);
        label.getStyleClass().add("fxt-inspector-usage-name");
        label.setMinWidth(0);
        HBox row = new HBox(8, icon, label);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        row.getStyleClass().add("fxt-inspector-usage-row");
        if (open != null && open != PLAIN) {
            row.getStyleClass().add("fxt-inspector-usage-link");
            row.setOnMouseClicked(e -> open.run());
        }
        return row;
    }

    /** @return the texts of the XSLT section's labels (tests) */
    public List<String> getXsltTexts() {
        List<String> texts = new ArrayList<>();
        java.util.ArrayDeque<Node> todo = new java.util.ArrayDeque<>(xsltBox.getChildren());
        while (!todo.isEmpty()) {
            Node n = todo.pop();
            if (n instanceof Label l) {
                texts.add(l.getText());
            } else if (n instanceof javafx.scene.Parent p) {
                List<Node> kids = new ArrayList<>(p.getChildrenUnmodifiable());
                java.util.Collections.reverse(kids);
                kids.forEach(todo::push); // depth first, in order
            }
        }
        return texts;
    }

    // ----- DEBUG: the breakpoint on the node's line and the last run's coverage -----------------

    private void populateDebug() {
        int[] lines = editorHost.activeXmlElementStartTagLines();
        if (lines == null) {
            debugBox.getChildren().clear();
            show(debugSection, false);
            return;
        }
        populateDebug(lines[0], lines[1]);
    }

    /**
     * DEBUG for a line: its breakpoint (toggle, enabled, condition) and how often the last run
     * passed {@code coverageLine}; hidden when the tab has no breakpoint gutter.
     */
    private void populateDebug(int line, int coverageLine) {
        debugBox.getChildren().clear();
        var info = editorHost.activeLineDebugInfo(line);
        if (info == null) {
            show(debugSection, false);
            return;
        }
        var breakpoint = info.breakpoint();
        CheckBox toggle = new CheckBox(I18n.t("InspectorPanel.debug-breakpoint", line));
        toggle.setId("inspector-debug-breakpoint");
        toggle.getStyleClass().add("fxt-inspector-check-box");
        toggle.setSelected(breakpoint != null);
        toggle.selectedProperty().addListener((o, was, isNow) -> {
            if (!updating) {
                editorHost.toggleActiveBreakpoint(line);
                debounce.playFromStart();
            }
        });
        debugBox.getChildren().add(toggle);
        if (breakpoint != null) {
            CheckBox enabled = new CheckBox(I18n.t("InspectorPanel.debug-enabled"));
            enabled.getStyleClass().add("fxt-inspector-check-box");
            enabled.setSelected(breakpoint.enabled());
            enabled.selectedProperty().addListener((o, was, isNow) -> {
                if (!updating) {
                    editorHost.updateActiveBreakpoint(line, bp -> bp.withEnabled(isNow));
                }
            });
            TextField condition = new TextField(breakpoint.condition() == null ? "" : breakpoint.condition());
            condition.setId("inspector-debug-condition");
            condition.setPromptText(I18n.t("InspectorPanel.debug-condition-prompt"));
            String original = condition.getText();
            Label conditionProblem = new Label();
            conditionProblem.getStyleClass().add("fxt-inspector-hint");
            conditionProblem.setWrapText(true);
            show(conditionProblem, false);
            commitOnEnterAndBlur(condition, () -> {
                String text = condition.getText().trim();
                String problem = org.fxt.freexmltoolkit.debugger.ExpressionCheck.checkXPath(text);
                conditionProblem.setText(problem == null ? "" : problem);
                show(conditionProblem, problem != null);
                if (problem == null && !text.equals(original.trim())) {
                    editorHost.updateActiveBreakpoint(line, bp -> bp.withCondition(text.isEmpty() ? null : text));
                }
            });
            debugBox.getChildren().addAll(enabled, row("InspectorPanel.debug-condition", condition), conditionProblem);
        }
        var coverage = editorHost.activeLineDebugInfo(coverageLine);
        String ran = coverage == null ? null
                : coverage.coverageCount() > 0 ? I18n.t("InspectorPanel.debug-ran", coverage.coverageCount())
                : coverage.neverRan() ? I18n.t("InspectorPanel.debug-never-ran")
                : info.notReachedInLastRun() ? I18n.t("InspectorPanel.debug-not-reached") : null;
        if (ran != null) {
            Label coverageLabel = new Label(ran);
            coverageLabel.setId("inspector-debug-coverage");
            coverageLabel.getStyleClass().add("fxt-inspector-hint");
            debugBox.getChildren().add(coverageLabel);
        }
        show(debugSection, true);
    }

    /** @return whether the DEBUG section's breakpoint box is ticked, or {@code null} without it (tests) */
    public Boolean getDebugBreakpointState() {
        return debugBox.getChildren().stream().filter(n -> "inspector-debug-breakpoint".equals(n.getId()))
                .map(n -> ((CheckBox) n).isSelected()).findFirst().orElse(null);
    }

    /** Ticks the DEBUG section's breakpoint box as the user would (tests). */
    void toggleDebugBreakpointForTest() {
        debugBox.getChildren().stream().filter(n -> "inspector-debug-breakpoint".equals(n.getId()))
                .map(n -> (CheckBox) n).findFirst().ifPresent(c -> c.setSelected(!c.isSelected()));
    }

    /**
     * The positional XPath with each element's qualified name ({@code /xsl:stylesheet/xsl:template[2]}):
     * what the document says, unlike the prefix-free lookup path the schema uses.
     */
    static String qualifiedXPath(XmlNode node) {
        StringBuilder xpath = new StringBuilder();
        for (XmlNode current = node; current instanceof XmlElement el; current = current.getParent()) {
            String name = el.getQualifiedName();
            String step = "/" + name;
            if (el.getParent() instanceof XmlElement parent) {
                List<XmlElement> same = parent.getChildElements().stream().filter(c -> name.equals(c.getQualifiedName())).toList();
                if (same.size() > 1) {
                    step += "[" + (same.indexOf(el) + 1) + "]";
                }
            }
            xpath.insert(0, step);
        }
        return xpath.length() == 0 ? "/" : xpath.toString();
    }

    /**
     * An attribute row; with a bound schema it carries the declared type as a badge ("*" marks a
     * required one), the enumeration as value choices and type/default/docs in the tooltip.
     */
    private InspectorKeyValueList.Entry<String> attributeEntry(String xpath, String name, String value,
            boolean schemaBound) {
        // Namespace declarations and xsi:* are never declared by the instance schema.
        if (!schemaBound || name.equals("xmlns") || name.startsWith("xmlns:") || name.startsWith("xsi:")) {
            return new InspectorKeyValueList.Entry<>(name, name, value);
        }
        var attr = editorHost.resolveActiveXmlAttributeInfo(xpath, localName(name)).orElse(null);
        if (attr == null) {
            return new InspectorKeyValueList.Entry<>(name, name, value, false, I18n.t("InspectorPanel.not-declared-in-the-schema"),
                    I18n.t("InspectorPanel.undeclared"), List.of());
        }
        String type = attr.typeName() == null || attr.typeName().isBlank() ? "" : attr.typeName();
        String badge = (type + (attr.isRequired() ? " *" : "")).trim();
        List<String> notes = new ArrayList<>();
        notes.add(attr.isRequired() ? I18n.t("InspectorPanel.note-required") : I18n.t("InspectorPanel.note-optional"));
        if (!type.isEmpty()) {
            notes.add(I18n.t("InspectorPanel.note-type", type));
        }
        if (attr.defaultValue() != null && !attr.defaultValue().isBlank()) {
            notes.add(I18n.t("InspectorPanel.note-default", attr.defaultValue()));
        }
        if (attr.fixedValue() != null && !attr.fixedValue().isBlank()) {
            notes.add(I18n.t("InspectorPanel.note-fixed", attr.fixedValue()));
        }
        if (attr.documentation() != null && !attr.documentation().isBlank()) {
            notes.add(htmlToPlainText(attr.documentation()).trim());
        }
        List<String> choices = attr.hasEnumeration() ? attr.enumerationValues()
                : attr.xsdType() == org.fxt.freexmltoolkit.controls.v2.xmleditor.schema.XmlSchemaProvider.XsdType.BOOLEAN
                        ? List.of("true", "false") : List.of();
        // Does the value fit the declared type? A misfit gets a warning icon with the message.
        String warning = editorHost.validateActiveXmlAttributeValue(xpath, localName(name), value == null ? "" : value)
                .filter(r -> r.errorMessage() != null && !r.errorMessage().isBlank())
                .map(org.fxt.freexmltoolkit.controls.v2.xmleditor.schema.XmlSchemaProvider.ValidationResult::errorMessage)
                .orElse(null);
        return new InspectorKeyValueList.Entry<>(name, name, value, false, String.join(" · ", notes), badge,
                choices, warning);
    }

    /** Chips for attributes the schema declares but the element does not set (required ones marked). */
    private void fillMissingAttributes(XmlElement el, String xpath) {
        missingAttrPane.getChildren().clear();
        java.util.Set<String> present = new java.util.HashSet<>();
        el.getAttributes().keySet().forEach(k -> present.add(localName(k)));
        for (String declared : editorHost.resolveActiveXmlValidAttributes(xpath)) {
            String local = localName(declared);
            if (local.isBlank() || present.contains(local)) {
                continue;
            }
            var attr = editorHost.resolveActiveXmlAttributeInfo(xpath, local).orElse(null);
            boolean required = attr != null && attr.isRequired();
            String initial = attr == null ? "" : attr.fixedValue() != null && !attr.fixedValue().isBlank()
                    ? attr.fixedValue() : attr.defaultValue() != null ? attr.defaultValue() : "";
            javafx.scene.control.Button chip = new javafx.scene.control.Button("+ " + local + (required ? " *" : ""));
            chip.getStyleClass().add("fxt-inspector-chip");
            if (required) {
                chip.getStyleClass().add("fxt-inspector-chip-required");
            }
            chip.setTooltip(new javafx.scene.control.Tooltip(initial.isEmpty()
                    ? I18n.t(required ? "InspectorPanel.required-attribute-click" : "InspectorPanel.optional-attribute-click")
                    : I18n.t(required ? "InspectorPanel.required-attribute-click-with" : "InspectorPanel.optional-attribute-click-with",
                            initial)));
            chip.setOnAction(e -> editorHost.setActiveXmlAttribute(local, initial));
            missingAttrPane.getChildren().add(chip);
        }
        show(missingAttrBox, !missingAttrPane.getChildren().isEmpty());
    }

    private static String localName(String qname) {
        if (qname == null) {
            return "";
        }
        String n = qname.startsWith("@") ? qname.substring(1) : qname;
        return n.substring(n.indexOf(':') + 1);
    }

    /** "p → uri", "uri (default)", "p → (unbound)" or "(no namespace)" for the Namespace row. */
    static String namespaceSummary(String prefix, String uri) {
        boolean hasPrefix = prefix != null && !prefix.isBlank();
        boolean hasUri = uri != null && !uri.isBlank();
        if (hasUri) {
            return hasPrefix ? prefix + " → " + uri : I18n.t("InspectorPanel.namespace-default", uri);
        }
        return hasPrefix ? I18n.t("InspectorPanel.namespace-unbound", prefix) : I18n.t("InspectorPanel.no-namespace");
    }

    /** The read-only schema facts of a schema-bound XML element (see {@link #populateXmlNode}). */
    private void populateXmlSchemaFacts(XmlElement el, String xpath,
            org.fxt.freexmltoolkit.controls.v2.xmleditor.schema.XmlSchemaProvider.ElementTypeInfo info,
            boolean leaf, String text) {
        // TYPE & FACETS
        showRow(typeRow, false);
        xmlSchemaTypeValue.setText(blankToPlaceholder(info.typeName()));
        showRow(schemaTypeRow, true);
        var declaration = editorHost.resolveActiveXmlSchemaDeclaration(xpath, null).orElse(null);
        showDeclarationInfo(declaration);
        var details = editorHost.resolveActiveXmlElementDetails(xpath).orElse(null);
        var derivation = editorHost.resolveActiveXmlElementDerivation(xpath);
        if (derivation.isEmpty() && details != null) {
            // xs:list / xs:union have no restriction base: show the item / member types instead.
            if (details.listItemType() != null && !details.listItemType().isBlank()) {
                derivation = java.util.Optional.of(new SchemaDerivation.Derivation(details.listItemType(), "list"));
            } else if (!details.unionMemberTypes().isEmpty()) {
                derivation = java.util.Optional.of(new SchemaDerivation.Derivation(
                        String.join(" ", details.unionMemberTypes()), "union"));
            }
        }
        showValue(baseTypeRow, baseTypeValue, derivation.map(SchemaDerivation.Derivation::base).orElse(null));
        showValue(derivationRow, derivationValue, derivation.map(SchemaDerivation.Derivation::method).orElse(null));
        List<InspectorKeyValueList.Entry<XsdFacet>> facets = new ArrayList<>();
        if (info.facets() != null) {
            info.facets().forEach((name, value) ->
                    facets.add(new InspectorKeyValueList.Entry<>(null, name, value, true, I18n.t("InspectorPanel.defined-by-the-schema"))));
        }
        List<String> enumeration = info.enumerationValues() == null ? List.of() : info.enumerationValues();
        if (enumeration.size() == 1) {
            facets.add(new InspectorKeyValueList.Entry<>(null, "enumeration", enumeration.get(0), true,
                    I18n.t("InspectorPanel.defined-by-the-schema")));
        } else if (!enumeration.isEmpty()) {
            // One row instead of one per value: the values are offered in VALUE, the tooltip lists them.
            facets.add(new InspectorKeyValueList.Entry<>(null, "enumeration",
                    I18n.t("InspectorPanel.enumeration-values", enumeration.size()), true,
                    String.join(", ", enumeration)));
        }
        facetList.setItems(facets);
        show(facetAddRow, false);
        show(facetBox, !facets.isEmpty());
        show(typeFacetsSection, true);

        // CARDINALITY & USE (read-only) + position in the parent compositor
        for (HBox r : new HBox[]{minRow, maxRow, useRow, formRow, nillableRow, abstractRow, fixedRow, substRow}) {
            showRow(r, false);
        }
        showValue(xmlMinRow, xmlMinValue, info.minOccurs());
        showValue(xmlMaxRow, xmlMaxValue, info.maxOccurs());
        showValue(xmlUseRow, xmlUseValue, info.isMandatory() ? "required" : "optional");
        showValue(xmlNillableRow, xmlNillableValue, details != null && details.nillable() ? "true" : null);
        showValue(xmlDefaultRow, xmlDefaultValue, info.defaultValue());
        showValue(xmlFixedRow, xmlFixedValue, info.fixedValue());
        showValue(orderRow, orderValue, editorHost.resolveActiveXmlElementOrder(xpath).orElse(null));
        show(cardUseSection, true);

        // DOCUMENTATION & REFS
        String doc = formatSchemaDoc(editorHost.resolveActiveXmlElementDocs(xpath), info.documentation());
        // Extensions that know the element (e.g. the FMA labels of a reporting code) come first.
        String described = org.fxt.freexmltoolkit.controls.v2.xmleditor.view.ElementDescriptions.of(el);
        if (described != null) {
            doc = doc.isBlank() ? described : described + "\n\n" + doc;
        }
        // An empty entry says so, so "no documentation" is not mistaken for missing information.
        xmlSchemaDocValue.setText(doc.isBlank() ? NO_SCHEMA_DOC : doc);
        xmlSchemaDocValue.getStyleClass().remove("fxt-inspector-doc-empty");
        if (doc.isBlank()) {
            xmlSchemaDocValue.getStyleClass().add("fxt-inspector-doc-empty");
        }
        show(xmlSchemaDocValue, true);
        if (details != null) {
            showDocTags(details.since(), details.deprecated());
            String appinfo = details.appInfos().stream().filter(a -> a != null && !a.isBlank())
                    .map(String::trim).collect(java.util.stream.Collectors.joining("\n"));
            xmlAppInfoValue.setText(appinfo);
            show(xmlAppInfoBox, !appinfo.isEmpty());
            constraintsTable.getItems().setAll(details.rules());
            show(constraintAddBox, false);
            show(deleteConstraintButton, false);
            show(constraintsSection, !details.rules().isEmpty());
        }
        show(docBox, false);
        boolean constrained = !facets.isEmpty() || (info.enumerationValues() != null && !info.enumerationValues().isEmpty());
        if (leaf && constrained) {
            valueCheckXPath = xpath;
            checkValueNow();
        }
        boolean picked = leaf && showValueChoice(info, text);
        fillEntryHelpers(xpath, leaf, picked);
        showValueExtras(el, info, details != null && details.nillable(), leaf, text);
        if (declaration != null && declaration.editable()) {
            populateEditableDeclaration(el, xpath, declaration, info.typeName());
        }
        updateDocSectionVisibility();
    }

    /** "Declared in FundsXML.xsd · local element · type T" (+ why it is read-only) above TYPE &amp; FACETS. */
    private void showDeclarationInfo(EditorHost.XmlSchemaDeclaration declaration) {
        if (declaration == null) {
            return;
        }
        var located = declaration.located();
        XsdNode decl = located.declaration();
        StringBuilder text = new StringBuilder(I18n.t(located.global() ? "InspectorPanel.declared-in-global"
                : "InspectorPanel.declared-in-local", declaration.schemaFileName(), XsdNodeLabels.kindLabel(decl.getNodeType())));
        if (located.particle() != decl) {
            text.append(" (").append(I18n.t("InspectorPanel.via-ref")).append(")");
        }
        if (located.namedType() != null) {
            text.append(" · ").append(I18n.t("InspectorPanel.note-type", located.namedType().getName()));
        }
        text.append(". ").append(declaration.editable()
                ? I18n.t("InspectorPanel.changes-below-are-made-in-the-schema")
                : declaration.readOnlyReason());
        declarationInfo.setText(text.toString());
        show(declarationBox, true);
    }

    /**
     * Turns the read-only schema rows of an XML element into editors of its declaration in the
     * bound XSD: type, cardinality, nillable/fixed/default, facets (of the declaration, or of its
     * named simple type) and documentation/appinfo. Edits are routed by {@link #routeEdit}.
     */
    private void populateEditableDeclaration(XmlElement el, String xpath, EditorHost.XmlSchemaDeclaration declaration,
            String effectiveType) {
        var located = declaration.located();
        XsdNode decl = located.declaration();
        XsdNode particle = located.particle();
        XsdSchema schema = declaration.schema();
        boolean isElement = decl instanceof XsdElement;
        String type = isElement ? ((XsdElement) decl).getType() : null;
        // An anonymous type has no name of its own: the subtitle keeps the effective (base) type.
        setHeader(el.getName(), I18n.t("InspectorPanel.element"), type != null && !type.isBlank() ? type : effectiveType,
                XmlNodeIcons.icon(el));

        // Type (editable) + derivation from the live model
        typePicker.setChoices(() -> TypeChoices.of(schema));
        typePicker.setValue(type == null ? "" : type);
        typePicker.setPromptText(type == null || type.isBlank() ? "(anonymous type)" : "");
        typePicker.setDisable(false);
        showRow(schemaTypeRow, false);
        showRow(typeRow, true);
        SchemaDerivation.of(decl, schema).ifPresent(d -> {
            showValue(baseTypeRow, baseTypeValue, d.base());
            showValue(derivationRow, derivationValue, d.method());
        });

        // Facets: the declaration's own, or — without an inline restriction — its named simple type's
        boolean onNamedType = SchemaFacets.findRestriction(decl) == null && located.namedType() != null
                && located.namedType().getNodeType() == org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.SIMPLE_TYPE;
        XsdNode facetOwner = onNamedType ? located.namedType() : decl;
        if (facetsApplicable(facetOwner, schema)) {
            updateFacets(facetOwner, schema);
            show(facetBox, true);
            if (onNamedType) {
                show(facetAddRow, true);
                facetHint.setText(I18n.t("InspectorPanel.facets-of-the-named-type", located.namedType().getName()));
                facetHint.getStyleClass().remove("fxt-inspector-hint-link");
                facetHint.setOnMouseClicked(null);
                show(facetHint, true);
            } else {
                updateFacetAddRow(decl, type);
            }
        }

        // Cardinality on the particle (a global root element has none); nillable/fixed/default on the declaration
        for (HBox r : new HBox[]{xmlMinRow, xmlMaxRow, xmlNillableRow, xmlDefaultRow, xmlFixedRow}) {
            showRow(r, false);
        }
        boolean hasOccurs = !(located.global() && particle == decl);
        int min = particle.getMinOccurs();
        int max = particle.getMaxOccurs();
        minSpinner.getValueFactory().setValue(Math.max(0, min));
        boolean unbounded = max == XsdNode.UNBOUNDED || max >= Integer.MAX_VALUE;
        unboundedCheck.setSelected(unbounded);
        maxSpinner.setDisable(unbounded);
        maxSpinner.getValueFactory().setValue(unbounded ? Math.max(1, min) : Math.max(0, max));
        showRow(minRow, hasOccurs);
        showRow(maxRow, hasOccurs);
        if (isElement) {
            XsdElement element = (XsdElement) decl;
            nillableCheck.setSelected(element.isNillable());
            abstractCheck.setSelected(element.isAbstract());
            fixedField.setText(element.getFixed() == null ? "" : element.getFixed());
            defaultField.setText(element.getDefaultValue() == null ? "" : element.getDefaultValue());
            showRow(nillableRow, true);
            showRow(fixedRow, true);
            for (HBox r : new HBox[]{refRow, blockRow, finalRow, mixedRow, wildcardNsRow, wildcardProcessRow}) {
                showRow(r, false);
            }
            showRow(defaultRow, true);
            xsdRowSectionsAllowed = true;
        }

        // Documentation + appinfo of the declaration, editable
        docEditor.setEntries(resolveXsdDocEntries(decl));
        appInfoFieldsEditor.setAppinfo(decl.getAppinfo());
        appinfoArea.setEditable(true);
        appinfoArea.setText(decl.getAppinfoAsString() == null ? "" : decl.getAppinfoAsString());
        show(docBox, true);
        show(xmlSchemaDocValue, false);
        show(xmlAppInfoBox, false);

        xmlDeclEdit = new XmlDeclEdit(xpath, null, declaration, onNamedType);
    }

    /** "Since 2.1 · Deprecated: use X" line under the schema documentation. */
    private void showDocTags(String since, String deprecated) {
        List<String> parts = new ArrayList<>();
        if (since != null && !since.isBlank()) {
            parts.add(I18n.t("InspectorPanel.since", since.trim()));
        }
        boolean isDeprecated = deprecated != null && !deprecated.isBlank();
        if (isDeprecated) {
            parts.add(I18n.t("InspectorPanel.deprecated", deprecated.trim()));
        }
        xmlDocTagsValue.setText(String.join(" · ", parts));
        xmlDocTagsValue.getStyleClass().remove("fxt-inspector-doc-deprecated");
        if (isDeprecated) {
            xmlDocTagsValue.getStyleClass().add("fxt-inspector-doc-deprecated");
        }
        show(xmlDocTagsValue, !parts.isEmpty());
    }

    /** DOCUMENTATION &amp; REFS is shown only while at least one of its parts is (no empty bar). */
    private void updateDocSectionVisibility() {
        boolean any = false;
        for (Node part : new Node[]{xmlSchemaDocValue, xmlDocTagsValue, xmlAppInfoBox, docBox}) {
            any |= part.isVisible();
        }
        show(docSection, any);
    }

    /**
     * The nil switch of a nillable element ({@code xsi:nil}) and a button that sets the schema's
     * fixed value (when the text differs) or default value (when the text is empty).
     */
    private void showValueExtras(XmlElement el,
            org.fxt.freexmltoolkit.controls.v2.xmleditor.schema.XmlSchemaProvider.ElementTypeInfo info,
            boolean nillable, boolean leaf, String text) {
        boolean nil = el.getAttributes().entrySet().stream().anyMatch(a -> localName(a.getKey()).equals("nil")
                && a.getKey().contains(":") && "true".equals(a.getValue().trim()));
        nilCheck.setSelected(nil);
        show(nilCheck, (nillable && leaf) || nil);
        schemaValue = null;
        if (leaf && !nil) {
            if (info.isFixed() && !info.fixedValue().equals(text)) {
                schemaValue = info.fixedValue();
                schemaValueButton.setText(I18n.t("InspectorPanel.use-fixed-value", schemaValue));
            } else if ((text == null || text.isEmpty()) && info.defaultValue() != null && !info.defaultValue().isEmpty()) {
                schemaValue = info.defaultValue();
                schemaValueButton.setText(I18n.t("InspectorPanel.use-default-value", schemaValue));
            }
        }
        show(schemaValueButton, schemaValue != null);
        show(valueExtrasRow, nilCheck.isVisible() || schemaValueButton.isVisible());
    }

    /** Sets the schema's fixed or default value offered by {@link #schemaValueButton}. */
    @FXML
    public void onUseSchemaValue() {
        if (schemaValue != null && currentXmlNode instanceof XmlElement) {
            editorHost.setActiveXmlElementText(schemaValue);
        }
    }

    /**
     * Header path of an XML element: its ancestors from the root, each a link that selects it.
     * Deep paths keep the root and the three nearest ancestors.
     */
    private void showAncestors(XmlElement el) {
        java.util.LinkedList<Ancestor> chain = new java.util.LinkedList<>();
        for (var p = el.getParent(); p instanceof XmlElement pe; p = pe.getParent()) {
            chain.addFirst(new Ancestor(pe.getQualifiedName(), () -> editorHost.selectActiveXmlElement(pe)));
        }
        fillAncestors(chain);
    }

    /** One link of the header path: the shown name and what a click selects. */
    private record Ancestor(String name, Runnable select) {
    }

    /** Fills the header path; deep paths keep the first one and the three nearest. */
    private void fillAncestors(List<Ancestor> chain) {
        ancestorPath.getChildren().clear();
        for (int i = 0; i < chain.size(); i++) {
            if (chain.size() > 4 && i > 0 && i < chain.size() - 3) {
                if (i == 1) {
                    ancestorPath.getChildren().add(ancestorSeparator("…"));
                }
                continue;
            }
            Ancestor ancestor = chain.get(i);
            Label link = new Label(ancestor.name());
            link.getStyleClass().add("fxt-inspector-ancestor");
            link.setMinWidth(0);
            link.setTooltip(new javafx.scene.control.Tooltip(I18n.t("InspectorPanel.select-ancestor", ancestor.name())));
            link.setOnMouseClicked(e -> ancestor.select().run());
            ancestorPath.getChildren().add(link);
            ancestorPath.getChildren().add(ancestorSeparator("›"));
        }
        show(ancestorPath, !chain.isEmpty());
    }

    private static Label ancestorSeparator(String text) {
        Label separator = new Label(text);
        separator.getStyleClass().add("fxt-inspector-ancestor-separator");
        separator.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        return separator;
    }

    /** @return the ancestor names in the header path (tests) */
    public List<String> getAncestorTexts() {
        return ancestorPath.getChildren().stream()
                .filter(n -> n.getStyleClass().contains("fxt-inspector-ancestor"))
                .map(n -> ((Label) n).getText()).toList();
    }

    /** Clicks the ancestor link with the given name (tests). */
    void clickAncestorForTest(String name) {
        ancestorPath.getChildren().stream().filter(n -> n instanceof Label l && name.equals(l.getText())
                && n.getStyleClass().contains("fxt-inspector-ancestor")).findFirst()
                .ifPresent(n -> n.getOnMouseClicked().handle(null));
    }

    /** @return whether the nil switch is shown and on (tests): null when hidden */
    public Boolean getNilState() {
        return nilCheck.isVisible() && valueExtrasRow.isVisible() ? nilCheck.isSelected() : null;
    }

    /** @return the "Use default / fixed value" button text, or "" (tests) */
    public String getSchemaValueButtonText() {
        return schemaValueButton.isVisible() && valueExtrasRow.isVisible() ? schemaValueButton.getText() : "";
    }

    /** Toggles the nil switch as the user would (tests). */
    void setNilForTest(boolean nil) {
        nilCheck.setSelected(nil);
    }

    /** @return the number of attribute rows with a warning (tests) */
    public int getAttributeWarningCount() {
        return xmlAttrList.warningCount();
    }

    /** Checks the Value field's current text against the schema of {@link #valueCheckXPath}. */
    private void checkValueNow() {
        if (messageMode) {
            checkMessageNow();
            return;
        }
        if (jsonValueCheck) {
            checkJsonValueNow();
            return;
        }
        if (valueCheckXPath == null) {
            return;
        }
        editorHost.validateActiveXmlElementValue(valueCheckXPath, xmlTextArea.getText()).ifPresent(result ->
                showValueCheck(result.errorMessage() == null, result.errorMessage()));
        updateValueSections();
    }

    /**
     * A value from a fixed set (enumeration, xs:boolean) is picked from a drop-down instead of
     * typed; a current value outside the set stays shown (the check says why it is wrong).
     *
     * @return whether the drop-down replaces the text field
     */
    private boolean showValueChoice(org.fxt.freexmltoolkit.controls.v2.xmleditor.schema.XmlSchemaProvider.ElementTypeInfo info,
            String text) {
        List<String> choices = info.hasEnumeration() ? info.enumerationValues()
                : info.xsdType() == org.fxt.freexmltoolkit.controls.v2.xmleditor.schema.XmlSchemaProvider.XsdType.BOOLEAN
                        ? List.of("true", "false") : List.of();
        if (choices.isEmpty() || info.isFixed()) {
            return false;
        }
        valueChoiceCombo.getItems().setAll(choices);
        valueChoiceCombo.setValue(text == null || text.isEmpty() ? null : text);
        valueChoiceCombo.setPromptText(I18n.t("InspectorPanel.choose-a-value"));
        show(valueChoiceCombo, true);
        show(xmlTextArea, false);
        return true;
    }

    /**
     * PROBLEMS: the validation problems reported on the line where the element starts (the same
     * match as the grid's row markers). A click shows the problem in the current view.
     */
    private void showElementProblems(XmlElement el) {
        // every line of the start tag: a parser reports a multi-line start tag at its end
        int[] lines = editorHost.activeXmlElementStartTagLines();
        int first = lines != null ? lines[0] : el.getSourceLineNumber();
        int last = lines != null ? lines[1] : first;
        showProblems(first <= 0 ? List.of()
                : editorHost.getActiveProblems().stream().filter(p -> p.line() >= first && p.line() <= last).toList());
    }

    /** Fills PROBLEMS with {@code mine} (hidden when empty). */
    private void showProblems(List<org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem> mine) {
        problemsList.getChildren().clear();
        for (var problem : mine) {
            var level = problem.level();
            IconifyIcon icon = new IconifyIcon(switch (level) {
                case ERROR -> "bi-x-circle-fill";
                case WARNING -> "bi-exclamation-triangle-fill";
                case INFO -> "bi-info-circle-fill";
            });
            icon.setIconSize(13);
            Label message = new Label(problem.message());
            message.setWrapText(true);
            message.setMaxWidth(Double.MAX_VALUE);
            message.setMinWidth(0);
            message.getStyleClass().add("fxt-inspector-problem-text");
            HBox.setHgrow(message, javafx.scene.layout.Priority.ALWAYS);
            HBox row = new HBox(8, icon, message);
            row.setAlignment(javafx.geometry.Pos.TOP_LEFT);
            row.getStyleClass().addAll("fxt-inspector-problem",
                    "fxt-inspector-problem-" + level.name().toLowerCase(java.util.Locale.ROOT));
            String source = problem.ruleId() != null && !problem.ruleId().isBlank() ? problem.ruleId() : problem.source();
            javafx.scene.control.Tooltip.install(row, new javafx.scene.control.Tooltip(
                    (source == null || source.isBlank() ? "" : source + " · ") + I18n.t("InspectorPanel.click-to-show-the-problem")));
            row.setOnMouseClicked(e -> editorHost.revealProblem(problem.line(), problem.column(), problem.message()));
            problemsList.getChildren().add(row);
        }
        problemsSection.setText(I18n.t("InspectorPanel.problems-count", mine.size()));
        show(problemsSection, !mine.isEmpty());
    }

    /** @return whether the section with the given id is expanded (tests; works before the pane is shown) */
    boolean isSectionExpanded(String id) {
        return sectionsBox.getChildren().stream().filter(n -> id.equals(n.getId()))
                .map(n -> ((TitledPane) n).isExpanded()).findFirst().orElseThrow();
    }

    /** @return the JSON Schema title / description shown as text, or "" (tests) */
    public String getJsonSchemaDocText() {
        return jsonSchemaDoc.isVisible() ? jsonSchemaDoc.getText() : "";
    }

    /** @return the Value check's text when shown, or "" (tests) */
    public String getShownValueCheckText() {
        return valueCheckBox.isVisible() ? valueCheckText.getText() : "";
    }

    /** Picks a type in the JSON Type row (tests). */
    void pickJsonTypeForTest(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType type) {
        jsonTypeCombo.setValue(type);
    }

    /** @return the ids of the visible sections, top to bottom (tests; read on the FX thread) */
    public List<String> getVisibleSectionIds() {
        java.util.concurrent.Callable<List<String>> read = () ->
                sectionsBox.getChildren().stream().filter(Node::isVisible).map(Node::getId).toList();
        try {
            if (javafx.application.Platform.isFxApplicationThread()) {
                return read.call();
            }
            var task = new java.util.concurrent.FutureTask<>(read);
            javafx.application.Platform.runLater(task);
            return task.get(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** @return the hint shown instead of the Value field of an element with child elements, or "" (tests) */
    public String getChildContentHintText() {
        return childContentHint.isVisible() ? childContentHint.getText() : "";
    }

    /** @return the messages in the PROBLEMS section (tests) */
    public List<String> getProblemTexts() {
        return problemsList.getChildren().stream().map(n -> ((Label) ((HBox) n).getChildren().get(1)).getText()).toList();
    }

    /** @return whether the value is picked from a drop-down (tests) */
    public boolean isValueChoiceShown() {
        return valueChoiceCombo.isVisible();
    }

    /** @return the drop-down's choices (tests) */
    public List<String> getValueChoices() {
        return List.copyOf(valueChoiceCombo.getItems());
    }

    /** Picks a value in the drop-down, as the user would (tests). */
    void pickValueForTest(String value) {
        valueChoiceCombo.setValue(value);
    }

    /** The value-check box: green "matches" or an amber warning with the validator's message. */
    private void showValueCheck(boolean ok, String message) {
        valueCheckBox.getStyleClass().removeAll("fxt-inspector-check-ok", "fxt-inspector-check-warn");
        valueCheckBox.getStyleClass().add(ok ? "fxt-inspector-check-ok" : "fxt-inspector-check-warn");
        valueCheckIcon.setIconLiteral(ok ? "bi-check-circle-fill" : "bi-exclamation-triangle-fill");
        valueCheckText.setText(ok ? I18n.t("InspectorPanel.value-matches-the-schema-facets") : message);
        show(valueCheckBox, true);
    }

    /**
     * EXAMPLE VALUES, VALID CHILDREN and SIBLINGS. With a bound schema the lists are the
     * entry helpers ({@code EntryHelperModel}: required ones marked, ones that cannot be added any
     * more disabled); without one (schema still loading) the documentation model's names.
     */
    private void fillEntryHelpers(String xpath, boolean leaf, boolean valuePicked) {
        validChildrenTitle.setText(I18n.t("InspectorPanel.valid-children.text"));
        // Values the drop-down offers already are no chips of their own.
        List<String> examples = editorHost.resolveExampleValues(xpath).stream()
                .filter(v -> !valuePicked || !valueChoiceCombo.getItems().contains(v)).toList();
        if (!editorHost.hasActiveXmlEntryHelpers()) {
            fillChips(exampleValuesPane, examplesBox, examples,
                    I18n.t("InspectorPanel.set-as-the-element-text"), editorHost::setActiveXmlElementText, null);
            fillChips(validChildrenPane, validChildrenBox, editorHost.resolveValidChildren(xpath),
                    I18n.t("InspectorPanel.add-as-a-child-element"), editorHost::addActiveXmlChildElement,
                    leaf ? null : I18n.t("InspectorPanel.none"));
            siblingsPane.getChildren().clear();
            show(siblingsBox, false);
            return;
        }
        // xs:example values first; else the enumeration (the current value disabled)
        var values = editorHost.activeXmlEntryHelpers(EditorHost.EntryHelperList.VALUES);
        if (valuePicked || values.isEmpty()
                || examples.stream().anyMatch(v -> values.stream().noneMatch(e -> e.name().equals(v)))) {
            fillChips(exampleValuesPane, examplesBox, examples,
                    I18n.t("InspectorPanel.set-as-the-element-text"), editorHost::setActiveXmlElementText, null);
        } else {
            fillEntryChips(exampleValuesPane, examplesBox, values, I18n.t("InspectorPanel.set-as-the-element-text"),
                    editorHost::setActiveXmlHelperValue, null, null);
        }
        // Attributes are offered by the missing-attributes chips above
        var children = editorHost.activeXmlEntryHelpers(EditorHost.EntryHelperList.CHILDREN).stream()
                .filter(e -> e.kind() == EntryHelperModel.Kind.ELEMENT).toList();
        fillEntryChips(validChildrenPane, validChildrenBox, children, I18n.t("InspectorPanel.add-as-a-child-element"),
                editorHost::addActiveXmlChild, leaf ? null : I18n.t("InspectorPanel.none"), null);
        markMissingChildren(validChildrenPane, children);
        var siblings = editorHost.activeXmlEntryHelpers(EditorHost.EntryHelperList.SIBLINGS).stream()
                .filter(e -> e.kind() == EntryHelperModel.Kind.ELEMENT).toList();
        fillEntryChips(siblingsPane, siblingsBox, siblings, I18n.t("InspectorPanel.insert-after-the-selection"),
                e -> editorHost.insertActiveXmlSibling(e, TableEditOps.Placement.AFTER), null,
                e -> siblingMenu(e, editorHost.canInsertActiveXmlSiblingPositional(e), editorHost::insertActiveXmlSibling));
    }

    /**
     * The same three lists for a JSON value from the bound JSON Schema: SIBLINGS = the members of
     * its object, VALID PROPERTIES = the members of the selected object, EXAMPLE VALUES = the
     * allowed values of a scalar. Hidden without a schema.
     */
    private void fillJsonEntryHelpers(boolean valuePicked) {
        validChildrenTitle.setText(I18n.t("InspectorPanel.valid-properties"));
        if (!editorHost.hasActiveJsonEntryHelpers()) {
            for (VBox box : new VBox[]{examplesBox, validChildrenBox, siblingsBox}) {
                show(box, false);
            }
            return;
        }
        if (valuePicked) {
            // the drop-down offers the allowed values already
            exampleValuesPane.getChildren().clear();
            show(examplesBox, false);
        } else {
            fillEntryChips(exampleValuesPane, examplesBox, editorHost.activeJsonEntryHelpers(EditorHost.EntryHelperList.VALUES),
                    I18n.t("InspectorPanel.set-as-the-value"), editorHost::setActiveJsonHelperValue, null, null);
        }
        var children = editorHost.activeJsonEntryHelpers(EditorHost.EntryHelperList.CHILDREN);
        fillEntryChips(validChildrenPane, validChildrenBox, children,
                I18n.t("InspectorPanel.add-as-a-property"), editorHost::addActiveJsonChild, null, null);
        if (currentJsonNode instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonObject object) {
            java.util.Set<String> present = new java.util.HashSet<>();
            object.getChildren().forEach(c -> present.add(c.getKey()));
            markMissing(validChildrenPane, children, present, "InspectorPanel.required-property-missing");
        }
        fillEntryChips(siblingsPane, siblingsBox, editorHost.activeJsonEntryHelpers(EditorHost.EntryHelperList.SIBLINGS),
                I18n.t("InspectorPanel.insert-after-the-selection"),
                e -> editorHost.insertActiveJsonSibling(e, TableEditOps.Placement.AFTER), null,
                e -> siblingMenu(e, editorHost.canInsertActiveJsonSiblingPositional(e), editorHost::insertActiveJsonSibling));
    }

    /**
     * Chips for entry-helper entries: required ones carry " *" and the required style, ones that
     * cannot be added here any more are disabled.
     */
    private void fillEntryChips(javafx.scene.layout.FlowPane pane, VBox box, List<EntryHelperModel.Entry> entries,
            String tooltip, java.util.function.Consumer<EntryHelperModel.Entry> action, String emptyText,
            java.util.function.Function<EntryHelperModel.Entry, javafx.scene.control.ContextMenu> menu) {
        pane.getChildren().clear();
        if (entries.isEmpty() && emptyText != null) {
            Label none = new Label(emptyText);
            none.getStyleClass().add("fxt-inspector-chip-none");
            pane.getChildren().add(none);
            show(box, true);
            return;
        }
        for (EntryHelperModel.Entry entry : entries) {
            javafx.scene.control.Button chip = new javafx.scene.control.Button(entry.name() + (entry.mandatory() ? " *" : ""));
            chip.getStyleClass().add("fxt-inspector-chip");
            if (entry.mandatory()) {
                chip.getStyleClass().add("fxt-inspector-chip-required");
            }
            String tip = entry.available() ? tooltip
                    : I18n.t(entry.kind() == EntryHelperModel.Kind.VALUE ? "InspectorPanel.current-value"
                            : "InspectorPanel.cannot-be-added-here");
            if (entry.mandatory()) {
                tip = I18n.t("InspectorPanel.required-by-the-schema") + " · " + tip;
            }
            chip.setTooltip(new javafx.scene.control.Tooltip(tip));
            chip.setDisable(!entry.available());
            chip.setOnAction(e -> action.accept(entry));
            if (menu != null && entry.available()) {
                chip.setOnContextMenuRequested(e -> {
                    menu.apply(entry).show(chip, e.getScreenX(), e.getScreenY());
                    e.consume();
                });
            }
            pane.getChildren().add(chip);
        }
        show(box, !entries.isEmpty());
    }

    /**
     * VALID CHILDREN: a required child the selected element does not have yet gets the "missing"
     * look and says so; a click adds it as for every chip.
     */
    private void markMissingChildren(javafx.scene.layout.FlowPane pane, List<EntryHelperModel.Entry> children) {
        if (!(currentXmlNode instanceof XmlElement el)) {
            return;
        }
        java.util.Set<String> present = new java.util.HashSet<>();
        el.getChildElements().forEach(c -> present.add(localName(c.getName())));
        markMissing(pane, children, present, "InspectorPanel.required-child-missing");
    }

    /** Gives the chip of every required entry whose name is not {@code present} the "missing" look. */
    private static void markMissing(javafx.scene.layout.FlowPane pane, List<EntryHelperModel.Entry> entries,
            java.util.Set<String> present, String tooltipKey) {
        for (int i = 0; i < entries.size() && i < pane.getChildren().size(); i++) {
            EntryHelperModel.Entry entry = entries.get(i);
            if (entry.mandatory() && entry.available() && !present.contains(localName(entry.name()))
                    && pane.getChildren().get(i) instanceof Button chip) {
                chip.getStyleClass().add("fxt-inspector-chip-missing");
                chip.setTooltip(new javafx.scene.control.Tooltip(I18n.t(tooltipKey)));
            }
        }
    }

    /** @return the chips of required children that are missing (tests) */
    public List<String> getMissingChildChipTexts() {
        return validChildrenPane.getChildren().stream()
                .filter(n -> n.getStyleClass().contains("fxt-inspector-chip-missing"))
                .map(n -> ((Button) n).getText()).toList();
    }

    /** Insert before / after the selection or at the end of the parent. */
    private javafx.scene.control.ContextMenu siblingMenu(EntryHelperModel.Entry entry, boolean positional,
            java.util.function.BiConsumer<EntryHelperModel.Entry, TableEditOps.Placement> insert) {
        var before = menuItem(I18n.t("InspectorPanel.insert-before"), "bi-arrow-up",
                () -> insert.accept(entry, TableEditOps.Placement.BEFORE));
        before.setDisable(!positional);
        var after = menuItem(I18n.t("InspectorPanel.insert-after"), "bi-arrow-down",
                () -> insert.accept(entry, TableEditOps.Placement.AFTER));
        after.setDisable(!positional);
        var append = menuItem(I18n.t("InspectorPanel.append-to-parent"), "bi-arrow-bar-down",
                () -> insert.accept(entry, TableEditOps.Placement.APPEND));
        return new javafx.scene.control.ContextMenu(before, after, append);
    }

    private static javafx.scene.control.MenuItem menuItem(String text, String icon, Runnable action) {
        IconifyIcon graphic = new IconifyIcon(icon);
        graphic.setIconSize(16);
        javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem(text, graphic);
        item.setOnAction(e -> action.run());
        return item;
    }

    /**
     * Fills a chip row; a click on a chip runs {@code action} with its text. An empty list hides the
     * box, or shows {@code emptyText} as a muted note when one is given.
     */
    private void fillChips(javafx.scene.layout.FlowPane pane, VBox box, List<String> values, String tooltip,
            java.util.function.Consumer<String> action, String emptyText) {
        pane.getChildren().clear();
        if (values.isEmpty() && emptyText != null) {
            Label none = new Label(emptyText);
            none.getStyleClass().add("fxt-inspector-chip-none");
            pane.getChildren().add(none);
            show(box, true);
            return;
        }
        for (String value : values) {
            javafx.scene.control.Button chip = new javafx.scene.control.Button(value);
            chip.getStyleClass().add("fxt-inspector-chip");
            chip.setTooltip(new javafx.scene.control.Tooltip(tooltip));
            chip.setOnAction(e -> action.accept(value));
            pane.getChildren().add(chip);
        }
        show(box, !values.isEmpty());
    }

    /**
     * @return the documentation text to show/edit for an XSD node: the multi-language
     * {@code documentations} list joined by blank lines (the parser populates this), falling back to
     * the legacy single {@code documentation} String (set after an inline edit).
     */
    private static java.util.List<org.fxt.freexmltoolkit.controls.v2.model.XsdDocumentation>
            resolveXsdDocEntries(XsdNode node) {
        var docs = node.getDocumentations();
        if (docs != null && !docs.isEmpty()) {
            return docs;
        }
        String legacy = node.getDocumentation();
        if (legacy != null && !legacy.isBlank()) {
            return java.util.List.of(new org.fxt.freexmltoolkit.controls.v2.model.XsdDocumentation(legacy));
        }
        return java.util.List.of();
    }

    /**
     * Formats the schema documentation for the Properties pane. With more than one entry
     * (multi-language annotations), every entry is prefixed with its language tag
     * ({@code [EN] …}, {@code [DE] …}; entries without {@code xml:lang} stay untagged) so the
     * user can tell the languages apart. A single entry renders as plain text without a tag;
     * when no per-language entries are available, {@code joinedFallback} (the pre-joined
     * documentation string) is used.
     */
    private String formatSchemaDoc(
            java.util.List<org.fxt.freexmltoolkit.domain.XsdExtendedElement.DocumentationInfo> docs,
            String joinedFallback) {
        if (docs == null || docs.size() < 2) {
            return htmlToPlainText(joinedFallback);
        }
        StringBuilder out = new StringBuilder();
        for (var entry : docs) {
            String text = htmlToPlainText(entry.content()).trim();
            if (text.isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append("\n\n");
            }
            String lang = entry.lang();
            if (lang != null && !lang.isBlank() && !"default".equals(lang)) {
                out.append('[').append(lang.toUpperCase(java.util.Locale.ROOT)).append("] ");
            }
            out.append(text);
        }
        return out.toString();
    }

    /**
     * Renders (possibly HTML) schema documentation as plain text: block boundaries
     * ({@code <br>}, {@code </p>}, {@code </div>}, list items, headings) become line breaks so
     * multiple documentation entries (e.g. English + German) stay separated; remaining tags are
     * dropped, common entities decoded, and intra-line whitespace collapsed.
     */
    static String htmlToPlainText(String html) {
        return MarkdownSupport.toPlainText(html);
    }

    /**
     * JSON node info: key (editable for object properties), kind (node type), JSONPath, depth
     * and the scalar value (editable for primitives; the type is kept when committing).
     */
    private void populateJsonNode(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        String key = node.getKey();
        var type = node.getNodeType();
        String kind = type == null ? "JSON" : jsonKindLabel(type);
        boolean keyEditable = node.getParent() instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonObject;
        boolean scalar = node instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive;
        var resolver = editorHost.getActiveJsonSchema().orElse(null);
        var view = resolver == null ? null : resolver.at(schemaPath(node), null);
        setHeader(blankToPlaceholder(key != null ? key : jsonLabel(node)), kind,
                view != null && view.known() ? view.typeText() : null, "bi-braces");
        kindValue.setText(kind);
        nameField.setEditable(keyEditable);
        nameField.setText(key == null ? "" : key);
        xpathValue.setText(node.getPath());
        showDepth(jsonDepth(node));
        showJsonAncestors(node);
        showJsonProblems();

        // VALUE: a scalar is edited (text, or a drop-down for a fixed set); an object / array says what it holds
        xmlTextLabel.setText(I18n.t("InspectorPanel.value"));
        show(xmlTextLabel, false); // the section is called VALUE already
        // null holds no text: typing would silently turn it into a string - the Type row converts it
        xmlTextArea.setEditable(scalar && type != org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType.NULL);
        xmlTextArea.setText(scalar ? jsonValue(node) : "");
        show(xmlTextBox, scalar);
        if (!scalar) {
            childContentHint.setText(I18n.t(node instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonArray
                    ? "InspectorPanel.json-array-summary" : "InspectorPanel.json-object-summary", node.getChildCount()));
        }
        show(childContentHint, !scalar);
        jsonTypeCombo.setValue(type);
        show(jsonTypeRow, type != null && !(node.getParent() instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonDocument)
                && node.getParent() != null);
        show(xmlAttrBox, false);
        boolean picked = scalar && showJsonValueChoice(node, view);
        if (scalar) {
            jsonValueView = view;
            jsonValueCheck = true;
            checkValueNow();
        }

        showXsdSections(false);
        show(namespaceSection, false);
        showValueSections(true);
        showJsonSchema(view, node, resolver);
        fillJsonEntryHelpers(picked);
        if (resolver == null) {
            populateJsonSchemaDocument(node);
        }
        if (editorHost.getActiveDocument().map(d -> d.getFileType() == EditorFileType.YAML).orElse(false)) {
            populateYamlNode(node);
        }
        updateDocSectionVisibility();
    }

    // ----- YAML documents ------------------------------------------------------------------------

    /** The structure of the active YAML text, or {@code null} for a large one. */
    private org.fxt.freexmltoolkit.service.yaml.YamlStructure yamlStructure() {
        String text = editorHost.getActiveViewText().orElse("");
        return text.length() > 2 * 1024 * 1024 ? null : org.fxt.freexmltoolkit.service.yaml.YamlStructure.of(text);
    }

    /**
     * YAML section of a value: how it is written (style, chomping, tag) and read, its anchor and the
     * aliases that use it or the anchor an alias refers to, what a mapping merges with {@code <<} (keys
     * inherited, keys overridden), actions that change the style; its comment as DOCUMENTATION and its
     * yq path in NODE.
     */
    private void populateYamlNode(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        var structure = yamlStructure();
        if (structure == null) {
            return;
        }
        yamlMode = true;
        List<Object> path = jsonPath(node);
        boolean several = structure.documents() > 1;
        showValue(cssRow, cssValue, (several && !path.isEmpty() ? I18n.t("InspectorPanel.yaml-document", ((Integer) path.get(0)) + 1) + " " : "")
                + org.fxt.freexmltoolkit.service.yaml.YamlStructure.yqPath(path, several));
        cssKey.setText(I18n.t("InspectorPanel.yaml-yq-path"));
        var info = structure.info(path);
        xsltSection.setText("YAML");
        if (info != null) {
            if (info.style() != null) {
                xsltRow("InspectorPanel.yaml-written-as", I18n.t("InspectorPanel.yaml-style-" + info.style())
                        + (info.chomping() != null ? " · " + I18n.t("InspectorPanel.yaml-chomping-" + info.chomping()) : ""));
            }
            if ("plain".equals(info.style()) && info.readAs() != null) {
                xsltRow("InspectorPanel.yaml-read-as", I18n.t("InspectorPanel.yaml-type-" + info.readAs()));
            }
            if (info.tag() != null) {
                xsltRow("InspectorPanel.yaml-tag", info.tag());
            }
            if (info.anchor() != null) {
                xsltRow("InspectorPanel.yaml-anchor", "&" + info.anchor());
                xsltLinks("InspectorPanel.yaml-used-by", structure.aliasesOf(info.anchor()).stream()
                        .map(a -> localLink(a.line(), "*" + a.anchor() + " · " + org.fxt.freexmltoolkit.service.yaml.YamlStructure.yqPath(a.path(), several))).toList(), false);
            }
            if (info.aliasOf() != null) {
                var anchor = structure.anchors().get(info.aliasOf());
                xsltLinks("InspectorPanel.yaml-alias-of", List.of(anchor == null ? new Link("&" + info.aliasOf(), null)
                        : localLink(anchor.line(), "&" + info.aliasOf())), anchor == null);
            }
            if (!info.merges().isEmpty()) {
                xsltLinks("InspectorPanel.yaml-merges", info.merges().stream().map(name -> {
                    var anchor = structure.anchors().get(name);
                    return anchor == null ? new Link("*" + name, null) : localLink(anchor.line(), "*" + name);
                }).toList(), false);
                List<Link> inherited = new ArrayList<>();
                info.inherited().forEach((key, from) -> inherited.add(new Link(key + " ← *" + from, PLAIN)));
                info.overridden().forEach((key, from) -> inherited.add(new Link(I18n.t("InspectorPanel.yaml-overrides", key, from), PLAIN)));
                xsltLinks("InspectorPanel.yaml-merged-keys", inherited, false);
            }
            xsltRow("InspectorPanel.jsonPointer", path.isEmpty() ? "/" : org.fxt.freexmltoolkit.service.jsonschema.SchemaStructure.pointer(path));
            yamlStyleActions(info);
            if (info.comment() != null) {
                showDescription(info.comment());
            }
        }
        show(xsltSection, !xsltBox.getChildren().isEmpty());
    }

    /** Actions that rewrite how a scalar is written: quote, unquote, block text. */
    private void yamlStyleActions(org.fxt.freexmltoolkit.service.yaml.YamlStructure.Info info) {
        if (info.scalar() == null || info.valueStart() < 0 || info.valueEnd() <= info.valueStart() || info.aliasOf() != null
                || info.tag() != null || info.anchor() != null) {
            return;
        }
        String value = info.scalar();
        List<Link> actions = new ArrayList<>();
        if ("plain".equals(info.style()) && org.fxt.freexmltoolkit.service.yaml.YamlLint.hint(value, info.readAs()) != null) {
            actions.add(new Link(I18n.t("InspectorPanel.yaml-action-quote"), () -> replaceYamlValue(info, quotedYaml(value))));
        } else if (("single".equals(info.style()) || "double".equals(info.style())) && plainSafe(value)) {
            actions.add(new Link(I18n.t("InspectorPanel.yaml-action-unquote"), () -> replaceYamlValue(info, value)));
        }
        if (value.contains("\n") && !"literal".equals(info.style())) {
            actions.add(new Link(I18n.t("InspectorPanel.yaml-action-literal"), () -> replaceYamlValue(info, literalYaml(info, value))));
        }
        if (!actions.isEmpty()) {
            xsltLinks("InspectorPanel.yaml-actions", actions, false);
        }
    }

    /** {@code "text"} with backslashes, quotes and control characters escaped. */
    static String quotedYaml(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\t' -> out.append("\\t");
                default -> out.append(c);
            }
        }
        return out.append('"').toString();
    }

    /** Whether a value can be written plain and is still read as the same text. */
    static boolean plainSafe(String value) {
        if (value.isEmpty() || !value.strip().equals(value) || value.contains("\n") || value.contains(": ") || value.contains(" #")
                || "-?:,[]{}#&*!|>'\"%@`".indexOf(value.charAt(0)) >= 0 || value.endsWith(":")) {
            return false;
        }
        var tag = new org.snakeyaml.engine.v2.schema.CoreSchema().getScalarResolver().resolve(value, true);
        return org.snakeyaml.engine.v2.nodes.Tag.STR.equals(tag) && org.fxt.freexmltoolkit.service.yaml.YamlLint.hint(value, "string") == null;
    }

    /** A literal block ({@code |}) for a multi-line string, indented below its key. */
    private String literalYaml(org.fxt.freexmltoolkit.service.yaml.YamlStructure.Info info, String value) {
        String text = editorHost.getActiveViewText().orElse("");
        int keyStart = info.keyStart() >= 0 ? info.keyStart() : info.valueStart();
        int lineStart = text.lastIndexOf('\n', Math.max(0, keyStart - 1)) + 1;
        int column = keyStart - lineStart;
        String indent = " ".repeat(column + 2);
        boolean trailing = value.endsWith("\n");
        String body = trailing ? value.substring(0, value.length() - 1) : value;
        StringBuilder out = new StringBuilder(trailing ? "|" : "|-");
        for (String line : body.split("\n", -1)) {
            out.append('\n').append(line.isEmpty() ? "" : indent + line);
        }
        return out.toString();
    }

    private void replaceYamlValue(org.fxt.freexmltoolkit.service.yaml.YamlStructure.Info info, String replacement) {
        if (editorHost.replaceActiveTextRegion(info.valueStart(), info.valueEnd(), replacement)) {
            debounce.playFromStart();
        }
    }

    /**
     * The overview of a YAML document (caret on a comment, a blank line or {@code ---}; the Tree without
     * a selection): its documents with their top-level keys, the bound schema and how it was bound
     * (with an action to bind one via a {@code yaml-language-server} comment), and the anchors.
     */
    private void populateYamlOverview() {
        var structure = yamlStructure();
        yamlMode = true;
        xsltSection.setText("YAML");
        if (structure != null) {
            String text = editorHost.getActiveViewText().orElse("");
            List<Link> documents = new ArrayList<>();
            List<Integer> starts = documentLines(text);
            for (int i = 0; i < structure.documentKeys().size(); i++) {
                var keys = structure.documentKeys().get(i);
                String label = I18n.t("InspectorPanel.yaml-document", i + 1) + (keys.isEmpty() ? ""
                        : ": " + String.join(", ", keys.subList(0, Math.min(6, keys.size()))) + (keys.size() > 6 ? ", …" : ""));
                documents.add(i < starts.size() ? localLink(starts.get(i), label) : new Link(label, PLAIN));
            }
            xsltLinks("InspectorPanel.yaml-documents", documents, false);
        }
        var schema = editorHost.activeSchemaProperty().get();
        var source = editorHost.activeSchemaSourceProperty().get();
        List<Link> schemaLinks = new ArrayList<>();
        if (schema != null) {
            schemaLinks.add(new Link(schema.getName() + " · " + I18n.t("InspectorPanel.yaml-source-" + source.name()),
                    () -> editorHost.openFileAtLine(schema.toPath(), 1)));
        }
        schemaLinks.add(new Link(I18n.t(schema == null ? "InspectorPanel.yaml-bind-schema" : "InspectorPanel.yaml-change-schema"),
                this::bindYamlSchema));
        xsltLinks("InspectorPanel.yaml-schema", schemaLinks, false);
        if (structure != null && !structure.anchorList().isEmpty()) {
            xsltLinks("InspectorPanel.yaml-anchors", structure.anchorList().stream()
                    .map(a -> localLink(a.line(), "&" + a.anchor() + " · " + I18n.t("InspectorPanel.js-uses",
                            structure.aliasesOf(a.anchor()).size()))).toList(), false);
        }
        show(xsltSection, true);
    }

    /** The first line of each document (after {@code ---}, else 1). */
    private static List<Integer> documentLines(String text) {
        List<Integer> lines = new ArrayList<>();
        String[] all = text.split("\n", -1);
        boolean seenContent = false;
        for (int i = 0; i < all.length; i++) {
            if (all[i].startsWith("---")) {
                lines.add(i + 1);
                seenContent = true;
            } else if (!seenContent && !all[i].isBlank() && !all[i].startsWith("#") && !all[i].startsWith("%")) {
                lines.add(i + 1);
                seenContent = true;
            }
        }
        return lines;
    }

    /**
     * Binds a JSON Schema to the YAML document the way editors share: a {@code # yaml-language-server:
     * $schema=…} comment at the top (relative to the file), replacing one that is there; the binding
     * takes effect at once.
     */
    /** Asks for the JSON Schema to bind to a YAML file. */
    private static java.io.File chooseYamlSchemaFile(javafx.stage.Window owner) {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(I18n.t("InspectorPanel.yaml-bind-schema"));
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("JSON Schema", "*.json"));
        return chooser.showOpenDialog(owner);
    }

    private void bindYamlSchema() {
        java.util.function.Function<javafx.stage.Window, java.io.File> chooser =
                yamlSchemaChooser != null ? yamlSchemaChooser : InspectorPanel::chooseYamlSchemaFile;
        java.io.File file = chooser.apply(getScene() == null ? null : getScene().getWindow());
        if (file == null) {
            return;
        }
        var doc = editorHost.getActiveDocument().orElse(null);
        String location = file.toURI().toString();
        if (doc != null && doc.getPath() != null) {
            try {
                location = doc.getPath().toAbsolutePath().getParent().relativize(file.toPath().toAbsolutePath()).toString()
                        .replace('\\', '/');
                if (!location.startsWith(".")) {
                    location = "./" + location;
                }
            } catch (IllegalArgumentException e) {
                // another drive: the absolute URI
            }
        }
        String text = editorHost.getActiveViewText().orElse("");
        String line = "# yaml-language-server: $schema=" + location;
        var existing = java.util.regex.Pattern.compile("(?m)^#\\s*yaml-language-server:\\s*\\$schema=.*$").matcher(text);
        if (existing.find()) {
            editorHost.replaceActiveTextRegion(existing.start(), existing.end(), line);
        } else {
            editorHost.replaceActiveTextRegion(0, 0, line + "\n");
        }
        editorHost.setSchemaForActiveDocument(file);
        debounce.playFromStart();
    }

    // ----- JSON Schema documents -----------------------------------------------------------------

    /**
     * A value of a JSON Schema document: its role (property, definition, keyword …), the schema's
     * keywords as editable rows with suggestions, whether a property is required, references, a
     * sample instance, the description and the JSON Pointer - or, on the root, the overview.
     */
    private void populateJsonSchemaDocument(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        var doc = editorHost.getActiveDocument().orElse(null);
        String text = editorHost.getActiveViewText().orElse("");
        if (doc == null || doc.getFileType() != EditorFileType.JSON || text.length() > 2 * 1024 * 1024) {
            return;
        }
        var service = new org.fxt.freexmltoolkit.service.JsonService();
        if (!service.isJsonSchemaDocument(text)) {
            return;
        }
        com.google.gson.JsonElement root;
        try {
            root = service.parseAuto(text);
        } catch (RuntimeException e) {
            return;
        }
        List<Object> path = jsonPath(node);
        var result = JsonSchemaInspection.inspect(root, text, path, doc.getPath());
        jsonSchemaMode = true;
        jsonSchemaPath = result.schemaPath();
        if (path.equals(result.schemaPath())) {
            // a schema object: its keywords are the content - VALUE would only count them
            show(childContentHint, false);
            show(jsonTypeRow, false);
            updateValueSections();
        }
        setHeader(result.name(), result.kind(), result.type(), result.overview() ? "bi-filetype-json" : "bi-braces");
        kindValue.setText(result.kind());
        if (!nameField.isEditable()) {
            nameField.setText(result.name()); // an editable field holds the key the user renames
        }
        showValue(cssRow, cssValue, result.pointer());
        cssKey.setText(I18n.t("InspectorPanel.jsonPointer"));
        if (result.description() != null && !result.description().isBlank()) {
            showDescription(result.description());
        }
        // SCHEMA: the keywords of the schema the value belongs to
        if (result.schemaPath() != null) {
            jsonSchemaSection.setText(I18n.t("InspectorPanel.js-schema-section"));
            jsonSchemaDoc.setText("");
            show(jsonSchemaDoc, false);
            jsonSchemaList.setItems(result.keywords().stream().map(k -> new InspectorKeyValueList.Entry<>(k.name(), k.name(),
                    k.value(), !k.editable(), k.description(), null, k.choices())).toList());
            jsonSchemaList.setPlaceholderText(I18n.t("InspectorPanel.js-no-keywords"));
            jsonSchemaList.setOnValueCommit((entry, value) -> setSchemaKeyword(entry.item(), value));
            jsonSchemaList.setOnDelete(entry -> deleteSchemaKeyword(entry.item()));
            jsonKeywordChips.getChildren().clear();
            for (String keyword : result.missing()) {
                Button chip = new Button("+ " + keyword);
                chip.getStyleClass().add("fxt-inspector-chip");
                org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords.keyword(keyword)
                        .ifPresent(k -> chip.setTooltip(new javafx.scene.control.Tooltip(k.description())));
                chip.setOnAction(e -> addSchemaKeyword(keyword));
                jsonKeywordChips.getChildren().add(chip);
            }
            show(jsonKeywordsLabel, !result.missing().isEmpty());
            show(jsonKeywordChips, !result.missing().isEmpty());
            jsonRequiredCheck.setSelected(Boolean.TRUE.equals(result.required()));
            jsonRequiredCheck.setTooltip(new javafx.scene.control.Tooltip(I18n.t("InspectorPanel.js-required-tooltip")));
            show(jsonRequiredCheck, result.required() != null);
            jsonSampleValue.setText(result.sample() == null ? "" : result.sample());
            show(jsonSampleLabel, result.sample() != null);
            show(jsonSampleValue, result.sample() != null);
            show(jsonSchemaSection, true);
        }
        xsltSection.setText(I18n.t("InspectorPanel.js-references-section"));
        showItems(result.items());
        show(xsltSection, !xsltBox.getChildren().isEmpty());
    }

    /** The model node at a JSON path of the active document (found from any node of it), or {@code null}. */
    private org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode jsonModelAt(List<Object> path) {
        var any = currentJsonNode;
        if (any == null || path == null) {
            return null;
        }
        var root = any;
        while (root.getParent() != null && !(root.getParent() instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonDocument)) {
            root = root.getParent();
        }
        var current = root;
        for (Object segment : path) {
            if (current instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonObject object) {
                current = object.getProperty(String.valueOf(segment));
            } else if (current instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonArray array
                    && segment instanceof Integer index && index < array.getChildCount()) {
                current = array.getChild(index);
            } else {
                return null;
            }
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    private org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonObject schemaObject() {
        return jsonModelAt(jsonSchemaPath) instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonObject object
                ? object : null;
    }

    /**
     * A keyword value from the text typed into the SCHEMA list: a string for text keywords, a number
     * or boolean where the keyword wants one (refused otherwise), a list for "string, number" in
     * {@code type}, and JSON for the others (text when it is no JSON).
     */
    static org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode schemaKeywordValue(String keyword, String text) {
        String value = text == null ? "" : text.trim();
        var kind = org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords.keyword(keyword)
                .map(org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords.Keyword::kind).orElse(null);
        if (kind == org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords.Kind.STRING) {
            return new org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive(text == null ? "" : text);
        }
        if (kind == org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords.Kind.NUMBER
                || kind == org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords.Kind.INTEGER) {
            try {
                java.math.BigDecimal number = new java.math.BigDecimal(value);
                return new org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive(
                        number.scale() <= 0 ? (Number) number.toBigIntegerExact() : number);
            } catch (ArithmeticException | NumberFormatException e) {
                return null;
            }
        }
        if (kind == org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords.Kind.BOOLEAN) {
            return value.equals("true") || value.equals("false")
                    ? new org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive(Boolean.valueOf(value)) : null;
        }
        if (kind == org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords.Kind.TYPE && !value.startsWith("[")) {
            String[] names = value.split("\\s*[,|]\\s*");
            if (names.length == 1) {
                return new org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive(names[0]);
            }
            var array = new org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonArray();
            for (String name : names) {
                array.addChild(new org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive(name));
            }
            return array;
        }
        try {
            return org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeFactory.fromGsonElement(
                    com.google.gson.JsonParser.parseString(value.isEmpty() ? "\"\"" : value));
        } catch (RuntimeException e) {
            return new org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive(text);
        }
    }

    /** Sets (or adds) a keyword of the shown schema. */
    private void setSchemaKeyword(String keyword, String text) {
        var schema = schemaObject();
        var value = schemaKeywordValue(keyword, text);
        if (schema == null || value == null) {
            return;
        }
        var existing = schema.getProperty(keyword);
        if (existing != null && existing.serialize().equals(value.serialize())) {
            return;
        }
        editorHost.executeActiveJsonCommand(existing != null
                ? new org.fxt.freexmltoolkit.controls.jsoneditor.commands.ReplaceNodeCommand(existing, value)
                : new org.fxt.freexmltoolkit.controls.jsoneditor.commands.AddPropertyCommand(schema, keyword, value, -1));
    }

    private void deleteSchemaKeyword(String keyword) {
        var schema = schemaObject();
        var existing = schema == null ? null : schema.getProperty(keyword);
        if (existing != null) {
            editorHost.executeActiveJsonCommand(new org.fxt.freexmltoolkit.controls.jsoneditor.commands.DeleteNodeCommand(existing));
        }
    }

    /** Adds a keyword with a starting value that fits it. */
    private void addSchemaKeyword(String keyword) {
        var kind = org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords.keyword(keyword)
                .map(org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords.Keyword::kind).orElse(null);
        String initial = kind == null ? "\"\"" : switch (kind) {
            case NUMBER, INTEGER -> "0";
            case BOOLEAN -> keyword.equals("uniqueItems") ? "true" : "false";
            case TYPE -> "string";
            case ARRAY, STRING_ARRAY -> "[]";
            case SCHEMA -> keyword.equals("additionalProperties") ? "false" : "{}";
            case SCHEMA_MAP, OBJECT, SCHEMA_OR_ARRAY -> "{}";
            case SCHEMA_ARRAY -> "[]";
            default -> "";
        };
        setSchemaKeyword(keyword, initial);
    }

    /** Ticks / unticks a property in its parent schema's {@code required}. */
    @FXML
    public void onJsonRequiredToggled() {
        if (updating || jsonSchemaPath == null || jsonSchemaPath.size() < 2) {
            return;
        }
        String name = String.valueOf(jsonSchemaPath.get(jsonSchemaPath.size() - 1));
        var parent = jsonModelAt(jsonSchemaPath.subList(0, jsonSchemaPath.size() - 2));
        if (!(parent instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonObject owner)) {
            return;
        }
        var required = owner.getProperty("required");
        boolean on = jsonRequiredCheck.isSelected();
        if (on) {
            var item = new org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive(name);
            if (required instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonArray array) {
                editorHost.executeActiveJsonCommand(new org.fxt.freexmltoolkit.controls.jsoneditor.commands.AddArrayItemCommand(
                        array, array.getChildCount(), item));
            } else if (required == null) {
                var array = new org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonArray();
                array.addChild(item);
                editorHost.executeActiveJsonCommand(new org.fxt.freexmltoolkit.controls.jsoneditor.commands.AddPropertyCommand(
                        owner, "required", array, -1));
            }
        } else if (required instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonArray array) {
            for (var child : array.getChildren()) {
                if (child instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive p && name.equals(String.valueOf(p.getValue()))) {
                    editorHost.executeActiveJsonCommand(new org.fxt.freexmltoolkit.controls.jsoneditor.commands.DeleteNodeCommand(child));
                    break;
                }
            }
        }
    }

    /** "String", "Object", … for a JSON node type. */
    private static String jsonKindLabel(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType type) {
        return I18n.t("InspectorPanel.json-kind-" + type.name().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * A JSON scalar from a fixed set - the schema's {@code enum} / {@code const}, or a boolean - is
     * picked from the drop-down.
     *
     * @return whether the drop-down replaces the text field
     */
    private boolean showJsonValueChoice(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node,
            org.fxt.freexmltoolkit.service.jsonschema.SchemaView view) {
        jsonChoices.clear();
        List<String> items = new ArrayList<>();
        String current = jsonText(node);
        if (view != null && view.known() && !view.allowedValues().isEmpty()) {
            for (EntryHelperModel.Entry entry : editorHost.activeJsonEntryHelpers(EditorHost.EntryHelperList.VALUES)) {
                jsonChoices.put(entry.name(), entry);
                items.add(entry.name());
            }
        } else if (node.getNodeType() == org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType.BOOLEAN) {
            items.addAll(List.of("true", "false"));
        }
        if (items.isEmpty()) {
            return false;
        }
        valueChoiceCombo.getItems().setAll(items);
        valueChoiceCombo.setValue(current);
        valueChoiceCombo.setPromptText(I18n.t("InspectorPanel.choose-a-value"));
        show(valueChoiceCombo, true);
        show(xmlTextArea, false);
        return true;
    }

    /** @return the scalar as JSON text ({@code "a"}, {@code 1}, {@code true}, {@code null}) */
    private static String jsonText(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        if (node instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive p) {
            return jsonElement(p.getValue()).toString();
        }
        return "";
    }

    private static com.google.gson.JsonElement jsonElement(Object value) {
        if (value == null) {
            return com.google.gson.JsonNull.INSTANCE;
        }
        if (value instanceof Boolean b) {
            return new com.google.gson.JsonPrimitive(b);
        }
        if (value instanceof Number n) {
            return new com.google.gson.JsonPrimitive(n);
        }
        return new com.google.gson.JsonPrimitive(value.toString());
    }

    /**
     * @return why the Value field's text cannot be taken over for the selected scalar's type ("not a
     * number"), or {@code null} when it can
     */
    private String jsonParseProblem(String text) {
        if (!(currentJsonNode instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive p)) {
            return null;
        }
        try {
            org.fxt.freexmltoolkit.controls.jsoneditor.grid.JsonValueParser.parse(text, p.getNodeType());
            return null;
        } catch (IllegalArgumentException e) {
            return I18n.t("InspectorPanel.json-not-a-" + p.getNodeType().name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    /** The JSON counterpart of {@link #checkValueNow}: the typed text against its type and the schema. */
    private void checkJsonValueNow() {
        if (!(currentJsonNode instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive p)) {
            return;
        }
        String text = valueChoiceCombo.isVisible() ? null : xmlTextArea.getText();
        String problem = text == null ? null : jsonParseProblem(text);
        if (problem == null) {
            com.google.gson.JsonElement value = text == null ? jsonElement(p.getValue())
                    : jsonElement(org.fxt.freexmltoolkit.controls.jsoneditor.grid.JsonValueParser.parse(text, p.getNodeType()));
            problem = org.fxt.freexmltoolkit.service.jsonschema.JsonValueCheck.problem(jsonValueView, value);
        }
        if (problem != null) {
            showValueCheck(false, problem);
        } else if (jsonValueView != null && jsonValueView.known()) {
            showValueCheck(true, null);
            valueCheckText.setText(I18n.t("InspectorPanel.json-value-fits"));
        } else {
            show(valueCheckBox, false);
        }
        updateValueSections();
    }

    /** PROBLEMS of the selected JSON value: the validation problems whose instance pointer names it. */
    private void showJsonProblems() {
        showProblems(editorHost.activeJsonNodeProblems());
    }

    /** Header path of a JSON value: its ancestors from the root value, each a link that selects it. */
    private void showJsonAncestors(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        java.util.LinkedList<Ancestor> chain = new java.util.LinkedList<>();
        for (var p = node.getParent(); p != null && !(p instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonDocument);
                p = p.getParent()) {
            var target = p;
            chain.addFirst(new Ancestor(jsonLabel(p), () -> editorHost.selectActiveJsonNode(target)));
        }
        fillAncestors(chain);
    }

    /**
     * Fills the JSON Schema section from the active document's bound schema (hidden without one):
     * title and description as text, the other facts as rows.
     */
    private void showJsonSchema(org.fxt.freexmltoolkit.service.jsonschema.SchemaView view,
            org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node,
            org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaResolver resolver) {
        if (resolver == null || view == null) {
            show(jsonSchemaSection, false);
            return;
        }
        List<Object> path = schemaPath(node);
        boolean required = false;
        if (!path.isEmpty() && path.get(path.size() - 1) instanceof String key) {
            required = resolver.at(path.subList(0, path.size() - 1), null).required().contains(key);
        }
        String doc = view.known() ? jsonDescription(view) : null;
        jsonSchemaDoc.setText(doc == null ? "" : doc);
        show(jsonSchemaDoc, doc != null);
        jsonSchemaList.setItems(jsonSchemaEntries(view, required).stream()
                .filter(e -> !"InspectorPanel.json-description".equals(e.item())).toList());
        jsonSchemaList.setPlaceholderText(I18n.t("InspectorPanel.json-not-described"));
        show(jsonSchemaSection, true);
    }

    /** "Title - description", either one alone, or {@code null}. */
    private static String jsonDescription(org.fxt.freexmltoolkit.service.jsonschema.SchemaView view) {
        if (view.title() != null && view.description() != null) {
            return view.title() + " - " + view.description();
        }
        return view.description() != null ? view.description() : view.title();
    }

    /** The rows of the JSON Schema section (read-only). */
    static List<InspectorKeyValueList.Entry<String>> jsonSchemaEntries(
            org.fxt.freexmltoolkit.service.jsonschema.SchemaView view, boolean required) {
        List<InspectorKeyValueList.Entry<String>> rows = new ArrayList<>();
        if (!view.known()) {
            return rows;
        }
        java.util.function.BiConsumer<String, String> add = (key, value) -> {
            if (value != null && !value.isBlank()) {
                rows.add(new InspectorKeyValueList.Entry<>(key, I18n.t(key), value, true, value));
            }
        };
        add.accept("InspectorPanel.json-type", view.typeText());
        if (required) {
            add.accept("InspectorPanel.json-required", I18n.t("InspectorPanel.json-yes"));
        }
        add.accept("InspectorPanel.json-description", view.title() != null && view.description() != null
                ? view.title() + " - " + view.description()
                : view.description() != null ? view.description() : view.title());
        if (!view.allowedValues().isEmpty()) {
            add.accept("InspectorPanel.json-allowed", String.join(", ",
                    view.allowedValues().stream().map(Object::toString).toList()));
        }
        add.accept("InspectorPanel.json-default", view.defaultValue() == null ? null : view.defaultValue().toString());
        add.accept("InspectorPanel.json-format", view.format());
        if (view.deprecated()) {
            add.accept("InspectorPanel.json-deprecated", I18n.t("InspectorPanel.json-yes"));
        }
        view.constraints().forEach((keyword, value) ->
                rows.add(new InspectorKeyValueList.Entry<>(keyword, keyword, value, true, null)));
        if (!view.properties().isEmpty()) {
            List<String> names = new ArrayList<>();
            view.properties().values().forEach(p -> names.add(p.required() ? p.name() + " *" : p.name()));
            add.accept("InspectorPanel.json-properties", String.join(", ", names));
        }
        return rows;
    }

    /** The path a bound schema describes a model node at (without a YAML document's index). */
    static List<Object> schemaPath(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        return org.fxt.freexmltoolkit.controls.jsoneditor.grid.JsonEntryHelperModel.schemaPath(node);
    }

    /** The instance path of a model node: keys of object members, indices of array items. */
    static List<Object> jsonPath(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        return org.fxt.freexmltoolkit.controls.jsoneditor.grid.JsonEntryHelperModel.instancePath(node);
    }

    /** The scalar value, unquoted, for primitives; a type summary for objects/arrays. */
    private String jsonValue(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        if (node instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive p) {
            Object v = p.getValue();
            return v == null ? "null" : v.toString();
        }
        String s = node.getValueAsString();
        return s == null ? "" : s;
    }

    /** {@code [i]} for array items, {@code $} for the root value (keys are shown directly). */
    private String jsonLabel(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        var parent = node.getParent();
        if (parent != null && parent.getParent() instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonDocument document
                && document.isDocumentStream()) {
            return I18n.t("InspectorPanel.yaml-document", parent.indexOf(node) + 1); // a document of a YAML stream
        }
        if (node.getParent() instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonDocument document
                && document.isDocumentStream()) {
            return I18n.t("InspectorPanel.yaml-documents");
        }
        return org.fxt.freexmltoolkit.controls.jsoneditor.grid.JsonGridAdapter.labelOf(node);
    }

    /** Nesting level below the root value (the root value is 0, like the root element of XML). */
    private int jsonDepth(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        int depth = 0;
        for (var n = node.getParent(); n != null && !(n instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonDocument);
                n = n.getParent()) {
            depth++;
        }
        return depth;
    }

    private String xmlXPath(XmlNode node) {
        return XmlNodeXPath.positional(node);
    }

    private int xmlDepth(XmlNode node) {
        int depth = 0;
        for (XmlNode n = node.getParent(); n instanceof XmlElement; n = n.getParent()) {
            depth++;
        }
        return depth;
    }

    private void commitAddConstraint() {
        AddIdentityConstraintCommand.Kind kind = switch (constraintKindCombo.getValue()) {
            case "keyref" -> AddIdentityConstraintCommand.Kind.KEYREF;
            case "unique" -> AddIdentityConstraintCommand.Kind.UNIQUE;
            default -> AddIdentityConstraintCommand.Kind.KEY;
        };
        boolean added = editorHost.addActiveIdentityConstraint(kind,
                constraintNameField.getText(), constraintSelectorField.getText(),
                List.of(constraintFieldField.getText() == null ? "" : constraintFieldField.getText()),
                constraintReferField.getText());
        if (added) {
            constraintNameField.clear();
            constraintSelectorField.clear();
            constraintFieldField.clear();
            constraintReferField.clear();
        }
    }

    private void showXsdSections(boolean visible) {
        show(typeFacetsSection, visible);
        show(cardUseSection, visible);
        show(advancedSection, visible);
        show(xsdValueSection, visible);
        show(derivationSection, visible);
        show(definitionSection, visible);
        show(usedInSection, visible);
        if (!visible) {
            show(xsltSection, false);
            show(debugSection, false);
        }
        show(schemaSection, visible);
        show(constraintsSection, visible);
        show(docSection, visible);
    }

    /** Shows the empty-state hint below the header, or hides it for {@code null}. */
    private void showEmptyHint(String text) {
        boolean shown = text != null;
        emptyHint.setText(shown ? text : "");
        emptyHint.setVisible(shown);
        emptyHint.setManaged(shown);
    }

    /** @return the empty-state hint currently shown, or {@code null} (for tests) */
    String emptyHintText() {
        return emptyHint.isVisible() ? emptyHint.getText() : null;
    }

    /** Text/caret mode (no XSD node): show read-only Node & XPath, hide the editable rows. */
    private void populateCaret() {
        var docOpt = editorHost.getActiveDocument();
        if (docOpt.isEmpty()) {
            showEmptyHint(org.fxt.freexmltoolkit.i18n.I18n.t("InspectorPanel.hint.noDocument"));
            setHeader(PLACEHOLDER, null);
            kindValue.setText(PLACEHOLDER);
            nameField.setText("");
            xpathValue.setText(PLACEHOLDER);
        } else if (docOpt.get().getFileType() == EditorFileType.JSON) {
            boolean text = editorHost.activeViewModeProperty().get() == org.fxt.freexmltoolkit.controls.shell.editor.ViewMode.TEXT;
            showEmptyHint(org.fxt.freexmltoolkit.i18n.I18n.t(text ? "InspectorPanel.hint.caretOnKey" : "InspectorPanel.hint.selectNode"));
            setHeader(PLACEHOLDER, I18n.t("InspectorPanel.json"), null, "bi-braces");
            kindValue.setText(I18n.t("InspectorPanel.json"));
            nameField.setText("");
            xpathValue.setText(PLACEHOLDER);
        } else if (docOpt.get().getFileType() == EditorFileType.YAML) {
            // the path of the key or value at the caret, as JSONPath (documents up to 1 MB)
            String text = editorHost.getActiveViewText().orElse("");
            java.util.List<Object> path = text.length() > 1024 * 1024 ? null
                    : org.fxt.freexmltoolkit.service.yaml.YamlDocument.parse(text)
                            .pathAt(editorHost.activeCaretProperty().get());
            boolean textView = editorHost.activeViewModeProperty().get() == org.fxt.freexmltoolkit.controls.shell.editor.ViewMode.TEXT;
            if (path == null || !textView) {
                showEmptyHint(org.fxt.freexmltoolkit.i18n.I18n.t(textView ? "InspectorPanel.hint.caretOnKey" : "InspectorPanel.hint.selectNode"));
                path = null;
                populateYamlOverview();
            }
            String key = path != null && !path.isEmpty() && path.get(path.size() - 1) instanceof String k ? k : null;
            setHeader(key != null ? key : PLACEHOLDER, "YAML", null, "bi-filetype-yml");
            kindValue.setText("YAML");
            nameField.setText(key != null ? key : "");
            xpathValue.setText(path != null ? org.fxt.freexmltoolkit.service.yaml.YamlDocument.toJsonPath(path)
                    : PLACEHOLDER);
        } else {
            // the caret is an offset into the text as shown: no write-back of deferred grid edits
            String text = editorHost.getActiveViewText().orElse("");
            int caret = editorHost.activeCaretProperty().get();
            NodeXPathInfo info = NodeXPathInfo.fromCaret(xpathCalculator, text, caret);
            if (info.depth() == 0) {
                showEmptyHint(org.fxt.freexmltoolkit.i18n.I18n.t("InspectorPanel.hint.caretOnElement"));
            }
            setHeader(blankToPlaceholder(info.name()), info.kind());
            kindValue.setText(info.kind());
            nameField.setText(PLACEHOLDER.equals(blankToPlaceholder(info.name())) ? "" : info.name());
            xpathValue.setText(info.xpath());
            showDepth(info.depth() > 0 ? info.depth() - 1 : -1);
        }
        nameField.setEditable(false);
        for (HBox r : new HBox[]{typeRow, minRow, maxRow, useRow, formRow, nillableRow, abstractRow, fixedRow, substRow}) {
            showRow(r, false);
        }
        show(docBox, false);
        showXsdSections(false);
        show(namespaceSection, false);
        showValueSections(false);
    }

    private void setHeader(String name, String kind) {
        setHeader(name, kind, null, null);
    }

    /**
     * Node header: the title (the kind stands in for a node without a name), the subtitle
     * "Kind · type" and the kind icon in the tile ({@code null} keeps the element icon).
     */
    private void setHeader(String name, String kind, String type, String icon) {
        boolean hasKind = kind != null && !PLACEHOLDER.equals(kind) && !kind.isBlank();
        boolean hasType = type != null && !PLACEHOLDER.equals(type) && !type.isBlank();
        boolean noName = name == null || name.isBlank() || PLACEHOLDER.equals(name);
        nodeHeaderName.setText(noName && hasKind ? kind : noName ? PLACEHOLDER : name);
        nodeHeaderKind.setText(hasKind ? kind : "");
        nodeHeaderType.setText(hasType ? type : "");
        show(nodeHeaderKind, hasKind);
        show(nodeHeaderType, hasType);
        show(subtitleDot, hasKind && hasType);
        show(subtitleBox, hasKind || hasType);
        nodeIcon.setIconLiteral(icon != null ? icon : "bi-code-slash");
    }

    /** Fills the facet list for {@code node}: own facets editable, inherited ones read-only. */
    private void updateFacets(XsdNode node, XsdNode schemaRoot) {
        inheritedFacets.clear();
        if (node == null || !facetsApplicable(node, schemaRoot)) {
            facetList.setItems(List.of());
            return;
        }
        java.util.List<XsdFacet> inline = SchemaFacets.collect(node);
        java.util.List<XsdFacet> facets = new java.util.ArrayList<>(inline);
        java.util.List<XsdFacet> inherited = new java.util.ArrayList<>();
        // An element/attribute referencing a named type (no inline facets): the referenced type's
        // full effective facets are inherited (own + restriction-base chain + list/union).
        if (inline.isEmpty() && (node instanceof XsdElement || node instanceof XsdAttribute)) {
            inherited.addAll(SchemaFacets.resolveReferencedTypeFacets(node, schemaRoot));
        }
        // A type node (simple type / element with an inline restriction): its restriction-base
        // chain and any xs:list item / xs:union member facets are inherited (read-only), shown
        // alongside its own inline facets.
        inherited.addAll(SchemaFacets.resolveBaseChainFacets(node, schemaRoot));
        inherited.addAll(SchemaFacets.resolveListUnionFacets(node, schemaRoot));
        inheritedFacets.addAll(inherited);
        facets.addAll(inherited);
        offerFacets(SchemaFacets.applicableFacets(node, schemaRoot));
        List<InspectorKeyValueList.Entry<XsdFacet>> rows = new ArrayList<>();
        for (XsdFacet facet : facets) {
            boolean readOnly = inheritedFacets.contains(facet);
            rows.add(new InspectorKeyValueList.Entry<>(facet, facet.getFacetType().getXmlName(), facet.getValue(),
                    readOnly, readOnly ? I18n.t("InspectorPanel.inherited-from-the-referenced-named-type") : null));
        }
        facetList.setItems(rows);
    }

    /** Limits the add row to the facets the node's base type allows. */
    private void offerFacets(java.util.Set<org.fxt.freexmltoolkit.controls.v2.model.XsdFacetType> allowed) {
        var selected = facetTypeCombo.getValue();
        facetTypeCombo.getItems().setAll(
                java.util.Arrays.stream(org.fxt.freexmltoolkit.controls.v2.model.XsdFacetType.values())
                        .filter(allowed::contains).toList());
        facetTypeCombo.setValue(selected != null && allowed.contains(selected) ? selected : null);
    }

    /**
     * Facets are meaningful for a node that bears a simple-type restriction at one level: an
     * attribute, a simple type / restriction / list / union, or an element with an inline
     * restriction or a {@code type} reference to a named simple type (inherited facets). For the
     * schema root and complex-type containers they must NOT be shown — otherwise
     * {@link SchemaFacets#collect} aggregates every facet of every global type.
     */
    private static boolean facetsApplicable(XsdNode node, XsdNode schemaRoot) {
        if (node == null) {
            return false;
        }
        if (node instanceof XsdAttribute) {
            return true;
        }
        boolean simpleTypeNode = switch (node.getNodeType()) {
            case SIMPLE_TYPE, RESTRICTION, LIST, UNION -> true;
            default -> false;
        };
        return simpleTypeNode
                || (node instanceof XsdElement
                && (SchemaFacets.findRestriction(node) != null
                || !SchemaFacets.resolveReferencedTypeFacets(node, schemaRoot).isEmpty()));
    }

    private void updateValidationBadge(EditorHost.ValidationStatus status) {
        if (status == null || status.state() == EditorHost.ValidationState.NOT_VALIDATED) {
            validationBadge.setVisible(false);
            validationBadge.setManaged(false);
            return;
        }
        boolean valid = status.state() == EditorHost.ValidationState.VALID;
        // Well-formed without a schema is no "valid": neutral, like the Validation panel.
        // A schema the document refers to but that was not found: a warning, never a green "valid"
        boolean schemaMissing = valid && editorHost.activeMissingSchemaProperty().get() != null;
        boolean noSchema = schemaMissing || (valid
                && org.fxt.freexmltoolkit.controls.shell.editor.EditorActions.WELL_FORMED_NO_SCHEMA.equals(status.summary()));
        IconifyIcon icon = new IconifyIcon(schemaMissing ? "bi-exclamation-triangle-fill" : noSchema ? "bi-info-circle-fill"
                : valid ? "bi-check-circle-fill" : "bi-x-circle-fill");
        icon.setIconSize(12);
        validationBadge.setGraphic(icon);
        validationBadge.setText(status.summary());
        validationBadge.getStyleClass().removeAll("fxt-inspector-valid-badge", "fxt-inspector-invalid-badge",
                "fxt-inspector-neutral-badge");
        validationBadge.getStyleClass().add(noSchema ? "fxt-inspector-neutral-badge"
                : valid ? "fxt-inspector-valid-badge" : "fxt-inspector-invalid-badge");
        validationBadge.setVisible(true);
        validationBadge.setManaged(true);
    }

    // ----- small helpers ---------------------------------------------------

    /**
     * Copies the path of the node shown: the positional XPath of a selected XML node, the schema
     * XPath of a selected XSD node, the JSONPath of a JSON node, or the element at the caret.
     */
    @FXML
    public void copyXPathToClipboard() {
        String xpath = currentXmlNode != null
                ? (currentXmlNode instanceof XmlElement ? qualifiedXPath(currentXmlNode) : XmlNodeXPath.positional(currentXmlNode))
                : currentXsdNode != null || currentJsonNode != null
                ? xpathValue.getText()
                : caretElement().map(XmlElementAtCaret.Result::xpath).orElse(xpathValue.getText());
        if (xpath != null && !xpath.isBlank() && !xpath.equals("/") && !PLACEHOLDER.equals(xpath)) {
            copyToClipboard(xpath);
        }
    }

    /**
     * Copies the source of the node shown (XML, XSD or JSON), or of the element at the caret. A
     * repeating group selected as a whole in the XML grid copies every member, one per line.
     */
    @FXML
    public void copyNodeToClipboard() {
        var group = currentXmlNode != null ? editorHost.activeSelectedXmlGroup()
                : java.util.List.<XmlElement>of();
        String xml = !group.isEmpty()
                ? org.fxt.freexmltoolkit.controls.v2.xmleditor.view.XmlCanvasView.serialize(group)
                : currentXmlNode != null
                ? currentXmlNode.serialize(0)
                : currentXsdNode != null
                ? new org.fxt.freexmltoolkit.controls.v2.editor.serialization.XsdSerializer()
                        .serializeNodeOnly(currentXsdNode)
                : currentJsonNode != null
                ? currentJsonNode.serialize()
                : caretElement().map(XmlElementAtCaret.Result::xml).orElse(null);
        if (xml != null && !xml.isEmpty()) {
            copyToClipboard(xml);
        }
    }

    /** @return the element enclosing the editor caret (text mode), if any. */
    private java.util.Optional<XmlElementAtCaret.Result> caretElement() {
        return XmlElementAtCaret.at(editorHost.getActiveViewText().orElse(""), editorHost.activeCaretProperty().get());
    }

    private static void copyToClipboard(String text) {
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(text);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    /** Toggles a key/value row and all its children (so the child control's own visibility reflects it). */
    private static void showRow(HBox row, boolean visible) {
        show(row, visible);
        for (Node child : row.getChildren()) {
            show(child, visible);
        }
    }

    private void commitOnEnterAndBlur(TextField field, Runnable edit) {
        field.setOnAction(e -> commit(edit));
        field.focusedProperty().addListener((o, was, isNow) -> {
            if (!isNow) {
                commit(edit);
            }
        });
    }

    private String blankToPlaceholder(String s) {
        return (s == null || s.isBlank()) ? PLACEHOLDER : s;
    }

    // ----- test/observer accessors ----------------------------------------

    /** @return the current "Node &amp; XPath" XPath value (for tests/observers). */
    public String getXPathText() {
        return xpathValue.getText();
    }

    /** @return whether the Name field is currently editable (for tests/observers). */
    public boolean isNameEditable() {
        return nameField.isEditable();
    }

    /** @return the current node name (for tests/observers). */
    public String getNodeNameText() {
        String t = nameField.getText();
        return t == null || t.isBlank() ? PLACEHOLDER : t;
    }

    /** @return the current type value (for tests/observers). */
    public String getTypeText() {
        String t = typePicker.getEditor().getText();
        return t == null ? "" : t.trim();
    }

    /** @return the current Kind value (for tests/observers). */
    public String getKindText() {
        String t = kindValue.getText();
        return t == null ? "" : t;
    }

    /** @return the current App-info text shown in the editable XSD-node appinfo area (for tests). */
    public String getAppinfoText() {
        String t = appinfoArea.getText();
        return t == null ? "" : t;
    }

    /** @return the current Documentation text shown in the editable XSD-node doc area (for tests). */
    public String getDocumentationText() {
        return docEditor.getCombinedText();
    }

    /** @return the value shown for a selected JSON node (for tests/observers). */
    public String getJsonValueText() {
        return xmlTextArea.getText() == null ? "" : xmlTextArea.getText();
    }

    /** @return the XSD-derived type shown for a selected XML element (for tests/observers). */
    public String getSchemaTypeText() {
        return xmlSchemaTypeValue.getText() == null ? "" : xmlSchemaTypeValue.getText();
    }

    /** @return the XSD-derived documentation shown for a selected XML element (for tests/observers). */
    public String getSchemaDocText() {
        return xmlSchemaDocValue.getText() == null ? "" : xmlSchemaDocValue.getText();
    }

    /** @return the sibling elements listed, " *" marking required ones (for tests/observers). */
    public List<String> getSiblingChipTexts() {
        return siblingsPane.getChildren().stream().filter(n -> n instanceof javafx.scene.control.Button)
                .map(n -> ((javafx.scene.control.Button) n).getText()).toList();
    }

    /** @return the VALID CHILDREN / VALID PROPERTIES chips (for tests/observers). */
    public List<String> getValidChildChipTexts() {
        return chipTexts(validChildrenPane);
    }

    /** @return the EXAMPLE VALUES chips (for tests/observers). */
    public List<String> getExampleValueChipTexts() {
        return chipTexts(exampleValuesPane);
    }

    private static List<String> chipTexts(javafx.scene.layout.FlowPane pane) {
        return pane.getChildren().stream().filter(n -> n instanceof javafx.scene.control.Button)
                .map(n -> ((javafx.scene.control.Button) n).getText()).toList();
    }

    /** @return the sibling chips that are disabled (cannot be added any more; for tests). */
    public List<String> getDisabledSiblingChipTexts() {
        return siblingsPane.getChildren().stream().filter(n -> n instanceof javafx.scene.control.Button && n.isDisable())
                .map(n -> ((javafx.scene.control.Button) n).getText()).toList();
    }

    /** @return the number of valid child elements listed (for tests/observers). */
    public int getValidChildCount() {
        return (int) validChildrenPane.getChildren().stream()
                .filter(n -> n instanceof javafx.scene.control.Button).count();
    }

    /** @return the Depth row, "" when hidden (for tests/observers). */
    public String getDepthText() {
        return rowText(depthRow, depthValue);
    }

    /** @return attribute name → schema badge ("xs:ID *"; "" without one) of the XML attribute rows (for tests). */
    public java.util.Map<String, String> getXmlAttributeBadges() {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        for (var entry : xmlAttrList.getItems()) {
            out.put(entry.name(), entry.badge() == null ? "" : entry.badge());
        }
        return out;
    }

    /** @return the "declared, not set" attribute chips, e.g. "+ id *" (for tests/observers). */
    public List<String> getMissingAttributeChips() {
        if (!missingAttrBox.isVisible()) {
            return List.of();
        }
        return missingAttrPane.getChildren().stream()
                .filter(n -> n instanceof javafx.scene.control.Button)
                .map(n -> ((javafx.scene.control.Button) n).getText()).toList();
    }

    /** @return whether DOCUMENTATION &amp; REFS is shown (for tests/observers). */
    public boolean isDocSectionVisible() {
        return docSection.isVisible();
    }

    /** @return the "Declared in …" line of a schema-bound XML element, "" when hidden (for tests/observers). */
    public String getDeclarationText() {
        return declarationBox.isVisible() && declarationInfo.getText() != null ? declarationInfo.getText() : "";
    }

    /** @return the facet hint shown instead of the add row, "" when hidden (for tests/observers). */
    public String getFacetHintText() {
        return facetHint.isVisible() && facetHint.getText() != null ? facetHint.getText() : "";
    }

    /** @return the number of example values listed (for tests/observers). */
    public int getExampleValueCount() {
        return exampleValuesPane.getChildren().size();
    }

    /** @return the facet types the add row currently offers (for tests/observers). */
    public List<org.fxt.freexmltoolkit.controls.v2.model.XsdFacetType> getOfferedFacetTypes() {
        return List.copyOf(facetTypeCombo.getItems());
    }

    /** @return the number of facets currently shown (for tests/observers). */
    public int getFacetCount() {
        return facetList.size();
    }

    /** @return how many of the shown facets are read-only inherited (for tests/observers). */
    public int getInheritedFacetCount() {
        return inheritedFacets.size();
    }

    /** @return the number of identity constraints / assertions shown (for tests/observers). */
    public int getConstraintCount() {
        return constraintsTable.getItems().size();
    }

    /** @return the number of XML attributes currently shown (for tests/observers). */
    public int getXmlAttributeCount() {
        return xmlAttrList.size();
    }

    /** @return the element namespace prefix shown (for tests/observers). */
    public String getNamespacePrefixText() {
        return nsPrefixField.getText() == null ? "" : nsPrefixField.getText();
    }

    /** @return the element namespace URI shown (for tests/observers). */
    public String getNamespaceUriText() {
        return nsUriField.getText() == null ? "" : nsUriField.getText();
    }

    /** @return whether the NAMESPACE section is visible (for tests/observers). */
    public boolean isNamespaceSectionVisible() {
        return namespaceSection.isVisible();
    }

    /** @return whether the editable Text box is visible (hidden for container elements). */
    public boolean isXmlTextVisible() {
        return xmlTextBox.isVisible();
    }

    /** @return the comment/CDATA/text CONTENT editor value (for tests/observers). */
    public String getContentText() {
        return contentArea.getText() == null ? "" : contentArea.getText();
    }

    /** @return whether the CONTENT section is visible (for tests/observers). */
    public boolean isContentSectionVisible() {
        return contentSection.isVisible();
    }

    /** @return the processing-instruction target shown (for tests/observers). */
    public String getPiTargetText() {
        return piTargetField.getText() == null ? "" : piTargetField.getText();
    }

    /** @return whether the PROCESSING INSTRUCTION section is visible (for tests/observers). */
    public boolean isPiSectionVisible() {
        return piSection.isVisible();
    }

    /** @return the XML declaration version shown (for tests/observers). */
    public String getDeclarationVersionText() {
        return declVersionField.getText() == null ? "" : declVersionField.getText();
    }

    /** @return the text of a value row, or "" while the row is hidden */
    private static String rowText(HBox row, Label value) {
        return row.isVisible() && value.getText() != null ? value.getText() : "";
    }

    /** @return the caret position row ("Ln x · Col y"), "" when hidden (for tests/observers). */
    public String getPositionText() {
        return rowText(positionRow, positionValue);
    }

    /** @return the Namespace row, "" when hidden (for tests/observers). */
    public String getNamespaceText() {
        return rowText(namespaceRow, namespaceValue);
    }

    /** @return the Base type row, "" when hidden (for tests/observers). */
    public String getBaseTypeText() {
        return rowText(baseTypeRow, baseTypeValue);
    }

    /** @return the Derivation row, "" when hidden (for tests/observers). */
    public String getDerivationText() {
        return rowText(derivationRow, derivationValue);
    }

    /** @return the Order row ("2 of 6 · sequence"), "" when hidden (for tests/observers). */
    public String getOrderText() {
        return rowText(orderRow, orderValue);
    }

    /** @return the value-check message, "" when no check is shown (for tests/observers). */
    public String getValueCheckText() {
        return valueCheckBox.isVisible() && valueCheckText.getText() != null ? valueCheckText.getText() : "";
    }

    /** @return whether the shown value check passed (for tests/observers). */
    public boolean isValueCheckOk() {
        return valueCheckBox.isVisible() && valueCheckBox.getStyleClass().contains("fxt-inspector-check-ok");
    }

    /** @return the number of USED IN rows (for tests/observers). */
    public int getUsedInCount() {
        return usedInBox.isVisible() ? usedInList.getChildren().size() : 0;
    }

    /** @return the header subtitle, e.g. "Element · xs:string" (for tests/observers). */
    public String getHeaderSubtitleText() {
        String kind = nodeHeaderKind.isVisible() ? nodeHeaderKind.getText() : "";
        String type = nodeHeaderType.isVisible() ? nodeHeaderType.getText() : "";
        return kind.isEmpty() ? type : type.isEmpty() ? kind : kind + " · " + type;
    }

    /** @return the kind icon shown in the header tile (for tests/observers). */
    public String getHeaderIconLiteral() {
        return nodeIcon.getIconLiteral();
    }

    /** @return whether the top bar's star marks the active file as a favourite (for tests/observers). */
    public boolean isFavoriteStarActive() {
        return favoriteButton.getStyleClass().contains("fxt-inspector-star-active");
    }

    /** @return whether the XML DECLARATION section is visible (for tests/observers). */
    public boolean isDeclarationSectionVisible() {
        return declarationSection.isVisible();
    }
}
