package org.fxt.freexmltoolkit.plugin;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.AdminPolicy;
import org.fxt.freexmltoolkit.service.PropertiesService;

/**
 * Finds, registers and holds the plugins ({@link FxtPlugin}): the built-in ones on the application's
 * class path and the jars in {@link #pluginsFolder()} (each in its own class loader; switched off by the
 * policy key {@value AdminPolicy#KEY_EXTERNAL_PLUGINS_ALLOWED}). A plugin is skipped when the setting
 * {@code plugin.<id>.enabled} is {@code false}; a plugin whose {@code register} fails is reported and
 * contributes nothing. Changes take effect at the next start.
 */
public final class PluginManager {

    private static final Logger logger = LogManager.getLogger(PluginManager.class);
    private static final PluginManager INSTANCE = new PluginManager();

    /** Where a plugin came from. */
    public enum Origin { BUILT_IN, EXTERNAL }

    /** What became of a plugin. */
    public enum State { ACTIVE, DISABLED, FAILED }

    /**
     * A found plugin.
     *
     * @param jar   the jar of an external plugin, or {@code null}
     * @param error why it failed, or {@code null}
     */
    public record PluginInfo(String id, String name, String version, String description, Origin origin, Path jar,
                             State state, String error) {
    }

    private final List<PluginInfo> plugins = new CopyOnWriteArrayList<>();
    private final List<PluginActivity> activities = new CopyOnWriteArrayList<>();
    private final List<PluginMenuItem> menuItems = new CopyOnWriteArrayList<>();
    private final List<DocumentValidator> validators = new CopyOnWriteArrayList<>();
    private final List<PluginAiTool> aiTools = new CopyOnWriteArrayList<>();
    private final List<ElementDescriber> describers = new CopyOnWriteArrayList<>();
    private final List<Runnable> startupTasks = new CopyOnWriteArrayList<>();
    private final List<DocumentListener> documentListeners = new CopyOnWriteArrayList<>();
    private final List<DocumentBadge> documentBadges = new CopyOnWriteArrayList<>();
    private final List<SpreadsheetOpener> spreadsheetOpeners = new CopyOnWriteArrayList<>();
    private final List<ProblemAction> problemActions = new CopyOnWriteArrayList<>();
    private final List<String> stylesheets = new CopyOnWriteArrayList<>();
    /** The switched-off plugins by id (not registered; asked only whether they recognise a document). */
    private final java.util.Map<String, FxtPlugin> disabled = new java.util.concurrent.ConcurrentHashMap<>();
    /** The registered plugins by id (asked whether a document is theirs, {@link #hasValidatorFor}). */
    private final java.util.Map<String, FxtPlugin> active = new java.util.concurrent.ConcurrentHashMap<>();
    private final List<PluginSchema> schemas = new CopyOnWriteArrayList<>();
    private volatile boolean loaded;

    private PluginManager() {
    }

    public static PluginManager getInstance() {
        return INSTANCE;
    }

    /** @return the settings key that switches a plugin on or off */
    public static String enabledKey(String pluginId) {
        return "plugin." + pluginId + ".enabled";
    }

    /** @return the folder whose jars are loaded as plugins ({@code ~/.freeXmlToolkit/plugins}, or {@code -Dfxt.plugins.dir}) */
    public static Path pluginsFolder() {
        String configured = System.getProperty("fxt.plugins.dir");
        return configured != null && !configured.isBlank() ? Path.of(configured)
                : Path.of(System.getProperty("user.home"), ".freeXmlToolkit", "plugins");
    }

    /** Loads the plugins on first use (the application loads them at start; tools and tests on demand). */
    private void ensureLoaded() {
        if (!loaded) {
            loadAll();
        }
    }

    /** Loads all plugins once (later calls do nothing). */
    public synchronized void loadAll() {
        if (loaded) {
            return;
        }
        loaded = true;
        Set<String> ids = new HashSet<>();
        try {
            for (FxtPlugin plugin : ServiceLoader.load(FxtPlugin.class, PluginManager.class.getClassLoader())) {
                add(plugin, Origin.BUILT_IN, null, ids);
            }
        } catch (ServiceConfigurationError e) {
            logger.warn("A built-in plugin could not be loaded: {}", e.getMessage());
        }
        if (AdminPolicy.current().externalPluginsAllowed()) {
            loadFolder(pluginsFolder(), ids);
        } else {
            logger.info("Plugins from {} are disabled by the administrator policy", pluginsFolder());
        }
        logger.info("Plugins: {}", plugins.stream().map(p -> p.id() + "=" + p.state()).toList());
    }

    private void loadFolder(Path folder, Set<String> ids) {
        if (!Files.isDirectory(folder)) {
            return;
        }
        List<Path> jars = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.jar")) {
            stream.forEach(jars::add);
        } catch (IOException e) {
            logger.warn("Cannot list the plugins folder {}: {}", folder, e.getMessage());
            return;
        }
        jars.sort(null);
        for (Path jar : jars) {
            try {
                // Never closed: the plugin's classes are used for the whole session.
                URLClassLoader loader = new URLClassLoader("plugin:" + jar.getFileName(), // NOPMD - a plugin class loader lives as long as the application
                        new URL[] {jar.toUri().toURL()}, PluginManager.class.getClassLoader());
                boolean any = false;
                for (FxtPlugin plugin : ServiceLoader.load(FxtPlugin.class, loader)) {
                    if (plugin.getClass().getClassLoader() == loader) { // not a built-in one seen again
                        add(plugin, Origin.EXTERNAL, jar, ids);
                        any = true;
                    }
                }
                if (!any) {
                    plugins.add(new PluginInfo(jar.getFileName().toString(), jar.getFileName().toString(), "", "",
                            Origin.EXTERNAL, jar, State.FAILED,
                            "No extension found in the jar (META-INF/services/" + FxtPlugin.class.getName() + " is missing)."));
                }
            } catch (IOException | ServiceConfigurationError | LinkageError e) {
                logger.warn("Plugin jar {} could not be loaded", jar, e);
                plugins.add(new PluginInfo(jar.getFileName().toString(), jar.getFileName().toString(), "", "",
                        Origin.EXTERNAL, jar, State.FAILED, String.valueOf(e.getMessage())));
            }
        }
    }

    /** Registers one plugin (its contributions are kept only when {@code register} completes). */
    private void add(FxtPlugin plugin, Origin origin, Path jar, Set<String> ids) {
        String id;
        String name;
        String version;
        String description;
        boolean onByDefault;
        try {
            id = plugin.id();
            name = plugin.name();
            version = plugin.version();
            description = plugin.description();
            onByDefault = plugin.enabledByDefault();
        } catch (RuntimeException | LinkageError e) {
            plugins.add(new PluginInfo(plugin.getClass().getName(), plugin.getClass().getSimpleName(), "", "", origin,
                    jar, State.FAILED, String.valueOf(e.getMessage())));
            return;
        }
        if (id == null || id.isBlank() || !ids.add(id.toLowerCase(Locale.ROOT))) {
            plugins.add(new PluginInfo(String.valueOf(id), name, version, description, origin, jar, State.FAILED,
                    id == null || id.isBlank() ? "The extension has no id." : "Another extension has the id " + id + "."));
            return;
        }
        String enabled = setting(enabledKey(id));
        if (enabled == null || enabled.isBlank() ? !onByDefault : "false".equalsIgnoreCase(enabled)) {
            plugins.add(new PluginInfo(id, name, version, description, origin, jar, State.DISABLED, null));
            disabled.put(id, plugin);
            return;
        }
        Collector collector = new Collector(id);
        try {
            plugin.register(collector);
        } catch (RuntimeException | LinkageError e) {
            logger.warn("Plugin {} failed to register", id, e);
            plugins.add(new PluginInfo(id, name, version, description, origin, jar, State.FAILED,
                    String.valueOf(e.getMessage())));
            return;
        }
        activities.addAll(collector.activities);
        menuItems.addAll(collector.menuItems);
        validators.addAll(collector.validators);
        aiTools.addAll(collector.aiTools);
        describers.addAll(collector.describers);
        startupTasks.addAll(collector.startupTasks);
        documentListeners.addAll(collector.documentListeners);
        documentBadges.addAll(collector.documentBadges);
        spreadsheetOpeners.addAll(collector.spreadsheetOpeners);
        problemActions.addAll(collector.problemActions);
        stylesheets.addAll(collector.stylesheets);
        if (!collector.schemas.isEmpty()) {
            schemas.addAll(collector.schemas);
            applySchemas();
        }
        active.put(id, plugin);
        plugins.add(new PluginInfo(id, name, version, description, origin, jar, State.ACTIVE, null));
    }

    /** Hands the plugins' schemas to the Schema Library. */
    private void applySchemas() {
        List<org.fxt.freexmltoolkit.domain.SchemaLibraryEntry> entries = new ArrayList<>();
        for (PluginSchema schema : schemas) {
            entries.add(new org.fxt.freexmltoolkit.domain.SchemaLibraryEntry("plugin", schema.namespace(),
                    schema.location(), org.fxt.freexmltoolkit.domain.SchemaKind.XSD,
                    org.fxt.freexmltoolkit.domain.EntrySource.PLUGIN, true, schema.description(), schema.rootElement()));
        }
        try {
            org.fxt.freexmltoolkit.service.SchemaLibraryServiceImpl.shared().setPluginEntries(entries);
        } catch (RuntimeException | LinkageError e) {
            logger.debug("No Schema Library for plugin schemas: {}", e.getMessage());
        }
    }

    public List<PluginSchema> schemas() {
        ensureLoaded();
        return List.copyOf(schemas);
    }

    private static String setting(String key) {
        try {
            return ServiceRegistry.get(PropertiesService.class).get(key);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---- switched-off plugins that recognise a document ---------------------------------------

    /** The setting that records that a switched-off plugin was offered once. */
    public static String hintShownKey(String pluginId) {
        return "plugin." + pluginId + ".hintShown";
    }

    /**
     * @return the switched-off plugins that recognise the document ({@link FxtPlugin#recognises}), were not
     * offered before and may be switched on (not locked by the administrator)
     */
    public List<PluginInfo> offersFor(String content) {
        ensureLoaded();
        if (content == null || content.isEmpty()) {
            return List.of();
        }
        List<PluginInfo> offers = new ArrayList<>();
        for (PluginInfo info : List.copyOf(plugins)) {
            FxtPlugin plugin = disabled.get(info.id());
            if (plugin == null || info.state() != State.DISABLED || Boolean.parseBoolean(setting(hintShownKey(info.id())))
                    || AdminPolicy.current().isLocked(enabledKey(info.id()))) {
                continue;
            }
            try {
                if (plugin.recognises(content)) {
                    offers.add(info);
                }
            } catch (RuntimeException | LinkageError e) {
                logger.debug("Plugin {} could not look at a document: {}", info.id(), e.getMessage());
            }
        }
        return offers;
    }

    // ---- what the plugins contributed --------------------------------------------------------

    public List<PluginInfo> plugins() {
        ensureLoaded();
        return List.copyOf(plugins);
    }

    public List<PluginActivity> activities() {
        ensureLoaded();
        return List.copyOf(activities);
    }

    public List<PluginMenuItem> menuItems() {
        ensureLoaded();
        return List.copyOf(menuItems);
    }

    public List<DocumentValidator> validators() {
        ensureLoaded();
        return List.copyOf(validators);
    }

    /** The tools for AI agents the active plugins registered (also those not {@link PluginAiTool#available()}). */
    public List<PluginAiTool> aiTools() {
        ensureLoaded();
        return List.copyOf(aiTools);
    }

    public List<Runnable> startupTasks() {
        ensureLoaded();
        return List.copyOf(startupTasks);
    }

    public List<DocumentListener> documentListeners() {
        ensureLoaded();
        return List.copyOf(documentListeners);
    }

    /** @return the plugins' own ways to open an Excel workbook */
    public List<SpreadsheetOpener> spreadsheetOpeners() {
        ensureLoaded();
        return List.copyOf(spreadsheetOpeners);
    }

    /** @return the plugins' status-bar marks for documents */
    public List<DocumentBadge> documentBadges() {
        ensureLoaded();
        return List.copyOf(documentBadges);
    }

    /**
     * The marks of the active document; a failing badge is skipped (and logged).
     *
     * @return the badges in plugin order, empty when none applies
     */
    public List<DocumentBadge.Badge> badgesFor(java.nio.file.Path path, String content) {
        List<DocumentBadge.Badge> result = new ArrayList<>();
        if (content == null) {
            return result;
        }
        for (DocumentBadge badge : documentBadges()) {
            try {
                DocumentBadge.Badge shown = badge.badgeFor(path, content);
                if (shown != null) {
                    result.add(shown);
                }
            } catch (RuntimeException | LinkageError e) {
                logger.warn("Plugin document badge failed", e);
            }
        }
        return result;
    }

    /**
     * The plugins' entries for a menu of the Problems panel; a failing action is skipped (and logged).
     *
     * @param problems the problem of the row, or the problems of a group
     * @return the entries in plugin order, empty when none applies
     */
    public List<ProblemAction.Entry> problemEntries(List<ProblemAction.Problem> problems) {
        List<ProblemAction.Entry> result = new ArrayList<>();
        if (problems == null || problems.isEmpty()) {
            return result;
        }
        ensureLoaded();
        for (ProblemAction action : problemActions) {
            try {
                List<ProblemAction.Entry> entries = action.entriesFor(List.copyOf(problems));
                if (entries != null) {
                    result.addAll(entries);
                }
            } catch (RuntimeException | LinkageError e) {
                logger.warn("Plugin problem action failed", e);
            }
        }
        return result;
    }

    /** @return whether any plugin describes elements (cheap check before building an element's info) */
    public boolean hasElementDescribers() {
        ensureLoaded();
        return !describers.isEmpty();
    }

    /**
     * The plugins' descriptions of an element; a failing describer is skipped (and logged).
     *
     * @return the descriptions in plugin order, empty when no plugin knows the element
     */
    public List<String> describe(ElementDescriber.ElementInfo element) {
        List<String> result = new ArrayList<>();
        if (element == null) {
            return result;
        }
        ensureLoaded();
        for (ElementDescriber describer : describers) {
            try {
                String text = describer.describe(element);
                if (text != null && !text.isBlank()) {
                    result.add(text.strip());
                }
            } catch (RuntimeException | LinkageError e) {
                logger.warn("Plugin element describer failed", e);
            }
        }
        return result;
    }

    public List<String> stylesheets() {
        ensureLoaded();
        return List.copyOf(stylesheets);
    }

    /**
     * A problem found by a plugin validator.
     *
     * @param source  the validator's name
     * @param problem the validator's problem (rule, category, subject), or {@code null}
     */
    public record ValidatorProblem(String source, String severity, int line, String message,
                                   DocumentValidator.Problem problem) {

        public ValidatorProblem(String source, String severity, int line, String message) {
            this(source, severity, line, message, null);
        }
    }

    /** Runs the validators that accept the document; a failing validator becomes one error. */
    /**
     * @return whether an active plugin checks a document: its validator takes it, or the plugin recognises it
     *         ({@link FxtPlugin#recognises}; FinDatEx checks from its panel, without a {@link DocumentValidator}).
     *         The plugin then checks the values with its own knowledge of the format (a FinDatEx template's
     *         fields), so generic guesses about them are left out.
     */
    public boolean hasValidatorFor(String content, String documentName) {
        ensureLoaded();
        for (FxtPlugin plugin : active.values()) {
            try {
                if (plugin.recognises(content)) {
                    return true;
                }
            } catch (RuntimeException | LinkageError e) {
                // a failing plugin recognises nothing
            }
        }
        for (DocumentValidator validator : validators) {
            try {
                if (validator.accepts(content, documentName)) {
                    return true;
                }
            } catch (RuntimeException | LinkageError e) {
                // a failing validator takes nothing
            }
        }
        return false;
    }

    public List<ValidatorProblem> validate(String content, String documentName) {
        ensureLoaded();
        List<ValidatorProblem> problems = new ArrayList<>();
        for (DocumentValidator validator : validators) {
            String source;
            try {
                source = validator.name();
                if (!validator.accepts(content, documentName)) {
                    continue;
                }
            } catch (RuntimeException | LinkageError e) {
                continue;
            }
            try {
                for (DocumentValidator.Problem p : validator.validate(content, documentName)) {
                    problems.add(new ValidatorProblem(source, p.severity() == null ? "error" : p.severity(),
                            Math.max(0, p.line()), p.message(), p));
                }
            } catch (RuntimeException | LinkageError e) {
                logger.warn("Validator {} failed", source, e);
                problems.add(new ValidatorProblem(source, "error", 0, "The check could not run: " + e.getMessage()));
            }
        }
        return problems;
    }

    // ---- tests ---------------------------------------------------------------------------------

    /** Test hook: registers a plugin as if found on the class path (also before {@link #loadAll()}). */
    public synchronized void registerForTesting(FxtPlugin plugin) {
        Set<String> ids = new HashSet<>();
        plugins.forEach(p -> ids.add(p.id().toLowerCase(Locale.ROOT)));
        add(plugin, Origin.BUILT_IN, null, ids);
    }

    /** Test hook: forgets everything; the next {@link #loadAll()} loads again. */
    public synchronized void resetForTesting() {
        plugins.clear();
        disabled.clear();
        active.clear();
        activities.clear();
        menuItems.clear();
        validators.clear();
        aiTools.clear();
        describers.clear();
        startupTasks.clear();
        documentListeners.clear();
        documentBadges.clear();
        spreadsheetOpeners.clear();
        problemActions.clear();
        stylesheets.clear();
        if (!schemas.isEmpty()) {
            schemas.clear();
            applySchemas();
        }
        loaded = false;
    }

    /** Test hook: loads the jars of a folder (as {@link #loadAll()} does for the plugins folder). */
    synchronized void loadFolderForTesting(Path folder) {
        Set<String> ids = new HashSet<>();
        plugins.forEach(p -> ids.add(p.id().toLowerCase(Locale.ROOT)));
        loadFolder(folder, ids);
    }

    /** The start of the names of a plugin's AI tools: its id in lower case, other characters as {@code _}. */
    public static String toolPrefix(String pluginId) {
        return pluginId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "_") + "_";
    }

    /** Collects one plugin's contributions until its {@code register} has completed. */
    private static final class Collector implements PluginContext {
        private final String pluginId;
        final List<PluginActivity> activities = new ArrayList<>();
        final List<PluginMenuItem> menuItems = new ArrayList<>();
        final List<DocumentValidator> validators = new ArrayList<>();
        final List<PluginAiTool> aiTools = new ArrayList<>();
        final List<ElementDescriber> describers = new ArrayList<>();
        final List<Runnable> startupTasks = new ArrayList<>();
        final List<DocumentListener> documentListeners = new ArrayList<>();
        final List<DocumentBadge> documentBadges = new ArrayList<>();
        final List<SpreadsheetOpener> spreadsheetOpeners = new ArrayList<>();
        final List<ProblemAction> problemActions = new ArrayList<>();
        final List<String> stylesheets = new ArrayList<>();
        final List<PluginSchema> schemas = new ArrayList<>();

        Collector(String pluginId) {
            this.pluginId = pluginId;
        }

        @Override public String pluginId() { return pluginId; }
        @Override public void addActivity(PluginActivity activity) { activities.add(activity); }
        @Override public void addMenuItem(PluginMenuItem item) { menuItems.add(item); }
        @Override public void addValidator(DocumentValidator validator) { validators.add(validator); }
        @Override public void addElementDescriber(ElementDescriber describer) { describers.add(describer); }
        @Override public void addStartupTask(Runnable task) { startupTasks.add(task); }
        @Override public void addDocumentListener(DocumentListener listener) { documentListeners.add(listener); }
        @Override public void addDocumentBadge(DocumentBadge badge) { documentBadges.add(badge); }
        @Override public void addSpreadsheetOpener(SpreadsheetOpener opener) { spreadsheetOpeners.add(opener); }
        @Override public void addProblemAction(ProblemAction action) { problemActions.add(action); }
        @Override public void addStylesheet(String url) { stylesheets.add(url); }

        @Override
        public void addAiTool(PluginAiTool tool) {
            String prefix = toolPrefix(pluginId);
            String name = tool.name();
            if (name == null || !name.startsWith(prefix) || !name.matches("[a-z][a-z0-9_]*")) {
                throw new IllegalArgumentException("AI tool " + name + ": the name must be " + prefix
                        + "<snake_case>");
            }
            if (!tool.readOnly()) {
                throw new IllegalArgumentException("AI tool " + name + ": plugins may add read-only tools only");
            }
            checkDocumentInputs(tool);
            aiTools.add(tool);
        }
        /** Document input names are snake_case and not declared by the plugin's own schema. */
        private static void checkDocumentInputs(PluginAiTool tool) {
            java.util.List<String> inputs = tool.documentInputs();
            if (inputs.isEmpty()) {
                return;
            }
            com.google.gson.JsonObject properties;
            try {
                com.google.gson.JsonElement p = com.google.gson.JsonParser.parseString(tool.inputSchema())
                        .getAsJsonObject().get("properties");
                properties = p != null && p.isJsonObject() ? p.getAsJsonObject() : new com.google.gson.JsonObject();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("AI tool " + tool.name() + ": the input schema is not a JSON object", e);
            }
            for (String input : inputs) {
                if (input == null || !input.matches("[a-z][a-z0-9_]*")) {
                    throw new IllegalArgumentException("AI tool " + tool.name() + ": document input " + input
                            + " must be snake_case");
                }
                for (String arg : java.util.List.of(input, input + "_path", input + "_content")) {
                    if (properties.has(arg)) {
                        throw new IllegalArgumentException("AI tool " + tool.name() + ": " + arg
                                + " is added by the application for the document input " + input);
                    }
                }
            }
        }

        @Override public void addSchema(PluginSchema schema) { schemas.add(schema); }
        @Override public <T> T service(Class<T> type) { return ServiceRegistry.get(type); }
    }
}
