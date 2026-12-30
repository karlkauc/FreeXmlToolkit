package org.fxt.freexmltoolkit.controls.shell.editor.ai;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorFileType;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.FundsXmlPlugin;
import org.fxt.freexmltoolkit.controls.shell.editor.OpenDocument;
import org.fxt.freexmltoolkit.controls.shell.editor.ProblemGroups;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationRunner;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.SandboxedQuery;
import org.fxt.freexmltoolkit.service.ai.AiSettings;
import org.fxt.freexmltoolkit.controls.shell.FileWork;
import org.fxt.freexmltoolkit.controls.shell.editor.TextEncoding;
import org.fxt.freexmltoolkit.service.SchematronRule;
import org.fxt.freexmltoolkit.service.ai.agent.CandidateExtractor;
import org.fxt.freexmltoolkit.service.ai.agent.CodeFixVerifier;
import org.fxt.freexmltoolkit.service.ai.agent.FixVerifier;
import org.fxt.freexmltoolkit.service.ai.agent.GroupFixVerifier;
import org.fxt.freexmltoolkit.service.ai.agent.ProblemFixVerifier;
import org.fxt.freexmltoolkit.service.ai.agent.QueryVerifier;
import org.fxt.freexmltoolkit.service.ai.agent.SchematronRuleVerifier;
import org.fxt.freexmltoolkit.service.ai.agent.VerifiedGeneration;
import org.fxt.freexmltoolkit.service.ai.agent.Verifier;
import org.fxt.freexmltoolkit.service.ai.agent.XsltVerifier;
import org.fxt.freexmltoolkit.service.ai.context.AiContext;
import org.fxt.freexmltoolkit.service.ai.context.ContextBudget;
import org.fxt.freexmltoolkit.service.ai.context.ContextBuilder;
import org.fxt.freexmltoolkit.service.ai.context.DataLevel;
import org.fxt.freexmltoolkit.service.ai.context.ValidationProblemFacts;
import org.fxt.freexmltoolkit.service.ai.provider.ChatProvider;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderConfig;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderException;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderSecrets;
import org.fxt.freexmltoolkit.service.ai.provider.ProviderStore;
import org.fxt.freexmltoolkit.service.ai.provider.Providers;
import org.fxt.freexmltoolkit.service.ai.tool.ToolContext;
import org.fxt.freexmltoolkit.service.project.FxtProject;
import org.fxt.freexmltoolkit.service.project.ProjectService;
import org.fxt.freexmltoolkit.service.xmledit.EditPlan;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * The AI actions of the editor (Phase 2): explain or fix a validation problem, a question → XPath / XQuery for the
 * Query Console, and a stylesheet from a source and a target sample (or a revision of the chosen stylesheet). Each
 * action is an {@link AiConversation}: build the request within the data level (background) → ask for consent / show
 * the request (FX) → generate, verify, repair (background) → show the proposal in the {@link AiProposalView} (FX);
 * follow-ups in the panel continue it. Nothing is applied without the user; nothing is written to disk.
 */
public final class AiActions {

    /** Repair rounds after the first answer (D8). */
    static final int MAX_REPAIRS = 3;

    private AiActions() {
    }

    // ---------------------------------------------------------------- entry points

    /**
     * Explain / Fix with AI for a problem row's menu; empty when AI is not available. A fix is a change at an XPath,
     * so only documents of the XML family offer it.
     */
    public static List<MenuItem> problemItems(EditorHost host, ValidationProblem problem) {
        if (!AiState.available() || problem == null || problem.line() <= 0) {
            return List.of();
        }
        MenuItem explain = item("problems-ctx-ai-explain", I18n.t("AiActions.explain"), "bi-chat-left-text",
                () -> explainProblem(host, problem));
        if (!host.getActiveDocument().map(d -> d.getFileType().isXmlFamily()).orElse(false)) {
            return List.of(new SeparatorMenuItem(), explain);
        }
        MenuItem fix = item("problems-ctx-ai-fix", I18n.t("AiActions.fix"), "bi-stars", () -> fixProblem(host, problem));
        return List.of(new SeparatorMenuItem(), explain, fix);
    }

    /** Most problems one change is proposed for. */
    static final int MAX_GROUP = 5_000;

    /**
     * Fix group with AI for the menu of a group of problems: only for problems of one kind that a validation of an XML
     * document reported, because the same validation has to confirm that all are gone.
     */
    public static List<MenuItem> groupItems(EditorHost host, List<ValidationProblem> problems) {
        EditorFileType type = host.getActiveDocument().map(OpenDocument::getFileType).orElse(null);
        if (!AiState.available() || problems.size() < 2 || type == null || !type.isXmlFamily()
                || type == EditorFileType.XSLT || type == EditorFileType.SCHEMATRON) {
            return List.of();
        }
        String kind = ProblemGroups.ruleKey(problems.getFirst());
        boolean validated = problems.stream().allMatch(p -> p.line() > 0 && kind.equals(ProblemGroups.ruleKey(p))
                && ("XSD".equals(p.source()) || "Schematron".equals(p.source())));
        if (!validated) {
            return List.of();
        }
        boolean tooMany = problems.size() > MAX_GROUP;
        MenuItem fix = item("problems-group-ai-fix", tooMany ? I18n.t("AiActions.fixGroup.tooMany", MAX_GROUP)
                : I18n.t("AiActions.fixGroup"), "bi-stars", () -> fixGroup(host, problems));
        fix.setDisable(tooMany);
        return List.of(new SeparatorMenuItem(), fix);
    }

    private static MenuItem item(String id, String text, String icon, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setId(id);
        IconifyIcon graphic = new IconifyIcon(icon);
        graphic.setIconSize(16);
        item.setGraphic(graphic);
        item.setOnAction(e -> action.run());
        return item;
    }

    /** A short explanation of the problem (no verifier: the answer is text); follow-up questions continue it. */
    public static void explainProblem(EditorHost host, ValidationProblem problem) {
        Snapshot snapshot = Snapshot.of(host);
        if (snapshot == null) {
            return;
        }
        File schematron = host.getActiveSchematron();
        start(host, "explain", I18n.t("AiActions.explain.heading"), snapshot, (builder, schema) -> builder.forProblem(
                snapshot.text, schema, path(schematron), facts(problem), false), null, null, (conversation, outcome) ->
                conversation.view().show(new AiProposalView.Proposal(outcome.answer(), null, null, outcome.answer(),
                        null, null, null, null), outcome.status() == VerifiedGeneration.Status.VERIFIED
                        ? withTruncation(I18n.t("AiActions.explained"), outcome) : statusOf(conversation, outcome)), List.of(),
                null);
    }

    /**
     * A verified fix of the problem, applied as one undo step on request; follow-ups refine the fix. An error the
     * check while typing found in a stylesheet or a Schematron is verified by that check, any other by validation.
     */
    public static void fixProblem(EditorHost host, ValidationProblem problem) {
        Snapshot snapshot = Snapshot.of(host);
        if (snapshot == null) {
            return;
        }
        FixVerifier[] verifier = new FixVerifier[1];
        File schematron = host.getActiveSchematron();
        ValidationProblemFacts facts = facts(problem);
        EditorFileType code = codeCheckedBy(snapshot, problem);
        Map<String, String> modules = code == EditorFileType.XSLT ? host.openStylesheetTexts() : Map.of();
        ContextFactory request = code == null
                ? (builder, schema) -> builder.forProblem(snapshot.text, schema, path(schematron), facts, true)
                : (builder, schema) -> {
                    if (!builder.level().allows(DataLevel.EXCERPTS)) {
                        throw new LevelTooLowException(I18n.t("AiActions.levelTooLow.code"));
                    }
                    return builder.forCodeProblem(snapshot.text, code == EditorFileType.XSLT ? "XSLT stylesheet"
                            : "Schematron schema", facts);
                };
        start(host, "fix_problem", I18n.t("AiActions.fix.heading"), snapshot, request,
                CandidateExtractor.json(), (context, schema) -> verifier[0] = code == EditorFileType.XSLT
                        ? CodeFixVerifier.xslt(snapshot.text, facts, snapshot.uri(), modules, context.limits())
                        : code == EditorFileType.SCHEMATRON
                        ? CodeFixVerifier.schematron(snapshot.text, facts, snapshot.path(), context.limits())
                        : new ProblemFixVerifier(snapshot.text, facts, schema, path(schematron), context),
                (conversation, outcome) -> {
                    AiProposalView view = conversation.view();
                    EditPlan plan = outcome.candidate() == null ? null : verifier[0].planFor(outcome.candidate());
                    if (plan == null) {
                        view.show(new AiProposalView.Proposal(outcome.answer(), outcome.verification(), null, null, null,
                                null, null, null), statusOf(conversation, outcome));
                        return;
                    }
                    String after = plan.applyTo(snapshot.text);
                    AiProposalView.Proposal proposal = new AiProposalView.Proposal(outcome.answer(),
                            outcome.verification(), AiProposalView.diff(window(snapshot.text, plan, 0),
                            window(after, plan, after.length() - snapshot.text.length())), after,
                            I18n.t("AiActions.applyFix"), () -> {
                                host.replaceActiveTextRegion(plan.minStart(), plan.maxEnd(), plan.mergedRegion(snapshot.text));
                                host.getQuickFixController().fixApplied();
                            }, () -> snapshot.staleReason(host), null);
                    view.show(proposal, statusOf(conversation, outcome));
                }, java.util.Arrays.asList(schematron), // its folder may be read too, else the check is refused
                conversation -> conversation.setFollowUpBlocker(() -> snapshot.staleReason(host)));
    }

    /** One verified change for all problems of a group, applied as one undo step on request. */
    public static void fixGroup(EditorHost host, List<ValidationProblem> problems) {
        Snapshot snapshot = Snapshot.of(host);
        if (snapshot == null) {
            return;
        }
        GroupFixVerifier[] verifier = new GroupFixVerifier[1];
        File schematron = host.getActiveSchematron();
        List<ValidationProblemFacts> facts = problems.stream().map(AiActions::facts).toList();
        start(host, "fix_group", I18n.t("AiActions.fixGroup.heading", facts.size()), snapshot,
                (builder, schema) -> builder.forProblemGroup(snapshot.text, schema, path(schematron), facts),
                CandidateExtractor.json(), (context, schema) -> verifier[0] = new GroupFixVerifier(snapshot.text, facts,
                        schema, path(schematron), context),
                (conversation, outcome) -> {
                    EditPlan plan = outcome.candidate() == null ? null : verifier[0].planFor(outcome.candidate());
                    boolean applicable = plan != null;
                    conversation.view().show(new AiProposalView.Proposal(outcome.answer(), outcome.verification(),
                            applicable ? new AiChangeList(verifier[0].changesFor(outcome.candidate())) : null,
                            applicable ? plan.applyTo(snapshot.text) : null,
                            applicable ? I18n.t("AiActions.applyFix") : null, applicable ? () -> {
                                host.replaceActiveTextEdits(plan.edits());
                                host.getQuickFixController().fixApplied();
                            } : null, applicable ? () -> snapshot.staleReason(host) : null, null),
                            statusOf(conversation, outcome));
                }, java.util.Arrays.asList(schematron),
                conversation -> conversation.setFollowUpBlocker(() -> snapshot.staleReason(host)));
    }

    /** The language of a problem that its own check while typing reported, or {@code null} for a validation problem. */
    private static EditorFileType codeCheckedBy(Snapshot snapshot, ValidationProblem problem) {
        EditorFileType type = snapshot.document().getFileType();
        boolean own = type == EditorFileType.XSLT && "XSLT".equals(problem.source())
                || type == EditorFileType.SCHEMATRON && "Schematron".equals(problem.source());
        return own ? type : null;
    }

    /**
     * A question → an XPath expression or XQuery query for the active document; {@code place} puts the verified (or,
     * after confirmation, unverified) expression into the console's input.
     */
    public static void askQuery(EditorHost host, String question, boolean xquery, Consumer<String> place) {
        askQuery(host, question, xquery, null, () -> null, place);
    }

    /**
     * A question → an XPath expression or XQuery query for the active document. A non-blank {@code currentQuery} (the
     * console's input) is sent along and refined; {@code inputNow} reads the console's input later, so a follow-up in
     * the AI panel carries the user's own edits of an inserted query; {@code place} puts a result into the console.
     */
    public static void askQuery(EditorHost host, String question, boolean xquery, String currentQuery,
                                Supplier<String> inputNow, Consumer<String> place) {
        Snapshot snapshot = Snapshot.of(host);
        if (snapshot == null) {
            return;
        }
        start(host, xquery ? "ask_xquery" : "ask_xpath", I18n.t(xquery ? "AiActions.askXQuery.heading"
                : "AiActions.askXPath.heading"), snapshot,
                (builder, schema) -> {
                    if (builder.lacksSchema(schema)) {
                        throw new LevelTooLowException(I18n.t("AiActions.levelTooLow"));
                    }
                    return builder.forQuery(snapshot.text, schema, question, xquery, currentQuery);
                },
                xquery ? CandidateExtractor.xquery() : CandidateExtractor.xpath(),
                (context, schema) -> new QueryVerifier(xquery ? SandboxedQuery.Language.XQUERY
                        : SandboxedQuery.Language.XPATH, snapshot.text, snapshot.uri(), context),
                (conversation, outcome) -> {
                    String candidate = outcome.candidate();
                    conversation.view().show(new AiProposalView.Proposal(outcome.answer(), outcome.verification(),
                            candidate == null ? null : AiProposalView.code(candidate), candidate,
                            candidate == null ? null : I18n.t("AiActions.insertQuery"),
                            candidate == null ? null : () -> {
                                place.accept(candidate);
                                conversation.placed(candidate, inputNow);
                            }, null, null), statusOf(conversation, outcome));
                }, List.of(), conversation -> {
                    if (currentQuery != null && !currentQuery.isBlank()) {
                        conversation.placed(currentQuery, inputNow);
                    }
                });
    }

    /**
     * What the Generate Stylesheet dialog asks for.
     *
     * @param targetSample        a document with the wanted structure; may be blank when refining
     * @param currentStylesheet   the stylesheet to refine (text), or {@code null} for a new one
     * @param stylesheetName      its name for the panel
     * @param stylesheetDocument  the open tab holding it ({@code Apply to …} replaces its text), or {@code null}
     */
    public record StylesheetRequest(String source, String sourceName, File sourceFile, String targetSample,
                                    File targetSampleFile, File targetSchema, String notes, String version,
                                    String currentStylesheet, String stylesheetName, OpenDocument stylesheetDocument) {

        public StylesheetRequest(String source, String sourceName, File sourceFile, String targetSample,
                                 File targetSampleFile, File targetSchema, String notes, String version) {
            this(source, sourceName, sourceFile, targetSample, targetSampleFile, targetSchema, notes, version, null,
                    null, null);
        }

        /** Whether an existing stylesheet is refined. */
        public boolean refining() {
            return currentStylesheet != null && !currentStylesheet.isBlank();
        }
    }

    /**
     * A stylesheet that turns the source into a document like the target sample — or the chosen stylesheet revised as
     * the notes ask; offered as a new unsaved document or, when refining an open tab, applied to it as one undo step.
     */
    public static void generateStylesheet(EditorHost host, StylesheetRequest request) {
        Snapshot snapshot = new Snapshot(null, null, request.source(), request.sourceFile() == null ? null
                : request.sourceFile().toPath());
        OpenDocument target = request.refining() ? request.stylesheetDocument() : null;
        Supplier<String> targetText = target == null ? () -> null : () -> host.getDocumentText(target).orElse(null);
        start(host, "generate_xslt", I18n.t(request.refining() ? "AiActions.xsltRefine.heading"
                        : "AiActions.xslt.heading"), snapshot,
                (builder, schema) -> stylesheetContext(builder, request),
                CandidateExtractor.xslt(), (context, schema) -> new XsltVerifier(request.source(),
                        request.targetSample(), request.targetSchema() == null ? null : request.targetSchema().toPath(),
                        context),
                (conversation, outcome) -> {
                    String candidate = outcome.candidate();
                    Runnable open = candidate == null ? null : () -> {
                        OpenDocument opened = host.openGeneratedDocument(candidate, EditorFileType.XSLT,
                                I18n.t("AiActions.xslt.documentName"));
                        if (opened != null) {
                            conversation.placed(candidate, () -> host.getDocumentText(opened).orElse(null));
                        }
                    };
                    String baseline = conversation.artifactAtTurnStart();
                    boolean canApply = candidate != null && target != null;
                    Runnable apply = !canApply ? null : () -> {
                        if (host.replaceDocumentText(target, candidate)) {
                            conversation.placed(candidate, targetText);
                        }
                    };
                    Supplier<String> stale = !canApply ? null : () -> {
                        String now = targetText.get();
                        if (now == null) {
                            return I18n.t("AiActions.stale.stylesheetClosed");
                        }
                        return baseline != null && !now.equals(baseline) ? I18n.t("AiActions.stale.stylesheetChanged")
                                : null;
                    };
                    conversation.view().show(new AiProposalView.Proposal(outcome.answer(), outcome.verification(),
                            candidate == null ? null : AiProposalView.code(candidate), candidate,
                            canApply ? I18n.t("AiActions.applyToStylesheet", request.stylesheetName()) : null, apply,
                            stale, open), statusOf(conversation, outcome));
                    if (open != null && !request.refining() && conversation.turn() == 1
                            && outcome.status() == VerifiedGeneration.Status.VERIFIED) {
                        open.run();
                    }
                }, java.util.Arrays.asList(request.targetSampleFile(), request.targetSchema()), conversation -> {
                    if (target != null) {
                        conversation.placed(request.currentStylesheet(), targetText);
                    }
                });
    }

    /** At the level "Schema only" the schemas of source and target replace the documents, so both are needed. */
    private static AiContext stylesheetContext(ContextBuilder builder, StylesheetRequest request) {
        Path targetSchema = request.targetSchema() == null ? null : request.targetSchema().toPath();
        Path sourceSchema = null;
        if (!builder.level().allows(DataLevel.STRUCTURE)) {
            File folder = request.sourceFile() == null ? null : request.sourceFile().getParentFile();
            sourceSchema = ValidationRunner.declaredSchema(request.source(), folder).map(File::toPath).orElse(null);
            boolean hasSample = request.targetSample() != null && !request.targetSample().isBlank();
            if (!request.refining() && builder.lacksSchema(sourceSchema)
                    || hasSample && builder.lacksSchema(targetSchema)) {
                throw new LevelTooLowException(I18n.t("AiActions.levelTooLow.stylesheet"));
            }
        }
        return builder.forStylesheet(request.source(), sourceSchema, request.targetSample(), targetSchema,
                request.notes(), request.version(), request.currentStylesheet());
    }

    /** Schematron rule with AI…: asks for the rule, reads the chosen files and starts the action. */
    public static void askForSchematronRule(EditorHost host) {
        OpenDocument active = host.getActiveDocument().filter(d -> d.getFileType() == EditorFileType.XML).orElse(null);
        List<OpenDocument> schematrons = host.getOpenDocuments().stream()
                .filter(d -> d.getFileType() == EditorFileType.SCHEMATRON).toList();
        new SchematronRuleDialog(active, schematrons).showAndWait().ifPresent(input -> {
            String activeText = active == null ? null : host.getDocumentText(active).orElse(null);
            record Texts(String correct, String wrong) {
            }
            FileWork.run(null, () -> new Texts(input.correctFile() == null ? activeText : read(input.correctFile()),
                    input.wrongFile() == null ? null : read(input.wrongFile())), texts -> {
                        Path path = input.correctFile() != null ? input.correctFile().toPath() : active.getPath();
                        schematronRule(host, new SchematronRuleRequest(input.description(), texts.correct(), path,
                                input.correctFile() == null ? active : null, texts.wrong(), input.target()));
                    }, e -> DialogHelper.showFailure(I18n.t("SchematronRuleDialog.title"),
                            I18n.t("SchematronRuleDialog.error.read"), e));
        });
    }

    private static String read(File file) throws java.io.IOException {
        return TextEncoding.read(file.toPath()).text(); // off the FX thread: called by FileWork
    }

    /**
     * What a Schematron rule is made from.
     *
     * @param correctPath     where the correct document is stored, or {@code null}
     * @param correctDocument its tab, or {@code null} for a file
     * @param wrong           a wrong document, or {@code null}: then the model names a wrong value
     * @param target          the open Schematron the rule goes into, or {@code null} for a new one
     */
    public record SchematronRuleRequest(String description, String correct, Path correctPath, OpenDocument correctDocument,
                                        String wrong, OpenDocument target) {
    }

    /** A Schematron rule from a description, checked against a correct and a wrong document. */
    public static void schematronRule(EditorHost host, SchematronRuleRequest request) {
        Snapshot snapshot = new Snapshot(request.correctDocument(), null, request.correct(), request.correctPath());
        OpenDocument target = request.target();
        String targetText = target == null ? null : host.getDocumentText(target).orElse(null);
        start(host, "schematron_rule", I18n.t("AiActions.schematronRule.heading"), snapshot, (builder, schema) -> {
            Path xsd = schema != null || builder.level().allows(DataLevel.STRUCTURE) ? schema
                    : ValidationRunner.declaredSchema(request.correct(), request.correctPath() == null ? null
                            : request.correctPath().toFile().getParentFile()).map(File::toPath).orElse(null);
            if (builder.lacksSchema(xsd)) {
                throw new LevelTooLowException(I18n.t("AiActions.levelTooLow"));
            }
            return builder.forSchematronRule(request.correct(), xsd, request.description(), targetText,
                    request.wrong() == null);
        }, CandidateExtractor.schematron(), (context, schema) -> new SchematronRuleVerifier(request.correct(),
                request.wrong(), targetText, target == null ? null : target.getPath(), context.limits()),
                (conversation, outcome) -> {
                    String rule = outcome.candidate() == null ? null : SchematronRule.withoutExample(outcome.candidate());
                    Runnable open = rule == null ? null : () -> {
                        OpenDocument opened = host.openGeneratedDocument(rule, EditorFileType.SCHEMATRON,
                                I18n.t("AiActions.schematronRule.documentName"));
                        if (opened != null) {
                            conversation.placed(rule, () -> host.getDocumentText(opened).orElse(null));
                        }
                    };
                    String merged = merged(rule, targetText);
                    Runnable apply = merged == null ? null : () -> host.replaceDocumentText(target, merged);
                    Supplier<String> stale = merged == null ? null : () -> {
                        String now = host.getOpenDocuments().contains(target) ? host.getDocumentText(target).orElse(null)
                                : null;
                        return now == null ? I18n.t("AiActions.stale.schematronClosed")
                                : now.equals(targetText) ? null : I18n.t("AiActions.stale.schematronChanged");
                    };
                    conversation.view().show(new AiProposalView.Proposal(outcome.answer(), outcome.verification(),
                            rule == null ? null : AiProposalView.code(rule), rule, merged == null ? null
                                    : I18n.t("AiActions.addToSchematron", target.getDisplayName()), apply, stale, open),
                            statusOf(conversation, outcome));
                }, List.of(), null);
    }

    /** The Schematron with the rule, or {@code null} when there is none to add to or the rule does not fit. */
    private static String merged(String rule, String target) {
        if (rule == null || target == null) {
            return null;
        }
        try {
            SchematronRule parsed = SchematronRule.parse(rule);
            return parsed.notAllowed().isEmpty() ? parsed.addTo(target) : null;
        } catch (javax.xml.stream.XMLStreamException | SchematronRule.NotMergeableException e) {
            return null; // the report says why
        }
    }

    // ---------------------------------------------------------------- the run

    /** The data level does not allow what the action needs; the message tells the user. Nothing was sent. */
    static final class LevelTooLowException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        LevelTooLowException(String message) {
            super(message);
        }
    }

    /** Builds the request from the level and the schema of the document. */
    @FunctionalInterface
    interface ContextFactory {
        AiContext build(ContextBuilder builder, Path schema);
    }

    @FunctionalInterface
    interface VerifierFactory {
        Verifier create(ToolContext context, Path schema);
    }

    /** The provider and the data level of a conversation, fixed at its start. */
    record Setup(EditorHost host, ProviderConfig config, boolean local, ChatProvider provider, ContextBuilder builder) {
    }

    private static void start(EditorHost host, String actionId, String heading, Snapshot snapshot,
                              ContextFactory contextFactory, CandidateExtractor extractor, VerifierFactory verifierFactory,
                              AiConversation.Presenter presenter, List<File> extraFiles,
                              Consumer<AiConversation> configure) {
        Optional<ProviderConfig> configured = AiState.provider();
        if (configured.isEmpty()) {
            DialogHelper.showWarning(I18n.t("AiActions.noProvider.title"), I18n.t("AiActions.noProvider.header"),
                    I18n.t("AiActions.noProvider.content"));
            return;
        }
        ProviderConfig config = configured.get();
        ProviderStore store = ProviderStore.settings();
        ChatProvider provider;
        try {
            provider = Providers.create(config, store, ProviderSecrets.settings());
        } catch (ProviderException e) {
            DialogHelper.showWarning(I18n.t("AiActions.noProvider.title"), e.getMessage(), "");
            return;
        }
        boolean local = config.isLocal(store.localHosts());
        ContextBuilder builder = new ContextBuilder(AiSettings.current().effectiveLevel(local), ContextBudget.DEFAULT,
                I18n.locale(), FundsXmlPlugin.contextKnowledge());
        AiProposalView view = AiProposalView.open(host, heading);
        AiConversation conversation = new AiConversation(new Setup(host, config, local, provider, builder), actionId,
                view, snapshot, extractor, verifierFactory, presenter, extraFiles);
        if (configure != null) {
            configure.accept(conversation);
        }
        view.setConversation(conversation);
        conversation.start(contextFactory);
    }

    // ---------------------------------------------------------------- helpers

    /** The document a run is about, to refuse applying after it changed. */
    record Snapshot(OpenDocument document, String revision, String text, Path path) {

        static Snapshot of(EditorHost host) {
            Optional<OpenDocument> document = host.getActiveDocument();
            Optional<String> text = host.getActiveText();
            if (document.isEmpty() || text.isEmpty()) {
                DialogHelper.showInformation(I18n.t("AiActions.noDocument.title"), I18n.t("AiActions.noDocument.header"),
                        "");
                return null;
            }
            return new Snapshot(document.get(), host.activeRevisionKey(), text.get(), document.get().getPath());
        }

        String uri() {
            return path == null ? null : path.toUri().toString();
        }

        /** Why the proposal can no longer be applied, or {@code null}. */
        String staleReason(EditorHost host) {
            Optional<OpenDocument> active = host.getActiveDocument();
            if (active.isEmpty() || active.get() != document) {
                return I18n.t("AiActions.stale.otherDocument");
            }
            if (!host.activeRevisionKey().equals(revision) || !host.getActiveText().orElse("").equals(text)) {
                return I18n.t("AiActions.stale.changed");
            }
            return null;
        }
    }

    static Path schemaOf(EditorHost host, Snapshot snapshot) {
        if (snapshot.document == null) {
            return null;
        }
        try {
            File file = host.schemaForValidation(snapshot.text).get();
            return file == null ? null : file.toPath();
        } catch (RuntimeException e) {
            return null;
        }
    }

    static List<Path> projectFolders() {
        return ProjectService.getInstance().current().map(FxtProject::folders).orElse(List.of());
    }

    private static Path path(File file) {
        return file == null ? null : file.toPath();
    }

    private static ValidationProblemFacts facts(ValidationProblem p) {
        return new ValidationProblemFacts(p.source(), p.severity(), p.line(), p.column(), p.message(), p.ruleId(),
                p.context());
    }

    private static String statusOf(AiConversation conversation, VerifiedGeneration.Outcome outcome) {
        String status = switch (outcome.status()) {
            case VERIFIED -> I18n.t("AiActions.verified", outcome.repairRounds());
            case FAILED -> I18n.t("AiActions.unverified", outcome.repairRounds());
            case NOT_CHECKABLE -> I18n.t("AiActions.notCheckable");
            case ANSWER_CUT -> I18n.t("AiActions.answerCut", conversation.maxOutputTokens());
            case REFUSED -> I18n.t("AiActions.refused");
            case CANCELLED -> I18n.t("AiActions.cancelled");
        };
        status = withTruncation(status, outcome);
        return conversation.turn() > 1 ? I18n.t("AiActions.turn", conversation.turn(), status) : status;
    }

    /** Adds a warning when the provider read only part of the request (the answer may miss the question or data). */
    static String withTruncation(String status, VerifiedGeneration.Outcome outcome) {
        return outcome.inputTruncated()
                ? status + " " + I18n.t("AiActions.inputTruncated", outcome.inputTokens())
                : status;
    }

    static String outcomeOf(VerifiedGeneration.Status status) {
        return switch (status) {
            case VERIFIED -> "verified";
            case FAILED, NOT_CHECKABLE, ANSWER_CUT -> "unverified";
            case REFUSED -> "refused";
            case CANCELLED -> "cancelled";
        };
    }

    /** The lines around an edit, three before and after, in {@code text} (the edit ends {@code delta} later). */
    static String window(String text, EditPlan plan, int delta) {
        int startLine = lineOf(text, plan.minStart());
        int endLine = lineOf(text, Math.max(plan.minStart(), Math.min(text.length(), plan.maxEnd() + delta)));
        String[] lines = text.split("\n", -1);
        int from = Math.max(0, startLine - 3);
        int to = Math.min(lines.length, endLine + 4);
        return String.join("\n", java.util.Arrays.asList(lines).subList(from, to));
    }

    private static int lineOf(String text, int offset) {
        int line = 0;
        for (int i = 0; i < Math.min(offset, text.length()); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
