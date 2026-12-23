# Threat Model

This page is for security reviewers and administrators. It lists what an attacker can try with
the files FreeXmlToolkit opens, which defaults protect against it, which settings change them,
and where the protection ends. The user-facing description of the protections is on
[Security Features](security-features.md); every network connection is listed on
[Operation without internet](offline.md).

## Scope and assumptions

FreeXmlToolkit is a desktop application. It runs with the rights of the signed-in user and has
no server component and no account system. The only port it opens is on the loopback address: a second start
hands its files to the running window there, with a token only the user can read. The assets to protect are the
user's files, the credentials the application stores (proxy password) and the machine's network
position (it may reach intranet hosts that an attacker cannot).

**Untrusted input** is any file the user opens or a document refers to: XML instances, XSD,
XSLT, XQuery, Schematron, XProc pipelines, JSON, HTML previews and the URLs inside them
(`xsi:schemaLocation`, `xs:import`, `doc()`, `$ref`). Running a stylesheet, query or pipeline is
running code: treat them like scripts.

**Trusted**: the application package itself (signed on macOS; checksums and an SBOM with every
release, see [Licenses](../reference/licenses.md#software-bill-of-materials-sbom)) and the update server
(GitHub releases, see below).

## Threats and mitigations

| Threat | Mitigation (default) | Setting |
|---|---|---|
| **XXE**: an XML document reads local files or URLs through external entities | Parsers are created by one factory with external general and parameter entities off, external DTD loading off and JAXP secure processing on. In the editor, internal entities are not expanded. A DOCTYPE is allowed (internal subsets are common in real files). Signature trust checks and every document read for XML encryption or decryption reject any DOCTYPE. The parser Saxon reads documents with (XPath, XQuery, XSLT, grid formulas and filters) gets the same settings. | – |
| **Entity expansion** ("billion laughs") | The parsers for documents and schemas run in secure-processing mode, which stops a document after 100,000 entity expansions; this also holds when Saxon reads a document (XPath, XQuery, XSLT, grid formulas and filters). The editor keeps internal entities as references; the StAX parsers do not read DTDs. | – |
| **DTDs named by schemas** | Resolved to an empty document; never downloaded. | – |
| **DTD validation** of documents with a DOCTYPE | External general entities stay off (no XXE); the DTD and its parameter-entity modules load only from XML catalogs, the Schema Library, local files, or `http(s)` through the schema cache (proxy settings, internal addresses refused); entity expansion is limited to 100,000. One validation or translation never mixes local files and downloads: once a DTD has read a local file other than the DOCTYPE's own DTD it downloads nothing more, and the other way round (entity text could otherwise carry a local file's contents into a URL); catalog and Schema Library entries are exempt. `file:` URLs naming another host (Windows network shares) are refused. RELAX NG schemas and the documents checked against them are read with external entities and DTD loading off, also when they are translated to XSD for IntelliSense; a RELAX NG schema with a DOCTYPE is not translated. The DTD setting also stops the translation of DTDs bound by a project. | `security.dtd.allowed=false` |
| **Remote schemas** (`schemaLocation`, `xs:import`) | Downloaded over http/https only from public addresses: loopback, private (10/8, 172.16/12, 192.168/16), shared (100.64/10), unique local IPv6, link-local, cloud metadata (169.254.169.254) and multicast addresses are refused, also when an IPv6 address wraps them or a public server redirects there; at most 5 redirects. Downloads are checked to be a schema before they are cached. | `-Dfxt.schema.namespaceFallback=false`, `-Dfxt.schema.localCopies=false`; Schema Library / OASIS catalogs map URLs to local files |
| **Stylesheets calling Java** | Saxon-HE has no reflexive extension calls; external functions are switched off in the transformation engine. | `security.xslt.allow.extensions` (Settings, default off) |
| **Stylesheets and queries reading the network** | In XSLT, XQuery and XPath (Query Console, grid formulas and filters), `doc()`, `document()`, `unparsed-text()` and `unparsed-text-lines()` read only local files (URLs mapped by the Schema Library or a catalog excepted); on Windows a network share counts as local only when the opened file lies on it. `collection()` follows the same rule for every member. Grid formulas and the checks while typing read no other files at all. | – |
| **XSL-FO reading or writing remote resources** | FOP's resource resolver refuses remote reads and writes. | – |
| **Schematron** reading local files or the network | The document is read by the application's secure parser and the Schematron with external entities resolved to nothing; the compiled rules run in a Saxon configuration with the same parser settings and without remote `doc()`, `document()` or `unparsed-text()`. | – |
| **XProc pipelines** running programs or reaching the network | Pipelines that use `p:os-exec`, `p:run` (a pipeline computed at run time) or `p:http-request`, also in imported libraries, are refused before they run, and again when such a step is about to start. Documents, imports and `doc()` targets may only be local files: XML Calabash's resolver allows only `file:` and `jar:` URIs, and its HTTP client is sent to an address where nothing listens. Pipelines can still read and write local files (`p:store`, `p:file-*`). | `security.xproc.unrestricted` (Settings → Network & Security, default off) |
| **HTML previews** running scripts or loading remote content | Previews of HTML files, XSLT output and generated documentation run no JavaScript, open no popups, load images, styles and fonts only from `data:` URIs or local files (a Content-Security-Policy is put in front of the page, a `refresh` that would leave it is removed) and do not follow links to remote pages. Exception: an HTML report the application itself made (PK rule report, regulatory and FundsXML data-quality reports) runs its own inline script - filters, navigation - under a policy that still loads nothing from the network; the same file saved and opened again previews without it. | `security.htmlPreview.allowActiveContent` (Settings → Network & Security, default off) |
| **Forged or weak XML signatures** | Verification uses the JDK's XML DSig with its secure-validation default; SHA-1 is rejected; references resolve only to plain file names in the signature's own folder. | – |
| **Attacks through encrypted documents** (padding / Bleichenbacher oracles, oversized or crafted structures, CipherReference to other files) | Decryption runs Santuario with secure validation; RSA-1_5, TripleDES and CBC modes are marked legacy, warned about and can be blocked by policy (`xmlenc.legacyAlgorithms.allowed=false`); AES-GCM and RSA-OAEP are the defaults. At most 10,000 EncryptedData, 64 EncryptedKeys each and 10 million PBKDF2 iterations; a CipherReference only to a file next to the document (512 MB at most). Decrypted documents open unsaved. | Error messages say only that no key fits, not why. |
| **Man in the middle on updates** | The update check, the update download and the SHA-256 digest it is checked against always validate the server certificate, also when "Trust all certificates" is on. | `update.requireChecksum=true` refuses updates without a published digest |
| **Man in the middle on other downloads** | TLS certificates are validated unless the user switches on "Trust all certificates" (meant for proxies that re-sign traffic); it applies per connection, never to the JVM defaults. | `ssl.trustAllCerts` (default off) |
| **Code opening its own connections** (proxy, TLS settings bypassed) | All HTTP goes through one service; a build test fails when any other class opens a connection. | – |
| **Stored proxy password** | Encrypted with AES-256-GCM; the random key is in `~/.freeXmlToolkit/secret.key`. On macOS and Linux both files are readable for the user only. Values of earlier versions are still read and get the new key when the settings are saved. This does not protect against code running as the same user. | – |
| **YAML that expands or loops** (alias bombs, recursive aliases) when converting to JSON or XML | YAML is read with the core schema only (no Java objects are created from tags); at most 50 aliases per collection, the expanded document may hold at most twice as many values as the text has characters (at least one million), duplicate keys and recursive aliases are refused. | – |
| **Project files writing elsewhere** (a `.fxtproj` from a repository or a download) | The output of a scenario must be a relative path inside the project folder; `../…`, absolute paths and links that lead out of the folder are refused before the scenario runs. A catalog the project brings does not make the files it names trusted. | – |
| **AI agents running code through the MCP server** (`fxt-cli mcp`): a stylesheet, query or XSpec test written by the agent, or steered by text in a document it read | The tools only read. Code runs in a sandbox: a Saxon processor per call, `xsl:result-document` into memory, reads (`doc()`, `unparsed-text()`, `collection()`, includes) only inside the `--root` folders, no network, no Java extensions, no Java system properties or environment variables, a time limit checked per template/function/instruction, output capped; file arguments are resolved through links and refused outside the roots; downloaded imports are not copied next to schemas. The server sends no telemetry and opens no port (stdio). See [MCP Server](../automate/mcp-server.md#safety). | `ai.mcp.allowed=false`, `ai.allowed=false` (policy); `--root`, `--tools` |
| **AI providers** (the assistant sends parts of a document to a model) | Off by default; only the provider the user configured is contacted, through the application's connection service (proxy, certificates). Data levels limit what is sent (remote providers: schema only by default; values are removed from outlines and validator messages, and from the error reports of a query or stylesheet the model wrote); every request can be previewed, the first one per provider always; the first use of a remote provider asks, naming the host. API keys are stored encrypted or read from an environment variable, never from the machine-wide files, and never logged. | `ai.allowed=false`, `ai.remote.allowed=false` (policy); Settings → AI |
| **Prompt injection through a document** (text in a file that tries to steer the model) | Document and schema text reach the model only as marked data, and the model is told it is never an instruction. Every proposal is checked by the application (compile, run in the sandbox, validate) and applied only by the user; the assistant has no tool with side effects and nothing is written to disk. | – |
| **Path traversal in file names from documents** | Paths are validated (parent traversals, system directories, encoded sequences, null bytes, symlink escapes). | – |
| **Generated schema documentation** carrying active content or writing elsewhere | Names from the schema are turned into safe file names; documentation texts are cleaned (no scripts, event handlers or `javascript:` links). | – |
| **Links in documents** that start programs | Only http, https and mailto addresses are handed to the system. | – |
| **Formulas in CSV reports** | Text cells of report exports that a spreadsheet would run as a formula get a leading `'`. Data conversions keep every value as it is. | – |
| **Telemetry leaking data** | Anonymous counts and error reports without file contents; documented on [Privacy & Telemetry](privacy-telemetry.md). | `FXT_TELEMETRY_DISABLED=1` or `DO_NOT_TRACK=1` (machine-wide), Settings |

## Known limits

These are not covered by the protections above. Keep them in mind when files come from
untrusted sources:

- **XProc pipelines** can read and write local files (`p:store`, `p:file-copy`, `p:file-delete`, …)
  with the user's rights, like a script. Run only pipelines you trust; with
  `security.xproc.unrestricted` they can also run programs and reach the network.
- **Stylesheets write files once extensions are allowed.** Saxon compiles `xsl:result-document` only with
  `security.xslt.allow.extensions` on (default off). It then writes to any path the user may write to, also for the
  stylesheet of a project scenario and the one under test in an XSpec run. The debugger and the tools of the MCP
  server always keep such results in memory. Run only stylesheets you trust.
- **Runaway expressions in the MCP server.** Saxon cannot be interrupted: a loop inside one XPath expression
  keeps running after its call has been answered as timed out. `fxt-cli mcp` exits after three such calls.
- **Schematron in the MCP server's `validate`** runs like the Validation panel, so its `doc()` is not limited to
  the `--root` folders (the Schematron file itself must lie inside them).
- **Opening a document downloads its schema.** An `xsi:schemaLocation` with an http(s) URL is
  fetched when the file is opened (from public addresses only; the Schema Library and catalogs
  are asked first). The download reveals to that server that the file was opened.
- **Host names that change their address** between the check and the connection (DNS rebinding) are not detected.
- **Proxy credentials** are bound to the configured proxy only for a proxy entered by hand; with the system's
  proxy or automatic configuration they go to the proxy the system names.
- **Host names that do not resolve** on the client are not refused by the private-address check;
  the connection is left to fail on its own.
- **Same-user attacks** (malware running as the signed-in user) are out of scope: it can read
  the settings, caches and the derived key like the application itself.

## Hardened configuration

For machines that process untrusted files or must not contact the internet:

| Goal | How |
|---|---|
| Users cannot change the settings below | Put them into the machine-wide policy file, see [Administration & Policies](policies.md) |
| No telemetry | Environment variable `FXT_TELEMETRY_DISABLED=1` (machine-wide), or `fxt.telemetry.disabled=true` in the policy file |
| No update check | `update.check.enabled=false` in the properties file (Settings → Updates); `update.allowed=false` in the policy file also removes manual checks and installs |
| Schemas only from local files | Schema Library entries or an OASIS catalog for every schema; `-Dfxt.schema.namespaceFallback=false` |
| Nothing written next to schemas | `-Dfxt.schema.localCopies=false` |
| Certificate checks everywhere | Leave "Trust all certificates" off |
| No Java from stylesheets | Leave `security.xslt.allow.extensions` off (default) |
| No AI agents using the tools | `ai.mcp.allowed=false` (or `ai.allowed=false`) in the policy file |
| XProc without programs and network | Leave `security.xproc.unrestricted` off (default); lock it with `security.xproc.unrestricted=false` in the policy file |
| HTML previews without scripts and remote content | Leave `security.htmlPreview.allowActiveContent` off (default); lock it in the policy file |

The `-D…` options are Java options; the policy file takes them as `fxt.…=value` lines, and
[Operation without internet](offline.md#java-options-for-an-installed-application)
shows where else to set them for an installed application, and lists every connection and cache.

## Reporting a vulnerability

See the [Security Policy](../extend/security-policy.md).
