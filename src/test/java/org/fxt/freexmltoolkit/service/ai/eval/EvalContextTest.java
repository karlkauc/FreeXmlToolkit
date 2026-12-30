package org.fxt.freexmltoolkit.service.ai.eval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.ai.context.AiContext;
import org.fxt.freexmltoolkit.service.ai.context.DataLevel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What the requests of the evaluation set contain, without a model: a model cannot name an element it was never told
 * about. The names a solution needs and the request lacks are listed in {@code context-gaps.txt}; a new gap fails, and
 * so does a closed one until it is taken off the list.
 */
class EvalContextTest {

    private static final Path GAPS = Path.of("src/test/resources/ai/evals/context-gaps.txt");

    @TempDir
    Path work;

    @Test
    void theRequestsNameWhatASolutionNeeds() throws Exception {
        EvalSet set = new EvalSet(work);
        List<String> gaps = new ArrayList<>();
        int needed = 0;
        int inRequest = 0;
        for (String id : set.ids()) {
            EvalSet.Case c = set.load(id);
            for (DataLevel level : DataLevel.values()) {
                AiContext request = EvalSet.request(c, level);
                if (request == null) {
                    continue; // the application sends nothing at this level
                }
                for (String path : c.needs()) {
                    needed++;
                    if (names(request.userText(), path)) {
                        inRequest++;
                    } else {
                        gaps.add(id + " " + level + " path " + path);
                    }
                }
                String text = request.userText().replaceAll("\\s+", " ");
                for (String part : c.rule()) {
                    needed++;
                    if (text.contains(part)) {
                        inRequest++;
                    } else {
                        gaps.add(id + " " + level + " rule " + part);
                    }
                }
            }
        }
        System.out.println("context recall: " + inRequest + " of " + needed);
        if (Boolean.getBoolean("fxt.ai.updateSnapshot")) {
            Files.write(GAPS, gaps);
        }
        assertEquals(String.join("\n", Files.readAllLines(GAPS)), String.join("\n", gaps),
                "Rewrite the list with -Dfxt.ai.updateSnapshot=true when the change is intended");
    }

    @Test
    void theSetCoversARealisticDocumentGermanAndEveryLevel() throws Exception {
        EvalSet set = new EvalSet(work);
        int german = 0;
        for (String id : set.ids()) {
            EvalSet.Case c = set.load(id);
            if (!"de".equals(c.language())) {
                continue;
            }
            german++;
            assertTrue(c.xml().length() > 500_000, id);
            for (DataLevel level : DataLevel.values()) {
                assertTrue(EvalSet.request(c, level) != null, id + " " + level);
            }
            assertFalse(c.needs().isEmpty() && c.problem() == null, id);
        }
        assertTrue(german >= 10, "German cases: " + german);
    }

    /** Whether an outline line holds an element path that ends with {@code tail}; prefixes and details are ignored. */
    private static boolean names(String request, String tail) {
        return Stream.of(request.split("\n")).filter(line -> line.startsWith("/"))
                .map(line -> line.split(" ")[0].replaceAll("/[\\w.-]+:", "/")).anyMatch(p -> p.endsWith("/" + tail));
    }
}
