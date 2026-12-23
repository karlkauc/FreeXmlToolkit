package org.fxt.freexmltoolkit.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What counts as "on this machine" for references from documents. */
class LocalUrisTest {

    @ParameterizedTest
    @ValueSource(strings = {"file:/tmp/a.xml", "file:///tmp/a.xml", "file://localhost/tmp/a.xml", "a/b.xml", "../b.xml",
        "/tmp/a b.xml", "jar:file:/tmp/x.jar!/a.xml", "jar:jar:file:/tmp/x.jar!/y.jar!/a.xml", "data:text/plain,x",
        "classpath:/x.xsl", "urn:iso:std:x", "C:/data/a.xml", "C:\\data\\a b.xml", "file:/tmp/a b.xml", ""})
    void local(String uri) {
        assertTrue(LocalUris.isLocal(uri), uri);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://h/a.xml", "HTTPS://h/a.xml", "ftp://h/a.xml", "jar:http://h/x.jar!/a.xml",
        "JAR:Http://h/x.jar!/a.xml", "jar:jar:http://h/x.jar!/y.jar!/a.xml", "jar:http://h/x.jar", "jar:x.jar!/a",
        "file://host/share/a.xml", "jar:file://host/share/x.jar!/a.xml", "//host/share/a.xml", "\\\\host\\share\\a.xml",
        "jar:http://h/a b.jar!/x", "file://host/a b.xml", "ldap://h/x", "netdoc:/etc/passwd", "gopher://h", "mailto:x@h"})
    void remote(String uri) {
        assertFalse(LocalUris.isLocal(uri), uri);
    }

    @Test
    void onWindowsNetworkPathsAreRemoteUnlessTheUserOpenedAFileThere() {
        for (String uri : new String[] {"file:////Server/share/a.xml", "file:/%5C%5CServer/share/a.xml", "file://Server/share/a.xml"}) {
            assertFalse(LocalUris.isLocal(URI.create(uri), true, Set.of()), uri);
            assertTrue(LocalUris.isLocal(URI.create(uri), true, Set.of("server")), uri);
            assertFalse(LocalUris.isLocal(URI.create(uri), true, Set.of("other")), uri);
        }
        assertTrue(LocalUris.isLocal(URI.create("file:///C:/data/a.xml"), true, Set.of()));
        assertFalse(LocalUris.isLocalUnparsed("file:////server/a b.xml", true));
    }

    @Test
    void aMissingReferenceIsNotLocal() {
        assertFalse(LocalUris.isLocal((String) null));
        assertFalse(LocalUris.isLocal((URI) null));
        assertEquals(true, LocalUris.isLocal(URI.create("x.xml")));
    }
}
