package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link SignatureService#isWeakAlgorithm}: every SHA-1 and MD5 method is weak, SHA-2/SHA-3 are not. */
class SignatureServiceWeakAlgorithmTest {

    @Test
    @DisplayName("SHA-1 and MD5 signature and digest methods are weak")
    void sha1AndMd5AreWeak() {
        for (String uri : new String[] {
                "http://www.w3.org/2000/09/xmldsig#sha1",
                "http://www.w3.org/2000/09/xmldsig#rsa-sha1",
                "http://www.w3.org/2000/09/xmldsig#dsa-sha1",
                "http://www.w3.org/2000/09/xmldsig#hmac-sha1",
                "http://www.w3.org/2001/04/xmldsig-more#ecdsa-sha1",
                "http://www.w3.org/2007/05/xmldsig-more#sha1-rsa-MGF1",
                "http://www.w3.org/2001/04/xmldsig-more#md5",
                "http://www.w3.org/2001/04/xmldsig-more#rsa-md5",
                "http://www.w3.org/2001/04/xmldsig-more#hmac-md5"}) {
            assertTrue(SignatureService.isWeakAlgorithm(uri), uri);
        }
    }

    @Test
    @DisplayName("SHA-2 and SHA-3 methods are not weak")
    void sha2AndSha3AreNotWeak() {
        for (String uri : new String[] {
                "http://www.w3.org/2001/04/xmlenc#sha256",
                "http://www.w3.org/2001/04/xmldsig-more#sha384",
                "http://www.w3.org/2001/04/xmlenc#sha512",
                "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256",
                "http://www.w3.org/2001/04/xmldsig-more#ecdsa-sha512",
                "http://www.w3.org/2007/05/xmldsig-more#sha256-rsa-MGF1",
                "http://www.w3.org/2007/05/xmldsig-more#sha3-256",
                "http://www.w3.org/2001/04/xmldsig-more#hmac-sha256",
                "", }) {
            assertFalse(SignatureService.isWeakAlgorithm(uri), uri);
        }
        assertFalse(SignatureService.isWeakAlgorithm(null));
    }
}
