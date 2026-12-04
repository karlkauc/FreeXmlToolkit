package org.fxt.freexmltoolkit.service.ai.tool;

import org.fxt.freexmltoolkit.plugin.PluginAiTool;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Serves a plugin's {@link PluginAiTool} as an {@link AiTool}: JSON text in and out, documents read by the
 * application within the allowed folders ({@link PluginAiTool#documentInputs()}), a misuse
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
        if (!tool.documentInputs().isEmpty()) {
            JsonObject properties = schema.has("properties") && schema.get("properties").isJsonObject()
                    ? schema.getAsJsonObject("properties") : new JsonObject();
            ToolSchemas inputs = ToolSchemas.builder();
            tool.documentInputs().forEach(name -> inputs.input(name, name + " document"));
            inputs.build().getAsJsonObject("properties").entrySet()
                    .forEach(e -> properties.add(e.getKey(), e.getValue()));
            schema.add("properties", properties);
        }
    }

    /**
     * The arguments for the plugin: each document input given as {@code <name>_path} (read inside the allowed
     * folders, within the size limit) or {@code <name>_content} becomes {@code <name>: {text, path}}.
     */
    private JsonObject withDocuments(JsonObject arguments, ToolContext context) throws ToolException {
        JsonObject args = arguments == null ? new JsonObject() : arguments.deepCopy();
        for (String name : tool.documentInputs()) {
            if (args.has(name)) {
                throw new ToolException("give the " + name + " document as '" + ToolInput.pathArgument(name)
                        + "' or '" + ToolInput.contentArgument(name) + "'");
            }
            JsonObject pair = new JsonObject();
            for (String arg : java.util.List.of(ToolInput.pathArgument(name), ToolInput.contentArgument(name))) {
                if (args.has(arg)) {
                    pair.add(arg, args.remove(arg));
                }
            }
            java.util.Optional<ToolInput> input = ToolInput.optional(
                    new ToolArgs(pair, java.util.Set.of(ToolInput.pathArgument(name), ToolInput.contentArgument(name))),
                    name, context);
            if (input.isPresent()) {
                JsonObject doc = new JsonObject();
                doc.addProperty("text", input.get().text());
                input.get().file().ifPresent(f -> doc.addProperty("path", f.toString()));
                args.add(name, doc);
            }
        }
        return args;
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
            result = tool.call(withDocuments(arguments, context).toString());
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
