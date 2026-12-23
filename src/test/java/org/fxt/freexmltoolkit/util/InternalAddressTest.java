package org.fxt.freexmltoolkit.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What counts as internal: addresses, network shares, file names and spreadsheet cells from documents. */
class InternalAddressTest {

    @ParameterizedTest
    @ValueSource(strings = {"0.0.0.0", "127.0.0.1", "10.1.2.3", "100.64.0.1", "100.127.255.1", "169.254.169.254",
        "192.168.1.1", "[::]", "[::1]", "[::ffff:127.0.0.1]", "[::127.0.0.1]", "[fd00::1]", "[fc00::1]", "[fe80::1]",
        "[64:ff9b::7f00:1]", "[2002:7f00:1::]"})
    void internal(String host) {
        assertFalse(PathValidator.isUrlSafeToAccess("http://" + host + "/a.xsd"), host);
    }

    @ParameterizedTest
    @ValueSource(strings = {"93.184.215.14", "100.128.0.1", "100.63.0.1", "[2606:2800:21f:cb07:6820:80da:af6b:8b2c]",
        "[64:ff9b::5db8:d70e]"})
    void external(String host) {
        assertTrue(PathValidator.isUrlSafeToAccess("http://" + host + "/a.xsd"), host);
    }

    @Test
    void aShareIsLookedAtOnlyOnServersTheUserOpenedFilesFrom() {
        assertFalse(LocalUris.isLocalPath("\\\\host\\share\\a.xsd", true, Set.of()));
        assertFalse(LocalUris.isLocalPath("//host/share/a.xsd", true, Set.of("other")));
        assertTrue(LocalUris.isLocalPath("\\\\HOST\\share\\a.xsd", true, Set.of("host")));
        assertTrue(LocalUris.isLocalPath("C:\\data\\a.xsd", true, Set.of()));
        assertTrue(LocalUris.isLocalPath("//usr/share/a.xsd", false, Set.of()));
    }

    @Test
    void aReadScopeEndsWithTheAction(@TempDir Path dir) throws Exception {
        Path root = Files.createDirectory(dir.resolve("root")).toRealPath();
        Path outside = Files.writeString(dir.resolve("secret.xsd"), "x");
        assertTrue(ReadScope.allows(outside));
        assertFalse(ReadScope.within(List.of(root), () -> ReadScope.allows(outside)));
        assertFalse(ReadScope.within(List.of(root), () -> ReadScope.allows(root.resolve("../secret.xsd"))));
        assertTrue(ReadScope.within(List.of(root), () -> ReadScope.allows(root.resolve("a.xsd"))));
        assertTrue(ReadScope.allows(outside));
    }

    @Test
    void namesOfASchemaDoNotBecomePaths() {
        assertEquals("FundType", PageFileNames.of("FundType"));
        assertEquals("Größe_1.x-y", PageFileNames.of("Größe_1.x-y"));
        for (String name : new String[] {"../../index", "..", ".", "a/b", "a\\b", "C:x", "a:b", "x\n", ""}) {
            String file = PageFileNames.of(name);
            assertTrue(file.matches("[\\p{L}\\p{N}_-]+"), file);
        }
        assertFalse(PageFileNames.of("a/b").equals(PageFileNames.of("a:b")));
    }

    @Test
    void reportCellsAreNoFormulas() {
        assertEquals("'=HYPERLINK(1)", FormattingUtils.csvText("=HYPERLINK(1)"));
        assertEquals("'@SUM(1)", FormattingUtils.csvText("@SUM(1)"));
        assertEquals("'+49 1 cmd", FormattingUtils.csvText("+49 1 cmd"));
        assertEquals("'-2+3+cmd|' /C calc'!A0", FormattingUtils.csvText("-2+3+cmd|' /C calc'!A0"));
        for (String same : new String[] {"-5", "-1,234.50", "+3", "-1.5E-3", "-12 %", "text", ""}) {
            assertEquals(same, FormattingUtils.csvText(same));
        }
    }

    @Test
    void onlyWebAndMailAddressesAreOpened() {
        for (String uri : new String[] {"file:///tmp/x", "file://host/share/x.exe", "ms-msdt:/id", "javascript:alert(1)", "x"}) {
            assertFalse(DesktopActions.isWebAddress(java.net.URI.create(uri)), uri);
        }
        for (String uri : new String[] {"https://example.org", "HTTP://example.org", "mailto:a@example.org"}) {
            assertTrue(DesktopActions.isWebAddress(java.net.URI.create(uri)), uri);
        }
    }

    @Test
    void anAnswerIsReadUpToItsLimit() throws Exception {
        byte[] data = new byte[100];
        assertEquals(100, new LimitedInputStream(new java.io.ByteArrayInputStream(data), 100).readAllBytes().length);
        org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                () -> new LimitedInputStream(new java.io.ByteArrayInputStream(data), 99).readAllBytes());
    }
}
