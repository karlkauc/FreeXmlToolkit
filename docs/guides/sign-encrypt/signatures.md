# XML Digital Signatures

!!! note
    Signing, signature validation (including detailed and PKIX
    trust/chain/revocation/timestamp validation) and self-signed certificate creation
    live on the **Sign & Encrypt** page. Click **Sign & Encrypt** in the
    activity bar to open it as a tab in the main editor area. The same page encrypts and decrypts
    XML - see [XML Encryption](encryption.md). On the command line: `fxt-cli sign` and
    `fxt-cli verify` ([Command Line](../../automate/cli-sign.md#sign)).

This tool lets you digitally sign XML documents and verify signatures. A digital signature proves that a document is authentic and hasn't been changed.

## Before you start

- A saved document; signing reads the file from disk.
- A keystore with your certificate. The first step on this page creates one.

---

## Overview

![The Sign & Encrypt page](../../img/unified-shell-signature.png#only-light)
![The Sign & Encrypt page](../../img/unified-shell-signature-dark.png#only-dark)
*Signing, validation and certificate creation live on the Signature page (screenshot may show an older layout)*

### What Can You Do?

Click **Sign & Encrypt** in the [activity bar](../../get-started/workspace-tour.md). The
page opens as a tab in the main editor area, and the side panel on the left lists the actions in
order of use (Encrypt, Decrypt and Inspect Encryption are described in [XML Encryption](encryption.md)). Click an action to show it on the page; the current action is
highlighted, and the status message of the previously selected action is cleared:

| Action | Description |
|-----|-------------|
| **Sign XML File** | Sign a document with your keystore *(default)* |
| **Validate Signature** | Check if the signed document is valid (plus a detailed report) |
| **Create Certificate** | Generate your own digital ID (keystore) |
| **Expert Mode** | PKIX trust validation against a trust store, with optional revocation check |

### How the Page Is Organized

Every action uses the same layout, from top to bottom:

| Part | Shown for | Description |
|------|-----------|-------------|
| **Header** | All actions | The name of the selected action |
| **DOCUMENT** | All actions except Create Certificate | The XML file to work on - the active document by default; **Browse** picks a different file |
| **KEYSTORE** | Sign XML File, Create Certificate, Encrypt, Decrypt (with a keystore key) | The keystore file, alias and passwords (see below) - you enter them only once, the actions share them |
| **Action form** | All actions | The options of the action and its primary button (e.g. **Sign Document**) |
| **Status line** | All actions | The outcome of the last action |

### The KEYSTORE Section

| Field | Description |
|-------|-------------|
| **Keystore row** | The selected keystore file, its name on its own line (full path as tooltip). Until you pick one it reads *"No keystore — choose or drop a .jks / .p12"*, and clicking it works like **Change**. Click **Change** to browse, pick a favorite from the **star menu**, or drop a file from your file manager (`.jks`, `.keystore`, `.p12`, `.pfx`) |
| **Keystore alias** | Name of the key entry in the keystore |
| **Keystore password** | Password protecting the keystore file |
| **Alias password** | Password protecting the private key |

---

## 1. Create a Certificate

Before signing documents, you need a digital certificate (like a digital ID card).

![Create Certificate](../../img/signature-create-cert.png)
*Certificate creation form with DN details*


### Key Type

**RSA 2048** *(default)*, **RSA 3072**, **RSA 4096**, or an elliptic curve key **EC P-256**,
**EC P-384**, **EC P-521**. EC keys sign with ECDSA and receive encrypted documents with ECDH-ES
([XML Encryption](encryption.md)); RSA keys sign with RSA or RSA-PSS and receive with RSA-OAEP.

### Certificate Details (Distinguished Name)

All fields are optional - blank ones are simply omitted from the subject.

| Field | Description | Example |
|-------|-------------|---------|
| **Common Name (CN)** | Your name or the certificate name | John Smith |
| **Organization (O)** | Your company or organization | Acme Corp |
| **Organizational Unit (OU)** | Your department | IT Security |
| **Locality (L)** | Your city | Vienna |
| **State (ST)** | Your state or province | Vienna |
| **Country (C)** | Two-letter country code | AT |
| **Email** | Contact e-mail address | john@example.com |

### Keystore Security

The alias and passwords come from the page's **KEYSTORE** section - all three are required:

| Field | Description |
|-------|-------------|
| **Keystore alias** | Alias of the new key entry; also names the output folder and files |
| **Keystore password** | Password to protect the keystore file |
| **Alias password** | Password to protect the private key (can be same as keystore) |

### What Gets Generated

You choose the key type; the other certificate parameters are fixed:

| Property | Value |
|----------|-------|
| **Key** | The selected [key type](#key-type) |
| **Signature algorithm** | SHA256withRSA (RSA keys) or SHA256withECDSA (EC keys) |
| **Validity** | 1 year from creation |
| **Type** | Self-signed (issuer = subject) |

The files are written to `certs/<alias>/` in the application's working directory:

| File | Content |
|------|---------|
| `<alias>_KeyStore.jks` | The Java keystore with the private key and certificate |
| `<alias>_publicKey.pem` | The certificate as PEM |
| `<alias>_privateKey.pem` | The encrypted private key as PEM (encrypted with the keystore password) |
| `summary.txt` | Alias and certificate details (no passwords - keep those yourself) |

### How to Create a Certificate

1. On the **Sign & Encrypt** page, choose **Create Certificate** in the side panel
2. Fill in the alias and both passwords in the **KEYSTORE** section
3. Fill in the Distinguished Name fields
4. Click **"Create Certificate"**
5. The status line shows the path of the new keystore, which is **selected automatically** -
   you can sign with it right away
6. Keep the keystore file and passwords safe!

**Important:** Remember your passwords! They cannot be recovered.

!!! tip
    If you leave the alias or a password blank, the field is highlighted
    in red when you click **Create Certificate**. The highlight clears as soon as you start typing.

---

## 2. Sign an XML Document

![Sign Document](../../img/signature-sign-process.png)
*Document signing interface*

**Sign XML File** is the action the Signature page shows first. The DOCUMENT row is pre-filled
with the active document.

### The Sign Form

| Section | Description |
|---------|-------------|
| **DOCUMENT** | The XML file to sign (the active document by default); **Browse** picks a different file |
| **KEYSTORE** | The keystore file, **Keystore alias**, **Keystore password** and **Alias password** |
| **SIGNATURE OPTIONS - Signature type** | **Enveloped** *(default)*, **Enveloping** or **Detached** (see below). With **Detached** selected, a hint explains that a separate `<name>.sig.xml` is written - validate that file and keep both files in the same folder |
| **SIGNATURE OPTIONS - Signature method, Digest, Canonicalization** | **Automatic** picks RSA-SHA256 for RSA keys and ECDSA-SHA256 for EC keys; also RSA-SHA384/512, RSA-PSS (SHA-256/384/512) and ECDSA-SHA384/512. Digest SHA-256 *(default)*, SHA-384 or SHA-512. Canonicalization exclusive *(default)* or inclusive, each with or without comments, or C14N 1.1 (without comments). SHA-1 is not offered and is rejected on verification |
| **Sign Document** | Runs the signing; the outcome appears in the status line |
| **CERTIFICATE** | **Show certificate details** loads the certificate of the selected keystore/alias: subject, issued/expires, serial, signature algorithm, key usage and the SHA-256 fingerprint (with a copy button) |

### Signature Types and Output Files

There is no output-file picker: the result is written **next to the original**, which is left
untouched, and opened in the editor automatically.

| Type | Structure | Output file |
|------|-----------|-------------|
| **Enveloped** | The `ds:Signature` element is inserted into the signed document | `<name>.signed.xml` |
| **Enveloping** | The signed content is wrapped inside the signature document | `<name>.signed.xml` |
| **Detached** | A standalone signature document referencing the original file by relative URI | `<name>.sig.xml` |

!!! note "Detached signatures"
    keep the `.sig.xml` file together with the original document -
    the signature references the file by name and cannot be verified without it.

### How to Sign a Document

1. Open the **Sign & Encrypt** page and choose **Sign XML File** in the side panel
2. Select your keystore in the **KEYSTORE** section - click
   **Change**, pick a favorited keystore from the **star menu** next to the keystore row (see
   [Favorites Integration](#favorites-integration) below), or **drop** a keystore file
   (`.jks`, `.keystore`, `.p12`, `.pfx`) from your file manager onto the KEYSTORE row
   (Expert Mode's trust store row accepts drops the same way)
3. Enter the keystore alias, keystore password and alias password
4. Check the **DOCUMENT** row - it shows the active document; click **Browse** to sign a
   different file
5. Pick the signature type (Enveloped, Enveloping or Detached)
6. Click **"Sign Document"**
7. The signed file (`<name>.signed.xml` or `<name>.sig.xml`) opens in a new editor tab in the
   background; the Signature page stays in front and offers **Validate this signature**

!!! warning "Unsaved changes"
    signing reads the document **from disk**. If it has unsaved changes,
    you are asked *"Save changes to <file> first?"* - **Save and Continue** signs your current
    text, **Use Saved Version** signs the file as last saved, **Cancel** stops.

!!! tip
    Missing inputs are highlighted in red when you click **Sign Document**: signing
    without a keystore marks the keystore entry, and a blank alias or password marks that field.
    The highlight disappears as soon as you start typing.

---

## 3. Verify a Signature

![Verify Signature](../../img/signature-validation.png)
*Verifying a signed document*

### How to Verify a Signature

1. Right after signing, click **Validate this signature** below the status line - it switches to
   **Validate Signature** with the signed file and runs the check. Otherwise open the signed XML
   file in the editor (it becomes the active document)
2. On the **Sign & Encrypt** page, choose **Validate Signature** in the side panel
3. Check the **DOCUMENT** row - it shows the active document; click **Browse** to check a
   different file
4. Click the **Run Validation** button
5. See the result in the status line (failures additionally open an explanatory dialog)

For a detailed report (validity plus signing-certificate details), use the outlined
**Validate (Details)** button instead - it also checks the document in the DOCUMENT row, and the report opens as `Signature-Report.txt` in a new tab.

### Validation Results

Each validation outcome explains in plain language what happened and what to do about it.

| Result | Meaning |
|--------|---------|
| **Valid** (green status) | The signature is authentic and the document is unchanged |
| **No signature found** (red hint) | The document doesn't contain a signature - sign it first |
| **Invalid signature** (error dialog) | The document was modified after signing. The dialog names what failed: the signature value itself or a specific reference |
| **Certificate cannot be used** (dialog) | The signature carries no usable key: neither an embedded X.509 certificate nor a `KeyValue` (only a reference to the certificate, or a key format such as RFC 4050 `ECDSAKeyValue`), or the key does not fit the signature method. Ask the sender for a signature that embeds its certificate, or use **Validate (Details)** |
| **Weak algorithm** (rejected) | The signature uses SHA-1 or MD5 (RSA, DSA, ECDSA, HMAC) or an RSA key below 1024 bits, which is rejected for security reasons. Re-sign the document with SHA-256 or SHA-512 |
| **Error** (dialog) | Something else went wrong - the dialog includes collapsible technical details |

The key for the check comes from the signature itself: its embedded X.509 certificate, or - only when no certificate is embedded - its `KeyValue` (RSA, EC). Legacy signatures (SHA-1, MD5, DSA, RFC 4050 `ECDSAKeyValue`) are not supported. This shows the document was not changed since it was signed with that key; who signed it is shown by the certificate's trust check.

### What the Verification Checks

| Check | What It Means |
|-------|---------------|
| **Authenticity** | The signature was created by the certificate holder |
| **Integrity** | The document hasn't been changed since signing |
| **Certificate** | Not checked here - [Expert Mode](#4-expert-mode-trust-validation) checks its validity period and issuer |

---

## 4. Expert Mode - Trust Validation

In addition to checking that a signature is mathematically valid, you can
check whether the signing certificate is actually **trusted**.

![Expert Mode](../../img/signature-expert.png)
*Expert Mode: trust store, revocation check and Validate (Trust)*

Basic validation confirms that a signature is intact and matches its certificate. **Trust
validation** goes further: it checks the signing certificate's chain against a **trust store** -
a collection of certificate authorities you trust - to decide whether the certificate really
comes from a trusted source (PKIX path validation).

Expert Mode shows the **DOCUMENT** row, the **TRUST STORE** section and one action:

| Control | Description |
|---------|-------------|
| **DOCUMENT** | The signed XML file to check - the active document by default; **Browse** picks a different file |
| **Trust store row** | The trust store to validate against - `default (cacerts)` until you pick one. **Change** opens a file chooser (`.jks`, `.p12`, `.pfx`, `.keystore`); the **star menu** lists your keystore favorites; dropping a file onto the row works too |
| **Trust store password (optional)** | The password of the trust store, if it has one. This field is separate from the keystore password |
| **Check revocation (OCSP/CRL)** | Also verify that the certificate has not been revoked |
| **Validate (Trust)** | Runs the validation on the document in the DOCUMENT row and opens the report |

### How to Run Trust Validation

1. Open the signed XML document, then choose **Expert Mode** on the **Sign & Encrypt** page (the
   DOCUMENT row shows the active document; **Browse** picks a different file).
2. (Optional) Click **Change** in the trust store row to choose the trust store to validate
   against - or pick a favorited keystore from the **star menu** next to the trust store row.
   By default the application uses the JVM's built-in `cacerts` store, which contains
   well-known public certificate authorities.
3. (Optional) If your trust store is password-protected, enter its password in the
   **Trust store password** field below the trust store row.
4. (Optional) Tick **Check revocation (OCSP/CRL)** to also verify that the certificate has not
   been revoked.
5. Click **Validate (Trust)**.
6. A trust report (`Signature-Trust-Report.txt`) opens in a new tab.

### What the Trust Report Tells You

| Item | What It Means |
|------|---------------|
| **Trusted** | Whether the signing certificate chains up to a certificate in the trust store |
| **Trust anchor** | The trusted certificate (certificate authority) at the top of the chain |
| **Revocation** | Whether the certificate has been revoked (only when revocation checking is on), or that the CRL/OCSP service could not be reached |
| **Timestamp** | Timestamp information found with the signature, if any |
| **Detail** | The reason for the result. It also says when the signature covers only a part of the document, or when the document has several signatures (only the first is checked) |

The signature itself is checked first; when it is not valid, the report says so and the certificate is
not checked. A signature that carries only a `KeyValue` has no certificate and is never trusted.

!!! note
    A signature can be mathematically **valid** but **not trusted** if its certificate
    is self-signed or issued by an authority that is not in your trust store. Trust validation is
    the step that tells the two situations apart. Certificates created with **Create Certificate**
    are self-signed, so they are only trusted if you add them to the trust store you validate against.

---

## Favorites Integration

Save frequently used files for quick access:

- **Add Favorite** (Ctrl+D) - Add the active document to favorites
- **Favorites** (Ctrl+Shift+D) - Show/hide the Favorites activity panel

The Favorites panel provides quick access to your saved keystores, XML files, and signed documents.

Keystore and trust store files (`.jks`, `.p12`, `.pfx`,
`.keystore`) are their own **Keystore** favorite type with a lock icon.
On the Signature page, the **keystore row** (KEYSTORE
section) and the **trust store row** (Expert Mode) each carry a **star menu** listing
your keystore favorites - pick one to select it without browsing the file system. See
[Favorites System](../edit-xml/favorites.md) for details.

---

## Keyboard Shortcuts

The Signature page has no shortcuts of its own; the shell-wide favorites shortcuts are the
useful ones here:

| Shortcut | Action |
|----------|--------|
| Ctrl+D | Add the active document to favorites |
| Ctrl+Shift+D | Toggle the Favorites panel |

---

## Tips

- **Keep your keystore safe** - It's your digital identity
- **Remember your passwords** - They cannot be recovered
- **Signed files are new files** - The original is not modified
- **Delete old `summary.txt` files** - Earlier versions wrote the passwords into them in plain text
- **Use strong passwords** - At least 12 characters with mixed case, numbers, symbols
- **Backup your keystore** - Store copies in secure locations
- **Check validity regularly** - Certificates expire after the validity period (one year for
  certificates created here; **Show certificate details** in the Sign form shows the days remaining)

---

## Troubleshooting

| Problem | Solution |
|---------|----------|
| Wrong password | Double-check keystore and key passwords |
| A field is highlighted in red | The input is missing - select a keystore or fill in the alias/password; the highlight clears while you type |
| Key not found | Verify the key alias exists in the keystore |
| Validation fails | The error dialog names what changed - the document was modified after signing |
| "Certificate cannot be used" | The signature has neither an embedded X.509 certificate nor a readable `KeyValue` - ask the sender to re-sign with the certificate embedded, or use **Validate (Details)** |
| "Weak algorithm" (SHA-1, MD5, short key) | Such signatures are rejected for security - re-sign the document with SHA-256 or SHA-512 |
| Certificate expired | Create a new certificate with the **Create Certificate** action (certificates are valid for one year) |
| Valid but "not trusted" | The certificate is self-signed or its issuer is not in the trust store - pick a trust store that contains it in **Expert Mode** |
| Detached signature does not verify | The `.sig.xml` references the original by file name - keep both files in the same folder |

---

## Supported Formats

| Type | Formats |
|------|---------|
| **Input** | XML files (`.xml`) |
| **Keystores / trust stores** | `.jks`, `.p12`, `.pfx`, `.keystore` (Create Certificate always produces a `.jks`) |
| **Output** | Enveloped/enveloping: `<name>.signed.xml`; detached: `<name>.sig.xml` |

---

## Common Questions

### What if I lose my password?

Unfortunately, passwords cannot be recovered. You'll need to create a new certificate.

### Can I sign multiple files at once?

Currently, files must be signed one at a time.

### What signature type is used?

The tool creates XML signatures (XMLDSig) with RSA-SHA256 (RSA keys) or ECDSA-SHA256 (EC keys)
and exclusive canonicalization unless you choose other algorithms in the Sign form.
You choose the structure in the Sign form: **enveloped** (default - the signature is embedded
within the XML document), **enveloping** (the content is wrapped inside the signature document)
or **detached** (a separate `.sig.xml` file referencing the original).

### Can I sign PDFs?

No, this tool is specifically for XML documents. Use the PDF Generator for PDF-related tasks.

## Next steps

- [XML Encryption](encryption.md)
- [fxt-cli: sign and encrypt](../../automate/cli-sign.md)
