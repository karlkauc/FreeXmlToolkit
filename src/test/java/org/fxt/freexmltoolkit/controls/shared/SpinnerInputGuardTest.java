package org.fxt.freexmltoolkit.controls.shared;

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
 * Every number spinner goes through {@link SpinnerInput}: JavaFX answers an emptied field with the value
 * {@code null} and letters with an exception. Spinners of a layout get it from {@code FxmlViews}, which
 * finds them by their {@code fx:id}; one built in code asks for it itself.
 */
class SpinnerInputGuardTest {

    private static final Pattern IN_CODE = Pattern.compile("new Spinner<(?!String)");
    private static final Pattern IN_LAYOUT = Pattern.compile("<Spinner\\b[^>]*>");

    @Test
    void spinnersBuiltInCodeAreGuarded() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : files("src/main/java", ".java")) {
            String text = Files.readString(file);
            long built = IN_CODE.matcher(text).results().count();
            // NumericSpinner holds text (Spinner<String>) and reads it itself
            boolean textOnly = file.getFileName().toString().equals("NumericSpinner.java");
            if (built > 0 && !textOnly && !text.contains("SpinnerInput.")) {
                offenders.add(file.toString());
            }
        }
        assertTrue(offenders.isEmpty(), "Call SpinnerInput for the spinner:\n" + String.join("\n", offenders));
    }

    @Test
    void spinnersOfALayoutHaveAnId() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : files("src/main/resources/pages", ".fxml")) {
            IN_LAYOUT.matcher(Files.readString(file)).results().map(java.util.regex.MatchResult::group)
                    .filter(tag -> !tag.contains("fx:id=")).forEach(tag -> offenders.add(file + "  " + tag));
        }
        assertTrue(offenders.isEmpty(), "Without fx:id FxmlViews cannot guard the spinner:\n"
                + String.join("\n", offenders));
    }

    private static List<Path> files(String root, String suffix) throws IOException {
        try (Stream<Path> files = Files.walk(Path.of(root))) {
            return files.filter(f -> f.toString().endsWith(suffix)).toList();
        }
    }
}
