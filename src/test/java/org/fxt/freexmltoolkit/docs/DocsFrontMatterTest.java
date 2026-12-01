package org.fxt.freexmltoolkit.docs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

/**
 * Every page's front matter in {@code docs/} is valid YAML. An unquoted {@code description} that
 * contains ": " is not; MkDocs then drops the front matter without a warning (also with
 * {@code --strict}) and shows it on the page as a "description: …" heading - 12 pages did so.
 */
class DocsFrontMatterTest {

    private static final Pattern FRONT_MATTER = Pattern.compile("\\A---\\r?\\n(.*?)\\r?\\n---\\r?\\n", Pattern.DOTALL);

    @Test
    void everyFrontMatterIsValidYaml() throws IOException {
        List<String> invalid = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("docs"))) {
            for (Path page : files.filter(p -> p.toString().endsWith(".md")).toList()) {
                Matcher m = FRONT_MATTER.matcher(Files.readString(page, StandardCharsets.UTF_8));
                if (!m.find()) {
                    continue;
                }
                try {
                    Object yaml = new Load(LoadSettings.builder().build()).loadFromString(m.group(1));
                    if (!(yaml instanceof java.util.Map)) {
                        invalid.add(page + ": not a mapping");
                    }
                } catch (RuntimeException e) {
                    invalid.add(page + ": " + e.getMessage().lines().findFirst().orElse(""));
                }
            }
        }
        assertTrue(invalid.isEmpty(), "quote values that contain \": \" - " + String.join("\n", invalid));
    }
}
