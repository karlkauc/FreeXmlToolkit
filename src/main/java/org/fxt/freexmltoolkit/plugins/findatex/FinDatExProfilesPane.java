package org.fxt.freexmltoolkit.plugins.findatex;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javafx.application.Platform;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugin.PluginUi;

/**
 * The OPTIONS section of the FinDatEx panel: the profiles (regulations, recipients) the active document is
 * checked against, one check box each. They follow the template of the active document; every change is stored
 * at once per template ({@link FinDatExSettings}) and used by the next check.
 */
public final class FinDatExProfilesPane extends VBox {

    private final PluginUi ui;
    private String shown = "";

    public FinDatExProfilesPane(PluginUi ui) {
        this.ui = ui;
        setSpacing(4);
        // Deferred: the new tab's text is in place only after the tab switch has been processed
        ui.editorHost().activeTabProperty().addListener((obs, o, n) -> Platform.runLater(this::refresh));
        sceneProperty().addListener((obs, o, scene) -> {
            if (scene != null) {
                refresh();
            }
        });
        refresh();
    }

    /** Shows the profiles of the active document's template. */
    void refresh() {
        String head = ui.editorHost().getActiveTextHead(200_000).orElse("");
        show(FinDatExFile.templateOf(head).orElse(null));
    }

    /** @param template the template whose profiles to offer ({@code TPT}), or {@code null} for none */
    void show(String template) {
        String wanted = template == null ? "" : template;
        if (wanted.equals(shown) && !getChildren().isEmpty()) {
            return;
        }
        shown = wanted;
        getChildren().clear();
        if (template == null) {
            getChildren().add(hint(I18n.t("FinDatExProfilesPane.none")));
            return;
        }
        Map<String, String> profiles = profiles(template);
        List<String> stored = FinDatExTemplates.byName(template).map(FinDatExSettings::profiles).orElse(null);
        List<String> chosen = stored != null ? stored
                : FinDatExTemplates.byName(template).map(FinDatExCheck::defaultProfiles).orElse(List.of());
        getChildren().add(hint(I18n.t("FinDatExProfilesPane.for", template)));
        List<CheckBox> boxes = new ArrayList<>();
        profiles.forEach((code, display) -> {
            CheckBox box = new CheckBox(display);
            box.setId("findatex-profile-" + code);
            box.setUserData(code);
            box.setWrapText(true);
            box.setSelected(chosen.contains(code));
            boxes.add(box);
        });
        for (CheckBox box : boxes) {
            box.selectedProperty().addListener((obs, was, is) -> FinDatExSettings.setProfiles(template,
                    boxes.stream().filter(CheckBox::isSelected).map(b -> (String) b.getUserData()).toList()));
            getChildren().add(box);
        }
        if (FinDatExRules.of(template).gate != null) {
            getChildren().add(hint(I18n.t("FinDatExProfilesPane.gated")));
        }
    }

    /** @return code → name of the profiles of every version of a template, in the specification's order */
    static Map<String, String> profiles(String template) {
        Map<String, String> profiles = new LinkedHashMap<>();
        List<FinDatExTemplates.Template> versions = new ArrayList<>(FinDatExTemplates.versions(template));
        for (FinDatExTemplates.Template version : versions.reversed()) {
            if (version.profiles != null) {
                version.profiles.forEach(p -> profiles.putIfAbsent(p.code, p.display));
            }
        }
        return profiles;
    }

    private static Label hint(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("fxt-placeholder-text");
        return label;
    }
}
