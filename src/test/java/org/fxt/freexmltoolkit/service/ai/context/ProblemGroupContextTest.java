package org.fxt.freexmltoolkit.service.ai.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** What leaves the machine for one change at many places. */
class ProblemGroupContextTest {

    private static final int PLACES = 40;

    @BeforeAll
    static void services() {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
    }

    private static String xml() {
        StringBuilder xml = new StringBuilder("<r xmlns:p=\"urn:p\">\n");
        for (int i = 0; i < PLACES; i++) {
            xml.append("  <p:n id=\"IDMARK").append(i).append("\">MARK").append(i).append("</p:n>\n");
        }
        return xml.append("</r>").toString();
    }

    private static List<ValidationProblemFacts> problems(String source, String prefix) {
        List<ValidationProblemFacts> problems = new ArrayList<>();
        String[] lines = xml().split("\n");
        for (int i = 0; i < PLACES; i++) {
            problems.add(new ValidationProblemFacts(source, "error", i + 2, lines[i + 1].length() + 1,
                    prefix + "'MARK" + i + "' is not a valid value for 'decimal'.", null, null));
        }
        return problems;
    }

    private static AiContext request(DataLevel level, List<ValidationProblemFacts> problems) {
        return new ContextBuilder(level, ContextBudget.DEFAULT).forProblemGroup(xml(), null, null, problems);
    }

    @Test
    void noValueLeavesBelowExcerpts() {
        for (DataLevel level : List.of(DataLevel.SCHEMA, DataLevel.STRUCTURE)) {
            for (String prefix : List.of("cvc-datatype-valid.1.2.1: ", "The amount is wrong: ")) {
                AiContext context = request(level, problems("XSD", prefix));
                assertFalse((context.systemPrompt() + context.userText()).contains("MARK"), level + "\n" + context.userText());
            }
        }
    }

    @Test
    void theRequestNamesTheNumberAndThePlacesOnce() {
        String user = request(DataLevel.SCHEMA, problems("XSD", "cvc-datatype-valid.1.2.1: ")).userText();
        assertTrue(user.contains("number=\"40\""), user);
        assertTrue(user.contains("/r/p:n (40 problems)"), user);
        assertEquals(1, user.split("cvc-datatype-valid", -1).length - 1, "the same message without its value once");
    }

    @Test
    void excerptsShowThreePlacesNotAll() {
        String user = request(DataLevel.EXCERPTS, problems("XSD", "cvc-datatype-valid.1.2.1: ")).userText();
        assertTrue(user.contains(">MARK0<") && user.contains(">MARK2<"), user);
        assertFalse(user.contains("MARK9<"), user);
    }

    @Test
    void placesAreFoundByPositionOrLine() {
        assertEquals(Map.of("/r/a", 2, "/r", 1), ProblemPlaces.paths("<r>\n<a>1</a><a>2</a>\n</r>", List.of(
                at(2, 9), at(2, 0), at(3, 5))));
        assertEquals(Map.of(), ProblemPlaces.paths("<r>", List.of(at(1, 1))));
    }

    private static ValidationProblemFacts at(int line, int column) {
        return new ValidationProblemFacts("XSD", "error", line, column, "m", null, null);
    }
}
