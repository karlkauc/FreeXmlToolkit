/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2024.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package org.fxt.freexmltoolkit.controls.v2.editor.services;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.File;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.domain.XsdDocumentationData;
import org.fxt.freexmltoolkit.domain.XsdElementPaths;
import org.fxt.freexmltoolkit.domain.XsdExtendedElement;
import org.fxt.freexmltoolkit.service.XsdDocumentationService;

/**
 * Mutable implementation of XmlSchemaProvider that can be updated at runtime.
 * This is useful for editors that need to load/change XSD schemas dynamically,
 * such as the Unified Editor's XmlUnifiedTab.
 *
 * @since 2.0
 */
public class MutableXmlSchemaProvider implements XmlSchemaProvider {

    private static final Logger logger = LogManager.getLogger(MutableXmlSchemaProvider.class);

    private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);

    private volatile File xsdFile;
    private volatile XsdDocumentationData xsdDocumentationData;

    /** Serializes parsing: the Xerces deferred DOM inside the schema pipeline is not thread-safe. */
    private final Object parseLock = new Object();
    /** Guards publishing and clearing the loaded schema; only ever held briefly. */
    private final Object stateLock = new Object();
    /** Bumped by {@link #clearSchema()}: a load that started earlier must not publish over the clear. */
    private long generation;

    /**
     * Creates a new mutable schema provider without any schema loaded.
     */
    public MutableXmlSchemaProvider() {
        logger.debug("MutableXmlSchemaProvider created");
    }

    /** Why the last {@link #loadSchema} failed, or {@code null}. */
    private volatile Exception lastLoadFailure;

    /** @return why the last load failed (missing file, not well-formed, …), {@code null} if it did not */
    public Exception lastLoadFailure() {
        return lastLoadFailure;
    }

    /**
     * Loads an XSD schema from a file. Loads are serialized: the Xerces deferred DOM inside
     * {@link XsdDocumentationService} is not thread-safe — concurrent loads corrupted
     * it (IndexOutOfBoundsException from DeferredDocumentImpl). Can take long for large
     * schemas, so call it on a worker thread.
     *
     * <p>A fresh service instance per load is essential: {@code processXsd} mutates the
     * service's single {@link XsdDocumentationData} in place, and reusing it would
     * modify the very element map an FX-thread reader (tooltips, IntelliSense) may be
     * iterating — a re-load of a changed schema reference then threw
     * {@link java.util.ConcurrentModificationException}. Building into a fresh object
     * and publishing it atomically leaves readers on a consistent old snapshot. Editors of
     * the same unchanged schema share one such object ({@link SharedSchemaData}).
     *
     * @param xsdFile the XSD file to load
     * @return true if the schema was loaded (and not cleared meanwhile), false otherwise
     */
    public boolean loadSchema(File xsdFile) {
        lastLoadFailure = null;
        if (xsdFile == null || !xsdFile.exists()) {
            logger.warn("Cannot load XSD: file is null or does not exist");
            lastLoadFailure = xsdFile == null ? null : new java.nio.file.NoSuchFileException(xsdFile.getPath());
            return false;
        }

        synchronized (parseLock) {
            long startGeneration;
            synchronized (stateLock) {
                startGeneration = generation;
            }
            try {
                XsdDocumentationData newData = SharedSchemaData.load(xsdFile, xsdDocumentationData);

                File oldFile;
                XsdDocumentationData oldData;
                synchronized (stateLock) {
                    if (generation != startGeneration) {
                        logger.debug("Schema {} was cleared while loading; not published", xsdFile.getName());
                        return false;
                    }
                    oldFile = this.xsdFile;
                    oldData = this.xsdDocumentationData;
                    this.xsdFile = xsdFile;
                    this.xsdDocumentationData = newData;
                }

                logger.info("Loaded XSD schema: {}", xsdFile.getName());

                // Fire property change events
                pcs.firePropertyChange("xsdFile", oldFile, xsdFile);
                pcs.firePropertyChange("xsdDocumentationData", oldData, newData);
                pcs.firePropertyChange("hasSchema", oldFile != null, true);

                return true;
            } catch (Exception e) {
                logger.error("Failed to load XSD schema: {}", e.getMessage(), e);
                lastLoadFailure = e;
                return false;
            }
        }
    }

    /**
     * Clears the current schema. Never waits for a load that is still parsing (it is called on
     * the FX thread); such a load then does not publish its result.
     */
    public void clearSchema() {
        File oldFile;
        XsdDocumentationData oldData;
        synchronized (stateLock) {
            generation++;
            oldFile = this.xsdFile;
            oldData = this.xsdDocumentationData;
            this.xsdFile = null;
            this.xsdDocumentationData = null;
        }

        pcs.firePropertyChange("xsdFile", oldFile, null);
        pcs.firePropertyChange("xsdDocumentationData", oldData, null);
        pcs.firePropertyChange("hasSchema", oldFile != null, false);

        logger.debug("Schema cleared");
    }

    /**
     * Gets the current XSD file.
     *
     * @return the XSD file, or null if no schema is loaded
     */
    public File getXsdFile() {
        return xsdFile;
    }

    @Override
    public boolean hasSchema() {
        return xsdFile != null && xsdDocumentationData != null;
    }

    /**
     * The loaded model if {@code xsd} is the schema this provider holds, read together with the file
     * under the state lock so a concurrent reload never pairs one schema's file with another's model.
     *
     * @return the model of {@code xsd}, or {@code null} if a different (or no) schema is loaded
     */
    public XsdDocumentationData getXsdDocumentationDataFor(File xsd) {
        synchronized (stateLock) {
            return xsdFile != null && xsdFile.equals(xsd) ? xsdDocumentationData : null;
        }
    }

    @Override
    public XsdDocumentationData getXsdDocumentationData() {
        return xsdDocumentationData;
    }

    @Override
    public String getXsdFilePath() {
        return xsdFile != null ? xsdFile.getAbsolutePath() : null;
    }

    /** {@code segment.replaceAll("\\[.*\\]", "")}: drops everything from the first '[' to the last ']'. */
    private static String withoutPredicate(String segment) {
        int open = segment.indexOf('[');
        int close = segment.lastIndexOf(']');
        if (open < 0 || close < open) {
            return segment;
        }
        if (segment.indexOf('\n') >= 0 || segment.indexOf('\r') >= 0) {
            return segment.replaceAll("\\[.*\\]", ""); // '.' stops at line breaks: keep the regex semantics
        }
        return segment.substring(0, open) + segment.substring(close + 1);
    }

    @Override
    public XsdExtendedElement findBestMatchingElement(String xpath) {
        // Snapshot the volatile once: a concurrent re-load may swap the data object,
        // and all lookups below must stay on one consistent snapshot.
        XsdDocumentationData data = this.xsdDocumentationData;
        if (data == null || xpath == null) {
            return null;
        }

        var elementMap = data.getExtendedXsdElementMap();
        if (elementMap == null || elementMap.isEmpty()) {
            return null;
        }

        // Try exact match first
        if (elementMap.containsKey(xpath)) {
            return elementMap.get(xpath);
        }

        java.util.List<String> steps = new java.util.ArrayList<>();
        for (String segment : xpath.split("/")) {
            String name = withoutPredicate(segment).trim();
            name = name.substring(name.lastIndexOf(':') + 1); // the schema's paths use local names
            if (!name.isEmpty()) {
                steps.add(name);
            }
        }
        return steps.isEmpty() ? null : XsdElementPaths.findClosest(data, steps);
    }

    /**
     * Adds a property change listener for schema changes.
     *
     * @param listener the listener to add
     */
    public void addPropertyChangeListener(PropertyChangeListener listener) {
        pcs.addPropertyChangeListener(listener);
    }

    /**
     * Removes a property change listener.
     *
     * @param listener the listener to remove
     */
    public void removePropertyChangeListener(PropertyChangeListener listener) {
        pcs.removePropertyChangeListener(listener);
    }
}
