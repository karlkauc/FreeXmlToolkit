package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.OutputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import org.fxt.freexmltoolkit.util.PrivateFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Stored secrets are readable for the user's account only. */
class SecretsAtRestTest {

    @TempDir
    Path dir;

    private static String permissions(Path file) throws Exception {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(file));
    }

    private static void assumePosix() {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
    }

    @Test
    void privateFilesAreClosedToOthersEvenWhenTheyReplaceAnOpenOne() throws Exception {
        assumePosix();
        Path file = Files.writeString(dir.resolve("s.properties"), "old");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-rw-rw-"));
        try (OutputStream out = PrivateFiles.newOutputStream(file)) {
            out.write('x');
        }
        assertEquals("x", Files.readString(file));
        assertEquals("rw-------", permissions(file));
        PrivateFiles.createFolder(dir.resolve("app"));
        assertEquals("rwx------", permissions(dir.resolve("app")));
    }

    @Test
    void theMasterKeyIsRandomAndStaysOnDisk() throws Exception {
        Path key = dir.resolve("a/secret.key");
        String encrypted = new PasswordEncryptionServiceImpl(key).encrypt("geheim");
        assertTrue(Files.isRegularFile(key));
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            assertEquals("rw-------", permissions(key));
        }
        assertEquals("geheim", new PasswordEncryptionServiceImpl(key).decrypt(encrypted), "a later start");

        PasswordEncryptionServiceImpl other = new PasswordEncryptionServiceImpl(dir.resolve("b/secret.key"));
        other.encrypt("x");
        assertNotEquals(Files.readString(key), Files.readString(dir.resolve("b/secret.key")));
        assertEquals("", other.decrypt(encrypted), "the machine's names alone do not decrypt it");
    }

    @Test
    void valuesOfEarlierVersionsStillDecrypt() throws Exception {
        // a key file that cannot be created: the service falls back to the key earlier versions used
        Path blocked = Files.writeString(dir.resolve("file"), "").resolve("secret.key");
        String old = new PasswordEncryptionServiceImpl(blocked).encrypt("alt");
        PasswordEncryptionServiceImpl now = new PasswordEncryptionServiceImpl(dir.resolve("c/secret.key"));
        assertEquals("alt", now.decrypt(old), "before the first new secret");
        now.encrypt("neu");
        assertEquals("alt", now.decrypt(old), "and after it");
        assertFalse(Files.exists(blocked));
    }

    @Test
    void webServersAreNotOfferedTheWindowsAccount() {
        String before = System.getProperty("jdk.http.ntlm.transparentAuth");
        try {
            java.util.Properties settings = new java.util.Properties();
            settings.setProperty("http.proxy.windowsSignOn", "true");
            ConnectionServiceImpl.applyGlobalSettings(ProxySettings.from(settings));
            assertEquals("disabled", System.getProperty("jdk.http.ntlm.transparentAuth"));
        } finally {
            if (before == null) {
                System.clearProperty("jdk.http.ntlm.transparentAuth");
            } else {
                System.setProperty("jdk.http.ntlm.transparentAuth", before);
            }
        }
    }

    @Test
    void proxyCredentialsGoToTheConfiguredProxyOnly() throws Exception {
        java.util.Properties settings = new java.util.Properties();
        new ProxySettings(ProxySettings.Mode.MANUAL, "proxy.example", 8080, java.util.List.of(), "user", "pass", null, false,
                1000, 1000).writeTo(settings);
        java.net.Authenticator authenticator = ProxyAuthenticator.forSettings(ProxySettings.from(settings));
        assertEquals("user", ask(authenticator, "proxy.example", 8080).getUserName());
        org.junit.jupiter.api.Assertions.assertNull(ask(authenticator, "attacker.example", 8080));
        org.junit.jupiter.api.Assertions.assertNull(ask(authenticator, "proxy.example", 3128));
    }

    private static java.net.PasswordAuthentication ask(java.net.Authenticator authenticator, String host, int port) {
        return java.net.Authenticator.requestPasswordAuthentication(authenticator, host, null, port, "http", "", "basic",
                null, java.net.Authenticator.RequestorType.PROXY);
    }
}
