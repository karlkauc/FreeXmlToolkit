# FinDatEx Templates (EMT, EET, EPT, TPT)

[FinDatEx](https://findatex.eu) (Financial Data Exchange Templates) publishes the data templates
with which fund manufacturers pass product data to distributors and insurers. The **FinDatEx**
extension checks such template files — CSV or Excel, one file or a whole folder — against the field
definitions of the official specifications, the profiles of a regulation and the cross-field rules, gives
each file a quality score, writes Excel and HTML reports and creates new, empty template files.

It is one of the [industry extensions](index.md) and **off by default**.

![FinDatEx side panel with a TPT file](../img/plugin-findatex.png)

## Supported templates

| Template | Versions | Purpose | Fields |
|---|---|---|---|
| **EMT** — European MiFID Template | V4.2, V4.3 | target market and costs under MiFID II | 111 / 114 |
| **EET** — European ESG Template | V1.1.2, V1.1.3 | sustainability data under SFDR and MiFID | 616 |
| **EPT** — European PRIIPs Template | V2.0, V2.1 (version value `V20`, `V21` or `V21UK`) | data for the PRIIPs KID | 123 / 144 |
| **TPT** — Solvency II Tripartite Template | V7.0, V8.0 | look-through of fund holdings for insurers | 152 / 154 |

FinDatEx publishes no XML Schema: the templates are exchanged as CSV or Excel files. The extension
carries, for every field, its code, definition, codification and — per [profile](#profiles) — the flag
M(andatory) / C(onditional) / O(ptional) / I(ndicative) / N(o longer maintained), for TPT also the CIC
categories and sub-categories the field applies to. The definitions are part of the application and are
updated with it.

**Versions:** a file is checked against the version its version field names — `V7.0`, `V7`, `7.0`,
`TPT V7.0` and `V7.0 (official) dated 25 November 2024` all mean TPT V7.0. A file naming another
version is checked against the newest known version not above it (TPT V6 → V7.0, which still has the
type columns 116, 120 and 141 that V8 dropped), else against the oldest; a value without a version
number is checked against the newest. The version is then reported as a warning.

**Identifier types:** an identification code is checked as an LEI (or ISIN) only when its type field says
1. With type 2 (another external code such as a VAT number) or 9 (internal / none) any text up to the
field's length is accepted. In TPT V8 the fields 115, 119 and 140 hold LEIs outright, because V8 no longer
maintains their type columns.

**TPT V7 and V8:** TPT V7 is required for the production of December 2026, V8 becomes mandatory
for the end-March 2027 production, and both may be used in the transition.

## Switching it on

1. Open **Settings → Extensions → INSTALLED EXTENSIONS**.
2. Tick **FinDatEx Templates (EMT, EET, EPT, TPT)** and save the settings.
3. Restart FreeXmlToolkit.

A table icon (**FinDatEx**) then appears in the Activity Bar. Administrators can keep it off with
`plugin.findatex.enabled=false`.

## Opening a file

**CSV files** open like any other file (File → Open, Explorer, drag & drop). The extension recognises a
template file by its version field anywhere in the first 200 000 characters:

| Template | Version field |
|---|---|
| EMT | `00001_EMT_Version` |
| EET | `00010_EET_Version` |
| EPT | `00001_EPT_Version` |
| TPT | `1000_TPT_Version` |

**Excel files** (`.xlsx`, `.xls`, `.xlsm`): click **Check Excel Template File…** in the side panel to open
the file and check it at once, or **Open Excel Template File…** to only open it. When you open a workbook
like any other file, the "Open Binary File" question offers **Check with FinDatEx** as well. The template may
be on any sheet: the first visible sheet that names a template's version field is taken (else the first
sheet). It opens as a new, semicolon-separated text document with the same name and `.csv`:

- every row keeps its number, so the line of a finding is the row in Excel;
- dates become `YYYY-MM-DD`, date and time `YYYY-MM-DD hh:mm:ss`;
- numbers are written without formatting (no thousands separator, decimal point);
- Excel booleans become `Y` / `N`; formulas are replaced by their last computed value;
- values containing `;`, quotes or line breaks are quoted.

Save the result if you want to keep it as CSV; the Excel file itself is not changed.

Template files - CSV files and opened workbooks alike - open in the **grid**, the Graphic view of CSV documents
(see [The grid](../reference/inspector.md#csv-grid)): one row per instrument, the header row with the field
codes fixed at the top, the row number being the row in Excel. After a check every cell with a finding is
coloured by its worst finding (red error, orange warning, blue hint) with the findings as tooltip, as on the
Source sheet of the [Excel report](#score-and-reports); a finding about a field the file has no column for
marks the row number. **Marked rows** shows only the instruments with findings, ↑ / ↓ go from one marked cell to
the next. Correct a value right in the cell and check again; the **Text** view shows the file as text.

### Layouts

Both layouts used in practice are recognised automatically:

**One instrument per row** under a header row of field codes:

```
00001_EMT_Version;00002_EMT_Producer_Name;00010_Financial_Instrument_Identifying_Data;…
V4.3;Example Asset Management;AT0000A0XYZ1;…
V4.3;Example Asset Management;AT0000A0XYZ2;…
```

**One field per row** (transposed), the field code in the first column and one instrument per
column:

```
1000_TPT_Version;V8.0;V8.0
1_Portfolio_identifying_data;AT0000A0ABC1;AT0000A0ABC1
12_CIC_code_of_the_instrument;DE31;XT72
14_Identification_code_of_the_instrument;DE0001102341;…
```

The header row may stand below title rows: it is looked for in the first 50 rows. The separator — `;`,
`,`, `|` or tab — is taken from the header row (the one that occurs most often), or from a first line
`sep=;` as Excel writes it. Quoted values (RFC 4180) may contain separators, line breaks and doubled
quotes. Empty rows (or empty columns in the transposed layout) are skipped.

### Column names

A column is matched to a field of the template by, in this order:

| Heading | Example for `12_CIC_code_of_the_instrument` |
|---|---|
| the field code | `12_CIC_code_of_the_instrument` |
| the field number alone | `12` |
| the number prefix (TPT) | `12_CIC code`, `12 CIC` |
| the FundsXML path of the TPT specification | `Portfolio / Position / …` |
| the code spelled loosely: upper/lower case, blanks, hyphens, leading zeros | `12 cic code of the instrument` |

Findings always name the field by its official code. A column that matches no field is reported once
as a warning (`… is no field of TPT V8.0`).

## The side panel

**ACTIVE DOCUMENT** — what the file is:

```
TPT V8.0 file · 2 instruments · 154 of 154 fields · one instrument per column
```

the template and the version in the file, the number of instruments, how many of the file's
columns are known fields of the template, and the layout when it is transposed.

**Check Active Document** runs the checks below and puts the findings into the **PROBLEMS** panel
below the editor: each with its rule id, grouped by instrument (ISIN) if you like, a click jumps to the
line. The panel itself shows the number of errors and warnings.

**Check Report (HTML)** opens the [report](#score-and-reports) of the active document as a page in a new tab.

**OPTIONS** — the [quality score](#score-and-reports) of the last check and the [profiles](#profiles) the
file is checked against.

**Actions:**

| Action | What it does |
|---|---|
| **Check Excel Template File…** | Opens an Excel template file as CSV text (see above) and checks it at once |
| **Open Excel Template File…** | Opens an Excel template file as CSV text without checking it |
| **Check with Online Lookups (GLEIF, FIRDS)** | Checks the active document and also asks the registers about its LEIs and ISINs (see [Online rules](#online-rules)) |
| **Export Excel Report…** | Writes the [Excel report](#score-and-reports) of the active document |
| **Check Folder…** | Checks every CSV, text and Excel file of a folder and writes one report for all of them (see [Folders and the command line](#folders-and-the-command-line)) |
| **New EMT V4.3 File** | A new file with the header row of all EMT fields and one row with the version and the current date and time (UTC) filled in |
| **New EET V1.1.3 File**, **New EPT V21 File**, **New TPT V7.0 File**, **New TPT V8.0 File** | The same for the other templates |
| **Check Identifiers Online** | The generic check of every LEI and ISIN anywhere in the document, as in the other extensions ([Online identifier lookup](identifier-lookup.md)); its findings go to the PROBLEMS panel only. **Check with Online Lookups** instead checks the template's identifier fields against each other (name, country, currency) and adds the findings to the FinDatEx check and its reports |

A recognised template file also shows a **FinDatEx TPT** (EMT, EET, EPT) mark in the status bar; a click
opens the side panel.

**CHECK AN IDENTIFIER** — **ISIN** (ISO 6166: form and check digit) and **LEI** (ISO 17442).

## Profiles

Whether a field must be filled depends on what the file is made for. The specifications carry one
column per regulation or recipient — a **profile**:

| Template | Profiles | Checked when nothing is chosen |
|---|---|---|
| TPT | Solvency II, NW 675, SST (FINMA), IORP / EIOPA / ECB | Solvency II |
| EET | SFDR Periodic, SFDR Pre-contract, SFDR Entity, MiFID Products, IDD Products, MiFID Distributors, IDD Insurers, Look-through (FoF) | every profile the file declares |
| EPT | PRIIPs KID, UCITS KIID (V2.0 only) | PRIIPs KID |
| EMT | one set of mandatory fields | — |

Tick the profiles under **OPTIONS** in the side panel. The boxes follow the template of the active
document; the choice is remembered per template (not per file) and used by the next check. With several
profiles ticked, a field is asked for when any of them asks for it, and the finding names them:
`the mandatory field is empty (Solvency II, SST (FINMA))`.

**EET:** a file states itself what it reports, with `Y` in its data reporting fields. Of the ticked
profiles only those the file declares are checked:

| Data reporting field | Profiles |
|---|---|
| `00060_EET_Data_Reporting_SFDR_Pre_Contractual` | SFDR Pre-contract |
| `00070_EET_Data_Reporting_SFDR_Periodic` | SFDR Periodic |
| `00080_EET_Data_Reporting_SFDR_Entity_Level` | SFDR Entity |
| `00090_EET_Data_Reporting_MiFID` | MiFID Products, MiFID Distributors |
| `00100_EET_Data_Reporting_IDD` | IDD Products, IDD Insurers |

## Checks

FinDatEx files are checked **from the side panel** (Check Active Document); they are no XML and
therefore not part of the Validation panel or `fxt-cli validate`.

Every finding carries a **rule id** (shown in the PROBLEMS panel, usable for filtering and grouping):

| Rule id | Severity | What it means |
|---|---|---|
| `COLUMN/DUPLICATE` | error | a field appears in two columns |
| `COLUMN/UNKNOWN` | warning | a column is no field of the template |
| `FILE/EMPTY` | warning | the file has no instruments |
| `FORMAT/<field>` | error | a value does not have the form or is not in the code list of its field |
| `ISIN/<field>/<type field>`, `LEI/<field>[/<type field>]` | error | an ISIN or LEI with a wrong form or check digit |
| `PRESENCE/<field>` | error | a field that is mandatory (M) for a chosen profile is empty or has no column |
| `COND_PRESENCE/<field>` | warning | TPT: a conditional field (C) is empty although the instrument's CIC code asks for it |
| `NOT_APPLICABLE/<field>` | warning | TPT V8: a field that is no longer maintained (N/A) has a value |
| `XF-…`, `EET-XF-…`, `EMT-XF-VERSION`, `EPT-XF-VERSION` | error or warning | a [cross-field rule](#cross-field-rules) |

`<field>` is the field's number in the specification (`12` for `12_CIC_code_of_the_instrument`, the NUM
column for EMT, EET and EPT).

Findings name the row (or, in the transposed layout, the instrument), the instrument's identifier
and the field:

```
Row 3 (AT0000A0XYZ2): 00045_Financial_Instrument_Performance_Fee "yes": expected one of Y, N.
Instrument 2 (DE0001102341): 12_CIC_code_of_the_instrument "D31": expected a CIC code like DE31 (…).
Row 2 (XS1234567890): 47_Issuer_identification_code: the mandatory field is empty (Solvency II).
```

The instrument's identifier is the identifying-data field of the template; in TPT
`14_Identification_code_of_the_instrument`.

### Values

Every filled value is checked against the type of its field:

| Field type | Expected | Example message |
|---|---|---|
| date | `YYYY-MM-DD` | `expected a date like 2026-01-31` |
| date and time | `YYYY-MM-DD hh:mm:ss` | `expected a date and time like 2026-01-31 14:30:00` |
| list of dates | dates separated by `;` or `/` | `expected dates like 2026-01-31, separated by ; or /` |
| number | a number with decimal point, optional exponent; percentages as fractions | `expected a number (decimal point, 5% = 0.05)` |
| whole number | an integer within the field's range | `expected a number from 1 to 7` |
| closed code list | one of the listed values: `Y` / `N`, `Y` / `N` / `Neutral`, TPT lists such as `Fixed` / `Floating` / `Variable` / `Inflation_linked` … (upper/lower case is not told apart) | `expected one of Y, N` |
| currency | an ISO 4217 code that exists | `EUX is no ISO 4217 currency code` |
| country | ISO 3166 alpha-2 code, or `XA` (supranational issuers), `EU` (EU institutions), `XL` / `XT` / `XV`, `XK` (Kosovo) | `expected an ISO 3166 country code like DE` |
| NACE code | a letter A to U, then up to four digits without dots | `expected a NACE code: …` |
| LEI | form and check digits | `not a valid LEI` |
| CIC code (TPT) | country of listing or `XL` (not listed) / `XT` (not tradable) and the other codes of a country field, category `0`–`9` / `A`–`F`, subcategory | `expected a CIC code like DE31 (…)` |
| identifier | when its identification type field is `1`: a valid ISIN — in TPT the issuer, issuer group, underlying issuer, fund issuer and custodian codes (`47`, `50`, `81`, `84`, `115`, `119`, `140`) must then be a valid LEI | `not a valid ISIN (identification type 1)` |
| text | not longer than the field's maximum length | `longer than 255 characters` |

### Mandatory and conditional fields

- **Mandatory (M)** for one of the chosen profiles: an empty field is an **error**. In TPT only for
  instruments whose CIC category (third character of `12_CIC_code_of_the_instrument`) and sub-category
  (fourth character) the field applies to — `47_Issuer_identification_code` is mandatory for
  categories 0–8 and A–F, but not for 9 (property).
- **Conditional (C)**, TPT: an empty field is a **warning** when the specification marks it for the
  instrument's CIC — `39_Maturity_date` for a bond (`DE21`), not for a share (`DE31`). Conditional fields
  that apply to every instrument, and all conditional fields of EMT, EET and EPT, depend on the product
  and are checked only where a cross-field rule states the condition.
- **No longer maintained (N/A)**, TPT V8: a value in such a field (`35`, `36`, `116`, `120`, `141` …) is a
  warning.
- **An unreadable CIC code** (reported as `FORMAT/12`): every mandatory field is asked for, whatever its CIC
  categories, so that nothing is missed; conditional fields are not asked for.
- **A column that is missing altogether** is reported once, with the number of instruments it concerns,
  instead of once per row.

### Cross-field rules

**TPT**

| Rule | Severity | Condition |
|---|---|---|
| `XF-01` | error | `11_Complete_SCR_delivery` = `Y`: the SCR fields `97`–`105b` must be filled |
| `XF-04` | warning | the position weights (`26`) of a portfolio add up to 1 ± 0.02 |
| `XF-05` | warning | the cash ratio (`9`) is the market value of the cash positions (CIC category 7) by the net assets, ± 0.05 |
| `XF-06` | warning | net assets (`5`) = share price (`8`) × number of shares (`8b`), within 1 % |
| `XF-09` | error / warning | V7: custodian code (`140`) and its type (`141`) come together |
| `XF-10` | error | interest rate type (`32`) `Fixed` needs the coupon rate (`33`); `Floating` / `Variable` need the reference rate and margin (V7: `34`–`37`, V8: `34`, `37`) |
| `XF-11` | warning | the maturity date (`39`) is not before the reporting date |
| `XF-12` | error | the reporting date (`7`) is not before the valuation date (`6`) |
| `XF-13` | warning | PIK (`146`) only for bonds and loans; PIK 1–3 need their coupon and redemption fields |
| `XF-14` | error | the CIC of the underlying asset (`67`) is filled where the instrument's CIC asks for it |
| `XF-15` | warning | the version in `1000_TPT_Version` is the one the checks follow |
| `XF-16` … `XF-25` | error | pairs that belong together: third currency and its weight, index fields, call/put date and strike price, a type-1 identification and its LEI, collateral and its value (V8 dropped those about fields it no longer maintains) |

A file may hold several portfolios; `XF-04` to `XF-06` and `XF-12` are checked per portfolio
(consecutive instruments with the same `1_Portfolio_identifying_data`).

**EET**

| Rules | Severity | Condition |
|---|---|---|
| `EET-XF-SFDR-OUT-OF-SCOPE` | error | SFDR product type (`20040_…`) `0`: `20050_…_SFDR_Product_Type_Eligible` must be filled |
| `EET-XF-ART8-MIN-…` | error | Article 8 products: the minimum shares of investments with environmental or social characteristics and of sustainable investments |
| `EET-XF-ART9-MIN-…` | error | Article 9 products: the minimum shares of sustainable investments (total, environmental, social) |
| `EET-XF-ART9-PARIS-DECARB-…` | warning | Article 9 products: the Paris-aligned benchmark and decarbonisation fields |
| `EET-XF-ART<field>-MUST-BE-ABSENT` | warning | product type `0`: the eleven Article 8 / 9 fields must be empty |
| `EET-XF-PAI-<field>` | warning | the product considers principal adverse impacts: the PAI snapshot fields and the 25 "considered in the investment strategy" fields must be filled |
| `EET-XF-…-SPLIT` | warning | a minimum share is given: at least one of its sub-shares must be given too |
| `EET-XF-PCDFP-…` | warning | an Article 8 or 9 product (by type or eligibility): link and production date of the pre-contractual document (`20120_…`, `20130_…`) |
| `EET-XF-COUNTRYLIST-…` | error | a number of countries subject to social violations above 0: the country lists (`100000_…`, `100010_…`) must be filled |

**EMT, EPT:** the version rule only.

At most **500 findings about values** are listed in the PROBLEMS panel per file; a last entry says so.

### Online rules

**Check with Online Lookups (GLEIF, FIRDS)** runs the check and then asks the registers about the identifiers
in the template's identifier fields — only those with a valid check digit, each one once:

| Rule | Severity | What it means |
|---|---|---|
| `LEI-LIVE/<field>` | error | GLEIF does not know the LEI |
| `LEI-LIVE-STATUS/<field>` | error / warning / info | the LEI is retired, annulled or merged (error), lapsed or its entity inactive (warning), pending (info) |
| `LEI-LIVE-NAME/<field>` | warning | the name next to the LEI differs from GLEIF's legal name (case, accents, punctuation and the legal form — AG, Ltd., S.A. — do not count) |
| `LEI-LIVE-COUNTRY/<field>` | warning | the issuer country differs from the country of GLEIF's legal address (not for `XA`, `EU` and the other X codes) |
| `ISIN-LIVE/<field>` | warning / info | neither ESMA FIRDS nor OpenFIGI knows the ISIN (warning); it is not or no longer traded on an EU venue (info) |
| `ISIN-LIVE-CCY/<field>` | warning | the instrument's currency differs from the register's |

The fields: in TPT the instrument (`14`, with currency `21`) and its underlying (`68`), the issuer (`47`,
with name `46` and country `52`), the issuer's group (`50`, name `49`), the underlying's issuer (`81`, name
`80`, country `86`) and group (`84`, name `83`), the fund issuer (`115`, name `117`) and its group (`119`,
name `121`) and the custodian (`140`, name `133`); in EMT, EET and EPT the instrument or portfolio code with
its currency, and the producer's and manufacturer's LEI.

The identifiers themselves are sent to GLEIF, ESMA and OpenFIGI — nothing else of the file. The lookups use
the same services, cache and settings as [Online identifier lookup](identifier-lookup.md), and the action is
missing when an administrator has switched those services off. A register out of reach is reported as one
warning; the other findings stay. Online findings never change the quality score, and the next plain check
removes them.

## Score and reports

After a check the panel shows the **quality score** of the file under OPTIONS:

```
Quality score 87 % - mandatory 92 % · format 100 % · code lists 100 % · cross-field 99 % · profiles 90 %
```

| Part | Weight | What it measures |
|---|---|---|
| Mandatory fields | 40 % | mandatory fields that are filled, of all the chosen profiles ask for |
| Format | 20 % | filled values in the right form (dates, numbers, currencies, countries, CIC, ISIN and LEI check digits) |
| Code lists | 15 % | values inside their code list, of the filled fields that have one |
| Cross-field rules | 15 % | cross-field rules kept, per rule and instrument |
| Profiles | 10 % | the average completeness of the profiles: mandatory fields 70 %, conditional fields 30 % |

Only a file without a single finding in a part shows 100 % there, however many rows it has. The weights are
those of findatex-validator.

**Check Report (HTML)** opens an HTML page: the score with its parts, one line per portfolio of a TPT file with
several portfolios, and the findings by rule (the first 25 of each rule).

**Export Excel Report…** writes a workbook with these sheets:

| Sheet | Content |
|---|---|
| Summary | file, template, profiles, instruments, score, findings per severity and kind |
| Scores | the score and its parts, per profile the mandatory score and the completeness |
| Per Portfolio | TPT files with several portfolios: the scores, errors and warnings of each |
| Findings | every finding: severity, rule, kind, profiles, field, instrument, line, instrument code, portfolio, value, message |
| By Rule | per rule the number of findings and instruments, with an example |
| Field Coverage | per field of the template: its flag for each profile, whether the file has the column, how many values are filled, empty and invalid |
| Source | the checked data, one row per instrument; a cell with a finding is coloured (red error, amber warning, blue hint) and carries the rule and the message as a comment (the first 5 000 cells; the others are coloured only) |

Both reports show the result of the last check of that text — with the online findings, if it asked the
registers.

## Folders and the command line

**Check Folder…** asks for a folder and for the report file, then checks every `.csv`, `.txt`, `.tsv`,
`.xlsx`, `.xls` and `.xlsm` file of the folder (not its sub-folders) — each against the profiles chosen for
its template under OPTIONS. The progress block names the file being checked; Cancel stops after it. The
report is one workbook:

| Sheet | Content |
|---|---|
| Summary | files checked, not checked, the average score, errors and warnings |
| Files | one line per file: template, profiles, instruments, the score and its parts, errors, warnings, hints |
| All Findings | every finding of every file, with the file's name |
| Not Checked | files that are no template file (no version field) or could not be read, and why |

The same check runs without the application, for scheduled jobs and pipelines:

```bash
fxt-cli findatex deliveries/ --profile SOLVENCY_II --report findatex-report.xlsx
fxt-cli findatex tpt.xlsx -f json
```

See [`fxt-cli findatex`](../automate/cli-validate.md#findatex) for the options and exit codes.

## Compared with findatex-validator

The checks follow the open-source [findatex-validator](https://github.com/karlkauc/findatex-validator):
the same rule ids, profiles and tolerances, and the same findings on its sample files. Differences:

- A few values are checked more strictly here: the portfolio's own ISIN (TPT field `1` with type `1`), the
  `Y` / `N` data reporting fields, the file's date and time.
- `XF-08` (coupon frequency) is not a rule of its own: the closed list of field `38` reports it as
  `FORMAT/38`.
- A wrong template version is a warning, not an error; the file is checked against the version it names.

## Typical workflow

1. Tick the profiles the file is made for under **OPTIONS** (a TPT for a Swiss insurer: SST) — they show
   once a template file is open.
2. **Check Excel Template File…** with the TPT your fund administrator delivered, or open the CSV and click
   **Check Active Document**.
3. Read the findings in the PROBLEMS panel. Typical ones: dates in `DD.MM.YYYY`, percentages as `5` instead of
   `0.05`, decimal commas, typos in code lists, missing issuer LEIs, weights that do not add up to 1.
4. Correct the values in the grid - the cells with findings are marked - or in the Text view, and check again.
5. **Export Excel Report…** to send the findings back to whoever delivered the file: the Source sheet shows
   them on the data itself.
6. To start a new file, use **New … File** — the header row is complete and in the official order.

## Troubleshooting

| Problem | Solution |
|---|---|
| "The active document is not one this extension checks." | The version field (e.g. `1000_TPT_Version`) is missing or spelled differently. Check the header row / the first column. |
| Many "is no field of" warnings | The header uses descriptions instead of field codes or numbers, or the codes of another template. |
| Many "the column is missing" findings | The file does not have the fields the chosen profile asks for — tick the profile the file is made for under OPTIONS. |
| All values of a row are shifted | The separator was detected wrongly — add a first line `sep=;` naming it. |
| Excel dates show as numbers | The cells are not formatted as dates in Excel; format them as dates, or correct the values in the CSV. |
