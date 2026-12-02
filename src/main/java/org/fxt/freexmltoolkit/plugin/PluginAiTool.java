package org.fxt.freexmltoolkit.plugin;

/**
 * A tool a plugin offers to AI agents: it appears in {@code fxt-cli mcp} next to the built-in tools
 * (validate, xpath, …). Arguments and results are JSON text, so a plugin needs no JSON library of the
 * application.
 *
 * <p>Rules, checked when the plugin registers: the name is {@code <plugin id>_<snake_case>} (the id in lower case, other characters
 * than letters and digits as {@code _}), and the tool only
 * reads ({@link #readOnly()} stays {@code true}): it writes no file, opens no network connection and changes
 * no setting, and it reads documents only through {@link #documentInputs()}. A tool runs on a worker thread, may be called concurrently, and is stopped after a time limit.
 * The name, the argument names and the result fields are public API for the agents that use them.
 */
public interface PluginAiTool {

    /** @return a stable name, {@code <plugin id>_<snake_case>}, for example {@code fundsxml_describe} */
    String name();

    /** @return for the model: what the tool does, when to use it, what it does not do */
    String description();

    /** @return the JSON Schema (draft 2020-12) of the arguments, as JSON text */
    String inputSchema();

    /** @return {@code true}; tools with side effects are not accepted from plugins */
    default boolean readOnly() {
        return true;
    }

    /**
     * The documents the tool reads, by name ({@code [a-z][a-z0-9_]*}, e.g. {@code xml}). A plugin never opens a
     * file itself: for each name the application adds the arguments {@code <name>_path} (a file inside the
     * folders the agent may read) and {@code <name>_content} (the text) to the input schema, reads the file
     * within the size limit, and passes the argument {@code <name>} as {@code {"text": "...", "path": "..."}}
     * ({@code path} is absent for inline content). The plugin's own input schema leaves these three names out;
     * a document the agent did not give is no argument.
     */
    default java.util.List<String> documentInputs() {
        return java.util.List.of();
    }

    /**
     * Whether the tool is offered at all, asked when a tool list is built (for example: the plugin's
     * feature is switched on). A tool that is offered but lacks its data answers with an error result
     * that says how to get it.
     */
    default boolean available() {
        return true;
    }

    /**
     * Runs the tool.
     *
     * @param argumentsJson the arguments as a JSON object (text)
     * @return the result
     * @throws IllegalArgumentException when the tool is misused (unknown or missing argument); the message is
     *                                  shown to the agent
     */
    Result call(String argumentsJson);

    /**
     * The outcome of a call.
     *
     * @param text           what the model reads
     * @param structuredJson the same facts as a JSON object (text), or {@code null}
     * @param error          {@code true} when the call could not answer (data missing, nothing found that fits)
     */
    record Result(String text, String structuredJson, boolean error) {

        public static Result ok(String text, String structuredJson) {
            return new Result(text, structuredJson, false);
        }

        public static Result failed(String text) {
            return new Result(text, null, true);
        }
    }
}
