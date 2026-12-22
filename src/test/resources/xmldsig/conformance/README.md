# XMLDSig conformance vectors

`santuario/` holds the signed documents of the XML Signature interop test sets that Apache Santuario
(XML Security for Java) keeps in `src/test/resources` (commit `c64d2c5eef3b497b7f9a9999b0cba2c3186c266e`, Apache License 2.0, see
`santuario/LICENSE` and `santuario/NOTICE`), with their original relative paths, plus the `certs` folders:

| Folder | Origin |
|---|---|
| `ie/baltimore/merlin-examples/` | Merlin Hughes (Baltimore) interop sets: xmldsig-twenty-three, fifteen, sixteen, eighteen, exc-c14n, filter2, xmlenc-five (signatures over encrypted data), IAIK tests |
| `com/phaos/phaos-xmldsig-three/` | Phaos interop set (HMAC, DSA, RSA, detached, manifests, XSLT) |
| `com/rsasecurity/` | RSA Security samples |
| `interop/c14n/`, `interop/xfilter2/` | C14N and XPath Filter 2.0 interop |
| `org/w3c/www/interop/xmldsig/` | W3C XMLDSig second edition: C14N 1.1, dname, xpointer |
| `org/w3c/www/interop/xmldsig11/` | W3C XML Signature 1.1 interop: ECDSA P-256/384/521, SHA-2 (Microsoft, Oracle, Sun) |

`santuario.tsv` pins what `SignatureService.validateSignatureDetailed` answers for each file
(`XmlDsigConformanceTest`). Verdict `OK` = intended, `GAP` = a valid signature the service cannot check yet.

Legacy signatures are deliberately not supported: SHA-1, MD5, DSA, RSA below 1024 bits and RFC 4050
`ECDSAKeyValue`. Their vectors are pinned as refusals with verdict `OK`; no `GAP` is open.

## Findings (2026-12-22)

| Count | Status | Verdict | Why |
|---:|---|---|---|
| 18 | VALID | OK | key given as `KeyValue` (RSAKeyValue, dsig11:ECKeyValue): ECDSA P-256/384/521 and RSA with SHA-2 |
| 341 | WEAK_ALGORITHM | OK | SHA-1 / MD5 (signature or digest), or an RSA key below 1024 bits (secure validation) |
| 27 | UNSUPPORTED_KEY_INFO | OK | key given as RFC 4050 `ECDSAKeyValue` (xmldsig-more namespace): legacy, not supported |
| 4 | UNSUPPORTED_KEY_INFO | OK | HMAC key in an `EncryptedKey` (signatures over encrypted data) |

Fixed with this suite (2026-12-22):
- SHA-1 and MD5 methods: before, only RSA-SHA1 and the SHA-1 digest counted as weak; DSA-SHA1, HMAC-SHA1/MD5,
  ECDSA-SHA1 and RSA-PSS-SHA1 ended as an application error (`ERROR`, logged as error). A refusal by secure
  validation (short key) is `WEAK_ALGORITHM` too.
- KeyValue keys: taken only when no certificate is embedded, so a trusted certificate can never vouch for a
  signature made with another key (`SignatureServiceOutcomeTest.anEmbeddedCertificateWinsOverTheKeyValue`).

To refresh: copy the files again from Santuario and regenerate the manifest from the probe output;
keep the verdict column by hand.
