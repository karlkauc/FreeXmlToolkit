package org.fxt.freexmltoolkit.service.pdf;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentCatalog;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;

/**
 * Files embedded in a PDF/A-3 document as "associated files" (ISO 19005-3, 6.8): an embedded-file stream with its MIME
 * type and dates, a file specification with {@code /AFRelationship}, listed in the catalog's {@code /AF} array and in
 * the {@code /EmbeddedFiles} name tree (so readers show it in their attachment list).
 */
public final class PdfAttachments {

    private PdfAttachments() {
    }

    /**
     * Embeds {@code content} as the document's source (e.g. the XML a report was made from).
     *
     * @param name        the file name shown in a reader
     * @param mimeType    e.g. {@code application/xml}
     * @param description a short description
     * @param modified    the file's last-modified time (or the time it was read)
     */
    public static void attachSource(PDDocument document, String name, String mimeType, byte[] content,
                                    String description, Calendar modified) throws IOException {
        PDEmbeddedFile file = new PDEmbeddedFile(document, new ByteArrayInputStream(content));
        file.setSubtype(mimeType);
        file.setSize(content.length);
        file.setCreationDate(modified);
        file.setModDate(modified);

        PDComplexFileSpecification spec = new PDComplexFileSpecification();
        spec.setFile(name);
        spec.setFileUnicode(name);
        spec.setFileDescription(description);
        spec.setEmbeddedFile(file);
        spec.setEmbeddedFileUnicode(file);
        spec.getCOSObject().setName(COSName.getPDFName("AFRelationship"), "Source");

        PDDocumentCatalog catalog = document.getDocumentCatalog();
        COSArray associated = catalog.getCOSObject().getCOSArray(COSName.getPDFName("AF"));
        if (associated == null) {
            associated = new COSArray();
            catalog.getCOSObject().setItem(COSName.getPDFName("AF"), associated);
        }
        associated.add(spec);

        PDDocumentNameDictionary names = catalog.getNames();
        if (names == null) {
            names = new PDDocumentNameDictionary(catalog);
            catalog.setNames(names);
        }
        PDEmbeddedFilesNameTreeNode tree = names.getEmbeddedFiles();
        if (tree == null) {
            tree = new PDEmbeddedFilesNameTreeNode();
        }
        Map<String, PDComplexFileSpecification> existing = tree.getNames();
        Map<String, PDComplexFileSpecification> all = new java.util.TreeMap<>(existing == null ? Map.of() : existing);
        all.put(name, spec);
        tree.setNames(all);
        names.setEmbeddedFiles(tree);
    }

    /** @return the names of the files embedded in {@code document} (the {@code /EmbeddedFiles} name tree) */
    public static List<String> names(PDDocument document) throws IOException {
        PDDocumentNameDictionary names = document.getDocumentCatalog().getNames();
        if (names == null || names.getEmbeddedFiles() == null || names.getEmbeddedFiles().getNames() == null) {
            return List.of();
        }
        return new ArrayList<>(names.getEmbeddedFiles().getNames().keySet());
    }

    /** @return the content of the embedded file {@code name}, or {@code null} */
    public static byte[] content(PDDocument document, String name) throws IOException {
        PDDocumentNameDictionary names = document.getDocumentCatalog().getNames();
        if (names == null || names.getEmbeddedFiles() == null || names.getEmbeddedFiles().getNames() == null) {
            return null;
        }
        PDComplexFileSpecification spec = names.getEmbeddedFiles().getNames().get(name);
        return spec == null || spec.getEmbeddedFile() == null ? null : spec.getEmbeddedFile().toByteArray();
    }

    /** @return now as a calendar (the default for {@code modified}) */
    public static Calendar now() {
        return new GregorianCalendar();
    }
}
