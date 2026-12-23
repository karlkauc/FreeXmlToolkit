package org.fxt.freexmltoolkit.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The tutorial films in the documentation: {@code <!-- video: ID -->} lines, which
 * {@code scripts/mkdocs_videos.py} turns into players. Every published film stands on the page its
 * storyboard names, and every line names a published film.
 */
class DocsVideosTest {

    private static final Path VIDEOS = Path.of("videos");
    private static final Pattern MARKER = Pattern.compile("(?m)^<!-- video: ([a-z0-9-]+) -->[ \\t]*$");
    private static final Pattern MARKER_LIKE = Pattern.compile("<!--\\s*video\\b", Pattern.CASE_INSENSITIVE);

    @Test
    void everyPublishedFilmIsOnThePageItNames() throws IOException {
        List<String> missing = new ArrayList<>();
        for (String id : publishedFilms()) {
            String docs = json(VIDEOS.resolve(id + ".json")).get("docs").getAsString();
            Path page = page(docs);
            if (!Files.exists(page)) {
                missing.add(id + ": no page " + page);
            } else if (!films(Files.readString(page)).contains(id)) {
                missing.add(id + ": not on " + page);
            }
        }
        assertTrue(missing.isEmpty(), String.join("\n", missing));
    }

    @Test
    void everyVideoLineIsWellFormedAndNamesAPublishedFilm() throws IOException {
        List<String> published = publishedFilms();
        List<String> wrong = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("docs"))) {
            for (Path page : files.filter(p -> p.toString().endsWith(".md")).toList()) {
                String text = Files.readString(page);
                List<String> found = films(text);
                found.stream().filter(id -> !published.contains(id)).forEach(id -> wrong.add(page + ": " + id));
                if (MARKER_LIKE.matcher(text).results().count() != found.size()) {
                    wrong.add(page + ": a video line the build would leave out");
                }
            }
        }
        assertTrue(wrong.isEmpty(), String.join("\n", wrong));
    }

    @Test
    void theGeneratedFilmFactsCoverEveryPublishedFilm() throws IOException {
        JsonObject films = json(VIDEOS.resolve("films.json")).getAsJsonObject("films");
        assertEquals(publishedFilms(), List.copyOf(films.keySet()), "run scripts/website-videos.py");
        for (String id : films.keySet()) {
            assertTrue(films.getAsJsonObject(id).has("en"), id + ": no English film");
        }
    }

    private static List<String> publishedFilms() throws IOException {
        return json(VIDEOS.resolve("series.json")).getAsJsonArray("videos").asList().stream()
                .map(JsonElement::getAsString).toList();
    }

    private static Path page(String docs) {
        Path file = Path.of("docs", docs.replaceAll("/$", "") + ".md");
        return Files.exists(file) ? file : Path.of("docs", docs, "index.md");
    }

    private static List<String> films(String markdown) {
        return MARKER.matcher(markdown).results().map(m -> m.group(1)).toList();
    }

    private static JsonObject json(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }
}
