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

## Findings (2026-12-22)

| Count | Status | Verdict | Why |
|---:|---|---|---|
| 335 | WEAK_ALGORITHM | OK | SHA-1 / MD5 (signature or digest), or a key below the secure-validation minimum |
| 18 | UNSUPPORTED_KEY_INFO | GAP | key given as `KeyValue` (RSAKeyValue, dsig11:ECKeyValue) - valid when the key is taken from it |
| 27 | UNSUPPORTED_KEY_INFO | GAP | key given as RFC 4050 `ECDSAKeyValue` (xmldsig-more namespace), which the JDK cannot read |
| 6 | UNSUPPORTED_KEY_INFO | OK | `KeyValue` with an RSA key below 1024 bits - would be WEAK_ALGORITHM with KeyValue support |
| 4 | UNSUPPORTED_KEY_INFO | OK | HMAC key in an `EncryptedKey` (signatures over encrypted data) |

Fixed with this suite: DSA-SHA1, HMAC-SHA1/MD5, ECDSA-SHA1 and RSA-PSS-SHA1 were not recognised as weak
and ended as an application error (`ERROR`, logged as error); a refusal by secure validation (short key)
is now `WEAK_ALGORITHM` too.

To refresh: copy the files again from Santuario and regenerate the manifest from the probe output;
keep the verdict column by hand.
