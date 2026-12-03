/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2026.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package org.fxt.freexmltoolkit.plugins.esmareporting;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorFileType;
import org.fxt.freexmltoolkit.controls.theme.ActionColor;
import org.fxt.freexmltoolkit.controls.theme.Workflow;
import org.fxt.freexmltoolkit.plugin.DocumentBadge;
import org.fxt.freexmltoolkit.plugin.FxtPlugin;
import org.fxt.freexmltoolkit.plugin.PluginActivity;
import org.fxt.freexmltoolkit.plugin.PluginContext;
import org.fxt.freexmltoolkit.plugin.PluginMenuItem;
import org.fxt.freexmltoolkit.plugin.PluginUi;
import org.fxt.freexmltoolkit.plugins.IdentifierKind;
import org.fxt.freexmltoolkit.plugins.IndustryPanel;
import org.fxt.freexmltoolkit.plugins.regreport.ActionMatrix;
import org.fxt.freexmltoolkit.plugins.regreport.CatalogDescriber;
import org.fxt.freexmltoolkit.plugins.regreport.EsmaSchemas;
import org.fxt.freexmltoolkit.plugins.regreport.FieldCatalog;
import org.fxt.freexmltoolkit.plugins.regreport.RegRuleSet;
import org.fxt.freexmltoolkit.plugins.regreport.RegValidator;
import org.fxt.freexmltoolkit.util.ProjectLinks;

/**
 * ESMA's transaction reports in ISO 20022: the EMIR Refit derivatives trade report (auth.030), the SFTR
 * report (auth.052) and the MiFIR transaction report (auth.016). The reports are bound to ESMA's schemas
 * (also inside the BizData envelope) and checked with ESMA's validation rules - for EMIR and SFTR the
 * fields that are mandatory or not applicable per action type and variant, for MiFIR the content rules
 * that need no reference data; the Inspector names every element with its field number. Off by default
 * (Settings → Extensions).
 */
public final class EsmaReportingPlugin implements FxtPlugin {

    private static final Logger logger = LogManager.getLogger(EsmaReportingPlugin.class);

    /** The plugin's and the activity's id. */
    public static final String ID = "esma-reporting";
    static final String ESMA_EMIR_URL = "https://www.esma.europa.eu/data-reporting/emir-reporting";

    static final Supplier<FieldCatalog> EMIR_FIELDS = CatalogDescriber.lazy("/plugins/esmareporting/emir/emir-fields.json");
    private static volatile ActionMatrix emirMatrix;
    private static volatile RegRuleSet emirRules;
    static final Supplier<FieldCatalog> SFTR_FIELDS = CatalogDescriber.lazy("/plugins/esmareporting/sftr/sftr-fields.json");
    private static volatile RegRuleSet sftrRules;
    static final Supplier<FieldCatalog> MIFIR_FIELDS = CatalogDescriber.lazy("/plugins/esmareporting/mifir/mifir-fields.json");
    private static volatile RegRuleSet mifirRules;

    @Override public String id() { return ID; }
    @Override public String name() { return "ESMA Reporting (EMIR, SFTR, MiFIR)"; }
    @Override public String version() { return "1.0"; }
    @Override public boolean enabledByDefault() { return false; }

    @Override
    public boolean recognises(String content) {
        return content != null && describe(content) != null;
    }

    @Override
    public String description() {
        return "ESMA transaction reports in ISO 20022: EMIR Refit, SFTR and MiFIR reports with ESMA's validation rules.";
    }

    /** @return the report kind of a document ({@code EMIR}), or {@code null} */
    static String kind(RegValidator.Root root, String content) {
        if (root == null) {
            return null;
        }
        if (EsmaSchemas.EMIR.equals(root.namespace())) {
            return "EMIR";
        }
        if (EsmaSchemas.SFTR.equals(root.namespace())) {
            return "SFTR";
        }
        if (EsmaSchemas.MIFIR.equals(root.namespace())) {
            return "MiFIR";
        }
        if (EsmaSchemas.ENVELOPE.equals(root.namespace())) {
            String head = content.length() > 8000 ? content.substring(0, 8000) : content;
            if (head.contains(EsmaSchemas.EMIR)) {
                return "EMIR";
            }
            if (head.contains(EsmaSchemas.SFTR)) {
                return "SFTR";
            }
            if (head.contains(EsmaSchemas.MIFIR)) {
                return "MiFIR";
            }
        }
        return null;
    }

    static ActionMatrix emirMatrix() {
        if (emirMatrix == null) {
            emirMatrix = ActionMatrix.load("/plugins/esmareporting/emir/emir-matrix.json");
        }
        return emirMatrix;
    }

    /** @return the rules of a report, or {@code null} for other documents */
    static RegRuleSet rulesFor(RegValidator.Root root, String content) {
        String kind = kind(root, content);
        if ("EMIR".equals(kind)) {
            if (emirRules == null) {
                emirRules = EmirRules.rules(EMIR_FIELDS.get(), emirMatrix());
            }
            return emirRules;
        }
        if ("SFTR".equals(kind)) {
            if (sftrRules == null) {
                sftrRules = SftrRules.rules(SFTR_FIELDS.get(), ActionMatrix.load("/plugins/esmareporting/sftr/sftr-matrix.json"));
            }
            return sftrRules;
        }
        if ("MiFIR".equals(kind)) {
            if (mifirRules == null) {
                mifirRules = MifirRules.rules(MIFIR_FIELDS.get());
            }
            return mifirRules;
        }
        return null;
    }

    @Override
    public void register(PluginContext context) {
        RegValidator validator = new RegValidator("ESMA Reporting", () -> true,
                (java.util.function.BiFunction<RegValidator.Root, String, RegRuleSet>) EsmaReportingPlugin::rulesFor);
        context.addValidator(validator);
        context.addElementDescriber(new CatalogDescriber(() -> true, List.of(EMIR_FIELDS, SFTR_FIELDS, MIFIR_FIELDS)));
        try {
            EsmaSchemas.register(context, EsmaSchemas.EMIR, "ESMA EMIR Refit derivatives trade report (auth.030.001.03)",
                    EsmaSchemas.SFTR, "ESMA SFTR securities financing transaction report (auth.052.001.02)",
                    EsmaSchemas.MIFIR, "ESMA MiFIR transaction report (auth.016.001.01)");
        } catch (RuntimeException e) {
            logger.warn("ESMA schemas not registered: {}", e.getMessage());
        }
        context.addDocumentBadge((path, content) -> {
            String label = label(content);
            return label == null ? null : new DocumentBadge.Badge(label, "bi-arrow-left-right",
                    "Recognised as ESMA report; ESMA's schema and validation rules apply.", Workflow.VALIDATION,
                    ui -> ui.showActivity(ID));
        });
        context.addMenuItem(new PluginMenuItem(PluginMenuItem.Menu.HELP, "esma-emir-reporting", "ESMA EMIR Reporting",
                "bi-globe", ui -> ProjectLinks.openInBrowser(ESMA_EMIR_URL), null));
        context.addActivity(new PluginActivity(ID, "ESMA Reporting", "bi-arrow-left-right", Workflow.VALIDATION,
                ui -> new IndustryPanel(ui, "ESMA REPORTING",
                        "ESMA's transaction reports in ISO 20022. EMIR Refit trade reports (auth.030) and SFTR "
                                + "reports (auth.052) are bound to ESMA's schemas - also in the BizData envelope - and "
                                + "checked with ESMA's validation rules: which fields are mandatory or not applicable for "
                                + "each action type, level and (SFTR) type of SFT, the record count, the UTI, LEI, ISIN and "
                                + "ISO codes. MiFIR transaction reports (auth.016) are checked with ESMA's content rules "
                                + "(venue, trading capacity, identifiers, CONCAT, CFI-dependent fields, dates). The Inspector "
                                + "shows the field number of every element.",
                        List.of(new IndustryPanel.Action("esma-new-emir", "New EMIR Error Report (Example)",
                                        "bi-file-earmark-plus", ActionColor.CREATE, ui2 -> openExample(ui2, "emir-eror-example.xml")),
                                new IndustryPanel.Action("esma-new-sftr", "New SFTR Error Report (Example)",
                                        "bi-file-earmark-plus", ActionColor.CREATE, ui2 -> openExample(ui2, "sftr-eror-example.xml")),
                                new IndustryPanel.Action("esma-new-mifir", "New MiFIR Transaction (Example)",
                                        "bi-file-earmark-plus", ActionColor.CREATE, ui2 -> openExample(ui2, "mifir-newt-example.xml"))),
                        EsmaReportingPlugin::describe, validator, List.of(IdentifierKind.LEI, IdentifierKind.ISIN, IdentifierKind.MIC))
                        .withReport(IndustryPanel.ReportBuilder.withProgress(EsmaReportingPlugin::report), "-check-report.html"),
                null));
    }

    private static final Pattern ACTION = Pattern.compile(
            "<(?:\\w+:)?Rpt>\\s*<(?:\\w+:)?(New|Mod|Crrctn|Termntn|EarlyTermntn|PosCmpnt|ValtnUpd|CollUpd|Err|Rvv)>");

    /** @return the number of reports per action type, in order of appearance */
    static Map<String, Integer> actions(String content) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        Matcher m = ACTION.matcher(content);
        while (m.find()) {
            String action = EmirRules.ACTIONS.getOrDefault(m.group(1), SftrRules.ACTIONS.get(m.group(1)));
            counts.merge(action, 1, Integer::sum);
        }
        return counts;
    }

    private static final Pattern MIFIR_TX = Pattern.compile("<(?:\\w+:)?Tx>\\s*<(?:\\w+:)?(New|Cxl)>");

    /** @return the badge text ({@code EMIR · 3 reports}, {@code MiFIR · 2 transactions}), or {@code null} */
    static String label(String content) {
        String kind = content == null ? null : kind(RegValidator.rootOf(content), content);
        if (kind == null) {
            return null;
        }
        if (kind.equals("MiFIR")) {
            long n = MIFIR_TX.matcher(content).results().count();
            return kind + " · " + n + (n == 1 ? " transaction" : " transactions");
        }
        int reports = actions(content).values().stream().mapToInt(Integer::intValue).sum();
        return kind + " · " + reports + (reports == 1 ? " report" : " reports");
    }

    /** @return what the panel says about the document, or {@code null} */
    static String describe(String content) {
        String label = label(content);
        if (label == null) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        if (label.startsWith("MiFIR")) {
            Map<String, Integer> kinds = new LinkedHashMap<>();
            MIFIR_TX.matcher(content).results().forEach(m -> kinds.merge(m.group(1).equals("New") ? "NEWT" : "CANC", 1, Integer::sum));
            kinds.forEach((k, n) -> parts.add(n + " × " + k));
            return "MiFIR transaction report (auth.016.001.01)\n" + label + (parts.isEmpty() ? "" : "\n" + String.join(", ", parts));
        }
        actions(content).forEach((action, n) -> parts.add(n + " × " + action));
        String format = label.startsWith("SFTR") ? "SFTR securities financing transaction report (auth.052.001.02)"
                : "EMIR Refit trade report (auth.030.001.03)";
        return format + "\n" + label + (parts.isEmpty() ? "" : "\n" + String.join(", ", parts));
    }

    /** @return the HTML check report of an ESMA report, or {@code null} for other documents */
    static String report(String content, String name) throws Exception {
        return report(content, name, org.fxt.freexmltoolkit.service.progress.Progress.NONE);
    }

    /** Like {@link #report(String, String)}, reporting the records checked; stops when cancelled. */
    static String report(String content, String name, org.fxt.freexmltoolkit.service.progress.Progress progress)
            throws Exception {
        RegValidator.Root root = content == null ? null : RegValidator.rootOf(content);
        String kind = kind(root, content);
        RegRuleSet rules = kind == null ? null : rulesFor(root, content);
        if (rules == null) {
            return null;
        }
        FieldCatalog catalog = switch (kind) {
            case "EMIR" -> EMIR_FIELDS.get();
            case "SFTR" -> SFTR_FIELDS.get();
            default -> MIFIR_FIELDS.get();
        };
        String summary = describe(content);
        var findings = rules.run(content, name, progress);
        progress.message(org.fxt.freexmltoolkit.i18n.I18n.t("RegRuleSet.writing-report"));
        return org.fxt.freexmltoolkit.plugins.regreport.RegReportHtml.render(kind + " report", name,
                summary == null ? null : summary.replace('\n', ' '), findings, List.of(catalog), List.of());
    }

    static void openExample(PluginUi ui, String name) {
        try (InputStream in = EsmaReportingPlugin.class.getResourceAsStream("/plugins/esmareporting/examples/" + name)) {
            if (in == null) {
                return;
            }
            ui.editorHost().openGeneratedDocument(new String(in.readAllBytes(), StandardCharsets.UTF_8), EditorFileType.XML, name);
        } catch (Exception e) {
            logger.warn("Example {} not opened: {}", name, e.getMessage());
        }
    }
}
