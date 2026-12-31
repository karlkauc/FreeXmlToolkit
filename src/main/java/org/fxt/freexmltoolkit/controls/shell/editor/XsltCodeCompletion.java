package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.List;
import java.util.Locale;

import javafx.application.Platform;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

import org.fxmisc.richtext.CodeArea;
import org.fxt.freexmltoolkit.controls.v2.editor.core.EditorMode;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.context.ContextAnalyzer;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.context.XmlContext;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.model.CompletionItem;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.XsltCompletionProvider;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.ui.IntelliSensePopup;

/**
 * Offers XSLT elements, attributes and values while the source of a code block is typed: after {@code <} and a blank in a
 * tag, and with Ctrl+Space. The field holds only a piece of the stylesheet, so the start tags around it are put before it.
 */
final class XsltCodeCompletion {

    private final CodeArea area;
    private final String around;
    private final XsltCompletionProvider provider = new XsltCompletionProvider();
    private final IntelliSensePopup popup = new IntelliSensePopup();

    /** @param around the start tags of the blocks around the source, from the outside in */
    XsltCodeCompletion(CodeArea area, String around) {
        this.area = area;
        this.around = around;
        popup.setOnItemSelected(this::insert);
        area.addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
        area.addEventHandler(KeyEvent.KEY_TYPED, e -> {
            boolean opens = e.getCharacter().equals("<") || e.getCharacter().equals(" ");
            if (opens || popup.isShowing()) {
                Platform.runLater(this::show); // the character is in the text then
            }
        });
    }

    void hide() {
        popup.hide();
    }

    private void onKey(KeyEvent event) {
        if (event.getCode() == KeyCode.SPACE && event.isControlDown()) {
            show();
        } else if (!popup.isShowing()) {
            return;
        } else {
            switch (event.getCode()) {
                case DOWN -> popup.selectNext();
                case UP -> popup.selectPrevious();
                case ENTER, TAB -> insert(popup.getSelectedItem());
                case ESCAPE -> popup.hide();
                default -> {
                    return;
                }
            }
        }
        event.consume();
    }

    private void show() {
        List<CompletionItem> items = items(area.getText(), area.getCaretPosition());
        if (items.isEmpty() || area.getScene() == null) {
            popup.hide();
        } else if (popup.isShowing()) {
            popup.updateItems(items);
        } else {
            area.getCaretBounds().ifPresent(caret ->
                    popup.show(items, area.getScene().getWindow(), caret.getMinX(), caret.getMaxY() + 4));
        }
    }

    /** @return what fits at the caret and starts with the name typed there */
    List<CompletionItem> items(String source, int caret) {
        XmlContext context = ContextAnalyzer.analyze(around + source, around.length() + caret);
        if (!provider.canProvideCompletions(context, EditorMode.XSLT)) {
            return List.of();
        }
        String typed = source.substring(nameStart(source, caret), caret).toLowerCase(Locale.ROOT);
        return provider.getCompletions(context).stream()
                .filter(item -> item.getLabel().toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }

    private void insert(CompletionItem item) {
        popup.hide();
        if (item == null) {
            return;
        }
        int caret = area.getCaretPosition();
        int start = nameStart(area.getText(), caret);
        String name = item.getInsertText() == null ? item.getLabel() : item.getInsertText();
        String text = switch (item.getType()) {
            case ELEMENT -> name + "></" + name + ">";
            case ATTRIBUTE -> name + "=\"\"";
            default -> name;
        };
        area.replaceText(start, caret, text);
        area.moveTo(start + switch (item.getType()) {
            case ELEMENT -> name.length() + 1;
            case ATTRIBUTE -> name.length() + 2;
            default -> name.length();
        });
    }

    private static int nameStart(String source, int caret) {
        int start = caret;
        while (start > 0 && (Character.isLetterOrDigit(source.charAt(start - 1))
                || "-_.:#".indexOf(source.charAt(start - 1)) >= 0)) {
            start--;
        }
        return start;
    }
}
