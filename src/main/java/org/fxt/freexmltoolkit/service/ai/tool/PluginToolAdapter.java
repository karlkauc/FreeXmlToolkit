package org.fxt.freexmltoolkit.service.ai.tool;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.fxt.freexmltoolkit.plugin.PluginAiTool;

/**
 * Serves a plugin's {@link PluginAiTool} as an {@link AiTool}: JSON text in and out, a misuse
 * ({@link IllegalArgumentException}) becomes a {@link ToolException}, and the text is bounded by the limits.
 */
final class PluginToolAdapter implements AiTool {

    private final PluginAiTool tool;
    private final JsonObject schema;

    PluginToolAdapter(PluginAiTool tool) {
        this.tool = tool;
        JsonElement parsed = JsonParser.parseString(tool.inputSchema());
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("AI tool " + tool.name() + ": the input schema is not a JSON object");
        }
        this.schema = parsed.getAsJsonObject();
    }

    @Override
    public String name() {
        return tool.name();
    }

    @Override
    public String description() {
        return tool.description();
    }

    @Override
    public JsonObject inputSchema() {
        return schema.deepCopy();
    }

    @Override
    public boolean readOnly() {
        return true; // PluginManager accepts read-only plugin tools only
    }

    @Override
    public ToolResult call(JsonObject arguments, ToolContext context) throws ToolException {
        PluginAiTool.Result result;
        try {
            result = tool.call(arguments == null ? "{}" : arguments.toString());
        } catch (IllegalArgumentException e) {
            throw new ToolException(e.getMessage(), e);
        }
        if (result == null) {
            return ToolResult.failed("The tool returned no result.", null);
        }
        JsonObject structured = null;
        if (result.structuredJson() != null) {
            JsonElement parsed = JsonParser.parseString(result.structuredJson());
            structured = parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        }
        return new ToolResult(context.limits().truncate(result.text()), structured, result.error());
    }
}
