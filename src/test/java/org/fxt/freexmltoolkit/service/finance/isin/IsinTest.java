package org.fxt.freexmltoolkit.service.finance.isin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.service.finance.IdentifierCheck;
import org.fxt.freexmltoolkit.service.finance.OnlineFakes;
import org.fxt.freexmltoolkit.service.finance.gleif.GleifClient;
import org.fxt.freexmltoolkit.service.finance.gleif.LeiCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ISIN lookups without the network: saved answers of ESMA FIRDS and OpenFIGI. */
class IsinTest {

    static final String APPLE = "US0378331005";
    static final String ETF = "IE00B4L5Y983";
    /** Made up, valid check digit, known to nobody. */
    static final String UNKNOWN = "AT000FXTST04";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-16T10:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path dir;

    @Test
    void firdsFirstOpenFigiForTheRest() throws Exception {
        OnlineFakes.REQUESTS.clear();
        Map<String, IsinRecord> records = OnlineFakes.isinLookup(true).lookup(List.of(APPLE, ETF.toLowerCase(), UNKNOWN, "DE0000000001"));
        assertEquals(List.of(APPLE, ETF, UNKNOWN), List.copyOf(records.keySet()), "invalid check digit skipped, upper case");
        IsinRecord etf = records.get(ETF);
        assertEquals(IsinRecord.Source.FIRDS, etf.source());
        assertEquals("iShares Core MSCI World UCITS ETF", etf.name());
        assertEquals("CEOGES", etf.cfi());
        assertEquals("549300QS4Q1IT6XCA514", etf.issuerLei());
        assertEquals(87, etf.totalVenues());
        assertEquals(51, etf.activeVenues(), "UNCH + MODF, not TERM/CANC");
        assertNull(etf.problem());
        assertEquals("10000002", etf.firdsId());
        assertEquals("https://registers.esma.europa.eu/publication/details?core=esma_registers_firds&docId=10000002",
                etf.searchUrl(), "the record's own page in the ESMA register");
        assertEquals("ESVUFR", records.get(APPLE).cfi());
        IsinRecord unknown = records.get(UNKNOWN);
        assertFalse(unknown.found());
        assertEquals("https://www.openfigi.com/search#!?simpleSearchString=" + UNKNOWN, unknown.searchUrl());
        assertEquals(IsinRecord.Severity.WARNING, unknown.problem().severity());
        assertEquals(2, OnlineFakes.REQUESTS.size());
        assertTrue(OnlineFakes.REQUESTS.get(1).contains(UNKNOWN) && !OnlineFakes.REQUESTS.get(1).contains(APPLE),
                "only the ISIN FIRDS does not know goes to OpenFIGI: " + OnlineFakes.REQUESTS.get(1));

        OnlineFakes.REQUESTS.clear();
        IsinRecord firdsOnly = OnlineFakes.isinLookup(false).lookup(List.of(UNKNOWN)).get(UNKNOWN);
        assertEquals(IsinRecord.Severity.INFO, firdsOnly.problem().severity(), "without OpenFIGI: only a hint");
        assertEquals(1, OnlineFakes.REQUESTS.size());
    }

    @Test
    void openFigiAnswersAndBatches() throws Exception {
        String saved = new String(OnlineFakes.resource("/isin/openfigi-mapping.json"), StandardCharsets.UTF_8);
        Map<String, IsinRecord> figi = IsinLookup.parseOpenFigi(List.of(UNKNOWN, APPLE), saved, CLOCK.instant());
        assertEquals(List.of(APPLE), List.copyOf(figi.keySet()));
        assertEquals("BBG000B9XRY4", figi.get(APPLE).figi());
        assertEquals("AAPL", figi.get(APPLE).ticker());
        assertEquals("Common Stock", figi.get(APPLE).securityType());
        assertNull(figi.get(APPLE).problem());

        List<Integer> jobs = new ArrayList<>();
        String emptyFirds = "{\"grouped\":{\"isin\":{\"groups\":[]}}}";
        IsinLookup lookup = new IsinLookup(uri -> new IsinLookup.Response(200, emptyFirds.getBytes(StandardCharsets.UTF_8)),
                (uri, json, headers) -> {
                    int n = com.google.gson.JsonParser.parseString(json).getAsJsonArray().size();
                    jobs.add(n);
                    return new IsinLookup.Response(200, ("[" + "{\"warning\":\"No identifier found.\"},".repeat(n - 1)
                            + "{\"warning\":\"No identifier found.\"}]").getBytes(StandardCharsets.UTF_8));
                }, Clock.systemUTC(), true, null);
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            many.add(isin(String.format("AT000FXT%03d", i)));
        }
        lookup.lookup(many);
        assertEquals(List.of(10, 2), jobs, "10 jobs per OpenFIGI request without a key");

        IsinLookup tooMany = new IsinLookup(uri -> new IsinLookup.Response(200, emptyFirds.getBytes(StandardCharsets.UTF_8)),
                (uri, json, headers) -> new IsinLookup.Response(429, new byte[0]), Clock.systemUTC(), true, null);
        assertTrue(assertThrows(IsinLookup.LookupException.class, () -> tooMany.lookup(List.of(UNKNOWN)))
                .getMessage().contains("API key"));
        IsinLookup offline = new IsinLookup(uri -> {
            throw new IOException("no route to host");
        }, null, Clock.systemUTC(), true, null);
        assertTrue(assertThrows(IsinLookup.LookupException.class, () -> offline.lookup(List.of(APPLE)))
                .getMessage().contains("ESMA FIRDS could not be reached"));

        // a gateway timeout of the proxy is tried once more; a second one explains itself
        long pause = IsinLookup.GATEWAY_RETRY_MILLIS;
        IsinLookup.GATEWAY_RETRY_MILLIS = 1;
        try {
            int[] calls = {0};
            IsinLookup flaky = new IsinLookup(uri -> calls[0]++ == 0 ? new IsinLookup.Response(504, new byte[0])
                    : new IsinLookup.Response(200, emptyFirds.getBytes(StandardCharsets.UTF_8)), null, Clock.systemUTC(),
                    false, null);
            flaky.lookup(List.of(APPLE));
            assertEquals(2, calls[0], "one more try after HTTP 504");

            IsinLookup down = new IsinLookup(uri -> new IsinLookup.Response(504, new byte[0]), null, Clock.systemUTC(),
                    false, null);
            String message = assertThrows(IsinLookup.LookupException.class, () -> down.lookup(List.of(APPLE))).getMessage();
            assertTrue(message.contains("HTTP 504") && message.contains("no answer in time"), message);
        } finally {
            IsinLookup.GATEWAY_RETRY_MILLIS = pause;
        }
    }

    @Test
    void aRequestTooBigForTheGatewayIsAskedInSmallerOnes() throws Exception {
        String emptyFirds = "{\"grouped\":{\"isin\":{\"groups\":[]}}}";
        List<String> isins = isins(230);
        long pause = IsinLookup.GATEWAY_RETRY_MILLIS;
        IsinLookup.GATEWAY_RETRY_MILLIS = 1;
        try {
            for (int limit : new int[] {25, 10}) {
                List<Integer> sizes = new ArrayList<>();
                IsinLookup busy = new IsinLookup(uri -> {
                    int size = uri.getQuery().split("\\+OR\\+").length;
                    sizes.add(size);
                    return size > limit ? new IsinLookup.Response(504, new byte[0])
                            : new IsinLookup.Response(200, emptyFirds.getBytes(StandardCharsets.UTF_8));
                }, null, steppingClock(), false, null);
                assertEquals(isins, List.copyOf(busy.lookup(isins).keySet()), "every ISIN is answered");
                assertEquals(limit == 25 ? List.of(100, 25, 25) : List.of(100, 25, 10), sizes.subList(0, 3));
                assertEquals(230, sizes.stream().filter(s -> s <= limit).mapToInt(s -> s).sum(), "the rest stays small");
            }
            int[] calls = {0};
            IsinLookup down = new IsinLookup(uri -> {
                calls[0]++;
                return new IsinLookup.Response(504, new byte[0]);
            }, null, steppingClock(), false, null);
            assertThrows(IsinLookup.LookupException.class, () -> down.lookup(isins));
            assertEquals(3, calls[0], "100, 25 and 10 ISINs, then it gives up");
        } finally {
            IsinLookup.GATEWAY_RETRY_MILLIS = pause;
        }
    }

    /** Every look at the clock is two seconds later, so the pause between requests costs no time. */
    private static Clock steppingClock() {
        long[] now = {CLOCK.millis()};
        return new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return Instant.ofEpochMilli(now[0] += 2_000);
            }
        };
    }

    /** @return made up ISINs with valid check digits */
    private static List<String> isins(int count) {
        List<String> isins = new ArrayList<>();
        for (int i = 0; isins.size() < count; i++) {
            String body = "AT%09d".formatted(i);
            for (int digit = 0; digit < 10; digit++) {
                if (org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers.checkIsin(body + digit) == null) {
                    isins.add(body + digit);
                }
            }
        }
        return isins;
    }

    @Test
    void scannerFindsIsinsWithCountryAndCheckDigit() {
        String text = "<a>\n <ISIN>" + APPLE + "</ISIN>;" + ETF + "\nXX0378331005 DE0000000001 AB" + APPLE + "\n</a>";
        var found = IsinScanner.scan(text);
        assertEquals(List.of(APPLE, ETF), found.stream().map(IsinScanner.Occurrence::isin).toList(),
                "unknown country prefix, wrong check digit or glued to letters: no ISIN");
        assertEquals(2, found.get(0).line());
        assertEquals(8, found.get(0).column());
        assertEquals(APPLE, IsinScanner.at(text, text.indexOf(APPLE) + 4));
        assertNull(IsinScanner.at(text, text.lastIndexOf(APPLE) + 3));
        assertTrue(IsinScanner.isIsin("XS0000000009") || !IsinScanner.isIsin("XS0000000008"));
    }

    @Test
    void cacheKeepsAnswersInAFile() throws Exception {
        Path file = dir.resolve("isin/cache.json");
        int[] asked = {0};
        Isin.Cache cache = new Isin.Cache(file, Clock.systemUTC(), Duration.ofHours(1), () -> {
            asked[0]++;
            return OnlineFakes.isinLookup(true);
        });
        cache.lookup(List.of(ETF, UNKNOWN));
        cache.lookup(List.of(ETF, UNKNOWN));
        assertEquals(1, asked[0]);
        Isin.Cache reopened = new Isin.Cache(file, Clock.systemUTC(), Duration.ofHours(1), () -> {
            throw new AssertionError("no request");
        });
        assertEquals("CEOGES", reopened.cached(ETF).orElseThrow().cfi());
        assertEquals("10000002", reopened.cached(ETF).orElseThrow().firdsId());
        assertFalse(reopened.cached(UNKNOWN).orElseThrow().found());
    }

    @Test
    void aFirdsAnswerCachedWithoutDocumentIdIsAskedAgain() throws Exception {
        Path file = dir.resolve("isin/old-cache.json");
        int[] asked = {0};
        Isin.Cache cache = new Isin.Cache(file, Clock.systemUTC(), Duration.ofHours(1), () -> {
            asked[0]++;
            return OnlineFakes.isinLookup(true);
        });
        cache.lookup(List.of(ETF));
        // the file as version 3.3.0 wrote it: no firdsId
        String old = java.nio.file.Files.readString(file).replaceAll(",?\\s*\"firdsId\"\\s*:\\s*\"[0-9]+\"", "");
        assertFalse(old.contains("firdsId"), old);
        java.nio.file.Files.writeString(file, old);
        Isin.Cache reopened = new Isin.Cache(file, Clock.systemUTC(), Duration.ofHours(1), () -> {
            asked[0]++;
            return OnlineFakes.isinLookup(true);
        });
        assertTrue(reopened.cached(ETF).isEmpty(), "an answer without the register page is not used");
        assertEquals("10000002", reopened.lookup(List.of(ETF)).get(ETF).firdsId());
        assertEquals(2, asked[0]);
    }

    @Test
    void anAnswerWithoutDocumentIdLinksTheRegisterSearch() {
        IsinRecord old = new IsinRecord(ETF, IsinRecord.Source.FIRDS, "ETF", null, null, null, 1, 1, null, null, null, null,
                false, java.time.Instant.now(), null);
        assertEquals("https://registers.esma.europa.eu/publication/searchRegister?core=esma_registers_firds", old.searchUrl());
        IsinRecord odd = new IsinRecord(ETF, IsinRecord.Source.FIRDS, "ETF", null, null, null, 1, 1, null, null, null, null,
                false, java.time.Instant.now(), "1&x=<b>");
        assertEquals(old.searchUrl(), odd.searchUrl(), "an id that is not a plain token never goes into the URL");
    }

    @Test
    void identifierCheckCombinesLeisAndIsins() {
        String text = "<r>\n<LEI>5299009FXTMMFCP00069</LEI>\n<ISIN>" + UNKNOWN + "</ISIN>\n<ISIN>" + ETF + "</ISIN>\n</r>";
        LeiCache leis = new LeiCache(new GleifClient(uri -> new GleifClient.Response(200,
                OnlineFakes.resource("/gleif/lei-records.json")), Clock.systemUTC()), null, Clock.systemUTC(), Duration.ofHours(1));
        Isin.Cache isins = new Isin.Cache(null, Clock.systemUTC(), Duration.ofHours(1), () -> OnlineFakes.isinLookup(true));
        IdentifierCheck.Result result = IdentifierCheck.check(text, leis, isins);
        assertEquals(1, result.leis());
        assertEquals(2, result.isins());
        assertEquals(List.of("GLEIF:2", "ISIN:3"), result.findings().stream().map(f -> f.source() + ":" + f.line()).toList());
        assertTrue(result.failures().isEmpty());
        List<String> links = org.fxt.freexmltoolkit.controls.shell.editor.ValidationRunner.toProblems(result).stream()
                .map(org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem::link).toList();
        assertEquals(List.of("https://search.gleif.org/#/record/5299009FXTMMFCP00069",
                "https://www.openfigi.com/search#!?simpleSearchString=" + UNKNOWN), links);

        Isin.Cache offline = new Isin.Cache(null, Clock.systemUTC(), Duration.ofHours(1), () -> new IsinLookup(uri -> {
            throw new IOException("offline");
        }, null, Clock.systemUTC(), true, null));
        IdentifierCheck.Result half = IdentifierCheck.check(text, leis, offline);
        assertEquals(List.of("GLEIF"), half.findings().stream().map(IdentifierCheck.Finding::source).toList());
        assertEquals("ISIN", half.failures().getFirst().source());
        assertNull(org.fxt.freexmltoolkit.controls.shell.editor.ValidationRunner.toProblems(half).getFirst().link(),
                "a service that could not be asked has no entry to open");
        assertNotNull(IdentifierCheck.check(text, null, null));
    }

    @Test
    void exampleIdentifiersAreNotLookedUp() {
        assertTrue(org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers.isExampleIsin("ATXMPLF01010"));
        assertFalse(org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers.isExampleIsin("XMPL00000000"));
        assertFalse(org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers.isExampleIsin(ETF));
        assertTrue(org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers.isExampleLei("XMPL00FNDGLOBEQ00172"));
        assertFalse(org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers.isExampleLei("5299009FXTMMFCP00069"));

        String text = "<r>\n<LEI>XMPL00FNDGLOBEQ00172</LEI>\n<ISIN>ATXMPLF01010</ISIN>\n<ISIN>ATXMPLF01010</ISIN>\n</r>";
        // a service that is asked fails the test: the failure would show up in the result
        LeiCache leis = new LeiCache(new GleifClient(uri -> {
            throw new IOException("GLEIF must not be asked");
        }, Clock.systemUTC()), null, Clock.systemUTC(), Duration.ofHours(1));
        Isin.Cache isins = new Isin.Cache(null, Clock.systemUTC(), Duration.ofHours(1), () -> new IsinLookup(uri -> {
            throw new IOException("FIRDS must not be asked");
        }, null, Clock.systemUTC(), true, null));

        IdentifierCheck.Result result = IdentifierCheck.check(text, leis, isins);

        assertTrue(result.failures().isEmpty(), result.failures().toString());
        assertTrue(result.findings().isEmpty(), result.findings().toString());
        assertEquals(0, result.leis());
        assertEquals(0, result.isins());
        assertEquals(2, result.examples(), "one LEI and one ISIN, distinct");
    }

    @Test
    void cfiCodesArePairedWithTheirIsin() {
        String xml = """
                <Rpt>
                  <Hldg>
                    <AsstId>
                      <ClssfctnTp>CIOGES</ClssfctnTp>
                      <InstrmId><ISIN>IE00B4L5Y983</ISIN></InstrmId>
                    </AsstId>
                  </Hldg>
                  <Hldg>
                    <AsstId><ClssfctnTp>ESXXXX</ClssfctnTp><InstrmId><ISIN>US0378331005</ISIN></InstrmId></AsstId>
                  </Hldg>
                  <Both><CFI>DBFTFB</CFI><ISIN>IE00B4L5Y983</ISIN><ISIN>US0378331005</ISIN></Both>
                  <Note><ClssfctnTp>not a CFI</ClssfctnTp><ISIN>US0378331005</ISIN></Note>
                </Rpt>
                """;
        var pairs = IsinPairs.scan(xml);
        assertEquals(List.of("IE00B4L5Y983=CIOGES@4", "US0378331005=ESXXXX@9"),
                pairs.stream().map(p -> p.isin() + "=" + p.value() + "@" + p.line()).toList(),
                "two ISINs next to the CFI: ambiguous, no pair; a text that is no CFI: no pair");
        assertTrue(IsinPairs.scan("ISIN;CFI\nIE00B4L5Y983;CEOGES").isEmpty(), "not XML");
        assertTrue(IsinPairs.scan("<a><b>").isEmpty(), "not well-formed");

        assertTrue(IsinPairs.cfiMatches("CEOGES", "CEOGES"));
        assertTrue(IsinPairs.cfiMatches("CEXXXX", "CEOGES"), "X in the report: a construct");
        assertTrue(IsinPairs.cfiMatches("ESVUFR", "ESXXXX"));
        assertFalse(IsinPairs.cfiMatches("CIOGES", "CEOGES"));
        assertFalse(IsinPairs.cfiMatches("DBXXXX", "ESVUFR"));
    }

    @Test
    void aReportedCfiCodeThatDiffersFromFirdsIsAWarning() {
        String xml = "<Rpt>\n<AsstId>\n<ClssfctnTp>CIOGES</ClssfctnTp>\n<ISIN>" + ETF + "</ISIN>\n</AsstId>\n"
                + "<AsstId><ClssfctnTp>ESXXXX</ClssfctnTp><ISIN>" + APPLE + "</ISIN></AsstId>\n</Rpt>";
        Isin.Cache isins = new Isin.Cache(null, Clock.systemUTC(), Duration.ofHours(1), () -> OnlineFakes.isinLookup(true));
        IdentifierCheck.Result result = IdentifierCheck.check(xml, null, isins);
        assertEquals(1, result.findings().size(), result.findings().toString());
        IdentifierCheck.Finding f = result.findings().getFirst();
        assertEquals(IdentifierCheck.CFI_RULE, f.rule());
        assertEquals(3, f.line());
        assertTrue(f.message().contains("CIOGES") && f.message().contains("CEOGES"), f.message());
    }

    @Test
    void issuerLeisArePairedOnlyInsideAnIssuerElement() {
        String xml = """
                <AsstInf>
                  <MnyMktInstrmHldg>
                    <AsstId><InstrmId><ISIN>IE00B4L5Y983</ISIN></InstrmId></AsstId>
                    <PtyData>
                      <IssrData><PtyId><LEI>5299009FXTMMFCP00069</LEI></PtyId></IssrData>
                    </PtyData>
                  </MnyMktInstrmHldg>
                  <DerivHldg>
                    <AsstId><InstrmId><ISIN>US0378331005</ISIN></InstrmId></AsstId>
                    <PtyData><CtrPtyData><PtyId><LEI>5299009FXTMMFCP00069</LEI></PtyId></CtrPtyData></PtyData>
                  </DerivHldg>
                  <Scty><Id>US0378331005</Id><Issr><Id>HWUPKR0MPOU8FGXBT394</Id></Issr></Scty>
                </AsstInf>
                """;
        var pairs = IsinPairs.scan(xml);
        assertEquals(List.of("ISSUER_LEI IE00B4L5Y983=5299009FXTMMFCP00069@5", "ISSUER_LEI US0378331005=HWUPKR0MPOU8FGXBT394@12"),
                pairs.stream().map(p -> p.kind() + " " + p.isin() + "=" + p.value() + "@" + p.line()).toList(),
                "a counterparty's LEI is no issuer LEI");

        Isin.Cache isins = new Isin.Cache(null, Clock.systemUTC(), Duration.ofHours(1), () -> OnlineFakes.isinLookup(true));
        IdentifierCheck.Result result = IdentifierCheck.check(xml, null, isins);
        assertEquals(1, result.findings().size(), result.findings().toString());
        IdentifierCheck.Finding f = result.findings().getFirst();
        assertEquals(IdentifierCheck.ISSUER_RULE, f.rule());
        assertEquals(5, f.line());
        assertTrue(f.message().contains("5299009FXTMMFCP00069") && f.message().contains("549300QS4Q1IT6XCA514"), f.message());
    }

    /** @return the base with the check digit that makes it a valid ISIN */
    static String isin(String base11) {
        StringBuilder digits = new StringBuilder();
        for (char c : base11.toCharArray()) {
            digits.append(Character.digit(c, 36));
        }
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int d = digits.charAt(digits.length() - 1 - i) - '0';
            if (i % 2 == 0) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
        }
        return base11 + (10 - sum % 10) % 10;
    }
}
