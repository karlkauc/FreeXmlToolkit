package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationRunner;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Validates a generated skeleton against the installed FundsXML schema of the same version
 * ({@code ~/.freeXmlToolkit/fundsxml/schema/<version>/FundsXML4.xsd}, next to the knowledge folder), with the run of
 * the Validation panel: XSD 1.1, then the checks of enabled plugins. Reads only; a missing schema is reported.
 */
public final class FundsXmlSkeletonCheck {

    static final int MAX_PROBLEMS = 30;

    /** Checks a skeleton of one schema version; the answer goes into the tool result as {@code validation}. */
    @FunctionalInterface
    public interface Check {
        JsonObject validate(String schemaVersion, String xml);
    }

    private FundsXmlSkeletonCheck() {
    }

    /** The check against the schema folder of the FundsXML download. */
    public static Check against(Path schemaDir) {
        return (version, xml) -> {
            Path xsd = schemaDir.resolve(version).resolve("FundsXML4.xsd");
            if (!Files.isRegularFile(xsd)) {
                return notValidated("the FundsXML schema " + version + " is not installed; validate the xml with "
                        + "the validate tool and xsd_path");
            }
            ValidationRunner.RunResult run = ValidationRunner.runWithReport(xml, xsd.toFile(), null, "skeleton.xml",
                    null, false);
            if (run.failed()) {
                return notValidated("the schema could not be loaded: "
                        + (run.error() != null ? run.error().getMessage() : String.valueOf(run.failure())));
            }
            return report(version, new ArrayList<>(new LinkedHashSet<>(run.problems())));
        };
    }

    static JsonObject notValidated(String reason) {
        JsonObject o = new JsonObject();
        o.addProperty("validated", false);
        o.addProperty("reason", reason);
        return o;
    }

    static JsonObject report(String version, List<ValidationProblem> problems) {
        long errors = problems.stream().filter(p -> p.level() == ValidationProblem.Level.ERROR).count();
        JsonObject o = new JsonObject();
        o.addProperty("validated", true);
        o.addProperty("schema", "FundsXML " + version + " (XSD 1.1)");
        o.addProperty("valid", errors == 0);
        o.addProperty("errors", errors);
        o.addProperty("problems_total", problems.size());
        JsonArray list = new JsonArray();
        for (ValidationProblem p : problems.subList(0, Math.min(MAX_PROBLEMS, problems.size()))) {
            JsonObject j = new JsonObject();
            j.addProperty("source", p.source());
            j.addProperty("severity", p.level().name().toLowerCase(java.util.Locale.ROOT));
            j.addProperty("line", p.line());
            j.addProperty("message", p.message());
            list.add(j);
        }
        o.add("problems", list);
        return o;
    }
}
