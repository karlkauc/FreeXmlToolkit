package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.nio.file.Path;
import java.util.Locale;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.theme.ActionColor;
import org.fxt.freexmltoolkit.controls.theme.SemanticIcon;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.domain.EntrySource;
import org.fxt.freexmltoolkit.domain.SchemaCatalogRef;
import org.fxt.freexmltoolkit.domain.SchemaEntryStatus;
import org.fxt.freexmltoolkit.domain.SchemaLibraryEntry;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.SchemaCacheEntry;
import org.fxt.freexmltoolkit.service.SchemaLibraryService;
import org.fxt.freexmltoolkit.service.SchemaLibraryServiceImpl;
import org.fxt.freexmltoolkit.service.SchemaResourceCache;
import org.fxt.freexmltoolkit.service.XmlService;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * The Schema Library page, a tab in the main editor area opened by the Schema Library activity
 * (like Settings): namespace mappings, registered XML catalogs and the remote schema cache, in
 * labelled tabs with the full editor width. All disk/network work runs on the shared executor.
 */
public class SchemaLibraryView extends VBox {

    private final EditorHost editorHost;
    private final SchemaLibraryService library;
    private final SchemaResourceCache cache;
    private final XmlService xmlService;

    @FXML private TabPane tabs;
    @FXML private Tab mappingsTab;
    @FXML private Tab catalogsTab;
    @FXML private Tab cacheTab;
    @FXML private Tab schemaStoreTab;
    @FXML private javafx.scene.control.CheckBox schemaStoreEnabled;
    @FXML private TextField schemaStoreUrl;
    @FXML private Button schemaStoreUpdate;
    @FXML private Label schemaStoreInfo;
    @FXML private TextField schemaStoreTry;
    @FXML private Label schemaStoreTryResult;

    // Mappings
    @FXML private TextField filter;
    private final FilteredList<SchemaLibraryEntry> filtered;
    @FXML private TableView<SchemaLibraryEntry> mappings;
    @FXML private TableColumn<SchemaLibraryEntry, SchemaLibraryEntry> statusColumn;
    @FXML private TableColumn<SchemaLibraryEntry, String> namespaceColumn;
    @FXML private TableColumn<SchemaLibraryEntry, String> locationColumn;
    @FXML private TableColumn<SchemaLibraryEntry, String> kindColumn;
    @FXML private TableColumn<SchemaLibraryEntry, String> sourceColumn;
    @FXML private TableColumn<SchemaLibraryEntry, Boolean> enabledColumn;
    @FXML private Button editButton;
    @FXML private Button removeButton;
    @FXML private Button toggleButton;
    @FXML private Button addCurrentButton;
    @FXML private Button downloadButton;
    @FXML private Label status;

    // Catalogs
    @FXML private ListView<SchemaCatalogRef> catalogList;
    @FXML private Button catalogRemoveButton;
    @FXML private Button catalogToggleButton;
    @FXML private Button catalogImportButton;

    // Cache
    private final ObservableList<SchemaCacheEntry> cacheEntries = FXCollections.observableArrayList();
    private final FilteredList<SchemaCacheEntry> cacheFiltered = new FilteredList<>(cacheEntries);
    @FXML private TextField cacheFilter;
    @FXML private TableView<SchemaCacheEntry> cacheTable;
    @FXML private TableColumn<SchemaCacheEntry, String> cacheUrlColumn;
    @FXML private TableColumn<SchemaCacheEntry, String> cacheNamespaceColumn;
    @FXML private TableColumn<SchemaCacheEntry, String> cacheSizeColumn;
    @FXML private TableColumn<SchemaCacheEntry, String> cacheDownloadedColumn;
    @FXML private TableColumn<SchemaCacheEntry, String> cacheHitsColumn;
    @FXML private Button cacheOpenButton;
    @FXML private Button cacheRefreshButton;
    @FXML private Button cacheDeleteButton;
    @FXML private Label cacheFooter;
    @FXML private Label legacyInfo;

    public SchemaLibraryView(EditorHost editorHost) {
        this(editorHost, SchemaLibraryServiceImpl.shared(), SchemaResourceCache.shared(),
                ServiceRegistry.get(XmlService.class));
    }

    /** Loads the layout from {@code /pages/views/SchemaLibraryView.fxml} and wires the three tabs. */
    public SchemaLibraryView(EditorHost editorHost, SchemaLibraryService library,
                              SchemaResourceCache cache, XmlService xmlService) {
        this.editorHost = editorHost;
        this.library = library;
        this.cache = cache;
        this.xmlService = xmlService;
        filtered = new FilteredList<>(library.getEntries());
        FxmlViews.load(this, "/pages/views/SchemaLibraryView.fxml");

        initMappingsTab();
        initCatalogsTab();
        initCacheTab();
        initSchemaStoreTab();
        tabs.getSelectionModel().selectedItemProperty().addListener((o, a, t) -> {
            if (t == cacheTab) refreshCache();
        });
    }

    /** The page's sections, in tab order (keys for {@link #showSection(String)}). */
    public static final java.util.List<PageNavigator.Entry> SECTIONS = java.util.List.of(
            new PageNavigator.Entry("mappings", I18n.t("SchemaLibraryView.mappingsTab.text"), "bi-diagram-3", "namespace location schema"),
            new PageNavigator.Entry("catalogs", I18n.t("SchemaLibraryView.catalogsTab.text"), "bi-journal-bookmark", "oasis catalog.xml"),
            new PageNavigator.Entry("schemastore", "SchemaStore", "bi-shop", "json yaml file name pattern"),
            new PageNavigator.Entry("cache", I18n.t("SchemaLibraryView.cacheTab.text"), "bi-hdd", "download remote"));

    public void showCacheTab() { tabs.getSelectionModel().select(cacheTab); }

    /** Selects the tab of a {@link #SECTIONS} key; unknown keys are ignored. */
    public void showSection(String key) {
        switch (key) {
            case "mappings" -> tabs.getSelectionModel().select(mappingsTab);
            case "catalogs" -> tabs.getSelectionModel().select(catalogsTab);
            case "schemastore" -> tabs.getSelectionModel().select(schemaStoreTab);
            case "cache" -> tabs.getSelectionModel().select(cacheTab);
            default -> { }
        }
    }

    /** Reports the key of the selected tab now and on every change (for the side panel's mark). */
    public void setOnSectionShown(java.util.function.Consumer<String> handler) {
        java.util.function.Consumer<Tab> report = t ->
                handler.accept(t == catalogsTab ? "catalogs" : t == cacheTab ? "cache"
                        : t == schemaStoreTab ? "schemastore" : "mappings");
        tabs.getSelectionModel().selectedItemProperty().addListener((o, a, t) -> report.accept(t));
        report.accept(tabs.getSelectionModel().getSelectedItem());
    }

    // ------------------------------------------------------------------ Mappings

    private void initMappingsTab() {
        filter.textProperty().addListener((o, a, text) -> {
            String q = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
            filtered.setPredicate(q.isEmpty() ? null : e ->
                    e.namespace().toLowerCase(Locale.ROOT).contains(q)
                            || e.location().toLowerCase(Locale.ROOT).contains(q)
                            || e.description().toLowerCase(Locale.ROOT).contains(q)
                            || (e.rootElement() != null && e.rootElement().toLowerCase(Locale.ROOT).contains(q))
                            || e.fileMatch().stream().anyMatch(p -> p.toLowerCase(Locale.ROOT).contains(q)));
        });

        mappings.setItems(filtered);
        mappings.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        statusColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(cd.getValue()));
        statusColumn.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(SchemaLibraryEntry item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); setTooltip(null); return; }
                SchemaEntryStatus st = library.statusOf(item);
                IconifyIcon icon = switch (st) {
                    case LOCAL_OK, CACHED -> icon("bi-check-circle-fill", org.fxt.freexmltoolkit.controls.theme.SemanticColors.SUCCESS);
                    case NOT_DOWNLOADED -> icon("bi-cloud-download", org.fxt.freexmltoolkit.controls.theme.SemanticColors.INFO);
                    case LOCAL_MISSING -> icon("bi-exclamation-triangle-fill", org.fxt.freexmltoolkit.controls.theme.SemanticColors.WARNING);
                    case ERROR -> icon("bi-x-circle-fill", org.fxt.freexmltoolkit.controls.theme.SemanticColors.DANGER);
                };
                setGraphic(icon);
                setTooltip(new Tooltip(st.name().replace('_', ' ').toLowerCase(Locale.ROOT)
                        + library.lastError(item).map(e -> ": " + e).orElse("")));
            }
        });

        namespaceColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                namespaceLabel(cd.getValue())));
        namespaceColumn.setCellFactory(c -> tooltipCell());
        locationColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(cd.getValue().location()));
        locationColumn.setCellFactory(c -> tooltipCell());
        kindColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(cd.getValue().kind().label()));
        sourceColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().source() == EntrySource.PLUGIN ? "extension"
                        : cd.getValue().source().name().toLowerCase(Locale.ROOT)));
        enabledColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleBooleanProperty(cd.getValue().enabled()));
        enabledColumn.setCellFactory(c -> new CheckBoxTableCell<>(idx -> {
            SchemaLibraryEntry e = mappings.getItems().get(idx);
            var prop = new javafx.beans.property.SimpleBooleanProperty(e.enabled());
            prop.addListener((o, was, now) -> {
                // Clear the selection synchronously, then defer the observable-list mutation
                // (library.setEnabled -> rebuildSnapshot -> observable.setAll) past this cell-edit
                // commit, avoiding the TableView setAll-while-editing crash trap.
                mappings.getSelectionModel().clearSelection();
                Platform.runLater(() -> library.setEnabled(e.id(), now));
            });
            return prop;
        }));
        mappings.setRowFactory(tv -> {
            TableRow<SchemaLibraryEntry> row = new TableRow<>() {
                @Override protected void updateItem(SchemaLibraryEntry item, boolean empty) {
                    super.updateItem(item, empty);
                    getStyleClass().remove("fxt-lib-bundled");
                    if (!empty && item != null && item.source() == EntrySource.BUNDLED) getStyleClass().add("fxt-lib-bundled");
                }
            };
            row.setOnMouseClicked(ev -> {
                if (ev.getClickCount() == 2 && !row.isEmpty()) openEntry(row.getItem());
            });
            return row;
        });
        mappings.setContextMenu(mappingsContextMenu());

        var selected = mappings.getSelectionModel().selectedItemProperty();
        editButton.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selected.get() == null || selected.get().source() != EntrySource.USER, selected));
        removeButton.disableProperty().bind(editButton.disableProperty());
        toggleButton.disableProperty().bind(selected.isNull());
        downloadButton.disableProperty().bind(selected.isNull());
        addCurrentButton.disableProperty().bind(editorHost.activeSchemaProperty().isNull());
    }

    // ------------------------------------------------------------------ Catalogs

    private void initCatalogsTab() {
        catalogList.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(SchemaCatalogRef ref, boolean empty) {
                super.updateItem(ref, empty);
                if (empty || ref == null) { setGraphic(null); setText(null); return; }
                Label path = new Label(ref.path());
                path.getStyleClass().add("fxt-lib-catalog-path");
                // From the status cache (filled off the FX thread): asking the library here parsed or
                // stat-ed every catalog for every cell on every layout pass.
                String err = catalogErrorCache.get(ref.id());
                Label info = new Label();
                if (!catalogStatusKnown) {
                    info.setText("…");
                    info.getStyleClass().add("fxt-lib-catalog-count");
                } else if (err != null) {
                    info.setText(I18n.t("SchemaLibraryView.error", err));
                    info.getStyleClass().add("fxt-lib-catalog-error");
                } else {
                    info.setText(ref.enabled()
                            ? I18n.t("SchemaLibraryView.catalog-entries", String.valueOf(catalogCountCache.getOrDefault(ref.id(), -1)))
                            : I18n.t("SchemaLibraryView.catalog-entries-disabled", String.valueOf(catalogCountCache.getOrDefault(ref.id(), -1))));
                    info.getStyleClass().add("fxt-lib-catalog-count");
                }
                info.setWrapText(true);
                VBox box = new VBox(2, path, info);
                box.setOpacity(ref.enabled() ? 1.0 : 0.6);
                setGraphic(box);
            }
        });
        catalogList.setOnMouseClicked(ev -> {
            if (ev.getClickCount() == 2) {
                SchemaCatalogRef s = catalogList.getSelectionModel().getSelectedItem();
                if (s != null) editorHost.openFile(s.asPath().toFile());
            }
        });

        var selected = catalogList.getSelectionModel().selectedItemProperty();
        catalogRemoveButton.disableProperty().bind(selected.isNull());
        catalogToggleButton.disableProperty().bind(selected.isNull());
        catalogImportButton.disableProperty().bind(selected.isNull());
        refreshCatalogs();
    }

    @FXML
    public void onRemoveCatalog() {
        SchemaCatalogRef s = catalogList.getSelectionModel().getSelectedItem();
        if (s != null) { catalogList.getSelectionModel().clearSelection(); library.removeCatalog(s.id()); refreshCatalogs(); }
    }

    @FXML
    public void onToggleCatalog() {
        SchemaCatalogRef s = catalogList.getSelectionModel().getSelectedItem();
        if (s != null) { library.setCatalogEnabled(s.id(), !s.enabled()); refreshCatalogs(); }
    }

    @FXML
    public void onReloadCatalogs() {
        // Re-reading the catalogs parses them: off the FX thread
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            library.reloadCatalogs();
            Platform.runLater(this::refreshCatalogs);
        });
    }

    /** Catalog errors and entry counts as last determined (off the FX thread); read by the list cells. */
    private java.util.Map<String, String> catalogErrorCache = java.util.Map.of();
    private java.util.Map<String, Integer> catalogCountCache = java.util.Map.of();
    private boolean catalogStatusKnown;
    private long catalogStatusRequest;

    void refreshCatalogs() {
        catalogList.getSelectionModel().clearSelection();
        java.util.List<SchemaCatalogRef> catalogs = library.getCatalogs();
        catalogList.getItems().setAll(catalogs);
        long request = ++catalogStatusRequest;
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            java.util.Map<String, String> errors = library.catalogErrors();
            java.util.Map<String, Integer> counts = new java.util.HashMap<>();
            for (SchemaCatalogRef ref : catalogs) {
                counts.put(ref.id(), library.catalogEntryCount(ref.id()));
            }
            Platform.runLater(() -> {
                if (request != catalogStatusRequest) {
                    return; // a newer refresh follows
                }
                catalogErrorCache = errors;
                catalogCountCache = counts;
                catalogStatusKnown = true;
                catalogList.refresh();
            });
        });
    }

    // ------------------------------------------------------------------ Cache

    private void initCacheTab() {
        cacheFilter.textProperty().addListener((o, a, text) -> {
            String q = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
            // remoteUrl() is null for files indexed from disk without an index entry
            // (SchemaResourceCache.loadExistingCache), so never dereference it directly.
            cacheFiltered.setPredicate(q.isEmpty() ? null : e ->
                    (e.remoteUrl() != null && e.remoteUrl().toLowerCase(Locale.ROOT).contains(q))
                            || e.localFilename().toLowerCase(Locale.ROOT).contains(q)
                            || (e.schema() != null && e.schema().targetNamespace() != null
                                && e.schema().targetNamespace().toLowerCase(Locale.ROOT).contains(q)));
        });

        cacheTable.setItems(cacheFiltered);
        cacheTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        cacheUrlColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(urlOf(cd.getValue())));
        cacheUrlColumn.setCellFactory(c -> tooltipCell());
        cacheNamespaceColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().schema() == null || cd.getValue().schema().targetNamespace() == null ? "" : cd.getValue().schema().targetNamespace()));
        cacheNamespaceColumn.setCellFactory(c -> tooltipCell());
        cacheSizeColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                org.apache.commons.io.FileUtils.byteCountToDisplaySize(cd.getValue().fileSizeBytes())));
        cacheDownloadedColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().downloadTimestamp() == null ? "" :
                        java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                                .withZone(java.time.ZoneId.systemDefault()).format(cd.getValue().downloadTimestamp())));
        cacheHitsColumn.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().usage() == null ? "0" : String.valueOf(cd.getValue().usage().accessCount())));
        cacheTable.setRowFactory(tv -> {
            TableRow<SchemaCacheEntry> row = new TableRow<>();
            row.setOnMouseClicked(ev -> { if (ev.getClickCount() == 2 && !row.isEmpty()) editorHost.openFile(cache.pathOf(row.getItem()).toFile()); });
            return row;
        });

        var selected = cacheTable.getSelectionModel().selectedItemProperty();
        cacheOpenButton.disableProperty().bind(selected.isNull());
        // A file indexed from disk has no remote URL, so there is nothing to re-download.
        cacheRefreshButton.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> selected.get() == null || selected.get().remoteUrl() == null, selected));
        cacheDeleteButton.disableProperty().bind(selected.isNull());
    }

    @FXML
    public void onOpenCached() {
        var s = cacheTable.getSelectionModel().getSelectedItem();
        if (s != null) editorHost.openFile(cache.pathOf(s).toFile());
    }

    @FXML
    public void onRevealCacheFolder() {
        var s = cacheTable.getSelectionModel().getSelectedItem();
        if (s != null) org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            try {
                java.awt.Desktop.getDesktop().open(cache.getCacheDirectory().toFile());
            } catch (Exception e) {
                org.fxt.freexmltoolkit.service.telemetry.UsageEvents.schemaLibraryAction("reveal", org.fxt.freexmltoolkit.service.telemetry.QueryFailure.of(e));
                Platform.runLater(() -> setStatus(I18n.t("SchemaLibraryView.cannot-open-folder", e.getMessage())));
            }
        });
    }

    @FXML
    public void onRefreshCached() {
        var s = cacheTable.getSelectionModel().getSelectedItem();
        if (s == null || s.remoteUrl() == null) return;   // nothing to re-download
        String remote = s.remoteUrl();
        setStatus(I18n.t("SchemaLibraryView.refreshing", remote));
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            var result = cache.refresh(remote);
            Throwable why = cache.lastRefreshFailure();
            // a remote that cannot be fetched is the environment, not the app
            org.fxt.freexmltoolkit.service.telemetry.UsageEvents.schemaLibraryAction("refresh", result.isPresent() ? null
                    : org.fxt.freexmltoolkit.service.telemetry.QueryFailure.invalidInput("unavailable"));
            Platform.runLater(() -> { setStatus(result.isPresent() ? I18n.t("SchemaLibraryView.refreshed", remote) : I18n.t("SchemaLibraryView.refresh-failed", remote)
                    + (why == null ? "" : " " + org.fxt.freexmltoolkit.service.NetworkErrors.describe(why))); refreshCache(); });
        });
    }

    @FXML
    public void onDeleteCached() {
        var s = cacheTable.getSelectionModel().getSelectedItem();
        if (s != null && DialogHelper.showConfirmation(I18n.t("SchemaLibraryView.delete-cached-schema"), I18n.t("SchemaLibraryView.delete-the-cached-copy-of", urlOf(s)),
                I18n.t("SchemaLibraryView.it-will-be-downloaded-again"))) {
            deleteSelectedCacheEntryWithoutConfirm();
        }
    }

    @FXML
    public void onClearCache() {
        if (DialogHelper.showConfirmation(I18n.t("SchemaLibraryView.clear-schema-cache"), I18n.t("SchemaLibraryView.delete-all-cached-remote-schemas"),
                cache.getCacheDirectory() + "\n\n" + I18n.t("SchemaLibraryView.cannot-be-undone"))) {
            org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
                int n = cache.clearCache();
                Platform.runLater(() -> { setStatus(I18n.t("SchemaLibraryView.deleted-cached-file-s", n)); refreshCache(); });
            });
        }
    }

    /** Clears the legacy auto-detected cache (~/.freeXmlToolkit/cache/&lt;MD5&gt;/). */
    @FXML
    public void onClearLegacyCache() {
        if (DialogHelper.showConfirmation(I18n.t("SchemaLibraryView.clear-auto-detected-schemas"), I18n.t("SchemaLibraryView.delete-all-schemas-cached-from"),
                I18n.t("SchemaLibraryView.they-are-downloaded-again-when"))) {
            org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
                int n = xmlService.clearAutoDetectedSchemaCache();
                Platform.runLater(() -> { setStatus(I18n.t("SchemaLibraryView.deleted-file-s", n)); refreshCache(); });
            });
        }
    }

    /**
     * Namespace column text: the namespace, or - for a no-namespace entry - the root element
     * it binds. Some no-namespace entries (older X3D versions) declare no root element and
     * are only reachable by their location, so they render as plain "(no namespace)".
     */
    private static String namespaceLabel(SchemaLibraryEntry entry) {
        String files = entry.fileMatch().isEmpty() ? ""
                : I18n.t("SchemaLibraryView.file-names", String.join(", ", entry.fileMatch()));
        if (!entry.namespace().isEmpty()) return files.isEmpty() ? entry.namespace() : entry.namespace() + "  " + files;
        if (!files.isEmpty()) return files;
        return entry.rootElement() != null ? I18n.t("SchemaLibraryView.root-no-namespace", "<" + entry.rootElement() + ">")
                : I18n.t("SchemaLibraryView.no-namespace");
    }

    // ------------------------------------------------------------------ SchemaStore

    private static final java.util.function.Supplier<org.fxt.freexmltoolkit.service.schemastore.SchemaStoreCatalog>
            schemaStore = org.fxt.freexmltoolkit.service.schemastore.SchemaStoreCatalog::shared;

    private void initSchemaStoreTab() {
        var properties = ServiceRegistry.get(org.fxt.freexmltoolkit.service.PropertiesService.class);
        var policy = org.fxt.freexmltoolkit.service.AdminPolicy.current();
        String enabledKey = org.fxt.freexmltoolkit.service.schemastore.SchemaStoreCatalog.ENABLED_KEY;
        String urlKey = org.fxt.freexmltoolkit.service.schemastore.SchemaStoreCatalog.URL_KEY;
        schemaStoreEnabled.setSelected(Boolean.parseBoolean(properties.get(enabledKey)));
        schemaStoreEnabled.setDisable(policy.isLocked(enabledKey));
        schemaStoreEnabled.selectedProperty().addListener((o, was, now) -> {
            properties.set(enabledKey, String.valueOf(now));
            if (now && schemaStore.get().lastUpdated().isEmpty() && library.isRemoteDownloadAllowed()) {
                onUpdateSchemaStore(); // switched on for the first time: fetch the catalog now
            }
            updateSchemaStoreTry();
        });
        String url = properties.get(urlKey);
        schemaStoreUrl.setText(url == null || url.isBlank()
                ? org.fxt.freexmltoolkit.service.schemastore.SchemaStoreCatalog.DEFAULT_URL : url);
        schemaStoreUrl.setDisable(policy.isLocked(urlKey));
        schemaStoreUrl.focusedProperty().addListener((o, was, focused) -> {
            if (!focused) {
                saveSchemaStoreUrl();
            }
        });
        schemaStoreUrl.setOnAction(e -> saveSchemaStoreUrl());
        schemaStoreTry.textProperty().addListener((o, a, b) -> updateSchemaStoreTry());
        showSchemaStoreInfo();
    }

    private void saveSchemaStoreUrl() {
        String text = schemaStoreUrl.getText() == null ? "" : schemaStoreUrl.getText().strip();
        String value = text.equals(org.fxt.freexmltoolkit.service.schemastore.SchemaStoreCatalog.DEFAULT_URL) ? "" : text;
        var properties = ServiceRegistry.get(org.fxt.freexmltoolkit.service.PropertiesService.class);
        String key = org.fxt.freexmltoolkit.service.schemastore.SchemaStoreCatalog.URL_KEY;
        String old = properties.get(key);
        if (!value.equals(old == null ? "" : old)) {
            properties.set(key, value);
        }
    }

    private void showSchemaStoreInfo() {
        var catalog = schemaStore.get();
        var updated = catalog.lastUpdated();
        schemaStoreInfo.setText(updated.isEmpty() ? I18n.t("SchemaLibraryView.schemastore-none")
                : I18n.t("SchemaLibraryView.schemastore-info", catalog.schemas().size(),
                java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM)
                        .format(updated.get().atZone(java.time.ZoneId.systemDefault()))));
        updateSchemaStoreTry();
    }

    /** Shows which schema the typed file name would get. */
    private void updateSchemaStoreTry() {
        String name = schemaStoreTry.getText() == null ? "" : schemaStoreTry.getText().strip();
        if (name.isEmpty()) {
            schemaStoreTryResult.setText("");
            return;
        }
        java.nio.file.Path file;
        try {
            file = java.nio.file.Path.of(name.replace('\\', '/'));
        } catch (java.nio.file.InvalidPathException e) {
            schemaStoreTryResult.setText(e.getMessage());
            return;
        }
        var own = library.resolveByFileName(file);
        if (own.isPresent()) {
            schemaStoreTryResult.setText(I18n.t("SchemaLibraryView.schemastore-try-library", own.get().location()));
            return;
        }
        if (!schemaStoreEnabled.isSelected()) {
            schemaStoreTryResult.setText(I18n.t("SchemaLibraryView.schemastore-try-off"));
            return;
        }
        schemaStoreTryResult.setText(schemaStore.get().match(file)
                .map(m -> I18n.t("SchemaLibraryView.schemastore-try-hit", m.schema().name(), m.pattern(), m.schema().url()))
                .orElse(I18n.t("SchemaLibraryView.schemastore-try-miss")));
    }

    /** Downloads the catalog in the background. */
    @FXML
    public void onUpdateSchemaStore() {
        saveSchemaStoreUrl();
        String url = schemaStoreUrl.getText();
        schemaStoreUpdate.setDisable(true);
        schemaStoreInfo.setText(I18n.t("SchemaLibraryView.schemastore-updating"));
        var catalog = schemaStore.get();
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            String failure = null;
            try {
                catalog.refresh(url);
            } catch (Exception e) {
                failure = org.fxt.freexmltoolkit.service.NetworkErrors.describe(e);
            }
            String error = failure;
            javafx.application.Platform.runLater(() -> {
                schemaStoreUpdate.setDisable(false);
                showSchemaStoreInfo();
                if (error != null) {
                    schemaStoreInfo.setText(schemaStoreInfo.getText() + "\n"
                            + I18n.t("SchemaLibraryView.schemastore-failed", error));
                }
            });
        });
    }

    /**
     * Display text for a cache entry's URL column and status messages: entries indexed from
     * disk ({@code SchemaResourceCache.loadExistingCache}) carry no {@code remoteUrl}, so
     * their local filename is shown instead of {@code null}.
     */
    private static String urlOf(SchemaCacheEntry entry) {
        return entry.remoteUrl() != null ? entry.remoteUrl() : I18n.t("SchemaLibraryView.local-copy", entry.localFilename());
    }

    /** Reloads the cache table and footer (FX thread). */
    void refreshCache() {
        cacheTable.getSelectionModel().clearSelection();
        cacheEntries.setAll(cache.listEntries());
        var stats = cache.getStats();
        // Note: stats.totalFiles() counts every file physically in the cache directory,
        // including cache-index.json itself, so it overcounts by one vs. the actual number
        // of cached schemas. Use the entry count (== table row count) instead.
        cacheFooter.setText(I18n.t("SchemaLibraryView.cache-footer", String.valueOf(cacheEntries.size()),
                stats.getTotalSizeFormatted(), String.format(Locale.ROOT, "%.0f%%", stats.getHitRatio()),
                String.valueOf(cache.getCacheDirectory())));
        var dirs = xmlService.listAutoDetectedSchemaCacheDirs();
        legacyInfo.setText(dirs.isEmpty() ? I18n.t("SchemaLibraryView.legacy-empty")
                : I18n.t("SchemaLibraryView.legacy-folders", String.valueOf(dirs.size()), String.valueOf(dirs.getFirst().getParent())));
    }

    /** Test seam: deletes the selected cache entry without confirmation. */
    void deleteSelectedCacheEntryWithoutConfirm() {
        var s = cacheTable.getSelectionModel().getSelectedItem();
        if (s == null) return;
        cacheTable.getSelectionModel().clearSelection();
        cache.removeEntry(s.localFilename());
        refreshCache();
        setStatus(I18n.t("SchemaLibraryView.deleted-cached-copy-of", urlOf(s)));
    }

    @FXML
    public void chooseCatalog() {
        FileChooser fc = new FileChooser();
        fc.setTitle(I18n.t("SchemaLibraryView.select-xml-catalog"));
        fc.getExtensionFilters().addAll(new FileChooser.ExtensionFilter(I18n.t("SchemaLibraryView.xml-catalogs"), "*.xml"),
                new FileChooser.ExtensionFilter(I18n.t("SchemaLibraryView.all-files"), "*.*"));
        File f = fc.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (f != null) {
            addCatalogFile(f.toPath());
            if (editorHost != null) {
                editorHost.openFile(f.toPath(), false); // loaded into the editor, behind the page
            }
        }
    }

    /** Registers {@code catalog} (also used by tests, no chooser). */
    void addCatalogFile(Path catalog) {
        library.addCatalog(catalog);
        refreshCatalogs();
        String err = library.catalogErrors().get(library.getCatalogs().getLast().id());
        setStatus(err != null ? I18n.t("SchemaLibraryView.catalog-unparsable", err)
                : I18n.t("SchemaLibraryView.catalog-added", catalog.getFileName()));
    }

    @FXML
    public void importSelectedCatalog() {
        SchemaCatalogRef s = catalogList.getSelectionModel().getSelectedItem();
        if (s == null) return;
        try {
            var preview = library.importCatalog(s.asPath());
            if (preview.isEmpty()) { setStatus(I18n.t("SchemaLibraryView.no-importable-namespace-mappings-in", s.asPath().getFileName())); return; }
            var existing = library.getEntries().stream().map(SchemaLibraryEntry::key).collect(java.util.stream.Collectors.toSet());
            new CatalogImportDialog(preview, existing).showAndWait().ifPresent(chosen -> {
                long alreadyPresent = chosen.stream().filter(e -> existing.contains(e.key())).count();
                int added = importEntries(chosen);
                String msg = alreadyPresent > 0
                        ? I18n.t("SchemaLibraryView.imported-skipped", String.valueOf(added), s.asPath().getFileName(),
                                String.valueOf(alreadyPresent))
                        : I18n.t("SchemaLibraryView.imported", String.valueOf(added), s.asPath().getFileName());
                setStatus(msg);
                tabs.getSelectionModel().select(mappingsTab);
            });
        } catch (java.io.IOException e) {
            org.fxt.freexmltoolkit.service.telemetry.UsageEvents.schemaLibraryAction("import_catalog", org.fxt.freexmltoolkit.service.telemetry.QueryFailure.of(e));
            setStatus(I18n.t("SchemaLibraryView.cannot-read-catalog", e.getMessage()));
        }
    }

    /**
     * Adds {@code chosen} entries to the library as USER mappings, skipping any whose
     * {@code kind|namespace} key already exists (addEntry only de-dups by id, not by key,
     * so re-importing an already-present mapping would otherwise create a duplicate).
     * Returns the number of entries actually added. Package-private test seam.
     */
    int importEntries(java.util.List<SchemaLibraryEntry> chosen) {
        var existingKeys = library.getEntries().stream().map(SchemaLibraryEntry::key).collect(java.util.stream.Collectors.toSet());
        int added = 0;
        for (SchemaLibraryEntry e : chosen) {
            if (existingKeys.contains(e.key())) continue;
            try {
                library.addEntry(e.withSource(EntrySource.USER));
                existingKeys.add(e.key());
                added++;
            } catch (IllegalArgumentException ex) {
                setStatus(I18n.t("SchemaLibraryView.skipped", e.namespace(), ex.getMessage()));
            }
        }
        return added;
    }

    private ContextMenu mappingsContextMenu() {
        MenuItem open = new MenuItem(I18n.t("SchemaLibraryView.open-schema"), SemanticIcon.paint(new IconifyIcon("bi-box-arrow-up-right"), ActionColor.NAVIGATE));
        open.setOnAction(e -> { var s = mappings.getSelectionModel().getSelectedItem(); if (s != null) openEntry(s); });
        MenuItem edit = new MenuItem(I18n.t("SchemaLibraryView.edit"), SemanticIcon.paint(new IconifyIcon("bi-pencil"), ActionColor.MODIFY));
        edit.setOnAction(e -> editSelected());
        MenuItem remove = new MenuItem(I18n.t("SchemaLibraryView.remove"), SemanticIcon.paint(new IconifyIcon("bi-trash"), ActionColor.DELETE));
        remove.setOnAction(e -> removeSelected());
        MenuItem copy = new MenuItem(I18n.t("SchemaLibraryView.copy-namespace"), SemanticIcon.paint(new IconifyIcon("bi-clipboard"), ActionColor.NEUTRAL));
        copy.setOnAction(e -> {
            var s = mappings.getSelectionModel().getSelectedItem();
            if (s != null) {
                var cc = new javafx.scene.input.ClipboardContent();
                cc.putString(s.namespace());
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
            }
        });
        return new ContextMenu(open, edit, remove, new SeparatorMenuItem(), copy);
    }

    @FXML
    public void addEntry() {
        new SchemaLibraryEntryDialog(library, null).showAndWait().ifPresent(e -> {
            try {
                library.addEntry(e);
                setStatus(I18n.t("SchemaLibraryView.added-mapping-for", display(e)));
            } catch (IllegalArgumentException ex) {
                setStatus(ex.getMessage());
            }
        });
    }

    @FXML
    public void editSelected() {
        SchemaLibraryEntry s = mappings.getSelectionModel().getSelectedItem();
        if (s == null || s.source() != EntrySource.USER) return;
        new SchemaLibraryEntryDialog(library, s).showAndWait().ifPresent(e -> {
            try {
                library.updateEntry(e);
                setStatus(I18n.t("SchemaLibraryView.updated-mapping-for", display(e)));
            } catch (IllegalArgumentException ex) {
                setStatus(ex.getMessage());
            }
        });
    }

    @FXML
    public void removeSelected() {
        SchemaLibraryEntry s = mappings.getSelectionModel().getSelectedItem();
        if (s == null || s.source() != EntrySource.USER) return;
        if (DialogHelper.showConfirmation(I18n.t("SchemaLibraryView.remove-mapping"), I18n.t("SchemaLibraryView.remove-the-mapping-for", display(s)),
                I18n.t("SchemaLibraryView.the-schema-file-itself-is"))) {
            removeSelectedWithoutConfirm();
        }
    }

    /** Test seam: removes the selected USER entry without the confirmation dialog. */
    void removeSelectedWithoutConfirm() {
        SchemaLibraryEntry s = mappings.getSelectionModel().getSelectedItem();
        if (s != null && s.source() == EntrySource.USER) {
            mappings.getSelectionModel().clearSelection();
            library.removeEntry(s.id());
            setStatus(I18n.t("SchemaLibraryView.removed-mapping-for", display(s)));
        }
    }

    @FXML
    public void toggleSelected() {
        SchemaLibraryEntry s = mappings.getSelectionModel().getSelectedItem();
        if (s == null) return;
        String id = s.id();
        boolean newValue = !s.enabled();
        // Clear the selection before the observable list is re-set (library.setEnabled ->
        // rebuildSnapshot -> observable.setAll) to avoid the TableView setAll-while-selected
        // crash trap, then restore the selection by id once the new snapshot is in place.
        mappings.getSelectionModel().clearSelection();
        library.setEnabled(id, newValue);
        Platform.runLater(() -> mappings.getItems().stream()
                .filter(e -> e.id().equals(id)).findFirst()
                .ifPresent(e -> mappings.getSelectionModel().select(e)));
    }

    /**
     * Opens the dialog for a new entry prefilled from {@code pre} (the bar of a schema that was not found).
     *
     * @return whether an entry was added
     */
    public boolean addEntryPrefilled(SchemaLibraryEntry pre) {
        var added = new SchemaLibraryEntryDialog(library, pre, true).showAndWait();
        if (added.isEmpty()) {
            return false;
        }
        try {
            library.addEntry(added.get());
            setStatus(I18n.t("SchemaLibraryView.added-mapping-for", display(added.get())));
            return true;
        } catch (IllegalArgumentException ex) {
            setStatus(ex.getMessage());
            return false;
        }
    }

    @FXML
    public void addCurrentSchema() {
        File xsd = editorHost.activeSchemaProperty().get();
        if (xsd == null) return;
        library.entryFromFile(xsd.toPath()).ifPresent(pre ->
                new SchemaLibraryEntryDialog(library, pre, true).showAndWait().ifPresent(e -> {
                    try {
                        library.addEntry(e);
                        setStatus(I18n.t("SchemaLibraryView.added-mapping-for", display(e)));
                    } catch (IllegalArgumentException ex) {
                        setStatus(ex.getMessage());
                    }
                }));
    }

    @FXML
    public void downloadSelected() {
        SchemaLibraryEntry s = mappings.getSelectionModel().getSelectedItem();
        if (s == null) return;
        if (library instanceof SchemaLibraryServiceImpl impl) impl.clearFailure(s);
        setStatus(I18n.t("SchemaLibraryView.checking", s.location()));
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            var result = library.materialize(s);
            org.fxt.freexmltoolkit.service.telemetry.UsageEvents.schemaLibraryAction("materialize", result.isPresent() ? null
                    : org.fxt.freexmltoolkit.service.telemetry.QueryFailure.invalidInput("unavailable"));
            Platform.runLater(() -> {
                setStatus(result.map(p -> I18n.t("SchemaLibraryView.available", p)).orElse(I18n.t("SchemaLibraryView.failed",
                        library.lastError(s).orElse(I18n.t("SchemaLibraryView.unknown-error")))));
                mappings.refresh();
            });
        });
    }

    private void openEntry(SchemaLibraryEntry e) {
        setStatus(I18n.t("SchemaLibraryView.opening", display(e)));
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            var file = library.materialize(e);
            org.fxt.freexmltoolkit.service.telemetry.UsageEvents.schemaLibraryAction("open", file.isPresent() ? null
                    : org.fxt.freexmltoolkit.service.telemetry.QueryFailure.invalidInput("unavailable"));
            Platform.runLater(() -> file.ifPresentOrElse(p -> { editorHost.openFile(p.toFile()); setStatus(""); },
                    () -> setStatus(I18n.t("SchemaLibraryView.cannot-open", library.lastError(e).orElse(I18n.t("SchemaLibraryView.not-available"))))));
        });
    }

    private static String display(SchemaLibraryEntry e) {
        return e.namespace().isEmpty() ? "<" + e.rootElement() + ">" : e.namespace();
    }

    void setStatus(String text) { status.setText(text == null ? "" : text); }

    /**
     * Text cell whose tooltip always carries the full, untruncated value — the column itself
     * may be narrower than the text (namespace URIs, remote URLs) and JavaFX clips the label
     * with an ellipsis, so hovering is the only way to read the rest.
     */
    private static <T> TableCell<T, String> tooltipCell() {
        return new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.isEmpty()) {
                    setText(null);
                    setTooltip(null);
                } else {
                    setText(item);
                    setTooltip(new Tooltip(item));
                }
            }
        };
    }

    private static IconifyIcon icon(String literal, String color) {
        IconifyIcon i = new IconifyIcon(literal);
        i.setIconSize(14);
        i.iconColorProperty().bind(new javafx.beans.property.SimpleObjectProperty<>(javafx.scene.paint.Color.web(color)));
        return i;
    }
}
