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

- **The Large File Viewer no longer freezes on long data.** Rows full of Base64 data or other long values without
  spaces kept the window busy for many seconds while the viewer coloured them (a 1.37 GB file: over 30 seconds).
  The colouring now takes milliseconds per screen. [More](../guides/edit-xml/large-files.md)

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
