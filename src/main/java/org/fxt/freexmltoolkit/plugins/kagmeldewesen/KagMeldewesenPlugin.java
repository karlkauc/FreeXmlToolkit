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

package org.fxt.freexmltoolkit.plugins.kagmeldewesen;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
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
import org.fxt.freexmltoolkit.plugin.PluginSchema;
import org.fxt.freexmltoolkit.plugin.PluginUi;
import org.fxt.freexmltoolkit.plugins.IdentifierKind;
import org.fxt.freexmltoolkit.plugins.IndustryPanel;
import org.fxt.freexmltoolkit.plugins.regreport.BundledSchemas;
import org.fxt.freexmltoolkit.plugins.regreport.CatalogDescriber;
import org.fxt.freexmltoolkit.plugins.regreport.FieldCatalog;
import org.fxt.freexmltoolkit.plugins.regreport.RegReportHtml;
import org.fxt.freexmltoolkit.plugins.regreport.RegRuleSet;
import org.fxt.freexmltoolkit.plugins.regreport.RegValidator;
import org.fxt.freexmltoolkit.util.ProjectLinks;

/**
 * Reports of Austrian management companies (KAG / AIFM) to the FMA. So far the AIFMD reporting
 * (Annex IV): the AIFM file ({@code AIFMReportingInfo}) and the AIF file ({@code AIFReportingInfo}) on
 * ESMA's XML schemas v1.2, checked with the FMA's rules, with the field labels of ESMA's technical
 * guidance; ESMA's money market fund report (MMFR Art. 37, auth.093) with its application rules; and the
 * derivative risk report of UCITS management companies under the 4. DeRiMV ({@code Derivatemeldung}, FMA XSD
 * of 2016). Off by default (Settings → Extensions).
 */
public final class KagMeldewesenPlugin implements FxtPlugin {

    private static final Logger logger = LogManager.getLogger(KagMeldewesenPlugin.class);

    /** The plugin's and the activity's id. */
    public static final String ID = "kag-meldewesen";
    /** The FMA's information on the AIFMD reporting. */
    static final String FMA_AIFMD_URL =
            "https://www.fma.gv.at/investmentfonds-und-verwaltungsgesellschaften/aif-verwalter-alternativer-investmentfonds/faq/";

    static final String AIFMD_RESOURCES = "/plugins/kagmeldewesen/aifmd";
    static final List<String> AIFMD_SCHEMAS = List.of("AIFMD_DATAIF_V1.2.xsd", "AIFMD_DATMAN_V1.2.xsd",
            "AIFMD_REPORTING_DataTypes_V1.2.xsd");

    static final Supplier<FieldCatalog> AIF_FIELDS = CatalogDescriber.lazy(AIFMD_RESOURCES + "/aif-fields.json");
    static final Supplier<FieldCatalog> AIFM_FIELDS = CatalogDescriber.lazy(AIFMD_RESOURCES + "/aifm-fields.json");

    static final String MMF_RESOURCES = "/plugins/kagmeldewesen/mmf";
    static final Supplier<FieldCatalog> MMF_FIELDS = CatalogDescriber.lazy(MMF_RESOURCES + "/mmf-fields.json");
    private static volatile RegRuleSet mmfRules;

    static final String DERIMV_RESOURCES = "/plugins/kagmeldewesen/derimv";
    static final List<String> DERIMV_SCHEMAS = List.of("Derivatemeldung.xsd", "DerivateTypes.xsd");
    static final Supplier<FieldCatalog> DERIMV_FIELDS = CatalogDescriber.lazy(DERIMV_RESOURCES + "/derimv-fields.json");
    /** The installed schema of each report kind ({@code AIF}, {@code AIFM}, {@code MMF}, {@code DeRiMV}). */
    static final java.util.Map<String, Path> SCHEMAS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Rules built for one state of the options. */
    private record Cached(Object options, RegRuleSet rules) {
    }

    private static volatile Cached derimvRules;
    private static volatile Cached aifRules;
    private static volatile RegRuleSet aifmRules;

    @Override public String id() { return ID; }
    @Override public String name() { return "KAG-Meldewesen (FMA)"; }
    @Override public String version() { return "1.0"; }
    @Override public boolean enabledByDefault() { return false; }

    @Override
    public boolean recognises(String content) {
        return content != null && describe(content) != null;
    }

    @Override
    public String description() {
        return "Reports of Austrian management companies to the FMA: AIFMD reporting (AIFM and AIF file) with the FMA's rules, "
                + "money market fund reports and the derivative risk report (4. DeRiMV).";
    }

    /** @return the rules of a report with the stored options, or {@code null} for other documents */
    static RegRuleSet rulesFor(RegValidator.Root root, String content) {
        return rulesFor(root, content, KagSettings.options());
    }

    /** @return the rules of a report, or {@code null} for other documents */
    static RegRuleSet rulesFor(RegValidator.Root root, String content, KagSettings.Options options) {
        if (MmfRules.isMmf(root.localName(), root.namespace(), content)) {
            if (mmfRules == null) {
                mmfRules = MmfRules.rules(MMF_FIELDS.get());
            }
            return mmfRules;
        }
        if (!root.namespace().isEmpty()) {
            return null;
        }
        return switch (root.localName()) {
            case AifmdRules.AIF_ROOT -> {
                Cached cached = aifRules;
                if (cached == null || !cached.options().equals(options.sumTolerance())) {
                    cached = new Cached(options.sumTolerance(), AifmdRules.aif(AIF_FIELDS.get(), options.sumTolerance()));
                    aifRules = cached;
                }
                yield cached.rules();
            }
            case AifmdRules.AIFM_ROOT -> {
                if (aifmRules == null) {
                    aifmRules = AifmdRules.aifm(AIFM_FIELDS.get());
                }
                yield aifmRules;
            }
            case DerimvRules.ROOT -> {
                Cached cached = derimvRules;
                if (cached == null || !cached.options().equals(options.derimv())) {
                    cached = new Cached(options.derimv(), DerimvRules.rules(LocalDate::now, options.derimv()));
                    derimvRules = cached;
                }
                yield cached.rules();
            }
            default -> null;
        };
    }

    @Override
    public void register(PluginContext context) {
        RegValidator validator = new RegValidator("KAG-Meldewesen", () -> true,
                (java.util.function.BiFunction<RegValidator.Root, String, RegRuleSet>) KagMeldewesenPlugin::rulesFor);
        context.addValidator(validator);
        context.addElementDescriber(new CatalogDescriber(() -> true, List.of(AIF_FIELDS, AIFM_FIELDS, MMF_FIELDS, DERIMV_FIELDS)));
        try {
            Path dir = BundledSchemas.install(ID, "aifmd-1.2", AIFMD_RESOURCES, AIFMD_SCHEMAS);
            SCHEMAS.put("AIF", dir.resolve("AIFMD_DATAIF_V1.2.xsd"));
            SCHEMAS.put("AIFM", dir.resolve("AIFMD_DATMAN_V1.2.xsd"));
            context.addSchema(new PluginSchema(null, dir.resolve("AIFMD_DATAIF_V1.2.xsd").toAbsolutePath().toString(),
                    "ESMA AIFMD reporting, AIF file (v1.2)", AifmdRules.AIF_ROOT));
            context.addSchema(new PluginSchema(null, dir.resolve("AIFMD_DATMAN_V1.2.xsd").toAbsolutePath().toString(),
                    "ESMA AIFMD reporting, AIFM file (v1.2)", AifmdRules.AIFM_ROOT));
            Path derimv = BundledSchemas.install(ID, "derimv-2016", DERIMV_RESOURCES, DERIMV_SCHEMAS);
            SCHEMAS.put("DeRiMV", derimv.resolve("Derivatemeldung.xsd"));
            context.addSchema(new PluginSchema(null, derimv.resolve("Derivatemeldung.xsd").toAbsolutePath().toString(),
                    "FMA derivative risk report (4. DeRiMV, 2016)", DerimvRules.ROOT));
            org.fxt.freexmltoolkit.plugins.regreport.EsmaSchemas.register(context,
                    org.fxt.freexmltoolkit.plugins.regreport.EsmaSchemas.MMF, "ESMA money market fund report (auth.093, v04.1)");
            SCHEMAS.put("MMF", org.fxt.freexmltoolkit.plugins.regreport.EsmaSchemas.install().resolve(
                    org.fxt.freexmltoolkit.plugins.regreport.EsmaSchemas.fileOf(org.fxt.freexmltoolkit.plugins.regreport.EsmaSchemas.MMF)));
        } catch (RuntimeException e) {
            logger.warn("KAG-Meldewesen schemas not registered: {}", e.getMessage());
        }
        context.addDocumentBadge((path, content) -> {
            String label = label(content);
            return label == null ? null : new DocumentBadge.Badge(label, "bi-briefcase",
                    "Recognised as report to the FMA; its schema and the rules apply.", Workflow.VALIDATION,
                    ui -> ui.showActivity(ID));
        });
        context.addMenuItem(new PluginMenuItem(PluginMenuItem.Menu.HELP, "kag-fma-aifmd", "FMA AIFMD Reporting",
                "bi-globe", ui -> ProjectLinks.openInBrowser(FMA_AIFMD_URL), null));
        context.addActivity(new PluginActivity(ID, "KAG-Meldewesen", "bi-briefcase", Workflow.VALIDATION,
                ui -> KagPanelTools.install(new IndustryPanel(ui, "KAG-MELDEWESEN",
                        "Reports of management companies to the FMA. AIFMD reporting: the AIFM file and the AIF file are "
                                + "bound to ESMA's schema v1.2 and checked with the FMA's rules (reporting member state AT, "
                                + "reporting period, content blocks, conditional fields, percentages adding up to 100, "
                                + "rankings, LEI and ISIN check digits). Money market fund reports (ESMA auth.093) are "
                                + "checked with ESMA's application rules. The derivative risk report (4. DeRiMV) is bound to "
                                + "the FMA's schema and checked against the limits of the global exposure (commitment 100 %, "
                                + "absolute VaR 20 %, relative VaR 200 %), the fund's own limit and ISIN check digits. "
                                + "The Inspector shows the field number, "
                                + "guidance and rule of every element.",
                        List.of(new IndustryPanel.Action("kag-new-aif", "New AIF File (Example)", "bi-file-earmark-plus",
                                        ActionColor.CREATE, ui2 -> openExample(ui2, "aif-example.xml")),
                                new IndustryPanel.Action("kag-new-aifm", "New AIFM File (Example)", "bi-file-earmark-plus",
                                        ActionColor.CREATE, ui2 -> openExample(ui2, "aifm-example.xml")),
                                new IndustryPanel.Action("kag-new-mmf", "New Money Market Fund Report (Example)",
                                        "bi-file-earmark-plus", ActionColor.CREATE, ui2 -> openExample(ui2, "mmf-example.xml")),
                                new IndustryPanel.Action("kag-new-derimv", "New Derivative Risk Report (Example)",
                                        "bi-file-earmark-plus", ActionColor.CREATE, ui2 -> openExample(ui2, "derimv-example.xml"))),
                        KagMeldewesenPlugin::describe, validator,
                        List.of(IdentifierKind.LEI, IdentifierKind.ISIN, IdentifierKind.MIC, IdentifierKind.BIC))
                        .withReport(IndustryPanel.ReportBuilder.withProgress(KagMeldewesenPlugin::report), "-pruefbericht.html")),
                null));
    }

    private static final Pattern FIRST_RECORD = Pattern.compile(
            "<FilingType>\\s*(\\w+)\\s*</FilingType>.*?<ReportingPeriodType>\\s*(\\w+)\\s*</ReportingPeriodType>\\s*"
                    + "<ReportingPeriodYear>\\s*(\\d{4})", Pattern.DOTALL);

    private static final Pattern FUND_REPORT = Pattern.compile("<(?:\\w+:)?FndRpt[\\s>]");

    private static final Pattern MMF_PERIOD = Pattern.compile(
            "<(?:\\w+:)?RptgYr>\\s*(\\d{4})\\s*</(?:\\w+:)?RptgYr>\\s*<(?:\\w+:)?RptgPrdFrToQrtr>\\s*<(?:\\w+:)?FrPrd>\\s*QTR(\\d)"
                    + "\\s*</(?:\\w+:)?FrPrd>\\s*<(?:\\w+:)?ToPrd>\\s*QTR(\\d)");

    /** @return the kind of report ({@code AIF}, {@code AIFM}, {@code MMF}), or {@code null} for other documents */
    static String kind(String content) {
        RegValidator.Root root = content == null ? null : RegValidator.rootOf(content);
        if (root == null) {
            return null;
        }
        if (MmfRules.isMmf(root.localName(), root.namespace(), content)) {
            return "MMF";
        }
        if (!root.namespace().isEmpty()) {
            return null;
        }
        return switch (root.localName()) {
            case AifmdRules.AIF_ROOT -> "AIF";
            case AifmdRules.AIFM_ROOT -> "AIFM";
            case DerimvRules.ROOT -> "DeRiMV";
            default -> null;
        };
    }

    private static final Pattern DERIMV_ROOT = Pattern.compile("<Derivatemeldung\\s[^>]*>");
    private static final Pattern ATTRIBUTE = Pattern.compile("(\\w+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern FUND = Pattern.compile("<InvestmentFonds[\\s>]");

    /** @return the attributes of the DeRiMV root element (Verwaltungsgesellschaft, BLZ, Jahr, Quartal) */
    private static java.util.Map<String, String> derimvHeader(String content) {
        java.util.Map<String, String> attributes = new java.util.HashMap<>();
        Matcher root = DERIMV_ROOT.matcher(content.length() > 20_000 ? content.substring(0, 20_000) : content);
        if (root.find()) {
            Matcher a = ATTRIBUTE.matcher(root.group());
            while (a.find()) {
                attributes.put(a.group(1), a.group(2) != null ? a.group(2) : a.group(3));
            }
        }
        return attributes;
    }

    /** @return the badge text ({@code AIFMD AIF Y1/2025}, {@code MMF Q1–Q2/2026}, {@code DeRiMV Q4/2025}), or {@code null} */
    static String label(String content) {
        String kind = kind(content);
        if (kind == null) {
            return null;
        }
        if (kind.equals("DeRiMV")) {
            java.util.Map<String, String> h = derimvHeader(content);
            String year = h.getOrDefault("Jahr", "").strip();
            String quarter = h.getOrDefault("Quartal", "").strip();
            return "DeRiMV" + (year.isEmpty() || quarter.isEmpty() ? "" : " Q" + quarter + "/" + year);
        }
        if (kind.equals("MMF")) {
            Matcher p = MMF_PERIOD.matcher(content.length() > 20_000 ? content.substring(0, 20_000) : content);
            return "MMF" + (p.find() ? " Q" + p.group(2) + (p.group(2).equals(p.group(3)) ? "" : "–Q" + p.group(3)) + "/" + p.group(1) : "");
        }
        Matcher m = FIRST_RECORD.matcher(content.length() > 20_000 ? content.substring(0, 20_000) : content);
        return "AIFMD " + kind + (m.find() ? " " + m.group(2) + "/" + m.group(3) : "");
    }

    /** @return what the panel says about the document, or {@code null} */
    static String describe(String content) {
        String kind = kind(content);
        if (kind == null) {
            return null;
        }
        if (kind.equals("DeRiMV")) {
            long funds = FUND.matcher(content).results().count();
            String company = derimvHeader(content).getOrDefault("Verwaltungsgesellschaft", "").strip();
            return "FMA derivative risk report (4. DeRiMV)\n" + label(content) + (company.isEmpty() ? "" : " · " + company)
                    + " · " + funds + (funds == 1 ? " fund" : " funds");
        }
        if (kind.equals("MMF")) {
            long reports = FUND_REPORT.matcher(content).results().count();
            return "ESMA money market fund report (auth.093, schema v04.1)\n" + label(content) + " · " + reports
                    + (reports == 1 ? " fund report" : " fund reports");
        }
        String tag = "<" + kind + "RecordInfo>";
        int records = 0;
        for (int i = content.indexOf(tag); i >= 0; i = content.indexOf(tag, i + tag.length())) {
            records++;
        }
        Matcher m = FIRST_RECORD.matcher(content.length() > 20_000 ? content.substring(0, 20_000) : content);
        String period = m.find() ? m.group(1) + " · " + m.group(2) + "/" + m.group(3) + " · " : "";
        return "AIFMD " + kind + " file (ESMA schema v1.2)\n" + period + records + (records == 1 ? " record" : " records");
    }

    /** @return the HTML check report of a KAG report, or {@code null} for other documents */
    static String report(String content, String name) throws Exception {
        return report(content, name, org.fxt.freexmltoolkit.service.progress.Progress.NONE);
    }

    /** Like {@link #report(String, String)}, reporting the records checked; stops when cancelled. */
    static String report(String content, String name, org.fxt.freexmltoolkit.service.progress.Progress progress)
            throws Exception {
        String kind = kind(content);
        RegValidator.Root root = content == null ? null : RegValidator.rootOf(content);
        KagSettings.Options options = KagSettings.options();
        RegRuleSet rules = root == null ? null : rulesFor(root, content, options);
        if (kind == null || rules == null) {
            return null;
        }
        List<RegRuleSet.Finding> findings = rules.run(content, name, progress);
        progress.message(org.fxt.freexmltoolkit.i18n.I18n.t("RegRuleSet.writing-report"));
        String summary = describe(content).replace('\n', ' ');
        return switch (kind) {
            case "DeRiMV" -> RegReportHtml.render("Derivative risk report (4. DeRiMV)", name, summary, findings,
                    List.of(DERIMV_FIELDS.get()),
                    List.of(DerimvReport.fundTable(content, options.relativeVarLimit(),
                            options.warn() ? options.warnAt() : KagSettings.DEFAULT_WARN_AT)));
            case "MMF" -> RegReportHtml.render("Money market fund report", name, summary, findings, List.of(MMF_FIELDS.get()), List.of());
            case "AIF" -> RegReportHtml.render("AIFMD AIF file", name, summary, findings, List.of(AIF_FIELDS.get()), List.of());
            default -> RegReportHtml.render("AIFMD AIFM file", name, summary, findings, List.of(AIFM_FIELDS.get()), List.of());
        };
    }

    static void openExample(PluginUi ui, String name) {
        try (InputStream in = KagMeldewesenPlugin.class.getResourceAsStream("/plugins/kagmeldewesen/examples/" + name)) {
            if (in == null) {
                return;
            }
            ui.editorHost().openGeneratedDocument(new String(in.readAllBytes(), StandardCharsets.UTF_8), EditorFileType.XML, name);
        } catch (Exception e) {
            logger.warn("Example {} not opened: {}", name, e.getMessage());
        }
    }
}
