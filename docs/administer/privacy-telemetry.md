# Privacy & Anonymous Telemetry

FreeXmlToolkit sends **anonymous usage statistics** and **anonymous error reports** to help
improve the application. Both are switched **on by default** (opt-out) and can be turned off
at any time. Nothing is sent before you have seen the one-time notice that appears after the
first start.

## What is collected

Every request contains a small envelope describing the environment:

| Field | Example | Meaning |
|-------|---------|---------|
| `install_id` | `9b2d…` | A random UUID created on the first launch. It is not derived from your computer, user name or network and can be reset at any time. |
| `session_id` | `4f1c…` | A random UUID per application launch. |
| `app_version` | `2.2.0` | FreeXmlToolkit version. |
| `os_name` | `Windows` | Operating-system family only: Windows, macOS, Linux or Other. |
| `os_arch` | `x64` | CPU architecture family: x64, arm64 or other. |
| `java_major` | `25` | Java feature release. |
| `locale` | `de` | UI language only (no country / region). |

Each **usage event** describes one action:

| Field | Meaning |
|-------|---------|
| `event_type`, `category`, `status` | Which feature was used (e.g. `validate`, `xslt_transform`) and whether it succeeded, failed, was cancelled, … |
| `client_event_at` | When it happened (UTC). |
| `doc_kind` | Coarse document type derived from the file extension: `xml`, `xsd`, `xslt`, `schematron`, `json` or `other`. |
| `file_count`, `input_bytes`, `element_count`, `error_count`, `duration_ms` | Counts, sizes and timings. |
| `is_first_run` | Whether this is the first launch of the installation (on the `app_start` event). |
| `meta` | A few flat technical attributes such as the view mode (`text`, `tree`, `graphic`). |

Each **error event** additionally contains:

| Field | Meaning |
|-------|---------|
| `error_code` | The exception class, e.g. `java.lang.NullPointerException`. |
| `error_detail` | A *stack signature*: the chain of exception classes plus up to 20 code locations (`class#method:line`), mainly from FreeXmlToolkit's own code. If the stack contains no FreeXmlToolkit code at all, its first and last locations are kept (where it failed and what triggered it). |
| `error_hash` | A 16-character fingerprint of that signature, used to group identical problems. |
| `meta.where` | Where in the app it happened, e.g. `uncaught` (an exception no code handled), `render` (an error of JavaFX's render thread, which JavaFX only prints to the console: read from that output, with its class and line names only; `error_code` is the printed exception's class), `executor` (a background task), `dialog.<title>` (an error dialog was shown — the dialog's English title in every interface language; a dialog without a known cause carries the fixed code `ui.error_dialog` or `ui.action_failed`), or `log.<class>` / `logwarn.<class>` (the application logged an exception as an error / warning; the log message itself is never sent). The same exception is counted once, however many of these paths it passes. |

A failed **XSLT transformation** event (`xslt_transform`) carries only the
processor's standard error code in `error_code` (e.g. `XTSE0010` = invalid stylesheet element,
`XPST0003` = XPath syntax error, `SXXP0003` = input XML not well-formed) and the failure phase in
`meta.phase` (`compile`, `input` or `runtime`) — never the error message, which may contain file
names. A stylesheet that does not compile or an input that is not well-formed is a problem with the
user's files, not with the app: those runs have status `invalid_input`. So do runtime failures with a
serialization error code (`SESU*`, `SEPM*`, `SERE*`, e.g. an `xsl:output` version the serializer does not
support); only other `runtime` failures have status `error`. The error dialog of a failed run is not reported a second time as an app error.
`input_bytes` is the size of the source document in characters. A run that did not apply templates in the default
mode has `meta.start` = `mode`, `template` or `function` (never the name).

A failed **XSD generation** (`xsd_generate`) carries the exception class in `error_code`, or
`not_well_formed` with status `invalid_input` when the sample XML is not well-formed. A failed
**update check** (`update_check`) names a fixed reason in `meta.reason`: `network` (no response),
`http_<status>` (e.g. `http_403`), `empty`, `parse`, `no_version` or `exception`. When GitHub's API
refused because of its rate limit and the release page answered instead, the successful check carries
`meta.via=page`. A successful check's `meta.result` is `update_available`, `up_to_date`, or `skipped` when the
newer version is the one the user chose to skip. Registering or removing **file associations** (`file_associations`, Settings → Files & Cache)
names the operation in `meta.op` (`register`/`unregister`) and a failure's fixed reason in `meta.reason`:
`failed` (status `error`; on macOS more precisely `script_failed` when the helper script could not run, or
`handler_refused_<OSStatus>` with the code Launch Services answered, e.g. `handler_refused_-54`), `policy_blocked` (an administrator policy disabled registry editing) or
`unsupported` (no installed launcher; both status `unsupported`), `no_types` (status `invalid_input`).

Every feature action records *why* it failed the same way: the processor's error code or the
exception class in `error_code`, a stack signature (`error_detail`, `error_hash`) for an app failure,
and status `invalid_input` when the user's document, stylesheet, schema or environment was the cause
(not well-formed input, a missing or unreadable file, an unreachable host). This applies to
`xslt_transform`, `sign`, `verify_signature`, `create_certificate`, `encrypt` (target kind, data algorithm family, key methods, number of recipients, whether a legacy algorithm was used - never keys, passwords or content), `decrypt` (key source, number of decrypted elements), `inspect_encryption`, `schema_analysis`, `xsd_generate`,
`sample_generate` (`meta.mode` = `basic`, …, or `json` for a sample from a JSON Schema), `spreadsheet_convert`, `format` (`meta.mode` = `format`, `minify`, or for JSON `sort_keys` / `sort_keys_recursive`),
`schematron_check`, `quick_fix` (a fix that does not apply to the document is `invalid_input`, a
skipped one `cancelled` with `meta.reason`), `replace` (`meta.kind` = `xpath`/`text`, `meta.scope` =
`document`/`files`), `file_search` (`meta.kind`, files searched and files that could not be read),
`debug_run` (`meta.language` = `xslt`/`xquery`/`schematron`, `meta.stage` = `start`/`run`, a stopped
run is `cancelled`), `xsd_flatten`, `type_usages`, `schema_library` (`meta.action`), `template_insert`
and `update_apply`. A dialog that belongs to such an action is not counted a second time. Not counted as
application errors either: a file bound as a schema whose root is not `xs:schema` (`invalid_input`), a URL that
the server refuses or that cannot be reached (Open from URL), a view too large for the clipboard (Copy View as
Image copies the visible area instead) and stopping the debugger.

An **AI action** (`ai_action`, see [AI Assistant](../guides/ai-assistant.md)) carries only fixed values: `meta.action`
(`explain`, `fix_problem`, `fix_group`, `ask_xpath`, `ask_xquery`, `generate_xslt`, `schematron_rule`), `meta.provider` (`local`,
`openai_compatible`, `anthropic`), `meta.outcome` (`verified`, `unverified`, `refused`, `failed`, `cancelled`),
`meta.repairs` (0–9), `meta.turn` (1 = the first request, 2–9 = a follow-up in the AI panel) and the duration. The request, the answer, the model and host names never leave your computer
as telemetry — the request itself goes only to the provider you configured.

A **PDF generation** (`fop_pdf`) names the stage that ran last in `meta.stage` (`transform` = the
XSLT run that produces the XSL-FO, `render` = Apache FOP rendering it) and, for a failure, the
processor's error code or the exception class in `error_code`. A stylesheet that does not compile
or an XSL-FO document FOP rejects (`ValidationException`) is a problem with the user's files and
has status `invalid_input`; the error dialog of such a run is not reported a second time. A
**schema documentation** run (`schema_doc`) records the format (`meta.format`), the duration and,
for a failure, the exception class in `error_code`; a schema that does not parse
(`SAXParseException`) has status `invalid_input`.

The **spreadsheet converter** (`spreadsheet_convert`) records the direction in `meta.direction`
(`to_spreadsheet` or `to_xml`), the format in `meta.format` (`xlsx`, `xls` or `csv`), for an export the
layout in `meta.layout` (`table` or `xpath`), the duration,
the size of the exported document in characters (`input_bytes`) and, for a failure, the exception
class in `error_code`. A document that is not well-formed has status `invalid_input`; one with more
rows than a sheet holds, or too large for the memory limit, has status `unsupported`.

Identical errors are sent only once per session (with a repeat counter), and at most 30 error
events are sent per session.

### Launch, session and performance information

| Event | What it contains |
|-------|------------------|
| `app_start` | Startup time in ms, how it splits into phases (`meta.phase_*_ms`: JVM start until `main` (`phase_main_ms`), of which JVM start until the launcher class runs (`phase_launcher_ms`), JVM start until the app's code begins (`phase_clinit_ms`) and opening the program's library files (`phase_cp_open_ms`); then from `main` until the splash screen (`phase_splash_ms`), the main layout (`phase_fxml_ms`) and the visible window (`phase_ready_ms`)), `is_first_run`, `meta.channel` (`release` or `dev`), `meta.days_since_install` (whole days since the anonymous ID was created), `meta.package` (`installer`, `portable` or `none` — only the kind of installation, never its folder), `meta.install_source` (distribution channel: `standalone` for a direct download, `winget`, `scoop`, `homebrew` or `flatpak`; a winget install is recognised from the second start on), `meta.pipeline` (the graphics pipeline really in use: `d3d`, `es2`, `mtl`, `sw`, `j2d` or `other`), `meta.aot_cache` (`on` when the start used the prepared startup cache that comes with the program, `off` otherwise), `meta.aot_repair` (after a start without that cache, what the program found when it prepared the next start: `stamped`, `unchanged`, `read_only` or `no_cache_file` — never a folder), `meta.heap_max_mb` (the memory limit the program started with) and `meta.memory_relaunch` (whether it was restarted with the maximum memory chosen under Settings > Memory) and a snapshot of a few UI settings (`meta.set_theme`, `set_toolbar_labels`, `set_toolbar_icons`, `set_activity_labels`, `set_rendering`, `set_update_check`, `set_xml_autoformat`, `set_xsd_autosave`, `set_schema_autobind`, `set_ai` — whether the AI assistant is on, and only then `set_ai_provider` — the kind of the default AI provider: `local`, `openai_compatible`, `anthropic` or `none`; on/off values and fixed options only, never a provider's name, host or model). |
| `app_exit` | Session length, number of opened files, actions, side panels and the maximum number of open tabs, plus the peak (sampled while the app runs) and maximum Java heap rounded to 64 MB. `meta.errors_lost`: how many error reports could not be prepared (only when there were any, e.g. under memory pressure). |
| `prev_session_crashed` | Sent at the next start when the previous session ended without a clean exit (crash, forced close). Contains only that session's anonymous ID and app version. The detection uses small marker files in `~/.freeXmlToolkit/sessions/`. If the Java runtime itself crashed, it leaves a crash file (`hs_err_pid<pid>.log`) behind; the app then adds `meta.jvm_crash` with three fixed pieces read from that file's header: the signal (`crash_signal`, e.g. `EXCEPTION_ACCESS_VIOLATION`), the faulting library or Java method (`crash_frame`, e.g. `C fontmanager.dll`) and the thread name (`crash_thread`). Paths, addresses, registers and the rest of the file are never read or sent, and the file is left in place. `meta.reason` says what the session was doing: `frozen` (the interface had not responded for ten seconds - closed by force), `oom` (it had run out of memory), `jvm_crash` (crash file found), `online_lookup` (it was asking GLEIF, ESMA FIRDS or OpenFIGI about identifiers - often ended by the user during a long lookup) or `unknown`. For that, the marker file holds one fixed word while such a state lasts. |
| `prev_session_ended` | Sent instead of `prev_session_crashed` when the operating system or a signal ended the previous session (log-off, shutdown, `kill`): `meta.reason=os_terminated`, the session's anonymous ID and app version. Not counted as a crash. |
| `file_open`, `view_mode`, `validate`, `schema_analysis`, `schema_bind` | How long opening a document, switching to the Text/Tree/Graphic view, validating or analyzing took, and the document size. `schema_bind` tells how a schema was found for an opened document (`declared`, `library`, `catalog`, `manual` or `none`); when a referenced schema could not be bound, it names the source that was tried and the reason in `meta.failure` (`unresolved` = the reference could not be resolved or reached, `unloadable` = the schema was found but could not be loaded) and the *form* of the reference in `meta.ref_kind` (`http`, `file`, `relative`, `urn` or `other`) — never the location itself. A `relative` or `file` reference that cannot be resolved names a local file that does not exist (next to the document, or at an absolute path, e.g. one written on another machine) and is sent with status `invalid_input`; so is an `http` reference that cannot be reached (offline, firewall) - the user's environment, not an application error. A schema you choose yourself (`manual`) that cannot be bound carries the kind of failure in `meta.reason` (a fixed word such as `not_well_formed` or `file_missing`); a file that is missing, unreadable or not well-formed is `invalid_input`. A file that cannot be read is recorded as `file_open` with status `invalid_input` (missing, unreadable or not decodable: the exception class in `error_code`) or `error` (an app failure, with its stack signature); a file that cannot be written is `file_save` with the same classification. An opened file and a failed write carry the *name* of the document's character encoding in `meta.charset` when it is not UTF-8 (for example `windows-1252`). `meta.source` tells how a document came in: `file` (opened in the app), `os` (handed over by the operating system: "Open with", a double-click, a drop on the Dock icon, the command line or a second start of the app), `url`, `new` or `generated`. An opened file also carries its extension in `meta.ext` - only when it is one of a fixed list of well-known formats (`xml`, `json`, `txt`, `csv`, `yaml`, `config`, `svg`, `gpx`, `xlf`, …); any other extension is sent as `other`, a name without one as `none`, so no part of a file name is ever sent. A file whose extension names no supported type carries in `meta.content` what its content showed: `xml`, `json`, `html` or `text`. A validation that could not run — the schema or Schematron does not load, or the validator itself failed — is `validate` with status `invalid_input` or `error` and the error code; problems *in* the document are `error_count` on a status `ok` event. `meta.remote_failed` counts the imported or included remote schemas that could not be downloaded during the validation (only when there were any; never their locations) - it explains a slow run. A file that is not opened because of its size is recorded as `file_open` with status `cancelled` (the user declined the large-file warning) or `unsupported` (it does not fit into the memory limit), its size, `meta.reason=too_large` and the memory limit (`meta.heap_max_mb`). A binary file the user did not open as text (an Excel workbook imported as XML, a PDF shown in the preview, or the question cancelled) is `file_open` with status `cancelled`, `meta.reason=binary`, its kind in `meta.binary` (`spreadsheet`, `pdf` or `other`), the choice in `meta.choice` (`import`, `pdf` or `cancel`) and `meta.ext`. |
| `ui_stall` | The user interface did not respond for at least two seconds: the duration, the side panel and view mode that were active, a stack signature of the blocked code (code locations only, as for errors), and the shape of the active document: its size in characters (`input_bytes`), its number of lines (`meta.lines`) and the length class of its longest line (`meta.max_line_len`: `<1k`, `<10k`, `<100k`, `>=100k`; `unknown` above 50,000 lines, which are not scanned) — never its content. Also the garbage-collection time during the block in ms (`meta.gc_ms`), the heap usage at its end in percent of the memory limit (`meta.heap_pct`) and `meta.cause=gc` when collections took at least half of the block (the memory was nearly full). Pauses of the whole application (system sleep) and waits in the operating system's own loops (window dragging or live resizing, native file dialogs, showing a native popup window) are not reported. At most 10 per session. |
| `ui_freeze` | The user interface has not responded for ten seconds and is still blocked. Sent right away, while the freeze lasts, so that a freeze ending in a forced close is not lost: the time blocked so far, the side panel, view mode and document type, a stack signature of the blocked code (code locations only), and the memory load (`meta.gc_ms`, `meta.heap_pct`, `meta.cause=gc`) as for `ui_stall`. The document shape is not included. If the interface recovers, the regular `ui_stall` follows. At most 3 per session. |
| `ui_command`, `panel_action` | Which toolbar button, keyboard shortcut (e.g. `mod+s`), Welcome page card, status-bar entry or side-panel action was used (fixed identifiers). |
| `edit_summary` | Counts per session of editing commands in the structured editors (e.g. `add_element: 12`, `undo: 3`) and of IntelliSense suggestions shown/accepted — command names only, never element names, values or text. |
| `identifier_check` | The online identifier check (Check Identifiers Online, a panel's "Look Up Online", or the online stage of a validation) finished: `meta.trigger` (`panel`, `menu`, `validation` or `findatex`), how many different LEIs, ISINs and MICs were asked (`meta.leis`, `isins`, `mics` - counts only, never the identifiers), synthetic example identifiers left out (`meta.examples`), identifiers no service answered (`meta.unchecked`), the number of findings, the duration, the length of the text, how it ended (`meta.result`: `ok`, `findings`, `partial`, `failed`, `cancelled` or `none`) and which services could not be reached (`meta.failed`: `GLEIF`, `ISIN`, `MIC`). |
| `large_viewer_job` | A job of the [Large File Viewer](../guides/edit-xml/large-files.md) ended: `meta.action` as one of the fixed words `index`, `search`, `find_path`, `go_to_xpath`, `locate`, `structure_root`, `children`, `count_children`, `extract`, `export`, `window`, `apply`, `validate`, `well_formed`, `statistics`, `structure_index`, `filter`, `extract_matches`, `infer_xsd`; whether it finished, was cancelled or failed (then the exception class, no message; for a request the file cannot meet also `meta.reason` as a fixed word: `empty`, `descendant`, `syntax`, `position`, `root`, `not_found`, `too_large`); its duration, the file's size and the memory in use (`meta.heap_mb`). The paging jobs of the Structure tab (`children`, `count_children`, `structure_root`, `locate`) are sent only when they take 2 s or longer or fail. Never a path, an element name, a search text or content. |
| `large_viewer_summary` | Sent when a Large File Viewer tab closes: how long it was open, the file's size and number of lines, the tabs shown (`meta.tabs`: `text`, `problems`, `structure`, `graphic`, `statistics`), how many jobs of each kind ran (`meta.jobs`, e.g. `children:40,search:2`), the slowest job's word and duration, and the number of failed jobs. |
| `findatex_check` | A FinDatEx template check finished: `meta.trigger` (`panel`, `report`, `excel-report` or `batch` for a file of a folder check), the template and its version (`meta.template`: `TPT`, `EMT`, `EET` or `EPT`; `meta.version`), the profile codes it was held against (`meta.profiles`, the specification's own words such as `SOLVENCY_II`), the number of instruments, errors and warnings, the quality score in percent (`meta.score`), whether the online rules ran (`meta.online`), the duration and the length of the text - never a value, a field's content or a file name. |
| `update_download`, `update_apply`, `update_installed` | The steps of an in-app update: `meta.from` / `meta.to` (versions), `meta.platform`, duration, and the failure's exception class. `update_installed` is sent by the next start: `ok` when the new version runs, else `version_mismatch` with `meta.actual` (the version still running) and, on Windows, `meta.helper_result` — the update helper's fixed result code (`copy_exhausted`, `copy_failed`, `parent_timeout`, `restart_failed`, …, `stopped_waiting` / `stopped_copying` when it ended without a result, `none` when it wrote nothing) — and `meta.helper_folder`, the top-level program folder of a file it could not replace (`app`, `runtime`, `.`). Never a path or file name. |

## What is never collected

- File names, folder names or paths
- Document content, XPath/XQuery expressions, schema or element names
- AI prompts, answers, model names or provider hosts
- Exception **messages** (they often contain paths or content — only class names and code
  locations are used)
- User names, e-mail addresses, the "User Info" from the settings, license or machine identifiers
- Your IP address: the server derives only the country from it and never stores or logs the IP

## Error reports you send yourself

Error dialogs, the **About** dialog and the **Help** menu offer **Send error report…** /
**Report a problem…**. There you describe the problem in your own words and may optionally
leave a contact address if you would like a reply. The checkbox **Include technical details**
attaches the exception class, fingerprint and stack signature described above. A collapsible
**Preview** shows exactly the JSON that will be sent.

## How to see what is sent

**Settings → Privacy → USAGE STATISTICS → What is sent?** shows a sample of the exact payload (built
from the events currently waiting to be sent) together with your anonymous installation ID.

## How to switch it off

Open **Settings → Privacy → USAGE STATISTICS** and clear

- **Send anonymous usage statistics** and/or
- **Send anonymous error reports**,

then click **Save Settings**. Events of the disabled kind that are still waiting to be sent are
deleted immediately.

### Switching it off for every user (administrators)

Telemetry is switched off completely - nothing is recorded, queued or sent, and the first-start
notice is not shown - when any of these is set:

| Switch | Value | Typical use |
|---|---|---|
| Environment variable `FXT_TELEMETRY_DISABLED` | `1`, `true` or `yes` | machine-wide, e.g. by group policy or a software-distribution script |
| Environment variable `DO_NOT_TRACK` | `1`, `true` or `yes` | the cross-tool [Console Do Not Track](https://consoledonottrack.com/) convention |
| Java system property `-Dfxt.telemetry.disabled=true` | `true` | a custom launcher or start script |
| `fxt.telemetry.disabled=true` in the policy file | `true` | machine-wide, together with the other managed settings, see [Administration & Policies](policies.md) |

Setting the environment variable machine-wide:

- **Windows** (elevated prompt): `setx FXT_TELEMETRY_DISABLED 1 /M`. With group policy:
  *Computer Configuration → Preferences → Windows Settings → Environment*, a system variable
  `FXT_TELEMETRY_DISABLED` with the value `1`.
- **macOS**: `sudo launchctl setenv FXT_TELEMETRY_DISABLED 1` (until the next restart), or a
  LaunchAgent that runs this command at login for a permanent setting.
- **Linux**: add `FXT_TELEMETRY_DISABLED=1` to `/etc/environment`.

The application reads the switch at start-up; restart it after setting the variable.

A single user can also switch both kinds off in `~/.freeXmlToolkit/FreeXmlToolkit.properties`:

```properties
telemetry.usage.enabled=false
telemetry.errors.enabled=false
```

## How to reset the installation ID

**Settings → Privacy → USAGE STATISTICS → What is sent? → Reset ID** replaces the anonymous installation
ID with a new random one. Data sent afterwards can no longer be linked to data sent before.

## Where the data goes

Events are sent over HTTPS to `https://telemetry.status20.net`, a self-hosted server operated by
the FreeXmlToolkit author in the EU (Helsinki, Finland). The data is not shared with third
parties and is used only to understand which features are used and which errors occur.
Individual events are deleted automatically after **90 days**; long-term, only anonymous,
aggregated daily totals (counts per feature, version and operating system) are kept. Error
reports you send yourself via **Send error report…** are kept until they have been reviewed.
The country is derived from your IP address using the free DB-IP country database
(IP Geolocation by [DB-IP](https://db-ip.com), CC BY 4.0); the IP address itself is never
stored or logged.

## Offline use and proxies

Events are queued locally in `~/.freeXmlToolkit/telemetry-queue.jsonl` (at most 5000 events and
14 days, oldest dropped first) and sent in small batches about every five minutes. Requests use
the proxy configured in **Settings → Network & Security → HTTP PROXY**. If the server cannot be reached, sending is
retried later with increasing pauses (up to six hours); the application is never slowed down.

The [command line](../automate/command-line.md) (`fxt-cli`) sends no telemetry at all.
