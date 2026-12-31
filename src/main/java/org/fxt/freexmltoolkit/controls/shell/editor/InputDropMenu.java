package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.shell.ThemeManager;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputDrop;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputDrop.Choice;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputNode;

/** Asks what a node of the input becomes in the stylesheet, and which of its values become columns. */
final class InputDropMenu {

    private final Popup popup = new Popup();
    private final VBox content;
    @FXML private Label title;
    @FXML private VBox choices;
    @FXML private VBox columnsBox;
    @FXML private Label columnsTitle;
    @FXML private FlowPane columns;

    private final InputDrop drop;
    private final BiConsumer<Choice, List<InputNode>> chosen;

    /** @param chosen gets the choice and the columns */
    InputDropMenu(InputDrop drop, BiConsumer<Choice, List<InputNode>> chosen) {
        this.drop = drop;
        this.chosen = chosen;
        content = (VBox) FxmlViews.loadContent(this, "/pages/views/InputDropMenu.fxml");
        popup.getContent().add(content);
        popup.setAutoHide(true);
        popup.setAutoFix(true);
        popup.setHideOnEscape(true);
        InputNode node = drop.node();
        boolean top = drop.container().kind() == BlockKind.STYLESHEET;
        title.setText(top ? I18n.t("InputDropMenu.title.top", node.name())
                : I18n.t("InputDropMenu.title", node.name(), containerName()));
        for (Choice choice : drop.choices()) {
            choices.getChildren().add(button(choice));
        }
        List<InputNode> offered = drop.columns();
        List<InputNode> suggested = drop.suggestedColumns();
        for (InputNode column : offered) {
            CheckBox box = new CheckBox(drop.columnName(column));
            box.setMnemonicParsing(false);
            box.setSelected(suggested.contains(column));
            box.setUserData(column);
            columns.getChildren().add(box);
        }
        columnsBox.setVisible(!offered.isEmpty());
        columnsBox.setManaged(!offered.isEmpty());
        columnsTitle.setText(I18n.t(drop.row() == InputDrop.Row.TABLE ? "InputDropMenu.columns" : "InputDropMenu.values"));
        content.addEventFilter(KeyEvent.KEY_PRESSED, this::moveBetweenChoices);
    }

    private String containerName() {
        var container = drop.container();
        return switch (container.kind()) {
            case ELEMENT -> container.name();
            case TEMPLATE -> container.attribute("match").or(() -> container.attribute("name")).map(a -> a.value()).orElse("");
            case LOOP, GROUP -> I18n.t("InputDropMenu.in.loop");
            case CONDITION, BRANCH -> I18n.t("InputDropMenu.in.condition");
            default -> container.name();
        };
    }

    private Button button(Choice choice) {
        InputNode node = drop.node();
        boolean table = drop.row() == InputDrop.Row.TABLE;
        String count = String.valueOf(node.count());
        return switch (choice) {
            case VALUE -> button(choice, "bi-braces", "value", I18n.t("InputDropMenu.value"), node.firstValue().isEmpty()
                    ? I18n.t("InputDropMenu.value.empty") : I18n.t("InputDropMenu.value.text", node.firstValue()), "xsl:value-of");
            case LOOP -> button(choice, "bi-repeat", "flow", I18n.t(table ? "InputDropMenu.loop.table" : "InputDropMenu.loop"),
                    I18n.t(table ? "InputDropMenu.loop.table.text" : "InputDropMenu.loop.text", node.name(), count), "xsl:for-each");
            case TEMPLATE -> button(choice, "bi-puzzle", "flow", I18n.t("InputDropMenu.template"),
                    I18n.t(drop.templateExists() ? "InputDropMenu.template.exists" : "InputDropMenu.template.text", node.name()),
                    drop.container().kind() == BlockKind.STYLESHEET ? "xsl:template" : "xsl:apply-templates");
            case GROUP -> button(choice, "bi-collection", "flow", I18n.t("InputDropMenu.group"),
                    I18n.t("InputDropMenu.group.text", drop.groupBy().map(drop::columnName).orElse("")), "xsl:for-each-group");
            case COUNT -> button(choice, "bi-hash", "value", I18n.t("InputDropMenu.count"),
                    I18n.t("InputDropMenu.count.text", count), "count()");
        };
    }

    private Button button(Choice choice, String icon, String family, String name, String description, String source) {
        IconifyIcon graphic = new IconifyIcon(icon);
        graphic.setIconSize(15);
        StackPane tile = new StackPane(graphic);
        tile.getStyleClass().addAll("fxt-block-tile", "fxt-block-" + family);
        tile.setMinSize(32, 32);
        Label heading = new Label(name);
        heading.getStyleClass().add("fxt-drop-choice-name");
        Label text = new Label(description);
        text.getStyleClass().add("fxt-drop-choice-text");
        VBox texts = new VBox(1, heading, text);
        HBox.setHgrow(texts, Priority.ALWAYS);
        Label code = new Label(source);
        code.getStyleClass().add("fxt-drop-choice-code");
        code.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(12, tile, texts, code);
        row.setAlignment(Pos.CENTER_LEFT);
        Button button = new Button();
        button.setId("xslt-drop-" + choice.name().toLowerCase(java.util.Locale.ROOT));
        button.setGraphic(row);
        button.setAccessibleText(name + ", " + description);
        button.setMaxWidth(Double.MAX_VALUE);
        button.getStyleClass().add("fxt-drop-choice");
        row.prefWidthProperty().bind(button.widthProperty().subtract(22));
        button.setOnAction(e -> choose(choice));
        return button;
    }

    private void moveBetweenChoices(KeyEvent event) {
        int step = event.getCode() == KeyCode.DOWN ? 1 : event.getCode() == KeyCode.UP ? -1 : 0;
        for (int i = 0; step != 0 && i < choices.getChildren().size(); i++) {
            if (choices.getChildren().get(i).isFocused()) {
                int next = Math.floorMod(i + step, choices.getChildren().size());
                choices.getChildren().get(next).requestFocus();
                event.consume();
                return;
            }
        }
    }

    /** Takes a choice with the columns ticked now. */
    void choose(Choice choice) {
        List<InputNode> ticked = new ArrayList<>();
        for (Node box : columns.getChildren()) {
            if (((CheckBox) box).isSelected()) {
                ticked.add((InputNode) box.getUserData());
            }
        }
        popup.hide();
        chosen.accept(choice, ticked);
    }

    /** A popup has a scene of its own. */
    private void applyTheme() {
        content.getStyleClass().addAll("root", ThemeManager.currentIsDark() ? "fxt-theme-dark" : "fxt-theme-light");
        for (String sheet : new String[] {"/css/design-tokens.css", "/css/unified-shell.css"}) {
            content.getStylesheets().add(InputDropMenu.class.getResource(sheet).toExternalForm());
        }
        ThemeManager.syncAppearanceSheet(content);
    }

    /** Shows the menu at a place of the screen, in the theme of {@code owner}'s window. */
    void show(Node owner, double screenX, double screenY) {
        applyTheme();
        popup.show(owner, screenX, screenY);
        choices.getChildren().getFirst().requestFocus();
    }

    void hide() {
        popup.hide();
    }

    boolean isShowing() {
        return popup.isShowing();
    }

    VBox content() {
        return content;
    }
}
