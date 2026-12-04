package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.UnknownHostException;
import java.nio.charset.MalformedInputException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;

import org.fxt.freexmltoolkit.service.ErrorExplanations.Kind;
import org.junit.jupiter.api.Test;
import org.xml.sax.SAXParseException;

/** Every failure gets words for the user - never a bare message, never a folder that may name the user. */
class ErrorExplanationsTest {

    private static final String SECRET = "/home/jane.doe/Secret/";

    @Test
    void fileFailuresNameOnlyTheFileName() {
        var denied = ErrorExplanations.explain(new AccessDeniedException(SECRET + "report.xml"));
        assertEquals(Kind.FILE_DENIED, denied.kind());
        assertTrue(denied.what().contains("report.xml"), denied.what());
        assertFalse(denied.what().contains("jane.doe"), "no folders: " + denied.what());
        assertTrue(denied.userInput());
        assertFalse(denied.remedy().isBlank());

        assertEquals(Kind.FILE_MISSING, ErrorExplanations.explain(new NoSuchFileException(SECRET + "a.xml")).kind());
        assertEquals(Kind.FILE_EXISTS,
                ErrorExplanations.explain(new FileAlreadyExistsException(SECRET + "a.xml")).kind());
        assertEquals(Kind.DISK_FULL, ErrorExplanations.explain(
                new FileSystemException(SECRET + "a.xml", null, "No space left on device")).kind());
        assertEquals(Kind.FILE_IN_USE, ErrorExplanations.explain(new FileSystemException(SECRET + "a.xml", null,
                "The process cannot access the file because it is being used by another process")).kind());
        assertEquals(Kind.DISK_FULL, ErrorExplanations.explain(new IOException("There is not enough space on the disk"))
                .kind());
        var fnf = ErrorExplanations.explain(new FileNotFoundException("C:\\Users\\jane\\x.xml (Access is denied)"));
        assertEquals(Kind.FILE_DENIED, fnf.kind());
        assertTrue(fnf.what().contains("x.xml") && !fnf.what().contains("jane"), fnf.what());
    }

    @Test
    void theCauseChainIsSearched() {
        var wrapped = new RuntimeException("wrapper", new UncheckedIOException(new NoSuchFileException("b.xml")));
        assertEquals(Kind.FILE_MISSING, ErrorExplanations.explain(wrapped).kind());
        assertEquals(Kind.NETWORK, ErrorExplanations.explain(new IOException("x",
                new UnknownHostException("example.invalid"))).kind());
    }

    @Test
    void parserErrorsKeepTheirPositionAndMessage() {
        var xml = ErrorExplanations.explain(new SAXParseException("Element type \"a\" must be followed by", null, null,
                3, 7));
        assertEquals(Kind.NOT_WELL_FORMED, xml.kind());
        assertTrue(xml.what().contains("3") && xml.what().contains("7"), xml.what());
        assertTrue(xml.whatWithDetail().contains("must be followed by"));
        assertTrue(xml.userInput());
        assertEquals(Kind.ENCODING, ErrorExplanations.explain(new MalformedInputException(1)).kind());
    }

    @Test
    void memoryRecursionAndInternalErrorsAreTheApplications() {
        var oom = ErrorExplanations.explain(new OutOfMemoryError("Java heap space"));
        assertEquals(Kind.OUT_OF_MEMORY, oom.kind());
        assertTrue(oom.unexpected());
        assertTrue(oom.what().contains("MB"), oom.what());
        assertEquals(Kind.STACK_OVERFLOW, ErrorExplanations.explain(new StackOverflowError()).kind());
        var npe = ErrorExplanations.explain(new NullPointerException("Cannot invoke \"" + SECRET + "\""));
        assertEquals(Kind.INTERNAL, npe.kind());
        assertTrue(npe.what().contains("NullPointerException"), npe.what());
        assertFalse(npe.whatWithDetail().contains("jane"), "never the internal message");
        assertFalse(npe.userInput());
        assertEquals(Kind.INTERNAL, ErrorExplanations.explain(null).kind());
    }
}
