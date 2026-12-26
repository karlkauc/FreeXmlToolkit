package org.fxt.freexmltoolkit.controls.shell;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Panels, views and dialogs do not read or write files on the FX thread: a slow network drive freezes the window. New
 * code uses {@link FileWork}. The scan accepts an access with, in the {@value #LINES_BEFORE} lines before it, a hand-over
 * to a worker ({@code FileWork.run/write}, {@code submit}, {@code background}, …) or one of the comments
 * {@code off the FX thread: …} (says which worker runs the method) and {@code file access on the FX thread on purpose: …}
 * (says why).
 */
class FxFileAccessGuardTest {

    private static final int LINES_BEFORE = 15;

    private static final Pattern FILE_ACCESS = Pattern.compile(
            "\\bFiles\\.(read\\w*|write\\w*|copy|move|delete\\w*|list|walk\\w*|find|lines|new\\w+|createTemp\\w+|size"
                    + "|getLastModifiedTime)\\(|new (File(Input|Output)Stream|FileReader|FileWriter|RandomAccessFile)\\("
                    + "|\\.listFiles\\(|(EncodingSniffer|TextEncoding)\\.(load|read)\\(|encoding\\.write\\(|DiskStamp\\.of\\(");

    private static final Pattern HANDED_OVER = Pattern.compile(
            "FileWork\\.(run|write)\\(|\\bbackground\\(|submit\\(|supplyAsync\\(|runAsync\\(|off the FX thread"
                    + "|on the FX thread on purpose|[Ww]orker thread");

    /** Classes without a UI of their own: they run where their caller runs them. */
    private static final Pattern WORKHORSE = Pattern.compile(
            ".*(Runner|Service|Store|Writer|Exporter|Loader|Parser|Factory)\\.java");

    @Test
    void uiClassesLeaveFilesToWorkers() throws IOException {
        Path root = Path.of("src/main/java/org/fxt/freexmltoolkit");
        List<String> offenders = new ArrayList<>();
        for (String folder : List.of("controls", "controller", "plugins", "app")) {
            try (Stream<Path> files = Files.walk(root.resolve(folder))) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java")
                        && !WORKHORSE.matcher(p.toString()).matches()).toList()) {
                    offenders.addAll(offendersIn(root.relativize(file), Files.readAllLines(file)));
                }
            }
        }
        assertTrue(offenders.isEmpty(), "file access on the FX thread? Use FileWork, or say in a comment where it runs:\n"
                + String.join("\n", offenders));
    }

    @Test
    void theScanFindsADirectAccess() {
        List<String> direct = List.of("import javafx.scene.Node;", "void save() {", "    Files.writeString(path, text);", "}");
        assertTrue(offendersIn(Path.of("X.java"), direct).size() == 1);
        List<String> handedOver = List.of("import javafx.scene.Node;", "FileWork.write(null, path,",
                "    p -> Files.writeString(p, text), done, failed);");
        assertTrue(offendersIn(Path.of("X.java"), handedOver).isEmpty());
    }

    private static List<String> offendersIn(Path name, List<String> lines) {
        List<String> found = new ArrayList<>();
        if (lines.stream().noneMatch(l -> l.contains("javafx."))) {
            return found;
        }
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.startsWith("*") || line.startsWith("//") || !FILE_ACCESS.matcher(line).find()) {
                continue;
            }
            if (lines.subList(Math.max(0, i - LINES_BEFORE), i + 1).stream().noneMatch(l -> HANDED_OVER.matcher(l).find())) {
                found.add(name + ":" + (i + 1) + "  " + line);
            }
        }
        return found;
    }
}
