package org.fxt.freexmltoolkit.controls.shell;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Popup;
import javafx.stage.Window;

import org.fxt.freexmltoolkit.FxtGui;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.editor.ExportResult;
import org.fxt.freexmltoolkit.controls.theme.ActionColor;
import org.fxt.freexmltoolkit.controls.theme.SemanticIcon;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportFormat;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportWriters;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.TsvClipboard;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.GridSelectionStatistics;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.GridStatisticsReport;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.StatisticsFormat;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.util.DialogHelper;
import org.fxt.freexmltoolkit.util.FileChooserHelper;

/**
 * The popup behind the status bar's grid figures: every key figure of the selected cells (total and per column),
 * copy the figures or the values (TSV + HTML, as spreadsheets take them) and export both as Excel or CSV
 * ({@link GridStatisticsReport} through {@link ReportWriters}).
 */
public final class GridStatisticsPopup {

    private static final org.apache.logging.log4j.Logger logger =
            org.apache.logging.log4j.LogManager.getLogger(GridStatisticsPopup.class);

    private static final double ROW_HEIGHT = 30; // -fx-cell-size of .fxt-analysis-table
    private static final double MIN_WIDTH = 520;
    private static final double MAX_WIDTH = 1600;
    /** Approximate width of one character of the table text, for the column widths. */
    private static final double CHAR_WIDTH = 7.5;

    /** Columns of {@link StatisticsFormat#headers()} that count cells left out of the figures. */
    private static final int EMPTY_COLUMN = 3;
    private static final int NOT_MATCHING_COLUMN = 5;

    private final Popup popup = new Popup();
    private final VBox content;
    @FXML private Label subtitle;
    @FXML private TableView<List<String>> table;
    @FXML private MenuItem exportXlsx;
    @FXML private MenuItem exportCsv;
    @FXML private Label status;

    /** Screen y of the status-bar entry: the popup's lower edge stays just above it, whatever its height. */
    private double anchorTop = Double.NaN;
    private GridSelectionStatistics stats;
    private String subject = "";

    public GridStatisticsPopup() {
        content = (VBox) FxmlViews.loadContent(this, "/pages/views/GridStatisticsPopup.fxml");
        popup.getContent().add(content);
        popup.setAutoHide(true);
        popup.setAutoFix(true);
        popup.setHideOnEscape(true);
        SemanticIcon.paint((IconifyIcon) exportXlsx.getGraphic(), ActionColor.TOOL);
        SemanticIcon.paint((IconifyIcon) exportCsv.getGraphic(), ActionColor.TOOL);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label(""));
        // the window's height is known only after a pulse, and changes when other figures arrive
        popup.heightProperty().addListener((obs, oldV, newV) -> placeAboveAnchor());
    }

    private void placeAboveAnchor() {
        if (popup.isShowing() && !Double.isNaN(anchorTop)) {
            // the content's bounds include its drop shadow; the window may be larger or not yet resized
            double bottom = Math.max(popup.getHeight(), content.localToScene(content.getBoundsInLocal()).getMaxY());
            popup.setY(anchorTop - bottom - 2);
        }
    }

    /** @return whether the popup is shown */
    public boolean isShowing() {
        return popup.isShowing();
    }

    /** Hides the popup. */
    public void hide() {
        popup.hide();
    }

    /**
     * Shows the figures above {@code anchor} (the status-bar entry).
     *
     * @param subject the document's name, for the export
     */
    public void show(Node anchor, GridSelectionStatistics stats, String subject) {
        if (stats == null || stats.pending() || anchor.getScene() == null || anchor.getScene().getWindow() == null) {
            return;
        }
        update(stats, subject);
        status.setText("");
        applyTheme();
        Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        popup.show(anchor.getScene().getWindow(), b.getMinX(), b.getMinY());
        update(stats, subject); // sized against the owner window, known only now
        content.applyCss();
        content.layout();
        popup.sizeToScene();
        anchorTop = b.getMinY();
        placeAboveAnchor();
    }

    /** Shows other figures (the selection changed while the popup is open). */
    public void update(GridSelectionStatistics stats, String subject) {
        if (stats == null || stats.pending()) {
            return;
        }
        this.stats = stats;
        this.subject = subject == null ? "" : subject;
        boolean showing = popup.isShowing();
        subtitle.setText(I18n.t("GridStatisticsPopup.cells", String.format(I18n.locale(), "%,d", stats.cells()),
                String.valueOf(stats.columns().size())));
        fillTable(StatisticsFormat.headers(), StatisticsFormat.rows(stats, false));
        if (showing) {
            popup.sizeToScene(); // other figures, other size; the height listener keeps it above the anchor
        }
    }

    private void fillTable(List<String> headers, List<List<String>> rows) {
        table.getColumns().clear();
        for (int i = 0; i < headers.size(); i++) {
            int index = i;
            // counters of what does not fit (empty cells, values of another kind) only matter when there are some
            boolean counter = index == EMPTY_COLUMN || index == NOT_MATCHING_COLUMN;
            boolean used = i == 0 || rows.stream().map(r -> r.get(index))
                    .anyMatch(v -> !v.isEmpty() && !(counter && "0".equals(v)));
            if (!used) {
                continue; // e.g. the date columns of number figures
            }
            TableColumn<List<String>, String> column = new TableColumn<>(headers.get(i));
            column.setSortable(false);
            column.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().get(index)));
            if (i > 1) {
                column.getStyleClass().add("fxt-grid-stats-number");
            }
            column.setPrefWidth(columnWidth(headers.get(i), rows, index));
            table.getColumns().add(column);
        }
        table.getItems().setAll(rows);
        table.setFixedCellSize(ROW_HEIGHT);
        // every row visible up to 8, the rest scrolls
        table.setPrefHeight((Math.min(8, rows.size()) + 1) * ROW_HEIGHT + 8);
        double width = table.getColumns().stream().mapToDouble(TableColumn::getPrefWidth).sum() + 24;
        Window owner = popup.getOwnerWindow();
        double max = owner != null ? owner.getWidth() - 40 : MAX_WIDTH;
        content.setPrefWidth(Math.max(MIN_WIDTH, Math.min(width + 24, Math.min(max, MAX_WIDTH))));
    }

    private static double columnWidth(String header, List<List<String>> rows, int index) {
        int chars = header.length();
        for (List<String> row : rows) {
            chars = Math.max(chars, row.get(index).length());
        }
        return Math.min(260, chars * CHAR_WIDTH + 28);
    }

    @FXML
    public void onCopyFigures() {
        copy(GridStatisticsReport.figureTable(stats), I18n.t("GridStatisticsPopup.copied-figures"));
    }

    @FXML
    public void onCopyValues() {
        copy(GridStatisticsReport.valueTable(stats), I18n.t("GridStatisticsPopup.copied-values",
                String.format(I18n.locale(), "%,d", stats.cells())));
    }

    private void copy(List<List<String>> cells, String done) {
        ClipboardContent clip = new ClipboardContent();
        clip.putString(TsvClipboard.toTsv(cells));
        clip.putHtml(TsvClipboard.toHtml(cells, true));
        Clipboard.getSystemClipboard().setContent(clip);
        status.setText(done);
    }

    @FXML
    public void onExportXlsx() {
        export(ReportFormat.XLSX);
    }

    @FXML
    public void onExportCsv() {
        export(ReportFormat.CSV);
    }

    private void export(ReportFormat format) {
        Window owner = popup.getOwnerWindow();
        GridSelectionStatistics figures = stats;
        String name = subject;
        popup.hide();
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("GridStatisticsPopup.export-title", format.label()));
        String base = name.isBlank() ? "grid" : name.replaceFirst("\\.[^.]+$", "");
        chooser.setInitialFileName(base + "-statistics." + format.extension());
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                format.label() + " (*." + format.extension() + ")", "*." + format.extension()));
        File file = FileChooserHelper.showSaveDialog(chooser, owner);
        if (file == null) {
            return;
        }
        exportTo(figures, name, format, file.toPath(), owner);
    }

    /** Writes the report off the FX thread and confirms it (also the test entry point). */
    void exportTo(GridSelectionStatistics figures, String name, ReportFormat format, Path target, Window owner) {
        FxtGui.executorService.submit(() -> {
            try {
                ReportWriters.write(GridStatisticsReport.report(figures, name), format, target);
                Platform.runLater(() -> ExportResult.saved(owner, I18n.t("GridStatisticsPopup.what"), target.toFile()));
            } catch (Exception e) {
                logger.warn("Exporting the grid statistics failed", e);
                Platform.runLater(() -> DialogHelper.showFailure(I18n.t("GridStatisticsPopup.export-failed-title"),
                        I18n.t("GridStatisticsPopup.export-failed", target.getFileName().toString()), e));
            }
        });
    }

    private void applyTheme() {
        content.getStyleClass().removeAll("root", "fxt-theme-dark", "fxt-theme-light");
        content.getStyleClass().addAll("root", ThemeManager.currentIsDark() ? "fxt-theme-dark" : "fxt-theme-light");
        if (content.getStylesheets().isEmpty()) {
            for (String sheet : new String[]{"/css/design-tokens.css", "/css/unified-shell.css"}) {
                var url = GridStatisticsPopup.class.getResource(sheet);
                if (url != null) {
                    content.getStylesheets().add(url.toExternalForm());
                }
            }
        }
        ThemeManager.syncAppearanceSheet(content);
    }

    /** @return the shown figure table (tests) */
    TableView<List<String>> tableForTest() {
        return table;
    }

    /** @return the popup's content (tests) */
    VBox contentForTest() {
        return content;
    }
}
