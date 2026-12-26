package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.ObservableListBase;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.serialization.XmlParser;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.ErrorExplanations;
import org.fxt.freexmltoolkit.service.bookmarks.Bookmark;
import org.fxt.freexmltoolkit.service.bookmarks.BookmarkService;
import org.fxt.freexmltoolkit.service.largefile.LargeFileIndex;
import org.fxt.freexmltoolkit.service.largefile.LargeFileIndexCache;
import org.fxt.freexmltoolkit.service.largefile.LargeFileJournal;
import org.fxt.freexmltoolkit.service.largefile.LargeFilePatcher;
import org.fxt.freexmltoolkit.service.largefile.LargeFileValidation;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlCheckpoints;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Cursor;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlWindow;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;
import org.fxt.freexmltoolkit.service.telemetry.TelemetryEvent;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * Large File Viewer: a view of a text or XML file of any size. The file is indexed once in the
 * background ({@link LargeFileIndex}); the visible rows are read from disk as they scroll into view,
 * so a file of several GB needs only a few MB of memory.
 *
 * <p>Tabs: Text (go to line, find, copy), Problems (streaming validation), Structure (element tree
 * and records, {@link LargeFileStructurePane}), Graphic (one window of the file in the grid, editable
 * and written back into the file, {@link LargeFileWindowPane}) and Statistics (element paths,
 * {@link LargeFileStatisticsPane}). A change of the file on disk is noticed and offers a reload.</p>
 */
public class LargeFileView extends VBox {

    private static final Logger logger = LogManager.getLogger(LargeFileView.class);
    static final double ROW_HEIGHT = 18;
    /** The most hits a search lists (tests make it small). */
    static int maxHits = 10_000;
    static final int MAX_COPY_ROWS = 100_000;
    /** Children per page in the tree and the records table. */
    static final int PAGE = LargeFileStructurePane.PAGE;
    /** Elements larger than this are not opened as a new document. */
    static final int MAX_EXTRACT_BYTES = 50 * 1024 * 1024;
    /** Stop after this many problems. */
    static final int MAX_PROBLEMS = 1000;
    /**
     * The tokens of the row colouring, linear in the row length: an attribute name only starts at the beginning of a
     * run of name characters (lookbehind) and no run is given back (possessive). The former {@code ([\w:.-]+)(?=\s*=)}
     * tried every position of a long run without "=" - Base64 data, long values - to its end: 9 s for one screen of
     * 4 KB rows (telemetry 3.9.2: a 1.37 GB file, 10 s + 22.6 s frozen).
     */
    static final Pattern TOKENS = Pattern.compile(
            "(<!--.*?(?:-->|$))|(</?[\\w:.-]++|/?>|<\\?[\\w:.-]*+|\\?>)|(?<![\\w:.-])([\\w:.-]++)(?=\\s*=)"
                    + "|(\"[^\"]*+\"?|'[^']*+'?)");

    /** A piece of work run off the FX thread; polls {@code cancelled}, reports byte offsets to {@code progress}. */
    @FunctionalInterface
    interface Job<T> {
        T run(BooleanSupplier cancelled, LongConsumer progress) throws Exception;
    }

    /**
     * Which part of the file the Graphic tab shows.
     *
     * @param parent    the element whose children the window holds, or {@code null} for the root window
     * @param ancestors the elements from the root down to the parent's parent
     * @param subject   the root (root window) or the parent
     * @param start     the cursor of the first child, or {@code null} for the first child
     * @param maxCount  at most this many children (fewer when they do not fit {@link LargeXmlWindow#MAX_WINDOW_BYTES})
     */
    record WindowSpec(Node parent, List<Node> ancestors, Node subject, Cursor start, int maxCount) {
    }

    /** A window that is shown: its spec, the window, the children it holds, where the next one starts. */
    record ShownWindow(WindowSpec spec, LargeXmlWindow window, List<Node> children, Cursor next) {
    }

    /** What to do with edits that are not written yet. */
    enum PendingChoice { APPLY, DISCARD, CANCEL }

    /** Test hook: answers the "unapplied changes" question instead of a dialog. */
    static java.util.function.Function<String, PendingChoice> pendingAnswer;
    /** Test hook: the schema chosen in "Against a Schema…" instead of a file chooser. */
    static java.util.function.Supplier<java.io.File> schemaChoice;

    @FXML private Label info;
    @FXML private TextField lineField;
    @FXML private TextField findField;
    @FXML private CheckBox regexCheck;
    @FXML private CheckBox caseCheck;
    @FXML private javafx.scene.control.MenuButton whereBox;
    /** where in the XML matches count (the choice of {@link #whereBox}) */
    private org.fxt.freexmltoolkit.service.largefile.LargeSearchScope whereValue =
            org.fxt.freexmltoolkit.service.largefile.LargeSearchScope.ANYWHERE;
    @FXML private Button findButton;
    @FXML private HBox progressBox;
    @FXML private Label progressLabel;
    @FXML private ProgressBar progressBar;
    @FXML private HBox changedBar;
    @FXML private Label changedLabel;
    @FXML private SplitPane split;
    @FXML private StackPane rowsSlot;
    @FXML private ListView<LargeFileIndex.Hit> results;
    @FXML private Label status;
    @FXML private javafx.scene.control.MenuButton validateButton;
    @FXML private MenuItem validateDeclared;
    /** whether the menu item names the declared schema, or a search for it runs */
    private boolean declaredShown;
    /** finds the declared schema, {@code null} = none; never called on the FX thread, replaced by tests */
    java.util.function.Function<Path, java.io.File> declaredSchemaFinder =
            file -> LargeFileValidation.declaredSchema(file).orElse(null);
    @FXML private javafx.scene.control.Tab problemsTab;
    @FXML private Label problemsLabel;
    @FXML private javafx.scene.control.TableView<LargeFileValidation.Problem> problems;
    @FXML private javafx.scene.control.TableColumn<LargeFileValidation.Problem, String> severityColumn;
    @FXML private javafx.scene.control.TableColumn<LargeFileValidation.Problem, String> problemLineColumn;
    @FXML private javafx.scene.control.TableColumn<LargeFileValidation.Problem, String> problemColumnColumn;
    @FXML private javafx.scene.control.TableColumn<LargeFileValidation.Problem, String> messageColumn;
    @FXML private javafx.scene.control.TabPane views;
    @FXML private javafx.scene.control.Tab textTab;
    @FXML private javafx.scene.control.Tab structureTab;
    @FXML private javafx.scene.control.Tab graphicTab;
    @FXML private javafx.scene.control.Tab statisticsTab;
    @FXML private Button scopeButton;

    private final Path path;
    private final ListView<Integer> flow = new ListView<>();
    private final RowNumbers rowNumbers = new RowNumbers();
    private final LargeFileScrollRail rail = new LargeFileScrollRail();
    /** The most rows the list holds at once; a larger file is shown through a moving window of rows. */
    static int rowWindow = 10_000_000;
    /** Rows from a window edge at which the window moves on. */
    static int rebaseMargin = 2_000;
    private javafx.scene.control.skin.VirtualFlow<?> virtualFlow;
    private boolean rebasing;
    private boolean edgeCheckPending;
    /** checkpoints moved along with an applied change, used by the next {@link #installIndex} */
    private LargeXmlCheckpoints carriedCheckpoints;
    private final LargeFileStructurePane structurePane;
    private final LargeFileWindowPane windowPane;
    private final LargeFileStatisticsPane statisticsPane;
    /** Set when the view closes: stops jobs. */
    private final AtomicBoolean closed = new AtomicBoolean();
    /** Stops the running structure index pass (a new one replaces it). */
    private AtomicBoolean structureIndexStop = new AtomicBoolean();
    /** Files smaller than this get no structure index (reading from the start is fast enough). */
    static long structureIndexMinSize = 2 * LargeXmlCheckpoints.DEFAULT_INTERVAL;
    /** The distance between checkpoints (smaller in tests). */
    static long structureIndexInterval = LargeXmlCheckpoints.DEFAULT_INTERVAL;
    /** The cancel flags of the running jobs. */
    private final Set<AtomicBoolean> running = ConcurrentHashMap.newKeySet();
    private volatile AtomicBoolean shownJob;
    private volatile LargeFileIndex index;
    private volatile LargeXmlStructure structure;
    private volatile boolean applying;
    private volatile DiskStamp stamp;
    private final Timeline changeCheck;
    private boolean changeCheckRunning;
    private ShownWindow shown;
    /** Set once a window was asked for (the Graphic tab then does not pick one itself). */
    private boolean windowRequested;
    /** The windows shown before the current one (Previous). */
    private final Deque<WindowSpec> history = new ArrayDeque<>();
    private Runnable onIndexed = () -> { };
    private java.util.function.BiConsumer<String, String> documentOpener = (name, text) -> { };
    private Runnable closer = () -> { };
    /** What the viewer did, for the usage statistics: fixed words, durations and the file size only. */
    private final LargeViewerJobs jobs = new LargeViewerJobs();

    public LargeFileView(Path path) {
        this.path = path;
        FxmlViews.load(this, "/pages/views/LargeFileView.fxml");
        installWhereBox();
        getChildren().remove(results);
        flow.setFixedCellSize(ROW_HEIGHT);
        flow.setItems(rowNumbers);
        flow.setCellFactory(f -> new RowCell());
        flow.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        flow.getSelectionModel().selectedIndexProperty().addListener((obs, o, n) -> selectionChanged());
        flow.setId("large-file-flow");
        flow.getStyleClass().add("fxt-large-file-rows");
        flow.setContextMenu(textMenu());
        HBox rowsBox = new HBox(flow, rail);
        HBox.setHgrow(flow, javafx.scene.layout.Priority.ALWAYS);
        rowsSlot.getChildren().add(rowsBox);
        rail.setOnSeek(row -> scrollToRow(row));
        rail.setDescriber(this::describeRow);
        flow.skinProperty().addListener((obs, o, skin) -> Platform.runLater(this::attachVirtualFlow));
        flow.heightProperty().addListener((obs, o, h) -> updateRail());
        flow.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (index == null || e.isShiftDown()) {
                return;
            }
            if (e.getCode() == javafx.scene.input.KeyCode.HOME) {
                showRow(0);
                e.consume();
            } else if (e.getCode() == javafx.scene.input.KeyCode.END) {
                showRow(index.rowCount() - 1);
                e.consume();
            }
        });
        results.setCellFactory(list -> new HitCell());
        results.getSelectionModel().selectedItemProperty().addListener((obs, o, hit) -> {
            if (hit != null) {
                showRow(hit.row());
            }
        });
        results.setContextMenu(hitMenu());
        structurePane = new LargeFileStructurePane(new StructureHost());
        structureTab.setContent(structurePane);
        windowPane = new LargeFileWindowPane(new WindowHost());
        graphicTab.setContent(windowPane);
        statisticsPane = new LargeFileStatisticsPane(new StatisticsHost());
        statisticsTab.setContent(statisticsPane);
        structureTab.setOnSelectionChanged(e -> {
            if (structureTab.isSelected()) {
                structurePane.ensureRoot(() -> { });
            }
        });
        graphicTab.setOnSelectionChanged(e -> {
            if (graphicTab.isSelected() && shown == null && !windowRequested && structure != null) {
                WindowSpec spec = structurePane.selectionSpec();
                if (spec != null) {
                    loadWindow(spec, false);
                } else {
                    rootWindow();
                }
            }
        });
        // leaving the Text or Structure tab: its place goes onto the way back (Alt+←)
        views.getSelectionModel().selectedItemProperty().addListener((obs, o, tab) -> {
            if ((o == textTab || o == structureTab) && (tab == textTab || tab == structureTab) && index != null) {
                remember(placeIn(o));
            }
        });
        views.getSelectionModel().selectedItemProperty().addListener((obs, o, tab) -> jobs.tabShown(
                tab == structureTab ? "structure" : tab == graphicTab ? "graphic" : tab == statisticsTab ? "statistics"
                        : tab == problemsTab ? "problems" : "text"));
        addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
        BookmarkService.getInstance().addListener(bookmarkListener);
        setUpProblems();
        setXmlTabsDisabled(true);
        setDisableControls(true);
        info.setText(I18n.t("LargeFileView.indexing-info", path.getFileName()));
        changeCheck = new Timeline(new KeyFrame(Duration.seconds(2), e -> checkForChanges()));
        changeCheck.setCycleCount(Timeline.INDEFINITE);
        index(null);
    }

    /** @return the file shown */
    public Path path() {
        return path;
    }

    /** Called on the FX thread once the file is indexed (tests). */
    /** @return the size of the indexed file in bytes, {@code -1} before the first index */
    long indexedSize() {
        return index == null ? -1 : index.size();
    }

    void setOnIndexed(Runnable action) {
        onIndexed = action == null ? () -> { } : action;
    }

    /** Opens an extracted element as a new document (name, text). */
    public void setDocumentOpener(java.util.function.BiConsumer<String, String> opener) {
        documentOpener = opener == null ? (name, text) -> { } : opener;
    }

    /** Closes the viewer's tab (after "Apply" in the close prompt). */
    public void setCloser(Runnable closer) {
        this.closer = closer == null ? () -> { } : closer;
    }

    // ---- background jobs ----------------------------------------------------------------------

    /** Runs a job with the progress bar (relative to the file size); {@code done} and {@code failed} on the FX thread. */
    <T> void background(String action, String label, Job<T> job, Consumer<T> done, Runnable failed) {
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        background(action, label, current == null ? path.toFile().length() : current.size(), job, done, failed);
    }

    /**
     * @param action the fixed word the job is reported under in the usage statistics ({@code search}, {@code window},
     *               ...); never a label, those name files and elements
     */
    private <T> void background(String action, String label, long total, Job<T> job, Consumer<T> done,
                                Runnable failed) {
        long started = System.nanoTime();
        AtomicBoolean cancelled = new AtomicBoolean();
        running.add(cancelled);
        shownJob = cancelled;
        showProgress(label, total <= 0 ? -1 : 0);
        LongConsumer progress = read -> Platform.runLater(() -> {
            if (shownJob == cancelled) {
                progressBar.setProgress(total <= 0 ? -1 : Math.min(1, (double) read / total));
            }
        });
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            try {
                T result = job.run(() -> cancelled.get() || closed.get(), progress);
                jobs.finished(action, TelemetryEvent.Status.OK, started, total, null);
                Platform.runLater(() -> {
                    finished(cancelled);
                    if (!closed.get()) {
                        done.accept(result);
                    }
                });
            } catch (CancellationException e) {
                jobs.finished(action, TelemetryEvent.Status.CANCELLED, started, total, null);
                Platform.runLater(() -> {
                    finished(cancelled);
                    status.setText(I18n.t("LargeFileView.cancelled", label));
                    failed.run();
                });
            } catch (Throwable e) { // NOPMD - an Error (out of memory) must end the job too, or its progress stays forever
                if (e instanceof Error && !(e instanceof StackOverflowError)) {
                    Telemetry.reportError(e, "large_viewer"); // frees the memory reserve first
                }
                // a path that names nothing, an element too large to open: the request, not a fault
                jobs.finished(action, e instanceof org.fxt.freexmltoolkit.service.telemetry.UserInputFailure
                        ? TelemetryEvent.Status.INVALID_INPUT : TelemetryEvent.Status.ERROR, started, total, e);
                logger.debug("{} failed: {}", label, e.getMessage(), e);
                String reason = e instanceof OutOfMemoryError ? I18n.t("LargeFileView.out-of-memory")
                        : e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                Platform.runLater(() -> {
                    finished(cancelled);
                    status.setText(I18n.t("LargeFileView.failed", label, reason));
                    failed.run();
                });
            }
        });
    }

    private void finished(AtomicBoolean job) {
        running.remove(job);
        if (running.isEmpty()) {
            hideProgress();
        }
    }

    private void showProgress(String text, double progress) {
        progressLabel.setText(text);
        progressBar.setProgress(progress);
        progressBox.setVisible(true);
        progressBox.setManaged(true);
    }

    private void hideProgress() {
        progressBox.setVisible(false);
        progressBox.setManaged(false);
    }

    @FXML
    public void onCancel() {
        running.forEach(job -> job.set(true));
    }

    // ---- index --------------------------------------------------------------------------------

    /** (Re)indexes the file; {@code after} runs on the FX thread once it is shown (may be {@code null}). */
    /** whether the index job runs */
    private boolean indexing;

    private void index(Runnable after) {
        long t0 = System.nanoTime();
        indexing = true;
        LargeFileJournal.Pending interrupted = LargeFileJournal.inUserCache().pending(path).orElse(null);
        boolean restore = interrupted != null && askRestore(interrupted);
        background("index", I18n.t("LargeFileView.indexing", path.getFileName()), path.toFile().length(),
                (cancelled, progress) -> {
                    if (interrupted != null) {
                        if (restore) {
                            interrupted.restore(path);
                        } else {
                            interrupted.discard();
                        }
                    }
                    DiskStamp before = DiskStamp.of(path);
                    return Map.entry(before, LargeFileIndex.open(path, indexCache(), progress, cancelled,
                            partial -> Platform.runLater(() -> installPartial(partial))));
                }, built -> {
                    indexing = false;
                    installIndex(built.getValue(), built.getKey());
                    logger.debug("Indexed {} in {} ms", path, (System.nanoTime() - t0) / 1_000_000);
                    if (after != null) {
                        after.run();
                    }
                    onIndexed.run();
                }, () -> {
                    indexing = false;
                    LargeFileIndex part = index; // NOPMD - closed here: the whole index did not come
                    if (part != null && part.isPartial()) {
                        index = null;
                        flow.getSelectionModel().clearSelection();
                        rowNumbers.setWindow(0, 0);
                        closeQuietly(part);
                    }
                    info.setText(I18n.t("LargeFileView.cannot-be-shown", path.getFileName(), status.getText()));
                });
    }

    /**
     * Shows the part of the file indexed so far (from the index job): rows can be read, scrolled, selected and
     * copied, Go to line works within it; search and the XML tabs wait for the whole index.
     */
    private void installPartial(LargeFileIndex part) {
        LargeFileIndex old = index; // NOPMD - the view owns the index and closes it on dispose
        if (closed.get() || old != null && !old.isPartial() || !isBusyIndexing()) {
            closeQuietly(part);
            return;
        }
        index = part;
        long base = rowNumbers.base();
        rowNumbers.setWindow(base, (int) Math.max(0, Math.min(rowWindow, part.rowCount() - base)));
        lineField.setDisable(false);
        updateRail();
        long total = path.toFile().length();
        info.setText(I18n.t("LargeFileView.info-indexing", path.getFileName(), LargeFileGuard.formatSize(total),
                String.format(Locale.ROOT, "%,d", part.lineCount()),
                total <= 0 ? 0 : (int) Math.min(99, part.size() * 100 / total)));
        if (old == null) {
            status.setText(I18n.t("LargeFileView.reading-while-indexing"));
        }
        closeQuietly(old);
        if (partialObserver != null) {
            partialObserver.accept(part);
        }
    }

    /** Test hook: told on the FX thread after each partial index is shown. */
    static Consumer<LargeFileIndex> partialObserver;

    /** @return whether the index job runs (a partial index is only shown then) */
    private boolean isBusyIndexing() {
        return indexing;
    }

    private void installIndex(LargeFileIndex built, DiskStamp diskStamp) {
        LargeFileIndex shownPart = index != null && index.isPartial() && index != built ? index : null; // NOPMD - closed below once the full index is installed
        index = built;
        structure = looksLikeXml(built) ? new LargeXmlStructure(built) : null;
        stamp = diskStamp;
        changedBar.setVisible(false);
        changedBar.setManaged(false);
        setDisableControls(false);
        setXmlTabsDisabled(structure == null);
        if (shownPart != null) {
            // the rows shown while indexing stay where they are, with the selection
            rowNumbers.setWindow(rowNumbers.base(), (int) Math.min(rowWindow, built.rowCount() - rowNumbers.base()));
            closeQuietly(shownPart);
        } else {
            flow.getSelectionModel().clearSelection();
            rowNumbers.setWindow(0, (int) Math.min(rowWindow, built.rowCount()));
        }
        rail.setMarks(LargeFileScrollRail.Mark.HIT, null);
        rail.setMarks(LargeFileScrollRail.Mark.PROBLEM, null);
        refreshBookmarks();
        updateRail();
        info.setText(I18n.t("LargeFileView.info", path.getFileName(), LargeFileGuard.formatSize(built.size()),
                String.format(Locale.ROOT, "%,d", built.lineCount()), built.charset().name()));
        status.setText(built.fromCache()
                ? I18n.t("LargeFileView.index-from-cache") + " " + I18n.t("LargeFileView.click-a-row-to-select")
                : I18n.t("LargeFileView.click-a-row-to-select"));
        if (!changeCheckRunning) {
            changeCheckRunning = true;
            changeCheck.play();
        }
        if (structureTab.isSelected()) {
            structurePane.ensureRoot(() -> { });
        }
        if (pendingOffset >= 0) {
            long offset = pendingOffset;
            pendingOffset = -1;
            Platform.runLater(() -> showOffset(offset));
        }
        LargeXmlCheckpoints carried = carriedCheckpoints;
        carriedCheckpoints = null;
        if (structure != null && carried != null) {
            structure.setCheckpoints(carried);
            structurePane.checkpointsReady();
        } else if (structure != null && built.size() >= structureIndexMinSize) {
            startStructureIndex(built, structure);
        }
    }

    /**
     * Makes (or loads from the cache) the checkpoints of the structure in the background, so the
     * Structure tab finds elements far into the file without reading everything before them. Its
     * progress is shown in the info line; it does not hold the progress bar of the other jobs.
     */
    private void startStructureIndex(LargeFileIndex forIndex, LargeXmlStructure forStructure) {
        structureIndexStop.set(true);
        AtomicBoolean stop = new AtomicBoolean();
        structureIndexStop = stop;
        String baseInfo = info.getText();
        long started = System.nanoTime();
        long total = forIndex.size();
        int[] shownPercent = {-1};
        LongConsumer progress = read -> {
            int percent = (int) Math.min(100, read * 100 / Math.max(1, total));
            if (percent != shownPercent[0]) {
                shownPercent[0] = percent;
                Platform.runLater(() -> {
                    if (!stop.get() && structure == forStructure) {
                        info.setText(baseInfo + " · " + I18n.t("LargeFileView.structure-index-progress", percent));
                    }
                });
            }
        };
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            try {
                LargeXmlCheckpoints checkpoints = LargeXmlCheckpoints.open(forStructure, indexCache(),
                        structureIndexInterval, PAGE, () -> stop.get() || closed.get(), progress);
                jobs.finished("structure_index", TelemetryEvent.Status.OK, started, total, null);
                Platform.runLater(() -> {
                    if (!stop.get() && structure == forStructure) {
                        forStructure.setCheckpoints(checkpoints);
                        structurePane.checkpointsReady();
                        info.setText(baseInfo + " · " + I18n.t("LargeFileView.structure-index-ready"));
                    }
                });
            } catch (CancellationException e) {
                jobs.finished("structure_index", TelemetryEvent.Status.CANCELLED, started, total, null);
            } catch (Throwable e) { // NOPMD - out of memory must not stay unnoticed either
                if (e instanceof Error && !(e instanceof StackOverflowError)) {
                    Telemetry.reportError(e, "large_viewer");
                }
                jobs.finished("structure_index", TelemetryEvent.Status.ERROR, started, total, e);
                logger.debug("Structure index of {} failed", path, e);
                Platform.runLater(() -> {
                    if (structure == forStructure) {
                        info.setText(baseInfo);
                    }
                });
            }
        });
    }

    /** Releases the index and forgets everything read from it (before the file is rewritten or reloaded). */
    private LargeFileIndex releaseIndex() {
        LargeFileIndex old = index; // NOPMD - the view owns the index and closes it on dispose
        structureIndexStop.set(true);
        index = null;
        structure = null;
        flow.getSelectionModel().clearSelection();
        rowNumbers.setWindow(0, 0);
        results.getItems().clear();
        structurePane.reset();
        statisticsPane.reset();
        setDisableControls(true);
        return old;
    }

    private static void closeQuietly(LargeFileIndex index) {
        if (index != null) {
            try {
                index.close();
            } catch (IOException e) {
                logger.debug("Closing {}: {}", index.path(), e.getMessage());
            }
        }
    }

    private void setDisableControls(boolean disabled) {
        validateButton.setDisable(disabled);
        lineField.setDisable(disabled);
        findField.setDisable(disabled);
        findButton.setDisable(disabled);
    }

    private void setXmlTabsDisabled(boolean disabled) {
        whereBox.setDisable(disabled);
        structureTab.setDisable(disabled);
        graphicTab.setDisable(disabled);
        statisticsTab.setDisable(disabled);
    }

    private static boolean looksLikeXml(LargeFileIndex index) {
        try {
            for (LargeFileIndex.Row row : index.rows(0, 20)) {
                String text = row.text().strip();
                if (!text.isEmpty()) {
                    return text.startsWith("<");
                }
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    // ---- changes on disk ----------------------------------------------------------------------

    /** Every 2 s while the window has the focus: compares the file's stamp off the FX thread. */
    private void checkForChanges() {
        DiskStamp known = stamp;
        if (known == null || applying || closed.get() || getScene() == null || getScene().getWindow() == null
                || !getScene().getWindow().isFocused() || changedBar.isVisible()) {
            return;
        }
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            DiskStamp now = DiskStamp.of(path);
            if (!now.equals(known)) {
                Platform.runLater(() -> {
                    if (stamp == known && !applying) {
                        showChanged(now);
                    }
                });
            }
        });
    }

    private void showChanged(DiskStamp now) {
        changedLabel.setText(now.exists() ? I18n.t("LargeFileView.changed-on-disk", path.getFileName())
                : I18n.t("LargeFileView.deleted-on-disk", path.getFileName()));
        changedBar.setVisible(true);
        changedBar.setManaged(true);
    }

    @FXML
    public void onReload() {
        if (!settlePending(I18n.t("LargeFileView.reload-discards"), false, this::reload)) {
            return;
        }
        reload();
    }

    private void reload() {
        onCancel();
        changedBar.setVisible(false);
        changedBar.setManaged(false);
        shown = null;
        windowRequested = false;
        history.clear();
        windowPane.clear(I18n.t("LargeFileWindowPane.messageLabel.text"));
        closeQuietly(releaseIndex());
        index(null);
    }

    // ---- keys and text ------------------------------------------------------------------------

    private void onKey(KeyEvent e) {
        if (e.isShortcutDown() && e.getCode() == KeyCode.G) {
            views.getSelectionModel().select(textTab);
            lineField.requestFocus();
            lineField.selectAll();
            e.consume();
        } else if (e.isShortcutDown() && e.getCode() == KeyCode.F) {
            views.getSelectionModel().select(textTab);
            findField.requestFocus();
            findField.selectAll();
            e.consume();
        } else if (e.isShortcutDown() && e.getCode() == KeyCode.L && !structureTab.isDisabled()) {
            views.getSelectionModel().select(structureTab);
            structurePane.focusPath();
            e.consume();
        } else if (e.isShortcutDown() && e.getCode() == KeyCode.C && !(e.getTarget() instanceof TextField)
                && textTab.isSelected()) {
            copySelection();
            e.consume();
        } else if (e.getCode() == KeyCode.F3) {
            nextHit(e.isShiftDown() ? -1 : 1);
            e.consume();
        } else if (e.getCode() == KeyCode.F2 && !e.isAltDown() && textTab.isSelected()) {
            if (e.isShortcutDown()) {
                toggleBookmark();
            } else {
                nextBookmark(!e.isShiftDown());
            }
            e.consume();
        } else if (e.isShortcutDown() && e.isShiftDown() && !e.isAltDown() && textTab.isSelected()
                && org.fxt.freexmltoolkit.controls.shell.UnifiedShellView.bookmarkDigit(e.getCode()) > 0) {
            setBookmarkNumber(org.fxt.freexmltoolkit.controls.shell.UnifiedShellView.bookmarkDigit(e.getCode()));
            e.consume();
        } else if (e.isAltDown() && !e.isShortcutDown() && (e.getCode() == KeyCode.LEFT || e.getCode() == KeyCode.RIGHT)
                && (textTab.isSelected() || structureTab.isSelected())) {
            goBack(e.getCode() == KeyCode.LEFT);
            e.consume();
        }
    }

    // ---- bookmarks and the way back -------------------------------------------------------------

    /** the byte offsets of this file's bookmarks (Large File Viewer bookmarks only), sorted */
    private volatile java.util.NavigableSet<Long> bookmarkOffsets = new java.util.TreeSet<>();
    private final Consumer<String> bookmarkListener = key -> {
        if (key == null || key.equals(bookmarkKey())) {
            Platform.runLater(this::refreshBookmarks);
        }
    };
    /** a bookmark to show once the file is indexed (opened from the Bookmarks panel) */
    private long pendingOffset = -1;
    /** A place on the way back: a row of the Text tab or an element of the Structure tab (its start offset). */
    record Place(boolean structure, long position) {
    }

    private final Deque<Place> backPlaces = new ArrayDeque<>();
    private final Deque<Place> forwardPlaces = new ArrayDeque<>();
    private boolean walkingHistory;
    private static final int MAX_HISTORY = 100;

    /** @return the file's key in the {@link BookmarkService} */
    String bookmarkKey() {
        return BookmarkService.keyOf(path);
    }

    private void refreshBookmarks() {
        java.util.TreeSet<Long> offsets = new java.util.TreeSet<>();
        for (Bookmark b : BookmarkService.getInstance().forKey(bookmarkKey())) {
            if (b.hasOffset()) {
                offsets.add(b.offset());
            }
        }
        bookmarkOffsets = offsets;
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        if (current != null && current.size() > 0) {
            double size = current.size();
            rail.setMarks(LargeFileScrollRail.Mark.BOOKMARK, offsets.stream().mapToDouble(o -> o / size).toArray());
        }
        flow.refresh();
    }

    /** @return the row of the selection, else the first visible row; -1 without an index */
    private long currentRow() {
        long[] range = selectedRange();
        return range[0] >= 0 ? range[0] : index == null ? -1 : firstVisibleRow();
    }

    /** Ctrl+F2: sets or removes a bookmark on the selected row. */
    void toggleBookmark() {
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        long row = currentRow();
        if (current == null || row < 0) {
            return;
        }
        try {
            LargeFileIndex.Row r = current.row(row);
            boolean set = BookmarkService.getInstance().toggleAtOffset(bookmarkKey(), r.offset(), r.line(), r.text());
            status.setText(I18n.t(set ? "LargeFileView.bookmark-set" : "LargeFileView.bookmark-removed",
                    String.format(Locale.ROOT, "%,d", r.line())));
        } catch (IOException e) {
            status.setText(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(e).what()));
        }
    }

    /** Ctrl+Shift+1…9: gives the selected row's bookmark a number (sets one first). */
    void setBookmarkNumber(int number) {
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        long row = currentRow();
        if (current == null || row < 0) {
            return;
        }
        try {
            LargeFileIndex.Row r = current.row(row);
            BookmarkService.getInstance().setNumberAtOffset(bookmarkKey(), r.offset(), r.line(), number, r.text());
            status.setText(I18n.t("LargeFileView.bookmark-numbered", number, String.format(Locale.ROOT, "%,d", r.line())));
        } catch (IOException e) {
            status.setText(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(e).what()));
        }
    }

    /** F2 / Shift+F2: the next / previous bookmark of this file (round). */
    void nextBookmark(boolean forward) {
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        java.util.NavigableSet<Long> offsets = bookmarkOffsets;
        long row = currentRow();
        if (current == null || offsets.isEmpty()) {
            status.setText(I18n.t("LargeFileView.no-bookmarks"));
            return;
        }
        try {
            long at = row < 0 ? -1 : current.offsetOfRow(row);
            Long target = forward ? offsets.higher(at) : offsets.lower(at);
            if (target == null) {
                target = forward ? offsets.first() : offsets.last();
            }
            showOffset(target);
        } catch (IOException e) {
            status.setText(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(e).what()));
        }
    }

    /** Shows the row that contains byte {@code offset}; before the file is indexed, once it is. */
    public void showOffset(long offset) {
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        if (current == null || current.isPartial() && offset >= current.size()) {
            pendingOffset = offset;
            return;
        }
        views.getSelectionModel().select(textTab);
        try {
            showRow(current.rowOfOffset(Math.min(offset, Math.max(0, current.size() - 1))));
        } catch (IOException e) {
            status.setText(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(e).what()));
        }
    }

    /**
     * Alt+← / Alt+→: back to the place before the last jump / forward again - a row of the Text tab or an
     * element of the Structure tab, shown in its tab.
     */
    void goBack(boolean back) {
        Deque<Place> from = back ? backPlaces : forwardPlaces;
        Deque<Place> to = back ? forwardPlaces : backPlaces;
        if (from.isEmpty() || index == null) {
            return;
        }
        Place target = from.pop();
        if (target.structure() && structure == null) {
            from.push(target);
            return;
        }
        Place here = currentPlace();
        if (here != null) {
            to.push(here);
        }
        walkingHistory = true;
        try {
            if (target.structure()) {
                views.getSelectionModel().select(structureTab);
                structurePane.revealOffset(target.position() + 1);
            } else {
                views.getSelectionModel().select(textTab);
                showRow(target.position());
            }
        } finally {
            walkingHistory = false;
        }
    }

    /**
     * @return where the user is: the selected element in the Structure tab, else (also with nothing
     *         selected there yet) the current row
     */
    private Place currentPlace() {
        return placeIn(views.getSelectionModel().getSelectedItem());
    }

    /** @return the place in a tab: its selected element (Structure), else the current row */
    private Place placeIn(javafx.scene.control.Tab tab) {
        if (tab == structureTab) {
            Node node = structurePane.currentNode();
            if (node != null) {
                return new Place(true, node.start());
            }
        }
        long row = currentRow();
        return row < 0 ? null : new Place(false, row);
    }

    /** Before a jump of more than a screen: the place to come back to. */
    private void rememberBefore(long target) {
        if (walkingHistory || index == null || !textTab.isSelected()) {
            return;
        }
        long here = currentRow();
        if (here >= 0 && Math.abs(here - target) > 40) {
            remember(new Place(false, here));
        }
    }

    /** Puts a place on the way back (not while walking it) and forgets the way forward. */
    void remember(Place here) {
        if (walkingHistory || here == null) {
            return;
        }
        if (!here.equals(backPlaces.peek())) {
            backPlaces.push(here);
            while (backPlaces.size() > MAX_HISTORY) {
                backPlaces.removeLast();
            }
        }
        forwardPlaces.clear();
    }

    /** Before a jump to another place or tab: remembers the current place. */
    void rememberHere() {
        if (index != null) {
            remember(currentPlace());
        }
    }

    @FXML
    public void onGoToLine() {
        if (index == null) {
            return;
        }
        try {
            long line = Long.parseLong(lineField.getText().strip().replace(",", "").replace(".", ""));
            showRow(index.rowOfLine(line));
        } catch (NumberFormatException e) {
            status.setText(I18n.t("LargeFileView.enter-a-line-number-between", index.lineCount()));
        } catch (IOException e) {
            status.setText(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(e).what()));
        }
    }

    /** Scrolls to a row and selects it. */
    public void showRow(long row) {
        if (index == null) {
            return;
        }
        long wanted = Math.max(0, Math.min(row, index.rowCount() - 1));
        rememberBefore(wanted);
        moveWindowTo(wanted);
        int target = (int) Math.max(0, Math.min(wanted - rowNumbers.base(), rowNumbers.size() - 1));
        flow.getSelectionModel().clearAndSelect(target);
        flow.scrollTo(Math.max(0, target - 3));
        flow.getFocusModel().focus(target);
        scrolled();
    }

    /** Scrolls so that {@code row} is at the top, without changing the selection (the rail). */
    void scrollToRow(long row) {
        if (index == null) {
            return;
        }
        long wanted = Math.max(0, Math.min(row, index.rowCount() - 1));
        moveWindowTo(wanted);
        flow.scrollTo((int) Math.max(0, Math.min(wanted - rowNumbers.base(), rowNumbers.size() - 1)));
        scrolled();
    }

    /**
     * Moves the window of rows so that {@code row} lies well inside it (nothing to do for a file that fits
     * the window, or a row already away from its edges). The selection keeps its rows where they are still in
     * the window.
     */
    private void moveWindowTo(long row) {
        long total = index == null ? 0 : index.rowCount();
        if (total <= rowWindow) {
            return;
        }
        long base = rowNumbers.base();
        long end = base + rowNumbers.size();
        boolean inside = row >= base && row < end
                && (row >= base + rebaseMargin || base == 0)
                && (row < end - rebaseMargin || end >= total);
        if (inside) {
            return;
        }
        long newBase = Math.max(0, Math.min(total - rowWindow, row - rowWindow / 2));
        if (newBase == base) {
            return;
        }
        long[] selected = selectedRange();
        rebasing = true;
        try {
            flow.getSelectionModel().clearSelection();
            rowNumbers.setWindow(newBase, rowWindow);
            if (selected[0] >= 0) {
                long from = Math.max(selected[0], newBase);
                long to = Math.min(selected[1], newBase + rowWindow - 1);
                if (from <= to) {
                    flow.getSelectionModel().selectRange((int) (from - newBase), (int) (to - newBase) + 1);
                }
            }
        } finally {
            rebasing = false;
        }
    }

    /** Finds the list's VirtualFlow once the skin exists, to follow scrolling. */
    private void attachVirtualFlow() {
        if (flow.lookup(".virtual-flow") instanceof javafx.scene.control.skin.VirtualFlow<?> found && found != virtualFlow) {
            virtualFlow = found;
            found.positionProperty().addListener((obs, o, n) -> scrolled());
        }
    }

    /** @return the first visible row of the file, or -1 */
    private long firstVisibleRow() {
        if (virtualFlow == null || rowNumbers.size() == 0) {
            return -1;
        }
        // with a fixed cell size the position maps linearly to the top row (the visible cells lag behind a
        // scrollTo until the next layout)
        double viewport = virtualFlow.getHeight();
        double scrollable = Math.max(0, rowNumbers.size() * ROW_HEIGHT - viewport);
        long top = (long) Math.floor(virtualFlow.getPosition() * scrollable / ROW_HEIGHT + 1e-6);
        return rowNumbers.base() + Math.max(0, Math.min(top, rowNumbers.size() - 1));
    }

    /** Follows scrolling: the window moves on near its edges; the rail shows the position. */
    private void scrolled() {
        if (rebasing || index == null) {
            return;
        }
        updateRail();
        if (!edgeCheckPending) {
            edgeCheckPending = true;
            Platform.runLater(() -> checkWindowEdges(3));
        }
    }

    /**
     * Moves the window on when the visible rows came near one of its edges. Runs after the list was laid
     * out (the first visible cell is stale before), retried a few pulses while a layout is pending.
     */
    private void checkWindowEdges(int retries) {
        if (index == null || virtualFlow == null) {
            edgeCheckPending = false;
            return;
        }
        if ((virtualFlow.isNeedsLayout() || flow.isNeedsLayout()) && retries > 0) {
            Platform.runLater(() -> checkWindowEdges(retries - 1));
            return;
        }
        edgeCheckPending = false;
        updateRail();
        long top = firstVisibleRow();
        if (top < 0 || index.rowCount() <= rowWindow) {
            return;
        }
        long base = rowNumbers.base();
        int at = (int) (top - base);
        boolean nearStart = at < rebaseMargin && base > 0;
        boolean nearEnd = at > rowNumbers.size() - rebaseMargin && base + rowNumbers.size() < index.rowCount();
        if (nearStart || nearEnd) {
            moveWindowTo(top);
            flow.scrollTo((int) Math.max(0, top - rowNumbers.base()));
            updateRail();
        }
    }

    private void updateRail() {
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        long total = current == null ? 0 : current.rowCount();
        long top = Math.max(0, firstVisibleRow());
        long visible = Math.max(1, (long) (flow.getHeight() / ROW_HEIGHT));
        rail.setPosition(total, top, visible);
    }

    /** The rail's tooltip: the line at a row. */
    private String describeRow(long row) {
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        if (current == null) {
            return null;
        }
        try {
            LargeFileIndex.Row r = current.row(row);
            return I18n.t("LargeFileView.rail-line", String.format(Locale.ROOT, "%,d", r.line()),
                    String.format(Locale.ROOT, "%.1f", 100.0 * r.offset() / Math.max(1, current.size())));
        } catch (IOException e) {
            return null;
        }
    }

    /** Shows a 1-based line (the view of an editor's "go to line"). */
    public void showLine(long line) throws IOException {
        if (index != null) {
            showRow(index.rowOfLine(line));
        }
    }

    /** @return the first and last selected row, or -1 */
    private long[] selectedRange() {
        var indices = flow.getSelectionModel().getSelectedIndices();
        if (indices.isEmpty()) {
            return new long[] {-1, -1};
        }
        int min = Integer.MAX_VALUE;
        int max = -1;
        for (Integer i : indices) {
            min = Math.min(min, i);
            max = Math.max(max, i);
        }
        return new long[] {rowNumbers.base() + min, rowNumbers.base() + max};
    }

    private void selectionChanged() {
        long[] range = selectedRange();
        if (index == null || range[0] < 0) {
            return;
        }
        try {
            LargeFileIndex.Row first = index.row(range[0]);
            long rows = range[1] - range[0] + 1;
            status.setText(I18n.t("LargeFileView.line-byte-offset", String.format(Locale.ROOT, "%,d", first.line()),
                    rows > 1 ? " · " + I18n.t("LargeFileView.rows-selected", String.format(Locale.ROOT, "%,d", rows)) : "",
                    String.format(Locale.ROOT, "%,d", first.offset())));
        } catch (IOException e) {
            status.setText("");
        }
    }

    private void copySelection() {
        long[] range = selectedRange();
        long selectionStart = range[0];
        long selectionEnd = range[1];
        if (index == null || selectionStart < 0) {
            return;
        }
        long count = Math.min(MAX_COPY_ROWS, selectionEnd - selectionStart + 1);
        try {
            List<LargeFileIndex.Row> rows = index.rows(selectionStart, (int) count);
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < rows.size(); i++) {
                if (i > 0 && !rows.get(i).continuation()) {
                    text.append('\n');
                }
                text.append(rows.get(i).text());
            }
            ClipboardContent content = new ClipboardContent();
            content.putString(text.toString());
            Clipboard.getSystemClipboard().setContent(content);
            status.setText(I18n.t("LargeFileView.copied-rows", String.format(Locale.ROOT, "%,d", rows.size()),
                    count < selectionEnd - selectionStart + 1 ? I18n.t("LargeFileView.atMost", MAX_COPY_ROWS) : ""));
        } catch (IOException e) {
            status.setText(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(e).what()));
        }
    }

    private ContextMenu textMenu() {
        MenuItem copy = new MenuItem(I18n.t("LargeFileView.copy"), new IconifyIcon("bi-clipboard"));
        copy.setOnAction(e -> copySelection());
        MenuItem structureItem = new MenuItem(I18n.t("LargeFileView.show-in-structure"), new IconifyIcon("bi-diagram-3"));
        structureItem.setOnAction(e -> showSelectionInStructure());
        MenuItem bookmarkItem = new MenuItem(I18n.t("LargeFileView.toggle-bookmark"), new IconifyIcon("bi-bookmark-plus"));
        bookmarkItem.setOnAction(e -> toggleBookmark());
        ContextMenu menu = new ContextMenu(copy, structureItem, bookmarkItem);
        menu.setOnShowing(e -> {
            boolean none = flow.getSelectionModel().getSelectedIndices().isEmpty();
            bookmarkItem.setDisable(none);
            copy.setDisable(none);
            structureItem.setDisable(none || structure == null);
        });
        return menu;
    }

    private ContextMenu hitMenu() {
        MenuItem structureItem = new MenuItem(I18n.t("LargeFileView.show-in-structure"), new IconifyIcon("bi-diagram-3"));
        structureItem.setOnAction(e -> showHitInStructure(results.getSelectionModel().getSelectedItem()));
        MenuItem countItem = new MenuItem(I18n.t("LargeFileView.count-all-matches"), new IconifyIcon("bi-123"));
        countItem.setOnAction(e -> countAllMatches());
        ContextMenu menu = new ContextMenu(structureItem, countItem);
        menu.setOnShowing(e -> {
            structureItem.setDisable(results.getSelectionModel().getSelectedItem() == null || structure == null);
            countItem.setDisable(lastPattern == null || lastComplete);
        });
        return menu;
    }

    /** Shows the element at the first selected row's first tag in the Structure tab. */
    void showSelectionInStructure() {
        long[] range = selectedRange();
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        if (current == null || range[0] < 0) {
            return;
        }
        try {
            LargeFileIndex.Row row = current.row(range[0]);
            String text = row.text();
            int at = 0;
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
            revealOffset(row.offset() + text.substring(0, at).getBytes(current.charset()).length);
        } catch (IOException e) {
            status.setText(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(e).what()));
        }
    }

    /** Shows the element that contains a search hit in the Structure tab. */
    void showHitInStructure(LargeFileIndex.Hit hit) {
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        if (hit == null || current == null) {
            return;
        }
        try {
            LargeFileIndex.Row row = current.row(hit.row());
            revealOffset(row.offset() + row.text().substring(0, Math.min(hit.start(), row.text().length()))
                    .getBytes(current.charset()).length);
        } catch (IOException e) {
            status.setText(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(e).what()));
        }
    }

    private void revealOffset(long offset) {
        if (structure == null) {
            return;
        }
        rememberHere();
        views.getSelectionModel().select(structureTab);
        structurePane.revealOffset(offset);
    }

    // ---- find ---------------------------------------------------------------------------------

    /** Setting: how many parts of the file a search reads at the same time. */
    public static final String THREADS_PROPERTY = "largefile.threads";

    /** The pattern of the last search, for F3 past the listed hits and Count All. */
    private Pattern lastPattern;
    /** whether the last search went through its whole range */
    private boolean lastComplete = true;
    /** the element the search is limited to, or {@code null} for the whole file */
    private Node searchScope;

    /** @return the pattern in the find field, or {@code null} (the status says why) */
    private Pattern findPattern() {
        if (findField.getText().isEmpty()) {
            return null;
        }
        try {
            int flags = caseCheck.isSelected() ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
            return regexCheck.isSelected() ? Pattern.compile(findField.getText(), flags)
                    : Pattern.compile(Pattern.quote(findField.getText()), flags);
        } catch (PatternSyntaxException e) {
            status.setText(I18n.t("LargeFileView.invalid-regular-expression", e.getDescription()));
            return null;
        }
    }

    /** @return where in the XML matches count (Anywhere for files that are not XML) */
    private org.fxt.freexmltoolkit.service.largefile.LargeSearchScope where() {
        return structure == null ? org.fxt.freexmltoolkit.service.largefile.LargeSearchScope.ANYWHERE : whereValue;
    }

    private void installWhereBox() {
        javafx.scene.control.ToggleGroup group = new javafx.scene.control.ToggleGroup();
        for (var where : org.fxt.freexmltoolkit.service.largefile.LargeSearchScope.values()) {
            javafx.scene.control.RadioMenuItem item = new javafx.scene.control.RadioMenuItem(whereLabel(where));
            item.setToggleGroup(group);
            item.setSelected(where == whereValue);
            item.setOnAction(e -> setWhere(where));
            whereBox.getItems().add(item);
        }
        setWhere(whereValue);
    }

    private static String whereLabel(org.fxt.freexmltoolkit.service.largefile.LargeSearchScope where) {
        return I18n.t("LargeFileView.where-" + where.name().toLowerCase(Locale.ROOT).replace('_', '-'));
    }

    /** Chooses where matches count; the button names the choice unless it is Anywhere. */
    private void setWhere(org.fxt.freexmltoolkit.service.largefile.LargeSearchScope where) {
        whereValue = where;
        boolean anywhere = where == org.fxt.freexmltoolkit.service.largefile.LargeSearchScope.ANYWHERE;
        whereBox.setText(anywhere ? null : whereLabel(where));
        for (MenuItem item : whereBox.getItems()) {
            if (item instanceof javafx.scene.control.RadioMenuItem radio) {
                radio.setSelected(radio.getText().equals(whereLabel(where)));
            }
        }
    }

    private LargeFileIndex.SearchOptions searchOptions(int maxHits, boolean countAll) {
        Node scope = searchScope;
        return new LargeFileIndex.SearchOptions(maxHits, countAll, scope == null ? 0 : scope.start(),
                scope == null ? Long.MAX_VALUE : scope.end(), searchThreads(), where());
    }

    @FXML
    public void onFind() {
        LargeFileIndex searched = index; // NOPMD - the view owns the index and closes it on dispose
        if (searched != null && searched.isPartial()) {
            return;
        }
        Pattern pattern = searched == null ? null : findPattern();
        if (pattern == null) {
            return;
        }
        lastPattern = pattern;
        lastComplete = true;
        findButton.setDisable(true);
        views.getSelectionModel().select(textTab);
        results.getItems().clear();
        showResultsPane();
        LargeFileIndex.SearchOptions options = searchOptions(maxHits, false);
        background("search", I18n.t("LargeFileView.searching"),
                (cancelled, progress) -> searched.search(pattern, options,
                        batch -> Platform.runLater(() -> appendHits(searched, batch)), progress, cancelled),
                result -> finishSearch(searched, result), () -> findButton.setDisable(false));
    }

    private void showResultsPane() {
        if (!split.getItems().contains(results)) {
            results.setVisible(true);
            results.setManaged(true);
            split.getItems().add(results);
            split.setDividerPositions(0.72);
        }
    }

    /** Hits found so far: listed at once, the first one shown. */
    private void appendHits(LargeFileIndex searched, List<LargeFileIndex.Hit> batch) {
        if (searched != index) {
            return;
        }
        boolean first = results.getItems().isEmpty();
        results.getItems().addAll(batch);
        if (first && !batch.isEmpty()) {
            results.getSelectionModel().select(0);
        }
        status.setText(I18n.t("LargeFileView.matches-so-far", String.format(Locale.ROOT, "%,d", results.getItems().size())));
    }

    private void finishSearch(LargeFileIndex searched, LargeFileIndex.SearchResult result) {
        findButton.setDisable(false);
        if (searched != index) {
            return;
        }
        // batches posted before the job ended are already in the list; take the result's list as the truth
        if (results.getItems().size() != result.hits().size()) {
            results.getItems().setAll(result.hits());
        }
        lastComplete = result.complete();
        markHits();
        int shown = results.getItems().size();
        String scope = searchScope == null ? "" : I18n.t("LargeFileView.search-scope-prefix", searchScope.xpath());
        status.setText(scope + (shown == 0 ? I18n.t("LargeFileView.no-matches")
                : !result.complete() ? I18n.t("LargeFileView.matches-capped-more", String.format(Locale.ROOT, "%,d", shown))
                : I18n.t("LargeFileView.matches", String.format(Locale.ROOT, "%,d", shown))));
        if (shown > 0 && results.getSelectionModel().isEmpty()) {
            results.getSelectionModel().select(0);
        }
    }

    private void markHits() {
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        if (current != null) {
            double rows = Math.max(1, current.rowCount());
            rail.setMarks(LargeFileScrollRail.Mark.HIT,
                    results.getItems().stream().mapToDouble(hit -> hit.row() / rows).toArray());
        }
    }

    /**
     * F3 / Shift+F3: the next / previous listed hit; past the end of a list that stopped at its limit - or
     * with no list yet, from the selected row - the search goes on in the file.
     */
    private void nextHit(int delta) {
        if (index != null && index.isPartial()) {
            return;
        }
        int size = results.getItems().size();
        int current = results.getSelectionModel().getSelectedIndex();
        if (size == 0) {
            long[] range = selectedRange();
            searchOn(delta > 0, range[0] < 0 ? (delta > 0 ? -1 : Long.MAX_VALUE) : range[0]);
            return;
        }
        if (delta > 0 && current == size - 1 && !lastComplete) {
            searchOn(true, results.getItems().get(size - 1).row());
            return;
        }
        int next = current < 0 ? 0 : Math.floorMod(current + delta, size);
        results.getSelectionModel().select(next);
        results.scrollTo(next);
    }

    /** Finds the next match after (or before) a row, however far away, and adds it to the list. */
    private void searchOn(boolean forward, long fromRow) {
        LargeFileIndex searched = index; // NOPMD - the view owns the index and closes it on dispose
        Pattern pattern = lastPattern != null && !results.getItems().isEmpty() ? lastPattern : findPattern();
        if (searched == null || pattern == null) {
            return;
        }
        long start = Math.min(fromRow, searched.rowCount());
        background("search", I18n.t("LargeFileView.searching"),
                (cancelled, progress) -> java.util.Optional.ofNullable(searched.nextHit(pattern, where(), start, forward, progress, cancelled)),
                found -> {
                    if (searched != index) {
                        return;
                    }
                    if (found.isEmpty()) {
                        status.setText(I18n.t(forward ? "LargeFileView.no-further-match" : "LargeFileView.no-earlier-match"));
                        return;
                    }
                    showResultsPane();
                    LargeFileIndex.Hit hit = found.get();
                    if (forward || results.getItems().isEmpty()) {
                        results.getItems().add(hit);
                    } else {
                        results.getItems().addFirst(hit);
                    }
                    results.getSelectionModel().select(hit);
                    results.scrollTo(hit);
                    markHits();
                    status.setText(I18n.t("LargeFileView.match-at-line", String.format(Locale.ROOT, "%,d", hit.line())));
                }, () -> { });
    }

    /** Counts every match of the last search (the list keeps its first hits). */
    void countAllMatches() {
        LargeFileIndex searched = index; // NOPMD - the view owns the index and closes it on dispose
        Pattern pattern = lastPattern;
        if (searched == null || pattern == null) {
            return;
        }
        LargeFileIndex.SearchOptions options = searchOptions(0, true);
        background("search", I18n.t("LargeFileView.counting-matches"),
                (cancelled, progress) -> searched.search(pattern, options, null, progress, cancelled),
                result -> status.setText(I18n.t("LargeFileView.matches-total",
                        String.format(Locale.ROOT, "%,d", result.total()))), () -> { });
    }

    /** Limits the search to an element (Structure tab → Find in This Element). */
    void findInElement(Node node) {
        searchScope = node;
        scopeButton.setText(I18n.t("LargeFileView.in-element", node.xpath()));
        scopeButton.setVisible(true);
        scopeButton.setManaged(true);
        views.getSelectionModel().select(textTab);
        findField.requestFocus();
        if (!findField.getText().isEmpty()) {
            onFind();
        } else {
            status.setText(I18n.t("LargeFileView.scope-set", node.xpath()));
        }
    }

    @FXML
    public void onClearScope() {
        searchScope = null;
        scopeButton.setVisible(false);
        scopeButton.setManaged(false);
    }

    /** @return the threads a search uses: the setting, else (0 = automatic) up to 4 */
    static int searchThreads() {
        int configured = 0;
        try {
            var props = org.fxt.freexmltoolkit.di.ServiceRegistry.get(org.fxt.freexmltoolkit.service.PropertiesService.class);
            configured = configuredThreads(props == null ? null : props.get(THREADS_PROPERTY));
        } catch (RuntimeException e) {
            // no settings (tests): automatic
        }
        return configured > 0 ? configured : Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()));
    }

    /** @return the stored thread setting, 0 (automatic) when missing or invalid; at most 32 */
    static int configuredThreads(String value) {
        try {
            return value == null || value.isBlank() ? 0 : Math.clamp(Integer.parseInt(value.strip()), 0, 32);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ---- structure ----------------------------------------------------------------------------

    /** Switches to the Text tab at the element's first line. */
    void showInText(Node node) {
        LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
        if (node == null || current == null) {
            return;
        }
        try {
            long row = current.rowOfOffset(node.start());
            rememberHere();
            boolean walking = walkingHistory;
            walkingHistory = true;
            try {
                views.getSelectionModel().select(textTab);
                showRow(row);
            } finally {
                walkingHistory = walking;
            }
        } catch (IOException e) {
            status.setText(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(e).what()));
        }
    }

    /**
     * Filters the children of the first element with {@code parentPath} (names, no positions) by
     * {@code field} = {@code value} in the Structure tab.
     */
    void filterByValue(String parentPath, String field, String value) {
        LargeXmlStructure current = structure;
        if (current == null) {
            return;
        }
        background("find_path", I18n.t("LargeFileView.finding", parentPath),
                (cancelled, progress) -> current.firstOffsetOf(parentPath, cancelled, progress), offset -> {
                    if (offset >= 0) {
                        views.getSelectionModel().select(structureTab);
                        structurePane.filterChildrenAt(offset + 1, field, value);
                    }
                }, () -> { });
    }

    /** Shows the first element with a path (names from the root, no positions) in the Structure tab. */
    void showPath(String namePath) {
        LargeXmlStructure current = structure;
        if (current == null) {
            return;
        }
        background("find_path", I18n.t("LargeFileView.finding", namePath),
                (cancelled, progress) -> current.firstOffsetOf(namePath, cancelled, progress), offset -> {
                    if (offset >= 0) {
                        revealOffset(offset + 1);
                    }
                }, () -> { });
    }

    private final class StructureHost implements LargeFileStructurePane.Host {
        @Override
        public LargeXmlStructure structure() {
            return structure;
        }

        @Override
        public void findIn(Node node) {
            findInElement(node);
        }

        @Override
        public <T> void background(String action, String label, Job<T> job, Consumer<T> done, Runnable failed) {
            LargeFileView.this.background(action, label, job, done, failed);
        }

        @Override
        public void status(String text) {
            status.setText(text);
        }

        @Override
        public void showInText(Node node) {
            LargeFileView.this.showInText(node);
        }

        @Override
        public void beforeJump() {
            rememberHere();
        }

        @Override
        public void showInGraphic(WindowSpec spec) {
            LargeFileView.this.showInGraphic(spec);
        }

        @Override
        public void openDocument(String name, String text) {
            documentOpener.accept(name, text);
        }

        @Override
        public javafx.stage.Window window() {
            return getScene() != null ? getScene().getWindow() : null;
        }
    }

    private final class StatisticsHost implements LargeFileStatisticsPane.Host {
        @Override
        public LargeXmlStructure structure() {
            return structure;
        }

        @Override
        public <T> void background(String action, String label, Job<T> job, Consumer<T> done, Runnable failed) {
            LargeFileView.this.background(action, label, job, done, failed);
        }

        @Override
        public void showPath(String namePath) {
            LargeFileView.this.showPath(namePath);
        }

        @Override
        public void openDocument(String name, String text) {
            documentOpener.accept(name, text);
        }

        @Override
        public void status(String text) {
            status.setText(text);
        }

        @Override
        public LargeFileIndexCache cache() {
            return indexCache();
        }

        @Override
        public void filterByValue(String parentPath, String field, String value) {
            LargeFileView.this.filterByValue(parentPath, field, value);
        }
    }

    // ---- graphic: a window of the file in the grid ---------------------------------------------

    private final class WindowHost implements LargeFileWindowPane.Host {
        @Override
        public void applyWindow() {
            LargeFileView.this.applyWindow(null);
        }

        @Override
        public void discardWindow() {
            if (shown != null) {
                loadWindow(shown.spec(), false);
            }
        }

        @Override
        public void previousWindow() {
            LargeFileView.this.previousWindow();
        }

        @Override
        public void nextWindow() {
            LargeFileView.this.nextWindow();
        }
    }

    /** Shows a window in the Graphic tab (asks first when the current one has edits that are not written). */
    void showInGraphic(WindowSpec spec) {
        if (!settlePending(I18n.t("LargeFileView.window-has-changes"), true, () -> showInGraphic(spec))) {
            return;
        }
        history.clear();
        loadWindow(spec, false);
        views.getSelectionModel().select(graphicTab);
    }

    /** The root as a window when it fits, else the first page of its children. */
    private void rootWindow() {
        LargeXmlStructure current = structure;
        if (current == null) {
            return;
        }
        background("structure_root", I18n.t("LargeFileView.reading-the-structure"), (cancelled, progress) -> current.root(), root -> {
            boolean fits = root.end() - root.start() <= LargeXmlWindow.MAX_WINDOW_BYTES;
            loadWindow(fits ? new WindowSpec(null, List.of(), root, null, 1)
                    : new WindowSpec(root, List.of(), root, null, PAGE), false);
        }, () -> { });
    }

    /**
     * Reads a window and shows it.
     *
     * @param remember whether the current window goes onto the history (Next)
     */
    private void loadWindow(WindowSpec spec, boolean remember) {
        LargeXmlStructure current = structure;
        if (current == null) {
            return;
        }
        windowRequested = true;
        windowPane.showMessage(I18n.t("LargeFileView.loading-window"));
        WindowSpec previous = shown == null ? null : shown.spec();
        background("window", I18n.t("LargeFileView.loading-window"), (cancelled, progress) -> {
            ShownWindow window = readWindow(current, spec, cancelled, progress);
            XmlDocument document = new XmlParser().parse(window.window().text());
            return Map.entry(window, document);
        }, loaded -> {
            if (remember && previous != null) {
                history.push(previous);
            }
            ShownWindow window = loaded.getKey();
            shown = window;
            XmlEditorContext context = new XmlEditorContext(loaded.getValue());
            windowPane.show(window.window(), context, label(window),
                    !history.isEmpty() || window.window().firstIndex() > 0, window.next() != null);
        }, () -> {
            windowRequested = shown != null;
            windowPane.showMessage(status.getText());
        });
    }

    /** Reads the children of a spec that fit into a window. */
    static ShownWindow readWindow(LargeXmlStructure structure, WindowSpec spec, BooleanSupplier cancelled,
                                          LongConsumer progress) throws IOException {
        if (spec.parent() == null) {
            // read the root again: after Apply to File its end moved with the edit, so the spec's
            // node (from before the write) would cut the document
            return new ShownWindow(spec, LargeXmlWindow.ofRoot(structure, structure.root()), List.of(), null);
        }
        LargeXmlStructure.Page page = structure.children(spec.parent(), spec.start(), spec.maxCount(), cancelled, progress);
        List<Node> fit = LargeXmlWindow.fitting(page.children(), LargeXmlWindow.MAX_WINDOW_BYTES);
        if (fit.isEmpty()) {
            throw new IOException(I18n.t("LargeFileView.has-no-child-elements", spec.parent().xpath()));
        }
        if (fit.getLast().end() - fit.getFirst().start() > LargeXmlWindow.MAX_WINDOW_BYTES) {
            Node large = fit.getFirst();
            if (large.hasChildren()) {
                // too large to show as a whole: a page of its own children instead (telemetry: a
                // 1.8 GB file refused "window" three times, its records were each larger than a window)
                List<Node> ancestors = new ArrayList<>(spec.ancestors());
                ancestors.add(spec.parent());
                return readWindow(structure, new WindowSpec(large, List.copyOf(ancestors), large, null, PAGE),
                        cancelled, progress);
            }
            throw new IOException(I18n.t("LargeFileView.child-too-large", fit.getFirst().xpath(),
                    LargeFileGuard.formatSize(LargeXmlWindow.MAX_WINDOW_BYTES)));
        }
        LargeXmlWindow window = LargeXmlWindow.ofChildren(structure, spec.parent(), spec.ancestors(), fit);
        Cursor next;
        if (fit.size() < page.children().size()) {
            Map<String, Long> counters = new HashMap<>(spec.start() == null ? Map.of() : spec.start().positions());
            fit.forEach(child -> counters.merge(child.name(), 1L, Long::sum));
            next = new Cursor(page.children().get(fit.size()).start(), counters);
        } else {
            next = spec.maxCount() == 1 ? null : page.nextCursor();
        }
        return new ShownWindow(spec, window, List.copyOf(fit), next);
    }

    private static String label(ShownWindow window) {
        if (window.spec().parent() == null) {
            return I18n.t("LargeFileView.window-root", window.spec().subject().xpath());
        }
        if (window.children().size() == 1 && window.spec().maxCount() == 1) {
            return window.children().getFirst().xpath();
        }
        return I18n.t("LargeFileView.window-children", window.spec().parent().xpath(),
                String.format(Locale.ROOT, "%,d", window.window().firstIndex() + 1),
                String.format(Locale.ROOT, "%,d", window.window().firstIndex() + window.window().count()));
    }

    private void nextWindow() {
        ShownWindow current = shown;
        if (current == null || current.next() == null) {
            return;
        }
        if (!settlePending(I18n.t("LargeFileView.window-has-changes"), true, this::nextWindow)) {
            return;
        }
        WindowSpec spec = current.spec();
        loadWindow(new WindowSpec(spec.parent(), spec.ancestors(), spec.subject(), current.next(), spec.maxCount()), true);
    }

    private void previousWindow() {
        ShownWindow current = shown;
        if (current == null) {
            return;
        }
        if (!settlePending(I18n.t("LargeFileView.window-has-changes"), true, this::previousWindow)) {
            return;
        }
        if (!history.isEmpty()) {
            loadWindow(history.pop(), false);
            return;
        }
        WindowSpec spec = current.spec();
        long first = current.window().firstIndex();
        LargeXmlStructure currentStructure = structure;
        if (first <= 0 || spec.parent() == null || currentStructure == null) {
            return;
        }
        background("count_children", I18n.t("LargeFileView.counting-children", spec.parent().name()),
                (cancelled, progress) -> {
                    LargeXmlStructure.PageIndex pages = currentStructure.pageIndex(spec.parent(), PAGE, cancelled, progress);
                    return java.util.Optional.ofNullable(currentStructure.seekPage(spec.parent(), pages,
                            Math.max(0, first - Math.max(1, Math.min(PAGE, spec.maxCount()))), cancelled, progress));
                }, found -> {
                    Cursor cursor = found.orElse(null);
                    loadWindow(new WindowSpec(spec.parent(), spec.ancestors(), spec.subject(),
                            cursor == null || cursor.index() == 0 ? null : cursor, spec.maxCount()), false);
                }, () -> { });
    }

    /**
     * Settles edits that are not written yet before something replaces the window.
     *
     * @param afterApply what to do once they are written (APPLY); the caller does not go on itself then
     * @return whether the caller may go on now (no edits, or discarded)
     */
    private boolean settlePending(String question, boolean offerApply, Runnable afterApply) {
        if (!windowPane.isDirty()) {
            return true;
        }
        PendingChoice choice = askPending(question, offerApply);
        if (choice == PendingChoice.APPLY) {
            applyWindow(afterApply);
            return false;
        }
        if (choice == PendingChoice.DISCARD) {
            windowPane.clear(I18n.t("LargeFileView.loading-window"));
            shown = null;
            return true;
        }
        return false;
    }

    private PendingChoice askPending(String question, boolean offerApply) {
        if (pendingAnswer != null) {
            return pendingAnswer.apply(question);
        }
        ButtonType apply = new ButtonType(I18n.t("LargeFileWindowPane.applyButton.text"), ButtonBar.ButtonData.YES);
        ButtonType discard = new ButtonType(I18n.t("LargeFileView.discard-changes"), ButtonBar.ButtonData.NO);
        Alert alert = DialogHelper.createStyledAlert(Alert.AlertType.CONFIRMATION, I18n.t("LargeFileView.unapplied-title"),
                question, I18n.t("LargeFileView.unapplied-content"));
        alert.getButtonTypes().setAll(offerApply ? List.of(apply, discard, ButtonType.CANCEL) : List.of(discard, ButtonType.CANCEL));
        ButtonType answer = alert.showAndWait().orElse(ButtonType.CANCEL);
        return answer == apply ? PendingChoice.APPLY : answer == discard ? PendingChoice.DISCARD : PendingChoice.CANCEL;
    }

    /**
     * Writes the edited window into the file (one streaming pass, see {@link LargeFilePatcher}), indexes
     * the file again and shows the same window.
     *
     * @param after runs once the file is written and the window shown again (may be {@code null})
     */
    void applyWindow(Runnable after) {
        ShownWindow current = shown;
        LargeXmlWindow window = windowPane.window();
        String edited = windowPane.editedText();
        if (current == null || window == null || edited == null || applying) {
            return;
        }
        LargeFilePatcher.Patch patch;
        try {
            patch = window.patchFor(edited);
        } catch (IOException e) {
            status.setText(I18n.t("LargeFileView.cannot-apply", ErrorExplanations.explain(e).what()));
            DialogHelper.showWarning(I18n.t("LargeFileView.apply-title"), I18n.t("LargeFileView.cannot-apply-header"),
                    e.getMessage());
            return;
        }
        boolean keepBackup = keepBackup();
        LargeFilePatcher.Patch inPlace = null;
        boolean keepsNames = false;
        try {
            inPlace = keepBackup ? null : window.inPlacePatchFor(edited);
            keepsNames = window.keepsTopLevelNames(edited);
        } catch (IOException e) {
            logger.debug("No in-place write for {}", path, e);
        }
        LargeFilePatcher.Patch toWrite = inPlace != null ? inPlace : patch;
        LargeXmlCheckpoints oldCheckpoints = structure == null ? null : structure.checkpoints();
        LargeXmlCheckpoints movedCheckpoints = oldCheckpoints == null || !keepsNames ? null
                : oldCheckpoints.patched(toWrite.start(), toWrite.end(),
                        toWrite.bytes().length - (toWrite.end() - toWrite.start()));
        applying = true;
        windowPane.setBusy(true);
        changedBar.setVisible(false);
        changedBar.setManaged(false);
        onCancel();
        LargeFileIndex old = releaseIndex(); // NOPMD - closed by the write job below
        long t0 = System.nanoTime();
        boolean writeInPlace = inPlace != null;
        background("apply", I18n.t("LargeFileView.writing", path.getFileName()), window.fileSize(), (cancelled, progress) -> {
            LargeFilePatcher.Result result;
            try {
                result = writeInPlace
                        ? LargeFilePatcher.applyInPlace(path, window.fileSize(), window.fileModified(), toWrite,
                                LargeFileJournal.inUserCache())
                        : LargeFilePatcher.apply(path, window.fileSize(), window.fileModified(), List.of(toWrite),
                                keepBackup, progress, cancelled);
            } catch (IOException | RuntimeException e) {
                closeQuietly(old);
                throw e;
            }
            // follow the change in the index instead of reading the whole file again
            LargeFileIndex next = null;
            try { // NOPMD - old is closed on every path, next is handed on
                next = old.patched(toWrite.start(), toWrite.end(), toWrite.bytes().length, () -> closed.get());
            } catch (IOException e) {
                logger.debug("Index of {} not followed; indexing again", path, e);
            } finally {
                closeQuietly(old);
            }
            LargeFileIndexCache cache = indexCache();
            if (next == null) {
                next = LargeFileIndex.open(path, cache, progress, () -> closed.get());
            } else {
                next.storeIn(cache, movedCheckpoints);
            }
            LargeFileIndex followed = next;
            BookmarkService.getInstance().shiftOffsets(bookmarkKey(), toWrite.start(), toWrite.end(),
                    toWrite.bytes().length, offset -> {
                        try {
                            LargeFileIndex.Row r = followed.row(followed.rowOfOffset(offset));
                            return new long[] {r.offset(), r.line()};
                        } catch (IOException e) {
                            return null;
                        }
                    });
            // off the FX thread: the worker that applied the edit
            DiskStamp stamp = DiskStamp.of(path);
            return Map.entry(result, Map.entry(stamp, next));
        }, done -> {
            applying = false;
            windowPane.setBusy(false);
            carriedCheckpoints = movedCheckpoints;
            installIndex(done.getValue().getValue(), done.getValue().getKey());
            long ms = (System.nanoTime() - t0) / 1_000_000;
            String written = I18n.t("LargeFileView.written", path.getFileName(),
                    LargeFileGuard.formatSize(done.getKey().size()), String.format(Locale.ROOT, "%,d", ms));
            Path backup = done.getKey().backup();
            String how = writeInPlace ? written + " " + I18n.t("LargeFileView.written-in-place") : written;
            status.setText(backup == null ? how
                    : how + " " + I18n.t("LargeFileView.backup-kept", backup.getFileName()));
            WindowSpec spec = current.spec();
            loadWindow(spec, false);
            if (after != null) {
                after.run();
            }
        }, () -> {
            applying = false;
            windowPane.setBusy(false);
            String reason = status.getText();
            index(() -> status.setText(reason));
        });
    }

    /** Test hook: answers the question after an interrupted write ({@code true} = restore). */
    static java.util.function.Predicate<Path> restoreAnswer;

    /** Asks whether to restore the part of the file an interrupted write was changing. */
    private boolean askRestore(LargeFileJournal.Pending interrupted) {
        if (restoreAnswer != null) {
            return restoreAnswer.test(path);
        }
        ButtonType restore = new ButtonType(I18n.t("LargeFileView.restore"), ButtonBar.ButtonData.YES);
        ButtonType keep = new ButtonType(I18n.t("LargeFileView.keep-as-is"), ButtonBar.ButtonData.NO);
        Alert alert = DialogHelper.createStyledAlert(Alert.AlertType.WARNING, I18n.t("LargeFileView.interrupted-title"),
                I18n.t("LargeFileView.interrupted-header", path.getFileName()),
                I18n.t("LargeFileView.interrupted-content", LargeFileGuard.formatSize(interrupted.length()),
                        String.format(Locale.ROOT, "%,d", interrupted.offset())));
        alert.getButtonTypes().setAll(restore, keep);
        return alert.showAndWait().orElse(keep) == restore;
    }

    /** @return the index cache with the size limit from Settings ({@code null} when off) */
    static LargeFileIndexCache indexCache() {
        String limit = null;
        try {
            var props = org.fxt.freexmltoolkit.di.ServiceRegistry.get(org.fxt.freexmltoolkit.service.PropertiesService.class);
            limit = props == null ? null : props.get(LargeFileIndexCache.MAX_MB_PROPERTY);
        } catch (RuntimeException e) {
            // no settings (tests, CLI): the default limit
        }
        long maxMb = LargeFileIndexCache.maxMb(limit);
        return maxMb <= 0 ? null : LargeFileIndexCache.inUserCache(maxMb);
    }

    /** @return whether Settings ask to keep the previous version as {@code .bak} when writing */
    private static boolean keepBackup() {
        try {
            var props = org.fxt.freexmltoolkit.di.ServiceRegistry.get(org.fxt.freexmltoolkit.service.PropertiesService.class);
            return props != null && Boolean.parseBoolean(props.get(LargeFilePatcher.BACKUP_PROPERTY));
        } catch (RuntimeException e) {
            return false; // no settings (tests, CLI)
        }
    }

    /**
     * Asks before the tab closes when the window has edits that are not written yet.
     *
     * @return whether the tab may close now
     */
    public boolean confirmClose() {
        if (!windowPane.isDirty()) {
            return true;
        }
        PendingChoice choice = askPending(I18n.t("LargeFileView.close-has-changes"), true);
        if (choice == PendingChoice.APPLY) {
            applyWindow(closer);
            return false;
        }
        return choice == PendingChoice.DISCARD;
    }

    /** @return whether the Graphic tab holds edits that are not written into the file yet */
    public boolean hasPendingChanges() {
        return windowPane.isDirty();
    }

    /**
     * Asks whether edits that are not written yet may be dropped (application exit, where writing
     * cannot wait).
     *
     * @return whether they may be dropped
     */
    public boolean confirmDiscard() {
        return !windowPane.isDirty()
                || askPending(I18n.t("LargeFileView.exit-has-changes"), false) == PendingChoice.DISCARD;
    }

    // ---- validation ---------------------------------------------------------------------------

    private void setUpProblems() {
        org.fxt.freexmltoolkit.controls.shell.FxmlColumns.text(severityColumn, LargeFileValidation.Problem::severity);
        org.fxt.freexmltoolkit.controls.shell.FxmlColumns.text(problemLineColumn,
                p -> p.line() > 0 ? String.format(Locale.ROOT, "%,d", p.line()) : "");
        org.fxt.freexmltoolkit.controls.shell.FxmlColumns.text(problemColumnColumn,
                p -> p.column() > 0 ? Integer.toString(p.column()) : "");
        org.fxt.freexmltoolkit.controls.shell.FxmlColumns.text(messageColumn, LargeFileValidation.Problem::message);
        problems.setRowFactory(t -> {
            javafx.scene.control.TableRow<LargeFileValidation.Problem> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty() && row.getItem().line() > 0) {
                    try {
                        views.getSelectionModel().select(textTab);
                        showLine(row.getItem().line());
                    } catch (IOException ex) {
                        status.setText(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(ex).what()));
                    }
                }
            });
            return row;
        });
        validateButton.setOnShowing(e -> {
            if (declaredShown) {
                return;
            }
            declaredShown = true;
            validateDeclared.setDisable(true);
            validateDeclared.setText(I18n.t("LargeFileView.validate-declared-looking"));
            findDeclaredSchema(declared -> {
                declaredShown = declared != null; // none found (offline?): look again the next time
                validateDeclared.setDisable(declared == null);
                validateDeclared.setText(declared == null ? I18n.t("LargeFileView.validate-declared-none")
                        : I18n.t("LargeFileView.validate-against", declared.getName()));
            });
        });
    }

    /** Looks for the declared schema on a worker thread (it may be downloaded); {@code found} gets it or {@code null}. */
    private void findDeclaredSchema(Consumer<java.io.File> found) {
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            java.io.File declared = null;
            try {
                declared = declaredSchemaFinder.apply(path);
            } catch (RuntimeException e) {
                logger.warn("Could not look for the declared schema: {}", e.getMessage(), e);
            }
            java.io.File schema = declared;
            Platform.runLater(() -> {
                if (!closed.get()) {
                    found.accept(schema);
                }
            });
        });
    }

    @FXML
    public void onValidateDeclared() {
        validateButton.setDisable(true);
        status.setText(I18n.t("LargeFileView.validate-declared-looking"));
        findDeclaredSchema(schema -> {
            validateButton.setDisable(index == null);
            status.setText("");
            validate(schema, true);
        });
    }

    @FXML
    public void onValidateSchema() {
        java.io.File schema;
        if (schemaChoice != null) {
            schema = schemaChoice.get();
        } else {
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.setTitle(I18n.t("LargeFileView.validate-against-a-schema"));
            chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter(I18n.t("LargeFileView.xml-schema"), "*.xsd"));
            schema = org.fxt.freexmltoolkit.util.FileChooserHelper.showOpenDialog(chooser,
                    getScene() != null ? getScene().getWindow() : null);
        }
        if (schema != null) {
            validate(schema, true);
        }
    }

    @FXML
    public void onValidateWellFormed() {
        validate(null, false);
    }

    /** Validates the file in the background (streaming) and lists the problems. */
    void validate(java.io.File schema, boolean schemaWanted) {
        if (index == null) {
            return;
        }
        if (schemaWanted && schema == null) {
            status.setText(I18n.t("LargeFileView.the-document-declares-no-schema"));
            return;
        }
        validateButton.setDisable(true);
        long t0 = System.nanoTime();
        background(schema == null ? "well_formed" : "validate", schema == null ? I18n.t("LargeFileView.checking-well-formedness")
                        : I18n.t("LargeFileView.validating-against", schema.getName()),
                (cancelled, progress) -> LargeFileValidation.validate(path, schema, MAX_PROBLEMS, progress, cancelled),
                result -> showProblems(result, schema, (System.nanoTime() - t0) / 1_000_000),
                () -> validateButton.setDisable(index == null));
    }

    private void showProblems(LargeFileValidation.Result result, java.io.File schema, long ms) {
        validateButton.setDisable(false);
        problemsTab.setDisable(false);
        problems.getItems().setAll(result.problems());
        LargeFileIndex checked = index; // NOPMD - the view owns the index and closes it on dispose
        if (checked != null) {
            double lines = Math.max(1, checked.lineCount());
            rail.setMarks(LargeFileScrollRail.Mark.PROBLEM,
                    result.problems().stream().mapToDouble(problem -> (problem.line() - 1) / lines).toArray());
        }
        String against = schema == null ? I18n.t("LargeFileView.well-formedness") : schema.getName();
        String text;
        if (result.schemaError() != null) {
            text = I18n.t("LargeFileView.schema-unusable", against, result.schemaError());
        } else if (result.valid()) {
            text = schema == null ? I18n.t("LargeFileView.well-formed") : I18n.t("LargeFileView.valid-against", schema.getName());
        } else {
            text = against + ": " + (result.truncated()
                    ? I18n.t("LargeFileView.problems-capped", String.format(Locale.ROOT, "%,d", result.problems().size()), MAX_PROBLEMS)
                    : I18n.t("LargeFileView.problem-count", String.format(Locale.ROOT, "%,d", result.problems().size())))
                    + (result.fatal() ? I18n.t("LargeFileView.not-well-formed-suffix") : "") + ".";
        }
        problemsLabel.setText(text + " (" + String.format(Locale.ROOT, "%,d", ms) + " ms)");
        status.setText(text);
        views.getSelectionModel().select(problemsTab);
    }

    /** Releases the file and stops running jobs. */
    public void close() {
        if (closed.compareAndSet(false, true)) {
            LargeFileIndex current = index; // NOPMD - closed below
            jobs.closed(current == null ? path.toFile().length() : current.size(),
                    current == null ? -1 : current.rowCount());
        }
        onCancel();
        structureIndexStop.set(true);
        changeCheck.stop();
        BookmarkService.getInstance().removeListener(bookmarkListener);
        closeQuietly(index);
    }

    // ---- cells --------------------------------------------------------------------------------

    /**
     * The list positions 0..n-1 of a window of rows (row = {@link #base()} + position), a list that stores
     * nothing (n is up to {@link #rowWindow}).
     */
    static final class RowNumbers extends ObservableListBase<Integer> {
        private int size;
        private long base;

        /** @return the file row at list position 0 */
        long base() {
            return base;
        }

        void setWindow(long newBase, int newSize) {
            if (newBase == base && newSize == size) {
                return;
            }
            int old = size;
            beginChange();
            if (newBase == base && newSize > old) {
                // the same rows and more after them (the index grows while it is built): the selection stays
                size = newSize;
                nextAdd(old, newSize);
                endChange();
                return;
            }
            base = newBase;
            size = newSize;
            if (old > 0) {
                nextRemove(0, java.util.Collections.nCopies(old, 0));
            }
            if (newSize > 0) {
                nextAdd(0, newSize);
            }
            endChange();
        }

        @Override
        public Integer get(int i) {
            if (i < 0 || i >= size) {
                throw new IndexOutOfBoundsException(i);
            }
            return i;
        }

        @Override
        public int size() {
            return size;
        }
    }

    /** One display row: line number (a mark for a continuation) and the coloured text. */
    final class RowCell extends ListCell<Integer> {
        private final Label number = new Label();
        private final TextFlow text = new TextFlow();
        private final HBox box = new HBox(number, text);

        RowCell() {
            getStyleClass().add("fxt-large-file-row");
            number.getStyleClass().add("fxt-large-file-line-number");
            number.setMinWidth(80);
            number.setPadding(new Insets(0, 10, 0, 4));
            setText(null);
        }

        @Override
        protected void updateItem(Integer row, boolean empty) {
            super.updateItem(row, empty);
            text.getChildren().clear();
            LargeFileIndex current = index; // NOPMD - the view owns the index and closes it on dispose
            if (empty || row == null || current == null) {
                getStyleClass().remove("fxt-large-file-bookmarked");
                setGraphic(null);
                return;
            }
            try {
                LargeFileIndex.Row r = current.row(rowNumbers.base() + row);
                number.setText(r.continuation() ? "↪" : String.format(Locale.ROOT, "%,d", r.line()));
                boolean marked = !r.continuation() && bookmarkOffsets.contains(r.offset());
                if (marked != getStyleClass().contains("fxt-large-file-bookmarked")) {
                    if (marked) {
                        getStyleClass().add("fxt-large-file-bookmarked");
                    } else {
                        getStyleClass().remove("fxt-large-file-bookmarked");
                    }
                }
                text.getChildren().setAll(highlight(r.text()));
            } catch (IOException e) {
                number.setText("");
                text.getChildren().setAll(new Text(I18n.t("LargeFileView.cannot-read-row", ErrorExplanations.explain(e).what())));
            }
            setGraphic(box);
        }
    }

    /** Light XML colouring of one row (a row may start inside a tag or comment; it is a hint). */
    static List<Text> highlight(String row) {
        List<Text> parts = new ArrayList<>();
        Matcher matcher = TOKENS.matcher(row);
        int at = 0;
        while (matcher.find()) {
            if (matcher.start() > at) {
                parts.add(text(row.substring(at, matcher.start()), "fxt-lf-text"));
            }
            String style = matcher.group(1) != null ? "fxt-lf-comment"
                    : matcher.group(2) != null ? "fxt-lf-tag"
                    : matcher.group(3) != null ? "fxt-lf-attr" : "fxt-lf-value";
            parts.add(text(matcher.group(), style));
            at = matcher.end();
        }
        if (at < row.length()) {
            parts.add(text(row.substring(at), "fxt-lf-text"));
        }
        return parts;
    }

    private static Text text(String value, String style) {
        Text text = new Text(value);
        text.getStyleClass().addAll("fxt-lf", style);
        return text;
    }

    /** A search hit: line number and the row text around the match. */
    private static final class HitCell extends ListCell<LargeFileIndex.Hit> {
        @Override
        protected void updateItem(LargeFileIndex.Hit hit, boolean empty) {
            super.updateItem(hit, empty);
            if (empty || hit == null) {
                setText(null);
                return;
            }
            String text = hit.text().strip();
            setText(String.format(Locale.ROOT, "%,d: ", hit.line()) + (text.length() > 200 ? text.substring(0, 200) + "…" : text));
        }
    }

    // ---- test access --------------------------------------------------------------------------

    LargeXmlStructure structureForTesting() {
        return structure;
    }

    LargeFileIndex partialIndexForTesting() {
        return index != null && index.isPartial() ? index : null;
    }

    LargeFileIndex indexForTesting() {
        return index != null && index.isPartial() ? null : index;
    }

    long[] selectionForTesting() {
        return selectedRange();
    }

    List<LargeFileIndex.Hit> hitsForTesting() {
        return List.copyOf(results.getItems());
    }

    void copySelectionForTesting() {
        copySelection();
    }

    void nextHitForTesting(int delta) {
        nextHit(delta);
    }

    String statusForTesting() {
        return status.getText();
    }

    String infoForTesting() {
        return info.getText();
    }

    List<LargeFileValidation.Problem> problemsForTesting() {
        return List.copyOf(problems.getItems());
    }

    String problemsLabelForTesting() {
        return problemsLabel.getText();
    }

    boolean textSelectedForTesting() {
        return textTab.isSelected();
    }

    boolean structureSelectedForTesting() {
        return structureTab.isSelected();
    }

    void selectStructureForTesting() {
        views.getSelectionModel().select(structureTab);
    }

    void selectGraphicForTesting() {
        views.getSelectionModel().select(graphicTab);
    }

    void selectStatisticsForTesting() {
        views.getSelectionModel().select(statisticsTab);
    }

    javafx.scene.control.TreeView<Object> treeForTesting() {
        return structurePane.treeForTesting();
    }

    List<Node> recordsForTesting() {
        return List.copyOf(structurePane.recordsTable().getItems());
    }

    List<String> recordColumnsForTesting() {
        return structurePane.recordsTable().getColumns().stream().map(javafx.scene.control.TableColumn::getText).toList();
    }

    String recordsLabelForTesting() {
        return structurePane.recordsLabelText();
    }

    LargeFileStructurePane structurePaneForTesting() {
        return structurePane;
    }

    LargeFileWindowPane windowPaneForTesting() {
        return windowPane;
    }

    LargeFileStatisticsPane statisticsPaneForTesting() {
        return statisticsPane;
    }

    boolean changedBarShownForTesting() {
        return changedBar.isVisible();
    }

    boolean isBusyForTesting() {
        return !running.isEmpty() || applying;
    }

    void checkForChangesForTesting() {
        DiskStamp known = stamp;
        // file access on the FX thread on purpose: tests only
        if (known != null && !DiskStamp.of(path).equals(known)) {
            showChanged(DiskStamp.of(path));
        }
    }

    void setWhereForTesting(org.fxt.freexmltoolkit.service.largefile.LargeSearchScope where) {
        setWhere(where);
    }

    void setFindForTesting(String text, boolean regex) {
        findField.setText(text);
        regexCheck.setSelected(regex);
    }

    void setLineForTesting(String text) {
        lineField.setText(text);
    }

    String flowStateForTesting() {
        return "flow " + flow.getWidth() + "x" + flow.getHeight() + " cells=" + rowNumbers.size()
                + " slot " + rowsSlot.getWidth() + "x" + rowsSlot.getHeight() + " view " + getWidth() + "x" + getHeight()
                + " scene=" + (getScene() != null);
    }

    LargeFileScrollRail railForTesting() {
        return rail;
    }

    long currentRowForTesting() {
        return currentRow();
    }

    long windowBaseForTesting() {
        return rowNumbers.base();
    }

    long firstVisibleFileRowForTesting() {
        return firstVisibleRow();
    }

    int firstVisibleRowForTesting() {
        return flow.lookupAll(".fxt-large-file-row").stream()
                .filter(n -> n instanceof RowCell c && !c.isEmpty() && c.isVisible() && c.getIndex() >= 0)
                .mapToInt(n -> ((RowCell) n).getIndex()).min().orElse(-1);
    }
}
