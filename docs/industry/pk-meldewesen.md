# PK-Meldewesen (FMA)

The **PK-Meldewesen** extension supports the reports Austrian pension funds (*Pensionskassen*)
send to the Austrian Financial Market Authority (FMA). One taxonomy describes all three of them:

| Report | Regulation | Module | Root element |
|---|---|---|---|
| Quarterly report (*Quartalsmeldung*) | PK-QMV 2025 | `pfq` | `Nationale_Meldung_pfq` |
| Annual report (*Jahresmeldung*) | PK-FJMV 2025 | `pfa` | `Nationale_Meldung_pfa` |
| ECB report (*EZB-Meldung*) | Regulation (EU) 2018/231 | `pfe` | `EZB_Meldung_pfe` |

The reports have no XML namespace; they are recognised by their root element. The FMA's
taxonomy **2.9.0 Hotfix2** (as of 21.07.2026: the three XSDs, the documentation and the
Business-Templates, Dictionary, Positionsbeschreibung and Validierungen workbooks) is shipped with
the application.

## Switching it on

The extension is **off by default**. Tick **PK-Meldewesen (FMA)** in
**Settings → Extensions → INSTALLED EXTENSIONS** - it applies at once. When you open a report while
it is off, a bar above the editor offers it once (**Enable PK-Meldewesen** / **Not now**).
Administrators can remove it completely with `plugin.pk-meldewesen.enabled=false`, see
[Administration](../administer/policies.md).

## What it does

- **Schema binding:** a report gets the schema of its module from the taxonomy in use, by its root
  element. This also works when the report's `xsi:noNamespaceSchemaLocation` points to a path on
  the sender's network (e.g. `\\server\share\pk_meldung_pfq_2.9.0.xsd`) that cannot be reached -
  validation (**F8**), IntelliSense, the grid and the Inspector then use the FMA schema.
- **Status bar badge:** the active report is labelled with its kind and period, e.g.
  **PK-QMV Q1/2026**, **PK-FJMV 2025** or **PK-EZB Q4/2025**; a click opens the side panel.
- **PK-Meldewesen activity** (side panel):
    - **ACTIVE REPORT** - module, pension fund number, report type (e.g. *Testmeldung*), LEI and
      the taxonomy the report declares; **Open Example Report** opens a quarterly report of a
      fictitious pension fund with a few rule violations to try everything out;
    - **CHECK** - **Validate Active Report** validates it against its schema and the FMA rules
      (as **F8** does) without leaving the panel: the panel shows *Validating the report…*, then *✓ Valid* or the
      number of errors and warnings, the findings open in the Problems panel; **Rule Report (HTML)** opens the rule report in the preview, **Rule Report (PDF/A)…** saves it as an archivable PDF; **Check Identifiers Online**
      checks the report's LEIs at GLEIF and ISINs at ESMA FIRDS / OpenFIGI - every ISIN of the positions and of the
      look-through; a value whose type of code says ISIN (`Wert_C1020PK`, `Wert_C0020PK`) but that is no valid ISIN is
      an error of its own (findings in the Problems panel, see [Online Identifier Lookup](identifier-lookup.md));
    - **CHECK AN IDENTIFIER** - checks a pasted LEI or ISIN and looks it up online;
    - **GRID** - grid formulas and filters (see below);
    - **SUBMISSION** - **Prepare Submission (ZIP)…** (see below);
    - **CHECK OPTIONS** - the additional plausibility checks, the rules the regulator does not check and the
      limits of the rules (see below);
    - **TAXONOMY** - the taxonomy in use (a note appears when the report declares another one) and
      the **Taxonomy version** to use, **Import FMA Taxonomy (ZIP)…** (see below), **Open Schema in
      Editor** (the schema of the active report's module), **Schema Documentation (HTML)**, **Open Rule
      Stylesheet** (the FMA rules the checks run, see below), **FMA Documentation (PDF)** and **Open Taxonomy
      Folder** with the workbooks.
- **Help menu:** links to the FMA's pension fund reporting page and to the FMA Incoming Platform,
  where the reports are submitted.

The taxonomy is installed under `~/.freeXmlToolkit/pk-meldewesen/<version>/`.

![The PK-Meldewesen panel with the example report: the FMA rule findings below the editor](../img/plugin-pk-meldewesen.png)

## Newer taxonomies

The FMA publishes each taxonomy as a ZIP file on its PK-Meldewesen page (an automatic download is not
possible). **TAXONOMY → Import FMA Taxonomy (ZIP)…** takes the schemas (`pk_meldung_pf?_<version>.xsd`),
the workbooks and the documentation from it - other files are skipped - into a folder named after
the schemas' version, e.g. `2.10.0-hotfix1`. Importing the same version again replaces it. A ZIP may also
bring its own rule stylesheet `pk-pfq-rules.xslt` (see "The rules in the taxonomy folder").

The newest installed version is used unless another is chosen under **Taxonomy version**. The
choice applies at once: reports opened from then on are bound to its schemas (they are registered
from a copy in `_active/`), and the FMA labels come from its workbooks. The FMA rules are those in the
chosen version's folder.

### The rules in the taxonomy folder

Every version folder holds the rule stylesheet the checks run: `pk-pfq-rules.xslt` (XSLT 3.0, one `rule`
element per rule, with id, FMA code, severity, message, condition and XPath query). It is a copy of the
rules shipped with the application, so you can see exactly what is checked, and **TAXONOMY → Open Rule
Stylesheet** opens it in the editor.

- As long as nobody changes the copy, it follows the application: an update with new rules replaces it.
- A changed copy is yours: it is never overwritten (not by updates, not by importing the same version
  again), and the panel says "Own rules" under the taxonomy. To go back to the shipped rules, delete the
  file; it is copied again the next time the application starts.
- For a newly imported version the shipped rules are copied, unless the ZIP brought a `pk-pfq-rules.xslt`.
- A copy with errors is not replaced by the shipped rules: the check reports "The FMA rules could not be run"
  with the file and the error.

## Query snippets, templates and favorites

Once the extension is used, it adds:

- six analysis queries to the **Query Console** snippets (tag `pk-meldewesen`): balance sheet total
  per VRG, market value per CIC category, positions without ISIN, the ten largest positions, the
  not looked-through share per fund and the derivatives;
- three templates for **File → New** (category *PK-Meldewesen*): the quarterly, annual and ECB report
  with the master data of the total VRG (PK.000.01);
- favorites (folder *PK-Meldewesen*) for the three schemas and the FMA documentation.

## FMA rules (quarterly report)

The rules of the FMA's *PK-Meldewesen_Validierungen 2.9.0 Hotfix2* workbook (master data,
Formblatt 800 sums and sign conventions, reconciliation of Formblatt 800 with the List of Assets
and the look-through, asset fields, Formblatt 900, checks across VRG and of the report header)
run on every quarterly report while the extension is on:

- **Validation (F8, Validation panel, `fxt-cli validate`):** each finding is listed with its FMA
  code (e.g. `VDL010`, `V80020`; the rule id when there is no code), the rule's name, the VRG, the
  object (row code, asset id, look-through underlying) and the detail - for sums the actual and
  expected amounts and the difference. A double-click jumps to the line: the fact of a row code,
  the entry of an asset, or the template when the finding concerns the VRG as a whole. Errors are
  *Blocking* rules, warnings *Non-Blocking* ones.
- **Rule Report (HTML):** the overall result and key figures, a heatmap of the errors per VRG and
  rule group (a cell jumps to its findings), the most frequent findings, one table of all findings
  with filters for errors / warnings, VRG and rule group, all results (also the passed checks) and
  the rule catalogue with a comment and an XPath query per rule. **Drucken** prints it on A4 as a
  protocol: a document head with all report data, numbered chapters, everything opened, and the
  report, reference date and page number on every page. It opens in the preview as
  `<name>-pruefbericht.html`; save it with **File → Save As**. The report is in German, like the
  FMA's rule texts, and follows the system's dark mode.

  **Finding your way in a long report:** a sidebar lists the sections, every VRG with its errors and warnings and
  its rule groups, and marks where you are while you scroll; a click jumps there (opening a collapsed section).
  In the findings table the row of the current VRG and rule group stays at the top under the column heads, and in
  **All results** the open VRG and rule group stay in view above their tables, which scroll in their own box.
  **↑ Nach oben** at the bottom right goes back to the top. On a narrow window the sidebar is a collapsible
  **Inhalt** box above the report.

  The report runs its own script (filters, navigation, print) in the application's preview, without network
  access. Saved and opened again from disk it is a file like any other: open it in a browser, or switch on **Allow
  JavaScript and remote content in HTML previews** in the Settings; without the script it shows the same content,
  but the header bar scrolls with the page and the filters and the marking of the current place are missing.

![The rule report: result per VRG and rule group](../img/plugin-pk-meldewesen-report.png)

- **Rule Report (PDF/A)…:** saves the same report as an archivable, audit-proof PDF. A dialog asks for the file
  (proposed: `<name>-pruefbericht.pdf` next to the report) and for what it contains:

  - **Always PDF/A-3** (ISO 19005-3, the archival format of PDF): every font embedded, no scripts, links to the
    outside or other external content, colour profile and document data included – the file looks the same in any
    reader in years to come. Overview and findings are in portrait, all results and the rule catalogue in landscape;
    every page carries report, reference date, creation time and "Seite x von y".
  - **Check data and SHA-256 fingerprint:** a **Prüfdaten** block in the document head – the checked file, its size
    and SHA-256 fingerprint, the creation time to the second, the FMA rules and the taxonomy, the check options
    (tolerances, additional checks) and the application version; the fingerprint is also in the PDF's keywords.
    Compare it with `sha256sum` / `Get-FileHash` of the submitted file to show which file was checked. When the
    editor holds unsaved changes, the checked text is fingerprinted and the report says so.
  - **The checked report (XML) embedded:** the file as checked travels inside the PDF as a PDF/A-3 attachment
    (relationship *Source*); PDF readers list it under attachments.
  - **Digital signature (PAdES):** signed with your certificate from a keystore file (`.p12`, `.pfx` or `.jks`,
    password, entry), with reason and location. Optionally a **time-stamp server** (RFC 3161, e.g.
    `http://timestamp.digicert.com` or your organisation's) confirms when it was signed – only the fingerprint of
    the signature is sent there, through the proxy settings. A PDF reader shows the signature; any later change of
    the file breaks it.

  The choices except the password are remembered. If a step fails (wrong password, time-stamp server not
  reachable), no PDF is written and an existing file stays as it was. To check the archival format, open the file
  in [veraPDF](https://verapdf.org/) (it reports "PDF/A-3U compliant"); the signature panel of Adobe Acrobat Reader
  shows the signature and time-stamp.

**CHECK OPTIONS** in the side panel (stored at once, used by validation and report):

| Option | Default | Meaning |
|---|---|---|
| Additional plausibility checks | on | Checks that are not FMA rules (ids `INT_…`): VRG number and parent VRG, asset information without a position, market value vs. look-through, look-through ratios and allocation key figures, the ISIN check digit of the look-through (`INT_LTISIN`: `Wert_C1010PK` when `Wert_C1020PK` is `ISIN`, as `PK_VA22` for the positions) |
| Error above (EUR) | 3 | Amount differences above this value are errors |
| Warning above (EUR) | 0.99 | Amount differences above this value (up to the error limit) are warnings |
| Not looked through, one fund (%) | 2 | Warning when a fund's share not looked through exceeds this % of the VRG |
| Not looked through, VRG (%) | 10 | Warning when the VRG's share not looked through exceeds this % |
| Not checked by the regulator | none | FMA rules the regulator does not check as specified (see below) |

The settings keys are `pk.rules.additional`, `pk.rules.tolerance`, `pk.rules.toleranceWarning`,
`pk.rules.lookThroughAsset`, `pk.rules.lookThroughTotal` and `pk.rules.relaxed`.

### Rules the regulator does not check

Some FMA rules are not checked by the regulator the way the specification defines them. For example,
`PK_261_2` (credit quality step 9 for asset categories other than 1, 2, 5, 6). **CHECK OPTIONS → Edit…**
next to "Not checked by the regulator" lists every rule (filter by code, id or name). Mark the rules and
give a reason. When you confirm, the active report is checked again.

Faster: right-click a finding in the Problems panel and choose **Mark CODE as Not Checked by the
Regulator…** (CODE is the rule, e.g. `PK_261_2`). This also works on a group row when the panel is grouped by rule. The reason is asked for in a
small dialog. On a finding of a rule already on the list, the same menu offers **Check CODE as Specified
Again**. The additional checks (`INT_…`) are not offered, because they are no FMA rules and are switched off as
a group.

- A marked rule still runs. Its findings are **info** ("not checked by the regulator - info only"), not
  errors or warnings, in the Problems panel, with F8 and in `fxt-cli validate`.
- The check report (HTML and PDF) lists the marked rules with their hits and reason under "Abweichend von
  der Spezifikation", marks them in the rule catalogue, and names them in the check data of the PDF.
- The list is stored as `pk.rules.relaxed` (`ID=reason;ID=reason`, with `\` before a `;` or `=` inside a
  reason). An administrator can set it in advance in `defaults.properties`. The annual and the ECB report are
checked against their schema only. A 180 MB quarterly report takes about 20 seconds and needs
about 2 GB of memory.

## FMA labels

The codes of a report get the names and explanations of the taxonomy's *Positionsbeschreibung*
and *Dictionary* workbooks:

- **Inspector:** select an element (in the text, the tree or the grid) and the DOCUMENTATION
  section starts with its FMA label - for a fact (`Datenpunkt` with `RowCode`) the row and the
  column (`R800-110 · Laufende Guthaben`, `C800-100 · Bilanzwert`), for a field of an open list its
  column (`Wert_C1130PK` → `C1130PK · HTM`), for a template its name - followed by the domain, the
  reporting obligation (*Meldepflicht*) and the FMA's explanation. A value from a code list is
  named too (`N = Nein`, `1 = VRG ohne Sub-VG`).
- **Grid:** the same text is the tooltip of an element's name.
- **Text editor:** hover over a row code (`R800-110`), a column code (`C800-100`, `Wert_C0010PK`) or
  a template code (`PK.006.02.01.01`); a column code is looked up in the template it is in.

The workbooks are read once per taxonomy version (a few seconds, in the background, when the first
report is opened) and kept as `labels.json` in the taxonomy folder.

## Grid formulas and filters (quarterly report)

**GRID → Add Grid Formulas and Filters** opens a copy of the report (`<name>-grid.xml`) in the
Graphic view in which every table shows formulas with their live result - sums per hundred of
Formblatt 800, the reconciliation with the List of Assets and the look-through, counts - and a saved
filter per table (switched off; click its funnel line to switch it on). The formulas are processing
instructions (`<?fxt-formula …?>`, `<?fxt-filter …?>`) and change no data; see
[Grid formulas](../guides/edit-xml/grid.md).

![The grid copy of the example report: Formblatt 800 of VRG 2 with its saved filter and checks - Diff_100 shows the deliberate difference of 400,00](../img/plugin-pk-meldewesen-grid.png)

They must not be submitted: **Remove Grid Formulas (for Submission)** opens a copy without them
(`<name>-clean.xml`). Running either again gives the same file.

## Preparing the submission

The FMA expects each report as a UTF-8 XML file packed in a ZIP file of the same name, both named
`pk.modul.stichtag.lfd-nr[.zusatz]` in lower case - e.g. `34.pfq.20190331.00001.test.zip` with
`34.pfq.20190331.00001.test.xml` inside. **SUBMISSION → Prepare Submission (ZIP)…**:

1. cleans the active report: grid formulas and filters are removed and the XML declaration names
   UTF-8 (the open document is not changed);
2. checks the cleaned file against the schema of its module and the FMA rules (the additional
   plausibility checks are not counted) and shows the result - the FMA rejects reports with
   *Blocking* errors, but a ZIP can still be created, e.g. for a test report;
3. proposes the folder of the report and the **next running number**: one more than the highest
   number of an XML or ZIP file of the same pension fund, module and reference date in that folder
   (the FMA counts test reports too). The suffix is `test` for a report whose `Typ_der_Meldung` is a
   test report, and may be any word of letters (or empty);
4. **Create ZIP** writes `<name>.zip` - never over an existing file.

The reference date of the name is the end of the quarter (`Stichtag` Q1–Q4) or of the year (annual
report). Submit the ZIP on the FMA Incoming Platform (**Help → FMA Incoming Platform**).

## Large reports

The findings of the FMA rules keep their FMA code, the rule's group (master data, Form 800, reconciliation and
totals, assets, look-through, allocation, Form 900, whole report, additional checks) and the position they are
about (asset id and title, or the VRG). In the Problems panel, filter them by these categories and group them by
**Security / object** - one group per asset with all its findings - or by **Rule**, and export the list to Excel
([Large lists](../guides/validate/problems.md#large-lists-categories-search-grouping-export)).

Real quarterly reports can be 150 MB and more. The extension reads only the start of a document
to recognise it. For files above 50 MB the editor offers the [Large File Viewer](../guides/edit-xml/large-files.md),
which validates against the bound schema while streaming the file.

Long actions show their progress under the panel's actions: what runs now, the time so far and **Cancel** where the
work can stop.

- **Check Identifiers Online** - requests per service, the time left for OpenFIGI, Cancel at any time (what was
  answered stays; the next check continues with the rest), see
  [Online Identifier Lookup](identifier-lookup.md#progress-cancelling-and-continuing);
- **FMA rules** (check report, validation) - one run at a time: while one runs, the next waits with *Waiting for an
  FMA rule check that is still running…* (Cancel stops the wait). The run itself is one XSLT over the whole report and
  cannot be stopped; the panel shows how long the last run of a report this size took (a 150 MB report: about 10–15 s
  and up to 4 GB of memory);
- **Prepare Submission** - *Step 1 of 4* to *4 of 4* (grid formulas, schema, FMA rules, ZIP), Cancel between the steps;
- taxonomy import, version switch, grid formulas and schema documentation - what each is doing.

