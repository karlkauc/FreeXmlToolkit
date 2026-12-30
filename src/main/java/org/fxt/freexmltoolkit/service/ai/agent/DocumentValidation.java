package org.fxt.freexmltoolkit.service.ai.agent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.fxt.freexmltoolkit.service.ai.tool.ToolContext;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;
import org.fxt.freexmltoolkit.service.ai.tool.ToolRegistry;
import org.fxt.freexmltoolkit.service.ai.tool.ToolResult;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Validates a document and its changed copy the same way, for the verifiers of fixes. */
final class DocumentValidation {

    private final Path schema;
    private final Path schematron;
    private final ToolRegistry tools = ToolRegistry.standard();
    private final ToolContext context;

    DocumentValidation(Path schema, Path schematron, ToolContext context) {
        this.schema = schema;
        this.schematron = schematron;
        // every problem is compared, so none may be left out; the limit is for answers to a model
        ToolLimits limits = context.limits();
        this.context = ToolContext.of(context.files(), new ToolLimits(limits.timeout(), limits.maxOutputChars(),
                limits.maxInputBytes(), Integer.MAX_VALUE));
    }

    ProblemComparison.Report run(String document) {
        JsonObject args = new JsonObject();
        args.addProperty("xml_content", document);
        args.addProperty("declared_schema", schema == null);
        if (schema != null) {
            args.addProperty("xsd_path", schema.toString());
        }
        if (schematron != null) {
            args.addProperty("schematron_path", schematron.toString());
        }
        ToolResult result = tools.call("validate", args, context);
        JsonObject report = result.structured();
        if (report == null || !report.has("problems")) {
            return new ProblemComparison.Report(List.of(), result.text()); // refused, crashed or over the time limit
        }
        if (report.get("not_run").getAsBoolean()) {
            return new ProblemComparison.Report(List.of(), FixProposal.string(report, "not_run_reason"));
        }
        List<ProblemComparison.Found> found = new ArrayList<>();
        for (JsonElement p : report.getAsJsonArray("problems")) {
            JsonObject o = p.getAsJsonObject();
            found.add(new ProblemComparison.Found(o.get("severity").getAsString(), o.get("message").getAsString(),
                    o.get("line").getAsInt(), o.get("column").getAsInt()));
        }
        return new ProblemComparison.Report(found, null);
    }
}
