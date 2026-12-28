---
paths:
  - "src/**/service/finance/**"
  - "src/**/plugins/**"
  - "src/**/Identifier*"
  - "src/**/ValidationRunner*"
  - "src/**/ProblemsPanel*"
  - "src/**/*Settings.java"
  - "src/**/cli/Lei*"
  - "src/**/cli/Isin*"
  - "src/**/cli/Mic*"
  - "src/test/**/OnlineFakes*"
  - "docs/industry/**"
---

# Online identifier lookup (GLEIF, ESMA FIRDS, OpenFIGI, ISO 10383 MICs)

Shared cache `service/finance/lookup/LookupCache<R>` (memory + JSON file, codec, `Fetcher`).
LEIs, `service/finance/gleif/`: `GleifClient` (`api.gleif.org/api/v1/lei-records?filter[lei]=…`, 200 per request, ≤ 1
request/s, `ConnectionService.fetchBinary`, only valid check digits), `LeiRecord` (+ `problem()`: unknown/RETIRED/
ANNULLED… = error, LAPSED/INACTIVE = warning, PENDING = info), `LeiCache` (`~/.freeXmlToolkit/gleif/cache.json`),
`LeiScanner`, `GleifCheck`, `Gleif` (shared cache + `setCache`, `gleif.onValidation` / `gleif.hover` / `gleif.cacheHours`,
policy `gleif.allowed`, `setValidationOverride`).
ISINs, `service/finance/isin/`: `IsinLookup` (ESMA FIRDS Solr `registers.esma.europa.eu/solr/esma_registers_firds/select`,
100 ISINs per request, 25 then 10 for the rest after a gateway error (its gateway gives up after 20 s), grouped by isin + `facet.pivot=isin,status` (TERM/CANC = ended venues); the rest at OpenFIGI
`POST api.openfigi.com/v3/mapping` - 10 jobs/request and 25 requests/min without key, 100 with `X-OPENFIGI-APIKEY` via
`ConnectionService.postJson(…, headers)` (32 MB answers)), `IsinRecord` (+ `problem()`: unknown to both = warning, no EU
venue / not in FIRDS without OpenFIGI = info), `IsinScanner` (country prefix + check digit), `IsinPairs` (XML: CFI-named element with a 6-letter value, or a valid LEI
inside an `Issr`/`Issuer`/`Emittent` element ↔ the one ISIN in its nearest ≤ 3 / ≤ 5 ancestors; `cfiMatches` treats `X`
as wildcard → `IdentifierCheck` rules `ISIN-CFI` / `ISIN-ISSUER` against FIRDS), `Isin` (shared `Isin.Cache`
keyed per OpenFIGI mode (`#firds`), `~/.freeXmlToolkit/isin/cache.json`, settings `isin.onValidation` / `isin.hover` /
`isin.openfigi` (default on) / `isin.openfigi.apiKey` (encrypted, env `FXT_OPENFIGI_APIKEY`) / `isin.cacheHours`, policy
`isin.allowed`, `isin.openfigi.allowed`, CLI overrides).
MICs, `service/finance/mic/`: no per-code request - `MicList` downloads the whole ISO 10383 CSV
(`iso20022.org/.../ISO10383_MIC.csv`, ~590 KB, own RFC 4180 reader `MicList.Csv`) to `~/.freeXmlToolkit/mic/`, parses
by mtime, `refresh()` parses before an atomic write (a bad answer keeps the old file), `lookup(set, maxAge)` downloads
synchronously only without a file, else refreshes a stale list on a virtual thread; `MicRecord` (+ `problem()`: EXPIRED
= warning; `unknown(mic)` = error; `isNoMarket` XXXX/XOFF never a finding; `LIST_URL` as link), `MicElements` (StAX, by
element name: StockMarket, Exchange, TradVn, TradgVn, MIC, MICIdentifier, AIIExchangeCode, MarketCode only with sibling
MarketCodeType=MIC; value `[A-Z0-9]{4}`), `Mic` (settings `mic.onValidation`, `mic.maxAgeDays` default 7, policy
`mic.allowed`, `setValidationOverride`). Source `MIC`, rules `MIC-UNKNOWN` / `MIC-EXPIRED`, `ProblemCategory.MIC_*`,
`ProblemSubject.Kind.MIC`, Settings card `MicSettings` (Update now), `IdentifierKind.MIC` (FundsXML, ESMA, KAG panels),
CLI `mic`, `validate --mic`; `OnlineFakes.micList()` reads `src/test/resources/mic/ISO10383_MIC.csv` (15 real rows).
Combined: `service/finance/IdentifierCheck` (LEIs + ISINs + MICs, three parts, findings with source `GLEIF` / `ISIN` / `MIC`, `Failure` per source,
never throws; synthetic `XMPL` identifiers - `FinancialIdentifiers.isExampleLei/isExampleIsin` - are never sent, only
counted in `Result.examples`). Users: `ValidationRunner.identifierProblems` / `toProblems` (stage at the end of `runWithReport`),
`plugins/IdentifierChecker` (control in `IndustryPanel`, `FundsXmlPanel`, `PkMeldewesenPanel`: Look up at GLEIF / Look up
online, issuer LEI link), `IdentifierDocumentCheck` (`runOnActive(host, done)` → `Outcome`; merge via
`EditorHost.publishIdentifierCheck`; a later validation of the same text keeps the online findings per source unless it
checked that source itself; "Check Identifiers Online": Tools `menu-tools-identifiers-online`, `industry-identifiers-online`,
`fundsxml-identifiers-online`, `pk-identifiers-online`), `IdentifierHover`, links of the findings (`ValidationProblem.link` from `LeiRecord`/`IsinRecord.searchUrl` in `ValidationRunner.toProblems`; FIRDS record page = Solr `id` as `docId`, `IsinRecord.firdsId`; row link + "Open at …" in `ProblemsPanel`, test hook `linkOpener`), Settings cards `GleifSettings` / `IsinSettings`,
CLI `lei`, `isin` (`--no-openfigi`), `validate --gleif --isin` (the CLI ignores the "on validation" settings). Values leave
the computer only on a click or with those settings on. Tests: `OnlineFakes` (saved answers `gleif/lei-records.json`,
`isin/firds-select.json`, `isin/openfigi-mapping.json`). Docs: `docs/industry/identifier-lookup.md`.
