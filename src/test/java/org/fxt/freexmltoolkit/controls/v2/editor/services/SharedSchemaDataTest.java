package org.fxt.freexmltoolkit.controls.v2.editor.services;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.fxt.freexmltoolkit.domain.XsdDocumentationData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Editors of the same schema share one parsed model instead of parsing it once per tab. */
class SharedSchemaDataTest {

    @TempDir
    Path dir;

    /** Writes a file that was last changed a while ago, {@code age} seconds. */
    private File write(String name, String content, int age) throws Exception {
        Path file = Files.writeString(dir.resolve(name), content);
        Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() - age * 1000L));
        return file.toFile();
    }

    private static String schema(String body) {
        return "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">" + body + "</xs:schema>";
    }

    private static String element(String name) {
        return "<xs:element name=\"" + name + "\" type=\"xs:string\"/>";
    }

    /** The type of an included file, with one child. */
    private static String type(String child) {
        return "<xs:complexType name=\"T\"><xs:sequence>" + element(child) + "</xs:sequence></xs:complexType>";
    }

    private static MutableXmlSchemaProvider load(File xsd) {
        MutableXmlSchemaProvider provider = new MutableXmlSchemaProvider();
        assertTrue(provider.loadSchema(xsd));
        return provider;
    }

    @Test
    void editorsOfTheSameSchemaShareIt() throws Exception {
        File xsd = write("a.xsd", schema(element("alpha")), 60);
        MutableXmlSchemaProvider first = load(xsd);
        MutableXmlSchemaProvider second = load(xsd);
        assertSame(first.getXsdDocumentationData(), second.getXsdDocumentationData());
        first.clearSchema();
        assertNotNull(second.findBestMatchingElement("/alpha"), "clearing one editor leaves the other's schema");
    }

    @Test
    void documentsOpenedTogetherParseTheSchemaOnce() throws Exception {
        File xsd = write("b.xsd", schema(element("beta")), 60);
        int tabs = 6;
        CyclicBarrier together = new CyclicBarrier(tabs);
        List<Callable<XsdDocumentationData>> loads = new ArrayList<>();
        for (int i = 0; i < tabs; i++) {
            loads.add(() -> {
                together.await();
                return load(xsd).getXsdDocumentationData();
            });
        }
        List<XsdDocumentationData> loaded = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(tabs)) {
            for (Future<XsdDocumentationData> future : pool.invokeAll(loads)) {
                loaded.add(future.get());
            }
        }
        assertEquals(1, loaded.stream().map(System::identityHashCode).distinct().count());
    }

    @Test
    void anUnresolvedReferenceIsTriedAgain() throws Exception {
        File xsd = write("d.xsd", schema("<xs:include schemaLocation=\"missing.xsd\"/><xs:element name=\"main\" type=\"T\"/>"), 60);
        MutableXmlSchemaProvider before = load(xsd);
        assertNull(before.findBestMatchingElement("/main/found"));
        write("missing.xsd", schema(type("found")), 60);
        MutableXmlSchemaProvider later = load(xsd);
        assertNotNull(later.findBestMatchingElement("/main/found"), "the file that was missing is found now");
    }

    @Test
    void aChangedFileOfTheSchemaIsReadAnew() throws Exception {
        write("part.xsd", schema(type("old")), 60);
        File xsd = write("main.xsd", schema("<xs:include schemaLocation=\"part.xsd\"/><xs:element name=\"main\" type=\"T\"/>"), 60);
        MutableXmlSchemaProvider before = load(xsd);
        write("part.xsd", schema(type("new")), 30);
        MutableXmlSchemaProvider after = load(xsd);
        assertNotNull(after.findBestMatchingElement("/main/new"));
        assertNull(before.findBestMatchingElement("/main/new"), "the other editor keeps what it has until it is refreshed");
        assertTrue(before.loadSchema(xsd));
        assertSame(after.getXsdDocumentationData(), before.getXsdDocumentationData());
    }

    @Test
    void loadingItAgainInTheSameEditorReadsTheFile() throws Exception {
        File xsd = write("c.xsd", schema(element("gamma")), 60);
        MutableXmlSchemaProvider provider = load(xsd);
        XsdDocumentationData first = provider.getXsdDocumentationData();
        assertTrue(provider.loadSchema(xsd));
        assertNotSame(first, provider.getXsdDocumentationData());
    }
}
