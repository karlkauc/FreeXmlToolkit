package org.fxt.freexmltoolkit.controls.shell.editor;


import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.theme.Workflow;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.plugin.FxtPlugin;
import org.fxt.freexmltoolkit.plugin.PluginActivity;
import org.fxt.freexmltoolkit.plugin.PluginContext;
import org.fxt.freexmltoolkit.plugin.PluginMenuItem;
import org.fxt.freexmltoolkit.plugin.PluginUi;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.ai.context.DomainKnowledge;
import org.fxt.freexmltoolkit.service.fundsxml.FundsXmlCache;
import org.fxt.freexmltoolkit.service.fundsxml.FundsXmlExtensionService;
import org.fxt.freexmltoolkit.service.fundsxml.FundsXmlPropertyKeys;
import org.fxt.freexmltoolkit.service.fundsxml.FundsXmlStartupSync;
import org.fxt.freexmltoolkit.service.fundsxml.FundsXmlUpdateChecker;
import org.fxt.freexmltoolkit.service.fundsxml.knowledge.FundsXmlContextKnowledge;
import org.fxt.freexmltoolkit.service.fundsxml.knowledge.FundsXmlKnowledgeStore;
import org.fxt.freexmltoolkit.service.fundsxml.knowledge.FundsXmlKnowledgeTools;
import org.fxt.freexmltoolkit.util.ProjectLinks;

/**
 * The FundsXML extension as a plugin — the reference for the plugin API: the FundsXML activity
 * (shown while the extension is enabled), the Help menu links, the startup sync of the schema
 * content, and the one-time hint when a FundsXML document is opened while the extension is off.
 * Registered in {@code META-INF/services/org.fxt.freexmltoolkit.plugin.FxtPlugin}.
 */
public final class FundsXmlPlugin implements FxtPlugin {

    private static final Logger logger = LogManager.getLogger(FundsXmlPlugin.class);

    /** The plugin's and the activity's id. */
    public static final String ID = "fundsxml";

    /** Fetches the content after the hint turned the extension on; replaceable in tests. */
    private static volatile Consumer<String> contentFetcher = FundsXmlPlugin::fetchContent;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "FundsXML";
    }

    @Override
    public String description() {
        return "FundsXML schemas, examples and tools for fund data (activity, Help links, schema updates).";
    }

    @Override
    public void register(PluginContext context) {
        context.addActivity(new PluginActivity(ID, "FundsXML", "bi-file-earmark-code", Workflow.FUNDSXML,
                ui -> new FundsXmlPanel(ui.editorHost()), FundsXmlRunner::isEnabled));
        context.addMenuItem(new PluginMenuItem(PluginMenuItem.Menu.HELP, "fundsxml-site", "FundsXML Website",
                "bi-globe", ui -> ProjectLinks.openInBrowser(ProjectLinks.FUNDSXML_SITE_URL), FundsXmlRunner::isEnabled));
        context.addMenuItem(new PluginMenuItem(PluginMenuItem.Menu.HELP, "fundsxml-docs", "FundsXML Schema Docs",
                "bi-file-earmark-text", ui -> ProjectLinks.openInBrowser(ProjectLinks.FUNDSXML_SCHEMA_DOCS_URL),
                FundsXmlRunner::isEnabled));
        context.addStartupTask(FundsXmlPlugin::startupSync);
        context.addStartupTask(FundsXmlPlugin::registerSnippets);
        context.addValidator(new DataQualityValidator());
        new FundsXmlKnowledgeTools(FundsXmlKnowledgeStore.getInstance(), FundsXmlPlugin::activeSchemaVersion,
                FundsXmlRunner::isEnabled).tools().forEach(context::addAiTool);
        context.addDocumentBadge(FundsXmlPlugin::badgeFor);
        context.addDocumentListener((ui, path, content) -> {
            if (FundsXmlHint.shouldOffer(content)) {
                showHint(ui);
            }
        });
    }

    /** The knowledge pack for the AI actions of the editor; empty for other documents or while the extension is off. */
    public static DomainKnowledge.Source contextKnowledge() {
        return FundsXmlContextKnowledge.source(FundsXmlKnowledgeStore.getInstance(), FundsXmlPlugin::activeSchemaVersion,
                FundsXmlRunner::isEnabled);
    }

    /**
     * The status-bar mark of a FundsXML document while the extension is on: the document has been
     * recognised and the data-quality checks run with its validation. A click opens the FundsXML panel.
     */
    static org.fxt.freexmltoolkit.plugin.DocumentBadge.Badge badgeFor(java.nio.file.Path path, String content) {
        if (!FundsXmlRunner.isEnabled()
                || !org.fxt.freexmltoolkit.service.fundsxml.FundsXmlDataQuality.isFundsXml(content)) {
            return null;
        }
        return new org.fxt.freexmltoolkit.plugin.DocumentBadge.Badge(
                org.fxt.freexmltoolkit.i18n.I18n.t("FundsXmlPlugin.badge"), "bi-patch-check",
                org.fxt.freexmltoolkit.i18n.I18n.t("FundsXmlPlugin.badge-tooltip"), Workflow.FUNDSXML,
                ui -> ui.showActivity(ID));
    }

    /** Shows the one-time hint above the editor (UX plan 5.5). */
    public static void showHint(PluginUi ui) {
        FundsXmlHint.markShown();
        ui.showEditorBar(new FundsXmlHintBar(() -> enableFromHint(ui), () -> { }));
    }

    /**
     * "Enable FundsXML extensions" in the hint: the same as ticking the box in Settings and saving it —
     * the flag is stored, the rail gets its FundsXML button and the content is fetched.
     */
    static void enableFromHint(PluginUi ui) {
        try {
            ServiceRegistry.get(PropertiesService.class).set(FundsXmlPropertyKeys.ENABLED, "true");
        } catch (RuntimeException e) {
            logger.warn("Could not enable the FundsXML extension: {}", e.getMessage());
            return;
        }
        ui.refreshContributions();
        contentFetcher.accept("hint-enable");
    }

    /** Adds the data-quality checks and analysis queries as snippets while the extension is on. */
    static void registerSnippets() {
        if (FundsXmlRunner.isEnabled()) {
            try {
                org.fxt.freexmltoolkit.service.fundsxml.FundsXmlDataQuality.registerSnippets(
                        org.fxt.freexmltoolkit.service.XPathSnippetRepository.getInstance());
            } catch (RuntimeException e) {
                logger.warn("FundsXML snippets not registered: {}", e.getMessage());
            }
        }
    }

    /** The data-quality checks as a validator of FundsXML documents (while the extension is on). */
    static final class DataQualityValidator implements org.fxt.freexmltoolkit.plugin.DocumentValidator {
        @Override
        public String name() {
            return "FundsXML DQ";
        }

        @Override
        public boolean accepts(String content, String documentName) {
            return FundsXmlRunner.isEnabled()
                    && org.fxt.freexmltoolkit.service.fundsxml.FundsXmlDataQuality.isFundsXml(content);
        }

        @Override
        public java.util.List<Problem> validate(String content, String documentName) {
            java.util.List<Problem> problems = new java.util.ArrayList<>();
            for (var result : org.fxt.freexmltoolkit.service.fundsxml.FundsXmlDataQuality.run(content)) {
                String check = result.check().name.replaceFirst("^DQ: ", "");
                if (result.error() != null) {
                    problems.add(new Problem("error", 0, check + ": the check could not run (" + result.error() + ")"));
                }
                for (int i = 0; i < result.findings().size(); i++) {
                    problems.add(new Problem(result.check().severity(), result.lineOf(i),
                            check + ": " + result.findings().get(i)));
                }
            }
            return problems;
        }
    }

    /** Downloads the FundsXML content (or registers the cached one) after the extension was turned on. */
    public static void fetchContent(String trigger) {
        registerSnippets();
        var coordinator = FundsXmlDownloadCoordinator.getInstance();
        if (FundsXmlExtensionService.getInstance().isCacheEmpty()) {
            coordinator.startBackgroundDownload(trigger);
        } else {
            coordinator.runRegisterOnly();
        }
    }

    /** Test seam: replaces the content download started by the hint. */
    public static void setContentFetcherForTesting(Consumer<String> fetcher) {
        contentFetcher = fetcher == null ? FundsXmlPlugin::fetchContent : fetcher;
    }

    /**
     * Startup sync: downloads missing content, installs updates in the background, or just
     * re-registers cached content — silently (log + toast, never a dialog). Runs on a background
     * thread, where the blocking GitHub call inside {@code determineAction()} is acceptable.
     */
    static void startupSync() {
        try {
            PropertiesService props = ServiceRegistry.get(PropertiesService.class);
            var service = ServiceRegistry.get(FundsXmlExtensionService.class);
            var checker = new FundsXmlUpdateChecker(props, service, FundsXmlCache.getInstance());
            var sync = new FundsXmlStartupSync(props::loadProperties, service, checker);
            FundsXmlStartupSync.Action action = sync.determineAction();
            dispatch(action, FundsXmlDownloadCoordinator.getInstance());
            if (action == FundsXmlStartupSync.Action.REGISTER_ONLY) { // a download fetches the packs itself
                updateKnowledge(props);
            }
        } catch (Throwable t) {
            logger.warn("FundsXML startup sync failed: {}", t.getMessage());
        }
    }

    /**
     * Fetches the knowledge packs of the installed schema versions for the AI tools when one is missing, or
     * weekly while the periodic update check is on.
     */
    static void updateKnowledge(PropertiesService props) {
        var store = FundsXmlKnowledgeStore.getInstance();
        var versions = FundsXmlRunner.installedVersions();
        boolean refresh = Boolean.parseBoolean(props.loadProperties()
                .getProperty(FundsXmlPropertyKeys.UPDATE_CHECK_ENABLED, "true"));
        if (!store.updateDue(versions, refresh)) {
            return;
        }
        try {
            store.update(new org.fxt.freexmltoolkit.service.fundsxml.GitHubReleaseClient(), versions);
        } catch (java.io.IOException | RuntimeException e) {
            logger.info("FundsXML knowledge packs not updated: {}", e.getMessage());
        }
    }

    /**
     * The FundsXML schema version chosen in the application, or {@code null}. Read from the cache's
     * {@code metadata.json} directly: {@code FundsXmlCache} would create its folders, and a tool call writes nothing.
     */
    static String activeSchemaVersion() {
        java.nio.file.Path metadata = FundsXmlKnowledgeStore.getInstance().dir().getParent().resolve("metadata.json");
        try {
            if (!java.nio.file.Files.isRegularFile(metadata)) {
                return null;
            }
            var json = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(metadata))
                    .getAsJsonObject().get("activeSchemaVersion");
            return json == null || json.isJsonNull() ? null : json.getAsString();
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }

    /** Maps a startup-sync decision onto coordinator work. */
    public static void dispatch(FundsXmlStartupSync.Action action, FundsXmlDownloadCoordinator coordinator) {
        switch (action) {
            case DOWNLOAD_INITIAL, DOWNLOAD_UPDATE -> coordinator.startBackgroundDownload("startup");
            case REGISTER_ONLY -> coordinator.runRegisterOnly();
            // Even with the feature off, stale seeded entries must be cleaned up.
            case NONE -> coordinator.runCleanupOnly();
            default -> { }
        }
    }
}
