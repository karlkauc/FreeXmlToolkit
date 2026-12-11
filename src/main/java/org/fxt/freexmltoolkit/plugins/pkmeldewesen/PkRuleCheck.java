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

package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.transform.stream.StreamSource;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.SaxonResourceAccess;
import org.fxt.freexmltoolkit.service.progress.CancelledException;
import org.fxt.freexmltoolkit.service.progress.Durations;
import org.fxt.freexmltoolkit.service.progress.Progress;

import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.QName;
import net.sf.saxon.s9api.SaxonApiException;
import net.sf.saxon.s9api.Serializer;
import net.sf.saxon.s9api.XdmAtomicValue;
import net.sf.saxon.s9api.XdmDestination;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmNodeKind;
import net.sf.saxon.s9api.Xslt30Transformer;
import net.sf.saxon.s9api.XsltExecutable;

/**
 * Runs the FMA validation rules of the quarterly report (PK-QMV, module pfq) — the rules of the
 * validation workbook plus the additional plausibility checks — with the bundled rule stylesheet.
 *
 * <p>The stylesheet evaluates every check once into a small result tree ({@code results/vrg/grp/…/c});
 * {@link #run} reads that tree and places each finding on its line with {@link PkLocator},
 * {@link #htmlReport} renders the stylesheet's HTML report. Only the quarterly report has rules so
 * far ({@link #supports}).</p>
 */
public final class PkRuleCheck {

    private static final Processor PROCESSOR = SaxonResourceAccess.restrictedProcessor();
    /** The compiled rules and what they were compiled from ({@code null}: the bundled stylesheet). */
    private record Compiled(String key, XsltExecutable executable) {
    }

    private static volatile Compiled pfqRules;
    /** Where the rule stylesheet in use is: the active taxonomy's copy (set by the plugin); {@code null} = bundled. */
    private static volatile java.util.function.Supplier<java.nio.file.Path> rulesLocator = () -> null;

    private static final Pattern VRG_ROW = Pattern.compile("VRG (\\S+) · (R\\d{3}-\\d+)");

    private PkRuleCheck() {
    }

    /**
     * The parameters of a run.
     *
     * @param tolerance        amount differences above this value are errors (EUR)
     * @param toleranceWarning amount differences above this value are warnings (EUR)
     * @param lookThroughAsset not looked-through share of one fund in % of the VRG (warning above)
     * @param lookThroughTotal not looked-through share of the VRG in % (warning above)
     * @param maxLookThroughRows look-through findings listed per rule and VRG in the report
     * @param additional       whether the additional plausibility checks (INT_*) run
     * @param relaxedRules     rules the regulator does not check as specified: rule id → reason (may be empty); their
     *                         errors and warnings become info. Never {@code null}, kept in insertion order
     */
    public record Options(BigDecimal tolerance, BigDecimal toleranceWarning, BigDecimal lookThroughAsset,
                          BigDecimal lookThroughTotal, int maxLookThroughRows, boolean additional,
                          java.util.Map<String, String> relaxedRules) {

        public Options {
            relaxedRules = relaxedRules == null ? java.util.Map.of()
                    : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(relaxedRules));
        }

        /** Options without relaxed rules. */
        public Options(BigDecimal tolerance, BigDecimal toleranceWarning, BigDecimal lookThroughAsset,
                       BigDecimal lookThroughTotal, int maxLookThroughRows, boolean additional) {
            this(tolerance, toleranceWarning, lookThroughAsset, lookThroughTotal, maxLookThroughRows, additional,
                    java.util.Map.of());
        }

        /** @return the stylesheet's defaults */
        public static Options defaults() {
            return new Options(new BigDecimal("3"), new BigDecimal("0.99"), new BigDecimal("2"),
                    new BigDecimal("10"), 25, true);
        }

        /** @return a copy with these relaxed rules (rule id → reason) */
        public Options withRelaxedRules(java.util.Map<String, String> rules) {
            return new Options(tolerance, toleranceWarning, lookThroughAsset, lookThroughTotal, maxLookThroughRows,
                    additional, rules);
        }

        /** @return the options as one line of German text (the check data of a PDF report) */
        public String describe() {
            return "Toleranz Beträge: Fehler über " + tolerance.toPlainString() + " €, Warnung über "
                    + toleranceWarning.toPlainString() + " € · Durchrechnung nicht durchgerechnet: je Fonds "
                    + lookThroughAsset.toPlainString() + " %, je VRG " + lookThroughTotal.toPlainString()
                    + " % · Zusätzliche Plausibilitätsprüfungen: " + (additional ? "ein" : "aus")
                    + (relaxedRules.isEmpty() ? "" : " · Von der Aufsicht nicht geprüft (nur Info): "
                    + String.join(", ", relaxedRules.keySet()));
        }

        /** @return a copy with the additional checks switched on or off */
        public Options withAdditional(boolean on) {
            return new Options(tolerance, toleranceWarning, lookThroughAsset, lookThroughTotal, maxLookThroughRows, on,
                    relaxedRules);
        }
    }

    /**
     * A finding (a check whose status is error or warning).
     *
     * @param rule     the rule (never {@code null}; unknown ids get a stand-in)
     * @param status   {@code E} or {@code W}; {@code I} for a finding of a rule the regulator does not check
     *                 ({@link Options#relaxedRules})
     * @param vrg      the VRG number, or {@code gesamt} for the checks across VRG and of the header
     * @param object   what the finding is about (row code, asset id, …); empty for the VRG as a whole
     * @param detail   the stylesheet's detail text, or the amounts of a comparison; may be empty
     * @param line     1-based line in the report, 0 when unknown
     */
    public record Finding(PkRuleCatalog.Rule rule, String status, String vrg, String object, String detail, int line,
                          String asset, String title) {

        /** A finding not about one position (no asset key, no title). */
        public Finding(PkRuleCatalog.Rule rule, String status, String vrg, String object, String detail, int line) {
            this(rule, status, vrg, object, detail, line, "", "");
        }

        /** @return {@code error}, {@code warning} or {@code info} */
        public String severity() {
            return switch (status) {
                case "E" -> "error";
                case "W" -> "warning";
                default -> "info";
            };
        }

        /** @return whether this is a downgraded finding of a rule the regulator does not check */
        public boolean relaxed() {
            return "I".equals(status) && !"I".equals(rule.severity());
        }

        /** @return one line for the problem list: code, name, VRG, object and detail */
        public String message() {
            StringBuilder text = new StringBuilder(rule.code()).append(' ').append(rule.name()).append(" – ");
            text.append("gesamt".equals(vrg) ? I18n.t("PkRuleCheck.across-vrg") : "VRG " + vrg);
            if (!object.isEmpty()) {
                text.append(" · ").append(object);
            }
            if (!detail.isEmpty()) {
                text.append(": ").append(detail);
            } else if (!rule.message().isEmpty()) {
                text.append(": ").append(rule.message());
            }
            if (relaxed()) {
                text.append(" (").append(I18n.t("PkRuleCheck.relaxed")).append(')');
            }
            return text.toString();
        }
    }

    /** @return whether the module has rules (only the quarterly report so far) */
    public static boolean supports(PkModule module) {
        return module == PkModule.PFQ;
    }

    /**
     * One rule run at a time: a run builds the whole report as a tree (a 150 MB report needs about 4 GB of heap), so
     * the validator and the HTML report - or two validations - must not run in parallel. Fair: they run in order.
     */
    private static final java.util.concurrent.locks.ReentrantLock RUN_LOCK =
            new java.util.concurrent.locks.ReentrantLock(true);

    /**
     * Runs the rules.
     *
     * @param xml          the report
     * @param documentName the file name or path (the header checks compare it with the report), may be {@code null}
     * @return the findings in report order
     * @throws SaxonApiException when the report cannot be checked (not well-formed, …)
     */
    public static List<Finding> run(String xml, String documentName, Options options) throws SaxonApiException, IOException {
        return run(xml, documentName, options, Progress.NONE);
    }

    /**
     * Like {@link #run(String, String, Options)}, reporting the wait for a rule run in progress (cancellable) and the
     * run itself (not cancellable: one XSLT over the whole report) with the duration of the last run of this size.
     */
    public static List<Finding> run(String xml, String documentName, Options options, Progress progress)
            throws SaxonApiException, IOException {
        lock(progress);
        long started = System.currentTimeMillis();
        try {
            running(progress, "PkRuleCheck.running-rules", "pk-rules", xml.length());
            XdmDestination destination = new XdmDestination();
            Xslt30Transformer transformer = stylesheet().load30();
            parameters(transformer, options, true);
            transformer.transform(source(xml, documentName), destination);
            List<Finding> findings = findings(destination.getXdmNode(), PkLocator.of(xml), PkRuleCatalog.active(),
                    options.relaxedRules().keySet());
            Durations.record("pk-rules", xml.length(), System.currentTimeMillis() - started);
            return findings;
        } finally {
            RUN_LOCK.unlock();
            progress.setCancellable(true);
        }
    }

    /** Takes the run lock; while another run holds it, says so and lets the user cancel the wait. */
    private static void lock(Progress progress) {
        try {
            if (RUN_LOCK.tryLock(0, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                return;
            }
            progress.message(I18n.t("PkRuleCheck.waiting"));
            while (!RUN_LOCK.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                progress.checkCancelled();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancelledException(e);
        }
    }

    /** Reports a rule run that cannot be stopped, with how long the last one of this size took. */
    private static void running(Progress progress, String key, String step, long chars) {
        progress.setCancellable(false);
        long last = Durations.last(step, chars);
        progress.message(I18n.t(key) + (last > 0 ? " " + I18n.t("PkRuleCheck.last-time", (last + 999) / 1000) : ""));
        progress.progress(0, 0);
    }

    /** @return the HTML report of the rules (German, like the FMA rule texts) */
    public static String htmlReport(String xml, String documentName, Options options) throws SaxonApiException, IOException {
        return htmlReport(xml, documentName, options, Progress.NONE);
    }

    /** Like {@link #htmlReport(String, String, Options)}, reporting like {@link #run(String, String, Options, Progress)}. */
    public static String htmlReport(String xml, String documentName, Options options, Progress progress)
            throws SaxonApiException, IOException {
        return htmlReport(xml, documentName, options, null, progress);
    }

    /**
     * The check data of an audit-proof PDF report ("Prüfdaten" in the document head).
     *
     * @param createdAt   the creation time (to the second; also the PDF's)
     * @param sha256      the SHA-256 of the checked file, or {@code null} for a PDF without check data
     * @param bytes       the size of the checked file in bytes
     * @param note        a remark on the checked state (e.g. "unsaved changes"), or {@code null}
     * @param appVersion  the application version
     * @param optionsText the check options as text
     */
    public record Stamp(java.time.OffsetDateTime createdAt, String sha256, long bytes, String note, String appVersion,
                        String optionsText) {
    }

    /**
     * The report for a PDF ({@code stamp != null}): no script and no controls, every section open, its own A4
     * stylesheet for {@code service/pdf/PdfA3Renderer}, the check data when {@link Stamp#sha256()} is set; with
     * {@code stamp == null} the screen report.
     */
    public static String htmlReport(String xml, String documentName, Options options, Stamp stamp, Progress progress)
            throws SaxonApiException, IOException {
        lock(progress);
        long started = System.currentTimeMillis();
        try {
            running(progress, "PkRuleCheck.running-report", "pk-report", xml.length());
            Xslt30Transformer transformer = stylesheet().load30();
            parameters(transformer, options, false, stamp);
            StringWriter out = new StringWriter();
            Serializer serializer = PROCESSOR.newSerializer(out);
            transformer.transform(source(xml, documentName), serializer);
            Durations.record("pk-report", xml.length(), System.currentTimeMillis() - started);
            return out.toString();
        } finally {
            RUN_LOCK.unlock();
            progress.setCancellable(true);
        }
    }

    private static void parameters(Xslt30Transformer transformer, Options options, boolean resultsOnly) throws SaxonApiException {
        parameters(transformer, options, resultsOnly, null);
    }

    private static void parameters(Xslt30Transformer transformer, Options options, boolean resultsOnly, Stamp stamp)
            throws SaxonApiException {
        java.util.Map<QName, net.sf.saxon.s9api.XdmValue> params = new java.util.HashMap<>();
        if (stamp != null) {
            params.put(new QName("pdf"), new XdmAtomicValue(true));
            params.put(new QName("createdAt"), new XdmAtomicValue(stamp.createdAt()));
            if (stamp.sha256() != null) {
                params.put(new QName("inputSha256"), new XdmAtomicValue(stamp.sha256()));
                params.put(new QName("inputBytes"), new XdmAtomicValue(stamp.bytes()));
                if (stamp.note() != null && !stamp.note().isBlank()) {
                    params.put(new QName("inputNote"), new XdmAtomicValue(stamp.note()));
                }
                params.put(new QName("appVersion"), new XdmAtomicValue(stamp.appVersion()));
                params.put(new QName("checkOptions"), new XdmAtomicValue(stamp.optionsText()));
            }
        }
        params.put(new QName("resultsOnly"), new XdmAtomicValue(resultsOnly));
        params.put(new QName("internal"), new XdmAtomicValue(options.additional()));
        java.util.List<XdmAtomicValue> relaxed = new java.util.ArrayList<>();
        options.relaxedRules().forEach((id, reason) ->
                relaxed.add(new XdmAtomicValue(reason == null || reason.isBlank() ? id : id + "|" + reason)));
        params.put(new QName("relaxedRules"), new net.sf.saxon.s9api.XdmValue(relaxed));
        params.put(new QName("tolerance"), new XdmAtomicValue(options.tolerance()));
        params.put(new QName("toleranceWarning"), new XdmAtomicValue(options.toleranceWarning()));
        params.put(new QName("lookThroughLimitAsset"), new XdmAtomicValue(options.lookThroughAsset()));
        params.put(new QName("lookThroughLimitTotal"), new XdmAtomicValue(options.lookThroughTotal()));
        params.put(new QName("maxLookThroughRows"), new XdmAtomicValue(options.maxLookThroughRows()));
        transformer.setStylesheetParameters(params);
    }

    private static StreamSource source(String xml, String documentName) {
        StreamSource source = new StreamSource(new StringReader(xml));
        source.setSystemId(systemId(documentName));
        return source;
    }

    /** @return a URI whose last segment is the document's file name (the header checks read it) */
    static String systemId(String documentName) {
        String name = documentName == null || documentName.isBlank() ? "report.xml" : documentName;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        try {
            return new URI("file", null, "/" + name, null).toASCIIString();
        } catch (URISyntaxException e) {
            return "file:/report.xml";
        }
    }

    /**
     * Sets where the rule stylesheet in use is (the active taxonomy's copy); a supplier answering {@code null} - or
     * {@code null} itself - means the bundled stylesheet.
     */
    public static void setRulesLocator(java.util.function.Supplier<java.nio.file.Path> locator) {
        rulesLocator = locator == null ? () -> null : locator;
    }

    /** @return the rule stylesheet in use, or {@code null} for the bundled one */
    public static java.nio.file.Path rulesFile() {
        try {
            java.nio.file.Path file = rulesLocator.get();
            return file != null && java.nio.file.Files.isRegularFile(file) ? file : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** @return a key that changes when the file changes ({@code bundled} for the bundled stylesheet) */
    static String rulesKey(java.nio.file.Path file) {
        if (file == null) {
            return "bundled";
        }
        try {
            return file.toAbsolutePath() + "|" + java.nio.file.Files.getLastModifiedTime(file).toMillis() + "|"
                    + java.nio.file.Files.size(file);
        } catch (IOException e) {
            return file.toAbsolutePath().toString();
        }
    }

    private static XsltExecutable stylesheet() throws SaxonApiException, IOException {
        java.nio.file.Path file = rulesFile();
        String key = rulesKey(file);
        Compiled compiled = pfqRules;
        if (compiled == null || !compiled.key().equals(key)) {
            synchronized (PkRuleCheck.class) {
                compiled = pfqRules;
                if (compiled == null || !compiled.key().equals(key)) {
                    compiled = new Compiled(key, compile(file));
                    pfqRules = compiled;
                }
            }
        }
        return compiled.executable();
    }

    private static XsltExecutable compile(java.nio.file.Path file) throws SaxonApiException, IOException {
        if (file != null) {
            try {
                return PROCESSOR.newXsltCompiler().compile(new StreamSource(file.toFile()));
            } catch (SaxonApiException e) {
                throw new SaxonApiException("The rule stylesheet " + file + " has errors: " + e.getMessage(), e);
            }
        }
        try (InputStream in = PkRuleCheck.class.getResourceAsStream(PkRuleCatalog.PFQ_RULES)) {
            if (in == null) {
                throw new IOException("missing resource " + PkRuleCatalog.PFQ_RULES);
            }
            StreamSource source = new StreamSource(in);
            source.setSystemId(PkRuleCheck.class.getResource(PkRuleCatalog.PFQ_RULES).toExternalForm());
            return PROCESSOR.newXsltCompiler().compile(source);
        }
    }

    /** Reads the findings out of the result tree. */
    static List<Finding> findings(XdmNode results, PkLocator locator, PkRuleCatalog catalog) {
        return findings(results, locator, catalog, java.util.Set.of());
    }

    /**
     * Reads the findings out of the result tree; status {@code I} counts as a finding only for a relaxed rule (for
     * every other rule it is a key figure without a limit).
     */
    static List<Finding> findings(XdmNode results, PkLocator locator, PkRuleCatalog catalog,
                                  java.util.Set<String> relaxed) {
        List<Finding> findings = new ArrayList<>();
        for (XdmNode root : results.children()) {
            if (root.getNodeKind() != XdmNodeKind.ELEMENT) {
                continue;
            }
            for (XdmNode vrg : elements(root, "vrg")) {
                String nr = attr(vrg, "nr");
                for (XdmNode grp : elements(vrg, "grp")) {
                    String group = attr(grp, "id");
                    for (XdmNode child : elements(grp, null)) {
                        String name = child.getNodeName().getLocalName();
                        if ("c".equals(name)) {
                            add(findings, child, null, nr, group, locator, catalog, relaxed);
                        } else if ("row".equals(name)) {
                            for (XdmNode c : elements(child, "c")) {
                                add(findings, c, child, nr, group, locator, catalog, relaxed);
                            }
                        }
                    }
                }
            }
        }
        return findings;
    }

    private static void add(List<Finding> findings, XdmNode c, XdmNode row, String vrg, String group,
                            PkLocator locator, PkRuleCatalog catalog, java.util.Set<String> relaxed) {
        String status = attr(c, "s");
        String id = attr(c, "id");
        // "I" is a key figure without a limit (shown in the report), not a finding - unless the rule is relaxed
        if (!("E".equals(status) || "W".equals(status) || ("I".equals(status) && relaxed.contains(id)))) {
            return;
        }
        PkRuleCatalog.Rule rule = catalog.rule(id);
        if (rule == null) {
            rule = new PkRuleCatalog.Rule(id, "", group, status, id, "");
        }
        String key = attr(c, "key");
        String object = row != null ? attr(row, "key") : key;
        if (row != null && !key.isEmpty() && !key.equals(object)) {
            object = object + " · " + key;
        }
        // the position the check is about: its asset key (an ISIN or the fund's own id) and title, for grouping
        String asset = row != null ? attr(row, "key") : "";
        String title = row != null ? attr(row, "title") : "";
        findings.add(new Finding(rule, status, vrg, object, detail(c), line(c, row, vrg, group, locator), asset, title));
    }

    /** @return the detail text of a check: its {@code d} attribute, or actual/expected/difference */
    static String detail(XdmNode c) {
        String d = attr(c, "d");
        String unit = attr(c, "u");
        if (!attr(c, "soll").isEmpty()) {
            String amounts = I18n.t("PkRuleCheck.amounts", format(attr(c, "ist"), unit), format(attr(c, "soll"), unit),
                    format(attr(c, "diff"), unit));
            return d.isEmpty() ? amounts : d + " (" + amounts + ")";
        }
        if (d.isEmpty() && !attr(c, "ist").isEmpty() && "%".equals(unit)) {
            return format(attr(c, "ist"), unit);
        }
        return d;
    }

    /** @return a number in the German format of the FMA texts ({@code 1.234,56}, {@code 12,5 %}) */
    static String format(String value, String unit) {
        BigDecimal number;
        try {
            number = new BigDecimal(value.strip());
        } catch (NumberFormatException e) {
            return value;
        }
        DecimalFormat format = new DecimalFormat("n".equals(unit) ? "#,##0" : "#,##0.00",
                DecimalFormatSymbols.getInstance(Locale.GERMANY));
        String text = format.format(number);
        if ("%".equals(unit)) {
            return text + " %";
        }
        return "€".equals(unit) ? text + " €" : text;
    }

    /** @return the line a finding belongs to; the template, then the root when the object is not found */
    static int line(XdmNode c, XdmNode row, String vrg, String group, PkLocator locator) {
        String key = attr(c, "key");
        int line = 0;
        if ("gesamt".equals(vrg)) {
            Matcher m = VRG_ROW.matcher(key);
            if (m.matches()) {
                line = factOrTemplate(locator, m.group(1), m.group(2));
            } else if (PkLocator.templateOfRow(key) != null) {
                line = factOrTemplate(locator, "0", key);
            }
            return line > 0 ? line : locator.rootLine();
        }
        if (row != null) {
            String rowKey = attr(row, "key");
            if ("lt".equals(group)) {
                String fund = attr(row, "fund");
                line = fund.isEmpty() ? 0 : locator.lookThrough(vrg, fund, rowKey);
                if (line == 0) {
                    line = locator.entry("PK.006.03", vrg, fund.isEmpty() ? rowKey : fund.split(", ")[0]);
                }
                if (line == 0) {
                    line = locator.template("PK.006.03", vrg);
                }
            } else {
                String tpl = "true".equals(attr(row, "orphan")) ? "PK.006.02.01.02" : "PK.006.02.01.01";
                line = locator.entry(tpl, vrg, rowKey);
                if (line == 0) {
                    line = locator.template(tpl, vrg);
                }
            }
        } else if (PkLocator.templateOfRow(key) != null) {
            line = factOrTemplate(locator, vrg, key);
        }
        if (line == 0) {
            line = locator.template(templateOfGroup(group), vrg);
        }
        if (line == 0) {
            line = locator.template("PK.000.01", vrg);
        }
        return line > 0 ? line : locator.rootLine();
    }

    private static int factOrTemplate(PkLocator locator, String vrg, String row) {
        String tpl = PkLocator.templateOfRow(row);
        int line = locator.fact(tpl, vrg, row);
        return line > 0 ? line : locator.template(tpl, vrg);
    }

    private static String templateOfGroup(String group) {
        return switch (group) {
            case "fb800", "abgl", "alloc" -> "PK.800.01";
            case "fb900" -> "PK.900.01";
            case "assets" -> "PK.006.02.01.01";
            case "lt" -> "PK.006.03";
            default -> "PK.000.01";
        };
    }

    private static Iterable<XdmNode> elements(XdmNode parent, String name) {
        List<XdmNode> list = new ArrayList<>();
        for (XdmNode child : parent.children()) {
            if (child.getNodeKind() == XdmNodeKind.ELEMENT
                    && (name == null || name.equals(child.getNodeName().getLocalName()))) {
                list.add(child);
            }
        }
        return list;
    }

    private static String attr(XdmNode node, String name) {
        String value = node.getAttributeValue(new QName(name));
        return value == null ? "" : value;
    }
}
