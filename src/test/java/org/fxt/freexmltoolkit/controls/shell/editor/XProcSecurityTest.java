package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpServer;

/** XProc pipelines run no programs and reach no network unless allowed. */
@DisplayName("XProc security")
class XProcSecurityTest {

    @TempDir
    Path dir;

    private static String pipeline(String body) {
        return """
                <p:declare-step xmlns:p="http://www.w3.org/ns/xproc" version="3.0">
                  <p:output port="result"/>
                  %s
                </p:declare-step>
                """.formatted(body);
    }

    @Test
    @DisplayName("os-exec, run and http-request are refused, also from imported libraries")
    void restrictedSteps() throws Exception {
        String osExec = pipeline("<p:os-exec command=\"rm\" args=\"-rf /\"><p:with-input><p:empty/></p:with-input></p:os-exec>");
        assertEquals(List.of("p:os-exec"), XProcSecurity.restrictedSteps(osExec, null));
        XProcRunner.Result result = XProcRunner.runPipeline(osExec, null, null, null);
        assertTrue(result.isError());
        assertTrue(result.text().contains("p:os-exec") && result.text().contains("not allowed"), result.text());

        Files.writeString(dir.resolve("lib.xpl"), """
                <p:library xmlns:p="http://www.w3.org/ns/xproc" version="3.0">
                  <p:declare-step type="my:fetch" xmlns:my="urn:my">
                    <p:output port="result"/>
                    <p:http-request href="http://example.org/"/>
                  </p:declare-step>
                </p:library>
                """);
        Path main = dir.resolve("main.xpl");
        String withImport = pipeline("<p:import href=\"lib.xpl\"/><p:identity><p:with-input><doc/></p:with-input></p:identity>");
        Files.writeString(main, withImport);
        assertEquals(List.of("p:http-request"), XProcSecurity.restrictedSteps(withImport, main.toFile()));
        assertEquals(List.of("p:run"), XProcSecurity.restrictedSteps(pipeline("<p:run><p:with-input/></p:run>"), null));
    }

    @Test
    @DisplayName("documents and doc() from the network are not loaded; local pipelines run")
    void noNetwork() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            byte[] body = "<leak/>".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/xml");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/doc.xml";
            XProcRunner.Result load = XProcRunner.runPipeline(pipeline("<p:load href=\"" + url + "\"/>"), null, null, null);
            assertTrue(load.isError(), load.text());
            assertTrue(load.text().contains("not allowed") || load.text().toLowerCase().contains("network"), load.text());

            XProcRunner.Result doc = XProcRunner.runPipeline(pipeline(
                    "<p:identity><p:with-input select=\"doc('" + url + "')\"><doc/></p:with-input></p:identity>"),
                    null, null, null);
            assertTrue(doc.isError(), doc.text());

            XProcRunner.Result inline = XProcRunner.runPipeline(pipeline(
                    "<p:identity><p:with-input select=\"/\"><p:inline><greeting>hi</greeting></p:inline></p:with-input></p:identity>"),
                    null, null, null);
            assertFalse(inline.isError(), inline.text());
            assertTrue(inline.text().contains("<greeting>hi</greeting>"), inline.text());
            assertEquals(0, requests.get(), "the network was reached");

            // the setting (or the administrator policy) lifts the restriction
            var props = org.fxt.freexmltoolkit.di.ServiceRegistry.get(org.fxt.freexmltoolkit.service.PropertiesService.class);
            props.set(XProcSecurity.UNRESTRICTED, "true");
            try {
                XProcRunner.Result allowed = XProcRunner.runPipeline(pipeline("<p:load href=\"" + url + "\"/>"), null, null, null);
                assertFalse(allowed.isError(), allowed.text());
                assertEquals(1, requests.get());
            } finally {
                props.set(XProcSecurity.UNRESTRICTED, "false");
            }
        } finally {
            server.stop(0);
        }
    }

    private Path marker() {
        return dir.resolve("marker.txt");
    }

    private String touch() {
        return "<p:os-exec command=\"/usr/bin/touch\" args=\"" + marker() + "\"><p:with-input><p:empty/></p:with-input></p:os-exec>";
    }

    private void assertRefused(String text, String how) throws Exception {
        Path file = dir.resolve("main.xpl");
        Files.writeString(file, text);
        XProcRunner.Result result = XProcRunner.runPipeline(text, file.toFile(), null, null);
        assertFalse(Files.exists(marker()), how + " ran the program");
        assertTrue(result.isError(), how + ": " + result.text());
    }

    /** The text scan cannot see these; the steps are refused when they start. */
    @Test
    @DisplayName("a program does not run however the step gets into the pipeline")
    void hiddenSteps() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isExecutable(Path.of("/usr/bin/touch")));
        assertRefused("<!DOCTYPE p:declare-step [<!ENTITY e '" + touch().replace("<p:os-exec", "<p:os-exec xmlns:p=\"http://www.w3.org/ns/xproc\"")
                + "'>]>" + pipeline("&e;"), "an entity");

        String library = """
                <?xml version="1.0" encoding="%s"?>
                <p:library xmlns:p="http://www.w3.org/ns/xproc" version="3.0">
                  <p:declare-step type="my:go" xmlns:my="urn:my"><!-- \u00e4 -->
                    <p:output port="result"/>
                    %s
                  </p:declare-step>
                </p:library>
                """;
        Files.write(dir.resolve("latin.xpl"), library.formatted("ISO-8859-1", touch()).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        assertRefused(pipeline("<p:import href=\"latin.xpl\"/><my:go xmlns:my=\"urn:my\"/>"), "a Latin-1 library");

        Files.createDirectory(dir.resolve("sub"));
        Files.writeString(dir.resolve("sub/lib.xpl"), library.formatted("UTF-8", touch()));
        assertRefused(pipeline("<p:import xml:base=\"sub/\" href=\"lib.xpl\"/><my:go xmlns:my=\"urn:my\"/>"), "xml:base");

        Path jar = dir.resolve("lib.jar");
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("lib.xpl"));
            zip.write(library.formatted("UTF-8", touch()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        assertRefused(pipeline("<p:import href=\"jar:" + jar.toUri() + "!/lib.xpl\"/><my:go xmlns:my=\"urn:my\"/>"), "an archive");
    }

    @Test
    @DisplayName("the same pipeline runs the program when unrestricted (the tests above test something)")
    void hiddenStepRunsUnrestricted() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isExecutable(Path.of("/usr/bin/touch")));
        var props = org.fxt.freexmltoolkit.di.ServiceRegistry.get(org.fxt.freexmltoolkit.service.PropertiesService.class);
        props.set(XProcSecurity.UNRESTRICTED, "true");
        try {
            XProcRunner.Result result = XProcRunner.runPipeline(pipeline(touch()), null, null, null);
            assertTrue(Files.exists(marker()), result.text());
        } finally {
            props.set(XProcSecurity.UNRESTRICTED, "false");
        }
    }

    @Test
    @DisplayName("p:load does not expand external entities")
    void noExternalEntities() throws Exception {
        Path secret = Files.writeString(dir.resolve("secret.txt"), "TOP-SECRET");
        Files.writeString(dir.resolve("in.xml"), "<!DOCTYPE d [<!ENTITY s SYSTEM \"" + secret.toUri() + "\">]><d>a&s;</d>");
        XProcRunner.Result result = XProcRunner.runPipeline(pipeline("<p:load href=\"" + dir.resolve("in.xml").toUri() + "\"/>"), null, null, null);
        assertFalse(result.text().contains("TOP-SECRET"), result.text());
    }

    @Test
    @DisplayName("checking or running a pipeline sends nothing through jar: URLs or static options")
    void noStaticReads() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/x";
            for (String target : new String[] {url, "jar:" + url + ".jar!/y"}) {
                String text = pipeline("<p:option name=\"o\" static=\"true\" select=\"unparsed-text-available('" + target
                        + "')\"/><p:identity><p:with-input><doc/></p:with-input></p:identity>");
                XProcRunner.check(text, null);
                XProcRunner.runPipeline(text, null, null, null);
                XProcRunner.runPipeline(pipeline("<p:load href=\"" + target + "\"/>"), null, null, null);
                XProcRunner.runPipeline(pipeline("<p:identity><p:with-input select=\"doc('" + target
                        + "')\"><doc/></p:with-input></p:identity>"), null, null, null);
                XProcRunner.runPipeline(pipeline("<p:import href=\"" + target + "\"/><p:identity><p:with-input><doc/></p:with-input></p:identity>"), null, null, null);
                XProcRunner.check(pipeline("<p:import href=\"" + target + "\"/><p:identity><p:with-input><doc/></p:with-input></p:identity>"), null);
                assertEquals(0, requests.get(), "the network was reached with " + target);
            }
        } finally {
            server.stop(0);
        }
    }
}
