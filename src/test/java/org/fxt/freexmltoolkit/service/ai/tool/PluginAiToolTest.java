package org.fxt.freexmltoolkit.service.ai.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import com.google.gson.JsonObject;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.plugin.FxtPlugin;
import org.fxt.freexmltoolkit.plugin.PluginAiTool;
import org.fxt.freexmltoolkit.plugin.PluginContext;
import org.fxt.freexmltoolkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code PluginContext.addAiTool}: plugin tools reach the MCP tool list under the rules of the plugin API. */
class PluginAiToolTest {

    @TempDir
    Path temp;

    private final PluginManager manager = PluginManager.getInstance();

    @BeforeEach
    void setUp() {
        ServiceRegistry.initialize();
        manager.resetForTesting();
        manager.loadAll(); // the built-in plugins, so that the test plugins are added to a loaded manager
    }

    @AfterEach
    void tearDown() {
        manager.resetForTesting();
    }

    private record Tool(String name, boolean readOnly, boolean available) implements PluginAiTool {
        @Override public String description() { return "echo"; }
        @Override public String inputSchema() { return "{\"type\": \"object\"}"; }

        @Override
        public Result call(String argumentsJson) {
            if (argumentsJson.contains("bad")) {
                throw new IllegalArgumentException("argument bad is not allowed");
            }
            return Result.ok("echo " + argumentsJson, "{\"echo\": true}");
        }
    }

    private static FxtPlugin plugin(String id, PluginAiTool tool) {
        return new FxtPlugin() {
            @Override public String id() { return id; }
            @Override public String name() { return id; }
            @Override public void register(PluginContext context) { context.addAiTool(tool); }
        };
    }

    private PluginManager.State state(String id) {
        return manager.plugins().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow().state();
    }

    @Test
    void aPluginToolIsServedNextToTheBuiltInOnes() throws Exception {
        manager.registerForTesting(plugin("acme.data", new Tool("acme_data_lookup", true, true)));
        manager.registerForTesting(plugin("hidden", new Tool("hidden_lookup", true, false)));

        ToolRegistry registry = ToolRegistry.withPlugins();
        AiTool tool = registry.tools().stream().filter(t -> t.name().equals("acme_data_lookup")).findFirst()
                .orElseThrow();
        assertTrue(registry.tools().stream().anyMatch(t -> t.name().equals("validate")));
        assertFalse(registry.tools().stream().anyMatch(t -> t.name().equals("hidden_lookup")),
                "a tool that is not available is not offered");

        ToolContext context = ToolContext.of(new WorkspaceAccess(java.util.List.of(temp)), ToolLimits.DEFAULTS);
        JsonObject args = new JsonObject();
        args.addProperty("q", 1);
        ToolResult result = tool.call(args, context);
        assertEquals("echo {\"q\":1}", result.text());
        assertTrue(result.structured().get("echo").getAsBoolean());
        args.addProperty("bad", 1);
        assertThrows(ToolException.class, () -> tool.call(args, context));
    }

    @Test
    void aToolWithAForeignNameOrSideEffectsFailsThePlugin() {
        manager.registerForTesting(plugin("acme", new Tool("validate", true, true)));
        manager.registerForTesting(plugin("writer", new Tool("writer_save", false, true)));
        assertEquals(PluginManager.State.FAILED, state("acme"));
        assertEquals(PluginManager.State.FAILED, state("writer"));
        assertTrue(manager.aiTools().stream().noneMatch(t -> t.name().equals("writer_save")));
    }
}
