package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.controls.shell.FxmlColumns;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.largefile.LargeValueProfile;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStatistics;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStatistics.PathStats;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure;
import org.fxt.freexmltoolkit.service.largefile.LargeXsdInference;

/**
 * The Statistics tab of the {@link LargeFileView}: one streaming pass over the file lists every
 * element path with its count, occurrences per parent, attributes, whether it has text and a
 * sample. Double-click a path to show its first element in the Structure tab.
 */
final class LargeFileStatisticsPane extends VBox {

    /** What the pane needs from the viewer. */
    interface Host {
        LargeXmlStructure structure();

        <T> void background(String action, String label, LargeFileView.Job<T> job, Consumer<T> done, Runnable failed);

        /** Shows the first element with this path (names only) in the Structure tab. */
        void showPath(String path);

        /** Opens a text as a new, unsaved document. */
        void openDocument(String name, String text);

        void status(String text);

        /** @return the index cache (statistics of an unchanged file are kept there), or {@code null} */
        default org.fxt.freexmltoolkit.service.largefile.LargeFileIndexCache cache() {
            return null;
        }

        /** Filters the children of the first element with {@code parentPath} by {@code field} = {@code value}. */
        default void filterByValue(String parentPath, String field, String value) {
        }
    }

    @FXML private Button scanButton;
    @FXML private Label summaryLabel;
    @FXML private TableView<PathStats> paths;
    @FXML private TableColumn<PathStats, String> pathColumn;
    @FXML private TableColumn<PathStats, String> countColumn;
    @FXML private TableColumn<PathStats, String> perParentColumn;
    @FXML private TableColumn<PathStats, String> attributesColumn;
    @FXML private TableColumn<PathStats, String> textColumn;
    @FXML private TableColumn<PathStats, String> sampleColumn;
    @FXML private TableColumn<PathStats, String> typeColumn;
    @FXML private TableColumn<PathStats, String> distinctColumn;
    @FXML private javafx.scene.control.CheckBox profileCheck;
    @FXML private Button xsdButton;
    @FXML private Label detailTitle;
    @FXML private Label detailFacts;
    @FXML private javafx.scene.control.ComboBox<String> valueSource;
    @FXML private TableView<LargeValueProfile.TopValue> topValues;
    @FXML private TableColumn<LargeValueProfile.TopValue, String> topValueColumn;
    @FXML private TableColumn<LargeValueProfile.TopValue, String> topCountColumn;
    @FXML private TableColumn<LargeValueProfile.TopValue, LargeValueProfile.TopValue> topShareColumn;

    /** The text of the elements in the value-source choice. */
    private static final String TEXT_SOURCE = "";
    private boolean profiled;

    private final Host host;
    private LargeXmlStatistics.Result result;

    LargeFileStatisticsPane(Host host) {
        this.host = host;
        FxmlViews.load(this, "/pages/views/LargeFileStatisticsPane.fxml");
        FxmlColumns.text(pathColumn, p -> "  ".repeat(Math.max(0, p.depth() - 1)) + p.path().substring(p.path().lastIndexOf('/') + 1));
        FxmlColumns.text(countColumn, p -> String.format(Locale.ROOT, "%,d", p.count()));
        FxmlColumns.text(perParentColumn, p -> p.depth() <= 1 ? "" : p.minPerParent() == p.maxPerParent()
                ? String.format(Locale.ROOT, "%,d", p.maxPerParent())
                : String.format(Locale.ROOT, "%,d–%,d", p.minPerParent(), p.maxPerParent()));
        FxmlColumns.text(attributesColumn, p -> String.join(", ", p.attributes()));
        FxmlColumns.text(textColumn, p -> p.hasText() ? I18n.t("LargeFileStatisticsPane.yes") : "");
        FxmlColumns.text(sampleColumn, PathStats::sample);
        FxmlColumns.text(typeColumn, p -> p.values() == null || p.values().kind() == null ? ""
                : kindName(p.values().kind()));
        FxmlColumns.text(distinctColumn, p -> p.values() == null || p.values().nonEmpty() == 0 ? ""
                : distinct(p.values()));
        FxmlColumns.text(topValueColumn, LargeValueProfile.TopValue::value);
        FxmlColumns.text(topCountColumn, v -> String.format(Locale.ROOT, "%,d", v.count()));
        topShareColumn.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyObjectWrapper<>(c.getValue()));
        topShareColumn.setCellFactory(c -> new javafx.scene.control.TableCell<>() {
            private final javafx.scene.control.ProgressBar bar = new javafx.scene.control.ProgressBar();

            {
                bar.setMaxWidth(Double.MAX_VALUE);
                bar.setPrefWidth(120);
            }

            @Override
            protected void updateItem(LargeValueProfile.TopValue item, boolean empty) {
                super.updateItem(item, empty);
                LargeValueProfile.Profile profile = shownProfile;
                if (empty || item == null || profile == null || profile.nonEmpty() == 0) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                double share = (double) item.count() / profile.nonEmpty();
                bar.setProgress(share);
                setGraphic(bar);
                setText(String.format(Locale.ROOT, "%.1f %%", share * 100));
                setContentDisplay(javafx.scene.control.ContentDisplay.LEFT);
            }
        });
        valueSource.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(String source) {
                return source == null ? "" : source.equals(TEXT_SOURCE) ? I18n.t("LargeFileStatisticsPane.source-text")
                        : "@" + source;
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        });
        paths.getSelectionModel().selectedItemProperty().addListener((obs, o, item) -> showDetails(item));
        valueSource.valueProperty().addListener((obs, o, source) -> showProfile(
                paths.getSelectionModel().getSelectedItem(), source));
        showDetails(null);
        javafx.scene.control.MenuItem filterItem = new javafx.scene.control.MenuItem(
                I18n.t("LargeFileStatisticsPane.filter-by-value"),
                new org.fxt.freexmltoolkit.controls.icons.IconifyIcon("bi-funnel"));
        filterItem.setOnAction(e -> filterBySelectedValue());
        javafx.scene.control.ContextMenu valueMenu = new javafx.scene.control.ContextMenu(filterItem);
        valueMenu.setOnShowing(e -> filterItem.setDisable(filterTarget() == null));
        topValues.setContextMenu(valueMenu);
        topValues.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                filterBySelectedValue();
            }
        });
        paths.setRowFactory(t -> {
            TableRow<PathStats> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    host.showPath(row.getItem().path());
                }
            });
            if (row.getTooltip() == null) {
                row.itemProperty().addListener((obs, o, item) -> row.setTooltip(item == null ? null
                        : new javafx.scene.control.Tooltip(item.path())));
            }
            return row;
        });
    }

    @FXML
    public void onScan() {
        LargeXmlStructure structure = host.structure();
        if (structure == null) {
            return;
        }
        scanButton.setDisable(true);
        long t0 = System.nanoTime();
        boolean profile = profileCheck.isSelected();
        xsdButton.setDisable(true);
        var cache = host.cache();
        java.nio.file.Path file = structure.index().path();
        boolean[] fromCache = {false};
        host.background("statistics", I18n.t("LargeFileStatisticsPane.scanning"), (cancelled, progress) -> {
            var stored = org.fxt.freexmltoolkit.service.largefile.LargeStatisticsCache.load(file, cache, profile);
            if (stored.isPresent()) {
                fromCache[0] = true;
                return stored.get();
            }
            LargeXmlStatistics.Result scanned = LargeXmlStatistics.scan(structure, profile,
                    LargeFileView.searchThreads(), cancelled, progress);
            org.fxt.freexmltoolkit.service.largefile.LargeStatisticsCache.store(file, cache, scanned, profile);
            return scanned;
        }, stats -> {
            scanButton.setDisable(false);
            profiled = profile || stats.paths().stream().anyMatch(p -> p.values() != null
                    || p.attributeValues() != null && !p.attributeValues().isEmpty());
            show(stats, (System.nanoTime() - t0) / 1_000_000);
            if (fromCache[0]) {
                summaryLabel.setText(summaryLabel.getText() + " " + I18n.t("LargeFileStatisticsPane.from-cache"));
            }
        }, () -> scanButton.setDisable(false));
    }

    /** Writes a schema from the statistics and opens it as a new document. */
    @FXML
    public void onGenerateXsd() {
        LargeXmlStatistics.Result stats = result;
        LargeXmlStructure structure = host.structure();
        if (stats == null || structure == null) {
            return;
        }
        host.background("infer_xsd", I18n.t("LargeFileStatisticsPane.writing-xsd"), (cancelled, progress) -> {
            return LargeXsdInference.generate(stats, LargeXsdInference.defaultNamespace(structure));
        }, xsd -> {
            String name = stats.paths().isEmpty() ? "schema" : stats.paths().getFirst().path().substring(1);
            host.openDocument(name.replace(':', '_') + ".xsd", xsd);
            host.status(I18n.t("LargeFileStatisticsPane.xsd-opened"));
        }, () -> { });
    }

    private LargeValueProfile.Profile shownProfile;

    private void showDetails(PathStats item) {
        if (item == null) {
            detailTitle.setText(I18n.t("LargeFileStatisticsPane.detailTitle.text"));
            valueSource.getItems().clear();
            valueSource.setVisible(false);
            showProfile(null, null);
            return;
        }
        detailTitle.setText(item.path());
        List<String> sources = new ArrayList<>();
        if (item.values() != null) {
            sources.add(TEXT_SOURCE);
        }
        sources.addAll(item.attributeValues().keySet());
        valueSource.getItems().setAll(sources);
        valueSource.setVisible(!sources.isEmpty());
        if (sources.isEmpty()) {
            showProfile(item, null);
        } else {
            valueSource.setValue(sources.getFirst());
            showProfile(item, sources.getFirst());
        }
    }

    private void showProfile(PathStats item, String source) {
        LargeValueProfile.Profile profile = item == null || source == null ? null
                : source.equals(TEXT_SOURCE) ? item.values() : item.attributeValues().get(source);
        shownProfile = profile;
        if (profile == null) {
            topValues.getItems().clear();
            detailFacts.setText(item == null ? "" : profiled ? I18n.t("LargeFileStatisticsPane.no-values")
                    : I18n.t("LargeFileStatisticsPane.not-profiled"));
            return;
        }
        detailFacts.setText(facts(profile));
        boolean unique = !profile.top().isEmpty() && profile.top().getFirst().count() <= 1;
        topValues.setPlaceholder(new Label(I18n.t(unique ? "LargeFileStatisticsPane.all-unique"
                : "LargeFileStatisticsPane.topValues.placeholder")));
        topValues.getItems().setAll(unique ? List.of() : profile.top());
    }

    /** One line of facts about a profile. */
    static String facts(LargeValueProfile.Profile profile) {
        StringBuilder text = new StringBuilder(I18n.t("LargeFileStatisticsPane.facts-values",
                String.format(Locale.ROOT, "%,d", profile.count()), String.format(Locale.ROOT, "%,d", profile.empty())));
        if (profile.nonEmpty() > 0) {
            text.append(" · ").append(I18n.t("LargeFileStatisticsPane.facts-length", profile.minLength(), profile.maxLength()));
            text.append(" · ").append(I18n.t("LargeFileStatisticsPane.facts-distinct", distinct(profile)));
            StringBuilder kinds = new StringBuilder();
            profile.kinds().forEach((kind, n) -> {
                if (!kinds.isEmpty()) {
                    kinds.append(", ");
                }
                kinds.append(kindName(kind)).append(' ').append(String.format(Locale.ROOT, "%.0f %%",
                        100.0 * n / profile.nonEmpty()));
            });
            text.append(" · ").append(I18n.t("LargeFileStatisticsPane.facts-types", kinds));
            if (profile.min() != null) {
                text.append(" · ").append(I18n.t("LargeFileStatisticsPane.facts-range", cut(profile.min()), cut(profile.max())));
            }
        }
        return text.toString();
    }

    private static String cut(String value) {
        return value.length() > 40 ? value.substring(0, 40) + "…" : value;
    }

    private static String distinct(LargeValueProfile.Profile profile) {
        return (profile.distinctExact() ? "" : "≈ ") + String.format(Locale.ROOT, "%,d", profile.distinct());
    }

    static String kindName(LargeValueProfile.Kind kind) {
        return I18n.t("LargeFileStatisticsPane.kind." + kind.name());
    }

    private void show(LargeXmlStatistics.Result stats, long ms) {
        result = stats;
        paths.getItems().setAll(stats.paths());
        String text = I18n.t("LargeFileStatisticsPane.summary", String.format(Locale.ROOT, "%,d", stats.elements()),
                String.format(Locale.ROOT, "%,d", stats.attributes()), stats.maxDepth(),
                String.format(Locale.ROOT, "%,d", stats.paths().size()), String.format(Locale.ROOT, "%,d", ms));
        if (stats.droppedPaths() > 0) {
            text += " " + I18n.t("LargeFileStatisticsPane.dropped", String.format(Locale.ROOT, "%,d", stats.droppedPaths()));
        }
        summaryLabel.setText(text);
        xsdButton.setDisable(stats.paths().isEmpty());
    }

    /** Forgets the statistics (after the file changed). */
    void reset() {
        result = null;
        paths.getItems().clear();
        xsdButton.setDisable(true);
        summaryLabel.setText(I18n.t("LargeFileStatisticsPane.summaryLabel.text"));
    }

    /** What filtering by a value of the shown profile means. */
    record FilterTarget(String parentPath, String field, String value) {
    }

    /**
     * For the selected value: an element's text filters its parent's siblings (the records) by the element
     * name, an attribute's value filters the element's siblings by {@code @name}; {@code null} when there is
     * no element around the records (the value of the root or of a child of the root).
     */
    FilterTarget filterTarget() {
        PathStats item = paths.getSelectionModel().getSelectedItem();
        LargeValueProfile.TopValue top = topValues.getSelectionModel().getSelectedItem();
        String source = valueSource.getValue();
        if (item == null || top == null || source == null) {
            return null;
        }
        String recordPath = source.equals(TEXT_SOURCE) ? parentPath(item.path()) : item.path();
        String parent = recordPath == null ? null : parentPath(recordPath);
        if (parent == null) {
            return null;
        }
        String field = source.equals(TEXT_SOURCE) ? item.path().substring(item.path().lastIndexOf('/') + 1) : "@" + source;
        return new FilterTarget(parent, field, top.value());
    }

    /** @return the path without its last step, or {@code null} for the root */
    private static String parentPath(String path) {
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? null : path.substring(0, slash);
    }

    private void filterBySelectedValue() {
        FilterTarget target = filterTarget();
        if (target != null) {
            host.filterByValue(target.parentPath(), target.field(), target.value());
        }
    }

    // test access
    void filterTargetForTesting() {
        filterBySelectedValue();
    }

    LargeXmlStatistics.Result resultForTesting() {
        return result;
    }

    TableView<LargeValueProfile.TopValue> topValuesForTesting() {
        return topValues;
    }

    void setValueSourceForTesting(String attribute) {
        valueSource.setValue(attribute);
    }

    String factsForTesting() {
        return detailFacts.getText();
    }

    TableView<PathStats> tableForTesting() {
        return paths;
    }
}
