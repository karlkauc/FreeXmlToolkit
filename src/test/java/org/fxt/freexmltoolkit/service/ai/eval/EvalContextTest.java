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

    /** With the real knowledge pack ({@code FXT_FUNDSXML_KNOWLEDGE_PACK}, 4.2.9) fewer gaps are left. */
    private static final Path GAPS = Path.of("src/test/resources/ai/evals", EvalSet.KNOWLEDGE
            == org.fxt.freexmltoolkit.service.ai.context.DomainKnowledge.Source.NONE ? "context-gaps.txt"
            : "context-gaps-knowledge.txt");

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
        return Stream.of(request.split("\n")).filter(line -> line.startsWith("/")).flatMap(line -> {
            String path = line.split(" ")[0].replaceAll("/[\\w.-]+:", "/");
            int children = line.indexOf(" | children: ");
            return Stream.concat(Stream.of(path), children < 0 ? Stream.of()
                    : Stream.of(line.substring(children + 13).split(", ")).map(name -> path + "/" + name));
        }).anyMatch(p -> p.endsWith("/" + tail));
    }

    /** The solution of a code case must pass the verifier, else the case would measure nothing. */
    @Test
    void theExpectedCorrectionOfEveryCodeCaseIsVerified(@org.junit.jupiter.api.io.TempDir java.nio.file.Path work)
            throws Exception {
        java.util.Map<String, String[]> solutions = java.util.Map.of(
                "c01", new String[] {"//*:value-of/@select", "$fundCurrency"},
                "c02", new String[] {"//*:for-each/@select", "position[@type='EQ']"},
                "c03", new String[] {"//*:call-template/@name", "format-amount"},
                "c04", new String[] {"//*:if/@test", "starts-with(isin, 'LU')"},
                "c05", new String[] {"//*:assert/@test", "abs($sum - 100) lt 0.01"},
                "c06", new String[] {"//*:assert/@test", "f:isin"});
        EvalSet set = new EvalSet(work);
        for (String id : solutions.keySet()) {
            EvalSet.Case c = set.load(id);
            var limits = org.fxt.freexmltoolkit.service.ai.tool.ToolLimits.DEFAULTS;
            var verifier = c.kind().equals("fix_xslt")
                    ? org.fxt.freexmltoolkit.service.ai.agent.CodeFixVerifier.xslt(c.xml(), c.problem(), null,
                            java.util.Map.of(), limits)
                    : org.fxt.freexmltoolkit.service.ai.agent.CodeFixVerifier.schematron(c.xml(), c.problem(), null, limits);
            com.google.gson.JsonObject fix = new com.google.gson.JsonObject();
            fix.addProperty("xpath", solutions.get(id)[0]);
            fix.addProperty("mode", "SET_VALUE");
            fix.addProperty("replacement", solutions.get(id)[1]);
            var verification = verifier.verify(fix.toString(),
                    org.fxt.freexmltoolkit.service.ai.provider.CancelToken.none());
            org.junit.jupiter.api.Assertions.assertTrue(verification.verified(), id + ": " + verification);
            org.junit.jupiter.api.Assertions.assertTrue(verifier.planFor(fix.toString()).applyTo(c.xml())
                    .contains(c.expected()), id);
        }
    }

    /** The same for the group cases: one change must restore the document. */
    @Test
    void theExpectedCorrectionOfEveryGroupCaseIsVerified(@org.junit.jupiter.api.io.TempDir java.nio.file.Path work)
            throws Exception {
        java.util.Map<String, String[]> solutions = java.util.Map.of(
                "m01", new String[] {"//@price", "translate(., ',', '.')"},
                "m02", new String[] {"//@qty", "substring-before(., ' ')"},
                "m03", new String[] {"//*:NavDate | //*:PriceDate | //*:TradeDate",
                    "replace(., '(\\d\\d)\\.(\\d\\d)\\.(\\d{4})', '$3-$2-$1')"});
        EvalSet set = new EvalSet(work);
        for (String id : solutions.keySet()) {
            EvalSet.Case c = set.load(id);
            var group = EvalSet.group(c.xml(), c.schema(), c.schematron());
            org.junit.jupiter.api.Assertions.assertTrue(group.size() > 2, id + ": " + group.size());
            var context = org.fxt.freexmltoolkit.service.ai.agent.InAppToolContext.forFiles(java.util.List.of(
                    c.schema().toFile()), java.util.List.of(), org.fxt.freexmltoolkit.service.ai.tool.ToolLimits.DEFAULTS);
            var verifier = new org.fxt.freexmltoolkit.service.ai.agent.GroupFixVerifier(c.xml(), group, c.schema(),
                    c.schematron(), context);
            com.google.gson.JsonObject fix = new com.google.gson.JsonObject();
            fix.addProperty("xpath", solutions.get(id)[0]);
            fix.addProperty("mode", "COMPUTE_VALUE");
            fix.addProperty("replacement", solutions.get(id)[1]);
            var verification = verifier.verify(fix.toString(),
                    org.fxt.freexmltoolkit.service.ai.provider.CancelToken.none());
            org.junit.jupiter.api.Assertions.assertTrue(verification.verified(), id + ": " + verification);
            org.junit.jupiter.api.Assertions.assertEquals(c.expected(),
                    verifier.planFor(fix.toString()).applyTo(c.xml()), id);
        }
    }

    /** The same for the rules from a description: a right rule is verified and separates the documents held back. */
    @Test
    void aRightRuleOfEveryDescriptionIsVerified(@TempDir Path folder) throws Exception {
        java.util.Map<String, String[]> solutions = java.util.Map.of(
                "r01", new String[] {"f:fund[@currency = 'EUR']", "number(f:nav) gt 100",
                    "/f:funds/f:fund[1]/f:nav := 90", "urn:funds"},
                "r02", new String[] {"order/item", "not(@sku = preceding-sibling::item/@sku)",
                    "/orders/order[1]/item[2]/@sku := A", "urn:unused"},
                "r03", new String[] {"Portfolio", "abs(sum(.//Position/TotalPercentage/xs:decimal(.)) - 100) le 0.01",
                    "(//TotalPercentage)[1] := 50", "urn:unused"});
        EvalSet set = new EvalSet(folder);
        for (String id : solutions.keySet()) {
            EvalSet.Case c = set.load(id);
            String[] s = solutions.get(id);
            String rule = "<!-- wrong-example: " + s[2] + " --><sch:schema xmlns:sch=\"http://purl.oclc.org/dsdl/schematron\" "
                    + "queryBinding=\"xslt2\"><sch:ns prefix=\"f\" uri=\"" + s[3] + "\"/><sch:ns prefix=\"xs\" "
                    + "uri=\"http://www.w3.org/2001/XMLSchema\"/><sch:pattern><sch:rule context=\"" + s[0] + "\"><sch:assert test=\""
                    + s[1] + "\">wrong</sch:assert></sch:rule></sch:pattern></sch:schema>";
            var verification = new org.fxt.freexmltoolkit.service.ai.agent.SchematronRuleVerifier(c.xml(), null, null, null,
                    org.fxt.freexmltoolkit.service.ai.tool.ToolLimits.DEFAULTS).verify(rule,
                            org.fxt.freexmltoolkit.service.ai.provider.CancelToken.none());
            assertTrue(verification.verified(), id + ": " + verification);
            assertTrue(EvalSet.separates(c, rule), id);
            assertFalse(EvalSet.separates(c, rule.replace(s[1], "true()")), id);
        }
    }
}
