package org.fxt.freexmltoolkit.service.finance;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.service.finance.gleif.Gleif;
import org.fxt.freexmltoolkit.service.finance.gleif.GleifCheck;
import org.fxt.freexmltoolkit.service.finance.gleif.LeiCache;
import org.fxt.freexmltoolkit.service.finance.gleif.LeiRecord;
import org.fxt.freexmltoolkit.service.finance.isin.Isin;
import org.fxt.freexmltoolkit.service.finance.isin.IsinElements;
import org.fxt.freexmltoolkit.service.finance.isin.IsinLookup;
import org.fxt.freexmltoolkit.service.finance.isin.IsinPairs;
import org.fxt.freexmltoolkit.service.finance.isin.IsinRecord;
import org.fxt.freexmltoolkit.service.finance.isin.IsinScanner;
import org.fxt.freexmltoolkit.service.finance.mic.Mic;
import org.fxt.freexmltoolkit.service.finance.mic.MicElements;
import org.fxt.freexmltoolkit.service.finance.mic.MicList;
import org.fxt.freexmltoolkit.service.finance.mic.MicRecord;
import org.fxt.freexmltoolkit.service.progress.CancelledException;
import org.fxt.freexmltoolkit.service.progress.Progress;
import org.fxt.freexmltoolkit.service.progress.ProgressParts;

/**
 * Checks the identifiers of a document online: LEIs at GLEIF, ISINs at ESMA FIRDS (OpenFIGI for the rest), MICs against
 * the downloaded ISO 10383 list. One finding
 * per occurrence; a service that cannot be reached is reported in {@link Result#failures()} while the other part
 * still counts. Synthetic example identifiers ({@code XMPL…} LEIs, {@code CCXMPL…} ISINs) are never sent, only
 * counted in {@link Result#examples()}. Shared by the panels, the Tools menu, the validation stage and {@code fxt-cli}.
 */
public final class IdentifierCheck {

    /** Source and rule id of the ISIN findings (LEIs: {@link GleifCheck#SOURCE}, {@link GleifCheck#RULE}). */
    public static final String ISIN_SOURCE = "ISIN";
    public static final String ISIN_RULE = "ISIN-LOOKUP";
    /** A value the document declares as an ISIN ({@link IsinElements}) that is no valid ISIN. */
    public static final String ISIN_INVALID_RULE = "ISIN-INVALID";
    /** Rule id of a reported CFI code that does not agree with ESMA FIRDS. */
    public static final String CFI_RULE = "ISIN-CFI";
    /** Rule id of a reported issuer LEI that does not agree with ESMA FIRDS. */
    public static final String ISSUER_RULE = "ISIN-ISSUER";
    /** Source of the MIC findings (the ISO 10383 list, checked on this computer). */
    public static final String MIC_SOURCE = "MIC";
    /** Rule id of a MIC that is not in the ISO 10383 list. */
    public static final String MIC_UNKNOWN_RULE = "MIC-UNKNOWN";
    /** Rule id of a MIC the list marks as expired. */
    public static final String MIC_EXPIRED_RULE = "MIC-EXPIRED";

    /** Severity of a finding. */
    public enum Severity { ERROR, WARNING, INFO }

    /** A finding: 1-based line and column. */
    public record Finding(String source, String rule, Severity severity, int line, int column, String id, String message) {
    }

    /** A service that could not be asked: the findings' source ({@code GLEIF} / {@code ISIN}) and why. */
    public record Failure(String source, String message) {
    }

    /** All sources of the findings. */
    public static final java.util.Set<String> SOURCES = java.util.Set.of(GleifCheck.SOURCE, ISIN_SOURCE, MIC_SOURCE);

    /**
     * @param leis     distinct LEIs checked (0 when LEIs were not checked)
     * @param isins    distinct ISINs checked
     * @param findings the findings in text order
     * @param failures why a service could not be asked
     * @param leiRecords  GLEIF's answers
     * @param isinRecords the ISIN answers
     * @param examples    distinct synthetic example LEIs and ISINs that were not looked up
     * @param unchecked   identifiers a service could not be asked about (failure or cancellation)
     * @param cancelled   whether the user cancelled the check (the findings cover what was answered before)
     * @param mics        distinct MICs checked against the ISO 10383 list
     * @param micRecords  the list's entries for them (a MIC missing here is not in the list)
     */
    public record Result(int leis, int isins, List<Finding> findings, List<Failure> failures,
                         Map<String, LeiRecord> leiRecords, Map<String, IsinRecord> isinRecords, int examples,
                         int unchecked, boolean cancelled, int mics, Map<String, MicRecord> micRecords) {

        public Result(int leis, int isins, List<Finding> findings, List<Failure> failures,
                      Map<String, LeiRecord> leiRecords, Map<String, IsinRecord> isinRecords, int examples,
                      int unchecked, boolean cancelled) {
            this(leis, isins, findings, failures, leiRecords, isinRecords, examples, unchecked, cancelled, 0, Map.of());
        }

        public Result(int leis, int isins, List<Finding> findings, List<Failure> failures,
                      Map<String, LeiRecord> leiRecords, Map<String, IsinRecord> isinRecords, int examples) {
            this(leis, isins, findings, failures, leiRecords, isinRecords, examples, 0, false);
        }
    }

    private IdentifierCheck() {
    }

    /**
     * Runs a check of the application (not the CLI) with telemetry: while it runs the session is marked as doing an
     * online lookup (a session that dies meanwhile is reported with that reason), afterwards one
     * {@code identifier_check} event tells how many identifiers were asked, how long it took and how it ended.
     *
     * @param trigger {@code panel | menu | validation}
     * @param text    the checked text (only its length is sent)
     * @param check   the check itself
     * @return the check's result
     */
    public static Result observed(String trigger, CharSequence text, java.util.function.Supplier<Result> check) {
        long started = System.nanoTime();
        noteActivity(org.fxt.freexmltoolkit.service.telemetry.SessionMarker.ACTIVITY_ONLINE_LOOKUP);
        try {
            Result result = check.get();
            org.fxt.freexmltoolkit.service.telemetry.UsageEvents.identifierCheck(trigger, text == null ? 0 : text.length(),
                    (System.nanoTime() - started) / 1_000_000, result.leis(), result.isins(), result.mics(),
                    result.findings().size(), result.examples(), result.unchecked(), result.cancelled(),
                    result.failures().stream().map(Failure::source).toList());
            return result;
        } finally {
            noteActivity("");
        }
    }

    private static void noteActivity(String activity) {
        try {
            org.fxt.freexmltoolkit.service.telemetry.Telemetry.get().noteSessionActivity(activity);
        } catch (Throwable ignored) {
            // telemetry must never disturb the check
        }
    }

    /** @return whether any online check is allowed */
    public static boolean anyAllowed() {
        return Gleif.allowed() || Isin.allowed() || Mic.allowed();
    }

    /** Checks with the application's caches; each part only when allowed and asked for. */
    public static Result check(CharSequence text, boolean leis, boolean isins) {
        return check(text, leis && Gleif.allowed() ? Gleif.cache() : null, isins && Isin.allowed() ? Isin.cache() : null);
    }

    /** Checks with the given caches ({@code null} = that part is not checked). Never throws. */
    public static Result check(CharSequence text, LeiCache leiCache, Isin.Cache isinCache) {
        return check(text, leiCache, isinCache, Progress.NONE);
    }

    /** Checks with the application's caches, reporting progress; each part only when allowed and asked for. */
    public static Result check(CharSequence text, boolean leis, boolean isins, Progress progress) {
        return check(text, leis, isins, false, progress);
    }

    /** As {@link #check(CharSequence, boolean, boolean, Progress)}, with the MICs against the ISO 10383 list. */
    public static Result check(CharSequence text, boolean leis, boolean isins, boolean mics, Progress progress) {
        return check(text, leis && Gleif.allowed() ? Gleif.cache() : null, isins && Isin.allowed() ? Isin.cache() : null,
                mics && Mic.allowed() ? Mic.list() : null, progress);
    }

    /**
     * Checks with the given caches ({@code null} = that part is not checked), GLEIF and the ISIN services side by side.
     * Never throws: a service that fails becomes a {@link Failure}; a cancelled run ({@link Result#cancelled()})
     * reports the identifiers answered before. Either way the answers got so far are cached, so the next run asks
     * only for the rest.
     */
    public static Result check(CharSequence text, LeiCache leiCache, Isin.Cache isinCache, Progress progress) {
        return check(text, leiCache, isinCache, null, progress);
    }

    /**
     * As {@link #check(CharSequence, LeiCache, Isin.Cache, Progress)}, and the MICs against {@code micList}
     * ({@code null} = not checked). Never throws.
     */
    public static Result check(CharSequence text, LeiCache leiCache, Isin.Cache isinCache, MicList micList,
                               Progress progress) {
        ProgressParts parts = new ProgressParts(progress, 3);
        java.util.concurrent.CompletableFuture<GleifCheck.Result> leiPart = leiCache == null
                ? java.util.concurrent.CompletableFuture.completedFuture(null)
                : java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try {
                        return GleifCheck.check(text, leiCache, parts.part(0));
                    } finally {
                        parts.finished(0);
                    }
                }, runnable -> Thread.ofVirtual().name("identifier-check-gleif").start(runnable));
        IsinPart isinPart = isinCache == null ? null : checkIsins(text, isinCache, parts.part(1));
        parts.finished(1);
        MicPart micPart = micList == null ? null : checkMics(text, micList, parts.part(2));
        parts.finished(2);
        GleifCheck.Result lei = leiPart.join();

        List<Finding> findings = new ArrayList<>();
        List<Failure> failures = new ArrayList<>();
        int leiCount = 0;
        int examples = 0;
        int unchecked = 0;
        boolean cancelled = false;
        Map<String, LeiRecord> leiRecords = Map.of();
        if (lei != null) {
            leiCount = lei.leis();
            examples += lei.examples();
            leiRecords = lei.records();
            unchecked += lei.unchecked();
            cancelled |= lei.cancelled();
            if (lei.failure() != null) {
                failures.add(new Failure(GleifCheck.SOURCE, withUnchecked(lei.failure(), lei.unchecked())));
            }
            for (GleifCheck.Finding f : lei.findings()) {
                findings.add(new Finding(GleifCheck.SOURCE, f.rule(), switch (f.severity()) {
                    case ERROR -> Severity.ERROR;
                    case WARNING -> Severity.WARNING;
                    case INFO -> Severity.INFO;
                }, f.line(), f.column(), f.lei(), f.message()));
            }
        }
        int isinCount = 0;
        Map<String, IsinRecord> isinRecords = Map.of();
        if (isinPart != null) {
            isinCount = isinPart.count();
            examples += isinPart.examples();
            isinRecords = isinPart.records();
            unchecked += isinPart.unchecked();
            cancelled |= isinPart.cancelled();
            if (isinPart.failure() != null) {
                failures.add(new Failure(ISIN_SOURCE, withUnchecked(isinPart.failure(), isinPart.unchecked())));
            }
            findings.addAll(isinPart.findings());
        }
        int micCount = 0;
        Map<String, MicRecord> micRecords = Map.of();
        if (micPart != null) {
            micCount = micPart.count();
            micRecords = micPart.records();
            if (micPart.failure() != null) {
                failures.add(new Failure(MIC_SOURCE, withUnchecked(micPart.failure(), micPart.count())));
                unchecked += micPart.count();
            }
            findings.addAll(micPart.findings());
        }
        findings.sort(Comparator.comparingInt(Finding::line).thenComparingInt(Finding::column));
        return new Result(leiCount, isinCount, findings, failures, leiRecords, isinRecords, examples, unchecked, cancelled,
                micCount, micRecords);
    }

    /** The outcome of the MIC part. */
    private record MicPart(int count, Map<String, MicRecord> records, List<Finding> findings, String failure) {
    }

    /**
     * The MICs of the document against the ISO 10383 list: not in the list = error, expired = warning; {@code XXXX}
     * and {@code XOFF} ("no market", "off exchange") are never a finding. Nothing of the document is sent.
     */
    private static MicPart checkMics(CharSequence text, MicList list, Progress progress) {
        progress.message(org.fxt.freexmltoolkit.i18n.I18n.t("Progress.checking-mics"));
        List<MicElements.Found> found = MicElements.scan(text.toString()).stream()
                .filter(f -> !MicRecord.isNoMarket(f.mic())).toList();
        java.util.Set<String> distinct = new java.util.LinkedHashSet<>();
        found.forEach(f -> distinct.add(f.mic()));
        if (distinct.isEmpty()) {
            return new MicPart(0, Map.of(), List.of(), null);
        }
        Map<String, MicRecord> records;
        try {
            records = list.lookup(distinct, Mic.maxAge());
        } catch (java.io.IOException | RuntimeException e) {
            return new MicPart(distinct.size(), Map.of(), List.of(),
                    "The ISO 10383 MIC list could not be downloaded: " + e.getMessage());
        }
        List<Finding> findings = new ArrayList<>();
        for (MicElements.Found f : found) {
            MicRecord rec = records.get(f.mic());
            if (rec == null) {
                findings.add(new Finding(MIC_SOURCE, MIC_UNKNOWN_RULE, Severity.ERROR, f.line(), f.column(), f.mic(),
                        MicRecord.unknown(f.mic()).message()));
            } else if (rec.problem() != null) {
                findings.add(new Finding(MIC_SOURCE, MIC_EXPIRED_RULE, Severity.WARNING, f.line(), f.column(), f.mic(),
                        rec.problem().message()));
            }
        }
        return new MicPart(distinct.size(), records, findings, null);
    }

    /** The outcome of the ISIN part. */
    private record IsinPart(int count, int examples, Map<String, IsinRecord> records, List<Finding> findings,
                            String failure, int unchecked, boolean cancelled) {
    }

    private static IsinPart checkIsins(CharSequence text, Isin.Cache isinCache, Progress progress) {
        progress.message(org.fxt.freexmltoolkit.i18n.I18n.t("Progress.scanning-isins"));
        var all = IsinScanner.scan(text);
        var occurrences = all.stream().filter(o -> !FinancialIdentifiers.isExampleIsin(o.isin())).toList();
        var distinct = IsinScanner.distinct(occurrences);
        int examples = IsinScanner.distinct(all).size() - distinct.size();
        // values the document declares as ISINs but that are none: the scanner cannot see them (no check digit)
        List<Finding> invalid = invalidDeclaredIsins(text);
        if (distinct.isEmpty()) {
            return new IsinPart(0, examples, Map.of(), invalid, null, 0, false);
        }
        Map<String, IsinRecord> records;
        String failure = null;
        boolean cancelled = false;
        try {
            records = isinCache.lookup(distinct, progress);
        } catch (IsinLookup.LookupException e) {
            failure = e.getMessage();
            records = answered(distinct, isinCache);
        } catch (CancelledException e) {
            cancelled = true;
            records = answered(distinct, isinCache);
        }
        Map<String, IsinRecord> got = records;
        int unchecked = (int) distinct.stream().filter(i -> !got.containsKey(i)).count();
        List<Finding> findings = new ArrayList<>(invalid);
        for (IsinScanner.Occurrence o : occurrences) {
            IsinRecord rec = records.get(o.isin());
            IsinRecord.Problem p = rec == null ? null : rec.problem();
            if (p != null) {
                findings.add(new Finding(ISIN_SOURCE, ISIN_RULE,
                        p.severity() == IsinRecord.Severity.WARNING ? Severity.WARNING : Severity.INFO,
                        o.line(), o.column(), o.isin(), p.message()));
            }
        }
        // reported CFI codes and issuer LEIs against FIRDS
        for (IsinPairs.Pair pair : IsinPairs.scan(text.toString())) {
            IsinRecord rec = records.get(pair.isin());
            if (rec == null || rec.source() != IsinRecord.Source.FIRDS) {
                continue;
            }
            String about = rec.name() == null ? "" : " (" + rec.name() + ")";
            if (pair.kind() == IsinPairs.Kind.CFI && rec.cfi() != null && !IsinPairs.cfiMatches(pair.value(), rec.cfi())) {
                findings.add(new Finding(ISIN_SOURCE, CFI_RULE, Severity.WARNING, pair.line(), pair.column(),
                        pair.isin(), "The reported CFI code " + pair.value() + " of ISIN " + pair.isin()
                        + " differs from ESMA FIRDS: " + rec.cfi() + about + "."));
            } else if (pair.kind() == IsinPairs.Kind.ISSUER_LEI && rec.issuerLei() != null
                    && !rec.issuerLei().equals(pair.value())) {
                findings.add(new Finding(ISIN_SOURCE, ISSUER_RULE, Severity.WARNING, pair.line(), pair.column(),
                        pair.isin(), "The reported issuer LEI " + pair.value() + " of ISIN " + pair.isin()
                        + " differs from ESMA FIRDS: " + rec.issuerLei() + about + "."));
            }
        }
        return new IsinPart(distinct.size(), examples, records, findings, failure, unchecked, cancelled);
    }

    /**
     * The values an XML document declares as ISINs ({@code Wert_C1020PK = ISIN}, an {@code ISIN} element …) that are
     * no valid ISIN (form or check digit): an error each, found without asking any service.
     */
    static List<Finding> invalidDeclaredIsins(CharSequence text) {
        List<Finding> findings = new ArrayList<>();
        for (IsinElements.Found f : IsinElements.scan(text.toString())) {
            String value = f.value();
            if (FinancialIdentifiers.isExampleIsin(value) || IsinScanner.isIsin(value)) {
                continue;
            }
            String why = FinancialIdentifiers.checkIsin(value);
            if (why == null) {
                // the form and check digit are right, the country prefix is unknown
                why = "ISIN " + value + " has an unknown country prefix " + value.substring(0, 2) + ".";
            }
            findings.add(new Finding(ISIN_SOURCE, ISIN_INVALID_RULE, Severity.ERROR, f.line(), f.column(), value,
                    why + " The document declares it as an ISIN (" + f.declaredBy() + ")."));
        }
        return findings;
    }

    /** @return the answers already known for the ISINs (those a failed or cancelled run got before it ended) */
    private static Map<String, IsinRecord> answered(java.util.Set<String> isins, Isin.Cache cache) {
        Map<String, IsinRecord> known = new java.util.LinkedHashMap<>();
        for (String isin : isins) {
            cache.cached(isin).ifPresent(r -> known.put(isin, r));
        }
        return known;
    }

    /** Adds how many identifiers were not checked to a service's failure. */
    private static String withUnchecked(String failure, int unchecked) {
        return unchecked <= 0 ? failure
                : failure + " " + org.fxt.freexmltoolkit.i18n.I18n.t("Progress.not-checked-continue", unchecked);
    }
}
