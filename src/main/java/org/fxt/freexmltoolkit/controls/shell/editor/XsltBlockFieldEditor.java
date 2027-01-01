package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import org.fxmisc.richtext.CodeArea;
import org.fxt.freexmltoolkit.FxtGui;
import org.fxt.freexmltoolkit.controls.shared.XPathSyntaxHighlighter;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.XPathIntelliSenseEngine;
import org.fxt.freexmltoolkit.debugger.ExpressionCheck;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockField.Type;

/**
 * Edits one value of a row of the block view in place. Enter writes it, Escape leaves it as it was, Tab writes it and goes
 * to the next value of the row, Shift+Enter starts a new line. A mistake in an expression is shown while typing but does
 * not keep it from being written; a value the stylesheet cannot hold does.
 */
final class XsltBlockFieldEditor extends VBox {

    /** How the user ended an edit. */
    enum End { ENTER, NEXT, PREVIOUS, FOCUS_LOST, ESCAPE }

    /** Takes a finished value. */
    interface Target {
        /** @return why the value cannot be written: the field stays open and shows it; empty when it is done */
        Optional<String> finish(String value, End end);
    }

    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
    private static final double CHAR_WIDTH = 7.3;
    private static final double LINE_HEIGHT = 17;
    private static final double MIN_WIDTH = 260;
    private static final double BUTTON_WIDTH = 28;
    private static final int MAX_LINES = 12;

    @FXML private StackPane input;
    @FXML private Label problem;
    @FXML private Button buildButton;

    private final CodeArea area = new CodeArea();
    private final Type type;
    private final Function<String, Optional<String>> blocked;
    private final Target target;
    private final PauseTransition checkDelay = new PauseTransition(Duration.millis(250));
    private final ChangeListener<Node> focusMoved = (obs, before, now) -> focusMoved(now);
    private XPathIntelliSenseEngine xpath;
    private XsltCodeCompletion code;
    private double room = MIN_WIDTH;
    private boolean closed;
    private Consumer<String> builder;
    private long check;

    /**
     * @param blocked why a value cannot be written
     * @param inputXml the document whose names are offered in expressions
     * @param around  the start tags around the source of a code block
     */
    XsltBlockFieldEditor(Type type, String value, Function<String, Optional<String>> blocked, Supplier<String> inputXml,
                         String around, String accessibleText, Target target) {
        this.type = type;
        this.blocked = blocked;
        this.target = target;
        FxmlViews.load(this, "/pages/views/XsltBlockFieldEditor.fxml");
        setManaged(false);
        area.setId("xslt-block-editor");
        area.getStyleClass().addAll("fxt-xpath-field", "fxt-query-input", "fxt-block-editor-input");
        area.setWrapText(true);
        area.setAccessibleText(accessibleText);
        input.getChildren().add(area);
        area.replaceText(value);
        area.getUndoManager().forgetHistory();
        if (type == Type.EXPRESSION || type == Type.PATTERN) {
            xpath = new XPathIntelliSenseEngine(area, false);
            xpath.setXmlContentSupplier(inputXml);
        } else if (type == Type.CODE) {
            code = new XsltCodeCompletion(area, around);
        }
        area.addEventFilter(KeyEvent.KEY_PRESSED, this::onKey); // behind the completion, which uses the keys first
        area.textProperty().addListener((obs, before, now) -> {
            highlight();
            fit();
            checkDelay.playFromStart();
        });
        checkDelay.setOnFinished(e -> check());
        highlight();
    }

    /** Offers the expression builder. @param builder told what was typed so far */
    void setBuilder(Consumer<String> builder) {
        this.builder = builder;
        buildButton.setVisible(true);
        buildButton.setManaged(true);
    }

    @FXML
    public void onBuild() {
        if (builder != null && !closed) {
            builder.accept(area.getText());
        }
    }

    /** Opens over a row. @param width the room to the right edge */
    void open(double x, double y, double width) {
        setLayoutX(x);
        setLayoutY(y);
        room = width;
        fit();
        getScene().focusOwnerProperty().addListener(focusMoved);
        area.requestFocus();
        area.selectAll();
        area.requestFollowCaret();
        checkDelay.playFromStart();
    }

    void close() {
        if (closed) {
            return;
        }
        closed = true;
        checkDelay.stop();
        if (getScene() != null) {
            getScene().focusOwnerProperty().removeListener(focusMoved);
        }
        if (xpath != null) {
            xpath.dispose();
        }
        if (code != null) {
            code.hide();
        }
    }

    private void onKey(KeyEvent event) {
        if (!event.isConsumed() && event.isShortcutDown() && !event.isAltDown() && !event.isShiftDown()
                && event.getCode() == KeyCode.ENTER && builder != null) {
            event.consume();
            onBuild();
            return;
        }
        if (event.isConsumed() || event.isShortcutDown() || event.isAltDown()) {
            return;
        }
        switch (event.getCode()) {
            case ENTER -> {
                if (event.isShiftDown() && type != Type.NAME) {
                    area.replaceSelection("\n");
                } else {
                    finish(End.ENTER);
                }
            }
            case TAB -> finish(event.isShiftDown() ? End.PREVIOUS : End.NEXT);
            case ESCAPE -> finish(End.ESCAPE);
            default -> {
                return;
            }
        }
        event.consume();
    }

    private void focusMoved(Node now) {
        if (now == null || closed) {
            return; // another window: the edit goes on when the user comes back
        }
        for (Node node = now; node != null; node = node.getParent()) {
            if (node == this) {
                return;
            }
        }
        Platform.runLater(() -> finish(End.FOCUS_LOST)); // not while the focus is moving
    }

    private void finish(End end) {
        if (!closed) {
            target.finish(area.getText(), end).ifPresent(reason -> showProblem(reason, true));
        }
    }

    /** The user goes on elsewhere, which moves the focus only later or not at all. */
    void finishElsewhere() {
        finish(End.FOCUS_LOST);
    }

    private void check() {
        String value = area.getText();
        Optional<String> reason = blocked.apply(value);
        if (reason.isPresent() || type != Type.EXPRESSION) {
            showProblem(reason.orElse(null), reason.isPresent());
            return;
        }
        long request = ++check;
        FxtGui.executorService.submit(() -> {
            String mistake = ExpressionCheck.checkXPath(value);
            Platform.runLater(() -> {
                if (request == check && !closed) {
                    showProblem(mistake, false);
                }
            });
        });
    }

    private void showProblem(String text, boolean blocks) {
        problem.setText(text);
        problem.setVisible(text != null);
        problem.setManaged(text != null);
        problem.pseudoClassStateChanged(INVALID, blocks);
        area.pseudoClassStateChanged(INVALID, text != null);
        fit();
    }

    private void highlight() {
        if ((type == Type.EXPRESSION || type == Type.PATTERN) && area.getLength() > 0) {
            area.setStyleSpans(0, XPathSyntaxHighlighter.computeHighlighting(area.getText()));
        }
    }

    /** As wide and high as the text needs, within the room. */
    private void fit() {
        String text = area.getText();
        int longest = text.lines().mapToInt(String::length).max().orElse(0);
        double button = buildButton.isManaged() ? BUTTON_WIDTH : 0;
        double width = Math.min(room, Math.max(MIN_WIDTH, longest * CHAR_WIDTH + 36 + button));
        double perLine = Math.max(1, Math.floor((width - 20 - button) / CHAR_WIDTH));
        long lines = 0;
        for (String line : text.split("\n", -1)) {
            lines += Math.max(1, (long) Math.ceil(line.length() / perLine));
        }
        double height = Math.min(MAX_LINES, lines) * LINE_HEIGHT + 11;
        area.setMinHeight(height);
        area.setPrefHeight(height);
        applyCss();
        resize(width, height + snappedTopInset() + snappedBottomInset()
                + (problem.isManaged() ? problem.prefHeight(width - 16) : 0));
        Bounds parent = getParent() == null ? null : getParent().getLayoutBounds();
        if (parent != null && getLayoutY() + getHeight() > parent.getHeight()) {
            setLayoutY(Math.max(0, parent.getHeight() - getHeight()));
        }
    }

    /** Test seam: the input. */
    CodeArea area() {
        return area;
    }

    /** Test seam: what is said about the value, or {@code null}. */
    String problem() {
        return problem.isVisible() ? problem.getText() : null;
    }
}
