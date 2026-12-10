package org.fxt.freexmltoolkit.service.schematron.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Keeps {@code SPEC-COVERAGE.md} honest: every clause a case names ({@code spec=}) is listed there, every listed clause
 * has a case, and a clause marked as deviation has a case that is skipped with a reason or asserts a load error.
 */
class SpecCoverageIndexTest {

    private static final Pattern ROW = Pattern.compile("^\\|\\s*([^|]+?)\\s*\\|\\s*(covered|deviation|interpretation)\\s*\\|");
    private static final Set<String> STATUSES = Set.of("covered", "deviation", "interpretation");

    private static Map<String, String> clauses() throws Exception {
        Map<String, String> clauses = new LinkedHashMap<>();
        for (String line : Files.readAllLines(ConformanceCase.ROOT.resolve("SPEC-COVERAGE.md"), StandardCharsets.UTF_8)) {
            Matcher m = ROW.matcher(line);
            if (m.find()) {
                String previous = clauses.put(m.group(1), m.group(2));
                assertEquals(null, previous, "listed twice: " + m.group(1));
            }
        }
        return clauses;
    }

    private static Map<String, List<ConformanceCase>> casesByClause() throws Exception {
        Map<String, List<ConformanceCase>> byClause = new TreeMap<>();
        for (ConformanceCase c : ConformanceCase.all()) {
            for (String clause : c.specClauses()) {
                byClause.computeIfAbsent(clause, k -> new java.util.ArrayList<>()).add(c);
            }
        }
        return byClause;
    }

    @Test
    void everyClauseOfACaseIsListed() throws Exception {
        Set<String> listed = clauses().keySet();
        Set<String> unlisted = new TreeSet<>(casesByClause().keySet());
        unlisted.removeAll(listed);
        assertTrue(unlisted.isEmpty(), "clauses used by cases but missing in SPEC-COVERAGE.md: " + unlisted);
    }

    @Test
    void everyListedClauseHasACase() throws Exception {
        Map<String, List<ConformanceCase>> byClause = casesByClause();
        Set<String> without = new TreeSet<>();
        for (var clause : clauses().entrySet()) {
            assertTrue(STATUSES.contains(clause.getValue()));
            if (!byClause.containsKey(clause.getKey())) {
                without.add(clause.getKey());
            }
        }
        assertTrue(without.isEmpty(), "clauses in SPEC-COVERAGE.md without a case: " + without);
    }

    @Test
    void aDeviationIsDocumentedByItsCases() throws Exception {
        Map<String, List<ConformanceCase>> byClause = casesByClause();
        for (var clause : clauses().entrySet()) {
            if (!"deviation".equals(clause.getValue())) {
                continue;
            }
            boolean documented = byClause.get(clause.getKey()).stream()
                    .anyMatch(c -> c.knownDeviation() != null || c.expectedLoadError() != null);
            assertTrue(documented, clause.getKey() + " is a deviation: one of its cases needs known-deviation= or "
                    + "expect=load-error:");
        }
    }
}
