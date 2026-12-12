---
description: "What the next FreeXmlToolkit release brings, with links to the release notes of every version."
---

# What's New

The highlights of each release. The complete notes and all downloads are on the
[GitHub Releases page](https://github.com/karlkauc/FreeXmlToolkit/releases); the version you are
running is shown under **Help → About FreeXmlToolkit**.

Below: what the next release brings. The released versions are on [What's new in 3.x](whats-new-3.md)
(current release 3.9.2) and [2.x](whats-new-2.md).

## Unreleased

- **FinDatEx: a complete check of EMT, EET, EPT and TPT files.** The FinDatEx extension now checks a template file
  for the regulation it is made for: tick the profiles under **OPTIONS** (TPT: Solvency II, NW 675, SST, IORP; EET:
  the SFDR, MiFID and IDD profiles a file declares; EPT: PRIIPs KID, UCITS KIID) and mandatory fields are errors,
  conditional fields follow the instrument's CIC code, and fields TPT V8 no longer maintains must be empty. About 80
  cross-field rules join in - position weights that add up to 1, cash ratio, net assets against share price,
  interest rate type and coupon, dates, the Article 8 / 9 and PAI fields of the EET. Every finding has its rule id
  and its instrument in the PROBLEMS panel. Also new: the older versions EMT V4.2, EET V1.1.2 and EPT V2.0, real
  ISO 4217 currency codes, NACE codes, LEIs of underlying issuers, fund issuers and custodians, and files whose
  header stands below title rows or names its columns by field number. [More](../industry/findatex.md)

- **FinDatEx: quality score, reports and Excel files checked directly.** After a check the FinDatEx panel shows a
  quality score from 0 to 100 % (mandatory fields, format, code lists, cross-field rules, profiles). **Export Excel
  Report…** writes every finding, the field coverage and the checked data with each finding marked on its cell;
  **Check Report (HTML)** shows the same as a page. **Check Excel Template File…** opens a workbook - the template may
  be on any sheet - and checks it at once, and a finding's line is the row in Excel. **Check with Online Lookups**
  also asks GLEIF and ESMA FIRDS / OpenFIGI and compares the issuer's name and country and the instrument's
  currency with the registers. [More](../industry/findatex.md#score-and-reports)

- **FinDatEx: whole folders and the command line.** **Check Folder…** in the FinDatEx panel checks every CSV and
  Excel file of a folder and writes one report: a line per file with its score, every finding, and the files that
  are no template files. The same check runs as `fxt-cli findatex FILE|DIR…` with `--profile`, `--online`,
  `--report` (Excel or HTML) and JSON output - exit code 1 when a file has errors.
  [More](../automate/cli-validate.md#findatex)

- **The Large File Viewer no longer freezes on long data.** Rows full of Base64 data or other long values without
  spaces kept the window busy for many seconds while the viewer coloured them (a 1.37 GB file: over 30 seconds).
  The colouring now takes milliseconds per screen. [More](../guides/edit-xml/large-files.md)

- **The Large File Viewer says when memory runs out.** A search, statistics scan or other job of the viewer that ran
  out of memory left its progress bar running forever. The job now ends and the status line says that memory was
  not enough. [More](../guides/edit-xml/large-files.md)

- **Opening an export no longer ends in an error when no program handles its type.** After an export, **Open** shows
  the file selected in its folder instead and says why, rather than an error dialog. [More](settings.md#after-an-export)

- **PK-Meldewesen: the rule report as an audit-proof PDF.** **Rule Report (PDF/A)…** in the PK-Meldewesen panel
  saves the QMV rule report as PDF/A-3, the archival format: every font embedded, no scripts, page header and page
  numbers, overview in portrait and the long tables in landscape. Optionally the PDF also carries the check data with
  the SHA-256 fingerprint of the checked file, the report XML itself as an attachment, and a digital signature (PAdES)
  with your certificate, with a time-stamp from a time-stamp server if you like. [More](../industry/pk-meldewesen.md)

## Released versions

- [3.x](whats-new-3.md) - 3.0 to 3.9.2, the current release
- [2.x](whats-new-2.md)
