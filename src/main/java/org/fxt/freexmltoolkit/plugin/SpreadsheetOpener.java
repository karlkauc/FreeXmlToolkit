package org.fxt.freexmltoolkit.plugin;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * A plugin's own way to open an Excel workbook. The editor cannot show a workbook as text; its "Open Binary File"
 * question then offers one button per opener next to "Import as XML" (a template check, an import into the
 * plugin's format).
 *
 * @param id    a stable id (for tests and usage statistics): {@code findatex}
 * @param label the button's text ("Check with FinDatEx")
 * @param open  what the button does with the workbook; runs on the FX thread, long work belongs off it
 */
public record SpreadsheetOpener(String id, String label, BiConsumer<PluginUi, Path> open) {

    public SpreadsheetOpener {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(open, "open");
    }
}
